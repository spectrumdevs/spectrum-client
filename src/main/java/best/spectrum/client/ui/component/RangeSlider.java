/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.ui.component;

import best.spectrum.client.module.setting.NumericRange;
import best.spectrum.client.module.setting.RangeSetting;

final class RangeSlider extends SliderControl<Double> {
    private final RangeSetting range;

    RangeSlider(RangeSetting range) {
        super(range, new NumericScale<>(range.min(), range.max(), range.slider()), true, false);
        this.range = range;
    }

    @Override
    protected Double read(Endpoint endpoint) {
        return endpoint == Endpoint.LOWER ? range.get().min() : range.get().max();
    }

    @Override
    protected void write(Endpoint endpoint, Double value) {
        NumericRange current = range.get();
        setValue(range, endpoint == Endpoint.LOWER
                ? new NumericRange(value, current.max()) : new NumericRange(current.min(), value));
    }
}
