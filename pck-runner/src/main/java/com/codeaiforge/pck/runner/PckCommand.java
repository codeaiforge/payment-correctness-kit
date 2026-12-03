/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.runner;

import com.codeaiforge.pck.core.model.CellId;
import com.codeaiforge.pck.core.model.ScenarioId;
import com.codeaiforge.pck.core.scenario.TrialResult;
import com.codeaiforge.pck.core.scenario.Verdict;
import com.codeaiforge.pck.core.target.Environment;
import com.codeaiforge.pck.core.target.IdempotencyBypass;
import com.codeaiforge.pck.core.target.TargetAdapter;
import com.codeaiforge.pck.core.target.TargetConfig;
import com.codeaiforge.pck.core.target.TargetHandle;
import com.codeaiforge.pck.faults.FaultInjector;
import com.codeaiforge.pck.faults.FaultProxy;
import com.codeaiforge.pck.faults.ToxiproxyFaultInjector;
import com.codeaiforge.pck.report.RunSummary;
import com.codeaiforge.pck.report.SummaryJson;
import com.codeaiforge.pck.report.SummaryMarkdown;
import com.codeaiforge.pck.scenarios.Control;
import com.codeaiforge.pck.scenarios.Question;
import com.codeaiforge.pck.scenarios.ScenarioCatalog;
import com.codeaiforge.pck.scenarios.ScenarioDescriptor;
import java.io.IOException;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.ServiceLoader;
import java.util.concurrent.Callable;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.Mixin;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Option;
import picocli.CommandLine.ParameterException;
import picocli.CommandLine.Parameters;
import picocli.CommandLine.Spec;

/**
 * The {@code pck} command line. Exit codes: {@value #OK} success, {@value #USAGE} usage error, {@value
 * #NOT_IMPLEMENTED} not implemented yet, {@value #CONTROLS_FAILED} a control failed and the run is void, {@value
 * #REFUTED} the scenario's event occurred.
 *
 * <p>Adapters are found by name with {@link ServiceLoader} (ADR-0009): the runner never references an adapter class.
 */
@Command(
        name = "pck",
        // Inherited, so every subcommand answers --help and --version too.
        scope = CommandLine.ScopeType.INHERIT,
        mixinStandardHelpOptions = true,
        versionProvider = PckCommand.ManifestVersion.class,
        exitCodeOnInvalidInput = PckCommand.USAGE,
        description = "Prove your payments stay correct when things fail.",
        subcommands = {
            PckCommand.ListCommand.class,
            PckCommand.ControlsCommand.class,
            PckCommand.RunCommand.class,
            PckCommand.ReportCommand.class
        })
public final class PckCommand implements Runnable {

    static final int OK = 0;
    static final int USAGE = 1;
    static final int NOT_IMPLEMENTED = 2;
    static final int CONTROLS_FAILED = 3;
    static final int REFUTED = 4;

    @Spec
    CommandSpec spec;

    public static void main(String[] args) {
        System.exit(commandLine().execute(args));
    }

    /** @return the configured command line, for {@code main} and tests */
    static CommandLine commandLine() {
        return new CommandLine(new PckCommand()).setCaseInsensitiveEnumValuesAllowed(true);
    }

    @Override
    public void run() {
        throw new ParameterException(spec.commandLine(), "Missing required subcommand");
    }

    static int notImplemented(CommandSpec spec, String milestone) {
        spec.commandLine().getErr().println("not implemented yet (milestone " + milestone + ")");
        return NOT_IMPLEMENTED;
    }

    /**
     * @return the adapter registered under {@code name}; every other one found is closed
     * @throws ParameterException if none is
     */
    static TargetAdapter adapter(CommandSpec spec, String name) {
        List<TargetAdapter> all = ServiceLoader.load(TargetAdapter.class).stream()
                .map(ServiceLoader.Provider::get)
                .toList();
        TargetAdapter found = null;
        for (TargetAdapter a : all) {
            if (found == null && a.name().equals(name)) {
                found = a;
            } else {
                a.close();
            }
        }
        if (found == null) {
            throw new ParameterException(
                    spec.commandLine(),
                    "Unknown target: " + name + " (available: "
                            + all.stream().map(TargetAdapter::name).sorted().collect(Collectors.joining(", "))
                            + ")");
        }
        return found;
    }

    /**
     * Starts the target behind a fault proxy, runs both controls and prints each result; then, if both passed, runs
     * {@code question} and prints its verdict. Every result file of the run shares one label.
     *
     * @param question the scenario to answer after the controls, if any
     * @return {@value #OK} if everything passed or held, {@value #CONTROLS_FAILED} if the run is void, {@value
     *     #REFUTED} if the scenario's event occurred
     */
    static int runControlsThen(
            CommandSpec spec,
            TargetAdapter adapter,
            CellOptions cellOptions,
            int n,
            Path results,
            Optional<Function<FaultInjector, Question>> question)
            throws IOException {
        Clock clock = Clock.systemUTC();
        CellId cell = cellOptions.id(adapter.name());
        // A target the adapter starts itself is TEST. One it attaches to takes its environment from --environment,
        // which has no default; the adapter refuses to attach without it (invariant 7, ADR-0030).
        TargetConfig config = new TargetConfig(
                adapter.name(),
                cellOptions.environment == null ? Environment.TEST : cellOptions.environment,
                cellOptions.properties(n, question.isPresent()));
        if (cellOptions.seededDefect) {
            Optional<IdempotencyBypass> bypass = adapter.idempotencyBypass();
            if (bypass.isEmpty()) {
                adapter.close();
                spec.commandLine()
                        .getErr()
                        .println(adapter.name() + " has no seeded-defect mode; drop --seeded-defect");
                return USAGE;
            }
            // Before the start: a target whose defect is a separate build chooses its image then (ADR-0024).
            bypass.get().enable();
        }
        TargetHandle handle;
        try {
            handle = adapter.start(config);
        } catch (IllegalArgumentException e) {
            // The adapter refused its configuration before starting anything: a usage error, not a failed run.
            adapter.close();
            spec.commandLine().getErr().println(adapter.name() + ": " + e.getMessage());
            return USAGE;
        }
        try (adapter;
                handle;
                FaultProxy proxy = FaultProxy.start(handle.baseUri())) {
            TrialLoop loop = new TrialLoop(clock);
            TrialLoop.Target target = new TrialLoop.Target(adapter, handle, proxy.uri());
            FaultInjector faults = new ToxiproxyFaultInjector(proxy, adapter.commitSignal(handle));
            Optional<Question> scenario = question.map(q -> q.apply(faults));
            Optional<String> unsupported = scenario.flatMap(q -> q.unsupportedOn(adapter, handle));
            if (unsupported.isPresent()) {
                spec.commandLine().getErr().println(unsupported.get());
                return USAGE;
            }
            String run = ResultWriter.runLabel(clock);
            ControlGate.Outcome outcome = ControlGate.run(loop, target, faults, cell, n, results, run);
            PrintWriter out = spec.commandLine().getOut();
            for (Control.Result r : outcome.results()) {
                out.printf("%-6s %-7s %s%n", r.id().value(), r.passed() ? "pass" : "FAIL", r.evidence());
            }
            Optional<Verdict.Void> voided = outcome.voided();
            int exit = voided.isPresent() ? CONTROLS_FAILED : OK;
            if (voided.isEmpty() && scenario.isPresent()) {
                Question q = scenario.get();
                List<TrialResult> trials;
                try (ResultWriter writer = ResultWriter.create(results, q.id(), cell, run)) {
                    trials = loop.run(q, cell, n, target, writer);
                }
                String id = q.id().value();
                exit = switch (q.judge(trials)) {
                    case Verdict.Holds h -> {
                        out.printf("%-6s %-7s %s%n", id, "holds", h.summary());
                        yield OK;
                    }
                    case Verdict.Refuted r -> {
                        out.printf("%-6s %-7s %s%n", id, "REFUTED", r.summary());
                        yield REFUTED;
                    }
                    case Verdict.Void v -> throw new IllegalStateException("judged after passing controls: " + v);
                };
            }
            out.printf("results: %s%n", results.resolve("<scenario>").resolve(cell.value()));
            out.flush();
            voided.ifPresent(v -> spec.commandLine().getErr().println("VOID: " + v.reason()));
            return exit;
        }
    }

    /** Reads the version from the jar manifest. */
    static final class ManifestVersion implements CommandLine.IVersionProvider {
        @Override
        public String[] getVersion() {
            String v = Optional.ofNullable(PckCommand.class.getPackage().getImplementationVersion())
                    .orElse("unknown");
            return new String[] {"pck " + v};
        }
    }

    @Command(name = "list", exitCodeOnInvalidInput = USAGE, description = "List the scenario catalogue.")
    static final class ListCommand implements Callable<Integer> {
        @Spec
        CommandSpec spec;

        @Override
        public Integer call() {
            PrintWriter out = spec.commandLine().getOut();
            String row = "%-6s %-8s %-8s %s%n";
            out.printf(row, "ID", "FAMILY", "CONTROL", "TITLE");
            for (ScenarioDescriptor d : ScenarioCatalog.all()) {
                out.printf(row, d.id().value(), d.family(), d.control() ? "yes" : "no", d.title());
            }
            out.flush();
            return OK;
        }
    }

    @Command(
            name = "controls",
            exitCodeOnInvalidInput = USAGE,
            description = "Run the negative (C0) and positive (F1-S3) controls.")
    static final class ControlsCommand implements Callable<Integer> {
        @Spec
        CommandSpec spec;

        @Mixin
        CellOptions cell;

        @Option(names = "--n", defaultValue = "1", description = "Trials per control, >= 1.")
        int n;

        @Option(names = "--results", defaultValue = "results", description = "Results directory.")
        Path results;

        @Override
        public Integer call() throws IOException {
            if (n < 1) {
                throw new ParameterException(spec.commandLine(), "--n must be >= 1: " + n);
            }
            cell.validate(spec);
            TargetAdapter adapter = adapter(spec, cell.target);
            return runControlsThen(spec, adapter, cell, n, results, Optional.empty());
        }
    }

    enum Db {
        POSTGRES,
        MARIADB
    }

    /**
     * The flags that name a cell (ADR-0016): {@code <target>-<db>-r<replicas>}, plus {@code -<endpoint>} for a target
     * that runs one of several endpoints (ADR-0013). Timeout and retry policy are not among them: they are fixed in the
     * kit, so no cell can change them.
     */
    static final class CellOptions {

        private static final Pattern ENDPOINT = Pattern.compile("[a-z][a-z0-9]*");
        private static final Pattern CONFIG = Pattern.compile("([a-z][a-z0-9-]*)\\.ya?ml");

        @Option(names = "--target", required = true, description = "Target adapter name.")
        String target;

        @Option(
                names = "--db",
                defaultValue = "postgres",
                description = "postgres or mariadb (default: ${DEFAULT-VALUE}).")
        Db db;

        @Option(names = "--replicas", defaultValue = "1", description = "Target replicas, >= 1.")
        int replicas;

        @Option(
                names = "--seeded-defect",
                description = "Run the target with its idempotency deliberately broken, to prove the oracle detects"
                        + " duplicates; the cell id ends in -seeded-defect.")
        boolean seededDefect;

        @Option(
                names = "--endpoint",
                description = "The endpoint every trial uses, for targets with several (fineract: repayment, deposit,"
                        + " transfer).")
        String endpoint;

        @Option(
                names = "--environment",
                description = "TEST or STAGING: where a target pck attaches to by URL runs. Required for such a target,"
                        + " refused for one pck starts itself; PRODUCTION is always refused (ADR-0030).")
        Environment environment;

        @Option(
                names = "--config",
                description = "The target's YAML file, for generic-rest; the cell is named after the file, not the"
                        + " adapter (ADR-0028).")
        Path config;

        void validate(CommandSpec spec) {
            if (replicas < 1) {
                throw new ParameterException(spec.commandLine(), "--replicas must be >= 1: " + replicas);
            }
            if (endpoint != null && !ENDPOINT.matcher(endpoint).matches()) {
                throw new ParameterException(spec.commandLine(), "--endpoint must be lower-case letters and digits");
            }
            if (environment == Environment.PRODUCTION) {
                throw new ParameterException(
                        spec.commandLine(), "--environment PRODUCTION is refused: pck never runs against production");
            }
            if (config != null
                    && !CONFIG.matcher(config.getFileName().toString()).matches()) {
                throw new ParameterException(
                        spec.commandLine(), "--config must name a <lower-case-name>.yaml file: " + config);
            }
        }

        /** The target named by {@code --config}'s file, else the adapter's name. */
        CellId id(String adapterName) {
            String target = config == null
                    ? adapterName
                    : CONFIG.matcher(config.getFileName().toString()).replaceFirst("$1");
            return new CellId(target + "-" + db.name().toLowerCase(Locale.ROOT) + "-r" + replicas
                    + (endpoint == null ? "" : "-" + endpoint)
                    + (seededDefect ? "-seeded-defect" : ""));
        }

        /**
         * What the adapter is told: {@code trials}, how many operations the run will ask it for (both controls, then
         * the scenario, {@code n} each), {@code db}, {@code replicas}, and {@code endpoint} if given. An adapter refuses what it
         * cannot honour.
         */
        Map<String, String> properties(int n, boolean scenario) {
            Map<String, String> p = new HashMap<>();
            p.put("trials", Integer.toString(n * (2 + (scenario ? 1 : 0))));
            p.put("db", db.name().toLowerCase(Locale.ROOT));
            p.put("replicas", Integer.toString(replicas));
            if (endpoint != null) {
                p.put("endpoint", endpoint);
            }
            if (config != null) {
                p.put("config", config.toAbsolutePath().toString());
            }
            if (environment != null) {
                p.put("environment", environment.name());
            }
            return p;
        }
    }

    @Command(name = "run", exitCodeOnInvalidInput = USAGE, description = "Run one scenario against a target.")
    static final class RunCommand implements Callable<Integer> {
        @Spec
        CommandSpec spec;

        @Parameters(index = "0", paramLabel = "<scenario-id>", converter = ScenarioIdConverter.class)
        ScenarioId scenario;

        @Mixin
        CellOptions cell;

        @Option(names = "--n", defaultValue = "1", description = "Trials, >= 1; the controls run as many.")
        int n;

        @Option(names = "--results", defaultValue = "results", description = "Results directory.")
        Path results;

        @Override
        public Integer call() throws IOException {
            if (ScenarioCatalog.find(scenario).isEmpty()) {
                throw new ParameterException(spec.commandLine(), "Unknown scenario: " + scenario.value());
            }
            if (n < 1) {
                throw new ParameterException(spec.commandLine(), "--n must be >= 1: " + n);
            }
            cell.validate(spec);
            TargetAdapter adapter = adapter(spec, cell.target);
            // A control is run by the gate itself; any other scenario follows it, and only if both controls passed.
            boolean control = ScenarioCatalog.find(scenario).orElseThrow().control();
            Optional<Function<FaultInjector, Question>> question = Question.find(scenario);
            if (!control && question.isEmpty()) {
                adapter.close();
                return notImplemented(spec, "M1");
            }
            return runControlsThen(spec, adapter, cell, n, results, question);
        }
    }

    @Command(
            name = "report",
            exitCodeOnInvalidInput = USAGE,
            description = "Build summary.md and summary.json from raw results.")
    static final class ReportCommand implements Callable<Integer> {
        @Spec
        CommandSpec spec;

        @Parameters(index = "0", paramLabel = "<dir>")
        Path dir;

        @Override
        public Integer call() throws IOException {
            if (!Files.isDirectory(dir)) {
                throw new ParameterException(spec.commandLine(), "Not a directory: " + dir);
            }
            List<RunSummary> runs;
            try {
                runs = Report.build(dir);
            } catch (IllegalStateException e) {
                spec.commandLine().getErr().println(e.getMessage());
                return USAGE;
            }
            // Both are derived from the result files, which stay untouched, so rebuilding them replaces them.
            Path md = dir.resolve("summary.md");
            Path json = dir.resolve("summary.json");
            Files.writeString(md, SummaryMarkdown.document(runs), StandardCharsets.UTF_8);
            Files.writeString(json, SummaryJson.render(runs), StandardCharsets.UTF_8);
            spec.commandLine().getOut().println("summary: " + md + ", " + json);
            return OK;
        }
    }

    static final class ScenarioIdConverter implements CommandLine.ITypeConverter<ScenarioId> {
        @Override
        public ScenarioId convert(String value) {
            try {
                return new ScenarioId(value);
            } catch (IllegalArgumentException e) {
                throw new CommandLine.TypeConversionException(e.getMessage());
            }
        }
    }
}
