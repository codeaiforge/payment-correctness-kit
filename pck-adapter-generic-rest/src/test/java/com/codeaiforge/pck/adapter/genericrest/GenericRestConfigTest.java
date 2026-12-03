/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.adapter.genericrest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import org.junit.jupiter.api.Test;

class GenericRestConfigTest {

    /** The YAML example from the README, extracted verbatim. */
    static String readmeYaml() {
        try (InputStream in = GenericRestConfigTest.class.getResourceAsStream("/readme-example.yaml")) {
            return new String(Objects.requireNonNull(in).readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static GenericRestConfig readmeExample() {
        try {
            return GenericRestConfig.load(new StringReader(readmeYaml()));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Test
    void theReadmeShowsTheTestedExample() throws IOException {
        String readme = Files.readString(Path.of("../README.md"));
        assertThat(readme).contains(readmeYaml());
    }

    @Test
    void loadsTheReadmeExample() {
        GenericRestConfig c = readmeExample();
        assertThat(c.start().compose()).isEqualTo("my-psp.compose.yml");
        assertThat(c.start().port()).isEqualTo(8080);
        assertThat(c.operation().idempotencyHeader()).isEqualTo("Idempotency-Key");
        assertThat(c.operation().amount()).isEqualByComparingTo(new BigDecimal("1.00"));
        assertThat(c.operation().body()).contains("{{intent_id}}");
        assertThat(c.oracle().balances()).contains("currency");
    }

    @Test
    void loadsTheFormanceTarget() throws IOException {
        GenericRestConfig c = GenericRestConfig.load(Path.of("../targets/formance-ledger.yaml"));
        assertThat(c.operation().replayedHeader()).isEqualTo("Idempotency-Hit");
        assertThat(c.oracle().datasource()).startsWith("jdbc:postgresql:");
    }

    @Test
    void rejectsAnUpdateAsExecutionsQuery() {
        String yaml = readmeYaml()
                .replaceFirst(
                        "(?s)executions: >.*?GROUP BY reference\n", "executions: UPDATE payments SET status = 'X'\n");
        assertThat(yaml).contains("UPDATE payments");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> GenericRestConfig.load(new StringReader(yaml)))
                .withMessageContaining("oracle");
    }

    @Test
    void rejectsMissingFieldsBadValuesAndUnknownKeys() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> load(readmeYaml().replace("  currency: EUR\n", "")))
                .withMessageContaining("operation.currency is required");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> load(readmeYaml().replace("currency: EUR", "currency: EURO")))
                .withMessageContaining("ISO 4217");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> load(readmeYaml().replace("amount: \"1.00\"", "amount: \"0\"")))
                .withMessageContaining("> 0");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> load(readmeYaml().replace("  service: db\n", "")))
                .withMessageContaining("oracle.service");
        assertThatIllegalArgumentException().isThrownBy(() -> load(readmeYaml() + "retries: 3\n"));
    }

    private static GenericRestConfig load(String yaml) throws IOException {
        return GenericRestConfig.load(new StringReader(yaml));
    }
}
