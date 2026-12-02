package com.example.breachable;

import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.Event;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.ProjectileImpactEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * Reflection-based compatibility bridge for Superb Warfare (1.21.1 NeoForge).
 * Hooks Superb Warfare's ProjectileHitEvent.HitBlock (and NeoForge ProjectileImpactEvent),
 * ReloadEvent.Pre, and GunData so SBW guns perform Chisels & Bits breaching, wallbangs,
 * realistic mag discard, and Silent Step pistol checks without a hard compile dependency.
 */
public final class SuperbWarfareCompat {
    private static final Logger LOGGER = LogUtils.getLogger();

    private static volatile boolean gunDataChecked = false;
    @Nullable
    private static Method mGunDataFrom = null;
    private static boolean hooksRegistered = false;
    private static boolean reloadEventHooked = false;

    private static final Map<Class<?>, Field> DAMAGE_FIELD_CACHE = new ConcurrentHashMap<>();
    private static final Map<Class<?>, Method> DAMAGE_METHOD_CACHE = new ConcurrentHashMap<>();
    private static final Map<UUID, Long> LAST_HIT_DEDUP = new HashMap<>();
    private static final Map<UUID, Boolean> LAST_RELOADING = new HashMap<>();
    private static final Map<UUID, Long> LAST_DISCARD_TICK = new HashMap<>();

    private SuperbWarfareCompat() {}

    public static boolean isLoaded() {
        return ModList.get().isLoaded("superbwarfare");
    }

    /** Registers reflective listeners for Superb Warfare's custom ProjectileHitEvent.HitBlock and ReloadEvent.Pre. */
    public static void registerHooks() {
        if (!isLoaded() || hooksRegistered) return;
        hooksRegistered = true;

        // 1. Hook Superb Warfare's custom block-hit event (SBW bullets bypass Vanilla ProjectileImpactEvent)
        boolean hitHooked = false;
        String[] hitEventCandidates = {
                "com.atsuishio.superbwarfare.api.event.ProjectileHitEvent$HitBlock",
                "com.atsuishio.superbwarfare.api.event.ProjectileHitEvent"
        };
        for (String name : hitEventCandidates) {
            try {
                Class<?> raw = Class.forName(name);
                if (Event.class.isAssignableFrom(raw)) {
                    addRawListener(raw, SuperbWarfareCompat::onSbwProjectileHitBlockEvent);
                    hitHooked = true;
                    LOGGER.info("[Breachable] Hooked Superb Warfare block hit event: {}", name);
                    break;
                }
            } catch (ClassNotFoundException ignored) {
            } catch (Exception e) {
                LOGGER.warn("[Breachable] Failed to hook {}: {}", name, e.getMessage());
            }
        }
        if (!hitHooked) {
            LOGGER.warn("[Breachable] Superb Warfare ProjectileHitEvent.HitBlock not found - falling back to ProjectileImpactEvent only.");
        }

        // 2. Hook Superb Warfare's reload event for Realistic Mag Discard
        String[] reloadCandidates = {
                "com.atsuishio.superbwarfare.api.event.ReloadEvent$Pre",
                "com.atsuishio.superbwarfare.api.event.ReloadEvent"
        };
        for (String name : reloadCandidates) {
            try {
                Class<?> raw = Class.forName(name);
                if (Event.class.isAssignableFrom(raw)) {
                    addRawListener(raw, SuperbWarfareCompat::onSbwReloadEvent);
                    reloadEventHooked = true;
                    LOGGER.info("[Breachable] Hooked Superb Warfare reload event: {}", name);
                    break;
                }
            } catch (ClassNotFoundException ignored) {
            } catch (Exception e) {
                LOGGER.warn("[Breachable] Failed to hook {}: {}", name, e.getMessage());
            }
        }
        if (!reloadEventHooked) {
            LOGGER.info("[Breachable] Using Superb Warfare GunData state-transition fallback for Realistic Mag Discard.");
        }
    }

    /** Backwards-compatible alias for registerHooks(). */
    public static void registerReloadHook() {
        registerHooks();
    }

    @SuppressWarnings("unchecked")
    private static <T extends Event> void addRawListener(Class<?> rawClass, Consumer<Event> handler) {
        Class<T> eventClass = (Class<T>) rawClass;
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, eventClass, handler::accept);
    }

    /** Handles Superb Warfare's custom ProjectileHitEvent.HitBlock via reflection. */
    private static void onSbwProjectileHitBlockEvent(Event event) {
        if (!BreachConfig.ENABLE_SUPERB_WARFARE_COMPAT.get()) return;

        Projectile proj = extractProjectile(event);
        if (proj == null || !(proj.level() instanceof ServerLevel level)) return;

        BlockHitResult hit = extractBlockHitResult(event);
        if (hit == null) return;

        BlockState state = extractBlockState(event);
        if (state == null || state.isAir()) {
            state = level.getBlockState(hit.getBlockPos());
        }
        if (state.isAir()) return;

        Entity owner = extractEventEntity(event);
        if (owner == null) owner = proj.getOwner();

        handleSbwBlockHit(level, proj, hit, state, owner, event);
    }

    /** Fallback listener for any Superb Warfare projectile that fires NeoForge's ProjectileImpactEvent. */
    public static void onProjectileImpact(ProjectileImpactEvent event) {
        if (!BreachConfig.ENABLE_SUPERB_WARFARE_COMPAT.get()) return;
        if (!(event.getRayTraceResult() instanceof BlockHitResult hit)) return;

        Projectile proj = event.getProjectile();
        if (!(proj.level() instanceof ServerLevel level)) return;
        if (!isSuperbWarfareProjectile(proj)) return;

        BlockState state = level.getBlockState(hit.getBlockPos());
        if (state.isAir()) return;

        handleSbwBlockHit(level, proj, hit, state, proj.getOwner(), event);
    }

    private static void handleSbwBlockHit(
            ServerLevel level,
            Projectile proj,
            BlockHitResult hit,
            BlockState state,
            @Nullable Entity owner,
            Object eventObj
    ) {
        // Deduplicate if both SBW's HitBlock and Vanilla's ProjectileImpactEvent fire for the same block impact
        if (LAST_HIT_DEDUP.size() > 512) LAST_HIT_DEDUP.clear();
        long tickKey = ((long) level.getServer().getTickCount() << 24) ^ (hit.getBlockPos().asLong() & 0xFFFFFFL);
        Long prev = LAST_HIT_DEDUP.put(proj.getUUID(), tickKey);
        if (prev != null && prev == tickKey) return;

        // Let true explosive ordnance (rockets, shells, grenades, missiles) go through ExplosionEvent.Detonate
        if (BreachConfig.ENABLE_EXPLOSION_BREACHING.get() && isExplosiveSbwProjectile(proj)) {
            return;
        }

        ItemStack heldGun = findHeldSbwGun(owner);
        ResourceLocation gunId = heldGun != null ? BuiltInRegistries.ITEM.getKey(heldGun.getItem()) : null;
        ResourceLocation ammoId = resolveSbwAmmoId(proj, heldGun, gunId);

        // Prefer explicit per-gun override in ammoPenetration, then resolved SBW caliber, then projectile entity ID
        float ammoPen = resolveSbwPenetration(gunId, ammoId, BuiltInRegistries.ENTITY_TYPE.getKey(proj.getType()));
        float rawDamage = extractProjectileDamage(proj, hit.getLocation(), heldGun);

        if (BreachConfig.LOG_AMMO_IDS.get()) {
            LOGGER.info("[Breachable][SBW] gun={} ammo={} proj={} dmg={} pen={} block={}",
                    gunId, ammoId, BuiltInRegistries.ENTITY_TYPE.getKey(proj.getType()),
                    rawDamage, ammoPen, BuiltInRegistries.BLOCK.getKey(state.getBlock()));
        }

        BreachHandler.processBulletBlockImpact(
                level,
                proj,
                hit,
                state,
                rawDamage,
                ammoId,
                ammoPen,
                owner,
                eventObj
        );
    }

    /** Tick fallback for Superb Warfare Realistic Mag Discard when ReloadEvent isn't fired or has a different signature. */
    public static void onServerTick(ServerTickEvent.Post event) {
        if (!BreachConfig.ENABLE_SUPERB_WARFARE_COMPAT.get()) return;
        if (!isLoaded()) return;

        long now = event.getServer().getTickCount();
        if (now % 2 != 0) return;

        for (ServerPlayer player : event.getServer().getPlayerList().getPlayers()) {
            if (!player.isAlive() || player.isSpectator()) continue;

            if (!BreachConfig.ENABLE_REALISTIC_MAG_DISCARD.get()) continue;
            if (BreachConfig.REALISTIC_RELOAD_IGNORE_CREATIVE.get() && player.getAbilities().instabuild) continue;

            ItemStack stack = player.getMainHandItem();
            if (!isSuperbWarfareGunStack(stack)) {
                LAST_RELOADING.remove(player.getUUID());
                continue;
            }

            Object gunData = getGunData(stack);
            if (gunData == null) continue;

            boolean reloadingNow = isGunDataReloading(gunData);
            boolean wasReloading = LAST_RELOADING.getOrDefault(player.getUUID(), false);
            LAST_RELOADING.put(player.getUUID(), reloadingNow);

            if (reloadingNow && !wasReloading) {
                tryDiscardSbwMagazine(player, stack, gunData, now);
            }
        }
    }

    private static void onSbwReloadEvent(Event event) {
        if (!BreachConfig.ENABLE_SUPERB_WARFARE_COMPAT.get()) return;

        Entity shooter = extractEventEntity(event);
        if (!(shooter instanceof ServerPlayer player) || player.level().isClientSide()) return;

        ItemStack stack = extractEventStack(event);
        if (stack == null || stack.isEmpty()) stack = player.getMainHandItem();
        if (!isSuperbWarfareGunStack(stack)) return;

        Object gunData = extractEventGunData(event);
        if (gunData == null) gunData = getGunData(stack);
        if (gunData == null) return;

        if (!BreachConfig.ENABLE_REALISTIC_MAG_DISCARD.get()) return;
        if (BreachConfig.REALISTIC_RELOAD_IGNORE_CREATIVE.get() && player.getAbilities().instabuild) return;

        long now = player.serverLevel().getServer().getTickCount();
        LAST_RELOADING.put(player.getUUID(), true);
        tryDiscardSbwMagazine(player, stack, gunData, now);
    }

    private static void tryDiscardSbwMagazine(ServerPlayer player, ItemStack stack, Object gunData, long now) {
        long lastDiscard = LAST_DISCARD_TICK.getOrDefault(player.getUUID(), -100L);
        if (now - lastDiscard < 10) return;

        Integer currentAmmo = readGunDataAmmo(gunData);
        if (currentAmmo == null || currentAmmo <= 0) return;

        ResourceLocation gunId = BuiltInRegistries.ITEM.getKey(stack.getItem());
        boolean logDebug = BreachConfig.REALISTIC_RELOAD_LOG_EVENTS.get();

        if (BreachConfig.isRealisticReloadIgnoredGun(gunId)) {
            if (logDebug) LOGGER.info("[Breachable][SBW-Reload] Skipped ignored gunId={}", gunId);
            return;
        }

        if (!BreachConfig.isRealisticReloadForcedGun(gunId)) {
            String gunType = inferSbwGunType(gunId, gunData);
            if (logDebug) {
                LOGGER.info("[Breachable][SBW-Reload] player={} gunId={} type={} ammo={}",
                        player.getName().getString(), gunId, gunType, currentAmmo);
            }
            if (gunType != null && BreachConfig.isRealisticReloadIgnoredType(gunType)) {
                return;
            }
            if (isGunDataIterativeReload(gunData)) {
                return;
            }
        }

        int keep = BreachConfig.REALISTIC_RELOAD_KEEP_CHAMBER.get() ? 1 : 0;
        if (currentAmmo <= keep) return;
        int discarded = currentAmmo - keep;

        if (!writeGunDataAmmo(gunData, keep)) return;
        LAST_DISCARD_TICK.put(player.getUUID(), now);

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
                    Component.translatable("msg.breachable.mag_discarded", discarded),
                    true
            );
        }
    }

    /** Recognizes Superb Warfare handguns/pistols so Caveira Silent Step works seamlessly with SBW sidearms. */
    public static boolean isSuperbWarfarePistol(ItemStack stack) {
        if (!BreachConfig.ENABLE_SUPERB_WARFARE_COMPAT.get() || !isSuperbWarfareGunStack(stack)) return false;
        ResourceLocation gunId = BuiltInRegistries.ITEM.getKey(stack.getItem());
        Object gunData = getGunData(stack);
        String type = inferSbwGunType(gunId, gunData);
        return "pistol".equalsIgnoreCase(type) || "handgun".equalsIgnoreCase(type);
    }

    public static boolean isSuperbWarfareGunStack(@Nullable ItemStack stack) {
        if (stack == null || stack.isEmpty()) return false;
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (!"superbwarfare".equals(id.getNamespace())) return false;
        String clsName = stack.getItem().getClass().getName();
        if (clsName.contains("GunItem")) return true;
        return getGunData(stack) != null;
    }

    private static boolean isSuperbWarfareProjectile(Projectile proj) {
        ResourceLocation id = BuiltInRegistries.ENTITY_TYPE.getKey(proj.getType());
        if ("superbwarfare".equals(id.getNamespace())) return true;
        return proj.getClass().getName().startsWith("com.atsuishio.superbwarfare.");
    }

    private static boolean isExplosiveSbwProjectile(Projectile proj) {
        String path = BuiltInRegistries.ENTITY_TYPE.getKey(proj.getType()).getPath().toLowerCase(Locale.ROOT);
        if (path.contains("rocket") || path.contains("missile") || path.contains("grenade")
                || path.contains("mortar") || path.contains("bomb") || path.contains("cannon")
                || path.contains("rpg") || path.contains("c4") || path.contains("javelin")
                || path.contains("agm") || path.contains("wire_guide") || path.contains("artillery")) {
            return true;
        }
        // Only treat a projectile as explosive if its actual blast radius is > 0.25 blocks
        try {
            Method m = proj.getClass().getMethod("getExplosionRadius");
            Object res = m.invoke(proj);
            if (res instanceof Number n && n.floatValue() > 0.25f) return true;
        } catch (Exception ignored) {}
        try {
            Field f = findField(proj.getClass(), "explosionRadius", "explodeRadius");
            if (f != null && f.get(proj) instanceof Number n && n.floatValue() > 0.25f) return true;
        } catch (Exception ignored) {}
        return false;
    }

    @Nullable
    private static ItemStack findHeldSbwGun(@Nullable Entity owner) {
        if (!(owner instanceof LivingEntity living)) return null;
        if (isSuperbWarfareGunStack(living.getMainHandItem())) return living.getMainHandItem();
        if (isSuperbWarfareGunStack(living.getOffhandItem())) return living.getOffhandItem();
        return null;
    }

    private static ResourceLocation resolveSbwAmmoId(Projectile proj, @Nullable ItemStack heldGun, @Nullable ResourceLocation gunId) {
        if (heldGun != null) {
            Object gunData = getGunData(heldGun);
            String ammoType = readSbwAmmoCategory(gunData);
            if (ammoType != null) {
                return ResourceLocation.fromNamespaceAndPath("superbwarfare", ammoType);
            }
            String inferred = inferSbwGunType(gunId, gunData);
            if (inferred != null) {
                return switch (inferred) {
                    case "pistol" -> ResourceLocation.fromNamespaceAndPath("superbwarfare", "handgun_ammo");
                    case "shotgun" -> ResourceLocation.fromNamespaceAndPath("superbwarfare", "shotgun_ammo");
                    case "sniper" -> ResourceLocation.fromNamespaceAndPath("superbwarfare", "sniper_ammo");
                    case "heavy" -> ResourceLocation.fromNamespaceAndPath("superbwarfare", "heavy_ammo");
                    default -> ResourceLocation.fromNamespaceAndPath("superbwarfare", "rifle_ammo");
                };
            }
        }
        return BuiltInRegistries.ENTITY_TYPE.getKey(proj.getType());
    }

    private static float resolveSbwPenetration(@Nullable ResourceLocation gunId, ResourceLocation ammoId, ResourceLocation projId) {
        Float explicitGun = BreachConfig.getExplicitAmmoPenetration(gunId);
        if (explicitGun != null) return explicitGun;
        Float explicitAmmo = BreachConfig.getExplicitAmmoPenetration(ammoId);
        if (explicitAmmo != null) return explicitAmmo;
        Float explicitProj = BreachConfig.getExplicitAmmoPenetration(projId);
        if (explicitProj != null) return explicitProj;
        return BreachConfig.DEFAULT_AMMO_PENETRATION.get().floatValue();
    }

    private static float extractProjectileDamage(Projectile proj, Vec3 hitPos, @Nullable ItemStack heldGun) {
        Class<?> cls = proj.getClass();
        try {
            Method mVec = cls.getMethod("getDamage", Vec3.class);
            Object res = mVec.invoke(proj, hitPos);
            if (res instanceof Number n && n.floatValue() > 0f) return n.floatValue();
        } catch (Exception ignored) {}

        Method m = DAMAGE_METHOD_CACHE.computeIfAbsent(cls, c -> {
            for (String name : new String[]{"getDamage", "getBaseDamage", "getDamageAmount"}) {
                try {
                    return c.getMethod(name);
                } catch (NoSuchMethodException ignored) {}
            }
            return null;
        });
        if (m != null) {
            try {
                Object res = m.invoke(proj);
                if (res instanceof Number n && n.floatValue() > 0f) return n.floatValue();
            } catch (Exception ignored) {}
        }

        Field f = DAMAGE_FIELD_CACHE.computeIfAbsent(cls, c -> findField(c, "damage", "damageAmount", "baseDamage"));
        if (f != null) {
            try {
                if (f.get(proj) instanceof Number n && n.floatValue() > 0f) return n.floatValue();
            } catch (Exception ignored) {}
        }

        if (heldGun != null) {
            String type = inferSbwGunType(BuiltInRegistries.ITEM.getKey(heldGun.getItem()), getGunData(heldGun));
            if ("sniper".equals(type) || "heavy".equals(type)) return 16.0f;
            if ("shotgun".equals(type)) return 6.0f;
            if ("pistol".equals(type)) return 6.5f;
        }
        return 9.0f;
    }

    @Nullable
    private static Object getGunData(ItemStack stack) {
        if (!gunDataChecked) {
            gunDataChecked = true;
            try {
                Class<?> cls = Class.forName("com.atsuishio.superbwarfare.data.gun.GunData");
                mGunDataFrom = cls.getMethod("from", ItemStack.class);
            } catch (Throwable ignored) {
                mGunDataFrom = null;
            }
        }
        if (mGunDataFrom == null) return null;
        try {
            return mGunDataFrom.invoke(null, stack);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static boolean isGunDataReloading(Object gunData) {
        try {
            Method m = gunData.getClass().getMethod("reloading");
            if (Boolean.TRUE.equals(m.invoke(gunData))) return true;
        } catch (Exception ignored) {}
        try {
            Field reloadField = gunData.getClass().getField("reload");
            Object reloadObj = reloadField.get(gunData);
            if (reloadObj != null) {
                for (String name : new String[]{"normal", "empty", "started"}) {
                    try {
                        Method m = reloadObj.getClass().getMethod(name);
                        if (Boolean.TRUE.equals(m.invoke(reloadObj))) return true;
                    } catch (Exception ignored) {}
                }
                try {
                    Method mTime = reloadObj.getClass().getMethod("time");
                    Object t = mTime.invoke(reloadObj);
                    if (t instanceof Number n && n.intValue() > 0) return true;
                } catch (Exception ignored) {}
                try {
                    Method mState = reloadObj.getClass().getMethod("state");
                    Object st = mState.invoke(reloadObj);
                    if (st != null && !"NOT_RELOADING".equals(st.toString())) return true;
                } catch (Exception ignored) {}
            }
        } catch (Exception ignored) {}
        return false;
    }

    private static boolean isGunDataIterativeReload(Object gunData) {
        try {
            Field reloadField = gunData.getClass().getField("reload");
            Object reloadObj = reloadField.get(gunData);
            if (reloadObj != null) {
                for (String name : new String[]{"iterative", "isIterative", "single"}) {
                    try {
                        Method m = reloadObj.getClass().getMethod(name);
                        if (Boolean.TRUE.equals(m.invoke(reloadObj))) return true;
                    } catch (Exception ignored) {}
                }
            }
        } catch (Exception ignored) {}
        try {
            Method m = gunData.getClass().getMethod("iterativeTime");
            Object res = m.invoke(gunData);
            if (res instanceof Number n && n.intValue() > 0) return true;
        } catch (Exception ignored) {}
        return false;
    }

    @Nullable
    private static Integer readGunDataAmmo(Object gunData) {
        try {
            Field ammoField = gunData.getClass().getField("ammo");
            Object ammoVal = ammoField.get(gunData);
            if (ammoVal != null) {
                Method get = ammoVal.getClass().getMethod("get");
                Object res = get.invoke(ammoVal);
                if (res instanceof Number n) return n.intValue();
            }
        } catch (Exception ignored) {}
        try {
            Method m = gunData.getClass().getMethod("getAmmo");
            Object res = m.invoke(gunData);
            if (res instanceof Number n) return n.intValue();
        } catch (Exception ignored) {}
        return null;
    }

    private static boolean writeGunDataAmmo(Object gunData, int newAmmo) {
        boolean wrote = false;
        try {
            Field ammoField = gunData.getClass().getField("ammo");
            Object ammoVal = ammoField.get(gunData);
            if (ammoVal != null) {
                try {
                    Method set = ammoVal.getClass().getMethod("set", int.class);
                    set.invoke(ammoVal, newAmmo);
                    wrote = true;
                } catch (NoSuchMethodException e) {
                    Method set = ammoVal.getClass().getMethod("set", Object.class);
                    set.invoke(ammoVal, newAmmo);
                    wrote = true;
                }
            }
        } catch (Exception ignored) {}
        if (wrote) {
            try {
                gunData.getClass().getMethod("save").invoke(gunData);
            } catch (Exception ignored) {}
        }
        return wrote;
    }

    @Nullable
    private static String readSbwAmmoCategory(@Nullable Object gunData) {
        if (gunData == null) return null;
        try {
            Method m = gunData.getClass().getMethod("selectedAmmoConsumer");
            Object consumer = m.invoke(gunData);
            if (consumer != null) {
                String txt = consumer.toString().toLowerCase(Locale.ROOT);
                if (txt.contains("handgun") || txt.contains("pistol")) return "handgun_ammo";
                if (txt.contains("shotgun")) return "shotgun_ammo";
                if (txt.contains("sniper")) return "sniper_ammo";
                if (txt.contains("heavy")) return "heavy_ammo";
                if (txt.contains("rifle")) return "rifle_ammo";
            }
        } catch (Exception ignored) {}
        return null;
    }

    @Nullable
    private static String inferSbwGunType(@Nullable ResourceLocation gunId, @Nullable Object gunData) {
        String ammoCat = readSbwAmmoCategory(gunData);
        if (ammoCat != null) {
            return switch (ammoCat) {
                case "handgun_ammo" -> "pistol";
                case "shotgun_ammo" -> "shotgun";
                case "sniper_ammo" -> "sniper";
                case "heavy_ammo" -> "heavy";
                default -> "rifle";
            };
        }
        if (gunId == null) return null;
        String p = gunId.getPath().toLowerCase(Locale.ROOT);
        if (p.contains("glock") || p.contains("m1911") || p.contains("m_1911") || p.contains("trachelium")
                || p.contains("mp_443") || p.contains("pistol") || p.contains("revolver")
                || p.contains("m9") || p.contains("taser") || p.contains("deagle") || p.contains("usp")) {
            return "pistol";
        }
        if (p.contains("870") || p.contains("aa_12") || p.contains("aa12") || p.contains("shotgun")
                || p.contains("m1014") || p.contains("spas") || p.contains("super_shorty")) {
            return "shotgun";
        }
        if (p.contains("rpg") || p.contains("javelin") || p.contains("grenade_launcher") || p.contains("m_79")) {
            return "rpg";
        }
        if (p.contains("svd") || p.contains("ntw") || p.contains("98b") || p.contains("k_98")
                || p.contains("mosin") || p.contains("awm") || p.contains("barrett") || p.contains("sniper")
                || p.contains("hunting") || p.contains("sentinel") || p.contains("m200")) {
            return "sniper";
        }
        if (p.contains("minigun") || p.contains("m2hb") || p.contains("rpk") || p.contains("pkp")
                || p.contains("mg_") || p.contains("m_60") || p.contains("m249") || p.contains("devotion")) {
            return "heavy";
        }
        return "rifle";
    }

    @Nullable
    private static Field findField(Class<?> cls, String... names) {
        for (Class<?> c = cls; c != null; c = c.getSuperclass()) {
            for (String name : names) {
                try {
                    Field f = c.getDeclaredField(name);
                    f.setAccessible(true);
                    return f;
                } catch (NoSuchFieldException ignored) {}
            }
        }
        return null;
    }

    @Nullable
    private static Projectile extractProjectile(Event event) {
        for (String name : new String[]{"getProjectile", "getEntity", "getBullet"}) {
            try {
                Object res = event.getClass().getMethod(name).invoke(event);
                if (res instanceof Projectile p) return p;
            } catch (Exception ignored) {}
        }
        return null;
    }

    @Nullable
    private static BlockHitResult extractBlockHitResult(Event event) {
        for (String name : new String[]{"getHitResult", "getRayTraceResult", "getBlockHitResult"}) {
            try {
                Object res = event.getClass().getMethod(name).invoke(event);
                if (res instanceof BlockHitResult bhr) return bhr;
            } catch (Exception ignored) {}
        }

        BlockPos pos = null;
        for (String name : new String[]{"getPos", "getBlockPos"}) {
            try {
                Object res = event.getClass().getMethod(name).invoke(event);
                if (res instanceof BlockPos bp) {
                    pos = bp;
                    break;
                }
            } catch (Exception ignored) {}
        }
        if (pos == null) return null;

        Direction face = Direction.UP;
        for (String name : new String[]{"getFace", "getDirection", "getSide"}) {
            try {
                Object res = event.getClass().getMethod(name).invoke(event);
                if (res instanceof Direction d) {
                    face = d;
                    break;
                }
            } catch (Exception ignored) {}
        }

        Vec3 hitVec = null;
        for (String name : new String[]{"getHitVec", "getLocation", "getHitPos"}) {
            try {
                Object res = event.getClass().getMethod(name).invoke(event);
                if (res instanceof Vec3 v) {
                    hitVec = v;
                    break;
                }
            } catch (Exception ignored) {}
        }
        if (hitVec == null) {
            hitVec = Vec3.atCenterOf(pos);
        }

        return new BlockHitResult(hitVec, face, pos, false);
    }

    @Nullable
    private static BlockState extractBlockState(Event event) {
        for (String name : new String[]{"getState", "getBlockState"}) {
            try {
                Object res = event.getClass().getMethod(name).invoke(event);
                if (res instanceof BlockState st) return st;
            } catch (Exception ignored) {}
        }
        return null;
    }

    @Nullable
    private static Entity extractEventEntity(Event event) {
        for (String name : new String[]{"getOwner", "getShooter", "getEntity", "getPlayer", "getLivingEntity"}) {
            try {
                Object res = event.getClass().getMethod(name).invoke(event);
                if (res instanceof Entity e) return e;
            } catch (Exception ignored) {}
        }
        return null;
    }

    @Nullable
    private static ItemStack extractEventStack(Event event) {
        for (String name : new String[]{"getStack", "getItemStack", "getGunStack"}) {
            try {
                Object res = event.getClass().getMethod(name).invoke(event);
                if (res instanceof ItemStack st) return st;
            } catch (Exception ignored) {}
        }
        return null;
    }

    @Nullable
    private static Object extractEventGunData(Event event) {
        for (String name : new String[]{"getData", "getGunData"}) {
            try {
                Object res = event.getClass().getMethod(name).invoke(event);
                if (res != null) return res;
            } catch (Exception ignored) {}
        }
        return null;
    }
}
