package de.relics;

import com.mojang.serialization.MapCodec;
import dev.worldgen.lithostitched.api.registry.LithostitchedRegistries;
import dev.worldgen.lithostitched.api.worldgen.placementcondition.PlacementCondition;
import net.fabricmc.api.ModInitializer;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;

/** Placement infrastructure only; no gameplay, ticks or changes to existing chunks. */
public final class RelicWorldgen implements ModInitializer {
    @Override
    @SuppressWarnings("unchecked")
    public void onInitialize() {
        de.relics.distribution.DistributionConfig.directory(net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir());
        de.relics.gameplay.RelicItems.initialize();
        de.relics.gameplay.RelicGameplay.initialize();
        de.relics.gameplay.NaturalInteriors.initialize();
        de.relics.distribution.DistributionRuntime.initialize();
        RelicProtection.initialize();
        Registry.register(BuiltInRegistries.STRUCTURE_PROCESSOR,
                Identifier.fromNamespaceAndPath("titan_relics", "terrain_support"), TerrainSupportProcessor.CODEC);
        var registry = (Registry<MapCodec<? extends PlacementCondition>>) BuiltInRegistries.REGISTRY
                .getValue(LithostitchedRegistries.PLACEMENT_CONDITION_TYPE.identifier());
        if (registry == null) {
            throw new IllegalStateException("Lithostitched placement registry is unavailable");
        }
        Registry.register(registry, Identifier.fromNamespaceAndPath("titan_relics", "separated"),
                SeparatedPlacementCondition.CODEC);
        Registry.register(registry, Identifier.fromNamespaceAndPath("titan_relics", "all_grid"),
                AllGridPlacementCondition.CODEC);
        Registry.register(registry, Identifier.fromNamespaceAndPath("titan_relics", "dry_land"),
                DryLandPlacementCondition.CODEC);
    }
}
