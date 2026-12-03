/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.runner;

import com.codeaiforge.pck.core.model.Attempt;
import com.codeaiforge.pck.core.model.AttemptOutcome;
import com.codeaiforge.pck.core.model.CellId;
import com.codeaiforge.pck.core.model.ScenarioId;
import com.codeaiforge.pck.core.scenario.TrialResult;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Clock;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Writes one run's raw results to {@code <results>/<scenario>/<cell>/<run>.csv}, one row per trial (PRODUCT.md §7).
 *
 * <p>Result files are written once (invariant 5): an existing file is never opened, rows are only appended while the
 * run lasts, and the file is made read-only when closed.
 *
 * <p>Columns: {@code intent_id, attempts, statuses, executions, drift, time_to_answer_ms, seed}. {@code statuses}
 * lists each attempt's outcome in order, separated by {@code ;}: the HTTP status, followed by {@code -replayed} if the
 * target marked the answer as served from its idempotency store, {@code timeout} or {@code connection-failed}. {@code drift} is the amount and its currency, for example {@code 0.00 EUR}. {@code
 * time_to_answer_ms} is empty when no definitive answer arrived in time.
 */
public final class ResultWriter implements AutoCloseable {

    static final String HEADER = "intent_id,attempts,statuses,executions,drift,time_to_answer_ms,seed";

    private static final Pattern RUN_LABEL = Pattern.compile("[A-Za-z0-9][A-Za-z0-9-]*");
    private static final DateTimeFormatter LABEL =
            DateTimeFormatter.ofPattern("uuuuMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC);

    private final Path file;
    private final BufferedWriter out;

    private ResultWriter(Path file, BufferedWriter out) {
        this.file = file;
        this.out = out;
    }

    /**
     * Creates the run's file and writes its header.
     *
     * @param run the run's label, letters, digits and dashes; see {@link #runLabel(Clock)}
     * @throws java.nio.file.FileAlreadyExistsException if the run's file exists: results are never overwritten
     */
    public static ResultWriter create(Path results, ScenarioId scenario, CellId cell, String run) throws IOException {
        if (run == null || !RUN_LABEL.matcher(run).matches()) {
            throw new IllegalArgumentException("invalid run label: " + run);
        }
        Path file = results.resolve(scenario.value()).resolve(cell.value()).resolve(run + ".csv");
        Files.createDirectories(file.getParent());
        BufferedWriter out = Files.newBufferedWriter(
                file, StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
        ResultWriter writer = new ResultWriter(file, out);
        writer.line(HEADER);
        return writer;
    }

    /** @return a run label from the clock's current instant, in UTC, for example {@code 20261201T120000Z} */
    public static String runLabel(Clock clock) {
        return LABEL.format(clock.instant());
    }

    /** @return the file this writer creates */
    public Path file() {
        return file;
    }

    /** Appends one trial's row and flushes it, so a run that stops keeps every finished trial. */
    public void write(TrialResult r) throws IOException {
        line(String.join(
                ",",
                r.intentId().value().toString(),
                Integer.toString(r.attempts().size()),
                r.attempts().stream().map(ResultWriter::status).collect(Collectors.joining(";")),
                Integer.toString(r.executions()),
                r.drift().amount().toPlainString() + " " + r.drift().currency().getCurrencyCode(),
                r.timeToDefinitiveAnswer().map(d -> Long.toString(d.toMillis())).orElse(""),
                Long.toString(r.seed())));
    }

    /** Closes the file and makes it read-only. */
    @Override
    public void close() throws IOException {
        out.close();
        if (!file.toFile().setReadOnly()) {
            throw new IOException("could not make " + file + " read-only");
        }
    }

    private void line(String s) throws IOException {
        out.write(s);
        out.write('\n');
        out.flush();
    }

    /** @return the attempt's outcome as a result file writes it */
    static String status(Attempt a) {
        return switch (a.outcome()) {
            case AttemptOutcome.HttpOutcome h -> h.label();
            case AttemptOutcome.TimedOut t -> "timeout";
            case AttemptOutcome.ConnectionFailed c -> "connection-failed";
        };
    }
}
