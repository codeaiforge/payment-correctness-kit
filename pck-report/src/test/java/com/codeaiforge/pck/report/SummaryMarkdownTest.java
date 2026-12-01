/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.report;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import com.codeaiforge.pck.core.model.ScenarioId;
import com.codeaiforge.pck.core.scenario.Verdict;
import com.codeaiforge.pck.core.stats.Wilson;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class SummaryMarkdownTest {

    static ScenarioSummary row(String id, int n, int events, Verdict v) {
        return new ScenarioSummary(new ScenarioId(id), n, events, Wilson.ci95(events, n), Map.of(200, n), v);
    }

    @Test
    void rendersExactTable() {
        String md = SummaryMarkdown.render(List.of(
                row("C0", 3000, 0, new Verdict.Holds("no duplicates")),
                row("F1-S2", 100, 5, new Verdict.Refuted("5 duplicates | 0 missed")),
                row("F1-S3", 1000, 50, new Verdict.Void("C0 failed"))));
        assertThat(md).isEqualTo("""
                        | Scenario | n | Events | Rate | 95% interval | Verdict |
                        | --- | ---: | ---: | ---: | --- | --- |
                        | C0 | 3000 | 0 | 0.000% | < 0.100% | Holds: no duplicates |
                        | F1-S2 | 100 | 5 | 5.000% | 2.154% – 11.175% | Refuted: 5 duplicates \\| 0 missed |
                        | F1-S3 | 1000 | 50 | 5.000% | 3.813% – 6.531% | Void: C0 failed |
                        """);
    }

    @Test
    void summaryValidation() {
        assertThatIllegalArgumentException().isThrownBy(() -> row("C0", 10, 11, new Verdict.Holds("x")));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new ScenarioSummary(
                        new ScenarioId("C0"), 0, 0, Wilson.ci95(0, 1), Map.of(), new Verdict.Holds("x")));
    }
}
