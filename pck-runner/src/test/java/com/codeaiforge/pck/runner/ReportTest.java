/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.runner;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import com.codeaiforge.pck.core.model.Attempt;
import com.codeaiforge.pck.core.model.AttemptOutcome;
import com.codeaiforge.pck.core.model.CellId;
import com.codeaiforge.pck.core.model.IntentId;
import com.codeaiforge.pck.core.model.Money;
import com.codeaiforge.pck.core.model.ScenarioId;
import com.codeaiforge.pck.core.scenario.TrialResult;
import com.codeaiforge.pck.report.RunSummary;
import com.codeaiforge.pck.report.SummaryJson;
import com.codeaiforge.pck.report.SummaryMarkdown;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.math.BigDecimal;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.Instant;
import java.util.Currency;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import picocli.CommandLine;

class ReportTest {

    @TempDir
    Path tmp;

    static Path fixture(String name) throws URISyntaxException {
        return Path.of(ReportTest.class.getResource("/report/" + name).toURI());
    }

    /** The fixture's summaries were checked by hand against its result files: verdicts, voids and every status. */
    @Test
    void buildsTheExpectedSummariesIncludingVoidedRuns() throws Exception {
        List<RunSummary> runs = Report.build(fixture("results"));
        assertThat(SummaryMarkdown.document(runs))
                .isEqualTo(Files.readString(fixture("summary.md"), StandardCharsets.UTF_8));
        assertThat(SummaryJson.render(runs))
                .isEqualTo(Files.readString(fixture("summary.json"), StandardCharsets.UTF_8));
    }

    @Test
    void statusesCountEveryOutcomeByItsLabelReplaysIncluded() throws IOException {
        write(
                "C0/c-postgres-r1/r.csv",
                ResultWriter.HEADER + "\n00000000-0000-4000-8000-000000000001,1,201,1,0.00 EUR,18,1\n");
        write(
                "F1-S2/c-postgres-r1/r.csv",
                ResultWriter.HEADER
                        + "\n00000000-0000-4000-8000-000000000002,3,timeout;connection-failed;200-replayed,1,0.00"
                        + " EUR,18,2\n");

        Map<String, Integer> statuses = Report.build(tmp).getFirst().scenarios().stream()
                .filter(r -> r.id().value().equals("F1-S2"))
                .findFirst()
                .orElseThrow()
                .statusCounts();

        assertThat(statuses)
                .containsExactlyInAnyOrderEntriesOf(Map.of("timeout", 1, "connection-failed", 1, "200-replayed", 1));
    }

    @Test
    void pckReportWritesSummaryMdAndLeavesEveryResultFileAsItWas() throws Exception {
        Path results = tmp.resolve("results");
        copy(fixture("results"), results);
        Map<Path, String> before = snapshot(results);

        StringWriter out = new StringWriter();
        StringWriter err = new StringWriter();
        CommandLine cmd = PckCommand.commandLine();
        cmd.setOut(new PrintWriter(out, true));
        cmd.setErr(new PrintWriter(err, true));
        assertThat(cmd.execute("report", results.toString())).as(err.toString()).isZero();

        assertThat(Files.readString(results.resolve("summary.md")))
                .isEqualTo(Files.readString(fixture("summary.md"), StandardCharsets.UTF_8));
        assertThat(Files.readString(results.resolve("summary.json")))
                .isEqualTo(Files.readString(fixture("summary.json"), StandardCharsets.UTF_8));
        assertThat(snapshot(results)).isEqualTo(before);
        assertThat(cmd.execute("report", results.toString()))
                .as("rebuilding replaces summary.md")
                .isZero();
    }

    @Test
    void readsBackEverythingARuleJudgesByFromWhatTheWriterWrote() throws IOException {
        IntentId id = new IntentId(UUID.fromString("00000000-0000-4000-8000-0000000000aa"));
        List<TrialResult> written = List.of(
                new TrialResult(
                        id,
                        List.of(
                                new Attempt(id, 1, Instant.EPOCH, new AttemptOutcome.TimedOut(Duration.ofSeconds(5))),
                                new Attempt(id, 2, Instant.EPOCH, new AttemptOutcome.ConnectionFailed("x")),
                                new Attempt(id, 3, Instant.EPOCH, new AttemptOutcome.HttpOutcome(425, Duration.ZERO))),
                        2,
                        new Money(new BigDecimal("2.00"), Currency.getInstance("EUR")),
                        Optional.empty(),
                        -5L),
                new TrialResult(
                        id,
                        List.of(
                                new Attempt(id, 1, Instant.EPOCH, new AttemptOutcome.HttpOutcome(201, Duration.ZERO)),
                                new Attempt(
                                        id,
                                        2,
                                        Instant.EPOCH,
                                        new AttemptOutcome.HttpOutcome(200, Duration.ZERO, true))),
                        1,
                        new Money(new BigDecimal("0.00"), Currency.getInstance("EUR")),
                        Optional.of(Duration.ofMillis(18)),
                        7L));
        Path file;
        try (ResultWriter out =
                ResultWriter.create(tmp, new ScenarioId("F1-S2"), new CellId("reference-postgres-r1"), "rt")) {
            for (TrialResult r : written) {
                out.write(r);
            }
            file = out.file();
        }
        // A row keeps each outcome's kind and status, not a timeout's length or a failure's reason.
        assertThat(ResultReader.read(file))
                .usingRecursiveFieldByFieldElementComparatorIgnoringFields(
                        "attempts.outcome.after", "attempts.outcome.reason")
                .containsExactlyElementsOf(written);
    }

    @Test
    void aDirectoryWithoutResultsIsRefused() throws IOException {
        assertThatIllegalStateException().isThrownBy(() -> Report.build(tmp)).withMessageContaining("no result files");
    }

    @Test
    void aRowThatIsNotWhatTheWriterWritesIsRefused() throws IOException {
        Path file = tmp.resolve("C0/reference-postgres-r1/bad.csv");
        Files.createDirectories(file.getParent());
        Files.writeString(
                file, ResultWriter.HEADER + "\n00000000-0000-4000-8000-000000000001,2,201,1,0.00 EUR,18,11\n");
        assertThatIllegalStateException()
                .isThrownBy(() -> Report.build(tmp))
                .withMessageContaining("bad.csv:2: 2 attempts but 1 statuses");
    }

    @Test
    void aRunThatStoppedBeforeItsFirstTrialIsListedWithoutAVerdict() throws IOException {
        String row = "\n00000000-0000-4000-8000-000000000001,1,201,%d,%s EUR,18,11\n";
        write("C0/fineract-postgres-r3-deposit/r.csv", ResultWriter.HEADER + row.formatted(1, "0.00"));
        write("F1-S3/fineract-postgres-r3-deposit/r.csv", ResultWriter.HEADER + row.formatted(2, "1.00"));
        write("F1-S5/fineract-postgres-r3-deposit/r.csv", ResultWriter.HEADER + "\n");

        String summary = SummaryMarkdown.document(Report.build(tmp));

        assertThat(summary)
                .contains("| C0 |")
                .doesNotContain("| F1-S5 |")
                .contains("Stopped before their first trial, no verdict: F1-S5");
    }

    @Test
    void aControlThatStoppedVoidsTheRun() throws IOException {
        String row = "\n00000000-0000-4000-8000-000000000001,1,201,%d,%s EUR,18,11\n";
        write("C0/fineract-postgres-r1-deposit/r.csv", ResultWriter.HEADER + "\n");
        write("F1-S3/fineract-postgres-r1-deposit/r.csv", ResultWriter.HEADER + row.formatted(2, "1.00"));
        write("F1-S1/fineract-postgres-r1-deposit/r.csv", ResultWriter.HEADER + row.formatted(1, "0.00"));

        assertThat(SummaryMarkdown.document(Report.build(tmp))).contains("controls failed: C0 stopped");
    }

    void write(String path, String content) throws IOException {
        Path file = tmp.resolve(path);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content);
    }

    /** Every result file's bytes and modification time. */
    static Map<Path, String> snapshot(Path dir) throws IOException {
        try (Stream<Path> files = Files.walk(dir)) {
            List<Path> csv = files.filter(p -> p.toString().endsWith(".csv")).toList();
            return csv.stream().collect(Collectors.toMap(p -> p, p -> {
                try {
                    FileTime modified = Files.getLastModifiedTime(p);
                    return Files.readString(p) + "@" + modified;
                } catch (IOException e) {
                    throw new java.io.UncheckedIOException(e);
                }
            }));
        }
    }

    static void copy(Path from, Path to) throws IOException {
        try (Stream<Path> files = Files.walk(from)) {
            for (Path p : files.toList()) {
                Path target = to.resolve(from.relativize(p).toString());
                if (Files.isDirectory(p)) {
                    Files.createDirectories(target);
                } else {
                    Files.copy(p, target);
                }
            }
        }
    }
}
