package warmap;

import net.minecraft.client.Minecraft;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.BiomeTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.*;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadType;

import java.util.*;
import java.util.concurrent.*;

/** Computes biomes and likely structure positions from the seed. */
public class SeedFinder {
    record Kind(String name, String icon, int color, int y, RandomSpreadStructurePlacement placement,
                List<TagKey<Biome>> tags) {}
    record Found(Kind kind, int x, int z) {}

    private static Kind kind(String name, String icon, int color, int y, int spacing, int sep, int salt,
                             boolean triangular, List<TagKey<Biome>> tags) {
        return new Kind(name, icon, color, y, new RandomSpreadStructurePlacement(spacing, sep,
                triangular ? RandomSpreadType.TRIANGULAR : RandomSpreadType.LINEAR, salt), tags);
    }

    static final List<Kind> KINDS = List.of(
        kind("Деревня", "Д", 0xFF3DBB52, 70, 34, 8, 10387312, false, List.of(
            BiomeTags.HAS_VILLAGE_PLAINS, BiomeTags.HAS_VILLAGE_DESERT, BiomeTags.HAS_VILLAGE_SAVANNA,
            BiomeTags.HAS_VILLAGE_SNOWY, BiomeTags.HAS_VILLAGE_TAIGA)),
        kind("Древний город (Варден)", "В", 0xFF1BA3B5, -51, 24, 8, 20083232, false, List.of(BiomeTags.HAS_ANCIENT_CITY)),
        kind("Камеры испытаний", "К", 0xFFD9822B, -30, 34, 12, 94251327, false, List.of(BiomeTags.HAS_TRIAL_CHAMBERS)),
        kind("Особняк", "О", 0xFF8B4A2B, 70, 80, 20, 10387319, true, List.of(BiomeTags.HAS_WOODLAND_MANSION)),
        kind("Подводная крепость", "М", 0xFF3B6FE0, 50, 32, 5, 10387313, true, List.of(BiomeTags.HAS_OCEAN_MONUMENT)),
        kind("Пирамида", "П", 0xFFE0C040, 70, 32, 8, 14357617, false, List.of(BiomeTags.HAS_DESERT_PYRAMID)),
        kind("Храм в джунглях", "Х", 0xFF2E7D32, 70, 32, 8, 14357619, false, List.of(BiomeTags.HAS_JUNGLE_TEMPLE)),
        kind("Хижина ведьмы", "Ж", 0xFF8E44AD, 70, 32, 8, 14357620, false, List.of(BiomeTags.HAS_SWAMP_HUT)),
        kind("Корабль", "С", 0xFFA0785A, 60, 24, 4, 165745295, false,
            List.of(BiomeTags.HAS_SHIPWRECK, BiomeTags.HAS_SHIPWRECK_BEACHED))
    );

    private final long seed;
    private final RandomState random;
    private final BiomeSource source;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "warmap-seed");
        t.setDaemon(true);
        return t;
    });
    private final Map<Long, Integer> colors = new ConcurrentHashMap<>();
    private final Set<Long> queuedColors = ConcurrentHashMap.newKeySet();
    private final Map<String, Optional<Found>> found = new ConcurrentHashMap<>();
    private final Set<String> queuedFound = ConcurrentHashMap.newKeySet();

    SeedFinder(long seed) {
        this.seed = seed;
        HolderLookup.Provider vanilla = VanillaRegistries.createLookup();
        var settings = vanilla.lookupOrThrow(Registries.NOISE_SETTINGS).getOrThrow(NoiseGeneratorSettings.OVERWORLD).value();
        random = RandomState.create(settings, vanilla.lookupOrThrow(Registries.NOISE), seed);
        source = MultiNoiseBiomeSource.createFromPreset(vanilla
                .lookupOrThrow(Registries.MULTI_NOISE_BIOME_SOURCE_PARAMETER_LIST)
                .getOrThrow(MultiNoiseBiomeSourceParameterLists.OVERWORLD));
    }

    private ResourceKey<Biome> biome(int x, int y, int z) {
        Holder<Biome> holder = source.getNoiseBiome(x >> 2, y >> 2, z >> 2, random.sampler());
        return holder.unwrapKey().orElse(Biomes.PLAINS);
    }

    /** Biome colour of a chunk, or 0 while it is still being computed. */
    int color(int cx, int cz) {
        long k = ChunkPos.asLong(cx, cz);
        Integer c = colors.get(k);
        if (c != null) return c;
        if (queuedColors.size() < 3000 && queuedColors.add(k)) {
            worker.execute(() -> {
                colors.put(k, colorOf(biome(cx * 16 + 8, 80, cz * 16 + 8).location().getPath()));
                queuedColors.remove(k);
            });
        }
        return 0;
    }

    private static int colorOf(String name) {
        if (name.contains("ocean")) return 0xFF23406E;
        if (name.contains("river")) return 0xFF35619A;
        if (name.contains("desert") || name.contains("beach")) return 0xFFB5A772;
        if (name.contains("badlands")) return 0xFF9C5A32;
        if (name.contains("snow") || name.contains("frozen") || name.contains("ice") || name.contains("peaks")) return 0xFFB8C4C8;
        if (name.contains("jungle")) return 0xFF2F6B22;
        if (name.contains("swamp")) return 0xFF45533A;
        if (name.contains("taiga")) return 0xFF33553F;
        if (name.contains("forest") || name.contains("grove")) return 0xFF365E2C;
        if (name.contains("savanna")) return 0xFF85803F;
        return 0xFF5A8040;
    }

    /** Structure in the region that holds this chunk, if already computed. Call on the render thread. */
    Found structure(Kind kind, int cx, int cz) {
        int spacing = kind.placement().spacing();
        int rx = Math.floorDiv(cx, spacing), rz = Math.floorDiv(cz, spacing);
        String k = kind.name() + rx + "," + rz;
        Optional<Found> cached = found.get(k);
        if (cached != null) return cached.orElse(null);
        var level = Minecraft.getInstance().level;
        if (level == null || queuedFound.size() > 1500 || !queuedFound.add(k)) return null;
        var biomes = level.registryAccess().registryOrThrow(Registries.BIOME);
        worker.execute(() -> {
            ChunkPos p = kind.placement().getPotentialStructureChunk(seed, rx * spacing, rz * spacing);
            int x = p.getMinBlockX() + 8, z = p.getMinBlockZ() + 8;
            var holder = biomes.getHolder(biome(x, kind.y(), z));
            boolean ok = holder.isPresent() && kind.tags().stream().anyMatch(t -> holder.get().is(t));
            found.put(k, ok ? Optional.of(new Found(kind, x, z)) : Optional.empty());
            queuedFound.remove(k);
        });
        return null;
    }

    void shutdown() { worker.shutdownNow(); }
}
