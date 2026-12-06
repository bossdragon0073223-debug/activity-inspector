package com.activityinspector.hud;

import com.activityinspector.modules.ActivityInspector;
import meteordevelopment.meteorclient.systems.hud.HudElement;
import meteordevelopment.meteorclient.systems.hud.HudElementInfo;
import meteordevelopment.meteorclient.systems.hud.HudGroup;
import meteordevelopment.meteorclient.systems.hud.HudRenderer;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.utils.render.color.Color;

/**
 * Status panel for the Activity Inspector: dark card, yellow accent bar,
 * pulsing ON/OFF pill and live counters.
 */
public class ActivityInspectorHud extends HudElement {
    public static final HudGroup GROUP = new HudGroup("Activity Inspector");
    public static final HudElementInfo<ActivityInspectorHud> INFO = new HudElementInfo<>(
        GROUP, "activity-inspector-hud", "Status panel for the Activity Inspector.",
        ActivityInspectorHud::new);

    private static final Color BORDER = new Color(255, 220, 0, 90);
    private static final Color BG = new Color(16, 16, 20, 210);
    private static final Color ACCENT = new Color(255, 220, 0, 255);
    private static final Color TITLE = new Color(255, 255, 255, 255);
    private static final Color MUTED = new Color(175, 175, 185, 255);

    public ActivityInspectorHud() {
        super(INFO);
    }

    @Override
    public void render(HudRenderer renderer) {
        ActivityInspector module = Modules.get().get(ActivityInspector.class);
        boolean on = module != null && module.isActive();
        int spawners = on ? module.spawnerCount() : 0;
        int live = on ? module.liveCount() : 0;

        String title = "Activity Inspector";
        String status = on ? "ON" : "OFF";
        String info = "Live " + live + "   Spawners " + spawners;

        double pad = 7;
        double textH = renderer.textHeight(true);
        double pillW = renderer.textWidth(status, true) + 14;
        double pillH = textH + 4;
        double titleW = renderer.textWidth(title, true);
        double infoW = renderer.textWidth(info, true);

        double bar = 3;
        double w = bar + pad * 2 + Math.max(titleW + 12 + pillW, infoW);
        double h = pad * 2 + pillH + 4 + textH;
        setSize(w, h);

        // Card: border, background, accent bar.
        renderer.quad(x, y, w, h, BORDER);
        renderer.quad(x + 1, y + 1, w - 2, h - 2, BG);
        renderer.quad(x + 1, y + 1, bar, h - 2, on ? ACCENT : MUTED);

        double cx = x + 1 + bar + pad;
        double cy = y + pad;

        // Title.
        renderer.text(title, cx, cy + (pillH - textH) / 2.0, TITLE, true);

        // ON/OFF pill (pulses while on).
        int pulse = on ? (int) (170 + 60 * Math.sin(System.currentTimeMillis() / 300.0)) : 150;
        Color pillColor = on ? new Color(60, 200, 90, pulse) : new Color(210, 70, 70, pulse);
        double px = x + w - pad - pillW;
        renderer.quad(px, cy, pillW, pillH, pillColor);
        renderer.text(status, px + 7, cy + (pillH - textH) / 2.0, TITLE, true);

        // Counters.
        renderer.text(info, cx, cy + pillH + 4, MUTED, true);
    }
}
