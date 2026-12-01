package com.example.breachable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.scores.Team;
import net.neoforged.bus.api.Event;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public final class RazorWireManager {
    private static final Map<UUID, Vec3> LAST_ENTITY_POS = new HashMap<>();
    private static final Map<UUID, Long> LAST_SOUND_TICK = new HashMap<>();
    private static final Map<UUID, Long> LAST_DAMAGE_TICK = new HashMap<>();
    private static final Map<UUID, Long> LAST_MELEE_TICK = new HashMap<>();

    private RazorWireManager() {}

    public static void clearRuntimeCaches() {
        LAST_ENTITY_POS.clear();
        LAST_SOUND_TICK.clear();
        LAST_DAMAGE_TICK.clear();
        LAST_MELEE_TICK.clear();
    }

    public static boolean tryPlaceWire(
            ServerLevel level,
            Player player,
            BlockPos clickedPos,
            Direction clickedFace,
            ItemStack stack
    ) {
        BlockPos placePos;
        if (clickedFace == Direction.UP) {
            placePos = clickedPos.above();
        } else if (clickedFace.getAxis().isHorizontal()) {
            placePos = clickedPos.relative(clickedFace);
        } else {
            return false;
        }

        if (!level.getBlockState(placePos).canBeReplaced()) return false;
        if (RazorWireData.get(level).isWire(placePos)
                || BanditData.get(level).isBattery(placePos)
                || MuteData.get(level).isJammer(placePos)
                || BarricadeData.get(level).isBarricade(placePos)
                || ShieldData.get(level).isShieldBlock(placePos)) {
            return false;
        }

        BlockPos below = placePos.below();
        if (!level.getBlockState(below).isFaceSturdy(level, below, Direction.UP)) return false;

        String teamName = player.getTeam() != null ? player.getTeam().getName() : "";
        RazorWireData.get(level).addWire(placePos, teamName);
        level.setBlock(placePos, Breachable.RAZOR_WIRE_BLOCK.get().defaultBlockState(), 3);

        if (!player.getAbilities().instabuild) {
            stack.shrink(1);
        }

        level.playSound(null, placePos, SoundEvents.CHAIN_PLACE, SoundSource.BLOCKS, 1.0f, 0.85f);
        level.playSound(null, placePos, SoundEvents.IRON_TRAPDOOR_CLOSE, SoundSource.BLOCKS, 0.55f, 1.35f);
        return true;
    }

    /** Slows enemies walking through wire, blocks sprinting, and emits loud metallic rattling. */
    public static void onEntityInside(ServerLevel level, BlockPos pos, Entity entity) {
        if (!(entity instanceof LivingEntity living) || !living.isAlive() || living.isSpectator()) return;

        RazorWireData.WireEntry entry = RazorWireData.get(level).getAt(pos);
        if (entry == null) return;

        // Teammates on the same scoreboard team pass through unhindered by default
        if (!BreachConfig.RAZOR_WIRE_SLOW_TEAMMATES.get() && !entry.teamName().isEmpty()) {
            Team entityTeam = living.getTeam();
            if (entityTeam != null && entry.teamName().equals(entityTeam.getName())) {
                return;
            }
        }

        long gameTime = level.getServer().getTickCount();
        UUID uuid = living.getUUID();

        if (LAST_ENTITY_POS.size() > 256) LAST_ENTITY_POS.clear();

        // Heavy slow + sprint suppression
        int slowAmp = BreachConfig.RAZOR_WIRE_SLOW_AMPLIFIER.get();
        if (slowAmp >= 0) {
            living.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 6, slowAmp, false, false, false));
        }
        if (BreachConfig.RAZOR_WIRE_PREVENT_SPRINT.get() && living.isSprinting()) {
            living.setSprinting(false);
        }

        // Track position delta (works reliably for ServerPlayer) to emit loud metallic rattle when moving
        Vec3 currentPos = living.position();
        Vec3 prevPos = LAST_ENTITY_POS.put(uuid, currentPos);
        boolean moving = prevPos != null && currentPos.distanceToSqr(prevPos) > 0.0016;

        boolean silenced = BreachConfig.SILENT_STEP_MUTE_RAZOR_WIRE.get() && SilentStepManager.isActive(living);
        if (moving && !silenced) {
            int soundInterval = BreachConfig.RAZOR_WIRE_SOUND_INTERVAL_TICKS.get();
            long lastSound = LAST_SOUND_TICK.getOrDefault(uuid, -100L);
            if (gameTime - lastSound >= soundInterval) {
                LAST_SOUND_TICK.put(uuid, gameTime);
                float vol = BreachConfig.RAZOR_WIRE_SOUND_VOLUME.get().floatValue();
                float pitch = 0.85f + level.random.nextFloat() * 0.35f;
                level.playSound(null, pos, SoundEvents.CHAIN_STEP, SoundSource.BLOCKS, vol, pitch);
                level.playSound(null, pos, SoundEvents.CHAIN_BREAK, SoundSource.BLOCKS, vol * 0.45f, pitch + 0.3f);
            }
        }

        // Optional contact damage (defaults to 0 like R6, configurable)
        float contactDmg = BreachConfig.RAZOR_WIRE_CONTACT_DAMAGE.get().floatValue();
        if (contactDmg > 0f && moving) {
            int dmgInterval = BreachConfig.RAZOR_WIRE_DAMAGE_INTERVAL_TICKS.get();
            long lastDmg = LAST_DAMAGE_TICK.getOrDefault(uuid, -100L);
            if (gameTime - lastDmg >= dmgInterval) {
                LAST_DAMAGE_TICK.put(uuid, gameTime);
                living.hurt(level.damageSources().sweetBerryBush(), contactDmg);
            }
        }
    }

    /** Standard left-click melee breaks razor wire after the configured hit count. */
    public static void onLeftClickBlock(PlayerInteractEvent.LeftClickBlock event) {
        if (event.getAction() != PlayerInteractEvent.LeftClickBlock.Action.START) return;
        if (!(event.getLevel() instanceof ServerLevel level)) return;

        BlockPos pos = event.getPos();
        if (!RazorWireData.get(level).isWire(pos)) return;

        Player player = event.getEntity();
        // Sledge hammer handles its own one-hit break
        if (player.getMainHandItem().getItem() instanceof SledgeHammerItem) return;

        event.setCanceled(true);

        if (player.getAbilities().instabuild && player.isShiftKeyDown()) {
            destroyWire(level, pos, false);
            return;
        }

        float power = BreachConfig.NORMAL_MELEE_POWER.get().floatValue();
        applyMeleeHit(level, player, pos, power);
    }

    /** Pick up with Shift + Right-Click. */
    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (event.getHand() != InteractionHand.MAIN_HAND) return;
        Player player = event.getEntity();
        if (!player.isShiftKeyDown()) return;
        if (!(event.getLevel() instanceof ServerLevel level)) return;

        BlockPos pos = event.getPos();
        if (!RazorWireData.get(level).isWire(pos)) return;

        destroyWire(level, pos, true);

        if (BreachConfig.RAZOR_WIRE_RETURN_ON_PICKUP.get() && !player.getAbilities().instabuild) {
            ItemStack returned = new ItemStack(Breachable.RAZOR_WIRE_ITEM.get());
            if (!player.getInventory().add(returned)) {
                player.drop(returned, false);
            }
        }

        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
    }

    /** Lets players break razor wire using TaCZ weapon melee (V key). */
    @SuppressWarnings("unchecked")
    public static void registerTaczMeleeHook() {
        try {
            Class<? extends Event> meleeEventClass =
                    (Class<? extends Event>) Class.forName("com.tacz.guns.api.event.common.GunMeleeEvent");
            Method getShooter = meleeEventClass.getMethod("getShooter");

            NeoForge.EVENT_BUS.addListener(meleeEventClass, event -> {
                if (!BreachConfig.RAZOR_WIRE_ALLOW_TACZ_MELEE.get()) return;
                try {
                    Object shooterObj = getShooter.invoke(event);
                    if (!(shooterObj instanceof Player player)) return;
                    if (!(player.level() instanceof ServerLevel level)) return;

                    double reach = BreachConfig.TACZ_MELEE_RANGE.get();
                    Vec3 eye = player.getEyePosition();
                    Vec3 end = eye.add(player.getLookAngle().scale(reach));

                    // Use OUTLINE raycast because razor wire has no full-block collision shape
                    BlockHitResult hit = level.clip(new ClipContext(
                            eye,
                            end,
                            ClipContext.Block.OUTLINE,
                            ClipContext.Fluid.NONE,
                            player
                    ));

                    BlockPos target = null;
                    if (hit.getType() == HitResult.Type.BLOCK && RazorWireData.get(level).isWire(hit.getBlockPos())) {
                        target = hit.getBlockPos();
                    } else if (player.getXRot() > 25.0f && RazorWireData.get(level).isWire(player.blockPosition())) {
                        target = player.blockPosition();
                    }

                    if (target != null) {
                        float power = BreachConfig.TACZ_MELEE_POWER.get().floatValue();
                        applyMeleeHit(level, player, target, power);
                    }
                } catch (Exception ignored) {}
            });
        } catch (ClassNotFoundException | NoSuchMethodException ignored) {
            // TaCZ absent or incompatible event signature
        }
    }

    public static void applyMeleeHit(ServerLevel level, Player player, BlockPos pos, float power) {
        long gameTime = level.getServer().getTickCount();
        long last = LAST_MELEE_TICK.getOrDefault(player.getUUID(), -100L);
        if (gameTime - last < 6) return;
        LAST_MELEE_TICK.put(player.getUUID(), gameTime);

        RazorWireData data = RazorWireData.get(level);
        if (!data.isWire(pos)) return;

        float total = data.addMeleeDamage(pos, power);
        int required = BreachConfig.RAZOR_WIRE_MELEE_HITS.get();

        if (total >= required) {
            destroyWire(level, pos, false);
        } else {
            level.sendParticles(
                    ParticleTypes.ELECTRIC_SPARK,
                    pos.getX() + 0.5, pos.getY() + 0.2, pos.getZ() + 0.5,
                    8, 0.22, 0.08, 0.22, 0.16
            );
            level.sendParticles(
                    new BlockParticleOption(ParticleTypes.BLOCK, Blocks.IRON_BARS.defaultBlockState()),
                    pos.getX() + 0.5, pos.getY() + 0.2, pos.getZ() + 0.5,
                    6, 0.2, 0.08, 0.2, 0.12
            );
            level.playSound(null, pos, SoundEvents.ANVIL_LAND, SoundSource.BLOCKS, 0.5f, 1.55f);
            level.playSound(null, pos, SoundEvents.CHAIN_BREAK, SoundSource.BLOCKS, 0.9f, 1.15f);
        }
    }

    public static void onExplosion(ServerLevel level, Vec3 center, float rawRadius) {
        if (!BreachConfig.RAZOR_WIRE_DESTROY_BY_EXPLOSIONS.get()) return;
        double maxDist = Math.max(2.2, rawRadius * 0.9);
        for (BlockPos pos : RazorWireData.get(level).getAllWires()) {
            if (Vec3.atCenterOf(pos).distanceTo(center) <= maxDist) {
                destroyWire(level, pos, false);
            }
        }
    }

    public static void destroyWire(ServerLevel level, BlockPos pos, boolean pickup) {
        RazorWireData.get(level).removeWire(pos);
        if (level.getBlockState(pos).getBlock() instanceof RazorWireBlock) {
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
        }

        if (pickup) {
            level.playSound(null, pos, SoundEvents.CHAIN_BREAK, SoundSource.BLOCKS, 0.8f, 1.25f);
        } else {
            level.sendParticles(
                    new BlockParticleOption(ParticleTypes.BLOCK, Blocks.IRON_BARS.defaultBlockState()),
                    pos.getX() + 0.5, pos.getY() + 0.25, pos.getZ() + 0.5,
                    18, 0.3, 0.12, 0.3, 0.2
            );
            level.sendParticles(
                    ParticleTypes.ELECTRIC_SPARK,
                    pos.getX() + 0.5, pos.getY() + 0.25, pos.getZ() + 0.5,
                    10, 0.25, 0.1, 0.25, 0.18
            );
            level.playSound(null, pos, SoundEvents.CHAIN_BREAK, SoundSource.BLOCKS, 1.15f, 0.8f);
            level.playSound(null, pos, SoundEvents.ITEM_BREAK, SoundSource.BLOCKS, 0.85f, 0.95f);
        }
    }
}