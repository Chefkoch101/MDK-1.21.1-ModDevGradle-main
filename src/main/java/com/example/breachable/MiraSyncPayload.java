package com.example.breachable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;

/** Server -> Client sync of all intact (unpopped) One-Way Mira Mirrors in the player's current dimension. */
public record MiraSyncPayload(List<WindowEntry> windows) implements CustomPacketPayload {

    public record WindowEntry(int id, Direction frontFace, List<BlockPos> blocks) {}

    public static final CustomPacketPayload.Type<MiraSyncPayload> TYPE =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "mira_sync"));

    public static final StreamCodec<FriendlyByteBuf, MiraSyncPayload> STREAM_CODEC =
            StreamCodec.of(MiraSyncPayload::write, MiraSyncPayload::read);

    private static void write(FriendlyByteBuf buf, MiraSyncPayload p) {
        int count = Math.min(p.windows.size(), 128);
        buf.writeVarInt(count);
        for (int i = 0; i < count; i++) {
            WindowEntry w = p.windows.get(i);
            buf.writeVarInt(w.id());
            buf.writeVarInt(w.frontFace().get3DDataValue());
            int bCount = Math.min(w.blocks().size(), 16);
            buf.writeVarInt(bCount);
            for (int j = 0; j < bCount; j++) {
                buf.writeBlockPos(w.blocks().get(j));
            }
        }
    }

    private static MiraSyncPayload read(FriendlyByteBuf buf) {
        int count = Math.min(Math.max(0, buf.readVarInt()), 128);
        List<WindowEntry> list = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            int id = buf.readVarInt();
            Direction front = Direction.from3DDataValue(buf.readVarInt());
            int bCount = Math.min(Math.max(0, buf.readVarInt()), 16);
            List<BlockPos> blocks = new ArrayList<>(bCount);
            for (int j = 0; j < bCount; j++) {
                blocks.add(buf.readBlockPos());
            }
            list.add(new WindowEntry(id, front, blocks));
        }
        return new MiraSyncPayload(list);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
