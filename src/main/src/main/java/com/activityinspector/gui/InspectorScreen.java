package com.activityinspector.gui;

import com.activityinspector.Config;
import com.activityinspector.Inspector;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * Debug panel with both debugs (Activity + Spawners) and three switches.
 * Opens with a smooth fade and slide; the two cards ease in one after the other.
 */
public class InspectorScreen extends Screen {
    private static final int YELLOW = 0xFFDC00;
    private static final int RED = 0xFF2828;
    private static final int WHITE = 0xFFFFFF;
    private static final int MUTED = 0xAFAFB9;
    private static final int GREEN = 0x3CC85A;
    private static final int OFFRED = 0xD24646;

    private long openedAt;
    private ButtonWidget bModule, bSpawners, bParticles;

    private record Line(String text, int rgb) {}

    public InspectorScreen() {
        super(Text.literal("Activity Inspector"));
    }

    private int panelW() { return Math.min(width - 24, 460); }
    private int panelH() { return Math.min(height - 24, 236); }

    @Override
    protected void init() {
        openedAt = System.currentTimeMillis();
        int gap = 12;
        int bw = (panelW() - gap * 4) / 3;
        bModule = addDrawableChild(ButtonWidget.builder(label("Module", Config.enabled), b -> {
            Config.enabled = !Config.enabled;
            Config.save();
            b.setMessage(label("Module", Config.enabled));
        }).dimensions(0, 0, bw, 18).build());
        bSpawners = addDrawableChild(ButtonWidget.builder(label("Spawners", Config.detectSpawners), b -> {
            Config.detectSpawners = !Config.detectSpawners;
            Config.save();
            b.setMessage(label("Spawners", Config.detectSpawners));
        }).dimensions(0, 0, bw, 18).build());
        bParticles = addDrawableChild(ButtonWidget.builder(label("Particles", Config.particles), b -> {
            Config.particles = !Config.particles;
            Config.save();
            b.setMessage(label("Particles", Config.particles));
        }).dimensions(0, 0, bw, 18).build());
    }

    private static Text label(String name, boolean on) {
        return Text.literal(name + ": " + (on ? "ON" : "OFF"));
    }

    @Override
    public boolean shouldPause() {
        return false;
    }

    // We draw our own dimmed background, so the default blur/dim is turned off.
    @Override
    public void renderBackground(DrawContext ctx, int mouseX, int mouseY, float delta) {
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

        ctx.fill(0, 0, width, height, argb(120 * e, 0x000000));

        int w = panelW();
        int h = panelH();
        int x = (width - w) / 2;
        int y = (height - h) / 2 + (int) ((1 - e) * 24);

        // flat panel with a hairline border
        ctx.fill(x - 1, y - 1, x + w + 1, y + h + 1, argb(40 * e, 0xFFFFFF));
        ctx.fill(x, y, x + w, y + h, argb(244 * e, 0x0F0F13));

        // header: status dot, title, hint, divider
        boolean on = Config.enabled;
        ctx.fill(x + 14, y + 13, x + 20, y + 19, argb(255 * e, on ? GREEN : OFFRED));
        text(ctx, "Activity Inspector", x + 26, y + 11, WHITE, e);
        String hint = "ESC";
        text(ctx, hint, x + w - 14 - textRenderer.getWidth(hint), y + 11, MUTED, e);
        ctx.fill(x + 14, y + 28, x + w - 14, y + 29, argb(30 * e, 0xFFFFFF));

        int gap = 12;
        int cardW = (w - gap * 3) / 2;
        int cardY = y + 38;
        int by = y + h - gap - 18;
        int cardH = by - 10 - cardY;

        double e1 = ease(elapsed, 80, 350);
        double e2 = ease(elapsed, 180, 350);

        drawCard(ctx, x + gap, cardY + (int) ((1 - e1) * 10), cardW, cardH, "Activity", YELLOW, activityLines(), e1);
        drawCard(ctx, x + gap * 2 + cardW, cardY + (int) ((1 - e2) * 10), cardW, cardH, "Spawners", RED, spawnerLines(), e2);

        // buttons follow the slide and fade in with the panel
        int bw = (w - gap * 4) / 3;
        double e3 = ease(elapsed, 260, 300);
        ButtonWidget[] bs = {bModule, bSpawners, bParticles};
        for (int i = 0; i < bs.length; i++) {
            bs[i].setX(x + gap + i * (bw + gap));
            bs[i].setY(by + (int) ((1 - e) * 24));
            bs[i].setAlpha((float) e3);
        }

        super.render(ctx, mouseX, mouseY, delta); // draws the buttons
    }

    private void drawCard(DrawContext ctx, int x, int y, int w, int h, String title, int accent, List<Line> lines, double fade) {
        ctx.fill(x, y, x + w, y + h, argb(16 * fade, 0xFFFFFF));
        ctx.fill(x + 10, y + 11, x + 14, y + 15, argb(255 * fade, accent));
        text(ctx, title, x + 20, y + 8, WHITE, fade);

        int rows = Math.max(1, (h - 32) / 11);
        int ly = y + 26;
        for (int i = 0; i < lines.size() && i < rows; i++) {
            Line l = lines.get(i);
            text(ctx, l.text(), x + 10, ly, l.rgb(), fade);
            ly += 11;
        }
    }

    private List<Line> activityLines() {
        List<Line> out = new ArrayList<>();
        if (!Config.enabled) {
            out.add(new Line("Module is off", MUTED));
            return out;
        }
        out.add(new Line("Underground players: " + Inspector.active.size(), WHITE));
        out.add(new Line("Flagged chunks: " + Inspector.flagged.size(), MUTED));
        if (Inspector.active.isEmpty()) {
            out.add(new Line("Nobody below deepslate", MUTED));
        } else {
            for (Map.Entry<ChunkPos, Inspector.Live> e : Inspector.active.entrySet()) {
                out.add(new Line("Chunk " + e.getKey().x + ", " + e.getKey().z + "   Y " + (int) e.getValue().y(), YELLOW));
            }
        }
        return out;
    }

    private List<Line> spawnerLines() {
        List<Line> out = new ArrayList<>();
        if (!Config.enabled || !Config.detectSpawners) {
            out.add(new Line("Spawner detection is off", MUTED));
            return out;
        }
        List<BlockPos> list = Inspector.spawnerList();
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
            out.add(new Line(bp.getX() + " " + bp.getY() + " " + bp.getZ() + "   " + dist + "m", RED));
        }
        return out;
    }
}
