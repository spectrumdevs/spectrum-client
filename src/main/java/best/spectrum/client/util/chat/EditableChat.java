/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.util.chat;

import net.minecraft.network.chat.Component;

/** Each update moves the keyed message to the bottom of chat. Use a distinct key type for each feature. */
public interface EditableChat {
    void spectrum$putMessage(Object key, Component contents);
}
