/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.util.render.font;

import java.awt.AWTError;
import java.awt.GraphicsEnvironment;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.TreeSet;

public final class SystemFonts {
    public static final String BUNDLED = "IBM Plex Mono (Bundled)";

    private SystemFonts() {
    }

    public static List<String> families() {
        return Catalog.FAMILIES;
    }

    static boolean available(String family) {
        return family != null && !BUNDLED.equalsIgnoreCase(family)
                && families().stream().anyMatch(family::equalsIgnoreCase);
    }

    static FontFace open(String family, FontRenderer.Weight weight) {
        return available(family) ? Desktop.open(family, weight) : null;
    }

    private static final class Catalog {
        private static final List<String> FAMILIES = ModuleLayer.boot().findModule("java.desktop").isPresent()
                ? Desktop.discover() : List.of(BUNDLED);
    }

    private static final class Desktop {
        private static List<String> discover() {
            final TreeSet<String> installed = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
            try {
                Collections.addAll(installed,
                        GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames(Locale.ENGLISH));
            } catch (AWTError | InternalError | LinkageError | RuntimeException unavailable) {
                return List.of(BUNDLED);
            }

            installed.remove(BUNDLED);
            final List<String> families = new ArrayList<>(installed.size() + 1);
            families.add(BUNDLED);
            families.addAll(installed);
            return List.copyOf(families);
        }

        private static FontFace open(String family, FontRenderer.Weight weight) {
            try {
                return new SystemFontFace(family, weight);
            } catch (AWTError | InternalError | LinkageError | RuntimeException unavailable) {
                return null;
            }
        }
    }
}
