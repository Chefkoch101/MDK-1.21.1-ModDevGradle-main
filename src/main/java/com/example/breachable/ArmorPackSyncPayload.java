package com.example.breachable;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Server -> Client telemetry for Ballistic Ceramic Armor Plates (Wave 28a).
 * Syncs local plate durability + 1.2s equip progress bar AND all plated players' UUIDs
 * so ArmorPlatePlayerLayer renders the 3D tactical plate carrier vest on everyone's torso.
 */
public record ArmorPackSyncPayload(
        boolean hasPlate,
        float plateHp,
        float plateMaxHp,
        boolean equipping,
        float equipProgress,
        List<UUID> platedPlayers
) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<ArmorPackSyncPayload> TYPE =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "armor_pack_sync"));

    public static final StreamCodec<FriendlyByteBuf, ArmorPackSyncPayload> STREAM_CODEC =
            StreamCodec.of(ArmorPackSyncPayload::write, ArmorPackSyncPayload::read);

    public static ArmorPackSyncPayload empty() {
        return new ArmorPackSyncPayload(false, 0.0F, 12.0F, false, 0.0F, List.of());
    }

    private static void write(FriendlyByteBuf buf, ArmorPackSyncPayload p) {
        buf.writeBoolean(p.hasPlate);
        buf.writeFloat(p.plateHp);
        buf.writeFloat(Math.max(0.1F, p.plateMaxHp));
        buf.writeBoolean(p.equipping);
        buf.writeFloat(p.equipProgress);
        int n = Math.min(64, p.platedPlayers.size());
        buf.writeVarInt(n);
        for (int i = 0; i < n; i++) {
            buf.writeUUID(p.platedPlayers.get(i));
        }
    }

    private static ArmorPackSyncPayload read(FriendlyByteBuf buf) {
        boolean hasPlate = buf.readBoolean();
        float plateHp = buf.readFloat();
        float plateMaxHp = Math.max(0.1F, buf.readFloat());
        boolean equipping = buf.readBoolean();
        float equipProg = buf.readFloat();
        int n = Math.max(0, Math.min(64, buf.readVarInt()));
        List<UUID> list = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            list.add(buf.readUUID());
        }
        return new ArmorPackSyncPayload(hasPlate, plateHp, plateMaxHp, equipping, equipProg, list);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
