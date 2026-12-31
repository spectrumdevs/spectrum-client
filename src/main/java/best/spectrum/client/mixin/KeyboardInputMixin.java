/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.mixin;

import best.spectrum.client.module.impl.movement.modules.Speed;
import best.spectrum.client.module.impl.player.modules.InvMove;
import best.spectrum.client.module.impl.player.modules.Safewalk;
import best.spectrum.client.module.impl.player.modules.automlg.AutoMLG;
import best.spectrum.client.util.rotation.RotationManager;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.client.player.KeyboardInput;
import net.minecraft.world.entity.player.Input;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(KeyboardInput.class)
abstract class KeyboardInputMixin {
    // Change the key snapshot before vanilla derives both sprint eligibility and the movement vector from it.
    @ModifyExpressionValue(method = "tick", at = @At(value = "NEW", target = "Lnet/minecraft/world/entity/player/Input;"))
    private Input spectrum$movementInput(Input input) {
        final KeyboardInput source = (KeyboardInput) (Object) this;
        final Input guiInput = InvMove.movementInput(source, input);
        final Input movement = Safewalk.movementInput(source, guiInput);
        final Input sprint = Speed.movementInput(source, movement);
        final Input corrected = RotationManager.getInstance().movementInput(source, sprint);
        return AutoMLG.movementInput(source, corrected);
    }
}
