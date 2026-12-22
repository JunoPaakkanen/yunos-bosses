package com.yuno.yunosbosses.render;

import com.yuno.yunosbosses.entity.projectile.FlameArrowEntity;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.entity.EntityRenderer;
import net.minecraft.client.render.entity.EntityRendererFactory;
import net.minecraft.client.render.entity.state.EntityRenderState;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RotationAxis;
import org.joml.Matrix4f;

public class FlameArrowRenderer extends EntityRenderer<FlameArrowEntity, FlameArrowRenderer.FlameArrowRenderState> {
    private static final Identifier TEXTURE = Identifier.of("yunosbosses", "textures/entity/flame_arrow.png");

    public static class FlameArrowRenderState extends EntityRenderState {
        public float yaw;
        public float pitch;
        public float potency;
        public float animTime;
        public boolean isThermobaric;
        public boolean isSingleTarget;
    }

    public FlameArrowRenderer(EntityRendererFactory.Context context) {
        super(context);
    }

    @Override
    public FlameArrowRenderState createRenderState() {
        return new FlameArrowRenderState();
    }

    @Override
    public void updateRenderState(FlameArrowEntity entity, FlameArrowRenderState state, float tickDelta) {
        super.updateRenderState(entity, state, tickDelta);
        state.yaw = MathHelper.lerp(tickDelta, entity.lastYaw, entity.getYaw());
        state.pitch = MathHelper.lerp(tickDelta, entity.lastPitch, entity.getPitch());
        state.potency = entity.getPotency();
        state.animTime = entity.age + tickDelta;
        state.isThermobaric = entity.isThermobaricFinisher();
        state.isSingleTarget = entity.isSingleTargetOnly();
    }

    @Override
    public void render(FlameArrowRenderState state, MatrixStack matrices, VertexConsumerProvider vertexConsumers, int light) {
        matrices.push();

        // Orient along flight trajectory: +X points forward toward the arrowhead tip
        matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(state.yaw - 90.0F));
        matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(state.pitch));

        float scale = 1.0F + (state.potency * 0.20F);
        if (state.isThermobaric) {
            scale *= 1.55F;
        } else if (state.isSingleTarget) {
            scale *= 1.05F;
        }

        // Subtle heat-pulse shimmer
        float pulse = 1.0F + 0.045F * MathHelper.sin(state.animTime * 1.4F);
        matrices.scale(scale * 1.12F, scale * pulse, scale * pulse);

        // ============================================================
        // PASS 1: Emissive Textured Flame Cross-Planes (genuine glow in darkness)
        // ============================================================
        VertexConsumer texConsumer = vertexConsumers.getBuffer(RenderLayer.getEntityTranslucentEmissive(TEXTURE));
        MatrixStack.Entry entry = matrices.peek();

        float halfLength = 1.32F;
        float halfWidth = state.isSingleTarget ? 0.34F : 0.44F;

        int texR = 255;
        int texG = state.isSingleTarget ? 235 : (state.isThermobaric ? 220 : 210);
        int texB = state.isSingleTarget ? 190 : 120;

        for (int i = 0; i < 4; i++) {
            matrices.push();
            matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(i * 45.0F + state.animTime * 4.5F));
            MatrixStack.Entry rotEntry = matrices.peek();

            // Front face
            drawTexturedVertex(rotEntry, texConsumer, -halfLength, -halfWidth, 0.0F, 0.0F, 1.0F, texR, texG, texB, 235);
            drawTexturedVertex(rotEntry, texConsumer, halfLength, -halfWidth, 0.0F, 1.0F, 1.0F, texR, texG, texB, 245);
            drawTexturedVertex(rotEntry, texConsumer, halfLength, halfWidth, 0.0F, 1.0F, 0.0F, texR, texG, texB, 245);
            drawTexturedVertex(rotEntry, texConsumer, -halfLength, halfWidth, 0.0F, 0.0F, 0.0F, texR, texG, texB, 235);

            // Back face
            drawTexturedVertex(rotEntry, texConsumer, -halfLength, halfWidth, 0.0F, 0.0F, 0.0F, texR, texG, texB, 235);
            drawTexturedVertex(rotEntry, texConsumer, halfLength, halfWidth, 0.0F, 1.0F, 0.0F, texR, texG, texB, 245);
            drawTexturedVertex(rotEntry, texConsumer, halfLength, -halfWidth, 0.0F, 1.0F, 1.0F, texR, texG, texB, 245);
            drawTexturedVertex(rotEntry, texConsumer, -halfLength, -halfWidth, 0.0F, 0.0F, 1.0F, texR, texG, texB, 235);

            matrices.pop();
        }

        // ============================================================
        // PASS 2: Sculpted Additive Incandescent Core, Spearhead, Mach Cone & Helices
        // ============================================================
        VertexConsumer glow = vertexConsumers.getBuffer(RenderLayer.getLightning());
        Matrix4f mat = entry.getPositionMatrix();

        // Color palette tuned by Flame Arrow variant
        int coreR = 255;
        int coreG = state.isSingleTarget ? 255 : 248;
        int coreB = state.isSingleTarget ? 245 : (state.isThermobaric ? 220 : 195);

        int midR = 255;
        int midG = state.isSingleTarget ? 195 : (state.isThermobaric ? 145 : 135);
        int midB = state.isSingleTarget ? 95 : 22;

        int outerR = state.isThermobaric ? 255 : 240;
        int outerG = state.isSingleTarget ? 120 : 48;
        int outerB = state.isSingleTarget ? 35 : 8;

        // 2A. Sculpted 4-Sided Blinding Spearhead (+0.62 to +1.58)
        float tipX = 1.58F;
        float barbX = 0.72F;
        float barbRad = state.isSingleTarget ? 0.16F : 0.24F;
        drawDiamondCone(glow, mat, barbX, tipX, barbRad * 0.65F, coreR, coreG, coreB, 245);
        drawDiamondCone(glow, mat, barbX - 0.12F, tipX + 0.06F, barbRad * 1.15F, midR, midG, midB, 175);

        // Swept razor arrowhead fins
        for (int fin = 0; fin < 4; fin++) {
            float angle = fin * ((float) Math.PI * 0.5F);
            float cy = MathHelper.cos(angle);
            float cz = MathHelper.sin(angle);
            float rOuter = state.isSingleTarget ? 0.28F : 0.38F;
            drawDoubleQuad(glow, mat,
                    tipX - 0.04F, 0.0F, 0.0F,
                    barbX + 0.12F, cy * rOuter, cz * rOuter,
                    barbX - 0.34F, cy * (rOuter * 0.72F), cz * (rOuter * 0.72F),
                    barbX - 0.12F, 0.0F, 0.0F,
                    midR, midG, midB, 195);
        }

        // 2B. Incandescent Plasma Shaft Spine (-1.45 to +1.35)
        float shaftRadCore = state.isSingleTarget ? 0.055F : 0.075F;
        float shaftRadAura = state.isSingleTarget ? 0.125F : 0.175F;
        drawTube(glow, mat, -1.45F, 1.25F, shaftRadCore * 0.65F, shaftRadCore, 6, coreR, coreG, coreB, 245);
        drawTube(glow, mat, -1.55F, 1.32F, shaftRadAura * 0.55F, shaftRadAura, 8, midR, midG, midB, 145);

        // 2C. Swept Blazing Energy Fletching Wings at the Tail (-1.65 to -0.68)
        for (int fin = 0; fin < 4; fin++) {
            float angle = fin * ((float) Math.PI * 0.5F) + 0.785F;
            float cy = MathHelper.cos(angle);
            float cz = MathHelper.sin(angle);
            float fletchW = state.isSingleTarget ? 0.34F : 0.48F;
            drawDoubleQuad(glow, mat,
                    -0.68F, 0.0F, 0.0F,
                    -1.28F, cy * fletchW, cz * fletchW,
                    -1.78F, cy * (fletchW * 0.78F), cz * (fletchW * 0.78F),
                    -1.35F, 0.0F, 0.0F,
                    outerR, outerG, outerB, 170);
            drawDoubleQuad(glow, mat,
                    -0.78F, 0.0F, 0.0F,
                    -1.26F, cy * (fletchW * 0.55F), cz * (fletchW * 0.55F),
                    -1.60F, cy * (fletchW * 0.40F), cz * (fletchW * 0.40F),
                    -1.30F, 0.0F, 0.0F,
                    coreR, coreG, coreB, 210);
        }

        // 2D. Supersonic Mach / Heat Shock Cone trailing behind arrowhead
        float coneFrontX = 1.28F;
        float coneBackX = state.isThermobaric ? -0.35F : 0.05F;
        float coneBackR = state.isThermobaric ? 0.88F : (state.isSingleTarget ? 0.42F : 0.62F);
        drawMachCone(glow, mat, coneFrontX, coneBackX, 0.06F, coneBackR, 16,
                coreR, coreG, coreB, 165,
                outerR, outerG, outerB, 0);

        if (state.isThermobaric) {
            // Secondary wider pressure shock cone for Kamino Finisher!
            drawMachCone(glow, mat, 0.65F, -1.20F, 0.16F, 1.35F, 16,
                    midR, midG, midB, 130,
                    outerR, outerG, outerB, 0);
        }

        // 2E. Twin Spiraling Helical Flame Ribbons tightly twisting around the shaft
        int helixCount = state.isThermobaric ? 3 : 2;
        int helixSegs = 14;
        float helixSpin = state.animTime * 0.85F;
        for (int h = 0; h < helixCount; h++) {
            float phaseOffset = h * ((float) (Math.PI * 2.0) / helixCount);
            float ribbonHalfW = state.isThermobaric ? 0.075F : 0.052F;
            for (int s = 0; s < helixSegs; s++) {
                float t0 = (float) s / helixSegs;
                float t1 = (float) (s + 1) / helixSegs;

                float x0 = MathHelper.lerp(t0, 1.15F, -1.85F);
                float x1 = MathHelper.lerp(t1, 1.15F, -1.85F);

                float r0 = MathHelper.lerp(t0, 0.14F, state.isThermobaric ? 0.65F : 0.42F);
                float r1 = MathHelper.lerp(t1, 0.14F, state.isThermobaric ? 0.65F : 0.42F);

                float a0 = helixSpin + phaseOffset + t0 * 9.5F;
                float a1 = helixSpin + phaseOffset + t1 * 9.5F;

                float y0 = MathHelper.cos(a0) * r0;
                float z0 = MathHelper.sin(a0) * r0;
                float y1 = MathHelper.cos(a1) * r1;
                float z1 = MathHelper.sin(a1) * r1;

                // Tangential width offset perpendicular to radial vector
                float ty0 = -MathHelper.sin(a0) * ribbonHalfW;
                float tz0 = MathHelper.cos(a0) * ribbonHalfW;
                float ty1 = -MathHelper.sin(a1) * ribbonHalfW;
                float tz1 = MathHelper.cos(a1) * ribbonHalfW;

                int alpha0 = (int) ((1.0F - t0 * 0.85F) * 200);
                int alpha1 = (int) ((1.0F - t1 * 0.85F) * 200);

                drawDoubleQuadGradient(glow, mat,
                        x0, y0 - ty0, z0 - tz0,
                        x1, y1 - ty1, z1 - tz1,
                        x1, y1 + ty1, z1 + tz1,
                        x0, y0 + ty0, z0 + tz0,
                        midR, midG, midB, alpha0,
                        outerR, outerG, outerB, alpha1);
            }
        }

        matrices.pop();
        super.render(state, matrices, vertexConsumers, light);
    }

    private static void drawDiamondCone(VertexConsumer consumer, Matrix4f mat,
                                        float baseX, float tipX, float radius,
                                        int r, int g, int b, int a) {
        float[][] ring = {
                {radius, 0.0F},
                {0.0F, radius},
                {-radius, 0.0F},
                {0.0F, -radius}
        };
        for (int i = 0; i < 4; i++) {
            int next = (i + 1) % 4;
            drawDoubleQuad(consumer, mat,
                    tipX, 0.0F, 0.0F,
                    tipX, 0.0F, 0.0F,
                    baseX, ring[next][0], ring[next][1],
                    baseX, ring[i][0], ring[i][1],
                    r, g, b, a);
        }
    }

    private static void drawTube(VertexConsumer consumer, Matrix4f mat,
                                 float xStart, float xEnd, float rStart, float rEnd, int segs,
                                 int r, int g, int b, int a) {
        for (int i = 0; i < segs; i++) {
            float a0 = (float) (i * 2.0 * Math.PI / segs);
            float a1 = (float) ((i + 1) * 2.0 * Math.PI / segs);
            float c0 = MathHelper.cos(a0), s0 = MathHelper.sin(a0);
            float c1 = MathHelper.cos(a1), s1 = MathHelper.sin(a1);

            drawDoubleQuad(consumer, mat,
                    xStart, c0 * rStart, s0 * rStart,
                    xEnd, c0 * rEnd, s0 * rEnd,
                    xEnd, c1 * rEnd, s1 * rEnd,
                    xStart, c1 * rStart, s1 * rStart,
                    r, g, b, a);
        }
    }

    private static void drawMachCone(VertexConsumer consumer, Matrix4f mat,
                                     float xFront, float xBack, float rFront, float rBack, int segs,
                                     int fr, int fg, int fb, int fa,
                                     int br, int bg, int bb, int ba) {
        for (int i = 0; i < segs; i++) {
            float a0 = (float) (i * 2.0 * Math.PI / segs);
            float a1 = (float) ((i + 1) * 2.0 * Math.PI / segs);
            float c0 = MathHelper.cos(a0), s0 = MathHelper.sin(a0);
            float c1 = MathHelper.cos(a1), s1 = MathHelper.sin(a1);

            drawDoubleQuadGradient(consumer, mat,
                    xFront, c0 * rFront, s0 * rFront,
                    xBack, c0 * rBack, s0 * rBack,
                    xBack, c1 * rBack, s1 * rBack,
                    xFront, c1 * rFront, s1 * rFront,
                    fr, fg, fb, fa,
                    br, bg, bb, ba);
        }
    }

    private static void drawDoubleQuad(VertexConsumer consumer, Matrix4f mat,
                                       float x1, float y1, float z1,
                                       float x2, float y2, float z2,
                                       float x3, float y3, float z3,
                                       float x4, float y4, float z4,
                                       int r, int g, int b, int a) {
        drawGlowVertex(consumer, mat, x1, y1, z1, r, g, b, a);
        drawGlowVertex(consumer, mat, x2, y2, z2, r, g, b, a);
        drawGlowVertex(consumer, mat, x3, y3, z3, r, g, b, a);
        drawGlowVertex(consumer, mat, x4, y4, z4, r, g, b, a);

        drawGlowVertex(consumer, mat, x4, y4, z4, r, g, b, a);
        drawGlowVertex(consumer, mat, x3, y3, z3, r, g, b, a);
        drawGlowVertex(consumer, mat, x2, y2, z2, r, g, b, a);
        drawGlowVertex(consumer, mat, x1, y1, z1, r, g, b, a);
    }

    private static void drawDoubleQuadGradient(VertexConsumer consumer, Matrix4f mat,
                                               float x1, float y1, float z1,
                                               float x2, float y2, float z2,
                                               float x3, float y3, float z3,
                                               float x4, float y4, float z4,
                                               int rA, int gA, int bA, int aA,
                                               int rB, int gB, int bB, int aB) {
        drawGlowVertex(consumer, mat, x1, y1, z1, rA, gA, bA, aA);
        drawGlowVertex(consumer, mat, x2, y2, z2, rB, gB, bB, aB);
        drawGlowVertex(consumer, mat, x3, y3, z3, rB, gB, bB, aB);
        drawGlowVertex(consumer, mat, x4, y4, z4, rA, gA, bA, aA);

        drawGlowVertex(consumer, mat, x4, y4, z4, rA, gA, bA, aA);
        drawGlowVertex(consumer, mat, x3, y3, z3, rB, gB, bB, aB);
        drawGlowVertex(consumer, mat, x2, y2, z2, rB, gB, bB, aB);
        drawGlowVertex(consumer, mat, x1, y1, z1, rA, gA, bA, aA);
    }

    private static void drawGlowVertex(VertexConsumer consumer, Matrix4f mat,
                                       float x, float y, float z,
                                       int r, int g, int b, int a) {
        consumer.vertex(mat, x, y, z)
                .color(r, g, b, a)
                .texture(0.0F, 0.0F)
                .overlay(OverlayTexture.DEFAULT_UV)
                .light(15728880)
                .normal(0.0F, 1.0F, 0.0F);
    }

    private static void drawTexturedVertex(MatrixStack.Entry entry, VertexConsumer consumer,
                                           float x, float y, float z, float u, float v,
                                           int r, int g, int b, int a) {
        consumer.vertex(entry, x, y, z)
                .color(r, g, b, a)
                .texture(u, v)
                .overlay(OverlayTexture.DEFAULT_UV)
                .light(15728880)
                .normal(entry, 0.0F, 1.0F, 0.0F);
    }
}
