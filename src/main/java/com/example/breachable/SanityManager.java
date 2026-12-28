package com.example.breachable;

import com.mojang.logging.LogUtils;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.Event;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/**
 * Psychological Sanity & Combat Stress system:
 * - Decreases by a random configured range whenever a player deals or takes damage
 * - Subtle hand tremor during reloads below threshold
 * - Automatically plays custom Blockbench fumble animations (*_fumble / *_drop) from any TaCZ gunpack
 *   and dynamically syncs the server reload timer to match the custom animation's exact extra duration
 * - True per-single-keypress 1-in-N control inversions at critical Sanity
 * - Automatically resets to 1.00 every match round (and supports /breach sanity commands)
 */
public final class SanityManager {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Map<UUID, Float> PLAYER_SANITY = new HashMap<>();
    private static final Map<UUID, Long> LAST_DRAIN_TICK = new HashMap<>();
    private static final Map<UUID, Long> LAST_FUMBLE_TICK = new HashMap<>();
    private static final Map<UUID, Long> PENDING_EXTEND_ALLOWED_UNTIL = new HashMap<>();
    private static final Random RNG = new Random();

    private static boolean taczHookRegistered = false;
    private static int nextFumbleId = 1;

    private SanityManager() {}

    public static void registerTaczFumbleHook() {
        if (taczHookRegistered) return;
        try {
            Class<?> rawClass = Class.forName("com.tacz.guns.api.event.common.GunReloadEvent");
            if (Event.class.isAssignableFrom(rawClass)) {
                addRawReloadListener(rawClass);
                taczHookRegistered = true;
                LOGGER.info("[Breachable] TaCZ Sanity Reload-Fumble hook registered.");
            }
        } catch (ClassNotFoundException e) {
            LOGGER.info("[Breachable] TaCZ GunReloadEvent not found - reload fumbles inactive.");
        } catch (Exception e) {
            LOGGER.warn("[Breachable] Failed to register TaCZ Sanity Reload-Fumble hook: {}", e.getMessage());
        }
    }

    @SuppressWarnings("unchecked")
    private static <T extends Event> void addRawReloadListener(Class<?> rawClass) {
        Class<T> eventClass = (Class<T>) rawClass;
        NeoForge.EVENT_BUS.addListener(EventPriority.LOW, false, eventClass, SanityManager::onTaczGunReload);
    }

    private static boolean isSystemActiveFor(ServerPlayer player) {
        if (!Wave8Config.SANITY_ENABLED.get()) return false;
        if (player.isSpectator()) return false;
        if (MatchManager.isMatchRunning()) {
            String side = MatchManager.getPlayerTeam(player.getUUID());
            return side.equals("ATK") || side.equals("DEF");
        }
        return Wave8Config.SANITY_ACTIVE_OUTSIDE_MATCH.get();
    }

    public static float getSanity(UUID uuid) {
        return PLAYER_SANITY.getOrDefault(uuid, 1.0f);
    }

    public static void setSanity(ServerPlayer player, float value) {
        float clamped = Mth.clamp(value, 0.0f, 1.0f);
        PLAYER_SANITY.put(player.getUUID(), clamped);
        syncToPlayer(player, 0, false);
    }

    public static float addSanity(ServerPlayer player, float delta) {
        float next = Mth.clamp(getSanity(player.getUUID()) + delta, 0.0f, 1.0f);
        PLAYER_SANITY.put(player.getUUID(), next);
        syncToPlayer(player, 0, false);
        return next;
    }

    /** Adjusts Sanity silently (no threshold banner or sound) for Sanity Station regen & stealth NeuraLink trips. */
    public static float addSanitySilent(ServerPlayer player, float delta) {
        float next = Mth.clamp(getSanity(player.getUUID()) + delta, 0.0f, 1.0f);
        PLAYER_SANITY.put(player.getUUID(), next);
        syncToPlayer(player, 0, false);
        return next;
    }

    public static void resetPlayer(ServerPlayer player) {
        PLAYER_SANITY.put(player.getUUID(), 1.0f);
        LAST_DRAIN_TICK.remove(player.getUUID());
        LAST_FUMBLE_TICK.remove(player.getUUID());
        PENDING_EXTEND_ALLOWED_UNTIL.remove(player.getUUID());
        syncToPlayer(player, 0, false);
    }

    public static void resetAll(@Nullable ServerLevel level) {
        PLAYER_SANITY.clear();
        LAST_DRAIN_TICK.clear();
        LAST_FUMBLE_TICK.clear();
        PENDING_EXTEND_ALLOWED_UNTIL.clear();
        if (level != null) {
            for (ServerPlayer sp : level.getServer().getPlayerList().getPlayers()) {
                syncToPlayer(sp, 0, false);
            }
        }
    }

    public static void syncToPlayer(ServerPlayer player, int fumbleType, boolean previewCommand) {
        boolean active = isSystemActiveFor(player);
        float val = active ? getSanity(player.getUUID()) : 1.0f;
        int fid = fumbleType > 0 ? (nextFumbleId++) : 0;
        PacketDistributor.sendToPlayer(player, new SanitySyncPayload(active, val, fumbleType, fid, previewCommand));
    }

    /** Previews the custom Blockbench fumble clip on the held TaCZ gun (used by /breach sanity fumble [missed|drop]). */
    public static void triggerFumbleNow(ServerPlayer player, int fumbleType) {
        if (fumbleType <= 0) return;
        PENDING_EXTEND_ALLOWED_UNTIL.put(player.getUUID(), System.currentTimeMillis() + 2000L);
        syncToPlayer(player, fumbleType, true);
    }

    /**
     * Called when the client confirms a custom Blockbench fumble animation started playing
     * and reports the exact extra duration (customAnim.maxEndTimeS - origAnim.maxEndTimeS).
     */
    public static void handleClientReloadExtendRequest(ServerPlayer player, long extraMillis) {
        Long allowedUntil = PENDING_EXTEND_ALLOWED_UNTIL.remove(player.getUUID());
        if (allowedUntil == null || System.currentTimeMillis() > allowedUntil) return;
        long clamped = Mth.clamp(extraMillis, 0L, 10_000L);
        if (clamped > 0L) {
            extendServerTaczReloadTime(player, clamped);
        }
    }

    @SubscribeEvent
    public static void onLivingDamagePost(LivingDamageEvent.Post event) {
        if (!Wave8Config.SANITY_ENABLED.get()) return;
        if (event.getNewDamage() <= 0.05f) return;

        LivingEntity victim = event.getEntity();
        if (victim.level().isClientSide()) return;
        long now = victim.level().getGameTime();

        if (victim instanceof ServerPlayer victimPlayer && isSystemActiveFor(victimPlayer)) {
            drainSanityRandom(
                    victimPlayer,
                    Wave8Config.SANITY_TAKE_DAMAGE_MIN.get().floatValue(),
                    Wave8Config.SANITY_TAKE_DAMAGE_MAX.get().floatValue(),
                    now
            );
        }

        Entity attacker = MatchStatsTracker.resolveAttackerEntity(event.getSource());
        if (attacker instanceof ServerPlayer attackerPlayer && attackerPlayer != victim && isSystemActiveFor(attackerPlayer)) {
            drainSanityRandom(
                    attackerPlayer,
                    Wave8Config.SANITY_DEAL_DAMAGE_MIN.get().floatValue(),
                    Wave8Config.SANITY_DEAL_DAMAGE_MAX.get().floatValue(),
                    now
            );
        }
    }

    private static void drainSanityRandom(ServerPlayer player, float minDrain, float maxDrain, long gameTime) {
        long last = LAST_DRAIN_TICK.getOrDefault(player.getUUID(), -100L);
        if (gameTime - last < 4L) return;
        LAST_DRAIN_TICK.put(player.getUUID(), gameTime);

        float lo = Math.max(0.0f, Math.min(minDrain, maxDrain));
        float hi = Math.max(lo, maxDrain);
        float loss = lo + RNG.nextFloat() * (hi - lo);
        if (PocketDimensionManager.isInPocketDimension(player.getUUID())) {
            loss *= 1.5f;
        }
        if (loss <= 0.0001f) return;

        float prev = getSanity(player.getUUID());
        float next = Mth.clamp(prev - loss, 0.0f, 1.0f);
        PLAYER_SANITY.put(player.getUUID(), next);
        syncToPlayer(player, 0, false);

        float tremorThresh = Wave8Config.SANITY_TREMOR_THRESHOLD.get().floatValue();
        float invertThresh = Wave8Config.SANITY_INVERT_THRESHOLD.get().floatValue();
        if (prev >= tremorThresh && next < tremorThresh) {
            player.displayClientMessage(Component.translatable("msg.breachable.sanity_stage_shaky"), true);
        } else if (prev >= invertThresh && next < invertThresh) {
            player.displayClientMessage(Component.translatable("msg.breachable.sanity_stage_critical"), true);
            player.playNotifySound(SoundEvents.WARDEN_HEARTBEAT, SoundSource.PLAYERS, 0.8f, 0.85f);
        }
    }

    private static void onTaczGunReload(Event event) {
        if (!Wave8Config.SANITY_ENABLED.get()) return;
        LivingEntity shooter = extractShooter(event);
        if (!(shooter instanceof ServerPlayer player) || player.level().isClientSide()) return;
        if (!isSystemActiveFor(player)) return;

        ItemStack gunStack = extractGunStack(event);
        if (gunStack == null || gunStack.isEmpty()) return;

        float sanity = getSanity(player.getUUID());
        float tremorThresh = Wave8Config.SANITY_TREMOR_THRESHOLD.get().floatValue();
        if (sanity >= tremorThresh) return;

        long now = player.level().getGameTime();
        long lastFumble = LAST_FUMBLE_TICK.getOrDefault(player.getUUID(), -200L);
        if (now - lastFumble < 25L) return;

        float stress = Mth.clamp((tremorThresh - sanity) / Math.max(0.05f, tremorThresh), 0.0f, 1.0f);
        double minChance = Wave8Config.SANITY_FUMBLE_CHANCE_MIN.get();
        double maxChance = Math.max(minChance, Wave8Config.SANITY_FUMBLE_CHANCE_MAX.get());
        double chance = Mth.lerp(stress, minChance, maxChance);

        if (RNG.nextDouble() > chance) return;

        LAST_FUMBLE_TICK.put(player.getUUID(), now);
        float dropThresh = Wave8Config.SANITY_DROP_MAG_THRESHOLD.get().floatValue();
        int fumbleType = (sanity <= dropThresh && RNG.nextFloat() < 0.60f)
                ? SanityClientState.FUMBLE_DROPPED_MAG
                : SanityClientState.FUMBLE_MISSED_MAGWELL;

        // Allow client to switch to a custom Blockbench *_fumble / *_drop clip & sync extra reload duration
        PENDING_EXTEND_ALLOWED_UNTIL.put(player.getUUID(), System.currentTimeMillis() + 2000L);
        syncToPlayer(player, fumbleType, false);
    }

    public static void extendServerTaczReloadTime(ServerPlayer player, long extraMillis) {
        try {
            Class<?> opCls = Class.forName("com.tacz.guns.api.entity.IGunOperator");
            Method fromLiving = opCls.getMethod("fromLivingEntity", LivingEntity.class);
            Object op = fromLiving.invoke(null, player);
            if (op == null) return;

            Method getDataHolder = opCls.getMethod("getDataHolder");
            Object holder = getDataHolder.invoke(op);
            if (holder == null) return;

            Field reloadTsField = holder.getClass().getField("reloadTimestamp");
            long cur = reloadTsField.getLong(holder);
            if (cur > 0L) {
                reloadTsField.setLong(holder, cur + extraMillis);
            }
        } catch (Exception ignored) {
        }
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        if (!Wave8Config.SANITY_ENABLED.get()) return;
        double passiveRegen = Wave8Config.SANITY_PASSIVE_REGEN_PER_SECOND.get();
        if (passiveRegen <= 0.0) return;
        if (event.getServer().getTickCount() % 20 != 0) return;

        for (ServerPlayer sp : event.getServer().getPlayerList().getPlayers()) {
            if (!isSystemActiveFor(sp)) continue;
            float cur = getSanity(sp.getUUID());
            if (cur < 1.0f) {
                setSanity(sp, cur + (float) passiveRegen);
            }
        }
    }

    @SubscribeEvent
    public static void onPlayerLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            syncToPlayer(player, 0, false);
        }
    }

    @SubscribeEvent
    public static void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            PLAYER_SANITY.remove(player.getUUID());
            LAST_DRAIN_TICK.remove(player.getUUID());
            LAST_FUMBLE_TICK.remove(player.getUUID());
            PENDING_EXTEND_ALLOWED_UNTIL.remove(player.getUUID());
        }
    }

    @Nullable
    private static LivingEntity extractShooter(Event event) {
        for (String name : new String[]{"getEntity", "getShooter", "getLivingEntity"}) {
            try {
                Method m = event.getClass().getMethod(name);
                Object res = m.invoke(event);
                if (res instanceof LivingEntity living) return living;
            } catch (Exception ignored) {}
        }
        return null;
    }

    @Nullable
    private static ItemStack extractGunStack(Event event) {
        for (String name : new String[]{"getGunItemStack", "getItemStack", "getGunStack"}) {
            try {
                Method m = event.getClass().getMethod(name);
                Object res = m.invoke(event);
                if (res instanceof ItemStack stack) return stack;
            } catch (Exception ignored) {}
        }
        return null;
    }
}
