package com.activityinspector;

import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.particle.ParticleEffect;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.Heightmap;
import net.minecraft.world.chunk.WorldChunk;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Activity debug: a chunk is marked yellow while another player is underground.
 * Spawner debug: every chunk below Y=0 is scanned when its data arrives and
 * chunks with spawners are remembered (red), even after they unload.
 * Only data the server sends to your client is used.
 */
public final class Inspector {
    public record Live(long since, double y, double surface) {}

    // Player-made blocks that do not generate naturally in the deepslate layer.
    private static final Set<Block> ARTIFICIAL = Set.of(
        Blocks.TORCH, Blocks.WALL_TORCH, Blocks.LANTERN, Blocks.CHEST, Blocks.BARREL,
        Blocks.FURNACE, Blocks.CRAFTING_TABLE, Blocks.RAIL, Blocks.LADDER,
        Blocks.OAK_PLANKS, Blocks.OAK_SIGN, Blocks.WHITE_BED, Blocks.GLASS,
        Blocks.COBBLESTONE, Blocks.STONE_BRICKS, Blocks.HOPPER, Blocks.OBSIDIAN
    );

    public static final Set<ChunkPos> flagged = ConcurrentHashMap.newKeySet();
    public static final Map<ChunkPos, Live> active = new ConcurrentHashMap<>();
    public static final Map<ChunkPos, Live> spawnerChunks = new ConcurrentHashMap<>();
    public static final Map<BlockPos, Long> spawners = new ConcurrentHashMap<>();

    private static final ExecutorService EXEC = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "activity-inspector-scan");
        t.setDaemon(true);
        return t;
    });

    private Inspector() {}

    public static void clear() {
        flagged.clear();
        active.clear();
        spawnerChunks.clear();
        spawners.clear();
    }

    public static List<BlockPos> spawnerList() {
        return new ArrayList<>(spawners.keySet());
    }

    // Highest ground in the middle of a chunk (samples a few columns so hills do not bury the marker).
    private static int surface(WorldChunk chunk, int fallback) {
        try {
            Heightmap hm = chunk.getHeightmap(Heightmap.Type.MOTION_BLOCKING);
            int best = Integer.MIN_VALUE;
            for (int[] p : new int[][]{{8, 8}, {4, 4}, {12, 4}, {4, 12}, {12, 12}}) {
                best = Math.max(best, hm.get(p[0], p[1]));
            }
            return best <= fallback ? fallback : best;
        } catch (Exception e) {
            return fallback;
        }
    }

    private static double surfaceFor(MinecraftClient mc, ChunkPos cp, double fallback) {
        WorldChunk wc = mc.world.getChunkManager().getWorldChunk(cp.x, cp.z);
        return wc != null ? surface(wc, (int) fallback) : fallback;
    }

    // ---- chunk scanning (runs when the chunk arrives from the server) ----
    public static void onChunkLoad(ClientWorld world, WorldChunk chunk) {
        if (!Config.enabled) return;
        // Spawners are block entities, so this only looks at a handful of blocks: cheap, no lag.
        if (Config.detectSpawners) findSpawners(chunk);
        // The heavy block counting only runs when "require blocks" is on, and off the main thread.
        if (Config.requireBlocks) EXEC.execute(() -> countBlocks(world, chunk));
    }

    private static void findSpawners(WorldChunk chunk) {
        ChunkPos cp = chunk.getPos();
        List<BlockPos> found = new ArrayList<>();
        for (BlockPos bp : chunk.getBlockEntities().keySet()) {
            Block b = chunk.getBlockState(bp).getBlock();
            if (b == Blocks.SPAWNER || b == Blocks.TRIAL_SPAWNER) found.add(bp.toImmutable());
        }

        spawners.keySet().removeIf(bp -> (bp.getX() >> 4) == cp.x && (bp.getZ() >> 4) == cp.z);
        if (found.isEmpty()) {
            spawnerChunks.remove(cp);
            return;
        }
        long now = System.currentTimeMillis();
        double ySum = 0;
        for (BlockPos bp : found) {
            spawners.put(bp, now);
            ySum += bp.getY();
        }
        double yAvg = ySum / found.size();
        double surf = surface(chunk, 63);
        spawnerChunks.merge(cp, new Live(now, yAvg, surf), (o, n) -> new Live(o.since(), n.y(), n.surface()));
    }

    private static void countBlocks(ClientWorld world, WorldChunk chunk) {
        ChunkPos cp = chunk.getPos();
        int bottom = world.getBottomY();
        int count = 0;
        BlockPos.Mutable pos = new BlockPos.Mutable();

        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                for (int y = bottom; y < 0; y++) {
                    pos.set(cp.getStartX() + x, y, cp.getStartZ() + z);
                    if (ARTIFICIAL.contains(chunk.getBlockState(pos).getBlock())) count++;
                }
            }
        }

        if (count >= Config.blockThreshold) flagged.add(cp);
        else flagged.remove(cp);
    }

    // ---- players underground + particles (every client tick) ----
    public static void tick(MinecraftClient mc) {
        if (mc.world == null || mc.player == null) return;
        if (!Config.enabled) {
            if (!active.isEmpty() || !spawnerChunks.isEmpty()) clear();
            return;
        }

        long now = System.currentTimeMillis();
        Set<ChunkPos> current = new HashSet<>();

        for (PlayerEntity p : mc.world.getPlayers()) {
            if (p == mc.player) continue;
            if (p.getY() >= Config.maxPlayerY) continue; // must be underground

            if (Config.requireBlocks) {
                int m = Config.playerMargin;
                int minCx = ((int) Math.floor(p.getX() - m)) >> 4;
                int maxCx = ((int) Math.floor(p.getX() + m)) >> 4;
                int minCz = ((int) Math.floor(p.getZ() - m)) >> 4;
                int maxCz = ((int) Math.floor(p.getZ() + m)) >> 4;
                for (int cx = minCx; cx <= maxCx; cx++) {
                    for (int cz = minCz; cz <= maxCz; cz++) {
                        ChunkPos cp = new ChunkPos(cx, cz);
                        if (flagged.contains(cp)) {
                            current.add(cp);
                            active.merge(cp, new Live(now, p.getY(), surfaceFor(mc, cp, p.getY())),
                                (o, n) -> new Live(o.since(), n.y(), n.surface()));
                        }
                    }
                }
            } else {
                ChunkPos cp = p.getChunkPos();
                current.add(cp);
                active.merge(cp, new Live(now, p.getY(), surfaceFor(mc, cp, p.getY())),
                    (o, n) -> new Live(o.since(), n.y(), n.surface()));
            }
        }
        active.keySet().removeIf(cp -> !current.contains(cp));

        if (!Config.particles) return;
        for (Map.Entry<ChunkPos, Live> e : active.entrySet()) {
            particles(mc, ParticleTypes.END_ROD, e.getKey(), e.getValue(), now);
        }
        if (Config.detectSpawners) {
            for (Map.Entry<ChunkPos, Live> e : spawnerChunks.entrySet()) {
                particles(mc, ParticleTypes.FLAME, e.getKey(), e.getValue(), now);
            }
        }
    }

    // Particles rise from the ground for 1.5 seconds after a marker appears.
    private static void particles(MinecraftClient mc, ParticleEffect type, ChunkPos cp, Live l, long now) {
        if (now - l.since() > 1500) return;
        double cx = cp.getCenterX() + 0.5;
        double cz = cp.getCenterZ() + 0.5;
        for (int i = 0; i < 6; i++) {
            double a = Math.random() * Math.PI * 2;
            double r = Math.random() * 8;
            // If your mappings use addParticle instead, swap the method name.
            mc.world.addParticleClient(type,
                cx + Math.cos(a) * r, l.surface() + 0.1, cz + Math.sin(a) * r,
                0, 0.04 + Math.random() * 0.04, 0);
        }
    }
}
