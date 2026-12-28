package com.example.breachable.mixin;

import com.example.breachable.DynamicHitboxManager;
import com.tacz.guns.entity.EntityKineticBullet;
import com.tacz.guns.util.EntityUtil;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Replaces TaCZ's single static AABB check for Players with accurate 7-limb dynamic hitboxes
 * (matching standing, crouching, Q/E leaning around the waist, and TaCZ prone / Pose.SWIMMING).
 * Works seamlessly BOTH with MedSystem installed and standalone without MedSystem.
 */
@Mixin(value = EntityUtil.class, remap = false)
public abstract class TaczEntityUtilMixin {

    @Inject(
            method = "getHitResult",
            at = @At(
                    value = "INVOKE",
                    target = "Lcom/tacz/guns/util/HitboxHelper;getFixedBoundingBox(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/entity/Entity;)Lnet/minecraft/world/phys/AABB;"
            ),
            cancellable = true,
            remap = false
    )
    private static void breachable$raycastDynamicPlayerLimbs(
            Projectile bullet,
            Entity entity,
            Vec3 startVec,
            Vec3 endVec,
            CallbackInfoReturnable<EntityKineticBullet.EntityResult> cir
    ) {
        if (!(entity instanceof Player player)) return;
        if (!DynamicHitboxManager.isTaczRaycastEnabled()) return;

        DynamicHitboxManager.LimbRayHit hit = DynamicHitboxManager.raycastPlayer(player, startVec, endVec);
        if (hit != null) {
            cir.setReturnValue(new EntityKineticBullet.EntityResult(player, hit.hitPos(), hit.headshot()));
        } else {
            // Bullet passed cleanly through empty air beside the player's actual body parts -> clean miss
            cir.setReturnValue(null);
        }
    }
}
