package com.example.breachable;

import com.mojang.logging.LogUtils;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Dynamic TaCZ Weapon Selection & Attachment Customization Engine (pure reflection, TaCZ 1.2.x 1.21.1 ready).
 * - Supports Option B (dedicated 3 Primary + 2 Secondary weapon pool slots in KitEditor)
 *   with automatic Option A fallback (1st & 2nd guns found in legacy kit hotbars).
 * - Supports TaCZ 1.21.1 HolderLookup.Provider signatures for installAttachment / unloadAttachment / getAttachment
 *   with automatic fallback to legacy 2-parameter signatures.
 * - Strictly filters attachments per gun via IGun.allowAttachmentType, IGun.allowAttachment,
 *   AllowAttachmentTagMatcher.match(gunId, attachId), and hides internal/hidden OEM attachments.
 * - Triggers AttachmentPropertyManager.postChangeEvent() on equip and auto-grants matching ammo magazines.
 */
public final class WeaponModManager {
    private static final Logger LOGGER = LogUtils.getLogger();
    public static final String[] SLOT_ORDER = {"SCOPE", "MUZZLE", "GRIP", "STOCK", "EXTENDED_MAG", "LASER"};

    private static volatile boolean reflectChecked = false;

    @Nullable private static Class<?> cIGun;
    @Nullable private static Class<?> cIAttachment;
    @Nullable private static Class<?> cAttachmentType;
    @Nullable private static Method mIGunGetOrNull;
    @Nullable private static Method mIGunGetGunId;
    @Nullable private static Method mIGunAllowAttachment;
    @Nullable private static Method mIGunAllowAttachmentType;
    @Nullable private static Method mIGunInstallAttachment3;
    @Nullable private static Method mIGunInstallAttachment2;
    @Nullable private static Method mIGunUnloadAttachment3;
    @Nullable private static Method mIGunUnloadAttachment2;
    @Nullable private static Method mIGunGetAttachmentId;
    @Nullable private static Method mIGunGetAttachment3;
    @Nullable private static Method mIGunGetAttachment2;
    @Nullable private static Method mIGunSetCurrentAmmoCount;
    @Nullable private static Method mIAttachmentGetOrNull;
    @Nullable private static Method mIAttachmentGetId;
    @Nullable private static Method mIAttachmentSetId;
    @Nullable private static Method mIAttachmentGetType;
    @Nullable private static Method mTimelessAllAttachments;
    @Nullable private static Method mTimelessGunIndex;
    @Nullable private static Method mAllowTagMatch;
    @Nullable private static Method mSelectedSlotAdapter;
    @Nullable private static Method mPostChangeEvent;
    @Nullable private static Method mAttachBuilderCreate;
    @Nullable private static Method mAttachBuilderSetId;
    @Nullable private static Method mAttachBuilderBuild;
    @Nullable private static Method mAmmoBuilderCreate;
    @Nullable private static Method mAmmoBuilderSetId;
    @Nullable private static Method mAmmoBuilderSetCount;
    @Nullable private static Method mAmmoBuilderBuild;
    @Nullable private static Method mIAmmoSetId;

    private WeaponModManager() {}

    @Nullable
    private static Class<?> tryClass(String name) {
        try {
            return Class.forName(name);
        } catch (Throwable ignored) {
            return null;
        }
    }

    @Nullable
    private static Method tryMethod(@Nullable Class<?> cls, String name, Class<?>... params) {
        if (cls == null) return null;
        try {
            return cls.getMethod(name, params);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static void ensureReflect() {
        if (reflectChecked) return;
        reflectChecked = true;

        cIGun = tryClass("com.tacz.guns.api.item.IGun");
        cIAttachment = tryClass("com.tacz.guns.api.item.IAttachment");
        cAttachmentType = tryClass("com.tacz.guns.api.item.attachment.AttachmentType");

        mIGunGetOrNull = tryMethod(cIGun, "getIGunOrNull", ItemStack.class);
        mIGunGetGunId = tryMethod(cIGun, "getGunId", ItemStack.class);
        mIGunAllowAttachment = tryMethod(cIGun, "allowAttachment", ItemStack.class, ItemStack.class);
        mIGunAllowAttachmentType = cAttachmentType != null ? tryMethod(cIGun, "allowAttachmentType", ItemStack.class, cAttachmentType) : null;

        // TaCZ 1.2.x (MC 1.21.1): 3-arg signatures with HolderLookup.Provider first
        mIGunInstallAttachment3 = tryMethod(cIGun, "installAttachment", HolderLookup.Provider.class, ItemStack.class, ItemStack.class);
        mIGunInstallAttachment2 = tryMethod(cIGun, "installAttachment", ItemStack.class, ItemStack.class);
        mIGunUnloadAttachment3 = cAttachmentType != null
                ? tryMethod(cIGun, "unloadAttachment", HolderLookup.Provider.class, ItemStack.class, cAttachmentType) : null;
        mIGunUnloadAttachment2 = cAttachmentType != null
                ? tryMethod(cIGun, "unloadAttachment", ItemStack.class, cAttachmentType) : null;
        mIGunGetAttachmentId = cAttachmentType != null
                ? tryMethod(cIGun, "getAttachmentId", ItemStack.class, cAttachmentType) : null;
        mIGunGetAttachment3 = cAttachmentType != null
                ? tryMethod(cIGun, "getAttachment", HolderLookup.Provider.class, ItemStack.class, cAttachmentType) : null;
        mIGunGetAttachment2 = cAttachmentType != null
                ? tryMethod(cIGun, "getAttachment", ItemStack.class, cAttachmentType) : null;
        mIGunSetCurrentAmmoCount = tryMethod(cIGun, "setCurrentAmmoCount", ItemStack.class, int.class);

        mIAttachmentGetOrNull = tryMethod(cIAttachment, "getIAttachmentOrNull", ItemStack.class);
        mIAttachmentGetId = tryMethod(cIAttachment, "getAttachmentId", ItemStack.class);
        mIAttachmentSetId = tryMethod(cIAttachment, "setAttachmentId", ItemStack.class, ResourceLocation.class);
        mIAttachmentGetType = tryMethod(cIAttachment, "getType", ItemStack.class);

        Class<?> cApi = tryClass("com.tacz.guns.api.TimelessAPI");
        mTimelessAllAttachments = tryMethod(cApi, "getAllCommonAttachmentIndex");
        if (mTimelessAllAttachments == null && cApi != null) {
            for (Method m : cApi.getMethods()) {
                if (m.getParameterCount() == 0 && m.getName().toLowerCase().contains("commonattachmentindex")) {
                    mTimelessAllAttachments = m;
                    break;
                }
            }
        }
        mTimelessGunIndex = tryMethod(cApi, "getCommonGunIndex", ResourceLocation.class);

        Class<?> cTagMatcher = tryClass("com.tacz.guns.util.AllowAttachmentTagMatcher");
        mAllowTagMatch = tryMethod(cTagMatcher, "match", ResourceLocation.class, ResourceLocation.class);

        Class<?> cSlotAdapter = tryClass("com.tacz.guns.util.SlotAdapterHelper");
        mSelectedSlotAdapter = cAttachmentType != null
                ? tryMethod(cSlotAdapter, "getSelectedAvailableSlotAdapter", ItemStack.class, cAttachmentType) : null;

        Class<?> cPropMgr = tryClass("com.tacz.guns.resource.modifier.AttachmentPropertyManager");
        mPostChangeEvent = tryMethod(cPropMgr, "postChangeEvent", LivingEntity.class, ItemStack.class);

        Class<?> cAttachBuilder = tryClass("com.tacz.guns.api.item.builder.AttachmentItemBuilder");
        mAttachBuilderCreate = tryMethod(cAttachBuilder, "create");
        mAttachBuilderSetId = tryMethod(cAttachBuilder, "setId", ResourceLocation.class);
        mAttachBuilderBuild = tryMethod(cAttachBuilder, "build");

        Class<?> cAmmoBuilder = tryClass("com.tacz.guns.api.item.builder.AmmoItemBuilder");
        mAmmoBuilderCreate = tryMethod(cAmmoBuilder, "create");
        mAmmoBuilderSetId = tryMethod(cAmmoBuilder, "setId", ResourceLocation.class);
        mAmmoBuilderSetCount = tryMethod(cAmmoBuilder, "setCount", int.class);
        mAmmoBuilderBuild = tryMethod(cAmmoBuilder, "build");

        Class<?> cIAmmo = tryClass("com.tacz.guns.api.item.IAmmo");
        mIAmmoSetId = tryMethod(cIAmmo, "setAmmoId", ItemStack.class, ResourceLocation.class);

        LOGGER.info("[Breachable] TaCZ Weapon Modding API check: IGun={}, install3={}, unload3={}, allowTag={}, postChange={}, allAttachIdx={}",
                cIGun != null, mIGunInstallAttachment3 != null, mIGunUnloadAttachment3 != null,
                mAllowTagMatch != null, mPostChangeEvent != null, mTimelessAllAttachments != null);
    }

    @Nullable
    private static Object resolveIGun(ItemStack stack) {
        if (stack.isEmpty()) return null;
        ensureReflect();
        Item item = stack.getItem();
        if (cIGun != null && cIGun.isInstance(item)) {
            return item;
        }
        if (mIGunGetOrNull != null) {
            try {
                Object res = mIGunGetOrNull.invoke(null, stack);
                if (res != null) return res;
            } catch (Throwable ignored) {}
        }
        if (tryMethod(item.getClass(), "getGunId", ItemStack.class) != null) {
            return item;
        }
        return null;
    }

    @Nullable
    private static Object resolveAttachmentType(String name) {
        ensureReflect();
        if (cAttachmentType == null) return null;
        try {
            @SuppressWarnings({"unchecked", "rawtypes"})
            Object val = Enum.valueOf((Class<? extends Enum>) cAttachmentType, name);
            return val;
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static boolean isTaczGun(ItemStack stack) {
        return resolveIGun(stack) != null;
    }

    public static boolean isWeaponStack(ItemStack stack) {
        return isTaczGun(stack) || (!stack.isEmpty() && stack.getItem() instanceof BreachSniperItem);
    }

    @Nullable
    public static ResourceLocation getTaczGunId(ItemStack stack) {
        Object igun = resolveIGun(stack);
        if (igun == null) return null;
        try {
            Method m = mIGunGetGunId != null ? mIGunGetGunId : tryMethod(igun.getClass(), "getGunId", ItemStack.class);
            if (m == null) return null;
            Object id = m.invoke(igun, stack);
            return (id instanceof ResourceLocation rl) ? rl : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static ItemStack buildAttachmentStack(ResourceLocation attachId) {
        ensureReflect();
        if (mAttachBuilderCreate != null && mAttachBuilderSetId != null && mAttachBuilderBuild != null) {
            try {
                Object b = mAttachBuilderCreate.invoke(null);
                b = mAttachBuilderSetId.invoke(b, attachId);
                Object st = mAttachBuilderBuild.invoke(b);
                if (st instanceof ItemStack stack && !stack.isEmpty()) {
                    return stack;
                }
            } catch (Throwable ignored) {}
        }
        try {
            ResourceLocation itemId = ResourceLocation.fromNamespaceAndPath("tacz", "attachment");
            if (BuiltInRegistries.ITEM.containsKey(itemId)) {
                Item attachItem = BuiltInRegistries.ITEM.get(itemId);
                ItemStack stack = new ItemStack(attachItem);
                Method mSet = mIAttachmentSetId != null
                        ? mIAttachmentSetId
                        : tryMethod(attachItem.getClass(), "setAttachmentId", ItemStack.class, ResourceLocation.class);
                if (mSet != null) {
                    mSet.invoke(attachItem, stack, attachId);
                    return stack;
                }
            }
        } catch (Throwable ignored) {}
        return ItemStack.EMPTY;
    }

    private static boolean checkAllowAttachment(Object igun, ItemStack gunStack, ItemStack attachStack) {
        try {
            Method m = mIGunAllowAttachment != null
                    ? mIGunAllowAttachment
                    : tryMethod(igun.getClass(), "allowAttachment", ItemStack.class, ItemStack.class);
            if (m == null) return false;
            return Boolean.TRUE.equals(m.invoke(igun, gunStack, attachStack));
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * Enforces TaCZ's native allow_attachments tag matcher so third-party refit mods cannot flood the menu
     * with incompatible attachments while still respecting active slot adapters if installed on the gun.
     */
    private static boolean matchesGunAttachmentTags(
            ItemStack gunStack,
            @Nullable ResourceLocation gunId,
            @Nullable Object typeObj,
            ResourceLocation attachId
    ) {
        if (mAllowTagMatch == null || gunId == null) return true;
        try {
            if (Boolean.TRUE.equals(mAllowTagMatch.invoke(null, gunId, attachId))) {
                return true;
            }
            if (mSelectedSlotAdapter != null && typeObj != null) {
                Object adapter = mSelectedSlotAdapter.invoke(null, gunStack, typeObj);
                if (adapter != null) {
                    return true;
                }
            }
            return false;
        } catch (Throwable ignored) {
            return true;
        }
    }

    private static boolean isAttachmentStrictlyAllowed(
            Object igun,
            ItemStack gunStack,
            @Nullable ResourceLocation gunId,
            @Nullable Object typeObj,
            ResourceLocation attachId,
            ItemStack attachStack
    ) {
        if (!checkAllowAttachment(igun, gunStack, attachStack)) return false;
        return matchesGunAttachmentTags(gunStack, gunId, typeObj, attachId);
    }

    private static boolean isHiddenAttachment(Object commonAttachIndex) {
        try {
            Method mPojo = tryMethod(commonAttachIndex.getClass(), "getPojo");
            if (mPojo == null) return false;
            Object pojo = mPojo.invoke(commonAttachIndex);
            if (pojo == null) return false;
            Method mHidden = tryMethod(pojo.getClass(), "isHidden");
            if (mHidden != null && Boolean.TRUE.equals(mHidden.invoke(pojo))) {
                return true;
            }
        } catch (Throwable ignored) {}
        return false;
    }

    private static boolean checkAllowAttachmentType(Object igun, ItemStack gunStack, Object typeObj) {
        try {
            Method m = mIGunAllowAttachmentType != null
                    ? mIGunAllowAttachmentType
                    : tryMethod(igun.getClass(), "allowAttachmentType", ItemStack.class, cAttachmentType);
            if (m != null) {
                return Boolean.TRUE.equals(m.invoke(igun, gunStack, typeObj));
            }
        } catch (Throwable ignored) {}
        try {
            ResourceLocation gunId = getTaczGunId(gunStack);
            if (gunId != null && mTimelessGunIndex != null) {
                Object optObj = mTimelessGunIndex.invoke(null, gunId);
                if (optObj instanceof Optional<?> opt && opt.isPresent()) {
                    Object gunData = opt.get().getClass().getMethod("getGunData").invoke(opt.get());
                    if (gunData != null) {
                        Method mAllowTypes = tryMethod(gunData.getClass(), "getAllowAttachments");
                        if (mAllowTypes == null) mAllowTypes = tryMethod(gunData.getClass(), "getAllowAttachmentType");
                        if (mAllowTypes == null) mAllowTypes = tryMethod(gunData.getClass(), "getAllowAttachmentTypes");
                        if (mAllowTypes != null) {
                            Object allowedTypes = mAllowTypes.invoke(gunData);
                            if (allowedTypes instanceof Collection<?> col) {
                                return col.contains(typeObj);
                            }
                        }
                    }
                }
            }
        } catch (Throwable ignored) {}
        return false;
    }

    private static Set<String> getBlacklistedAttachmentIds() {
        Set<String> set = new HashSet<>();
        for (String raw : Wave8Config.WEAPON_MOD_BLACKLIST.get()) {
            if (raw != null && !raw.isBlank()) set.add(raw.trim().toLowerCase());
        }
        return set;
    }

    private static Set<String> getDisabledSlotTypes() {
        Set<String> set = new HashSet<>();
        for (String raw : Wave8Config.WEAPON_MOD_DISABLED_SLOTS.get()) {
            if (raw != null && !raw.isBlank()) set.add(raw.trim().toUpperCase());
        }
        return set;
    }

    private static boolean invokeInstallAttachment(
            Object igun,
            @Nullable HolderLookup.Provider reg,
            ItemStack gunStack,
            ItemStack attachStack
    ) {
        try {
            Method m3 = mIGunInstallAttachment3 != null
                    ? mIGunInstallAttachment3
                    : tryMethod(igun.getClass(), "installAttachment", HolderLookup.Provider.class, ItemStack.class, ItemStack.class);
            if (m3 != null && reg != null) {
                m3.invoke(igun, reg, gunStack, attachStack);
                return true;
            }
            Method m2 = mIGunInstallAttachment2 != null
                    ? mIGunInstallAttachment2
                    : tryMethod(igun.getClass(), "installAttachment", ItemStack.class, ItemStack.class);
            if (m2 != null) {
                m2.invoke(igun, gunStack, attachStack);
                return true;
            }
        } catch (Throwable e) {
            LOGGER.warn("[Breachable] installAttachment failed: {}", e.toString());
        }
        return false;
    }

    private static boolean invokeUnloadAttachment(
            Object igun,
            @Nullable HolderLookup.Provider reg,
            ItemStack gunStack,
            Object typeObj
    ) {
        try {
            Method m3 = mIGunUnloadAttachment3 != null
                    ? mIGunUnloadAttachment3
                    : (cAttachmentType != null
                            ? tryMethod(igun.getClass(), "unloadAttachment", HolderLookup.Provider.class, ItemStack.class, cAttachmentType)
                            : null);
            if (m3 != null && reg != null) {
                m3.invoke(igun, reg, gunStack, typeObj);
                return true;
            }
            Method m2 = mIGunUnloadAttachment2 != null
                    ? mIGunUnloadAttachment2
                    : (cAttachmentType != null ? tryMethod(igun.getClass(), "unloadAttachment", ItemStack.class, cAttachmentType) : null);
            if (m2 != null) {
                m2.invoke(igun, gunStack, typeObj);
                return true;
            }
        } catch (Throwable e) {
            LOGGER.warn("[Breachable] unloadAttachment failed: {}", e.toString());
        }
        return false;
    }

    private static void postAttachmentChange(@Nullable LivingEntity holder, ItemStack gunStack) {
        if (holder == null || gunStack.isEmpty() || mPostChangeEvent == null) return;
        try {
            mPostChangeEvent.invoke(null, holder, gunStack);
        } catch (Throwable ignored) {}
    }

    /** Applies saved attachment overrides to a TaCZ gun stack cleanly (TaCZ 1.21.1 Provider-aware). */
    public static void applyAttachmentsToGun(
            ItemStack gunStack,
            @Nullable Map<String, String> overrides,
            @Nullable HolderLookup.Provider reg
    ) {
        if (gunStack.isEmpty() || overrides == null || overrides.isEmpty()) return;
        Object igun = resolveIGun(gunStack);
        if (igun == null) return;

        try {
            Set<String> blacklist = getBlacklistedAttachmentIds();
            Set<String> disabledSlots = getDisabledSlotTypes();
            ResourceLocation gunId = getTaczGunId(gunStack);

            for (String slotName : SLOT_ORDER) {
                if (disabledSlots.contains(slotName)) continue;
                String wanted = overrides.get(slotName);
                if (wanted == null) continue;
                Object typeObj = resolveAttachmentType(slotName);
                if (typeObj == null) continue;
                if (!checkAllowAttachmentType(igun, gunStack, typeObj)) continue;

                if (wanted.isEmpty() || "NONE".equalsIgnoreCase(wanted)) {
                    invokeUnloadAttachment(igun, reg, gunStack, typeObj);
                } else {
                    if (blacklist.contains(wanted.toLowerCase())) continue;
                    ResourceLocation rl = ResourceLocation.tryParse(wanted);
                    if (rl == null) continue;
                    ItemStack attachStack = buildAttachmentStack(rl);
                    if (attachStack.isEmpty()) continue;
                    if (isAttachmentStrictlyAllowed(igun, gunStack, gunId, typeObj, rl, attachStack)) {
                        invokeInstallAttachment(igun, reg, gunStack, attachStack);
                    }
                }
            }
        } catch (Throwable e) {
            LOGGER.warn("[Breachable] Failed applying TaCZ attachments: {}", e.toString());
        }
    }

    private static String readEquippedAttachmentId(
            Object igun,
            ItemStack gunStack,
            String slotName,
            @Nullable HolderLookup.Provider reg
    ) {
        Object typeObj = resolveAttachmentType(slotName);
        if (typeObj == null) return "";
        try {
            Method mGetId = mIGunGetAttachmentId != null
                    ? mIGunGetAttachmentId
                    : tryMethod(igun.getClass(), "getAttachmentId", ItemStack.class, cAttachmentType);
            if (mGetId != null) {
                Object id = mGetId.invoke(igun, gunStack, typeObj);
                if (id instanceof ResourceLocation rl) {
                    String s = rl.toString();
                    if (!s.equals("tacz:empty") && !s.endsWith(":empty")) return s;
                }
            }
            Object stObj = null;
            Method mGet3 = mIGunGetAttachment3 != null
                    ? mIGunGetAttachment3
                    : tryMethod(igun.getClass(), "getAttachment", HolderLookup.Provider.class, ItemStack.class, cAttachmentType);
            if (mGet3 != null && reg != null) {
                stObj = mGet3.invoke(igun, reg, gunStack, typeObj);
            } else {
                Method mGet2 = mIGunGetAttachment2 != null
                        ? mIGunGetAttachment2
                        : tryMethod(igun.getClass(), "getAttachment", ItemStack.class, cAttachmentType);
                if (mGet2 != null) {
                    stObj = mGet2.invoke(igun, gunStack, typeObj);
                }
            }
            if (stObj instanceof ItemStack aStack && !aStack.isEmpty() && mIAttachmentGetId != null) {
                Object iAttach = (mIAttachmentGetOrNull != null) ? mIAttachmentGetOrNull.invoke(null, aStack) : aStack.getItem();
                if (iAttach != null) {
                    Object id = mIAttachmentGetId.invoke(iAttach, aStack);
                    if (id instanceof ResourceLocation rl) {
                        String s = rl.toString();
                        if (!s.equals("tacz:empty") && !s.endsWith(":empty")) return s;
                    }
                }
            }
        } catch (Throwable ignored) {}
        return "";
    }

    @Nullable
    private static String resolveAttachmentTypeName(Object commonAttachIndex, ItemStack attachStack) {
        try {
            Method m = tryMethod(commonAttachIndex.getClass(), "getType");
            if (m != null) {
                Object t = m.invoke(commonAttachIndex);
                if (t != null) return t.toString();
            }
        } catch (Throwable ignored) {}
        if (!attachStack.isEmpty()) {
            try {
                Method m = mIAttachmentGetType != null
                        ? mIAttachmentGetType
                        : tryMethod(attachStack.getItem().getClass(), "getType", ItemStack.class);
                if (m != null) {
                    Object t = m.invoke(attachStack.getItem(), attachStack);
                    if (t != null) return t.toString();
                }
            } catch (Throwable ignored) {}
        }
        return null;
    }

    /** Discovers all strictly compatible TaCZ attachments for a given gun across all 6 attachment slots. */
    private static List<WeaponModSyncPayload.SlotGroup> discoverSlotsForGun(
            ItemStack gunStack,
            @Nullable HolderLookup.Provider reg
    ) {
        List<WeaponModSyncPayload.SlotGroup> groups = new ArrayList<>();
        Object igun = resolveIGun(gunStack);
        if (igun == null) {
            return groups;
        }
        try {
            Set<String> blacklist = getBlacklistedAttachmentIds();
            Set<String> disabledSlots = getDisabledSlotTypes();
            ResourceLocation gunId = getTaczGunId(gunStack);
            ItemStack testGun = gunStack.copy();

            Map<String, Object> typeObjBySlot = new LinkedHashMap<>();
            Map<String, Boolean> supportedBySlot = new LinkedHashMap<>();
            Map<String, List<WeaponModSyncPayload.AttachmentOption>> byType = new LinkedHashMap<>();
            for (String slotName : SLOT_ORDER) {
                if (disabledSlots.contains(slotName)) continue;
                Object typeObj = resolveAttachmentType(slotName);
                typeObjBySlot.put(slotName, typeObj);
                boolean sup = typeObj != null && checkAllowAttachmentType(igun, testGun, typeObj);
                supportedBySlot.put(slotName, sup);
                byType.put(slotName, new ArrayList<>());
            }

            Iterable<?> entries = null;
            if (mTimelessAllAttachments != null) {
                Object allObj = mTimelessAllAttachments.invoke(null);
                if (allObj instanceof Map<?, ?> map) {
                    entries = map.entrySet();
                } else if (allObj instanceof Iterable<?> it) {
                    entries = it;
                }
            }

            if (entries != null) {
                for (Object rawEntry : entries) {
                    if (!(rawEntry instanceof Map.Entry<?, ?> entry)) continue;
                    if (!(entry.getKey() instanceof ResourceLocation attachId)) continue;
                    if (blacklist.contains(attachId.toString().toLowerCase())) continue;

                    Object idx = entry.getValue();
                    if (idx == null) continue;
                    if (isHiddenAttachment(idx)) continue;

                    ItemStack attachStack = buildAttachmentStack(attachId);
                    if (attachStack.isEmpty()) continue;

                    String typeName = resolveAttachmentTypeName(idx, attachStack);
                    if (typeName == null) continue;
                    if (!Boolean.TRUE.equals(supportedBySlot.get(typeName))) continue;
                    List<WeaponModSyncPayload.AttachmentOption> bucket = byType.get(typeName);
                    if (bucket == null) continue;

                    Object typeObj = typeObjBySlot.get(typeName);
                    if (!isAttachmentStrictlyAllowed(igun, testGun, gunId, typeObj, attachId, attachStack)) continue;

                    String displayName = attachStack.getHoverName().getString();
                    if (displayName.length() > 48) displayName = displayName.substring(0, 48);
                    bucket.add(new WeaponModSyncPayload.AttachmentOption(attachId.toString(), displayName, attachStack));
                }
            }

            for (String slotName : SLOT_ORDER) {
                if (disabledSlots.contains(slotName)) continue;
                boolean supported = Boolean.TRUE.equals(supportedBySlot.get(slotName));
                List<WeaponModSyncPayload.AttachmentOption> opts = byType.getOrDefault(slotName, List.of());
                opts.sort(Comparator.comparing(WeaponModSyncPayload.AttachmentOption::displayName, String.CASE_INSENSITIVE_ORDER));
                String equipped = supported ? readEquippedAttachmentId(igun, gunStack, slotName, reg) : "";
                groups.add(new WeaponModSyncPayload.SlotGroup(slotName, supported, equipped, opts));
            }
        } catch (Throwable e) {
            LOGGER.warn("[Breachable] Error discovering TaCZ attachments for {}: {}", getTaczGunId(gunStack), e.toString());
        }
        return groups;
    }

    /** Extracts a KitDefinition's Primary and Secondary weapon pools (Option B), or auto-detects from hotbar (Option A fallback). */
    public static void resolveKitWeaponPools(
            ArenaData.KitDefinition kit,
            HolderLookup.Provider reg,
            List<ItemStack> outPrimary,
            List<ItemStack> outSecondary
    ) {
        outPrimary.clear();
        outSecondary.clear();

        // Option B: Explicit Primary (up to 3) & Secondary (up to 2) weapon slots from KitEditor
        for (CompoundTag tag : kit.primaryWeapons) {
            CompoundTag clean = tag.copy();
            clean.remove("BreachSlot");
            ItemStack st = ItemStack.parseOptional(reg, clean);
            if (!st.isEmpty()) outPrimary.add(st);
        }
        for (CompoundTag tag : kit.secondaryWeapons) {
            CompoundTag clean = tag.copy();
            clean.remove("BreachSlot");
            ItemStack st = ItemStack.parseOptional(reg, clean);
            if (!st.isEmpty()) outSecondary.add(st);
        }

        // Option A Fallback: Auto-detect 1st & 2nd weapons in hotbar if explicit pools are empty
        if (outPrimary.isEmpty() && outSecondary.isEmpty()) {
            ItemStack[] hb = new ItemStack[9];
            for (CompoundTag tag : kit.mainSlots) {
                int slot = tag.getInt("BreachSlot");
                if (slot < 0 || slot >= 9) continue;
                CompoundTag clean = tag.copy();
                clean.remove("BreachSlot");
                ItemStack st = ItemStack.parseOptional(reg, clean);
                if (!st.isEmpty() && isWeaponStack(st)) {
                    hb[slot] = st;
                }
            }
            for (int i = 0; i < 9; i++) {
                if (hb[i] == null) continue;
                if (outPrimary.isEmpty()) outPrimary.add(hb[i]);
                else if (outSecondary.isEmpty()) {
                    outSecondary.add(hb[i]);
                    break;
                }
            }
        }
    }

    /** Extracts a KitDefinition's optional G1/G2 Secondary Gadget choices. */
    public static List<ItemStack> resolveKitSecondaryGadgets(ArenaData.KitDefinition kit, HolderLookup.Provider reg) {
        List<ItemStack> out = new ArrayList<>();
        for (CompoundTag tag : kit.secondaryGadgets) {
            CompoundTag clean = tag.copy();
            clean.remove("BreachSlot");
            ItemStack st = ItemStack.parseOptional(reg, clean);
            if (!st.isEmpty()) out.add(st);
        }
        return out;
    }

    /** Applies a KitDefinition to a player along with their saved weapon picks, TaCZ attachments & auto-ammo! */
    public static void applyCustomizedKit(ServerPlayer player, ArenaData.KitDefinition kit) {
        kit.applyToPlayer(player);
        if (!Wave8Config.WEAPON_MOD_ENABLED.get()) return;

        HolderLookup.Provider reg = player.registryAccess();
        PlayerLoadoutStore.KitLoadout loadout = PlayerLoadoutStore.getOrCreate(player.getUUID(), kit.name);

        boolean hasExplicitPrimary = !kit.primaryWeapons.isEmpty();
        boolean hasExplicitSecondary = !kit.secondaryWeapons.isEmpty();

        if (hasExplicitPrimary || hasExplicitSecondary) {
            List<ItemStack> primPool = new ArrayList<>();
            List<ItemStack> secPool = new ArrayList<>();
            resolveKitWeaponPools(kit, reg, primPool, secPool);

            if (hasExplicitPrimary && !primPool.isEmpty()) {
                int idx = Math.max(0, Math.min(loadout.primaryIndex, primPool.size() - 1));
                ItemStack chosen = primPool.get(idx).copy();
                applySavedOverrides(chosen, loadout, reg);
                postAttachmentChange(player, chosen);
                topUpWeaponMag(chosen);
                placeInHotbarSlotSafely(player, 0, chosen);
                if (Wave8Config.WEAPON_MOD_AUTO_AMMO.get()) {
                    grantMatchingAmmo(player, chosen, Wave8Config.WEAPON_MOD_PRIMARY_MAGS.get());
                }
            }
            if (hasExplicitSecondary && !secPool.isEmpty()) {
                int idx = Math.max(0, Math.min(loadout.secondaryIndex, secPool.size() - 1));
                ItemStack chosen = secPool.get(idx).copy();
                applySavedOverrides(chosen, loadout, reg);
                postAttachmentChange(player, chosen);
                topUpWeaponMag(chosen);
                placeInHotbarSlotSafely(player, 1, chosen);
                if (Wave8Config.WEAPON_MOD_AUTO_AMMO.get()) {
                    grantMatchingAmmo(player, chosen, Wave8Config.WEAPON_MOD_SECONDARY_MAGS.get());
                }
            }
        } else {
            // Option A Fallback: customize guns already placed in hotbar 0..8
            for (int i = 0; i < 9; i++) {
                ItemStack st = player.getInventory().items.get(i);
                if (isTaczGun(st)) {
                    applySavedOverrides(st, loadout, reg);
                    postAttachmentChange(player, st);
                }
            }
        }

        // Equip player's chosen Secondary Gadget (G1/G2) into U2 (slot 3) or first free Utility slot 2..5
        List<ItemStack> secGadgets = resolveKitSecondaryGadgets(kit, reg);
        if (!secGadgets.isEmpty()) {
            int gIdx = Math.max(0, Math.min(loadout.gadgetIndex, secGadgets.size() - 1));
            ItemStack chosenGadget = secGadgets.get(gIdx).copy();
            if (player.getInventory().items.get(TacticalInventoryManager.SLOT_UTIL_2).isEmpty()) {
                player.getInventory().items.set(TacticalInventoryManager.SLOT_UTIL_2, chosenGadget);
            } else {
                boolean placed = false;
                for (int u = TacticalInventoryManager.SLOT_UTIL_1; u <= TacticalInventoryManager.SLOT_UTIL_4; u++) {
                    if (player.getInventory().items.get(u).isEmpty()) {
                        player.getInventory().items.set(u, chosenGadget);
                        placed = true;
                        break;
                    }
                }
                if (!placed) {
                    // U1..U4 are all full -> place secondary gadget into reserve so TacticalInventoryManager promotes it to U5!
                    TacticalInventoryManager.placeInHiddenReserve(player, chosenGadget);
                }
            }
        }

        player.getInventory().setChanged();
        player.inventoryMenu.broadcastFullState();
    }

    private static void applySavedOverrides(
            ItemStack weapon,
            PlayerLoadoutStore.KitLoadout loadout,
            @Nullable HolderLookup.Provider reg
    ) {
        ResourceLocation gunId = getTaczGunId(weapon);
        if (gunId == null) return;
        Map<String, String> map = loadout.gunAttachments.get(gunId.toString());
        if (map != null && !map.isEmpty()) {
            applyAttachmentsToGun(weapon, map, reg);
        }
    }

    private static void placeInHotbarSlotSafely(ServerPlayer player, int slotIdx, ItemStack weapon) {
        ItemStack existing = player.getInventory().items.get(slotIdx);
        player.getInventory().items.set(slotIdx, weapon);
        if (!existing.isEmpty()) {
            player.getInventory().add(existing);
        }
    }

    private static void topUpWeaponMag(ItemStack weapon) {
        if (weapon.getItem() instanceof BreachSniperItem) {
            BreachSniperItem.setLoadedAmmo(weapon, BreachSniperManager.getMaxMag());
            return;
        }
        Object igun = resolveIGun(weapon);
        if (igun == null || mTimelessGunIndex == null) return;
        try {
            ResourceLocation gunId = getTaczGunId(weapon);
            if (gunId == null) return;
            Object optObj = mTimelessGunIndex.invoke(null, gunId);
            if (!(optObj instanceof Optional<?> opt) || opt.isEmpty()) return;
            Object gunData = opt.get().getClass().getMethod("getGunData").invoke(opt.get());
            if (gunData == null) return;
            int mag = 0;
            try {
                Class<?> cAttachUtils = tryClass("com.tacz.guns.util.AttachmentDataUtils");
                Method mWithAttach = tryMethod(cAttachUtils, "getAmmoCountWithAttachment", ItemStack.class, gunData.getClass());
                if (mWithAttach != null) {
                    Object res = mWithAttach.invoke(null, weapon, gunData);
                    if (res instanceof Integer v) mag = v;
                }
            } catch (Throwable ignored) {}
            if (mag <= 0) {
                Object magObj = gunData.getClass().getMethod("getAmmoAmount").invoke(gunData);
                if (magObj instanceof Integer v) mag = v;
            }
            if (mag > 0) {
                Method mSet = mIGunSetCurrentAmmoCount != null
                        ? mIGunSetCurrentAmmoCount
                        : tryMethod(igun.getClass(), "setCurrentAmmoCount", ItemStack.class, int.class);
                if (mSet != null) {
                    mSet.invoke(igun, weapon, mag);
                }
            }
        } catch (Throwable ignored) {}
    }

    private static ItemStack buildAmmoStack(ResourceLocation ammoId, int count) {
        ensureReflect();
        if (mAmmoBuilderCreate != null && mAmmoBuilderSetId != null && mAmmoBuilderBuild != null) {
            try {
                Object b = mAmmoBuilderCreate.invoke(null);
                b = mAmmoBuilderSetId.invoke(b, ammoId);
                if (mAmmoBuilderSetCount != null) {
                    b = mAmmoBuilderSetCount.invoke(b, count);
                }
                Object stObj = mAmmoBuilderBuild.invoke(b);
                if (stObj instanceof ItemStack st && !st.isEmpty()) {
                    st.setCount(Math.max(1, count));
                    return st;
                }
            } catch (Throwable ignored) {}
        }
        try {
            ResourceLocation itemId = ResourceLocation.fromNamespaceAndPath("tacz", "ammo");
            if (BuiltInRegistries.ITEM.containsKey(itemId)) {
                Item ammoItem = BuiltInRegistries.ITEM.get(itemId);
                ItemStack st = new ItemStack(ammoItem, Math.max(1, count));
                Method mSet = mIAmmoSetId != null
                        ? mIAmmoSetId
                        : tryMethod(ammoItem.getClass(), "setAmmoId", ItemStack.class, ResourceLocation.class);
                if (mSet != null) {
                    mSet.invoke(ammoItem, st, ammoId);
                    return st;
                }
            }
        } catch (Throwable ignored) {}
        return ItemStack.EMPTY;
    }

    private static void grantMatchingAmmo(ServerPlayer player, ItemStack weapon, int magazines) {
        if (magazines <= 0) return;
        if (weapon.getItem() instanceof BreachSniperItem) {
            int want = Math.max(1, BreachSniperManager.getMaxMag() * magazines);
            int cur = BreachSniperManager.countReserveShells(player);
            if (cur < want) {
                int add = want - cur;
                while (add > 0) {
                    int batch = Math.min(16, add);
                    TacticalInventoryManager.placeInHiddenReserve(player, new ItemStack(Breachable.EXPLOSIVE_SHELL_ITEM.get(), batch));
                    add -= batch;
                }
            }
            return;
        }
        ensureReflect();
        if (mTimelessGunIndex == null) return;
        try {
            ResourceLocation gunId = getTaczGunId(weapon);
            if (gunId == null) return;
            Object optObj = mTimelessGunIndex.invoke(null, gunId);
            if (!(optObj instanceof Optional<?> opt) || opt.isEmpty()) return;
            Object gunData = opt.get().getClass().getMethod("getGunData").invoke(opt.get());
            if (gunData == null) return;
            Object magObj = gunData.getClass().getMethod("getAmmoAmount").invoke(gunData);
            Object aidObj = gunData.getClass().getMethod("getAmmoId").invoke(gunData);
            if (!(magObj instanceof Integer magSize) || !(aidObj instanceof ResourceLocation ammoId)) return;

            int want = Math.max(1, magSize) * magazines;
            int remaining = want;
            while (remaining > 0) {
                int batch = Math.min(60, remaining);
                ItemStack ammoStack = buildAmmoStack(ammoId, batch);
                if (!ammoStack.isEmpty()) {
                    TacticalInventoryManager.placeInHiddenReserve(player, ammoStack);
                } else {
                    break;
                }
                remaining -= batch;
            }
        } catch (Throwable ignored) {}
    }

    public static void openForPlayer(ServerLevel level, ServerPlayer player, String requestedKit, boolean openScreen) {
        if (!Wave8Config.WEAPON_MOD_ENABLED.get()) {
            player.displayClientMessage(Component.translatable("msg.breachable.weapon_mod_disabled"), true);
            return;
        }
        ArenaData data = ArenaData.get(level);
        String kitName = requestedKit != null ? requestedKit.trim() : "";
        if (kitName.isEmpty()) {
            kitName = MatchManager.getSelectedKitForPlayer(player.getUUID());
        }
        ArenaData.KitDefinition kit = data.getKits().get(kitName);
        if (kit == null) {
            player.displayClientMessage(Component.translatable("msg.breachable.weapon_mod_select_kit_first"), true);
            return;
        }

        HolderLookup.Provider reg = player.registryAccess();
        PlayerLoadoutStore.KitLoadout loadout = PlayerLoadoutStore.getOrCreate(player.getUUID(), kit.name);
        List<ItemStack> primRaw = new ArrayList<>();
        List<ItemStack> secRaw = new ArrayList<>();
        resolveKitWeaponPools(kit, reg, primRaw, secRaw);

        List<ItemStack> gadgetRaw = resolveKitSecondaryGadgets(kit, reg);
        if (primRaw.isEmpty() && secRaw.isEmpty() && gadgetRaw.isEmpty()) {
            player.displayClientMessage(Component.translatable("msg.breachable.weapon_mod_no_guns", kit.name), true);
            return;
        }

        int selP = primRaw.isEmpty() ? 0 : Math.max(0, Math.min(loadout.primaryIndex, primRaw.size() - 1));
        int selS = secRaw.isEmpty() ? 0 : Math.max(0, Math.min(loadout.secondaryIndex, secRaw.size() - 1));
        int selG = gadgetRaw.isEmpty() ? 0 : Math.max(0, Math.min(loadout.gadgetIndex, gadgetRaw.size() - 1));

        List<WeaponModSyncPayload.WeaponEntry> primEntries = buildWeaponEntries(primRaw, loadout, reg);
        List<WeaponModSyncPayload.WeaponEntry> secEntries = buildWeaponEntries(secRaw, loadout, reg);
        List<WeaponModSyncPayload.GadgetOption> gadgetEntries = new ArrayList<>(gadgetRaw.size());
        for (ItemStack gst : gadgetRaw) {
            String gName = gst.getHoverName().getString();
            if (gst.getCount() > 1) gName = gst.getCount() + "x " + gName;
            if (gName.length() > 48) gName = gName.substring(0, 48);
            gadgetEntries.add(new WeaponModSyncPayload.GadgetOption(gName, gst.copy()));
        }

        PacketDistributor.sendToPlayer(player, new WeaponModSyncPayload(
                openScreen, kit.name, selP, selS, selG, primEntries, secEntries, gadgetEntries
        ));
    }

    private static List<WeaponModSyncPayload.WeaponEntry> buildWeaponEntries(
            List<ItemStack> rawList,
            PlayerLoadoutStore.KitLoadout loadout,
            HolderLookup.Provider reg
    ) {
        List<WeaponModSyncPayload.WeaponEntry> out = new ArrayList<>(rawList.size());
        for (ItemStack raw : rawList) {
            ItemStack preview = raw.copy();
            applySavedOverrides(preview, loadout, reg);
            ResourceLocation gunId = getTaczGunId(preview);
            String gunIdStr = gunId != null ? gunId.toString() : "";
            String wName = preview.getHoverName().getString();
            if (wName.length() > 48) wName = wName.substring(0, 48);
            List<WeaponModSyncPayload.SlotGroup> slots = discoverSlotsForGun(preview, reg);
            out.add(new WeaponModSyncPayload.WeaponEntry(gunIdStr, wName, preview, slots));
        }
        return out;
    }

    public static void handleAction(ServerPlayer player, WeaponModActionPayload payload) {
        if (!Wave8Config.WEAPON_MOD_ENABLED.get()) return;
        ServerLevel level = player.serverLevel();
        String act = payload.action();
        String kitName = payload.kitName().trim();

        if ("OPEN".equals(act)) {
            openForPlayer(level, player, kitName, true);
            return;
        }
        if ("BACK_MATCH".equals(act)) {
            MatchManager.sendSyncToPlayer(level, player, true);
            return;
        }

        ArenaData.KitDefinition kit = ArenaData.get(level).getKits().get(kitName);
        if (kit == null) return;
        PlayerLoadoutStore.KitLoadout loadout = PlayerLoadoutStore.getOrCreate(player.getUUID(), kit.name);

        switch (act) {
            case "SELECT_PRIMARY" -> {
                try {
                    loadout.primaryIndex = Math.max(0, Integer.parseInt(payload.arg1()));
                    PlayerLoadoutStore.save();
                    player.playNotifySound(SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.PLAYERS, 0.7f, 1.3f);
                } catch (NumberFormatException ignored) {}
                openForPlayer(level, player, kit.name, false);
            }
            case "SELECT_GADGET" -> {
                try {
                    loadout.gadgetIndex = Math.max(0, Integer.parseInt(payload.arg1()));
                    PlayerLoadoutStore.save();
                    player.playNotifySound(SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.PLAYERS, 0.7f, 1.35f);
                } catch (NumberFormatException ignored) {}
                openForPlayer(level, player, kit.name, false);
            }
            case "SELECT_SECONDARY" -> {
                try {
                    loadout.secondaryIndex = Math.max(0, Integer.parseInt(payload.arg1()));
                    PlayerLoadoutStore.save();
                    player.playNotifySound(SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.PLAYERS, 0.7f, 1.3f);
                } catch (NumberFormatException ignored) {}
                openForPlayer(level, player, kit.name, false);
            }
            case "SET_ATTACHMENT" -> {
                // arg1 = "gunId|SLOT_TYPE", arg2 = attachmentId or "NONE"
                String[] parts = payload.arg1().split("\\|");
                if (parts.length == 2 && !parts[0].isEmpty()) {
                    String gunId = parts[0];
                    String slotType = parts[1];
                    if (getDisabledSlotTypes().contains(slotType.toUpperCase())) {
                        openForPlayer(level, player, kit.name, false);
                        return;
                    }
                    String attachId = payload.arg2().trim();
                    loadout.getOrCreateGunMap(gunId).put(slotType, attachId.isEmpty() ? "NONE" : attachId);
                    PlayerLoadoutStore.save();
                    player.playNotifySound(SoundEvents.ARMOR_EQUIP_IRON.value(), SoundSource.PLAYERS, 0.65f, 1.45f);
                }
                openForPlayer(level, player, kit.name, false);
            }
            case "RESET_GUN" -> {
                String gunId = payload.arg1().trim();
                if (!gunId.isEmpty()) {
                    loadout.gunAttachments.remove(gunId);
                    PlayerLoadoutStore.save();
                    player.playNotifySound(SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.PLAYERS, 0.65f, 0.9f);
                }
                openForPlayer(level, player, kit.name, false);
            }
            case "TEST_EQUIP" -> {
                if (!MatchManager.isMatchRunning() && (Wave8Config.WEAPON_MOD_ALLOW_IN_LOBBY.get() || player.hasPermissions(2))) {
                    applyCustomizedKit(player, kit);
                    player.playNotifySound(SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 0.75f, 1.3f);
                    player.displayClientMessage(Component.translatable("msg.breachable.weapon_mod_equipped", kit.name), true);
                }
            }
            default -> {}
        }
    }
}
