package com.example.breachable;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

public final class AceSelmaManager {
    private AceSelmaManager() {}

    public static int onEmpPulse(ServerLevel level, Vec3 center, double radius) {
        double rSq = radius * radius;
        List<SelmaBreacherEntity> toDestroy = new ArrayList<>();
        for (Entity e : level.getAllEntities()) {
            if (e instanceof SelmaBreacherEntity s && s.isAlive() && s.position().distanceToSqr(center) <= rSq) {
                toDestroy.add(s);
            }
        }
        for (SelmaBreacherEntity s : toDestroy) {
            s.destroySelma(level, false);
        }
        return toDestroy.size();
    }

    public static void onExplosion(ServerLevel level, Vec3 center, float radius) {
        onEmpPulse(level, center, radius);
    }

    public static List<GadgetLaserSyncPayload.SelmaEntry> buildSyncList(ServerLevel level) {
        List<GadgetLaserSyncPayload.SelmaEntry> out = new ArrayList<>();
        for (Entity e : level.getAllEntities()) {
            if (e instanceof SelmaBreacherEntity s && s.isAlive() && s.isStuck()) {
                Vec3 c = s.getSurfaceCenter();
                out.add(new GadgetLaserSyncPayload.SelmaEntry(c.x, c.y, c.z, s.getStage(), s.getStageProgress()));
            }
        }
        return out;
    }
}
