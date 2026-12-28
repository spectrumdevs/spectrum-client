/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.util.placement;

import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlacementPredictionsTest {
    private final PlacementPredictions predictions = new PlacementPredictions();
    private final BlockPos first = BlockPos.ZERO.east();
    private final BlockPos second = first.east();

    @Test
    void pendingBlocksRemainUsableUntilTheServerReportsMissingSupport() {
        predictions.placed(first, BlockPos.ZERO);
        predictions.placed(second, first);
        assertTrue(predictions.usable(second));

        predictions.update(first, true, false);
        assertFalse(predictions.usable(first));
        assertFalse(predictions.usable(second));
        assertTrue(predictions.usable(BlockPos.ZERO));
    }

    @Test
    void repairTrackingDistinguishesARejectedPlacementFromALaterBreak() {
        predictions.placed(first, BlockPos.ZERO);
        predictions.placed(second, first);
        final boolean[] rejected = new boolean[2];
        predictions.onRejected(first, () -> rejected[0] = true);
        predictions.onRejected(second, () -> rejected[1] = true);
        predictions.update(first, false, true);
        predictions.update(first, true, false);
        predictions.update(second, true, false);
        assertFalse(rejected[0]);
        assertFalse(rejected[1]);
        predictions.update(second, true, true);
        assertTrue(rejected[1]);
    }

    @Test
    void retryingTheSameCellCannotReviveAnOldChain() {
        predictions.placed(first, BlockPos.ZERO);
        predictions.placed(second, first);
        predictions.update(first, true, true);
        predictions.placed(first, BlockPos.ZERO);
        assertTrue(predictions.usable(first));
        assertFalse(predictions.usable(second));

        predictions.update(second, false, true);
        assertTrue(predictions.usable(second));
    }

    @Test
    void reconciledBlocksAndOtherWorldsDoNotInheritRejections() {
        predictions.placed(first, BlockPos.ZERO);
        predictions.placed(second, first);
        predictions.update(first, false, true);
        predictions.update(first, true, false);
        assertTrue(predictions.usable(second));

        predictions.update(second, true, false);
        assertFalse(predictions.usable(second));
        predictions.clear();
        assertTrue(predictions.usable(second));
    }
}
