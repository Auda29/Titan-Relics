package de.relics.distribution;

import com.google.gson.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import org.slf4j.LoggerFactory;

/** Optional evidence for diagnosing drift and comparing released full signatures. */
public final class PlanningProvenance {
    public static final String FILE="data/titan_relics_planning_environment_v1.json";
    private static final org.slf4j.Logger LOG=LoggerFactory.getLogger("titan_relics/distribution");
    public enum Match { EXACT, RELEVANT_EQUIVALENT, DIFFERENT }
    private PlanningProvenance() { }

    public static Match compare(Path root,DistributionJournal.State state,JsonObject current) {
        String canonical=PlanningFingerprint.hash(current);
        String hash=state.fingerprintFormat==0?DistributionJournal.hash(current.toString()):canonical;
        if(state.fingerprint.equals(hash))return Match.EXACT;

        JsonObject saved=read(root.resolve(FILE),state);
        if(state.fingerprintFormat==0) {
            boolean approved=PlanningFingerprint.legacyMatches(state.fingerprint,hash,canonical,
                    System.getProperty(PlanningFingerprint.RECOVERY_PROPERTY,""));
            if(approved && (saved==null || PlanningFingerprint.hash(saved).equals(canonical)))return Match.EXACT;
        }
        if(saved!=null) {
            var oldRelevant=PlanningSignature.relevantProjection(saved);
            var newRelevant=PlanningSignature.relevantProjection(current);
            var differences=PlanningSignature.differingSections(oldRelevant,newRelevant);
            if(state.fingerprintFormat>=1 && PlanningFingerprint.hash(oldRelevant).equals(PlanningFingerprint.hash(newRelevant)))return Match.RELEVANT_EQUIVALENT;
            LOG.warn("Frozen relic planning signature differs in sections {}",
                    differences.isEmpty()?PlanningSignature.differingSections(saved,current):differences);
        }
        return Match.DIFFERENT;
    }

    private static JsonObject read(Path file,DistributionJournal.State state) {
        try {
            JsonObject evidence=JsonParser.parseString(Files.readString(file)).getAsJsonObject();
            JsonObject signature=evidence.getAsJsonObject("signature");
            if(signature==null)throw new IllegalStateException("Missing saved planning signature");
            String canonical=PlanningFingerprint.hash(signature);
            String raw=DistributionJournal.hash(signature.toString());
            String recorded=evidence.get("fingerprint").getAsString();
            // Released canonical journals could retain evidence written before migration.
            if(evidence.get("version").getAsInt()!=1 || !state.fingerprint.equals(state.fingerprintFormat==0?raw:canonical)
                    || !(recorded.equals(canonical) || recorded.equals(raw)))
                throw new IllegalStateException("Environment evidence does not match the saved plan");
            PlanningSignature.relevantProjection(signature);
            return signature;
        } catch(NoSuchFileException missing) {
            return null;
        } catch(Exception error) {
            LOG.warn("Ignoring unreadable relic planning evidence at {}",file,error);
            return null;
        }
    }

    /** Called after runtime validation. Never replace existing evidence or record a nonmatching environment. */
    public static void remember(Path root,DistributionJournal.State state,JsonObject signature) {
        Path file=root.resolve(FILE);
        Path temporary=null;
        try {
            if(!Files.notExists(file,LinkOption.NOFOLLOW_LINKS)){read(file,state);return;}
            String hash=state.fingerprintFormat==0?DistributionJournal.hash(signature.toString()):PlanningFingerprint.hash(signature);
            if(!state.fingerprint.equals(hash))return;
            JsonObject evidence=new JsonObject();evidence.addProperty("version",1);evidence.addProperty("fingerprint",hash);
            evidence.add("signature",signature);
            Files.createDirectories(file.getParent());
            temporary=Files.createTempFile(file.getParent(),"titan_relics-environment-",".pending");
            Files.writeString(temporary,evidence.toString(),StandardCharsets.UTF_8);
            Files.move(temporary,file,StandardCopyOption.ATOMIC_MOVE);
        }catch(Exception error){LOG.warn("Cannot store optional relic planning evidence at {}",file,error);}
        finally {if(temporary!=null)try{Files.deleteIfExists(temporary);}catch(java.io.IOException ignored){}}
    }
}
