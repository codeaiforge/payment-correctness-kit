/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.runner;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import com.codeaiforge.pck.core.model.CellId;
import com.codeaiforge.pck.core.scenario.TrialResult;
import com.codeaiforge.pck.core.scenario.Verdict;
import com.codeaiforge.pck.core.target.Environment;
import com.codeaiforge.pck.core.target.IdempotencyBypass;
import com.codeaiforge.pck.core.target.TargetAdapter;
import com.codeaiforge.pck.core.target.TargetConfig;
import com.codeaiforge.pck.core.target.TargetHandle;
import com.codeaiforge.pck.faults.FaultProxy;
import com.codeaiforge.pck.faults.ToxiproxyFaultInjector;
import com.codeaiforge.pck.scenarios.LostResponseSameKey;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.ServiceLoader;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * The Fineract study's seeded-defect control (its PROTOCOL.md §7): F1-S2 against the study's build with the idempotency
 * check removed. The kit must report the duplicates: every same-key retry after the lost response executes again.
 */
@Testcontainers(disabledWithoutDocker = true)
class FineractSeededDefectIT {

    static final int N = 2;

    @TempDir
    Path results;

    @Test
    void theOracleReportsTheDuplicatesOnTheSeededDefectBuild() throws IOException {
        TargetAdapter adapter = ServiceLoader.load(TargetAdapter.class).stream()
                .map(ServiceLoader.Provider::get)
                .filter(a -> a.name().equals("fineract"))
                .findFirst()
                .orElseThrow();
        IdempotencyBypass bypass = adapter.idempotencyBypass().orElseThrow();
        CellId cell = new CellId("fineract-postgres-r1-deposit");
        bypass.enable();
        try (adapter;
                TargetHandle handle = adapter.start(new TargetConfig(
                        "fineract", Environment.TEST, Map.of("endpoint", "deposit", "trials", Integer.toString(N))));
                FaultProxy proxy = FaultProxy.start(handle.baseUri())) {
            assertThatIllegalStateException()
                    .as("the defect is chosen at start, never claimed on a running target")
                    .isThrownBy(bypass::enable);
            LostResponseSameKey scenario =
                    new LostResponseSameKey(new ToxiproxyFaultInjector(proxy, adapter.commitSignal(handle)));
            List<TrialResult> trials;
            try (ResultWriter out = ResultWriter.create(results, scenario.id(), cell, "seeded-defect")) {
                trials = new TrialLoop(Clock.systemUTC())
                        .run(scenario, cell, N, new TrialLoop.Target(adapter, handle, proxy.uri()), out);
            }
            assertThat(trials).allSatisfy(t -> assertThat(t.executions()).isEqualTo(2));
            assertThat(scenario.judge(trials))
                    .isInstanceOfSatisfying(
                            Verdict.Refuted.class,
                            r -> assertThat(r.summary())
                                    .startsWith("0/" + N + " trials executed at most once with a definitive answer"));
        } finally {
            bypass.disable();
        }
    }
}
