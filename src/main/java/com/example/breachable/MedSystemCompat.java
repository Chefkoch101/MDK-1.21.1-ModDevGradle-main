package com.example.breachable;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.fml.ModList;

import java.lang.reflect.Method;

/**
 * Optional reflection bridge for TarkovCraft Medical System (medsystem).
 * No hard compile dependency; safely no-ops when medsystem is not installed.
 */
public final class MedSystemCompat {
    public static final String[] LIMB_CODES = {
            "head", "body", "stomach", "left_arm", "right_arm", "left_leg", "right_leg"
    };

    public record LimbSnapshot(
            boolean hasMedSystem,
            float totalHp,
            float totalMaxHp,
            boolean bleeding,
            boolean unconscious,
            float[] limbHp,
            float[] limbMax
    ) {
        public static LimbSnapshot vanilla(LivingEntity entity) {
            return new LimbSnapshot(
                    false,
                    entity.getHealth(),
                    entity.getMaxHealth(),
                    false,
                    false,
                    new float[7],
                    new float[7]
            );
        }
    }

    private static volatile boolean initialized = false;
    private static volatile boolean available = false;

    private static Method mGetAttachedValid;
    private static Method mGetLimbContainer;
    private static Method mClearBoundData;
    private static Method mSetChanged;
    private static Method mRestoreHealthLimits;
    private static Method mRecoverFullHealth;
    private static Method mLimbContainerGetHealth;
    private static Method mLimbContainerGetMaxHealth;
    private static Method mGetLimb;
    private static Method mLimbGetHealth;
    private static Method mLimbGetMaxHealth;
    private static Method mLimbSetHealth;
    private static Method mIsBleeding;
    private static Method mSynchronizeEntity;
    private static Method mSynchronizeHealth;

    private static Method mBloodGetAttached;
    private static Method mBloodIsValid;
    private static Method mBloodIsUnconscious;
    private static Method mBloodRecover;
    private static Method mBloodRemoveShock;
    private static Method mBloodRescue;
    private static Method mBloodSyncImmediate;

    private MedSystemCompat() {}

    public static boolean isLoaded() {
        return ModList.get().isLoaded("medsystem");
    }

    private static void ensureInit() {
        if (initialized) return;
        initialized = true;
        if (!isLoaded()) {
            available = false;
            return;
        }
        try {
            Class<?> cHealthContainer = Class.forName("tnt.tarkovcraft.medsystem.common.health.HealthContainer");
            Class<?> cLimbContainer = Class.forName("tnt.tarkovcraft.medsystem.common.health.LimbContainer");
            Class<?> cLimb = Class.forName("tnt.tarkovcraft.medsystem.common.health.Limb");
            Class<?> cHealthSystem = Class.forName("tnt.tarkovcraft.medsystem.common.health.HealthSystem");
            Class<?> cHealthHelper = Class.forName("tnt.tarkovcraft.medsystem.util.HealthHelper");

            mGetAttachedValid = cHealthContainer.getMethod("getAttachedValid", LivingEntity.class);
            mGetLimbContainer = cHealthContainer.getMethod("getLimbContainer");
            mClearBoundData = cHealthContainer.getMethod("clearBoundData", LivingEntity.class);
            mSetChanged = cHealthContainer.getMethod("setChanged");

            mRestoreHealthLimits = cLimbContainer.getMethod("restoreHealthLimits");
            mRecoverFullHealth = cLimbContainer.getMethod("recoverFullHealth");
            mLimbContainerGetHealth = cLimbContainer.getMethod("getHealth");
            mLimbContainerGetMaxHealth = cLimbContainer.getMethod("getMaxHealth");
            mGetLimb = cLimbContainer.getMethod("getLimb", String.class);

            mLimbGetHealth = cLimb.getMethod("getHealth");
            mLimbGetMaxHealth = cLimb.getMethod("getMaxHealth");
            try {
                mLimbSetHealth = cLimb.getMethod("setHealth", float.class);
            } catch (Throwable ignored) {}

            mIsBleeding = cHealthSystem.getMethod("isBleeding", LivingEntity.class);
            mSynchronizeEntity = cHealthSystem.getMethod("synchronizeEntity", LivingEntity.class);
            mSynchronizeHealth = cHealthHelper.getMethod("synchronizeHealth", LivingEntity.class, cHealthContainer);

            try {
                Class<?> cBlood = Class.forName("tnt.tarkovcraft.medsystem.common.blood_system.assignment.EntityBloodSystem");
                mBloodGetAttached = cBlood.getMethod("getAttached", LivingEntity.class);
                mBloodIsValid = cBlood.getMethod("isValidBloodAttachment", LivingEntity.class);
                mBloodIsUnconscious = cBlood.getMethod("isUnconscious");
                mBloodRecover = cBlood.getMethod("recoverBlood", float.class);
                mBloodRemoveShock = cBlood.getMethod("removeShock", float.class);
                mBloodRescue = cBlood.getMethod("rescueDownedEntity", LivingEntity.class);
                mBloodSyncImmediate = cBlood.getMethod("synchronizeImmediately", LivingEntity.class);
            } catch (Throwable ignored) {}

            available = true;
        } catch (Throwable ignored) {
            available = false;
        }
    }

    /**
     * Restores all limb HP, max limits, blood volume, shock, and debuffs (bleeding/fractures/unconsciousness)
     * in Medical System and syncs immediately to the client HUD.
     */
    public static void healPlayerFull(ServerPlayer player) {
        ensureInit();
        if (!available) return;
        try {
            Object hc = mGetAttachedValid.invoke(null, player);
            if (hc != null) {
                mClearBoundData.invoke(hc, player);
                Object lc = mGetLimbContainer.invoke(hc);
                if (lc != null) {
                    mRestoreHealthLimits.invoke(lc);
                    mRecoverFullHealth.invoke(lc);
                }
                mSetChanged.invoke(hc);
                mSynchronizeHealth.invoke(null, player, hc);
                mSynchronizeEntity.invoke(null, player);
            }
        } catch (Throwable ignored) {}

        try {
            if (mBloodGetAttached != null) {
                Object ebs = mBloodGetAttached.invoke(null, player);
                if (ebs != null && Boolean.TRUE.equals(mBloodIsValid.invoke(ebs, player))) {
                    if (Boolean.TRUE.equals(mBloodIsUnconscious.invoke(ebs))) {
                        mBloodRescue.invoke(ebs, player);
                    }
                    mBloodRecover.invoke(ebs, 10000.0f);
                    mBloodRemoveShock.invoke(ebs, 10000.0f);
                    mBloodSyncImmediate.invoke(ebs, player);
                }
            }
        } catch (Throwable ignored) {}
    }

    /** Reads all 7 MedSystem limbs plus bleeding/unconscious flags via reflection. */
    public static LimbSnapshot readLimbs(LivingEntity entity) {
        ensureInit();
        if (!available) return LimbSnapshot.vanilla(entity);
        try {
            Object hc = mGetAttachedValid.invoke(null, entity);
            if (hc == null) return LimbSnapshot.vanilla(entity);
            Object lc = mGetLimbContainer.invoke(hc);
            if (lc == null) return LimbSnapshot.vanilla(entity);

            float[] hp = new float[7];
            float[] max = new float[7];
            boolean anyFound = false;

            for (int i = 0; i < LIMB_CODES.length; i++) {
                Object limb = mGetLimb.invoke(lc, LIMB_CODES[i]);
                if (limb != null) {
                    hp[i] = ((Number) mLimbGetHealth.invoke(limb)).floatValue();
                    max[i] = ((Number) mLimbGetMaxHealth.invoke(limb)).floatValue();
                    anyFound = true;
                }
            }
            if (!anyFound) return LimbSnapshot.vanilla(entity);

            float totalHp = ((Number) mLimbContainerGetHealth.invoke(lc)).floatValue();
            float totalMax = ((Number) mLimbContainerGetMaxHealth.invoke(lc)).floatValue();
            boolean bleeding = Boolean.TRUE.equals(mIsBleeding.invoke(null, entity));
            boolean unconscious = false;
            if (mBloodGetAttached != null) {
                try {
                    Object ebs = mBloodGetAttached.invoke(null, entity);
                    if (ebs != null && Boolean.TRUE.equals(mBloodIsValid.invoke(ebs, entity))) {
                        unconscious = Boolean.TRUE.equals(mBloodIsUnconscious.invoke(ebs));
                    }
                } catch (Throwable ignored) {}
            }

            return new LimbSnapshot(true, totalHp, totalMax, bleeding, unconscious, hp, max);
        } catch (Throwable ignored) {
            return LimbSnapshot.vanilla(entity);
        }
    }

    /** Writes a 7-limb health array back into Medical System and syncs immediately to the client HUD. */
    public static boolean applyLimbHealth(ServerPlayer player, float[] limbHp) {
        ensureInit();
        if (!available || mLimbSetHealth == null || limbHp == null || limbHp.length != LIMB_CODES.length) return false;
        try {
            Object hc = mGetAttachedValid.invoke(null, player);
            if (hc == null) return false;
            Object lc = mGetLimbContainer.invoke(hc);
            if (lc == null) return false;

            // Clear bleed/fracture debuffs bound to the previous shell body
            mClearBoundData.invoke(hc, player);
            for (int i = 0; i < LIMB_CODES.length; i++) {
                Object limb = mGetLimb.invoke(lc, LIMB_CODES[i]);
                if (limb != null) {
                    float max = ((Number) mLimbGetMaxHealth.invoke(limb)).floatValue();
                    float minFloor = (i == 0 || i == 1) ? 1.0f : 0.0f;
                    float clamped = Math.max(minFloor, Math.min(max, limbHp[i]));
                    mLimbSetHealth.invoke(limb, clamped);
                }
            }
            mSetChanged.invoke(hc);
            mSynchronizeHealth.invoke(null, player, hc);
            mSynchronizeEntity.invoke(null, player);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }
}
