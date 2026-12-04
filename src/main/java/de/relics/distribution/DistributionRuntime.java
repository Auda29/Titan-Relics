package de.relics.distribution;

import com.google.gson.GsonBuilder;
import de.relics.gameplay.GameplayLedger.Point;
import de.relics.gameplay.RelicGameplay;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.commands.Commands;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.*;
import net.minecraft.world.level.chunk.*;
import net.minecraft.world.level.levelgen.structure.*;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.storage.LevelResource;
import org.slf4j.LoggerFactory;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.*;
import static de.relics.distribution.DistributionPlanner.*;

/** Serial planning actor and asynchronous STRUCTURE_STARTS dependency. Never waits on a chunk. */
public final class DistributionRuntime implements AutoCloseable {
    public static final int LOCATE_RADIUS=500000;
    private static final int SPAWN_UNCERTAINTY=512;
    private static final org.slf4j.Logger LOG=LoggerFactory.getLogger("titan_relics/distribution");
    private static final Map<ServerLevel,DistributionRuntime> LEVELS=new ConcurrentHashMap<>();
    private static final Map<ChunkGeneratorStructureState,DistributionRuntime> STATES=new ConcurrentHashMap<>();
    private static final Map<RandomState,DistributionRuntime> RANDOM_STATES=new ConcurrentHashMap<>();
    private static final Predicate<CommandSourceStack> OPERATOR=source->source.permissions().hasPermission(net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER);
    private record Generation(DistributionRuntime runtime,Site site) { }
    private static final ThreadLocal<Generation> GENERATING=new ThreadLocal<>();
    private final ServerLevel level;
    private final ScheduledExecutorService actor;
    private final Map<Object,Family> placements=new IdentityHashMap<>();
    private final Map<Structure,String> structures=new IdentityHashMap<>();
    private final Set<UUID> warnedPlayers=new HashSet<>();
    private TerrainValidator validator;
    private DistributionJournal journal;
    private DistributionPlanner planner;
    private final CompletableFuture<Void> ready=new CompletableFuture<>();
    private final Object journalLock=new Object();
    private final Map<Cell,CompletableFuture<Site>> decisions=new LinkedHashMap<>(64,.75f,true);
    private final Map<Cell,CompletableFuture<Site>> selections=new LinkedHashMap<>(64,.75f,true);
    private volatile Site unique;
    private volatile boolean unavailable,closed;
    private volatile boolean surfaceSpawnFrozen;
    private volatile Throwable failure;
    private volatile String suspendedReason;
    private boolean targetConflictLogged;
    private List<Candidate> annulus;
    private long materialized;
    public final java.util.concurrent.atomic.LongAdder surfaceSuppressed=new java.util.concurrent.atomic.LongAdder();
    private final java.util.concurrent.atomic.LongAdder surfaceBootstrapSkipped=new java.util.concurrent.atomic.LongAdder(),surfaceOversizeSkipped=new java.util.concurrent.atomic.LongAdder();

    private DistributionRuntime(ServerLevel level) {
        this.level=level;
        actor=Executors.newSingleThreadScheduledExecutor(r->{Thread t=new Thread(r,"Relic planning "+level.getSeed());t.setDaemon(true);return t;});
    }

    private void collectManagedStructures() {
        var registries=level.registryAccess();
        var sets=registries.lookupOrThrow(Registries.STRUCTURE_SET);
        for(Family family:Family.values())if(family!=Family.EMPTY)
            sets.getOptional(TerrainValidator.id(family.id)).ifPresent(set->placements.put(set.placement(),family));
        var registry=registries.lookupOrThrow(Registries.STRUCTURE);
        // Use registry identity independently of the validator, including when
        // a datapack changes a Relic structure or placement contract.
        for(var entry:registry.entrySet()) {
            var id=entry.getKey().identifier();
            if(id.getNamespace().equals("titan_relics"))structures.put(entry.getValue(),id.getPath());
        }
    }

    private void load(Path root,Path file,boolean fresh) {
        if(!fresh) {
            journal=new DistributionJournal(file,null);
            unique=journal.state.unique;unavailable=journal.state.unavailable;
            if(!journal.state.frozen)throw new IllegalStateException("Initial spawn did not finish freezing the relic snapshot");
            if(journal.state.seed!=level.getSeed())throw new IllegalStateException("World seed differs from the relic snapshot");
        }
        if(!level.getServer().getWorldGenSettings().options().generateStructures())
            throw new IllegalStateException("Structure generation is disabled");
        if(level.getChunkSource().getGenerator().getClass()!=NoiseBasedChunkGenerator.class)
            throw new IllegalStateException("Unsupported Overworld generator for the frozen relic snapshot");

        var border=level.getWorldBorder();
        int absolute=Math.min(29999984,level.getServer().getAbsoluteMaxWorldSize());
        int minX=(int)Math.ceil(Math.max(-absolute,border.getMinX())),maxX=(int)Math.floor(Math.min(absolute,border.getMaxX()));
        int minZ=(int)Math.ceil(Math.max(-absolute,border.getMinZ())),maxZ=(int)Math.floor(Math.min(absolute,border.getMaxZ()));
        DistributionJournal.State s=fresh?new DistributionJournal.State():journal.state;
        if(fresh) {
            s.seed=level.getSeed();
            s.interiors=de.relics.gameplay.NaturalInteriors.REVISION;
            s.settings=DistributionConfig.forNewWorld(root);s.policy=s.settings.policy();
            s.lower=s.settings.colossusMinDistance();
            s.upper=s.settings.fineColossusSearch()?Math.addExact(s.lower,ColossusSearch.BAND):Math.multiplyExact(s.lower,2);
            if(s.settings.fineColossusSearch())s.colossusSearch=new ColossusSearch.Progress();
            s.minX=minX;s.minZ=minZ;s.maxX=maxX;s.maxZ=maxZ;
            s.fingerprintFormat=PlanningFingerprint.FORMAT;
            BlockPos approximate=level.getChunkSource().randomState().sampler().findSpawnPosition();
            s.bootstrapX=Math.floorDiv(approximate.getX(),16)*16+8;s.bootstrapZ=Math.floorDiv(approximate.getZ(),16)*16+8;
            s.surfaceStructures=SurfaceStructureFilter.snapshot(level);
        } else if(s.minX!=minX || s.maxX!=maxX || s.minZ!=minZ || s.maxZ!=maxZ) {
            LOG.info("Live Overworld bounds [{}, {}]–[{}, {}] differ from frozen relic planning bounds [{}, {}]–[{}, {}]; using frozen bounds",
                    minX,minZ,maxX,maxZ,s.minX,s.minZ,s.maxX,s.maxZ);
        }
        validator=createValidator(s);
        if(fresh) {
            s.fingerprint=validator.fingerprint;s.enabled=Set.copyOf(validator.enabled);
            journal=new DistributionJournal(file,s);
        } else {
            verifyEnvironment(root,s,validator);
            if(s.unique!=null && !s.unique.equals(validator.validate(s.unique.candidate(),Family.COLOSSUS)))
                throw new IllegalStateException("Saved unique destination no longer matches its terrain and transform");
        }
        surfaceSpawnFrozen=s.frozen;
        if(s.surfaceStructures!=null)validator.prepareSurfaceGeometry();
        planner=new DistributionPlanner(s.policy,s.settings==null?DistributionSettings.LEGACY_EXPEDITION:s.settings,s.seed,s.enabled,validator,()->unique,()->unavailable,s.bootstrapX,s.bootstrapZ,SPAWN_UNCERTAINTY);
        if(fresh)journal.flush();
        if(s.fingerprintFormat==0) {
            journal.migrateFingerprint(validator.fingerprint);
            LOG.info("Migrated legacy planning fingerprint to format 1; original journal backed up");
        }
        PlanningProvenance.remember(root,s,validator.signature);
        LOG.info("Attached {} relic planning snapshot {}",fresh?"new":"saved",s.fingerprint);
    }

    private TerrainValidator createValidator(DistributionJournal.State s) {
        return new TerrainValidator(level,s.minX,s.minZ,s.maxX,s.maxZ,s.interiors,
                s.settings==null?BiomeRules.STANDARD:s.settings.biomes(),s.settings==null?1:s.settings.generationRevision(),s.fingerprintFormat);
    }

    private static void verifyEnvironment(Path root,DistributionJournal.State s,TerrainValidator current) {
        if(!current.enabled.equals(s.enabled))
            throw new IllegalStateException("Enabled relic families differ (saved "+s.enabled+", current "+current.enabled+")");
        var match=PlanningProvenance.compare(root,s,current.signature);
        if(match==PlanningProvenance.Match.DIFFERENT)
            throw new IllegalStateException("Relic planning environment changed (format "+s.fingerprintFormat
                    +", saved "+s.fingerprint+", current "+current.fingerprint+")");
        if(match==PlanningProvenance.Match.RELEVANT_EQUIVALENT)
            LOG.info("Released relic planning snapshot matches all relevant inputs");
    }
    public static void initialize() {
        ServerLifecycleEvents.SERVER_STOPPING.register(server->{for(var runtime:List.copyOf(LEVELS.values()))if(runtime.level.getServer()==server)runtime.close();});
        ServerLifecycleEvents.SERVER_STOPPED.register(server->{for(var runtime:List.copyOf(LEVELS.values()))if(runtime.level.getServer()==server)runtime.detach();});
        ServerLifecycleEvents.END_DATA_PACK_RELOAD.register((server,resources,success)->{
            if(!success)return;
            for(var runtime:LEVELS.values())if(runtime.level.getServer()==server && !runtime.isSuspended()) {
                var s=runtime.journal.state;
                try {
                    verifyEnvironment(server.getWorldPath(LevelResource.ROOT),s,runtime.createValidator(s));
                    LOG.info("Relic distribution settings unchanged after datapack reload");
                }catch(Exception error){runtime.fail(error);}
            }
        });
        ServerPlayConnectionEvents.JOIN.register((handler,sender,server)->{
            var runtime=get(server.overworld());
            if(runtime!=null && runtime.isSuspended()
                    && (!server.isDedicatedServer() || OPERATOR.test(handler.player.createCommandSourceStack()))
                    && runtime.warnedPlayers.add(handler.player.getUUID()))
                handler.player.sendSystemMessage(Component.translatable("message.titan_relics.planning_suspended"));
        });
        ServerTickEvents.START_SERVER_TICK.register(DistributionRuntime::publishTarget);
        CommandRegistrationCallback.EVENT.register((dispatcher,registries,environment)->dispatcher.register(
            Commands.literal("titanrelicsdistribution").requires(OPERATOR)
                .then(Commands.literal("status").executes(context->{
                    DistributionRuntime runtime=get(context.getSource().getServer().overworld());
                    if(runtime==null){context.getSource().sendSuccess(()->Component.literal("Legacy world: Alpha 4.9 placement retained. Gameplay distribution requires a fresh world."),false);return 0;}
                    runtime.actor.execute(()->{
                        String report=runtime.status();
                        context.getSource().getServer().execute(()->context.getSource().sendSuccess(()->Component.literal(report),false));
                    });return 1;
                }))
                .then(Commands.literal("plan").then(Commands.argument("x",com.mojang.brigadier.arguments.IntegerArgumentType.integer(-29999984,29999984))
                    .then(Commands.argument("z",com.mojang.brigadier.arguments.IntegerArgumentType.integer(-29999984,29999984)).executes(context->{
                        var source=context.getSource();var runtime=get(source.getLevel());if(runtime==null)return 0;
                        if(runtime.isSuspended()){source.sendFailure(Component.literal("Relic plan paused: "+runtime.suspendedReason));return 0;}
                        Cell cell=new Cell(Math.floorDiv(com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(context,"x"),runtime.planner.cellSize()),
                                Math.floorDiv(com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(context,"z"),runtime.planner.cellSize()));
                        runtime.decision(cell).whenComplete((site,error)->source.getServer().execute(()->{
                            if(error!=null)source.sendFailure(Component.literal("Relic plan paused: "+error.getMessage()));
                            else source.sendSuccess(()->Component.literal("Relic plan "+cell+": "+new GsonBuilder().create().toJson(site)),false);
                        }));return 1;
                    }))))
                .then(Commands.literal("map").executes(context->{
                    var source=context.getSource();var player=source.getPlayerOrException();
                    if(get(source.getServer().overworld())==null)throw new com.mojang.brigadier.exceptions.SimpleCommandExceptionType(Component.literal("Natural expedition maps require a gameplay distribution world.")).create();
                    if(RelicGameplay.ledger(source.getServer())==null){source.sendFailure(Component.literal("Relic gameplay ledger unavailable."));return 0;}
                    var map=RelicGameplay.createPendingMap(source.getLevel(),"distribution:operator:"+UUID.randomUUID());
                    if(!player.getInventory().add(map))player.drop(map,false);
                    return 1;
                }))));
    }
    public static DistributionRuntime get(ServerLevel level){return LEVELS.get(level);}
    public boolean hasJournal(){return journal!=null;}
    public String interiorRevision(){return journal==null?de.relics.gameplay.NaturalInteriors.LEGACY:journal.state.interiors;}
    public boolean isSuspended(){return suspendedReason!=null;}
    boolean isInactive(){return closed || isSuspended();}

    public static void attach(ServerLevel level,boolean fresh) {
        if(level.dimension()!=Level.OVERWORLD || LEVELS.containsKey(level))return;
        Path root=level.getServer().getWorldPath(LevelResource.ROOT);
        Path file=root.resolve("data/titan_relics_distribution_v1.json");
        boolean missing=Files.notExists(file,LinkOption.NOFOLLOW_LINKS);
        Path failedEnrollment=file.resolveSibling("titan_relics_distribution_failed_v1.marker");
        boolean previouslyFailed=!Files.notExists(failedEnrollment,LinkOption.NOFOLLOW_LINKS);
        if(!fresh && missing && !previouslyFailed) {
            LOG.info("Existing world has no gameplay distribution snapshot; preserving legacy relic placement");return;
        }
        if(fresh && missing && level.getChunkSource().getGenerator().getClass()!=NoiseBasedChunkGenerator.class) {
            LOG.info("Skipping relic planning for a new world with an unsupported Overworld generator");return;
        }
        var runtime=new DistributionRuntime(level);
        try {
            runtime.collectManagedStructures();
            if(missing && previouslyFailed)
                throw new IllegalStateException("Initial relic planning failed before its journal was saved; preserve the world for recovery");
            runtime.load(root,file,fresh && missing);
        }catch(Exception | LinkageError error){
            if(fresh && missing && !previouslyFailed && Files.notExists(file,LinkOption.NOFOLLOW_LINKS)) {
                try {
                    Files.createDirectories(failedEnrollment.getParent());
                    Files.createFile(failedEnrollment);
                }catch(FileAlreadyExistsException ignored) {
                    // A concurrent writer already recorded the failed enrollment.
                }catch(Exception markerError) {
                    error.addSuppressed(markerError);
                    LOG.error("Cannot persist failed relic enrollment at {}",failedEnrollment,markerError);
                }
            }
            runtime.fail(error);
        }
        LEVELS.put(level,runtime);
        STATES.put(level.getChunkSource().getGeneratorState(),runtime);
        RANDOM_STATES.put(level.getChunkSource().randomState(),runtime);
        if(!runtime.isSuspended() && runtime.journal.state.frozen)runtime.startResolver();
    }

    public static void finishSpawn(ServerLevel level) {
        var runtime=get(level);if(runtime==null || runtime.isInactive() || runtime.journal.state.frozen)return;
        BlockPos pos=level.getServer().getWorldData().overworldData().getRespawnData().pos();
        var s=runtime.journal.state;
        double displacement=Math.hypot((double)pos.getX()-s.bootstrapX,(double)pos.getZ()-s.bootstrapZ);
        if(displacement>SPAWN_UNCERTAINTY) {
            runtime.fail(new IllegalStateException("Initial spawn moved "+Math.round(displacement)+" blocks beyond the safe relic planning range"));
            return;
        }
        if(displacement>128)LOG.warn("Initial spawn moved {} blocks from its predicted point; freezing the actual spawn",Math.round(displacement));
        try {
            synchronized(runtime.journalLock) {
                if(runtime.isInactive())return;
                s.spawnX=pos.getX();s.spawnZ=pos.getZ();s.frozen=true;
                runtime.journal.flush();runtime.surfaceSpawnFrozen=true;runtime.startResolver();
            }
        }catch(Exception error){runtime.fail(error);}
    }
    private void startResolver() {
        if(unique!=null || unavailable){ready.complete(null);return;}
        actor.execute(()->guard(this::resolveSlice));
    }
    private void resolveSlice() {
        if(closed || isSuspended())return;
        var s=journal.state;
        if(!s.enabled.contains(Family.COLOSSUS)) {s.unavailable=true;s.unavailableReason="disabled before destination";commitResolution();return;}
        if(!validator.hasPossibleBiome(Family.COLOSSUS)){s.unavailable=true;s.unavailableReason="no allowed Colossus biomes in the frozen generator";commitResolution();return;}
        boolean fine=s.settings!=null && s.settings.fineColossusSearch();
        long deadline=System.nanoTime()+2000000;
        for(int n=0;n<8;n++) {
            if(closed || isSuspended())return;
            if(annulus==null)annulus=fine
                    ?ColossusSearch.fineAnnulus(s.seed,s.spawnX,s.spawnZ,s.lower,s.upper,s.minX,s.minZ,s.maxX,s.maxZ,s.colossusSearch)
                    :ColossusSearch.annulus(s.seed,s.spawnX,s.spawnZ,s.lower,s.upper,s.minX,s.minZ,s.maxX,s.maxZ,s.settings==null?1:s.settings.generationRevision());
            if(s.cursor>=annulus.size()) {
                if(fine && s.colossusSearch.refine()){s.cursor=0;annulus=null;break;}
                double farthest=Math.max(Math.max(Math.hypot((double)s.minX-s.spawnX,(double)s.minZ-s.spawnZ),Math.hypot((double)s.maxX-s.spawnX,(double)s.maxZ-s.spawnZ)),
                        Math.max(Math.hypot((double)s.minX-s.spawnX,(double)s.maxZ-s.spawnZ),Math.hypot((double)s.maxX-s.spawnX,(double)s.minZ-s.spawnZ)));
                if(s.upper>farthest+2){s.unavailable=true;s.unavailableReason="finite frozen world border exhausted";commitResolution();return;}
                int increment=fine?ColossusSearch.BAND:s.settings==null || s.colossusMinDistance()==UNIQUE_MIN?20000:s.colossusMinDistance();
                s.lower=s.upper;s.upper=Math.addExact(s.upper,increment);s.cursor=0;annulus=null;
                if(fine)s.colossusSearch.nextBand();
                break;
            }
            Candidate candidate=annulus.get(s.cursor);
            long start=System.nanoTime();var inspection=validator.inspect(candidate,Family.COLOSSUS);Site site=inspection.site();
            s.maxEvaluationNanos=Math.max(s.maxEvaluationNanos,System.nanoTime()-start);s.candidatesChecked++;
            long dx=site==null?0:(long)site.x2()-2L*s.spawnX,dz=site==null?0:(long)site.z2()-2L*s.spawnZ;
            boolean accepted=site!=null && dx*dx+dz*dz>=4L*s.colossusMinDistance()*s.colossusMinDistance();
            if(fine)s.colossusSearch.checked(candidate,accepted?null:site==null?inspection.rejection():ColossusSearch.Rejection.DISTANCE);
            if(accepted){s.unique=site;commitResolution();return;}
            s.cursor++;
            if(System.nanoTime()>=deadline)break;
        }
        synchronized(journalLock) {
            if(isInactive())return;
            s.slices++;journal.flush();
            actor.schedule(()->guard(this::resolveSlice),1,TimeUnit.MILLISECONDS);
        }
    }
    private void commitResolution() {
        synchronized(journalLock) {
            if(isInactive())return;
            journal.flush();unique=journal.state.unique;unavailable=journal.state.unavailable;
        }
        ready.complete(null);
        LOG.info("Relic destination {} after {} candidates; slowest terrain evaluation {} ms",unique==null?journal.state.unavailableReason:unique,journal.state.candidatesChecked,journal.state.maxEvaluationNanos/1000000.0);
        if(journal.state.colossusSearch!=null)LOG.info("Colossus search diagnostics {}",new GsonBuilder().create().toJson(journal.state.colossusSearch));
    }
    private void guard(Runnable operation){try{operation.run();}catch(Throwable error){fail(error);}}
    void fail(Throwable error) {
        synchronized(journalLock) {
            if(isInactive())return;
            failure=error;suspendedReason=Objects.toString(error.getMessage(),error.getClass().getSimpleName());
        }
        LOG.error("Relic planning suspended: {}",suspendedReason,error);
        ready.completeExceptionally(error);
        synchronized(decisions){for(var future:decisions.values())future.completeExceptionally(error);}
        synchronized(selections){for(var future:selections.values())future.completeExceptionally(error);}
    }
    private CompletableFuture<Site> decision(Cell cell) {
        return request(cell,false);
    }
    private CompletableFuture<Site> request(Cell cell,boolean selectionOnly) {
        var requests=selectionOnly?selections:decisions;
        synchronized(requests) {
            var existing=requests.get(cell);if(existing!=null)return existing;
            if(failure!=null)return CompletableFuture.failedFuture(failure);
            if(closed)return CompletableFuture.failedFuture(new CancellationException("World stopping"));
            var future=new CompletableFuture<Site>();requests.put(cell,future);
            // Completed entries alone may be evicted. Pending requests are shared.
            if(requests.size()>2048) {
                var iterator=requests.entrySet().iterator();
                while(requests.size()>2048 && iterator.hasNext()){var e=iterator.next();if(e.getValue().isDone())iterator.remove();}
            }
            actor.execute(()->evaluate(cell,future,selectionOnly));return future;
        }
    }
    private void evaluate(Cell cell,CompletableFuture<Site> future,boolean selectionOnly) {
        try {
            if(failure!=null)throw new IllegalStateException("Planning paused",failure);
            future.complete(selectionOnly?planner.candidateChoice(cell):planner.plan(cell));
        } catch(Pending pending) {
            if(!surfaceSpawnFrozen) {
                fail(new IllegalStateException("Initial spawn generation depends on the unresolved relic destination"));
                return;
            }
            ready.whenComplete((ignored,error)->{if(error!=null)future.completeExceptionally(error);else actor.execute(()->evaluate(cell,future,selectionOnly));});
        } catch(Throwable error){fail(error);future.completeExceptionally(error);}
    }
    private CompletableFuture<Site> ordinaryAt(Cell cell,ChunkPos pos) {
        if(journal.state.policy.equals(LEGACY_POLICY))return decision(cell);
        return request(cell,true).thenCompose(site->site!=null && site.candidate().chunkX()==pos.x() && site.candidate().chunkZ()==pos.z()
                ?decision(cell):CompletableFuture.completedFuture(null));
    }
    public static CompletableFuture<ChunkAccess> beforeStarts(ServerLevel level,ChunkAccess chunk,
            Supplier<CompletableFuture<ChunkAccess>> original,Executor worldgenExecutor) {
        var runtime=get(level);if(runtime==null || runtime.isInactive())return original.get();
        ChunkPos pos=chunk.getPos();
        CompletableFuture<Site> result;
        try {result=runtime.startPlan(pos);}
        catch(RuntimeException error){
            runtime.fail(error);
            return original.get();
        }
        var recoverable=result.handle((site,error)->{
            if(error!=null && !runtime.closed)runtime.fail(error);
            return site;
        });
        return WorldgenGate.resume(recoverable,site->{
            if(runtime.isInactive())return original.get();
            Site placed=site!=null && site.candidate().chunkX()==pos.x() && site.candidate().chunkZ()==pos.z()?site:null;
            GENERATING.set(new Generation(runtime,placed));
            try{return original.get();}finally{GENERATING.remove();}
        },worldgenExecutor);
    }
    private CompletableFuture<Site> startPlan(ChunkPos pos) {
        var s=journal.state;
        int size=planner.cellSize();
        Cell cell=new Cell(Math.floorDiv(pos.getMinBlockX(),size),Math.floorDiv(pos.getMinBlockZ(),size));
        Candidate ordinary=planner.ordinaryCandidate(cell);
        boolean ordinaryChunk=s.policy.equals(LEGACY_POLICY)
                ?pos.x()==ordinary.chunkX() && pos.z()==ordinary.chunkZ():LocationSearch.mayContain(ordinary,pos.x(),pos.z());
        boolean waiting=!ready.isDone();
        Site target=unique;
        if(target!=null && target.candidate().chunkX()==pos.x() && target.candidate().chunkZ()==pos.z())
            return CompletableFuture.completedFuture(target);
        if(waiting && mayContainDestination(pos,s)) {
            if(!surfaceSpawnFrozen)
                throw new IllegalStateException("Initial spawn reached a potential Colossus chunk before spawn was frozen");
            return ready.thenCompose(ignored->startPlan(pos));
        }
        return ordinaryChunk?ordinaryAt(cell,pos):CompletableFuture.completedFuture(null);
    }

    private boolean mayContainDestination(ChunkPos pos,DistributionJournal.State s) {
        Cell largeCell=new Cell(Math.floorDiv(pos.getMinBlockX(),CELL),Math.floorDiv(pos.getMinBlockZ(),CELL));
        Candidate large=candidate(s.seed,largeCell,true);
        int revision=s.settings==null?1:s.settings.generationRevision();
        if(!ColossusSearch.mayContain(large,pos.x(),pos.z(),revision))return false;
        boolean frozen=surfaceSpawnFrozen;
        int spawnX=frozen?s.spawnX:s.bootstrapX,spawnZ=frozen?s.spawnZ:s.bootstrapZ;
        double distance=revision==1?distance(large,spawnX,spawnZ)
                :Math.hypot((double)pos.getMinBlockX()+8-spawnX,(double)pos.getMinBlockZ()+8-spawnZ);
        return distance>=s.colossusMinDistance()-182-(frozen?0:SPAWN_UNCERTAINTY);
    }
    public SurfaceStructurePolicy.State surfacePolicy(){return journal==null?null:journal.state.surfaceStructures;}
    public boolean surfaceBootstrap(int x,int z,List<SurfaceStructurePolicy.Box> pieces) {
        boolean skip=SurfaceStructurePolicy.bootstrap(surfacePolicy(),journal.state.bootstrapX,journal.state.bootstrapZ,x,z,pieces);
        if(skip)surfaceBootstrapSkipped.increment();return skip;
    }
    public CompletableFuture<Boolean> surfaceCollision(List<SurfaceStructurePolicy.Box> pieces) {
        if(!surfaceSpawnFrozen || isSuspended())return CompletableFuture.completedFuture(false);
        var cells=SurfaceStructurePolicy.cells(pieces,planner.cellSize(),validator.surfaceGeometryPadding());
        if(cells.isEmpty()){surfaceOversizeSkipped.increment();return CompletableFuture.completedFuture(false);}
        return ready.thenCompose(ignored->{
            if(failure!=null || closed)return CompletableFuture.failedFuture(new IllegalStateException("Relic surface planning unavailable",failure));
            List<CompletableFuture<Site>> queries=cells.get().stream().map(this::decision).toList();
            return CompletableFuture.allOf(queries.toArray(CompletableFuture[]::new)).thenApply(done->{
                if(unique!=null && validator.overlapsSurface(unique,pieces))return true;
                for(var query:queries){Site site=query.getNow(null);if(site!=null && validator.overlapsSurface(site,pieces))return true;}
                return false;
            });
        });
    }
    /** null means this is not a managed relic placement. */
    public static Boolean placement(Object placement,ChunkGeneratorStructureState state,int chunkX,int chunkZ) {
        var runtime=STATES.get(state);if(runtime==null)return null;
        Family family=runtime.placements.get(placement);if(family==null)return null;
        if(runtime.isInactive())return false;
        Generation current=GENERATING.get();
        return current!=null && current.runtime==runtime && current.site!=null
                && current.site.candidate().chunkX()==chunkX && current.site.candidate().chunkZ()==chunkZ
                && family.id.equals(familyOf(current.site.asset()));
    }
    private static String familyOf(String asset){return asset.startsWith("titan_skull_") && !asset.equals("titan_skull_2")?"titan_skull":asset;}
    public static StructureStart generate(Structure structure,RandomState random) {
        Generation current=GENERATING.get();
        var runtime=current==null?RANDOM_STATES.get(random):current.runtime;
        if(runtime==null)return null;
        String asset=runtime.structures.get(structure);if(asset==null)return null;
        if(runtime.isInactive())return StructureStart.INVALID_START;
        if(current==null)return null;
        if(current.site==null || !current.site.asset().equals(asset))return StructureStart.INVALID_START;
        try {
            var start=runtime.validator.start(current.site);
            runtime.actor.execute(()->runtime.materialized++);
            return start;
        }catch(Exception error){
            runtime.fail(error);
            return StructureStart.INVALID_START;
        }
    }

    private static void publishTarget(MinecraftServer server) {
        var runtime=get(server.overworld());
        if(runtime==null || runtime.isSuspended() || !runtime.ready.isDone())return;
        var ledger=RelicGameplay.ledger(server);if(ledger==null)return;
        Site site=runtime.unique;
        Point target=site==null?null:new Point("minecraft:overworld",site.x(),site.surface(),site.z());
        Point previous=ledger.state.committedTarget;
        if(previous!=null && !previous.equals(target)) {
            if(!runtime.targetConflictLogged) {
                runtime.targetConflictLogged=true;
                LOG.error("Holding relic destination updates: gameplay ledger target {} conflicts with planning journal target {}",previous,target);
            }
            return;
        }
        boolean wasUnavailable=ledger.state.targetUnavailable;
        if(!Objects.equals(previous,target) || wasUnavailable!=runtime.unavailable) {
            ledger.state.committedTarget=target;ledger.state.targetUnavailable=runtime.unavailable;
            try {ledger.flush();}
            catch(RuntimeException error) {
                ledger.state.committedTarget=previous;ledger.state.targetUnavailable=wasUnavailable;
                runtime.fail(error);
            }
        }
    }

    public CompletableFuture<Site> locate(Predicate<Holder<Structure>> requested,BlockPos origin) {
        if(isSuspended()) {
            var saved=mapTargetHolder();
            if(saved!=null && requested.test(saved))return CompletableFuture.completedFuture(unique);
            return CompletableFuture.failedFuture(failure!=null?failure:new IllegalStateException(suspendedReason));
        }
        var result=new CompletableFuture<Site>();
        ready.whenComplete((ignored,error)->{
            if(error!=null){result.completeExceptionally(error);return;}
            actor.execute(()->{
                Site initial=unique!=null && requested.test(validator.holder(unique.asset()))?unique:null;
                var families=validator.repeatableFamilies(requested);
                if(families.isEmpty()){result.complete(initial);return;}
                List<Candidate> cells=new ArrayList<>();
                int radius=LOCATE_RADIUS;
                int margin=journal.state.policy.equals(LEGACY_POLICY)?0:LocationSearch.RADIUS;
                for(int x=Math.floorDiv(origin.getX()-radius-margin,planner.cellSize());x<=Math.floorDiv(origin.getX()+radius+margin,planner.cellSize());x++)
                    for(int z=Math.floorDiv(origin.getZ()-radius-margin,planner.cellSize());z<=Math.floorDiv(origin.getZ()+radius+margin,planner.cellSize());z++) {
                        Candidate c=planner.ordinaryCandidate(new Cell(x,z));
                        if(distance(c,origin.getX(),origin.getZ())<=radius+margin+2 && planner.mayMatch(c.ticket(),families))cells.add(c);
                    }
                cells.sort(Comparator.comparingDouble(c->distance(c,origin.getX(),origin.getZ())));
                locateSlice(cells,0,initial,requested,origin,result);
            });
        });return result;
    }
    private void locateSlice(List<Candidate> cells,int cursor,Site best,Predicate<Holder<Structure>> requested,BlockPos origin,CompletableFuture<Site> result) {
        if(result.isDone())return;
        if(failure!=null){result.completeExceptionally(failure);return;}
        try {
            long deadline=System.nanoTime()+2000000;
            for(int count=0;count<8 && cursor<cells.size();count++,cursor++) {
                Candidate c=cells.get(cursor);
                if(best!=null && locateLowerBound(c,origin)>Math.hypot((double)best.x()-origin.getX(),(double)best.z()-origin.getZ())+2)break;
                Site site=planner.plan(c.cell());
                if(site!=null && Math.hypot((double)site.x()-origin.getX(),(double)site.z()-origin.getZ())<=LOCATE_RADIUS
                        && requested.test(validator.holder(site.asset())) && (best==null
                        || Math.hypot((double)site.x()-origin.getX(),(double)site.z()-origin.getZ())<Math.hypot((double)best.x()-origin.getX(),(double)best.z()-origin.getZ())))best=site;
                if(System.nanoTime()>=deadline){cursor++;break;}
            }
            if(cursor>=cells.size() || best!=null && locateLowerBound(cells.get(cursor),origin)>Math.hypot((double)best.x()-origin.getX(),(double)best.z()-origin.getZ())+2)result.complete(best);
            else {int next=cursor;Site found=best;actor.schedule(()->locateSlice(cells,next,found,requested,origin,result),1,TimeUnit.MILLISECONDS);}
        }catch(Throwable error){result.completeExceptionally(error);fail(error);}
    }
    private double locateLowerBound(Candidate candidate,BlockPos origin) {
        return distance(candidate,origin.getX(),origin.getZ())-(journal.state.policy.equals(LEGACY_POLICY)?0:LocationSearch.RADIUS);
    }
    private Holder<Structure> mapTargetHolder() {
        return unique==null?null:level.registryAccess().lookupOrThrow(Registries.STRUCTURE)
                .get(ResourceKey.create(Registries.STRUCTURE,TerrainValidator.id(unique.asset()))).orElse(null);
    }
    public com.mojang.datafixers.util.Pair<BlockPos,Holder<Structure>> mapTarget(net.minecraft.core.HolderSet<Structure> requested) {
        Site site=unique;
        var holder=mapTargetHolder();
        if(site==null || holder==null || !requested.contains(holder))return null;
        return com.mojang.datafixers.util.Pair.of(new BlockPos(site.x(),site.surface(),site.z()),holder);
    }
    public String status() {
        var report=new LinkedHashMap<String,Object>();report.put("policy",journal==null?null:journal.state.policy);report.put("snapshot",journal==null?null:journal.state);
        report.put("pending",!ready.isDone());report.put("failure",failure==null?null:failure.toString());
        report.put("suspended",isSuspended());report.put("suspendedReason",suspendedReason);
        if(planner!=null) {
            report.put("opportunityQueries",planner.opportunities);report.put("terrainChecks",planner.terrainChecks);report.put("terrainRejected",planner.terrainRejected);
            report.put("spacingRejected",planner.spacingRejected);report.put("acceptedQueries",planner.acceptedQueries);report.put("materializedStartEvents",materialized);
            report.put("locationAttempts",planner.locationAttempts);
        }
        report.put("surfaceFilter",Map.of("enabled",!isSuspended() && surfacePolicy()!=null,"suppressed",surfaceSuppressed.sum(),"bootstrapPreserved",surfaceBootstrapSkipped.sum(),"oversizePreserved",surfaceOversizeSkipped.sum()));
        report.put("diagnostics",diagnostics());
        return new GsonBuilder().serializeNulls().create().toJson(report);
    }
    public Map<String,Long> diagnostics(){return validator==null || planner==null?Map.of():Map.of("biome",validator.biomeRejectedProbes.sum(),"terrain",validator.terrainRejectedProbes.sum(),"bounds",validator.boundsRejectedProbes.sum(),"distance",planner.spacingRejected);}
    @Override public void close() {
        synchronized(journalLock) {
            if(closed)return;
            closed=true;
        }
        var cancellation=new CancellationException("World stopping; pending planning will resume from its journal");
        ready.completeExceptionally(cancellation);
        synchronized(decisions){for(var future:decisions.values())future.completeExceptionally(cancellation);}
        synchronized(selections){for(var future:selections.values())future.completeExceptionally(cancellation);}
        actor.shutdown();
        try{if(!actor.awaitTermination(5,TimeUnit.SECONDS))actor.shutdownNow();}catch(InterruptedException interrupted){actor.shutdownNow();Thread.currentThread().interrupt();}
    }
    private void detach() {
        // Keep suppression available while the server drains its final chunk tasks.
        LEVELS.remove(level,this);STATES.remove(level.getChunkSource().getGeneratorState(),this);
        RANDOM_STATES.remove(level.getChunkSource().randomState(),this);
    }
}
