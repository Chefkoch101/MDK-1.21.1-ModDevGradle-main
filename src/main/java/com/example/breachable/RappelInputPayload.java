package com.example.breachable;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Client -> Server input packet while rappelling (climb, strafe, hot-breach, detach). */
public record RappelInputPayload(
        float forward,
        float strafe,
        boolean jump,
        boolean detach
) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<RappelInputPayload> TYPE =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "rappel_input"));

    public static final StreamCodec<FriendlyByteBuf, RappelInputPayload> STREAM_CODEC =
            StreamCodec.of(RappelInputPayload::write, RappelInputPayload::read);

    private static void write(FriendlyByteBuf buf, RappelInputPayload p) {
        buf.writeFloat(p.forward);
        buf.writeFloat(p.strafe);
        buf.writeBoolean(p.jump);
        buf.writeBoolean(p.detach);
    }

    private static RappelInputPayload read(FriendlyByteBuf buf) {
        return new RappelInputPayload(
                buf.readFloat(),
                buf.readFloat(),
                buf.readBoolean(),
                buf.readBoolean()
        );
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
