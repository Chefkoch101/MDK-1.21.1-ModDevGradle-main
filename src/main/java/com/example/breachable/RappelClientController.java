package com.example.breachable;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.Input;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.MovementInputUpdateEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.joml.Matrix4f;

/** Client-side rappel movement override, 3D rope renderer, and control HUD. */
@EventBusSubscriber(modid = Breachable.MOD_ID, bus = EventBusSubscriber.Bus.GAME, value = Dist.CLIENT)
public final class RappelClientController {
    private static boolean wasLocalRappelling = false;

    private RappelClientController() {}

    @SubscribeEvent
    public static void onClientLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        wasLocalRappelling = false;
        RappelClientState.clear();
    }

    @SubscribeEvent
    public static void onMovementInput(MovementInputUpdateEvent event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null) return;

        RappelClientState.RopeInfo rope = RappelClientState.getFor(player.getId());
        if (rope == null) {
            if (wasLocalRappelling) {
                player.setNoGravity(false);
                wasLocalRappelling = false;
            }
            return;
        }

        wasLocalRappelling = true;
        player.setNoGravity(true);
        player.fallDistance = 0.0f;

        Input input = event.getInput();
        float forward = mc.screen == null ? input.forwardImpulse : 0.0f;
        float strafe = mc.screen == null ? input.leftImpulse : 0.0f;
        boolean jump = mc.screen == null && input.jumping;
        boolean detach = mc.screen == null && input.shiftKeyDown;

        // Suppress normal walking input so rope physics stays in control
        input.forwardImpulse = 0.0f;
        input.leftImpulse = 0.0f;
        input.up = false;
        input.down = false;
        input.left = false;
        input.right = false;
        input.jumping = false;
        input.shiftKeyDown = false;

        PacketDistributor.sendToServer(new RappelInputPayload(forward, strafe, jump, detach));

        if (detach) {
            player.setNoGravity(false);
            wasLocalRappelling = false;
            return;
        }

        Direction wallNormal = Direction.from3DDataValue(rope.wallNormal3D());
        if (!wallNormal.getAxis().isHorizontal()) wallNormal = Direction.NORTH;
        Direction rightDir = wallNormal.getCounterClockWise(); // left-right axis relative to the wall

        double climbSpeed = BreachConfig.RAPPEL_CLIMB_SPEED.get();
        double strafeSpeed = BreachConfig.RAPPEL_STRAFE_SPEED.get();

        double vy = forward * climbSpeed;
        if (player.getY() >= rope.maxY() - 0.65 && vy > 0) vy = 0.0;
        if (player.getY() <= rope.minY() && vy < 0) vy = 0.0;

        // Lateral wall swing clamped to maxSwingBlocks from the anchor
        double lateralOffset = (player.getX() - rope.anchorX()) * rightDir.getStepX()
                + (player.getZ() - rope.anchorZ()) * rightDir.getStepZ();
        double maxSwing = BreachConfig.RAPPEL_MAX_SWING_BLOCKS.get();

        double sideWish = -strafe * strafeSpeed;
        if ((lateralOffset > maxSwing && sideWish > 0) || (lateralOffset < -maxSwing && sideWish < 0)) {
            sideWish = 0.0;
        }

        double vx = rightDir.getStepX() * sideWish;
        double vz = rightDir.getStepZ() * sideWish;

        // Hold smoothly at ~0.62m stand-off distance from the wall
        double desiredPlaneX = rope.anchorX() + wallNormal.getStepX() * 0.60;
        double desiredPlaneZ = rope.anchorZ() + wallNormal.getStepZ() * 0.60;
        if (wallNormal.getAxis() == Direction.Axis.X) {
            vx += Mth.clamp((desiredPlaneX - player.getX()) * 0.35, -0.25, 0.25);
        } else {
            vz += Mth.clamp((desiredPlaneZ - player.getZ()) * 0.35, -0.25, 0.25);
        }

        player.setDeltaMovement(vx, vy, vz);
    }

    @SubscribeEvent
    public static void onRenderLevel(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES) return;
        var ropes = RappelClientState.getAll();
        if (ropes.isEmpty()) return;

        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;

        PoseStack poseStack = event.getPoseStack();
        Vec3 cam = event.getCamera().getPosition();
        float partialTick = event.getPartialTick().getGameTimeDeltaPartialTick(true);

        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        VertexConsumer vc = buffers.getBuffer(RenderType.lines());

        poseStack.pushPose();
        poseStack.translate(-cam.x, -cam.y, -cam.z);
        PoseStack.Pose pose = poseStack.last();
        Matrix4f mat = pose.pose();

        for (RappelClientState.RopeInfo rope : ropes) {
            Entity ent = mc.level.getEntity(rope.playerEntityId());
            if (!(ent instanceof Player p) || !p.isAlive()) continue;

            double px = Mth.lerp(partialTick, p.xo, p.getX());
            double py = Mth.lerp(partialTick, p.yo, p.getY()) + 1.05;
            double pz = Mth.lerp(partialTick, p.zo, p.getZ());

            // Slight forward/side offset in first-person so the rope does not clip straight through the camera
            if (p == mc.player && mc.options.getCameraType().isFirstPerson()) {
                Direction normal = Direction.from3DDataValue(rope.wallNormal3D());
                px -= normal.getStepX() * 0.28;
                pz -= normal.getStepZ() * 0.28;
                py += 0.18;
            }

            float ax = (float) rope.anchorX();
            float ay = (float) rope.anchorY();
            float az = (float) rope.anchorZ();

            // Braided two-strand rappel rope
            drawLine(vc, mat, pose, (float) px, (float) py, (float) pz, ax, ay, az, 45, 50, 56, 255);
            drawLine(vc, mat, pose, (float) px + 0.02f, (float) py, (float) pz + 0.02f, ax + 0.02f, ay, az + 0.02f, 180, 150, 70, 230);

            // Small metallic anchor hook at top
            drawLine(vc, mat, pose, ax - 0.14f, ay, az, ax + 0.14f, ay, az, 230, 195, 65, 255);
            drawLine(vc, mat, pose, ax, ay, az - 0.14f, ax, ay, az + 0.14f, 230, 195, 65, 255);
        }

        poseStack.popPose();
        buffers.endBatch(RenderType.lines());
    }

    @SubscribeEvent
    public static void onRenderGui(RenderGuiEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.options.hideGui) return;
        if (RappelClientState.getFor(mc.player.getId()) == null) return;

        GuiGraphics gg = event.getGuiGraphics();
        int w = gg.guiWidth();
        int h = gg.guiHeight();

        String text = I18n.get("hud.breachable.rappel_controls");
        int tw = mc.font.width(text);
        int x = (w - tw) / 2;
        int y = h - 54;
        gg.fill(x - 6, y - 3, x + tw + 6, y + 11, 0x990A1016);
        gg.drawString(mc.font, text, x, y, 0xFFE6B84C);
    }

    private static void drawLine(
            VertexConsumer vc,
            Matrix4f mat,
            PoseStack.Pose pose,
            float x1, float y1, float z1,
            float x2, float y2, float z2,
            int r, int g, int b, int a
    ) {
        float dx = x2 - x1;
        float dy = y2 - y1;
        float dz = z2 - z1;
        float len = Math.max(0.0001f, Mth.sqrt(dx * dx + dy * dy + dz * dz));
        float nx = dx / len;
        float ny = dy / len;
        float nz = dz / len;
        vc.addVertex(mat, x1, y1, z1).setColor(r, g, b, a).setNormal(pose, nx, ny, nz);
        vc.addVertex(mat, x2, y2, z2).setColor(r, g, b, a).setNormal(pose, nx, ny, nz);
    }
}
