package com.yuno.yunosbosses.render.gui;

import com.yuno.yunosbosses.config.HudConfig;
import com.yuno.yunosbosses.config.HudConfig.HudPreset;
import com.yuno.yunosbosses.event.ModKeybindings;
import com.yuno.yunosbosses.render.ManaHudRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;

/**
 * Minimal client-side settings screen for customizing the position preset and unified scale
 * of the Mana Bar, active spell name, and innate technique HUD overlay with a live preview.
 */
public class HudSettingsScreen extends Screen {

    private static final int PANEL_W = 216;
    private static final int PANEL_H = 156;

    private static final int PAD_X = 10;
    private static final int HALF_BTN_W = 96;
    private static final int FULL_BTN_W = 196;
    private static final int BTN_H = 16;

    private static final int STEP_BTN_W = 14;
    private static final int SLIDER_H = 14;
    private static final int SLIDER_W = 160;

    private final Screen parent;

    private int panelX;
    private int panelY;
    private boolean draggingSlider = false;

    public HudSettingsScreen(Screen parent) {
        super(Text.literal("HUD Settings"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        super.init();
        this.panelX = (this.width - PANEL_W) / 2;
        this.panelY = Math.max(10, (this.height - PANEL_H) / 2 - 14);
    }

    @Override
    public void renderBackground(DrawContext context, int mouseX, int mouseY, float delta) {
        // Light backdrop so the player can clearly see the hotbar and live HUD preview
        context.fill(0, 0, this.width, this.height, 0x55080A12);
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);

        // Render live HUD preview on top of the light backdrop so it stays bright and clear
        if (this.client != null && this.client.player != null) {
            ManaHudRenderer.renderHudPreview(context, this.width, this.height, this.client.player);
        }

        HudConfig config = HudConfig.get();

        // Main panel background & border matching SpellInventoryScreen's palette
        context.fill(panelX, panelY, panelX + PANEL_W, panelY + PANEL_H, 0xEE161926);
        context.drawBorder(panelX, panelY, PANEL_W, PANEL_H, 0xFF488885);

        // Header
        context.drawText(this.textRenderer, "HUD SETTINGS", panelX + PAD_X, panelY + 9, 0xFFE0F8F5, false);
        String previewTag = "Live Preview";
        int tagW = this.textRenderer.getWidth(previewTag);
        context.drawText(this.textRenderer, previewTag, panelX + PANEL_W - PAD_X - tagW, panelY + 9, 0xFF6C9A98, false);

        // Subtle divider
        context.fill(panelX + PAD_X, panelY + 21, panelX + PANEL_W - PAD_X, panelY + 22, 0xFF2D4648);

        // Section 1: Position Presets
        context.drawText(this.textRenderer, "Position Preset", panelX + PAD_X, panelY + 26, 0xFF8892B0, false);

        int leftColX = panelX + PAD_X;
        int rightColX = panelX + PAD_X + HALF_BTN_W + 4;

        drawPresetButton(context, HudPreset.TOP_LEFT, "Top Left", leftColX, panelY + 38, HALF_BTN_W, BTN_H, config.getPreset(), mouseX, mouseY);
        drawPresetButton(context, HudPreset.TOP_RIGHT, "Top Right", rightColX, panelY + 38, HALF_BTN_W, BTN_H, config.getPreset(), mouseX, mouseY);
        drawPresetButton(context, HudPreset.ABOVE_HOTBAR, "Above Hotbar (Default)", leftColX, panelY + 58, FULL_BTN_W, BTN_H, config.getPreset(), mouseX, mouseY);
        drawPresetButton(context, HudPreset.BOTTOM_LEFT, "Bottom Left", leftColX, panelY + 78, HALF_BTN_W, BTN_H, config.getPreset(), mouseX, mouseY);
        drawPresetButton(context, HudPreset.BOTTOM_RIGHT, "Bottom Right", rightColX, panelY + 78, HALF_BTN_W, BTN_H, config.getPreset(), mouseX, mouseY);

        // Section 2: Unified HUD Scale
        context.drawText(this.textRenderer, "HUD Scale", panelX + PAD_X, panelY + 100, 0xFF8892B0, false);
        String scaleText = config.getScalePercent() + "%";
        int scaleTextW = this.textRenderer.getWidth(scaleText);
        context.drawText(this.textRenderer, scaleText, panelX + PANEL_W - PAD_X - scaleTextW, panelY + 100, 0xFF89DCEB, false);

        int sliderRowY = panelY + 111;
        int minusX = panelX + PAD_X;
        int sliderX = minusX + STEP_BTN_W + 4;
        int plusX = sliderX + SLIDER_W + 4;

        boolean canDecrease = config.getScale() > HudConfig.MIN_SCALE + 0.001F;
        boolean canIncrease = config.getScale() < HudConfig.MAX_SCALE - 0.001F;

        drawStepButton(context, "-", minusX, sliderRowY, canDecrease, mouseX, mouseY);
        drawScaleSlider(context, sliderX, sliderRowY, SLIDER_W, SLIDER_H, config.getScale(), mouseX, mouseY);
        drawStepButton(context, "+", plusX, sliderRowY, canIncrease, mouseX, mouseY);

        // Footer buttons: [ Reset ] and [ Done ]
        int footerY = panelY + 132;
        int footerBtnW = 68;
        int resetX = panelX + PAD_X;
        int doneX = panelX + PANEL_W - PAD_X - footerBtnW;

        boolean canReset = !config.isDefault();
        boolean hoveringReset = canReset && isHovering(resetX, footerY, footerBtnW, BTN_H, mouseX, mouseY);
        int resetBg = !canReset ? 0xFF1B1E2C : (hoveringReset ? 0xFF3A2835 : 0xFF261E28);
        int resetBorder = !canReset ? 0xFF313548 : (hoveringReset ? 0xFFE78284 : 0xFF6B3E47);
        int resetTextCol = !canReset ? 0xFF5A6075 : 0xFFF2C8CE;
        context.fill(resetX, footerY, resetX + footerBtnW, footerY + BTN_H, resetBg);
        context.drawBorder(resetX, footerY, footerBtnW, BTN_H, resetBorder);
        context.drawCenteredTextWithShadow(this.textRenderer, "Reset", resetX + footerBtnW / 2, footerY + 4, resetTextCol);

        boolean hoveringDone = isHovering(doneX, footerY, footerBtnW, BTN_H, mouseX, mouseY);
        int doneBg = hoveringDone ? 0xFF2D5558 : 0xFF1E3A40;
        int doneBorder = hoveringDone ? 0xFF89DCEB : 0xFF488885;
        context.fill(doneX, footerY, doneX + footerBtnW, footerY + BTN_H, doneBg);
        context.drawBorder(doneX, footerY, footerBtnW, BTN_H, doneBorder);
        context.drawCenteredTextWithShadow(this.textRenderer, "Done", doneX + footerBtnW / 2, footerY + 4, 0xFFE0F8F5);
    }

    private void drawPresetButton(
            DrawContext context,
            HudPreset preset,
            String label,
            int x,
            int y,
            int w,
            int h,
            HudPreset activePreset,
            int mouseX,
            int mouseY
    ) {
        boolean isActive = (preset == activePreset);
        boolean hovering = isHovering(x, y, w, h, mouseX, mouseY);

        int bg = isActive
                ? (hovering ? 0xFF2A4A58 : 0xFF1F3A47)
                : (hovering ? 0xFF282C42 : 0xFF1C1F30);
        int border = isActive
                ? 0xFF89DCEB
                : (hovering ? 0xFF488885 : 0xFF384358);
        int textCol = isActive
                ? 0xFFFFFFFF
                : (hovering ? 0xFFE0F8F5 : 0xFFCDD6F4);

        context.fill(x, y, x + w, y + h, bg);
        context.drawBorder(x, y, w, h, border);
        context.drawCenteredTextWithShadow(this.textRenderer, label, x + w / 2, y + 4, textCol);
    }

    private void drawStepButton(DrawContext context, String symbol, int x, int y, boolean enabled, int mouseX, int mouseY) {
        boolean hovering = enabled && isHovering(x, y, STEP_BTN_W, SLIDER_H, mouseX, mouseY);
        int bg = !enabled ? 0xFF191C29 : (hovering ? 0xFF2D384F : 0xFF202436);
        int border = !enabled ? 0xFF2E3245 : (hovering ? 0xFF89DCEB : 0xFF488885);
        int textCol = !enabled ? 0xFF555B70 : 0xFFE0F8F5;

        context.fill(x, y, x + STEP_BTN_W, y + SLIDER_H, bg);
        context.drawBorder(x, y, STEP_BTN_W, SLIDER_H, border);
        context.drawCenteredTextWithShadow(this.textRenderer, symbol, x + STEP_BTN_W / 2, y + 3, textCol);
    }

    private void drawScaleSlider(DrawContext context, int x, int y, int w, int h, float currentScale, int mouseX, int mouseY) {
        float range = HudConfig.MAX_SCALE - HudConfig.MIN_SCALE;
        float progress = Math.max(0.0F, Math.min(1.0F, (currentScale - HudConfig.MIN_SCALE) / range));
        float defaultProgress = (HudConfig.DEFAULT_SCALE - HudConfig.MIN_SCALE) / range;

        int trackY = y + (h - 6) / 2;
        int trackH = 6;

        // Track background
        context.fill(x, trackY, x + w, trackY + trackH, 0xFF101320);
        context.drawBorder(x, trackY, w, trackH, 0xFF384358);

        // Filled portion
        int fillW = Math.round(progress * (w - 2));
        if (fillW > 0) {
            context.fill(x + 1, trackY + 1, x + 1 + fillW, trackY + trackH - 1, 0xFF488885);
        }

        // Subtle 100% default tick mark
        int defaultTickX = x + Math.round(defaultProgress * (w - 1));
        context.fill(defaultTickX, y + 1, defaultTickX + 1, y + h - 1, 0x80F9E2AF);

        // Draggable thumb
        int thumbW = 6;
        int thumbX = x + Math.round(progress * (w - thumbW));
        boolean hovering = this.draggingSlider || isHovering(x, y, w, h, mouseX, mouseY);
        int thumbBg = hovering ? 0xFF89DCEB : 0xFFE0F8F5;
        context.fill(thumbX, y + 1, thumbX + thumbW, y + h - 1, thumbBg);
        context.drawBorder(thumbX, y + 1, thumbW, h - 2, 0xFF182430);
    }

    private void updateScaleFromMouseX(double mouseX) {
        int sliderX = panelX + PAD_X + STEP_BTN_W + 4;
        float ratio = (float) ((mouseX - sliderX) / (double) SLIDER_W);
        ratio = Math.max(0.0F, Math.min(1.0F, ratio));
        float targetScale = HudConfig.MIN_SCALE + ratio * (HudConfig.MAX_SCALE - HudConfig.MIN_SCALE);
        HudConfig.get().setScale(targetScale);
    }

    private void playClickSound() {
        if (this.client != null) {
            this.client.getSoundManager().play(PositionedSoundInstance.master(SoundEvents.UI_BUTTON_CLICK, 1.0F));
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != 0) {
            return super.mouseClicked(mouseX, mouseY, button);
        }

        HudConfig config = HudConfig.get();
        int mx = (int) mouseX;
        int my = (int) mouseY;

        int leftColX = panelX + PAD_X;
        int rightColX = panelX + PAD_X + HALF_BTN_W + 4;

        // Preset buttons
        if (isHovering(leftColX, panelY + 38, HALF_BTN_W, BTN_H, mx, my)) {
            config.setPreset(HudPreset.TOP_LEFT);
            playClickSound();
            return true;
        }
        if (isHovering(rightColX, panelY + 38, HALF_BTN_W, BTN_H, mx, my)) {
            config.setPreset(HudPreset.TOP_RIGHT);
            playClickSound();
            return true;
        }
        if (isHovering(leftColX, panelY + 58, FULL_BTN_W, BTN_H, mx, my)) {
            config.setPreset(HudPreset.ABOVE_HOTBAR);
            playClickSound();
            return true;
        }
        if (isHovering(leftColX, panelY + 78, HALF_BTN_W, BTN_H, mx, my)) {
            config.setPreset(HudPreset.BOTTOM_LEFT);
            playClickSound();
            return true;
        }
        if (isHovering(rightColX, panelY + 78, HALF_BTN_W, BTN_H, mx, my)) {
            config.setPreset(HudPreset.BOTTOM_RIGHT);
            playClickSound();
            return true;
        }

        // Scale controls
        int sliderRowY = panelY + 111;
        int minusX = panelX + PAD_X;
        int sliderX = minusX + STEP_BTN_W + 4;
        int plusX = sliderX + SLIDER_W + 4;

        if (isHovering(minusX, sliderRowY, STEP_BTN_W, SLIDER_H, mx, my)) {
            if (config.getScale() > HudConfig.MIN_SCALE + 0.001F) {
                config.setScale(config.getScale() - HudConfig.SCALE_STEP);
                playClickSound();
            }
            return true;
        }
        if (isHovering(plusX, sliderRowY, STEP_BTN_W, SLIDER_H, mx, my)) {
            if (config.getScale() < HudConfig.MAX_SCALE - 0.001F) {
                config.setScale(config.getScale() + HudConfig.SCALE_STEP);
                playClickSound();
            }
            return true;
        }
        if (isHovering(sliderX - 2, sliderRowY, SLIDER_W + 4, SLIDER_H, mx, my)) {
            this.draggingSlider = true;
            updateScaleFromMouseX(mouseX);
            return true;
        }

        // Footer buttons
        int footerY = panelY + 132;
        int footerBtnW = 68;
        int resetX = panelX + PAD_X;
        int doneX = panelX + PANEL_W - PAD_X - footerBtnW;

        if (!config.isDefault() && isHovering(resetX, footerY, footerBtnW, BTN_H, mx, my)) {
            config.resetToDefaults();
            playClickSound();
            return true;
        }
        if (isHovering(doneX, footerY, footerBtnW, BTN_H, mx, my)) {
            playClickSound();
            this.close();
            return true;
        }

        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double deltaX, double deltaY) {
        if (this.draggingSlider && button == 0) {
            updateScaleFromMouseX(mouseX);
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, deltaX, deltaY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (button == 0 && this.draggingSlider) {
            this.draggingSlider = false;
            return true;
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
        int sliderRowY = panelY + 111;
        if (isHovering(panelX + PAD_X, sliderRowY - 4, FULL_BTN_W, SLIDER_H + 8, (int) mouseX, (int) mouseY) && verticalAmount != 0.0) {
            HudConfig config = HudConfig.get();
            float delta = (verticalAmount > 0.0) ? HudConfig.SCALE_STEP : -HudConfig.SCALE_STEP;
            config.setScale(config.getScale() + delta);
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (ModKeybindings.openSpellInventoryKey.matchesKey(keyCode, scanCode)) {
            if (this.client != null) {
                this.client.setScreen(null);
            }
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public void close() {
        if (this.client != null) {
            this.client.setScreen(this.parent);
        }
    }

    @Override
    public void removed() {
        HudConfig.get().save();
        super.removed();
    }

    @Override
    public boolean shouldPause() {
        return false;
    }

    private boolean isHovering(int x, int y, int width, int height, int mouseX, int mouseY) {
        return mouseX >= x && mouseX < x + width && mouseY >= y && mouseY < y + height;
    }
}
