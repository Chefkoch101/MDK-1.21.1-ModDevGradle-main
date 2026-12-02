package com.example.breachable;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.HumanoidMobRenderer;
import net.minecraft.client.renderer.entity.layers.HumanoidArmorLayer;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.resources.ResourceLocation;

import java.util.UUID;

/**
 * Renders Team Leader tactical minions as real human player models wearing their kit's armor & 3D weapon,
 * with two-handed aiming poses, crouching behind cover, and no enemy nametags.
 */
public class SquadMinionRenderer extends HumanoidMobRenderer<SquadMinionEntity, PlayerModel<SquadMinionEntity>> {
    private final PlayerModel<SquadMinionEntity> wideModel;
    private final PlayerModel<SquadMinionEntity> slimModel;

    public SquadMinionRenderer(EntityRendererProvider.Context context) {
        super(context, new PlayerModel<>(context.bakeLayer(ModelLayers.PLAYER), false), 0.5F);
        this.wideModel = this.model;
        this.slimModel = new PlayerModel<>(context.bakeLayer(ModelLayers.PLAYER_SLIM), true);
        this.addLayer(new HumanoidArmorLayer<>(
                this,
                new HumanoidModel<>(context.bakeLayer(ModelLayers.PLAYER_INNER_ARMOR)),
                new HumanoidModel<>(context.bakeLayer(ModelLayers.PLAYER_OUTER_ARMOR)),
                context.getModelManager()
        ));
    }

    @Override
    public void render(
            SquadMinionEntity entity,
            float entityYaw,
            float partialTick,
            PoseStack poseStack,
            MultiBufferSource buffer,
            int packedLight
    ) {
        PlayerSkin skin = resolveSkin(entity);
        this.model = (skin.model() == PlayerSkin.Model.SLIM) ? slimModel : wideModel;

        this.model.crouching = entity.isShiftKeyDown();
        if (entity.isAiming() && !entity.getMainHandItem().isEmpty()) {
            this.model.rightArmPose = HumanoidModel.ArmPose.BOW_AND_ARROW;
            this.model.leftArmPose = HumanoidModel.ArmPose.EMPTY;
        } else if (!entity.getMainHandItem().isEmpty()) {
            this.model.rightArmPose = HumanoidModel.ArmPose.ITEM;
            this.model.leftArmPose = HumanoidModel.ArmPose.EMPTY;
        } else {
            this.model.rightArmPose = HumanoidModel.ArmPose.EMPTY;
            this.model.leftArmPose = HumanoidModel.ArmPose.EMPTY;
        }

        super.render(entity, entityYaw, partialTick, poseStack, buffer, packedLight);
    }

    @Override
    protected boolean shouldShowName(SquadMinionEntity entity) {
        return false;
    }

    @Override
    public ResourceLocation getTextureLocation(SquadMinionEntity entity) {
        return resolveSkin(entity).texture();
    }

    private static PlayerSkin resolveSkin(SquadMinionEntity entity) {
        UUID leader = entity.getSyncedLeaderUuid();
        if (leader != null) {
            ClientPacketListener conn = Minecraft.getInstance().getConnection();
            if (conn != null) {
                PlayerInfo info = conn.getPlayerInfo(leader);
                if (info != null) {
                    return info.getSkin();
                }
            }
            return DefaultPlayerSkin.get(new UUID(leader.getMostSignificantBits(), leader.getLeastSignificantBits() + entity.getSlotIndex()));
        }
        UUID skinSeed = entity.getSyncedSkinSeed();
        if (skinSeed != null) {
            return DefaultPlayerSkin.get(skinSeed);
        }
        return DefaultPlayerSkin.get(entity.getUUID());
    }
}
