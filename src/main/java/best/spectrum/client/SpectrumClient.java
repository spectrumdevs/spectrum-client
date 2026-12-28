/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client;

import best.spectrum.client.command.CommandManager;
import best.spectrum.client.config.ConfigManager;
import best.spectrum.client.event.EventManager;
import best.spectrum.client.util.mining.BreakManager;
import best.spectrum.client.util.placement.PlacementManager;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class SpectrumClient implements ClientModInitializer {
    public static final String MOD_ID = "spectrum";
    public static final String CAPITALIZED_MOD_ID = Character.toUpperCase(MOD_ID.charAt(0)) + MOD_ID.substring(1);
    private static final String MOD_VERSION = FabricLoader.getInstance()
            .getModContainer(SpectrumClient.MOD_ID).orElseThrow().getMetadata().getVersion().getFriendlyString();
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    public static String windowTitle() {
        return CAPITALIZED_MOD_ID + " " + MOD_VERSION;
    }

    @Override
    public void onInitializeClient() {
        final long startTimeMillis = System.currentTimeMillis();
        EventManager.getInstance().register(PlacementManager.getInstance());
        EventManager.getInstance().register(BreakManager.getInstance());
        ConfigManager.init();
        CommandManager.init();
        LOGGER.info("{} Client {} initialized in {}ms.",
                CAPITALIZED_MOD_ID,
                MOD_VERSION,
                System.currentTimeMillis() - startTimeMillis
        );
    }
}
