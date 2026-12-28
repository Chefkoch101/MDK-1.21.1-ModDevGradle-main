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
import java.util.UUID;

public record GadgetLaserSyncPayload(
        List<SuryaEntry> suryaGates,
        List<BeamEntry> denariBeams,
        List<TetherEntry> siphonTethers,
        List<SelmaEntry> selmaBreachers,
        List<PocketRiftEntry> pocketRifts
) implements CustomPacketPayload {

    private static final int MAX_SURYA_GATES = 256;
    private static final int MAX_DENARI_BEAMS = 512;
    private static final int MAX_SIPHON_TETHERS = 128;
    private static final int MAX_SELMA_BREACHERS = 128;
    private static final int MAX_POCKET_RIFTS = 64;

    public GadgetLaserSyncPayload(
            List<SuryaEntry> suryaGates,
            List<BeamEntry> denariBeams,
            List<TetherEntry> siphonTethers,
            List<SelmaEntry> selmaBreachers
    ) {
        this(suryaGates, denariBeams, siphonTethers, selmaBreachers, List.of());
    }

    public record SuryaEntry(boolean alongX, int minX, int minY, int minZ, int maxX, int maxY, int maxZ, byte state) {}
    public record BeamEntry(double x1, double y1, double z1, double x2, double y2, double z2, boolean active) {}
    public record TetherEntry(double x1, double y1, double z1, double x2, double y2, double z2) {}
    public record SelmaEntry(double x, double y, double z, int stage, float progress) {}
    public record PocketRiftEntry(UUID hunterUuid, UUID captiveUuid) {}

    public static final CustomPacketPayload.Type<GadgetLaserSyncPayload> TYPE =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "gadget_lasers"));

    public static final StreamCodec<FriendlyByteBuf, GadgetLaserSyncPayload> STREAM_CODEC =
            StreamCodec.of(GadgetLaserSyncPayload::write, GadgetLaserSyncPayload::read);

    public static GadgetLaserSyncPayload buildForLevel(ServerLevel level) {
        return new GadgetLaserSyncPayload(
                SuryaGateManager.buildSyncList(level),
                DenariManager.buildSyncList(level),
                SiphonManager.getActiveTethers(level),
                AceSelmaManager.buildSyncList(level),
                PocketDimensionManager.buildSyncList(level)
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
        int gc = Math.min(MAX_SURYA_GATES, p.suryaGates.size());
        buf.writeVarInt(gc);
        for (int i = 0; i < gc; i++) {
            SuryaEntry g = p.suryaGates.get(i);
            buf.writeBoolean(g.alongX);
            buf.writeInt(g.minX); buf.writeInt(g.minY); buf.writeInt(g.minZ);
            buf.writeInt(g.maxX); buf.writeInt(g.maxY); buf.writeInt(g.maxZ);
            buf.writeByte(g.state);
        }

        int bc = Math.min(MAX_DENARI_BEAMS, p.denariBeams.size());
        buf.writeVarInt(bc);
        for (int i = 0; i < bc; i++) {
            BeamEntry b = p.denariBeams.get(i);
            buf.writeDouble(b.x1); buf.writeDouble(b.y1); buf.writeDouble(b.z1);
            buf.writeDouble(b.x2); buf.writeDouble(b.y2); buf.writeDouble(b.z2);
            buf.writeBoolean(b.active);
        }

        int tc = Math.min(MAX_SIPHON_TETHERS, p.siphonTethers.size());
        buf.writeVarInt(tc);
        for (int i = 0; i < tc; i++) {
            TetherEntry t = p.siphonTethers.get(i);
            buf.writeDouble(t.x1); buf.writeDouble(t.y1); buf.writeDouble(t.z1);
            buf.writeDouble(t.x2); buf.writeDouble(t.y2); buf.writeDouble(t.z2);
        }

        int sc = Math.min(MAX_SELMA_BREACHERS, p.selmaBreachers.size());
        buf.writeVarInt(sc);
        for (int i = 0; i < sc; i++) {
            SelmaEntry s = p.selmaBreachers.get(i);
            buf.writeDouble(s.x); buf.writeDouble(s.y); buf.writeDouble(s.z);
            buf.writeByte(s.stage);
            buf.writeFloat(s.progress);
        }

        int pc = Math.min(MAX_POCKET_RIFTS, p.pocketRifts.size());
        buf.writeVarInt(pc);
        for (int i = 0; i < pc; i++) {
            PocketRiftEntry r = p.pocketRifts.get(i);
            buf.writeUUID(r.hunterUuid);
            buf.writeUUID(r.captiveUuid);
        }
    }

    private static GadgetLaserSyncPayload read(FriendlyByteBuf buf) {
        int gc = Math.max(0, Math.min(MAX_SURYA_GATES, buf.readVarInt()));
        List<SuryaEntry> gates = new ArrayList<>(gc);
        for (int i = 0; i < gc && buf.isReadable(26); i++) {
            gates.add(new SuryaEntry(
                    buf.readBoolean(),
                    buf.readInt(), buf.readInt(), buf.readInt(),
                    buf.readInt(), buf.readInt(), buf.readInt(),
                    buf.readByte()
            ));
        }

        int bc = buf.isReadable() ? Math.max(0, Math.min(MAX_DENARI_BEAMS, buf.readVarInt())) : 0;
        List<BeamEntry> beams = new ArrayList<>(bc);
        for (int i = 0; i < bc && buf.isReadable(49); i++) {
            beams.add(new BeamEntry(
                    buf.readDouble(), buf.readDouble(), buf.readDouble(),
                    buf.readDouble(), buf.readDouble(), buf.readDouble(),
                    buf.readBoolean()
            ));
        }

        int tc = buf.isReadable() ? Math.max(0, Math.min(MAX_SIPHON_TETHERS, buf.readVarInt())) : 0;
        List<TetherEntry> tethers = new ArrayList<>(tc);
        for (int i = 0; i < tc && buf.isReadable(48); i++) {
            tethers.add(new TetherEntry(
                    buf.readDouble(), buf.readDouble(), buf.readDouble(),
                    buf.readDouble(), buf.readDouble(), buf.readDouble()
            ));
        }

        int sc = buf.isReadable() ? Math.max(0, Math.min(MAX_SELMA_BREACHERS, buf.readVarInt())) : 0;
        List<SelmaEntry> selmas = new ArrayList<>(sc);
        for (int i = 0; i < sc && buf.isReadable(29); i++) {
            selmas.add(new SelmaEntry(
                    buf.readDouble(), buf.readDouble(), buf.readDouble(),
                    buf.readByte(), buf.readFloat()
            ));
        }

        int pc = buf.isReadable() ? Math.max(0, Math.min(MAX_POCKET_RIFTS, buf.readVarInt())) : 0;
        List<PocketRiftEntry> rifts = new ArrayList<>(pc);
        for (int i = 0; i < pc && buf.isReadable(32); i++) {
            rifts.add(new PocketRiftEntry(buf.readUUID(), buf.readUUID()));
        }

        return new GadgetLaserSyncPayload(gates, beams, tethers, selmas, rifts);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
