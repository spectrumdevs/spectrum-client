/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module.impl.misc.modules.breaker;

import best.spectrum.client.event.EventPhase;
import best.spectrum.client.event.PlacementRequestEvent;
import best.spectrum.client.event.PlacementRequestEvent.Turn;
import best.spectrum.client.event.PostHotbarInputEvent;
import best.spectrum.client.event.RotationRequestEvent;
import best.spectrum.client.event.Subscribe;
import best.spectrum.client.event.TeleportEvent;
import best.spectrum.client.event.TickEvent;
import best.spectrum.client.event.WorldChangeEvent;
import best.spectrum.client.event.WorldRenderEvent;
import best.spectrum.client.module.Module;
import best.spectrum.client.module.setting.BooleanSetting;
import best.spectrum.client.module.setting.ColorSetting;
import best.spectrum.client.module.setting.EnumMultiSelectSetting;
import best.spectrum.client.module.setting.EnumSetting;
import best.spectrum.client.module.setting.IntSetting;
import best.spectrum.client.module.setting.SettingGroup;
import best.spectrum.client.util.color.Rgba;
import best.spectrum.client.util.inventory.HotbarManager;
import best.spectrum.client.util.mining.BreakManager;
import best.spectrum.client.util.mining.MiningTools;
import best.spectrum.client.util.placement.Placement;
import best.spectrum.client.util.placement.PlacementManager;
import best.spectrum.client.util.placement.PlacementManager.Aim;
import best.spectrum.client.util.placement.PlacementManager.Result;
import best.spectrum.client.util.render.BreakRenderer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Set;

public final class Breaker extends Module {
    enum Mode { LEGIT, NUKE }
    enum Target { BEDS }

    private final EnumSetting<Mode> mode = EnumSetting.builder("mode", Mode.class)
            .description("Mine through the cheapest defense or target the bed directly")
            .defaultValue(Mode.LEGIT).onChange(this::reset).build();
    private final EnumMultiSelectSetting<Target> targets = EnumMultiSelectSetting.builder("targets", Target.class)
            .description("Blocks to break within reach")
            .defaultValue(Set.of(Target.BEDS)).onChange(this::reset).build();
    private final BooleanSetting doubleMine = BooleanSetting.builder("double-mine")
            .description("Start mining the next block before the current block breaks")
            .defaultValue(false).visibleWhen(() -> mode.get() == Mode.LEGIT).onChange(this::reset).build();
    private final BooleanSetting sameToolOnly = BooleanSetting.builder("same-tool-only")
            .description("Only pair blocks that use the same tool, even when mining by hand")
            .defaultValue(true).visibleWhen(() -> doubleMine.isVisible() && doubleMine.get())
            .onChange(this::reset).build();
    private final BooleanSetting breakRaycast = BooleanSetting.builder("break-raycast")
            .displayName("Raycast")
            .description("Require a clear line of sight when a block breaks")
            .defaultValue(false).onChange(this::reset).build();
    private final BooleanSetting teams = BooleanSetting.builder("teams")
            .description("Skip your team's bed and its defense")
            .defaultValue(true).onChange(this::reset).build();
    private final BooleanSetting preferAura = BooleanSetting.builder("prefer-aura")
            .description("Pause breaking while Aura has a target")
            .defaultValue(false).build();
    private final BooleanSetting movementFix = BooleanSetting.builder("movement-fix")
            .description("Keep movement relative to your camera while aiming")
            .defaultValue(true).build();

    private final BooleanSetting blockIn = BooleanSetting.builder("block-in")
            .displayName("Block-In")
            .description("Build and repair walls and a roof while breaking a bed")
            .defaultValue(false).onChange(this::reset).build();
    private final BooleanSetting cornerOnly = BooleanSetting.builder("corner-only")
            .description("Only start when pressed into a corner of the bed defense")
            .defaultValue(true).visibleWhen(blockIn::get).onChange(this::reset).build();
    private final IntSetting placeDelay = IntSetting.builder("place-delay")
            .description("Extra ticks between placements, repairs take priority")
            .defaultValue(0).bounds(0, 20).step(1).unit(" ticks").visibleWhen(blockIn::get).build();
    private final BooleanSetting placeRaycast = BooleanSetting.builder("raycast")
            .description("Require a clear line of sight to the supporting face")
            .defaultValue(true).visibleWhen(blockIn::get).onChange(this::reset).build();

    private final BooleanSetting indicator = BooleanSetting.builder("breaking-indicator")
            .description("Outline the current block and show its breaking progress")
            .defaultValue(true).build();
    private final ColorSetting outlineColor = ColorSetting.builder("outline-color")
            .description("Outline of the block being mined")
            .defaultValue(Rgba.fromArgb(0xe64ad7ff)).visibleWhen(indicator::get).build();
    private final ColorSetting progressColor = ColorSetting.builder("progress-color")
            .description("Growing cube inside the current block")
            .defaultValue(Rgba.fromArgb(0x594ad7ff)).visibleWhen(indicator::get).build();
    private final BooleanSetting showPath = BooleanSetting.builder("show-path")
            .description("Show the remaining blocks along the planned route")
            .defaultValue(false).visibleWhen(() -> mode.get() == Mode.LEGIT).build();
    private final ColorSetting pathColor = ColorSetting.builder("path-color")
            .description("Outlines and arrows along the planned route")
            .defaultValue(Rgba.fromArgb(0xb4ffb454))
            .visibleWhen(() -> mode.get() == Mode.LEGIT && showPath.get()).build();

    private final BreakManager breaks = BreakManager.getInstance();
    private final PlacementManager placements = PlacementManager.getInstance();
    private final BlockInPlanner enclosure = new BlockInPlanner();
    private final BreakRenderer renderer = new BreakRenderer();
    private final BreakRenderer secondaryRenderer = new BreakRenderer();
    private List<BlockPos> path = List.of();
    private @Nullable Placement placement;
    private int selectedSlot;
    private int nextPlace;
    private int deferred;

    public Breaker() {
        super("Breaker", "Break nearby beds and their defenses");
        addSettings(mode, targets, doubleMine, sameToolOnly, breakRaycast, teams, preferAura, movementFix);
        addGroup(SettingGroup.builder("block-in").add(blockIn).add(cornerOnly).add(placeDelay).add(placeRaycast).build());
        addRenderSettings(indicator, outlineColor, progressColor, showPath, pathColor);
    }

    @Subscribe(phase = EventPhase.LATE)
    private void onPlacement(PlacementRequestEvent event) {
        final Minecraft client = Minecraft.getInstance();
        final LocalPlayer player = event.player();
        final Placement previous = placement;
        path = List.of();
        placement = null;
        if (!targets.get().contains(Target.BEDS) || !breaks.available(client)) return;
        final BedTeam team = teams.get() ? BedTeam.of(player) : BedTeam.NONE;
        path = BreakPlanner.plan(player, mode.get() == Mode.NUKE, team, breakRaycast.get(),
                pos -> MiningTools.breakTicks(player, pos));
        if (!blockIn.get()) return;
        if (path.isEmpty()) {
            enclosure.reset();
            return;
        }
        if (event.winner() != null || !player.onGround() || !PlacementManager.canUse(client, player)) return;
        placement = enclosure.plan(player, path.getLast(), cornerOnly.get(), placeRaycast.get());
        if (placement == null) return;

        if (previous == null || !previous.target().equals(placement.target())) {
            deferred = 0;
        }
        if (breaks.target(this) != null) {
            breaks.release(this);
        }
        selectedSlot = player.getInventory().getSelectedSlot();
        final Turn turn = new Turn(Aim.SILENT, priority(), movementFix.get(), 360, 0);
        event.request(new PlacementRequestEvent.Request(this, placement, player.blockInteractionRange(),
                HotbarManager.Mode.SILENT, true, turn, null));
    }

    @Subscribe
    private void onRotation(RotationRequestEvent event) {
        if (placement != null || path.isEmpty()) return;
        final BlockPos first = path.getFirst();
        BlockPos second = null;
        if (doubleMine.get() && path.size() > 1
                && (!sameToolOnly.get() || MiningTools.sameTool(event.player(), first, path.get(1)))) {
            second = path.get(1);
        }
        breaks.request(event, this, first, priority(), movementFix.get(), breakRaycast.get(), second);
    }

    private int priority() {
        return preferAura.get() ? -1 : 1;
    }

    @Subscribe
    private void onInput(PostHotbarInputEvent event) {
        final Minecraft client = event.minecraft();
        final LocalPlayer player = client.player;
        if (placement == null || !placements.controls(this) || !breaks.available(client)
                || player.getInventory().getSelectedSlot() != selectedSlot) return;
        if (player.tickCount < nextPlace && !enclosure.repairing(placement.target())) return;
        final BlockPos target = placement.target();
        final Result result = placements.place(this, client, placeRaycast.get());
        if (result != Result.DEFERRED) {
            nextPlace = player.tickCount + placeDelay.get() + 1;
        } else if (++deferred < 3) {
            return;
        }
        // A blocked face or rejected placement must not stall mining indefinitely.
        enclosure.finish(target, result == Result.SUCCESS);
        if (result == Result.SUCCESS) {
            // A rejected prediction was never part of our wall.
            placements.onRejected(target, () -> enclosure.forget(target));
        }
    }

    @Subscribe
    private void onTick(TickEvent.Post event) {
        final BlockPos pos = breaks.target(this);
        if (pos == null) {
            renderer.reset();
        } else {
            if (breaks.progress() >= 1) {
                enclosure.forget(pos);
            }
            renderer.update(pos, breaks.progress());
        }
        final BlockPos second = breaks.secondaryTarget(this);
        if (second == null) {
            secondaryRenderer.reset();
        } else {
            secondaryRenderer.update(second, breaks.secondaryProgress());
        }
    }

    @Subscribe
    private void onRender(WorldRenderEvent event) {
        if (breaks.target(this) == null) return;
        if (indicator.get()) {
            renderer.render(event, progressColor.get().argb(), outlineColor.get().argb());
            secondaryRenderer.render(event, progressColor.get().argb(), outlineColor.get().argb());
        }
        if (mode.get() == Mode.LEGIT && showPath.get()) {
            BreakRenderer.renderPath(event, path, pathColor.get().argb());
        }
    }

    @Subscribe
    private void onTeleport(TeleportEvent event) {
        reset();
    }

    @Subscribe
    private void onWorldChange(WorldChangeEvent event) {
        reset();
    }

    @Override
    protected void onDisable() {
        reset();
    }

    private void reset() {
        breaks.release(this);
        placements.release(this);
        enclosure.reset();
        placement = null;
        nextPlace = 0;
        deferred = 0;
        path = List.of();
        renderer.reset();
        secondaryRenderer.reset();
    }
}
