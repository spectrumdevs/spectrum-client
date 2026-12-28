/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.util.placement;

import net.minecraft.core.BlockPos;
import org.jspecify.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;

/** Tracks supports only until vanilla reconciles the corresponding local predictions. */
final class PlacementPredictions {
    private final Map<BlockPos, Prediction> pending = new HashMap<>();

    private static final class Prediction {
        private @Nullable Prediction support;
        private @Nullable Runnable onRejected;
        private boolean rejected;

        private Prediction(@Nullable Prediction support) {
            this.support = support;
        }
    }

    void placed(BlockPos target, BlockPos support) {
        pending.put(target.immutable(), new Prediction(pending.get(support)));
    }

    void onRejected(BlockPos target, Runnable action) {
        final Prediction block = pending.get(target);
        if (block != null) {
            block.onRejected = action;
        }
    }

    boolean usable(BlockPos support) {
        for (Prediction block = pending.get(support); block != null; block = block.support) {
            if (block.rejected) return false;
        }
        return true;
    }

    void update(BlockPos pos, boolean replaceable, boolean reconciled) {
        // A server update can arrive while the client still renders the predicted block.
        final Prediction block = reconciled ? pending.remove(pos) : pending.get(pos);
        if (block == null) return;
        block.rejected = replaceable;
        // Descendants retain this particular prediction even if the same cell is retried.
        if (reconciled) {
            block.support = null;
            if (replaceable && block.onRejected != null) {
                block.onRejected.run();
            }
            block.onRejected = null;
        }
    }

    void clear() {
        pending.clear();
    }
}
