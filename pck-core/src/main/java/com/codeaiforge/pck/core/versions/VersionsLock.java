/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.core.versions;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.Properties;

/**
 * The container images the kit runs, read from the repository's {@code versions.lock}, which ships in this module's
 * jar (invariant 5). Every image is pinned by digest; there is no fallback to a tag.
 */
public final class VersionsLock {

    private static final Properties IMAGES = load();

    private VersionsLock() {}

    /**
     * @param name the image's name in {@code versions.lock}, for example {@code postgres}
     * @return its reference, {@code <repository>@sha256:<digest>}
     * @throws IllegalStateException if the name is missing or not pinned by digest
     */
    public static String image(String name) {
        String ref = IMAGES.getProperty(name);
        if (ref == null || !ref.matches("[^@\\s]+@sha256:[0-9a-f]{64}")) {
            throw new IllegalStateException("versions.lock has no digest for " + name);
        }
        return ref;
    }

    /** @return the name of every image in {@code versions.lock}, sorted */
    public static List<String> names() {
        return IMAGES.stringPropertyNames().stream().sorted().toList();
    }

    private static Properties load() {
        Properties p = new Properties();
        try (InputStream in = VersionsLock.class.getResourceAsStream("/versions.lock")) {
            if (in == null) {
                throw new IllegalStateException("versions.lock is missing from the classpath");
            }
            p.load(in);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return p;
    }
}
