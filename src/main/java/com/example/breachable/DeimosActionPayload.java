package com.example.breachable;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.UUID;

/** Client -> Server packet to start or cancel Deimos's DeathMARK tracking hunt. */
public record DeimosActionPayload(
        boolean cancel,
        UUID targetUuid
) implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<DeimosActionPayload> TYPE =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "deimos_action"));

    public static final StreamCodec<FriendlyByteBuf, DeimosActionPayload> STREAM_CODEC =
            StreamCodec.of(
                    (buf, p) -> {
                        buf.writeBoolean(p.cancel);
                        buf.writeUUID(p.targetUuid);
                    },
                    buf -> new DeimosActionPayload(buf.readBoolean(), buf.readUUID())
            );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
