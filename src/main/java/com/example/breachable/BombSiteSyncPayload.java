package com.example.breachable;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;

/**
 * Server -> Client packet synchronizing active Bomb Site 3D objective markers (A & B).
 * - Defenders & Spectators receive markers immediately at round start.
 * - Attackers receive inactive() until they locate at least one site of the active pair
 *   (via Recon/Override/Demo Drone or direct line-of-sight), then keep the markers all round!
 */
public record BombSiteSyncPayload(
        boolean active,
        boolean isAttacker,
        boolean hasPlanted,
        double plantX,
        double plantY,
        double plantZ,
        String pairName,
        List<SiteMarker> sites
) implements CustomPacketPayload {

    public record SiteMarker(String label, double x, double y, double z, double radius) {}

    public static final CustomPacketPayload.Type<BombSiteSyncPayload> TYPE =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "bomb_site_sync"));

    public static final StreamCodec<FriendlyByteBuf, BombSiteSyncPayload> STREAM_CODEC =
            StreamCodec.of(BombSiteSyncPayload::write, BombSiteSyncPayload::read);

    public static BombSiteSyncPayload inactive() {
        return new BombSiteSyncPayload(false, false, false, 0.0, 0.0, 0.0, "", List.of());
    }

    private static void write(FriendlyByteBuf buf, BombSiteSyncPayload p) {
        buf.writeBoolean(p.active);
        buf.writeBoolean(p.isAttacker);
        buf.writeBoolean(p.hasPlanted);
        buf.writeDouble(p.plantX);
        buf.writeDouble(p.plantY);
        buf.writeDouble(p.plantZ);
        buf.writeUtf(p.pairName != null ? p.pairName : "", 48);
        buf.writeVarInt(p.sites.size());
        for (SiteMarker sm : p.sites) {
            buf.writeUtf(sm.label != null ? sm.label : "A", 16);
            buf.writeDouble(sm.x);
            buf.writeDouble(sm.y);
            buf.writeDouble(sm.z);
            buf.writeDouble(sm.radius);
        }
    }

    private static BombSiteSyncPayload read(FriendlyByteBuf buf) {
        boolean active = buf.readBoolean();
        boolean isAtk = buf.readBoolean();
        boolean hasPlanted = buf.readBoolean();
        double px = buf.readDouble();
        double py = buf.readDouble();
        double pz = buf.readDouble();
        String pair = buf.readUtf(48);
        int count = Math.min(buf.readVarInt(), 16);
        List<SiteMarker> list = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            list.add(new SiteMarker(
                    buf.readUtf(16),
                    buf.readDouble(),
                    buf.readDouble(),
                    buf.readDouble(),
                    buf.readDouble()
            ));
        }
        return new BombSiteSyncPayload(active, isAtk, hasPlanted, px, py, pz, pair, list);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
