package com.yuno.yunosbosses.render;

import com.yuno.yunosbosses.mixin.GameRendererAccessor;
import com.yuno.yunosbosses.render.gui.DomainCutsceneManager;
import com.yuno.yunosbosses.util.ActiveBarrier;
import com.yuno.yunosbosses.util.BarrierManager;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.util.Identifier;

public class ShaderManager {

    // Post-processing effect ids
    public static final Identifier SHRINE_SHADER = Identifier.of("yunosbosses", "malevolent_shrine");
    public static final Identifier INVERT_SHADER = Identifier.of("yunosbosses", "malevolent_invert");
    public static final Identifier KAMINO_FLASH_SHADER = Identifier.of("yunosbosses", "kamino_flash");

    public static int flashTicks = 0;
    public static int kaminoFlashTicks = 0;

    public static void triggerFlash(int ticks) {
        flashTicks = Math.max(flashTicks, ticks);
    }

    public static void triggerKaminoFlash(int ticks) {
        kaminoFlashTicks = Math.max(kaminoFlashTicks, ticks);
    }

    /**
     * Triggers a 2-beat anime impact frame sequence for Thermobaric Kamino:
     * brief monochrome negative inversion immediately followed by blinding solar-furnace burn.
     */
    public static void triggerThermobaricImpactFrames(int invertTicks, int solarTicks) {
        flashTicks = Math.max(flashTicks, invertTicks);
        kaminoFlashTicks = Math.max(kaminoFlashTicks, invertTicks + solarTicks);
    }

    public static void clearDomainShaders(MinecraftClient client) {
        if (client == null || client.gameRenderer == null) return;
        boolean insideShrine = false;
        if (client.player != null) {
            for (ActiveBarrier barrier : BarrierManager.ACTIVE_BARRIERS_CLIENT) {
                double distanceSq = client.player.getPos().squaredDistanceTo(barrier.getPosition());
                boolean isShrine = barrier.getTexture() != null && barrier.getTexture().getPath().contains("shrine");
                if (isShrine && distanceSq <= (barrier.getRadius() * barrier.getRadius())) {
                    insideShrine = true;
                    break;
                }
            }
        }
        Identifier activeId = client.gameRenderer.getPostProcessorId();
        boolean activeInvert = DomainCutsceneManager.isInvertedFlashActive() || flashTicks > 0;
        boolean activeKamino = kaminoFlashTicks > 0;
        if (!insideShrine && SHRINE_SHADER.equals(activeId)) {
            client.gameRenderer.clearPostProcessor();
        } else if (!activeInvert && INVERT_SHADER.equals(activeId)) {
            client.gameRenderer.clearPostProcessor();
        } else if (!activeKamino && KAMINO_FLASH_SHADER.equals(activeId)) {
            client.gameRenderer.clearPostProcessor();
        }
    }

    public static void register() {
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (client.player == null || client.gameRenderer == null) return;

            if (flashTicks > 0) {
                flashTicks--;
            }
            if (kaminoFlashTicks > 0) {
                kaminoFlashTicks--;
            }

            boolean cutsceneFlash = DomainCutsceneManager.isInvertedFlashActive();
            boolean activeInvert = cutsceneFlash || (flashTicks > 0);

            // Priority 1: Inverted negative flash on cast activation / barrier explosion / thermobaric beat 1
            if (activeInvert) {
                if (!INVERT_SHADER.equals(client.gameRenderer.getPostProcessorId())) {
                    ((GameRendererAccessor) client.gameRenderer).invokeSetPostProcessor(INVERT_SHADER);
                }
                return;
            }

            // Priority 2: Kamino solar-furnace impact frame
            if (kaminoFlashTicks > 0) {
                if (!KAMINO_FLASH_SHADER.equals(client.gameRenderer.getPostProcessorId())) {
                    ((GameRendererAccessor) client.gameRenderer).invokeSetPostProcessor(KAMINO_FLASH_SHADER);
                }
                return;
            }

            boolean insideShrine = false;

            // Check if a player is inside the barrier
            for (ActiveBarrier barrier : BarrierManager.ACTIVE_BARRIERS_CLIENT) {
                double distanceSq = client.player.getPos().squaredDistanceTo(barrier.getPosition());

                // Identify if this barrier is Malevolent Shrine
                boolean isShrine = barrier.getTexture() != null && barrier.getTexture().getPath().contains("shrine");

                if (isShrine) {
                    if (distanceSq <= (barrier.getRadius() * barrier.getRadius())) {
                        insideShrine = true;
                        break;
                    }
                }
            }

            // LOAD OR UNLOAD SHADER
            if (insideShrine) {
                // If the shader isn't already loaded, turn it on!
                if (!SHRINE_SHADER.equals(client.gameRenderer.getPostProcessorId())) {
                    ((GameRendererAccessor) client.gameRenderer).invokeSetPostProcessor(SHRINE_SHADER);
                }
            } else {
                // If they step out or the domain ends, turn it off!
                Identifier activeId = client.gameRenderer.getPostProcessorId();
                if (SHRINE_SHADER.equals(activeId) || INVERT_SHADER.equals(activeId) || KAMINO_FLASH_SHADER.equals(activeId)) {
                    client.gameRenderer.clearPostProcessor();
                }
            }
        });
    }
}
