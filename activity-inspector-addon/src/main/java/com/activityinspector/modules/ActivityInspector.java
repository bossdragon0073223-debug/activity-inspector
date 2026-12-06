package com.activityinspector.modules;

import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.events.world.ChunkDataEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.renderer.ShapeMode;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Categories;
import meteordevelopment.meteorclient.utils.render.color.Color;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;
import meteordevelopment.meteorclient.utils.network.MeteorExecutor;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.chunk.WorldChunk;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Activity Inspector
 * 1) Activity debug: flags a chunk with a yellow circle (plus rising particles)
 *    as soon as another player is underground, below the deepslate line.
 * 2) Spawner debug: scans every chunk below Y=0 the moment its data arrives from
 *    the server and remembers spawners, so they stay marked after the chunk unloads.
 * It only reads data the server actually sends to your client.
 */
public class ActivityInspector extends Module {
    private final SettingGroup sg = settings.getDefaultGroup();
    private final SettingGroup sgSpawner = settings.createGroup("Spawners");

    private final Setting<Integer> maxPlayerY = sg.add(new IntSetting.Builder()
        .name("max-player-y").description("A player counts when standing below this Y level (0 = deepslate layer).")
        .defaultValue(0).min(-64).sliderRange(-64, 64).build());

    private final Setting<Boolean> requireBlocks = sg.add(new BoolSetting.Builder()
        .name("require-blocks").description("Also require player-made blocks in the chunk (fewer false flags).")
        .defaultValue(false).build());

    private final Setting<Integer> threshold = sg.add(new IntSetting.Builder()
        .name("block-threshold").description("Player-made blocks needed when require-blocks is on.")
        .defaultValue(6).min(1).sliderMax(50).build());

    private final Setting<Integer> playerMargin = sg.add(new IntSetting.Builder()
        .name("player-margin").description("With require-blocks: blocks outside the chunk edge where a player still counts.")
        .defaultValue(4).min(0).sliderMax(16).build());

    private final Setting<Integer> maxDistance = sg.add(new IntSetting.Builder()
        .name("render-distance").description("Max distance in chunks to draw circles.")
        .defaultValue(32).min(4).sliderMax(128).build());

    private final Setting<SettingColor> color = sg.add(new ColorSetting.Builder()
        .name("color").defaultValue(new SettingColor(255, 220, 0, 255)).build());

    private final Setting<Boolean> particles = sg.add(new BoolSetting.Builder()
        .name("particles").description("Particles rise from the ground when a chunk appears.")
        .defaultValue(true).build());

    private final Setting<Boolean> detectSpawners = sgSpawner.add(new BoolSetting.Builder()
        .name("detect-spawners").description("Find and remember spawners below Y=0 in chunks the server sends.")
        .defaultValue(true).build());

    private final Setting<SettingColor> spawnerColor = sgSpawner.add(new ColorSetting.Builder()
        .name("spawner-color").defaultValue(new SettingColor(255, 90, 40, 255)).build());

    private record Live(long since, double y) {}

    // Player-made blocks that do not generate naturally in the deepslate layer.
    private static final Set<Block> ARTIFICIAL = Set.of(
        Blocks.TORCH, Blocks.WALL_TORCH, Blocks.LANTERN, Blocks.CHEST, Blocks.BARREL,
        Blocks.FURNACE, Blocks.CRAFTING_TABLE, Blocks.RAIL, Blocks.LADDER,
        Blocks.OAK_PLANKS, Blocks.OAK_SIGN, Blocks.WHITE_BED, Blocks.GLASS,
        Blocks.COBBLESTONE, Blocks.STONE_BRICKS, Blocks.HOPPER, Blocks.OBSIDIAN
    );

    private final Set<ChunkPos> flagged = ConcurrentHashMap.newKeySet();
    private final Map<ChunkPos, Live> active = new ConcurrentHashMap<>();
    private final Map<BlockPos, Long> spawners = new ConcurrentHashMap<>();

    public ActivityInspector() {
        super(Categories.World, "activity-inspector",
            "Marks chunks with a yellow circle when a player is underground and remembers spawners.");
    }

    @Override
    public void onDeactivate() {
        flagged.clear();
        active.clear();
        spawners.clear();
    }

    // ---- data for the HUD and the debug panel ----
    public int flaggedCount() { return flagged.size(); }
    public int liveCount() { return active.size(); }
    public int spawnerCount() { return spawners.size(); }

    /** Each entry: {chunkX, chunkZ, y} of a chunk with an underground player. */
    public List<int[]> liveEntries() {
        List<int[]> out = new ArrayList<>();
        for (Map.Entry<ChunkPos, Live> e : active.entrySet()) {
            out.add(new int[]{e.getKey().x, e.getKey().z, (int) e.getValue().y()});
        }
        return out;
    }

    public List<BlockPos> spawnerList() {
        return new ArrayList<>(spawners.keySet());
    }

    // ---- chunk scanning ----
    @EventHandler
    private void onChunkData(ChunkDataEvent event) {
        if (!requireBlocks.get() && !detectSpawners.get()) return;
        WorldChunk chunk = event.chunk();
        MeteorExecutor.execute(() -> scan(chunk));
    }

    private void scan(WorldChunk chunk) {
        if (mc.world == null) return;
        ChunkPos cp = chunk.getPos();
        int bottom = mc.world.getBottomY();
        int count = 0;
        List<BlockPos> foundSpawners = new ArrayList<>();
        BlockPos.Mutable pos = new BlockPos.Mutable();

        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                for (int y = bottom; y < 0; y++) {
                    pos.set(cp.getStartX() + x, y, cp.getStartZ() + z);
                    Block b = chunk.getBlockState(pos).getBlock();
                    if (b == Blocks.SPAWNER) foundSpawners.add(pos.toImmutable());
                    else if (ARTIFICIAL.contains(b)) count++;
                }
            }
        }

        // Replace what we knew about this chunk with the fresh result.
        spawners.keySet().removeIf(bp -> (bp.getX() >> 4) == cp.x && (bp.getZ() >> 4) == cp.z);
        if (detectSpawners.get()) {
            long now = System.currentTimeMillis();
            for (BlockPos bp : foundSpawners) spawners.put(bp, now);
        }

        if (count >= threshold.get()) flagged.add(cp);
        else flagged.remove(cp);
    }

    // ---- players underground ----
    @EventHandler
    private void onTick(TickEvent.Post event) {
        if (mc.world == null) return;
        long now = System.currentTimeMillis();
        Set<ChunkPos> current = new HashSet<>();

        for (PlayerEntity p : mc.world.getPlayers()) {
            if (p == mc.player) continue;
            if (p.getY() >= maxPlayerY.get()) continue; // must be underground

            if (requireBlocks.get()) {
                int m = playerMargin.get();
                int minCx = ((int) Math.floor(p.getX() - m)) >> 4;
                int maxCx = ((int) Math.floor(p.getX() + m)) >> 4;
                int minCz = ((int) Math.floor(p.getZ() - m)) >> 4;
                int maxCz = ((int) Math.floor(p.getZ() + m)) >> 4;
                for (int cx = minCx; cx <= maxCx; cx++) {
                    for (int cz = minCz; cz <= maxCz; cz++) {
                        ChunkPos cp = new ChunkPos(cx, cz);
                        if (flagged.contains(cp)) {
                            current.add(cp);
                            active.merge(cp, new Live(now, p.getY()), (old, nw) -> new Live(old.since(), nw.y()));
                        }
                    }
                }
            } else {
                ChunkPos cp = p.getChunkPos();
                current.add(cp);
                active.merge(cp, new Live(now, p.getY()), (old, nw) -> new Live(old.since(), nw.y()));
            }
        }

        active.keySet().removeIf(cp -> !current.contains(cp));

        if (!particles.get()) return;

        for (Map.Entry<ChunkPos, Live> e : active.entrySet()) {
            Live l = e.getValue();
            if (now - l.since() > 1500) continue;
            double cx = e.getKey().getCenterX() + 0.5;
            double cz = e.getKey().getCenterZ() + 0.5;
            for (int i = 0; i < 6; i++) {
                double a = Math.random() * Math.PI * 2;
                double r = Math.random() * 8;
                // If your mappings use addParticle instead, swap the method name.
                mc.world.addParticleClient(ParticleTypes.END_ROD,
                    cx + Math.cos(a) * r, l.y() + 0.1, cz + Math.sin(a) * r,
                    0, 0.04 + Math.random() * 0.04, 0);
            }
        }
    }

    // ---- rendering ----
    @EventHandler
    private void onRender(Render3DEvent event) {
        if (mc.player == null || mc.world == null) return;
        long now = System.currentTimeMillis();
        double maxDist = maxDistance.get() * 16.0;
        SettingColor c = color.get();

        for (Map.Entry<ChunkPos, Live> e : active.entrySet()) {
            ChunkPos cp = e.getKey();
            double cx = cp.getCenterX() + 0.5;
            double cz = cp.getCenterZ() + 0.5;
            if (mc.player.squaredDistanceTo(cx, mc.player.getY(), cz) > maxDist * maxDist) continue;

            Live l = e.getValue();
            double grow = Math.min(1.0, (now - l.since()) / 1000.0);
            double radius = 8.0 * grow;
            double y = l.y() + 0.05;

            for (int ring = 1; ring <= 4; ring++) {
                double r = radius * ring / 4.0;
                Color rc = new Color(c.r, c.g, c.b, ring == 4 ? 255 : 70);
                drawRing(event, cx, y, cz, r, rc);
            }
        }

        if (!detectSpawners.get()) return;
        SettingColor sc = spawnerColor.get();
        Color side = new Color(sc.r, sc.g, sc.b, 60);
        Color line = new Color(sc.r, sc.g, sc.b, 255);
        for (BlockPos bp : spawners.keySet()) {
            if (mc.player.squaredDistanceTo(bp.getX() + 0.5, bp.getY() + 0.5, bp.getZ() + 0.5) > maxDist * maxDist) continue;
            event.renderer.box(bp, side, line, ShapeMode.Both, 0);
            drawRing(event, bp.getX() + 0.5, bp.getY() + 0.05, bp.getZ() + 0.5, 2.0, line);
        }
    }

    private void drawRing(Render3DEvent event, double cx, double y, double cz, double r, Color col) {
        int segments = 48;
        double px = cx + r, pz = cz;
        for (int i = 1; i <= segments; i++) {
            double a = (Math.PI * 2 * i) / segments;
            double nx = cx + Math.cos(a) * r;
            double nz = cz + Math.sin(a) * r;
            event.renderer.line(px, y, pz, nx, y, nz, col);
            px = nx;
            pz = nz;
        }
    }
}
