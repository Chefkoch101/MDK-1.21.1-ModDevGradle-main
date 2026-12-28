package com.example.breachable;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;

/**
 * Server -> Client telemetry packet for the NeuraLink Echo Visor.
 * Sound categories:
 *   0 = ENEMY_GUNSHOT       (crimson 3D silhouette + shockwave)
 *   1 = ENEMY_SPRINT_ACTION (orange 3D silhouette + ripple)
 *   2 = ENEMY_WALK          (amber 3D silhouette + subtle ripple)
 *   3 = ENEMY_SCANNER       (electric violet radar pulse + silhouette — Solid Snake Radar, Heartbeat, Scanner, Motion)
 *   4 = GADGET_ACTIVE       (yellow/cyan acoustic emitter ring)
 *   5 = DRONE_ACTIVE        (lime-yellow buzzing drone ring)
 *   6 = EXPLOSION           (huge crimson-white blast ring)
 */
public record EchoVisorSyncPayload(
        boolean active,
        boolean matchLocked,
        boolean jammed,
        int overloadTicks,
        int pingCooldownTicks,
        int pingMaxCooldownTicks,
        List<TeammateEntry> teammates,
        List<SoundEntry> sounds
) implements CustomPacketPayload {

    public record TeammateEntry(
            double x,
            double y,
            double z,
            float yaw,
            float height,
            boolean crouching,
            String name
    ) {}

    public record SoundEntry(
            double x,
            double y,
            double z,
            float yaw,
            float height,
            boolean crouching,
            byte category,
            float intensity,
            int ageTicks,
            int maxTicks
    ) {}

    public static final CustomPacketPayload.Type<EchoVisorSyncPayload> TYPE =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "echo_visor_sync"));

    public static final StreamCodec<FriendlyByteBuf, EchoVisorSyncPayload> STREAM_CODEC =
            StreamCodec.of(EchoVisorSyncPayload::write, EchoVisorSyncPayload::read);

    public static EchoVisorSyncPayload inactive() {
        return new EchoVisorSyncPayload(false, false, false, 0, 0, 1, List.of(), List.of());
    }

    private static void write(FriendlyByteBuf buf, EchoVisorSyncPayload p) {
        buf.writeBoolean(p.active);
        buf.writeBoolean(p.matchLocked);
        buf.writeBoolean(p.jammed);
        buf.writeVarInt(p.overloadTicks);
        buf.writeVarInt(p.pingCooldownTicks);
        buf.writeVarInt(Math.max(1, p.pingMaxCooldownTicks));

        buf.writeVarInt(p.teammates.size());
        for (TeammateEntry t : p.teammates) {
            buf.writeDouble(t.x);
            buf.writeDouble(t.y);
            buf.writeDouble(t.z);
            buf.writeFloat(t.yaw);
            buf.writeFloat(t.height);
            buf.writeBoolean(t.crouching);
            buf.writeUtf(t.name, 48);
        }

        buf.writeVarInt(p.sounds.size());
        for (SoundEntry s : p.sounds) {
            buf.writeDouble(s.x);
            buf.writeDouble(s.y);
            buf.writeDouble(s.z);
            buf.writeFloat(s.yaw);
            buf.writeFloat(s.height);
            buf.writeBoolean(s.crouching);
            buf.writeByte(s.category);
            buf.writeFloat(s.intensity);
            buf.writeVarInt(s.ageTicks);
            buf.writeVarInt(Math.max(1, s.maxTicks));
        }
    }

    private static EchoVisorSyncPayload read(FriendlyByteBuf buf) {
        boolean active = buf.readBoolean();
        boolean matchLocked = buf.readBoolean();
        boolean jammed = buf.readBoolean();
        int overload = buf.readVarInt();
        int cd = buf.readVarInt();
        int maxCd = Math.max(1, buf.readVarInt());

        int tCount = Math.min(buf.readVarInt(), 48);
        List<TeammateEntry> teammates = new ArrayList<>(tCount);
        for (int i = 0; i < tCount; i++) {
            teammates.add(new TeammateEntry(
                    buf.readDouble(), buf.readDouble(), buf.readDouble(),
                    buf.readFloat(), buf.readFloat(), buf.readBoolean(),
                    buf.readUtf(48)
            ));
        }

        int sCount = Math.min(buf.readVarInt(), 96);
        List<SoundEntry> sounds = new ArrayList<>(sCount);
        for (int i = 0; i < sCount; i++) {
            sounds.add(new SoundEntry(
                    buf.readDouble(), buf.readDouble(), buf.readDouble(),
                    buf.readFloat(), buf.readFloat(), buf.readBoolean(),
                    buf.readByte(), buf.readFloat(), buf.readVarInt(), Math.max(1, buf.readVarInt())
            ));
        }
        return new EchoVisorSyncPayload(active, matchLocked, jammed, overload, cd, maxCd, teammates, sounds);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
