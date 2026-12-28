package com.example.breachable;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.fml.event.config.ModConfigEvent;
import net.neoforged.neoforge.common.ModConfigSpec;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class BreachConfig {
    public static final ModConfigSpec SPEC;
    public static final ModConfigSpec.ConfigValue<List<? extends String>> BLOCK_HEALTH;
    public static final ModConfigSpec.DoubleValue DAMAGE_MULTIPLIER;
    public static final ModConfigSpec.BooleanValue DROP_BLOCKS;

    // Caliber penetration & block hardness
    public static final ModConfigSpec.ConfigValue<List<? extends String>> AMMO_PENETRATION;
    public static final ModConfigSpec.DoubleValue DEFAULT_AMMO_PENETRATION;
    public static final ModConfigSpec.ConfigValue<List<? extends String>> AMMO_BLOCK_MULTIPLIERS;
    public static final ModConfigSpec.BooleanValue LOG_AMMO_IDS;
    public static final ModConfigSpec.BooleanValue ENABLE_SUPERB_WARFARE_COMPAT;

    // Wallbangs
    public static final ModConfigSpec.BooleanValue ENABLE_WALLBANGS;
    public static final ModConfigSpec.DoubleValue WALLBANG_DAMAGE_MULTIPLIER;
    public static final ModConfigSpec.DoubleValue WALLBANG_BARRICADE_DAMAGE_MULTIPLIER;
    public static final ModConfigSpec.IntValue WALLBANG_MAX_WALLS;
    public static final ModConfigSpec.DoubleValue WALLBANG_HEADSHOT_MULTIPLIER;

    // Explosions & grenades
    public static final ModConfigSpec.BooleanValue ENABLE_EXPLOSION_BREACHING;
    public static final ModConfigSpec.BooleanValue ONLY_BLOCK_BREAKING_EXPLOSIONS;
    public static final ModConfigSpec.BooleanValue PREVENT_VANILLA_EXPLOSION_DESTRUCTION;
    public static final ModConfigSpec.DoubleValue MIN_EXPLOSION_RADIUS;
    public static final ModConfigSpec.DoubleValue EXPLOSION_RADIUS_MULTIPLIER;
    public static final ModConfigSpec.DoubleValue MAX_EXPLOSION_RADIUS;
    public static final ModConfigSpec.DoubleValue EXPLOSION_CORE_RATIO;
    public static final ModConfigSpec.DoubleValue EXPLOSION_JAGGEDNESS_BITS;
    public static final ModConfigSpec.DoubleValue EXPLOSION_DAMAGE_MULTIPLIER;
    public static final ModConfigSpec.DoubleValue EXPLOSION_PENETRATION_PER_RADIUS;
    public static final ModConfigSpec.ConfigValue<List<? extends String>> EXPLOSION_ENTITY_PENETRATION;
    public static final ModConfigSpec.BooleanValue LOG_EXPLOSIONS;

    // Barricades, armor panels & melee
    public static final ModConfigSpec.IntValue BARRICADE_MAX_WIDTH;
    public static final ModConfigSpec.IntValue BARRICADE_MAX_HEIGHT;
    public static final ModConfigSpec.IntValue BARRICADE_TICKS_PER_SLAT;
    public static final ModConfigSpec.IntValue BARRICADE_MELEE_HITS;
    public static final ModConfigSpec.DoubleValue BARRICADE_HP;
    public static final ModConfigSpec.DoubleValue BARRICADE_HARDNESS;
    public static final ModConfigSpec.BooleanValue BARRICADE_RETURN_ON_TEARDOWN;
    public static final ModConfigSpec.DoubleValue BARRICADE_COLLAPSE_FRACTION;
    public static final ModConfigSpec.IntValue CASTLE_MELEE_HITS;
    public static final ModConfigSpec.DoubleValue CASTLE_HP;
    public static final ModConfigSpec.DoubleValue CASTLE_HARDNESS;
    public static final ModConfigSpec.DoubleValue CASTLE_COLLAPSE_FRACTION;
    public static final ModConfigSpec.BooleanValue CASTLE_MELEE_CARVES_HOLES;
    public static final ModConfigSpec.DoubleValue NORMAL_MELEE_POWER;
    public static final ModConfigSpec.DoubleValue TACZ_MELEE_POWER;
    public static final ModConfigSpec.DoubleValue TACZ_MELEE_RANGE;
    public static final ModConfigSpec.DoubleValue MELEE_HOLE_RADIUS_BITS;

    // Thermite charge
    public static final ModConfigSpec.IntValue THERMITE_WIDTH;
    public static final ModConfigSpec.IntValue THERMITE_HEIGHT;
    public static final ModConfigSpec.IntValue THERMITE_DEPTH;
    public static final ModConfigSpec.IntValue THERMITE_BURN_TICKS;
    public static final ModConfigSpec.DoubleValue THERMITE_PENETRATION;
    public static final ModConfigSpec.BooleanValue THERMITE_BREACH_UNCONFIGURED;
    public static final ModConfigSpec.DoubleValue THERMITE_ENTITY_DAMAGE;
    public static final ModConfigSpec.DoubleValue THERMITE_BORDER_CARVE_BITS;

    // Steel wall reinforcements
    public static final ModConfigSpec.IntValue REINFORCEMENT_WIDTH;
    public static final ModConfigSpec.IntValue REINFORCEMENT_HEIGHT;
    public static final ModConfigSpec.IntValue REINFORCEMENT_TICKS_PER_SLAT;
    public static final ModConfigSpec.DoubleValue REINFORCEMENT_HP;
    public static final ModConfigSpec.DoubleValue REINFORCEMENT_HARDNESS;
    public static final ModConfigSpec.DoubleValue REINFORCEMENT_MAX_SOURCE_HARDNESS;
    public static final ModConfigSpec.BooleanValue REINFORCEMENT_ALLOW_TEARDOWN;
    public static final ModConfigSpec.BooleanValue REINFORCEMENT_ALLOW_UNCONFIGURED;

    // Shock battery (Bandit)
    public static final ModConfigSpec.BooleanValue BANDIT_ELECTRIFY_CASTLE;
    public static final ModConfigSpec.DoubleValue BANDIT_SHOCK_DAMAGE;
    public static final ModConfigSpec.IntValue BANDIT_SHOCK_INTERVAL_TICKS;
    public static final ModConfigSpec.BooleanValue BANDIT_DESTROY_THERMITE;
    public static final ModConfigSpec.BooleanValue BANDIT_RETURN_ON_PICKUP;

    // Sledge hammer
    public static final ModConfigSpec.IntValue SLEDGE_WIDTH;
    public static final ModConfigSpec.IntValue SLEDGE_HEIGHT;
    public static final ModConfigSpec.IntValue SLEDGE_DEPTH;
    public static final ModConfigSpec.IntValue SLEDGE_COOLDOWN_TICKS;
    public static final ModConfigSpec.DoubleValue SLEDGE_MAX_HARDNESS;
    public static final ModConfigSpec.BooleanValue SLEDGE_BREAK_CASTLE;
    public static final ModConfigSpec.DoubleValue SLEDGE_BORDER_CARVE_BITS;

    // Vertical-play floors
    public static final ModConfigSpec.BooleanValue ENABLE_VERTICAL_PLAY_FLOORS;
    public static final ModConfigSpec.ConfigValue<List<? extends String>> VERTICAL_PLAY_FLOORS;
    public static final ModConfigSpec.BooleanValue VERTICAL_PLAY_REQUIRE_AIR_BELOW;
    public static final ModConfigSpec.BooleanValue VERTICAL_PLAY_BEAMS_ALONG_X;

    // One-way armored mirror
    public static final ModConfigSpec.IntValue MIRA_WIDTH;
    public static final ModConfigSpec.DoubleValue MIRA_HARDNESS;
    public static final ModConfigSpec.IntValue MIRA_POP_DELAY_TICKS;
    public static final ModConfigSpec.BooleanValue MIRA_ALLOW_SOFT_WALLS;

    // RF signal jammer (Mute)
    public static final ModConfigSpec.DoubleValue MUTE_RADIUS;
    public static final ModConfigSpec.BooleanValue MUTE_FREEZE_DRONES;
    public static final ModConfigSpec.BooleanValue MUTE_APPLY_STATIC_TO_PILOT;
    public static final ModConfigSpec.BooleanValue MUTE_BLOCK_THERMITE;
    public static final ModConfigSpec.BooleanValue MUTE_CANCEL_ACTIVE_THERMITE;
    public static final ModConfigSpec.BooleanValue MUTE_SHOW_RADIUS_PARTICLES;
    public static final ModConfigSpec.BooleanValue MUTE_RETURN_ON_PICKUP;
    public static final ModConfigSpec.BooleanValue MUTE_AUTO_DETECT_DRONES;
    public static final ModConfigSpec.ConfigValue<List<? extends String>> MUTE_DRONE_ENTITIES;
    public static final ModConfigSpec.BooleanValue MUTE_LOG_NEARBY_ENTITIES;

    // EMP grenade
    public static final ModConfigSpec.DoubleValue EMP_RADIUS;
    public static final ModConfigSpec.IntValue EMP_FUSE_TICKS;
    public static final ModConfigSpec.IntValue EMP_DISABLE_TICKS;
    public static final ModConfigSpec.BooleanValue EMP_DESTROY_GADGETS;
    public static final ModConfigSpec.BooleanValue EMP_AFFECT_DRONES;
    public static final ModConfigSpec.DoubleValue EMP_DRONE_DAMAGE;
    public static final ModConfigSpec.IntValue EMP_COOLDOWN_TICKS;

    // Impact Breach Grenade
    public static final ModConfigSpec.DoubleValue IMPACT_BREACH_RADIUS;
    public static final ModConfigSpec.DoubleValue IMPACT_PENETRATION;
    public static final ModConfigSpec.DoubleValue IMPACT_ENTITY_DAMAGE;
    public static final ModConfigSpec.DoubleValue IMPACT_DAMAGE_RADIUS;
    public static final ModConfigSpec.DoubleValue IMPACT_THROW_VELOCITY;
    public static final ModConfigSpec.IntValue IMPACT_COOLDOWN_TICKS;
    public static final ModConfigSpec.BooleanValue IMPACT_DESTROY_BARRICADES;
    public static final ModConfigSpec.BooleanValue IMPACT_DESTROY_CASTLE;
    public static final ModConfigSpec.BooleanValue IMPACT_DESTROY_GADGETS;

    // Soft breach charge
    public static final ModConfigSpec.IntValue BREACH_CHARGE_WIDTH;
    public static final ModConfigSpec.IntValue BREACH_CHARGE_HEIGHT;
    public static final ModConfigSpec.IntValue BREACH_CHARGE_DEPTH;
    public static final ModConfigSpec.DoubleValue BREACH_CHARGE_MAX_HARDNESS;
    public static final ModConfigSpec.BooleanValue BREACH_CHARGE_BREAK_CASTLE;
    public static final ModConfigSpec.IntValue BREACH_CHARGE_DETONATION_DELAY_TICKS;
    public static final ModConfigSpec.DoubleValue BREACH_CHARGE_FRONT_DAMAGE;
    public static final ModConfigSpec.DoubleValue BREACH_CHARGE_BACK_DAMAGE;
    public static final ModConfigSpec.DoubleValue BREACH_CHARGE_BORDER_CARVE_BITS;
    public static final ModConfigSpec.BooleanValue BREACH_CHARGE_RETURN_ON_PICKUP;

    // Deployable Shield
    public static final ModConfigSpec.DoubleValue SHIELD_BULLET_HARDNESS;
    public static final ModConfigSpec.DoubleValue SHIELD_EXPLOSION_HARDNESS;
    public static final ModConfigSpec.BooleanValue SHIELD_RETURN_ON_PICKUP;

    // Tactical razor wire
    public static final ModConfigSpec.IntValue RAZOR_WIRE_MELEE_HITS;
    public static final ModConfigSpec.IntValue RAZOR_WIRE_SLOW_AMPLIFIER;
    public static final ModConfigSpec.BooleanValue RAZOR_WIRE_PREVENT_SPRINT;
    public static final ModConfigSpec.BooleanValue RAZOR_WIRE_SLOW_TEAMMATES;
    public static final ModConfigSpec.IntValue RAZOR_WIRE_SOUND_INTERVAL_TICKS;
    public static final ModConfigSpec.DoubleValue RAZOR_WIRE_SOUND_VOLUME;
    public static final ModConfigSpec.DoubleValue RAZOR_WIRE_CONTACT_DAMAGE;
    public static final ModConfigSpec.IntValue RAZOR_WIRE_DAMAGE_INTERVAL_TICKS;
    public static final ModConfigSpec.BooleanValue RAZOR_WIRE_RETURN_ON_PICKUP;
    public static final ModConfigSpec.BooleanValue RAZOR_WIRE_ALLOW_TACZ_MELEE;
    public static final ModConfigSpec.BooleanValue RAZOR_WIRE_DESTROY_BY_EXPLOSIONS;
    public static final ModConfigSpec.BooleanValue RAZOR_WIRE_ELECTRIFY_BY_BANDIT;

    // Entry tripwire trap
    public static final ModConfigSpec.IntValue ENTRY_TRAP_MOUNT_TICKS;
    public static final ModConfigSpec.DoubleValue ENTRY_TRAP_MAX_RANGE;
    public static final ModConfigSpec.DoubleValue ENTRY_TRAP_DAMAGE;
    public static final ModConfigSpec.DoubleValue ENTRY_TRAP_BLAST_RADIUS;
    public static final ModConfigSpec.IntValue ENTRY_TRAP_TRIGGER_DELAY_TICKS;
    public static final ModConfigSpec.BooleanValue ENTRY_TRAP_SHOW_LASER;
    public static final ModConfigSpec.BooleanValue ENTRY_TRAP_FLASH_ON_ARM;
    public static final ModConfigSpec.IntValue ENTRY_TRAP_LASER_PARTICLE_INTERVAL;
    public static final ModConfigSpec.BooleanValue ENTRY_TRAP_TRIGGER_ON_MOBS;
    public static final ModConfigSpec.BooleanValue ENTRY_TRAP_TRIGGER_ON_TEAMMATES;
    public static final ModConfigSpec.BooleanValue ENTRY_TRAP_TRIGGER_ON_OWNER;
    public static final ModConfigSpec.BooleanValue ENTRY_TRAP_DAMAGE_TEAMMATES;
    public static final ModConfigSpec.BooleanValue ENTRY_TRAP_BREAK_BARRICADE;
    public static final ModConfigSpec.DoubleValue ENTRY_TRAP_CARVE_RADIUS;
    public static final ModConfigSpec.BooleanValue ENTRY_TRAP_RETURN_ON_PICKUP;

    // Recon drone
    public static final ModConfigSpec.DoubleValue DRONE_HEALTH;
    public static final ModConfigSpec.DoubleValue DRONE_SPEED;
    public static final ModConfigSpec.DoubleValue DRONE_JUMP_UP;
    public static final ModConfigSpec.DoubleValue DRONE_JUMP_FORWARD;
    public static final ModConfigSpec.IntValue DRONE_JUMP_COOLDOWN_TICKS;
    public static final ModConfigSpec.IntValue DRONE_MAX_PER_PLAYER;
    public static final ModConfigSpec.BooleanValue DRONE_AUTO_CONNECT_ON_THROW;
    public static final ModConfigSpec.BooleanValue DRONE_EXIT_ON_PLAYER_DAMAGE;
    public static final ModConfigSpec.DoubleValue DRONE_SCAN_RANGE;
    public static final ModConfigSpec.IntValue DRONE_SCAN_COOLDOWN_TICKS;
    public static final ModConfigSpec.IntValue DRONE_SCAN_GLOW_TICKS;
    public static final ModConfigSpec.BooleanValue DRONE_SCAN_MOBS;
    public static final ModConfigSpec.BooleanValue DRONE_DESTROY_ON_BANDIT;
    public static final ModConfigSpec.BooleanValue DRONE_TRIGGERS_ENTRY_TRAPS;
    public static final ModConfigSpec.BooleanValue DRONE_RETURN_ON_PICKUP;
    public static final ModConfigSpec.DoubleValue DRONE_THROW_VELOCITY;

    // Tactical match engine & defuser
    public static final ModConfigSpec.IntValue MATCH_CHOOSING_SECONDS;
    public static final ModConfigSpec.IntValue MATCH_PREP_SECONDS;
    public static final ModConfigSpec.IntValue MATCH_ACTION_SECONDS;
    public static final ModConfigSpec.IntValue MATCH_DEFUSE_TIMER_SECONDS;
    public static final ModConfigSpec.IntValue MATCH_ROUND_END_SECONDS;
    public static final ModConfigSpec.IntValue MATCH_PLANT_TICKS;
    public static final ModConfigSpec.IntValue MATCH_DEFUSE_TICKS;
    public static final ModConfigSpec.IntValue MATCH_ROUNDS_TO_WIN;
    public static final ModConfigSpec.IntValue MATCH_SWAP_AFTER_ROUNDS;
    public static final ModConfigSpec.DoubleValue MATCH_DEFAULT_SITE_RADIUS;
    public static final ModConfigSpec.BooleanValue MATCH_AUTO_RESET_MAP;
    public static final ModConfigSpec.BooleanValue MATCH_GIVE_PREP_DRONES;
    public static final ModConfigSpec.BooleanValue MATCH_INVULNERABLE_IN_PREP;
    public static final ModConfigSpec.BooleanValue MATCH_FRIENDLY_FIRE;
    public static final ModConfigSpec.BooleanValue MATCH_UNIQUE_KITS_PER_TEAM;
    public static final ModConfigSpec.ConfigValue<String> MATCH_DEFAULT_PLAYER_STATUS;
    public static final ModConfigSpec.BooleanValue ENABLE_GLOBAL_KITS;

    // Team Leader Squad Operator
    public static final ModConfigSpec.IntValue SQUAD_DEFAULT_COUNT;
    public static final ModConfigSpec.IntValue SQUAD_MAX_COUNT;
    public static final ModConfigSpec.DoubleValue SQUAD_BOT_HP;
    public static final ModConfigSpec.DoubleValue SQUAD_DETECT_RANGE;
    public static final ModConfigSpec.DoubleValue SQUAD_ACCURACY_MULTIPLIER;
    public static final ModConfigSpec.DoubleValue SQUAD_DAMAGE_MULTIPLIER;
    public static final ModConfigSpec.IntValue SQUAD_DEPLOY_COOLDOWN_TICKS;
    public static final ModConfigSpec.BooleanValue SQUAD_TARGET_HOSTILE_MOBS;

    // Foam launcher
    public static final ModConfigSpec.DoubleValue FOAM_BLOB_RADIUS;
    public static final ModConfigSpec.DoubleValue FOAM_HP;
    public static final ModConfigSpec.DoubleValue FOAM_HARDNESS;
    public static final ModConfigSpec.IntValue FOAM_COOLDOWN_TICKS;
    public static final ModConfigSpec.IntValue FOAM_ENTITY_SLOW_TICKS;

    // Biometric heartbeat sensor
    public static final ModConfigSpec.DoubleValue PULSE_RANGE;
    public static final ModConfigSpec.IntValue PULSE_SCAN_INTERVAL_TICKS;
    public static final ModConfigSpec.BooleanValue PULSE_DETECT_MOBS;
    public static final ModConfigSpec.BooleanValue PULSE_DETECT_SAME_TEAM;
    public static final ModConfigSpec.BooleanValue PULSE_SHARE_WITH_TEAM;
    public static final ModConfigSpec.DoubleValue PULSE_TEAM_SHARE_RANGE;
    public static final ModConfigSpec.BooleanValue PULSE_JAMMED_BY_MUTE;
    public static final ModConfigSpec.BooleanValue PULSE_AUDIBLE_HUM;

    // Tactical target scanner (LOS + battery + MedSystem + TaCZ ammo)
    public static final ModConfigSpec.DoubleValue SCANNER_RANGE;
    public static final ModConfigSpec.DoubleValue SCANNER_FOV_HALF_ANGLE;
    public static final ModConfigSpec.IntValue SCANNER_UPDATE_INTERVAL_TICKS;
    public static final ModConfigSpec.DoubleValue SCANNER_DRAIN_PER_SECOND;
    public static final ModConfigSpec.DoubleValue SCANNER_RECHARGE_PER_SECOND;
    public static final ModConfigSpec.BooleanValue SCANNER_DETECT_MOBS;
    public static final ModConfigSpec.BooleanValue SCANNER_DETECT_SAME_TEAM;
    public static final ModConfigSpec.BooleanValue SCANNER_JAMMED_BY_MUTE;

    // Signal hacker (Dokkaebi-style)
    public static final ModConfigSpec.IntValue SIGNAL_HACKER_HACK_TICKS;
    public static final ModConfigSpec.IntValue SIGNAL_HACKER_COOLDOWN_TICKS;
    public static final ModConfigSpec.IntValue SIGNAL_HACKER_FAIL_COOLDOWN_TICKS;
    public static final ModConfigSpec.IntValue SIGNAL_HACKER_RING_TICKS;
    public static final ModConfigSpec.IntValue SIGNAL_HACKER_SILENCE_TICKS;
    public static final ModConfigSpec.DoubleValue SIGNAL_HACKER_OVERLOAD_DAMAGE;
    public static final ModConfigSpec.BooleanValue SIGNAL_HACKER_BLOCKED_BY_MUTE;

    // Cluster charge (Fuze-style)
    public static final ModConfigSpec.IntValue CLUSTER_DRILL_TICKS;
    public static final ModConfigSpec.IntValue CLUSTER_PUCK_COUNT;
    public static final ModConfigSpec.IntValue CLUSTER_FIRE_INTERVAL_TICKS;
    public static final ModConfigSpec.IntValue CLUSTER_PUCK_FUSE_TICKS;
    public static final ModConfigSpec.DoubleValue CLUSTER_PUCK_DAMAGE;
    public static final ModConfigSpec.DoubleValue CLUSTER_PUCK_RADIUS;
    public static final ModConfigSpec.DoubleValue CLUSTER_LAUNCH_SPEED;
    public static final ModConfigSpec.DoubleValue CLUSTER_MAX_HARDNESS;
    public static final ModConfigSpec.BooleanValue CLUSTER_ALLOW_CASTLE;
    public static final ModConfigSpec.DoubleValue CLUSTER_CARVE_RADIUS;

    // Sticky recon cam (Valkyrie-style)
    public static final ModConfigSpec.DoubleValue STICKY_CAM_HEALTH;
    public static final ModConfigSpec.IntValue STICKY_CAM_MAX_PER_PLAYER;
    public static final ModConfigSpec.DoubleValue STICKY_CAM_THROW_VELOCITY;
    public static final ModConfigSpec.BooleanValue STICKY_CAM_RETURN_ON_PICKUP;

    // Toxic gas canister (Smoke-style)
    public static final ModConfigSpec.DoubleValue GAS_THROW_VELOCITY;
    public static final ModConfigSpec.DoubleValue GAS_RADIUS;
    public static final ModConfigSpec.IntValue GAS_DURATION_TICKS;
    public static final ModConfigSpec.DoubleValue GAS_DAMAGE_PER_TICK;
    public static final ModConfigSpec.IntValue GAS_DAMAGE_INTERVAL_TICKS;
    public static final ModConfigSpec.BooleanValue GAS_IMMUNE_OWNER;
    public static final ModConfigSpec.BooleanValue GAS_DAMAGE_TEAMMATES;
    public static final ModConfigSpec.BooleanValue GAS_RETURN_ON_PICKUP;

    // Demolition drone (Flores-style)
    public static final ModConfigSpec.DoubleValue DEMO_DRONE_HEALTH;
    public static final ModConfigSpec.DoubleValue DEMO_DRONE_SPEED;
    public static final ModConfigSpec.IntValue DEMO_DRONE_DRIVE_TICKS;
    public static final ModConfigSpec.IntValue DEMO_DRONE_FUSE_TICKS;
    public static final ModConfigSpec.DoubleValue DEMO_DRONE_BREACH_RADIUS;
    public static final ModConfigSpec.DoubleValue DEMO_DRONE_DAMAGE_RADIUS;
    public static final ModConfigSpec.DoubleValue DEMO_DRONE_DAMAGE;
    public static final ModConfigSpec.DoubleValue DEMO_DRONE_MAX_HARDNESS;

    // Holographic decoy (Iana-style)
    public static final ModConfigSpec.DoubleValue HOLO_DECOY_SPEED;
    public static final ModConfigSpec.IntValue HOLO_DECOY_DURATION_TICKS;
    public static final ModConfigSpec.IntValue HOLO_DECOY_CANCEL_COOLDOWN_TICKS;
    public static final ModConfigSpec.IntValue HOLO_DECOY_DESTROY_COOLDOWN_TICKS;
    public static final ModConfigSpec.BooleanValue HOLO_DECOY_DESTROY_ON_MUTE;
    public static final ModConfigSpec.BooleanValue HOLO_DECOY_DESTROY_ON_BANDIT;

    // Rappel hook
    public static final ModConfigSpec.DoubleValue RAPPEL_MAX_RANGE;
    public static final ModConfigSpec.IntValue RAPPEL_MAX_ROPE_LENGTH;
    public static final ModConfigSpec.DoubleValue RAPPEL_CLIMB_SPEED;
    public static final ModConfigSpec.DoubleValue RAPPEL_STRAFE_SPEED;
    public static final ModConfigSpec.DoubleValue RAPPEL_MAX_SWING_BLOCKS;

    // Map reset (/breach reset)
    public static final ModConfigSpec.BooleanValue ENABLE_AUTO_RESET_TRACKING;
    public static final ModConfigSpec.IntValue RESET_MAX_TRACKED_BLOCKS;

    // Realistic Mag Discard (TaCZ)
    public static final ModConfigSpec.BooleanValue ENABLE_REALISTIC_MAG_DISCARD;
    public static final ModConfigSpec.BooleanValue REALISTIC_RELOAD_KEEP_CHAMBER;
    public static final ModConfigSpec.BooleanValue REALISTIC_RELOAD_IGNORE_CREATIVE;
    public static final ModConfigSpec.BooleanValue REALISTIC_RELOAD_SHOW_MESSAGE;
    public static final ModConfigSpec.ConfigValue<List<? extends String>> REALISTIC_RELOAD_IGNORED_TYPES;
    public static final ModConfigSpec.ConfigValue<List<? extends String>> REALISTIC_RELOAD_IGNORED_GUNS;
    public static final ModConfigSpec.ConfigValue<List<? extends String>> REALISTIC_RELOAD_FORCED_GUNS;
    public static final ModConfigSpec.BooleanValue REALISTIC_RELOAD_LOG_EVENTS;

    // Twin-Shell (Skopos-style)
    public static final ModConfigSpec.DoubleValue TWIN_SHELL_HEALTH;
    public static final ModConfigSpec.DoubleValue TWIN_SHELL_SHIELD_DOT;
    public static final ModConfigSpec.IntValue TWIN_SHELL_SWAP_TICKS;
    public static final ModConfigSpec.IntValue TWIN_SHELL_SWAP_COOLDOWN_TICKS;
    public static final ModConfigSpec.BooleanValue TWIN_SHELL_SEPARATE_HEALTH;
    public static final ModConfigSpec.BooleanValue TWIN_SHELL_BLOCKED_BY_MUTE;
    public static final ModConfigSpec.BooleanValue TWIN_SHELL_ALLOW_RECALL;
    public static final ModConfigSpec.BooleanValue TWIN_SHELL_ALLOW_REDEPLOY_AFTER_DESTROY;

    // Acoustic Dampener / Silent Step (Caveira-style)
    public static final ModConfigSpec.BooleanValue SILENT_STEP_REQUIRE_PISTOL;
    public static final ModConfigSpec.ConfigValue<List<? extends String>> SILENT_STEP_EXTRA_PISTOLS;
    public static final ModConfigSpec.DoubleValue SILENT_STEP_DRAIN_PER_SECOND;
    public static final ModConfigSpec.DoubleValue SILENT_STEP_RECHARGE_PER_SECOND;
    public static final ModConfigSpec.DoubleValue SILENT_STEP_MIN_CHARGE_PERCENT;
    public static final ModConfigSpec.IntValue SILENT_STEP_SPEED_AMPLIFIER;
    public static final ModConfigSpec.BooleanValue SILENT_STEP_MUTE_RAZOR_WIRE;
    public static final ModConfigSpec.BooleanValue SILENT_STEP_JAMMED_BY_MUTE;
    public static final ModConfigSpec.BooleanValue SILENT_STEP_INTERROGATION_PING;
    public static final ModConfigSpec.DoubleValue SILENT_STEP_INTERROGATION_RANGE;
    public static final ModConfigSpec.IntValue SILENT_STEP_INTERROGATION_GLOW_TICKS;

    // Footprint Visor (Jackal-style, no wallhack scan)
    public static final ModConfigSpec.IntValue VISOR_FOOTPRINT_LIFETIME_SECONDS;
    public static final ModConfigSpec.DoubleValue VISOR_RANGE;
    public static final ModConfigSpec.DoubleValue VISOR_STEP_SPACING;
    public static final ModConfigSpec.BooleanValue VISOR_SHOW_TEAMMATES;
    public static final ModConfigSpec.BooleanValue VISOR_DETECT_MOBS;
    public static final ModConfigSpec.IntValue VISOR_DAMAGE_STATIC_TICKS;
    public static final ModConfigSpec.BooleanValue VISOR_JAMMED_BY_MUTE;

    // Chisels & Bits integration
    public static final ModConfigSpec.BooleanValue ENABLE_CHISEL_HOLES;
    public static final ModConfigSpec.BooleanValue CANCEL_BULLET_HOLE_ON_CARVE;
    public static final ModConfigSpec.DoubleValue MIN_HOLE_RADIUS;
    public static final ModConfigSpec.DoubleValue MAX_HOLE_RADIUS;
    public static final ModConfigSpec.IntValue CARVE_DEPTH_BITS;
    public static final ModConfigSpec.DoubleValue COLLAPSE_THRESHOLD;

    public record BlockSpec(float hp, float hardness) {}

    private record ParsedBlock(boolean tag, ResourceLocation id, BlockSpec spec) {}
    private record TagEntry(TagKey<Block> tag, BlockSpec spec) {}
    private record ParsedPower(ResourceLocation id, float power) {}

    private enum SpecialtyTargetType { BLOCK, TAG, WOOD_BARRICADE, CASTLE_BARRICADE, ANY_BARRICADE }
    private record SpecialtyRule(
            ResourceLocation ammoId,
            SpecialtyTargetType targetType,
            @Nullable ResourceLocation blockId,
            @Nullable TagKey<Block> tag,
            float multiplier
    ) {}

    static {
        ModConfigSpec.Builder b = new ModConfigSpec.Builder();

        BLOCK_HEALTH = b
                .comment(
                        "Blocks that can be shot or blown apart, with their HP and optional Hardness.",
                        "Format: \"modid:block=hp\" or \"modid:block=hp,hardness\" (also works with #tags).")
                .defineListAllowEmpty("blockHealth",
                        List.of(
                                "minecraft:glass=5,0.5",
                                "#minecraft:planks=20,1.0",
                                "minecraft:bricks=60,2.0",
                                "minecraft:stone_bricks=60,2.5",
                                "minecraft:iron_block=120,4.0"
                        ),
                        () -> "minecraft:dirt=10,1.0",
                        BreachConfig::isValidBlockEntry);

        DAMAGE_MULTIPLIER = b.defineInRange("damageMultiplier", 1.0, 0.0, 100000.0);
        DROP_BLOCKS = b.define("dropBlocks", false);

        b.push("calibers");
        AMMO_PENETRATION = b.defineListAllowEmpty("ammoPenetration",
                List.of(
                        "tacz:9mm=1.0",
                        "tacz:45acp=1.0",
                        "tacz:12g=1.5",
                        "tacz:556x45=2.0",
                        "tacz:545x39=2.0",
                        "tacz:762x39=2.5",
                        "tacz:308=3.0",
                        "tacz:762x54=3.0",
                        "tacz:338=4.0",
                        "tacz:50bmg=5.0",
                        "tacz:rpg_rocket=10.0",
                        "superbwarfare:handgun_ammo=1.0",
                        "superbwarfare:shotgun_ammo=1.5",
                        "superbwarfare:rifle_ammo=2.0",
                        "superbwarfare:sniper_ammo=3.5",
                        "superbwarfare:heavy_ammo=4.5"
                ),
                () -> "tacz:9mm=1.0",
                BreachConfig::isValidPowerEntry);
        DEFAULT_AMMO_PENETRATION = b.defineInRange("defaultAmmoPenetration", 1.0, 0.0, 100000.0);
        AMMO_BLOCK_MULTIPLIERS = b.defineListAllowEmpty("ammoBlockMultipliers",
                List.of(
                        "tacz:12g,#minecraft:planks=3.0",
                        "tacz:12g,breachable:barricade=2.5",
                        "tacz:50bmg,minecraft:bricks=2.0",
                        "tacz:50bmg,breachable:castle_barricade=2.0",
                        "superbwarfare:shotgun_ammo,#minecraft:planks=3.0",
                        "superbwarfare:shotgun_ammo,breachable:barricade=2.5"
                ),
                () -> "tacz:12g,#minecraft:planks=3.0",
                BreachConfig::isValidSpecialtyEntry);
        LOG_AMMO_IDS = b.define("logAmmoIds", false);
        ENABLE_SUPERB_WARFARE_COMPAT = b
                .comment("Enable Chisels & Bits breaching, wallbangs, and realistic reload support for Superb Warfare guns.")
                .define("enableSuperbWarfareCompat", true);
        b.pop();

        b.push("wallbangs");
        ENABLE_WALLBANGS = b.define("enableWallbangs", true);
        WALLBANG_DAMAGE_MULTIPLIER = b.defineInRange("wallDamageMultiplier", 0.6, 0.0, 100000.0);
        WALLBANG_BARRICADE_DAMAGE_MULTIPLIER = b.defineInRange("barricadeDamageMultiplier", 0.85, 0.0, 100000.0);
        WALLBANG_MAX_WALLS = b.defineInRange("maxWallsPerBullet", 2, 1, 512);
        WALLBANG_HEADSHOT_MULTIPLIER = b.defineInRange("headshotMultiplier", 1.5, 0.0, 100000.0);
        b.pop();

        b.push("explosions");
        ENABLE_EXPLOSION_BREACHING = b.define("enableExplosionBreaching", true);
        ONLY_BLOCK_BREAKING_EXPLOSIONS = b.define("onlyBlockBreakingExplosions", false);
        PREVENT_VANILLA_EXPLOSION_DESTRUCTION = b.define("preventVanillaExplosionDestruction", true);
        MIN_EXPLOSION_RADIUS = b.defineInRange("minExplosionRadius", 0.5, 0.0, 512.0);
        EXPLOSION_RADIUS_MULTIPLIER = b.defineInRange("explosionRadiusMultiplier", 0.35, 0.01, 100000.0);
        MAX_EXPLOSION_RADIUS = b.defineInRange("maxExplosionRadius", 3.5, 0.01, 512.0);
        EXPLOSION_CORE_RATIO = b.defineInRange("explosionCoreRatio", 0.45, 0.0, 1.0);
        EXPLOSION_JAGGEDNESS_BITS = b.defineInRange("explosionJaggednessBits", 1.5, 0.0, 512.0);
        EXPLOSION_DAMAGE_MULTIPLIER = b.defineInRange("explosionDamageMultiplier", 30.0, 0.0, 100000.0);
        EXPLOSION_PENETRATION_PER_RADIUS = b.defineInRange("explosionPenetrationPerRadius", 0.85, 0.0, 100000.0);
        EXPLOSION_ENTITY_PENETRATION = b.defineListAllowEmpty("explosionEntityPenetration",
                List.of(
                        "minecraft:tnt=5.0",
                        "minecraft:tnt_minecart=5.0",
                        "superbwarfare:hand_grenade=2.5",
                        "superbwarfare:rgo_grenade=2.5",
                        "superbwarfare:m67_grenade=2.5",
                        "superbwarfare:c4=6.0"
                ),
                () -> "minecraft:tnt=5.0",
                BreachConfig::isValidPowerEntry);
        LOG_EXPLOSIONS = b.define("logExplosions", false);
        b.pop();

        b.push("barricades");
        BARRICADE_MAX_WIDTH = b.defineInRange("maxWidth", 3, 1, 512);
        BARRICADE_MAX_HEIGHT = b.defineInRange("maxHeight", 3, 1, 512);
        BARRICADE_TICKS_PER_SLAT = b.defineInRange("ticksPerSlat", 2, 1, 1000000);
        BARRICADE_MELEE_HITS = b.defineInRange("meleeHitsToBreak", 3, 1, 512);
        BARRICADE_HP = b.defineInRange("barricadeHp", 15.0, 0.01, 100000.0);
        BARRICADE_HARDNESS = b.defineInRange("barricadeHardness", 0.5, 0.0, 100000.0);
        BARRICADE_RETURN_ON_TEARDOWN = b.define("returnItemOnTeardown", true);
        BARRICADE_COLLAPSE_FRACTION = b.defineInRange("collapseDestroyedFraction", 0.5, 0.0, 1.0);
        CASTLE_MELEE_HITS = b.defineInRange("castleMeleeHitsToBreak", 9, 1, 512);
        CASTLE_HP = b.defineInRange("castleHp", 120.0, 0.01, 100000.0);
        CASTLE_HARDNESS = b.defineInRange("castleHardness", 4.5, 0.0, 100000.0);
        CASTLE_COLLAPSE_FRACTION = b.defineInRange("castleCollapseDestroyedFraction", 0.65, 0.0, 1.0);
        CASTLE_MELEE_CARVES_HOLES = b.define("castleMeleeCarvesHoles", false);
        NORMAL_MELEE_POWER = b.defineInRange("normalMeleePower", 1.0, 0.0, 512.0);
        TACZ_MELEE_POWER = b.defineInRange("taczMeleePower", 1.0, 0.0, 512.0);
        TACZ_MELEE_RANGE = b.defineInRange("taczMeleeRange", 3.2, 0.01, 512.0);
        MELEE_HOLE_RADIUS_BITS = b.defineInRange("meleeHoleRadiusBits", 5.5, 0.01, 512.0);
        b.pop();

        b.push("thermite");
        THERMITE_WIDTH = b.defineInRange("width", 2, 1, 512);
        THERMITE_HEIGHT = b.defineInRange("height", 3, 1, 512);
        THERMITE_DEPTH = b.defineInRange("depth", 1, 1, 512);
        THERMITE_BURN_TICKS = b.defineInRange("burnTicks", 60, 0, 1000000);
        THERMITE_PENETRATION = b.defineInRange("penetration", 10.0, 0.0, 100000.0);
        THERMITE_BREACH_UNCONFIGURED = b.define("breachUnconfiguredBlocks", false);
        THERMITE_ENTITY_DAMAGE = b.defineInRange("entityDamage", 10.0, 0.0, 100000.0);
        THERMITE_BORDER_CARVE_BITS = b.defineInRange("borderCarveBits", 2.5, 0.0, 512.0);
        b.pop();

        b.push("reinforcements");
        REINFORCEMENT_WIDTH = b.defineInRange("width", 2, 1, 512);
        REINFORCEMENT_HEIGHT = b.defineInRange("height", 3, 1, 512);
        REINFORCEMENT_TICKS_PER_SLAT = b.defineInRange("ticksPerSlat", 2, 1, 1000000);
        REINFORCEMENT_HP = b.defineInRange("hp", 500.0, 0.01, 100000.0);
        REINFORCEMENT_HARDNESS = b.defineInRange("hardness", 8.0, 0.0, 100000.0);
        REINFORCEMENT_MAX_SOURCE_HARDNESS = b.defineInRange("maxSourceBlockHardness", 3.0, 0.0, 100000.0);
        REINFORCEMENT_ALLOW_TEARDOWN = b.define("allowTeardownInSurvival", false);
        REINFORCEMENT_ALLOW_UNCONFIGURED = b.define("allowUnconfiguredWallBlocks", true);
        b.pop();

        b.push("bandit");
        BANDIT_ELECTRIFY_CASTLE = b.define("electrifyCastleBarricades", true);
        BANDIT_SHOCK_DAMAGE = b.defineInRange("shockDamage", 2.0, 0.0, 100000.0);
        BANDIT_SHOCK_INTERVAL_TICKS = b.defineInRange("shockIntervalTicks", 15, 1, 1000000);
        BANDIT_DESTROY_THERMITE = b.define("destroyThermiteCharges", true);
        BANDIT_RETURN_ON_PICKUP = b.define("returnItemOnPickup", true);
        b.pop();

        b.push("sledge");
        SLEDGE_WIDTH = b.defineInRange("wallBreachWidth", 2, 1, 512);
        SLEDGE_HEIGHT = b.defineInRange("wallBreachHeight", 2, 1, 512);
        SLEDGE_DEPTH = b.defineInRange("wallBreachDepth", 1, 1, 512);
        SLEDGE_COOLDOWN_TICKS = b.defineInRange("cooldownTicks", 25, 0, 1000000);
        SLEDGE_MAX_HARDNESS = b.defineInRange("maxBreakableHardness", 3.0, 0.0, 100000.0);
        SLEDGE_BREAK_CASTLE = b.define("oneHitCastleBarricades", true);
        SLEDGE_BORDER_CARVE_BITS = b.defineInRange("borderCarveBits", 2.0, 0.0, 512.0);
        b.pop();

        b.push("verticalPlay");
        ENABLE_VERTICAL_PLAY_FLOORS = b.define("enableVerticalPlayFloors", true);
        VERTICAL_PLAY_FLOORS = b.defineListAllowEmpty("verticalPlayFloors",
                List.of("minecraft:spruce_planks", "minecraft:birch_planks", "minecraft:dark_oak_planks"),
                () -> "minecraft:spruce_planks",
                BreachConfig::isValidBlockOrTag);
        VERTICAL_PLAY_REQUIRE_AIR_BELOW = b.define("requireAirBelow", true);
        VERTICAL_PLAY_BEAMS_ALONG_X = b.define("beamsAlongX", true);
        b.pop();

        b.push("mira");
        MIRA_WIDTH = b.defineInRange("width", 2, 1, 512);
        MIRA_HARDNESS = b.defineInRange("hardness", 9.0, 0.0, 100000.0);
        MIRA_POP_DELAY_TICKS = b.defineInRange("popDelayTicks", 20, 0, 1000000);
        MIRA_ALLOW_SOFT_WALLS = b.define("allowSoftWalls", true);
        b.pop();

        b.push("mute");
        MUTE_RADIUS = b.defineInRange("jammerRadius", 4.5, 0.01, 512.0);
        MUTE_FREEZE_DRONES = b.define("freezeDrones", true);
        MUTE_APPLY_STATIC_TO_PILOT = b.define("applyStaticToPilot", true);
        MUTE_BLOCK_THERMITE = b.define("blockThermitePlacement", true);
        MUTE_CANCEL_ACTIVE_THERMITE = b.define("cancelActiveThermite", true);
        MUTE_SHOW_RADIUS_PARTICLES = b.define("showRadiusParticles", true);
        MUTE_RETURN_ON_PICKUP = b.define("returnItemOnPickup", true);
        MUTE_AUTO_DETECT_DRONES = b.define("autoDetectDrones", true);
        MUTE_DRONE_ENTITIES = b.defineListAllowEmpty("droneEntityIds",
                List.of("superbwarfare:drone", "superbwarfare:fpv_drone", "superbwarfare:recon_drone"),
                () -> "superbwarfare:drone",
                BreachConfig::isValidResourceLocation);
        MUTE_LOG_NEARBY_ENTITIES = b.define("logNearbyEntities", false);
        b.pop();

        b.push("emp");
        EMP_RADIUS = b.defineInRange("radius", 5.5, 0.01, 512.0);
        EMP_FUSE_TICKS = b.defineInRange("fuseTicks", 25, 0, 1000000);
        EMP_DISABLE_TICKS = b.defineInRange("disableDurationTicks", 240, 0, 1000000);
        EMP_DESTROY_GADGETS = b.define("destroyGadgetsInsteadOfDisable", false);
        EMP_AFFECT_DRONES = b.define("affectDrones", true);
        EMP_DRONE_DAMAGE = b.defineInRange("droneDamage", 20.0, 0.0, 100000.0);
        EMP_COOLDOWN_TICKS = b.defineInRange("throwCooldownTicks", 20, 0, 1000000);
        b.pop();

        b.push("impactGrenade");
        IMPACT_BREACH_RADIUS = b.defineInRange("breachRadiusBlocks", 1.75, 0.01, 512.0);
        IMPACT_PENETRATION = b.defineInRange("penetration", 3.2, 0.0, 100000.0);
        IMPACT_ENTITY_DAMAGE = b.defineInRange("entityDamage", 8.0, 0.0, 100000.0);
        IMPACT_DAMAGE_RADIUS = b.defineInRange("damageRadiusBlocks", 3.2, 0.01, 100000.0);
        IMPACT_THROW_VELOCITY = b.defineInRange("throwVelocity", 1.65, 0.0, 512.0);
        IMPACT_COOLDOWN_TICKS = b.defineInRange("throwCooldownTicks", 20, 0, 1000000);
        IMPACT_DESTROY_BARRICADES = b.define("destroyBarricades", true);
        IMPACT_DESTROY_CASTLE = b.define("destroyArmorPanels", true);
        IMPACT_DESTROY_GADGETS = b.define("destroyGadgets", true);
        b.pop();

        b.push("breachCharge");
        BREACH_CHARGE_WIDTH = b.defineInRange("width", 2, 1, 512);
        BREACH_CHARGE_HEIGHT = b.defineInRange("height", 3, 1, 512);
        BREACH_CHARGE_DEPTH = b.defineInRange("depth", 1, 1, 512);
        BREACH_CHARGE_MAX_HARDNESS = b.defineInRange("maxBreakableHardness", 3.5, 0.0, 100000.0);
        BREACH_CHARGE_BREAK_CASTLE = b.define("breakCastleBarricades", true);
        BREACH_CHARGE_DETONATION_DELAY_TICKS = b.defineInRange("detonationDelayTicks", 12, 0, 1000000);
        BREACH_CHARGE_FRONT_DAMAGE = b.defineInRange("frontSideDamage", 4.0, 0.0, 100000.0);
        BREACH_CHARGE_BACK_DAMAGE = b.defineInRange("backSideDamage", 14.0, 0.0, 100000.0);
        BREACH_CHARGE_BORDER_CARVE_BITS = b.defineInRange("borderCarveBits", 2.0, 0.0, 512.0);
        BREACH_CHARGE_RETURN_ON_PICKUP = b.define("returnItemOnPickup", true);
        b.pop();

        b.push("deployableShield");
        SHIELD_BULLET_HARDNESS = b.defineInRange("bulletHardness", 7.0, 0.0, 100000.0);
        SHIELD_EXPLOSION_HARDNESS = b.defineInRange("explosionHardness", 2.0, 0.0, 100000.0);
        SHIELD_RETURN_ON_PICKUP = b.define("returnItemOnPickup", true);
        b.pop();

        b.push("razorWire");
        RAZOR_WIRE_MELEE_HITS = b.defineInRange("meleeHitsToBreak", 2, 1, 512);
        RAZOR_WIRE_SLOW_AMPLIFIER = b.defineInRange("slownessAmplifier", 2, -1, 255);
        RAZOR_WIRE_PREVENT_SPRINT = b.define("preventSprint", true);
        RAZOR_WIRE_SLOW_TEAMMATES = b.define("slowTeammates", false);
        RAZOR_WIRE_SOUND_INTERVAL_TICKS = b.defineInRange("soundIntervalTicks", 8, 1, 1000000);
        RAZOR_WIRE_SOUND_VOLUME = b.defineInRange("soundVolume", 1.15, 0.0, 512.0);
        RAZOR_WIRE_CONTACT_DAMAGE = b.defineInRange("contactDamage", 0.0, 0.0, 100000.0);
        RAZOR_WIRE_DAMAGE_INTERVAL_TICKS = b.defineInRange("damageIntervalTicks", 20, 1, 1000000);
        RAZOR_WIRE_RETURN_ON_PICKUP = b.define("returnItemOnPickup", true);
        RAZOR_WIRE_ALLOW_TACZ_MELEE = b.define("allowTaczMelee", true);
        RAZOR_WIRE_DESTROY_BY_EXPLOSIONS = b.define("destroyByExplosions", true);
        RAZOR_WIRE_ELECTRIFY_BY_BANDIT = b.define("electrifyByShockBattery", true);
        b.pop();

        b.push("entryTrap");
        ENTRY_TRAP_MOUNT_TICKS = b
                .comment("Duration of the 2-step mounting animation in ticks before the laser arms (24 ticks = 1.2s).")
                .defineInRange("mountAnimationTicks", 24, 0, 1000000);
        ENTRY_TRAP_MAX_RANGE = b
                .comment("Maximum laser beam length in blocks across doorways/windows.")
                .defineInRange("maxLaserRangeBlocks", 3.0, 0.01, 512.0);
        ENTRY_TRAP_DAMAGE = b
                .comment("Maximum explosion damage when an enemy crosses the laser (12.0 = 6 hearts; 20.0+ = lethal).")
                .defineInRange("explosionDamage", 12.0, 0.0, 100000.0);
        ENTRY_TRAP_BLAST_RADIUS = b
                .comment("Damage radius in blocks around the triggered trap.")
                .defineInRange("blastRadiusBlocks", 2.8, 0.01, 512.0);
        ENTRY_TRAP_TRIGGER_DELAY_TICKS = b
                .comment("Brief delay in ticks between laser trip click and detonation (2 ticks = 0.1s).")
                .defineInRange("triggerDelayTicks", 2, 0, 1000000);
        ENTRY_TRAP_SHOW_LASER = b
                .comment("If true, permanently shows red laser dust particles across the doorway (default false = stealth like R6).")
                .define("showLaserBeam", false);
        ENTRY_TRAP_FLASH_ON_ARM = b
                .comment("If true, briefly flashes the laser line once right when the trap finishes arming.")
                .define("flashLaserOnArm", true);
        ENTRY_TRAP_LASER_PARTICLE_INTERVAL = b
                .comment("Ticks between laser beam particle refreshes (higher = fainter laser).")
                .defineInRange("laserParticleIntervalTicks", 6, 1, 1000000);
        ENTRY_TRAP_TRIGGER_ON_MOBS = b
                .comment("If true, mobs/animals also trigger the laser (handy for singleplayer testing).")
                .define("triggerOnMobs", true);
        ENTRY_TRAP_TRIGGER_ON_TEAMMATES = b
                .comment("If false, players on the same scoreboard team do not trip the laser.")
                .define("triggerOnTeammates", false);
        ENTRY_TRAP_TRIGGER_ON_OWNER = b
                .comment("If false, the player who placed the trap will not trip it.")
                .define("triggerOnOwner", false);
        ENTRY_TRAP_DAMAGE_TEAMMATES = b
                .comment("If false, teammates caught near the blast do not take damage.")
                .define("damageTeammates", false);
        ENTRY_TRAP_BREAK_BARRICADE = b
                .comment("If true, detonating a trap shatters adjacent wooden barricades.")
                .define("breakWoodenBarricade", true);
        ENTRY_TRAP_CARVE_RADIUS = b
                .comment("Chisel chip radius on soft walls next to the trap (0.0 = no wall carving).")
                .defineInRange("wallCarveRadiusBlocks", 0.85, 0.0, 512.0);
        ENTRY_TRAP_RETURN_ON_PICKUP = b
                .comment("If true, Shift+Right-Clicking your own trap returns the item in Survival.")
                .define("returnItemOnPickup", true);
        b.pop();

        b.push("reconDrone");
        DRONE_HEALTH = b
                .comment("Health points of a Recon Drone (4.0 = 1 gunshot destroys it).")
                .defineInRange("health", 4.0, 0.01, 100000.0);
        DRONE_SPEED = b
                .comment("Horizontal driving speed of the Recon Drone.")
                .defineInRange("driveSpeed", 0.36, 0.0, 512.0);
        DRONE_JUMP_UP = b
                .comment("Vertical jump impulse of the Recon Drone.")
                .defineInRange("jumpUpImpulse", 0.52, 0.0, 512.0);
        DRONE_JUMP_FORWARD = b
                .comment("Forward boost impulse when jumping with the Recon Drone.")
                .defineInRange("jumpForwardBoost", 0.35, 0.0, 512.0);
        DRONE_JUMP_COOLDOWN_TICKS = b
                .comment("Cooldown in ticks between drone jumps (45 ticks = 2.25s).")
                .defineInRange("jumpCooldownTicks", 45, 0, 1000000);
        DRONE_MAX_PER_PLAYER = b
                .comment("Maximum active Recon Drones per player (deploying another removes the oldest).")
                .defineInRange("maxActivePerPlayer", 2, 1, 512);
        DRONE_AUTO_CONNECT_ON_THROW = b
                .comment("If true, throwing a Recon Drone automatically switches into its camera view.")
                .define("autoConnectOnThrow", true);
        DRONE_EXIT_ON_PLAYER_DAMAGE = b
                .comment("If true, taking damage automatically exits drone camera so you can fight back.")
                .define("exitCameraOnPlayerDamage", true);
        DRONE_SCAN_RANGE = b
                .comment("Maximum enemy scan range in blocks from the Recon Drone camera.")
                .defineInRange("scanRangeBlocks", 22.0, 0.01, 512.0);
        DRONE_SCAN_COOLDOWN_TICKS = b
                .comment("Cooldown in ticks between enemy scans (60 ticks = 3s).")
                .defineInRange("scanCooldownTicks", 60, 0, 1000000);
        DRONE_SCAN_GLOW_TICKS = b
                .comment("Duration in ticks that scanned enemies glow through walls (70 ticks = 3.5s).")
                .defineInRange("scanGlowTicks", 70, 0, 1000000);
        DRONE_SCAN_MOBS = b
                .comment("If true, drone scan also marks mobs (great for singleplayer testing).")
                .define("scanMobs", true);
        DRONE_DESTROY_ON_BANDIT = b
                .comment("If true, electrified walls/barbed wire instantly destroy Recon Drones on contact.")
                .define("destroyOnElectrifiedContact", true);
        DRONE_TRIGGERS_ENTRY_TRAPS = b
                .comment("If false, Recon Drones roll safely beneath laser doorway traps.")
                .define("triggersEntryTraps", false);
        DRONE_RETURN_ON_PICKUP = b
                .comment("If true, Shift+Right-Clicking your own drone picks it back up.")
                .define("returnItemOnPickup", true);
        DRONE_THROW_VELOCITY = b
                .comment("Forward toss speed when throwing a Recon Drone.")
                .defineInRange("throwVelocity", 0.95, 0.0, 512.0);
        b.pop();

        b.push("matchEngine");
        MATCH_CHOOSING_SECONDS = b
                .comment("Choosing phase duration in seconds before each round to pick kits & spawns (0 = disabled).")
                .defineInRange("choosingDurationSeconds", 15, 0, 1000000);
        MATCH_PREP_SECONDS = b
                .comment("Prep phase duration in seconds (defenders fortify, attackers frozen at spawn with drones).")
                .defineInRange("prepDurationSeconds", 35, 0, 1000000);
        MATCH_ACTION_SECONDS = b
                .comment("Action phase duration in seconds.")
                .defineInRange("actionDurationSeconds", 180, 0, 1000000);
        MATCH_DEFUSE_TIMER_SECONDS = b
                .comment("Countdown in seconds after the Defuser is planted.")
                .defineInRange("defuseTimerSeconds", 45, 0, 1000000);
        MATCH_ROUND_END_SECONDS = b
                .comment("Delay in seconds between rounds before automatic map reset and next round.")
                .defineInRange("roundEndSeconds", 6, 0, 1000000);
        MATCH_PLANT_TICKS = b
                .comment("Ticks required to hold Right-Click to plant the Defuser (80 ticks = 4 seconds).")
                .defineInRange("plantTimeTicks", 80, 0, 1000000);
        MATCH_DEFUSE_TICKS = b
                .comment("Ticks required for a defender to hold Right-Click on the Defuser to disarm it (100 ticks = 5 seconds).")
                .defineInRange("defuseTimeTicks", 100, 0, 1000000);
        MATCH_ROUNDS_TO_WIN = b
                .comment("Number of round wins required to win the match (e.g. 4 = First to 4).")
                .defineInRange("roundsToWin", 4, 1, 512);
        MATCH_SWAP_AFTER_ROUNDS = b
                .comment("Swap Attackers and Defenders every X rounds (0 = no side swap).")
                .defineInRange("swapSidesAfterRounds", 3, 0, 512);
        MATCH_DEFAULT_SITE_RADIUS = b
                .comment("Default radius in blocks when adding a Plant Site (A/B).")
                .defineInRange("defaultSiteRadiusBlocks", 4.5, 0.01, 512.0);
        MATCH_AUTO_RESET_MAP = b
                .comment("If true, automatically runs /breach reset between rounds and on match stop.")
                .define("autoResetMapEachRound", true);
        MATCH_GIVE_PREP_DRONES = b
                .comment("If true, ensures every Attacker receives a Recon Drone + Tablet at round start if not already in kit.")
                .define("givePrepDronesToAttackers", true);
        MATCH_INVULNERABLE_IN_PREP = b
                .comment("If true, players cannot take damage during the Prep phase.")
                .define("invulnerableInPrepPhase", true);
        MATCH_FRIENDLY_FIRE = b
                .comment("If true, teammates on the same scoreboard team can damage each other.")
                .define("allowFriendlyFire", false);
        MATCH_UNIQUE_KITS_PER_TEAM = b
                .comment("If true, once a player picks a kit/character, no teammate on the same team can pick it for that round.")
                .define("uniqueKitsPerTeam", true);
        MATCH_DEFAULT_PLAYER_STATUS = b
                .comment("Default status for players who have not joined a team yet: 'N/A' (excluded from match teleports/resets) or 'SPEC'.")
                .define("defaultPlayerStatus", "N/A");
        ENABLE_GLOBAL_KITS = b
                .comment("If true, kits are saved globally in config/breachable/global_kits.nbt and existing world kits are automatically migrated.")
                .define("enableGlobalKits", true);
        b.pop();

        b.push("teamLeader");
        SQUAD_DEFAULT_COUNT = b
                .comment("Default number of AI tactical squad minions spawned by the Team Leader Banner.")
                .defineInRange("defaultSquadSize", 3, 1, 512);
        SQUAD_MAX_COUNT = b
                .comment("Maximum configurable squad minions per Team Leader.")
                .defineInRange("maxSquadSize", 5, 1, 512);
        SQUAD_BOT_HP = b
                .comment("Max health of each Team Leader squad minion (20.0 = 10 hearts, identical to players).")
                .defineInRange("minionMaxHealth", 20.0, 0.01, 100000.0);
        SQUAD_DETECT_RANGE = b
                .comment("Detection and engagement range in blocks for squad minions.")
                .defineInRange("detectRangeBlocks", 30.0, 0.01, 512.0);
        SQUAD_ACCURACY_MULTIPLIER = b
                .comment("Higher values make squad minions shoot tighter bursts (1.0 = balanced human-like aim).")
                .defineInRange("accuracyMultiplier", 1.0, 0.0, 100000.0);
        SQUAD_DAMAGE_MULTIPLIER = b
                .comment("Multiplier applied to squad minion bullet damage.")
                .defineInRange("damageMultiplier", 0.75, 0.0, 100000.0);
        SQUAD_DEPLOY_COOLDOWN_TICKS = b
                .comment("Cooldown in ticks before a Team Leader can re-deploy a fresh squad (200 ticks = 10s).")
                .defineInRange("deployCooldownTicks", 200, 0, 1000000);
        SQUAD_TARGET_HOSTILE_MOBS = b
                .comment("If true, squad minions also engage hostile mobs (useful for singleplayer testing).")
                .define("targetHostileMobs", true);
        b.pop();

        b.push("foamLauncher");
        FOAM_BLOB_RADIUS = b.defineInRange("blobRadiusBlocks", 1.1, 0.01, 512.0);
        FOAM_HP = b.defineInRange("foamHp", 18.0, 0.01, 100000.0);
        FOAM_HARDNESS = b.defineInRange("foamHardness", 0.5, 0.0, 100000.0);
        FOAM_COOLDOWN_TICKS = b.defineInRange("cooldownTicks", 12, 0, 1000000);
        FOAM_ENTITY_SLOW_TICKS = b.defineInRange("entitySlowTicks", 60, 0, 1000000);
        b.pop();

        b.push("pulseSensor");
        PULSE_RANGE = b.defineInRange("rangeBlocks", 14.0, 0.01, 512.0);
        PULSE_SCAN_INTERVAL_TICKS = b.defineInRange("scanIntervalTicks", 10, 1, 1000000);
        PULSE_DETECT_MOBS = b.define("detectMobs", true);
        PULSE_DETECT_SAME_TEAM = b.define("detectSameTeam", false);
        PULSE_SHARE_WITH_TEAM = b.define("sharePingsWithTeam", true);
        PULSE_TEAM_SHARE_RANGE = b.defineInRange("teamShareRangeBlocks", 24.0, 0.01, 512.0);
        PULSE_JAMMED_BY_MUTE = b.define("jammedBySignalJammer", true);
        PULSE_AUDIBLE_HUM = b.define("audibleHum", true);
        b.pop();

        b.push("tacticalScanner");
        SCANNER_RANGE = b
                .comment("Maximum line-of-sight scan distance in blocks.")
                .defineInRange("rangeBlocks", 32.0, 0.01, 512.0);
        SCANNER_FOV_HALF_ANGLE = b
                .comment("Field-of-view cone half-angle in degrees.")
                .defineInRange("fovHalfAngleDegrees", 42.0, 1.0, 180.0);
        SCANNER_UPDATE_INTERVAL_TICKS = b
                .comment("Server ticks between target intel updates (4 ticks = 5 updates/sec).")
                .defineInRange("updateIntervalTicks", 4, 1, 1000000);
        SCANNER_DRAIN_PER_SECOND = b
                .comment("Battery percentage drained per second while scanning (10.0 = 10s full charge).")
                .defineInRange("batteryDrainPerSecond", 10.0, 0.01, 100000.0);
        SCANNER_RECHARGE_PER_SECOND = b
                .comment("Battery percentage recharged per second when idle.")
                .defineInRange("batteryRechargePerSecond", 12.5, 0.01, 100000.0);
        SCANNER_DETECT_MOBS = b
                .comment("If true, scans mobs as well as players (useful for singleplayer testing).")
                .define("detectMobs", true);
        SCANNER_DETECT_SAME_TEAM = b
                .comment("If true, displays intel cards on teammates as well.")
                .define("detectSameTeam", true);
        SCANNER_JAMMED_BY_MUTE = b
                .comment("If true, RF Signal Jammers block the tactical scanner with static.")
                .define("jammedBySignalJammer", true);
        b.pop();

        b.push("signalHacker");
        SIGNAL_HACKER_HACK_TICKS = b
                .comment("Channeling time in ticks to send the phone hack (50 ticks = 2.5s).")
                .defineInRange("hackChannelTicks", 50, 0, 1000000);
        SIGNAL_HACKER_COOLDOWN_TICKS = b
                .comment("Cooldown in ticks after a successful Signal Hacker call (600 ticks = 30s).")
                .defineInRange("cooldownTicks", 600, 0, 1000000);
        SIGNAL_HACKER_FAIL_COOLDOWN_TICKS = b
                .comment("Delay in ticks after a failed/cancelled/jammed Signal Hacker attempt (200 ticks = 10s).")
                .defineInRange("failedCooldownTicks", 200, 0, 1000000);
        SIGNAL_HACKER_RING_TICKS = b
                .comment("How long enemy devices ring in ticks before overloading (180 ticks = 9s).")
                .defineInRange("ringDurationTicks", 180, 0, 1000000);
        SIGNAL_HACKER_SILENCE_TICKS = b
                .comment("How long a targeted player must hold Sneak & stand still to reject the call (35 ticks = 1.75s).")
                .defineInRange("silenceHoldTicks", 35, 0, 1000000);
        SIGNAL_HACKER_OVERLOAD_DAMAGE = b
                .comment("Explosion damage dealt if the target fails to reject the call in time (4.0 = 2 hearts; 0 = disabled).")
                .defineInRange("overloadExplosionDamage", 4.0, 0.0, 100000.0);
        SIGNAL_HACKER_BLOCKED_BY_MUTE = b
                .comment("If true, standing inside an RF Signal Jammer blocks/silences incoming calls.")
                .define("blockedBySignalJammer", true);
        b.pop();

        b.push("clusterCharge");
        CLUSTER_DRILL_TICKS = b
                .comment("Drilling warning delay in ticks before the first puck launches (30 ticks = 1.5s).")
                .defineInRange("drillTicks", 30, 0, 1000000);
        CLUSTER_PUCK_COUNT = b
                .comment("Number of bouncy sub-grenades fired per Cluster Charge.")
                .defineInRange("puckCount", 5, 1, 512);
        CLUSTER_FIRE_INTERVAL_TICKS = b
                .comment("Ticks between each fired sub-grenade (6 ticks = 0.3s).")
                .defineInRange("fireIntervalTicks", 6, 1, 1000000);
        CLUSTER_PUCK_FUSE_TICKS = b
                .comment("Fuse timer in ticks after each puck launches (22 ticks = 1.1s).")
                .defineInRange("puckFuseTicks", 22, 0, 1000000);
        CLUSTER_PUCK_DAMAGE = b
                .comment("Max explosion damage per cluster puck (10.0 = 5 hearts).")
                .defineInRange("puckDamage", 10.0, 0.0, 100000.0);
        CLUSTER_PUCK_RADIUS = b
                .comment("Blast & gadget-destruction radius per puck in blocks.")
                .defineInRange("puckBlastRadius", 3.2, 0.01, 512.0);
        CLUSTER_LAUNCH_SPEED = b
                .comment("Launch velocity of each cluster puck out of the wall/floor.")
                .defineInRange("launchSpeed", 0.72, 0.0, 512.0);
        CLUSTER_MAX_HARDNESS = b
                .comment("Maximum block hardness that a Cluster Charge can drill through.")
                .defineInRange("maxWallHardness", 3.0, 0.0, 100000.0);
        CLUSTER_ALLOW_CASTLE = b
                .comment("If true, Cluster Charges can drill through Armored Barricades.")
                .define("allowOnArmoredBarricades", true);
        CLUSTER_CARVE_RADIUS = b
                .comment("Small Chisels & Bits chip radius per puck detonation (0.0 = no carving).")
                .defineInRange("wallCarveRadius", 0.75, 0.0, 512.0);
        b.pop();

        b.push("stickyCam");
        STICKY_CAM_HEALTH = b
                .comment("Health points of a placed Sticky Recon Cam (2.0 = 1 gunshot destroys it).")
                .defineInRange("health", 2.0, 0.01, 100000.0);
        STICKY_CAM_MAX_PER_PLAYER = b
                .comment("Maximum active Sticky Recon Cams per player.")
                .defineInRange("maxActivePerPlayer", 3, 1, 512);
        STICKY_CAM_THROW_VELOCITY = b
                .comment("Throw speed of the Sticky Recon Cam.")
                .defineInRange("throwVelocity", 1.35, 0.0, 512.0);
        STICKY_CAM_RETURN_ON_PICKUP = b
                .comment("If true, Shift+Right-Clicking your own Sticky Cam picks it back up.")
                .define("returnItemOnPickup", true);
        b.pop();

        b.push("toxicGas");
        GAS_THROW_VELOCITY = b
                .comment("Throw speed of the Toxic Gas Canister.")
                .defineInRange("throwVelocity", 1.2, 0.0, 512.0);
        GAS_RADIUS = b
                .comment("Radius of the toxic gas cloud in blocks.")
                .defineInRange("cloudRadiusBlocks", 3.8, 0.01, 512.0);
        GAS_DURATION_TICKS = b
                .comment("Duration of the toxic gas cloud in ticks (200 ticks = 10s).")
                .defineInRange("cloudDurationTicks", 200, 0, 1000000);
        GAS_DAMAGE_PER_TICK = b
                .comment("Damage dealt per damage interval inside the gas cloud.")
                .defineInRange("damagePerPulse", 2.5, 0.0, 100000.0);
        GAS_DAMAGE_INTERVAL_TICKS = b
                .comment("Server ticks between gas damage pulses (15 ticks = 0.75s).")
                .defineInRange("damageIntervalTicks", 15, 1, 1000000);
        GAS_IMMUNE_OWNER = b
                .comment("If true, the player who threw the gas canister is immune to their own gas.")
                .define("ownerImmune", true);
        GAS_DAMAGE_TEAMMATES = b
                .comment("If false, teammates on the same scoreboard team do not take damage from the gas.")
                .define("damageTeammates", false);
        GAS_RETURN_ON_PICKUP = b
                .comment("If true, Shift+Right-Clicking an un-detonated canister returns the item.")
                .define("returnItemOnPickup", true);
        b.pop();

        b.push("demolitionDrone");
        DEMO_DRONE_HEALTH = b
                .comment("Health points of an un-armed Demolition Drone (4.0 = 1 gunshot destroys it before arming).")
                .defineInRange("health", 4.0, 0.01, 100000.0);
        DEMO_DRONE_SPEED = b
                .comment("Driving speed of the Demolition Drone.")
                .defineInRange("driveSpeed", 0.40, 0.0, 512.0);
        DEMO_DRONE_DRIVE_TICKS = b
                .comment("Maximum driving time in ticks before auto-arming (200 ticks = 10s).")
                .defineInRange("driveDurationTicks", 200, 0, 1000000);
        DEMO_DRONE_FUSE_TICKS = b
                .comment("Armored countdown fuse in ticks after anchoring (60 ticks = 3s).")
                .defineInRange("armedFuseTicks", 60, 0, 1000000);
        DEMO_DRONE_BREACH_RADIUS = b
                .comment("Soft-wall destruction radius in blocks.")
                .defineInRange("breachRadiusBlocks", 2.3, 0.01, 512.0);
        DEMO_DRONE_DAMAGE_RADIUS = b
                .comment("Player damage and defender-gadget destruction radius in blocks.")
                .defineInRange("damageRadiusBlocks", 4.5, 0.01, 100000.0);
        DEMO_DRONE_DAMAGE = b
                .comment("Maximum explosion damage dealt at point blank (18.0 = 9 hearts).")
                .defineInRange("explosionDamage", 18.0, 0.0, 100000.0);
        DEMO_DRONE_MAX_HARDNESS = b
                .comment("Maximum wall hardness breached by the Demolition Drone (cannot breach steel reinforcements).")
                .defineInRange("maxBreakableHardness", 3.5, 0.0, 100000.0);
        b.pop();

        b.push("holographicDecoy");
        HOLO_DECOY_SPEED = b
                .comment("Walking speed of the Holographic Decoy (0.24 = realistic player pace).")
                .defineInRange("walkSpeed", 0.24, 0.0, 512.0);
        HOLO_DECOY_DURATION_TICKS = b
                .comment("Maximum active duration in ticks before dissolving (300 ticks = 15s).")
                .defineInRange("durationTicks", 300, 0, 1000000);
        HOLO_DECOY_CANCEL_COOLDOWN_TICKS = b
                .comment("Recharge cooldown in ticks when safely deactivated via SHIFT (240 ticks = 12s).")
                .defineInRange("cancelCooldownTicks", 240, 0, 1000000);
        HOLO_DECOY_DESTROY_COOLDOWN_TICKS = b
                .comment("Recharge cooldown in ticks when shot or destroyed by a jammer/shock (600 ticks = 30s).")
                .defineInRange("destroyCooldownTicks", 600, 0, 1000000);
        HOLO_DECOY_DESTROY_ON_MUTE = b
                .comment("If true, walking into an RF Signal Jammer shatters the hologram.")
                .define("destroyOnJammer", true);
        HOLO_DECOY_DESTROY_ON_BANDIT = b
                .comment("If true, touching electrified walls/razor wire shatters the hologram.")
                .define("destroyOnElectrified", true);
        b.pop();

        b.push("rappelHook");
        RAPPEL_MAX_RANGE = b
                .comment("Maximum block reach when firing the rappel anchor onto a wall or roof edge.")
                .defineInRange("maxAttachRangeBlocks", 20.0, 0.01, 512.0);
        RAPPEL_MAX_ROPE_LENGTH = b
                .comment("Maximum rope length in blocks from anchor to rappelling player.")
                .defineInRange("maxRopeLengthBlocks", 24, 0, 512);
        RAPPEL_CLIMB_SPEED = b
                .comment("Vertical climbing/descending speed along the wall.")
                .defineInRange("climbSpeed", 0.24, 0.0, 512.0);
        RAPPEL_STRAFE_SPEED = b
                .comment("Lateral swinging speed left/right along the wall.")
                .defineInRange("strafeSpeed", 0.20, 0.0, 512.0);
        RAPPEL_MAX_SWING_BLOCKS = b
                .comment("Maximum horizontal swing distance from the anchor line.")
                .defineInRange("maxSwingBlocks", 4.5, 0.0, 512.0);
        b.pop();

        b.push("mapReset");
        ENABLE_AUTO_RESET_TRACKING = b.define("enableAutoResetTracking", true);
        RESET_MAX_TRACKED_BLOCKS = b.defineInRange("maxTrackedBlocks", 50000, 100, 10000000);
        b.pop();

        b.push("realisticReload");
        ENABLE_REALISTIC_MAG_DISCARD = b.define("enableRealisticMagDiscard", true);
        REALISTIC_RELOAD_KEEP_CHAMBER = b.define("keepBulletInBarrel", true);
        REALISTIC_RELOAD_IGNORE_CREATIVE = b.define("ignoreCreativeMode", false);
        REALISTIC_RELOAD_SHOW_MESSAGE = b.define("showDiscardMessage", true);
        REALISTIC_RELOAD_IGNORED_TYPES = b.defineListAllowEmpty("ignoredGunTypes",
                List.of("shotgun", "rpg"),
                () -> "shotgun",
                o -> o instanceof String s && !s.isBlank());
        REALISTIC_RELOAD_IGNORED_GUNS = b.defineListAllowEmpty("ignoredGunIds",
                List.of("tacz:db_short", "tacz:db_long", "tacz:m870", "superbwarfare:m_870"),
                () -> "tacz:m870",
                BreachConfig::isValidResourceLocation);
        REALISTIC_RELOAD_FORCED_GUNS = b.defineListAllowEmpty("forcedMagGunIds",
                List.of("tacz:aa12", "breachable_guns:tgs12"),
                () -> "tacz:aa12",
                BreachConfig::isValidResourceLocation);
        REALISTIC_RELOAD_LOG_EVENTS = b.define("logReloadEvents", false);
        b.pop();

        b.push("chiselsAndBits");
        ENABLE_CHISEL_HOLES = b.define("enableChiselHoles", true);
        CANCEL_BULLET_HOLE_ON_CARVE = b.define("cancelBulletHoleOnCarve", true);
        MIN_HOLE_RADIUS = b.defineInRange("minHoleRadius", 1.5, 0.01, 512.0);
        MAX_HOLE_RADIUS = b.defineInRange("maxHoleRadius", 6.0, 0.01, 512.0);
        CARVE_DEPTH_BITS = b.defineInRange("carveDepthBits", 16, 1, 512);
        COLLAPSE_THRESHOLD = b.defineInRange("collapseThreshold", 0.15, 0.0, 1.0);
        b.pop();

        b.push("twinShell");
        TWIN_SHELL_HEALTH = b
                .comment("Max HP of a parked Twin-Shell backup android.")
                .defineInRange("health", 20.0, 0.01, 100000.0);
        TWIN_SHELL_SHIELD_DOT = b
                .comment("Dot-product threshold for the front bulletproof shield (0.35 = ~140-deg front arc).")
                .defineInRange("frontShieldArcDot", 0.35, 0.0, 1.0);
        TWIN_SHELL_SWAP_TICKS = b
                .comment("Channeling time in ticks to transfer into the backup shell (32 = 1.6s).")
                .defineInRange("swapChannelTicks", 32, 0, 1000000);
        TWIN_SHELL_SWAP_COOLDOWN_TICKS = b
                .comment("Cooldown in ticks after swapping shells (80 = 4s).")
                .defineInRange("swapCooldownTicks", 80, 0, 1000000);
        TWIN_SHELL_SEPARATE_HEALTH = b
                .comment("If true, each shell tracks its own vanilla & MedSystem health pool.")
                .define("separateHealthPerShell", true);
        TWIN_SHELL_BLOCKED_BY_MUTE = b
                .comment("If true, standing in an RF Signal Jammer blocks shell transfer.")
                .define("blockedBySignalJammer", false);
        TWIN_SHELL_ALLOW_RECALL = b
                .comment("If true, Shift+Right-Clicking your parked shell recalls it.")
                .define("allowRecallPickup", false);
        TWIN_SHELL_ALLOW_REDEPLOY_AFTER_DESTROY = b
                .comment("If true, lets you deploy another shell even if the first one was destroyed.")
                .define("allowRedeployAfterDestroy", false);
        b.pop();

        b.push("silentStep");
        SILENT_STEP_REQUIRE_PISTOL = b
                .comment("If true, Silent Step stays active only while holding a TaCZ pistol (auto-draws from hotbar).")
                .define("requirePistolOnly", true);
        SILENT_STEP_EXTRA_PISTOLS = b
                .comment("Optional extra item or TaCZ gun IDs treated as valid pistols for Silent Step.")
                .defineListAllowEmpty("extraAllowedPistols", List.of(), () -> "tacz:glock_17", BreachConfig::isValidResourceLocation);
        SILENT_STEP_DRAIN_PER_SECOND = b
                .comment("Energy percentage drained per second while Silent Step is active.")
                .defineInRange("drainPerSecond", 10.0, 0.01, 100000.0);
        SILENT_STEP_RECHARGE_PER_SECOND = b
                .comment("Energy percentage recharged per second while inactive.")
                .defineInRange("rechargePerSecond", 8.0, 0.01, 100000.0);
        SILENT_STEP_MIN_CHARGE_PERCENT = b
                .comment("Minimum energy percentage required to activate Silent Step.")
                .defineInRange("minActivatePercent", 20.0, 0.0, 100.0);
        SILENT_STEP_SPEED_AMPLIFIER = b
                .comment("Speed potion amplifier during Silent Step (0 = Speed I, -1 = disabled).")
                .defineInRange("speedAmplifier", 0, -1, 255);
        SILENT_STEP_MUTE_RAZOR_WIRE = b
                .comment("If true, Silent Step suppresses razor wire metallic rattling.")
                .define("muteRazorWireSound", true);
        SILENT_STEP_JAMMED_BY_MUTE = b
                .comment("If true, RF Signal Jammers cancel Silent Step.")
                .define("jammedBySignalJammer", false);
        SILENT_STEP_INTERROGATION_PING = b
                .comment("If true, close-range kills during Silent Step briefly mark remaining enemies.")
                .define("interrogationPingOnKill", true);
        SILENT_STEP_INTERROGATION_RANGE = b
                .comment("Maximum distance in blocks for a Silent Step kill to trigger an intel ping.")
                .defineInRange("interrogationRangeBlocks", 8.0, 0.01, 512.0);
        SILENT_STEP_INTERROGATION_GLOW_TICKS = b
                .comment("Glow duration in ticks for enemies revealed by an interrogation ping (80 = 4s).")
                .defineInRange("interrogationGlowTicks", 80, 0, 1000000);
        b.pop();

        b.push("footprintVisor");
        VISOR_FOOTPRINT_LIFETIME_SECONDS = b
                .comment("How long enemy footprints remain visible on the floor in seconds (45s default).")
                .defineInRange("footprintLifetimeSeconds", 45, 0, 1000000);
        VISOR_RANGE = b
                .comment("Maximum visibility distance in blocks for footprints while the visor is active.")
                .defineInRange("viewRangeBlocks", 22.0, 0.01, 512.0);
        VISOR_STEP_SPACING = b
                .comment("Minimum horizontal distance in blocks between recorded footprints.")
                .defineInRange("stepSpacingBlocks", 0.85, 0.01, 512.0);
        VISOR_SHOW_TEAMMATES = b
                .comment("If false, hides footprints left by teammates on the same scoreboard team.")
                .define("showTeammatePrints", false);
        VISOR_DETECT_MOBS = b
                .comment("If true, nearby mobs also leave footprints (useful for singleplayer testing).")
                .define("detectMobs", true);
        VISOR_DAMAGE_STATIC_TICKS = b
                .comment("Duration in ticks of purple static distortion when taking damage with the visor active (30 = 1.5s).")
                .defineInRange("damageStaticTicks", 30, 0, 1000000);
        VISOR_JAMMED_BY_MUTE = b
                .comment("If true, RF Signal Jammers scramble the footprint visor with static.")
                .define("jammedBySignalJammer", true);
        b.pop();

        SPEC = b.build();
    }

    private static volatile Map<ResourceLocation, BlockSpec> blocks = Map.of();
    private static volatile List<TagEntry> tags = List.of();
    private static volatile Map<ResourceLocation, Float> ammoPen = Map.of();
    private static volatile Map<ResourceLocation, Float> explosionPen = Map.of();
    private static volatile Map<ResourceLocation, List<SpecialtyRule>> specialtyRules = Map.of();
    private static volatile Set<ResourceLocation> verticalFloorBlocks = Set.of();
    private static volatile List<TagKey<Block>> verticalFloorTags = List.of();
    private static volatile Set<ResourceLocation> muteDroneIds = Set.of();
    private static volatile Set<String> ignoredReloadTypes = Set.of();
    private static volatile Set<ResourceLocation> ignoredReloadGuns = Set.of();
    private static volatile Set<ResourceLocation> forcedReloadGuns = Set.of();
    private static volatile Set<ResourceLocation> silentStepExtraPistols = Set.of();

    private BreachConfig() {}

    public static BlockSpec getBlockSpec(BlockState state) {
        ResourceLocation id = BuiltInRegistries.BLOCK.getKey(state.getBlock());
        BlockSpec spec = blocks.get(id);
        if (spec != null) return spec;
        for (TagEntry e : tags) {
            if (state.is(e.tag())) return e.spec();
        }
        return null;
    }

    public static boolean isVerticalPlayFloorMaterial(BlockState state) {
        if (!ENABLE_VERTICAL_PLAY_FLOORS.get()) return false;
        ResourceLocation id = BuiltInRegistries.BLOCK.getKey(state.getBlock());
        if (verticalFloorBlocks.contains(id)) return true;
        for (TagKey<Block> t : verticalFloorTags) {
            if (state.is(t)) return true;
        }
        return false;
    }

    public static boolean isJammedDroneEntity(ResourceLocation entityId) {
        if (muteDroneIds.contains(entityId)) return true;
        if (MUTE_AUTO_DETECT_DRONES.get()) {
            String path = entityId.getPath().toLowerCase();
            return path.contains("drone") || path.contains("uav");
        }
        return false;
    }

    public static boolean isRealisticReloadIgnoredType(String type) {
        return ignoredReloadTypes.contains(type.toLowerCase());
    }

    public static boolean isRealisticReloadIgnoredGun(@Nullable ResourceLocation gunId) {
        return gunId != null && ignoredReloadGuns.contains(gunId);
    }

    public static boolean isRealisticReloadForcedGun(@Nullable ResourceLocation gunId) {
        return gunId != null && forcedReloadGuns.contains(gunId);
    }

    public static boolean isSilentStepExtraPistol(@Nullable ResourceLocation id) {
        return id != null && silentStepExtraPistols.contains(id);
    }

    public static float getAmmoPenetration(ResourceLocation ammoId) {
        Float pen = getExplicitAmmoPenetration(ammoId);
        return pen != null ? pen : DEFAULT_AMMO_PENETRATION.get().floatValue();
    }

    @Nullable
    public static Float getExplicitAmmoPenetration(@Nullable ResourceLocation ammoId) {
        return ammoId != null ? ammoPen.get(ammoId) : null;
    }

    @Nullable
    public static Float getExplicitExplosionPenetration(@Nullable ResourceLocation entityId) {
        return entityId != null ? explosionPen.get(entityId) : null;
    }

    public static float getCaliberBlockMultiplier(
            @Nullable ResourceLocation ammoId,
            BlockState materialState,
            boolean isBarricade,
            boolean isArmoredBarricade
    ) {
        if (ammoId == null) return 1.0f;
        List<SpecialtyRule> rules = specialtyRules.get(ammoId);
        if (rules == null || rules.isEmpty()) return 1.0f;

        ResourceLocation blockId = BuiltInRegistries.BLOCK.getKey(materialState.getBlock());

        if (isBarricade) {
            for (SpecialtyRule r : rules) {
                if (!isArmoredBarricade && r.targetType() == SpecialtyTargetType.WOOD_BARRICADE) return r.multiplier();
                if (isArmoredBarricade && r.targetType() == SpecialtyTargetType.CASTLE_BARRICADE) return r.multiplier();
            }
            for (SpecialtyRule r : rules) {
                if (r.targetType() == SpecialtyTargetType.ANY_BARRICADE) return r.multiplier();
            }
        }

        for (SpecialtyRule r : rules) {
            if (r.targetType() == SpecialtyTargetType.BLOCK && blockId.equals(r.blockId())) {
                return r.multiplier();
            }
        }

        for (SpecialtyRule r : rules) {
            if (r.targetType() == SpecialtyTargetType.TAG && r.tag() != null && materialState.is(r.tag())) {
                return r.multiplier();
            }
        }

        return 1.0f;
    }

    private static boolean isValidBlockEntry(Object o) {
        return o instanceof String s && parseBlock(s) != null;
    }

    private static boolean isValidPowerEntry(Object o) {
        return o instanceof String s && parsePower(s) != null;
    }

    private static boolean isValidSpecialtyEntry(Object o) {
        return o instanceof String s && parseSpecialty(s) != null;
    }

    private static boolean isValidBlockOrTag(Object o) {
        if (!(o instanceof String s)) return false;
        String trimmed = s.trim();
        if (trimmed.startsWith("#")) trimmed = trimmed.substring(1);
        return ResourceLocation.tryParse(trimmed) != null;
    }

    private static boolean isValidResourceLocation(Object o) {
        return o instanceof String s && ResourceLocation.tryParse(s.trim()) != null;
    }

    private static ParsedBlock parseBlock(String s) {
        int eq = s.lastIndexOf('=');
        if (eq < 0) return null;
        String key = s.substring(0, eq).trim();
        boolean tag = key.startsWith("#");
        if (tag) key = key.substring(1);
        ResourceLocation id = ResourceLocation.tryParse(key);
        if (id == null) return null;

        String[] parts = s.substring(eq + 1).trim().split(",");
        if (parts.length < 1 || parts.length > 2) return null;
        float hp;
        float hardness = 1.0f;
        try {
            hp = Float.parseFloat(parts[0].trim());
            if (parts.length == 2) {
                hardness = Float.parseFloat(parts[1].trim());
            }
        } catch (NumberFormatException e) {
            return null;
        }
        if (!(hp > 0f) || !(hardness >= 0f)) return null;
        return new ParsedBlock(tag, id, new BlockSpec(hp, hardness));
    }

    private static ParsedPower parsePower(String s) {
        int eq = s.lastIndexOf('=');
        if (eq < 0) return null;
        ResourceLocation id = ResourceLocation.tryParse(s.substring(0, eq).trim());
        if (id == null) return null;
        float power;
        try {
            power = Float.parseFloat(s.substring(eq + 1).trim());
        } catch (NumberFormatException e) {
            return null;
        }
        if (!(power >= 0f)) return null;
        return new ParsedPower(id, power);
    }

    private static SpecialtyRule parseSpecialty(String s) {
        int eq = s.lastIndexOf('=');
        if (eq < 0) return null;
        String left = s.substring(0, eq).trim();
        int comma = left.indexOf(',');
        if (comma < 0) return null;

        ResourceLocation ammoId = ResourceLocation.tryParse(left.substring(0, comma).trim());
        if (ammoId == null) return null;

        String targetStr = left.substring(comma + 1).trim();
        if (targetStr.isEmpty()) return null;

        float mult;
        try {
            mult = Float.parseFloat(s.substring(eq + 1).trim());
        } catch (NumberFormatException e) {
            return null;
        }
        if (!(mult >= 0f)) return null;

        if (targetStr.equals("breachable:barricade")) {
            return new SpecialtyRule(ammoId, SpecialtyTargetType.WOOD_BARRICADE, null, null, mult);
        }
        if (targetStr.equals("breachable:castle_barricade")) {
            return new SpecialtyRule(ammoId, SpecialtyTargetType.CASTLE_BARRICADE, null, null, mult);
        }
        if (targetStr.equals("#breachable:barricades")) {
            return new SpecialtyRule(ammoId, SpecialtyTargetType.ANY_BARRICADE, null, null, mult);
        }

        if (targetStr.startsWith("#")) {
            ResourceLocation tagId = ResourceLocation.tryParse(targetStr.substring(1));
            if (tagId == null) return null;
            return new SpecialtyRule(ammoId, SpecialtyTargetType.TAG, null, TagKey.create(Registries.BLOCK, tagId), mult);
        }

        ResourceLocation blockId = ResourceLocation.tryParse(targetStr);
        if (blockId == null) return null;
        return new SpecialtyRule(ammoId, SpecialtyTargetType.BLOCK, blockId, null, mult);
    }

    private static void rebuild() {
        Map<ResourceLocation, BlockSpec> newBlocks = new HashMap<>();
        List<TagEntry> newTags = new ArrayList<>();
        for (String s : BLOCK_HEALTH.get()) {
            ParsedBlock e = parseBlock(s);
            if (e == null) continue;
            if (e.tag()) {
                newTags.add(new TagEntry(TagKey.create(Registries.BLOCK, e.id()), e.spec()));
            } else {
                newBlocks.put(e.id(), e.spec());
            }
        }

        Map<ResourceLocation, Float> newAmmo = new HashMap<>();
        for (String s : AMMO_PENETRATION.get()) {
            ParsedPower p = parsePower(s);
            if (p != null) newAmmo.put(p.id(), p.power());
        }

        Map<ResourceLocation, Float> newExplosions = new HashMap<>();
        for (String s : EXPLOSION_ENTITY_PENETRATION.get()) {
            ParsedPower p = parsePower(s);
            if (p != null) newExplosions.put(p.id(), p.power());
        }

        Map<ResourceLocation, List<SpecialtyRule>> newSpecialties = new HashMap<>();
        for (String s : AMMO_BLOCK_MULTIPLIERS.get()) {
            SpecialtyRule r = parseSpecialty(s);
            if (r != null) {
                newSpecialties.computeIfAbsent(r.ammoId(), k -> new ArrayList<>()).add(r);
            }
        }

        Set<ResourceLocation> newVBlocks = new HashSet<>();
        List<TagKey<Block>> newVTags = new ArrayList<>();
        for (String s : VERTICAL_PLAY_FLOORS.get()) {
            String t = s.trim();
            if (t.startsWith("#")) {
                ResourceLocation id = ResourceLocation.tryParse(t.substring(1));
                if (id != null) newVTags.add(TagKey.create(Registries.BLOCK, id));
            } else {
                ResourceLocation id = ResourceLocation.tryParse(t);
                if (id != null) newVBlocks.add(id);
            }
        }

        Set<ResourceLocation> newDrones = new HashSet<>();
        for (String s : MUTE_DRONE_ENTITIES.get()) {
            ResourceLocation id = ResourceLocation.tryParse(s.trim());
            if (id != null) newDrones.add(id);
        }

        Set<String> newIgnoredTypes = new HashSet<>();
        for (String s : REALISTIC_RELOAD_IGNORED_TYPES.get()) {
            newIgnoredTypes.add(s.trim().toLowerCase());
        }

        Set<ResourceLocation> newIgnoredGuns = new HashSet<>();
        for (String s : REALISTIC_RELOAD_IGNORED_GUNS.get()) {
            ResourceLocation id = ResourceLocation.tryParse(s.trim());
            if (id != null) newIgnoredGuns.add(id);
        }

        Set<ResourceLocation> newForcedGuns = new HashSet<>();
        for (String s : REALISTIC_RELOAD_FORCED_GUNS.get()) {
            ResourceLocation id = ResourceLocation.tryParse(s.trim());
            if (id != null) newForcedGuns.add(id);
        }

        blocks = newBlocks;
        tags = newTags;
        ammoPen = newAmmo;
        explosionPen = newExplosions;
        specialtyRules = newSpecialties;
        verticalFloorBlocks = newVBlocks;
        verticalFloorTags = newVTags;
        muteDroneIds = newDrones;
        ignoredReloadTypes = newIgnoredTypes;
        ignoredReloadGuns = newIgnoredGuns;
        Set<ResourceLocation> newExtraPistols = new HashSet<>();
        for (String s : SILENT_STEP_EXTRA_PISTOLS.get()) {
            ResourceLocation id = ResourceLocation.tryParse(s.trim());
            if (id != null) newExtraPistols.add(id);
        }

        forcedReloadGuns = newForcedGuns;
        silentStepExtraPistols = newExtraPistols;
    }

    static void onLoad(ModConfigEvent.Loading event) {
        if (event.getConfig().getSpec() == SPEC) rebuild();
    }

    static void onReload(ModConfigEvent.Reloading event) {
        if (event.getConfig().getSpec() == SPEC) rebuild();
    }
}
