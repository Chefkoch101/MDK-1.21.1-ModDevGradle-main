package com.example.breachable;

import net.neoforged.neoforge.common.ModConfigSpec;

import java.util.List;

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

    // --- POCKET DIMENSION (ABYSSAL RIFT) ---
    public static final ModConfigSpec.BooleanValue POCKET_ENABLED;
    public static final ModConfigSpec.DoubleValue POCKET_RANGE_BLOCKS;
    public static final ModConfigSpec.IntValue POCKET_DURATION_TICKS;
    public static final ModConfigSpec.IntValue POCKET_COOLDOWN_TICKS;
    public static final ModConfigSpec.IntValue POCKET_HUNTER_SPEED_AMPLIFIER;
    public static final ModConfigSpec.IntValue POCKET_HUNTER_RESISTANCE_AMPLIFIER;
    public static final ModConfigSpec.BooleanValue POCKET_ALLOW_MUTE_CANCEL;
    public static final ModConfigSpec.BooleanValue POCKET_CLAWS_ENABLED;
    public static final ModConfigSpec.DoubleValue POCKET_CLAWS_DAMAGE;
    public static final ModConfigSpec.IntValue POCKET_CLAWS_IFRAMES_TICKS;
    public static final ModConfigSpec.DoubleValue POCKET_CLAWS_LUNGE_STRENGTH;

    // --- SPRING SNAP TRAP (FLOOR CLAMP TRAP) ---
    public static final ModConfigSpec.BooleanValue SNAP_TRAP_ENABLED;
    public static final ModConfigSpec.DoubleValue SNAP_TRAP_HP;
    public static final ModConfigSpec.DoubleValue SNAP_TRAP_DAMAGE;
    public static final ModConfigSpec.IntValue SNAP_TRAP_ROOT_TICKS;
    public static final ModConfigSpec.BooleanValue SNAP_TRAP_ALLOW_TEAMMATE_RESCUE;
    public static final ModConfigSpec.BooleanValue SNAP_TRAP_ALLOW_OWNER_PICKUP;

    // --- KINETIC STONE DISC (EXPANDING BULLETPROOF BARRIER) ---
    public static final ModConfigSpec.BooleanValue KINETIC_ENABLED;
    public static final ModConfigSpec.DoubleValue KINETIC_THROW_VELOCITY;
    public static final ModConfigSpec.DoubleValue KINETIC_RADIUS_BLOCKS;
    public static final ModConfigSpec.IntValue KINETIC_MELEE_HITS_TO_BREAK;
    public static final ModConfigSpec.BooleanValue KINETIC_EXPLOSIONS_BREAK;

    // --- COMPETITIVE MATCH FEATURES (BAN PHASE, LIVE KILLFEED, CAREER STATS) ---
    public static final ModConfigSpec.BooleanValue BAN_PHASE_ENABLED;
    public static final ModConfigSpec.IntValue BAN_PHASE_SECONDS;
    public static final ModConfigSpec.IntValue BANS_PER_TEAM;
    public static final ModConfigSpec.BooleanValue KILLFEED_ENABLED;
    public static final ModConfigSpec.BooleanValue CAREER_STATS_ENABLED;
    public static final ModConfigSpec.BooleanValue SPECTATE_LOCK_ENABLED;
    public static final ModConfigSpec.IntValue KILLFEED_Y_OFFSET;

    // Sanity & Psychological Stress System
    public static final ModConfigSpec.BooleanValue SANITY_ENABLED;
    public static final ModConfigSpec.BooleanValue SANITY_ACTIVE_OUTSIDE_MATCH;
    public static final ModConfigSpec.BooleanValue SANITY_SHOW_HUD;
    public static final ModConfigSpec.BooleanValue SANITY_AUDIO_HALLUCINATIONS;
    public static final ModConfigSpec.DoubleValue SANITY_DEAL_DAMAGE_MIN;
    public static final ModConfigSpec.DoubleValue SANITY_DEAL_DAMAGE_MAX;
    public static final ModConfigSpec.DoubleValue SANITY_TAKE_DAMAGE_MIN;
    public static final ModConfigSpec.DoubleValue SANITY_TAKE_DAMAGE_MAX;
    public static final ModConfigSpec.DoubleValue SANITY_PASSIVE_REGEN_PER_SECOND;
    public static final ModConfigSpec.DoubleValue SANITY_TREMOR_THRESHOLD;
    public static final ModConfigSpec.DoubleValue SANITY_DROP_MAG_THRESHOLD;
    public static final ModConfigSpec.DoubleValue SANITY_INVERT_THRESHOLD;
    public static final ModConfigSpec.DoubleValue SANITY_FUMBLE_CHANCE_MIN;
    public static final ModConfigSpec.DoubleValue SANITY_FUMBLE_CHANCE_MAX;
    public static final ModConfigSpec.BooleanValue SANITY_RELOAD_TREMOR_ENABLED;
    public static final ModConfigSpec.DoubleValue SANITY_TREMOR_INTENSITY;
    public static final ModConfigSpec.DoubleValue SANITY_RELOAD_HAND_TREMOR_INTENSITY;
    public static final ModConfigSpec.DoubleValue SANITY_RELOAD_CAMERA_TREMOR_INTENSITY;
    public static final ModConfigSpec.DoubleValue SANITY_RELOAD_TREMOR_SPEED;
    public static final ModConfigSpec.IntValue SANITY_INVERT_CHANCE_DENOM;
    public static final ModConfigSpec.IntValue SANITY_INVERT_DURATION_MS;

    // Wave 13: The Psychologist (DEF - Sanity Station & NeuraLink Intrusion Tablet)
    public static final ModConfigSpec.BooleanValue PSYCH_ENABLED;
    public static final ModConfigSpec.DoubleValue PSYCH_STATION_HP;
    public static final ModConfigSpec.DoubleValue PSYCH_STATION_RADIUS;
    public static final ModConfigSpec.DoubleValue PSYCH_STATION_REGEN_PER_SEC;
    public static final ModConfigSpec.IntValue PSYCH_SINGLE_COOLDOWN_SEC;
    public static final ModConfigSpec.IntValue PSYCH_TEAM_COOLDOWN_SEC;
    public static final ModConfigSpec.DoubleValue PSYCH_SINGLE_SANITY_DROP;
    public static final ModConfigSpec.DoubleValue PSYCH_TEAM_SANITY_DROP;
    public static final ModConfigSpec.IntValue PSYCH_SINGLE_TRIP_SEC;
    public static final ModConfigSpec.IntValue PSYCH_TEAM_TRIP_SEC;
    public static final ModConfigSpec.BooleanValue PSYCH_BLOCKED_BY_MUTE;
    public static final ModConfigSpec.BooleanValue PSYCH_FAKE_HUD_ENABLED;
    public static final ModConfigSpec.BooleanValue PSYCH_FAKE_HUD_ON_TEAM_HACK;
    public static final ModConfigSpec.IntValue PSYCH_FAKE_HUD_MAX_PULSES;

    // Wave 14: M99-HE Anti-Materiel Breaching Sniper & Explosive Shells
    public static final ModConfigSpec.BooleanValue SNIPER_ENABLED;
    public static final ModConfigSpec.IntValue SNIPER_MAGAZINE_SIZE;
    public static final ModConfigSpec.IntValue SNIPER_RELOAD_TICKS;
    public static final ModConfigSpec.IntValue SNIPER_FIRE_COOLDOWN_TICKS;
    public static final ModConfigSpec.DoubleValue SNIPER_DIRECT_DAMAGE;
    public static final ModConfigSpec.DoubleValue SNIPER_HEADSHOT_MULT;
    public static final ModConfigSpec.DoubleValue SNIPER_SPLASH_DAMAGE;
    public static final ModConfigSpec.DoubleValue SNIPER_SPLASH_RADIUS;
    public static final ModConfigSpec.DoubleValue SNIPER_BREACH_RADIUS;
    public static final ModConfigSpec.DoubleValue SNIPER_BREACH_PENETRATION;
    public static final ModConfigSpec.DoubleValue SNIPER_MAX_RANGE;
    public static final ModConfigSpec.BooleanValue SNIPER_DESTROY_BARRICADES;
    public static final ModConfigSpec.BooleanValue SNIPER_DESTROY_CASTLE;
    public static final ModConfigSpec.BooleanValue SNIPER_DESTROY_GADGETS;
    public static final ModConfigSpec.BooleanValue SNIPER_DESTROY_BEHIND_REINFORCED;
    public static final ModConfigSpec.DoubleValue SNIPER_SCOPE_FOV_MULT;
    public static final ModConfigSpec.BooleanValue SNIPER_THERMAL_ENABLED;
    public static final ModConfigSpec.DoubleValue SNIPER_THERMAL_RANGE;
    public static final ModConfigSpec.BooleanValue SNIPER_THERMAL_THROUGH_WALLS;
    public static final ModConfigSpec.DoubleValue SNIPER_SCOPE_SWAY;
    public static final ModConfigSpec.BooleanValue SNIPER_TRACER_PARTICLES;
    public static final ModConfigSpec.DoubleValue SNIPER_RECOIL_MULT;
    public static final ModConfigSpec.BooleanValue SNIPER_THERMAL_DEFAULT_ON;

    // Wave 14: Spectator HUD (Inventory, Weapon & Ammo)
    public static final ModConfigSpec.BooleanValue SPECTATOR_HUD_ENABLED;
    public static final ModConfigSpec.BooleanValue SPECTATOR_HUD_SHOW_HOTBAR;
    public static final ModConfigSpec.BooleanValue SPECTATOR_HUD_SHOW_OFFHAND;
    public static final ModConfigSpec.BooleanValue SPECTATOR_HUD_SHOW_WEAPON_AMMO;
    public static final ModConfigSpec.BooleanValue SPECTATOR_HUD_SHOW_HEALTH;
    public static final ModConfigSpec.IntValue SPECTATOR_HUD_SYNC_INTERVAL_TICKS;

    // Wave 14: Tactical Scanner Rework (Slow Teammate Heal)
    public static final ModConfigSpec.BooleanValue SCANNER_HEAL_ENABLED;
    public static final ModConfigSpec.DoubleValue SCANNER_HEAL_RADIUS;
    public static final ModConfigSpec.DoubleValue SCANNER_HEAL_PER_SECOND;
    public static final ModConfigSpec.BooleanValue SCANNER_HEAL_MSG_ENABLED;
    public static final ModConfigSpec.IntValue SCANNER_HEAL_MSG_COOLDOWN_SEC;
    public static final ModConfigSpec.BooleanValue SCANNER_HEAL_PARTICLES;
    public static final ModConfigSpec.BooleanValue SCANNER_HEAL_WHILE_JAMMED;

    // Wave 15: Map Selection (R6 Map Ban / Map Vote)
    public static final ModConfigSpec.BooleanValue MAP_SELECT_ENABLED;
    public static final ModConfigSpec.ConfigValue<String> MAP_SELECT_MODE;
    public static final ModConfigSpec.IntValue MAP_SELECT_SECONDS;
    public static final ModConfigSpec.IntValue MAP_SELECT_CANDIDATES;
    public static final ModConfigSpec.BooleanValue MAP_SELECT_EVERY_ROUND;
    public static final ModConfigSpec.IntValue MAP_SELECT_MIN_ARENAS;

    // Wave 15: R6 Tactical Leaning (Q / E)
    public static final ModConfigSpec.BooleanValue LEAN_ENABLED;
    public static final ModConfigSpec.BooleanValue LEAN_TOGGLE_MODE;
    public static final ModConfigSpec.BooleanValue LEAN_ONLY_WITH_WEAPON;
    public static final ModConfigSpec.BooleanValue LEAN_CANCEL_ON_SPRINT;
    public static final ModConfigSpec.BooleanValue LEAN_CANCEL_ON_RELOAD;
    public static final ModConfigSpec.DoubleValue LEAN_MAX_OFFSET_BLOCKS;
    public static final ModConfigSpec.DoubleValue LEAN_MAX_ROLL_DEGREES;
    public static final ModConfigSpec.DoubleValue LEAN_HEAD_DROP_BLOCKS;
    public static final ModConfigSpec.DoubleValue LEAN_SPEED;
    public static final ModConfigSpec.BooleanValue LEAN_SHIFT_PROJECTILES;
    public static final ModConfigSpec.BooleanValue LEAN_SHOW_HUD_INDICATOR;
    public static final ModConfigSpec.BooleanValue LEAN_SHIFT_HITBOX;

    // Wave 15: Dynamic TaCZ Weapon Selection & Attachment Modding
    public static final ModConfigSpec.BooleanValue WEAPON_MOD_ENABLED;
    public static final ModConfigSpec.BooleanValue WEAPON_MOD_AUTO_AMMO;
    public static final ModConfigSpec.IntValue WEAPON_MOD_PRIMARY_MAGS;
    public static final ModConfigSpec.IntValue WEAPON_MOD_SECONDARY_MAGS;
    public static final ModConfigSpec.BooleanValue WEAPON_MOD_ALLOW_IN_LOBBY;
    public static final ModConfigSpec.ConfigValue<List<? extends String>> WEAPON_MOD_BLACKLIST;
    public static final ModConfigSpec.ConfigValue<List<? extends String>> WEAPON_MOD_DISABLED_SLOTS;

    // Wave 16: R6 Tactical Inventory System
    public static final ModConfigSpec.BooleanValue TACTICAL_INV_ENABLED;
    public static final ModConfigSpec.BooleanValue TACTICAL_INV_BLOCK_INVENTORY;
    public static final ModConfigSpec.BooleanValue TACTICAL_INV_BLOCK_DROP;
    public static final ModConfigSpec.BooleanValue TACTICAL_INV_ALLOW_DROP_DEFUSER;
    public static final ModConfigSpec.BooleanValue TACTICAL_INV_BLOCK_OFFHAND_SWAP;
    public static final ModConfigSpec.BooleanValue TACTICAL_INV_HIDE_MATCH_TABLET;
    public static final ModConfigSpec.BooleanValue TACTICAL_INV_AUTO_DEF_TOOLS;
    public static final ModConfigSpec.IntValue TACTICAL_INV_DEF_BARRICADES;
    public static final ModConfigSpec.IntValue TACTICAL_INV_DEF_REINFORCEMENTS;
    public static final ModConfigSpec.BooleanValue TACTICAL_INV_AUTO_DEF_CAM_CONTROLLER;
    public static final ModConfigSpec.BooleanValue TACTICAL_INV_HIDE_VANILLA_STATUS;
    public static final ModConfigSpec.BooleanValue TACTICAL_INV_SHOW_FALLBACK_VITALS;
    public static final ModConfigSpec.BooleanValue TACTICAL_INV_SHOW_FALLBACK_HUNGER;
    public static final ModConfigSpec.ConfigValue<List<? extends String>> TACTICAL_INV_HEALTH_MOD_IDS;
    public static final ModConfigSpec.DoubleValue TACTICAL_INV_HUD_SCALE;

    // Wave 17: Mozzie Pest Launcher (Drone Hijacker)
    public static final ModConfigSpec.BooleanValue PEST_ENABLED;
    public static final ModConfigSpec.DoubleValue PEST_CAPTURE_RADIUS;
    public static final ModConfigSpec.DoubleValue PEST_WARNING_RADIUS;
    public static final ModConfigSpec.IntValue PEST_MAX_PER_PLAYER;
    public static final ModConfigSpec.DoubleValue PEST_HEALTH;
    public static final ModConfigSpec.BooleanValue PEST_HACK_DEMO_DRONES;
    public static final ModConfigSpec.BooleanValue PEST_ALLOW_PICKUP;

    // Wave 17: Jackal Footprint Scanner (Kit Reveal + Static Ping Marker)
    public static final ModConfigSpec.BooleanValue JACKAL_SCAN_ENABLED;
    public static final ModConfigSpec.DoubleValue JACKAL_SCAN_RANGE;
    public static final ModConfigSpec.IntValue JACKAL_SCAN_HOLD_TICKS;
    public static final ModConfigSpec.IntValue JACKAL_SCAN_MARKER_SECONDS;
    public static final ModConfigSpec.IntValue JACKAL_SCAN_MAX_USES;
    public static final ModConfigSpec.IntValue JACKAL_SCAN_COOLDOWN_SEC;
    public static final ModConfigSpec.BooleanValue JACKAL_SCAN_NOTIFY_TARGET;
    public static final ModConfigSpec.BooleanValue JACKAL_SCAN_BLOCKED_BY_SILENT_STEP;

    // Wave 18: R6 Bomb Site Pairs & Defender Site Voting
    public static final ModConfigSpec.BooleanValue SITE_PAIR_LOCK_ON_WIN;
    public static final ModConfigSpec.BooleanValue SITE_PAIR_ANNOUNCE_TO_DEF;
    public static final ModConfigSpec.ConfigValue<String> SITE_PAIR_GLOBAL_MODE;

    // Wave 18: Deimos (ATK Operator — DeathMARK Live 1v1 Tracker)
    public static final ModConfigSpec.BooleanValue DEIMOS_ENABLED;
    public static final ModConfigSpec.BooleanValue DEIMOS_REQUIRE_IDENTIFIED;
    public static final ModConfigSpec.IntValue DEIMOS_DEPLOY_DELAY_TICKS;
    public static final ModConfigSpec.IntValue DEIMOS_DURATION_SECONDS;
    public static final ModConfigSpec.IntValue DEIMOS_COOLDOWN_SECONDS;
    public static final ModConfigSpec.IntValue DEIMOS_VICTIM_PING_INTERVAL_TICKS;
    public static final ModConfigSpec.BooleanValue DEIMOS_SECONDARY_ONLY;
    public static final ModConfigSpec.BooleanValue DEIMOS_BLOCKED_BY_MUTE;

    // Wave 19: Accurate 7-Limb Dynamic Player Hitboxes (Prone + Lean + Optional MedSystem Sync)
    public static final ModConfigSpec.BooleanValue DYN_HITBOX_ENABLED;
    public static final ModConfigSpec.BooleanValue DYN_HITBOX_FIX_TACZ;
    public static final ModConfigSpec.BooleanValue DYN_HITBOX_SYNC_MEDSYSTEM;
    public static final ModConfigSpec.DoubleValue DYN_HITBOX_PRONE_Y_OFFSET;
    public static final ModConfigSpec.DoubleValue DYN_HITBOX_RAY_TOLERANCE;

    // Wave 20: Arena Default Cams (Map Security Cameras)
    public static final ModConfigSpec.BooleanValue DEFAULT_CAMS_ENABLED;
    public static final ModConfigSpec.DoubleValue DEFAULT_CAM_HP;
    public static final ModConfigSpec.BooleanValue DEFAULT_CAM_PREVIEW_ON_ADD;

    // Wave 20: Tactical Floor Radar (2D Rotating Floorplan Radar & Precision Scan)
    public static final ModConfigSpec.BooleanValue RADAR_ENABLED;
    public static final ModConfigSpec.DoubleValue RADAR_RANGE;
    public static final ModConfigSpec.DoubleValue RADAR_FLOOR_TOLERANCE_Y;
    public static final ModConfigSpec.IntValue RADAR_PRECISION_DURATION_SEC;
    public static final ModConfigSpec.IntValue RADAR_PRECISION_COOLDOWN_SEC;
    public static final ModConfigSpec.BooleanValue RADAR_DETECT_CAMERAS;
    public static final ModConfigSpec.BooleanValue RADAR_NOTIFY_TARGETS;
    public static final ModConfigSpec.BooleanValue RADAR_BLOCKED_BY_MUTE;
    public static final ModConfigSpec.BooleanValue RADAR_BLOCKED_BY_SILENT_STEP;
    public static final ModConfigSpec.BooleanValue RADAR_AUDIBLE_HUM;
    public static final ModConfigSpec.DoubleValue RADAR_HUD_SCALE;
    public static final ModConfigSpec.BooleanValue RADAR_HIDE_SCOREBOARD_SIDEBAR;

    // Wave 21: Seismic Motion Scanner (Map-wide movement scan with warning countdown)
    public static final ModConfigSpec.BooleanValue MOTION_SCAN_ENABLED;
    public static final ModConfigSpec.IntValue MOTION_SCAN_WARNING_TICKS;
    public static final ModConfigSpec.IntValue MOTION_SCAN_ACTIVE_TICKS;
    public static final ModConfigSpec.IntValue MOTION_SCAN_COOLDOWN_SEC;
    public static final ModConfigSpec.IntValue MOTION_SCAN_PING_REFRESH_TICKS;
    public static final ModConfigSpec.IntValue MOTION_SCAN_MARKER_TICKS;
    public static final ModConfigSpec.DoubleValue MOTION_SCAN_MOVE_THRESHOLD;
    public static final ModConfigSpec.BooleanValue MOTION_SCAN_APPLY_GLOW;
    public static final ModConfigSpec.BooleanValue MOTION_SCAN_BLOCKED_BY_JAMMER;
    public static final ModConfigSpec.BooleanValue MOTION_SCAN_NOTIFY_TARGETS;

    // Wave 23: Remote Override Drone (Electronic Gadget Hijacking Drone)
    public static final ModConfigSpec.BooleanValue OVERRIDE_DRONE_ENABLED;
    public static final ModConfigSpec.IntValue OVERRIDE_DRONE_CHARGES;
    public static final ModConfigSpec.DoubleValue OVERRIDE_DRONE_RANGE;
    public static final ModConfigSpec.IntValue OVERRIDE_DRONE_COOLDOWN_TICKS;
    public static final ModConfigSpec.DoubleValue OVERRIDE_DRONE_HEALTH;
    public static final ModConfigSpec.IntValue OVERRIDE_DRONE_MAX_PER_PLAYER;
    public static final ModConfigSpec.BooleanValue OVERRIDE_DRONE_RETURN_ON_PICKUP;
    public static final ModConfigSpec.BooleanValue OVERRIDE_DRONE_NOTIFY_VICTIM;

    // Wave 24: Bomb Discovery & 3D Objective Site Markers + Bundled TaCZ Addon
    public static final ModConfigSpec.BooleanValue BOMB_DISCOVERY_ENABLED;
    public static final ModConfigSpec.DoubleValue BOMB_DISCOVERY_DRONE_RANGE;
    public static final ModConfigSpec.DoubleValue BOMB_DISCOVERY_PLAYER_RANGE;
    public static final ModConfigSpec.BooleanValue BOMB_DISCOVERY_SHOW_MARKERS;
    public static final ModConfigSpec.DoubleValue BOMB_DISCOVERY_MARKER_SCALE;
    public static final ModConfigSpec.BooleanValue TACZ_BUNDLED_PACK_AUTO_INSTALL;

    // Wave 25: Electroclaw (Kaid-inspired throwable remote electrification gadget)
    public static final ModConfigSpec.BooleanValue ELECTRO_CLAW_ENABLED;
    public static final ModConfigSpec.DoubleValue ELECTRO_CLAW_THROW_VELOCITY;
    public static final ModConfigSpec.IntValue ELECTRO_CLAW_ARM_TICKS;
    public static final ModConfigSpec.DoubleValue ELECTRO_CLAW_RADIUS_BLOCKS;
    public static final ModConfigSpec.DoubleValue ELECTRO_CLAW_HEALTH;
    public static final ModConfigSpec.DoubleValue ELECTRO_CLAW_SHOCK_DAMAGE;
    public static final ModConfigSpec.IntValue ELECTRO_CLAW_SHOCK_INTERVAL_TICKS;
    public static final ModConfigSpec.BooleanValue ELECTRO_CLAW_FRIENDLY_FIRE;
    public static final ModConfigSpec.BooleanValue ELECTRO_CLAW_ALLOW_OWNER_PICKUP;
    public static final ModConfigSpec.BooleanValue ELECTRO_CLAW_ELECTRIFY_SHIELDS;
    public static final ModConfigSpec.BooleanValue ELECTRO_CLAW_ELECTRIFY_WIRE;
    public static final ModConfigSpec.BooleanValue ELECTRO_CLAW_ELECTRIFY_CASTLE;

    // Wave 26: Chess King Kit (King's Crown 3D Helmet + Instant Checkmate + Grandmaster Command Console)
    public static final ModConfigSpec.BooleanValue KING_KIT_ENABLED;
    public static final ModConfigSpec.BooleanValue KING_CHECKMATE_ON_DEATH;
    public static final ModConfigSpec.BooleanValue KING_REQUIRE_CROWN_FOR_COMMANDS;
    public static final ModConfigSpec.IntValue KING_COMMAND_COOLDOWN_TICKS;
    public static final ModConfigSpec.DoubleValue KING_CROWN_COOLDOWN_REDUCTION;
    public static final ModConfigSpec.IntValue KING_TEMPO_DURATION_TICKS;
    public static final ModConfigSpec.IntValue KING_TEMPO_SELF_SLOW_TICKS;
    public static final ModConfigSpec.DoubleValue KING_TEMPO_SANITY_BOOST;
    public static final ModConfigSpec.BooleanValue KING_TEMPO_GRANT_ABSORPTION;
    public static final ModConfigSpec.DoubleValue KING_PIN_RANGE_BLOCKS;
    public static final ModConfigSpec.DoubleValue KING_PIN_RADIUS_BLOCKS;
    public static final ModConfigSpec.DoubleValue KING_CROWN_PIN_RADIUS_BONUS;
    public static final ModConfigSpec.IntValue KING_PIN_DURATION_TICKS;
    public static final ModConfigSpec.IntValue KING_PIN_SLOW_TICKS;
    public static final ModConfigSpec.IntValue KING_PIN_MARKER_DURATION_TICKS;

    // Wave 27: NeuraLink Echo Visor (Blind Acoustic Operator + Match-Lock + IR/Thermal Scope Blocker)
    public static final ModConfigSpec.BooleanValue ECHO_VISOR_ENABLED;
    public static final ModConfigSpec.BooleanValue ECHO_VISOR_MATCH_ROUND_LOCK;
    public static final ModConfigSpec.BooleanValue ECHO_VISOR_BLOCK_THERMAL_SCOPES;
    public static final ModConfigSpec.ConfigValue<java.util.List<? extends String>> ECHO_VISOR_THERMAL_KEYWORDS;
    public static final ModConfigSpec.DoubleValue ECHO_VISOR_PASSIVE_WALL_RANGE;
    public static final ModConfigSpec.DoubleValue ECHO_VISOR_PING_RADIUS;
    public static final ModConfigSpec.IntValue ECHO_VISOR_PING_COOLDOWN_TICKS;
    public static final ModConfigSpec.BooleanValue ECHO_VISOR_AUTO_PING_ENABLED;
    public static final ModConfigSpec.IntValue ECHO_VISOR_AUTO_PING_INTERVAL_TICKS;
    public static final ModConfigSpec.BooleanValue ECHO_VISOR_AUTO_PING_AUDIBLE_TO_ENEMIES;
    public static final ModConfigSpec.DoubleValue ECHO_VISOR_HEARING_RANGE;
    public static final ModConfigSpec.DoubleValue ECHO_VISOR_GADGET_RANGE;
    public static final ModConfigSpec.BooleanValue ECHO_VISOR_HEAR_GADGETS;
    public static final ModConfigSpec.IntValue ECHO_VISOR_GUNSHOT_DURATION_TICKS;
    public static final ModConfigSpec.IntValue ECHO_VISOR_SPRINT_DURATION_TICKS;
    public static final ModConfigSpec.IntValue ECHO_VISOR_WALK_DURATION_TICKS;
    public static final ModConfigSpec.IntValue ECHO_VISOR_SCANNER_DURATION_TICKS;
    public static final ModConfigSpec.DoubleValue ECHO_VISOR_EXPLOSION_OVERLOAD_RANGE;
    public static final ModConfigSpec.IntValue ECHO_VISOR_EXPLOSION_OVERLOAD_TICKS;

    // Wave 28a: Regicide Gambit Link (DEF King Hard-Counter + Mira One-Way Synergy + 2.5s Sacrifice)
    public static final ModConfigSpec.BooleanValue REGICIDE_ENABLED;
    public static final ModConfigSpec.DoubleValue REGICIDE_LOCK_RANGE;
    public static final ModConfigSpec.IntValue REGICIDE_LOCK_TICKS;
    public static final ModConfigSpec.IntValue REGICIDE_SACRIFICE_TICKS;
    public static final ModConfigSpec.BooleanValue REGICIDE_ALLOW_MIRA_SYNERGY;
    public static final ModConfigSpec.BooleanValue REGICIDE_ONE_LOCK_PER_ROUND;

    // Wave 28a: Ballistic Ceramic Armor Pack (5-Plate Deployable Bag + 3D Torso Plate Carrier)
    public static final ModConfigSpec.BooleanValue ARMOR_PACK_ENABLED;
    public static final ModConfigSpec.IntValue ARMOR_PACK_PLATES_PER_BAG;
    public static final ModConfigSpec.DoubleValue ARMOR_PACK_BAG_HP;
    public static final ModConfigSpec.IntValue ARMOR_PACK_EQUIP_TICKS;
    public static final ModConfigSpec.DoubleValue ARMOR_PACK_PLATE_HP;
    public static final ModConfigSpec.DoubleValue ARMOR_PACK_TORSO_REDUCTION;
    public static final ModConfigSpec.BooleanValue ARMOR_PACK_REDUCE_BLEEDING;
    public static final ModConfigSpec.DoubleValue ARMOR_PACK_BLEED_MITIGATION_BLOOD;
    public static final ModConfigSpec.BooleanValue ARMOR_PACK_ALLOW_ENEMIES_PICKUP;
    public static final ModConfigSpec.BooleanValue ARMOR_PACK_ALLOW_OWNER_PICKUP;

    // Wave 28b: Life Siphon Whip
    public static final ModConfigSpec.BooleanValue SIPHON_WHIP_ENABLED;
    public static final ModConfigSpec.DoubleValue SIPHON_WHIP_RANGE;
    public static final ModConfigSpec.DoubleValue SIPHON_WHIP_BASE_DPS;
    public static final ModConfigSpec.DoubleValue SIPHON_WHIP_MAX_DPS;
    public static final ModConfigSpec.IntValue SIPHON_WHIP_RAMP_TICKS;
    public static final ModConfigSpec.DoubleValue SIPHON_WHIP_HEAL_PER_SEC;
    public static final ModConfigSpec.BooleanValue SIPHON_WHIP_REQUIRE_LOS;
    public static final ModConfigSpec.BooleanValue SIPHON_WHIP_PREVENT_ESCAPE;
    public static final ModConfigSpec.DoubleValue SIPHON_WHIP_LEASH_PULL_STRENGTH;
    public static final ModConfigSpec.IntValue SIPHON_WHIP_RELEASE_COOLDOWN_TICKS;
    public static final ModConfigSpec.BooleanValue SIPHON_WHIP_WALL_BREACH_ENABLED;
    public static final ModConfigSpec.IntValue SIPHON_WHIP_MARKED_WALL_LATCH_TICKS;
    public static final ModConfigSpec.DoubleValue SIPHON_WHIP_MAX_BREACH_HARDNESS;
    public static final ModConfigSpec.DoubleValue SIPHON_WHIP_HOLE_RADIUS_BITS;
    public static final ModConfigSpec.IntValue SIPHON_WHIP_MAX_WALL_BLOCKS;
    public static final ModConfigSpec.BooleanValue SIPHON_WHIP_BREACH_BARRICADES;
    public static final ModConfigSpec.BooleanValue SIPHON_WHIP_BREACH_CASTLE;
    public static final ModConfigSpec.BooleanValue SIPHON_WHIP_BREACH_UNCONFIGURED;
    public static final ModConfigSpec.IntValue SIPHON_WHIP_CARVE_INTERVAL_TICKS;

    // Wave 28b: Overclock Relay
    public static final ModConfigSpec.BooleanValue OVERCLOCK_RELAY_ENABLED;
    public static final ModConfigSpec.DoubleValue OVERCLOCK_RELAY_HP;
    public static final ModConfigSpec.DoubleValue OVERCLOCK_RELAY_RANGE;
    public static final ModConfigSpec.BooleanValue OVERCLOCK_RELAY_REQUIRE_LOS;
    public static final ModConfigSpec.BooleanValue OVERCLOCK_RELAY_TEAM_EXCLUSIVE_BEAMS;
    public static final ModConfigSpec.BooleanValue OVERCLOCK_RELAY_ALLOW_OWNER_PICKUP;

    // Wave 28b: Deadeye Visor
    public static final ModConfigSpec.BooleanValue DEADEYE_ENABLED;
    public static final ModConfigSpec.IntValue DEADEYE_LOCK_TICKS;
    public static final ModConfigSpec.DoubleValue DEADEYE_RANGE;
    public static final ModConfigSpec.DoubleValue DEADEYE_CONE_MIN_DOT;
    public static final ModConfigSpec.DoubleValue DEADEYE_LASER_ALPHA;
    public static final ModConfigSpec.DoubleValue DEADEYE_AIM_ASSIST_STRENGTH;
    public static final ModConfigSpec.DoubleValue DEADEYE_MAX_TURN_DEG_PER_TICK;
    public static final ModConfigSpec.ConfigValue<List<? extends String>> DEADEYE_ALLOWED_WEAPONS;

    // Wave 29: Unfinished Score (SCP-012 DEF Gadget + CortexLink Team Filter)
    public static final ModConfigSpec.BooleanValue BAD_COMPOSITION_ENABLED;
    public static final ModConfigSpec.IntValue BAD_COMPOSITION_EXPOSURE_TICKS;
    public static final ModConfigSpec.DoubleValue BAD_COMPOSITION_RANGE;
    public static final ModConfigSpec.DoubleValue BAD_COMPOSITION_DAMAGE_RADIUS;
    public static final ModConfigSpec.DoubleValue BAD_COMPOSITION_DAMAGE_PER_SEC;
    public static final ModConfigSpec.DoubleValue BAD_COMPOSITION_CAMERA_PULL;
    public static final ModConfigSpec.DoubleValue BAD_COMPOSITION_SANITY_DRAIN_PER_SEC;
    public static final ModConfigSpec.BooleanValue BAD_COMPOSITION_ALLOW_OWNER_PICKUP;

    // Wave 29: Wendigo Blood Totem (ATK Folklore Finisher)
    public static final ModConfigSpec.BooleanValue WENDIGO_ENABLED;
    public static final ModConfigSpec.IntValue WENDIGO_DURATION_TICKS;
    public static final ModConfigSpec.IntValue WENDIGO_COOLDOWN_TICKS;
    public static final ModConfigSpec.DoubleValue WENDIGO_RANGE;
    public static final ModConfigSpec.DoubleValue WENDIGO_WOUNDED_HP_THRESHOLD;
    public static final ModConfigSpec.IntValue WENDIGO_TRAIL_LIFETIME_TICKS;
    public static final ModConfigSpec.BooleanValue WENDIGO_BLOODLUST_SPEED;
    public static final ModConfigSpec.BooleanValue WENDIGO_BLOCKED_BY_MUTE;

    // Wave 30: Deadeye Guaranteed Curving Homing Shots
    public static final ModConfigSpec.BooleanValue DEADEYE_CURVE_HOMING_ENABLED;
    public static final ModConfigSpec.BooleanValue DEADEYE_GUARANTEED_HIT;
    public static final ModConfigSpec.IntValue DEADEYE_CURVE_GRACE_TICKS;
    public static final ModConfigSpec.BooleanValue DEADEYE_RESET_LOCK_AFTER_SHOT;

    // Wave 32: The Bad Doctor (Cloaked Biotoxin Trap + 6 Non-Lethal Diseases)
    public static final ModConfigSpec.BooleanValue BAD_DOCTOR_ENABLED;
    public static final ModConfigSpec.IntValue BAD_DOCTOR_MAX_ACTIVE_TRAPS;
    public static final ModConfigSpec.IntValue BAD_DOCTOR_TRAP_ARM_TICKS;
    public static final ModConfigSpec.DoubleValue BAD_DOCTOR_TRAP_TRIGGER_RADIUS;
    public static final ModConfigSpec.DoubleValue BAD_DOCTOR_TRAP_REVEAL_DIST;
    public static final ModConfigSpec.IntValue BAD_DOCTOR_DISEASE_MAX_SECONDS;
    public static final ModConfigSpec.BooleanValue BAD_DOCTOR_ENABLE_COUGH;
    public static final ModConfigSpec.IntValue BAD_DOCTOR_COUGH_MIN_TICKS;
    public static final ModConfigSpec.IntValue BAD_DOCTOR_COUGH_MAX_TICKS;
    public static final ModConfigSpec.BooleanValue BAD_DOCTOR_ENABLE_SENSITIVITY;
    public static final ModConfigSpec.IntValue BAD_DOCTOR_SENS_INTERVAL_TICKS;
    public static final ModConfigSpec.DoubleValue BAD_DOCTOR_SENS_STEP;
    public static final ModConfigSpec.BooleanValue BAD_DOCTOR_ENABLE_MIGRAINE;
    public static final ModConfigSpec.BooleanValue BAD_DOCTOR_ENABLE_WEAKNESS;
    public static final ModConfigSpec.BooleanValue BAD_DOCTOR_ENABLE_DELIRIUM;
    public static final ModConfigSpec.BooleanValue BAD_DOCTOR_ENABLE_FEVER_AURA;
    public static final ModConfigSpec.DoubleValue BAD_DOCTOR_FEVER_CONTAGION_RADIUS;
    public static final ModConfigSpec.IntValue BAD_DOCTOR_FEVER_CONTAGION_TICKS;

    static {
        ModConfigSpec.Builder b = new ModConfigSpec.Builder();

        b.comment("Maverick Exothermic Breaching Torch Settings").push("maverick");
        MAVERICK_ENABLED = b.comment("Enable Maverick's Breaching Torch").define("enabled", true);
        MAVERICK_FUEL_CONSUME_INTERVAL_TICKS = b.comment("Ticks between consuming 1 point of torch fuel durability").defineInRange("fuelConsumeIntervalTicks", 4, 1, 1000000);
        MAVERICK_REACH_BLOCKS = b.comment("Maximum flame cutting reach in blocks").defineInRange("reachBlocks", 2.65, 0.0, 512.0);
        MAVERICK_CARVE_RADIUS_BLOCKS = b.comment("Radius in blocks of each carved Chisels & Bits peek-hole sphere (0.21 ~ 3.4 bits)").defineInRange("carveRadiusBlocks", 0.21, 0.01, 512.0);
        MAVERICK_MAX_PIERCE_DEPTH = b.comment("Maximum penetration depth in blocks when holding the torch on one spot").defineInRange("maxPierceDepth", 1.05, 0.0, 512.0);
        MAVERICK_PIERCE_STEP_PER_TICK = b.comment("How fast the plasma jet advances through a thick wall per burn pulse").defineInRange("pierceStepPerTick", 0.14, 0.01, 512.0);
        MAVERICK_CAN_CUT_REINFORCED = b.comment("Allow Maverick's torch to cut peek-holes through Reinforced Walls").define("canCutReinforcedWalls", true);
        MAVERICK_CAN_CUT_BARRICADES = b.comment("Allow Maverick's torch to cut through Wooden Barricades").define("canCutBarricades", true);
        MAVERICK_CAN_CUT_CASTLE = b.comment("Allow Maverick's torch to cut through Castle Armored Panels").define("canCutCastlePanels", true);
        MAVERICK_NO_CB_FALLBACK_BREAK = b.comment("If Chisels & Bits is NOT installed, break whole blocks after sustained torch contact").define("noChiselFallbackBreak", true);
        MAVERICK_NO_CB_SOFT_TICKS = b.comment("Burn pulses needed to break a soft block when Chisels & Bits is absent").defineInRange("noChiselSoftTicks", 4, 0, 1000000);
        MAVERICK_NO_CB_REINFORCED_TICKS = b.comment("Burn pulses needed to break a reinforced block when Chisels & Bits is absent").defineInRange("noChiselReinforcedTicks", 10, 0, 1000000);
        MAVERICK_ELECTRIFIED_SELF_DAMAGE = b.comment("Shock damage dealt to Maverick when cutting an electrified Bandit wall").defineInRange("electrifiedSelfDamage", 1.5, 0.0, 100000.0);
        MAVERICK_ENTITY_BURN_DAMAGE = b.comment("Close-range flame damage dealt to players/mobs hit by the torch").defineInRange("entityBurnDamage", 2.5, 0.0, 100000.0);
        MAVERICK_ENTITY_BURN_INTERVAL_TICKS = b.comment("Minimum ticks between close-range torch damage ticks").defineInRange("entityBurnIntervalTicks", 6, 1, 1000000);
        MAVERICK_ENTITY_IGNITE_SECONDS = b.comment("Seconds an entity is set on fire when hit by the torch").defineInRange("entityIgniteSeconds", 2.0, 0.0, 100000.0);
        MAVERICK_SOUND_VOLUME = b.comment("Volume of Maverick's stealth blowtorch hiss").defineInRange("soundVolume", 0.32, 0.0, 512.0);
        b.pop();

        b.comment("Ace S.E.L.M.A. Aqua Breacher Settings").push("ace_selma");
        SELMA_ENABLED = b.comment("Enable Ace's S.E.L.M.A. Aqua Breacher").define("enabled", true);
        SELMA_THROW_VELOCITY = b.comment("Throw speed of the S.E.L.M.A. canister").defineInRange("throwVelocity", 1.12, 0.0, 512.0);
        SELMA_HEALTH = b.comment("Hit points of a deployed S.E.L.M.A. canister").defineInRange("health", 10.0, 0.01, 100000.0);
        SELMA_STAGE_TICKS = b.comment("Ticks per hydraulic expansion stage before detonation (64 = 3.2s)").defineInRange("stageDurationTicks", 64, 0, 1000000);
        SELMA_MAX_STAGES = b.comment("Maximum downward cascading breach stages per canister").defineInRange("maxStages", 3, 1, 512);
        SELMA_BREACH_WIDTH_BLOCKS = b.comment("Horizontal width in blocks breached per stage").defineInRange("breachWidthBlocks", 3, 1, 512);
        SELMA_BREACH_DEPTH_BLOCKS = b.comment("Wall depth in blocks breached per stage").defineInRange("breachDepthBlocks", 1, 1, 512);
        SELMA_CAN_BREACH_REINFORCED = b.comment("Allow S.E.L.M.A. to breach Reinforced Walls").define("canBreachReinforcedWalls", true);
        SELMA_CAN_BREACH_SOFT = b.comment("Allow S.E.L.M.A. to breach soft walls").define("canBreachSoftWalls", true);
        SELMA_CAN_BREACH_BARRICADES = b.comment("Allow S.E.L.M.A. to shatter Barricades & Castle Panels").define("canBreachBarricades", true);
        SELMA_BORDER_CARVE_BITS = b.comment("Jagged Chisels & Bits border carve depth around S.E.L.M.A. breaches (0 = disabled)").defineInRange("borderCarveBits", 4.5, 0.0, 512.0);
        SELMA_BLAST_MAX_DAMAGE = b.comment("Maximum explosion damage near a S.E.L.M.A. stage detonation").defineInRange("blastMaxDamage", 9.0, 0.0, 100000.0);
        SELMA_BLAST_DAMAGE_RADIUS = b.comment("Entity blast damage radius around each S.E.L.M.A. stage").defineInRange("blastDamageRadius", 2.1, 0.01, 100000.0);
        SELMA_MUTE_JAMMER_PAUSES = b.comment("Mute Jammers pause S.E.L.M.A. hydration cycles").define("muteJammerPauses", true);
        SELMA_BANDIT_DESTROYS = b.comment("Electrified Bandit walls destroy attached S.E.L.M.A. canisters").define("banditDestroys", true);
        b.pop();

        b.comment("Aruni Surya Laser Gate Settings").push("aruni_surya");
        SURYA_ENABLED = b.comment("Enable Aruni's Surya Laser Gate").define("enabled", true);
        SURYA_ENEMY_BURN_DAMAGE = b.comment("Laser burn damage dealt to enemies passing through (6.0 = 3 hearts)").defineInRange("enemyBurnDamage", 6.0, 0.0, 100000.0);
        SURYA_ENEMY_IGNITE_SECONDS = b.comment("Seconds enemies are ignited when burned by a Surya Gate").defineInRange("enemyIgniteSeconds", 1.5, 0.0, 100000.0);
        SURYA_TRIGGER_COOLDOWN_TICKS = b.comment("Cooldown ticks after triggering before gate can be reactivated (600 = 30s)").defineInRange("triggerCooldownTicks", 600, 0, 1000000);
        SURYA_EARLY_RESET_LOCK_TICKS = b.comment("Ticks remaining in cooldown when shooting/hitting the projector reactivates it early").defineInRange("earlyResetLockTicks", 300, 0, 1000000);
        SURYA_EMP_DISABLE_TICKS = b.comment("Ticks an EMP disables the Surya Gate").defineInRange("empDisableTicks", 300, 0, 1000000);
        SURYA_FRIENDLY_BYPASS_RADIUS = b.comment("Distance in blocks at which friendly operators auto-open the gate").defineInRange("friendlyBypassRadius", 1.65, 0.01, 512.0);
        SURYA_INTERCEPT_PROJECTILES = b.comment("Intercept and destroy enemy projectiles passing through").define("interceptProjectiles", true);
        SURYA_INTERCEPT_DRONES = b.comment("Destroy enemy Recon Drones passing through").define("interceptDrones", true);
        SURYA_INTERCEPT_THROWABLES = b.comment("Destroy thrown Denari/S.E.L.M.A. gadgets passing through").define("interceptThrowableGadgets", true);
        SURYA_ALLOW_OWNER_PICKUP = b.comment("Allow owner to pick up Surya Gate via Shift+Right-Click").define("allowOwnerPickup", true);
        b.pop();

        b.comment("Denari T.R.I.P. Laser Connector Settings").push("denari_trip");
        DENARI_ENABLED = b.comment("Enable Denari's T.R.I.P. Laser Connectors").define("enabled", true);
        DENARI_THROW_VELOCITY = b.comment("Throw speed of Denari connectors").defineInRange("throwVelocity", 1.18, 0.0, 512.0);
        DENARI_HEALTH = b.comment("Hit points of a stuck Denari connector pod").defineInRange("health", 10.0, 0.01, 100000.0);
        DENARI_MAX_LINK_DISTANCE = b.comment("Maximum Line-of-Sight laser link distance in blocks between two connectors").defineInRange("maxLinkDistance", 10.0, 0.0, 512.0);
        DENARI_TRIP_DAMAGE = b.comment("Damage dealt when an enemy crosses a Denari laser beam").defineInRange("tripDamage", 4.0, 0.0, 100000.0);
        DENARI_SLOWNESS_DURATION_TICKS = b.comment("Slowness effect duration in ticks on laser trip (70 = 3.5s)").defineInRange("slownessDurationTicks", 70, 0, 1000000);
        DENARI_SLOWNESS_AMPLIFIER = b.comment("Slowness amplifier on laser trip (2 = Slowness III)").defineInRange("slownessAmplifier", 2, 0, 255);
        DENARI_BEAM_REARM_TICKS = b.comment("Ticks before a tripped laser beam rearms (50 = 2.5s)").defineInRange("beamRearmTicks", 50, 0, 1000000);
        DENARI_ALERT_OWNER_ON_TRIP = b.comment("Send an actionbar alert to the owner when a beam is tripped").define("alertOwnerOnTrip", true);
        DENARI_LINK_WITH_TEAMMATES = b.comment("Allow connectors placed by teammates on the same team to link together").define("linkWithTeammates", true);
        DENARI_ALLOW_OWNER_PICKUP = b.comment("Allow owner to pick up stuck connectors via Shift+Right-Click").define("allowOwnerPickup", true);
        b.pop();

        b.comment("Ammo Siphon Disruptor (Loud, Battery-Free, Strict Line-of-Sight) Settings").push("ammo_siphon");
        SIPHON_ENABLED = b.comment("Enable the placed Ammo Siphon Disruptor").define("enabled", true);
        SIPHON_HEALTH = b.comment("Hit points of a placed Ammo Siphon Disruptor tower").defineInRange("health", 12.0, 0.01, 100000.0);
        SIPHON_RANGE_BLOCKS = b.comment("Maximum Line-of-Sight drain radius in blocks").defineInRange("rangeBlocks", 14.0, 0.01, 512.0);
        SIPHON_DRAIN_INTERVAL_TICKS = b.comment("Ticks between ammo drain pulses (20 = 1.0s)").defineInRange("drainIntervalTicks", 20, 1, 1000000);
        SIPHON_MIN_AMMO_DRAIN = b.comment("Minimum random rounds drained per pulse").defineInRange("minAmmoDrainPerPulse", 1, 0, 512);
        SIPHON_MAX_AMMO_DRAIN = b.comment("Maximum random rounds drained per pulse").defineInRange("maxAmmoDrainPerPulse", 3, 0, 512);
        SIPHON_REQUIRE_LINE_OF_SIGHT = b.comment("Require unobstructed Line-of-Sight from emitter to target").define("requireLineOfSight", true);
        SIPHON_DRAIN_HOTBAR_GUNS = b.comment("Drain ammo from holstered hotbar guns if mainhand has no ammo").define("drainHotbarGuns", true);
        SIPHON_DRAIN_VANILLA_ARROWS = b.comment("Drain vanilla arrows if target carries no modded firearms").define("drainVanillaArrows", true);
        SIPHON_ACOUSTIC_PULSE_INTERVAL_TICKS = b.comment("Ticks between loud acoustic locator pulses (24 = 1.2s)").defineInRange("acousticPulseIntervalTicks", 24, 1, 1000000);
        SIPHON_ACOUSTIC_PULSE_VOLUME = b.comment("Volume of the loud acoustic locator hum").defineInRange("acousticPulseVolume", 1.35, 0.0, 512.0);
        SIPHON_ALLOW_OWNER_PICKUP = b.comment("Allow owner to pick up the disruptor via Shift+Right-Click").define("allowOwnerPickup", true);
        b.pop();

        b.comment("Pocket Dimension (Abyssal Rift) Operator Settings").push("pocket_dimension");
        POCKET_ENABLED = b.comment("Enable the Pocket Dimension Rift ability").define("enabled", true);
        POCKET_RANGE_BLOCKS = b.comment("Maximum line-of-sight pull range in blocks (default 8.0)").defineInRange("rangeBlocks", 8.0, 0.01, 512.0);
        POCKET_DURATION_TICKS = b.comment("Duration in ticks spent inside the Pocket Dimension (400 = 20s)").defineInRange("durationTicks", 400, 0, 1000000);
        POCKET_COOLDOWN_TICKS = b.comment("Ability cooldown in ticks after use (900 = 45s)").defineInRange("cooldownTicks", 900, 0, 1000000);
        POCKET_HUNTER_SPEED_AMPLIFIER = b.comment("Speed effect amplifier for the hunter inside the Pocket Dimension (1 = Speed II, 2 = Speed III)").defineInRange("hunterSpeedAmplifier", 2, 0, 255);
        POCKET_HUNTER_RESISTANCE_AMPLIFIER = b.comment("Resistance effect amplifier for the hunter inside the Pocket Dimension (0 = Resistance I, 1 = Resistance II)").defineInRange("hunterResistanceAmplifier", 1, 0, 255);
        POCKET_ALLOW_MUTE_CANCEL = b.comment("Walking next to an active RF Signal Jammer frees the captive early").define("allowMuteJammerEscape", true);
        POCKET_CLAWS_ENABLED = b.comment("Grant the hunter temporary 3D Abyssal Rift Claws while inside the Pocket Dimension").define("clawsEnabled", true);
        POCKET_CLAWS_DAMAGE = b.comment("Damage dealt per rapid claw slash (9.5 = 4.75 hearts)").defineInRange("clawsDamage", 9.5, 0.0, 100000.0);
        POCKET_CLAWS_IFRAMES_TICKS = b.comment("Target invulnerability ticks after a claw hit (3 = up to ~6.6 hits/sec, vanilla sword is 10)").defineInRange("clawsHitIframesTicks", 3, 0, 1000000);
        POCKET_CLAWS_LUNGE_STRENGTH = b.comment("Short predatory forward lunge speed on Right-Click with the claws (0 = disabled)").defineInRange("clawsLungeStrength", 0.55, 0.0, 512.0);
        b.pop();

        b.comment("Spring Snap Trap (Floor Clamp Trap) Settings").push("snap_trap");
        SNAP_TRAP_ENABLED = b.comment("Enable the Spring Snap Trap floor gadget").define("enabled", true);
        SNAP_TRAP_HP = b.comment("Bullet damage needed to shoot and destroy a Snap Trap").defineInRange("trapHp", 24.0, 0.01, 100000.0);
        SNAP_TRAP_DAMAGE = b.comment("Burst damage dealt when an enemy steps into a Snap Trap (12.0 = 6 hearts)").defineInRange("triggerDamage", 12.0, 0.0, 100000.0);
        SNAP_TRAP_ROOT_TICKS = b.comment("Ticks the trapped enemy is pinned in place (160 = 8s)").defineInRange("rootDurationTicks", 160, 0, 1000000);
        SNAP_TRAP_ALLOW_TEAMMATE_RESCUE = b.comment("Allow teammates to right-click the triggered trap to free a pinned ally early").define("allowTeammateRescue", true);
        SNAP_TRAP_ALLOW_OWNER_PICKUP = b.comment("Allow the owner to pick up an armed Snap Trap via Shift+Right-Click").define("allowOwnerPickup", true);
        b.pop();

        b.comment("Kinetic Stone Disc (Expanding Bulletproof Barrier) Settings").push("kinetic_barrier");
        KINETIC_ENABLED = b.comment("Enable the Kinetic Stone Disc barrier gadget").define("enabled", true);
        KINETIC_THROW_VELOCITY = b.comment("Throw velocity of the Kinetic Stone Disc projectile").defineInRange("throwVelocity", 1.55, 0.0, 512.0);
        KINETIC_RADIUS_BLOCKS = b.comment("Radius in blocks of the expanded circular stone barrier disc").defineInRange("barrierRadiusBlocks", 1.15, 0.01, 512.0);
        KINETIC_MELEE_HITS_TO_BREAK = b.comment("Number of melee punches required to shatter a Kinetic Stone Barrier (default 3)").defineInRange("meleeHitsToBreak", 3, 1, 512);
        KINETIC_EXPLOSIONS_BREAK = b.comment("Allow explosions (Impact Grenades, C4, Breach Charges, etc.) to shatter Kinetic Barriers").define("explosionsBreakBarrier", true);
        b.pop();

        b.comment("Competitive Match Features (Ranked Ban Phase, Live Killfeed & Lifetime Round Stats)").push("competitive");
        BAN_PHASE_ENABLED = b.comment("Enable the Ranked Kit Ban Phase before Round 1").define("banPhaseEnabled", true);
        BAN_PHASE_SECONDS = b.comment("Duration of the Ban Phase in seconds (default 25)").defineInRange("banPhaseSeconds", 25, 0, 1000000);
        BANS_PER_TEAM = b.comment("Maximum number of kits banned per team per match (default 1)").defineInRange("bansPerTeam", 1, 1, 512);
        KILLFEED_ENABLED = b.comment("Show the live top-right tactical killfeed during active match rounds").define("killfeedEnabled", true);
        CAREER_STATS_ENABLED = b.comment("Persist lifetime Kills, Deaths, Assists, Points & Wins earned during match rounds").define("careerStatsEnabled", true);
        SPECTATE_LOCK_ENABLED = b.comment("Lock eliminated players onto living teammates' cameras during active rounds (prevents free-cam ghosting & ping-wheel abuse)").define("spectateLockEnabled", true);
        KILLFEED_Y_OFFSET = b.comment("Extra vertical pixel offset for Breachable's live killfeed below the top roster HUD").defineInRange("killfeedYOffset", 6, 0, 512);
        b.pop();

        b.comment("Psychological Sanity & Combat Stress System (TaCZ Reload Fumbles, Tremors & Input Glitches)").push("sanity");
        SANITY_ENABLED = b.comment("Master toggle for the Sanity system").define("enabled", true);
        SANITY_ACTIVE_OUTSIDE_MATCH = b.comment("Allow Sanity drain and symptoms outside active match rounds (e.g. freeplay / singleplayer testing)").define("activeOutsideMatch", true);
        SANITY_SHOW_HUD = b.comment("Display a compact Sanity percentage indicator above the hotbar").define("showHudIndicator", true);
        SANITY_AUDIO_HALLUCINATIONS = b.comment("Play occasional phantom footsteps, clicks, and heartbeats at low Sanity").define("audioHallucinations", true);
        SANITY_DEAL_DAMAGE_MIN = b.comment("Minimum random Sanity lost when shooting or damaging an enemy").defineInRange("onDealDamageMin", 0.02, 0.0, 1.0);
        SANITY_DEAL_DAMAGE_MAX = b.comment("Maximum random Sanity lost when shooting or damaging an enemy").defineInRange("onDealDamageMax", 0.06, 0.0, 1.0);
        SANITY_TAKE_DAMAGE_MIN = b.comment("Minimum random Sanity lost when taking damage").defineInRange("onTakeDamageMin", 0.04, 0.0, 1.0);
        SANITY_TAKE_DAMAGE_MAX = b.comment("Maximum random Sanity lost when taking damage").defineInRange("onTakeDamageMax", 0.10, 0.0, 1.0);
        SANITY_PASSIVE_REGEN_PER_SECOND = b.comment("Passive Sanity recovery per second (0.0 = stays depleted until round reset)").defineInRange("passiveRegenPerSecond", 0.0, 0.0, 1.0);
        SANITY_TREMOR_THRESHOLD = b.comment("Sanity threshold below which hand tremors and missed-magwell reload fumbles start (default 0.75)").defineInRange("tremorAndFumbleThreshold", 0.75, 0.01, 1.0);
        SANITY_DROP_MAG_THRESHOLD = b.comment("Sanity threshold below which reloads can drop the magazine entirely (default 0.35)").defineInRange("dropMagazineThreshold", 0.35, 0.0, 1.0);
        SANITY_INVERT_THRESHOLD = b.comment("Critical Sanity threshold below which key presses can invert (default 0.25)").defineInRange("keyInvertThreshold", 0.25, 0.0, 1.0);
        SANITY_FUMBLE_CHANCE_MIN = b.comment("Reload fumble probability right below tremorAndFumbleThreshold (0.20 = 20%)").defineInRange("fumbleChanceMin", 0.20, 0.0, 1.0);
        SANITY_FUMBLE_CHANCE_MAX = b.comment("Maximum reload fumble probability at 0.0 Sanity (0.65 = 65%)").defineInRange("fumbleChanceMax", 0.65, 0.0, 1.0);
        SANITY_RELOAD_TREMOR_ENABLED = b.comment("Enable subtle weapon/camera tremor while reloading below tremorAndFumbleThreshold").define("reloadTremorEnabled", true);
        SANITY_TREMOR_INTENSITY = b.comment("Master multiplier for reload tremor strength (scales both hand and camera tremor; 0.0 disables)").defineInRange("tremorIntensity", 1.0, 0.0, 512.0);
        SANITY_RELOAD_HAND_TREMOR_INTENSITY = b.comment("Multiplier for first-person weapon/hand shake during reload (0.0 disables hand shake)").defineInRange("reloadHandTremorIntensity", 1.0, 0.0, 512.0);
        SANITY_RELOAD_CAMERA_TREMOR_INTENSITY = b.comment("Multiplier for camera shake during reload (0.0 disables camera shake)").defineInRange("reloadCameraTremorIntensity", 1.0, 0.0, 512.0);
        SANITY_RELOAD_TREMOR_SPEED = b.comment("Speed/frequency multiplier for reload tremor oscillation (default 1.0)").defineInRange("reloadTremorSpeed", 1.0, 0.05, 512.0);
        SANITY_INVERT_CHANCE_DENOM = b.comment("1-in-N chance per key/mouse press to invert controls at critical Sanity (default 100 -> 1/100)").defineInRange("keyInvertChanceDenominator", 100, 1, 1000000);
        SANITY_INVERT_DURATION_MS = b.comment("Duration in milliseconds of each triggered control inversion glitch").defineInRange("keyInvertDurationMs", 550, 50, 1000000);
        b.pop();

        b.comment("The Psychologist (DEF Operator: Sanity Station & Stealth NeuraLink Intrusion Tablet)").push("psychologist");
        PSYCH_ENABLED = b.comment("Enable The Psychologist's Sanity Station and NeuraLink Intrusion Tablet").define("enabled", true);
        PSYCH_STATION_HP = b.comment("Bullet damage required to shoot and destroy a Sanity Station (default 20.0)").defineInRange("stationHp", 20.0, 0.01, 100000.0);
        PSYCH_STATION_RADIUS = b.comment("Radius in blocks within which a Sanity Station regenerates teammates' Sanity (default 5.5)").defineInRange("stationRadiusBlocks", 5.5, 0.5, 512.0);
        PSYCH_STATION_REGEN_PER_SEC = b.comment("Sanity restored per second while standing near a friendly Sanity Station (default 0.035)").defineInRange("stationRegenPerSecond", 0.035, 0.0, 1.0);
        PSYCH_SINGLE_COOLDOWN_SEC = b.comment("Shared tablet cooldown in seconds after hacking a single enemy target (default 20)").defineInRange("singleTargetCooldownSeconds", 20, 1, 1000000);
        PSYCH_TEAM_COOLDOWN_SEC = b.comment("Shared tablet cooldown in seconds after hacking the entire enemy team (default 55)").defineInRange("teamBreachCooldownSeconds", 55, 1, 1000000);
        PSYCH_SINGLE_SANITY_DROP = b.comment("Stealth Sanity reduction applied by a single-target NeuraLink hack (default 0.30)").defineInRange("singleTargetSanityDrop", 0.30, 0.0, 1.0);
        PSYCH_TEAM_SANITY_DROP = b.comment("Stealth Sanity reduction applied to each enemy by a team-wide NeuraLink breach (default 0.20)").defineInRange("teamBreachSanityDrop", 0.20, 0.0, 1.0);
        PSYCH_SINGLE_TRIP_SEC = b.comment("Hallucination trip duration in seconds for a single-target hack (default 10)").defineInRange("singleTargetTripSeconds", 10, 2, 1000000);
        PSYCH_TEAM_TRIP_SEC = b.comment("Hallucination trip duration in seconds for a team-wide breach (default 8)").defineInRange("teamBreachTripSeconds", 8, 2, 1000000);
        PSYCH_BLOCKED_BY_MUTE = b.comment("Mute Signal Jammers block NeuraLink Tablet transmissions when standing in jammer range").define("blockedByMuteJammer", true);
        PSYCH_FAKE_HUD_ENABLED = b.comment("Trigger stealth fake-HUD mindgame pulses (fake directional hit indicator, fake spotted/scanned banner) during NeuraLink trips").define("fakeHudEnabled", true);
        PSYCH_FAKE_HUD_ON_TEAM_HACK = b.comment("Also allow 1 fake-HUD mindgame pulse during team-wide NeuraLink breaches").define("fakeHudOnTeamHack", true);
        PSYCH_FAKE_HUD_MAX_PULSES = b.comment("Maximum fake-HUD mindgame pulses triggered during a single-target NeuraLink trip (default 2)").defineInRange("fakeHudMaxPulses", 2, 1, 5);
        b.pop();

        b.comment("M99-HE Anti-Materiel Breaching Sniper & Explosive Shells (Wave 14)").push("breach_sniper");
        SNIPER_ENABLED = b.comment("Enable the M99-HE Breaching Sniper Rifle").define("enabled", true);
        SNIPER_MAGAZINE_SIZE = b.comment("Magazine / chamber capacity of the Breaching Sniper (default 1)").defineInRange("magazineSize", 1, 1, 64);
        SNIPER_RELOAD_TICKS = b.comment("Reload duration in ticks (20 ticks = 1 second, default 48 = 2.4s)").defineInRange("reloadDurationTicks", 48, 5, 400);
        SNIPER_FIRE_COOLDOWN_TICKS = b.comment("Minimum delay in ticks between shots when magazineSize > 1 (default 24 = 1.2s)").defineInRange("fireCooldownTicks", 24, 2, 200);
        SNIPER_DIRECT_DAMAGE = b.comment("Direct body hit damage dealt by an Explosive Shell (default 18.0)").defineInRange("directHitDamage", 18.0, 0.5, 500.0);
        SNIPER_HEADSHOT_MULT = b.comment("Headshot damage multiplier for direct hits (default 1.5)").defineInRange("headshotMultiplier", 1.5, 1.0, 10.0);
        SNIPER_SPLASH_DAMAGE = b.comment("Maximum explosive splash damage near impact point (default 5.0)").defineInRange("splashDamage", 5.0, 0.0, 200.0);
        SNIPER_SPLASH_RADIUS = b.comment("Explosive splash damage radius in blocks (default 2.2)").defineInRange("splashRadius", 2.2, 0.0, 32.0);
        SNIPER_BREACH_RADIUS = b.comment("Soft-wall breach radius in blocks (default 1.45)").defineInRange("breachRadius", 1.45, 0.0, 16.0);
        SNIPER_BREACH_PENETRATION = b.comment("Material hardness penetration level for soft-wall breaching (default 3.2)").defineInRange("breachPenetration", 3.2, 0.0, 100.0);
        SNIPER_MAX_RANGE = b.comment("Maximum hitscan range in blocks (default 120.0)").defineInRange("maxRangeBlocks", 120.0, 10.0, 512.0);
        SNIPER_DESTROY_BARRICADES = b.comment("Explosive shells shatter wooden barricades on impact").define("destroyBarricades", true);
        SNIPER_DESTROY_CASTLE = b.comment("Explosive shells shatter armored Castle barricades on impact").define("destroyCastleBarricades", true);
        SNIPER_DESTROY_GADGETS = b.comment("Explosive shells destroy nearby tactical gadgets on impact").define("destroyGadgets", true);
        SNIPER_DESTROY_BEHIND_REINFORCED = b.comment("Hitting a reinforced wall still destroys Bandit/Mute/etc. gadgets directly behind it (Kali-style)").define("destroyGadgetsBehindReinforcedWall", true);
        SNIPER_SCOPE_FOV_MULT = b.comment("Scope zoom FOV multiplier while holding right-click (smaller = higher zoom, default 0.26)").defineInRange("scopeZoomFovMultiplier", 0.26, 0.08, 0.85);
        SNIPER_THERMAL_ENABLED = b.comment("Allow toggling Thermal heat-signature vision inside the sniper scope with [V]").define("thermalScopeEnabled", true);
        SNIPER_THERMAL_RANGE = b.comment("Maximum distance in blocks for Thermal Scope heat signatures (default 64.0)").defineInRange("thermalRangeBlocks", 64.0, 8.0, 256.0);
        SNIPER_THERMAL_THROUGH_WALLS = b.comment("If false (default), thermal signatures require line-of-sight (including glass & Chisel holes)").define("thermalThroughWalls", false);
        SNIPER_SCOPE_SWAY = b.comment("Breathing sway intensity multiplier while scoped (0.0 disables, default 1.0)").defineInRange("scopeSwayIntensity", 1.0, 0.0, 10.0);
        SNIPER_TRACER_PARTICLES = b.comment("Spawn visible tracer smoke particles along the shell trajectory").define("tracerParticlesEnabled", true);
        SNIPER_RECOIL_MULT = b.comment("Camera and hand recoil kick multiplier when firing the Breaching Sniper (0.0 disables, default 1.0)").defineInRange("recoilKickMultiplier", 1.0, 0.0, 10.0);
        SNIPER_THERMAL_DEFAULT_ON = b.comment("Start with Thermal Scope enabled by default when entering a match/world").define("thermalDefaultOn", false);
        b.pop();

        b.comment("Spectator HUD: Live Inventory, Held Weapon & Ammo Display (Wave 14)").push("spectator_hud");
        SPECTATOR_HUD_ENABLED = b.comment("Enable the R6-style Spectator HUD showing target inventory, weapon & ammo").define("enabled", true);
        SPECTATOR_HUD_SHOW_HOTBAR = b.comment("Display the spectated player's 9-slot hotbar").define("showHotbar", true);
        SPECTATOR_HUD_SHOW_OFFHAND = b.comment("Display the spectated player's offhand item slot").define("showOffhand", true);
        SPECTATOR_HUD_SHOW_WEAPON_AMMO = b.comment("Display the spectated player's held weapon name and live ammo readout").define("showWeaponAndAmmo", true);
        SPECTATOR_HUD_SHOW_HEALTH = b.comment("Display the spectated player's health bar and numeric HP").define("showHealthBar", true);
        SPECTATOR_HUD_SYNC_INTERVAL_TICKS = b.comment("How often (in ticks) spectator HUD telemetry syncs to observing players (default 4)").defineInRange("syncIntervalTicks", 4, 1, 20);
        b.pop();

        b.comment("Tactical Scanner Rework: Passive Slow Team Healing While Scanning (Wave 14)").push("tactical_scanner_rework");
        SCANNER_HEAL_ENABLED = b.comment("Enable slow healing of nearby teammates while actively using the Tactical Scanner").define("healEnabled", true);
        SCANNER_HEAL_RADIUS = b.comment("Radius in blocks within which teammates are healed while scanning (default 5.5)").defineInRange("healRadiusBlocks", 5.5, 0.5, 64.0);
        SCANNER_HEAL_PER_SECOND = b.comment("Health restored per second to nearby teammates while scanning (default 0.5)").defineInRange("healAmountPerSecond", 0.5, 0.0, 20.0);
        SCANNER_HEAL_MSG_ENABLED = b.comment("Show atmospheric actionbar message to healed teammates ('You feel warm currents...')").define("healMessageEnabled", true);
        SCANNER_HEAL_MSG_COOLDOWN_SEC = b.comment("Minimum seconds between heal actionbar messages per player (default 6)").defineInRange("healMessageCooldownSeconds", 6, 1, 120);
        SCANNER_HEAL_PARTICLES = b.comment("Spawn subtle warm healing particles on healed teammates").define("healParticlesEnabled", true);
        SCANNER_HEAL_WHILE_JAMMED = b.comment("Allow scanner healing to continue even while standing inside a Mute jammer").define("healWhileJammed", false);
        b.pop();

        b.comment("Map Selection Phase: R6 Map Ban or Map Voting (Wave 15)").push("map_selection");
        MAP_SELECT_ENABLED = b.comment("Enable interactive Map Selection before the match (or each round) when multiple playable arenas exist").define("enabled", true);
        MAP_SELECT_MODE = b.comment("Selection mode: BAN (R6-style: teams ban maps until 1 remains) or VOTE (highest votes wins)").define("mode", "BAN");
        MAP_SELECT_SECONDS = b.comment("Duration of the Map Selection phase in seconds (default 15)").defineInRange("phaseSeconds", 15, 3, 300);
        MAP_SELECT_CANDIDATES = b.comment("Number of random playable arenas presented per Map Selection (default 3)").defineInRange("candidateCount", 3, 2, 10);
        MAP_SELECT_EVERY_ROUND = b.comment("If false (default), map is chosen once at match start; if true, players pick a map before every round").define("everyRound", false);
        MAP_SELECT_MIN_ARENAS = b.comment("Minimum number of playable arenas required to trigger Map Selection (default 2)").defineInRange("minPlayableArenas", 2, 2, 32);
        b.pop();

        b.comment("R6-Style Tactical Leaning with Q / E (Wave 15)").push("tactical_lean");
        LEAN_ENABLED = b.comment("Enable Q/E corner leaning with camera peek, 3rd-person body tilt & corner projectile shift").define("enabled", true);
        LEAN_TOGGLE_MODE = b.comment("If true (default), Q/E toggles lean on/off; if false, hold Q/E to stay leaned").define("toggleMode", true);
        LEAN_ONLY_WITH_WEAPON = b.comment("Only intercept Q/E for leaning while holding a firearm/bow (keeps Q drop & E inventory normal for blocks)").define("onlyWhenHoldingWeapon", true);
        LEAN_CANCEL_ON_SPRINT = b.comment("Automatically straighten back to center when starting to sprint").define("cancelOnSprint", true);
        LEAN_CANCEL_ON_RELOAD = b.comment("Automatically cancel leaning and block re-leaning while reloading TaCZ guns or the Breaching Sniper").define("cancelOnReload", true);
        LEAN_MAX_OFFSET_BLOCKS = b.comment("Maximum lateral camera/peek offset in blocks (default 0.42)").defineInRange("maxOffsetBlocks", 0.42, 0.05, 0.85);
        LEAN_MAX_ROLL_DEGREES = b.comment("Maximum first-person camera roll tilt in degrees (default 13.5)").defineInRange("maxRollDegrees", 13.5, 0.0, 35.0);
        LEAN_HEAD_DROP_BLOCKS = b.comment("Slight downward eye drop in blocks when fully leaned (default 0.08)").defineInRange("headPeekDropBlocks", 0.08, 0.0, 0.35);
        LEAN_SPEED = b.comment("Smooth interpolation speed for entering/exiting a lean (default 12.0)").defineInRange("leanSpeed", 12.0, 2.0, 40.0);
        LEAN_SHIFT_PROJECTILES = b.comment("Shift fired TaCZ bullets and Breach Sniper shots to the leaned peek position so you shoot around corners").define("shiftProjectiles", true);
        LEAN_SHOW_HUD_INDICATOR = b.comment("Show subtle cyan lean direction chevron near crosshair while leaning").define("showHudIndicator", true);
        LEAN_SHIFT_HITBOX = b.comment("Legacy option: shift Vanilla collision AABB while leaning (disabled automatically when dynamic_hitboxes is enabled to prevent ledge slow-fall glitches)").define("shiftHitbox", false);
        b.pop();

        b.comment("Operator Weapon Selection & Dynamic TaCZ Attachment Modding (Wave 15)").push("weapon_modding");
        WEAPON_MOD_ENABLED = b.comment("Enable Primary/Secondary weapon selection and automatic TaCZ attachment customization").define("enabled", true);
        WEAPON_MOD_AUTO_AMMO = b.comment("Automatically grant matching ammo magazines for chosen Primary/Secondary weapons on round start").define("autoGrantAmmo", true);
        WEAPON_MOD_PRIMARY_MAGS = b.comment("Reserve magazines granted automatically for the chosen Primary weapon (default 4)").defineInRange("primaryAmmoMagazines", 4, 0, 32);
        WEAPON_MOD_SECONDARY_MAGS = b.comment("Reserve magazines granted automatically for the chosen Secondary weapon (default 3)").defineInRange("secondaryAmmoMagazines", 3, 0, 32);
        WEAPON_MOD_ALLOW_IN_LOBBY = b.comment("Allow non-admin players to Test-Equip their customized kit while in Lobby").define("allowInLobby", true);
        WEAPON_MOD_BLACKLIST = b.comment("List of TaCZ attachment IDs disallowed in the modding UI (e.g. tacz:scope_standard_8x)").defineListAllowEmpty("blacklistedAttachments", List.of(), () -> "tacz:scope_standard_8x", o -> o instanceof String);
        WEAPON_MOD_DISABLED_SLOTS = b.comment("List of TaCZ attachment slot types completely disabled in weapon modding (valid: SCOPE, MUZZLE, GRIP, STOCK, EXTENDED_MAG, LASER; default hides EXTENDED_MAG)").defineListAllowEmpty("disabledSlots", List.of("EXTENDED_MAG"), () -> "EXTENDED_MAG", o -> o instanceof String);
        b.pop();

        b.comment("R6 Tactical Round Inventory: Non-Mandatory Compact Slots, Hidden Ammo & Dynamic Defuser Slot (Wave 16)").push("tactical_inventory");
        TACTICAL_INV_ENABLED = b.comment("Replace default hotbar/inventory during active rounds (PREP/ACTION/PLANTED) with compact R6 tactical slots").define("enabled", true);
        TACTICAL_INV_BLOCK_INVENTORY = b.comment("Block opening the default E inventory screen during active combat rounds").define("blockInventoryScreen", true);
        TACTICAL_INV_BLOCK_DROP = b.comment("Prevent tossing weapons & gadgets with Q during active combat rounds").define("blockItemDrop", true);
        TACTICAL_INV_ALLOW_DROP_DEFUSER = b.comment("Allow Attackers to drop the Defuser with Q so teammates can pick it up").define("allowDropDefuser", true);
        TACTICAL_INV_BLOCK_OFFHAND_SWAP = b.comment("Block F offhand swapping during active combat rounds").define("blockOffhandSwap", true);
        TACTICAL_INV_HIDE_MATCH_TABLET = b.comment("Keep the Match Tablet out of the tactical hotbar during combat rounds (use [M] keybind or /breach menu instead)").define("hideMatchTabletInRound", true);
        TACTICAL_INV_AUTO_DEF_TOOLS = b.comment("Automatically fill empty Defender Role slots (R1/R2) with standard Wooden Barricades & Reinforcements on round start").define("autoGrantDefenderTools", true);
        TACTICAL_INV_DEF_BARRICADES = b.comment("Default Wooden Barricades auto-granted to Defenders if Role 1 is empty (default 4, set 0 to disable)").defineInRange("defenderBarricades", 4, 0, 16);
        TACTICAL_INV_DEF_REINFORCEMENTS = b.comment("Default Wall Reinforcements auto-granted to Defenders if Role 2 is empty (default 2, set 0 to disable)").defineInRange("defenderReinforcements", 2, 0, 16);
        TACTICAL_INV_AUTO_DEF_CAM_CONTROLLER = b.comment("Automatically grant Defenders a Cam Controller in dedicated Slot 8 (CAM) if Slot 8 is empty, so they can access Default Cams without wasting a utility slot").define("autoDefCamController", true);
        TACTICAL_INV_HIDE_VANILLA_STATUS = b.comment("Hide vanilla / OverflowingBars / AppleSkin HP, Armor, Toughness, Hunger and XP bars during active rounds").define("hideVanillaStatusBars", true);
        TACTICAL_INV_SHOW_FALLBACK_VITALS = b.comment("When no external health mod (e.g. medsystem, firstaid) is installed, render a compact R6 vitals HUD in the bottom-left corner").define("showFallbackVitalsWithoutHealthMod", true);
        TACTICAL_INV_SHOW_FALLBACK_HUNGER = b.comment("Include a compact hunger bar in the fallback vitals HUD (only when no external health mod is loaded)").define("showFallbackHunger", false);
        TACTICAL_INV_HEALTH_MOD_IDS = b.comment("Mod IDs treated as external health HUD mods; if any is loaded, the fallback vitals HUD stays hidden").defineListAllowEmpty("healthModIds", List.of("medsystem", "firstaid", "legendarysurvivaloverhaul"), () -> "medsystem", o -> o instanceof String);
        TACTICAL_INV_HUD_SCALE = b.comment("Scale factor for the compact R6 tactical hotbar and fallback vitals HUD (default 0.72, range 0.45..1.25)").defineInRange("hudScale", 0.72, 0.45, 1.25);
        b.pop();

        b.comment("Mozzie Pest Launcher: Drone Hijacking Spider-Bots (Wave 17)").push("mozzie_pest");
        PEST_ENABLED = b.comment("Enable Mozzie's Pest Launcher for hijacking enemy Recon & Demolition drones").define("enabled", true);
        PEST_CAPTURE_RADIUS = b.comment("Radius in blocks within which an anchored Pest captures an enemy drone (default 2.2)").defineInRange("captureRadiusBlocks", 2.2, 0.5, 12.0);
        PEST_WARNING_RADIUS = b.comment("Distance in blocks at which enemy drone pilots receive a 'Pest Nearby' HUD warning (default 5.5)").defineInRange("warningRadiusBlocks", 5.5, 1.0, 24.0);
        PEST_MAX_PER_PLAYER = b.comment("Maximum active deployed Pests per player (default 3)").defineInRange("maxActivePerPlayer", 3, 1, 16);
        PEST_HEALTH = b.comment("Damage needed to shoot and destroy a deployed Pest Bot (default 2.0)").defineInRange("pestHp", 2.0, 0.1, 1000.0);
        PEST_HACK_DEMO_DRONES = b.comment("Allow Pests to hijack unarmed Demolition Drones (pauses their drive timer until piloted by Defense)").define("hackDemoDrones", true);
        PEST_ALLOW_PICKUP = b.comment("Allow the owner to right-click a deployed Pest Bot to pick it back up").define("allowOwnerPickup", true);
        b.pop();

        b.comment("Jackal Eyenox Footprint Scanner: Hold [G] to Reveal Kit & Pin Static Location (Wave 17)").push("jackal_scan");
        JACKAL_SCAN_ENABLED = b.comment("Allow scanning enemy footprints with [G] while the Footprint Visor is active").define("enabled", true);
        JACKAL_SCAN_RANGE = b.comment("Maximum distance in blocks from which a footprint can be scanned (default 4.5)").defineInRange("scanRangeBlocks", 4.5, 1.5, 16.0);
        JACKAL_SCAN_HOLD_TICKS = b.comment("Ticks to hold [G] on a footprint to complete the scan (default 30 = 1.5 seconds)").defineInRange("scanHoldTicks", 30, 5, 200);
        JACKAL_SCAN_MARKER_SECONDS = b.comment("How many seconds the static 3D location marker remains visible to your team (default 10)").defineInRange("markerDurationSeconds", 10, 2, 60);
        JACKAL_SCAN_MAX_USES = b.comment("Maximum footprint scans allowed per player per round (default 3, 0 = unlimited)").defineInRange("maxScansPerRound", 3, 0, 50);
        JACKAL_SCAN_COOLDOWN_SEC = b.comment("Cooldown in seconds between footprint scans (default 5)").defineInRange("scanCooldownSeconds", 5, 0, 120);
        JACKAL_SCAN_NOTIFY_TARGET = b.comment("Notify the scanned enemy on their actionbar when their location is pinged").define("notifyScannedTarget", true);
        JACKAL_SCAN_BLOCKED_BY_SILENT_STEP = b.comment("Caveira counter: if the target has Silent Step active at scan completion, the scan is evaded").define("blockedBySilentStep", true);
        b.pop();

        b.comment("R6-Style Bomb Site Pairs & Defender Site Selection (Wave 18)").push("site_pairs");
        SITE_PAIR_LOCK_ON_WIN = b.comment("Lock a Bomb Site Pair after Defenders win a round on it until Side Swap or all sites are won (classic R6 Ranked rule)").define("lockSitePairAfterDefWin", true);
        SITE_PAIR_ANNOUNCE_TO_DEF = b.comment("Announce the winning voted Site Pair to Defenders at the start of Prep Phase").define("announceChosenSiteToDefenders", true);
        SITE_PAIR_GLOBAL_MODE = b.comment("Global override for Bomb Site system: ARENA (default, uses each arena's Admin-tab toggle), PAIRS (force Site Pairs everywhere), or LEGACY (force Legacy Sites everywhere)").define("siteSystemMode", "ARENA");
        b.pop();

        b.comment("Deimos (ATK Operator — DeathMARK Live 1v1 Tracker, Wave 18)").push("deimos");
        DEIMOS_ENABLED = b.comment("Enable Deimos's DeathMARK Tracker gadget").define("enabled", true);
        DEIMOS_REQUIRE_IDENTIFIED = b.comment("During matches, Deimos can only track enemies who have already been identified on the roster (authentic R6 rule)").define("requireIdentifiedTarget", true);
        DEIMOS_DEPLOY_DELAY_TICKS = b.comment("Countdown ticks while the DeathMARK probe deploys before live tracking activates (default 60 = 3.0s)").defineInRange("deployDelayTicks", 60, 10, 200);
        DEIMOS_DURATION_SECONDS = b.comment("Duration of the active live 1v1 DeathMARK hunt in seconds (default 20)").defineInRange("huntDurationSeconds", 20, 4, 120);
        DEIMOS_COOLDOWN_SECONDS = b.comment("Cooldown in seconds after a DeathMARK hunt ends before another can start (default 6)").defineInRange("cooldownSeconds", 6, 1, 120);
        DEIMOS_VICTIM_PING_INTERVAL_TICKS = b.comment("How often (in ticks) the hunted Defender receives a counter-ping of Deimos's location (default 40 = 2.0s)").defineInRange("victimCounterPingIntervalTicks", 40, 10, 200);
        DEIMOS_SECONDARY_ONLY = b.comment("Authentic R6 restriction: switch Deimos to his Secondary weapon (slot 1) during DeathMARK; pulling Primary cancels the hunt").define("secondaryOnlyWhileTracking", true);
        DEIMOS_BLOCKED_BY_MUTE = b.comment("Mute Signal Jammers freeze/disrupt DeathMARK tracking while inside jammer range").define("blockedByMuteJammer", true);
        b.pop();

        b.comment("Accurate 7-Limb Dynamic Player Hitboxes: TaCZ Prone, Q/E Leaning & Optional MedSystem Sync (Wave 19)").push("dynamic_hitboxes");
        DYN_HITBOX_ENABLED = b.comment("Enable accurate 7-limb player hitboxes for Standing, Crouching, Prone (SWIMMING), and Q/E Leaning without shifting Vanilla's collision box").define("enabled", true);
        DYN_HITBOX_FIX_TACZ = b.comment("Raycast TaCZ bullets directly against the 7 dynamic limb hitboxes (fixes prone headshots & leaning hits both with and without MedSystem)").define("fixTaczHitDetection", true);
        DYN_HITBOX_SYNC_MEDSYSTEM = b.comment("Automatically tilt MedSystem's 7 limb hitboxes during Q/E leaning and lift laying/prone boxes to match the rendered player model (ignored if MedSystem is not installed)").define("syncMedSystemLimbs", true);
        DYN_HITBOX_PRONE_Y_OFFSET = b.comment("Vertical lift in blocks applied to prone/laying limb boxes so they align with the rendered prone body at Y=0.30 instead of sinking into the floor (default 0.20)").defineInRange("proneHitboxYOffset", 0.20, -0.30, 0.50);
        DYN_HITBOX_RAY_TOLERANCE = b.comment("Small inflation margin in blocks on limb boxes during projectile raycasts for crisp hit registration (default 0.03)").defineInRange("raycastToleranceBlocks", 0.03, 0.0, 0.25);
        b.pop();

        b.comment("Arena Default Cams: Map Security Cameras spawned automatically for Defense each round (Wave 20)").push("default_cams");
        DEFAULT_CAMS_ENABLED = b.comment("Spawn configured Arena Default Cams automatically at the start of every round").define("enabled", true);
        DEFAULT_CAM_HP = b.comment("Health of a map Default Cam (default 2.0 = 1 bullet to destroy)").defineInRange("defaultCamHp", 2.0, 0.1, 100.0);
        DEFAULT_CAM_PREVIEW_ON_ADD = b.comment("Immediately spawn a live preview camera when an Admin adds a Default Cam in the arena").define("spawnPreviewOnAdd", true);
        b.pop();

        b.comment("Tactical Floor Radar: 2D Rotating Floorplan Radar & Precision Scan (Wave 20)").push("tactical_radar");
        RADAR_ENABLED = b.comment("Enable the Tactical Floor Radar gadget").define("enabled", true);
        RADAR_RANGE = b.comment("Radar scan radius in blocks (default 18.0)").defineInRange("rangeBlocks", 18.0, 6.0, 48.0);
        RADAR_FLOOR_TOLERANCE_Y = b.comment("Vertical height difference in blocks considered on the same floor (default 3.5)").defineInRange("floorToleranceY", 3.5, 1.5, 16.0);
        RADAR_PRECISION_DURATION_SEC = b.comment("Duration of Precision Mode (exact enemy blips & look cones) in seconds (default 6)").defineInRange("precisionDurationSeconds", 6, 2, 30);
        RADAR_PRECISION_COOLDOWN_SEC = b.comment("Cooldown in seconds after Precision Mode ends before it can be triggered again (default 14)").defineInRange("precisionCooldownSeconds", 14, 2, 120);
        RADAR_DETECT_CAMERAS = b.comment("Passively display enemy Default Cams, Sticky Cams, hacked drones & remote shells on the radar").define("detectCameras", true);
        RADAR_NOTIFY_TARGETS = b.comment("Notify enemies scanned during Precision Mode with 'You have been spotted by <KitName>!'").define("notifySpottedTargets", true);
        RADAR_BLOCKED_BY_MUTE = b.comment("Signal Jammers disrupt the Tactical Floor Radar screen with static").define("blockedBySignalJammer", true);
        RADAR_BLOCKED_BY_SILENT_STEP = b.comment("Stealth counter: enemies using Silent Step are invisible to the Tactical Floor Radar").define("blockedBySilentStep", true);
        RADAR_AUDIBLE_HUM = b.comment("Emit a faint sonar hum while actively holding the Tactical Floor Radar").define("audibleHum", true);
        RADAR_HUD_SCALE = b.comment("Scale factor for the 2D Tactical Floor Radar HUD overlay (default 1.0, range 0.65..1.45)").defineInRange("hudScale", 1.0, 0.65, 1.45);
        RADAR_HIDE_SCOREBOARD_SIDEBAR = b.comment("Automatically hide the right-side Vanilla scoreboard sidebar while holding the Tactical Floor Radar so it never overlaps").define("hideScoreboardSidebar", true);
        b.pop();

        b.comment("Seismic Motion Scanner: Map-wide Movement Detection Pulse with Countdown & Jammer Counterplay (Wave 21)").push("motion_scanner");
        MOTION_SCAN_ENABLED = b.comment("Enable the Seismic Motion Scanner gadget").define("enabled", true);
        MOTION_SCAN_WARNING_TICKS = b.comment("Countdown warning duration in ticks before the active scan wave starts (default 30 = 1.5s)").defineInRange("warningCountdownTicks", 30, 10, 160);
        MOTION_SCAN_ACTIVE_TICKS = b.comment("Duration of the active movement-detection wave in ticks (default 50 = 2.5s)").defineInRange("activeWaveTicks", 50, 10, 200);
        MOTION_SCAN_COOLDOWN_SEC = b.comment("Cooldown in seconds after a seismic scan finishes before triggering another (default 12)").defineInRange("cooldownSeconds", 12, 2, 120);
        MOTION_SCAN_PING_REFRESH_TICKS = b.comment("Interval in ticks between pulsing 3D position refreshes while an enemy keeps moving (default 9 = 0.45s)").defineInRange("pingRefreshTicks", 9, 2, 40);
        MOTION_SCAN_MARKER_TICKS = b.comment("How long each 3D motion-ping marker remains visible after the enemy stops moving (default 45 = 2.25s)").defineInRange("markerDurationTicks", 45, 10, 200);
        MOTION_SCAN_MOVE_THRESHOLD = b.comment("Minimum horizontal movement per 2 ticks (in blocks) required to trigger detection (default 0.06; looking/leaning in place does not trigger)").defineInRange("movementThresholdBlocks", 0.06, 0.01, 0.50);
        MOTION_SCAN_APPLY_GLOW = b.comment("Apply a brief outline glow effect to enemies caught moving during the scan wave").define("applyBriefGlow", true);
        MOTION_SCAN_BLOCKED_BY_JAMMER = b.comment("Signal Jammers shield defenders inside their radius so they can move freely during a seismic scan").define("blockedBySignalJammer", true);
        MOTION_SCAN_NOTIFY_TARGETS = b.comment("Notify detected enemies when their movement is caught during the seismic wave").define("notifySpottedTargets", true);
        b.pop();

        b.comment("Remote Override Drone: Mobile Hacking Drone that converts enemy cameras/traps/lasers or overloads jammers & batteries (Wave 23)").push("override_drone");
        OVERRIDE_DRONE_ENABLED = b.comment("Enable the Remote Override Drone gadget").define("enabled", true);
        OVERRIDE_DRONE_CHARGES = b.comment("Number of electronic override charges per deployed Override Drone (default 3)").defineInRange("chargesPerDrone", 3, 1, 16);
        OVERRIDE_DRONE_RANGE = b.comment("Maximum line-of-sight range in blocks for firing an override pulse (default 10.0)").defineInRange("hackRangeBlocks", 10.0, 2.0, 32.0);
        OVERRIDE_DRONE_COOLDOWN_TICKS = b.comment("Cooldown in ticks between override pulses (default 40 = 2.0s)").defineInRange("hackCooldownTicks", 40, 5, 200);
        OVERRIDE_DRONE_HEALTH = b.comment("Health of a deployed Override Drone (default 4.0)").defineInRange("droneHealth", 4.0, 0.5, 100.0);
        OVERRIDE_DRONE_MAX_PER_PLAYER = b.comment("Maximum active deployed Override Drones per player (default 2)").defineInRange("maxActivePerPlayer", 2, 1, 8);
        OVERRIDE_DRONE_RETURN_ON_PICKUP = b.comment("Return the Override Drone item when the owner Shift+Right-Clicks to pick it up").define("returnOnPickup", true);
        OVERRIDE_DRONE_NOTIFY_VICTIM = b.comment("Notify the previous owner on their actionbar when one of their gadgets is overridden or overloaded").define("notifyVictimOwner", true);
        b.pop();

        b.comment("Bomb Site Discovery & Persistent 3D Objective Markers (Wave 24)").push("bomb_discovery");
        BOMB_DISCOVERY_ENABLED = b.comment("Require Attackers to locate at least one active Bomb Site (via Drone or sightline) before revealing A/B markers").define("enabled", true);
        BOMB_DISCOVERY_DRONE_RANGE = b.comment("Maximum line-of-sight distance in blocks for an Attacker drone to discover a Bomb Site (default 22.0)").defineInRange("droneSpotRangeBlocks", 22.0, 4.0, 64.0);
        BOMB_DISCOVERY_PLAYER_RANGE = b.comment("Maximum line-of-sight distance in blocks for an Attacker on foot to discover a Bomb Site (default 20.0)").defineInRange("playerSpotRangeBlocks", 20.0, 4.0, 64.0);
        BOMB_DISCOVERY_SHOW_MARKERS = b.comment("Render compact 3D A/B objective diamonds in the center of active Bomb Sites (immediately for DEF, after discovery for ATK)").define("show3DSiteMarkers", true);
        BOMB_DISCOVERY_MARKER_SCALE = b.comment("Visual scale of the 3D Bomb Site A/B markers (default 0.50 = 1/4 area / half width & height; range 0.20..1.50)").defineInRange("siteMarkerScale", 0.50, 0.20, 1.50);
        b.pop();

        b.comment("Bundled Breachable TaCZ Gunpack Addon (Wave 24)").push("tacz_addon");
        TACZ_BUNDLED_PACK_AUTO_INSTALL = b.comment("Automatically install and keep <instance>/tacz/breachable_tacz_addon.zip synced on startup after TaCZ initializes").define("autoInstallBundledPack", true);
        b.pop();

        b.comment("Electroclaw (Throwable Remote Electrification Gadget for Walls, Hatches, Shields & Wire — Wave 25)").push("electro_claw");
        ELECTRO_CLAW_ENABLED = b.comment("Enable the Electroclaw throwable electrification gadget").define("enabled", true);
        ELECTRO_CLAW_THROW_VELOCITY = b.comment("Throw speed of the Electroclaw (default 1.35)").defineInRange("throwVelocity", 1.35, 0.2, 6.0);
        ELECTRO_CLAW_ARM_TICKS = b.comment("Charge-up delay in ticks after sticking before electrifying nearby metal surfaces (default 60 = 3.0s)").defineInRange("armDelayTicks", 60, 1, 400);
        ELECTRO_CLAW_RADIUS_BLOCKS = b.comment("3D spherical radius in blocks around the claw that electrifies reinforcements, hatches, shields & wire (default 2.85)").defineInRange("electrifyRadiusBlocks", 2.85, 0.75, 16.0);
        ELECTRO_CLAW_HEALTH = b.comment("Hitpoints of a stuck Electroclaw (default 8.0 = destroyed by 1-2 bullets or melee)").defineInRange("health", 8.0, 1.0, 200.0);
        ELECTRO_CLAW_SHOCK_DAMAGE = b.comment("Shock damage dealt to enemies touching an Electroclaw-powered surface (default 2.0)").defineInRange("shockDamage", 2.0, 0.0, 40.0);
        ELECTRO_CLAW_SHOCK_INTERVAL_TICKS = b.comment("Minimum ticks between electric shocks on the same target (default 16 = 0.8s)").defineInRange("shockIntervalTicks", 16, 4, 200);
        ELECTRO_CLAW_FRIENDLY_FIRE = b.comment("If false, defenders on the claw's team are not shocked by their own electrified surfaces").define("friendlyFire", false);
        ELECTRO_CLAW_ALLOW_OWNER_PICKUP = b.comment("Allow the owner (Shift + Right-Click) to pick up and redeploy their Electroclaw").define("allowOwnerPickup", true);
        ELECTRO_CLAW_ELECTRIFY_SHIELDS = b.comment("Allow Electroclaws to electrify Deployable Shields in radius").define("electrifyShields", true);
        ELECTRO_CLAW_ELECTRIFY_WIRE = b.comment("Allow Electroclaws to electrify Razor Wire clusters in radius").define("electrifyWire", true);
        ELECTRO_CLAW_ELECTRIFY_CASTLE = b.comment("Allow Electroclaws to electrify Armored Castle Barricades in radius").define("electrifyCastle", true);
        b.pop();

        b.comment("Chess King Kit (King's Crown 3D Helmet + Checkmate Rule + Grandmaster Command Console — Wave 26)").push("king_kit");
        KING_KIT_ENABLED = b.comment("Enable King's Crown & Grandmaster Command Console mechanics").define("enabled", true);
        KING_CHECKMATE_ON_DEATH = b.comment("If true, eliminating a team's King (wearing/carrying King's Crown) immediately ends the match round by Checkmate!").define("checkmateOnKingDeath", true);
        KING_REQUIRE_CROWN_FOR_COMMANDS = b.comment("If true, only a player wearing the King's Crown can activate Grandmaster Console commands (default false = works standalone too, Crown gives synergy bonus)").define("requireCrownForCommands", false);
        KING_COMMAND_COOLDOWN_TICKS = b.comment("Base cooldown in ticks between Grandmaster Console commands (default 600 = 30s)").defineInRange("commandCooldownTicks", 600, 40, 6000);
        KING_CROWN_COOLDOWN_REDUCTION = b.comment("Cooldown reduction fraction while wearing King's Crown (default 0.25 = -25% cooldown)").defineInRange("crownCooldownReduction", 0.25, 0.0, 0.75);
        KING_TEMPO_DURATION_TICKS = b.comment("Duration in ticks of the Gambit Tempo Speed II team buff (default 160 = 8.0s)").defineInRange("tempoDurationTicks", 160, 20, 1200);
        KING_TEMPO_SELF_SLOW_TICKS = b.comment("Brief self-slow sacrifice duration in ticks on the King when calling Gambit Tempo (default 50 = 2.5s)").defineInRange("tempoSelfSlowTicks", 50, 0, 400);
        KING_TEMPO_SANITY_BOOST = b.comment("Sanity restored to all teammates during Gambit Tempo for steady hands (default 0.45)").defineInRange("tempoSanityBoost", 0.45, 0.0, 1.0);
        KING_TEMPO_GRANT_ABSORPTION = b.comment("Grant brief Absorption I (+4 temporary HP) during Gambit Tempo").define("tempoGrantAbsorption", true);
        KING_PIN_RANGE_BLOCKS = b.comment("Max raycast range in blocks for placing a Tactical Pin zone (default 42.0)").defineInRange("pinRangeBlocks", 42.0, 6.0, 128.0);
        KING_PIN_RADIUS_BLOCKS = b.comment("Base radius in blocks of the Tactical Pin zone (default 6.5)").defineInRange("pinRadiusBlocks", 6.5, 2.0, 24.0);
        KING_CROWN_PIN_RADIUS_BONUS = b.comment("Bonus Pin radius multiplier while wearing King's Crown (default 0.20 = +20%)").defineInRange("crownPinRadiusBonus", 0.20, 0.0, 1.0);
        KING_PIN_DURATION_TICKS = b.comment("Active duration in ticks of a Tactical Pin zone (default 120 = 6.0s)").defineInRange("pinDurationTicks", 120, 20, 600);
        KING_PIN_SLOW_TICKS = b.comment("Slowness II duration in ticks applied to enemies caught in a Tactical Pin (default 60 = 3.0s)").defineInRange("pinSlowTicks", 60, 10, 400);
        KING_PIN_MARKER_DURATION_TICKS = b.comment("Duration in ticks of each 3D through-wall Chess-Pin marker when a pinned enemy moves (default 50 = 2.5s)").defineInRange("pinMarkerDurationTicks", 50, 10, 300);
        b.pop();

        b.comment("NeuraLink Echo Visor (Heavy Armored Blind Acoustic Operator — Wave 27)").push("echo_visor");
        ECHO_VISOR_ENABLED = b.comment("Enable the NeuraLink Echo Visor acoustic blindness & wallhack sonar").define("enabled", true);
        ECHO_VISOR_MATCH_ROUND_LOCK = b.comment("If true, equipping/carrying the Echo Visor in a match round locks blindness & sonar for the entire round (cannot unequip to peek!)").define("matchRoundLock", true);
        ECHO_VISOR_BLOCK_THERMAL_SCOPES = b.comment("Block all IR / Thermal / Night-Vision scopes (TaCZ, Superb Warfare, Breach Sniper) while Echo Visor is active; normal red-dots/ACOGs stay usable").define("blockThermalScopes", true);
        ECHO_VISOR_THERMAL_KEYWORDS = b.comment("Substrings used to identify IR / Thermal / NVG optics & attachments to block while Echo Visor is active")
                .defineListAllowEmpty("thermalScopeKeywords",
                        java.util.List.of("thermal", "flir", "infrared", "ir_", "_ir", "night_vision", "nvg", "predator", "therm"),
                        o -> o instanceof String);
        ECHO_VISOR_PASSIVE_WALL_RANGE = b.comment("Close-range radius in blocks where room edges & doorways stay faintly visible for smooth navigation (default 6.8)").defineInRange("passiveWallRangeBlocks", 6.8, 2.0, 16.0);
        ECHO_VISOR_PING_RADIUS = b.comment("Radius in blocks revealed by the active [H] Echo-Ping sonar wave (default 20.0)").defineInRange("activePingRadiusBlocks", 20.0, 8.0, 28.0);
        ECHO_VISOR_PING_COOLDOWN_TICKS = b.comment("Cooldown in ticks between active [H] Echo-Ping waves (default 140 = 7.0s)").defineInRange("activePingCooldownTicks", 140, 20, 1200);
        ECHO_VISOR_AUTO_PING_ENABLED = b.comment("Automatically emit the Echo-Ping sonar wave periodically while wearing the Echo Visor (default true)").define("autoPingEnabled", true);
        ECHO_VISOR_AUTO_PING_INTERVAL_TICKS = b.comment("Interval in ticks between automatic Echo-Ping sonar waves (default 60 = 3.0s)").defineInRange("autoPingIntervalTicks", 60, 10, 1200);
        ECHO_VISOR_AUTO_PING_AUDIBLE_TO_ENEMIES = b.comment("If true, enemies can also hear your automatic Echo-Ping pulses in the world (default false; manual [H] ping is always audible)").define("autoPingAudibleToEnemies", false);
        ECHO_VISOR_HEARING_RANGE = b.comment("Maximum through-wall hearing distance in blocks for enemy footsteps, gunshots & active scanners (default 44.0)").defineInRange("hearingRangeBlocks", 44.0, 12.0, 120.0);
        ECHO_VISOR_GADGET_RANGE = b.comment("Maximum through-wall hearing distance in blocks for humming electronic gadgets & drones (default 26.0)").defineInRange("gadgetHearingRangeBlocks", 26.0, 6.0, 80.0);
        ECHO_VISOR_HEAR_GADGETS = b.comment("Allow Echo Visor to hear active electronic gadgets, scanners & drones through walls").define("hearGadgetsAndDrones", true);
        ECHO_VISOR_GUNSHOT_DURATION_TICKS = b.comment("How long in ticks an enemy gunshot silhouette remains visible through walls (default 44 = 2.2s)").defineInRange("gunshotPingTicks", 44, 10, 200);
        ECHO_VISOR_SPRINT_DURATION_TICKS = b.comment("How long in ticks a sprinting/reloading/action enemy silhouette remains visible (default 24 = 1.2s)").defineInRange("sprintPingTicks", 24, 6, 120);
        ECHO_VISOR_WALK_DURATION_TICKS = b.comment("How long in ticks a normal walking enemy silhouette remains visible (default 15 = 0.75s)").defineInRange("walkPingTicks", 15, 4, 80);
        ECHO_VISOR_SCANNER_DURATION_TICKS = b.comment("How long in ticks an enemy active scanner pulse (Solid Snake Radar, Heartbeat, Scanner) remains visible (default 28 = 1.4s)").defineInRange("scannerPingTicks", 28, 8, 120);
        ECHO_VISOR_EXPLOSION_OVERLOAD_RANGE = b.comment("Distance in blocks within which explosions trigger brief Acoustic Overload flash on Echo Visor (default 8.5)").defineInRange("explosionOverloadRange", 8.5, 0.0, 32.0);
        ECHO_VISOR_EXPLOSION_OVERLOAD_TICKS = b.comment("Duration in ticks of close-explosion Acoustic Overload white flash (default 32 = 1.6s)").defineInRange("explosionOverloadTicks", 32, 0, 120);
        b.pop();

        b.comment("Regicide Gambit Link (DEF King Hard-Counter + Mira Synergy + 2.5s Sacrifice — Wave 28a)").push("regicide");
        REGICIDE_ENABLED = b.comment("Enable the Regicide Gambit Link operator gadget").define("enabled", true);
        REGICIDE_LOCK_RANGE = b.comment("Maximum sightline lock-on range in blocks (default 42.0)").defineInRange("lockRangeBlocks", 42.0, 4.0, 512.0);
        REGICIDE_LOCK_TICKS = b.comment("Hold-Right-Click ticks needed to complete a Gambit Link lock (default 60 = 3.0s)").defineInRange("lockTicks", 60, 10, 1000000);
        REGICIDE_SACRIFICE_TICKS = b.comment("Countdown ticks for the interruptible Sacrifice Sequence (default 50 = 2.5s)").defineInRange("sacrificeTicks", 50, 10, 1000000);
        REGICIDE_ALLOW_MIRA_SYNERGY = b.comment("Allow Regicide to lock onto enemies through the transparent side of intact Mira One-Way Windows").define("allowMiraSynergy", true);
        REGICIDE_ONE_LOCK_PER_ROUND = b.comment("Limit Regicide to 1 completed Gambit Lock per live match round (default true)").define("oneLockPerRound", true);
        b.pop();

        b.comment("Ballistic Ceramic Armor Pack (5-Plate Bag + Torso Protection + 3D Plate Carrier — Wave 28a)").push("armor_pack");
        ARMOR_PACK_ENABLED = b.comment("Enable the deployable Ballistic Ceramic Armor Pack").define("enabled", true);
        ARMOR_PACK_PLATES_PER_BAG = b.comment("Number of ceramic plates inside each deployed bag (default 5)").defineInRange("platesPerBag", 5, 1, 5);
        ARMOR_PACK_BAG_HP = b.comment("Bullet damage needed to shoot and destroy a placed Armor Pack bag (default 20.0)").defineInRange("bagHp", 20.0, 1.0, 10000.0);
        ARMOR_PACK_EQUIP_TICKS = b.comment("Channel ticks required to strap on a ceramic plate (default 24 = 1.2s)").defineInRange("equipTicks", 24, 6, 1000);
        ARMOR_PACK_PLATE_HP = b.comment("Total torso damage absorbed by one ceramic plate before shattering (default 12.0)").defineInRange("plateAbsorptionHp", 12.0, 1.0, 10000.0);
        ARMOR_PACK_TORSO_REDUCTION = b.comment("Fraction of incoming non-headshot damage absorbed by the ceramic plate (default 0.35 = 35%)").defineInRange("torsoDamageReduction", 0.35, 0.05, 0.85);
        ARMOR_PACK_REDUCE_BLEEDING = b.comment("Mitigate MedSystem bleeding & shock on ceramic torso hits").define("reduceBleeding", true);
        ARMOR_PACK_BLEED_MITIGATION_BLOOD = b.comment("Blood/shock mitigation amount applied via MedSystemCompat on torso hits (default 220.0)").defineInRange("bleedMitigationBlood", 220.0, 0.0, 5000.0);
        ARMOR_PACK_ALLOW_ENEMIES_PICKUP = b.comment("Allow attackers who find an intact Armor Pack bag to grab remaining plates (authentic R6 rule, default true)").define("allowEnemiesPickup", true);
        ARMOR_PACK_ALLOW_OWNER_PICKUP = b.comment("Allow the owner to Shift+Right-Click an untouched Armor Pack bag to pick it back up").define("allowOwnerPickup", true);
        b.pop();

        b.comment("Life Siphon Whip (16-Block Crimson Tether, Ramp-Up Damage + 2 HP/s Heal + LoS — Wave 28b)").push("life_siphon_whip");
        SIPHON_WHIP_ENABLED = b.comment("Enable the Life Siphon Whip").define("enabled", true);
        SIPHON_WHIP_RANGE = b.comment("Maximum tether range in blocks (default 16.0)").defineInRange("rangeBlocks", 16.0, 3.0, 128.0);
        SIPHON_WHIP_BASE_DPS = b.comment("Starting siphon damage per second at 0% ramp (default 2.5)").defineInRange("baseDps", 2.5, 0.1, 100.0);
        SIPHON_WHIP_MAX_DPS = b.comment("Maximum siphon damage per second at 100% ramp (default 8.5)").defineInRange("maxDps", 8.5, 0.1, 200.0);
        SIPHON_WHIP_RAMP_TICKS = b.comment("Ticks of continuous tether needed to reach max DPS (default 80 = 4.0s)").defineInRange("rampTicks", 80, 10, 600);
        SIPHON_WHIP_HEAL_PER_SEC = b.comment("Health restored per second to the wielder while siphoning (default 2.0 HP/s)").defineInRange("healPerSecond", 2.0, 0.0, 40.0);
        SIPHON_WHIP_REQUIRE_LOS = b.comment("Require continuous unobstructed Line-of-Sight to maintain the whip tether (default true)").define("requireLineOfSight", true);
        SIPHON_WHIP_PREVENT_ESCAPE = b.comment("Prevent tethered enemies from walking out of max range by pulling them back toward the whip wielder (default true)").define("preventEscapeLeash", true);
        SIPHON_WHIP_LEASH_PULL_STRENGTH = b.comment("Elastic yank-back velocity strength when a victim hits the whip max range (default 0.78)").defineInRange("leashPullStrength", 0.78, 0.15, 2.50);
        SIPHON_WHIP_RELEASE_COOLDOWN_TICKS = b.comment("Cooldown in ticks after releasing or cancelling a whip lash to prevent spam-clicking (default 20 = 1.0s)").defineInRange("releaseCooldownTicks", 20, 0, 200);
        SIPHON_WHIP_WALL_BREACH_ENABLED = b.comment("Siphon Breacher: Once tethered, beam persists through breachable soft walls and carves a shoot-through Chisels & Bits hole (NEVER breaches Reinforced Walls!)").define("wallBreachEnabled", true);
        SIPHON_WHIP_MARKED_WALL_LATCH_TICKS = b.comment("Ticks after an enemy is marked by team intel (Drone, Motion Scanner, Footprint Visor, Tactical Scanner, King Pin) during which the Whip can latch directly THROUGH breachable walls (default 100 = 5.0s; 0 disables)").defineInRange("markedWallLatchTicks", 100, 0, 600);
        SIPHON_WHIP_MAX_BREACH_HARDNESS = b.comment("Maximum block hardness the Siphon Breacher can carve through (default 3.5 = soft walls/wood/bricks/stone bricks; Reinforced Walls are ALWAYS immune)").defineInRange("maxBreachHardness", 3.5, 0.5, 50.0);
        SIPHON_WHIP_HOLE_RADIUS_BITS = b.comment("Radius in Chisels & Bits bits (16 bits = 1 block) of the carved shoot-through hole along the whip beam (default 6.5 = ~0.81 block diameter)").defineInRange("holeRadiusBits", 6.5, 2.0, 12.0);
        SIPHON_WHIP_MAX_WALL_BLOCKS = b.comment("Maximum number of solid wall blocks the whip beam can pierce simultaneously (default 4)").defineInRange("maxWallBlocks", 4, 1, 16);
        SIPHON_WHIP_BREACH_BARRICADES = b.comment("Allow the Siphon Breacher to carve through wooden barricades (default true)").define("breachWoodenBarricades", true);
        SIPHON_WHIP_BREACH_CASTLE = b.comment("Allow the Siphon Breacher to carve through Castle armored barricades (default false)").define("breachCastleBarricades", false);
        SIPHON_WHIP_BREACH_UNCONFIGURED = b.comment("Allow breaching unconfigured blocks not listed in breachable-common.toml if their vanilla destroy speed <= maxBreachHardness (default false)").define("breachUnconfiguredBlocks", false);
        SIPHON_WHIP_CARVE_INTERVAL_TICKS = b.comment("Ticks between Chisels & Bits carving passes while the whip cuts through walls (default 2)").defineInRange("carveIntervalTicks", 2, 1, 20);
        b.pop();

        b.comment("Overclock Relay (Deployable 3D Station, Team-Exclusive LoS Energy Lines + Defense Upgrades — Wave 28b)").push("overclock_relay");
        OVERCLOCK_RELAY_ENABLED = b.comment("Enable the Overclock Relay deployable station").define("enabled", true);
        OVERCLOCK_RELAY_HP = b.comment("Bullet damage needed to destroy an Overclock Relay (default 22.0)").defineInRange("health", 22.0, 1.0, 10000.0);
        OVERCLOCK_RELAY_RANGE = b.comment("Maximum Line-of-Sight power link range in blocks (default 14.0)").defineInRange("linkRangeBlocks", 14.0, 2.0, 64.0);
        OVERCLOCK_RELAY_REQUIRE_LOS = b.comment("Require clear Line-of-Sight from the relay coil to each defense gadget (default true)").define("requireLineOfSight", true);
        OVERCLOCK_RELAY_TEAM_EXCLUSIVE_BEAMS = b.comment("Only show Overclock Relay energy beams to allies & spectators (default true)").define("teamExclusiveBeams", true);
        OVERCLOCK_RELAY_ALLOW_OWNER_PICKUP = b.comment("Allow the owner to Shift+Right-Click the Overclock Relay to pick it back up").define("allowOwnerPickup", true);
        b.pop();

        b.comment("Deadeye Visor (1.3s Pistol Lock-On + Almost-Transparent Red Laser + Soft Head Aim-Lock — Wave 28b)").push("deadeye_visor");
        DEADEYE_ENABLED = b.comment("Enable the Deadeye Pistol Targeting Visor").define("enabled", true);
        DEADEYE_LOCK_TICKS = b.comment("Lock-on ticks with a pistol in Line-of-Sight (default 26 = 1.3s)").defineInRange("lockTicks", 26, 6, 400);
        DEADEYE_RANGE = b.comment("Maximum Deadeye lock-on range in blocks (default 36.0)").defineInRange("rangeBlocks", 36.0, 6.0, 128.0);
        DEADEYE_CONE_MIN_DOT = b.comment("Minimum look-vector dot product for target acquisition (default 0.94 ~ 20 deg cone)").defineInRange("coneMinDot", 0.94, 0.70, 0.995);
        DEADEYE_LASER_ALPHA = b.comment("Opacity of the subtle red targeting laser during lock-on (default 0.22 = almost transparent)").defineInRange("laserAlpha", 0.22, 0.06, 0.85);
        DEADEYE_AIM_ASSIST_STRENGTH = b.comment("Soft head aim-lock smoothing factor per tick once locked (default 0.24)").defineInRange("aimAssistStrength", 0.24, 0.04, 0.75);
        DEADEYE_MAX_TURN_DEG_PER_TICK = b.comment("Maximum soft aim-lock rotation degrees per tick (default 4.5)").defineInRange("maxTurnDegPerTick", 4.5, 0.5, 16.0);
        DEADEYE_ALLOWED_WEAPONS = b.comment(
                "Weapons allowed to trigger Deadeye Visor lock-on & curved homing shots.",
                "Supports TaCZ types ('type:pistol', 'type:smg', 'type:rifle', 'type:sniper', 'type:shotgun', 'type:mg', 'type:rpg'),",
                "exact TaCZ gun IDs (e.g. 'tacz:ak47', 'tacz:deagle', 'breachable_guns:mp11'),",
                "exact Minecraft/mod item IDs (e.g. 'breachable:breach_sniper', 'minecraft:crossbow'),",
                "or '*' to allow all guns & ranged weapons."
        ).defineListAllowEmpty("allowedWeapons", List.of("type:pistol"), () -> "type:pistol", o -> o instanceof String s && !s.isBlank());
        b.pop();

        b.comment("Unfinished Score (SCP-012 DEF Floor Gadget + CortexLink Team Optical Filter — Wave 29)").push("bad_composition");
        BAD_COMPOSITION_ENABLED = b.comment("Enable the Unfinished Score (SCP-012) defender gadget").define("enabled", true);
        BAD_COMPOSITION_EXPOSURE_TICKS = b.comment("Cumulative LoS exposure ticks in a round before compulsion becomes unbreakable (default 300 = 15.0s; set 1200 for 60s)").defineInRange("exposureTicks", 300, 40, 2400);
        BAD_COMPOSITION_RANGE = b.comment("Line-of-Sight compulsion range in blocks (default 12.0)").defineInRange("rangeBlocks", 12.0, 3.0, 48.0);
        BAD_COMPOSITION_DAMAGE_RADIUS = b.comment("Close-range radius in blocks where blood-writing damage applies (default 2.2)").defineInRange("damageRadiusBlocks", 2.2, 0.8, 8.0);
        BAD_COMPOSITION_DAMAGE_PER_SEC = b.comment("Blood-writing damage per second while within damageRadiusBlocks (default 1.5)").defineInRange("damagePerSecond", 1.5, 0.0, 20.0);
        BAD_COMPOSITION_CAMERA_PULL = b.comment("Base fightable camera pull factor while exposed (default 0.26)").defineInRange("cameraPullStrength", 0.26, 0.03, 0.75);
        BAD_COMPOSITION_SANITY_DRAIN_PER_SEC = b.comment("Sanity drained per second while exposed to the score (default 0.025)").defineInRange("sanityDrainPerSecond", 0.025, 0.0, 0.5);
        BAD_COMPOSITION_ALLOW_OWNER_PICKUP = b.comment("Allow the owner (while sneaking) to see the CortexLink outline and pick the score back up").define("allowOwnerPickup", true);
        b.pop();

        b.comment("Wendigo Blood Totem (ATK Folklore Finisher: Blood Trails of Wounded/Bleeding Enemies — Wave 29)").push("wendigo_totem");
        WENDIGO_ENABLED = b.comment("Enable the Wendigo Blood Totem").define("enabled", true);
        WENDIGO_DURATION_TICKS = b.comment("Active Blood Scent duration in ticks (default 200 = 10.0s)").defineInRange("durationTicks", 200, 40, 1200);
        WENDIGO_COOLDOWN_TICKS = b.comment("Cooldown in ticks after activating Blood Scent (default 560 = 28.0s)").defineInRange("cooldownTicks", 560, 60, 2400);
        WENDIGO_RANGE = b.comment("Maximum distance in blocks to see crimson blood-vapor trails (default 32.0)").defineInRange("rangeBlocks", 32.0, 8.0, 96.0);
        WENDIGO_WOUNDED_HP_THRESHOLD = b.comment("HP fraction at or below which an enemy leaves a blood trail (default 0.75 = 75% HP; MedSystem bleeding always leaves a trail)").defineInRange("woundedHpThreshold", 0.75, 0.15, 0.98);
        WENDIGO_TRAIL_LIFETIME_TICKS = b.comment("How long each blood-vapor trail segment persists in ticks (default 160 = 8.0s)").defineInRange("trailLifetimeTicks", 160, 40, 600);
        WENDIGO_BLOODLUST_SPEED = b.comment("Grant Speed I while pursuing a fresh enemy blood trail").define("bloodlustSpeed", true);
        WENDIGO_BLOCKED_BY_MUTE = b.comment("Mute Signal Jammers disrupt Wendigo Blood Scent while standing inside jammer range").define("blockedByMuteJammer", true);
        b.pop();

        b.comment("Deadeye Visor Curve-Shot Homing Upgrade (Wave 30)").push("deadeye_homing");
        DEADEYE_CURVE_HOMING_ENABLED = b.comment("Curve locked Deadeye pistol projectiles mid-air toward the locked enemy's head").define("curveHomingEnabled", true);
        DEADEYE_GUARANTEED_HIT = b.comment("Guarantee hit if a curved Deadeye bullet clips a pixel corner mid-flight (zero double-damage)").define("guaranteedHit", true);
        DEADEYE_CURVE_GRACE_TICKS = b.comment("Brief grace ticks after breaking LoS where a locked Deadeye shot can still curve around a corner (default 16 = 0.8s)").defineInRange("curveGraceTicks", 16, 0, 60);
        DEADEYE_RESET_LOCK_AFTER_SHOT = b.comment("If true, partially resets Deadeye lock after each curved shot (default false = keeps lock active)").define("resetLockAfterShot", false);
        b.pop();

        b.comment("The Bad Doctor (DEF Cloaked Biotoxin Floor Trap + 6 Non-Lethal Diseases — Wave 32)").push("bad_doctor");
        BAD_DOCTOR_ENABLED = b.comment("Enable The Bad Doctor Biotoxin Traps and Diseases").define("enabled", true);
        BAD_DOCTOR_MAX_ACTIVE_TRAPS = b.comment("Maximum active Biotoxin Traps per Bad Doctor at once (default 4)").defineInRange("maxActiveTraps", 4, 1, 16);
        BAD_DOCTOR_TRAP_ARM_TICKS = b.comment("Ticks until a placed trap cloaks and arms (default 20 = 1.0s)").defineInRange("trapArmTicks", 20, 4, 200);
        BAD_DOCTOR_TRAP_TRIGGER_RADIUS = b.comment("Horizontal trigger radius in blocks when an enemy steps near a trap (default 0.95)").defineInRange("trapTriggerRadius", 0.95, 0.45, 2.5);
        BAD_DOCTOR_TRAP_REVEAL_DIST = b.comment("Distance in blocks where enemies see a faint stealth shimmer on cloaked traps (default 2.5)").defineInRange("trapRevealDistBlocks", 2.5, 0.5, 10.0);
        BAD_DOCTOR_DISEASE_MAX_SECONDS = b.comment("Maximum disease duration in seconds (default 0 = lasts entire round until cured by Tactical Scanner or King Gambit Tempo!)").defineInRange("diseaseMaxSeconds", 0, 0, 600);
        BAD_DOCTOR_ENABLE_COUGH = b.comment("Enable Disease #1: Coughing Fit (loud 3D cough clips every 4-6s + sprint hiccup)").define("enableCough", true);
        BAD_DOCTOR_COUGH_MIN_TICKS = b.comment("Minimum ticks between coughs (default 80 = 4.0s)").defineInRange("coughMinTicks", 80, 20, 400);
        BAD_DOCTOR_COUGH_MAX_TICKS = b.comment("Maximum ticks between coughs (default 125 = 6.25s)").defineInRange("coughMaxTicks", 125, 30, 600);
        BAD_DOCTOR_ENABLE_SENSITIVITY = b.comment("Enable Disease #2: Sensitivity Drift (shifts mouse sensitivity +/-5% every 5s in RAM, never touches options.txt)").define("enableSensitivityDrift", true);
        BAD_DOCTOR_SENS_INTERVAL_TICKS = b.comment("Ticks between sensitivity shifts (default 100 = 5.0s)").defineInRange("sensitivityShiftIntervalTicks", 100, 20, 400);
        BAD_DOCTOR_SENS_STEP = b.comment("Sensitivity step per shift (default 0.05 = +/-5%)").defineInRange("sensitivityStep", 0.05, 0.02, 0.25);
        BAD_DOCTOR_ENABLE_MIGRAINE = b.comment("Enable Disease #3: Migraine (pulsing tunnel vignette, gentle FOV sway & local tinnitus)").define("enableMigraine", true);
        BAD_DOCTOR_ENABLE_WEAKNESS = b.comment("Enable Disease #4: Muscle Weakness (Slowness I + jumping disabled)").define("enableWeakness", true);
        BAD_DOCTOR_ENABLE_DELIRIUM = b.comment("Enable Disease #5: Delirium (phantom 3D footsteps, reload clicks & barricade creaks)").define("enableDelirium", true);
        BAD_DOCTOR_ENABLE_FEVER_AURA = b.comment("Enable Disease #6: Contagious Fever Aura (spreads a disease to teammates standing too close)").define("enableFeverAura", true);
        BAD_DOCTOR_FEVER_CONTAGION_RADIUS = b.comment("Radius in blocks for Fever Aura to spread to nearby teammates (default 2.6)").defineInRange("feverContagionRadius", 2.6, 1.0, 8.0);
        BAD_DOCTOR_FEVER_CONTAGION_TICKS = b.comment("Ticks a teammate must stay inside Fever Aura before catching a disease (default 40 = 2.0s)").defineInRange("feverContagionTicks", 40, 10, 200);
        b.pop();

        SPEC = b.build();
    }

    private Wave8Config() {}
}
