/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.runner;

import com.codeaiforge.pck.core.model.ScenarioId;
import com.codeaiforge.pck.scenarios.ScenarioCatalog;
import com.codeaiforge.pck.scenarios.ScenarioDescriptor;
import java.io.PrintWriter;
import java.nio.file.Path;
import java.util.Optional;
import java.util.concurrent.Callable;
import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Option;
import picocli.CommandLine.ParameterException;
import picocli.CommandLine.Parameters;
import picocli.CommandLine.Spec;

/**
 * The {@code pck} command line. Exit codes: {@value #OK} success, {@value #USAGE} usage error, {@value
 * #NOT_IMPLEMENTED} not implemented yet.
 */
@Command(
        name = "pck",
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

        @Option(names = "--target", required = true, description = "Target adapter name.")
        String target;

        @Override
        public Integer call() {
            return notImplemented(spec, "M1");
        }
    }

    enum Db {
        POSTGRES,
        MARIADB
    }

    @Command(name = "run", exitCodeOnInvalidInput = USAGE, description = "Run one scenario against a target.")
    static final class RunCommand implements Callable<Integer> {
        @Spec
        CommandSpec spec;

        @Parameters(index = "0", paramLabel = "<scenario-id>", converter = ScenarioIdConverter.class)
        ScenarioId scenario;

        @Option(names = "--target", required = true, description = "Target adapter name.")
        String target;

        @Option(
                names = "--db",
                defaultValue = "postgres",
                description = "postgres or mariadb (default: ${DEFAULT-VALUE}).")
        Db db;

        @Option(names = "--replicas", defaultValue = "1", description = "Target replicas, >= 1.")
        int replicas;

        @Option(names = "--n", defaultValue = "1", description = "Trials, >= 1.")
        int n;

        @Override
        public Integer call() {
            if (ScenarioCatalog.find(scenario).isEmpty()) {
                throw new ParameterException(spec.commandLine(), "Unknown scenario: " + scenario.value());
            }
            if (n < 1) {
                throw new ParameterException(spec.commandLine(), "--n must be >= 1: " + n);
            }
            if (replicas < 1) {
                throw new ParameterException(spec.commandLine(), "--replicas must be >= 1: " + replicas);
            }
            return notImplemented(spec, "M1");
        }
    }

    @Command(name = "report", exitCodeOnInvalidInput = USAGE, description = "Build summary.md from raw results.")
    static final class ReportCommand implements Callable<Integer> {
        @Spec
        CommandSpec spec;

        @Parameters(index = "0", paramLabel = "<dir>")
        Path dir;

        @Override
        public Integer call() {
            return notImplemented(spec, "M1");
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
