package com.yuno.yunosbosses.render;

import com.yuno.yunosbosses.YunosBosses;
import com.yuno.yunosbosses.component.ModEntityComponents;
import com.yuno.yunosbosses.config.HudConfig;
import com.yuno.yunosbosses.spell.InnateHudData;
import com.yuno.yunosbosses.spell.Spell;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gl.RenderPipelines;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.Util;

public class ManaHudRenderer {
    private static final Identifier MANA_BAR_BACKGROUND = Identifier.of(YunosBosses.MOD_ID, "textures/gui/mana_bar_background.png");
    private static final Identifier MANA_BAR_FILLING = Identifier.of(YunosBosses.MOD_ID, "textures/gui/mana_bar_filling.png");
    private static final Identifier MANA_BAR_BACKGROUND_MINI = Identifier.of(YunosBosses.MOD_ID, "textures/gui/mana_bar_background_mini.png");
    private static final Identifier MANA_BAR_FILLING_MINI = Identifier.of(YunosBosses.MOD_ID, "textures/gui/mana_bar_filling_mini.png");

    private static final int BAR_WIDTH = 202;
    private static final int FILL_WIDTH = 198;
    private static final int MINI_BAR_WIDTH = 112;
    private static final int MINI_FILL_WIDTH = 108;
    private static final int BAR_HEIGHT = 17;
    private static final int FILL_START_X = 2;

    private static final int CORNER_MARGIN_X = 10;
    private static final int CORNER_MARGIN_Y = 10;
    private static final int ABOVE_HOTBAR_BOTTOM_OFFSET = 51;

    // Texture row V offsets inside mana_bar_filling.png and mana_bar_filling_mini.png (256x256)
    private static final float V_NORMAL_BLUE = 0.0F;
    private static final float V_HIGHLIGHT_LIGHT_BLUE = 17.0F;
    private static final float V_INSUFFICIENT_RED = 34.0F;
    private static final float V_DRAIN_TRAIL_WHITE = 51.0F;

    // Sample placeholder entries shown only inside HUD Settings live preview if the player has none active
    private static final Text PREVIEW_SAMPLE_SPELL = Text.literal("Sample Spell");
    private static final InnateHudData PREVIEW_SAMPLE_LEFT = new InnateHudData("Speed: 10/15", 0xFF55FFFF);
    private static final InnateHudData PREVIEW_SAMPLE_RIGHT = new InnateHudData("Frame: 75%", 0xFF55FF55);

    // Smooth animation state for mana bar & trailing spell-drain effect
    private static float displayedMana = -1.0F;
    private static float trailingMana = -1.0F;
    private static float trailHoldSeconds = 0.0F;
    private static long lastRenderTimeMs = 0L;

    public static void renderManaBar(DrawContext guiGraphics, int screenWidth, int screenHeight, ClientPlayerEntity player) {
        renderInternal(guiGraphics, screenWidth, screenHeight, player, false);
    }

    /**
     * Renders the HUD overlay in live-preview mode for the HUD Settings screen.
     * Displays placeholder spell/innate text when the player has none equipped so all
     * elements can be positioned and scaled accurately.
     */
    public static void renderHudPreview(DrawContext guiGraphics, int screenWidth, int screenHeight, ClientPlayerEntity player) {
        renderInternal(guiGraphics, screenWidth, screenHeight, player, true);
    }

    private static void renderInternal(
            DrawContext guiGraphics,
            int screenWidth,
            int screenHeight,
            ClientPlayerEntity player,
            boolean previewMode
    ) {
        var manaComponent = ModEntityComponents.MANA.get(player);
        var spellComponent = ModEntityComponents.SPELL_DATA.get(player);
        Spell activeSpell = spellComponent.getActiveSpell();
        Spell[] equippedSpells = spellComponent.getEquippedSpells();

        float mana = manaComponent.getMana();
        float maxMana = manaComponent.getMaxMana();
        float spellCost = (activeSpell != null) ? activeSpell.getManaCost(player) : 0.0F;

        updateAnimatedMana(mana, maxMana);

        HudConfig config = HudConfig.get();
        HudConfig.HudPreset preset = config.getPreset();
        float scale = config.getScale();

        // Use the compact mini bar textures & dimensions for corner presets
        boolean useMiniBar = preset.isCorner();
        Identifier backgroundTexture = useMiniBar ? MANA_BAR_BACKGROUND_MINI : MANA_BAR_BACKGROUND;
        Identifier fillingTexture = useMiniBar ? MANA_BAR_FILLING_MINI : MANA_BAR_FILLING;
        int barWidth = useMiniBar ? MINI_BAR_WIDTH : BAR_WIDTH;
        int fillWidth = useMiniBar ? MINI_FILL_WIDTH : FILL_WIDTH;

        // Gather text data before positioning so preview bounds & edge clamping are exact
        boolean isTransformed = ModEntityComponents.TRANSFORMATION_DATA.get(player).isTransformed();
        Text manaText = isTransformed
                ? Text.literal("\"Nah, I'd Win\" (V)")
                : Text.literal((int) mana + "/" + (int) maxMana);
        int manaTextColor = isTransformed ? 0xFFFF0000 : 0xFFFFFFFF;

        Text spellName = (activeSpell != null) ? activeSpell.getName() : (previewMode ? PREVIEW_SAMPLE_SPELL : null);
        int spellNameColor = (activeSpell != null) ? 0xFFAA00AA : 0xCCAA55CC;

        Spell innateSpell = null;
        for (Spell spell : equippedSpells) {
            if (spell != null && spell.isInnateTechnique()) {
                innateSpell = spell;
                break;
            }
        }

        InnateHudData leftData = (innateSpell != null) ? innateSpell.getLeftInnateHudData(player, spellComponent) : null;
        InnateHudData rightData = (innateSpell != null) ? innateSpell.getRightInnateHudData(player, spellComponent) : null;
        if (previewMode && leftData == null && rightData == null) {
            leftData = PREVIEW_SAMPLE_LEFT;
            rightData = PREVIEW_SAMPLE_RIGHT;
        }

        boolean hasLeftInnate = leftData != null && leftData.text() != null;
        boolean hasRightInnate = rightData != null && rightData.text() != null;
        boolean hasAnyInnate = hasLeftInnate || hasRightInnate;

        // Compute screen anchor & local bar coordinates for the chosen preset
        float anchorX;
        float anchorY;
        int barX;
        int barY;

        switch (preset) {
            case TOP_LEFT -> {
                anchorX = CORNER_MARGIN_X;
                anchorY = CORNER_MARGIN_Y;
                barX = 0;
                barY = 0;
            }
            case TOP_RIGHT -> {
                anchorX = screenWidth - CORNER_MARGIN_X;
                anchorY = CORNER_MARGIN_Y;
                barX = -barWidth;
                barY = 0;
            }
            case BOTTOM_LEFT -> {
                anchorX = CORNER_MARGIN_X;
                anchorY = screenHeight - CORNER_MARGIN_Y;
                barX = 0;
                barY = -BAR_HEIGHT;
            }
            case BOTTOM_RIGHT -> {
                anchorX = screenWidth - CORNER_MARGIN_X;
                anchorY = screenHeight - CORNER_MARGIN_Y;
                barX = -barWidth;
                barY = -BAR_HEIGHT;
            }
            case ABOVE_HOTBAR -> {
                anchorX = screenWidth / 2.0F;
                anchorY = screenHeight - ABOVE_HOTBAR_BOTTOM_OFFSET;
                barX = -barWidth / 2;
                barY = -BAR_HEIGHT;
            }
            default -> {
                anchorX = screenWidth / 2.0F;
                anchorY = screenHeight - ABOVE_HOTBAR_BOTTOM_OFFSET;
                barX = -barWidth / 2;
                barY = -BAR_HEIGHT;
            }
        }

        TextRenderer textRenderer = MinecraftClient.getInstance().textRenderer;
        int centerX = barX + barWidth / 2;

        // Compute local Y coordinates for text rows
        int manaTextY;
        int spellTextY;
        int innateBaseY;

        if (!preset.isCorner()) {
            // Original centered layout: mana & innate details at barY - 10, spell name above at barY - 22
            manaTextY = barY - 10;
            spellTextY = manaTextY - 12;
            innateBaseY = barY - 10;
        } else if (preset.isTop()) {
            // Top corners: bar at top edge, text flows cleanly downward beneath it
            manaTextY = barY + BAR_HEIGHT + 3;
            spellTextY = manaTextY + 11;
            innateBaseY = (spellName != null) ? (spellTextY + 11) : (manaTextY + 11);
        } else {
            // Bottom corners: bar at bottom edge, text flows cleanly upward above it
            manaTextY = barY - 10;
            spellTextY = manaTextY - 11;
            innateBaseY = (spellName != null) ? (spellTextY - 11) : (manaTextY - 11);
        }

        // Compute X positions for spell name, mana text, and innate text
        int manaWidth = textRenderer.getWidth(manaText);
        int manaDrawX = clampCornerTextX(centerX - manaWidth / 2, manaWidth, barX, barWidth, preset);

        int spellWidth = (spellName != null) ? textRenderer.getWidth(spellName) : 0;
        int spellDrawX = (spellName != null)
                ? clampCornerTextX(centerX - spellWidth / 2, spellWidth, barX, barWidth, preset)
                : 0;

        int leftW = hasLeftInnate ? textRenderer.getWidth(leftData.text()) : 0;
        int rightW = hasRightInnate ? textRenderer.getWidth(rightData.text()) : 0;
        int leftDrawX = 0;
        int rightDrawX = 0;
        int leftInnateY = innateBaseY;
        int rightInnateY = innateBaseY;

        if (!preset.isCorner()) {
            int gap = 10;
            leftDrawX = barX - gap - leftW;
            rightDrawX = barX + barWidth + gap;
        } else if (hasLeftInnate && hasRightInnate) {
            if (leftW + 6 + rightW <= barWidth) {
                leftDrawX = barX;
                rightDrawX = barX + barWidth - rightW;
            } else {
                // Stack innate details vertically so compact corner HUD never overflows the screen edge
                leftDrawX = clampCornerTextX(centerX - leftW / 2, leftW, barX, barWidth, preset);
                rightDrawX = clampCornerTextX(centerX - rightW / 2, rightW, barX, barWidth, preset);
                if (preset.isTop()) {
                    leftInnateY = innateBaseY;
                    rightInnateY = innateBaseY + 11;
                } else {
                    leftInnateY = innateBaseY - 11;
                    rightInnateY = innateBaseY;
                }
            }
        } else if (hasLeftInnate) {
            leftDrawX = clampCornerTextX(centerX - leftW / 2, leftW, barX, barWidth, preset);
        } else if (hasRightInnate) {
            rightDrawX = clampCornerTextX(centerX - rightW / 2, rightW, barX, barWidth, preset);
        }

        guiGraphics.getMatrices().pushMatrix();
        guiGraphics.getMatrices().translate(anchorX, anchorY);
        guiGraphics.getMatrices().scale(scale, scale);

        // Optional subtle bounding box highlight while adjusting settings in live preview
        if (previewMode) {
            int minX = barX;
            int maxX = barX + barWidth;
            int minY = barY;
            int maxY = barY + BAR_HEIGHT;

            minX = Math.min(minX, manaDrawX);
            maxX = Math.max(maxX, manaDrawX + manaWidth);
            minY = Math.min(minY, manaTextY);
            maxY = Math.max(maxY, manaTextY + 9);

            if (spellName != null) {
                minX = Math.min(minX, spellDrawX);
                maxX = Math.max(maxX, spellDrawX + spellWidth);
                minY = Math.min(minY, spellTextY);
                maxY = Math.max(maxY, spellTextY + 9);
            }
            if (hasLeftInnate) {
                minX = Math.min(minX, leftDrawX);
                maxX = Math.max(maxX, leftDrawX + leftW);
                minY = Math.min(minY, leftInnateY);
                maxY = Math.max(maxY, leftInnateY + 9);
            }
            if (hasRightInnate) {
                minX = Math.min(minX, rightDrawX);
                maxX = Math.max(maxX, rightDrawX + rightW);
                minY = Math.min(minY, rightInnateY);
                maxY = Math.max(maxY, rightInnateY + 9);
            }

            int pad = 3;
            guiGraphics.fill(minX - pad, minY - pad, maxX + pad, maxY + pad, 0x1E89DCEB);
            guiGraphics.drawBorder(minX - pad, minY - pad, (maxX - minX) + pad * 2, (maxY - minY) + pad * 2, 0x8089DCEB);
        }

        // 1. Draw background bar texture
        guiGraphics.drawTexture(
                RenderPipelines.GUI_TEXTURED,
                backgroundTexture,
                barX, barY,
                0.0F, 0.0F,
                barWidth, BAR_HEIGHT,
                256, 256
        );

        if (maxMana > 0.0F) {
            int filledPx = toFillPixels(displayedMana, maxMana, fillWidth);
            int trailingPx = toFillPixels(trailingMana, maxMana, fillWidth);

            if (activeSpell != null && spellCost > 0.0F) {
                int costPx = Math.max(1, Math.round(Math.min(1.0F, spellCost / maxMana) * fillWidth));

                if (mana >= spellCost) {
                    // Enough mana: normal blue for remaining mana, lighter sky-cyan highlight for the section that will be drained
                    int previewCostPx = Math.min(filledPx, costPx);
                    int remainPx = Math.max(0, filledPx - previewCostPx);

                    drawBarSlice(guiGraphics, fillingTexture, barX, barY, fillWidth, 0, remainPx, V_NORMAL_BLUE, 0xFFFFFFFF);
                    drawBarSlice(guiGraphics, fillingTexture, barX, barY, fillWidth, remainPx, filledPx, V_HIGHLIGHT_LIGHT_BLUE, 0xFFFFFFFF);
                } else {
                    // Not enough mana: highlight current mana in crimson red + dim red ghost bar up to required spell cost
                    int targetCostPx = Math.min(fillWidth, costPx);

                    if (targetCostPx > filledPx) {
                        drawBarSlice(guiGraphics, fillingTexture, barX, barY, fillWidth, filledPx, targetCostPx, V_INSUFFICIENT_RED, 0x75B84040);
                    }
                    drawBarSlice(guiGraphics, fillingTexture, barX, barY, fillWidth, 0, filledPx, V_INSUFFICIENT_RED, 0xFFFFFFFF);
                }
            } else {
                // No active spell cost: draw standard blue mana fill
                drawBarSlice(guiGraphics, fillingTexture, barX, barY, fillWidth, 0, filledPx, V_NORMAL_BLUE, 0xFFFFFFFF);
            }

            // Draw smooth trailing drain afterimage when mana was just spent
            if (trailingPx > filledPx) {
                drawBarSlice(guiGraphics, fillingTexture, barX, barY, fillWidth, filledPx, trailingPx, V_DRAIN_TRAIL_WHITE, 0xD8FFFFFF);
            }
        }

        // 2. Render active spell name
        if (spellName != null) {
            guiGraphics.drawTextWithShadow(textRenderer, spellName, spellDrawX, spellTextY, spellNameColor);
        }

        // 3. Render mana count / transformed indicator
        guiGraphics.drawTextWithShadow(textRenderer, manaText, manaDrawX, manaTextY, manaTextColor);

        // 4. Render Innate Technique HUD details
        if (hasAnyInnate) {
            if (hasLeftInnate) {
                guiGraphics.drawTextWithShadow(textRenderer, leftData.text(), leftDrawX, leftInnateY, leftData.color());
            }
            if (hasRightInnate) {
                guiGraphics.drawTextWithShadow(textRenderer, rightData.text(), rightDrawX, rightInnateY, rightData.color());
            }
        }

        guiGraphics.getMatrices().popMatrix();
    }

    private static int clampCornerTextX(int desiredX, int textWidth, int barX, int barWidth, HudConfig.HudPreset preset) {
        if (!preset.isCorner()) {
            return desiredX;
        }
        if (preset.isRight()) {
            return Math.min(barX + barWidth - textWidth, desiredX);
        }
        return Math.max(barX, desiredX);
    }

    private static int toFillPixels(float value, float maxMana, int fillWidth) {
        if (value <= 0.05F || maxMana <= 0.0F) {
            return 0;
        }
        float ratio = Math.max(0.0F, Math.min(1.0F, value / maxMana));
        return Math.max(1, Math.round(ratio * fillWidth));
    }

    private static void drawBarSlice(
            DrawContext guiGraphics,
            Identifier fillingTexture,
            int barX,
            int barY,
            int fillWidth,
            int startPx,
            int endPx,
            float vOffset,
            int color
    ) {
        int clampedStart = Math.max(0, Math.min(fillWidth, startPx));
        int clampedEnd = Math.max(0, Math.min(fillWidth, endPx));
        int width = clampedEnd - clampedStart;
        if (width <= 0) {
            return;
        }

        int drawX = barX + FILL_START_X + clampedStart;
        float uOffset = (float) (FILL_START_X + clampedStart);

        guiGraphics.drawTexture(
                RenderPipelines.GUI_TEXTURED,
                fillingTexture,
                drawX, barY,
                uOffset, vOffset,
                width, BAR_HEIGHT,
                256, 256,
                color
        );
    }

    private static void updateAnimatedMana(float targetMana, float maxMana) {
        long now = Util.getMeasuringTimeMs();
        float dt = (lastRenderTimeMs == 0L) ? 0.0F : Math.min(0.1F, (now - lastRenderTimeMs) / 1000.0F);
        lastRenderTimeMs = now;

        if (displayedMana < 0.0F || maxMana <= 0.0F) {
            displayedMana = targetMana;
            trailingMana = targetMana;
            trailHoldSeconds = 0.0F;
            return;
        }

        displayedMana = Math.min(displayedMana, maxMana);
        trailingMana = Math.min(trailingMana, maxMana);

        // If a discrete chunk of mana was spent (e.g. spell cast), hold the trailing bar briefly before shrinking
        if (targetMana < displayedMana - 1.5F && trailingMana <= displayedMana + 0.5F) {
            trailHoldSeconds = 0.18F;
        }

        // Smoothly interpolate primary displayed mana toward actual mana
        float diff = targetMana - displayedMana;
        if (Math.abs(diff) < 0.05F) {
            displayedMana = targetMana;
        } else {
            float speed = (diff < 0.0F) ? 20.0F : 12.0F;
            displayedMana += diff * Math.min(1.0F, speed * dt);
        }

        // Update trailing drain bar
        if (trailingMana < displayedMana) {
            trailingMana = displayedMana;
            trailHoldSeconds = 0.0F;
        } else if (trailingMana > displayedMana) {
            if (trailHoldSeconds > 0.0F) {
                trailHoldSeconds = Math.max(0.0F, trailHoldSeconds - dt);
            } else {
                float trailDiff = displayedMana - trailingMana;
                if (Math.abs(trailDiff) < 0.1F) {
                    trailingMana = displayedMana;
                } else {
                    trailingMana += trailDiff * Math.min(1.0F, 6.5F * dt);
                }
            }
        }
    }
}
