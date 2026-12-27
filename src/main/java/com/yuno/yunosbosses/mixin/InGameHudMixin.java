package com.yuno.yunosbosses.mixin;

import com.yuno.yunosbosses.component.ModEntityComponents;
import com.yuno.yunosbosses.render.ManaHudRenderer;
import com.yuno.yunosbosses.render.gui.HudSettingsScreen;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.hud.InGameHud;
import net.minecraft.client.render.RenderTickCounter;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(InGameHud.class)
public abstract class InGameHudMixin {

    @Shadow @Final private MinecraftClient client;

    @Inject(method = "render", at = @At("HEAD"))
    private void renderManaBarUnderneath(DrawContext context, RenderTickCounter tickCounter, CallbackInfo ci) {
        if (this.client.player != null
                && !this.client.options.hudHidden
                && !this.client.player.isSpectator()
                && !(this.client.currentScreen instanceof HudSettingsScreen)) {
            int width = this.client.getWindow().getScaledWidth();
            int height = this.client.getWindow().getScaledHeight();

            ManaHudRenderer.renderManaBar(context, width, height, this.client.player);
        }
    }

    @Inject(method = "renderHotbar", at = @At("HEAD"), cancellable = true)
    private void hideHotbar(DrawContext context, RenderTickCounter tickCounter, CallbackInfo ci) {
        if (this.client.player != null) {
            var transformData = ModEntityComponents.TRANSFORMATION_DATA.get(this.client.player);
            if (transformData.isTransformed()) {
                // If transformed, cancel the drawing of the hotbar
                ci.cancel();
            }
        }
    }
}
