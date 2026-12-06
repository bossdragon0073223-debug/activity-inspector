package com.activityinspector.modules;

import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.events.world.ChunkDataEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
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

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Activity Inspector
 * Scans chunks below Y=0 (deepslate layer) for player-made blocks.
 * A flagged chunk only shows its yellow circle (plus rising particles) while
 * another player is inside it or within a few blocks of its edge. Results are cached, so a flagged chunk stays
 * visible even after the client unloads it.
 */
public class ActivityInspector extends Module {
    private final SettingGroup sg = settings.getDefaultGroup();

    private final Setting<Integer> threshold = sg.add(new IntSetting.Builder()
        .name("threshold").description("Player-made blocks needed to flag a chunk.")
        .defaultValue(6).min(1).sliderMax(50).build());

    private final Setting<Integer> maxDistance = sg.add(new IntSetting.Builder()
        .name("render-distance").description("Max distance in chunks to draw circles.")
        .defaultValue(32).min(4).sliderMax(128).build());

    private final Setting<SettingColor> color = sg.add(new ColorSetting.Builder()
        .name("color").defaultValue(new SettingColor(255, 220, 0, 255)).build());

    private final Setting<Integer> playerMargin = sg.add(new IntSetting.Builder()
        .name("player-margin").description("Blocks outside the chunk edge where a player still counts.")
        .defaultValue(4).min(0).sliderMax(16).build());

    private final Setting<Boolean> particles = sg.add(new BoolSetting.Builder()
        .name("particles").description("Particles rise from the ground when a chunk appears.")
        .defaultValue(true).build());

    private final Setting<Boolean> keepUnloaded = sg.add(new BoolSetting.Builder()
        .name("keep-unloaded").description("Keep showing chunks after the client unloads them.")
        .defaultValue(true).build());

    private record Hit(int score, int y, long foundAt) {}

    // Player-made blocks that do not generate naturally in the deepslate layer.
    private static final Set<Block> ARTIFICIAL = Set.of(
        Blocks.TORCH, Blocks.WALL_TORCH, Blocks.LANTERN, Blocks.CHEST, Blocks.BARREL,
        Blocks.FURNACE, Blocks.CRAFTING_TABLE, Blocks.RAIL, Blocks.LADDER,
        Blocks.OAK_PLANKS, Blocks.OAK_SIGN, Blocks.WHITE_BED, Blocks.GLASS,
        Blocks.COBBLESTONE, Blocks.STONE_BRICKS, Blocks.HOPPER, Blocks.OBSIDIAN
    );

    private final Map<ChunkPos, Hit> flagged = new ConcurrentHashMap<>();
    // Flagged chunks that currently contain another player -> time the player appeared.
    private final Map<ChunkPos, Long> active = new ConcurrentHashMap<>();

    public ActivityInspector() {
        super(Categories.World, "activity-inspector",
            "Marks chunks with underground activity using a yellow circle.");
    }

    @Override
    public void onDeactivate() {
        flagged.clear();
        active.clear();
    }

    // Used by the HUD panel.
    public int flaggedCount() { return flagged.size(); }
    public int liveCount() { return active.size(); }

    // True if a player other than you is inside this chunk or within a few blocks of its edge.
    private boolean hasOtherPlayer(ChunkPos cp) {
        int m = playerMargin.get();
        double minX = cp.getStartX() - m, maxX = cp.getStartX() + 16 + m;
        double minZ = cp.getStartZ() - m, maxZ = cp.getStartZ() + 16 + m;
        for (PlayerEntity p : mc.world.getPlayers()) {
            if (p == mc.player) continue;
            if (p.getX() >= minX && p.getX() < maxX && p.getZ() >= minZ && p.getZ() < maxZ) return true;
        }
        return false;
    }

    // Runs when chunk data arrives from the server, even if it is outside render range.
    @EventHandler
    private void onChunkData(ChunkDataEvent event) {
        WorldChunk chunk = event.chunk();
        MeteorExecutor.execute(() -> scan(chunk));
    }

    private void scan(WorldChunk chunk) {
        if (mc.world == null) return;
        ChunkPos cp = chunk.getPos();
        int bottom = mc.world.getBottomY();
        int count = 0;
        long ySum = 0;
        BlockPos.Mutable pos = new BlockPos.Mutable();

        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                for (int y = bottom; y < 0; y++) {
                    pos.set(cp.getStartX() + x, y, cp.getStartZ() + z);
                    if (ARTIFICIAL.contains(chunk.getBlockState(pos).getBlock())) {
                        count++;
                        ySum += y;
                    }
                }
            }
        }

        if (count >= threshold.get()) {
            flagged.putIfAbsent(cp, new Hit(count, (int) (ySum / count), System.currentTimeMillis()));
        } else {
            flagged.remove(cp);
        }
    }

    // Marks flagged chunks as active only while another player is in or next to them,
    // and spawns particles for 1.5 seconds after the player appears.
    @EventHandler
    private void onTick(TickEvent.Post event) {
        if (mc.world == null) return;
        long now = System.currentTimeMillis();

        for (ChunkPos cp : flagged.keySet()) {
            if (hasOtherPlayer(cp)) active.putIfAbsent(cp, now);
            else active.remove(cp);
        }
        active.keySet().removeIf(cp -> !flagged.containsKey(cp));

        if (!particles.get()) return;

        for (Map.Entry<ChunkPos, Long> e : active.entrySet()) {
            Hit h = flagged.get(e.getKey());
            if (h == null || now - e.getValue() > 1500) continue;
            double cx = e.getKey().getCenterX() + 0.5;
            double cz = e.getKey().getCenterZ() + 0.5;
            for (int i = 0; i < 6; i++) {
                double a = Math.random() * Math.PI * 2;
                double r = Math.random() * 8;
                // If your mappings use addParticle instead, swap the method name.
                mc.world.addParticleClient(ParticleTypes.END_ROD,
                    cx + Math.cos(a) * r, h.y() + 0.1, cz + Math.sin(a) * r,
                    0, 0.04 + Math.random() * 0.04, 0);
            }
        }
    }

    @EventHandler
    private void onRender(Render3DEvent event) {
        if (mc.player == null || mc.world == null) return;
        long now = System.currentTimeMillis();
        int maxDist = maxDistance.get() * 16;
        SettingColor c = color.get();

        for (Map.Entry<ChunkPos, Long> e : active.entrySet()) {
            ChunkPos cp = e.getKey();
            Hit h = flagged.get(cp);
            if (h == null) continue;
            if (!keepUnloaded.get() && !mc.world.getChunkManager().isChunkLoaded(cp.x, cp.z)) continue;

            double cx = cp.getCenterX() + 0.5;
            double cz = cp.getCenterZ() + 0.5;
            if (mc.player.squaredDistanceTo(cx, mc.player.getY(), cz) > (double) maxDist * maxDist) continue;

            // Circle grows to full size during the first second after the player appears.
            double grow = Math.min(1.0, (now - e.getValue()) / 1000.0);
            double radius = 8.0 * grow;
            double y = h.y() + 0.05;

            // Concentric rings give a soft filled look.
            for (int ring = 1; ring <= 4; ring++) {
                double r = radius * ring / 4.0;
                Color rc = new Color(c.r, c.g, c.b, ring == 4 ? 255 : 70);
                drawRing(event, cx, y, cz, r, rc);
            }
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
