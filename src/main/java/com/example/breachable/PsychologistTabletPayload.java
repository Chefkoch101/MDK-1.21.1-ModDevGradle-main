package com.example.breachable;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Server -> Client packet opening/refreshing the Psychologist's NeuraLink Tablet UI. */
public record PsychologistTabletPayload(
        int cooldownRemainingTicks,
        int singleCooldownSec,
        int teamCooldownSec,
        List<TargetEntry> targets
) implements CustomPacketPayload {

    public record TargetEntry(UUID uuid, String name) {}

    public static final CustomPacketPayload.Type<PsychologistTabletPayload> TYPE =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "psychologist_tablet"));

    public static final StreamCodec<FriendlyByteBuf, PsychologistTabletPayload> STREAM_CODEC =
            StreamCodec.of(PsychologistTabletPayload::write, PsychologistTabletPayload::read);

    private static void write(FriendlyByteBuf buf, PsychologistTabletPayload p) {
        buf.writeVarInt(p.cooldownRemainingTicks);
        buf.writeVarInt(p.singleCooldownSec);
        buf.writeVarInt(p.teamCooldownSec);
        int n = Math.min(p.targets.size(), 32);
        buf.writeVarInt(n);
        for (int i = 0; i < n; i++) {
            TargetEntry e = p.targets.get(i);
            buf.writeUUID(e.uuid());
            buf.writeUtf(e.name(), 48);
        }
    }

    private static PsychologistTabletPayload read(FriendlyByteBuf buf) {
        int cd = buf.readVarInt();
        int sSec = buf.readVarInt();
        int tSec = buf.readVarInt();
        int n = Math.min(buf.readVarInt(), 32);
        List<TargetEntry> list = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            list.add(new TargetEntry(buf.readUUID(), buf.readUtf(48)));
        }
        return new PsychologistTabletPayload(cd, sSec, tSec, list);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
