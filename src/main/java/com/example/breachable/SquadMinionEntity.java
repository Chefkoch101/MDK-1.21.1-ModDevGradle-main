package com.example.breachable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.navigation.GroundPathNavigation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.AxeItem;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.SwordItem;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.scores.Team;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

/**
 * Tactical AI squad operator spawned by the Team Leader's Command Banner.
 * Scans any existing Breachable kit (armor, TaCZ/Superb Warfare guns, Breachable gadgets),
 * performs player-like movement (sprinting, crouching, combat strafing, cover-seeking,
 * corner peeking, head scanning), fires ballistic bursts integrated with BreachHandler,
 * and logically deploys kit gadgets (breaching, EMP, gas, defense setup).
 */
public class SquadMinionEntity extends PathfinderMob {
    private static final EntityDataAccessor<Optional<UUID>> DATA_LEADER_UUID =
            SynchedEntityData.defineId(SquadMinionEntity.class, EntityDataSerializers.OPTIONAL_UUID);
    private static final EntityDataAccessor<String> DATA_MATCH_SIDE =
            SynchedEntityData.defineId(SquadMinionEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<String> DATA_KIT_NAME =
            SynchedEntityData.defineId(SquadMinionEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<String> DATA_ORDER =
            SynchedEntityData.defineId(SquadMinionEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<Boolean> DATA_AIMING =
            SynchedEntityData.defineId(SquadMinionEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> DATA_RELOADING =
            SynchedEntityData.defineId(SquadMinionEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Integer> DATA_SLOT_INDEX =
            SynchedEntityData.defineId(SquadMinionEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Optional<UUID>> DATA_SKIN_SEED =
            SynchedEntityData.defineId(SquadMinionEntity.class, EntityDataSerializers.OPTIONAL_UUID);
    private static final EntityDataAccessor<Boolean> DATA_MATCH_BOT =
            SynchedEntityData.defineId(SquadMinionEntity.class, EntityDataSerializers.BOOLEAN);

    private static final DustParticleOptions TRACER_PARTICLE =
            new DustParticleOptions(new Vector3f(1.0f, 0.86f, 0.42f), 0.45f);
    private static final DustParticleOptions MUZZLE_PARTICLE =
            new DustParticleOptions(new Vector3f(1.0f, 0.72f, 0.22f), 0.95f);

    private enum WeaponArchetype {
        SHOTGUN, SMG, RIFLE, SNIPER, PISTOL, MELEE
    }

    private enum TacticalState {
        FOLLOW, HOLD, ASSAULT, ENGAGE, SEEK_COVER, RELOAD_COVER, RETREAT, BREACH_BACKOFF
    }

    private static final class WeaponProfile {
        final ItemStack stack;
        final WeaponArchetype archetype;
        final float damage;
        final int magSize;
        final int fireIntervalTicks;
        final int burstMin;
        final int burstMax;
        final int reloadTicks;
        final double minRange;
        final double idealRange;
        final double maxRange;
        final float spreadDegrees;
        final int pellets;
        final float ammoPen;
        final ResourceLocation ammoId;

        WeaponProfile(
                ItemStack stack, WeaponArchetype archetype, float damage, int magSize,
                int fireIntervalTicks, int burstMin, int burstMax, int reloadTicks,
                double minRange, double idealRange, double maxRange,
                float spreadDegrees, int pellets, float ammoPen, ResourceLocation ammoId
        ) {
            this.stack = stack;
            this.archetype = archetype;
            this.damage = damage;
            this.magSize = magSize;
            this.fireIntervalTicks = fireIntervalTicks;
            this.burstMin = burstMin;
            this.burstMax = burstMax;
            this.reloadTicks = reloadTicks;
            this.minRange = minRange;
            this.idealRange = idealRange;
            this.maxRange = maxRange;
            this.spreadDegrees = spreadDegrees;
            this.pellets = pellets;
            this.ammoPen = ammoPen;
            this.ammoId = ammoId;
        }
    }

    @Nullable private UUID leaderUuid = null;
    private String scoreboardTeamName = "";
    private String botCallsign = "Bot";
    private Vec3 orderTargetPos = Vec3.ZERO;
    private boolean carriesDefuser = false;
    private int botPlantTicks = 0;
    private int botDefuseTicks = 0;
    private int objectiveRefreshTicks = 0;

    @Nullable private WeaponProfile primaryWeapon = null;
    @Nullable private WeaponProfile sidearmWeapon = null;
    private boolean usingSidearm = false;
    private int ammoInMag = 30;
    private int reloadTicksLeft = 0;
    private int fireCooldownTicks = 0;
    private int burstRemaining = 0;
    private int burstPauseTicks = 0;

    private final List<ItemStack> sledgeHammers = new ArrayList<>();
    private int hammerDisplayTicks = 0;
    private int impactCount = 0;
    private int breachChargeCount = 0;
    private int thermiteCount = 0;
    private int empCount = 0;
    private int gasCount = 0;
    private int razorWireCount = 0;
    private int muteCount = 0;
    private int banditCount = 0;
    private int shieldCount = 0;
    private int barricadeCount = 0;
    private boolean hasSilentStep = false;
    private boolean hasIntelSensor = false;

    private TacticalState aiState = TacticalState.FOLLOW;
    @Nullable private LivingEntity currentTarget = null;
    @Nullable private Vec3 lastKnownEnemyPos = null;
    private int lastSeenEnemyTicks = 999;
    @Nullable private Vec3 activeCoverPos = null;
    private int coverHoldTicks = 0;

    private int strafeDir = 1;
    private int strafeChangeTimer = 0;
    private int headScanPhase = 0;
    private int gadgetCooldownTicks = 20;
    private int defenseSetupCooldown = 30;
    private int breachBackoffTicks = 0;
    @Nullable private Vec3 backoffOrigin = null;
    private int stuckTicks = 0;
    private Vec3 lastPosSample = Vec3.ZERO;

    public SquadMinionEntity(EntityType<? extends SquadMinionEntity> type, Level level) {
        super(type, level);
        this.setPersistenceRequired();
        this.xpReward = 0;
        for (EquipmentSlot slot : EquipmentSlot.values()) {
            this.setDropChance(slot, 0.0F);
        }
        if (this.getNavigation() instanceof GroundPathNavigation nav) {
            nav.setCanOpenDoors(true);
            nav.setCanPassDoors(true);
            nav.setCanFloat(true);
        }
    }

    public static AttributeSupplier.Builder createAttributes() {
        return PathfinderMob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 20.0)
                .add(Attributes.MOVEMENT_SPEED, 0.28)
                .add(Attributes.FOLLOW_RANGE, 42.0)
                .add(Attributes.STEP_HEIGHT, 1.05)
                .add(Attributes.KNOCKBACK_RESISTANCE, 0.15);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(DATA_LEADER_UUID, Optional.empty());
        builder.define(DATA_MATCH_SIDE, "");
        builder.define(DATA_KIT_NAME, "");
        builder.define(DATA_ORDER, "FOLLOW");
        builder.define(DATA_AIMING, false);
        builder.define(DATA_RELOADING, false);
        builder.define(DATA_SLOT_INDEX, 0);
        builder.define(DATA_SKIN_SEED, Optional.empty());
        builder.define(DATA_MATCH_BOT, false);
    }

    public void configureForLeader(ServerPlayer leader, int slotIdx, String matchSide, String sbTeam) {
        this.leaderUuid = leader.getUUID();
        this.scoreboardTeamName = sbTeam != null ? sbTeam : "";
        this.orderTargetPos = leader.position();
        this.entityData.set(DATA_LEADER_UUID, Optional.of(leader.getUUID()));
        this.entityData.set(DATA_MATCH_SIDE, matchSide != null ? matchSide : "");
        this.entityData.set(DATA_SLOT_INDEX, slotIdx);
        this.entityData.set(DATA_ORDER, "FOLLOW");
        this.headScanPhase = slotIdx * 23;
        this.strafeDir = (slotIdx % 2 == 0) ? 1 : -1;

        double cfgHp = BreachConfig.SQUAD_BOT_HP.get();
        var maxHpAttr = this.getAttribute(Attributes.MAX_HEALTH);
        if (maxHpAttr != null) {
            maxHpAttr.setBaseValue(cfgHp);
            this.setHealth((float) cfgHp);
        }
    }

    @Nullable public UUID getLeaderUuid() { return leaderUuid; }
    @Nullable public UUID getSyncedLeaderUuid() { return this.entityData.get(DATA_LEADER_UUID).orElse(null); }
    public String getMatchSide() { return this.entityData.get(DATA_MATCH_SIDE); }
    public String getKitName() { return this.entityData.get(DATA_KIT_NAME); }
    public String getOrderMode() { return this.entityData.get(DATA_ORDER); }
    public boolean isAiming() { return this.entityData.get(DATA_AIMING); }
    public boolean isReloading() { return this.entityData.get(DATA_RELOADING); }
    public int getSlotIndex() { return this.entityData.get(DATA_SLOT_INDEX); }
    @Nullable public UUID getSyncedSkinSeed() { return this.entityData.get(DATA_SKIN_SEED).orElse(null); }
    public boolean isMatchBot() { return this.entityData.get(DATA_MATCH_BOT); }
    public String getBotCallsign() { return botCallsign; }
    public boolean carriesDefuser() { return carriesDefuser; }
    public void setCarriesDefuser(boolean value) { this.carriesDefuser = value; }

    /** Configures this entity as an autonomous Match Bot (works solo or alongside human teammates). */
    public void configureForMatch(
            String matchSide,
            String sbTeam,
            int slotIdx,
            String callsign,
            UUID skinSeed,
            Vec3 initialObjective
    ) {
        this.leaderUuid = null;
        this.scoreboardTeamName = sbTeam != null ? sbTeam : "";
        this.botCallsign = callsign != null && !callsign.isEmpty() ? callsign : ("Bot-" + (slotIdx + 1));
        this.orderTargetPos = initialObjective != null ? initialObjective : this.position();
        this.entityData.set(DATA_LEADER_UUID, Optional.empty());
        this.entityData.set(DATA_SKIN_SEED, Optional.of(skinSeed));
        this.entityData.set(DATA_MATCH_BOT, true);
        this.entityData.set(DATA_MATCH_SIDE, matchSide != null ? matchSide : "");
        this.entityData.set(DATA_SLOT_INDEX, slotIdx);
        this.entityData.set(DATA_ORDER, "ATK".equals(matchSide) ? "ASSAULT" : "HOLD");
        this.headScanPhase = slotIdx * 29;
        this.strafeDir = (slotIdx % 2 == 0) ? 1 : -1;

        double cfgHp = BreachConfig.SQUAD_BOT_HP.get();
        var maxHpAttr = this.getAttribute(Attributes.MAX_HEALTH);
        if (maxHpAttr != null) {
            maxHpAttr.setBaseValue(cfgHp);
            this.setHealth((float) cfgHp);
        }
    }

    public void setOrder(String order, Vec3 targetPos) {
        this.entityData.set(DATA_ORDER, order);
        this.orderTargetPos = targetPos;
        this.activeCoverPos = null;
        if ("FOLLOW".equals(order)) {
            this.aiState = TacticalState.FOLLOW;
        } else if ("HOLD".equals(order)) {
            this.aiState = TacticalState.HOLD;
        } else {
            this.aiState = TacticalState.ASSAULT;
        }
    }

    /** Scans a saved Breachable KitDefinition and equips its armor, weapons, and usable Breachable gadgets. */
    public void applyKitDefinition(ArenaData.KitDefinition kit, ServerLevel level) {
        this.entityData.set(DATA_KIT_NAME, kit.name);
        this.sledgeHammers.clear();
        HolderLookup.Provider reg = level.registryAccess();

        EquipmentSlot[] armorMap = {EquipmentSlot.FEET, EquipmentSlot.LEGS, EquipmentSlot.CHEST, EquipmentSlot.HEAD};
        for (CompoundTag tag : kit.armorSlots) {
            int slot = tag.getInt("BreachSlot");
            CompoundTag clean = tag.copy();
            clean.remove("BreachSlot");
            ItemStack st = ItemStack.parseOptional(reg, clean);
            if (!st.isEmpty() && slot >= 0 && slot < 4) {
                this.setItemSlot(armorMap[slot], st);
            }
        }

        List<ItemStack> allItems = new ArrayList<>();
        for (CompoundTag tag : kit.mainSlots) {
            CompoundTag clean = tag.copy();
            clean.remove("BreachSlot");
            ItemStack st = ItemStack.parseOptional(reg, clean);
            if (!st.isEmpty()) allItems.add(st);
        }
        if (kit.offhandItem != null) {
            ItemStack off = ItemStack.parseOptional(reg, kit.offhandItem.copy());
            if (!off.isEmpty()) {
                this.setItemSlot(EquipmentSlot.OFFHAND, off);
                allItems.add(off);
            }
        }

        WeaponProfile bestPrimary = null;
        WeaponProfile bestSidearm = null;

        for (ItemStack st : allItems) {
            Item item = st.getItem();

            if (item instanceof SledgeHammerItem) sledgeHammers.add(st.copy());
            else if (item instanceof ImpactGrenadeItem) impactCount += st.getCount();
            else if (item instanceof BreachChargeItem) breachChargeCount += st.getCount();
            else if (item instanceof ThermiteItem) thermiteCount += st.getCount();
            else if (item instanceof EmpGrenadeItem) empCount += st.getCount();
            else if (item instanceof GasCanisterItem) gasCount += st.getCount();
            else if (item instanceof RazorWireItem) razorWireCount += st.getCount();
            else if (item instanceof MuteItem) muteCount += st.getCount();
            else if (item instanceof BanditItem) banditCount += st.getCount();
            else if (item instanceof DeployableShieldItem) shieldCount += st.getCount();
            else if (item instanceof BarricadeItem) barricadeCount += st.getCount();
            else if (item instanceof SilentStepItem) hasSilentStep = true;
            else if (item instanceof PulseSensorItem || item instanceof FootprintVisorItem) hasIntelSensor = true;

            WeaponProfile prof = classifyWeapon(st);
            if (prof != null) {
                if (prof.archetype == WeaponArchetype.PISTOL) {
                    if (bestSidearm == null) bestSidearm = prof;
                } else {
                    if (bestPrimary == null || weaponPriority(prof.archetype) > weaponPriority(bestPrimary.archetype)) {
                        bestPrimary = prof;
                    }
                }
            }
        }

        if (bestPrimary == null && bestSidearm != null) {
            bestPrimary = bestSidearm;
            bestSidearm = null;
        }
        if (bestPrimary == null) {
            applyFallbackLoadout();
            return;
        }

        this.primaryWeapon = bestPrimary;
        this.sidearmWeapon = bestSidearm;
        this.usingSidearm = false;
        this.ammoInMag = bestPrimary.magSize;
        this.setItemSlot(EquipmentSlot.MAINHAND, bestPrimary.stack.copy());
    }

    public void applyFallbackLoadout() {
        ItemStack fallback = new ItemStack(Items.CROSSBOW);
        this.primaryWeapon = new WeaponProfile(
                fallback, WeaponArchetype.RIFLE, 4.5f, 24, 5, 3, 5, 42,
                6.0, 14.0, 30.0, 2.8f, 1, 2.0f,
                ResourceLocation.fromNamespaceAndPath("tacz", "556x45")
        );
        this.ammoInMag = this.primaryWeapon.magSize;
        this.setItemSlot(EquipmentSlot.MAINHAND, fallback);
    }

    private static int weaponPriority(WeaponArchetype type) {
        return switch (type) {
            case RIFLE -> 6;
            case SMG -> 5;
            case SHOTGUN -> 4;
            case SNIPER -> 3;
            case PISTOL -> 2;
            case MELEE -> 1;
        };
    }

    @Nullable
    private static WeaponProfile classifyWeapon(ItemStack stack) {
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        String ns = id.getNamespace();
        String path = id.getPath().toLowerCase(Locale.ROOT);
        String hint = path;

        boolean isModdedGun = false;
        if ("tacz".equals(ns) && path.contains("gun")) {
            isModdedGun = true;
            String taczGunId = tryReadTaczGunId(stack);
            if (taczGunId != null) hint = taczGunId.toLowerCase(Locale.ROOT);
        } else if (SuperbWarfareCompat.isSuperbWarfareGunStack(stack)) {
            isModdedGun = true;
        } else if (stack.getItem() instanceof CrossbowItem || stack.getItem() instanceof BowItem) {
            return new WeaponProfile(
                    stack.copy(), WeaponArchetype.RIFLE, 4.5f, 16, 8, 2, 4, 38,
                    6.0, 15.0, 30.0, 2.5f, 1, 1.5f,
                    ResourceLocation.fromNamespaceAndPath("tacz", "9mm")
            );
        } else if (stack.getItem() instanceof SwordItem || stack.getItem() instanceof AxeItem) {
            return new WeaponProfile(
                    stack.copy(), WeaponArchetype.MELEE, 5.5f, 999, 14, 1, 1, 0,
                    0.0, 2.0, 3.0, 0.0f, 1, 1.0f,
                    ResourceLocation.fromNamespaceAndPath("breachable", "melee")
            );
        }

        if (!isModdedGun) return null;

        if (hint.contains("870") || hint.contains("m1014") || hint.contains("aa12") || hint.contains("aa_12")
                || hint.contains("spas") || hint.contains("shotgun") || hint.contains("db_") || hint.contains("shorty")
                || hint.contains("benelli") || hint.contains("saiga") || hint.contains("ksg")) {
            return new WeaponProfile(
                    stack.copy(), WeaponArchetype.SHOTGUN, 2.2f, 8, 16, 1, 2, 52,
                    2.0, 6.5, 14.0, 7.5f, 6, 1.5f,
                    ResourceLocation.fromNamespaceAndPath("tacz", "12g")
            );
        }
        if (hint.contains("awm") || hint.contains("m95") || hint.contains("m107") || hint.contains("barrett")
                || hint.contains("svd") || hint.contains("ntw") || hint.contains("98b") || hint.contains("k_98")
                || hint.contains("mosin") || hint.contains("m700") || hint.contains("sniper") || hint.contains("m200")
                || hint.contains("sentinel") || hint.contains("kar98") || hint.contains("sks") || hint.contains("mk14")) {
            return new WeaponProfile(
                    stack.copy(), WeaponArchetype.SNIPER, 9.5f, 8, 22, 1, 1, 56,
                    12.0, 24.0, 42.0, 0.85f, 1, 3.5f,
                    ResourceLocation.fromNamespaceAndPath("tacz", "338")
            );
        }
        if (hint.contains("glock") || hint.contains("1911") || hint.contains("deagle") || hint.contains("p320")
                || hint.contains("cz75") || hint.contains("m9") || hint.contains("usp") || hint.contains("pistol")
                || hint.contains("revolver") || hint.contains("mp_443") || hint.contains("trachelium") || hint.contains("b93r")) {
            return new WeaponProfile(
                    stack.copy(), WeaponArchetype.PISTOL, 3.6f, 15, 7, 2, 4, 34,
                    3.0, 10.0, 22.0, 2.6f, 1, 1.0f,
                    ResourceLocation.fromNamespaceAndPath("tacz", "9mm")
            );
        }
        if (hint.contains("mp5") || hint.contains("mp7") || hint.contains("vector") || hint.contains("p90")
                || hint.contains("ump") || hint.contains("uzi") || hint.contains("mac10") || hint.contains("smg")
                || hint.contains("kriss") || hint.contains("mp9") || hint.contains("bizon") || hint.contains("mp40")) {
            return new WeaponProfile(
                    stack.copy(), WeaponArchetype.SMG, 3.2f, 30, 3, 4, 7, 40,
                    4.0, 11.0, 24.0, 3.4f, 1, 1.2f,
                    ResourceLocation.fromNamespaceAndPath("tacz", "9mm")
            );
        }
        return new WeaponProfile(
                stack.copy(), WeaponArchetype.RIFLE, 4.4f, 30, 4, 3, 6, 46,
                7.0, 15.5, 34.0, 2.3f, 1, 2.2f,
                ResourceLocation.fromNamespaceAndPath("tacz", "556x45")
        );
    }

    @Nullable
    private static String tryReadTaczGunId(ItemStack stack) {
        try {
            Method m = stack.getItem().getClass().getMethod("getGunId", ItemStack.class);
            Object res = m.invoke(stack.getItem(), stack);
            if (res != null) return res.toString();
        } catch (Exception ignored) {}
        return null;
    }

    private WeaponProfile activeWeapon() {
        if (usingSidearm && sidearmWeapon != null) return sidearmWeapon;
        if (primaryWeapon != null) return primaryWeapon;
        applyFallbackLoadout();
        return primaryWeapon;
    }

    private void switchWeapon(boolean toSidearm) {
        if (toSidearm && sidearmWeapon == null) return;
        if (this.usingSidearm == toSidearm) return;
        this.usingSidearm = toSidearm;
        WeaponProfile w = activeWeapon();
        this.ammoInMag = Math.max(1, Math.min(this.ammoInMag, w.magSize));
        this.hammerDisplayTicks = 0;
        this.setItemSlot(EquipmentSlot.MAINHAND, w.stack.copy());
        this.level().playSound(null, this.blockPosition(), SoundEvents.ARMOR_EQUIP_GENERIC.value(), SoundSource.NEUTRAL, 0.45f, 1.35f);
    }

    @Nullable
    private ItemStack getActiveSledgeHammer() {
        sledgeHammers.removeIf(ItemStack::isEmpty);
        return sledgeHammers.isEmpty() ? null : sledgeHammers.get(0);
    }

    private boolean trySwingSledgeAt(ServerLevel level, BlockPos targetPos, Direction face) {
        ItemStack hammer = getActiveSledgeHammer();
        if (hammer == null || !SledgeManager.canTargetWithSledge(level, targetPos, face)) {
            return false;
        }
        this.setItemSlot(EquipmentSlot.MAINHAND, hammer);
        this.entityData.set(DATA_AIMING, false);
        boolean smashed = SledgeManager.tryUseHammerAsEntity(level, this, hammer, targetPos, face);
        if (smashed) {
            this.hammerDisplayTicks = 12;
            this.gadgetCooldownTicks = Math.max(8, BreachConfig.SLEDGE_COOLDOWN_TICKS.get());
            this.stuckTicks = 0;
            return true;
        }
        this.setItemSlot(EquipmentSlot.MAINHAND, activeWeapon().stack.copy());
        return false;
    }

    private boolean isOwnGadgetTeam(@Nullable String gadgetTeamName) {
        if (gadgetTeamName == null || gadgetTeamName.isEmpty()) return false;
        Team myTeam = this.getTeam();
        if (myTeam != null && gadgetTeamName.equals(myTeam.getName())) return true;
        return !scoreboardTeamName.isEmpty() && gadgetTeamName.equals(scoreboardTeamName);
    }

    @Override
    protected void customServerAiStep() {
        if (this.isPassenger()) {
            this.stopRiding();
        }
        super.customServerAiStep();
        if (!(this.level() instanceof ServerLevel level)) return;

        if (fireCooldownTicks > 0) fireCooldownTicks--;
        if (burstPauseTicks > 0) burstPauseTicks--;
        if (gadgetCooldownTicks > 0) gadgetCooldownTicks--;
        if (defenseSetupCooldown > 0) defenseSetupCooldown--;
        if (strafeChangeTimer > 0) strafeChangeTimer--;
        if (breachBackoffTicks > 0) breachBackoffTicks--;
        if (hammerDisplayTicks > 0) {
            hammerDisplayTicks--;
            if (hammerDisplayTicks == 0) {
                this.setItemSlot(EquipmentSlot.MAINHAND, activeWeapon().stack.copy());
            }
        }

        if (reloadTicksLeft > 0) {
            reloadTicksLeft--;
            this.entityData.set(DATA_RELOADING, true);
            this.entityData.set(DATA_AIMING, false);
            applyCrouchPose(true);
            if (reloadTicksLeft == 0) {
                this.ammoInMag = activeWeapon().magSize;
                this.entityData.set(DATA_RELOADING, false);
                level.playSound(null, this.blockPosition(), SoundEvents.IRON_TRAPDOOR_CLOSE, SoundSource.NEUTRAL, 0.55f, 1.55f);
            }
        } else {
            this.entityData.set(DATA_RELOADING, false);
        }

        tryOpenDoorAhead(level);

        if (this.tickCount % 4 == 0) {
            acquireTarget(level);
            checkStuckAndBreach(level);
        }

        if (MatchManager.getPhase() == MatchManager.Phase.PREP && "ATK".equals(getMatchSide())) {
            this.getNavigation().stop();
            this.setSprinting(false);
            this.entityData.set(DATA_AIMING, false);
            doOrganicHeadScan();
            return;
        }

        if (breachBackoffTicks > 0 && backoffOrigin != null) {
            aiState = TacticalState.BREACH_BACKOFF;
            Vec3 away = this.position().subtract(backoffOrigin);
            Vec3 horiz = new Vec3(away.x, 0, away.z);
            if (horiz.lengthSqr() > 0.01) {
                Vec3 dest = backoffOrigin.add(horiz.normalize().scale(5.2));
                moveLikePlayer(dest, true, false);
            }
            return;
        }

        if (currentTarget != null && (!currentTarget.isAlive() || currentTarget.isSpectator() || isFriendly(currentTarget))) {
            currentTarget = null;
        }

        boolean hasEnemyLos = false;
        if (currentTarget != null) {
            hasEnemyLos = hasLineOfSightTo(level, currentTarget);
            if (hasEnemyLos) {
                lastKnownEnemyPos = currentTarget.position();
                lastSeenEnemyTicks = 0;
            } else {
                lastSeenEnemyTicks++;
                if (lastSeenEnemyTicks > 120) {
                    currentTarget = null;
                }
            }
        } else {
            lastSeenEnemyTicks++;
        }

        if (currentTarget != null && primaryWeapon != null && sidearmWeapon != null) {
            double dist = this.distanceTo(currentTarget);
            if (primaryWeapon.archetype == WeaponArchetype.SNIPER && dist < 8.5) {
                switchWeapon(true);
            } else if (usingSidearm && dist > 12.0 && !hasSilentStep) {
                switchWeapon(false);
            }
        }

        if (ammoInMag <= 0 && reloadTicksLeft == 0 && activeWeapon().archetype != WeaponArchetype.MELEE) {
            startReload(level);
        }

        if (defenseSetupCooldown == 0 && !hasEnemyLos
                && (MatchManager.getPhase() == MatchManager.Phase.PREP || "HOLD".equals(getOrderMode()))) {
            if (tryDeployDefenseGadget(level)) {
                defenseSetupCooldown = 80;
            } else {
                defenseSetupCooldown = 40;
            }
        }

        boolean lowHp = this.getHealth() <= this.getMaxHealth() * 0.35f;

        if (reloadTicksLeft > 0 || (lowHp && hasEnemyLos)) {
            aiState = reloadTicksLeft > 0 ? TacticalState.RELOAD_COVER : TacticalState.RETREAT;
            handleCoverOrRetreat(level, currentTarget);
            return;
        }

        if (currentTarget != null && hasEnemyLos) {
            aiState = TacticalState.ENGAGE;
            handleCombatEngagement(level, currentTarget);
            return;
        }

        if (currentTarget != null && lastKnownEnemyPos != null && lastSeenEnemyTicks < 90) {
            if (gadgetCooldownTicks == 0 && tryUseCombatGadget(level, currentTarget)) {
                gadgetCooldownTicks = 70;
            }
            if ("ASSAULT".equals(getOrderMode()) || activeWeapon().archetype == WeaponArchetype.SHOTGUN) {
                moveLikePlayer(lastKnownEnemyPos, !hasSilentStep, hasSilentStep);
                lookSmoothlyAt(lastKnownEnemyPos.add(0, 1.3, 0));
                this.entityData.set(DATA_AIMING, true);
                return;
            }
        }

        this.entityData.set(DATA_AIMING, false);
        if (isMatchBot()) {
            executeMatchBotObjective(level);
            return;
        }
        executeLeaderOrder(level);
    }

    /** Autonomous Bomb/Elimination AI for Match Bots: DEF defends sites & disarms; ATK pushes sites & plants. */
    private void executeMatchBotObjective(ServerLevel level) {
        String side = getMatchSide();
        MatchManager.Phase phase = MatchManager.getPhase();

        if (objectiveRefreshTicks > 0) objectiveRefreshTicks--;

        // 1. PLANTED PHASE: DEF rushes defuser to disarm; ATK guards the planted defuser
        BlockPos plantedPos = MatchManager.getPlantedDefuserPos();
        if (phase == MatchManager.Phase.PLANTED && plantedPos != null) {
            Vec3 defuserVec = Vec3.atCenterOf(plantedPos);
            double dist = this.position().distanceTo(defuserVec);

            if ("DEF".equals(side)) {
                if (dist <= 2.75 && this.currentTarget == null) {
                    this.getNavigation().stop();
                    this.setSprinting(false);
                    applyCrouchPose(true);
                    lookSmoothlyAt(defuserVec);
                    botDefuseTicks++;
                    if (MatchManager.advanceBotDefuse(level, this, botDefuseTicks)) {
                        botDefuseTicks = 0;
                    }
                    return;
                }
                botDefuseTicks = 0;
                moveLikePlayer(defuserVec, dist > 4.5, false);
                return;
            } else {
                // ATK bot holds a defensive perimeter ~3.5-5 blocks around the planted defuser
                botPlantTicks = 0;
                if (dist > 6.0) {
                    moveLikePlayer(defuserVec, dist > 10.0 && !hasSilentStep, hasSilentStep);
                } else {
                    this.getNavigation().stop();
                    this.setSprinting(false);
                    applyCrouchPose(true);
                    doOrganicHeadScan();
                }
                return;
            }
        }
        botDefuseTicks = 0;

        // 2. ACTION PHASE (ATK): push chosen bomb site / enemy, and plant defuser if carrying it inside a site
        if ("ATK".equals(side) && phase == MatchManager.Phase.ACTION) {
            if (objectiveRefreshTicks == 0 || orderTargetPos.lengthSqr() < 1.0) {
                Vec3 obj = MatchManager.pickBotObjectiveFor(level, "ATK", getSlotIndex());
                if (obj != null) orderTargetPos = obj;
                objectiveRefreshTicks = 100;
            }

            if (carriesDefuser && this.currentTarget == null && MatchManager.isInsideAnyPlantSite(level, this.position())) {
                this.getNavigation().stop();
                this.setSprinting(false);
                applyCrouchPose(true);
                botPlantTicks++;
                if (botPlantTicks % 8 == 0) {
                    level.playSound(null, this.blockPosition(), SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.BLOCKS, 0.7f, 1.3f);
                }
                int needed = Math.max(20, BreachConfig.MATCH_PLANT_TICKS.get());
                if (botPlantTicks >= needed) {
                    if (MatchManager.completeBotPlant(level, this)) {
                        this.carriesDefuser = false;
                    }
                    botPlantTicks = 0;
                }
                return;
            }
            botPlantTicks = 0;

            double distToObj = this.position().distanceTo(orderTargetPos);
            if (distToObj > 2.8) {
                moveLikePlayer(orderTargetPos, distToObj > 6.5 && !hasSilentStep, hasSilentStep);
            } else {
                // Reached site without defuser -> hunt nearest enemy or patrol next site
                Vec3 hunt = MatchManager.findNearestEnemyPosition(level, this, "ATK");
                if (hunt != null) {
                    orderTargetPos = hunt;
                    objectiveRefreshTicks = 40;
                    moveLikePlayer(hunt, !hasSilentStep, hasSilentStep);
                } else {
                    this.getNavigation().stop();
                    this.setSprinting(false);
                    applyCrouchPose(false);
                    doOrganicHeadScan();
                }
            }
            return;
        }

        // 3. PREP / ACTION PHASE (DEF): anchor around bomb sites with subtle patrol shifts
        if ("DEF".equals(side)) {
            if (objectiveRefreshTicks == 0 || orderTargetPos.lengthSqr() < 1.0) {
                Vec3 obj = MatchManager.pickBotObjectiveFor(level, "DEF", getSlotIndex());
                if (obj != null) orderTargetPos = obj;
                objectiveRefreshTicks = 140;
            }
            double distToAnchor = this.position().distanceTo(orderTargetPos);
            if (distToAnchor > 3.2) {
                moveLikePlayer(orderTargetPos, distToAnchor > 8.0 && !hasSilentStep, hasSilentStep);
            } else {
                this.getNavigation().stop();
                this.setSprinting(false);
                applyCrouchPose(phase != MatchManager.Phase.PREP);
                doOrganicHeadScan();
            }
            return;
        }

        executeLeaderOrder(level);
    }

    private void executeLeaderOrder(ServerLevel level) {
        String order = getOrderMode();
        ServerPlayer leader = leaderUuid != null ? level.getServer().getPlayerList().getPlayer(leaderUuid) : null;

        if ("FOLLOW".equals(order) && leader != null && leader.isAlive() && leader.level() == level) {
            double yawRad = leader.getYRot() * Mth.DEG_TO_RAD;
            double side = (getSlotIndex() % 2 == 0 ? -1.8 : 1.8);
            double back = -1.8 - (getSlotIndex() / 2) * 1.3;
            Vec3 formPos = new Vec3(
                    leader.getX() - Math.cos(yawRad) * side - Math.sin(yawRad) * back,
                    leader.getY(),
                    leader.getZ() - Math.sin(yawRad) * side + Math.cos(yawRad) * back
            );
            double dist = this.position().distanceTo(formPos);
            if (dist > 26.0 && this.stuckTicks > 30) {
                Vec3 safe = leader.position();
                this.teleportTo(safe.x, safe.y, safe.z);
                this.stuckTicks = 0;
            } else if (dist > 2.4) {
                boolean sprint = dist > 5.5 && !hasSilentStep;
                moveLikePlayer(formPos, sprint, hasSilentStep && dist < 8.0);
            } else {
                this.getNavigation().stop();
                this.setSprinting(false);
                applyCrouchPose(leader.isShiftKeyDown());
                doOrganicHeadScan();
            }
            return;
        }

        double distToPoint = this.position().distanceTo(orderTargetPos);
        if (distToPoint > 2.6) {
            boolean sprint = "ASSAULT".equals(order) && distToPoint > 5.0 && !hasSilentStep;
            moveLikePlayer(orderTargetPos, sprint, hasSilentStep);
        } else {
            this.getNavigation().stop();
            this.setSprinting(false);
            applyCrouchPose("HOLD".equals(order));
            doOrganicHeadScan();
        }
    }

    private void handleCombatEngagement(ServerLevel level, LivingEntity target) {
        WeaponProfile w = activeWeapon();
        double dist = this.distanceTo(target);
        Vec3 targetEye = target.position().add(0, target.getBbHeight() * 0.72, 0);
        lookSmoothlyAt(targetEye);
        this.entityData.set(DATA_AIMING, w.archetype != WeaponArchetype.MELEE);

        if (gadgetCooldownTicks == 0 && tryUseCombatGadget(level, target)) {
            gadgetCooldownTicks = 90;
        }

        if (w.archetype == WeaponArchetype.MELEE) {
            moveLikePlayer(target.position(), true, false);
            if (dist <= 2.7 && fireCooldownTicks == 0) {
                this.swing(InteractionHand.MAIN_HAND);
                target.hurt(createDamageSource(level), w.damage);
                fireCooldownTicks = w.fireIntervalTicks;
            }
            return;
        }

        if (strafeChangeTimer <= 0) {
            strafeDir = this.random.nextBoolean() ? 1 : -1;
            strafeChangeTimer = 14 + this.random.nextInt(18);
        }

        Vec3 toEnemy = target.position().subtract(this.position());
        Vec3 horiz = new Vec3(toEnemy.x, 0, toEnemy.z);
        double hLen = horiz.length();
        Vec3 fwd = hLen > 0.01 ? horiz.scale(1.0 / hLen) : Vec3.ZERO;
        Vec3 right = new Vec3(-fwd.z, 0, fwd.x);

        float forwardInput = 0.0f;
        if (dist > w.idealRange + 3.0) {
            forwardInput = 0.65f;
        } else if (dist < w.minRange) {
            forwardInput = -0.65f;
        }

        boolean crouchingShot = burstRemaining > 0 && (this.tickCount % 30 < 16);
        applyCrouchPose(crouchingShot);
        this.setSprinting(false);

        float strafeSpeed = crouchingShot ? 0.16f : 0.42f;
        Vec3 desiredStep = this.position()
                .add(fwd.scale(forwardInput * 1.8))
                .add(right.scale(strafeDir * strafeSpeed * 2.2));

        BlockPos stepPos = BlockPos.containing(desiredStep.x, this.getY() - 0.5, desiredStep.z);
        if (!level.getBlockState(stepPos).isAir() || !level.getBlockState(stepPos.below()).isAir()) {
            this.getMoveControl().setWantedPosition(desiredStep.x, this.getY(), desiredStep.z, crouchingShot ? 0.65 : 0.95);
        } else {
            strafeDir = -strafeDir;
        }

        if (dist <= w.maxRange && fireCooldownTicks == 0) {
            if (burstRemaining <= 0) {
                if (burstPauseTicks > 0) return;
                burstRemaining = w.burstMin + this.random.nextInt(Math.max(1, w.burstMax - w.burstMin + 1));
            }
            fireBallisticShot(level, target, w, crouchingShot);
            burstRemaining--;
            ammoInMag--;
            fireCooldownTicks = w.fireIntervalTicks;
            if (burstRemaining <= 0) {
                burstPauseTicks = 7 + this.random.nextInt(10);
            }
        }
    }

    private void handleCoverOrRetreat(ServerLevel level, @Nullable LivingEntity threat) {
        Vec3 threatPos = threat != null ? threat.position() : lastKnownEnemyPos;
        if (activeCoverPos == null || coverHoldTicks <= 0) {
            activeCoverPos = findNearestCoverPos(level, threatPos);
            coverHoldTicks = 50;
        }
        coverHoldTicks--;

        if (activeCoverPos != null) {
            double dist = this.position().distanceTo(activeCoverPos);
            if (dist > 1.25) {
                moveLikePlayer(activeCoverPos, true, false);
            } else {
                this.getNavigation().stop();
                this.setSprinting(false);
                applyCrouchPose(true);
                if (threatPos != null) lookSmoothlyAt(threatPos.add(0, 1.3, 0));
            }
        } else if (threatPos != null) {
            ServerPlayer leader = leaderUuid != null ? level.getServer().getPlayerList().getPlayer(leaderUuid) : null;
            Vec3 retreatGoal = (leader != null && leader.isAlive())
                    ? leader.position()
                    : this.position().add(this.position().subtract(threatPos).normalize().scale(7.0));
            moveLikePlayer(retreatGoal, true, false);
        }
    }

    @Nullable
    private Vec3 findNearestCoverPos(ServerLevel level, @Nullable Vec3 threatPos) {
        if (threatPos == null) return null;
        Vec3 threatEye = threatPos.add(0, 1.5, 0);
        Vec3 best = null;
        double bestScore = Double.MAX_VALUE;
        BlockPos origin = this.blockPosition();

        for (int angleIdx = 0; angleIdx < 12; angleIdx++) {
            double ang = (angleIdx * Math.PI * 2.0) / 12.0;
            for (int r : new int[]{3, 5, 7}) {
                int cx = origin.getX() + Mth.floor(Math.cos(ang) * r);
                int cz = origin.getZ() + Mth.floor(Math.sin(ang) * r);
                BlockPos feet = new BlockPos(cx, origin.getY(), cz);
                if (!level.getBlockState(feet).getCollisionShape(level, feet).isEmpty()) continue;
                if (!level.getBlockState(feet.above()).getCollisionShape(level, feet.above()).isEmpty()) continue;
                if (level.getBlockState(feet.below()).getCollisionShape(level, feet.below()).isEmpty()) continue;

                Vec3 candEye = new Vec3(cx + 0.5, feet.getY() + 1.25, cz + 0.5);
                BlockHitResult clip = level.clip(new ClipContext(
                        candEye, threatEye, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, this
                ));
                if (clip.getType() == HitResult.Type.BLOCK) {
                    double score = this.position().distanceTo(candEye) - candEye.distanceTo(threatPos) * 0.25;
                    if (score < bestScore) {
                        bestScore = score;
                        best = new Vec3(cx + 0.5, feet.getY(), cz + 0.5);
                    }
                }
            }
        }
        return best;
    }

    private void fireBallisticShot(ServerLevel level, LivingEntity target, WeaponProfile w, boolean crouched) {
        Vec3 eye = this.getEyePosition();
        Vec3 aimPoint = target.position().add(0, target.getBbHeight() * (this.random.nextFloat() < 0.22f ? 0.88 : 0.62), 0);
        Vec3 baseDir = aimPoint.subtract(eye).normalize();

        double accuracyMult = BreachConfig.SQUAD_ACCURACY_MULTIPLIER.get();
        float spread = (float) (w.spreadDegrees * (crouched ? 0.68 : 1.0) / Math.max(0.25, accuracyMult));

        SoundEvent gunSfx = switch (w.archetype) {
            case SHOTGUN -> SoundEvents.GENERIC_EXPLODE.value();
            case SNIPER -> SoundEvents.FIREWORK_ROCKET_LARGE_BLAST;
            case PISTOL -> SoundEvents.FIREWORK_ROCKET_BLAST;
            default -> SoundEvents.FIREWORK_ROCKET_BLAST_FAR;
        };
        float vol = w.archetype == WeaponArchetype.SHOTGUN ? 0.45f : 0.9f;
        float pitch = switch (w.archetype) {
            case SHOTGUN -> 1.85f;
            case SNIPER -> 0.72f;
            case PISTOL -> 1.65f;
            case SMG -> 1.55f;
            default -> 1.25f;
        };
        level.playSound(null, this.blockPosition(), gunSfx, SoundSource.HOSTILE, vol, pitch);

        Vec3 muzzle = eye.add(baseDir.scale(0.65));
        level.sendParticles(MUZZLE_PARTICLE, muzzle.x, muzzle.y, muzzle.z, 2, 0.04, 0.04, 0.04, 0.01);

        double dmgScale = BreachConfig.SQUAD_DAMAGE_MULTIPLIER.get();
        for (int p = 0; p < w.pellets; p++) {
            double yawJitter = (this.random.nextGaussian() * spread) * Mth.DEG_TO_RAD;
            double pitchJitter = (this.random.nextGaussian() * spread) * Mth.DEG_TO_RAD;
            Vec3 dir = baseDir.yRot((float) yawJitter).add(0, Math.sin(pitchJitter), 0).normalize();
            Vec3 end = eye.add(dir.scale(w.maxRange + 4.0));

            BlockHitResult blockHit = level.clip(new ClipContext(eye, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, this));
            double maxDist = blockHit.getType() == HitResult.Type.BLOCK ? blockHit.getLocation().distanceTo(eye) : w.maxRange + 4.0;

            LivingEntity hitEntity = null;
            Vec3 hitPos = blockHit.getType() == HitResult.Type.BLOCK ? blockHit.getLocation() : end;
            double bestEntityDist = maxDist;

            AABB rayBox = new AABB(eye, eye.add(dir.scale(maxDist))).inflate(0.5);
            for (LivingEntity cand : level.getEntitiesOfClass(LivingEntity.class, rayBox)) {
                if (cand == this || !cand.isAlive() || cand.isSpectator() || isFriendly(cand)) continue;
                Optional<Vec3> clip = cand.getBoundingBox().inflate(0.18).clip(eye, eye.add(dir.scale(maxDist)));
                if (clip.isPresent()) {
                    double d = clip.get().distanceTo(eye);
                    if (d < bestEntityDist) {
                        bestEntityDist = d;
                        hitEntity = cand;
                        hitPos = clip.get();
                    }
                }
            }

            spawnTracer(level, muzzle, hitPos);

            if (hitEntity != null) {
                boolean headshot = Math.abs(hitPos.y - hitEntity.getEyeY()) <= 0.28;
                float finalDmg = (float) (w.damage * dmgScale * (headshot ? 1.45 : 1.0));
                hitEntity.hurt(createDamageSource(level), finalDmg);
                if (headshot) {
                    level.sendParticles(ParticleTypes.CRIT, hitPos.x, hitPos.y, hitPos.z, 4, 0.08, 0.08, 0.08, 0.08);
                }
            } else if (blockHit.getType() == HitResult.Type.BLOCK) {
                BlockState st = level.getBlockState(blockHit.getBlockPos());
                if (!st.isAir()) {
                    BreachHandler.processBotBulletHit(
                            level,
                            getLeaderOrSelf(level),
                            blockHit,
                            st,
                            dir,
                            (float) (w.damage * 1.35),
                            w.ammoId,
                            w.ammoPen
                    );
                }
            }
        }
    }

    private void spawnTracer(ServerLevel level, Vec3 start, Vec3 end) {
        double dist = start.distanceTo(end);
        int steps = Mth.clamp((int) (dist / 2.6), 2, 10);
        for (int i = 1; i < steps; i++) {
            double t = i / (double) steps;
            level.sendParticles(TRACER_PARTICLE,
                    Mth.lerp(t, start.x, end.x),
                    Mth.lerp(t, start.y, end.y),
                    Mth.lerp(t, start.z, end.z),
                    1, 0, 0, 0, 0);
        }
    }

    private void startReload(ServerLevel level) {
        WeaponProfile w = activeWeapon();
        this.reloadTicksLeft = Math.max(15, w.reloadTicks);
        this.burstRemaining = 0;
        this.entityData.set(DATA_RELOADING, true);
        level.playSound(null, this.blockPosition(), SoundEvents.IRON_TRAPDOOR_OPEN, SoundSource.NEUTRAL, 0.45f, 1.6f);
    }

    private void checkStuckAndBreach(ServerLevel level) {
        double moved = this.position().distanceTo(lastPosSample);
        lastPosSample = this.position();

        boolean wantsMove = !this.getNavigation().isDone()
                || ("ASSAULT".equals(getOrderMode()) && this.position().distanceTo(orderTargetPos) > 3.5);
        if (wantsMove && moved < 0.18 && reloadTicksLeft == 0) {
            stuckTicks += 4;
        } else {
            stuckTicks = Math.max(0, stuckTicks - 4);
        }

        // Smash enemy blocking gadgets (Razor Wire / Entry Traps / Mute / Bandit) at feet or 1 block ahead if holding Sledge
        if (gadgetCooldownTicks == 0 && getActiveSledgeHammer() != null) {
            BlockPos feet = this.blockPosition();
            BlockPos front = feet.relative(this.getDirection());
            boolean isDefBot = "DEF".equals(getMatchSide());
            for (BlockPos checkPos : new BlockPos[]{feet, front}) {
                RazorWireData.WireEntry wire = RazorWireData.get(level).getAt(checkPos);
                boolean enemyWire = wire != null && !isOwnGadgetTeam(wire.teamName());
                EntryTrapData.TrapEntry trap = EntryTrapData.get(level).getAt(checkPos);
                boolean enemyTrap = trap != null && !isOwnGadgetTeam(trap.teamName());
                boolean enemyElec = !isDefBot && (MuteData.get(level).isJammer(checkPos) || BanditData.get(level).isBattery(checkPos));
                if (enemyWire || enemyTrap || enemyElec) {
                    if (trySwingSledgeAt(level, checkPos, Direction.UP)) {
                        return;
                    }
                }
            }
        }

        if (stuckTicks < 12) return;

        Vec3 eye = this.getEyePosition();
        Vec3 look = this.getLookAngle();
        BlockHitResult hit = level.clip(new ClipContext(
                eye, eye.add(look.scale(2.8)), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, this
        ));
        if (hit.getType() != HitResult.Type.BLOCK) return;

        BlockPos obsPos = hit.getBlockPos();
        BlockState obsState = level.getBlockState(obsPos);
        BarricadeData.BarricadeGroup bar = BarricadeData.get(level).getAt(obsPos);
        boolean isReinforced = ReinforcementManager.isValidReinforcedBlock(level, obsPos);
        BreachConfig.BlockSpec spec = BreachConfig.getBlockSpec(obsState);

        if (isReinforced && thermiteCount > 0 && gadgetCooldownTicks == 0) {
            ServerPlayer leader = getLeaderPlayer(level);
            boolean placedTherm = (leader != null)
                    ? ThermiteManager.tryPlaceThermite(level, leader, obsPos, hit.getDirection(), new ItemStack(Breachable.THERMITE_ITEM.get()))
                    : ThermiteManager.tryPlaceThermiteAsEntity(level, this, obsPos, hit.getDirection(), new ItemStack(Breachable.THERMITE_ITEM.get()));
            if (placedTherm) {
                thermiteCount--;
                triggerBreachBackoff(Vec3.atCenterOf(obsPos));
                stuckTicks = 0;
                gadgetCooldownTicks = 90;
                return;
            }
        }

        // Route Sledge Hammer directly through SledgeManager so all [sledge] config values & gadgets apply live
        if (gadgetCooldownTicks == 0 && trySwingSledgeAt(level, obsPos, hit.getDirection())) {
            return;
        }

        if (bar != null || spec != null) {
            if (impactCount > 0 && gadgetCooldownTicks == 0) {
                impactCount--;
                ImpactGrenadeManager.detonateImpact(level, Vec3.atCenterOf(obsPos), getLeaderOrSelf(level));
                triggerBreachBackoff(Vec3.atCenterOf(obsPos));
                stuckTicks = 0;
                gadgetCooldownTicks = 60;
                return;
            }
            if (breachChargeCount > 0 && (bar == null || !bar.armored()) && gadgetCooldownTicks == 0) {
                breachChargeCount--;
                ImpactGrenadeManager.detonateImpact(level, Vec3.atCenterOf(obsPos), getLeaderOrSelf(level));
                triggerBreachBackoff(Vec3.atCenterOf(obsPos));
                stuckTicks = 0;
                gadgetCooldownTicks = 70;
                return;
            }
            if (ammoInMag > 0 && fireCooldownTicks == 0) {
                WeaponProfile w = activeWeapon();
                BreachHandler.processBotBulletHit(
                        level, getLeaderOrSelf(level), hit, obsState, look,
                        w.damage * 2.5f, w.ammoId, Math.max(1.5f, w.ammoPen)
                );
                level.playSound(null, this.blockPosition(), SoundEvents.FIREWORK_ROCKET_BLAST_FAR, SoundSource.HOSTILE, 0.7f, 1.3f);
                ammoInMag--;
                fireCooldownTicks = Math.max(4, w.fireIntervalTicks);
                stuckTicks = 6;
            }
        }
    }

    private void triggerBreachBackoff(Vec3 blastCenter) {
        this.backoffOrigin = blastCenter;
        this.breachBackoffTicks = 28;
    }

    private boolean tryUseCombatGadget(ServerLevel level, LivingEntity target) {
        double dist = this.distanceTo(target);
        if (empCount > 0 && dist <= 16.0 && dist >= 4.0) {
            BlockPos tp = target.blockPosition();
            if (MuteManager.isBlockJammed(level, tp) || BanditManager.isBlockElectrified(level, tp)) {
                empCount--;
                EmpGrenadeEntity emp = new EmpGrenadeEntity(level, this);
                Vec3 dir = target.position().add(0, 1.1, 0).subtract(this.getEyePosition()).normalize();
                emp.setPos(this.getEyePosition().add(dir.scale(0.5)));
                emp.shoot(dir.x, dir.y + 0.14, dir.z, 1.15f, 2.0f);
                level.addFreshEntity(emp);
                level.playSound(null, this.blockPosition(), SoundEvents.SNOWBALL_THROW, SoundSource.NEUTRAL, 0.7f, 0.85f);
                return true;
            }
        }
        if (gasCount > 0 && dist <= 14.0 && dist >= 3.5) {
            gasCount--;
            GasCanisterEntity gas = new GasCanisterEntity(level, this);
            Vec3 dir = target.position().add(0, 1.0, 0).subtract(this.getEyePosition()).normalize();
            gas.setPos(this.getEyePosition().add(dir.scale(0.5)));
            gas.shoot(dir.x, dir.y + 0.16, dir.z, 1.05f, 2.5f);
            level.addFreshEntity(gas);
            level.playSound(null, this.blockPosition(), SoundEvents.SNOWBALL_THROW, SoundSource.NEUTRAL, 0.7f, 0.9f);
            return true;
        }
        return false;
    }

    private boolean tryDeployDefenseGadget(ServerLevel level) {
        ServerPlayer leader = getLeaderPlayer(level);
        if (leader == null) return false;

        BlockPos feet = this.blockPosition();
        BlockPos floor = feet.below();
        boolean validFloor = level.getBlockState(feet).isAir()
                && !level.getBlockState(floor).getCollisionShape(level, floor).isEmpty();
        if (!validFloor) return false;

        if (razorWireCount > 0 && RazorWireManager.tryPlaceWire(
                level, leader, floor, Direction.UP, new ItemStack(Breachable.RAZOR_WIRE_ITEM.get()))) {
            razorWireCount--;
            this.swing(InteractionHand.MAIN_HAND);
            return true;
        }
        if (muteCount > 0 && MuteManager.tryPlaceJammer(
                level, leader, floor, Direction.UP, new ItemStack(Breachable.MUTE_JAMMER_ITEM.get()))) {
            muteCount--;
            this.swing(InteractionHand.MAIN_HAND);
            return true;
        }
        if (banditCount > 0 && BanditManager.tryPlaceBattery(
                level, leader, floor, Direction.UP, new ItemStack(Breachable.BANDIT_BATTERY_ITEM.get()))) {
            banditCount--;
            this.swing(InteractionHand.MAIN_HAND);
            return true;
        }
        if (shieldCount > 0 && ShieldManager.tryPlaceShield(
                level, leader, floor, Direction.UP, new ItemStack(Breachable.DEPLOYABLE_SHIELD_ITEM.get()))) {
            shieldCount--;
            this.swing(InteractionHand.MAIN_HAND);
            return true;
        }
        return false;
    }

    private void acquireTarget(ServerLevel level) {
        double range = BreachConfig.SQUAD_DETECT_RANGE.get();
        boolean detectMobs = BreachConfig.SQUAD_TARGET_HOSTILE_MOBS.get();
        AABB box = this.getBoundingBox().inflate(range);
        LivingEntity best = null;
        double bestScore = Double.MAX_VALUE;

        for (LivingEntity cand : level.getEntitiesOfClass(LivingEntity.class, box)) {
            if (cand == this || !cand.isAlive() || cand.isSpectator()) continue;
            if (cand instanceof ReconDroneEntity && !(cand instanceof TwinShellEntity)) continue;
            if (isFriendly(cand)) continue;

            boolean isEnemyPlayer = cand instanceof Player;
            boolean isEnemyBot = cand instanceof SquadMinionEntity;
            if (!isEnemyPlayer && !isEnemyBot) {
                if (!detectMobs || !(cand instanceof net.minecraft.world.entity.monster.Enemy)) continue;
            }

            double dist = this.distanceTo(cand);
            boolean los = hasLineOfSightTo(level, cand);
            boolean intelSense = hasIntelSensor && dist <= 12.0 && !SilentStepManager.isActive(cand);
            if (!los && !intelSense) continue;

            double score = dist + (los ? 0.0 : 12.0) + (isEnemyPlayer ? -3.0 : 0.0);
            if (score < bestScore) {
                bestScore = score;
                best = cand;
            }
        }

        if (best != null) {
            this.currentTarget = best;
        }
    }

    private boolean isFriendly(LivingEntity other) {
        if (other == this) return true;
        if (leaderUuid != null && leaderUuid.equals(other.getUUID())) return true;
        if (other instanceof SquadMinionEntity otherBot) {
            if (leaderUuid != null && leaderUuid.equals(otherBot.getLeaderUuid())) return true;
            String mySide = getMatchSide();
            if (!mySide.isEmpty() && mySide.equals(otherBot.getMatchSide())) return true;
        }
        if (other instanceof Player p) {
            String mySide = getMatchSide();
            if (!mySide.isEmpty() && mySide.equals(MatchManager.getPlayerTeam(p.getUUID()))) return true;
            if ("N/A".equals(MatchManager.getPlayerTeam(p.getUUID()))) return true;
        }
        Team myTeam = this.getTeam();
        if (myTeam != null && myTeam.equals(other.getTeam())) return true;
        if (!scoreboardTeamName.isEmpty() && other.getTeam() != null && scoreboardTeamName.equals(other.getTeam().getName())) {
            return true;
        }
        return false;
    }

    private boolean hasLineOfSightTo(ServerLevel level, LivingEntity target) {
        Vec3 from = this.getEyePosition();
        Vec3 to = target.position().add(0, target.getBbHeight() * 0.65, 0);
        BlockHitResult clip = level.clip(new ClipContext(from, to, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, this));
        return clip.getType() == HitResult.Type.MISS || clip.getLocation().distanceTo(from) + 0.5 >= from.distanceTo(to);
    }

    private void moveLikePlayer(Vec3 dest, boolean sprint, boolean crouch) {
        applyCrouchPose(crouch);
        this.setSprinting(sprint && !crouch);
        double speedMod = crouch ? 0.62 : (sprint ? 1.32 : 1.0);
        this.getNavigation().moveTo(dest.x, dest.y, dest.z, speedMod);

        if (sprint && !crouch && this.onGround() && this.tickCount % 5 == 0 && this.level() instanceof ServerLevel sl) {
            sl.sendParticles(ParticleTypes.CLOUD, this.getX(), this.getY() + 0.08, this.getZ(), 1, 0.12, 0.02, 0.12, 0.01);
        }
    }

    private void applyCrouchPose(boolean crouch) {
        this.setShiftKeyDown(crouch);
        this.setPose(crouch ? Pose.CROUCHING : Pose.STANDING);
    }

    private void lookSmoothlyAt(Vec3 targetPos) {
        this.getLookControl().setLookAt(targetPos.x, targetPos.y, targetPos.z, 36.0f, 36.0f);
    }

    private void doOrganicHeadScan() {
        headScanPhase++;
        float sweepYaw = this.yBodyRot + Mth.sin(headScanPhase * 0.065f) * 42.0f;
        double rad = sweepYaw * Mth.DEG_TO_RAD;
        this.getLookControl().setLookAt(
                this.getX() - Math.sin(rad) * 6.0,
                this.getEyeY(),
                this.getZ() + Math.cos(rad) * 6.0,
                16.0f,
                16.0f
        );
    }

    private void tryOpenDoorAhead(ServerLevel level) {
        if (this.tickCount % 5 != 0) return;
        Vec3 ahead = this.position().add(this.getLookAngle().scale(1.1));
        BlockPos p = BlockPos.containing(ahead.x, this.getY() + 0.6, ahead.z);
        BlockState st = level.getBlockState(p);
        if (st.getBlock() instanceof DoorBlock door && door.type().canOpenByHand() && !st.getValue(DoorBlock.OPEN)) {
            door.setOpen(this, level, st, p, true);
        }
    }

    @Nullable
    private ServerPlayer getLeaderPlayer(ServerLevel level) {
        return leaderUuid != null ? level.getServer().getPlayerList().getPlayer(leaderUuid) : null;
    }

    private Entity getLeaderOrSelf(ServerLevel level) {
        ServerPlayer sp = getLeaderPlayer(level);
        return sp != null ? sp : this;
    }

    private DamageSource createDamageSource(ServerLevel level) {
        return level.damageSources().mobAttack(this);
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        Entity attacker = source.getEntity();
        if (attacker instanceof LivingEntity living && isFriendly(living) && !BreachConfig.MATCH_FRIENDLY_FIRE.get()) {
            return false;
        }
        boolean hit = super.hurt(source, amount);
        if (hit && attacker instanceof LivingEntity living && !isFriendly(living)) {
            this.currentTarget = living;
            this.lastKnownEnemyPos = living.position();
            this.lastSeenEnemyTicks = 0;
        }
        return hit;
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        if (leaderUuid != null) tag.putUUID("Leader", leaderUuid);
        tag.putString("MatchSide", getMatchSide());
        tag.putString("KitName", getKitName());
        tag.putString("Order", getOrderMode());
        tag.putString("SbTeam", scoreboardTeamName);
        tag.putInt("SlotIdx", getSlotIndex());
        tag.putBoolean("MatchBot", isMatchBot());
        tag.putString("Callsign", botCallsign);
        tag.putBoolean("CarriesDefuser", carriesDefuser);
        UUID seed = getSyncedSkinSeed();
        if (seed != null) tag.putUUID("SkinSeed", seed);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        if (tag.hasUUID("Leader")) {
            leaderUuid = tag.getUUID("Leader");
            this.entityData.set(DATA_LEADER_UUID, Optional.of(leaderUuid));
        }
        this.entityData.set(DATA_MATCH_SIDE, tag.getString("MatchSide"));
        this.entityData.set(DATA_KIT_NAME, tag.getString("KitName"));
        String ord = tag.getString("Order");
        this.entityData.set(DATA_ORDER, ord.isEmpty() ? "FOLLOW" : ord);
        this.scoreboardTeamName = tag.getString("SbTeam");
        this.entityData.set(DATA_SLOT_INDEX, tag.getInt("SlotIdx"));
        this.entityData.set(DATA_MATCH_BOT, tag.getBoolean("MatchBot"));
        if (tag.contains("Callsign")) this.botCallsign = tag.getString("Callsign");
        this.carriesDefuser = tag.getBoolean("CarriesDefuser");
        if (tag.hasUUID("SkinSeed")) this.entityData.set(DATA_SKIN_SEED, Optional.of(tag.getUUID("SkinSeed")));
    }

    @Override
    public boolean startRiding(Entity vehicle, boolean force) {
        return false;
    }

    @Override
    protected boolean canRide(Entity vehicle) {
        return false;
    }

    @Override
    public boolean removeWhenFarAway(double distanceToClosestPlayer) {
        return false;
    }
}
