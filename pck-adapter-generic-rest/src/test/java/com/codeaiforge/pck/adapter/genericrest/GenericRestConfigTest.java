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
import java.nio.charset.StandardCharsets;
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
    void loadsTheReadmeExample() {
        GenericRestConfig c = readmeExample();
        assertThat(c.target()).isEqualTo("my-psp");
        assertThat(c.start().compose()).isEqualTo("./docker-compose.yml");
        assertThat(c.operation().method()).isEqualTo("POST");
        assertThat(c.operation().idempotencyHeader()).isEqualTo("Idempotency-Key");
        assertThat(c.operation().body()).contains("{{intent_id}}");
        assertThat(c.oracle().executions()).startsWith("SELECT reference AS intent_id");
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
    void rejectsMissingFieldsAndUnknownKeys() {
        assertThatIllegalArgumentException()
                .isThrownBy(() ->
                        GenericRestConfig.load(new StringReader(readmeYaml().replace("target: my-psp\n", ""))))
                .withMessageContaining("target is required");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> GenericRestConfig.load(new StringReader(readmeYaml() + "retries: 3\n")));
    }
}
