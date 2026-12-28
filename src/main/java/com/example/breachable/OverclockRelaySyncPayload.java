package com.example.breachable;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;

/**
 * Syncs team-exclusive Overclock Relay LoS energy lines (relay coil -> boosted defense gadget)
 * so allied clients see glowing electric energy beams connecting each overclocked gadget!
 */
public record OverclockRelaySyncPayload(List<EnergyBeam> beams) implements CustomPacketPayload {

    public record EnergyBeam(
            double sx, double sy, double sz,
            double ex, double ey, double ez
    ) {}

    public static final CustomPacketPayload.Type<OverclockRelaySyncPayload> TYPE =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "overclock_relay_sync"));

    public static final StreamCodec<FriendlyByteBuf, OverclockRelaySyncPayload> STREAM_CODEC =
            StreamCodec.of(OverclockRelaySyncPayload::write, OverclockRelaySyncPayload::read);

    public static OverclockRelaySyncPayload empty() {
        return new OverclockRelaySyncPayload(List.of());
    }

    private static void write(FriendlyByteBuf buf, OverclockRelaySyncPayload p) {
        int n = Math.min(96, p.beams.size());
        buf.writeVarInt(n);
        for (int i = 0; i < n; i++) {
            EnergyBeam b = p.beams.get(i);
            buf.writeDouble(b.sx);
            buf.writeDouble(b.sy);
            buf.writeDouble(b.sz);
            buf.writeDouble(b.ex);
            buf.writeDouble(b.ey);
            buf.writeDouble(b.ez);
        }
    }

    private static OverclockRelaySyncPayload read(FriendlyByteBuf buf) {
        int n = Math.max(0, Math.min(96, buf.readVarInt()));
        List<EnergyBeam> list = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            list.add(new EnergyBeam(
                    buf.readDouble(), buf.readDouble(), buf.readDouble(),
                    buf.readDouble(), buf.readDouble(), buf.readDouble()
            ));
        }
        return new OverclockRelaySyncPayload(list);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
