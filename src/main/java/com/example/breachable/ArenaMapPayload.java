package com.example.breachable;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;

/** Server -> Client top-down tactical arena map snapshot (RGB565 pixel grid + spawn/site pins). */
public record ArenaMapPayload(
        String arenaName,
        int gridSize,
        double minX,
        double minZ,
        double worldSpan,
        boolean sliceMode,
        int sliceY,
        byte[] rgb565,
        List<MapPin> atkPins,
        List<MapPin> defPins,
        List<SitePin> sitePins
) implements CustomPacketPayload {

    public record MapPin(int index, String name, double x, double y, double z) {}
    public record SitePin(String name, double x, double y, double z, double radius) {}

    public static final CustomPacketPayload.Type<ArenaMapPayload> TYPE =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "arena_map"));

    public static final StreamCodec<FriendlyByteBuf, ArenaMapPayload> STREAM_CODEC =
            StreamCodec.of(ArenaMapPayload::write, ArenaMapPayload::read);

    private static void writePins(FriendlyByteBuf buf, List<MapPin> pins) {
        buf.writeVarInt(pins.size());
        for (MapPin p : pins) {
            buf.writeVarInt(p.index);
            buf.writeUtf(p.name, 48);
            buf.writeDouble(p.x);
            buf.writeDouble(p.y);
            buf.writeDouble(p.z);
        }
    }

    private static List<MapPin> readPins(FriendlyByteBuf buf) {
        int n = Math.min(buf.readVarInt(), 64);
        List<MapPin> list = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            list.add(new MapPin(buf.readVarInt(), buf.readUtf(48), buf.readDouble(), buf.readDouble(), buf.readDouble()));
        }
        return list;
    }

    private static void write(FriendlyByteBuf buf, ArenaMapPayload p) {
        buf.writeUtf(p.arenaName, 48);
        buf.writeVarInt(p.gridSize);
        buf.writeDouble(p.minX);
        buf.writeDouble(p.minZ);
        buf.writeDouble(p.worldSpan);
        buf.writeBoolean(p.sliceMode);
        buf.writeVarInt(p.sliceY);
        buf.writeByteArray(p.rgb565);
        writePins(buf, p.atkPins);
        writePins(buf, p.defPins);
        buf.writeVarInt(p.sitePins.size());
        for (SitePin s : p.sitePins) {
            buf.writeUtf(s.name, 32);
            buf.writeDouble(s.x);
            buf.writeDouble(s.y);
            buf.writeDouble(s.z);
            buf.writeDouble(s.radius);
        }
    }

    private static ArenaMapPayload read(FriendlyByteBuf buf) {
        String arena = buf.readUtf(48);
        int size = Math.max(16, Math.min(128, buf.readVarInt()));
        double minX = buf.readDouble();
        double minZ = buf.readDouble();
        double span = Math.max(8.0, buf.readDouble());
        boolean slice = buf.readBoolean();
        int sliceY = buf.readVarInt();
        byte[] bytes = buf.readByteArray(size * size * 2 + 16);
        List<MapPin> atk = readPins(buf);
        List<MapPin> def = readPins(buf);
        int sn = Math.min(buf.readVarInt(), 32);
        List<SitePin> sites = new ArrayList<>(sn);
        for (int i = 0; i < sn; i++) {
            sites.add(new SitePin(buf.readUtf(32), buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readDouble()));
        }
        return new ArenaMapPayload(arena, size, minX, minZ, span, slice, sliceY, bytes, atk, def, sites);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
