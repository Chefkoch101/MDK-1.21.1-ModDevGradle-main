package com.example.breachable;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * Server -> Client packet synchronizing the player's current Sanity (0.00 - 1.00)
 * and requesting playback of custom Blockbench TaCZ fumble animations when available
 * (1 = *_fumble, 2 = *_drop).
 */
public record SanitySyncPayload(
        boolean enabled,
        float sanity,
        int triggerFumbleType,
        int fumbleId,
        boolean previewCommand
) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<SanitySyncPayload> TYPE =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "sanity_sync"));

    public static final StreamCodec<FriendlyByteBuf, SanitySyncPayload> STREAM_CODEC =
            StreamCodec.of(SanitySyncPayload::write, SanitySyncPayload::read);

    private static void write(FriendlyByteBuf buf, SanitySyncPayload p) {
        buf.writeBoolean(p.enabled);
        buf.writeFloat(p.sanity);
        buf.writeVarInt(p.triggerFumbleType);
        buf.writeVarInt(p.fumbleId);
        buf.writeBoolean(p.previewCommand);
    }

    private static SanitySyncPayload read(FriendlyByteBuf buf) {
        return new SanitySyncPayload(
                buf.readBoolean(),
                buf.readFloat(),
                buf.readVarInt(),
                buf.readVarInt(),
                buf.readBoolean()
        );
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
