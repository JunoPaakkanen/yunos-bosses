package com.yuno.yunosbosses.network;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;
import net.minecraft.util.Uuids;
import net.minecraft.util.math.Vec3d;

import java.util.UUID;

public record FlameArrowReleasePayload(
        UUID casterUuid,
        Vec3d origin,
        Vec3d direction,
        float potency,
        boolean isThermobaric,
        boolean singleTargetOnly
) implements CustomPayload {
    public static final Id<FlameArrowReleasePayload> ID = new Id<>(Identifier.of("yunosbosses", "flame_arrow_release_packet"));

    public static final PacketCodec<RegistryByteBuf, FlameArrowReleasePayload> CODEC = PacketCodec.tuple(
            Uuids.PACKET_CODEC, FlameArrowReleasePayload::casterUuid,
            BarrierPayload.VEC3D_CODEC, FlameArrowReleasePayload::origin,
            BarrierPayload.VEC3D_CODEC, FlameArrowReleasePayload::direction,
            PacketCodecs.FLOAT, FlameArrowReleasePayload::potency,
            PacketCodecs.BOOLEAN, FlameArrowReleasePayload::isThermobaric,
            PacketCodecs.BOOLEAN, FlameArrowReleasePayload::singleTargetOnly,
            FlameArrowReleasePayload::new
    );

    @Override
    public Id<? extends CustomPayload> getId() {
        return ID;
    }

    public static void register() {
        PayloadTypeRegistry.playS2C().register(ID, CODEC);
    }
}
