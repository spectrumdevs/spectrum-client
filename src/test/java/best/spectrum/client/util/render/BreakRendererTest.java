/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.util.render;

import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class BreakRendererTest {
    @Test
    void interpolatesBetweenTicksAndRestartsWhenTheBlockChanges() {
        final BreakRenderer renderer = new BreakRenderer();
        renderer.update(BlockPos.ZERO, 0.25F);
        renderer.update(BlockPos.ZERO, 0.75F);
        assertEquals(0.25F, renderer.progress(0));
        assertEquals(0.5F, renderer.progress(0.5F));
        assertEquals(0.75F, renderer.progress(1));

        renderer.update(BlockPos.ZERO.above(), 1);
        assertEquals(0F, renderer.progress(0));
        assertEquals(1F, renderer.progress(1));
        renderer.reset();
        assertEquals(0F, renderer.progress(1));
    }
}
