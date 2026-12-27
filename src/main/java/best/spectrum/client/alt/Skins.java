/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.alt;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.MemoryCacheImageInputStream;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

public final class Skins {
    private static final int MAX_BYTES = 1024 * 1024;

    private Skins() {
    }

    public static List<String> detect(Path directory) throws IOException {
        Files.createDirectories(directory);
        final List<String> skins = new ArrayList<>();
        try (final Stream<Path> files = Files.list(directory)) {
            for (final Path path : files.toList()) {
                final String name = path.getFileName().toString();
                try {
                    read(directory, name);
                    skins.add(name);
                } catch (IOException | IllegalArgumentException ignored) {
                    // Ignore incomplete or unreadable files while the player copies skins.
                }
            }
        }
        skins.sort(String.CASE_INSENSITIVE_ORDER.thenComparing(Comparator.naturalOrder()));
        return skins;
    }

    static byte[] read(Path directory, String name) throws IOException {
        final Path path = directory.resolve(name);
        if (!name.toLowerCase(Locale.ROOT).endsWith(".png") || name.contains("/") || name.contains("\\")
                || !directory.equals(path.getParent()) || Files.isSymbolicLink(directory)
                || !Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
            throw new MinecraftAuth.Failure("Select a PNG in the skins folder.");
        }
        final byte[] bytes;
        try (final InputStream file = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS)) {
            bytes = file.readNBytes(MAX_BYTES + 1);
        }
        if (bytes.length > MAX_BYTES) {
            throw new MinecraftAuth.Failure("Choose a skin no larger than 1 MiB.");
        }
        try (final MemoryCacheImageInputStream input = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
            final Iterator<ImageReader> readers = ImageIO.getImageReaders(input);
            if (readers.hasNext()) {
                final ImageReader reader = readers.next();
                try {
                    reader.setInput(input);
                    if ("png".equalsIgnoreCase(reader.getFormatName()) && reader.getWidth(0) == 64
                            && (reader.getHeight(0) == 64 || reader.getHeight(0) == 32)) {
                        reader.read(0);
                        return bytes;
                    }
                } finally {
                    reader.dispose();
                }
            }
        }
        throw new MinecraftAuth.Failure("Choose a 64×64 or 64×32 PNG skin.");
    }
}
