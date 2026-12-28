package com.example.breachable;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Server -> Client packet opening Deimos's DeathMARK target selection menu. */
public record DeimosMenuPayload(
        int cooldownRemainingTicks,
        int chargesRemaining,
        boolean requireIdentified,
        List<TargetEntry> targets
) implements CustomPacketPayload {

    public record TargetEntry(UUID uuid, String name, String kitName, boolean identified) {}

    public static final CustomPacketPayload.Type<DeimosMenuPayload> TYPE =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "deimos_menu"));

    public static final StreamCodec<FriendlyByteBuf, DeimosMenuPayload> STREAM_CODEC =
            StreamCodec.of(DeimosMenuPayload::write, DeimosMenuPayload::read);

    private static void write(FriendlyByteBuf buf, DeimosMenuPayload p) {
        buf.writeVarInt(p.cooldownRemainingTicks);
        buf.writeVarInt(p.chargesRemaining);
        buf.writeBoolean(p.requireIdentified);
        buf.writeVarInt(p.targets.size());
        for (TargetEntry t : p.targets) {
            buf.writeUUID(t.uuid);
            buf.writeUtf(t.name, 48);
            buf.writeUtf(t.kitName, 48);
            buf.writeBoolean(t.identified);
        }
    }

    private static DeimosMenuPayload read(FriendlyByteBuf buf) {
        int cd = buf.readVarInt();
        int charges = buf.readVarInt();
        boolean reqId = buf.readBoolean();
        int n = Math.min(buf.readVarInt(), 24);
        List<TargetEntry> list = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            list.add(new TargetEntry(buf.readUUID(), buf.readUtf(48), buf.readUtf(48), buf.readBoolean()));
        }
        return new DeimosMenuPayload(cd, charges, reqId, list);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
