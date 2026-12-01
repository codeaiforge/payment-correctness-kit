/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.adapter.fineract;

import static org.assertj.core.api.Assertions.assertThat;

import com.codeaiforge.pck.core.model.AttemptOutcome.HttpOutcome;
import com.codeaiforge.pck.core.model.IntentId;
import com.codeaiforge.pck.core.model.KeyPolicy;
import com.codeaiforge.pck.core.model.Operation;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Testcontainers;

/** Three Apache Fineract® replicas behind HAProxy: every replica serves traffic, and a same-key retry stays one. */
@Testcontainers(disabledWithoutDocker = true)
class FineractReplicasIT {

    static final Duration TIMEOUT = Duration.ofSeconds(10);

    @Test
    void threeReplicasServeTrafficAndASameKeyRetryIsStillOneExecution() throws Exception {
        SplittableRandom random = new SplittableRandom(17);
        try (FineractTarget target =
                        FineractTarget.start(Map.of(Endpoint.DEPOSIT, 7), LocalDate.now(ZoneOffset.UTC), 3);
                FineractAdapter adapter = new FineractAdapter(Endpoint.DEPOSIT, Clock.systemUTC())) {
            Map<String, Long> before = requestsPerReplica(target);
            assertThat(before).containsOnlyKeys("fineract-1", "fineract-2", "fineract-3");

            for (int i = 0; i < 6; i++) {
                Operation op = adapter.operation(target, IntentId.random(random));
                KeyPolicy key = new KeyPolicy.SameKey("pck-" + op.intentId().value());
                assertThat(((HttpOutcome) adapter.send(target, target.baseUri(), op, key, TIMEOUT)).status())
                        .isEqualTo(200);
                assertThat(((HttpOutcome) adapter.send(target, target.baseUri(), op, key, TIMEOUT)).status())
                        .as("same-key retry")
                        .isBetween(200, 299);
                assertThat(adapter.oracle(target)
                                .executions(List.of(op.intentId()))
                                .get(op.intentId()))
                        .as("the attempt and its same-key retry, served round robin")
                        .isEqualTo(1);
            }

            Map<String, Long> after = requestsPerReplica(target);
            for (String replica : after.keySet()) {
                assertThat(after.get(replica) - before.get(replica)).as(replica).isPositive();
            }
        }
    }

    /** Requests each replica has served so far, from HAProxy's statistics ({@code stot} per server). */
    static Map<String, Long> requestsPerReplica(FineractTarget target) throws Exception {
        try (HttpClient http = HttpClient.newHttpClient()) {
            String csv = http.send(
                            HttpRequest.newBuilder(target.statsUri()).build(), HttpResponse.BodyHandlers.ofString())
                    .body();
            List<String> header = Arrays.asList(
                    csv.lines().findFirst().orElseThrow().replace("# ", "").split(","));
            int name = header.indexOf("svname");
            int total = header.indexOf("stot");
            Map<String, Long> requests = new TreeMap<>();
            csv.lines()
                    .skip(1)
                    .map(l -> l.split(","))
                    .filter(f -> f[0].equals("fineract") && f[name].startsWith("fineract-"))
                    .forEach(f -> requests.put(f[name], Long.parseLong(f[total])));
            return requests;
        }
    }
}
