package com.example.breachable;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ArrowItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.scores.Team;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class SiphonManager {
    private static final Map<ResourceKey<Level>, List<GadgetLaserSyncPayload.TetherEntry>> ACTIVE_TETHERS = new HashMap<>();

    private static boolean sbwChecked = false;
    private static Method mSbwGunDataFrom = null;

    private SiphonManager() {}

    public static void clearStates() {
        ACTIVE_TETHERS.clear();
    }

    public static int onEmpPulse(ServerLevel level, Vec3 center, double radius, int disableTicks) {
        long until = level.getServer().getTickCount() + disableTicks;
        double rSq = radius * radius;
        int hits = 0;
        for (Entity e : level.getAllEntities()) {
            if (e instanceof SiphonDisruptorEntity s && s.isAlive() && s.position().distanceToSqr(center) <= rSq) {
                s.disableByEmp(until);
                level.sendParticles(ParticleTypes.ELECTRIC_SPARK, s.getX(), s.getY() + 0.5, s.getZ(), 18, 0.25, 0.25, 0.25, 0.22);
                hits++;
            }
        }
        if (hits > 0) GadgetLaserSyncPayload.broadcastLevel(level);
        return hits;
    }

    public static void onExplosion(ServerLevel level, Vec3 center, float radius) {
        double rSq = radius * radius;
        List<SiphonDisruptorEntity> toDestroy = new ArrayList<>();
        for (Entity e : level.getAllEntities()) {
            if (e instanceof SiphonDisruptorEntity s && s.isAlive() && s.position().distanceToSqr(center) <= rSq) {
                toDestroy.add(s);
            }
        }
        for (SiphonDisruptorEntity s : toDestroy) {
            s.destroyDisruptor(level, false);
        }
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        if (!Wave8Config.SIPHON_ENABLED.get()) return;
        long now = event.getServer().getTickCount();
        int interval = Math.max(5, Wave8Config.SIPHON_DRAIN_INTERVAL_TICKS.get());
        if (now % interval != 0) return;

        double range = Wave8Config.SIPHON_RANGE_BLOCKS.get();
        double rSq = range * range;
        boolean reqLos = Wave8Config.SIPHON_REQUIRE_LINE_OF_SIGHT.get();
        int minDrain = Math.max(1, Wave8Config.SIPHON_MIN_AMMO_DRAIN.get());
        int maxDrain = Math.max(minDrain, Wave8Config.SIPHON_MAX_AMMO_DRAIN.get());

        for (ServerLevel level : event.getServer().getAllLevels()) {
            List<SiphonDisruptorEntity> emitters = new ArrayList<>();
            for (Entity e : level.getAllEntities()) {
                if (e instanceof SiphonDisruptorEntity s && s.isAlive()) {
                    emitters.add(s);
                }
            }

            List<GadgetLaserSyncPayload.TetherEntry> tethers = new ArrayList<>();
            boolean hadTethers = !ACTIVE_TETHERS.getOrDefault(level.dimension(), List.of()).isEmpty();

            for (SiphonDisruptorEntity emitter : emitters) {
                if (emitter.isEmpDisabled(now)) {
                    emitter.setDraining(false);
                    continue;
                }

                boolean oc = OverclockRelayManager.isEntityOverclocked(emitter.getUUID());
                double effRange = oc ? range * 1.35 : range;
                double effRSq = effRange * effRange;
                Vec3 origin = emitter.getEmitterPos();
                AABB box = new AABB(origin, origin).inflate(effRange);
                boolean drainedAny = false;

                for (ServerPlayer victim : level.getEntitiesOfClass(ServerPlayer.class, box)) {
                    if (!victim.isAlive() || victim.isSpectator()) continue;
                    if (isFriendly(emitter, victim)) continue;

                    Vec3 chest = victim.position().add(0, victim.getBbHeight() * 0.58, 0);
                    Vec3 eyes = victim.getEyePosition();
                    if (origin.distanceToSqr(chest) > effRSq) continue;

                    if (reqLos && !hasLineOfSight(level, emitter, origin, chest) && !hasLineOfSight(level, emitter, origin, eyes)) {
                        continue;
                    }

                    int desiredDrain = minDrain + level.random.nextInt(maxDrain - minDrain + 1) + (oc ? 1 : 0);
                    int drained = drainAmmoFromPlayer(victim, desiredDrain);

                    tethers.add(new GadgetLaserSyncPayload.TetherEntry(origin.x, origin.y, origin.z, chest.x, chest.y, chest.z));
                    drainedAny = true;

                    if (drained > 0) {
                        victim.displayClientMessage(Component.translatable("msg.breachable.siphon_drained", drained), true);
                        victim.playNotifySound(SoundEvents.NOTE_BLOCK_BIT.value(), SoundSource.PLAYERS, 0.7f, 0.55f);
                        level.playSound(null, emitter.blockPosition(), SoundEvents.ENCHANTMENT_TABLE_USE, SoundSource.BLOCKS, 0.9f, 1.55f);
                        level.sendParticles(ParticleTypes.WITCH, chest.x, chest.y, chest.z, 6, 0.2, 0.25, 0.2, 0.02);
                    } else {
                        victim.displayClientMessage(Component.translatable("msg.breachable.siphon_locked_empty"), true);
                    }
                }

                emitter.setDraining(drainedAny);
            }

            if (tethers.isEmpty()) {
                ACTIVE_TETHERS.remove(level.dimension());
            } else {
                ACTIVE_TETHERS.put(level.dimension(), tethers);
            }

            if (hadTethers || !tethers.isEmpty()) {
                GadgetLaserSyncPayload.broadcastLevel(level);
            }
        }
    }

    public static List<GadgetLaserSyncPayload.TetherEntry> getActiveTethers(ServerLevel level) {
        return ACTIVE_TETHERS.getOrDefault(level.dimension(), List.of());
    }

    private static int drainAmmoFromPlayer(ServerPlayer player, int amount) {
        int drained = tryDrainGunStack(player.getMainHandItem(), amount);
        if (drained > 0) return drained;

        if (Wave8Config.SIPHON_DRAIN_HOTBAR_GUNS.get()) {
            for (int i = 0; i < 9; i++) {
                ItemStack st = player.getInventory().getItem(i);
                if (st.isEmpty() || st == player.getMainHandItem()) continue;
                drained = tryDrainGunStack(st, amount);
                if (drained > 0) return drained;
            }
        }

        if (!Wave8Config.SIPHON_DRAIN_VANILLA_ARROWS.get()) return 0;
        int remaining = amount;
        int arrowsTaken = 0;
        for (int i = 0; i < player.getInventory().items.size() && remaining > 0; i++) {
            ItemStack st = player.getInventory().items.get(i);
            if (!st.isEmpty() && st.getItem() instanceof ArrowItem) {
                int take = Math.min(remaining, st.getCount());
                st.shrink(take);
                remaining -= take;
                arrowsTaken += take;
            }
        }
        return arrowsTaken;
    }

    private static int tryDrainGunStack(ItemStack stack, int amount) {
        if (stack.isEmpty() || amount <= 0) return 0;
        int tacz = tryDrainTaczGun(stack, amount);
        if (tacz > 0) return tacz;
        return tryDrainSbwGun(stack, amount);
    }

    private static int tryDrainTaczGun(ItemStack stack, int amount) {
        Item item = stack.getItem();
        try {
            Method mGet = item.getClass().getMethod("getCurrentAmmoCount", ItemStack.class);
            Method mSet = item.getClass().getMethod("setCurrentAmmoCount", ItemStack.class, int.class);
            Object res = mGet.invoke(item, stack);
            if (res instanceof Integer cur && cur > 0) {
                int take = Math.min(cur, amount);
                mSet.invoke(item, stack, cur - take);
                return take;
            }
        } catch (Throwable ignored) {}
        return 0;
    }

    private static int tryDrainSbwGun(ItemStack stack, int amount) {
        if (!sbwChecked) {
            sbwChecked = true;
            try {
                Class<?> cls = Class.forName("com.atsuishio.superbwarfare.data.gun.GunData");
                mSbwGunDataFrom = cls.getMethod("from", ItemStack.class);
            } catch (Throwable ignored) {
                mSbwGunDataFrom = null;
            }
        }
        if (mSbwGunDataFrom == null) return 0;
        try {
            Object gunData = mSbwGunDataFrom.invoke(null, stack);
            if (gunData == null) return 0;
            int cur = -1;
            try {
                Object ammoVal = gunData.getClass().getField("ammo").get(gunData);
                Object got = ammoVal.getClass().getMethod("get").invoke(ammoVal);
                if (got instanceof Integer i) cur = i;
            } catch (Throwable ignored) {
                try {
                    Object got = gunData.getClass().getMethod("getAmmo").invoke(gunData);
                    if (got instanceof Integer i) cur = i;
                } catch (Throwable ignored2) {}
            }
            if (cur <= 0) return 0;

            int take = Math.min(cur, amount);
            int next = cur - take;
            boolean wrote = false;
            try {
                Object ammoVal = gunData.getClass().getField("ammo").get(gunData);
                ammoVal.getClass().getMethod("set", int.class).invoke(ammoVal, next);
                wrote = true;
            } catch (Throwable ignored) {
                try {
                    gunData.getClass().getMethod("setAmmo", int.class).invoke(gunData, next);
                    wrote = true;
                } catch (Throwable ignored2) {}
            }
            if (wrote) {
                try { gunData.getClass().getMethod("save").invoke(gunData); } catch (Throwable ignored) {}
                return take;
            }
        } catch (Throwable ignored) {}
        return 0;
    }

    private static boolean isFriendly(SiphonDisruptorEntity emitter, Player p) {
        if (emitter.getOwnerUuid() != null && emitter.getOwnerUuid().equals(p.getUUID())) return true;
        if (!emitter.getTeamName().isEmpty()) {
            Team t = p.getTeam();
            if (t != null && emitter.getTeamName().equals(t.getName())) return true;
            String side = MatchManager.getPlayerTeam(p.getUUID());
            if (!side.isEmpty() && emitter.getTeamName().equals(side)) return true;
        }
        return false;
    }

    private static boolean hasLineOfSight(ServerLevel level, Entity context, Vec3 from, Vec3 to) {
        double dist = from.distanceTo(to);
        if (dist < 0.2) return true;
        BlockHitResult clip = level.clip(new ClipContext(
                from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, context
        ));
        if (clip.getType() == HitResult.Type.MISS) return true;
        return clip.getLocation().distanceTo(from) + 0.35 >= dist;
    }
}
