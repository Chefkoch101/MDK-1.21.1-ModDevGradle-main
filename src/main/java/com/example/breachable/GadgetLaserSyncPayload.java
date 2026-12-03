package com.example.breachable;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.List;

public record GadgetLaserSyncPayload(
        List<SuryaEntry> suryaGates,
        List<BeamEntry> denariBeams,
        List<TetherEntry> siphonTethers,
        List<SelmaEntry> selmaBreachers
) implements CustomPacketPayload {

    public record SuryaEntry(boolean alongX, int minX, int minY, int minZ, int maxX, int maxY, int maxZ, byte state) {}
    public record BeamEntry(double x1, double y1, double z1, double x2, double y2, double z2, boolean active) {}
    public record TetherEntry(double x1, double y1, double z1, double x2, double y2, double z2) {}
    public record SelmaEntry(double x, double y, double z, int stage, float progress) {}

    public static final CustomPacketPayload.Type<GadgetLaserSyncPayload> TYPE =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "gadget_lasers"));

    public static final StreamCodec<FriendlyByteBuf, GadgetLaserSyncPayload> STREAM_CODEC =
            StreamCodec.of(GadgetLaserSyncPayload::write, GadgetLaserSyncPayload::read);

    public static GadgetLaserSyncPayload buildForLevel(ServerLevel level) {
        return new GadgetLaserSyncPayload(
                SuryaGateManager.buildSyncList(level),
                DenariManager.buildSyncList(level),
                SiphonManager.getActiveTethers(level),
                AceSelmaManager.buildSyncList(level)
        );
    }

    public static void broadcastLevel(ServerLevel level) {
        GadgetLaserSyncPayload payload = buildForLevel(level);
        for (ServerPlayer sp : level.players()) {
            PacketDistributor.sendToPlayer(sp, payload);
        }
    }

    public static void sendFullSync(ServerLevel level, ServerPlayer player) {
        PacketDistributor.sendToPlayer(player, buildForLevel(level));
    }

    private static void write(FriendlyByteBuf buf, GadgetLaserSyncPayload p) {
        buf.writeVarInt(p.suryaGates.size());
        for (SuryaEntry g : p.suryaGates) {
            buf.writeBoolean(g.alongX);
            buf.writeInt(g.minX); buf.writeInt(g.minY); buf.writeInt(g.minZ);
            buf.writeInt(g.maxX); buf.writeInt(g.maxY); buf.writeInt(g.maxZ);
            buf.writeByte(g.state);
        }
        buf.writeVarInt(p.denariBeams.size());
        for (BeamEntry b : p.denariBeams) {
            buf.writeDouble(b.x1); buf.writeDouble(b.y1); buf.writeDouble(b.z1);
            buf.writeDouble(b.x2); buf.writeDouble(b.y2); buf.writeDouble(b.z2);
            buf.writeBoolean(b.active);
        }
        buf.writeVarInt(p.siphonTethers.size());
        for (TetherEntry t : p.siphonTethers) {
            buf.writeDouble(t.x1); buf.writeDouble(t.y1); buf.writeDouble(t.z1);
            buf.writeDouble(t.x2); buf.writeDouble(t.y2); buf.writeDouble(t.z2);
        }
        buf.writeVarInt(p.selmaBreachers.size());
        for (SelmaEntry s : p.selmaBreachers) {
            buf.writeDouble(s.x); buf.writeDouble(s.y); buf.writeDouble(s.z);
            buf.writeByte(s.stage);
            buf.writeFloat(s.progress);
        }
    }

    private static GadgetLaserSyncPayload read(FriendlyByteBuf buf) {
        int gc = Math.min(256, buf.readVarInt());
        List<SuryaEntry> gates = new ArrayList<>(gc);
        for (int i = 0; i < gc; i++) {
            gates.add(new SuryaEntry(
                    buf.readBoolean(),
                    buf.readInt(), buf.readInt(), buf.readInt(),
                    buf.readInt(), buf.readInt(), buf.readInt(),
                    buf.readByte()
            ));
        }
        int bc = Math.min(512, buf.readVarInt());
        List<BeamEntry> beams = new ArrayList<>(bc);
        for (int i = 0; i < bc; i++) {
            beams.add(new BeamEntry(
                    buf.readDouble(), buf.readDouble(), buf.readDouble(),
                    buf.readDouble(), buf.readDouble(), buf.readDouble(),
                    buf.readBoolean()
            ));
        }
        int tc = Math.min(128, buf.readVarInt());
        List<TetherEntry> tethers = new ArrayList<>(tc);
        for (int i = 0; i < tc; i++) {
            tethers.add(new TetherEntry(
                    buf.readDouble(), buf.readDouble(), buf.readDouble(),
                    buf.readDouble(), buf.readDouble(), buf.readDouble()
            ));
        }
        int sc = Math.min(128, buf.readVarInt());
        List<SelmaEntry> selmas = new ArrayList<>(sc);
        for (int i = 0; i < sc; i++) {
            selmas.add(new SelmaEntry(
                    buf.readDouble(), buf.readDouble(), buf.readDouble(),
                    buf.readByte(), buf.readFloat()
            ));
        }
        return new GadgetLaserSyncPayload(gates, beams, tethers, selmas);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
