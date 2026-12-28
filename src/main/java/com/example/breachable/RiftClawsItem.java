package com.example.breachable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.EquipmentSlotGroup;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * Temporary melee weapon granted to the Rift Hunter inside the Pocket Dimension:
 * - Insane attack speed (+4.0 -> 8.0/s swing recovery + shortened hit invulnerability frames)
 * - High lethal claw damage (configured live via Wave8Config.POCKET_CLAWS_DAMAGE)
 * - Short feral forward lunge on Right-Click (1.5s cooldown)
 */
public class RiftClawsItem extends Item {

    public RiftClawsItem(Properties properties) {
        super(properties.attributes(createClawAttributes()));
    }

    private static ItemAttributeModifiers createClawAttributes() {
        return ItemAttributeModifiers.builder()
                .add(
                        Attributes.ATTACK_DAMAGE,
                        new AttributeModifier(Item.BASE_ATTACK_DAMAGE_ID, 8.5, AttributeModifier.Operation.ADD_VALUE),
                        EquipmentSlotGroup.MAINHAND
                )
                .add(
                        Attributes.ATTACK_SPEED,
                        new AttributeModifier(Item.BASE_ATTACK_SPEED_ID, 4.0, AttributeModifier.Operation.ADD_VALUE),
                        EquipmentSlotGroup.MAINHAND
                )
                .build();
    }

    @Override
    public boolean canAttackBlock(BlockState state, Level level, BlockPos pos, Player player) {
        return !player.isCreative();
    }

    @Override
    public boolean hurtEnemy(ItemStack stack, LivingEntity target, LivingEntity attacker) {
        int iframes = Math.max(0, Wave8Config.POCKET_CLAWS_IFRAMES_TICKS.get());
        // Vanilla blocks damage while invulnerableTime > 10; setting it to 10 + iframes enables rapid slashing!
        if (target.invulnerableTime > 10 + iframes) {
            target.invulnerableTime = 10 + iframes;
        }

        if (attacker.level() instanceof ServerLevel sl) {
            Vec3 hitPos = target.position().add(0.0, target.getBbHeight() * 0.55, 0.0);
            float pitch = 1.45F + sl.random.nextFloat() * 0.35F;
            if (PocketDimensionManager.isInPocketDimension(attacker.getUUID())) {
                PocketDimensionManager.sendParticlesToRiftPair(sl, attacker.getUUID(), ParticleTypes.SWEEP_ATTACK, hitPos.x, hitPos.y, hitPos.z, 1, 0.15, 0.15, 0.15, 0.0);
                PocketDimensionManager.sendParticlesToRiftPair(sl, attacker.getUUID(), ParticleTypes.SCULK_SOUL, hitPos.x, hitPos.y, hitPos.z, 6, 0.25, 0.30, 0.25, 0.06);
                PocketDimensionManager.sendParticlesToRiftPair(sl, attacker.getUUID(), ParticleTypes.CRIT, hitPos.x, hitPos.y, hitPos.z, 8, 0.22, 0.25, 0.22, 0.18);
                PocketDimensionManager.playSoundToRiftPair(sl, attacker.getUUID(), SoundEvents.PLAYER_ATTACK_SWEEP, SoundSource.PLAYERS, hitPos.x, hitPos.y, hitPos.z, 0.95F, pitch);
                PocketDimensionManager.playSoundToRiftPair(sl, attacker.getUUID(), SoundEvents.WARDEN_ATTACK_IMPACT, SoundSource.PLAYERS, hitPos.x, hitPos.y, hitPos.z, 0.35F, 1.35F);
            } else {
                sl.sendParticles(ParticleTypes.SWEEP_ATTACK, hitPos.x, hitPos.y, hitPos.z, 1, 0.15, 0.15, 0.15, 0.0);
                sl.sendParticles(ParticleTypes.SCULK_SOUL, hitPos.x, hitPos.y, hitPos.z, 6, 0.25, 0.30, 0.25, 0.06);
                sl.sendParticles(ParticleTypes.CRIT, hitPos.x, hitPos.y, hitPos.z, 8, 0.22, 0.25, 0.22, 0.18);
                sl.playSound(null, target.blockPosition(), SoundEvents.PLAYER_ATTACK_SWEEP, SoundSource.PLAYERS, 0.95F, pitch);
                sl.playSound(null, target.blockPosition(), SoundEvents.WARDEN_ATTACK_IMPACT, SoundSource.PLAYERS, 0.35F, 1.35F);
            }
        }
        return true;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        double lunge = Wave8Config.POCKET_CLAWS_LUNGE_STRENGTH.get();
        if (lunge <= 0.01) {
            return InteractionResultHolder.pass(stack);
        }
        if (player.getCooldowns().isOnCooldown(this)) {
            return InteractionResultHolder.fail(stack);
        }

        Vec3 look = player.getLookAngle();
        Vec3 horiz = new Vec3(look.x, 0.0, look.z);
        if (horiz.lengthSqr() > 1e-4) {
            horiz = horiz.normalize();
        }
        double vy = Math.max(0.14, Math.min(0.32, look.y * 0.35 + 0.18));
        player.setDeltaMovement(horiz.x * lunge, vy, horiz.z * lunge);
        player.hurtMarked = true;
        player.getCooldowns().addCooldown(this, 28);

        if (!level.isClientSide() && level instanceof ServerLevel sl) {
            Vec3 p = player.position().add(0.0, 0.9, 0.0);
            if (PocketDimensionManager.isInPocketDimension(player.getUUID())) {
                PocketDimensionManager.sendParticlesToRiftPair(sl, player.getUUID(), ParticleTypes.SCULK_SOUL, p.x, p.y, p.z, 10, 0.35, 0.35, 0.35, 0.05);
                PocketDimensionManager.sendParticlesToRiftPair(sl, player.getUUID(), ParticleTypes.PORTAL, p.x, p.y, p.z, 12, 0.35, 0.45, 0.35, 0.15);
                PocketDimensionManager.playSoundToRiftPair(sl, player.getUUID(), SoundEvents.PHANTOM_FLAP, SoundSource.PLAYERS, p.x, p.y, p.z, 0.95F, 0.72F);
            } else {
                sl.sendParticles(ParticleTypes.SCULK_SOUL, p.x, p.y, p.z, 10, 0.35, 0.35, 0.35, 0.05);
                sl.sendParticles(ParticleTypes.PORTAL, p.x, p.y, p.z, 12, 0.35, 0.45, 0.35, 0.15);
                sl.playSound(null, player.blockPosition(), SoundEvents.PHANTOM_FLAP, SoundSource.PLAYERS, 0.95F, 0.72F);
            }
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide());
    }
}
