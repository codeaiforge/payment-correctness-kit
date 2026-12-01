/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.runner;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import com.codeaiforge.pck.core.intent.AttemptGate;
import com.codeaiforge.pck.core.model.AccountRef;
import com.codeaiforge.pck.core.model.Attempt;
import com.codeaiforge.pck.core.model.AttemptOutcome;
import com.codeaiforge.pck.core.model.AttemptOutcome.ConnectionFailed;
import com.codeaiforge.pck.core.model.AttemptOutcome.HttpOutcome;
import com.codeaiforge.pck.core.model.AttemptOutcome.TimedOut;
import com.codeaiforge.pck.core.model.CellId;
import com.codeaiforge.pck.core.model.Intent;
import com.codeaiforge.pck.core.model.IntentId;
import com.codeaiforge.pck.core.model.KeyPolicy;
import com.codeaiforge.pck.core.model.Money;
import com.codeaiforge.pck.core.model.Operation;
import com.codeaiforge.pck.core.model.OperationKind;
import com.codeaiforge.pck.core.model.ScenarioId;
import com.codeaiforge.pck.core.scenario.Family;
import com.codeaiforge.pck.core.scenario.Scenario;
import com.codeaiforge.pck.core.scenario.TrialContext;
import com.codeaiforge.pck.core.scenario.TrialResult;
import com.codeaiforge.pck.core.seed.Seeds;
import com.codeaiforge.pck.core.target.CommitSignal;
import com.codeaiforge.pck.core.target.LedgerOracle;
import com.codeaiforge.pck.core.target.TargetAdapter;
import com.codeaiforge.pck.core.target.TargetConfig;
import com.codeaiforge.pck.core.target.TargetHandle;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Currency;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.ToLongFunction;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class TrialLoopTest {

    static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-01T12:00:00Z"), ZoneOffset.UTC);
    static final ScenarioId SCENARIO = new ScenarioId("F1-S2");
    static final CellId CELL = new CellId("reference-postgres-r1");
    static final Money ZERO = new Money(new BigDecimal("0.00"), Currency.getInstance("EUR"));

    @TempDir
    Path results;

    /** Logs an intent drawn from the trial's generator and sends one attempt through the gate. */
    static final class StandInScenario implements Scenario {
        final ToLongFunction<TrialContext> reportedSeed;
        final boolean logIntent;

        StandInScenario(ToLongFunction<TrialContext> reportedSeed, boolean logIntent) {
            this.reportedSeed = reportedSeed;
            this.logIntent = logIntent;
        }

        StandInScenario() {
            this(TrialContext::seed, true);
        }

        @Override
        public ScenarioId id() {
            return SCENARIO;
        }

        @Override
        public Family family() {
            return Family.F1;
        }

        @Override
        public String question() {
            return "stand-in";
        }

        @Override
        public TrialResult runTrial(TrialContext ctx) {
            IntentId id = IntentId.random(ctx.random());
            Operation op = new Operation(
                    id,
                    OperationKind.TRANSFER,
                    new AccountRef("a"),
                    Optional.of(new AccountRef("b")),
                    new Money(BigDecimal.ONE, Currency.getInstance("EUR")));
            if (logIntent) {
                ctx.intentLog()
                        .record(new Intent(
                                op, new KeyPolicy.NoKey(), ctx.clock().instant()));
            }
            Attempt attempt = logIntent
                    ? new AttemptGate(ctx.intentLog(), ctx.clock())
                            .permit(id, 1, () -> new HttpOutcome(201, Duration.ZERO))
                    : new Attempt(id, 1, ctx.clock().instant(), new HttpOutcome(201, Duration.ZERO));
            return new TrialResult(
                    id, List.of(attempt), 1, ZERO, Optional.of(Duration.ofMillis(15)), reportedSeed.applyAsLong(ctx));
        }
    }

    static final class StandInHandle implements TargetHandle {
        @Override
        public URI baseUri() {
            return URI.create("http://localhost:1");
        }

        @Override
        public void close() {}
    }

    static final class StandInAdapter implements TargetAdapter {
        @Override
        public String name() {
            return "stand-in";
        }

        @Override
        public TargetHandle start(TargetConfig config) {
            return new StandInHandle();
        }

        @Override
        public Operation operation(TargetHandle t, IntentId id) {
            throw new UnsupportedOperationException();
        }

        @Override
        public AttemptOutcome send(TargetHandle t, URI e, Operation o, KeyPolicy k, Duration timeout) {
            throw new UnsupportedOperationException();
        }

        @Override
        public LedgerOracle oracle(TargetHandle t) {
            throw new UnsupportedOperationException();
        }

        @Override
        public CommitSignal commitSignal(TargetHandle t) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void close() {}
    }

    static TrialLoop.Target target() {
        StandInHandle handle = new StandInHandle();
        return new TrialLoop.Target(new StandInAdapter(), handle, handle.baseUri());
    }

    List<String> run(Scenario scenario, int n, String label) throws IOException {
        Path file;
        try (ResultWriter out = ResultWriter.create(results, SCENARIO, CELL, label)) {
            new TrialLoop(CLOCK).run(scenario, CELL, n, target(), out);
            file = out.file();
        }
        return Files.readAllLines(file);
    }

    @Test
    void writesAHeaderAndOneRowPerTrialWithItsDerivedSeed() throws IOException {
        List<String> lines = run(new StandInScenario(), 3, "run-1");
        assertThat(lines).hasSize(4);
        assertThat(lines.get(0)).isEqualTo("intent_id,attempts,statuses,executions,drift,time_to_answer_ms,seed");
        for (int i = 0; i < 3; i++) {
            assertThat(lines.get(i + 1)).endsWith(",1,201,1,0.00 EUR,15," + Seeds.derive(SCENARIO, CELL, i));
        }
        assertThat(results.resolve("F1-S2/reference-postgres-r1/run-1.csv")).exists();
    }

    @Test
    void theSameSeedsReproduceTheSameIntentsAndRows() throws IOException {
        List<String> first = run(new StandInScenario(), 5, "run-1");
        List<String> second = run(new StandInScenario(), 5, "run-2");
        assertThat(second).isEqualTo(first);
        assertThat(first.stream().skip(1).map(l -> l.substring(0, 36)).distinct())
                .hasSize(5);
    }

    @Test
    void rowFormatForEveryOutcome() throws IOException {
        IntentId id = new IntentId(UUID.fromString("00000000-0000-4000-8000-000000000001"));
        Path file;
        try (ResultWriter out = ResultWriter.create(results, SCENARIO, CELL, "formats")) {
            out.write(new TrialResult(
                    id,
                    List.of(
                            new Attempt(id, 1, Instant.EPOCH, new TimedOut(Duration.ofSeconds(3))),
                            new Attempt(id, 2, Instant.EPOCH, new ConnectionFailed("ConnectException")),
                            new Attempt(id, 3, Instant.EPOCH, new HttpOutcome(201, Duration.ofMillis(9)))),
                    2,
                    new Money(new BigDecimal("-1.00"), Currency.getInstance("EUR")),
                    Optional.of(Duration.ofMillis(3456)),
                    -42L));
            file = out.file();
        }
        assertThat(Files.readAllLines(file))
                .containsExactly(
                        ResultWriter.HEADER,
                        "00000000-0000-4000-8000-000000000001,3,timeout;connection-failed;201,2,-1.00 EUR,3456,-42");
    }

    @Test
    void noDefinitiveAnswerLeavesTheTimeEmpty() throws IOException {
        IntentId id = new IntentId(UUID.fromString("00000000-0000-4000-8000-000000000002"));
        Path file;
        try (ResultWriter out = ResultWriter.create(results, SCENARIO, CELL, "unanswered")) {
            out.write(new TrialResult(
                    id,
                    List.of(new Attempt(id, 1, Instant.EPOCH, new TimedOut(Duration.ofSeconds(5)))),
                    1,
                    new Money(new BigDecimal("0.00"), Currency.getInstance("EUR")),
                    Optional.empty(),
                    7L));
            file = out.file();
        }
        assertThat(Files.readAllLines(file).get(1))
                .isEqualTo("00000000-0000-4000-8000-000000000002,1,timeout,1,0.00 EUR,,7");
    }

    @Test
    void resultFilesAreWrittenOnceAndLeftReadOnly() throws IOException {
        run(new StandInScenario(), 1, "once");
        Path file = results.resolve("F1-S2/reference-postgres-r1/once.csv");
        assertThat(Files.isWritable(file)).isFalse();
        assertThatExceptionOfType(FileAlreadyExistsException.class)
                .isThrownBy(() -> ResultWriter.create(results, SCENARIO, CELL, "once"));
    }

    @Test
    void aTrialReportingAnotherSeedStopsTheRun() {
        assertThatIllegalStateException()
                .isThrownBy(() -> run(new StandInScenario(ctx -> ctx.seed() + 1, true), 2, "bad-seed"))
                .withMessageContaining("seed");
    }

    @Test
    void aTrialWhoseIntentWasNeverLoggedStopsTheRun() {
        assertThatIllegalStateException()
                .isThrownBy(() -> run(new StandInScenario(TrialContext::seed, false), 1, "unlogged"))
                .withMessageContaining("never logged");
    }

    @Test
    void runLabelsAndArguments() {
        assertThat(ResultWriter.runLabel(CLOCK)).isEqualTo("20261201T120000Z");
        assertThatIllegalArgumentException().isThrownBy(() -> ResultWriter.create(results, SCENARIO, CELL, "../x"));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new TrialLoop(CLOCK).run(new StandInScenario(), CELL, 0, target(), null));
    }
}
