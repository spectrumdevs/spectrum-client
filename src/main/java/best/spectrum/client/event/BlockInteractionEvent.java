/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.event;

import net.minecraft.client.Minecraft;

/** Cancelling use skips the block while still allowing vanilla item use. */
public final class BlockInteractionEvent implements ICancellable {
    public enum Action {
        START_DESTROY, CONTINUE_DESTROY, USE
    }

    private final Minecraft minecraft;
    private final Action action;
    private boolean cancelled;

    public BlockInteractionEvent(Minecraft minecraft, Action action) {
        this.minecraft = minecraft;
        this.action = action;
    }

    public Minecraft minecraft() {
        return minecraft;
    }

    public Action action() {
        return action;
    }

    @Override
    public void cancel() {
        cancelled = true;
    }

    @Override
    public boolean isCancelled() {
        return cancelled;
    }
}
