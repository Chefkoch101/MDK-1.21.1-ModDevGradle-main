package com.example.breachable;

import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;
import org.slf4j.Logger;

import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public final class MuteManager {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final DustParticleOptions JAM_RING_PARTICLE =
            new DustParticleOptions(new Vector3f(0.95f, 0.12f, 0.18f), 0.75f);

    private static final Map<UUID, Vec3> JAMMED_DRONE_POS = new HashMap<>();
    private static final Map<UUID, Long> LAST_PILOT_WARN = new HashMap<>();
    private static final Set<UUID> DARKENED_PILOTS = new HashSet<>();
    private static final Map<ResourceKey<Level>, Map<BlockPos, Long>> EMP_DISABLED_UNTIL = new HashMap<>();

    private MuteManager() {}

    public static void clearEmpDisabled(ServerLevel level) {
        EMP_DISABLED_UNTIL.remove(level.dimension());
    }

    public static boolean isJammerDisabled(ServerLevel level, BlockPos pos, long gameTime) {
        Map<BlockPos, Long> map = EMP_DISABLED_UNTIL.get(level.dimension());
        if (map == null) return false;
        Long until = map.get(pos);
        if (until == null) return false;
        if (gameTime >= until) {
            map.remove(pos);
            level.playSound(null, pos, SoundEvents.BEACON_ACTIVATE, SoundSource.BLOCKS, 0.55f, 1.55f);
            return false;
        }
        return true;
    }

    public static int disableInRadius(ServerLevel level, Vec3 center, double radius, int disableTicks, boolean destroy) {
        MuteData data = MuteData.get(level);
        double radiusSq = radius * radius;
        long until = level.getServer().getTickCount() + disableTicks;
        Map<BlockPos, Long> map = EMP_DISABLED_UNTIL.computeIfAbsent(level.dimension(), k -> new HashMap<>());
        int count = 0;

        for (BlockPos pos : data.getAllJammers()) {
            if (Vec3.atCenterOf(pos).distanceToSqr(center) > radiusSq) continue;
            count++;
            if (destroy) {
                destroyJammer(level, pos, false);
            } else {
                map.put(pos.immutable(), until);
                level.sendParticles(ParticleTypes.SMOKE, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, 10, 0.2, 0.15, 0.2, 0.03);
                level.playSound(null, pos, SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 0.7f, 1.3f);
            }
        }
        return count;
    }

    public static boolean tryPlaceJammer(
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
        if (MuteData.get(level).isJammer(placePos)
                || BanditData.get(level).isBattery(placePos)
                || BarricadeData.get(level).isBarricade(placePos)
                || ShieldData.get(level).isShieldBlock(placePos)) {
            return false;
        }

        BlockPos below = placePos.below();
        if (!level.getBlockState(below).isFaceSturdy(level, below, Direction.UP)) return false;

        if (BreachConfig.ENABLE_CHISEL_HOLES.get() && ModList.get().isLoaded("chiselsandbits")) {
            ChiselCompat.placeMuteJammerModel(level, placePos);
        } else {
            level.setBlock(placePos, Blocks.REDSTONE_BLOCK.defaultBlockState(), 3);
        }

        MuteData.get(level).addJammer(placePos);

        if (!player.getAbilities().instabuild) {
            stack.shrink(1);
        }

        level.playSound(null, placePos, SoundEvents.IRON_TRAPDOOR_CLOSE, SoundSource.BLOCKS, 0.9f, 1.3f);
        level.playSound(null, placePos, SoundEvents.BEACON_ACTIVATE, SoundSource.BLOCKS, 0.65f, 1.6f);

        if (BreachConfig.MUTE_CANCEL_ACTIVE_THERMITE.get()) {
            ThermiteManager.jamThermiteInRadius(level, placePos, BreachConfig.MUTE_RADIUS.get());
        }

        return true;
    }

    public static boolean isBlockJammed(ServerLevel level, BlockPos targetPos) {
        double radius = BreachConfig.MUTE_RADIUS.get();
        double radiusSq = radius * radius;
        Vec3 target = Vec3.atCenterOf(targetPos);
        long gameTime = level.getServer().getTickCount();

        for (BlockPos jammerPos : MuteData.get(level).getAllJammers()) {
            if (isJammerDisabled(level, jammerPos, gameTime)) continue;
            double effR = OverclockRelayManager.isPosOverclocked(level, jammerPos) ? (radius * 1.40) : radius;
            if (Vec3.atCenterOf(jammerPos).distanceToSqr(target) <= effR * effR) {
                return true;
            }
        }
        return false;
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        long gameTime = event.getServer().getTickCount();
        double radius = BreachConfig.MUTE_RADIUS.get();
        double radiusSq = radius * radius;
        boolean freezeDrones = BreachConfig.MUTE_FREEZE_DRONES.get();
        boolean staticPilot = BreachConfig.MUTE_APPLY_STATIC_TO_PILOT.get();
        boolean cancelThermite = BreachConfig.MUTE_CANCEL_ACTIVE_THERMITE.get();
        boolean showRing = BreachConfig.MUTE_SHOW_RADIUS_PARTICLES.get();
        boolean logEntities = BreachConfig.MUTE_LOG_NEARBY_ENTITIES.get();
        boolean checkPilotsThisTick = (gameTime % 4 == 0);

        if (gameTime % 200 == 0 && JAMMED_DRONE_POS.size() > 64) {
            JAMMED_DRONE_POS.clear();
        }

        Set<UUID> activelyJammedPilots = checkPilotsThisTick ? new HashSet<>() : Set.of();

        for (ServerLevel level : event.getServer().getAllLevels()) {
            MuteData data = MuteData.get(level);
            List<BlockPos> jammers = data.getAllJammers();
            if (jammers.isEmpty()) continue;

            for (BlockPos jammerPos : jammers) {
                BlockState state = level.getBlockState(jammerPos);
                BlockPos below = jammerPos.below();
                if (state.isAir() || !level.getBlockState(below).isFaceSturdy(level, below, Direction.UP)) {
                    destroyJammer(level, jammerPos, false);
                    continue;
                }

                if (isJammerDisabled(level, jammerPos, gameTime)) {
                    if (gameTime % 8 == 0) {
                        level.sendParticles(
                                ParticleTypes.SMOKE,
                                jammerPos.getX() + 0.5, jammerPos.getY() + 0.5, jammerPos.getZ() + 0.5,
                                2, 0.12, 0.12, 0.12, 0.02
                        );
                    }
                    continue;
                }

                Vec3 center = Vec3.atCenterOf(jammerPos);
                double effRadius = OverclockRelayManager.isPosOverclocked(level, jammerPos) ? (radius * 1.40) : radius;
                double effRadiusSq = effRadius * effRadius;

                if (cancelThermite && gameTime % 4 == 0) {
                    ThermiteManager.jamThermiteInRadius(level, jammerPos, effRadius);
                }

                if (freezeDrones || staticPilot || logEntities) {
                    AABB box = new AABB(center, center).inflate(effRadius);
                    for (Entity entity : level.getEntitiesOfClass(Entity.class, box)) {
                        if (entity instanceof Player || !entity.isAlive()) continue;

                        ResourceLocation entityId = BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType());
                        if (entity.position().distanceToSqr(center) > effRadiusSq) {
                            JAMMED_DRONE_POS.remove(entity.getUUID());
                            continue;
                        }

                        if (logEntities && gameTime % 20 == 0) {
                            LOGGER.info("[Breachable][Mute] Entity inside jammer radius: {}", entityId);
                        }

                        if (!BreachConfig.isJammedDroneEntity(entityId)) continue;

                        if (freezeDrones) {
                            Vec3 pinned = JAMMED_DRONE_POS.computeIfAbsent(entity.getUUID(), k -> entity.position());
                            double nextY = entity.onGround() ? entity.getY() : Math.max(entity.getY() - 0.04, jammerPos.getY() + 0.05);
                            entity.setDeltaMovement(0.0, entity.onGround() ? 0.0 : -0.04, 0.0);
                            entity.setPos(pinned.x, nextY, pinned.z);
                            entity.hurtMarked = true;
                            JAMMED_DRONE_POS.put(entity.getUUID(), new Vec3(pinned.x, nextY, pinned.z));
                        }

                        if (gameTime % 4 == 0) {
                            level.sendParticles(
                                    ParticleTypes.ELECTRIC_SPARK,
                                    entity.getX(), entity.getY() + 0.25, entity.getZ(),
                                    4, 0.15, 0.1, 0.15, 0.1
                            );
                        }

                        if (staticPilot && checkPilotsThisTick) {
                            Player pilot = findDronePilot(level, entity);
                            if (pilot != null && isActivelyPilotingDrone(level, pilot, entity, logEntities && gameTime % 40 == 0)) {
                                activelyJammedPilots.add(pilot.getUUID());
                                DARKENED_PILOTS.add(pilot.getUUID());
                                pilot.addEffect(new MobEffectInstance(MobEffects.DARKNESS, 25, 0, false, false, false));

                                long lastWarn = LAST_PILOT_WARN.getOrDefault(pilot.getUUID(), -100L);
                                if (gameTime - lastWarn >= 16) {
                                    LAST_PILOT_WARN.put(pilot.getUUID(), gameTime);
                                    pilot.displayClientMessage(
                                            Component.translatable("msg.breachable.mute_blocked_drone"),
                                            true
                                    );
                                    level.playSound(null, pilot.blockPosition(), SoundEvents.NOTE_BLOCK_BIT.value(), SoundSource.PLAYERS, 0.4f, 0.5f);
                                }
                            }
                        }
                    }
                }

                if (showRing && gameTime % 8 == 0) {
                    int points = 16;
                    double angleOffset = (gameTime * 0.08);
                    for (int i = 0; i < points; i++) {
                        double a = angleOffset + (i * Math.PI * 2.0 / points);
                        double px = center.x + Math.cos(a) * radius;
                        double pz = center.z + Math.sin(a) * radius;
                        level.sendParticles(JAM_RING_PARTICLE, px, jammerPos.getY() + 0.08, pz, 1, 0, 0, 0, 0);
                    }
                }
                if (gameTime % 30 == 0) {
                    level.playSound(null, jammerPos, SoundEvents.BEACON_AMBIENT, SoundSource.BLOCKS, 0.25f, 0.65f);
                }
            }
        }

        if (checkPilotsThisTick && !DARKENED_PILOTS.isEmpty()) {
            Iterator<UUID> it = DARKENED_PILOTS.iterator();
            while (it.hasNext()) {
                UUID uuid = it.next();
                if (!activelyJammedPilots.contains(uuid)) {
                    ServerPlayer player = event.getServer().getPlayerList().getPlayer(uuid);
                    if (player != null) {
                        player.removeEffect(MobEffects.DARKNESS);
                    }
                    it.remove();
                }
            }
        }
    }

    private static boolean isActivelyPilotingDrone(ServerLevel level, Player pilot, Entity drone, boolean logDebug) {
        if (pilot.getVehicle() == drone) return true;

        String droneUuid = drone.getStringUUID();
        ItemStack[] hands = {pilot.getMainHandItem(), pilot.getOffhandItem()};

        for (ItemStack stack : hands) {
            if (stack.isEmpty()) continue;

            ResourceLocation itemId = BuiltInRegistries.ITEM.getKey(stack.getItem());
            String path = itemId.getPath().toLowerCase();
            boolean isControllerItem = path.contains("monitor")
                    || path.contains("controller")
                    || path.contains("remote")
                    || path.contains("tablet");
            if (!isControllerItem) continue;

            try {
                Tag saved = stack.save(level.registryAccess());
                if (saved instanceof CompoundTag tag) {
                    if (logDebug) {
                        LOGGER.info("[Breachable][Mute] Held controller item={} nbt={}", itemId, tag);
                    }

                    String linkedDrone = findStringInTag(tag, "LinkedDrone", "linkedDrone", "linked_drone");
                    if (linkedDrone != null && !linkedDrone.isEmpty() && !linkedDrone.equals("none")
                            && !linkedDrone.equalsIgnoreCase(droneUuid)) {
                        continue;
                    }

                    Boolean using = findBooleanInTag(tag, "Using", "using", "IsUsing", "isUsing", "Controlling", "controlling");
                    if (using != null) {
                        return using;
                    }

                    if (linkedDrone != null || findBooleanInTag(tag, "Linked", "linked") != null) {
                        return false;
                    }
                }
            } catch (Exception ignored) {}
        }

        return false;
    }

    @Nullable
    private static Boolean findBooleanInTag(CompoundTag tag, String... keys) {
        for (String k : keys) {
            if (tag.contains(k, Tag.TAG_ANY_NUMERIC)) {
                return tag.getBoolean(k);
            }
        }
        for (String childKey : tag.getAllKeys()) {
            if (tag.contains(childKey, Tag.TAG_COMPOUND)) {
                Boolean nested = findBooleanInTag(tag.getCompound(childKey), keys);
                if (nested != null) return nested;
            }
        }
        return null;
    }

    @Nullable
    private static String findStringInTag(CompoundTag tag, String... keys) {
        for (String k : keys) {
            if (tag.contains(k, Tag.TAG_STRING)) {
                return tag.getString(k);
            }
        }
        for (String childKey : tag.getAllKeys()) {
            if (tag.contains(childKey, Tag.TAG_COMPOUND)) {
                String nested = findStringInTag(tag.getCompound(childKey), keys);
                if (nested != null) return nested;
            }
        }
        return null;
    }

    @Nullable
    private static Player findDronePilot(ServerLevel level, Entity drone) {
        String[] methods = {"getController", "getOwner", "getPilot"};
        for (String name : methods) {
            try {
                Method m = drone.getClass().getMethod(name);
                Object res = m.invoke(drone);
                if (res instanceof Player p) return p;
                if (res instanceof UUID uuid) {
                    Player p = level.getPlayerByUUID(uuid);
                    if (p != null) return p;
                }
                if (res instanceof String str && !str.isEmpty() && !str.equals("none")) {
                    try {
                        Player p = level.getPlayerByUUID(UUID.fromString(str));
                        if (p != null) return p;
                    } catch (IllegalArgumentException ignored) {}
                }
            } catch (Exception ignored) {}
        }

        try {
            CompoundTag nbt = drone.saveWithoutId(new CompoundTag());
            String[] keys = {"Controller", "controller", "Owner", "owner"};
            for (String key : keys) {
                if (nbt.hasUUID(key)) {
                    Player p = level.getPlayerByUUID(nbt.getUUID(key));
                    if (p != null) return p;
                } else if (nbt.contains(key)) {
                    String raw = nbt.getString(key);
                    if (!raw.isEmpty() && !raw.equals("none")) {
                        try {
                            Player p = level.getPlayerByUUID(UUID.fromString(raw));
                            if (p != null) return p;
                        } catch (IllegalArgumentException ignored) {}
                    }
                }
            }
        } catch (Exception ignored) {}

        return null;
    }

    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (event.getHand() != InteractionHand.MAIN_HAND) return;
        Player player = event.getEntity();
        if (!player.isShiftKeyDown()) return;
        if (!(event.getLevel() instanceof ServerLevel level)) return;

        BlockPos pos = event.getPos();
        if (!MuteData.get(level).isJammer(pos)) return;

        destroyJammer(level, pos, true);

        if (BreachConfig.MUTE_RETURN_ON_PICKUP.get() && !player.getAbilities().instabuild) {
            ItemStack returned = new ItemStack(Breachable.MUTE_JAMMER_ITEM.get());
            if (!player.getInventory().add(returned)) {
                player.drop(returned, false);
            }
        }

        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
    }

    public static void onLeftClickBlock(PlayerInteractEvent.LeftClickBlock event) {
        if (event.getAction() != PlayerInteractEvent.LeftClickBlock.Action.START) return;
        if (!(event.getLevel() instanceof ServerLevel level)) return;

        BlockPos pos = event.getPos();
        if (!MuteData.get(level).isJammer(pos)) return;

        event.setCanceled(true);
        destroyJammer(level, pos, false);
    }

    public static boolean tryDestroyJammerAt(ServerLevel level, BlockPos pos) {
        if (!MuteData.get(level).isJammer(pos)) return false;
        destroyJammer(level, pos, false);
        return true;
    }

    public static void onExplosion(ServerLevel level, Vec3 center, float rawRadius) {
        MuteData data = MuteData.get(level);
        double maxDist = Math.max(2.0, rawRadius * 0.85);
        for (BlockPos pos : data.getAllJammers()) {
            if (Vec3.atCenterOf(pos).distanceTo(center) <= maxDist) {
                destroyJammer(level, pos, false);
            }
        }
    }

    public static void destroyJammer(ServerLevel level, BlockPos pos, boolean pickup) {
        Map<BlockPos, Long> map = EMP_DISABLED_UNTIL.get(level.dimension());
        if (map != null) map.remove(pos);

        MuteData.get(level).removeJammer(pos);
        if (!level.getBlockState(pos).isAir()) {
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
        }
        level.sendParticles(
                ParticleTypes.ELECTRIC_SPARK,
                pos.getX() + 0.5, pos.getY() + 0.35, pos.getZ() + 0.5,
                pickup ? 6 : 20, 0.25, 0.2, 0.25, 0.22
        );
        if (!pickup) {
            level.sendParticles(
                    new BlockParticleOption(ParticleTypes.BLOCK, Blocks.IRON_BLOCK.defaultBlockState()),
                    pos.getX() + 0.5, pos.getY() + 0.35, pos.getZ() + 0.5,
                    12, 0.25, 0.2, 0.25, 0.15
            );
            level.playSound(null, pos, SoundEvents.ITEM_BREAK, SoundSource.BLOCKS, 1.0f, 0.8f);
        } else {
            level.playSound(null, pos, SoundEvents.IRON_TRAPDOOR_OPEN, SoundSource.BLOCKS, 0.8f, 1.2f);
        }
    }
}