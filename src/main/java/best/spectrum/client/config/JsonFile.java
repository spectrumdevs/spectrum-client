/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.config;

import best.spectrum.client.SpectrumClient;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.Strictness;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.Reader;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Map;

record JsonFile(Path path, JsonObject encoded, FileStatus status) {
    private static final Logger LOGGER = LoggerFactory.getLogger(SpectrumClient.MOD_ID);
    private static final Gson GSON = new GsonBuilder()
            .setStrictness(Strictness.STRICT)
            .setPrettyPrinting()
            .serializeNulls()
            .create();

    static JsonFile readForUpdate(Path file) {
        try {
            return new JsonFile(file, read(file), FileStatus.PRESENT);
        } catch (IOException unreadable) {
            if (unreadable instanceof NoSuchFileException && Files.notExists(file, LinkOption.NOFOLLOW_LINKS)) {
                return new JsonFile(file, new JsonObject(), FileStatus.MISSING);
            }
            LOGGER.error("Could not read config from {}", file, unreadable);
            return new JsonFile(file, new JsonObject(), FileStatus.UNREADABLE);
        }
    }

    private static Path backup(Path file) throws IOException {
        requireRegularFile(file);
        final String name = file.getFileName().toString();
        // Leave space for the random digits and suffix when backing up a long profile name.
        final String prefix = name.substring(0, Math.min(name.length(), 230)) + ".";
        final Path backup = Files.createTempFile(file.getParent(), prefix, ".bak");
        try {
            return Files.copy(file, backup, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException failure) {
            Files.deleteIfExists(backup);
            throw failure;
        }
    }

    static JsonObject read(Path file) throws IOException {
        requireRegularFile(file);
        try (final Reader reader = Files.newBufferedReader(file)) {
            final JsonElement encoded = GSON.fromJson(reader, JsonElement.class);
            if (encoded instanceof JsonObject object) {
                return object;
            }
            throw new IOException("Expected a JSON object in " + file);
        } catch (JsonParseException failure) {
            throw new IOException("Invalid JSON in " + file, failure);
        }
    }

    static void requireRegularFile(Path file) throws IOException {
        if (!Files.readAttributes(file, BasicFileAttributes.class).isRegularFile()) {
            throw new IOException("Expected a regular file at " + file);
        }
    }

    private static void writeJson(Path file, JsonObject encoded) throws IOException {
        Files.createDirectories(file.getParent());
        final Path temporary = Files.createTempFile(file.getParent(), ".spectrum-", ".tmp");
        try {
            Files.writeString(temporary, GSON.toJson(encoded) + "\n");
            try {
                Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException unsupported) {
                Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    static void mergeChanges(JsonObject original, JsonObject changes) {
        for (final Map.Entry<String, JsonElement> entry : changes.entrySet()) {
            final String key = entry.getKey();
            final JsonElement value = entry.getValue();
            if (value instanceof JsonObject updated && original.get(key) instanceof JsonObject existing) {
                mergeChanges(existing, updated);
            } else {
                original.add(key, value);
            }
        }
    }

    private enum FileStatus {
        PRESENT,
        MISSING,
        UNREADABLE
    }

    boolean isMissing() {
        return status == FileStatus.MISSING;
    }

    boolean needsRepair(boolean malformed) {
        return status != FileStatus.PRESENT || malformed;
    }

    void write(boolean malformed) throws IOException {
        if (status == FileStatus.UNREADABLE || malformed) {
            try {
                LOGGER.warn("Backed up config with invalid data to {}", backup(path));
            } catch (IOException failure) {
                throw new IOException("Could not back up config " + path + ". Preserving the original", failure);
            }
        }
        writeJson(path, encoded);
    }
}
