/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.adapter.fineract;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import com.codeaiforge.pck.core.model.AttemptOutcome;
import com.codeaiforge.pck.core.model.IntentId;
import com.codeaiforge.pck.core.model.KeyPolicy;
import com.codeaiforge.pck.core.model.Operation;
import com.codeaiforge.pck.core.target.CrashPoint;
import com.github.dockerjava.api.exception.NotFoundException;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * The crash point on three Apache Fineract® replicas (ADR-0018): the replica that claimed is killed before the outcome,
 * restarted, and the ledger shows no execution; the other replicas keep running.
 */
@Testcontainers(disabledWithoutDocker = true)
class FineractCrashIT {

    static final Duration TIMEOUT = Duration.ofSeconds(5);

    @Test
    void theClaimingReplicaIsKilledBeforeTheOutcomeAndRestarted() throws Exception {
        SplittableRandom random = new SplittableRandom(15);
        List<String> ids;
        try (FineractTarget target = FineractTarget.start(
                Map.of(Endpoint.REPAYMENT, 1, Endpoint.DEPOSIT, 1), LocalDate.now(ZoneOffset.UTC), 3)) {
            ids = target.replicaIds();
            for (Endpoint endpoint : List.of(Endpoint.REPAYMENT, Endpoint.DEPOSIT)) {
                try (FineractAdapter adapter = new FineractAdapter(endpoint, Clock.systemUTC())) {
                    Map<String, String> startedBefore = startedAt(ids);
                    Operation op = adapter.operation(target, IntentId.random(random));
                    KeyPolicy key = new KeyPolicy.SameKey("pck-" + op.intentId().value());
                    CrashPoint crash = adapter.crashPoint(target).orElseThrow();

                    CompletableFuture<AttemptOutcome> attempt;
                    try (CrashPoint.Hold hold = crash.hold(op)) {
                        attempt = CompletableFuture.supplyAsync(
                                () -> adapter.send(target, target.baseUri(), op, key, TIMEOUT));
                        assertThat(hold.awaitClaim(Duration.ofSeconds(10)))
                                .as(endpoint + " claimed")
                                .isTrue();
                        hold.killClaimant();
                    }

                    assertThat(attempt.get().definitive())
                            .as("no answer from a killed replica")
                            .isFalse();
                    assertThat(adapter.oracle(target)
                                    .executions(List.of(op.intentId()))
                                    .get(op.intentId()))
                            .as(endpoint + ": killed before the outcome")
                            .isZero();
                    Map<String, String> startedAfter = startedAt(ids);
                    long restarted = ids.stream()
                            .filter(id -> !startedAfter.get(id).equals(startedBefore.get(id)))
                            .count();
                    assertThat(restarted).as("only the claimant was restarted").isEqualTo(1);
                    assertThat(startedAfter.values())
                            .as("every replica runs again")
                            .allSatisfy(s -> assertThat(s).isNotEmpty());
                }
            }
        }
        for (String id : ids) {
            assertThatExceptionOfType(NotFoundException.class)
                    .as("no container is left")
                    .isThrownBy(() -> DockerClientFactory.instance()
                            .client()
                            .inspectContainerCmd(id)
                            .exec());
        }
    }

    static Map<String, String> startedAt(List<String> ids) {
        Map<String, String> started = new HashMap<>();
        for (String id : ids) {
            var state = DockerClientFactory.instance()
                    .client()
                    .inspectContainerCmd(id)
                    .exec()
                    .getState();
            started.put(id, Boolean.TRUE.equals(state.getRunning()) ? state.getStartedAt() : "");
        }
        return started;
    }
}
