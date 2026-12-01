package com.example.breachable;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.joml.Vector4f;

import java.util.List;

/** Renders the tactical scanner HUD (battery, jammer static, MedSystem limb diagram, TaCZ ammo). */
@EventBusSubscriber(modid = Breachable.MOD_ID, bus = EventBusSubscriber.Bus.GAME, value = Dist.CLIENT)
public final class TacticalScannerClientHud {
    private static final Matrix4f LAST_MODEL_VIEW = new Matrix4f();
    private static final Matrix4f LAST_PROJECTION = new Matrix4f();
    private static Vec3 lastCamPos = Vec3.ZERO;
    private static boolean hasMatrix = false;

    private TacticalScannerClientHud() {}

    @SubscribeEvent
    public static void onClientLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        TacticalScannerClientState.clear();
        hasMatrix = false;
    }

    @SubscribeEvent
    public static void onRenderLevel(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) return;
        if (!TacticalScannerClientState.isFresh()) return;

        LAST_MODEL_VIEW.set(event.getModelViewMatrix());
        LAST_PROJECTION.set(event.getProjectionMatrix());
        lastCamPos = event.getCamera().getPosition();
        hasMatrix = true;
    }

    @SubscribeEvent
    public static void onRenderGui(RenderGuiEvent.Post event) {
        if (!TacticalScannerClientState.isFresh()) return;

        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.options.hideGui) return;

        GuiGraphics gg = event.getGuiGraphics();
        int w = gg.guiWidth();
        int h = gg.guiHeight();
        boolean jammed = TacticalScannerClientState.isJammed();
        boolean emp = TacticalScannerClientState.isEmpDisabled();
        boolean depleted = TacticalScannerClientState.isDepleted();
        float bat = Mth.clamp(TacticalScannerClientState.getBatteryFrac(), 0.0f, 1.0f);
        long now = System.currentTimeMillis();

        // Visor tint and scanlines
        int tint = jammed ? 0x2E300000 : (emp ? 0x26082438 : (depleted ? 0x281A1000 : 0x1607291E));
        gg.fill(0, 0, w, h, tint);

        int border = jammed ? 0xBBFF3333 : (emp ? 0xBB33CCFF : (depleted ? 0xBBFFAA22 : 0x9933EEAA));
        int pad = 12;
        int c = 20;
        gg.fill(pad, pad, pad + c, pad + 2, border);
        gg.fill(pad, pad, pad + 2, pad + c, border);
        gg.fill(w - pad - c, pad, w - pad, pad + 2, border);
        gg.fill(w - pad - 2, pad, w - pad, pad + c, border);
        gg.fill(pad, h - pad - 2, pad + c, h - pad, border);
        gg.fill(pad, h - pad - c, pad + 2, h - pad, border);
        gg.fill(w - pad - c, h - pad - 2, w - pad, h - pad, border);
        gg.fill(w - pad - 2, h - pad - c, w - pad, h - pad, border);

        // Top-center status header and battery bar
        String statusText;
        int statusCol;
        if (emp) {
            statusText = I18n.get("hud.breachable.scanner.emp");
            statusCol = 0x55D8FF;
        } else if (jammed) {
            statusText = I18n.get("hud.breachable.scanner.jammed");
            statusCol = 0xFF4444;
        } else if (depleted) {
            statusText = I18n.get("hud.breachable.scanner.depleted");
            statusCol = 0xFFAA33;
        } else {
            int cnt = TacticalScannerClientState.getTargets().size();
            statusText = cnt > 0
                    ? I18n.get("hud.breachable.scanner.locked", cnt)
                    : I18n.get("hud.breachable.scanner.active");
            statusCol = cnt > 0 ? 0x55FFBB : 0x66EECC;
        }
        gg.drawCenteredString(mc.font, statusText, w / 2, 14, statusCol);

        // Battery bar under the header
        int barW = 96;
        int barH = 5;
        int bx = (w - barW) / 2;
        int by = 26;
        gg.fill(bx - 1, by - 1, bx + barW + 1, by + barH + 1, 0xCC060C10);
        int fillW = Math.round(barW * bat);
        int batCol = bat > 0.5f ? 0xFF33EE99 : (bat > 0.22f ? 0xFFFFCC33 : 0xFFFF4444);
        gg.fill(bx, by, bx + fillW, by + barH, batCol);
        String batLabel = I18n.get("hud.breachable.scanner.battery", Math.round(bat * 100.0f));
        gg.drawString(mc.font, batLabel, bx + barW + 6, by - 1, batCol);

        // Static noise when jammed
        if (jammed) {
            int seed = (int) (now / 45L);
            for (int i = 0; i < 18; i++) {
                int hash = (seed * 31 + i * 97) * 0x9E3779B1;
                int sy = Math.abs(hash) % Math.max(1, h - 8);
                int sh = 2 + (Math.abs(hash >> 8) % 6);
                int alpha = 0x28 + (Math.abs(hash >> 16) % 0x45);
                gg.fill(0, sy, w, Math.min(h, sy + sh), (alpha << 24) | 0xCCCCCC);
            }
            return;
        }

        if (emp || depleted || !hasMatrix) return;

        // Project visible targets to screen space and draw intel cards
        List<TacticalScanPayload.TargetInfo> targets = TacticalScannerClientState.getTargets();
        for (TacticalScanPayload.TargetInfo t : targets) {
            float rx = (float) (t.x() - lastCamPos.x);
            float ry = (float) (t.y() - lastCamPos.y);
            float rz = (float) (t.z() - lastCamPos.z);

            Vector4f clip = new Vector4f(rx, ry, rz, 1.0f);
            clip.mul(LAST_MODEL_VIEW);
            clip.mul(LAST_PROJECTION);

            if (clip.w <= 0.05f) continue;
            float invW = 1.0f / clip.w;
            float ndcX = clip.x * invW;
            float ndcY = clip.y * invW;
            if (Math.abs(ndcX) > 1.05f || Math.abs(ndcY) > 1.05f) continue;

            int sx = Math.round((ndcX * 0.5f + 0.5f) * w);
            int sy = Math.round((0.5f - ndcY * 0.5f) * h);

            drawTargetIntelCard(gg, mc, w, h, sx, sy, t);
        }
    }

    private static void drawTargetIntelCard(
            GuiGraphics gg,
            Minecraft mc,
            int screenW,
            int screenH,
            int sx,
            int sy,
            TacticalScanPayload.TargetInfo t
    ) {
        int accent = t.isTeammate() ? 0xFF44CCFF : (t.isPlayer() ? 0xFF33EEAA : 0xFFFFBB44);

        // Subtle target reticle on the entity
        int r = Mth.clamp((int) (14.0f - t.distance() * 0.35f), 5, 13);
        int c = Math.max(3, r / 2);
        gg.fill(sx - r, sy - r, sx - r + c, sy - r + 1, accent);
        gg.fill(sx - r, sy - r, sx - r + 1, sy - r + c, accent);
        gg.fill(sx + r - c, sy - r, sx + r + 1, sy - r + 1, accent);
        gg.fill(sx + r, sy - r, sx + r + 1, sy - r + c, accent);
        gg.fill(sx - r, sy + r, sx - r + c, sy + r + 1, accent);
        gg.fill(sx - r, sy + r - c, sx - r + 1, sy + r + 1, accent);
        gg.fill(sx + r - c, sy + r, sx + r + 1, sy + r + 1, accent);
        gg.fill(sx + r, sy + r - c, sx + r + 1, sy + r + 1, accent);

        // Prepare display strings
        String headerLine = t.name() + " §7" + String.format("%.1fm", t.distance());
        if (t.unconscious()) headerLine += " §c[DOWN]";
        else if (t.bleeding()) headerLine += " §c[BLEED]";

        String weaponLine = "";
        int weaponCol = 0xFFE0E0E0;
        if (t.hasGun()) {
            String ammoStr = t.maxMagAmmo() > 0
                    ? String.format("[%d/%d | +%d]", t.loadedAmmo(), t.maxMagAmmo(), t.reserveAmmo())
                    : String.format("[%d | +%d]", t.loadedAmmo(), t.reserveAmmo());
            weaponLine = t.weaponName() + " " + ammoStr;
            if (t.loadedAmmo() <= 0) weaponCol = 0xFFFF5555;
            else if (t.maxMagAmmo() > 0 && t.loadedAmmo() <= Math.max(2, t.maxMagAmmo() / 4)) weaponCol = 0xFFFFCC44;
            else weaponCol = 0xFF88FFDD;
        } else if (!t.weaponName().isEmpty()) {
            weaponLine = t.weaponName();
            weaponCol = 0xFFBBBBBB;
        }

        int cardW = Math.max(114, Math.max(mc.font.width(headerLine), mc.font.width(weaponLine)) + 14);
        int cardH = t.hasMedSystem() ? (weaponLine.isEmpty() ? 58 : 70) : (weaponLine.isEmpty() ? 30 : 41);

        int cx = Mth.clamp(sx + r + 8, 8, Math.max(8, screenW - cardW - 8));
        int cy = Mth.clamp(sy - cardH / 2, 36, Math.max(36, screenH - cardH - 8));

        // Connector line from target marker to intel card
        gg.fill(Math.min(sx + r, cx), sy, Math.max(sx + r, cx), sy + 1, (accent & 0x00FFFFFF) | 0x88000000);

        // Card background and border
        gg.fill(cx - 1, cy - 1, cx + cardW + 1, cy + cardH + 1, (accent & 0x00FFFFFF) | 0xAA000000);
        gg.fill(cx, cy, cx + cardW, cy + cardH, 0xCC0A1116);

        int curY = cy + 4;
        gg.drawString(mc.font, headerLine, cx + 5, curY, 0xFFFFFF);
        curY += 11;

        if (!weaponLine.isEmpty()) {
            gg.drawString(mc.font, weaponLine, cx + 5, curY, weaponCol);
            curY += 11;
        }

        if (t.hasMedSystem()) {
            // Left side: compact 2D limb diagram
            drawMedSystemSilhouette(gg, cx + 16, curY + 2, t.limbHp(), t.limbMax());

            // Right side: total HP + key zone values
            int tx = cx + 38;
            String totStr = I18n.get("hud.breachable.scanner.hp",
                    String.format("%.0f", t.hp()), String.format("%.0f", t.maxHp()));
            gg.drawString(mc.font, totStr, tx, curY + 1, healthColor(t.hp(), t.maxHp()));

            String hStr = I18n.get("hud.breachable.scanner.limb_head_torso",
                    Math.round(t.limbHp()[0]), Math.round(t.limbHp()[1]));
            gg.drawString(mc.font, hStr, tx, curY + 11, 0xFFCCCCCC);

            String aStr = I18n.get("hud.breachable.scanner.limb_arms",
                    Math.round(t.limbHp()[3]), Math.round(t.limbHp()[4]));
            gg.drawString(mc.font, aStr, tx, curY + 21, 0xFFAAAAAA);

            String lStr = I18n.get("hud.breachable.scanner.limb_legs",
                    Math.round(t.limbHp()[5]), Math.round(t.limbHp()[6]));
            gg.drawString(mc.font, lStr, tx, curY + 31, 0xFFAAAAAA);
        } else {
            // Vanilla HP bar + numeric readout
            float frac = Mth.clamp(t.hp() / Math.max(1.0f, t.maxHp()), 0.0f, 1.0f);
            int barW = cardW - 10;
            gg.fill(cx + 5, curY + 1, cx + 5 + barW, curY + 6, 0xFF222830);
            gg.fill(cx + 5, curY + 1, cx + 5 + Math.round(barW * frac), curY + 6, healthColor(t.hp(), t.maxHp()));
            String hpStr = String.format("%.1f / %.0f HP", t.hp(), t.maxHp());
            gg.drawString(mc.font, hpStr, cx + 5, curY + 8, 0xFFDDDDDD);
        }
    }

    /** Draws a 22x38px limb diagram (0=head, 1=body, 2=stomach, 3=left_arm, 4=right_arm, 5=left_leg, 6=right_leg). */
    private static void drawMedSystemSilhouette(GuiGraphics gg, int cx, int topY, float[] hp, float[] max) {
        // Head
        gg.fill(cx - 3, topY, cx + 3, topY + 6, healthColor(hp[0], max[0]));
        // Torso
        gg.fill(cx - 4, topY + 7, cx + 4, topY + 16, healthColor(hp[1], max[1]));
        // Stomach
        gg.fill(cx - 4, topY + 17, cx + 4, topY + 22, healthColor(hp[2], max[2]));
        // Right & left arms (mirrored in front view)
        gg.fill(cx - 8, topY + 7, cx - 5, topY + 21, healthColor(hp[4], max[4]));
        gg.fill(cx + 5, topY + 7, cx + 8, topY + 21, healthColor(hp[3], max[3]));
        // Right & left legs
        gg.fill(cx - 4, topY + 23, cx - 1, topY + 37, healthColor(hp[6], max[6]));
        gg.fill(cx + 1, topY + 23, cx + 4, topY + 37, healthColor(hp[5], max[5]));
    }

    private static int healthColor(float hp, float max) {
        if (hp <= 0.01f) return 0xFF3A3A3A; // blacked-out / zeroed limb
        float f = Mth.clamp(hp / Math.max(0.1f, max), 0.0f, 1.0f);
        if (f >= 0.75f) return 0xFF44EE66; // healthy (green)
        if (f >= 0.45f) return 0xFFFFDD33; // lightly injured (yellow)
        if (f >= 0.20f) return 0xFFFF8822; // heavily injured (orange)
        return 0xFFFF3333;                 // critical (red)
    }
}
