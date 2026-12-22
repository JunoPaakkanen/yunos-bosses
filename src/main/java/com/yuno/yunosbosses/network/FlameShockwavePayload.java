package com.yuno.yunosbosses.network;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Vec3d;

public record FlameShockwavePayload(
        Vec3d center,
        float maxRadius,
        float potency,
        byte impactType,
        Vec3d impactDirection
) implements CustomPayload {
    public static final byte TYPE_STANDARD = 0;
    public static final byte TYPE_THERMOBARIC = 1;
    public static final byte TYPE_DIRECT_HIT = 2;

    public static final Id<FlameShockwavePayload> ID = new Id<>(Identifier.of("yunosbosses", "flame_shockwave_packet"));

    public static final PacketCodec<RegistryByteBuf, FlameShockwavePayload> CODEC = PacketCodec.tuple(
            BarrierPayload.VEC3D_CODEC, FlameShockwavePayload::center,
            PacketCodecs.FLOAT, FlameShockwavePayload::maxRadius,
            PacketCodecs.FLOAT, FlameShockwavePayload::potency,
            PacketCodecs.BYTE, FlameShockwavePayload::impactType,
            BarrierPayload.VEC3D_CODEC, FlameShockwavePayload::impactDirection,
            FlameShockwavePayload::new
    );

    public boolean isThermobaric() {
        return impactType == TYPE_THERMOBARIC;
    }

    public boolean isDirectHit() {
        return impactType == TYPE_DIRECT_HIT;
    }

    @Override
    public Id<? extends CustomPayload> getId() {
        return ID;
    }

    public static void register() {
        PayloadTypeRegistry.playS2C().register(ID, CODEC);
    }
}
