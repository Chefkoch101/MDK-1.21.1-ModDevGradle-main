package com.example.breachable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/**
 * Ace's S.E.L.M.A. Aqua Breacher:
 * Sticks to soft or reinforced walls, hydraulically expands in up to 3 downward stages,
 * breaches horizontal strips, and carves authentic JAGGED Chisels & Bits edges around the opening!
 */
public class SelmaBreacherEntity extends Entity {
    private static final EntityDataAccessor<Boolean> DATA_STUCK =
            SynchedEntityData.defineId(SelmaBreacherEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Integer> DATA_FACE =
            SynchedEntityData.defineId(SelmaBreacherEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> DATA_STAGE =
            SynchedEntityData.defineId(SelmaBreacherEntity.class, EntityDataSerializers.INT);

    @Nullable
    private UUID ownerUuid;
    private String teamName = "";
    @Nullable
    private BlockPos wallPos;
    private int stageTicks = 0;
    private float health = 10.0F;

    public SelmaBreacherEntity(EntityType<?> type, Level level) {
        super(type, level);
        this.blocksBuilding = false;
        this.health = Wave8Config.SELMA_HEALTH.get().floatValue();
    }

    public void initOwner(UUID ownerUuid, String teamName) {
        this.ownerUuid = ownerUuid;
        this.teamName = teamName != null ? teamName : "";
    }

    @Nullable public UUID getOwnerUuid() { return ownerUuid; }
    public String getTeamName() { return teamName; }
    public boolean isStuck() { return this.entityData.get(DATA_STUCK); }
    public Direction getAttachedFace() { return Direction.from3DDataValue(this.entityData.get(DATA_FACE)); }
    public int getStage() { return this.entityData.get(DATA_STAGE); }

    public Vec3 getSurfaceCenter() {
        Direction f = getAttachedFace();
        if (wallPos != null) {
            return Vec3.atCenterOf(wallPos).add(f.getStepX() * 0.56, f.getStepY() * 0.56, f.getStepZ() * 0.56);
        }
        return this.position().add(0, 0.12, 0);
    }

    public float getStageProgress() {
        int total = Math.max(1, Wave8Config.SELMA_STAGE_TICKS.get());
        return Math.min(1.0F, stageTicks / (float) total);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(DATA_STUCK, false);
        builder.define(DATA_FACE, Direction.NORTH.get3DDataValue());
        builder.define(DATA_STAGE, 0);
    }

    @Override
    public boolean isPickable() {
        return true;
    }

    @Override
    public void tick() {
        super.tick();

        if (!isStuck()) {
            Vec3 pos = this.position();
            Vec3 vel = this.getDeltaMovement();
            Vec3 next = pos.add(vel);

            BlockHitResult hit = this.level().clip(new ClipContext(
                    pos, next, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, this
            ));
            if (hit.getType() == HitResult.Type.BLOCK) {
                Direction face = hit.getDirection();
                BlockPos hitPos = hit.getBlockPos();
                if (!this.level().isClientSide()) {
                    ServerLevel sl = (ServerLevel) this.level();
                    BlockState st = sl.getBlockState(hitPos);
                    if (face.getAxis().isVertical() || st.isAir() || st.getDestroySpeed(sl, hitPos) < 0.0F || MiraData.get(sl).isMiraBlock(hitPos)) {
                        destroySelma(sl, false);
                        return;
                    }
                    if (Wave8Config.SELMA_BANDIT_DESTROYS.get() && BanditManager.isBlockElectrified(sl, hitPos)) {
                        sl.sendParticles(ParticleTypes.ELECTRIC_SPARK, hit.getLocation().x, hit.getLocation().y, hit.getLocation().z, 22, 0.3, 0.3, 0.3, 0.25);
                        sl.playSound(null, hitPos, SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 1.0f, 1.35f);
                        destroySelma(sl, false);
                        return;
                    }

                    this.wallPos = hitPos.immutable();
                    this.entityData.set(DATA_FACE, face.get3DDataValue());
                    this.entityData.set(DATA_STUCK, true);
                    Vec3 c = getSurfaceCenter();
                    this.setPos(c.x, c.y - 0.14, c.z);
                    this.setDeltaMovement(Vec3.ZERO);
                    sl.playSound(null, hitPos, SoundEvents.PISTON_EXTEND, SoundSource.BLOCKS, 1.0f, 1.35f);
                    sl.sendParticles(ParticleTypes.SPLASH, c.x, c.y, c.z, 12, 0.15, 0.15, 0.15, 0.08);
                    GadgetLaserSyncPayload.broadcastLevel(sl);
                }
                return;
            }

            this.setPos(next.x, next.y, next.z);
            this.setDeltaMovement(vel.scale(0.99).add(0.0, -0.045, 0.0));
            if (this.tickCount > 240 && !this.level().isClientSide()) {
                this.discard();
            }
            return;
        }

        this.setDeltaMovement(Vec3.ZERO);
        if (this.level().isClientSide() || !(this.level() instanceof ServerLevel sl)) return;

        if (wallPos == null || sl.getBlockState(wallPos).isAir() || MiraData.get(sl).isMiraBlock(wallPos)) {
            destroySelma(sl, false);
            return;
        }

        if (Wave8Config.SELMA_MUTE_JAMMER_PAUSES.get()
                && (MuteManager.isBlockJammed(sl, wallPos) || MuteManager.isBlockJammed(sl, wallPos.relative(getAttachedFace())))) {
            if (this.tickCount % 12 == 0) {
                Vec3 c = getSurfaceCenter();
                sl.sendParticles(ParticleTypes.SMOKE, c.x, c.y, c.z, 2, 0.1, 0.1, 0.1, 0.01);
            }
            return;
        }

        if (Wave8Config.SELMA_BANDIT_DESTROYS.get() && BanditManager.isBlockElectrified(sl, wallPos)) {
            destroySelma(sl, false);
            return;
        }

        int totalStageTicks = Math.max(10, Wave8Config.SELMA_STAGE_TICKS.get());
        int maxStages = Math.max(1, Wave8Config.SELMA_MAX_STAGES.get());

        stageTicks++;
        Vec3 c = getSurfaceCenter();
        if (stageTicks % 6 == 0) {
            sl.sendParticles(ParticleTypes.SPLASH, c.x, c.y, c.z, 6, 0.25, 0.12, 0.25, 0.06);
            sl.sendParticles(ParticleTypes.CLOUD, c.x, c.y, c.z, 2, 0.15, 0.08, 0.15, 0.01);
            GadgetLaserSyncPayload.broadcastLevel(sl);
        }
        if (stageTicks == Math.round(totalStageTicks * 0.20F)
                || stageTicks == Math.round(totalStageTicks * 0.55F)
                || stageTicks == Math.round(totalStageTicks * 0.82F)) {
            sl.playSound(null, wallPos, SoundEvents.BUCKET_EMPTY, SoundSource.BLOCKS, 1.0f, 1.2f + getStage() * 0.1f);
        }

        if (stageTicks >= totalStageTicks) {
            int curStage = getStage();
            BlockPos nextPos = wallPos.below();
            BlockState nextState = sl.getBlockState(nextPos);
            boolean willStopAfterThis = (curStage + 1 >= maxStages)
                    || nextState.isAir()
                    || nextState.getDestroySpeed(sl, nextPos) < 0.0F
                    || MiraData.get(sl).isMiraBlock(nextPos);

            detonateStage(sl, curStage == 0, willStopAfterThis);

            int nextStage = curStage + 1;
            this.entityData.set(DATA_STAGE, nextStage);
            this.stageTicks = 0;

            if (willStopAfterThis) {
                this.discard();
                GadgetLaserSyncPayload.broadcastLevel(sl);
            } else {
                this.wallPos = nextPos.immutable();
                Vec3 nc = getSurfaceCenter();
                this.setPos(nc.x, nc.y - 0.14, nc.z);
                sl.playSound(null, nextPos, SoundEvents.PISTON_EXTEND, SoundSource.BLOCKS, 1.1f, 0.9f);
                GadgetLaserSyncPayload.broadcastLevel(sl);
            }
        }
    }

    private void detonateStage(ServerLevel level, boolean isTopStage, boolean isBottomStage) {
        if (wallPos == null) return;
        Direction frontFace = getAttachedFace();
        Direction inward = frontFace.getOpposite();
        Direction sideAxis = frontFace.getClockWise();
        BlockPos center = wallPos;

        int width = Math.max(1, Wave8Config.SELMA_BREACH_WIDTH_BLOCKS.get());
        int depth = Math.max(1, Wave8Config.SELMA_BREACH_DEPTH_BLOCKS.get());
        int minOff = -(width / 2);
        int maxOff = minOff + width - 1;

        boolean canReinf = Wave8Config.SELMA_CAN_BREACH_REINFORCED.get();
        boolean canSoft = Wave8Config.SELMA_CAN_BREACH_SOFT.get();
        boolean canBarricade = Wave8Config.SELMA_CAN_BREACH_BARRICADES.get();

        BarricadeData bData = BarricadeData.get(level);
        ReinforcementData rData = ReinforcementData.get(level);
        BlockHealthData hData = BlockHealthData.get(level);
        Player ownerPlayer = (ownerUuid != null) ? level.getPlayerByUUID(ownerUuid) : null;

        for (int d = 0; d < depth; d++) {
            for (int offset = minOff; offset <= maxOff; offset++) {
                BlockPos target = center.relative(sideAxis, offset).relative(inward, d);
                BarricadeData.BarricadeGroup bg = bData.getAt(target);
                if (bg != null) {
                    if (canBarricade) {
                        BarricadeManager.shatterBarricade(level, bData, bg.id(), false);
                    }
                    continue;
                }
                BlockState st = level.getBlockState(target);
                if (st.isAir() || st.getDestroySpeed(level, target) < 0.0F || MiraData.get(level).isMiraBlock(target)) {
                    continue;
                }
                boolean isReinf = ReinforcementManager.isValidReinforcedBlock(level, target);
                if (isReinf && !canReinf) continue;
                if (!isReinf && !canSoft) continue;

                ResetData.recordOriginal(level, target);
                hData.remove(target);
                if (isReinf) {
                    rData.removeBlock(target);
                }
                level.setBlock(target, Blocks.AIR.defaultBlockState(), 3);
            }
        }

        // Carve authentic JAGGED Chisels & Bits edges around left, right, top & bottom rims!
        double borderBits = Wave8Config.SELMA_BORDER_CARVE_BITS.get();
        if (borderBits > 0.0 && BreachConfig.ENABLE_CHISEL_HOLES.get() && ModList.get().isLoaded("chiselsandbits")) {
            for (int d = 0; d < depth; d++) {
                // Left rim block
                BlockPos leftRim = center.relative(sideAxis, minOff - 1).relative(inward, d);
                carveJaggedRimBlock(level, leftRim, sideAxis, borderBits, canReinf, ownerPlayer);

                // Right rim block
                BlockPos rightRim = center.relative(sideAxis, maxOff + 1).relative(inward, d);
                carveJaggedRimBlock(level, rightRim, sideAxis.getOpposite(), borderBits, canReinf, ownerPlayer);

                // Top ceiling rim on first stage
                if (isTopStage) {
                    for (int offset = minOff; offset <= maxOff; offset++) {
                        BlockPos topRim = center.above().relative(sideAxis, offset).relative(inward, d);
                        carveJaggedRimBlock(level, topRim, Direction.DOWN, borderBits, canReinf, ownerPlayer);
                    }
                }

                // Bottom floor/wall rim on final stage
                if (isBottomStage) {
                    for (int offset = minOff; offset <= maxOff; offset++) {
                        BlockPos botRim = center.below().relative(sideAxis, offset).relative(inward, d);
                        carveJaggedRimBlock(level, botRim, Direction.UP, borderBits, canReinf, ownerPlayer);
                    }
                }
            }
        }

        Vec3 c = Vec3.atCenterOf(center);
        level.playSound(null, center, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.BLOCKS, 1.6f, 1.15f);
        level.sendParticles(ParticleTypes.EXPLOSION, c.x, c.y, c.z, 2, 0.5, 0.2, 0.5, 0.02);
        level.sendParticles(ParticleTypes.SPLASH, c.x, c.y, c.z, 26, 0.75, 0.3, 0.75, 0.15);
        level.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE, c.x, c.y, c.z, 8, 0.45, 0.2, 0.45, 0.03);

        float maxDmg = Wave8Config.SELMA_BLAST_MAX_DAMAGE.get().floatValue();
        double dmgRad = Wave8Config.SELMA_BLAST_DAMAGE_RADIUS.get();
        if (maxDmg > 0.0f && dmgRad > 0.1) {
            AABB blastBox = new AABB(center).inflate(dmgRad);
            for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, blastBox, LivingEntity::isAlive)) {
                double dist = e.position().distanceTo(c);
                if (dist > dmgRad) continue;
                float falloff = (float) Math.max(0.2, 1.0 - (dist / dmgRad));
                e.hurt(level.damageSources().explosion(ownerPlayer, ownerPlayer), maxDmg * falloff);
            }
        }
    }

    private static void carveJaggedRimBlock(
            ServerLevel level,
            BlockPos pos,
            Direction towardHole,
            double borderBits,
            boolean canReinf,
            @Nullable Player owner
    ) {
        BlockState st = level.getBlockState(pos);
        if (st.isAir() || st.getDestroySpeed(level, pos) < 0.0F || MiraData.get(level).isMiraBlock(pos)) return;
        if (ReinforcementManager.isValidReinforcedBlock(level, pos) && !canReinf) return;

        ResetData.recordOriginal(level, pos);
        ChiselCompat.carveThermiteRim(level, pos, towardHole, borderBits, 999.0F, true, owner);
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (this.isInvulnerableTo(source) || this.level().isClientSide()) return false;
        this.health -= amount;
        ServerLevel sl = (ServerLevel) this.level();
        sl.sendParticles(ParticleTypes.ELECTRIC_SPARK, getX(), getY() + 0.12, getZ(), 8, 0.15, 0.15, 0.15, 0.18);
        if (this.health <= 0.0F) {
            destroySelma(sl, false);
        }
        return true;
    }

    public void destroySelma(ServerLevel level, boolean silent) {
        if (!silent) {
            level.playSound(null, blockPosition(), SoundEvents.GLASS_BREAK, SoundSource.BLOCKS, 0.9f, 1.4f);
            level.sendParticles(ParticleTypes.SMOKE, getX(), getY() + 0.12, getZ(), 8, 0.12, 0.12, 0.12, 0.02);
        }
        this.discard();
        GadgetLaserSyncPayload.broadcastLevel(level);
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        if (tag.hasUUID("Owner")) this.ownerUuid = tag.getUUID("Owner");
        this.teamName = tag.getString("Team");
        this.health = tag.contains("Health") ? tag.getFloat("Health") : Wave8Config.SELMA_HEALTH.get().floatValue();
        this.stageTicks = tag.getInt("StageTicks");
        this.entityData.set(DATA_STUCK, tag.getBoolean("Stuck"));
        this.entityData.set(DATA_FACE, tag.getInt("Face"));
        this.entityData.set(DATA_STAGE, tag.getInt("Stage"));
        if (tag.contains("WallX")) {
            this.wallPos = new BlockPos(tag.getInt("WallX"), tag.getInt("WallY"), tag.getInt("WallZ"));
        }
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        if (this.ownerUuid != null) tag.putUUID("Owner", this.ownerUuid);
        tag.putString("Team", this.teamName);
        tag.putFloat("Health", this.health);
        tag.putInt("StageTicks", this.stageTicks);
        tag.putBoolean("Stuck", isStuck());
        tag.putInt("Face", this.entityData.get(DATA_FACE));
        tag.putInt("Stage", getStage());
        if (this.wallPos != null) {
            tag.putInt("WallX", this.wallPos.getX());
            tag.putInt("WallY", this.wallPos.getY());
            tag.putInt("WallZ", this.wallPos.getZ());
        }
    }
}
