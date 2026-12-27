package com.yuno.yunosbosses.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.yuno.yunosbosses.YunosBosses;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

/**
 * Client-side configuration for the Mana Bar, active spell name, and innate technique HUD overlay.
 * Persisted as JSON in {@code config/yunosbosses_hud.json}.
 */
public class HudConfig {

    public static final float MIN_SCALE = 0.60F;
    public static final float MAX_SCALE = 1.25F;
    public static final float SCALE_STEP = 0.05F;
    public static final float DEFAULT_SCALE = 1.00F;
    public static final HudPreset DEFAULT_PRESET = HudPreset.ABOVE_HOTBAR;

    private static final String FILE_NAME = "yunosbosses_hud.json";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private static HudConfig instance;

    private HudPreset preset;
    private float scale;

    public enum HudPreset {
        ABOVE_HOTBAR("Above Hotbar", "Default"),
        TOP_LEFT("Top Left", "Upper-left corner"),
        TOP_RIGHT("Top Right", "Upper-right corner"),
        BOTTOM_LEFT("Bottom Left", "Lower-left corner"),
        BOTTOM_RIGHT("Bottom Right", "Lower-right corner");

        private final String displayName;
        private final String description;

        HudPreset(String displayName, String description) {
            this.displayName = displayName;
            this.description = description;
        }

        public String getDisplayName() {
            return this.displayName;
        }

        public String getDescription() {
            return this.description;
        }

        public boolean isCorner() {
            return this != ABOVE_HOTBAR;
        }

        public boolean isTop() {
            return this == TOP_LEFT || this == TOP_RIGHT;
        }

        public boolean isRight() {
            return this == TOP_RIGHT || this == BOTTOM_RIGHT;
        }

        public static HudPreset fromName(String name) {
            if (name == null || name.isBlank()) {
                return DEFAULT_PRESET;
            }
            String normalized = name.trim().toUpperCase(Locale.ROOT);
            for (HudPreset preset : values()) {
                if (preset.name().equals(normalized)) {
                    return preset;
                }
            }
            return DEFAULT_PRESET;
        }
    }

    private static class SerializedData {
        String preset;
        Float scale;
    }

    public HudConfig() {
        this.preset = DEFAULT_PRESET;
        this.scale = DEFAULT_SCALE;
    }

    public HudConfig(HudPreset preset, float scale) {
        this.preset = (preset != null) ? preset : DEFAULT_PRESET;
        this.scale = clampScale(scale);
    }

    public static HudConfig get() {
        if (instance == null) {
            load();
        }
        return instance;
    }

    public static void load() {
        instance = loadFrom(getDefaultConfigPath());
    }

    public static HudConfig loadFrom(Path path) {
        if (path == null || !Files.exists(path)) {
            return new HudConfig();
        }
        try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            SerializedData data = GSON.fromJson(reader, SerializedData.class);
            if (data == null) {
                return new HudConfig();
            }
            HudPreset parsedPreset = HudPreset.fromName(data.preset);
            float parsedScale = (data.scale != null) ? clampScale(data.scale) : DEFAULT_SCALE;
            return new HudConfig(parsedPreset, parsedScale);
        } catch (Exception e) {
            YunosBosses.LOGGER.warn("Failed to load HUD config from {}, falling back to defaults.", path, e);
            return new HudConfig();
        }
    }

    public void save() {
        saveTo(getDefaultConfigPath());
    }

    public void saveTo(Path path) {
        if (path == null) {
            return;
        }
        try {
            Path parent = path.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            SerializedData data = new SerializedData();
            data.preset = this.preset.name();
            data.scale = this.scale;
            try (Writer writer = Files.newBufferedWriter(path, StandardCharsets.UTF_8)) {
                GSON.toJson(data, writer);
            }
        } catch (IOException e) {
            YunosBosses.LOGGER.warn("Failed to save HUD config to {}.", path, e);
        }
    }

    private static Path getDefaultConfigPath() {
        return FabricLoader.getInstance().getConfigDir().resolve(FILE_NAME);
    }

    public static float clampScale(float value) {
        if (Float.isNaN(value) || Float.isInfinite(value)) {
            return DEFAULT_SCALE;
        }
        float clamped = Math.max(MIN_SCALE, Math.min(MAX_SCALE, value));
        float snapped = Math.round(clamped / SCALE_STEP) * SCALE_STEP;
        // Round to 2 decimal places to avoid floating-point representation drift
        snapped = Math.round(snapped * 100.0F) / 100.0F;
        return Math.max(MIN_SCALE, Math.min(MAX_SCALE, snapped));
    }

    public HudPreset getPreset() {
        return this.preset;
    }

    public void setPreset(HudPreset preset) {
        this.preset = (preset != null) ? preset : DEFAULT_PRESET;
    }

    public float getScale() {
        return this.scale;
    }

    public void setScale(float scale) {
        this.scale = clampScale(scale);
    }

    public int getScalePercent() {
        return Math.round(this.scale * 100.0F);
    }

    public void resetToDefaults() {
        this.preset = DEFAULT_PRESET;
        this.scale = DEFAULT_SCALE;
    }

    public boolean isDefault() {
        return this.preset == DEFAULT_PRESET && Math.abs(this.scale - DEFAULT_SCALE) < 0.001F;
    }
}
