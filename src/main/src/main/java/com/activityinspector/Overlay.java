package com.activityinspector;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.Camera;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Vec3d;

import java.util.Map;

/**
 * Draws the chunk markers as a screen overlay. The 3D points are projected onto
 * the screen by hand, so the markers are visible through walls and do not depend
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
        if (!Config.enabled) return;

        sw = ctx.getScaledWindowWidth();
        sh = ctx.getScaledWindowHeight();

        // Use the real render camera, so markers stay put in freecam and freelook.
        Camera camera = mc.gameRenderer.getCamera();
        Vec3d cam = camera.getPos();
        camX = cam.x;
        camY = cam.y;
        camZ = cam.z;

        double yaw = Math.toRadians(camera.getYaw());
        double pitch = Math.toRadians(camera.getPitch());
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

    // Marker on the surface above the underground chunk:
    // soft filled disc, crisp outer ring and a slow ripple that fades outwards.
    private static void marker(DrawContext ctx, MinecraftClient mc, ChunkPos cp, Inspector.Live l,
                               int rgb, String label, long now, double maxDist) {
        double cx = cp.getCenterX() + 0.5;
        double cz = cp.getCenterZ() + 0.5;
        double dist = Math.hypot(cx - camX, cz - camZ);
        if (dist > maxDist) return;

        double grow = Math.min(1.0, (now - l.since()) / 700.0);
        grow = 1 - Math.pow(1 - grow, 3); // ease-out
        double radius = 8.0 * grow;
        double y = l.surface() + 0.1;

        fillDisc(ctx, cx, y, cz, radius, (44 << 24) | rgb);
        ring(ctx, cx, y, cz, radius, (235 << 24) | rgb, 2);

        if (grow >= 1.0) {
            double phase = (now % 2600) / 2600.0;
            int alpha = (int) (140 * (1 - phase));
            ring(ctx, cx, y, cz, 8.0 * phase, (alpha << 24) | rgb, 1);
        }

        // label above the marker: what it is, how deep, how far
        double[] c = toCamera(cx, y + 1.2, cz);
        if (c[2] > NEAR) {
            int x = (int) (sw / 2.0 + c[0] / c[2] * scale);
            int yy = (int) (sh / 2.0 - c[1] / c[2] * scale);
            String text = label + "  Y " + (int) l.y() + "  " + (int) dist + "m";
            int tw = mc.textRenderer.getWidth(text);
            ctx.drawText(mc.textRenderer, text, x - tw / 2, yy, 0xFF000000 | rgb, true);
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

    // Filled translucent disc (scanline fill of the projected circle). Skipped when part of it is behind you.
    private static void fillDisc(DrawContext ctx, double cx, double y, double cz, double r, int argb) {
        if (r < 0.05) return;
        int n = 40;
        double[] xs = new double[n], ys = new double[n];
        double minY = Double.MAX_VALUE, maxY = -Double.MAX_VALUE;
        for (int i = 0; i < n; i++) {
            double a = (Math.PI * 2 * i) / n;
            double[] c = toCamera(cx + Math.cos(a) * r, y, cz + Math.sin(a) * r);
            if (c[2] < NEAR) return;
            xs[i] = sw / 2.0 + c[0] / c[2] * scale;
            ys[i] = sh / 2.0 - c[1] / c[2] * scale;
            minY = Math.min(minY, ys[i]);
            maxY = Math.max(maxY, ys[i]);
        }
        int row0 = (int) Math.max(0, Math.floor(minY));
        int row1 = (int) Math.min(sh - 1, Math.ceil(maxY));
        for (int row = row0; row <= row1; row += 2) {
            double yy = row + 1.0;
            double left = Double.MAX_VALUE, right = -Double.MAX_VALUE;
            for (int i = 0; i < n; i++) {
                int j = (i + 1) % n;
                double ya = ys[i], yb = ys[j];
                if ((ya <= yy && yb > yy) || (yb <= yy && ya > yy)) {
                    double t = (yy - ya) / (yb - ya);
                    double x = xs[i] + (xs[j] - xs[i]) * t;
                    left = Math.min(left, x);
                    right = Math.max(right, x);
                }
            }
            if (right > left) {
                int xl = (int) Math.max(0, Math.floor(left));
                int xr = (int) Math.min(sw, Math.ceil(right));
                if (xr > xl) ctx.fill(xl, row, xr, row + 2, argb);
            }
        }
    }

    private static void ring(DrawContext ctx, double cx, double y, double cz, double r, int argb, int thick) {
        if (r < 0.05) return;
        int segments = 64;
        double[] prev = toCamera(cx + r, y, cz);
        for (int i = 1; i <= segments; i++) {
            double a = (Math.PI * 2 * i) / segments;
            double[] next = toCamera(cx + Math.cos(a) * r, y, cz + Math.sin(a) * r);
            segment(ctx, prev, next, argb, thick);
            prev = next;
        }
    }

    // Draws a line between two camera-space points: clipped at the near plane and to the screen.
    private static void segment(DrawContext ctx, double[] a, double[] b, int argb, int thick) {
        if (a[2] < NEAR && b[2] < NEAR) return;
        if (a[2] < NEAR) a = clip(a, b);
        else if (b[2] < NEAR) b = clip(b, a);

        double x0 = sw / 2.0 + a[0] / a[2] * scale, y0 = sh / 2.0 - a[1] / a[2] * scale;
        double x1 = sw / 2.0 + b[0] / b[2] * scale, y1 = sh / 2.0 - b[1] / b[2] * scale;

        // Liang-Barsky: keep only the part of the line that is on screen
        double dx = x1 - x0, dy = y1 - y0;
        double t0 = 0, t1 = 1;
        double[] p = {-dx, dx, -dy, dy};
        double[] q = {x0, sw - x0, y0, sh - y0};
        for (int i = 0; i < 4; i++) {
            if (p[i] == 0) {
                if (q[i] < 0) return;
            } else {
                double t = q[i] / p[i];
                if (p[i] < 0) {
                    if (t > t1) return;
                    if (t > t0) t0 = t;
                } else {
                    if (t < t0) return;
                    if (t < t1) t1 = t;
                }
            }
        }
        drawLine(ctx,
            (int) Math.round(x0 + t0 * dx), (int) Math.round(y0 + t0 * dy),
            (int) Math.round(x0 + t1 * dx), (int) Math.round(y0 + t1 * dy),
            argb, thick);
    }

    // Draws a line as a few rectangles (runs of pixels on the same row/column) instead of one per pixel.
    private static void drawLine(DrawContext ctx, int x0, int y0, int x1, int y1, int argb, int th) {
        int dx = x1 - x0, dy = y1 - y0;
        if (Math.abs(dx) >= Math.abs(dy)) {
            if (x0 > x1) { int t = x0; x0 = x1; x1 = t; t = y0; y0 = y1; y1 = t; dx = -dx; dy = -dy; }
            if (dx == 0) { ctx.fill(x0, y0, x0 + th, y0 + th, argb); return; }
            double slope = (double) dy / dx;
            int runStart = x0, runY = y0;
            for (int x = x0 + 1; x <= x1; x++) {
                int y = (int) Math.round(y0 + (x - x0) * slope);
                if (y != runY) {
                    ctx.fill(runStart, runY, x - 1 + th, runY + th, argb);
                    runStart = x;
                    runY = y;
                }
            }
            ctx.fill(runStart, runY, x1 + th, runY + th, argb);
        } else {
            if (y0 > y1) { int t = x0; x0 = x1; x1 = t; t = y0; y0 = y1; y1 = t; dx = -dx; dy = -dy; }
            double slope = (double) dx / dy;
            int runStart = y0, runX = x0;
            for (int y = y0 + 1; y <= y1; y++) {
                int x = (int) Math.round(x0 + (y - y0) * slope);
                if (x != runX) {
                    ctx.fill(runX, runStart, runX + th, y - 1 + th, argb);
                    runStart = y;
                    runX = x;
                }
            }
            ctx.fill(runX, runStart, runX + th, y1 + th, argb);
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
}
