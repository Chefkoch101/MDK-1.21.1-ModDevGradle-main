package com.example.breachable;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Client -> Server packet for actions inside the visual Kit Editor UI (Save, Import, Clear, Load, Back). */
public record KitEditorActionPayload(
        String action,
        String kitName,
        String team,
        String description
) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<KitEditorActionPayload> TYPE =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "kit_editor_action"));

    public static final StreamCodec<FriendlyByteBuf, KitEditorActionPayload> STREAM_CODEC =
            StreamCodec.of(KitEditorActionPayload::write, KitEditorActionPayload::read);

    private static void write(FriendlyByteBuf buf, KitEditorActionPayload p) {
        buf.writeUtf(p.action, 24);
        buf.writeUtf(p.kitName, 48);
        buf.writeUtf(p.team, 16);
        buf.writeUtf(p.description, 180);
    }

    private static KitEditorActionPayload read(FriendlyByteBuf buf) {
        return new KitEditorActionPayload(
                buf.readUtf(24),
                buf.readUtf(48),
                buf.readUtf(16),
                buf.readUtf(180)
        );
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
