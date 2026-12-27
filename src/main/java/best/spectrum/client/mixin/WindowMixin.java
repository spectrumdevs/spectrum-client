/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.mixin;

import best.spectrum.client.SpectrumClient;
import best.spectrum.client.module.ModuleManager;
import best.spectrum.client.ui.clickgui.screen.ClickGuiController;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.platform.IconSet;
import com.mojang.blaze3d.platform.Window;
import java.io.InputStream;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.server.packs.PackMetadataResources;
import net.minecraft.server.packs.resources.IoSupplier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Window.class)
abstract class WindowMixin {
    @WrapOperation(
            method = "setIcon(Lnet/minecraft/server/packs/PackMetadataResources;Lcom/mojang/blaze3d/platform/IconSet;)V",
            at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/platform/IconSet;getStandardIcons"
                    + "(Lnet/minecraft/server/packs/PackMetadataResources;)Ljava/util/List;")
    )
    private List<IoSupplier<InputStream>> spectrum$loadWindowIcons(IconSet iconSet, PackMetadataResources resources,
                                                                  Operation<List<IoSupplier<InputStream>>> original) {
        final List<IoSupplier<InputStream>> icons = new ArrayList<>();
        for (final int size : new int[] {256, 128, 48, 32, 16}) {
            final URL icon = SpectrumClient.class.getResource("/assets/spectrum/window/icon_" + size + ".png");
            if (icon == null) return original.call(iconSet, resources);
            icons.add(icon::openStream);
        }
        return icons;
    }

    @Inject(method = "onFocus", at = @At("RETURN"))
    private void spectrum$clearClickGuiFocus(boolean focused, CallbackInfo callback) {
        if (!focused) {
            ModuleManager.onInputLost();
            ClickGuiController.focusLost();
        }
    }
}
