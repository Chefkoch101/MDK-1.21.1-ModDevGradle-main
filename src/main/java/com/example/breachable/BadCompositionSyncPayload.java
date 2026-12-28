package com.example.breachable;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;

/**
 * Personalized per-viewer sync for SCP-012 ("The Unfinished Score" — Wave 29):
 * - Allied teammates receive ONLY an empty list (score is optically filtered out by CortexLink!),
 *   except the owner while sneaking who receives a subtle cyan hintOnly marker for Shift+RMB pickup.
 * - Enemies & Spectators receive the full visible score entries.
 * - Also syncs local player's active exposure, compelled lock-on state, target coords & completion channel progress.
 */
public record BadCompositionSyncPayload(
        boolean beingPulled,
        boolean compelled,
        float exposureFraction,
        double targetX, double targetY, double targetZ,
        float completingFraction,
        List<VisibleScore> visibleScores
) implements CustomPacketPayload {

    public record VisibleScore(
            int x, int y, int z,
            byte facing2d,
            boolean completed,
            boolean empOff,
            boolean hintOnly
    ) {}

    public static final CustomPacketPayload.Type<BadCompositionSyncPayload> TYPE =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "bad_composition_sync"));

    public static final StreamCodec<FriendlyByteBuf, BadCompositionSyncPayload> STREAM_CODEC =
            StreamCodec.of(BadCompositionSyncPayload::write, BadCompositionSyncPayload::read);

    public static BadCompositionSyncPayload empty() {
        return new BadCompositionSyncPayload(false, false, 0.0F, 0, 0, 0, 0.0F, List.of());
    }

    private static void write(FriendlyByteBuf buf, BadCompositionSyncPayload p) {
        buf.writeBoolean(p.beingPulled);
        buf.writeBoolean(p.compelled);
        buf.writeFloat(p.exposureFraction);
        buf.writeDouble(p.targetX);
        buf.writeDouble(p.targetY);
        buf.writeDouble(p.targetZ);
        buf.writeFloat(p.completingFraction);
        int n = Math.min(32, p.visibleScores.size());
        buf.writeVarInt(n);
        for (int i = 0; i < n; i++) {
            VisibleScore s = p.visibleScores.get(i);
            buf.writeInt(s.x);
            buf.writeInt(s.y);
            buf.writeInt(s.z);
            buf.writeByte(s.facing2d);
            buf.writeBoolean(s.completed);
            buf.writeBoolean(s.empOff);
            buf.writeBoolean(s.hintOnly);
        }
    }

    private static BadCompositionSyncPayload read(FriendlyByteBuf buf) {
        boolean pulled = buf.readBoolean();
        boolean comp = buf.readBoolean();
        float exp = buf.readFloat();
        double tx = buf.readDouble(), ty = buf.readDouble(), tz = buf.readDouble();
        float compFrac = buf.readFloat();
        int n = Math.max(0, Math.min(32, buf.readVarInt()));
        List<VisibleScore> list = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            list.add(new VisibleScore(
                    buf.readInt(), buf.readInt(), buf.readInt(),
                    buf.readByte(), buf.readBoolean(), buf.readBoolean(), buf.readBoolean()
            ));
        }
        return new BadCompositionSyncPayload(pulled, comp, exp, tx, ty, tz, compFrac, list);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
