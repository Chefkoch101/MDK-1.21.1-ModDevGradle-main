package com.example.breachable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Server engine for the Ballistic Ceramic Armor Pack (Wave 28a — Rook-inspired DEF gadget):
 * - Deployable 3D tactical duffel bag holding 5 ceramic plates (shootable, destructible by melee/explosions).
 * - Right-Click bag -> 1.2s (24 ticks) strap-on equipping sequence.
 * - Grants Torso Ballistic Protection + reduced MedSystem bleeding WITHOUT overwriting Kit armor!
 * - Headshots bypass the torso plate completely and remain lethal.
 * - Syncs plated player list to clients so ArmorPlatePlayerLayer renders the 3D vest on the player's torso
 *   and removes it automatically when the plate shatters.
 */
public final class ArmorPackManager {
    private static final class PendingBagDeploy {
        final BlockPos pos;
        final Direction facing;
        PendingBagDeploy(BlockPos pos, Direction facing) {
            this.pos = pos.immutable();
            this.facing = facing;
        }
    }

    private static final class PendingPlateEquip {
        final BlockPos bagPos;
        int ticksDone;
        final int totalTicks;
        long lastInteractTick;
        PendingPlateEquip(BlockPos bagPos, int totalTicks, long now) {
            this.bagPos = bagPos.immutable();
            this.ticksDone = 0;
            this.totalTicks = Math.max(6, totalTicks);
            this.lastInteractTick = now;
        }
    }

    private static final class ActivePlate {
        float hp;
        final float maxHp;
        ActivePlate(float maxHp) {
            this.hp = maxHp;
            this.maxHp = maxHp;
        }
    }

    private static final Map<UUID, PendingBagDeploy> PENDING_DEPLOYS = new HashMap<>();
    private static final Map<UUID, PendingPlateEquip> PENDING_EQUIPS = new HashMap<>();
    private static final Map<UUID, ActivePlate> ACTIVE_PLATES = new HashMap<>();

    private ArmorPackManager() {}

    public static boolean hasActivePlate(UUID playerId) {
        ActivePlate p = ACTIVE_PLATES.get(playerId);
        return p != null && p.hp > 0.01F;
    }

    public static boolean canBeginPlacementClient(Level level, BlockPos placePos) {
        if (!Wave8Config.ARMOR_PACK_ENABLED.get()) return false;
        BlockPos below = placePos.below();
        return level.getBlockState(placePos).canBeReplaced()
                && level.getBlockState(below).isFaceSturdy(level, below, Direction.UP);
    }

    public static boolean beginBagDeployment(ServerLevel level, ServerPlayer player, BlockPos placePos, Direction facing) {
        if (!Wave8Config.ARMOR_PACK_ENABLED.get()) return false;
        BlockPos below = placePos.below();
        if (!level.getBlockState(placePos).canBeReplaced()) return false;
        if (!level.getBlockState(below).isFaceSturdy(level, below, Direction.UP)) return false;
        if (ArmorPackData.get(level).isPack(placePos)) return false;

        PENDING_DEPLOYS.put(player.getUUID(), new PendingBagDeploy(placePos, facing));
        level.playSound(null, placePos, SoundEvents.WOOL_PLACE, SoundSource.BLOCKS, 0.75F, 0.9F);
        return true;
    }

    public static void onBagDeployTick(ServerLevel level, ServerPlayer player, int elapsed, int total) {
        PendingBagDeploy pending = PENDING_DEPLOYS.get(player.getUUID());
        if (pending == null) return;
        if (player.position().distanceToSqr(Vec3.atCenterOf(pending.pos)) > 20.0
                || !level.getBlockState(pending.pos).canBeReplaced()) {
            cancelBagDeployment(level, player, true);
            player.stopUsingItem();
            return;
        }
        if (elapsed % 5 == 0) {
            player.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 8, 3, false, false, false));
            level.playSound(null, pending.pos, SoundEvents.ARMOR_EQUIP_LEATHER.value(), SoundSource.BLOCKS, 0.55F, 1.0F + 0.35F * (elapsed / (float) Math.max(1, total)));
        }
        int pct = Mth.clamp(Math.round((elapsed * 100.0F) / Math.max(1, total)), 0, 100);
        player.displayClientMessage(Component.translatable("bar.breachable.placing_armor_pack", pct), true);
    }

    public static void completeBagDeployment(ServerLevel level, ServerPlayer player, ItemStack stack) {
        PendingBagDeploy pending = PENDING_DEPLOYS.remove(player.getUUID());
        if (pending == null) return;
        BlockPos pos = pending.pos;
        if (!level.getBlockState(pos).canBeReplaced()) return;

        int plates = Math.max(1, Math.min(5, Wave8Config.ARMOR_PACK_PLATES_PER_BAG.get()));
        float bagHp = Wave8Config.ARMOR_PACK_BAG_HP.get().floatValue();

        ResetData.recordOriginal(level, pos);
        BlockState state = Breachable.ARMOR_PACK_BLOCK.get().defaultBlockState()
                .setValue(ArmorPackBlock.FACING, pending.facing)
                .setValue(ArmorPackBlock.PLATES, plates);
        level.setBlock(pos, state, 3);

        String team = resolveTeam(player);
        ArmorPackData.get(level).addPack(pos, player.getUUID(), team, plates, bagHp);

        if (!player.getAbilities().instabuild) {
            stack.shrink(1);
        }
        level.playSound(null, pos, SoundEvents.ARMOR_EQUIP_IRON.value(), SoundSource.BLOCKS, 1.0F, 0.85F);
        level.playSound(null, pos, SoundEvents.WOOL_PLACE, SoundSource.BLOCKS, 0.9F, 0.78F);
        level.sendParticles(ParticleTypes.CLOUD, pos.getX() + 0.5, pos.getY() + 0.3, pos.getZ() + 0.5, 8, 0.25, 0.12, 0.25, 0.02);
        player.displayClientMessage(Component.translatable("msg.breachable.armor_pack.deployed", plates), true);
    }

    public static void cancelBagDeployment(ServerLevel level, ServerPlayer player, boolean notify) {
        if (PENDING_DEPLOYS.remove(player.getUUID()) != null && notify) {
            player.displayClientMessage(Component.translatable("msg.breachable.armor_pack.deploy_cancelled"), true);
        }
    }

    /** Right-Click on a placed Armor Pack bag -> 1.2s (24 ticks) ceramic plate strap-on sequence! */
    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (event.getHand() != InteractionHand.MAIN_HAND) return;
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (!Wave8Config.ARMOR_PACK_ENABLED.get()) return;

        BlockPos pos = event.getPos();
        ArmorPackData data = ArmorPackData.get(level);
        ArmorPackData.PackEntry entry = data.getAt(pos);
        if (entry == null) return;

        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.CONSUME);

        // Shift + Right-Click by owner picks up an untouched/partially full bag
        if (player.isShiftKeyDown() && entry.ownerUuid != null && entry.ownerUuid.equals(player.getUUID())
                && Wave8Config.ARMOR_PACK_ALLOW_OWNER_PICKUP.get() && entry.platesRemaining >= 5) {
            destroyPack(level, pos, false);
            if (!player.getAbilities().instabuild) {
                ItemStack back = new ItemStack(Breachable.ARMOR_PACK_ITEM.get());
                if (!player.getInventory().add(back)) {
                    player.drop(back, false);
                }
            }
            level.playSound(null, pos, SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, 0.75F, 1.1F);
            return;
        }

        if (entry.platesRemaining <= 0) {
            player.displayClientMessage(Component.translatable("msg.breachable.armor_pack.empty"), true);
            return;
        }

        // Optional team restriction
        if (!Wave8Config.ARMOR_PACK_ALLOW_ENEMIES_PICKUP.get() && !entry.teamName.isEmpty()) {
            String pTeam = resolveTeam(player);
            if (!pTeam.isEmpty() && !pTeam.equals(entry.teamName)) {
                player.displayClientMessage(Component.translatable("msg.breachable.armor_pack.enemy_bag"), true);
                return;
            }
        }

        float maxPlateHp = Wave8Config.ARMOR_PACK_PLATE_HP.get().floatValue();
        ActivePlate cur = ACTIVE_PLATES.get(player.getUUID());
        if (cur != null && cur.hp >= maxPlateHp * 0.99F) {
            player.displayClientMessage(Component.translatable("msg.breachable.armor_pack.already_plated"), true);
            return;
        }

        long now = level.getServer().getTickCount();
        int equipTicks = Math.max(8, Wave8Config.ARMOR_PACK_EQUIP_TICKS.get());
        if (OverclockRelayManager.isPosOverclocked(level, pos)) equipTicks = Math.max(6, Math.round(equipTicks * 0.60F));
        PendingPlateEquip eq = PENDING_EQUIPS.get(player.getUUID());
        if (eq == null || !eq.bagPos.equals(pos)) {
            eq = new PendingPlateEquip(pos, equipTicks, now);
            PENDING_EQUIPS.put(player.getUUID(), eq);
            level.playSound(null, pos, SoundEvents.ARMOR_EQUIP_LEATHER.value(), SoundSource.PLAYERS, 0.75F, 1.15F);
            broadcastSync(level.getServer());
        } else {
            eq.lastInteractTick = now;
        }
    }

    /** Melee punch destroys an Armor Pack bag cleanly. */
    public static void onLeftClickBlock(PlayerInteractEvent.LeftClickBlock event) {
        if (event.getAction() != PlayerInteractEvent.LeftClickBlock.Action.START) return;
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        BlockPos pos = event.getPos();
        if (!ArmorPackData.get(level).isPack(pos)) return;
        event.setCanceled(true);
        destroyPack(level, pos, true);
    }

    public static void onBlockBreak(ServerLevel level, BlockPos pos) {
        if (ArmorPackData.get(level).isPack(pos)) {
            ArmorPackData.get(level).removePack(pos);
        }
    }

    /** Called by BreachHandler when any bullet hits the Armor Pack duffel bag. */
    public static boolean tryBulletHitAt(ServerLevel level, BlockPos pos, float rawDamage) {
        ArmorPackData data = ArmorPackData.get(level);
        ArmorPackData.PackEntry entry = data.getAt(pos);
        if (entry == null) return false;

        entry.hp -= Math.max(1.0F, rawDamage);
        data.setDirty();
        if (entry.hp <= 0.0F) {
            destroyPack(level, pos, true);
        } else {
            level.playSound(null, pos, SoundEvents.WOOL_HIT, SoundSource.BLOCKS, 0.85F, 0.85F);
            level.sendParticles(
                    new BlockParticleOption(ParticleTypes.BLOCK, Blocks.GRAY_WOOL.defaultBlockState()),
                    pos.getX() + 0.5, pos.getY() + 0.35, pos.getZ() + 0.5, 6, 0.2, 0.15, 0.2, 0.08
            );
        }
        return true;
    }

    public static void onExplosion(ServerLevel level, Vec3 center, float rawRadius) {
        ArmorPackData data = ArmorPackData.get(level);
        double rSq = (rawRadius + 1.8) * (rawRadius + 1.8);
        for (ArmorPackData.PackEntry e : data.getAll()) {
            if (Vec3.atCenterOf(e.pos).distanceToSqr(center) <= rSq) {
                destroyPack(level, e.pos, true);
            }
        }
    }

    public static void destroyPack(ServerLevel level, BlockPos pos, boolean fx) {
        ArmorPackData.get(level).removePack(pos);
        if (level.getBlockState(pos).getBlock() instanceof ArmorPackBlock) {
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
        }
        if (fx) {
            level.playSound(null, pos, SoundEvents.SHIELD_BREAK, SoundSource.BLOCKS, 0.9F, 0.95F);
            level.sendParticles(
                    new BlockParticleOption(ParticleTypes.BLOCK, Blocks.POLISHED_DEEPSLATE.defaultBlockState()),
                    pos.getX() + 0.5, pos.getY() + 0.3, pos.getZ() + 0.5, 16, 0.28, 0.2, 0.28, 0.14
            );
        }
    }

    /**
     * Torso Ceramic Protection + Reduced Bleeding (Wave 28a):
     * - Intercepts incoming combat damage on plated players.
     * - Headshots bypass the ceramic torso plate completely (headshots remain lethal!).
     * - Torso hits reduce damage by configured fraction (default 35%), draining ceramic plate HP.
     * - When plate HP hits 0, plate shatters with metallic/ceramic crunch and 3D vest disappears immediately!
     */
    public static void onLivingDamagePre(LivingDamageEvent.Pre event) {
        if (!Wave8Config.ARMOR_PACK_ENABLED.get()) return;
        if (!(event.getEntity() instanceof ServerPlayer victim)) return;
        ActivePlate plate = ACTIVE_PLATES.get(victim.getUUID());
        if (plate == null || plate.hp <= 0.01F) return;

        float rawDmg = event.getNewDamage();
        if (rawDmg <= 0.05F) return;

        DamageSource source = event.getSource();
        // Ignore environmental / non-ballistic / magic / fall / void / out-of-world damage
        if (source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)
                || source.is(DamageTypeTags.IS_FALL)
                || source.is(DamageTypeTags.IS_DROWNING)
                || source.is(DamageTypeTags.IS_FIRE)
                || "magic".equals(source.getMsgId())
                || "indirectMagic".equals(source.getMsgId())) {
            return;
        }

        // Headshots ALWAYS bypass the torso ceramic plate and remain lethal!
        if (isLikelyHeadshot(victim, source)) {
            return;
        }

        float reductionFrac = Mth.clamp(Wave8Config.ARMOR_PACK_TORSO_REDUCTION.get().floatValue(), 0.05F, 0.85F);
        float desiredAbsorb = rawDmg * reductionFrac;
        float actualAbsorb = Math.min(plate.hp, desiredAbsorb);
        if (actualAbsorb <= 0.01F) return;

        event.setNewDamage(Math.max(0.0F, rawDmg - actualAbsorb));
        plate.hp = Math.max(0.0F, plate.hp - actualAbsorb);

        ServerLevel level = victim.serverLevel();
        // Mitigate MedSystem bleeding & shock on ceramic torso impact!
        if (Wave8Config.ARMOR_PACK_REDUCE_BLEEDING.get()) {
            float bleedMit = Wave8Config.ARMOR_PACK_BLEED_MITIGATION_BLOOD.get().floatValue();
            MedSystemCompat.mitigateTorsoBleed(victim, bleedMit);
        }

        if (plate.hp <= 0.01F) {
            ACTIVE_PLATES.remove(victim.getUUID());
            level.playSound(null, victim.blockPosition(), SoundEvents.SHIELD_BREAK, SoundSource.PLAYERS, 1.0F, 1.15F);
            level.playSound(null, victim.blockPosition(), SoundEvents.GLASS_BREAK, SoundSource.PLAYERS, 0.85F, 0.72F);
            level.sendParticles(
                    new BlockParticleOption(ParticleTypes.BLOCK, Blocks.DEEPSLATE_TILES.defaultBlockState()),
                    victim.getX(), victim.getY() + 1.15, victim.getZ(), 18, 0.32, 0.35, 0.32, 0.16
            );
            victim.displayClientMessage(Component.translatable("msg.breachable.armor_pack.plate_broken"), true);
        } else {
            level.playSound(null, victim.blockPosition(), SoundEvents.SHIELD_BLOCK, SoundSource.PLAYERS, 0.65F, 1.45F);
            level.sendParticles(ParticleTypes.ELECTRIC_SPARK, victim.getX(), victim.getY() + 1.15, victim.getZ(), 5, 0.22, 0.25, 0.22, 0.08);
        }

        broadcastSync(level.getServer());
    }

    private static boolean isLikelyHeadshot(ServerPlayer victim, DamageSource source) {
        String msgId = source.getMsgId() != null ? source.getMsgId().toLowerCase() : "";
        if (msgId.contains("headshot") || msgId.contains("head")) {
            return true;
        }
        // Check projectile / hit height relative to player's eyes (top ~28% of standing/crouching hitbox)
        double headThresholdY = victim.getY() + victim.getBbHeight() * 0.76;
        Entity direct = source.getDirectEntity();
        if (direct != null && direct != source.getEntity()) {
            if (direct.getY() >= headThresholdY) {
                return true;
            }
        }
        Vec3 srcPos = source.getSourcePosition();
        if (srcPos != null && srcPos.distanceToSqr(victim.position()) < 4.5 && srcPos.y >= headThresholdY) {
            return true;
        }
        // Check recent headshot context tagged by TaCZ / DynamicHitbox / BreachSniper
        long now = victim.serverLevel().getServer().getTickCount();
        MatchStatsTracker.KillCause recent = MatchStatsTracker.resolveKillCause(victim.serverLevel(), victim.getUUID(), source, now);
        return recent.headshot();
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        if (!Wave8Config.ARMOR_PACK_ENABLED.get()) return;
        MinecraftServer server = event.getServer();
        long now = server.getTickCount();

        boolean changed = false;

        // Advance active 1.2s ceramic plate equip channels
        if (!PENDING_EQUIPS.isEmpty()) {
            Iterator<Map.Entry<UUID, PendingPlateEquip>> it = PENDING_EQUIPS.entrySet().iterator();
            while (it.hasNext()) {
                Map.Entry<UUID, PendingPlateEquip> mapEntry = it.next();
                UUID pid = mapEntry.getKey();
                PendingPlateEquip eq = mapEntry.getValue();
                ServerPlayer player = server.getPlayerList().getPlayer(pid);

                if (player == null || !player.isAlive() || player.isSpectator()) {
                    it.remove();
                    changed = true;
                    continue;
                }

                ServerLevel level = player.serverLevel();
                ArmorPackData data = ArmorPackData.get(level);
                ArmorPackData.PackEntry bag = data.getAt(eq.bagPos);

                boolean stillValid = bag != null
                        && bag.platesRemaining > 0
                        && (level.getBlockState(eq.bagPos).getBlock() instanceof ArmorPackBlock)
                        && (now - eq.lastInteractTick) <= 7
                        && player.position().distanceToSqr(Vec3.atCenterOf(eq.bagPos)) <= 12.25;

                if (!stillValid) {
                    it.remove();
                    changed = true;
                    continue;
                }

                eq.ticksDone++;
                if (eq.ticksDone % 4 == 0) {
                    player.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 8, 3, false, false, false));
                }
                if (eq.ticksDone % 8 == 0) {
                    float pitch = 1.0F + 0.45F * (eq.ticksDone / (float) eq.totalTicks);
                    level.playSound(null, player.blockPosition(), SoundEvents.ARMOR_EQUIP_IRON.value(), SoundSource.PLAYERS, 0.55F, pitch);
                }

                if (eq.ticksDone >= eq.totalTicks) {
                    it.remove();
                    bag.platesRemaining = Math.max(0, bag.platesRemaining - 1);
                    data.setDirty();

                    BlockState bs = level.getBlockState(eq.bagPos);
                    if (bs.getBlock() instanceof ArmorPackBlock) {
                        level.setBlock(eq.bagPos, bs.setValue(ArmorPackBlock.PLATES, bag.platesRemaining), 3);
                    }

                    float maxPlateHp = Wave8Config.ARMOR_PACK_PLATE_HP.get().floatValue()
                            * (OverclockRelayManager.isPosOverclocked(level, eq.bagPos) ? 1.25F : 1.0F);
                    ACTIVE_PLATES.put(pid, new ActivePlate(maxPlateHp));

                    level.playSound(null, player.blockPosition(), SoundEvents.ARMOR_EQUIP_NETHERITE.value(), SoundSource.PLAYERS, 0.95F, 1.15F);
                    level.sendParticles(ParticleTypes.HAPPY_VILLAGER, player.getX(), player.getY() + 1.1, player.getZ(), 8, 0.3, 0.35, 0.3, 0.02);
                    player.displayClientMessage(Component.translatable("msg.breachable.armor_pack.plate_equipped"), true);
                    changed = true;
                } else if (now % 2 == 0) {
                    changed = true;
                }
            }
        }

        // Remove plates from dead/spectating players cleanly
        if (!ACTIVE_PLATES.isEmpty() && now % 10 == 0) {
            Iterator<UUID> it = ACTIVE_PLATES.keySet().iterator();
            while (it.hasNext()) {
                UUID pid = it.next();
                ServerPlayer sp = server.getPlayerList().getPlayer(pid);
                if (sp == null || !sp.isAlive() || sp.isSpectator()) {
                    it.remove();
                    changed = true;
                }
            }
        }

        if (changed) {
            broadcastSync(server);
        }
    }

    public static void onPlayerEliminated(ServerLevel level, UUID playerId) {
        boolean changed = ACTIVE_PLATES.remove(playerId) != null;
        changed |= PENDING_EQUIPS.remove(playerId) != null;
        PENDING_DEPLOYS.remove(playerId);
        if (changed) {
            broadcastSync(level.getServer());
        }
    }

    public static void onPlayerLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer sp) {
            sendSyncToPlayer(sp);
        }
    }

    public static void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        UUID id = event.getEntity().getUUID();
        PENDING_DEPLOYS.remove(id);
        PENDING_EQUIPS.remove(id);
        boolean had = ACTIVE_PLATES.remove(id) != null;
        if (had && event.getEntity() instanceof ServerPlayer sp) {
            broadcastSync(sp.serverLevel().getServer());
        }
    }

    public static void clearAll(@Nullable ServerLevel level) {
        PENDING_DEPLOYS.clear();
        PENDING_EQUIPS.clear();
        ACTIVE_PLATES.clear();
        if (level != null) {
            ArmorPackData data = ArmorPackData.get(level);
            for (ArmorPackData.PackEntry e : data.getAll()) {
                if (level.getBlockState(e.pos).getBlock() instanceof ArmorPackBlock) {
                    level.setBlock(e.pos, Blocks.AIR.defaultBlockState(), 3);
                }
            }
            data.clearAll();
            broadcastSync(level.getServer());
        }
    }

    public static void clearRuntimeOnly() {
        PENDING_DEPLOYS.clear();
        PENDING_EQUIPS.clear();
        ACTIVE_PLATES.clear();
    }

    private static void broadcastSync(MinecraftServer server) {
        List<UUID> plated = new ArrayList<>(ACTIVE_PLATES.keySet());
        float defaultMax = Wave8Config.ARMOR_PACK_PLATE_HP.get().floatValue();
        for (ServerPlayer sp : server.getPlayerList().getPlayers()) {
            UUID id = sp.getUUID();
            ActivePlate ap = ACTIVE_PLATES.get(id);
            PendingPlateEquip eq = PENDING_EQUIPS.get(id);
            boolean hasPlate = ap != null && ap.hp > 0.01F;
            float hp = hasPlate ? ap.hp : 0.0F;
            float maxHp = hasPlate ? ap.maxHp : defaultMax;
            boolean equipping = eq != null;
            float prog = eq != null ? Mth.clamp(eq.ticksDone / (float) eq.totalTicks, 0.0F, 1.0F) : 0.0F;
            PacketDistributor.sendToPlayer(sp, new ArmorPackSyncPayload(hasPlate, hp, maxHp, equipping, prog, plated));
        }
    }

    private static void sendSyncToPlayer(ServerPlayer sp) {
        List<UUID> plated = new ArrayList<>(ACTIVE_PLATES.keySet());
        float defaultMax = Wave8Config.ARMOR_PACK_PLATE_HP.get().floatValue();
        ActivePlate ap = ACTIVE_PLATES.get(sp.getUUID());
        boolean hasPlate = ap != null && ap.hp > 0.01F;
        PacketDistributor.sendToPlayer(sp, new ArmorPackSyncPayload(
                hasPlate,
                hasPlate ? ap.hp : 0.0F,
                hasPlate ? ap.maxHp : defaultMax,
                false,
                0.0F,
                plated
        ));
    }

    private static String resolveTeam(ServerPlayer player) {
        String side = MatchManager.getPlayerTeam(player.getUUID());
        if ("ATK".equals(side) || "DEF".equals(side)) return side;
        return player.getTeam() != null ? player.getTeam().getName() : "";
    }
}
