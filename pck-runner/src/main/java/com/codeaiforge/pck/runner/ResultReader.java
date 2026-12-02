/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.runner;

import com.codeaiforge.pck.core.model.Attempt;
import com.codeaiforge.pck.core.model.AttemptOutcome;
import com.codeaiforge.pck.core.model.IntentId;
import com.codeaiforge.pck.core.model.Money;
import com.codeaiforge.pck.core.scenario.TrialResult;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Currency;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Reads back what {@link ResultWriter} wrote. The file is only read, never modified (invariant 5).
 *
 * <p>A row keeps less than the trial had: each attempt's outcome survives as its status, but not when it was sent or
 * how long it took. Read-back attempts carry {@link Instant#EPOCH} and zero durations; everything a {@code Rule}
 * judges by (executions, drift, whether a definitive answer arrived) is exact.
 */
final class ResultReader {

    private ResultReader() {}

    /**
     * @return one result per row, in file order
     * @throws IllegalStateException if the header or a row is not what {@link ResultWriter} writes
     */
    static List<TrialResult> read(Path file) throws IOException {
        List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        if (lines.isEmpty() || !lines.getFirst().equals(ResultWriter.HEADER)) {
            throw new IllegalStateException(file + ": not a result file, header is not " + ResultWriter.HEADER);
        }
        List<TrialResult> results = new ArrayList<>();
        for (int i = 1; i < lines.size(); i++) {
            try {
                results.add(row(lines.get(i)));
            } catch (RuntimeException e) {
                throw new IllegalStateException(file + ":" + (i + 1) + ": " + e.getMessage(), e);
            }
        }
        return results;
    }

    private static TrialResult row(String line) {
        String[] f = line.split(",", -1);
        if (f.length != 7) {
            throw new IllegalArgumentException("expected 7 columns, found " + f.length);
        }
        IntentId id = new IntentId(UUID.fromString(f[0]));
        String[] statuses = f[2].split(";");
        if (statuses.length != Integer.parseInt(f[1])) {
            throw new IllegalArgumentException(f[1] + " attempts but " + statuses.length + " statuses");
        }
        List<Attempt> attempts = new ArrayList<>();
        for (int a = 0; a < statuses.length; a++) {
            attempts.add(new Attempt(id, a + 1, Instant.EPOCH, outcome(statuses[a])));
        }
        String[] drift = f[4].split(" ");
        if (drift.length != 2) {
            throw new IllegalArgumentException("drift is not '<amount> <currency>': " + f[4]);
        }
        return new TrialResult(
                id,
                attempts,
                Integer.parseInt(f[3]),
                new Money(new BigDecimal(drift[0]), Currency.getInstance(drift[1])),
                f[5].isEmpty() ? Optional.empty() : Optional.of(Duration.ofMillis(Long.parseLong(f[5]))),
                Long.parseLong(f[6]));
    }

    private static final String REPLAYED = "-replayed";

    private static AttemptOutcome outcome(String status) {
        return switch (status) {
            case "timeout" -> new AttemptOutcome.TimedOut(Duration.ZERO);
            case "connection-failed" -> new AttemptOutcome.ConnectionFailed("connection-failed");
            default ->
                status.endsWith(REPLAYED)
                        ? new AttemptOutcome.HttpOutcome(
                                Integer.parseInt(status.substring(0, status.length() - REPLAYED.length())),
                                Duration.ZERO,
                                true)
                        : new AttemptOutcome.HttpOutcome(Integer.parseInt(status), Duration.ZERO);
        };
    }
}
