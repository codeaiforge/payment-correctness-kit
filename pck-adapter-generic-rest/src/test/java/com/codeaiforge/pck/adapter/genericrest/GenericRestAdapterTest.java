/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.adapter.genericrest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import com.codeaiforge.pck.core.model.AccountRef;
import com.codeaiforge.pck.core.model.IntentId;
import com.codeaiforge.pck.core.model.KeyPolicy;
import com.codeaiforge.pck.core.model.Money;
import com.codeaiforge.pck.core.model.Operation;
import com.codeaiforge.pck.core.model.OperationKind;
import com.codeaiforge.pck.core.target.Environment;
import com.codeaiforge.pck.core.target.TargetConfig;
import com.codeaiforge.pck.oracle.JdbcCommitSignal;
import com.codeaiforge.pck.oracle.JdbcLedgerOracle;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Currency;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.postgresql.ds.PGSimpleDataSource;

class GenericRestAdapterTest {

    static final String FORMANCE = "../targets/formance-ledger.yaml";

    final GenericRestAdapter adapter = new GenericRestAdapter();
    final IntentId intent = new IntentId(UUID.fromString("0b9f6c1e-2d3a-4b5c-8d7e-6f5a4b3c2d1e"));

    @Test
    void refusesProductionBeforeAnythingElse() {
        assertThatIllegalStateException()
                .isThrownBy(() -> adapter.start(
                        new TargetConfig("generic-rest", Environment.PRODUCTION, Map.of("config", FORMANCE))));
    }

    @Test
    void refusesWhatItCannotHonourBeforeStartingAnything() {
        assertThatIllegalArgumentException().isThrownBy(() -> start(Map.of())).withMessageContaining("--config");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> start(Map.of("config", FORMANCE, "replicas", "3")))
                .withMessageContaining("--replicas");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> start(Map.of("config", FORMANCE, "endpoint", "deposit")))
                .withMessageContaining("--endpoint");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> start(Map.of("config", FORMANCE, "db", "mariadb")))
                .withMessageContaining("--db mariadb");
    }

    @Test
    void fillsEveryPlaceholderOfTheBody() {
        Operation op = new Operation(
                intent,
                OperationKind.TRANSFER,
                new AccountRef("world"),
                Optional.of(new AccountRef("pck:dest")),
                new Money(new BigDecimal("12.34"), Currency.getInstance("EUR")));
        assertThat(GenericRestAdapter.body(
                        "{{intent_id}} {{amount}} {{amount_minor}} {{currency}} {{account}} {{counterparty}}", op))
                .isEqualTo("0b9f6c1e-2d3a-4b5c-8d7e-6f5a4b3c2d1e 12.34 1234 EUR world pck:dest");
    }

    @Test
    void aKeyedAttemptKeepsItsKeyAndAnUnkeyedOneGetsAFreshKeyEachTime() {
        assertThat(adapter.key(intent, new KeyPolicy.SameKey("k1"))).isEqualTo("k1");
        String first = adapter.key(intent, new KeyPolicy.NoKey());
        String second = adapter.key(intent, new KeyPolicy.NoKey());
        assertThat(first).isNotEqualTo(second);
    }

    @Test
    void underTheSeededDefectEveryAttemptGetsAFreshKey() {
        var bypass = adapter.idempotencyBypass().orElseThrow();
        bypass.enable();
        String first = adapter.key(intent, new KeyPolicy.SameKey("k1"));
        String second = adapter.key(intent, new KeyPolicy.SameKey("k1"));
        assertThat(first).isNotEqualTo("k1").isNotEqualTo(second);
        bypass.disable();
        assertThat(adapter.key(intent, new KeyPolicy.SameKey("k1"))).isEqualTo("k1");
    }

    @Test
    void theCommitSignalNarrowsTheExecutionsQueryToOneExecutedIntent() {
        assertThat(GenericRestAdapter.committedSql("SELECT r AS intent_id, 1 AS executions FROM t\n"))
                .isEqualTo("SELECT 1 FROM (SELECT r AS intent_id, 1 AS executions FROM t\n) pck_e"
                        + " WHERE CAST(pck_e.intent_id AS CHAR(36)) = ? AND pck_e.executions > 0");
    }

    @Test
    void anExecutionsQueryTheOracleAcceptsAlsoMakesACommitSignal() {
        // ReadOnlySql accepts one trailing semicolon; wrapped as it was, it sat inside the subquery.
        String executions = "SELECT r AS intent_id, 1 AS executions FROM t;";
        new JdbcLedgerOracle(new PGSimpleDataSource(), executions, "SELECT 1");
        new JdbcCommitSignal(
                new PGSimpleDataSource(), GenericRestAdapter.committedSql(executions), Duration.ofMillis(10));
    }

    @Test
    void aUrlTargetNeedsAnExplicitEnvironmentAndTheOraclesCredentialsFromTheEnvironment() throws Exception {
        String url =
                Path.of(getClass().getResource("/url-example.yaml").toURI()).toString();
        Map<String, String> credentials = Map.of("PCK_ORACLE_USER", "reader", "PCK_ORACLE_PASSWORD", "s3cret");
        GenericRestAdapter attached = new GenericRestAdapter(credentials);

        assertThatIllegalArgumentException()
                .isThrownBy(
                        () -> attached.start(new TargetConfig("generic-rest", Environment.TEST, Map.of("config", url))))
                .withMessageContaining("--environment TEST or STAGING");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new GenericRestAdapter(Map.of())
                        .start(new TargetConfig(
                                "generic-rest", Environment.STAGING, Map.of("config", url, "environment", "STAGING"))))
                .withMessageContaining("PCK_ORACLE_USER and PCK_ORACLE_PASSWORD");

        // Nothing is sent and nothing is started: attaching only checks the configuration.
        var target = attached.start(
                new TargetConfig("generic-rest", Environment.STAGING, Map.of("config", url, "environment", "STAGING")));
        assertThat(target.baseUri()).hasToString("http://localhost:3068");
        assertThat(target.toString()).doesNotContain("s3cret");
        target.close();
    }

    @Test
    void aComposeTargetRefusesAnEnvironmentItDoesNotNeed() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> start(Map.of("config", FORMANCE, "environment", "STAGING")))
                .withMessageContaining("drop --environment");
    }

    private void start(Map<String, String> properties) {
        adapter.start(new TargetConfig("generic-rest", Environment.TEST, properties));
    }
}
