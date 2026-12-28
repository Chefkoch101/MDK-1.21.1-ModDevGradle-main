package com.example.breachable;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;

public record KillfeedPayload(
        boolean clear,
        String killerName,
        String killerTeam,
        String victimName,
        String victimTeam,
        String weaponLabel,
        boolean headshot,
        boolean wallbang
) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<KillfeedPayload> TYPE =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "killfeed"));

    public static final StreamCodec<FriendlyByteBuf, KillfeedPayload> STREAM_CODEC =
            StreamCodec.of(KillfeedPayload::write, KillfeedPayload::read);

    public static void broadcastKill(
            ServerLevel level,
            String killerName,
            String killerTeam,
            String victimName,
            String victimTeam,
            String weaponLabel,
            boolean headshot,
            boolean wallbang
    ) {
        if (!Wave8Config.KILLFEED_ENABLED.get()) return;
        KillfeedPayload payload = new KillfeedPayload(
                false,
                killerName == null ? "" : killerName,
                killerTeam == null ? "" : killerTeam,
                victimName == null ? "" : victimName,
                victimTeam == null ? "" : victimTeam,
                weaponLabel == null ? "" : weaponLabel,
                headshot,
                wallbang
        );
        for (ServerPlayer sp : level.getServer().getPlayerList().getPlayers()) {
            if (!MatchManager.isParticipating(sp.getUUID())) continue;
            PacketDistributor.sendToPlayer(sp, payload);
        }
    }

    public static void broadcastClear(ServerLevel level) {
        KillfeedPayload payload = new KillfeedPayload(true, "", "", "", "", "", false, false);
        for (ServerPlayer sp : level.getServer().getPlayerList().getPlayers()) {
            PacketDistributor.sendToPlayer(sp, payload);
        }
    }

    private static void write(FriendlyByteBuf buf, KillfeedPayload p) {
        buf.writeBoolean(p.clear);
        buf.writeUtf(p.killerName, 48);
        buf.writeUtf(p.killerTeam, 16);
        buf.writeUtf(p.victimName, 48);
        buf.writeUtf(p.victimTeam, 16);
        buf.writeUtf(p.weaponLabel, 32);
        buf.writeBoolean(p.headshot);
        buf.writeBoolean(p.wallbang);
    }

    private static KillfeedPayload read(FriendlyByteBuf buf) {
        return new KillfeedPayload(
                buf.readBoolean(),
                buf.readUtf(48),
                buf.readUtf(16),
                buf.readUtf(48),
                buf.readUtf(16),
                buf.readUtf(32),
                buf.readBoolean(),
                buf.readBoolean()
        );
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
