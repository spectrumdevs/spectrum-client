/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.util.render.image;

import best.spectrum.client.SpectrumClient;
import net.fabricmc.loader.api.FabricLoader;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

public final class ImageSource {
    public static final int MAX_SOURCE_LENGTH = 4096;

    private static final Pattern WINDOWS_DEVICE = Pattern.compile(
            "(?i)(?:CON|PRN|AUX|NUL|CONIN\\$|CONOUT\\$|CLOCK\\$|(?:COM|LPT)[0-9¹²³]) *(?:\\..*)?");
    private static final Set<String> IMAGE_EXTENSIONS = Set.of("png", "jpg", "jpeg", "jpe", "jfif", "gif");
    private static final LinkOption NO_LINKS = LinkOption.NOFOLLOW_LINKS;

    private ImageSource() {
    }

    static boolean isRemote(String source) {
        return source != null && (source.regionMatches(true, 0, "http:", 0, 5)
                || source.regionMatches(true, 0, "https:", 0, 6));
    }

    static URI remoteUri(String source) throws IOException {
        checkSourceText(source);
        final URI uri = parseUri(source);
        if (!isRemote(source) || uri.getHost() == null || uri.getRawUserInfo() != null
                || uri.getRawFragment() != null || uri.getSchemeSpecificPart().contains("\\")
                || hasControlCharacters(uri.getSchemeSpecificPart())) {
            throw new IOException("Enter an HTTP(S) image URL without credentials or a fragment");
        }

        final String host = uri.getHost();
        final int port = "https".equalsIgnoreCase(uri.getScheme()) ? 443 : 80;
        if (!uri.getRawAuthority().equals(host) && !uri.getRawAuthority().equals(host + ":" + port)) {
            throw new IOException("Image URLs must use the default HTTP(S) port");
        }
        final String ascii = uri.toASCIIString();
        if (ascii.length() > MAX_SOURCE_LENGTH) {
            throw new IOException("Image URL is too long");
        }
        return URI.create(ascii);
    }

    static InputStream openLocal(String source) throws IOException {
        return openLocal(source, FabricLoader.getInstance().getConfigDir());
    }

    static InputStream openLocal(String source, Path configDirectory) throws IOException {
        final Path path = localPath(source);
        final Path config = configDirectory.toAbsolutePath().normalize();
        final Path root = config.resolve(SpectrumClient.MOD_ID).resolve("images");
        if (root.toString().replace('\\', '/').startsWith("//")) {
            throw new IOException("The image directory must be on a local path");
        }
        // Fabric's config directory may be reached through a launcher symlink. Trust that directory only.
        final Path realConfig = config.toRealPath();
        final Path realRoot = realConfig.resolve(config.relativize(root));
        final Path relative = path.startsWith(root) ? root.relativize(path) : path;
        final Path image = realRoot.resolve(relative).normalize();
        if (!image.startsWith(realRoot) || image.equals(realRoot)) {
            throw new IOException("Local images must be inside config/spectrum/images");
        }

        Path current = realConfig;
        for (final Path part : realConfig.relativize(image.getParent())) {
            current = current.resolve(part);
            final BasicFileAttributes attributes = Files.readAttributes(current, BasicFileAttributes.class, NO_LINKS);
            // Windows reports directory junctions as both directories and other file types.
            if (!attributes.isDirectory() || attributes.isOther()) {
                throw new IOException("Local image directories must not contain links or junctions");
            }
        }
        if (!Files.isRegularFile(image, NO_LINKS)) {
            throw new IOException("Expected a regular image file in config/spectrum/images");
        }
        return Files.newInputStream(image, NO_LINKS);
    }

    private static Path localPath(String source) throws IOException {
        checkSourceText(source);
        final boolean isFileUri = source.regionMatches(true, 0, "file:", 0, 5);
        final URI uri = isFileUri ? parseUri(source) : null;
        if (isFileUri && (uri.isOpaque() || uri.getRawAuthority() != null || uri.getRawQuery() != null
                || uri.getRawFragment() != null || uri.getPath().contains("\\"))) {
            throw new IOException("Use a local file URI without an authority, query, or fragment");
        }

        final String name = isFileUri ? uri.getPath() : source.replace('\\', '/');
        checkLocalName(name, isFileUri);
        try {
            if (isFileUri) return Path.of(uri);
            if (name.startsWith("~/")) return Path.of(System.getProperty("user.home")).resolve(name.substring(2));
            return Path.of(name);
        } catch (IllegalArgumentException invalid) {
            throw new IOException("Invalid local image path", invalid);
        }
    }

    private static void checkLocalName(String name, boolean isFileUri) throws IOException {
        if (name.startsWith("//") || name.startsWith("~//") || hasControlCharacters(name)) {
            throw new IOException("Enter a local image path");
        }

        String components = name;
        if (File.separatorChar == '\\') {
            if (isFileUri && components.startsWith("/")) {
                components = components.substring(1);
            }
            if (components.matches("^[a-zA-Z]:/.*")) {
                components = components.substring(3);
            }
        }
        for (final String part : components.split("/")) {
            if (part.equals(".")) continue;
            // Windows ignores trailing dots and spaces and recognizes device aliases even with an extension.
            if (part.endsWith(".") || part.endsWith(" ") || part.indexOf(':') >= 0
                    || WINDOWS_DEVICE.matcher(part).matches()) {
                throw new IOException("Invalid local image path component");
            }
        }
        final int dot = name.lastIndexOf('.');
        if (dot < 0 || !IMAGE_EXTENSIONS.contains(name.substring(dot + 1).toLowerCase(Locale.ROOT))) {
            throw new IOException("Local images must be PNG, JPEG, or GIF files");
        }
    }

    private static void checkSourceText(String source) throws IOException {
        if (source == null || source.isEmpty() || source.length() > MAX_SOURCE_LENGTH || hasControlCharacters(source)) {
            throw new IOException("Invalid image source");
        }
    }

    private static boolean hasControlCharacters(String text) {
        return text.codePoints().anyMatch(value -> switch (Character.getType(value)) {
            case Character.CONTROL, Character.FORMAT, Character.SURROGATE,
                 Character.LINE_SEPARATOR, Character.PARAGRAPH_SEPARATOR -> true;
            default -> false;
        });
    }

    private static URI parseUri(String source) throws IOException {
        try {
            return new URI(source);
        } catch (URISyntaxException invalid) {
            throw new IOException("Invalid image URI", invalid);
        }
    }
}
