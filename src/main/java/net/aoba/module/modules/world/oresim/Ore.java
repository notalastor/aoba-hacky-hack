/*
 * Port of OreSim from Meteor Rejects (AntiCope). GPL-3.0.
 */
package net.aoba.module.modules.world.oresim;

import java.util.*;
import net.aoba.mixin.CountPlacementAccessor;
import net.aoba.mixin.HeightRangePlacementAccessor;
import net.aoba.mixin.RarityFilterAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.HolderSet;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.data.worldgen.placement.OrePlacements;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.valueproviders.ConstantInt;
import net.minecraft.util.valueproviders.IntProvider;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.FeatureSorter;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.WorldGenerationContext;
import net.minecraft.world.level.levelgen.feature.AbstractOreFeature;
import net.minecraft.world.level.levelgen.feature.ScatteredOreFeature;
import net.minecraft.world.level.levelgen.heightproviders.HeightProvider;
import net.minecraft.world.level.levelgen.placement.CountPlacement;
import net.minecraft.world.level.levelgen.placement.HeightRangePlacement;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import net.minecraft.world.level.levelgen.placement.PlacementModifier;
import net.minecraft.world.level.levelgen.placement.RarityFilter;
import net.minecraft.world.level.levelgen.presets.WorldPresets;

/** One vanilla ore feature: where the world generator puts it. */
final class Ore {

    static Map<ResourceKey<Biome>, List<Ore>> getRegistry(ResourceKey<Level> dimension) {
        if (Minecraft.getInstance().level == null) {
            return Collections.emptyMap();
        }

        HolderLookup.Provider registry = VanillaRegistries.createWorldLookup();
        HolderLookup.RegistryLookup<PlacedFeature> features = registry.lookupOrThrow(Registries.PLACED_FEATURE);
        var reg = registry.lookupOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.NORMAL).value().createWorldDimensions().dimensions();

        var dim = reg.get(dimension == Level.NETHER ? LevelStem.NETHER
                : dimension == Level.END ? LevelStem.END : LevelStem.OVERWORLD);
        if (dim == null) {
            return Collections.emptyMap();
        }

        ChunkGenerator generator = dim.generator();
        var biomes = generator.getBiomeSource().possibleBiomes();
        var biomes1 = biomes.stream().toList();

        List<FeatureSorter.StepFeatureData> indexer = FeatureSorter.buildFeaturesPerStep(
                biomes1, biomeEntry -> biomeEntry.value().getGenerationSettings().features(), true
        );

        int undergroundOresStep = GenerationStep.Decoration.UNDERGROUND_ORES.ordinal();
        int undergroundDecorationStep = GenerationStep.Decoration.UNDERGROUND_DECORATION.ordinal();

        Map<PlacedFeature, Ore> featureToOre = new HashMap<>();
        registerOre(featureToOre, indexer, features, generator, OrePlacements.ORE_COAL_LOWER, undergroundOresStep, OreType.COAL);
        registerOre(featureToOre, indexer, features, generator, OrePlacements.ORE_COAL_UPPER, undergroundOresStep, OreType.COAL);
        registerOre(featureToOre, indexer, features, generator, OrePlacements.ORE_IRON_MIDDLE, undergroundOresStep, OreType.IRON);
        registerOre(featureToOre, indexer, features, generator, OrePlacements.ORE_IRON_SMALL, undergroundOresStep, OreType.IRON);
        registerOre(featureToOre, indexer, features, generator, OrePlacements.ORE_IRON_UPPER, undergroundOresStep, OreType.IRON);
        registerOre(featureToOre, indexer, features, generator, OrePlacements.ORE_GOLD, undergroundOresStep, OreType.GOLD);
        registerOre(featureToOre, indexer, features, generator, OrePlacements.ORE_GOLD_LOWER, undergroundOresStep, OreType.GOLD);
        registerOre(featureToOre, indexer, features, generator, OrePlacements.ORE_GOLD_EXTRA, undergroundOresStep, OreType.GOLD);
        registerOre(featureToOre, indexer, features, generator, OrePlacements.ORE_GOLD_NETHER, undergroundDecorationStep, OreType.GOLD);
        registerOre(featureToOre, indexer, features, generator, OrePlacements.ORE_GOLD_DELTAS, undergroundDecorationStep, OreType.GOLD);
        registerOre(featureToOre, indexer, features, generator, OrePlacements.ORE_REDSTONE, undergroundOresStep, OreType.REDSTONE);
        registerOre(featureToOre, indexer, features, generator, OrePlacements.ORE_REDSTONE_LOWER, undergroundOresStep, OreType.REDSTONE);
        registerOre(featureToOre, indexer, features, generator, OrePlacements.ORE_DIAMOND, undergroundOresStep, OreType.DIAMOND);
        registerOre(featureToOre, indexer, features, generator, OrePlacements.ORE_DIAMOND_BURIED, undergroundOresStep, OreType.DIAMOND);
        registerOre(featureToOre, indexer, features, generator, OrePlacements.ORE_DIAMOND_LARGE, undergroundOresStep, OreType.DIAMOND);
        registerOre(featureToOre, indexer, features, generator, OrePlacements.ORE_DIAMOND_MEDIUM, undergroundOresStep, OreType.DIAMOND);
        registerOre(featureToOre, indexer, features, generator, OrePlacements.ORE_LAPIS, undergroundOresStep, OreType.LAPIS);
        registerOre(featureToOre, indexer, features, generator, OrePlacements.ORE_LAPIS_BURIED, undergroundOresStep, OreType.LAPIS);
        registerOre(featureToOre, indexer, features, generator, OrePlacements.ORE_COPPER, undergroundOresStep, OreType.COPPER);
        registerOre(featureToOre, indexer, features, generator, OrePlacements.ORE_COPPER_LARGE, undergroundOresStep, OreType.COPPER);
        registerOre(featureToOre, indexer, features, generator, OrePlacements.ORE_EMERALD, undergroundOresStep, OreType.EMERALD);
        registerOre(featureToOre, indexer, features, generator, OrePlacements.ORE_QUARTZ_NETHER, undergroundDecorationStep, OreType.QUARTZ);
        registerOre(featureToOre, indexer, features, generator, OrePlacements.ORE_QUARTZ_DELTAS, undergroundDecorationStep, OreType.QUARTZ);
        registerOre(featureToOre, indexer, features, generator, OrePlacements.ORE_ANCIENT_DEBRIS_SMALL, undergroundDecorationStep, OreType.DEBRIS);
        registerOre(featureToOre, indexer, features, generator, OrePlacements.ORE_ANCIENT_DEBRIS_LARGE, undergroundDecorationStep, OreType.DEBRIS);

        Map<ResourceKey<Biome>, List<Ore>> biomeOreMap = new HashMap<>();

        biomes1.forEach(biome -> {
            biome.unwrapKey().ifPresent(biomeKey -> {
                List<Ore> ores = new ArrayList<>();
                biome.value().getGenerationSettings().features().stream()
                        .flatMap(HolderSet::stream)
                        .map(Holder::value)
                        .filter(featureToOre::containsKey)
                        .forEach(feature -> ores.add(featureToOre.get(feature)));
                biomeOreMap.put(biomeKey, ores);
            });
        });
        return biomeOreMap;
    }

    private static void registerOre(
            Map<PlacedFeature, Ore> map,
            List<FeatureSorter.StepFeatureData> indexer,
            HolderLookup.RegistryLookup<PlacedFeature> oreRegistry,
            ChunkGenerator generator,
            ResourceKey<PlacedFeature> oreKey,
            int genStep,
            OreType type
    ) {
        if (genStep < 0 || genStep >= indexer.size()) return;

        var orePlacement = oreRegistry.getOrThrow(oreKey).value();
        int index = indexer.get(genStep).indexMapping().applyAsInt(orePlacement);
        if (index < 0) return;

        map.put(orePlacement, new Ore(orePlacement, generator, genStep, index, type));
    }

    final int step;
    final int index;
    final OreType type;
    IntProvider count = ConstantInt.of(1);
    HeightProvider heightProvider;
    WorldGenerationContext heightContext;
    float rarity = 1;
    float discardOnAirChance;
    int size;
    boolean scattered;

    private Ore(PlacedFeature feature, ChunkGenerator generator, int step, int index, OreType type) {
        this.step = step;
        this.index = index;
        this.type = type;
        int bottom = Minecraft.getInstance().level.getMinY();
        int height = Minecraft.getInstance().level.dimensionType().logicalHeight();
        this.heightContext = new WorldGenerationContext(generator, LevelHeightAccessor.create(bottom, height));

        for (PlacementModifier modifier : feature.placement()) {
            if (modifier instanceof CountPlacement) {
                this.count = ((CountPlacementAccessor) modifier).getCount();

            } else if (modifier instanceof HeightRangePlacement) {
                this.heightProvider = ((HeightRangePlacementAccessor) modifier).getHeight();

            } else if (modifier instanceof RarityFilter) {
                this.rarity = ((RarityFilterAccessor) modifier).getChance();
            }
        }

        if (feature.feature().value() instanceof AbstractOreFeature oreFeature) {
            this.discardOnAirChance = oreFeature.discardChanceOnAirExposure();
            this.size = oreFeature.size();
        } else {
            throw new IllegalStateException("feature for " + feature + " is not an ore feature");
        }

        if (feature.feature().value() instanceof ScatteredOreFeature) {
            this.scattered = true;
        }
    }
}
