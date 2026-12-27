package com.yuno.yunosbosses.config;

import com.yuno.yunosbosses.config.HudConfig.HudPreset;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

public class HudConfigTest {

    @Test
    public void clampScaleRespectsReasonableBoundsAndStep() {
        assertEquals(HudConfig.MIN_SCALE, HudConfig.clampScale(0.0F), 0.0001F);
        assertEquals(HudConfig.MIN_SCALE, HudConfig.clampScale(-2.5F), 0.0001F);
        assertEquals(HudConfig.MAX_SCALE, HudConfig.clampScale(5.0F), 0.0001F);
        assertEquals(HudConfig.DEFAULT_SCALE, HudConfig.clampScale(Float.NaN), 0.0001F);
        assertEquals(HudConfig.DEFAULT_SCALE, HudConfig.clampScale(Float.POSITIVE_INFINITY), 0.0001F);
        assertEquals(0.85F, HudConfig.clampScale(0.84F), 0.0001F);
        assertEquals(1.00F, HudConfig.clampScale(1.00F), 0.0001F);
    }

    @Test
    public void presetFromNameHandlesCaseAndInvalidValues() {
        assertEquals(HudPreset.TOP_LEFT, HudPreset.fromName("top_left"));
        assertEquals(HudPreset.BOTTOM_RIGHT, HudPreset.fromName(" BOTTOM_RIGHT "));
        assertEquals(HudPreset.ABOVE_HOTBAR, HudPreset.fromName("nonexistent"));
        assertEquals(HudPreset.ABOVE_HOTBAR, HudPreset.fromName(null));
        assertEquals(HudPreset.ABOVE_HOTBAR, HudPreset.fromName(""));
    }

    @Test
    public void saveAndLoadRoundTripPreservesSettings(@TempDir Path tempDir) {
        Path configFile = tempDir.resolve("yunosbosses_hud.json");

        HudConfig original = new HudConfig(HudPreset.BOTTOM_RIGHT, 0.85F);
        original.saveTo(configFile);

        assertTrue(Files.exists(configFile));

        HudConfig loaded = HudConfig.loadFrom(configFile);
        assertEquals(HudPreset.BOTTOM_RIGHT, loaded.getPreset());
        assertEquals(0.85F, loaded.getScale(), 0.0001F);
        assertEquals(85, loaded.getScalePercent());
        assertFalse(loaded.isDefault());
    }

    @Test
    public void loadClampsOutOfRangeValuesAndHandlesCorruptJson(@TempDir Path tempDir) throws Exception {
        Path outOfRange = tempDir.resolve("out_of_range.json");
        Files.writeString(outOfRange, "{\"preset\":\"TOP_LEFT\",\"scale\":99.0}", StandardCharsets.UTF_8);

        HudConfig clamped = HudConfig.loadFrom(outOfRange);
        assertEquals(HudPreset.TOP_LEFT, clamped.getPreset());
        assertEquals(HudConfig.MAX_SCALE, clamped.getScale(), 0.0001F);

        Path corrupt = tempDir.resolve("corrupt.json");
        Files.writeString(corrupt, "{not valid json", StandardCharsets.UTF_8);

        HudConfig fallback = HudConfig.loadFrom(corrupt);
        assertTrue(fallback.isDefault());
    }

    @Test
    public void resetRestoresDefaultPresetAndScale() {
        HudConfig config = new HudConfig(HudPreset.TOP_RIGHT, 1.20F);
        assertFalse(config.isDefault());

        config.resetToDefaults();
        assertTrue(config.isDefault());
        assertEquals(HudConfig.DEFAULT_PRESET, config.getPreset());
        assertEquals(HudConfig.DEFAULT_SCALE, config.getScale(), 0.0001F);
    }
}
