/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module.impl.misc.modules.disabler;

import com.viaversion.viafabricplus.ViaFabricPlus;
import com.viaversion.viaversion.api.protocol.version.ProtocolVersion;
import com.viaversion.viaversion.api.protocol.version.VersionType;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.network.Connection;

public final class ViaProtocol {
    private static final int FIRST_SUPPORTED = 107; // Minecraft 1.9
    private static final int LAST_SUPPORTED = 767; // Minecraft 1.21.1
    private static final int UNKNOWN = -1;
    private static final boolean PRESENT = FabricLoader.getInstance().isModLoaded("viafabricplus");

    private ViaProtocol() {
    }

    public static int targetProtocol(Connection connection) {
        if (!PRESENT) {
            return UNKNOWN;
        }
        try {
            ProtocolVersion version = ViaFabricPlus.api().protocolTranslation().targetVersion(connection);
            if (version == null || !version.isKnown() || version.getVersionType() != VersionType.RELEASE) {
                return UNKNOWN;
            }
            return version.getVersion();
        } catch (RuntimeException | LinkageError ignored) {
            return UNKNOWN;
        }
    }

    public static boolean isSupported(int protocol) {
        return protocol >= FIRST_SUPPORTED && protocol <= LAST_SUPPORTED;
    }
}
