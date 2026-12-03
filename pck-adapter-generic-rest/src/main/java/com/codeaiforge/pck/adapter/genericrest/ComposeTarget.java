/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.adapter.genericrest;

import com.codeaiforge.pck.core.versions.VersionsLock;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * A target started from its Compose file with the {@code docker compose} command (ADR-0026), under a project name of
 * its own, and removed with its volumes when closed.
 *
 * <p>The Compose file sees these variables, so it never holds a credential or an image version of its own:
 *
 * <ul>
 *   <li>{@code PCK_ORACLE_USER} and {@code PCK_ORACLE_PASSWORD}: the read-only database user the file must create,
 *       with a password made for this run;
 *   <li>{@code PCK_IMAGE_<NAME>}: every image in {@code versions.lock}, its name upper-cased with {@code -} as {@code
 *       _}, for example {@code PCK_IMAGE_FORMANCE_LEDGER}.
 * </ul>
 */
final class ComposeTarget implements GenericTarget {

    static final String ORACLE_USER = "pck_oracle";

    // The variables a Compose file is given: part of the stable contract (ADR-0031).
    static final String USER_VARIABLE = "PCK_ORACLE_USER";
    static final String PASSWORD_VARIABLE = "PCK_ORACLE_PASSWORD";
    static final String IMAGE_PREFIX = "PCK_IMAGE_";

    private static final Logger LOG = LoggerFactory.getLogger(ComposeTarget.class);

    private static final long UP_TIMEOUT_MINUTES = 5;

    private final List<String> compose;
    private final Map<String, String> env;
    private final URI baseUri;
    private final String oracleUrl;

    private ComposeTarget(List<String> compose, Map<String, String> env, URI baseUri, String oracleUrl) {
        this.compose = compose;
        this.env = env;
        this.baseUri = baseUri;
        this.oracleUrl = oracleUrl;
    }

    /** Starts every service and returns once Compose reports them running and healthy. */
    static ComposeTarget start(Path composeFile, GenericRestConfig config) {
        // Not a seeded value: a name no other run uses, so two runs never share a Compose project.
        String project = "pck-" + hex(4);
        List<String> compose =
                List.of("docker", "compose", "--project-name", project, "--file", composeFile.toString());
        Map<String, String> env = environment();
        // Down first even if up failed half-way: a started service must not outlive the run.
        try {
            run(compose, env, "up", "--detach", "--wait", "--wait-timeout", Long.toString(UP_TIMEOUT_MINUTES * 60));
            URI base = URI.create("http://"
                    + published(
                            compose,
                            env,
                            config.start().service(),
                            config.start().port()));
            String oracle = published(
                    compose, env, config.oracle().service(), config.oracle().port());
            int colon = oracle.lastIndexOf(':');
            String url = config.oracle()
                    .datasource()
                    .replace("{{host}}", oracle.substring(0, colon))
                    .replace("{{port}}", oracle.substring(colon + 1));
            return new ComposeTarget(compose, env, base, url);
        } catch (RuntimeException e) {
            down(compose, env);
            throw e;
        }
    }

    @Override
    public URI baseUri() {
        return baseUri;
    }

    /** @return the oracle's JDBC URL, at the address Compose published */
    @Override
    public String oracleUrl() {
        return oracleUrl;
    }

    @Override
    public String oracleUser() {
        return ORACLE_USER;
    }

    /** @return the read-only user's password, made for this run */
    @Override
    public String oraclePassword() {
        return env.get(PASSWORD_VARIABLE);
    }

    @Override
    public void close() {
        down(compose, env);
    }

    private static Map<String, String> environment() {
        Map<String, String> env = new HashMap<>();
        env.put(USER_VARIABLE, ORACLE_USER);
        env.put(PASSWORD_VARIABLE, hex(16));
        for (String name : VersionsLock.names()) {
            env.put(IMAGE_PREFIX + name.toUpperCase(Locale.ROOT).replace('-', '_'), VersionsLock.image(name));
        }
        return Map.copyOf(env);
    }

    // ponytail: the published address is read as localhost; a remote DOCKER_HOST is not supported yet.
    private static String published(List<String> compose, Map<String, String> env, String service, int port) {
        String out = run(compose, env, "port", service, Integer.toString(port)).strip();
        if (out.isEmpty()) {
            throw new IllegalStateException(
                    "the Compose file does not publish port " + port + " of service " + service);
        }
        String last = out.lines().reduce((a, b) -> b).orElseThrow();
        return "localhost:" + last.substring(last.lastIndexOf(':') + 1);
    }

    private static void down(List<String> compose, Map<String, String> env) {
        try {
            run(compose, env, "down", "--volumes", "--remove-orphans");
        } catch (RuntimeException e) {
            // Closing must not hide the run's own failure; the message names the project for a manual clean-up.
            LOG.warn("could not remove the Compose project: {}", e.getMessage());
        }
    }

    private static String run(List<String> compose, Map<String, String> env, String... args) {
        List<String> command = new ArrayList<>(compose);
        command.addAll(List.of(args));
        ProcessBuilder pb = new ProcessBuilder(command).redirectErrorStream(true);
        pb.environment().putAll(env);
        try {
            Process p = pb.start();
            String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            if (!p.waitFor(UP_TIMEOUT_MINUTES + 1, TimeUnit.MINUTES)) {
                p.destroyForcibly();
                throw new IllegalStateException(String.join(" ", command) + " did not finish");
            }
            if (p.exitValue() != 0) {
                throw new IllegalStateException(String.join(" ", command) + " failed: " + out.strip());
            }
            return out;
        } catch (IOException e) {
            throw new UncheckedIOException("could not run docker compose: " + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted while running docker compose", e);
        }
    }

    private static String hex(int bytes) {
        byte[] b = new byte[bytes];
        new SecureRandom().nextBytes(b);
        return HexFormat.of().formatHex(b);
    }
}
