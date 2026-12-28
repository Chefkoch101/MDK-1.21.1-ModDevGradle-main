package com.example.breachable.mixin;

import net.neoforged.fml.loading.FMLLoader;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.util.List;
import java.util.Set;

/**
 * Ensures optional compatibility mixins (MedSystem & TaCZ) only load when those mods are actually installed,
 * so Breachable works seamlessly with MedSystem, without MedSystem, and even without TaCZ.
 */
public final class BreachMixinPlugin implements IMixinConfigPlugin {
    private static boolean isModPresent(String modId) {
        try {
            var list = FMLLoader.getLoadingModList();
            return list != null && list.getModFileById(modId) != null;
        } catch (Throwable ignored) {
            return false;
        }
    }

    @Override
    public void onLoad(String mixinPackage) {}

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        if (mixinClassName.endsWith(".MedSystemLimbHitboxMixin")) {
            return isModPresent("medsystem");
        }
        if (mixinClassName.endsWith(".TaczEntityUtilMixin")
                || mixinClassName.endsWith(".TaczRenderHeadShotAABBMixin")) {
            return isModPresent("tacz");
        }
        return true;
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {}

    @Override
    public List<String> getMixins() {
        return null;
    }

    @Override
    public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {}

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {}
}
