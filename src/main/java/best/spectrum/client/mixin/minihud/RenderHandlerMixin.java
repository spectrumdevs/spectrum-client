/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.mixin.minihud;

import best.spectrum.client.compat.HudHook;
import best.spectrum.client.compat.HudIntegrations;
import best.spectrum.client.compat.minihud.MiniHudCapture;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import fi.dy.masa.malilib.config.HudAlignment;
import fi.dy.masa.malilib.render.GuiContext;
import fi.dy.masa.minihud.config.InfoToggle;
import net.minecraft.client.Minecraft;
import net.minecraft.util.profiling.ProfilerFiller;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

@Pseudo
@Mixin(targets = "fi.dy.masa.minihud.event.RenderHandler", remap = false)
abstract class RenderHandlerMixin implements HudHook {
    @Shadow @Final private Minecraft mc;
    @Shadow @Final private List<?> lineWrappers;

    @Unique private final MiniHudCapture spectrum$capture = new MiniHudCapture();

    @Inject(method = "onExtractGuiOverlayPost", at = @At("HEAD"))
    private void spectrum$beginCapture(GuiContext context, float tickDelta, ProfilerFiller profiler,
                                       CallbackInfo callback) {
        spectrum$capture.begin(mc);
    }

    @ModifyExpressionValue(method = "onExtractGuiOverlayPost", at = @At(value = "FIELD",
            target = "Lfi/dy/masa/minihud/event/RenderHandler;infoUpdateTime:J", opcode = Opcodes.GETFIELD))
    private long spectrum$refreshOnAdoption(long lastUpdate) {
        return spectrum$capture.lastUpdate(lastUpdate);
    }

    @ModifyExpressionValue(method = "onExtractGuiOverlayPost", at = @At(value = "INVOKE",
            target = "Lfi/dy/masa/minihud/data/DebugDataManager;shouldShowDebugHudFix()Z"))
    private boolean spectrum$debugVisibility(boolean original) {
        return spectrum$capture.ownsText() ? spectrum$capture.canCapture() : original;
    }

    @ModifyExpressionValue(method = "onExtractGuiOverlayPost", at = {
            @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/Hud;isHidden()Z"),
            @At(value = "INVOKE", target = "Lfi/dy/masa/minihud/event/RenderHandler;checkScreenWhiteList()Z")
    }, require = 2)
    private boolean spectrum$screenVisibility(boolean original) {
        return !spectrum$capture.canCapture() && original;
    }

    @Inject(method = "updateLines", at = @At("HEAD"))
    private void spectrum$startRows(CallbackInfo callback) {
        spectrum$capture.startRows();
    }

    @Inject(method = "addLine(Lfi/dy/masa/minihud/config/InfoToggle;)V", at = @At("HEAD"))
    private void spectrum$trackType(InfoToggle type, CallbackInfo callback) {
        spectrum$capture.startLine(type);
    }

    @Inject(method = "addLine(Ljava/lang/String;)V", at = @At("TAIL"))
    private void spectrum$trackRow(String text, CallbackInfo callback) {
        spectrum$capture.trackRow(lineWrappers);
    }

    @Inject(method = "updateLines", at = @At("RETURN"))
    private void spectrum$finishRows(CallbackInfo callback) {
        spectrum$capture.finishRows(lineWrappers);
    }

    @WrapOperation(method = "onExtractGuiOverlayPost", at = @At(value = "INVOKE",
            target = "Lfi/dy/masa/malilib/render/RenderUtils;renderText(Lfi/dy/masa/malilib/render/GuiContext;IIDIILfi/dy/masa/malilib/config/HudAlignment;ZZZLjava/util/List;)I"))
    private int spectrum$captureText(GuiContext context, int x, int y, double scale, int color, int background,
                                     HudAlignment alignment, boolean useBackground, boolean shadow,
                                     boolean shiftForPotions, List<String> lines, Operation<Integer> original) {
        if (!spectrum$capture.ownsText()) {
            return original.call(context, x, y, scale, color, background, alignment,
                    useBackground, shadow, shiftForPotions, lines);
        }
        spectrum$capture.capture(lines, color, background, alignment, useBackground, shadow, context.lineHeight());
        return 0;
    }

    @Inject(method = "getSubtitleOffset", at = @At("HEAD"), cancellable = true)
    private void spectrum$skipNativeOffset(CallbackInfoReturnable<Integer> callback) {
        if (HudIntegrations.adopted("minihud")) {
            callback.setReturnValue(0);
        }
    }
}
