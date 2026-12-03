/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.adapter.genericrest;

import static org.assertj.core.api.Assertions.assertThat;

import com.codeaiforge.pck.core.model.AttemptOutcome;
import com.codeaiforge.pck.core.model.IntentId;
import com.codeaiforge.pck.core.model.KeyPolicy;
import com.codeaiforge.pck.core.model.Operation;
import com.codeaiforge.pck.core.target.Environment;
import com.codeaiforge.pck.core.target.TargetConfig;
import com.codeaiforge.pck.core.target.TargetHandle;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * Attaching by URL (#27): Formance Ledger v2 runs, started outside the adapter, and a YAML with {@code start.url}
 * reaches it with the oracle's credentials from the environment. Closing the attached target leaves it running.
 */
@Testcontainers(disabledWithoutDocker = true)
class UrlTargetIT {

    static final Path FORMANCE = Path.of("../targets/formance-ledger.yaml").toAbsolutePath();

    @TempDir
    Path dir;

    @Test
    void attachesToARunningTargetAndLeavesItRunning() throws Exception {
        GenericRestConfig compose = GenericRestConfig.load(FORMANCE);
        try (ComposeTarget running =
                ComposeTarget.start(FORMANCE.resolveSibling(compose.start().compose()), compose)) {
            Path yaml = dir.resolve("formance-staging.yaml");
            Files.writeString(
                    yaml,
                    Files.readString(FORMANCE)
                            .replaceFirst(
                                    "(?s)start:.*?operation:", "start:\n  url: " + running.baseUri() + "\noperation:")
                            .replaceFirst("(?s)  service: postgres\n  port: 5432\n", "")
                            .replace("jdbc:postgresql://{{host}}:{{port}}/ledger", running.oracleUrl())
                            // A comment at the end of the query must not swallow what the commit signal adds.
                            .replace("GROUP BY 1\n", "GROUP BY 1 -- reverted transactions do not count\n"));
            GenericRestAdapter adapter = new GenericRestAdapter(
                    Map.of("PCK_ORACLE_USER", running.oracleUser(), "PCK_ORACLE_PASSWORD", running.oraclePassword()));
            IntentId intent = new IntentId(UUID.randomUUID());

            try (TargetHandle target = adapter.start(new TargetConfig(
                    "generic-rest",
                    Environment.STAGING,
                    Map.of("config", yaml.toString(), "environment", "STAGING")))) {
                Operation op = adapter.operation(target, intent);
                AttemptOutcome outcome = adapter.send(
                        target, target.baseUri(), op, new KeyPolicy.SameKey("k-" + intent), Duration.ofSeconds(5));

                assertThat(outcome).isInstanceOf(AttemptOutcome.HttpOutcome.class);
                assertThat(adapter.commitSignal(target).awaitCommit(intent, Duration.ofSeconds(10)))
                        .isTrue();
                assertThat(adapter.oracle(target).executions(List.of(intent))).containsEntry(intent, 1);
            }
            // The attached target was closed; the environment it attached to still answers.
            assertThat(adapter.oracle(running).executions(List.of(intent))).containsEntry(intent, 1);
            adapter.close();
        }
    }
}
