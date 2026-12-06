package com.activityinspector;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Vec3d;

import java.util.Map;

/**
 * Draws the circles as a screen overlay. The 3D points are projected onto the
 * screen by hand, so the circles are visible through walls and do not depend
 * on Minecraft's internal world-render code.
 */
public final class Overlay {
    private static final double NEAR = 0.1;

    // camera basis, set once per frame
    private static double rx, rz, ux, uy, uz, fx, fy, fz;
    private static double camX, camY, camZ, scale;
    private static int sw, sh;

    private Overlay() {}

    public static void render(DrawContext ctx, float tickProgress) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player == null || mc.world == null || mc.options.hudHidden) return;

        drawStatus(ctx, mc);
        if (!Config.enabled) return;

        sw = ctx.getScaledWindowWidth();
        sh = ctx.getScaledWindowHeight();

        Vec3d cam = mc.player.getCameraPosVec(tickProgress);
        camX = cam.x;
        camY = cam.y;
        camZ = cam.z;

        double yaw = Math.toRadians(mc.player.getYaw(tickProgress));
        double pitch = Math.toRadians(mc.player.getPitch(tickProgress));
        fx = -Math.sin(yaw) * Math.cos(pitch);
        fy = -Math.sin(pitch);
        fz = Math.cos(yaw) * Math.cos(pitch);
        rx = -Math.cos(yaw);
        rz = -Math.sin(yaw);
        // up = right x forward
        ux = -rz * fy;
        uy = rz * fx - rx * fz;
        uz = rx * fy;

        double fov = mc.options.getFov().getValue();
        scale = (sh / 2.0) / Math.tan(Math.toRadians(fov) / 2.0);

        long now = System.currentTimeMillis();
        double maxDist = Config.renderDistance * 16.0;

        for (Map.Entry<ChunkPos, Inspector.Live> e : Inspector.active.entrySet()) {
            marker(ctx, mc, e.getKey(), e.getValue(), Config.activityColor, "Player", now, maxDist);
        }
        if (Config.detectSpawners) {
            for (Map.Entry<ChunkPos, Inspector.Live> e : Inspector.spawnerChunks.entrySet()) {
                marker(ctx, mc, e.getKey(), e.getValue(), Config.spawnerColor, "Spawner", now, maxDist);
            }
        }
    }

    // Same marker for both colors: circle on the ground that grows in the first second, soft inner rings.
    private static void marker(DrawContext ctx, MinecraftClient mc, ChunkPos cp, Inspector.Live l,
                               int rgb, String label, long now, double maxDist) {
        double cx = cp.getCenterX() + 0.5;
        double cz = cp.getCenterZ() + 0.5;
        double dist = Math.hypot(cx - mc.player.getX(), cz - mc.player.getZ());
        if (dist > maxDist) return;

        double grow = Math.min(1.0, (now - l.since()) / 1000.0);
        double radius = 8.0 * grow;
        double y = l.y() + 0.05;

        for (int ring = 1; ring <= 4; ring++) {
            double r = radius * ring / 4.0;
            int alpha = ring == 4 ? 235 : 70;
            ring(ctx, cx, y, cz, r, (alpha << 24) | rgb);
        }

        // label above the circle
        double[] c = toCamera(cx, y + 1.5, cz);
        if (c[2] > NEAR) {
            int x = (int) (sw / 2.0 + c[0] / c[2] * scale);
            int yy = (int) (sh / 2.0 - c[1] / c[2] * scale);
            String text = label + "  " + (int) dist + "m";
            int tw = mc.textRenderer.getWidth(text);
            ctx.drawText(mc.textRenderer, text, x - tw / 2, yy, 0xFF000000 | rgb, true);
        }
    }

    private static void ring(DrawContext ctx, double cx, double y, double cz, double r, int argb) {
        int segments = 48;
        double[] prev = toCamera(cx + r, y, cz);
        for (int i = 1; i <= segments; i++) {
            double a = (Math.PI * 2 * i) / segments;
            double[] next = toCamera(cx + Math.cos(a) * r, y, cz + Math.sin(a) * r);
            segment(ctx, prev, next, argb);
            prev = next;
        }
    }

    private static double[] toCamera(double x, double y, double z) {
        double dx = x - camX, dy = y - camY, dz = z - camZ;
        return new double[]{
            dx * rx + dz * rz,
            dx * ux + dy * uy + dz * uz,
            dx * fx + dy * fy + dz * fz
        };
    }

    // Draws a line between two camera-space points, clipped at the near plane.
    private static void segment(DrawContext ctx, double[] a, double[] b, int argb) {
        if (a[2] < NEAR && b[2] < NEAR) return;
        if (a[2] < NEAR) a = clip(a, b);
        else if (b[2] < NEAR) b = clip(b, a);

        double x0 = sw / 2.0 + a[0] / a[2] * scale, y0 = sh / 2.0 - a[1] / a[2] * scale;
        double x1 = sw / 2.0 + b[0] / b[2] * scale, y1 = sh / 2.0 - b[1] / b[2] * scale;

        if ((x0 < 0 && x1 < 0) || (x0 > sw && x1 > sw) || (y0 < 0 && y1 < 0) || (y0 > sh && y1 > sh)) return;

        int steps = (int) Math.min(700, Math.max(1, Math.ceil(Math.hypot(x1 - x0, y1 - y0) / 1.5)));
        for (int i = 0; i <= steps; i++) {
            double t = (double) i / steps;
            int px = (int) Math.floor(x0 + (x1 - x0) * t);
            int py = (int) Math.floor(y0 + (y1 - y0) * t);
            if (px < -2 || py < -2 || px > sw || py > sh) continue;
            ctx.fill(px, py, px + 2, py + 2, argb);
        }
    }

    // Moves point "behind" (z < NEAR) onto the near plane along the line to "front".
    private static double[] clip(double[] behind, double[] front) {
        double t = (NEAR - behind[2]) / (front[2] - behind[2]);
        return new double[]{
            behind[0] + (front[0] - behind[0]) * t,
            behind[1] + (front[1] - behind[1]) * t,
            NEAR
        };
    }

    // Small status card in the top-left corner.
    private static void drawStatus(DrawContext ctx, MinecraftClient mc) {
        boolean on = Config.enabled;
        int live = on ? Inspector.active.size() : 0;
        int spawners = on ? Inspector.spawners.size() : 0;

        String title = "Activity Inspector";
        String status = on ? "ON" : "OFF";
        String info = "Live " + live + "   Spawners " + spawners;

        int pad = 7;
        int textH = mc.textRenderer.fontHeight;
        int pillW = mc.textRenderer.getWidth(status) + 14;
        int pillH = textH + 4;
        int titleW = mc.textRenderer.getWidth(title);
        int infoW = mc.textRenderer.getWidth(info);
        int bar = 3;
        int w = bar + pad * 2 + Math.max(titleW + 12 + pillW, infoW);
        int h = pad * 2 + pillH + 4 + textH;
        int x = 8, y = 8;

        ctx.fill(x, y, x + w, y + h, 0x5AFFDC00);
        ctx.fill(x + 1, y + 1, x + w - 1, y + h - 1, 0xD2101014);
        ctx.fill(x + 1, y + 1, x + 1 + bar, y + h - 1, on ? 0xFFFFDC00 : 0xFFAFAFB9);

        int cx = x + 1 + bar + pad;
        int cy = y + pad;
        ctx.drawText(mc.textRenderer, title, cx, cy + (pillH - textH) / 2, 0xFFFFFFFF, true);

        int pulse = on ? (int) (170 + 60 * Math.sin(System.currentTimeMillis() / 300.0)) : 150;
        int pillColor = (pulse << 24) | (on ? 0x3CC85A : 0xD24646);
        int px = x + w - pad - pillW;
        ctx.fill(px, cy, px + pillW, cy + pillH, pillColor);
        ctx.drawText(mc.textRenderer, status, px + 7, cy + (pillH - textH) / 2, 0xFFFFFFFF, true);

        ctx.drawText(mc.textRenderer, info, cx, cy + pillH + 4, 0xFFAFAFB9, true);
    }
}
