/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.mixin;

import best.spectrum.client.SpectrumClient;
import best.spectrum.client.config.ConfigManager;
import best.spectrum.client.event.BlockInteractionEvent;
import best.spectrum.client.event.BlockInteractionEvent.Action;
import best.spectrum.client.event.ClientTickEndEvent;
import best.spectrum.client.event.EventManager;
import best.spectrum.client.event.PostHotbarInputEvent;
import best.spectrum.client.event.TickEvent;
import best.spectrum.client.event.WorldChangeEvent;
import best.spectrum.client.module.ModuleManager;
import best.spectrum.client.module.impl.combat.modules.Criticals;
import best.spectrum.client.module.impl.combat.modules.aura.Aura;
import best.spectrum.client.module.impl.player.modules.AutoTool;
import best.spectrum.client.module.impl.player.modules.FastPlace;
import best.spectrum.client.module.input.BindCapture;
import best.spectrum.client.ui.clickgui.screen.ClickGuiController;
import best.spectrum.client.util.mining.BreakManager;
import best.spectrum.client.util.rotation.RotationManager;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.Packet;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import org.jspecify.annotations.Nullable;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.function.BooleanSupplier;

@Mixin(Minecraft.class)
public abstract class MinecraftMixin {
    @Shadow private long clientTickCount;
    @Shadow protected int missTime;
    @Shadow protected abstract boolean startAttack();
    @Unique private boolean spectrum$handledInput;
    @Unique private boolean spectrum$moduleAttack;

    @Inject(method = "createTitle", at = @At("HEAD"), cancellable = true)
    private void spectrum$setWindowTitle(CallbackInfoReturnable<String> callback) {
        callback.setReturnValue(SpectrumClient.windowTitle());
    }

    @Inject(method = "tick", at = @At("HEAD"))
    private void spectrum$preTick(CallbackInfo callback) {
        spectrum$handledInput = false;
        final Minecraft minecraft = (Minecraft) (Object) this;
        ClickGuiController.update(minecraft);
        EventManager.getInstance().post(new TickEvent.Pre(minecraft));
    }

    @Inject(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Minecraft;pick(F)V"))
    private void spectrum$resolveRotations(CallbackInfo callback) {
        RotationManager.getInstance().update((Minecraft) (Object) this);
    }

    // The second isUsingItem check belongs to repeated use, after vanilla has consumed clicks.
    @Inject(method = "handleKeybinds", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/player/LocalPlayer;isUsingItem()Z", ordinal = 0))
    private void spectrum$inputAfterHotbar(CallbackInfo callback) {
        spectrum$postHotbarInput();
    }

    @Inject(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/GameRenderer;tick()V"))
    private void spectrum$screenInput(CallbackInfo callback) {
        final Minecraft minecraft = (Minecraft) (Object) this;
        if (minecraft.gui.screen() != null) {
            spectrum$postHotbarInput();
        }
    }

    @Unique
    private void spectrum$postHotbarInput() {
        if (spectrum$handledInput) return;
        spectrum$handledInput = true;
        EventManager.getInstance().post(new PostHotbarInputEvent((Minecraft) (Object) this, this::spectrum$attack));
    }

    @Unique
    private void spectrum$attack(EntityHitResult hit) {
        final Minecraft minecraft = (Minecraft) (Object) this;
        final HitResult previous = minecraft.hitResult;
        final int delay = missTime;
        try {
            spectrum$moduleAttack = true;
            minecraft.hitResult = hit;
            // tick sets this sentinel while a screen owns input. Leave normal miss penalties intact.
            if (minecraft.gui.screen() != null && delay == 10000) {
                missTime = 0;
            }
            startAttack();
        } finally {
            spectrum$moduleAttack = false;
            minecraft.hitResult = previous;
            missTime = delay;
        }
    }

    @ModifyExpressionValue(method = "startAttack", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/item/component/AttackRange;isInRange(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/phys/Vec3;)Z"))
    private boolean spectrum$auraReach(boolean inRange) {
        return inRange || Aura.isAttacking();
    }

    // Cancelling in gameMode.attack would still let startAttack swing and send a punch.
    @Inject(method = "startAttack", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/multiplayer/MultiPlayerGameMode;attack(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/entity/Entity;)V"),
            cancellable = true)
    private void spectrum$deferAttack(CallbackInfoReturnable<Boolean> callback) {
        final Criticals criticals = ModuleManager.getInstance().active(Criticals.class).orElse(null);
        if (criticals == null) return;
        final Minecraft minecraft = (Minecraft) (Object) this;
        if (minecraft.hitResult instanceof EntityHitResult hit
                && criticals.deferAttack(minecraft.player, hit.getEntity(), spectrum$moduleAttack)) {
            callback.setReturnValue(false);
        }
    }

    @WrapMethod(method = "startAttack")
    private boolean spectrum$startMining(Operation<Boolean> original) {
        final HitResult hit = ((Minecraft) (Object) this).hitResult;
        if (hit == null || hit.getType() != HitResult.Type.BLOCK) return original.call();
        return spectrum$mine(Action.START_DESTROY, () -> original.call());
    }

    @WrapMethod(method = "continueAttack")
    private void spectrum$continueMining(boolean attacking, Operation<Void> original) {
        final BooleanSupplier mine = () -> spectrum$mine(Action.CONTINUE_DESTROY, () -> {
            original.call(true);
            return true;
        });
        // Use the one held-attack call in handleKeybinds, before vanilla ticks movement.
        final boolean continued = attacking ? mine.getAsBoolean()
                : missTime <= 0 && BreakManager.getInstance().mine((Minecraft) (Object) this, mine);
        if (!continued) {
            original.call(false);
        }
    }

    @Unique
    private boolean spectrum$mine(Action action, BooleanSupplier attack) {
        if (spectrum$cancelBlockInteraction(action)) return false;
        if (BreakManager.getInstance().isMining()) return attack.getAsBoolean();
        final Minecraft minecraft = (Minecraft) (Object) this;
        if (missTime > 0 || minecraft.player.isUsingItem()
                || action == Action.START_DESTROY && minecraft.player.isHandsBusy()) {
            return attack.getAsBoolean();
        }

        // Vanilla checks for a spear before it ever calls the game mode's mining methods.
        final AutoTool tool = ModuleManager.getInstance().active(AutoTool.class).orElse(null);
        return tool == null ? attack.getAsBoolean() : tool.mine(minecraft, action, attack);
    }

    @Unique
    private @Nullable FastPlace spectrum$fastPlace() {
        final LocalPlayer player = ((Minecraft) (Object) this).player;
        return ModuleManager.getInstance().active(FastPlace.class)
                .filter(module -> module.appliesTo(player.getMainHandItem(), player.getOffhandItem()))
                .orElse(null);
    }

    @ModifyExpressionValue(method = "handleKeybinds", at = @At(value = "FIELD",
            target = "Lnet/minecraft/client/Minecraft;rightClickDelay:I", opcode = Opcodes.GETFIELD))
    private int spectrum$heldUseDelay(int delay) {
        final FastPlace fastPlace = spectrum$fastPlace();
        if (fastPlace == null) return delay;
        return fastPlace.ready(clientTickCount) ? 0 : 1;
    }

    // Fresh clicks bypass the held-use check. Gate both paths before vanilla starts its own countdown.
    @Inject(method = "startUseItem", at = @At(value = "FIELD",
            target = "Lnet/minecraft/client/Minecraft;rightClickDelay:I", opcode = Opcodes.PUTFIELD), cancellable = true)
    private void spectrum$limitUse(CallbackInfo callback) {
        final FastPlace fastPlace = spectrum$fastPlace();
        if (fastPlace != null && !fastPlace.tryUse(clientTickCount)) {
            callback.cancel();
        }
    }

    @ModifyExpressionValue(method = "startUseItem", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/phys/HitResult;getType()Lnet/minecraft/world/phys/HitResult$Type;"))
    private HitResult.Type spectrum$skipBlockUse(HitResult.Type type) {
        return type == HitResult.Type.BLOCK && spectrum$cancelBlockInteraction(Action.USE) ? HitResult.Type.MISS : type;
    }

    @Unique
    private boolean spectrum$cancelBlockInteraction(Action action) {
        final BlockInteractionEvent event = new BlockInteractionEvent((Minecraft) (Object) this, action);
        EventManager.getInstance().post(event);
        return event.isCancelled();
    }

    @Inject(method = "tick", at = @At("RETURN"))
    private void spectrum$postTick(CallbackInfo callback) {
        BindCapture.tick((Minecraft) (Object) this);
        EventManager.getInstance().post(new TickEvent.Post((Minecraft) (Object) this));
    }

    @WrapOperation(method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/multiplayer/ClientPacketListener;send(Lnet/minecraft/network/protocol/Packet;)V"))
    private void spectrum$clientTickEnd(ClientPacketListener connection, Packet<?> packet, Operation<Void> original) {
        Minecraft minecraft = (Minecraft) (Object) this;
        if (minecraft.player == null) {
            original.call(connection, packet);
            return;
        }
        ClientTickEndEvent event = new ClientTickEndEvent(minecraft.player);
        EventManager.getInstance().post(event);
        if (!event.isCancelled()) {
            original.call(connection, packet);
        }
    }

    @WrapOperation(
            method = {"setLevel", "disconnect(Lnet/minecraft/client/gui/screens/Screen;ZZ)V", "clearClientLevel"},
            at = @At(
                    value = "FIELD",
                    target = "Lnet/minecraft/client/Minecraft;level:Lnet/minecraft/client/multiplayer/ClientLevel;",
                    opcode = Opcodes.PUTFIELD
            ),
            require = 3
    )
    private void spectrum$changeWorld(Minecraft minecraft, ClientLevel level, Operation<Void> original) {
        ClientLevel previous = minecraft.level;
        original.call(minecraft, level);
        ClientLevel current = minecraft.level;
        if (previous != current) {
            ModuleManager.onInputLost();
            RotationManager.getInstance().reset();
            ClickGuiController.resetBaseGesture();
            EventManager.getInstance().post(new WorldChangeEvent(previous, current));
        }
    }

    @Inject(method = "exitWorldAndClose", at = @At("HEAD"))
    private void spectrum$saveConfig(CallbackInfo callback) {
        ClickGuiController.shutdown();
        ConfigManager.saveOnShutdown();
    }
}
