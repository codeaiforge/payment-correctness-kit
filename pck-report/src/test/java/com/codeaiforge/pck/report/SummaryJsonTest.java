/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.report;

import static org.assertj.core.api.Assertions.assertThat;

import com.codeaiforge.pck.core.model.CellId;
import com.codeaiforge.pck.core.model.ScenarioId;
import com.codeaiforge.pck.core.scenario.Verdict;
import com.codeaiforge.pck.core.stats.Interval;
import com.codeaiforge.pck.core.stats.Wilson;
import java.util.List;
import org.junit.jupiter.api.Test;

class SummaryJsonTest {

    @Test
    void rendersEveryRunWithProportionsVerdictsStatusesAndStoppedScenarios() {
        Interval wilson = Wilson.ci95(5, 100);
        String json = SummaryJson.render(List.of(new RunSummary(
                new CellId("formance-ledger-postgres-r1"),
                "r1",
                List.of(
                        SummaryMarkdownTest.row("C0", 3000, 0, new Verdict.Holds("no \"dup\"\nlicates")),
                        SummaryMarkdownTest.row("F1-S2", 100, 5, new Verdict.Refuted("5 duplicates"))),
                List.of(new ScenarioId("F1-S5")))));

        assertThat(json)
                .isEqualTo(
                        "{\"schemaVersion\": 1, \"runs\": [{\"cell\": \"formance-ledger-postgres-r1\", \"run\": \"r1\", \"scenarios\": ["
                                + "{\"id\": \"C0\", \"n\": 3000, \"events\": 0, \"rate\": 0.0, \"interval\": {\"method\":"
                                + " \"rule-of-three\", \"lower\": 0.0, \"upper\": 0.001}, \"verdict\": \"holds\", \"evidence\":"
                                + " \"no \\\"dup\\\"\\u000alicates\", \"statuses\": {\"201\": 3000, \"timeout\": 1}}, "
                                + "{\"id\": \"F1-S2\", \"n\": 100, \"events\": 5, \"rate\": 0.05, \"interval\": {\"method\":"
                                + " \"wilson\", \"lower\": " + wilson.lower() + ", \"upper\": " + wilson.upper() + "},"
                                + " \"verdict\": \"refuted\", \"evidence\": \"5 duplicates\", \"statuses\": {\"201\": 100,"
                                + " \"timeout\": 1}}], \"stopped\": [\"F1-S5\"]}]}\n");
    }
}
