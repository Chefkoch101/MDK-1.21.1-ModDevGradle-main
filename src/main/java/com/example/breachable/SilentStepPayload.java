package com.example.breachable;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Server -> Client status packet for the Silent Step stealth HUD and charge bar. */
public record SilentStepPayload(
        boolean visible,
        boolean active,
        boolean empDisabled,
        float chargeFrac
) implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<SilentStepPayload> TYPE =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "silent_step"));

    public static final StreamCodec<FriendlyByteBuf, SilentStepPayload> STREAM_CODEC =
            StreamCodec.of(SilentStepPayload::write, SilentStepPayload::read);

    private static void write(FriendlyByteBuf buf, SilentStepPayload p) {
        buf.writeBoolean(p.visible);
        buf.writeBoolean(p.active);
        buf.writeBoolean(p.empDisabled);
        buf.writeFloat(p.chargeFrac);
    }

    private static SilentStepPayload read(FriendlyByteBuf buf) {
        return new SilentStepPayload(buf.readBoolean(), buf.readBoolean(), buf.readBoolean(), buf.readFloat());
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
