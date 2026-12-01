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
 * Player-skin renderer for the holographic decoy.
 * Mirrors the owner's live multiplayer skin (slim/wide), armor, and held item (including 3D TaCZ guns).
 */
public class HoloDecoyRenderer extends HumanoidMobRenderer<HoloDecoyEntity, PlayerModel<HoloDecoyEntity>> {
    private final PlayerModel<HoloDecoyEntity> wideModel;
    private final PlayerModel<HoloDecoyEntity> slimModel;

    public HoloDecoyRenderer(EntityRendererProvider.Context context) {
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
            HoloDecoyEntity entity,
            float entityYaw,
            float partialTick,
            PoseStack poseStack,
            MultiBufferSource buffer,
            int packedLight
    ) {
        PlayerSkin skin = resolveSkin(entity);
        this.model = (skin.model() == PlayerSkin.Model.SLIM) ? slimModel : wideModel;
        super.render(entity, entityYaw, partialTick, poseStack, buffer, packedLight);
    }

    @Override
    protected boolean shouldShowName(HoloDecoyEntity entity) {
        return false;
    }

    @Override
    public ResourceLocation getTextureLocation(HoloDecoyEntity entity) {
        return resolveSkin(entity).texture();
    }

    private PlayerSkin resolveSkin(HoloDecoyEntity entity) {
        UUID uuid = entity.getSyncedOwnerUuid();
        if (uuid != null) {
            ClientPacketListener conn = Minecraft.getInstance().getConnection();
            if (conn != null) {
                PlayerInfo info = conn.getPlayerInfo(uuid);
                if (info != null) {
                    return info.getSkin();
                }
            }
            return DefaultPlayerSkin.get(uuid);
        }
        return DefaultPlayerSkin.get(Util.NIL_UUID);
    }
}
