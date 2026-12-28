package com.example.breachable;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Client -> Server packet for opening and editing operator weapons & TaCZ attachments. */
public record WeaponModActionPayload(
        String action,
        String kitName,
        String arg1,
        String arg2
) implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<WeaponModActionPayload> TYPE =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "weapon_mod_action"));

    public static final StreamCodec<FriendlyByteBuf, WeaponModActionPayload> STREAM_CODEC =
            StreamCodec.of(
                    (buf, p) -> {
                        buf.writeUtf(p.action, 32);
                        buf.writeUtf(p.kitName, 48);
                        buf.writeUtf(p.arg1, 128);
                        buf.writeUtf(p.arg2, 128);
                    },
                    buf -> new WeaponModActionPayload(
                            buf.readUtf(32),
                            buf.readUtf(48),
                            buf.readUtf(128),
                            buf.readUtf(128)
                    )
            );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
