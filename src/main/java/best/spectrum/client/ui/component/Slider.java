/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.ui.component;

import best.spectrum.client.module.setting.NumberSetting;

final class Slider<T extends Number & Comparable<T>> extends SliderControl<T> {
    private final NumberSetting<T> number;

    Slider(NumberSetting<T> number) {
        super(number, new NumericScale<>(number.min(), number.max(), number.slider()), false, number.min() instanceof Long);
        this.number = number;
    }

    @Override
    protected T read(Endpoint endpoint) {
        return number.get();
    }

    @Override
    protected void write(Endpoint endpoint, T value) {
        setValue(number, value);
    }
}
