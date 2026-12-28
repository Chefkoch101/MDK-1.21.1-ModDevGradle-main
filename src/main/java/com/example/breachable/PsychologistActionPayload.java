package com.example.breachable;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.UUID;

/** Client -> Server packet executing either a SINGLE-target or TEAM-wide NeuraLink intrusion. */
public record PsychologistActionPayload(
        boolean teamWide,
        UUID targetUuid
) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<PsychologistActionPayload> TYPE =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "psychologist_action"));

    public static final StreamCodec<FriendlyByteBuf, PsychologistActionPayload> STREAM_CODEC =
            StreamCodec.of(PsychologistActionPayload::write, PsychologistActionPayload::read);

    private static void write(FriendlyByteBuf buf, PsychologistActionPayload p) {
        buf.writeBoolean(p.teamWide);
        buf.writeUUID(p.targetUuid);
    }

    private static PsychologistActionPayload read(FriendlyByteBuf buf) {
        return new PsychologistActionPayload(buf.readBoolean(), buf.readUUID());
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
