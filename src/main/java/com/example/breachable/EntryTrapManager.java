package com.example.breachable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.scores.Team;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.joml.Vector3f;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class EntryTrapManager {
    private static final DustParticleOptions LASER_RED =
            new DustParticleOptions(new Vector3f(0.95f, 0.05f, 0.05f), 0.28f);
    private static final DustParticleOptions LASER_FLASH =
            new DustParticleOptions(new Vector3f(1.0f, 0.15f, 0.08f), 0.45f);

    private static final Map<ResourceKey<Level>, Map<BlockPos, Long>> EMP_DISABLED_UNTIL = new HashMap<>();

    private EntryTrapManager() {}

    public static void clearEmpDisabled(ServerLevel level) {
        EMP_DISABLED_UNTIL.remove(level.dimension());
    }

    public static boolean isTrapDisabled(ServerLevel level, BlockPos pos, long gameTime) {
        Map<BlockPos, Long> map = EMP_DISABLED_UNTIL.get(level.dimension());
        if (map == null) return false;
        Long until = map.get(pos);
        if (until == null) return false;
        if (gameTime >= until) {
            map.remove(pos);
            setBlockStage(level, pos, 2);
            level.playSound(null, pos, SoundEvents.TRIPWIRE_CLICK_ON, SoundSource.BLOCKS, 0.55f, 1.85f);
            return false;
        }
        return true;
    }

    public static int disableInRadius(ServerLevel level, Vec3 center, double radius, int disableTicks, boolean destroy) {
        EntryTrapData data = EntryTrapData.get(level);
        double radiusSq = radius * radius;
        long until = level.getServer().getTickCount() + disableTicks;
        Map<BlockPos, Long> map = EMP_DISABLED_UNTIL.computeIfAbsent(level.dimension(), k -> new HashMap<>());
        int count = 0;

        for (EntryTrapData.TrapEntry entry : data.getAllTraps()) {
            BlockPos pos = entry.pos();
            if (Vec3.atCenterOf(pos).distanceToSqr(center) > radiusSq) continue;
            count++;
            if (destroy) {
                destroyTrap(level, pos, false);
            } else {
                entry.triggerTicksRemaining = -1;
                map.put(pos.immutable(), until);
                setBlockStage(level, pos, 3);
                level.sendParticles(ParticleTypes.ELECTRIC_SPARK, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, 10, 0.18, 0.18, 0.18, 0.12);
                level.playSound(null, pos, SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 0.65f, 1.45f);
            }
        }
        return count;
    }

    public static boolean tryPlaceTrap(
            ServerLevel level,
            Player player,
            BlockPos clickedPos,
            Direction clickedFace,
            ItemStack stack
    ) {
        if (!clickedFace.getAxis().isHorizontal()) return false;

        BlockPos placePos = clickedPos.relative(clickedFace).immutable();
        if (!level.getBlockState(placePos).canBeReplaced()) return false;
        if (!level.getBlockState(clickedPos).isFaceSturdy(level, clickedPos, clickedFace)) return false;

        if (EntryTrapData.get(level).isTrap(placePos)
                || BanditData.get(level).isBattery(placePos)
                || MuteData.get(level).isJammer(placePos)
                || BarricadeData.get(level).isBarricade(placePos)
                || ShieldData.get(level).isShieldBlock(placePos)
                || RazorWireData.get(level).isWire(placePos)) {
            return false;
        }

        // Auto-detection:
        // Mode 1 (stealth corner): clicked the wall face beside the doorway
        // Mode 2 (inner frame): tucked flush against the defender-side doorframe edge
        Direction cwDir = clickedFace.getClockWise();
        Direction ccwDir = clickedFace.getCounterClockWise();

        boolean cwDoorOpen = isDoorwaySpace(level, clickedPos.relative(cwDir)) && isPassableAir(level, placePos.relative(cwDir));
        boolean ccwDoorOpen = isDoorwaySpace(level, clickedPos.relative(ccwDir)) && isPassableAir(level, placePos.relative(ccwDir));
        boolean backOpen = isDoorwaySpace(level, clickedPos.relative(clickedFace.getOpposite()));

        Direction beamDir = clickedFace;
        int side = 0;

        if (cwDoorOpen ^ ccwDoorOpen) {
            Direction candidateDoorDir = cwDoorOpen ? cwDir : ccwDir;
            boolean validCorner = backOpen
                    || (hasOppositeFrame(level, clickedPos, candidateDoorDir, BreachConfig.ENTRY_TRAP_MAX_RANGE.get())
                        && !hasSolidWithin(level, placePos, clickedFace, 2));
            if (validCorner) {
                beamDir = candidateDoorDir;
                side = cwDoorOpen ? 1 : 2;
            }
        }

        if (beamDir == clickedFace) {
            Vec3 toPlayer = player.position().subtract(Vec3.atCenterOf(placePos));
            double dotCw = toPlayer.x * cwDir.getStepX() + toPlayer.z * cwDir.getStepZ();
            if (dotCw > 0.18) {
                side = 1;
            } else if (dotCw < -0.18) {
                side = 2;
            }
        }

        int mountTicks = BreachConfig.ENTRY_TRAP_MOUNT_TICKS.get();
        int initialStage = mountTicks <= 0 ? 2 : 0;

        String teamName = PestManager.resolvePlayerTeamTag(player);
        EntryTrapData.get(level).addTrap(placePos, clickedFace, beamDir, side, player.getUUID(), teamName, mountTicks);

        BlockState state = Breachable.ENTRY_TRAP_BLOCK.get().defaultBlockState()
                .setValue(EntryTrapBlock.FACING, clickedFace)
                .setValue(EntryTrapBlock.SIDE, side)
                .setValue(EntryTrapBlock.STAGE, initialStage);
        level.setBlock(placePos, state, 3);

        if (!player.getAbilities().instabuild) {
            stack.shrink(1);
        }

        level.playSound(null, placePos, SoundEvents.IRON_TRAPDOOR_CLOSE, SoundSource.BLOCKS, 0.65f, 1.25f);
        return true;
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        long gameTime = event.getServer().getTickCount();

        for (ServerLevel level : event.getServer().getAllLevels()) {
            EntryTrapData data = EntryTrapData.get(level);
            List<EntryTrapData.TrapEntry> traps = data.getAllTraps();
            if (traps.isEmpty()) continue;

            double maxRange = BreachConfig.ENTRY_TRAP_MAX_RANGE.get();
            boolean showLaser = BreachConfig.ENTRY_TRAP_SHOW_LASER.get();
            boolean flashOnArm = BreachConfig.ENTRY_TRAP_FLASH_ON_ARM.get();
            int particleInterval = BreachConfig.ENTRY_TRAP_LASER_PARTICLE_INTERVAL.get();
            boolean triggerMobs = BreachConfig.ENTRY_TRAP_TRIGGER_ON_MOBS.get();
            boolean triggerTeammates = BreachConfig.ENTRY_TRAP_TRIGGER_ON_TEAMMATES.get();
            boolean triggerOwner = BreachConfig.ENTRY_TRAP_TRIGGER_ON_OWNER.get();

            for (EntryTrapData.TrapEntry entry : traps) {
                BlockPos pos = entry.pos();
                BlockState state = level.getBlockState(pos);
                if (!(state.getBlock() instanceof EntryTrapBlock)) {
                    data.removeTrap(pos);
                    continue;
                }

                // Check EMP disable timer
                if (isTrapDisabled(level, pos, gameTime)) {
                    if (state.getValue(EntryTrapBlock.STAGE) != 3) {
                        setBlockStage(level, pos, 3);
                    }
                    if (gameTime % 10 == 0) {
                        level.sendParticles(ParticleTypes.SMOKE, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, 1, 0.08, 0.08, 0.08, 0.01);
                    }
                    continue;
                }

                // Mounting animation
                if (!entry.isArmed()) {
                    entry.mountTicksRemaining--;
                    int half = Math.max(1, entry.mountTotalTicks / 2);

                    if (entry.mountTicksRemaining == half && state.getValue(EntryTrapBlock.STAGE) < 1) {
                        setBlockStage(level, pos, 1);
                        level.playSound(null, pos, SoundEvents.PISTON_CONTRACT, SoundSource.BLOCKS, 0.45f, 1.7f);
                        level.playSound(null, pos, SoundEvents.GRINDSTONE_USE, SoundSource.BLOCKS, 0.28f, 1.9f);
                    } else if (entry.mountTicksRemaining <= 0) {
                        entry.mountTicksRemaining = 0;
                        setBlockStage(level, pos, 2);
                        data.markDirty();
                        level.playSound(null, pos, SoundEvents.TRIPWIRE_CLICK_ON, SoundSource.BLOCKS, 0.65f, 1.9f);
                        level.playSound(null, pos, SoundEvents.NOTE_BLOCK_BIT.value(), SoundSource.BLOCKS, 0.35f, 1.95f);

                        if (flashOnArm) {
                            Vec3 start = getLaserStart(entry);
                            Vec3 end = traceLaserEnd(level, entry, start, maxRange);
                            spawnLaserParticles(level, start, end, LASER_FLASH, 0.24);
                        }
                    }
                    continue;
                }

                if (state.getValue(EntryTrapBlock.STAGE) != 2) {
                    setBlockStage(level, pos, 2);
                }

                // Triggered: short click delay before detonation
                if (entry.isTriggered()) {
                    entry.triggerTicksRemaining--;
                    if (entry.triggerTicksRemaining <= 0) {
                        detonateTrap(level, entry);
                    }
                    continue;
                }

                // Check laser tripwire beam
                if (gameTime % 2 != 0) continue;

                Vec3 start = getLaserStart(entry);
                Vec3 end = traceLaserEnd(level, entry, start, maxRange);

                if (showLaser && particleInterval > 0 && gameTime % particleInterval == 0) {
                    spawnLaserParticles(level, start, end, LASER_RED, 0.34);
                }

                // Ray-vs-AABB check for entities crossing the doorway
                AABB scanBox = new AABB(start, end).inflate(0.22, 0.28, 0.22);
                for (LivingEntity entity : level.getEntitiesOfClass(LivingEntity.class, scanBox)) {
                    if (!entity.isAlive() || entity.isSpectator()) continue;
                    if (entity instanceof ReconDroneEntity && !BreachConfig.DRONE_TRIGGERS_ENTRY_TRAPS.get()) continue;
                    boolean isPlayer = entity instanceof Player;
                    if (!isPlayer && !triggerMobs) continue;

                    if (isPlayer) {
                        if (!triggerOwner && entry.ownerUuid() != null && entry.ownerUuid().equals(entity.getUUID())) {
                            continue;
                        }
                        if (!triggerTeammates && !entry.teamName().isEmpty()) {
                            String mSide = MatchManager.getPlayerTeam(entity.getUUID());
                            if (entry.teamName().equals(mSide)) continue;
                            Team t = entity.getTeam();
                            if (t != null && entry.teamName().equals(t.getName())) continue;
                        }
                    } else if (entity instanceof SquadMinionEntity bot && bot.isMatchBot()) {
                        if (!triggerTeammates && !entry.teamName().isEmpty() && entry.teamName().equals(bot.getMatchSide())) {
                            continue;
                        }
                    }

                    if (entity.getBoundingBox().inflate(0.10).clip(start, end).isPresent()) {
                        int delay = BreachConfig.ENTRY_TRAP_TRIGGER_DELAY_TICKS.get();
                        level.playSound(null, pos, SoundEvents.TRIPWIRE_CLICK_ON, SoundSource.BLOCKS, 0.95f, 1.55f);
                        level.playSound(null, pos, SoundEvents.NOTE_BLOCK_BIT.value(), SoundSource.BLOCKS, 0.65f, 2.0f);
                        spawnLaserParticles(level, start, end, LASER_FLASH, 0.22);

                        if (delay <= 0) {
                            detonateTrap(level, entry);
                        } else {
                            entry.triggerTicksRemaining = delay;
                        }
                        break;
                    }
                }
            }
        }
    }

    private static void detonateTrap(ServerLevel level, EntryTrapData.TrapEntry entry) {
        BlockPos pos = entry.pos();
        EntryTrapData.get(level).removeTrap(pos);
        Map<BlockPos, Long> map = EMP_DISABLED_UNTIL.get(level.dimension());
        if (map != null) map.remove(pos);

        if (level.getBlockState(pos).getBlock() instanceof EntryTrapBlock) {
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
        }

        Vec3 start = getLaserStart(entry);
        Vec3 blastCenter = start.add(Vec3.atLowerCornerOf(entry.beamDir().getNormal()).scale(0.45));
        Entity owner = entry.ownerUuid() != null ? level.getPlayerByUUID(entry.ownerUuid()) : null;

        level.sendParticles(ParticleTypes.EXPLOSION_EMITTER, blastCenter.x, blastCenter.y, blastCenter.z, 1, 0, 0, 0, 0);
        level.sendParticles(ParticleTypes.FLAME, blastCenter.x, blastCenter.y, blastCenter.z, 20, 0.35, 0.35, 0.35, 0.16);
        level.sendParticles(ParticleTypes.LARGE_SMOKE, blastCenter.x, blastCenter.y, blastCenter.z, 14, 0.45, 0.45, 0.45, 0.08);
        level.playSound(null, pos, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.BLOCKS, 1.6f, 1.1f);

        boolean oc = OverclockRelayManager.isPosOverclocked(level, pos);
        float maxDamage = BreachConfig.ENTRY_TRAP_DAMAGE.get().floatValue() * (oc ? 1.35F : 1.0F);
        double blastRadius = BreachConfig.ENTRY_TRAP_BLAST_RADIUS.get() * (oc ? 1.25 : 1.0);
        boolean hurtTeammates = BreachConfig.ENTRY_TRAP_DAMAGE_TEAMMATES.get();

        if (maxDamage > 0f && blastRadius > 0.1) {
            AABB box = new AABB(blastCenter, blastCenter).inflate(blastRadius);
            for (LivingEntity target : level.getEntitiesOfClass(LivingEntity.class, box)) {
                if (!target.isAlive() || target.isSpectator()) continue;
                if (!hurtTeammates && !entry.teamName().isEmpty()) {
                    if (target instanceof Player) {
                        if (entry.teamName().equals(MatchManager.getPlayerTeam(target.getUUID()))) continue;
                        Team t = target.getTeam();
                        if (t != null && entry.teamName().equals(t.getName())) continue;
                    } else if (target instanceof SquadMinionEntity bot && bot.isMatchBot() && entry.teamName().equals(bot.getMatchSide())) {
                        continue;
                    }
                }

                double dist = target.position().add(0, target.getBbHeight() * 0.5, 0).distanceTo(blastCenter);
                if (dist > blastRadius) continue;

                float falloff = (float) Mth.clamp(1.0 - (dist / (blastRadius + 0.5)), 0.35, 1.0);
                target.hurt(level.damageSources().explosion(owner, owner), maxDamage * falloff);
            }
        }

        if (BreachConfig.ENTRY_TRAP_BREAK_BARRICADE.get()) {
            BarricadeData bData = BarricadeData.get(level);
            Set<Integer> toBreak = new HashSet<>();
            BlockPos blastBlock = BlockPos.containing(blastCenter);
            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        BlockPos bp = blastBlock.offset(dx, dy, dz);
                        BarricadeData.BarricadeGroup g = bData.getAt(bp);
                        if (g != null && !g.armored()) {
                            toBreak.add(g.id());
                        }
                    }
                }
            }
            for (int id : toBreak) {
                BarricadeManager.shatterBarricade(level, bData, id, false);
            }
        }

        double carveRadius = BreachConfig.ENTRY_TRAP_CARVE_RADIUS.get();
        if (carveRadius > 0.1 && BreachConfig.ENABLE_CHISEL_HOLES.get() && ModList.get().isLoaded("chiselsandbits")) {
            ChiselCompat.applyImpactBreach(level, blastCenter, carveRadius, 2.0f, owner);
        }
    }

    public static void onLeftClickBlock(PlayerInteractEvent.LeftClickBlock event) {
        if (event.getAction() != PlayerInteractEvent.LeftClickBlock.Action.START) return;
        if (!(event.getLevel() instanceof ServerLevel level)) return;

        BlockPos pos = event.getPos();
        if (!EntryTrapData.get(level).isTrap(pos)) return;
        if (event.getEntity().getMainHandItem().getItem() instanceof SledgeHammerItem) return;

        event.setCanceled(true);
        destroyTrap(level, pos, false);
    }

    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (event.getHand() != InteractionHand.MAIN_HAND) return;
        Player player = event.getEntity();
        if (!player.isShiftKeyDown()) return;
        if (!(event.getLevel() instanceof ServerLevel level)) return;

        BlockPos pos = event.getPos();
        EntryTrapData.TrapEntry entry = EntryTrapData.get(level).getAt(pos);
        if (entry == null) return;

        boolean canPickup = player.getAbilities().instabuild
                || (entry.ownerUuid() != null && entry.ownerUuid().equals(player.getUUID()))
                || (!entry.teamName().isEmpty() && player.getTeam() != null && entry.teamName().equals(player.getTeam().getName()));

        if (!canPickup) {
            player.displayClientMessage(Component.translatable("msg.breachable.enemy_trap"), true);
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.FAIL);
            return;
        }

        destroyTrap(level, pos, true);
        if (BreachConfig.ENTRY_TRAP_RETURN_ON_PICKUP.get() && !player.getAbilities().instabuild) {
            ItemStack returned = new ItemStack(Breachable.ENTRY_TRAP_ITEM.get());
            if (!player.getInventory().add(returned)) {
                player.drop(returned, false);
            }
        }

        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
    }

    public static boolean tryDestroyTrapAt(ServerLevel level, BlockPos pos) {
        if (!EntryTrapData.get(level).isTrap(pos)) return false;
        destroyTrap(level, pos, false);
        return true;
    }

    public static void onExplosion(ServerLevel level, Vec3 center, float rawRadius) {
        double maxDist = Math.max(2.0, rawRadius * 0.85);
        for (EntryTrapData.TrapEntry entry : EntryTrapData.get(level).getAllTraps()) {
            if (Vec3.atCenterOf(entry.pos()).distanceTo(center) <= maxDist) {
                destroyTrap(level, entry.pos(), false);
            }
        }
    }

    public static void destroyTrap(ServerLevel level, BlockPos pos, boolean pickup) {
        Map<BlockPos, Long> map = EMP_DISABLED_UNTIL.get(level.dimension());
        if (map != null) map.remove(pos);

        EntryTrapData.get(level).removeTrap(pos);
        if (level.getBlockState(pos).getBlock() instanceof EntryTrapBlock) {
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
        }

        if (pickup) {
            level.playSound(null, pos, SoundEvents.IRON_TRAPDOOR_OPEN, SoundSource.BLOCKS, 0.75f, 1.3f);
        } else {
            level.sendParticles(
                    ParticleTypes.ELECTRIC_SPARK,
                    pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5,
                    16, 0.2, 0.2, 0.2, 0.22
            );
            level.sendParticles(
                    new BlockParticleOption(ParticleTypes.BLOCK, Blocks.IRON_BLOCK.defaultBlockState()),
                    pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5,
                    10, 0.2, 0.2, 0.2, 0.15
            );
            level.playSound(null, pos, SoundEvents.ITEM_BREAK, SoundSource.BLOCKS, 0.95f, 1.05f);
        }
    }

    private static void setBlockStage(ServerLevel level, BlockPos pos, int stage) {
        BlockState state = level.getBlockState(pos);
        if (state.getBlock() instanceof EntryTrapBlock && state.getValue(EntryTrapBlock.STAGE) != stage) {
            level.setBlock(pos, state.setValue(EntryTrapBlock.STAGE, stage), 3);
        }
    }

    private static boolean isDoorwaySpace(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        if (state.canBeReplaced() || state.getCollisionShape(level, pos).isEmpty()) return true;
        return BarricadeData.get(level).isBarricade(pos);
    }

    private static boolean isPassableAir(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        return state.canBeReplaced() || state.getCollisionShape(level, pos).isEmpty();
    }

    private static boolean hasOppositeFrame(ServerLevel level, BlockPos wallPos, Direction doorDir, double maxRange) {
        int steps = Math.max(2, Mth.ceil(maxRange) + 1);
        for (int i = 1; i <= steps; i++) {
            BlockPos check = wallPos.relative(doorDir, i);
            if (!isDoorwaySpace(level, check)) {
                return i >= 2;
            }
        }
        return false;
    }

    private static boolean hasSolidWithin(ServerLevel level, BlockPos fromPos, Direction dir, int maxBlocks) {
        for (int i = 1; i <= maxBlocks; i++) {
            BlockPos check = fromPos.relative(dir, i);
            if (!isPassableAir(level, check)) return true;
        }
        return false;
    }

    private static Vec3 getLaserStart(EntryTrapData.TrapEntry entry) {
        Vec3 center = Vec3.atCenterOf(entry.pos());
        Vec3 towardWall = Vec3.atLowerCornerOf(entry.mountFace().getOpposite().getNormal());

        if (entry.isCornerMounted()) {
            Vec3 alongDoor = Vec3.atLowerCornerOf(entry.beamDir().getNormal());
            return center.add(towardWall.scale(0.34)).add(alongDoor.scale(0.52));
        }

        Direction cwDir = entry.mountFace().getClockWise();
        double lateral = (entry.side() == 1) ? 0.34 : (entry.side() == 2 ? -0.34 : 0.0);
        Vec3 sideOffset = Vec3.atLowerCornerOf(cwDir.getNormal()).scale(lateral);
        return center.add(towardWall.scale(0.24)).add(sideOffset);
    }

    private static Vec3 traceLaserEnd(ServerLevel level, EntryTrapData.TrapEntry entry, Vec3 start, double maxRange) {
        double effectiveRange = maxRange;

        if (entry.isCornerMounted()) {
            BlockPos wallBase = entry.pos().relative(entry.mountFace().getOpposite());
            int maxSteps = Math.max(1, Mth.ceil(maxRange) + 1);
            int measuredDoorWidth = -1;
            for (int step = 1; step <= maxSteps; step++) {
                BlockPos doorWall = wallBase.relative(entry.beamDir(), step);
                if (!isDoorwaySpace(level, doorWall)) {
                    measuredDoorWidth = step - 1;
                    break;
                }
            }
            if (measuredDoorWidth > 0) {
                effectiveRange = Math.min(maxRange, measuredDoorWidth - 0.04);
            } else {
                effectiveRange = Math.min(maxRange, 1.5);
            }
        }

        Vec3 dir = Vec3.atLowerCornerOf(entry.beamDir().getNormal());
        Vec3 maxEnd = start.add(dir.scale(Math.max(0.5, effectiveRange)));
        BlockHitResult clip = level.clip(new ClipContext(
                start,
                maxEnd,
                ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE,
                CollisionContext.empty()
        ));
        return clip.getType() == HitResult.Type.BLOCK ? clip.getLocation() : maxEnd;
    }

    private static void spawnLaserParticles(ServerLevel level, Vec3 start, Vec3 end, DustParticleOptions particle, double step) {
        Vec3 diff = end.subtract(start);
        double len = diff.length();
        if (len < 0.05) return;
        Vec3 dir = diff.scale(1.0 / len);
        for (double d = 0.05; d < len; d += step) {
            Vec3 p = start.add(dir.scale(d));
            level.sendParticles(particle, p.x, p.y, p.z, 1, 0, 0, 0, 0);
        }
    }
}
