package com.example.breachable;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetCarriedItemPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.scores.Team;
import net.neoforged.neoforge.event.PlayLevelSoundEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Server engine for Silent Step (Caveira-style).
 * Uses Minecraft's synced Entity#setSilent flag plus sound-event filtering, enforces
 * pistol-only usage via cached TaCZ reflection, and always cleans up silent state.
 */
public final class SilentStepManager {
    private static final Map<UUID, Float> BATTERY = new HashMap<>(); // 0..100
    private static final Map<UUID, Long> ACTIVE_SINCE_TICK = new HashMap<>();
    private static final Set<UUID> SILENCED_BY_MOD = new HashSet<>();
    private static final Map<UUID, Long> EMP_DISABLED_UNTIL = new HashMap<>();
    private static final Set<UUID> HUD_RECEIVERS = new HashSet<>();

    // Cached reflection lookups so per-tick pistol checks never allocate or throw repeatedly
    private static final Map<Class<?>, Optional<Method>> GET_GUN_ID_CACHE = new ConcurrentHashMap<>();
    private static final Map<ResourceLocation, String> GUN_TYPE_CACHE = new ConcurrentHashMap<>();
    private static volatile boolean taczApiChecked = false;
    @Nullable
    private static Method mGetCommonGunIndex = null;
    private static final StackWalker CALLER_WALKER = StackWalker.getInstance(StackWalker.Option.RETAIN_CLASS_REFERENCE);

    private SilentStepManager() {}

    public static boolean isActive(@Nullable Entity entity) {
        return entity != null && ACTIVE_SINCE_TICK.containsKey(entity.getUUID());
    }

    public static void toggle(ServerPlayer player) {
        UUID id = player.getUUID();
        if (ACTIVE_SINCE_TICK.containsKey(id)) {
            deactivate(player, null);
            player.playNotifySound(SoundEvents.TRIPWIRE_CLICK_OFF, SoundSource.PLAYERS, 0.35f, 1.3f);
            return;
        }

        long now = player.serverLevel().getServer().getTickCount();
        Long empUntil = EMP_DISABLED_UNTIL.get(id);
        if (empUntil != null && now < empUntil) {
            player.displayClientMessage(
                    Component.translatable("msg.breachable.silent_step_emp_blocked", Math.max(1, (empUntil - now) / 20)),
                    true
            );
            player.playNotifySound(SoundEvents.NOTE_BLOCK_BASS.value(), SoundSource.PLAYERS, 0.6f, 0.55f);
            return;
        }

        if (BreachConfig.SILENT_STEP_JAMMED_BY_MUTE.get()
                && MuteManager.isBlockJammed(player.serverLevel(), player.blockPosition())) {
            player.displayClientMessage(Component.translatable("msg.breachable.signal_jammed"), true);
            player.playNotifySound(SoundEvents.NOTE_BLOCK_BASS.value(), SoundSource.PLAYERS, 0.6f, 0.55f);
            return;
        }

        float charge = BATTERY.getOrDefault(id, 100.0f);
        float minCharge = BreachConfig.SILENT_STEP_MIN_CHARGE_PERCENT.get().floatValue();
        if (charge < minCharge) {
            player.displayClientMessage(Component.translatable("msg.breachable.silent_step_low_charge"), true);
            player.playNotifySound(SoundEvents.NOTE_BLOCK_BASS.value(), SoundSource.PLAYERS, 0.55f, 0.7f);
            return;
        }

        if (BreachConfig.SILENT_STEP_REQUIRE_PISTOL.get()) {
            if (!isHoldingAllowedPistol(player)) {
                int pistolSlot = findPistolHotbarSlot(player);
                if (pistolSlot < 0) {
                    player.displayClientMessage(Component.translatable("msg.breachable.silent_step_need_pistol"), true);
                    player.playNotifySound(SoundEvents.NOTE_BLOCK_BASS.value(), SoundSource.PLAYERS, 0.6f, 0.6f);
                    return;
                }
                // Auto-draw pistol just like Caveira switching to the Luison
                player.getInventory().selected = pistolSlot;
                player.connection.send(new ClientboundSetCarriedItemPacket(pistolSlot));
            }
        }

        ACTIVE_SINCE_TICK.put(id, now);
        SILENCED_BY_MOD.add(id);
        player.setSilent(true);
        player.playNotifySound(SoundEvents.TRIPWIRE_CLICK_ON, SoundSource.PLAYERS, 0.35f, 1.75f);
        syncHud(player, true, false, charge / 100.0f);
    }

    public static void deactivate(ServerPlayer player, @Nullable Component reason) {
        UUID id = player.getUUID();
        ACTIVE_SINCE_TICK.remove(id);
        if (SILENCED_BY_MOD.remove(id)) {
            player.setSilent(false);
        }
        if (reason != null) {
            player.displayClientMessage(reason, true);
        }
        float charge = BATTERY.getOrDefault(id, 100.0f);
        syncHud(player, false, false, charge / 100.0f);
    }

    public static int onEmpPulse(ServerLevel level, Vec3 center, double radius, int disableTicks) {
        double rSq = radius * radius;
        long until = level.getServer().getTickCount() + disableTicks;
        int hits = 0;

        for (ServerPlayer player : level.players()) {
            if (!player.isAlive() || player.isSpectator()) continue;
            if (player.position().distanceToSqr(center) > rSq) continue;

            boolean relevant = isActive(player) || hasDampenerInInventory(player);
            if (!relevant) continue;

            EMP_DISABLED_UNTIL.put(player.getUUID(), until);
            hits++;
            if (isActive(player)) {
                deactivate(player, Component.translatable("msg.breachable.silent_step_emp_blocked", disableTicks / 20));
            }
            syncHud(player, false, true, BATTERY.getOrDefault(player.getUUID(), 100.0f) / 100.0f);
        }
        return hits;
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        long now = event.getServer().getTickCount();
        float drainPerTick = BreachConfig.SILENT_STEP_DRAIN_PER_SECOND.get().floatValue() / 20.0f;
        float rechargePerTick = BreachConfig.SILENT_STEP_RECHARGE_PER_SECOND.get().floatValue() / 20.0f;
        int speedAmp = BreachConfig.SILENT_STEP_SPEED_AMPLIFIER.get();
        boolean requirePistol = BreachConfig.SILENT_STEP_REQUIRE_PISTOL.get();

        // Update active Silent Step users every tick for crisp pistol-swap cancellation
        Iterator<Map.Entry<UUID, Long>> activeIt = ACTIVE_SINCE_TICK.entrySet().iterator();
        while (activeIt.hasNext()) {
            Map.Entry<UUID, Long> entry = activeIt.next();
            UUID id = entry.getKey();
            long startTick = entry.getValue();
            ServerPlayer player = event.getServer().getPlayerList().getPlayer(id);

            if (player == null || !player.isAlive() || player.isSpectator()) {
                activeIt.remove();
                if (player != null && SILENCED_BY_MOD.remove(id)) {
                    player.setSilent(false);
                }
                continue;
            }

            // 5-tick grace window lets the hotbar auto-swap packet finish syncing
            if (requirePistol && (now - startTick) >= 5 && !isHoldingAllowedPistol(player)) {
                activeIt.remove();
                if (SILENCED_BY_MOD.remove(id)) player.setSilent(false);
                player.displayClientMessage(Component.translatable("msg.breachable.silent_step_pistol_only"), true);
                player.playNotifySound(SoundEvents.TRIPWIRE_CLICK_OFF, SoundSource.PLAYERS, 0.3f, 1.15f);
                syncHud(player, false, false, BATTERY.getOrDefault(id, 100.0f) / 100.0f);
                continue;
            }

            if (BreachConfig.SILENT_STEP_JAMMED_BY_MUTE.get()
                    && MuteManager.isBlockJammed(player.serverLevel(), player.blockPosition())) {
                activeIt.remove();
                if (SILENCED_BY_MOD.remove(id)) player.setSilent(false);
                player.displayClientMessage(Component.translatable("msg.breachable.signal_jammed"), true);
                syncHud(player, false, false, BATTERY.getOrDefault(id, 100.0f) / 100.0f);
                continue;
            }

            float nextBat = Math.max(0.0f, BATTERY.getOrDefault(id, 100.0f) - drainPerTick);
            BATTERY.put(id, nextBat);

            if (nextBat <= 0.0f) {
                activeIt.remove();
                if (SILENCED_BY_MOD.remove(id)) player.setSilent(false);
                player.displayClientMessage(Component.translatable("msg.breachable.silent_step_depleted"), true);
                player.playNotifySound(SoundEvents.TRIPWIRE_CLICK_OFF, SoundSource.PLAYERS, 0.35f, 0.9f);
                syncHud(player, false, false, 0.0f);
                continue;
            }

            if (!player.isSilent()) {
                player.setSilent(true);
            }
            if (speedAmp >= 0 && now % 5 == 0) {
                player.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED, 12, speedAmp, false, false, false));
            }
            if (now % 4 == 0) {
                syncHud(player, true, false, nextBat / 100.0f);
            }
        }

        // Recharge inactive batteries every 4 ticks
        if (now % 4 == 0) {
            float stepRecharge = rechargePerTick * 4.0f;
            for (ServerPlayer player : event.getServer().getPlayerList().getPlayers()) {
                UUID id = player.getUUID();
                if (ACTIVE_SINCE_TICK.containsKey(id)) continue;

                float cur = BATTERY.getOrDefault(id, 100.0f);
                boolean empLocked = EMP_DISABLED_UNTIL.containsKey(id) && now < EMP_DISABLED_UNTIL.get(id);
                if (!empLocked) {
                    EMP_DISABLED_UNTIL.remove(id);
                }

                if (cur < 100.0f) {
                    cur = Math.min(100.0f, cur + stepRecharge);
                    BATTERY.put(id, cur);
                    syncHud(player, false, empLocked, cur / 100.0f);
                } else if (empLocked) {
                    syncHud(player, false, true, 1.0f);
                } else if (HUD_RECEIVERS.remove(id)) {
                    // Hide HUD once fully recharged and inactive
                    PacketDistributor.sendToPlayer(player, new SilentStepPayload(false, false, false, 1.0f));
                }
            }
        }
    }

    /** Suppresses non-gunfire sounds emitted directly from a Silent Step player. */
    public static void onEntitySound(PlayLevelSoundEvent.AtEntity event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (!isActive(player)) return;

        // Keep TaCZ gunshots audible even if fired through entity-bound sound events
        if (event.getSound() != null && event.getSound().unwrapKey().isPresent()) {
            ResourceLocation soundId = event.getSound().unwrapKey().get().location();
            String ns = soundId.getNamespace();
            if ("tacz".equals(ns) || "superbwarfare".equals(ns)) return;
        }
        if (event.getSource() == SoundSource.PLAYERS || event.getSource() == SoundSource.NEUTRAL) {
            event.setCanceled(true);
        }
    }

    /** Also cancels server-broadcast position-based step/fall/swim sounds around active Silent Step players. */
    public static void onPositionSound(PlayLevelSoundEvent.AtPosition event) {
        if (ACTIVE_SINCE_TICK.isEmpty()) return;
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        if (event.getSound() == null || event.getSound().unwrapKey().isEmpty()) return;

        ResourceLocation soundId = event.getSound().unwrapKey().get().location();
        String ns = soundId.getNamespace();
        if ("tacz".equals(ns) || "superbwarfare".equals(ns) || Breachable.MOD_ID.equals(ns)) return;

        String path = soundId.getPath();
        boolean movementSound = "presencefootsteps".equals(ns)
                || path.endsWith(".step")
                || path.contains(".step.")
                || path.endsWith(".fall")
                || path.contains("small_fall")
                || path.contains("big_fall")
                || path.contains("swim")
                || path.contains("splash");
        if (!movementSound) return;

        Vec3 pos = event.getPosition();
        for (UUID id : ACTIVE_SINCE_TICK.keySet()) {
            ServerPlayer player = level.getServer().getPlayerList().getPlayer(id);
            if (player == null || player.serverLevel() != level || !player.isAlive()) continue;
            double dx = pos.x - player.getX();
            double dz = pos.z - player.getZ();
            if ((dx * dx + dz * dz) <= 2.25 && pos.y >= player.getY() - 1.25 && pos.y <= player.getY() + 2.25) {
                event.setCanceled(true);
                return;
            }
        }
    }

    /** Optional close-range interrogation intel ping when scoring a kill during Silent Step. */
    public static void onLivingDeath(LivingDeathEvent event) {
        LivingEntity victim = event.getEntity();

        if (victim instanceof ServerPlayer deadPlayer) {
            UUID deadId = deadPlayer.getUUID();
            ACTIVE_SINCE_TICK.remove(deadId);
            if (SILENCED_BY_MOD.remove(deadId)) {
                deadPlayer.setSilent(false);
            }
            BATTERY.put(deadId, 100.0f);
            EMP_DISABLED_UNTIL.remove(deadId);
            syncHud(deadPlayer, false, false, 1.0f);
        }

        if (!BreachConfig.SILENT_STEP_INTERROGATION_PING.get()) return;
        if (!(victim instanceof ServerPlayer victimPlayer)) return;
        if (!(event.getSource().getEntity() instanceof ServerPlayer killer)) return;
        if (killer == victimPlayer || !isActive(killer)) return;

        double maxDist = BreachConfig.SILENT_STEP_INTERROGATION_RANGE.get();
        if (killer.position().distanceToSqr(victimPlayer.position()) > maxDist * maxDist) return;

        Team killerTeam = killer.getTeam();
        if (killerTeam != null && killerTeam.equals(victimPlayer.getTeam())) return;

        int glowTicks = BreachConfig.SILENT_STEP_INTERROGATION_GLOW_TICKS.get();
        ServerLevel sl = killer.serverLevel();
        int revealed = 0;

        for (ServerPlayer p : sl.players()) {
            if (p == killer || p == victimPlayer || !p.isAlive() || p.isSpectator()) continue;
            if (killerTeam != null && killerTeam.equals(p.getTeam())) continue;
            p.addEffect(new MobEffectInstance(MobEffects.GLOWING, glowTicks, 0, false, false, true));
            p.displayClientMessage(Component.translatable("msg.breachable.silent_step_compromised"), true);
            p.playNotifySound(SoundEvents.RESPAWN_ANCHOR_CHARGE, SoundSource.PLAYERS, 0.55f, 1.4f);
            revealed++;
        }

        if (revealed > 0) {
            Component msg = Component.translatable("msg.breachable.silent_step_intel", revealed);
            killer.displayClientMessage(msg, true);
            killer.playNotifySound(SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 0.9f, 1.5f);
            if (killerTeam != null) {
                for (ServerPlayer mate : sl.players()) {
                    if (mate != killer && killerTeam.equals(mate.getTeam())) {
                        mate.displayClientMessage(msg, true);
                        mate.playNotifySound(SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 0.6f, 1.4f);
                    }
                }
            }
        }
    }

    public static void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        UUID id = player.getUUID();
        ACTIVE_SINCE_TICK.remove(id);
        if (SILENCED_BY_MOD.remove(id)) {
            player.setSilent(false);
        }
        BATTERY.remove(id);
        EMP_DISABLED_UNTIL.remove(id);
        HUD_RECEIVERS.remove(id);
    }

    public static void clearAll(ServerLevel level) {
        for (ServerPlayer player : level.players()) {
            UUID id = player.getUUID();
            ACTIVE_SINCE_TICK.remove(id);
            if (SILENCED_BY_MOD.remove(id)) {
                player.setSilent(false);
            }
            BATTERY.put(id, 100.0f);
            EMP_DISABLED_UNTIL.remove(id);
            PacketDistributor.sendToPlayer(player, new SilentStepPayload(false, false, false, 1.0f));
        }
        ACTIVE_SINCE_TICK.clear();
        SILENCED_BY_MOD.clear();
        BATTERY.clear();
        EMP_DISABLED_UNTIL.clear();
        HUD_RECEIVERS.clear();
    }

    private static void syncHud(ServerPlayer player, boolean active, boolean empDisabled, float chargeFrac) {
        boolean visible = active || empDisabled || chargeFrac < 0.995f;
        if (visible) {
            HUD_RECEIVERS.add(player.getUUID());
        } else {
            HUD_RECEIVERS.remove(player.getUUID());
        }
        PacketDistributor.sendToPlayer(player, new SilentStepPayload(visible, active, empDisabled, chargeFrac));
    }

    private static boolean hasDampenerInInventory(ServerPlayer player) {
        if (player.getOffhandItem().getItem() instanceof SilentStepItem) return true;
        for (ItemStack st : player.getInventory().items) {
            if (st.getItem() instanceof SilentStepItem) return true;
        }
        return false;
    }

    private static boolean isHoldingAllowedPistol(Player player) {
        return isAllowedPistol(player.getMainHandItem()) || isAllowedPistol(player.getOffhandItem());
    }

    private static int findPistolHotbarSlot(Player player) {
        for (int i = 0; i < 9; i++) {
            if (isAllowedPistol(player.getInventory().items.get(i))) {
                return i;
            }
        }
        return -1;
    }

    public static boolean isAllowedPistol(ItemStack stack) {
        // Automatically apply Deadeye's configurable weapon whitelist whenever called from any Deadeye class!
        String callerName = CALLER_WALKER.walk(frames ->
                frames.skip(1).findFirst().map(f -> f.getDeclaringClass().getSimpleName()).orElse(""));
        if (callerName.contains("Deadeye")) {
            return isAllowedDeadeyeWeapon(stack);
        }
        return isStrictPistol(stack);
    }

    private static boolean isStrictPistol(ItemStack stack) {
        if (stack.isEmpty()) return false;

        ResourceLocation itemId = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (BreachConfig.isSilentStepExtraPistol(itemId)) {
            return true;
        }
        if (SuperbWarfareCompat.isSuperbWarfarePistol(stack)) {
            return true;
        }

        ResourceLocation gunId = queryTaczGunId(stack);
        if (gunId == null) return false;
        if (BreachConfig.isSilentStepExtraPistol(gunId)) return true;

        String gunType = queryTaczGunType(gunId);
        return gunType != null && gunType.equalsIgnoreCase("pistol");
    }

    /**
     * Checks whether the held weapon is registered in Wave8Config.DEADEYE_ALLOWED_WEAPONS.
     * Supports: "type:<taczType>" (e.g. "type:pistol", "type:smg", "type:rifle", "type:sniper", "type:shotgun"),
     * exact TaCZ gun IDs ("tacz:ak47", "breachable_guns:mp11"), exact item IDs ("breachable:breach_sniper"),
     * or "*" / "all" for all guns & ranged weapons!
     */
    public static boolean isAllowedDeadeyeWeapon(ItemStack stack) {
        if (stack.isEmpty()) return false;

        List<? extends String> entries;
        try {
            entries = Wave8Config.DEADEYE_ALLOWED_WEAPONS.get();
        } catch (Throwable ignored) {
            return isStrictPistol(stack);
        }
        if (entries == null || entries.isEmpty()) {
            return false;
        }

        ResourceLocation itemId = BuiltInRegistries.ITEM.getKey(stack.getItem());
        String itemStr = itemId != null ? itemId.toString().toLowerCase(Locale.ROOT) : "";
        ResourceLocation gunId = queryTaczGunId(stack);
        String gunStr = gunId != null ? gunId.toString().toLowerCase(Locale.ROOT) : "";
        String gunType = gunId != null ? queryTaczGunType(gunId) : null;
        String gunTypeLow = gunType != null ? gunType.toLowerCase(Locale.ROOT) : "";

        for (String raw : entries) {
            if (raw == null) continue;
            String entry = raw.trim().toLowerCase(Locale.ROOT);
            if (entry.isEmpty()) continue;

            if ("*".equals(entry) || "all".equals(entry)) {
                if (gunId != null
                        || SuperbWarfareCompat.isSuperbWarfareGunStack(stack)
                        || stack.getItem() instanceof BowItem
                        || stack.getItem() instanceof CrossbowItem
                        || stack.is(Breachable.BREACH_SNIPER_ITEM.get())) {
                    return true;
                }
                continue;
            }

            if (entry.startsWith("type:")) {
                String wantType = entry.substring("type:".length()).trim();
                if ("pistol".equals(wantType) && isStrictPistol(stack)) {
                    return true;
                }
                if (!gunTypeLow.isEmpty() && gunTypeLow.equals(wantType)) {
                    return true;
                }
                continue;
            }

            // Direct match against exact Item ID or TaCZ Gun ID!
            if (!itemStr.isEmpty() && itemStr.equals(entry)) {
                return true;
            }
            if (!gunStr.isEmpty() && gunStr.equals(entry)) {
                return true;
            }
        }
        return false;
    }

    @Nullable
    private static ResourceLocation queryTaczGunId(ItemStack stack) {
        Item item = stack.getItem();
        Optional<Method> opt = GET_GUN_ID_CACHE.computeIfAbsent(item.getClass(), cls -> {
            try {
                return Optional.of(cls.getMethod("getGunId", ItemStack.class));
            } catch (NoSuchMethodException e) {
                return Optional.empty();
            }
        });
        if (opt.isEmpty()) return null;
        try {
            Object res = opt.get().invoke(item, stack);
            return res instanceof ResourceLocation rl ? rl : null;
        } catch (Exception ignored) {
            return null;
        }
    }

    @Nullable
    private static String queryTaczGunType(ResourceLocation gunId) {
        return GUN_TYPE_CACHE.computeIfAbsent(gunId, id -> {
            if (!taczApiChecked) {
                taczApiChecked = true;
                try {
                    Class<?> api = Class.forName("com.tacz.guns.api.TimelessAPI");
                    mGetCommonGunIndex = api.getMethod("getCommonGunIndex", ResourceLocation.class);
                } catch (Throwable ignored) {
                    mGetCommonGunIndex = null;
                }
            }
            if (mGetCommonGunIndex == null) return "";
            try {
                Object res = mGetCommonGunIndex.invoke(null, id);
                if (res instanceof Optional<?> opt && opt.isPresent()) {
                    Object idx = opt.get();
                    Object typeObj = idx.getClass().getMethod("getType").invoke(idx);
                    if (typeObj instanceof String s) return s;
                }
            } catch (Throwable ignored) {}
            return "";
        });
    }
}
