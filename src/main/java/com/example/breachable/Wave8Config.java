package com.example.breachable;

import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * Comprehensive NeoForge server/common configuration for all Wave 8 Operator Gadgets:
 * Maverick Breaching Torch, Ace S.E.L.M.A. Aqua Breacher, Aruni Surya Laser Gate,
 * Denari T.R.I.P. Laser Connector, and the Loud LoS Ammo Siphon Disruptor.
 * Saved to config/breachable-wave8.toml.
 */
public final class Wave8Config {
    public static final ModConfigSpec SPEC;

    // --- MAVERICK EXOTHERMIC BREACHING TORCH ---
    public static final ModConfigSpec.BooleanValue MAVERICK_ENABLED;
    public static final ModConfigSpec.IntValue MAVERICK_FUEL_CONSUME_INTERVAL_TICKS;
    public static final ModConfigSpec.DoubleValue MAVERICK_REACH_BLOCKS;
    public static final ModConfigSpec.DoubleValue MAVERICK_CARVE_RADIUS_BLOCKS;
    public static final ModConfigSpec.DoubleValue MAVERICK_MAX_PIERCE_DEPTH;
    public static final ModConfigSpec.DoubleValue MAVERICK_PIERCE_STEP_PER_TICK;
    public static final ModConfigSpec.BooleanValue MAVERICK_CAN_CUT_REINFORCED;
    public static final ModConfigSpec.BooleanValue MAVERICK_CAN_CUT_BARRICADES;
    public static final ModConfigSpec.BooleanValue MAVERICK_CAN_CUT_CASTLE;
    public static final ModConfigSpec.BooleanValue MAVERICK_NO_CB_FALLBACK_BREAK;
    public static final ModConfigSpec.IntValue MAVERICK_NO_CB_SOFT_TICKS;
    public static final ModConfigSpec.IntValue MAVERICK_NO_CB_REINFORCED_TICKS;
    public static final ModConfigSpec.DoubleValue MAVERICK_ELECTRIFIED_SELF_DAMAGE;
    public static final ModConfigSpec.DoubleValue MAVERICK_ENTITY_BURN_DAMAGE;
    public static final ModConfigSpec.IntValue MAVERICK_ENTITY_BURN_INTERVAL_TICKS;
    public static final ModConfigSpec.DoubleValue MAVERICK_ENTITY_IGNITE_SECONDS;
    public static final ModConfigSpec.DoubleValue MAVERICK_SOUND_VOLUME;

    // --- ACE S.E.L.M.A. AQUA BREACHER ---
    public static final ModConfigSpec.BooleanValue SELMA_ENABLED;
    public static final ModConfigSpec.DoubleValue SELMA_THROW_VELOCITY;
    public static final ModConfigSpec.DoubleValue SELMA_HEALTH;
    public static final ModConfigSpec.IntValue SELMA_STAGE_TICKS;
    public static final ModConfigSpec.IntValue SELMA_MAX_STAGES;
    public static final ModConfigSpec.IntValue SELMA_BREACH_WIDTH_BLOCKS;
    public static final ModConfigSpec.IntValue SELMA_BREACH_DEPTH_BLOCKS;
    public static final ModConfigSpec.BooleanValue SELMA_CAN_BREACH_REINFORCED;
    public static final ModConfigSpec.BooleanValue SELMA_CAN_BREACH_SOFT;
    public static final ModConfigSpec.BooleanValue SELMA_CAN_BREACH_BARRICADES;
    public static final ModConfigSpec.DoubleValue SELMA_BORDER_CARVE_BITS;
    public static final ModConfigSpec.DoubleValue SELMA_BLAST_MAX_DAMAGE;
    public static final ModConfigSpec.DoubleValue SELMA_BLAST_DAMAGE_RADIUS;
    public static final ModConfigSpec.BooleanValue SELMA_MUTE_JAMMER_PAUSES;
    public static final ModConfigSpec.BooleanValue SELMA_BANDIT_DESTROYS;

    // --- ARUNI SURYA LASER GATE ---
    public static final ModConfigSpec.BooleanValue SURYA_ENABLED;
    public static final ModConfigSpec.DoubleValue SURYA_ENEMY_BURN_DAMAGE;
    public static final ModConfigSpec.DoubleValue SURYA_ENEMY_IGNITE_SECONDS;
    public static final ModConfigSpec.IntValue SURYA_TRIGGER_COOLDOWN_TICKS;
    public static final ModConfigSpec.IntValue SURYA_EARLY_RESET_LOCK_TICKS;
    public static final ModConfigSpec.IntValue SURYA_EMP_DISABLE_TICKS;
    public static final ModConfigSpec.DoubleValue SURYA_FRIENDLY_BYPASS_RADIUS;
    public static final ModConfigSpec.BooleanValue SURYA_INTERCEPT_PROJECTILES;
    public static final ModConfigSpec.BooleanValue SURYA_INTERCEPT_DRONES;
    public static final ModConfigSpec.BooleanValue SURYA_INTERCEPT_THROWABLES;
    public static final ModConfigSpec.BooleanValue SURYA_ALLOW_OWNER_PICKUP;

    // --- DENARI T.R.I.P. LASER CONNECTOR ---
    public static final ModConfigSpec.BooleanValue DENARI_ENABLED;
    public static final ModConfigSpec.DoubleValue DENARI_THROW_VELOCITY;
    public static final ModConfigSpec.DoubleValue DENARI_HEALTH;
    public static final ModConfigSpec.DoubleValue DENARI_MAX_LINK_DISTANCE;
    public static final ModConfigSpec.DoubleValue DENARI_TRIP_DAMAGE;
    public static final ModConfigSpec.IntValue DENARI_SLOWNESS_DURATION_TICKS;
    public static final ModConfigSpec.IntValue DENARI_SLOWNESS_AMPLIFIER;
    public static final ModConfigSpec.IntValue DENARI_BEAM_REARM_TICKS;
    public static final ModConfigSpec.BooleanValue DENARI_ALERT_OWNER_ON_TRIP;
    public static final ModConfigSpec.BooleanValue DENARI_LINK_WITH_TEAMMATES;
    public static final ModConfigSpec.BooleanValue DENARI_ALLOW_OWNER_PICKUP;

    // --- LOUD LINE-OF-SIGHT AMMO SIPHON DISRUPTOR ---
    public static final ModConfigSpec.BooleanValue SIPHON_ENABLED;
    public static final ModConfigSpec.DoubleValue SIPHON_HEALTH;
    public static final ModConfigSpec.DoubleValue SIPHON_RANGE_BLOCKS;
    public static final ModConfigSpec.IntValue SIPHON_DRAIN_INTERVAL_TICKS;
    public static final ModConfigSpec.IntValue SIPHON_MIN_AMMO_DRAIN;
    public static final ModConfigSpec.IntValue SIPHON_MAX_AMMO_DRAIN;
    public static final ModConfigSpec.BooleanValue SIPHON_REQUIRE_LINE_OF_SIGHT;
    public static final ModConfigSpec.BooleanValue SIPHON_DRAIN_HOTBAR_GUNS;
    public static final ModConfigSpec.BooleanValue SIPHON_DRAIN_VANILLA_ARROWS;
    public static final ModConfigSpec.IntValue SIPHON_ACOUSTIC_PULSE_INTERVAL_TICKS;
    public static final ModConfigSpec.DoubleValue SIPHON_ACOUSTIC_PULSE_VOLUME;
    public static final ModConfigSpec.BooleanValue SIPHON_ALLOW_OWNER_PICKUP;

    static {
        ModConfigSpec.Builder b = new ModConfigSpec.Builder();

        b.comment("Maverick Exothermic Breaching Torch Settings").push("maverick");
        MAVERICK_ENABLED = b.comment("Enable Maverick's Breaching Torch").define("enabled", true);
        MAVERICK_FUEL_CONSUME_INTERVAL_TICKS = b.comment("Ticks between consuming 1 point of torch fuel durability").defineInRange("fuelConsumeIntervalTicks", 4, 1, 100);
        MAVERICK_REACH_BLOCKS = b.comment("Maximum flame cutting reach in blocks").defineInRange("reachBlocks", 2.65, 1.0, 6.0);
        MAVERICK_CARVE_RADIUS_BLOCKS = b.comment("Radius in blocks of each carved Chisels & Bits peek-hole sphere (0.21 ~ 3.4 bits)").defineInRange("carveRadiusBlocks", 0.21, 0.08, 0.75);
        MAVERICK_MAX_PIERCE_DEPTH = b.comment("Maximum penetration depth in blocks when holding the torch on one spot").defineInRange("maxPierceDepth", 1.05, 0.2, 3.0);
        MAVERICK_PIERCE_STEP_PER_TICK = b.comment("How fast the plasma jet advances through a thick wall per burn pulse").defineInRange("pierceStepPerTick", 0.14, 0.02, 1.0);
        MAVERICK_CAN_CUT_REINFORCED = b.comment("Allow Maverick's torch to cut peek-holes through Reinforced Walls").define("canCutReinforcedWalls", true);
        MAVERICK_CAN_CUT_BARRICADES = b.comment("Allow Maverick's torch to cut through Wooden Barricades").define("canCutBarricades", true);
        MAVERICK_CAN_CUT_CASTLE = b.comment("Allow Maverick's torch to cut through Castle Armored Panels").define("canCutCastlePanels", true);
        MAVERICK_NO_CB_FALLBACK_BREAK = b.comment("If Chisels & Bits is NOT installed, break whole blocks after sustained torch contact").define("noChiselFallbackBreak", true);
        MAVERICK_NO_CB_SOFT_TICKS = b.comment("Burn pulses needed to break a soft block when Chisels & Bits is absent").defineInRange("noChiselSoftTicks", 4, 1, 60);
        MAVERICK_NO_CB_REINFORCED_TICKS = b.comment("Burn pulses needed to break a reinforced block when Chisels & Bits is absent").defineInRange("noChiselReinforcedTicks", 10, 1, 120);
        MAVERICK_ELECTRIFIED_SELF_DAMAGE = b.comment("Shock damage dealt to Maverick when cutting an electrified Bandit wall").defineInRange("electrifiedSelfDamage", 1.5, 0.0, 20.0);
        MAVERICK_ENTITY_BURN_DAMAGE = b.comment("Close-range flame damage dealt to players/mobs hit by the torch").defineInRange("entityBurnDamage", 2.5, 0.0, 20.0);
        MAVERICK_ENTITY_BURN_INTERVAL_TICKS = b.comment("Minimum ticks between close-range torch damage ticks").defineInRange("entityBurnIntervalTicks", 6, 1, 40);
        MAVERICK_ENTITY_IGNITE_SECONDS = b.comment("Seconds an entity is set on fire when hit by the torch").defineInRange("entityIgniteSeconds", 2.0, 0.0, 15.0);
        MAVERICK_SOUND_VOLUME = b.comment("Volume of Maverick's stealth blowtorch hiss").defineInRange("soundVolume", 0.32, 0.0, 2.0);
        b.pop();

        b.comment("Ace S.E.L.M.A. Aqua Breacher Settings").push("ace_selma");
        SELMA_ENABLED = b.comment("Enable Ace's S.E.L.M.A. Aqua Breacher").define("enabled", true);
        SELMA_THROW_VELOCITY = b.comment("Throw speed of the S.E.L.M.A. canister").defineInRange("throwVelocity", 1.12, 0.3, 3.0);
        SELMA_HEALTH = b.comment("Hit points of a deployed S.E.L.M.A. canister").defineInRange("health", 10.0, 1.0, 100.0);
        SELMA_STAGE_TICKS = b.comment("Ticks per hydraulic expansion stage before detonation (64 = 3.2s)").defineInRange("stageDurationTicks", 64, 15, 300);
        SELMA_MAX_STAGES = b.comment("Maximum downward cascading breach stages per canister").defineInRange("maxStages", 3, 1, 6);
        SELMA_BREACH_WIDTH_BLOCKS = b.comment("Horizontal width in blocks breached per stage").defineInRange("breachWidthBlocks", 3, 1, 7);
        SELMA_BREACH_DEPTH_BLOCKS = b.comment("Wall depth in blocks breached per stage").defineInRange("breachDepthBlocks", 1, 1, 3);
        SELMA_CAN_BREACH_REINFORCED = b.comment("Allow S.E.L.M.A. to breach Reinforced Walls").define("canBreachReinforcedWalls", true);
        SELMA_CAN_BREACH_SOFT = b.comment("Allow S.E.L.M.A. to breach soft walls").define("canBreachSoftWalls", true);
        SELMA_CAN_BREACH_BARRICADES = b.comment("Allow S.E.L.M.A. to shatter Barricades & Castle Panels").define("canBreachBarricades", true);
        SELMA_BORDER_CARVE_BITS = b.comment("Jagged Chisels & Bits border carve depth around S.E.L.M.A. breaches (0 = disabled)").defineInRange("borderCarveBits", 4.5, 0.0, 12.0);
        SELMA_BLAST_MAX_DAMAGE = b.comment("Maximum explosion damage near a S.E.L.M.A. stage detonation").defineInRange("blastMaxDamage", 9.0, 0.0, 40.0);
        SELMA_BLAST_DAMAGE_RADIUS = b.comment("Entity blast damage radius around each S.E.L.M.A. stage").defineInRange("blastDamageRadius", 2.1, 0.5, 6.0);
        SELMA_MUTE_JAMMER_PAUSES = b.comment("Mute Jammers pause S.E.L.M.A. hydration cycles").define("muteJammerPauses", true);
        SELMA_BANDIT_DESTROYS = b.comment("Electrified Bandit walls destroy attached S.E.L.M.A. canisters").define("banditDestroys", true);
        b.pop();

        b.comment("Aruni Surya Laser Gate Settings").push("aruni_surya");
        SURYA_ENABLED = b.comment("Enable Aruni's Surya Laser Gate").define("enabled", true);
        SURYA_ENEMY_BURN_DAMAGE = b.comment("Laser burn damage dealt to enemies passing through (6.0 = 3 hearts)").defineInRange("enemyBurnDamage", 6.0, 0.5, 40.0);
        SURYA_ENEMY_IGNITE_SECONDS = b.comment("Seconds enemies are ignited when burned by a Surya Gate").defineInRange("enemyIgniteSeconds", 1.5, 0.0, 10.0);
        SURYA_TRIGGER_COOLDOWN_TICKS = b.comment("Cooldown ticks after triggering before gate can be reactivated (600 = 30s)").defineInRange("triggerCooldownTicks", 600, 40, 2400);
        SURYA_EARLY_RESET_LOCK_TICKS = b.comment("Ticks remaining in cooldown when shooting/hitting the projector reactivates it early").defineInRange("earlyResetLockTicks", 300, 0, 2400);
        SURYA_EMP_DISABLE_TICKS = b.comment("Ticks an EMP disables the Surya Gate").defineInRange("empDisableTicks", 300, 20, 1200);
        SURYA_FRIENDLY_BYPASS_RADIUS = b.comment("Distance in blocks at which friendly operators auto-open the gate").defineInRange("friendlyBypassRadius", 1.65, 0.5, 4.0);
        SURYA_INTERCEPT_PROJECTILES = b.comment("Intercept and destroy enemy projectiles passing through").define("interceptProjectiles", true);
        SURYA_INTERCEPT_DRONES = b.comment("Destroy enemy Recon Drones passing through").define("interceptDrones", true);
        SURYA_INTERCEPT_THROWABLES = b.comment("Destroy thrown Denari/S.E.L.M.A. gadgets passing through").define("interceptThrowableGadgets", true);
        SURYA_ALLOW_OWNER_PICKUP = b.comment("Allow owner to pick up Surya Gate via Shift+Right-Click").define("allowOwnerPickup", true);
        b.pop();

        b.comment("Denari T.R.I.P. Laser Connector Settings").push("denari_trip");
        DENARI_ENABLED = b.comment("Enable Denari's T.R.I.P. Laser Connectors").define("enabled", true);
        DENARI_THROW_VELOCITY = b.comment("Throw speed of Denari connectors").defineInRange("throwVelocity", 1.18, 0.3, 3.0);
        DENARI_HEALTH = b.comment("Hit points of a stuck Denari connector pod").defineInRange("health", 10.0, 1.0, 100.0);
        DENARI_MAX_LINK_DISTANCE = b.comment("Maximum Line-of-Sight laser link distance in blocks between two connectors").defineInRange("maxLinkDistance", 10.0, 2.0, 24.0);
        DENARI_TRIP_DAMAGE = b.comment("Damage dealt when an enemy crosses a Denari laser beam").defineInRange("tripDamage", 4.0, 0.0, 30.0);
        DENARI_SLOWNESS_DURATION_TICKS = b.comment("Slowness effect duration in ticks on laser trip (70 = 3.5s)").defineInRange("slownessDurationTicks", 70, 0, 400);
        DENARI_SLOWNESS_AMPLIFIER = b.comment("Slowness amplifier on laser trip (2 = Slowness III)").defineInRange("slownessAmplifier", 2, 0, 5);
        DENARI_BEAM_REARM_TICKS = b.comment("Ticks before a tripped laser beam rearms (50 = 2.5s)").defineInRange("beamRearmTicks", 50, 5, 400);
        DENARI_ALERT_OWNER_ON_TRIP = b.comment("Send an actionbar alert to the owner when a beam is tripped").define("alertOwnerOnTrip", true);
        DENARI_LINK_WITH_TEAMMATES = b.comment("Allow connectors placed by teammates on the same team to link together").define("linkWithTeammates", true);
        DENARI_ALLOW_OWNER_PICKUP = b.comment("Allow owner to pick up stuck connectors via Shift+Right-Click").define("allowOwnerPickup", true);
        b.pop();

        b.comment("Ammo Siphon Disruptor (Loud, Battery-Free, Strict Line-of-Sight) Settings").push("ammo_siphon");
        SIPHON_ENABLED = b.comment("Enable the placed Ammo Siphon Disruptor").define("enabled", true);
        SIPHON_HEALTH = b.comment("Hit points of a placed Ammo Siphon Disruptor tower").defineInRange("health", 12.0, 1.0, 100.0);
        SIPHON_RANGE_BLOCKS = b.comment("Maximum Line-of-Sight drain radius in blocks").defineInRange("rangeBlocks", 14.0, 3.0, 32.0);
        SIPHON_DRAIN_INTERVAL_TICKS = b.comment("Ticks between ammo drain pulses (20 = 1.0s)").defineInRange("drainIntervalTicks", 20, 5, 200);
        SIPHON_MIN_AMMO_DRAIN = b.comment("Minimum random rounds drained per pulse").defineInRange("minAmmoDrainPerPulse", 1, 1, 10);
        SIPHON_MAX_AMMO_DRAIN = b.comment("Maximum random rounds drained per pulse").defineInRange("maxAmmoDrainPerPulse", 3, 1, 15);
        SIPHON_REQUIRE_LINE_OF_SIGHT = b.comment("Require unobstructed Line-of-Sight from emitter to target").define("requireLineOfSight", true);
        SIPHON_DRAIN_HOTBAR_GUNS = b.comment("Drain ammo from holstered hotbar guns if mainhand has no ammo").define("drainHotbarGuns", true);
        SIPHON_DRAIN_VANILLA_ARROWS = b.comment("Drain vanilla arrows if target carries no modded firearms").define("drainVanillaArrows", true);
        SIPHON_ACOUSTIC_PULSE_INTERVAL_TICKS = b.comment("Ticks between loud acoustic locator pulses (24 = 1.2s)").defineInRange("acousticPulseIntervalTicks", 24, 6, 120);
        SIPHON_ACOUSTIC_PULSE_VOLUME = b.comment("Volume of the loud acoustic locator hum").defineInRange("acousticPulseVolume", 1.35, 0.0, 3.0);
        SIPHON_ALLOW_OWNER_PICKUP = b.comment("Allow owner to pick up the disruptor via Shift+Right-Click").define("allowOwnerPickup", true);
        b.pop();

        SPEC = b.build();
    }

    private Wave8Config() {}
}
