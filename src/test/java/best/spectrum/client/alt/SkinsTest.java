/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.alt;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class SkinsTest {
    @TempDir
    Path directory;

    @Test
    void detectsOnlyValidPngFilesAndRechecksBeforeUpload() throws IOException {
        final Path skin = directory.resolve("Modern.png");
        ImageIO.write(new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB), "png", skin.toFile());
        ImageIO.write(new BufferedImage(64, 32, BufferedImage.TYPE_INT_ARGB), "png", directory.resolve("Legacy.PNG").toFile());
        ImageIO.write(new BufferedImage(128, 128, BufferedImage.TYPE_INT_ARGB), "png", directory.resolve("bad.png").toFile());
        ImageIO.write(new BufferedImage(64, 64, BufferedImage.TYPE_INT_RGB), "jpg", directory.resolve("fake.png").toFile());
        Files.write(directory.resolve("huge.png"), new byte[1024 * 1024 + 1]);

        assertEquals(List.of("Legacy.PNG", "Modern.png"), Skins.detect(directory));
        assertArrayEquals(Files.readAllBytes(skin), Skins.read(directory, "Modern.png"));
        Files.writeString(skin, "incomplete");
        assertThrows(IOException.class, () -> Skins.read(directory, "Modern.png"));
        assertThrows(IOException.class, () -> Skins.read(directory, "../Legacy.PNG"));
    }
}
