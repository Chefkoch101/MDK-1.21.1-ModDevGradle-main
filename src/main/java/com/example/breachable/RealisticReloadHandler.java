package com.example.breachable;

import com.mojang.logging.LogUtils;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.Event;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.lang.reflect.Method;
import java.util.Optional;

/** Discards remaining rounds in partially spent magazines when reloading TaCZ mag-fed guns. */
public final class RealisticReloadHandler {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static boolean registered = false;

    private RealisticReloadHandler() {}

    public static void registerTaczReloadHook() {
        if (registered) return;
        try {
            Class<?> rawClass = Class.forName("com.tacz.guns.api.event.common.GunReloadEvent");
            if (Event.class.isAssignableFrom(rawClass)) {
                addRawListener(rawClass);
                registered = true;
                LOGGER.info("[Breachable] TaCZ Realistic Mag Discard hook registered.");
            }
        } catch (ClassNotFoundException e) {
            LOGGER.warn("[Breachable] TaCZ GunReloadEvent not found - Realistic Mag Discard disabled.");
        } catch (Exception e) {
            LOGGER.warn("[Breachable] Failed to register TaCZ GunReloadEvent hook: {}", e.getMessage());
        }
    }

    @SuppressWarnings("unchecked")
    private static <T extends Event> void addRawListener(Class<?> rawClass) {
        Class<T> eventClass = (Class<T>) rawClass;
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, eventClass, e -> onGunReload(e));
    }

    private static void onGunReload(Event event) {
        if (!BreachConfig.ENABLE_REALISTIC_MAG_DISCARD.get()) return;

        LivingEntity shooter = extractShooter(event);
        if (!(shooter instanceof ServerPlayer player) || player.level().isClientSide()) return;
        if (BreachConfig.REALISTIC_RELOAD_IGNORE_CREATIVE.get() && player.getAbilities().instabuild) return;

        ItemStack gunStack = extractGunStack(event);
        if (gunStack == null || gunStack.isEmpty()) return;

        Item gunItem = gunStack.getItem();
        Integer currentAmmo = invokeInt(gunItem, "getCurrentAmmoCount", gunStack);
        if (currentAmmo == null || currentAmmo <= 0) return;

        ResourceLocation gunId = invokeResourceLocation(gunItem, "getGunId", gunStack);
        boolean logDebug = BreachConfig.REALISTIC_RELOAD_LOG_EVENTS.get();

        if (BreachConfig.isRealisticReloadIgnoredGun(gunId)) {
            if (logDebug) LOGGER.info("[Breachable][Reload] Skipped ignored gunId={}", gunId);
            return;
        }

        if (!BreachConfig.isRealisticReloadForcedGun(gunId)) {
            String gunType = queryGunType(gunId);
            String feedType = queryReloadFeedType(gunId);

            if (logDebug) {
                LOGGER.info("[Breachable][Reload] player={} gunId={} type={} feedType={} currentAmmo={}",
                        player.getName().getString(), gunId, gunType, feedType, currentAmmo);
            }

            if (gunType != null && BreachConfig.isRealisticReloadIgnoredType(gunType)) {
                return;
            }
            if (feedType != null && !feedType.equalsIgnoreCase("MAGAZINE")) {
                return;
            }
        } else if (logDebug) {
            LOGGER.info("[Breachable][Reload] Forced mag discard gunId={} currentAmmo={}", gunId, currentAmmo);
        }

        // Zero remaining mag rounds so TaCZ consumes a full fresh magazine on completion
        if (!invokeVoidInt(gunItem, "setCurrentAmmoCount", gunStack, 0)) {
            return;
        }

        if (!BreachConfig.REALISTIC_RELOAD_KEEP_CHAMBER.get()) {
            invokeVoidBoolean(gunItem, "setBulletInBarrel", gunStack, false);
        }

        player.level().playSound(
                null,
                player.blockPosition(),
                SoundEvents.IRON_TRAPDOOR_OPEN,
                SoundSource.PLAYERS,
                0.35f,
                1.65f
        );

        if (BreachConfig.REALISTIC_RELOAD_SHOW_MESSAGE.get()) {
            player.displayClientMessage(
                    Component.translatable("msg.breachable.mag_discarded", currentAmmo),
                    true
            );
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

    @Nullable
    private static Integer invokeInt(Object target, String methodName, ItemStack arg) {
        try {
            Method m = target.getClass().getMethod(methodName, ItemStack.class);
            Object res = m.invoke(target, arg);
            if (res instanceof Integer i) return i;
        } catch (Exception ignored) {}
        return null;
    }

    @Nullable
    private static ResourceLocation invokeResourceLocation(Object target, String methodName, ItemStack arg) {
        try {
            Method m = target.getClass().getMethod(methodName, ItemStack.class);
            Object res = m.invoke(target, arg);
            if (res instanceof ResourceLocation rl) return rl;
        } catch (Exception ignored) {}
        return null;
    }

    private static boolean invokeVoidInt(Object target, String methodName, ItemStack stack, int value) {
        try {
            Method m = target.getClass().getMethod(methodName, ItemStack.class, int.class);
            m.invoke(target, stack, value);
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }

    private static void invokeVoidBoolean(Object target, String methodName, ItemStack stack, boolean value) {
        try {
            Method m = target.getClass().getMethod(methodName, ItemStack.class, boolean.class);
            m.invoke(target, stack, value);
        } catch (Exception ignored) {}
    }

    @Nullable
    private static Object getCommonGunIndex(@Nullable ResourceLocation gunId) {
        if (gunId == null) return null;
        try {
            Class<?> api = Class.forName("com.tacz.guns.api.TimelessAPI");
            Method m = api.getMethod("getCommonGunIndex", ResourceLocation.class);
            Object res = m.invoke(null, gunId);
            if (res instanceof Optional<?> opt && opt.isPresent()) {
                return opt.get();
            }
        } catch (Exception ignored) {}
        return null;
    }

    @Nullable
    private static String queryGunType(@Nullable ResourceLocation gunId) {
        Object index = getCommonGunIndex(gunId);
        if (index == null) return null;
        try {
            Method m = index.getClass().getMethod("getType");
            Object res = m.invoke(index);
            if (res instanceof String s) return s;
        } catch (Exception ignored) {}
        return null;
    }

    @Nullable
    private static String queryReloadFeedType(@Nullable ResourceLocation gunId) {
        Object index = getCommonGunIndex(gunId);
        if (index == null) return null;
        try {
            Object gunData = index.getClass().getMethod("getGunData").invoke(index);
            if (gunData == null) return null;
            Object reloadData = gunData.getClass().getMethod("getReloadData").invoke(gunData);
            if (reloadData == null) return null;
            Object feedType = reloadData.getClass().getMethod("getType").invoke(reloadData);
            if (feedType instanceof Enum<?> e) return e.name();
            if (feedType != null) return feedType.toString();
        } catch (Exception ignored) {}
        return null;
    }
}