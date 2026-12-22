package com.yuno.yunosbosses.render.gui;

import com.yuno.yunosbosses.render.FlameArrowClientHelper;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.RenderTickCounter;
import net.minecraft.util.math.MathHelper;

/**
 * Renders cinematic screen-space effects for the Flame Arrow / Kamino spell:
 * - Warm pulsing furnace perimeter vignette while drawing the Flame Bow
 * - Searing solar-white -> golden-orange -> crimson detonation flash
 * - Sleek cinematic letterbox bars during Thermobaric Kamino Finisher
 */
public class FlameArrowHudOverlay implements HudRenderCallback {

    @Override
    public void onHudRender(DrawContext drawContext, RenderTickCounter tickCounter) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.player == null || client.options.hudHidden) return;

        float tickProgress = tickCounter.getTickProgress(false);
        float vignette = FlameArrowClientHelper.getHudChargeVignette(tickProgress);
        float flashIntensity = FlameArrowClientHelper.getHudFlashIntensity(tickProgress);
        float flashProgress = FlameArrowClientHelper.getHudFlashProgress(tickProgress);
        float letterbox = FlameArrowClientHelper.getHudLetterboxAmount(tickProgress);

        if (vignette <= 0.002f && flashIntensity <= 0.002f && letterbox <= 0.002f) {
            return;
        }

        int width = client.getWindow().getScaledWidth();
        int height = client.getWindow().getScaledHeight();

        // 1. Warm Furnace Heat-Aura Vignette while charging or smoldering after detonation
        if (vignette > 0.002f) {
            float pulse = 0.90f + 0.10f * MathHelper.sin((System.currentTimeMillis() % 10000L) * 0.015f);
            float v = MathHelper.clamp(vignette * pulse, 0.0f, 1.0f);

            int edgeAlpha = (int) (v * 115.0f);
            int topBottomBand = Math.max(24, (int) (height * (0.16f + v * 0.10f)));
            int edgeColor = (edgeAlpha << 24) | 0xFF4A08;
            int innerClear = 0x00FF7700;

            // Smooth vertical gradient vignette top & bottom
            drawContext.fillGradient(0, 0, width, topBottomBand, edgeColor, innerClear);
            drawContext.fillGradient(0, height - topBottomBand, width, height, innerClear, edgeColor);

            // Soft layered side heat glow strips
            int sideWidth = Math.max(20, (int) (width * (0.10f + v * 0.06f)));
            int strips = 6;
            for (int i = 0; i < strips; i++) {
                float frac = 1.0f - ((float) i / strips);
                int stripAlpha = (int) (v * 72.0f * frac * frac);
                if (stripAlpha <= 0) continue;
                int c = (stripAlpha << 24) | 0xFF3A05;
                int x0 = (i * sideWidth) / strips;
                int x1 = ((i + 1) * sideWidth) / strips;
                drawContext.fill(x0, 0, x1, height, c);
                drawContext.fill(width - x1, 0, width - x0, height, c);
            }
        }

        // 2. Searing Detonation Flash (blinding solar white -> incandescent gold-orange -> ember crimson)
        if (flashIntensity > 0.002f) {
            int r, g, b;
            if (flashProgress < 0.20f) {
                // Blinding white-gold peak
                float t = flashProgress / 0.20f;
                r = 255;
                g = (int) MathHelper.lerp(t, 252, 224);
                b = (int) MathHelper.lerp(t, 238, 128);
            } else if (flashProgress < 0.58f) {
                // Molten solar gold -> fiery orange
                float t = (flashProgress - 0.20f) / 0.38f;
                r = 255;
                g = (int) MathHelper.lerp(t, 224, 118);
                b = (int) MathHelper.lerp(t, 128, 18);
            } else {
                // Smoldering deep crimson afterglow
                float t = (flashProgress - 0.58f) / 0.42f;
                r = (int) MathHelper.lerp(t, 255, 195);
                g = (int) MathHelper.lerp(t, 118, 28);
                b = (int) MathHelper.lerp(t, 18, 6);
            }

            int fullAlpha = (int) (MathHelper.clamp(flashIntensity, 0.0f, 0.78f) * 255.0f);
            if (fullAlpha > 0) {
                int argb = (fullAlpha << 24) | (r << 16) | (g << 8) | b;
                drawContext.fill(0, 0, width, height, argb);
            }
        }

        // 3. Sleek Cinematic Letterbox Bars for Thermobaric Kamino Finisher (skip if Domain Cutscene owns them)
        if (letterbox > 0.002f && DomainCutsceneManager.ticksRemaining <= 0) {
            float eased = 1.0f - (float) Math.pow(1.0f - MathHelper.clamp(letterbox, 0.0f, 1.0f), 3);
            int barHeight = (int) (height * 0.072f * eased);
            if (barHeight > 0) {
                int barAlpha = (int) (215.0f * eased);
                int barColor = (barAlpha << 24);
                drawContext.fill(0, 0, width, barHeight, barColor);
                drawContext.fill(0, height - barHeight, width, height, barColor);

                // Hairline incandescent furnace rim on inner edge of cinema bars
                int rimAlpha = (int) (130.0f * eased);
                int rimColor = (rimAlpha << 24) | 0xFF6A14;
                drawContext.fill(0, barHeight, width, barHeight + 1, rimColor);
                drawContext.fill(0, height - barHeight - 1, width, height - barHeight, rimColor);
            }
        }
    }
}
