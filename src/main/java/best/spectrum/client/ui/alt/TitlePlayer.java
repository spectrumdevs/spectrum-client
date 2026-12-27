/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.ui.alt;

import net.minecraft.SharedConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.social.EntityPortraitWidget;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.util.ARGB;
import net.minecraft.util.Util;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.player.PlayerSkin;

import java.util.function.Supplier;

public final class TitlePlayer {
    private final Minecraft client;
    private final AvatarRenderState state = new AvatarRenderState();
    private final Supplier<PlayerSkin> skin;
    private final long startTime = Util.getMillis();

    public TitlePlayer(Minecraft client) {
        this.client = client;
        skin = client.getSkinManager().createLookup(client.getGameProfile(), true);
        final EntityDimensions dimensions = EntityTypes.PLAYER.getDimensions();
        state.boundingBoxWidth = dimensions.width();
        state.boundingBoxHeight = dimensions.height();
        state.eyeHeight = dimensions.eyeHeight();
    }

    public void extract(GuiGraphicsExtractor graphics, int centerX, int top, int width, float alpha) {
        state.skin = skin.get();
        state.ageInTicks = (Util.getMillis() - startTime) / (float) SharedConstants.MILLIS_PER_TICK;
        // The inventory projection leaves nine pixels above a level head at this scale.
        EntityPortraitWidget.extractEntityInInventoryFollowsMouse(graphics,
                centerX - 35, top - 9, centerX + 35, top + 91, 45, 0.0625f, 0.025f, state);

        final Font font = client.font;
        final String name = client.getUser().getName();
        final int textWidth = font.width(name);
        final float scale = Math.min(1, (float) width / (textWidth + 2));
        final int x = -textWidth / 2;
        graphics.pose().pushMatrix();
        graphics.pose().translate(centerX, top - 15).scale(scale);
        graphics.fill(x - 1, -1, x + textWidth + 1, font.lineHeight, client.options.getBackgroundColor(0.25f));
        graphics.text(font, name, x, 0, ARGB.white(alpha), false);
        graphics.pose().popMatrix();
    }
}
