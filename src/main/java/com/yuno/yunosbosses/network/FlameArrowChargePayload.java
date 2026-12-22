package com.yuno.yunosbosses.network;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;
import net.minecraft.util.Uuids;

import java.util.UUID;

public record FlameArrowChargePayload(
        UUID casterUuid,
        int durationTicks,
        float potency,
        boolean isThermobaric,
        boolean singleTargetOnly
) implements CustomPayload {
    public static final Id<FlameArrowChargePayload> ID = new Id<>(Identifier.of("yunosbosses", "flame_arrow_charge_packet"));

    public static final PacketCodec<RegistryByteBuf, FlameArrowChargePayload> CODEC = PacketCodec.tuple(
            Uuids.PACKET_CODEC, FlameArrowChargePayload::casterUuid,
            PacketCodecs.VAR_INT, FlameArrowChargePayload::durationTicks,
            PacketCodecs.FLOAT, FlameArrowChargePayload::potency,
            PacketCodecs.BOOLEAN, FlameArrowChargePayload::isThermobaric,
            PacketCodecs.BOOLEAN, FlameArrowChargePayload::singleTargetOnly,
            FlameArrowChargePayload::new
    );

    @Override
    public Id<? extends CustomPayload> getId() {
        return ID;
    }

    public static void register() {
        PayloadTypeRegistry.playS2C().register(ID, CODEC);
    }
}
