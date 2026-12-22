/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.compat;

import net.fabricmc.loader.api.FabricLoader;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.util.List;
import java.util.Set;

/** Skip optional mixins before Mixin tries to resolve a missing target. */
public final class HudMixinPlugin implements IMixinConfigPlugin {
    private boolean installed;

    @Override
    public void onLoad(String mixinPackage) {
        final String mod = switch (mixinPackage) {
            case "best.spectrum.client.mixin.minihud" -> "minihud";
            case "best.spectrum.client.mixin.sodium" -> "sodium";
            case "best.spectrum.client.mixin.xaero" -> "xaerominimap";
            default -> throw new IllegalArgumentException("Unknown HUD integration " + mixinPackage);
        };
        installed = FabricLoader.getInstance().isModLoaded(mod);
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        return installed;
    }

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public List<String> getMixins() {
        return null;
    }

    @Override
    public void acceptTargets(Set<String> own, Set<String> other) {
    }

    @Override
    public void preApply(String target, ClassNode node, String mixin, IMixinInfo info) {
    }

    @Override
    public void postApply(String target, ClassNode node, String mixin, IMixinInfo info) {
    }
}
