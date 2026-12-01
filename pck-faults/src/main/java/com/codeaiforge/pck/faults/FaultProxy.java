/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.faults;

import com.codeaiforge.pck.core.versions.VersionsLock;
import eu.rekawek.toxiproxy.Proxy;
import eu.rekawek.toxiproxy.ToxiproxyClient;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.util.Set;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.Testcontainers;
import org.testcontainers.toxiproxy.ToxiproxyContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * One Toxiproxy in front of a target's base URI (ADR-0008). Attempts sent to {@link #uri()} reach the target unless a
 * fault is armed. A target on this machine is reached through Testcontainers' host-port forwarding, a remote one
 * directly. Closing it stops the proxy.
 */
public final class FaultProxy implements AutoCloseable {

    private static final int LISTEN_PORT = 8666;
    private static final Set<String> LOOPBACK = Set.of("localhost", "127.0.0.1", "::1", "[::1]");

    private final ToxiproxyContainer container;
    private final Proxy proxy;
    private final String scheme;

    private FaultProxy(ToxiproxyContainer container, Proxy proxy, String scheme) {
        this.container = container;
        this.proxy = proxy;
        this.scheme = scheme;
    }

    /**
     * @param upstream the target's base URI, with an explicit port
     * @return a started proxy forwarding to it
     */
    public static FaultProxy start(URI upstream) {
        int port = upstream.getPort();
        if (port < 0) {
            throw new IllegalArgumentException("upstream needs an explicit port: " + upstream);
        }
        String host = upstream.getHost();
        String upstreamAddress;
        if (LOOPBACK.contains(host)
                || host.equals(DockerClientFactory.instance().dockerHostIpAddress())) {
            Testcontainers.exposeHostPorts(port);
            upstreamAddress = "host.testcontainers.internal:" + port;
        } else {
            upstreamAddress = host + ":" + port;
        }
        ToxiproxyContainer container = new ToxiproxyContainer(DockerImageName.parse(VersionsLock.image("toxiproxy"))
                .asCompatibleSubstituteFor("ghcr.io/shopify/toxiproxy"));
        container.start();
        try {
            Proxy proxy = new ToxiproxyClient(container.getHost(), container.getControlPort())
                    .createProxy("target", "0.0.0.0:" + LISTEN_PORT, upstreamAddress);
            return new FaultProxy(container, proxy, upstream.getScheme());
        } catch (IOException | RuntimeException e) {
            container.stop();
            throw e instanceof IOException io ? new UncheckedIOException(io) : (RuntimeException) e;
        }
    }

    /** @return the base URI to send attempts to instead of the target's own */
    public URI uri() {
        return URI.create(scheme + "://" + container.getHost() + ":" + container.getMappedPort(LISTEN_PORT));
    }

    Proxy proxy() {
        return proxy;
    }

    @Override
    public void close() {
        container.stop();
    }
}
