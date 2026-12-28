package com.example.breachable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Server engine for the Overclock Relay (Wave 28b):
 * - Deployable 3D floor station (shootable, EMP-disableable, Shift+RMB owner pickup).
 * - Team-exclusive Line-of-Sight energy beams linking to allied Defense gadgets:
 *     * Aruni Surya Laser Gate (+burn dmg, shorter cooldown)
 *     * Denari T.R.I.P. Connector (+trip dmg, +1 slow amp, faster rearm)
 *     * Ammo Siphon Disruptor (+range, +1 bonus drained round)
 *     * Mute Signal Jammer (+40% jamming radius)
 *     * Bandit Shock Battery (+shock dmg, faster shock interval)
 *     * Electroclaw (+shock dmg, +25% electrification radius)
 *     * Sanity Station (+60% sanity regen, +25% radius)
 *     * Spring Snap Trap (+burst dmg, +35% root duration)
 *     * Entry Laser Trap (+explosion dmg, +25% blast radius)
 *     * Ballistic Armor Pack (40% faster plate equip, +25% plate HP)
 */
public final class OverclockRelayManager {
    private static final class PendingDeploy {
        final BlockPos pos;
        final Direction facing;
        PendingDeploy(BlockPos pos, Direction facing) {
            this.pos = pos.immutable();
            this.facing = facing;
        }
    }

    private static final class TaggedBeam {
        final String teamName;
        @Nullable final UUID ownerUuid;
        final OverclockRelaySyncPayload.EnergyBeam beam;
        TaggedBeam(String teamName, @Nullable UUID ownerUuid, OverclockRelaySyncPayload.EnergyBeam beam) {
            this.teamName = teamName;
            this.ownerUuid = ownerUuid;
            this.beam = beam;
        }
    }

    private static final Map<UUID, PendingDeploy> PENDING = new HashMap<>();
    private static final Map<ResourceKey<Level>, Set<Long>> OVERCLOCKED_BLOCKS = new HashMap<>();
    private static final Set<UUID> OVERCLOCKED_ENTITIES = new HashSet<>();

    private OverclockRelayManager() {}

    /** Fast O(1) lookup for any block-based defense gadget (Mute, Bandit, Surya, Sanity, SnapTrap, EntryTrap, ArmorPack). */
    public static boolean isPosOverclocked(ServerLevel level, BlockPos pos) {
        if (!Wave8Config.OVERCLOCK_RELAY_ENABLED.get()) return false;
        Set<Long> set = OVERCLOCKED_BLOCKS.get(level.dimension());
        return set != null && set.contains(pos.asLong());
    }

    /** Fast O(1) lookup for any entity-based defense gadget (Denari, Siphon, Electroclaw). */
    public static boolean isEntityOverclocked(UUID entityId) {
        return Wave8Config.OVERCLOCK_RELAY_ENABLED.get() && OVERCLOCKED_ENTITIES.contains(entityId);
    }

    public static boolean canBeginPlacementClient(Level level, BlockPos placePos) {
        if (!Wave8Config.OVERCLOCK_RELAY_ENABLED.get()) return false;
        BlockPos below = placePos.below();
        return level.getBlockState(placePos).canBeReplaced()
                && level.getBlockState(below).isFaceSturdy(level, below, Direction.UP);
    }

    public static boolean beginDeployment(ServerLevel level, ServerPlayer player, BlockPos placePos, Direction facing) {
        if (!Wave8Config.OVERCLOCK_RELAY_ENABLED.get()) return false;
        BlockPos below = placePos.below();
        if (!level.getBlockState(placePos).canBeReplaced()) return false;
        if (!level.getBlockState(below).isFaceSturdy(level, below, Direction.UP)) return false;
        if (OverclockRelayData.get(level).isRelay(placePos)) return false;

        PENDING.put(player.getUUID(), new PendingDeploy(placePos, facing));
        level.playSound(null, placePos, SoundEvents.IRON_TRAPDOOR_OPEN, SoundSource.BLOCKS, 0.7F, 1.35F);
        return true;
    }

    public static void onDeployTick(ServerLevel level, ServerPlayer player, int elapsed, int total) {
        PendingDeploy p = PENDING.get(player.getUUID());
        if (p == null) return;
        if (player.position().distanceToSqr(Vec3.atCenterOf(p.pos)) > 20.0
                || !level.getBlockState(p.pos).canBeReplaced()) {
            cancelDeployment(level, player, true);
            player.stopUsingItem();
            return;
        }
        if (elapsed % 5 == 0) {
            player.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 8, 3, false, false, false));
            level.playSound(null, p.pos, SoundEvents.NOTE_BLOCK_CHIME.value(), SoundSource.BLOCKS, 0.45F, 1.15F + 0.5F * (elapsed / (float) Math.max(1, total)));
        }
        int pct = Mth.clamp(Math.round((elapsed * 100.0F) / Math.max(1, total)), 0, 100);
        player.displayClientMessage(Component.translatable("bar.breachable.placing_overclock_relay", pct), true);
    }

    public static void completeDeployment(ServerLevel level, ServerPlayer player, ItemStack stack) {
        PendingDeploy p = PENDING.remove(player.getUUID());
        if (p == null) return;
        if (!level.getBlockState(p.pos).canBeReplaced()) return;

        float hp = Wave8Config.OVERCLOCK_RELAY_HP.get().floatValue();
        ResetData.recordOriginal(level, p.pos);
        BlockState state = Breachable.OVERCLOCK_RELAY_BLOCK.get().defaultBlockState()
                .setValue(OverclockRelayBlock.FACING, p.facing)
                .setValue(OverclockRelayBlock.ACTIVE, true);
        level.setBlock(p.pos, state, 3);

        String team = resolveTeam(player);
        OverclockRelayData.get(level).addRelay(p.pos, player.getUUID(), team, hp);

        if (!player.getAbilities().instabuild) {
            stack.shrink(1);
        }
        level.playSound(null, p.pos, SoundEvents.BEACON_ACTIVATE, SoundSource.BLOCKS, 0.9F, 1.55F);
        level.sendParticles(ParticleTypes.ELECTRIC_SPARK, p.pos.getX() + 0.5, p.pos.getY() + 0.72, p.pos.getZ() + 0.5, 14, 0.25, 0.25, 0.25, 0.12);
        player.displayClientMessage(Component.translatable("msg.breachable.overclock_relay.deployed"), true);
    }

    public static void cancelDeployment(ServerLevel level, ServerPlayer player, boolean notify) {
        if (PENDING.remove(player.getUUID()) != null && notify) {
            player.displayClientMessage(Component.translatable("msg.breachable.overclock_relay.cancelled"), true);
        }
    }

    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (event.getHand() != InteractionHand.MAIN_HAND) return;
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (!player.isShiftKeyDown()) return;

        BlockPos pos = event.getPos();
        OverclockRelayData.RelayEntry entry = OverclockRelayData.get(level).getAt(pos);
        if (entry == null) return;

        if (!Wave8Config.OVERCLOCK_RELAY_ALLOW_OWNER_PICKUP.get()) return;
        if (entry.ownerUuid != null && !entry.ownerUuid.equals(player.getUUID()) && !player.getAbilities().instabuild) return;

        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.CONSUME);
        destroyRelay(level, pos, false);
        if (!player.getAbilities().instabuild) {
            ItemStack back = new ItemStack(Breachable.OVERCLOCK_RELAY_ITEM.get());
            if (!player.getInventory().add(back)) {
                player.drop(back, false);
            }
        }
        level.playSound(null, pos, SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, 0.75F, 1.2F);
    }

    public static void onLeftClickBlock(PlayerInteractEvent.LeftClickBlock event) {
        if (event.getAction() != PlayerInteractEvent.LeftClickBlock.Action.START) return;
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        BlockPos pos = event.getPos();
        if (!OverclockRelayData.get(level).isRelay(pos)) return;
        event.setCanceled(true);
        destroyRelay(level, pos, true);
    }

    public static void onBlockBreak(ServerLevel level, BlockPos pos) {
        if (OverclockRelayData.get(level).isRelay(pos)) {
            OverclockRelayData.get(level).removeRelay(pos);
        }
    }

    public static boolean tryBulletHitAt(ServerLevel level, BlockPos pos, float rawDamage) {
        OverclockRelayData data = OverclockRelayData.get(level);
        OverclockRelayData.RelayEntry entry = data.getAt(pos);
        if (entry == null) return false;

        entry.hp -= Math.max(1.0F, rawDamage);
        data.setDirty();
        if (entry.hp <= 0.0F) {
            destroyRelay(level, pos, true);
        } else {
            level.playSound(null, pos, SoundEvents.ANVIL_LAND, SoundSource.BLOCKS, 0.45F, 1.75F);
            level.sendParticles(ParticleTypes.ELECTRIC_SPARK, pos.getX() + 0.5, pos.getY() + 0.55, pos.getZ() + 0.5, 6, 0.2, 0.2, 0.2, 0.14);
        }
        return true;
    }

    public static void onExplosion(ServerLevel level, Vec3 center, float rawRadius) {
        OverclockRelayData data = OverclockRelayData.get(level);
        double rSq = (rawRadius + 2.0) * (rawRadius + 2.0);
        for (OverclockRelayData.RelayEntry e : data.getAll()) {
            if (Vec3.atCenterOf(e.pos).distanceToSqr(center) <= rSq) {
                destroyRelay(level, e.pos, true);
            }
        }
    }

    public static int onEmpPulse(ServerLevel level, Vec3 center, double radius, int disableTicks) {
        if (!Wave8Config.OVERCLOCK_RELAY_ENABLED.get()) return 0;
        OverclockRelayData data = OverclockRelayData.get(level);
        double rSq = radius * radius;
        long until = level.getServer().getTickCount() + disableTicks;
        int hit = 0;
        for (OverclockRelayData.RelayEntry e : data.getAll()) {
            if (Vec3.atCenterOf(e.pos).distanceToSqr(center) <= rSq) {
                e.empDisabledUntilTick = Math.max(e.empDisabledUntilTick, until);
                data.setDirty();
                hit++;
            }
        }
        return hit;
    }

    public static void destroyRelay(ServerLevel level, BlockPos pos, boolean fx) {
        OverclockRelayData.get(level).removeRelay(pos);
        if (level.getBlockState(pos).getBlock() instanceof OverclockRelayBlock) {
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
        }
        if (fx) {
            level.playSound(null, pos, SoundEvents.BEACON_DEACTIVATE, SoundSource.BLOCKS, 1.0F, 0.85F);
            level.sendParticles(
                    new BlockParticleOption(ParticleTypes.BLOCK, Blocks.IRON_BLOCK.defaultBlockState()),
                    pos.getX() + 0.5, pos.getY() + 0.45, pos.getZ() + 0.5, 16, 0.28, 0.28, 0.28, 0.16
            );
            level.sendParticles(ParticleTypes.ELECTRIC_SPARK, pos.getX() + 0.5, pos.getY() + 0.55, pos.getZ() + 0.5, 14, 0.25, 0.25, 0.25, 0.18);
        }
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        if (!Wave8Config.OVERCLOCK_RELAY_ENABLED.get()) return;
        MinecraftServer server = event.getServer();
        long now = server.getTickCount();
        if (now % 6 != 0) return;

        double range = Math.max(2.0, Wave8Config.OVERCLOCK_RELAY_RANGE.get());
        double rangeSq = range * range;
        boolean reqLos = Wave8Config.OVERCLOCK_RELAY_REQUIRE_LOS.get();
        boolean teamOnlyBeams = Wave8Config.OVERCLOCK_RELAY_TEAM_EXCLUSIVE_BEAMS.get();

        OVERCLOCKED_ENTITIES.clear();

        for (ServerLevel level : server.getAllLevels()) {
            OverclockRelayData data = OverclockRelayData.get(level);
            Set<Long> boostedBlocks = new HashSet<>();
            List<TaggedBeam> beams = new ArrayList<>();

            if (data.getCount() > 0) {
                for (OverclockRelayData.RelayEntry relay : data.getAll()) {
                    BlockState bs = level.getBlockState(relay.pos);
                    if (!(bs.getBlock() instanceof OverclockRelayBlock)) {
                        data.removeRelay(relay.pos);
                        continue;
                    }
                    BlockPos below = relay.pos.below();
                    if (!level.getBlockState(below).isFaceSturdy(level, below, Direction.UP)) {
                        destroyRelay(level, relay.pos, true);
                        continue;
                    }

                    boolean empOff = relay.empDisabledUntilTick > now;
                    boolean activeProp = bs.getValue(OverclockRelayBlock.ACTIVE);
                    if (activeProp == empOff) {
                        level.setBlock(relay.pos, bs.setValue(OverclockRelayBlock.ACTIVE, !empOff), 3);
                    }
                    if (empOff) {
                        level.sendParticles(ParticleTypes.ELECTRIC_SPARK, relay.pos.getX() + 0.5, relay.pos.getY() + 0.72, relay.pos.getZ() + 0.5, 3, 0.18, 0.15, 0.18, 0.05);
                        continue;
                    }

                    // Strictly above OverclockRelayBlock's 12.5/16 (0.78125) hitbox so LoS rays never self-clip!
                    Vec3 coil = new Vec3(relay.pos.getX() + 0.5, relay.pos.getY() + 0.84, relay.pos.getZ() + 0.5);

                    // 1. Aruni Surya Laser Gates
                    for (SuryaGateData.GateEntry g : SuryaGateData.get(level).getAll()) {
                        if (!isAlliedGadget(relay, g.ownerUuid, "")) continue;
                        Vec3 tgt = Vec3.atCenterOf(g.projectorPos());
                        if (canLink(level, relay.pos, g.projectorPos(), coil, tgt, rangeSq, reqLos)) {
                            boostedBlocks.add(g.projectorPos().asLong());
                            beams.add(new TaggedBeam(relay.teamName, relay.ownerUuid, new OverclockRelaySyncPayload.EnergyBeam(coil.x, coil.y, coil.z, tgt.x, tgt.y, tgt.z)));
                        }
                    }

                    // 2. Mute RF Signal Jammers (Defender gadget)
                    if (!"ATK".equals(relay.teamName)) {
                        for (BlockPos jp : MuteData.get(level).getAllJammers()) {
                            Vec3 tgt = new Vec3(jp.getX() + 0.5, jp.getY() + 0.35, jp.getZ() + 0.5);
                            if (canLink(level, relay.pos, jp, coil, tgt, rangeSq, reqLos)) {
                                boostedBlocks.add(jp.asLong());
                                beams.add(new TaggedBeam(relay.teamName, relay.ownerUuid, new OverclockRelaySyncPayload.EnergyBeam(coil.x, coil.y, coil.z, tgt.x, tgt.y, tgt.z)));
                            }
                        }
                    }

                    // 3. Bandit Shock Batteries (Defender gadget)
                    if (!"ATK".equals(relay.teamName)) {
                        for (BlockPos bp : BanditData.get(level).getAllBatteries()) {
                            Vec3 tgt = new Vec3(bp.getX() + 0.5, bp.getY() + 0.32, bp.getZ() + 0.5);
                            if (canLink(level, relay.pos, bp, coil, tgt, rangeSq, reqLos)) {
                                boostedBlocks.add(bp.asLong());
                                beams.add(new TaggedBeam(relay.teamName, relay.ownerUuid, new OverclockRelaySyncPayload.EnergyBeam(coil.x, coil.y, coil.z, tgt.x, tgt.y, tgt.z)));
                            }
                        }
                    }

                    // 4. Sanity Stations
                    for (SanityStationData.StationEntry st : SanityStationData.get(level).getAll()) {
                        if (!isAlliedGadget(relay, st.ownerUuid, st.teamName)) continue;
                        Vec3 tgt = new Vec3(st.pos.getX() + 0.5, st.pos.getY() + 0.38, st.pos.getZ() + 0.5);
                        if (canLink(level, relay.pos, st.pos, coil, tgt, rangeSq, reqLos)) {
                            boostedBlocks.add(st.pos.asLong());
                            beams.add(new TaggedBeam(relay.teamName, relay.ownerUuid, new OverclockRelaySyncPayload.EnergyBeam(coil.x, coil.y, coil.z, tgt.x, tgt.y, tgt.z)));
                        }
                    }

                    // 5. Spring Snap Traps
                    for (SnapTrapData.TrapEntry tr : SnapTrapData.get(level).getAll()) {
                        if (tr.triggered || !isAlliedGadget(relay, tr.ownerUuid, tr.teamName)) continue;
                        Vec3 tgt = new Vec3(tr.pos.getX() + 0.5, tr.pos.getY() + 0.14, tr.pos.getZ() + 0.5);
                        if (canLink(level, relay.pos, tr.pos, coil, tgt, rangeSq, reqLos)) {
                            boostedBlocks.add(tr.pos.asLong());
                            beams.add(new TaggedBeam(relay.teamName, relay.ownerUuid, new OverclockRelaySyncPayload.EnergyBeam(coil.x, coil.y, coil.z, tgt.x, tgt.y, tgt.z)));
                        }
                    }

                    // 6. Entry Laser Traps
                    for (EntryTrapData.TrapEntry et : EntryTrapData.get(level).getAllTraps()) {
                        if (!isAlliedGadget(relay, et.ownerUuid(), et.teamName())) continue;
                        Vec3 tgt = Vec3.atCenterOf(et.pos());
                        if (canLink(level, relay.pos, et.pos(), coil, tgt, rangeSq, reqLos)) {
                            boostedBlocks.add(et.pos().asLong());
                            beams.add(new TaggedBeam(relay.teamName, relay.ownerUuid, new OverclockRelaySyncPayload.EnergyBeam(coil.x, coil.y, coil.z, tgt.x, tgt.y, tgt.z)));
                        }
                    }

                    // 6b. Unfinished Score (SCP-012): +25% LoS range & +30% faster exposure!
                    for (BadCompositionData.ScoreEntry sc : BadCompositionData.get(level).getAll()) {
                        if (sc.completed || !isAlliedGadget(relay, sc.ownerUuid, sc.teamName)) continue;
                        Vec3 tgt = new Vec3(sc.pos.getX() + 0.5, sc.pos.getY() + 0.16, sc.pos.getZ() + 0.5);
                        if (canLink(level, relay.pos, sc.pos, coil, tgt, rangeSq, reqLos)) {
                            boostedBlocks.add(sc.pos.asLong());
                            beams.add(new TaggedBeam(relay.teamName, relay.ownerUuid, new OverclockRelaySyncPayload.EnergyBeam(coil.x, coil.y, coil.z, tgt.x, tgt.y, tgt.z)));
                        }
                    }

                    // 7. Ballistic Armor Pack Bags
                    for (ArmorPackData.PackEntry ap : ArmorPackData.get(level).getAll()) {
                        if (ap.platesRemaining <= 0 || !isAlliedGadget(relay, ap.ownerUuid, ap.teamName)) continue;
                        Vec3 tgt = new Vec3(ap.pos.getX() + 0.5, ap.pos.getY() + 0.35, ap.pos.getZ() + 0.5);
                        if (canLink(level, relay.pos, ap.pos, coil, tgt, rangeSq, reqLos)) {
                            boostedBlocks.add(ap.pos.asLong());
                            beams.add(new TaggedBeam(relay.teamName, relay.ownerUuid, new OverclockRelaySyncPayload.EnergyBeam(coil.x, coil.y, coil.z, tgt.x, tgt.y, tgt.z)));
                        }
                    }

                    // 8. Entity Defense Gadgets: Denari Connectors, Ammo Siphon Disruptors, Electroclaws!
                    for (Entity ent : level.getAllEntities()) {
                        if (!ent.isAlive()) continue;
                        if (ent instanceof DenariConnectorEntity dc && dc.isStuck()) {
                            if (!isAlliedGadget(relay, dc.getOwnerUuid(), "")) continue;
                            Vec3 tgt = dc.getLaserAnchor();
                            if (canLinkEntity(level, relay.pos, coil, tgt, rangeSq, reqLos)) {
                                OVERCLOCKED_ENTITIES.add(dc.getUUID());
                                beams.add(new TaggedBeam(relay.teamName, relay.ownerUuid, new OverclockRelaySyncPayload.EnergyBeam(coil.x, coil.y, coil.z, tgt.x, tgt.y, tgt.z)));
                            }
                        } else if (ent instanceof SiphonDisruptorEntity sd) {
                            if (!isAlliedGadget(relay, sd.getOwnerUuid(), "")) continue;
                            Vec3 tgt = sd.getEmitterPos();
                            if (canLinkEntity(level, relay.pos, coil, tgt, rangeSq, reqLos)) {
                                OVERCLOCKED_ENTITIES.add(sd.getUUID());
                                beams.add(new TaggedBeam(relay.teamName, relay.ownerUuid, new OverclockRelaySyncPayload.EnergyBeam(coil.x, coil.y, coil.z, tgt.x, tgt.y, tgt.z)));
                            }
                        } else if (ent instanceof ElectroClawEntity ec && ec.isActive(now)) {
                            if (!isAlliedGadget(relay, ec.getOwnerUuid(), "")) continue;
                            Vec3 tgt = ec.position().add(0.0, 0.14, 0.0);
                            if (canLinkEntity(level, relay.pos, coil, tgt, rangeSq, reqLos)) {
                                OVERCLOCKED_ENTITIES.add(ec.getUUID());
                                beams.add(new TaggedBeam(relay.teamName, relay.ownerUuid, new OverclockRelaySyncPayload.EnergyBeam(coil.x, coil.y, coil.z, tgt.x, tgt.y, tgt.z)));
                            }
                        }
                    }

                    if (now % 24 == 0 && !beams.isEmpty()) {
                        level.sendParticles(ParticleTypes.ELECTRIC_SPARK, coil.x, coil.y + 0.08, coil.z, 3, 0.1, 0.1, 0.1, 0.03);
                    }
                }
            }

            if (boostedBlocks.isEmpty()) {
                OVERCLOCKED_BLOCKS.remove(level.dimension());
            } else {
                OVERCLOCKED_BLOCKS.put(level.dimension(), boostedBlocks);
            }

            // Team-exclusive LoS energy line sync: send ONLY friendly relay beams to each player!
            for (ServerPlayer viewer : level.players()) {
                if (beams.isEmpty()) {
                    PacketDistributor.sendToPlayer(viewer, OverclockRelaySyncPayload.empty());
                    continue;
                }
                List<OverclockRelaySyncPayload.EnergyBeam> visible = new ArrayList<>();
                String vTeam = resolveTeam(viewer);
                boolean isSpec = "SPEC".equals(MatchManager.getPlayerTeam(viewer.getUUID()));
                for (TaggedBeam tb : beams) {
                    if (!teamOnlyBeams || isSpec || isBeamVisibleToViewer(viewer, vTeam, tb)) {
                        visible.add(tb.beam);
                    }
                }
                PacketDistributor.sendToPlayer(viewer, new OverclockRelaySyncPayload(visible));
            }
        }
    }

    private static boolean isBeamVisibleToViewer(ServerPlayer viewer, String vTeam, TaggedBeam tb) {
        if (tb.ownerUuid != null && tb.ownerUuid.equals(viewer.getUUID())) return true;
        if (!tb.teamName.isEmpty() && !vTeam.isEmpty()) {
            return tb.teamName.equals(vTeam);
        }
        return tb.teamName.isEmpty();
    }

    private static boolean isAlliedGadget(OverclockRelayData.RelayEntry relay, @Nullable UUID gadgetOwner, String gadgetTeam) {
        if (relay.ownerUuid != null && relay.ownerUuid.equals(gadgetOwner)) return true;
        String resolvedGTeam = gadgetTeam;
        if ((resolvedGTeam == null || resolvedGTeam.isEmpty()) && gadgetOwner != null) {
            String side = MatchManager.getPlayerTeam(gadgetOwner);
            if ("ATK".equals(side) || "DEF".equals(side)) resolvedGTeam = side;
        }
        if (!relay.teamName.isEmpty() && resolvedGTeam != null && !resolvedGTeam.isEmpty()) {
            return relay.teamName.equals(resolvedGTeam);
        }
        return true;
    }

    private static boolean canLink(ServerLevel level, BlockPos relayPos, BlockPos gadgetPos, Vec3 coil, Vec3 tgt, double rangeSq, boolean reqLos) {
        if (coil.distanceToSqr(tgt) > rangeSq) return false;
        if (!reqLos) return true;
        // Start strictly above the relay's collider and never allow self-hit to bypass walls!
        BlockHitResult hit = level.clip(new ClipContext(coil, tgt, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, net.minecraft.world.phys.shapes.CollisionContext.empty()));
        if (hit.getType() == HitResult.Type.MISS) return true;
        BlockPos hp = hit.getBlockPos();
        if (hp.equals(gadgetPos)) return true;
        return hit.getLocation().distanceToSqr(tgt) <= 0.25;
    }

    private static boolean canLinkEntity(ServerLevel level, BlockPos relayPos, Vec3 coil, Vec3 tgt, double rangeSq, boolean reqLos) {
        if (coil.distanceToSqr(tgt) > rangeSq) return false;
        if (!reqLos) return true;
        BlockHitResult hit = level.clip(new ClipContext(coil, tgt, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, net.minecraft.world.phys.shapes.CollisionContext.empty()));
        if (hit.getType() == HitResult.Type.MISS) return true;
        // Allow hit only if it touches the exact mount surface right at the entity (< 0.5 blocks from anchor)
        return hit.getLocation().distanceToSqr(tgt) <= 0.25;
    }

    public static void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        PENDING.remove(event.getEntity().getUUID());
    }

    public static void clearAll(@Nullable ServerLevel level) {
        PENDING.clear();
        OVERCLOCKED_ENTITIES.clear();
        if (level != null) {
            OVERCLOCKED_BLOCKS.remove(level.dimension());
            OverclockRelayData data = OverclockRelayData.get(level);
            for (OverclockRelayData.RelayEntry e : data.getAll()) {
                if (level.getBlockState(e.pos).getBlock() instanceof OverclockRelayBlock) {
                    level.setBlock(e.pos, Blocks.AIR.defaultBlockState(), 3);
                }
            }
            data.clearAll();
            for (ServerPlayer sp : level.players()) {
                PacketDistributor.sendToPlayer(sp, OverclockRelaySyncPayload.empty());
            }
        } else {
            OVERCLOCKED_BLOCKS.clear();
        }
    }

    private static String resolveTeam(ServerPlayer player) {
        String side = MatchManager.getPlayerTeam(player.getUUID());
        if ("ATK".equals(side) || "DEF".equals(side)) return side;
        return player.getTeam() != null ? player.getTeam().getName() : "";
    }
}
