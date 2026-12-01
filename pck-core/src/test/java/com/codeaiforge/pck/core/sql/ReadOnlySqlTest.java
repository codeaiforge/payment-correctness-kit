/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.core.sql;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ReadOnlySqlTest {

    @ParameterizedTest
    @ValueSource(
            strings = {
                "SELECT 1",
                "select intent_id, count(*) from t group by intent_id",
                "WITH x AS (SELECT 1 AS a) SELECT a FROM x",
                "-- executions per intent\nSELECT 1",
                "/* multi\nline */ select 1",
                "  \n\tSELECT 1;  ",
            })
    void accepts(String sql) {
        assertThat(ReadOnlySql.require(sql)).isSameAs(sql);
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "delete from t",
                "UPDATE t SET a = 1",
                "select 1; drop table x",
                "INSERT INTO t VALUES (1)",
                "selection",
                "-- SELECT 1\nDELETE FROM t",
                "",
            })
    void rejects(String sql) {
        assertThatIllegalArgumentException().isThrownBy(() -> ReadOnlySql.require(sql));
    }
}
