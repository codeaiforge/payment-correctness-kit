/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.adapter.genericrest;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.RecordComponent;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * The YAML keys v1.0 promises (ADR-0031): users' target files must keep loading. A new optional key keeps this
 * promise; removing, renaming or making a key required breaks it. The body placeholders are pinned by
 * {@code GenericRestAdapterTest.fillsEveryPlaceholderOfTheBody}.
 */
class StableYamlSchemaTest {

    @Test
    void theKeysOfATargetFile() {
        assertThat(keys(GenericRestConfig.class)).containsExactly("start", "operation", "oracle");
        assertThat(keys(GenericRestConfig.Start.class)).containsExactly("compose", "service", "port", "url");
        assertThat(keys(GenericRestConfig.OperationTemplate.class))
                .containsExactly(
                        "method",
                        "path",
                        "idempotencyHeader",
                        "replayedHeader",
                        "account",
                        "counterparty",
                        "amount",
                        "currency",
                        "body");
        assertThat(keys(GenericRestConfig.Oracle.class))
                .containsExactly("service", "port", "datasource", "executions", "balances");
    }

    @Test
    void theVariablesAComposeFileIsGiven() {
        assertThat(ComposeTarget.ORACLE_USER).isEqualTo("pck_oracle");
        assertThat(List.of(ComposeTarget.USER_VARIABLE, ComposeTarget.PASSWORD_VARIABLE, ComposeTarget.IMAGE_PREFIX))
                .containsExactly("PCK_ORACLE_USER", "PCK_ORACLE_PASSWORD", "PCK_IMAGE_");
    }

    private static List<String> keys(Class<? extends Record> type) {
        return Arrays.stream(type.getRecordComponents())
                .map(RecordComponent::getName)
                .toList();
    }
}
