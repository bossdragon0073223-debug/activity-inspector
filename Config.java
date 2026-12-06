package com.activityinspector;

import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/** Simple settings, saved in config/activity-inspector.properties. */
public final class Config {
    public static boolean enabled = true;
    public static boolean detectSpawners = true;
    public static boolean particles = true;
    public static boolean requireBlocks = false;
    public static int maxPlayerY = 0;       // player counts when standing below this Y (0 = deepslate layer)
    public static int blockThreshold = 6;   // player-made blocks needed when requireBlocks is on
    public static int playerMargin = 4;     // blocks around a chunk where a player still counts (requireBlocks)
    public static int renderDistance = 32;  // chunks
    public static int activityColor = 0xFFDC00; // yellow
    public static int spawnerColor = 0xFF2828;  // red

    private Config() {}

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("activity-inspector.properties");
    }

    public static void load() {
        Path f = file();
        if (!Files.exists(f)) return;
        try (Reader r = Files.newBufferedReader(f)) {
            Properties p = new Properties();
            p.load(r);
            enabled = Boolean.parseBoolean(p.getProperty("enabled", "true"));
            detectSpawners = Boolean.parseBoolean(p.getProperty("detectSpawners", "true"));
            particles = Boolean.parseBoolean(p.getProperty("particles", "true"));
            requireBlocks = Boolean.parseBoolean(p.getProperty("requireBlocks", "false"));
            maxPlayerY = Integer.parseInt(p.getProperty("maxPlayerY", "0"));
            blockThreshold = Integer.parseInt(p.getProperty("blockThreshold", "6"));
            playerMargin = Integer.parseInt(p.getProperty("playerMargin", "4"));
            renderDistance = Integer.parseInt(p.getProperty("renderDistance", "32"));
        } catch (IOException | NumberFormatException ignored) {
            // keep defaults
        }
    }

    public static void save() {
        Properties p = new Properties();
        p.setProperty("enabled", String.valueOf(enabled));
        p.setProperty("detectSpawners", String.valueOf(detectSpawners));
        p.setProperty("particles", String.valueOf(particles));
        p.setProperty("requireBlocks", String.valueOf(requireBlocks));
        p.setProperty("maxPlayerY", String.valueOf(maxPlayerY));
        p.setProperty("blockThreshold", String.valueOf(blockThreshold));
        p.setProperty("playerMargin", String.valueOf(playerMargin));
        p.setProperty("renderDistance", String.valueOf(renderDistance));
        try (Writer w = Files.newBufferedWriter(file())) {
            p.store(w, "Activity Inspector");
        } catch (IOException ignored) {
            // not critical
        }
    }
}
