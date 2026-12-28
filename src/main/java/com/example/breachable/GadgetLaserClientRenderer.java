package com.example.breachable;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.Model;
import net.minecraft.client.model.geom.ModelLayerLocation;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.model.geom.builders.PartDefinition;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.minecraft.client.player.AbstractClientPlayer;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import java.util.HashSet;
import java.util.Set;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.event.RenderLivingEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import java.util.UUID;
import org.joml.Matrix4f;

@EventBusSubscriber(modid = Breachable.MOD_ID, bus = EventBusSubscriber.Bus.GAME, value = Dist.CLIENT)
public final class GadgetLaserClientRenderer {
    public static final ResourceLocation SURYA_PROJECTOR_TEX =
            ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "textures/entity/surya_projector_3d.png");
    public static final ResourceLocation DENARI_TEX =
            ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "textures/entity/denari_connector_3d.png");
    public static final ResourceLocation SIPHON_TEX =
            ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "textures/entity/siphon_disruptor_3d.png");
    public static final ResourceLocation SELMA_TEX =
            ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "textures/entity/selma_breacher_3d.png");
    public static final ResourceLocation KINETIC_DISC_TEX =
            ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "textures/entity/kinetic_disc_3d.png");
    public static final ResourceLocation ELECTRO_CLAW_TEX =
            ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "textures/entity/electro_claw_3d.png");

    public static final ModelLayerLocation SURYA_LAYER =
            new ModelLayerLocation(ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "surya_projector_3d"), "main");
    public static final ModelLayerLocation DENARI_LAYER =
            new ModelLayerLocation(ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "denari_connector_3d"), "main");
    public static final ModelLayerLocation SIPHON_LAYER =
            new ModelLayerLocation(ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "siphon_disruptor_3d"), "main");
    public static final ModelLayerLocation SELMA_LAYER =
            new ModelLayerLocation(ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "selma_breacher_3d"), "main");
    public static final ModelLayerLocation KINETIC_DISC_LAYER =
            new ModelLayerLocation(ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "kinetic_disc_3d"), "main");
    public static final ModelLayerLocation ELECTRO_CLAW_LAYER =
            new ModelLayerLocation(ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "electro_claw_3d"), "main");

    private GadgetLaserClientRenderer() {}

    @EventBusSubscriber(modid = Breachable.MOD_ID, bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
    public static final class ModEvents {
        private ModEvents() {}

        @SubscribeEvent
        public static void onRegisterLayers(EntityRenderersEvent.RegisterLayerDefinitions event) {
            event.registerLayerDefinition(SURYA_LAYER, SuryaProjectorModel::createBodyLayer);
            event.registerLayerDefinition(DENARI_LAYER, DenariPodModel::createBodyLayer);
            event.registerLayerDefinition(SIPHON_LAYER, SiphonTowerModel::createBodyLayer);
            event.registerLayerDefinition(SELMA_LAYER, SelmaCanisterModel::createBodyLayer);
            event.registerLayerDefinition(KINETIC_DISC_LAYER, KineticDiscModel::createBodyLayer);
            event.registerLayerDefinition(ELECTRO_CLAW_LAYER, ElectroClawModel::createBodyLayer);
        }

        @SubscribeEvent
        public static void onRegisterRenderers(EntityRenderersEvent.RegisterRenderers event) {
            event.registerEntityRenderer(Breachable.DENARI_CONNECTOR_ENTITY.get(), DenariConnectorRenderer::new);
            event.registerEntityRenderer(Breachable.SIPHON_DISRUPTOR_ENTITY.get(), SiphonDisruptorRenderer::new);
            event.registerEntityRenderer(Breachable.SELMA_BREACHER_ENTITY.get(), SelmaBreacherRenderer::new);
            event.registerEntityRenderer(Breachable.KINETIC_DISC_ENTITY.get(), KineticDiscRenderer::new);
            event.registerEntityRenderer(Breachable.ELECTRO_CLAW_ENTITY.get(), ElectroClawRenderer::new);
        }
    }

    private static final Set<UUID> CLIENT_POCKET_HIDDEN = new HashSet<>();

    @SubscribeEvent
    public static void onClientLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        GadgetLaserClientState.clear();
        CLIENT_POCKET_HIDDEN.clear();
    }

    /**
     * Suppresses client-side sprint dust particles, fire overlays, and floor shadows
     * for players currently hidden by the Pocket Dimension, and restores them cleanly on exit.
     */
    @SubscribeEvent
    public static void onClientTickPre(ClientTickEvent.Pre event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) {
            CLIENT_POCKET_HIDDEN.clear();
            return;
        }
        for (AbstractClientPlayer other : mc.level.players()) {
            if (other == mc.player) continue;
            UUID id = other.getUUID();
            if (GadgetLaserClientState.shouldHidePlayerFromLocal(mc.player, other)) {
                other.setSprinting(false);
                other.setInvisible(true);
                other.clearFire();
                CLIENT_POCKET_HIDDEN.add(id);
            } else if (CLIENT_POCKET_HIDDEN.remove(id)) {
                other.setInvisible(false);
            }
        }
    }

    /** Hides all non-player living entities (Squad Bots, Holo Decoys, Twin Shells, Mobs) inside the Pocket Dimension. */
    @SubscribeEvent
    public static void onRenderLivingPre(RenderLivingEvent.Pre<?, ?> event) {
        Minecraft mc = Minecraft.getInstance();
        if (GadgetLaserClientState.shouldHideLivingFromLocal(mc.player, event.getEntity())) {
            event.setCanceled(true);
        }
    }

    /** Deep abyssal violet-black fog color while inside the in-map Pocket Dimension (100% Iris-safe). */
    @SubscribeEvent
    public static void onComputeFogColor(ViewportEvent.ComputeFogColor event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.player.isSpectator()) return;
        if (!GadgetLaserClientState.isInPocketDimension(mc.player.getUUID())) return;
        event.setRed(0.05F);
        event.setGreen(0.015F);
        event.setBlue(0.075F);
    }

    /** Close oppressive fog for the Captive; atmospheric dark hunter vision for the Rift Operator. */
    @SubscribeEvent
    public static void onRenderFog(ViewportEvent.RenderFog event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.player.isSpectator()) return;
        UUID localId = mc.player.getUUID();
        if (!GadgetLaserClientState.isInPocketDimension(localId)) return;

        boolean isCaptive = GadgetLaserClientState.isPocketCaptive(localId);
        event.setNearPlaneDistance(isCaptive ? 1.2F : 4.5F);
        event.setFarPlaneDistance(isCaptive ? 11.5F : 28.0F);
        event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) return;

        var gates = GadgetLaserClientState.getSuryaGates();
        var beams = GadgetLaserClientState.getDenariBeams();
        var tethers = GadgetLaserClientState.getSiphonTethers();
        var selmas = GadgetLaserClientState.getSelmaBreachers();
        if (gates.isEmpty() && beams.isEmpty() && tethers.isEmpty() && selmas.isEmpty()) return;

        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;

        Vec3 camPos = event.getCamera().getPosition();
        PoseStack ps = event.getPoseStack();
        MultiBufferSource.BufferSource buffer = mc.renderBuffers().bufferSource();
        float pulse = 0.5F + 0.5F * Mth.sin(System.currentTimeMillis() * 0.008F);

        ps.pushPose();
        ps.translate(-camPos.x, -camPos.y, -camPos.z);
        Matrix4f mat = ps.last().pose();

        if (!gates.isEmpty()) {
            SuryaProjectorModel suryaModel = getOrBakeSuryaModel();
            VertexConsumer boxVc = buffer.getBuffer(RenderType.entityCutoutNoCull(SURYA_PROJECTOR_TEX));
            int light = LightTexture.FULL_BRIGHT;
            for (GadgetLaserSyncPayload.SuryaEntry g : gates) {
                double cx = (g.minX() + g.maxX() + 1.0) * 0.5;
                double cz = (g.minZ() + g.maxZ() + 1.0) * 0.5;
                double yMount = g.maxY() + 0.96;
                suryaModel.setupState(g.state());
                ps.pushPose();
                ps.translate(cx, yMount, cz);
                if (!g.alongX()) {
                    ps.mulPose(Axis.YP.rotationDegrees(90.0F));
                }
                ps.scale(-1.0F, -1.0F, 1.0F);
                suryaModel.renderToBuffer(ps, boxVc, light, OverlayTexture.NO_OVERLAY, 0xFFFFFFFF);
                ps.popPose();
            }
            buffer.endBatch(RenderType.entityCutoutNoCull(SURYA_PROJECTOR_TEX));
        }

        VertexConsumer lines = buffer.getBuffer(RenderType.lines());

        // 1. Aruni Surya Laser Gates
        for (GadgetLaserSyncPayload.SuryaEntry g : gates) {
            if (g.state() == 2) {
                double cx = (g.minX() + g.maxX() + 1.0) * 0.5;
                double cz = (g.minZ() + g.maxZ() + 1.0) * 0.5;
                double y = g.maxY() + 0.78;
                double dx = g.alongX() ? 0.26 : 0.0;
                double dz = g.alongX() ? 0.0 : 0.26;
                emitLine(lines, mat, cx - dx, y, cz - dz, cx + dx, y, cz + dz, 0.95F, 0.55F, 0.10F, 0.45F + pulse * 0.35F);
                continue;
            }

            boolean friendlyPass = (g.state() == 1);
            float r = friendlyPass ? 0.25F : 1.00F;
            float gr = friendlyPass ? 0.85F : (0.18F + pulse * 0.14F);
            float b = friendlyPass ? 1.00F : 0.12F;
            float a = friendlyPass ? 0.28F : (0.82F + pulse * 0.16F);

            double x0 = g.alongX() ? g.minX() + 0.04 : g.minX() + 0.50;
            double x1 = g.alongX() ? g.maxX() + 0.96 : g.minX() + 0.50;
            double z0 = g.alongX() ? g.minZ() + 0.50 : g.minZ() + 0.04;
            double z1 = g.alongX() ? g.minZ() + 0.50 : g.maxZ() + 0.96;
            double y0 = g.minY() + 0.06;
            double y1 = g.maxY() + 0.82;

            int hRows = Math.max(3, (int) Math.round((y1 - y0) / 0.42));
            for (int i = 0; i <= hRows; i++) {
                double yy = Mth.lerp(i / (double) hRows, y0, y1);
                emitLine(lines, mat, x0, yy, z0, x1, yy, z1, r, gr, b, a);
            }

            int vCols = Math.max(2, (int) Math.round(Math.max(x1 - x0, z1 - z0) / 0.45));
            for (int i = 0; i <= vCols; i++) {
                double frac = i / (double) vCols;
                double xx = Mth.lerp(frac, x0, x1);
                double zz = Mth.lerp(frac, z0, z1);
                emitLine(lines, mat, xx, y0, zz, xx, y1, zz, r, gr, b, a * 0.88F);
            }

            if (!friendlyPass) {
                emitLine(lines, mat, x0, y0, z0, x1, y1, z1, 1.00F, 0.46F, 0.14F, 0.72F);
                emitLine(lines, mat, x1, y0, z1, x0, y1, z0, 1.00F, 0.46F, 0.14F, 0.72F);
            }
        }

        // 2. Denari T.R.I.P. Laser Webs
        for (GadgetLaserSyncPayload.BeamEntry beam : beams) {
            if (beam.active()) {
                emitLine(lines, mat, beam.x1(), beam.y1(), beam.z1(), beam.x2(), beam.y2(), beam.z2(),
                        1.00F, 0.78F + pulse * 0.18F, 0.18F, 0.96F);
                emitLine(lines, mat, beam.x1(), beam.y1() + 0.025, beam.z1(), beam.x2(), beam.y2() + 0.025, beam.z2(),
                        1.00F, 0.42F, 0.08F, 0.65F);
            } else {
                emitLine(lines, mat, beam.x1(), beam.y1(), beam.z1(), beam.x2(), beam.y2(), beam.z2(),
                        0.80F, 0.35F, 0.15F, 0.25F);
            }
        }

        // 3. Active Siphon LoS Tethers
        double wavePhase = System.currentTimeMillis() * 0.014;
        for (GadgetLaserSyncPayload.TetherEntry t : tethers) {
            emitLine(lines, mat, t.x1(), t.y1(), t.z1(), t.x2(), t.y2(), t.z2(),
                    0.96F, 0.45F, 1.00F, 0.95F);
            int segs = 12;
            double px = t.x1(), py = t.y1(), pz = t.z1();
            for (int i = 1; i <= segs; i++) {
                double f = i / (double) segs;
                double env = Math.sin(f * Math.PI) * 0.11;
                double ox = Math.cos(f * 10.0 + wavePhase) * env;
                double oy = Math.sin(f * 10.0 + wavePhase) * env;
                double nx = Mth.lerp(f, t.x1(), t.x2()) + ox;
                double ny = Mth.lerp(f, t.y1(), t.y2()) + oy;
                double nz = Mth.lerp(f, t.z1(), t.z2()) - ox * 0.5;
                emitLine(lines, mat, px, py, pz, nx, ny, nz, 0.76F, 0.16F, 1.00F, 0.82F);
                px = nx; py = ny; pz = nz;
            }
        }

        // 4. Ace S.E.L.M.A. Hydraulic Expansion Frame
        for (GadgetLaserSyncPayload.SelmaEntry s : selmas) {
            float rad = 0.20F + 0.48F * s.progress();
            drawWireCube(lines, mat, s.x(), s.y(), s.z(), rad, 0.18F, 0.85F, 1.00F, 0.92F);
        }

        ps.popPose();
        buffer.endBatch(RenderType.lines());
    }

    private static void drawWireCube(
            VertexConsumer vc, Matrix4f mat,
            double cx, double cy, double cz, float r,
            float cr, float cg, float cb, float ca
    ) {
        double x0 = cx - r, x1 = cx + r;
        double y0 = cy - r, y1 = cy + r;
        double z0 = cz - r, z1 = cz + r;
        emitLine(vc, mat, x0, y0, z0, x1, y0, z0, cr, cg, cb, ca);
        emitLine(vc, mat, x1, y0, z0, x1, y0, z1, cr, cg, cb, ca);
        emitLine(vc, mat, x1, y0, z1, x0, y0, z1, cr, cg, cb, ca);
        emitLine(vc, mat, x0, y0, z1, x0, y0, z0, cr, cg, cb, ca);
        emitLine(vc, mat, x0, y1, z0, x1, y1, z0, cr, cg, cb, ca);
        emitLine(vc, mat, x1, y1, z0, x1, y1, z1, cr, cg, cb, ca);
        emitLine(vc, mat, x1, y1, z1, x0, y1, z1, cr, cg, cb, ca);
        emitLine(vc, mat, x0, y1, z1, x0, y1, z0, cr, cg, cb, ca);
        emitLine(vc, mat, x0, y0, z0, x0, y1, z0, cr, cg, cb, ca);
        emitLine(vc, mat, x1, y0, z0, x1, y1, z0, cr, cg, cb, ca);
        emitLine(vc, mat, x1, y0, z1, x1, y1, z1, cr, cg, cb, ca);
        emitLine(vc, mat, x0, y0, z1, x0, y1, z1, cr, cg, cb, ca);
    }

    private static void emitLine(
            VertexConsumer vc, Matrix4f mat,
            double x1, double y1, double z1,
            double x2, double y2, double z2,
            float r, float g, float b, float a
    ) {
        float dx = (float) (x2 - x1), dy = (float) (y2 - y1), dz = (float) (z2 - z1);
        float len = Mth.sqrt(dx * dx + dy * dy + dz * dz);
        if (len < 1e-4F) return;
        float nx = dx / len, ny = dy / len, nz = dz / len;
        vc.addVertex(mat, (float) x1, (float) y1, (float) z1).setColor(r, g, b, a).setNormal(nx, ny, nz);
        vc.addVertex(mat, (float) x2, (float) y2, (float) z2).setColor(r, g, b, a).setNormal(nx, ny, nz);
    }

    private static void drawSimpleBox(
            VertexConsumer vc, Matrix4f mat,
            double x0, double y0, double z0,
            double x1, double y1, double z1,
            int light
    ) {
        quad(vc, mat, x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1, 0, 0, 1, light);
        quad(vc, mat, x1, y0, z0, x0, y0, z0, x0, y1, z0, x1, y1, z0, 0, 0, -1, light);
        quad(vc, mat, x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0, -1, 0, 0, light);
        quad(vc, mat, x1, y0, z1, x1, y0, z0, x1, y1, z0, x1, y1, z1, 1, 0, 0, light);
        quad(vc, mat, x0, y1, z1, x1, y1, z1, x1, y1, z0, x0, y1, z0, 0, 1, 0, light);
        quad(vc, mat, x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1, 0, -1, 0, light);
    }

    private static void quad(
            VertexConsumer vc, Matrix4f mat,
            double ax, double ay, double az,
            double bx, double by, double bz,
            double cx, double cy, double cz,
            double dx, double dy, double dz,
            float nx, float ny, float nz, int light
    ) {
        vc.addVertex(mat, (float) ax, (float) ay, (float) az).setColor(255, 255, 255, 255).setUv(0, 1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(nx, ny, nz);
        vc.addVertex(mat, (float) bx, (float) by, (float) bz).setColor(255, 255, 255, 255).setUv(1, 1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(nx, ny, nz);
        vc.addVertex(mat, (float) cx, (float) cy, (float) cz).setColor(255, 255, 255, 255).setUv(1, 0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(nx, ny, nz);
        vc.addVertex(mat, (float) dx, (float) dy, (float) dz).setColor(255, 255, 255, 255).setUv(0, 0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(nx, ny, nz);
    }

    private static SuryaProjectorModel cachedSuryaModel;

    private static SuryaProjectorModel getOrBakeSuryaModel() {
        if (cachedSuryaModel == null) {
            cachedSuryaModel = new SuryaProjectorModel(Minecraft.getInstance().getEntityModels().bakeLayer(SURYA_LAYER));
        }
        return cachedSuryaModel;
    }

    public static final class SuryaProjectorModel extends Model {
        private final ModelPart root;
        private final ModelPart lensActive;
        private final ModelPart lensFriendly;
        private final ModelPart lensDisabled;

        public SuryaProjectorModel(ModelPart root) {
            super(RenderType::entityCutoutNoCull);
            this.root = root;
            this.lensActive = root.getChild("lens_active");
            this.lensFriendly = root.getChild("lens_friendly");
            this.lensDisabled = root.getChild("lens_disabled");
        }

        public static LayerDefinition createBodyLayer() {
            MeshDefinition mesh = new MeshDefinition();
            PartDefinition part = mesh.getRoot();
            // Gunmetal ceiling mount + sleek emitter bar (UV zone 0..31, 0..31)
            part.addOrReplaceChild("housing",
                    CubeListBuilder.create()
                            .texOffs(2, 2).addBox(-4.2F, 0.0F, -2.2F, 8.4F, 1.4F, 4.4F, CubeDeformation.NONE)
                            .texOffs(2, 2).addBox(-3.4F, 1.4F, -1.7F, 6.8F, 1.6F, 3.4F, CubeDeformation.NONE)
                            .texOffs(2, 2).addBox(-4.8F, 0.2F, -1.2F, 1.0F, 2.2F, 2.4F, CubeDeformation.NONE)
                            .texOffs(2, 2).addBox(3.8F, 0.2F, -1.2F, 1.0F, 2.2F, 2.4F, CubeDeformation.NONE),
                    PartPose.ZERO);
            // Active red emitter bar (UV zone 32..63, 0..31)
            part.addOrReplaceChild("lens_active",
                    CubeListBuilder.create()
                            .texOffs(34, 4).addBox(-2.8F, 2.9F, -1.0F, 5.6F, 0.9F, 2.0F, CubeDeformation.NONE),
                    PartPose.ZERO);
            // Friendly cyan emitter bar (UV zone 0..31, 32..63)
            part.addOrReplaceChild("lens_friendly",
                    CubeListBuilder.create()
                            .texOffs(4, 36).addBox(-2.8F, 2.9F, -1.0F, 5.6F, 0.9F, 2.0F, CubeDeformation.NONE),
                    PartPose.ZERO);
            // Disabled amber emitter bar (UV zone 32..63, 32..63)
            part.addOrReplaceChild("lens_disabled",
                    CubeListBuilder.create()
                            .texOffs(36, 36).addBox(-2.8F, 2.9F, -1.0F, 5.6F, 0.9F, 2.0F, CubeDeformation.NONE),
                    PartPose.ZERO);
            return LayerDefinition.create(mesh, 64, 64);
        }

        public void setupState(byte state) {
            this.lensActive.visible = (state == 0);
            this.lensFriendly.visible = (state == 1);
            this.lensDisabled.visible = (state == 2);
        }

        @Override
        public void renderToBuffer(PoseStack poseStack, VertexConsumer buffer, int packedLight, int packedOverlay, int color) {
            this.root.render(poseStack, buffer, packedLight, packedOverlay, color);
        }
    }

    public static final class DenariPodModel extends Model {
        private final ModelPart root;
        private final ModelPart lensOn;
        private final ModelPart lensOff;

        public DenariPodModel(ModelPart root) {
            super(RenderType::entityCutoutNoCull);
            this.root = root;
            this.lensOn = root.getChild("lens_on");
            this.lensOff = root.getChild("lens_off");
        }

        public static LayerDefinition createBodyLayer() {
            MeshDefinition mesh = new MeshDefinition();
            PartDefinition part = mesh.getRoot();
            part.addOrReplaceChild("base",
                    CubeListBuilder.create()
                            .texOffs(2, 2).addBox(-2.2F, -1.2F, -2.2F, 4.4F, 1.2F, 4.4F, CubeDeformation.NONE)
                            .texOffs(2, 2).addBox(-2.6F, -1.0F, -1.5F, 5.2F, 1.0F, 3.0F, CubeDeformation.NONE)
                            .texOffs(2, 2).addBox(-1.5F, -1.0F, -2.6F, 3.0F, 1.0F, 5.2F, CubeDeformation.NONE)
                            .texOffs(2, 2).addBox(-1.7F, -1.8F, -1.7F, 3.4F, 0.7F, 3.4F, CubeDeformation.NONE)
                            .texOffs(34, 2).addBox(-2.9F, -0.6F, -2.9F, 1.1F, 0.6F, 1.1F, CubeDeformation.NONE)
                            .texOffs(34, 2).addBox(1.8F, -0.6F, -2.9F, 1.1F, 0.6F, 1.1F, CubeDeformation.NONE)
                            .texOffs(34, 2).addBox(-2.9F, -0.6F, 1.8F, 1.1F, 0.6F, 1.1F, CubeDeformation.NONE)
                            .texOffs(34, 2).addBox(1.8F, -0.6F, 1.8F, 1.1F, 0.6F, 1.1F, CubeDeformation.NONE),
                    PartPose.ZERO);
            part.addOrReplaceChild("lens_on",
                    CubeListBuilder.create()
                            .texOffs(4, 36).addBox(-1.2F, -2.5F, -1.2F, 2.4F, 0.8F, 2.4F, CubeDeformation.NONE)
                            .texOffs(6, 38).addBox(-0.75F, -3.0F, -0.75F, 1.5F, 0.6F, 1.5F, CubeDeformation.NONE),
                    PartPose.ZERO);
            part.addOrReplaceChild("lens_off",
                    CubeListBuilder.create()
                            .texOffs(36, 36).addBox(-1.2F, -2.5F, -1.2F, 2.4F, 0.8F, 2.4F, CubeDeformation.NONE)
                            .texOffs(38, 38).addBox(-0.75F, -3.0F, -0.75F, 1.5F, 0.6F, 1.5F, CubeDeformation.NONE),
                    PartPose.ZERO);
            return LayerDefinition.create(mesh, 64, 64);
        }

        public void setup(boolean disabled) {
            this.lensOn.visible = !disabled;
            this.lensOff.visible = disabled;
        }

        @Override
        public void renderToBuffer(PoseStack poseStack, VertexConsumer buffer, int packedLight, int packedOverlay, int color) {
            this.root.render(poseStack, buffer, packedLight, packedOverlay, color);
        }
    }

    public static final class DenariConnectorRenderer extends EntityRenderer<DenariConnectorEntity> {
        private final DenariPodModel model;

        public DenariConnectorRenderer(EntityRendererProvider.Context ctx) {
            super(ctx);
            this.model = new DenariPodModel(ctx.bakeLayer(DENARI_LAYER));
        }

        @Override
        public ResourceLocation getTextureLocation(DenariConnectorEntity entity) {
            return DENARI_TEX;
        }

        @Override
        public void render(
                DenariConnectorEntity entity, float entityYaw, float partialTick,
                PoseStack poseStack, MultiBufferSource buffer, int packedLight
        ) {
            poseStack.pushPose();
            poseStack.translate(0.0F, 0.10F, 0.0F);
            Direction face = entity.getAttachedFace();
            switch (face) {
                case DOWN  -> poseStack.mulPose(Axis.XP.rotationDegrees(180.0F));
                case NORTH -> poseStack.mulPose(Axis.XP.rotationDegrees(-90.0F));
                case SOUTH -> poseStack.mulPose(Axis.XP.rotationDegrees(90.0F));
                case WEST  -> poseStack.mulPose(Axis.ZP.rotationDegrees(90.0F));
                case EAST  -> poseStack.mulPose(Axis.ZP.rotationDegrees(-90.0F));
                default -> {}
            }
            poseStack.scale(-1.0F, -1.0F, 1.0F);

            boolean disabled = entity.isVisuallyDisabled();
            this.model.setup(disabled);
            int light = disabled ? packedLight : LightTexture.FULL_BRIGHT;
            VertexConsumer vc = buffer.getBuffer(RenderType.entityCutoutNoCull(DENARI_TEX));
            this.model.renderToBuffer(poseStack, vc, light, OverlayTexture.NO_OVERLAY, 0xFFFFFFFF);
            poseStack.popPose();
            super.render(entity, entityYaw, partialTick, poseStack, buffer, packedLight);
        }
    }

    public static final class SiphonTowerModel extends Model {
        private final ModelPart root;
        private final ModelPart coreOn;
        private final ModelPart coreOff;
        private final ModelPart antenna;

        public SiphonTowerModel(ModelPart root) {
            super(RenderType::entityCutoutNoCull);
            this.root = root;
            this.coreOn = root.getChild("core_on");
            this.coreOff = root.getChild("core_off");
            this.antenna = root.getChild("antenna");
        }

        public static LayerDefinition createBodyLayer() {
            MeshDefinition mesh = new MeshDefinition();
            PartDefinition part = mesh.getRoot();
            // Dark graphite octagonal tripod base + central spire (UV zone 0..31, 0..31 & 32..63, 0..31)
            part.addOrReplaceChild("base",
                    CubeListBuilder.create()
                            .texOffs(2, 2).addBox(-3.6F, -2.4F, -3.6F, 7.2F, 2.4F, 7.2F, CubeDeformation.NONE)
                            .texOffs(2, 2).addBox(-4.4F, -1.6F, -2.2F, 8.8F, 1.6F, 4.4F, CubeDeformation.NONE)
                            .texOffs(2, 2).addBox(-2.2F, -1.6F, -4.4F, 4.4F, 1.6F, 8.8F, CubeDeformation.NONE)
                            .texOffs(34, 2).addBox(-2.4F, -4.4F, -2.4F, 4.8F, 2.0F, 4.8F, CubeDeformation.NONE)
                            .texOffs(34, 2).addBox(-1.6F, -9.8F, -1.6F, 3.2F, 5.4F, 3.2F, CubeDeformation.NONE)
                            .texOffs(34, 14).addBox(-2.6F, -9.6F, -2.6F, 5.2F, 1.0F, 5.2F, CubeDeformation.NONE),
                    PartPose.ZERO);
            // Glowing violet plasma core (UV zone 0..31, 32..63)
            part.addOrReplaceChild("core_on",
                    CubeListBuilder.create()
                            .texOffs(4, 36).addBox(-2.3F, -8.4F, -2.3F, 4.6F, 3.2F, 4.6F, CubeDeformation.NONE)
                            .texOffs(6, 38).addBox(-2.7F, -7.6F, -1.4F, 5.4F, 1.6F, 2.8F, CubeDeformation.NONE)
                            .texOffs(6, 38).addBox(-1.4F, -7.6F, -2.7F, 2.8F, 1.6F, 5.4F, CubeDeformation.NONE),
                    PartPose.ZERO);
            // Offline dark core (UV zone 32..63, 32..63)
            part.addOrReplaceChild("core_off",
                    CubeListBuilder.create()
                            .texOffs(36, 36).addBox(-2.3F, -8.4F, -2.3F, 4.6F, 3.2F, 4.6F, CubeDeformation.NONE),
                    PartPose.ZERO);
            // Rotating emitter dish on top (UV zone 32..63, 0..31)
            part.addOrReplaceChild("antenna",
                    CubeListBuilder.create()
                            .texOffs(34, 4).addBox(-3.4F, -11.0F, -1.0F, 6.8F, 1.1F, 2.0F, CubeDeformation.NONE)
                            .texOffs(34, 4).addBox(-1.0F, -11.0F, -3.4F, 2.0F, 1.1F, 6.8F, CubeDeformation.NONE),
                    PartPose.ZERO);
            return LayerDefinition.create(mesh, 64, 64);
        }

        public void setup(boolean disabled, boolean draining, float timeSec) {
            this.coreOn.visible = !disabled;
            this.coreOff.visible = disabled;
            this.antenna.yRot = disabled ? 0.0F : timeSec * (draining ? 7.5F : 2.6F);
            float pulseScale = disabled ? 1.0F : (1.0F + Mth.sin(timeSec * (draining ? 14.0F : 5.2F)) * 0.08F);
            this.coreOn.xScale = pulseScale;
            this.coreOn.zScale = pulseScale;
        }

        @Override
        public void renderToBuffer(PoseStack poseStack, VertexConsumer buffer, int packedLight, int packedOverlay, int color) {
            this.root.render(poseStack, buffer, packedLight, packedOverlay, color);
        }
    }

    public static final class SiphonDisruptorRenderer extends EntityRenderer<SiphonDisruptorEntity> {
        private final SiphonTowerModel model;

        public SiphonDisruptorRenderer(EntityRendererProvider.Context ctx) {
            super(ctx);
            this.model = new SiphonTowerModel(ctx.bakeLayer(SIPHON_LAYER));
        }

        @Override
        public ResourceLocation getTextureLocation(SiphonDisruptorEntity entity) {
            return SIPHON_TEX;
        }

        @Override
        public void render(
                SiphonDisruptorEntity entity, float entityYaw, float partialTick,
                PoseStack poseStack, MultiBufferSource buffer, int packedLight
        ) {
            poseStack.pushPose();
            poseStack.mulPose(Axis.YP.rotationDegrees(180.0F - entityYaw));
            poseStack.scale(-1.0F, -1.0F, 1.0F);

            boolean disabled = entity.isVisuallyDisabled();
            boolean draining = entity.isDraining();
            float timeSec = (entity.tickCount + partialTick) * 0.05F;
            this.model.setup(disabled, draining, timeSec);

            int light = disabled ? packedLight : LightTexture.FULL_BRIGHT;
            VertexConsumer vc = buffer.getBuffer(RenderType.entityCutoutNoCull(SIPHON_TEX));
            this.model.renderToBuffer(poseStack, vc, light, OverlayTexture.NO_OVERLAY, 0xFFFFFFFF);
            poseStack.popPose();
            super.render(entity, entityYaw, partialTick, poseStack, buffer, packedLight);
        }
    }

    public static final class SelmaCanisterModel extends Model {
        private final ModelPart root;

        public SelmaCanisterModel(ModelPart root) {
            super(RenderType::entityCutoutNoCull);
            this.root = root;
        }

        public static LayerDefinition createBodyLayer() {
            MeshDefinition mesh = new MeshDefinition();
            PartDefinition part = mesh.getRoot();
            part.addOrReplaceChild("canister",
                    CubeListBuilder.create()
                            .texOffs(0, 0).addBox(-2.0F, -3.0F, -1.5F, 4.0F, 6.0F, 3.0F, CubeDeformation.NONE)
                            .texOffs(0, 10).addBox(-3.0F, -1.0F, -1.0F, 6.0F, 2.0F, 2.0F, CubeDeformation.NONE),
                    PartPose.ZERO);
            return LayerDefinition.create(mesh, 32, 32);
        }

        @Override
        public void renderToBuffer(PoseStack poseStack, VertexConsumer buffer, int packedLight, int packedOverlay, int color) {
            this.root.render(poseStack, buffer, packedLight, packedOverlay, color);
        }
    }

    public static final class SelmaBreacherRenderer extends EntityRenderer<SelmaBreacherEntity> {
        private final SelmaCanisterModel model;

        public SelmaBreacherRenderer(EntityRendererProvider.Context ctx) {
            super(ctx);
            this.model = new SelmaCanisterModel(ctx.bakeLayer(SELMA_LAYER));
        }

        @Override
        public ResourceLocation getTextureLocation(SelmaBreacherEntity entity) {
            return SELMA_TEX;
        }

        @Override
        public void render(
                SelmaBreacherEntity entity, float entityYaw, float partialTick,
                PoseStack poseStack, MultiBufferSource buffer, int packedLight
        ) {
            poseStack.pushPose();
            poseStack.translate(0.0F, 0.14F, 0.0F);
            Direction face = entity.getAttachedFace();
            switch (face) {
                case NORTH -> poseStack.mulPose(Axis.YP.rotationDegrees(0.0F));
                case SOUTH -> poseStack.mulPose(Axis.YP.rotationDegrees(180.0F));
                case WEST  -> poseStack.mulPose(Axis.YP.rotationDegrees(90.0F));
                case EAST  -> poseStack.mulPose(Axis.YP.rotationDegrees(-90.0F));
                default -> {}
            }
            poseStack.scale(-1.0F, -1.0F, 1.0F);
            int light = entity.isStuck() ? LightTexture.FULL_BRIGHT : packedLight;
            VertexConsumer vc = buffer.getBuffer(RenderType.entityCutoutNoCull(SELMA_TEX));
            this.model.renderToBuffer(poseStack, vc, light, OverlayTexture.NO_OVERLAY, 0xFFFFFFFF);
            poseStack.popPose();
            super.render(entity, entityYaw, partialTick, poseStack, buffer, packedLight);
        }
    }

    public static final class KineticDiscModel extends Model {
        private final ModelPart root;

        public KineticDiscModel(ModelPart root) {
            super(RenderType::entityCutoutNoCull);
            this.root = root;
        }

        public static LayerDefinition createBodyLayer() {
            MeshDefinition mesh = new MeshDefinition();
            PartDefinition part = mesh.getRoot();
            part.addOrReplaceChild("disc",
                    CubeListBuilder.create()
                            // Armored dark obsidian octagonal core
                            .texOffs(2, 2).addBox(-2.2F, -0.6F, -2.2F, 4.4F, 1.2F, 4.4F, CubeDeformation.NONE)
                            // Brushed steel razor rim blades
                            .texOffs(34, 2).addBox(-3.2F, -0.35F, -1.2F, 6.4F, 0.7F, 2.4F, CubeDeformation.NONE)
                            .texOffs(34, 2).addBox(-1.2F, -0.35F, -3.2F, 2.4F, 0.7F, 6.4F, CubeDeformation.NONE)
                            // Glowing cyan kinetic core & gold collar
                            .texOffs(4, 36).addBox(-1.1F, -0.9F, -1.1F, 2.2F, 1.8F, 2.2F, CubeDeformation.NONE)
                            .texOffs(36, 36).addBox(-1.5F, -0.75F, -1.5F, 3.0F, 1.5F, 3.0F, CubeDeformation.NONE),
                    PartPose.ZERO);
            return LayerDefinition.create(mesh, 64, 64);
        }

        @Override
        public void renderToBuffer(PoseStack poseStack, VertexConsumer buffer, int packedLight, int packedOverlay, int color) {
            this.root.render(poseStack, buffer, packedLight, packedOverlay, color);
        }
    }

    public static final class KineticDiscRenderer extends EntityRenderer<KineticDiscEntity> {
        private final KineticDiscModel model;

        public KineticDiscRenderer(EntityRendererProvider.Context ctx) {
            super(ctx);
            this.model = new KineticDiscModel(ctx.bakeLayer(KINETIC_DISC_LAYER));
        }

        @Override
        public ResourceLocation getTextureLocation(KineticDiscEntity entity) {
            return KINETIC_DISC_TEX;
        }

        @Override
        public void render(
                KineticDiscEntity entity, float entityYaw, float partialTick,
                PoseStack poseStack, MultiBufferSource buffer, int packedLight
        ) {
            poseStack.pushPose();
            float spin = (entity.tickCount + partialTick) * 34.0F;
            poseStack.mulPose(Axis.YP.rotationDegrees(spin));
            poseStack.scale(-1.0F, -1.0F, 1.0F);
            VertexConsumer vc = buffer.getBuffer(RenderType.entityCutoutNoCull(KINETIC_DISC_TEX));
            this.model.renderToBuffer(poseStack, vc, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, 0xFFFFFFFF);
            poseStack.popPose();
            super.render(entity, entityYaw, partialTick, poseStack, buffer, packedLight);
        }
    }

    public static final class ElectroClawModel extends Model {
        private final ModelPart root;
        private final ModelPart coreActive;
        private final ModelPart coreArming;
        private final ModelPart coreDisabled;

        public ElectroClawModel(ModelPart root) {
            super(RenderType::entityCutoutNoCull);
            this.root = root;
            this.coreActive = root.getChild("core_active");
            this.coreArming = root.getChild("core_arming");
            this.coreDisabled = root.getChild("core_disabled");
        }

        public static LayerDefinition createBodyLayer() {
            MeshDefinition mesh = new MeshDefinition();
            PartDefinition part = mesh.getRoot();
            // Sleek cylindrical claw hub + 4 gripping prongs
            part.addOrReplaceChild("body",
                    CubeListBuilder.create()
                            .texOffs(2, 2).addBox(-1.9F, -2.2F, -1.9F, 3.8F, 2.2F, 3.8F, CubeDeformation.NONE)
                            .texOffs(34, 2).addBox(-2.2F, -2.7F, -2.2F, 4.4F, 0.7F, 4.4F, CubeDeformation.NONE)
                            .texOffs(34, 10).addBox(-3.1F, -1.2F, -0.7F, 1.4F, 1.2F, 1.4F, CubeDeformation.NONE)
                            .texOffs(34, 10).addBox(1.7F, -1.2F, -0.7F, 1.4F, 1.2F, 1.4F, CubeDeformation.NONE)
                            .texOffs(34, 10).addBox(-0.7F, -1.2F, -3.1F, 1.4F, 1.2F, 1.4F, CubeDeformation.NONE)
                            .texOffs(34, 10).addBox(-0.7F, -1.2F, 1.7F, 1.4F, 1.2F, 1.4F, CubeDeformation.NONE),
                    PartPose.ZERO);
            part.addOrReplaceChild("core_active",
                    CubeListBuilder.create()
                            .texOffs(2, 34).addBox(-1.3F, -3.5F, -1.3F, 2.6F, 1.0F, 2.6F, CubeDeformation.NONE)
                            .texOffs(4, 36).addBox(-0.75F, -4.1F, -0.75F, 1.5F, 0.7F, 1.5F, CubeDeformation.NONE),
                    PartPose.ZERO);
            part.addOrReplaceChild("core_arming",
                    CubeListBuilder.create()
                            .texOffs(24, 34).addBox(-1.3F, -3.5F, -1.3F, 2.6F, 1.0F, 2.6F, CubeDeformation.NONE)
                            .texOffs(26, 36).addBox(-0.75F, -4.1F, -0.75F, 1.5F, 0.7F, 1.5F, CubeDeformation.NONE),
                    PartPose.ZERO);
            part.addOrReplaceChild("core_disabled",
                    CubeListBuilder.create()
                            .texOffs(45, 34).addBox(-1.3F, -3.5F, -1.3F, 2.6F, 1.0F, 2.6F, CubeDeformation.NONE)
                            .texOffs(47, 36).addBox(-0.75F, -4.1F, -0.75F, 1.5F, 0.7F, 1.5F, CubeDeformation.NONE),
                    PartPose.ZERO);
            return LayerDefinition.create(mesh, 64, 64);
        }

        public void setup(boolean armed, boolean disabled) {
            this.coreActive.visible = armed && !disabled;
            this.coreArming.visible = !armed && !disabled;
            this.coreDisabled.visible = disabled;
        }

        @Override
        public void renderToBuffer(PoseStack poseStack, VertexConsumer buffer, int packedLight, int packedOverlay, int color) {
            this.root.render(poseStack, buffer, packedLight, packedOverlay, color);
        }
    }

    public static final class ElectroClawRenderer extends EntityRenderer<ElectroClawEntity> {
        private final ElectroClawModel model;

        public ElectroClawRenderer(EntityRendererProvider.Context ctx) {
            super(ctx);
            this.model = new ElectroClawModel(ctx.bakeLayer(ELECTRO_CLAW_LAYER));
        }

        @Override
        public ResourceLocation getTextureLocation(ElectroClawEntity entity) {
            return ELECTRO_CLAW_TEX;
        }

        @Override
        public void render(
                ElectroClawEntity entity, float entityYaw, float partialTick,
                PoseStack poseStack, MultiBufferSource buffer, int packedLight
        ) {
            poseStack.pushPose();
            poseStack.translate(0.0F, 0.10F, 0.0F);
            if (entity.isStuck()) {
                Direction face = entity.getAttachedFace();
                switch (face) {
                    case DOWN  -> poseStack.mulPose(Axis.XP.rotationDegrees(180.0F));
                    case NORTH -> poseStack.mulPose(Axis.XP.rotationDegrees(-90.0F));
                    case SOUTH -> poseStack.mulPose(Axis.XP.rotationDegrees(90.0F));
                    case WEST  -> poseStack.mulPose(Axis.ZP.rotationDegrees(90.0F));
                    case EAST  -> poseStack.mulPose(Axis.ZP.rotationDegrees(-90.0F));
                    default -> {}
                }
            } else {
                float spin = (entity.tickCount + partialTick) * 26.0F;
                poseStack.mulPose(Axis.YP.rotationDegrees(spin));
                poseStack.mulPose(Axis.XP.rotationDegrees(spin * 0.6F));
            }
            poseStack.scale(-1.0F, -1.0F, 1.0F);

            boolean armed = entity.isArmed();
            boolean disabled = entity.isVisuallyDisabled();
            this.model.setup(armed, disabled);
            int light = disabled ? packedLight : LightTexture.FULL_BRIGHT;
            VertexConsumer vc = buffer.getBuffer(RenderType.entityCutoutNoCull(ELECTRO_CLAW_TEX));
            this.model.renderToBuffer(poseStack, vc, light, OverlayTexture.NO_OVERLAY, 0xFFFFFFFF);
            poseStack.popPose();
            super.render(entity, entityYaw, partialTick, poseStack, buffer, packedLight);
        }
    }
}
