/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.adapter.fineract;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import com.codeaiforge.pck.core.model.AttemptOutcome.HttpOutcome;
import com.codeaiforge.pck.core.model.IntentId;
import com.codeaiforge.pck.core.model.KeyPolicy;
import com.codeaiforge.pck.core.sql.ReadOnlySql;
import com.codeaiforge.pck.core.target.Environment;
import com.codeaiforge.pck.core.target.TargetConfig;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class FineractAdapterTest {

    final FineractAdapter adapter = new FineractAdapter();

    static TargetConfig config(Environment env, Map<String, String> properties) {
        return new TargetConfig("fineract", env, properties);
    }

    @Test
    void refusesProductionBeforeAnythingElse() {
        assertThat(adapter.name()).isEqualTo("fineract");
        assertThatIllegalStateException()
                .isThrownBy(() ->
                        adapter.start(config(Environment.PRODUCTION, Map.of("endpoint", "deposit", "trials", "1"))));
    }

    @Test
    void needsAnEndpointAndAnAccountCountBeforeStartingAnything() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> adapter.start(config(Environment.TEST, Map.of("trials", "1"))))
                .withMessageContaining("'endpoint': repayment, deposit or transfer");
        assertThatIllegalArgumentException()
                .isThrownBy(
                        () -> adapter.start(config(Environment.TEST, Map.of("endpoint", "withdrawal", "trials", "1"))))
                .withMessageContaining("repayment, deposit or transfer");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> adapter.start(config(Environment.TEST, Map.of("endpoint", "deposit", "trials", "0"))))
                .withMessageContaining(">= 1");
    }

    @Test
    void anOperationNeedsAStartedTarget() {
        assertThatIllegalStateException()
                .isThrownBy(() -> adapter.oracle(null))
                .withMessageContaining("start the target first");
    }

    @Test
    void noKeySendsNoHeaderAndOtherPoliciesSendTheirKey() {
        IntentId original = new IntentId(new UUID(0x4000L, 1));
        assertThat(FineractAdapter.key(new KeyPolicy.NoKey())).isEmpty();
        assertThat(FineractAdapter.key(new KeyPolicy.SameKey("k-1"))).contains("k-1");
        assertThat(FineractAdapter.key(new KeyPolicy.ReusedKeyDifferentPayload("k-0", original)))
                .contains("k-0");
    }

    @Test
    void keysLongerThanFineractsColumnAreRefused() {
        assertThat(FineractAdapter.key(new KeyPolicy.SameKey("k".repeat(50)))).isPresent();
        assertThatIllegalArgumentException()
                .isThrownBy(() -> FineractAdapter.key(new KeyPolicy.SameKey("k".repeat(51))));
    }

    @ParameterizedTest
    @EnumSource(Endpoint.class)
    void everyQueryOnlyReads(Endpoint endpoint) {
        assertThat(ReadOnlySql.require(endpoint.executionsSql())).contains("receipt_number");
        assertThat(ReadOnlySql.require(endpoint.committedSql())).endsWith("p.receipt_number = ?");
        assertThat(ReadOnlySql.require(FineractAdapter.BALANCES_SQL)).isNotBlank();
    }

    @Test
    void endpointsAreNamedAsInCellIds() {
        assertThat(Endpoint.named("repayment")).isEqualTo(Endpoint.REPAYMENT);
        assertThat(Endpoint.named("deposit")).isEqualTo(Endpoint.DEPOSIT);
        assertThat(Endpoint.named("transfer")).isEqualTo(Endpoint.TRANSFER);
    }

    @Test
    void aBatchIsAnsweredWithItsRequestsStatusUnlessTheEnvelopeFailed() {
        Duration l = Duration.ofMillis(7);
        assertThat(FineractAdapter.requestOutcome(200, "[{\"requestId\":1,\"statusCode\":200,\"body\":\"{}\"}]", l))
                .isEqualTo(new HttpOutcome(200, l, false));
        assertThat(FineractAdapter.requestOutcome(200, "[{\"requestId\":1,\"statusCode\" : 409,\"body\":\"x\"}]", l))
                .isEqualTo(new HttpOutcome(409, l, false));
        assertThat(FineractAdapter.requestOutcome(500, "[{\"statusCode\":200}]", l))
                .isEqualTo(new HttpOutcome(500, l));
        assertThat(FineractAdapter.requestOutcome(200, "unexpected", l)).isEqualTo(new HttpOutcome(200, l));
    }

    @Test
    void aBatchRequestFineractServedFromItsStoreIsReplayed() {
        String body =
                "[{\"requestId\":1,\"statusCode\":200,\"headers\":[{\"name\":\"Idempotency-Key\",\"value\":\"k\"},"
                        + "{\"name\":\"x-served-from-cache\",\"value\":\"true\"}],\"body\":\"{}\"}]";
        assertThat(FineractAdapter.requestOutcome(200, body, Duration.ZERO))
                .isEqualTo(new HttpOutcome(200, Duration.ZERO, true));
    }
}
