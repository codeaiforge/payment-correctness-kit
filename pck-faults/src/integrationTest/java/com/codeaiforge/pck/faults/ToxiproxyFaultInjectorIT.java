/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.faults;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.codeaiforge.pck.core.model.IntentId;
import com.codeaiforge.pck.core.versions.VersionsLock;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

/** The proxy and the lost-response fault in front of a plain HTTP server, with a commit signal under test control. */
@Testcontainers(disabledWithoutDocker = true)
class ToxiproxyFaultInjectorIT {

    @Container
    static final GenericContainer<?> UPSTREAM = new GenericContainer<>(
                    DockerImageName.parse(VersionsLock.image("wiremock")))
            .withExposedPorts(8080)
            .waitingFor(Wait.forHttp("/__admin/mappings"));

    static final IntentId INTENT = new IntentId(new UUID(0x4000L, 1));
    static final AtomicBoolean COMMITTED = new AtomicBoolean();

    static FaultProxy proxy;
    static ToxiproxyFaultInjector injector;

    @BeforeAll
    static void startProxy() throws Exception {
        URI upstream = URI.create("http://" + UPSTREAM.getHost() + ":" + UPSTREAM.getMappedPort(8080));
        post(upstream.resolve("/__admin/mappings"), """
                {"request": {"method": "GET", "url": "/ping"}, "response": {"status": 200, "body": "pong"}}""");
        proxy = FaultProxy.start(upstream);
        injector = new ToxiproxyFaultInjector(proxy, (id, timeout) -> id.equals(INTENT) && COMMITTED.get());
    }

    @AfterAll
    static void stopProxy() {
        if (proxy != null) {
            proxy.close();
        }
    }

    @AfterEach
    void disarm() {
        injector.disarm();
        COMMITTED.set(false);
    }

    static int ping(URI base) throws IOException, InterruptedException {
        // A new client per request, so a connection left behind by a dropped response is never reused.
        try (HttpClient client = HttpClient.newHttpClient()) {
            HttpRequest request = HttpRequest.newBuilder(base.resolve("/ping"))
                    .timeout(Duration.ofSeconds(2))
                    .build();
            return client.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
        }
    }

    static int pingsReceived() throws IOException, InterruptedException {
        URI admin = URI.create("http://" + UPSTREAM.getHost() + ":" + UPSTREAM.getMappedPort(8080));
        String body = post(admin.resolve("/__admin/requests/count"), "{\"method\": \"GET\", \"url\": \"/ping\"}");
        return Integer.parseInt(body.replaceAll("\\D", ""));
    }

    static String post(URI uri, String json) throws IOException, InterruptedException {
        try (HttpClient client = HttpClient.newHttpClient()) {
            HttpRequest request = HttpRequest.newBuilder(uri)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(json))
                    .build();
            return client.send(request, HttpResponse.BodyHandlers.ofString()).body();
        }
    }

    @Test
    void passesTrafficThroughWhenNothingIsArmed() throws Exception {
        assertThat(ping(proxy.uri())).isEqualTo(200);
    }

    @Test
    void lostResponseReachesTheTargetButNeverTheClient() throws Exception {
        int before = pingsReceived();
        injector.arm(new Fault.LostResponseAfterCommit(), INTENT);

        assertThatThrownBy(() -> ping(proxy.uri())).isInstanceOf(HttpTimeoutException.class);
        assertThat(pingsReceived()).as("the request reached the target").isEqualTo(before + 1);

        injector.disarm();
        assertThat(ping(proxy.uri())).as("traffic restored").isEqualTo(200);
    }

    @Test
    void triggeredOnlyOnceTheCommitIsSignalled() throws Exception {
        injector.arm(new Fault.LostResponseAfterCommit(), INTENT);
        assertThat(injector.awaitTriggered(Duration.ZERO)).isFalse();
        COMMITTED.set(true);
        assertThat(injector.awaitTriggered(Duration.ZERO)).isTrue();
    }

    @Test
    void noFaultIsTriggeredTriviallyAndChangesNothing() throws Exception {
        injector.arm(new Fault.NoFault(), INTENT);
        assertThat(injector.awaitTriggered(Duration.ZERO)).isTrue();
        assertThat(ping(proxy.uri())).isEqualTo(200);
    }

    @Test
    void refusesASecondFaultAndFaultsThatAreNotItsOwn() {
        injector.arm(new Fault.NoFault(), INTENT);
        assertThatIllegalStateException().isThrownBy(() -> injector.arm(new Fault.NoFault(), INTENT));
        injector.disarm();
        assertThatThrownBy(() -> injector.arm(new Fault.KillProcessAfterClaim(), INTENT))
                .as("a process kill is the target's crash point")
                .isInstanceOf(UnsupportedOperationException.class)
                .hasMessageContaining("CrashPoint (ADR-0018)");
        assertThatThrownBy(() -> injector.arm(new Fault.DelayBeyondTimeout(Duration.ofSeconds(1)), INTENT))
                .isInstanceOf(UnsupportedOperationException.class)
                .hasMessageContaining("M2");
        assertThatIllegalStateException().isThrownBy(() -> injector.awaitTriggered(Duration.ZERO));
    }
}
