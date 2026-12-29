package warmap;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.fml.loading.FMLPaths;

import java.io.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Properties;

/** Explored terrain, seed and waypoint of the current world and dimension. */
public class MapData {
    final Map<Long, int[]> chunks = new HashMap<>();
    SeedFinder finder;
    Long seed;
    boolean wayOn;
    double wayX, wayZ;
    String wayName = "Метка";
    private Path dir;
    private String key = "", dim = "";
    private int scanIndex;

    boolean hasWaypoint() { return wayOn; }

    void open(Minecraft mc) {
        var server = mc.getSingleplayerServer();
        String world = server != null ? "sp_" + server.getWorldData().getLevelName()
                : mc.getCurrentServer() != null ? "mp_" + mc.getCurrentServer().ip : "unknown";
        world = world.replaceAll("[^\\p{L}\\p{N}._-]", "_");
        String newDim = mc.level.dimension().location().getPath();
        String newKey = world + "/" + newDim;
        if (newKey.equals(key)) return;
        close();
        key = newKey;
        dim = newDim;
        dir = FMLPaths.CONFIGDIR.get().resolve("warmap").resolve(world);
        load();
        if (server != null) seed = server.getWorldData().worldGenOptions().seed();
        makeFinder();
    }

    void setSeed(String text) {
        text = text.trim();
        if (text.isEmpty()) return;
        try { seed = Long.parseLong(text); }
        catch (NumberFormatException e) { seed = (long) text.hashCode(); }
        makeFinder();
        save();
    }

    private void makeFinder() {
        if (finder != null) finder.shutdown();
        finder = seed != null && dim.equals("overworld") ? new SeedFinder(seed) : null;
    }

    void setWaypoint(double x, double z, String name) {
        wayOn = true; wayX = x; wayZ = z; wayName = name; save();
    }

    void clearWaypoint() { wayOn = false; save(); }

    /** Records a few loaded chunks around the player each call. */
    void scan(Minecraft mc) {
        Level level = mc.level;
        if (level.dimensionType().hasCeiling()) return;
        int r = mc.options.getEffectiveRenderDistance();
        int side = r * 2 + 1;
        var pos = new BlockPos.MutableBlockPos();
        for (int n = 0; n < 6; n++) {
            scanIndex = (scanIndex + 1) % (side * side);
            int cx = mc.player.chunkPosition().x + scanIndex % side - r;
            int cz = mc.player.chunkPosition().z + scanIndex / side - r;
            if (level.getChunkSource().getChunk(cx, cz, ChunkStatus.FULL, false) == null) continue;
            int[] colors = new int[16];
            for (int i = 0; i < 16; i++) {
                int x = cx * 16 + (i % 4) * 4 + 1, z = cz * 16 + (i / 4) * 4 + 1;
                int y = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1;
                pos.set(x, y, z);
                int rgb = level.getBlockState(pos).getMapColor(level, pos).col;
                int north = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z - 1) - 1;
                float shade = y > north ? 1.15f : y < north ? 0.8f : 1f;
                colors[i] = 0xFF000000 | shade(rgb, shade);
            }
            chunks.put(ChunkPos.asLong(cx, cz), colors);
        }
    }

    private static int shade(int rgb, float s) {
        int r = Math.min(255, (int) ((rgb >> 16 & 255) * s));
        int g = Math.min(255, (int) ((rgb >> 8 & 255) * s));
        int b = Math.min(255, (int) ((rgb & 255) * s));
        return r << 16 | g << 8 | b;
    }

    private void load() {
        try {
            Path map = dir.resolve(dim + ".bin");
            if (Files.exists(map)) {
                try (var in = new DataInputStream(new BufferedInputStream(Files.newInputStream(map)))) {
                    int count = in.readInt();
                    for (int i = 0; i < count; i++) {
                        long k = in.readLong();
                        int[] c = new int[16];
                        for (int j = 0; j < 16; j++) c[j] = in.readInt();
                        chunks.put(k, c);
                    }
                }
            }
            var p = new Properties();
            Path file = dir.resolve(dim + ".properties");
            if (Files.exists(file)) {
                try (var in = Files.newBufferedReader(file)) { p.load(in); }
            }
            if (p.containsKey("seed")) seed = Long.parseLong(p.getProperty("seed"));
            if (p.containsKey("x")) {
                wayOn = true;
                wayX = Double.parseDouble(p.getProperty("x"));
                wayZ = Double.parseDouble(p.getProperty("z"));
                wayName = p.getProperty("name", "Метка");
            }
        } catch (IOException | NumberFormatException e) {
            e.printStackTrace();
        }
    }

    void save() {
        if (dir == null) return;
        try {
            Files.createDirectories(dir);
            try (var out = new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(dir.resolve(dim + ".bin"))))) {
                out.writeInt(chunks.size());
                for (var e : chunks.entrySet()) {
                    out.writeLong(e.getKey());
                    for (int c : e.getValue()) out.writeInt(c);
                }
            }
            var p = new Properties();
            if (seed != null) p.setProperty("seed", seed.toString());
            if (wayOn) {
                p.setProperty("x", String.valueOf(wayX));
                p.setProperty("z", String.valueOf(wayZ));
                p.setProperty("name", wayName);
            }
            try (var out = Files.newBufferedWriter(dir.resolve(dim + ".properties"))) { p.store(out, "warmap"); }
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    void close() {
        if (dir == null) return;
        save();
        if (finder != null) finder.shutdown();
        finder = null;
        chunks.clear();
        seed = null;
        wayOn = false;
        dir = null;
        key = "";
    }
}
