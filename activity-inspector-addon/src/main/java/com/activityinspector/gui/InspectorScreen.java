package com.activityinspector.gui;

import com.activityinspector.modules.ActivityInspector;
import meteordevelopment.meteorclient.systems.modules.Modules;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Debug panel with both debugs (Activity + Spawners).
 * Opens with a smooth fade and slide; the two cards ease in one after the other.
 */
public class InspectorScreen extends Screen {
    private static final int YELLOW = 0xFFDC00;
    private static final int ORANGE = 0xFF5A28;
    private static final int WHITE = 0xFFFFFF;
    private static final int MUTED = 0xAFAFB9;
    private static final int GREEN = 0x3CC85A;
    private static final int RED = 0xD24646;

    private long openedAt;

    private record Line(String text, int rgb) {}

    public InspectorScreen() {
        super(Text.literal("Activity Inspector"));
    }

    @Override
    protected void init() {
        openedAt = System.currentTimeMillis();
    }

    @Override
    public boolean shouldPause() {
        return false;
    }

    private static int argb(double alpha, int rgb) {
        int a = (int) Math.max(0, Math.min(255, alpha));
        return (a << 24) | (rgb & 0xFFFFFF);
    }

    private static double ease(double elapsedMs, double delayMs, double durationMs) {
        double t = Math.max(0, Math.min(1, (elapsedMs - delayMs) / durationMs));
        return 1 - Math.pow(1 - t, 3); // ease-out cubic
    }

    private void text(DrawContext ctx, String s, int x, int y, int rgb, double fade) {
        // alpha below 4 is treated as opaque by the game, so keep a minimum
        ctx.drawText(textRenderer, s, x, y, argb(Math.max(8, 255 * fade), rgb), true);
    }

    @Override
    public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
        double elapsed = System.currentTimeMillis() - openedAt;
        double e = ease(elapsed, 0, 350);

        ctx.fill(0, 0, width, height, argb(150 * e, 0x000000));

        int w = Math.min(width - 24, 460);
        int h = Math.min(height - 24, 220);
        int x = (width - w) / 2;
        int y = (height - h) / 2 + (int) ((1 - e) * 24);

        // panel: border, body, header, accent bar
        ctx.fill(x - 1, y - 1, x + w + 1, y + h + 1, argb(110 * e, YELLOW));
        ctx.fill(x, y, x + w, y + h, argb(238 * e, 0x101014));
        ctx.fill(x, y, x + w, y + 26, argb(255 * e, 0x181820));
        ctx.fill(x, y, x + 3, y + h, argb(255 * e, YELLOW));

        ActivityInspector m = Modules.get().get(ActivityInspector.class);
        boolean on = m != null && m.isActive();

        text(ctx, "Activity Inspector", x + 12, y + 9, WHITE, e);

        String pill = on ? "ON" : "OFF";
        int pillW = textRenderer.getWidth(pill) + 12;
        int px = x + w - 12 - pillW;
        ctx.fill(px, y + 6, px + pillW, y + 20, argb(200 * e, on ? GREEN : RED));
        text(ctx, pill, px + 6, y + 9, WHITE, e);

        String hint = "ESC to close";
        text(ctx, hint, px - 12 - textRenderer.getWidth(hint), y + 9, MUTED, e);

        int gap = 12;
        int cardW = (w - gap * 3) / 2;
        int cardH = h - 26 - gap * 2;
        int cardY = y + 26 + gap;

        double e1 = ease(elapsed, 80, 350);
        double e2 = ease(elapsed, 180, 350);

        drawCard(ctx, x + gap, cardY + (int) ((1 - e1) * 10), cardW, cardH, "Activity Debug", YELLOW, activityLines(m, on), e1);
        drawCard(ctx, x + gap * 2 + cardW, cardY + (int) ((1 - e2) * 10), cardW, cardH, "Spawner Debug", ORANGE, spawnerLines(m, on), e2);
    }

    private void drawCard(DrawContext ctx, int x, int y, int w, int h, String title, int accent, List<Line> lines, double fade) {
        ctx.fill(x - 1, y - 1, x + w + 1, y + h + 1, argb(70 * fade, accent));
        ctx.fill(x, y, x + w, y + h, argb(240 * fade, 0x16161D));
        ctx.fill(x, y, x + w, y + 2, argb(255 * fade, accent));
        text(ctx, title, x + 8, y + 8, accent, fade);
        ctx.fill(x + 8, y + 20, x + w - 8, y + 21, argb(60 * fade, accent));

        int rows = Math.max(1, (h - 28) / 11);
        int ly = y + 27;
        for (int i = 0; i < lines.size() && i < rows; i++) {
            Line l = lines.get(i);
            text(ctx, l.text(), x + 8, ly, l.rgb(), fade);
            ly += 11;
        }
    }

    private List<Line> activityLines(ActivityInspector m, boolean on) {
        List<Line> out = new ArrayList<>();
        if (m == null || !on) {
            out.add(new Line("Module is off", MUTED));
            return out;
        }
        List<int[]> live = m.liveEntries();
        out.add(new Line("Underground players: " + live.size(), WHITE));
        out.add(new Line("Flagged chunks: " + m.flaggedCount(), MUTED));
        if (live.isEmpty()) {
            out.add(new Line("Nobody below deepslate", MUTED));
        } else {
            for (int[] e : live) {
                out.add(new Line("Chunk " + e[0] + ", " + e[1] + "   Y " + e[2], YELLOW));
            }
        }
        return out;
    }

    private List<Line> spawnerLines(ActivityInspector m, boolean on) {
        List<Line> out = new ArrayList<>();
        if (m == null || !on) {
            out.add(new Line("Module is off", MUTED));
            return out;
        }
        List<BlockPos> list = m.spawnerList();
        out.add(new Line("Spawners found: " + list.size(), WHITE));
        if (list.isEmpty()) {
            out.add(new Line("None yet", MUTED));
            return out;
        }
        double px = client != null && client.player != null ? client.player.getX() : 0;
        double pz = client != null && client.player != null ? client.player.getZ() : 0;
        list.sort(Comparator.comparingDouble(bp -> Math.hypot(bp.getX() - px, bp.getZ() - pz)));
        for (BlockPos bp : list) {
            int dist = (int) Math.hypot(bp.getX() - px, bp.getZ() - pz);
            out.add(new Line(bp.getX() + " " + bp.getY() + " " + bp.getZ() + "   " + dist + "m", ORANGE));
        }
        return out;
    }
}
