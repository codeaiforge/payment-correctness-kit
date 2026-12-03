/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.adapter.genericrest;

import com.codeaiforge.pck.core.model.AccountRef;
import com.codeaiforge.pck.core.model.AttemptOutcome;
import com.codeaiforge.pck.core.model.AttemptOutcome.ConnectionFailed;
import com.codeaiforge.pck.core.model.AttemptOutcome.HttpOutcome;
import com.codeaiforge.pck.core.model.AttemptOutcome.TimedOut;
import com.codeaiforge.pck.core.model.IntentId;
import com.codeaiforge.pck.core.model.KeyPolicy;
import com.codeaiforge.pck.core.model.Money;
import com.codeaiforge.pck.core.model.Operation;
import com.codeaiforge.pck.core.model.OperationKind;
import com.codeaiforge.pck.core.target.CommitSignal;
import com.codeaiforge.pck.core.target.EnvironmentGuard;
import com.codeaiforge.pck.core.target.IdempotencyBypass;
import com.codeaiforge.pck.core.target.LedgerOracle;
import com.codeaiforge.pck.core.target.TargetAdapter;
import com.codeaiforge.pck.core.target.TargetConfig;
import com.codeaiforge.pck.core.target.TargetHandle;
import com.codeaiforge.pck.oracle.JdbcCommitSignal;
import com.codeaiforge.pck.oracle.JdbcLedgerOracle;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.sql.SQLException;
import java.time.Duration;
import java.util.Currency;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import javax.sql.DataSource;
import org.mariadb.jdbc.MariaDbDataSource;
import org.postgresql.ds.PGSimpleDataSource;

/**
 * A target adapter configured by YAML ({@link GenericRestConfig}) instead of code, for simple REST systems. The runner
 * passes the file as the {@code config} property ({@code --config}), and the cell is named after it (ADR-0028).
 *
 * <ul>
 *   <li>One operation is one request built from the YAML template. With a counterparty it is a {@link
 *       OperationKind#TRANSFER}, without one a {@link OperationKind#DEPOSIT} to the account.
 *   <li>{@link KeyPolicy.NoKey} sends a fresh key per attempt, as the reference adapter does (ADR-0003): a target
 *       that requires a key still sees every retry as new.
 *   <li>The commit signal is the executions query itself (ADR-0027): an intent has committed once it counts at least
 *       one execution.
 *   <li>Response bodies are discarded unread; they are never stored or logged.
 * </ul>
 */
public final class GenericRestAdapter implements TargetAdapter {

    private static final Duration COMMIT_READ_INTERVAL = Duration.ofMillis(10);

    private final HttpClient http = HttpClient.newHttpClient();
    private final Map<IntentId, AtomicInteger> freshKeys = new ConcurrentHashMap<>();
    private final AtomicBoolean bypassed = new AtomicBoolean();
    private final Map<String, String> environment;
    private GenericRestConfig config;

    /** Reads the oracle's credentials for a target given by URL from the process's environment. */
    public GenericRestAdapter() {
        this(System.getenv());
    }

    /** @param environment where {@code PCK_ORACLE_USER} and {@code PCK_ORACLE_PASSWORD} are read from */
    GenericRestAdapter(Map<String, String> environment) {
        this.environment = Map.copyOf(environment);
    }

    @Override
    public String name() {
        return "generic-rest";
    }

    /**
     * Loads the YAML named by the {@code config} property, then starts its Compose file, or attaches to its URL. A
     * target pck starts is TEST and refuses an {@code environment} property; one it attaches to requires it (ADR-0030).
     *
     * @throws IllegalArgumentException if the configuration is missing or invalid, or a cell flag cannot be honoured
     */
    @Override
    public TargetHandle start(TargetConfig target) {
        EnvironmentGuard.requireNonProduction(target);
        Map<String, String> p = target.properties();
        String file = p.get("config");
        if (file == null) {
            throw new IllegalArgumentException("generic-rest needs --config <file.yaml>");
        }
        if (p.containsKey("endpoint")) {
            throw new IllegalArgumentException(
                    "a generic-rest target has the one operation its YAML describes; drop" + " --endpoint");
        }
        if (!p.getOrDefault("replicas", "1").equals("1")) {
            throw new IllegalArgumentException("a generic-rest target runs as its Compose file says; drop --replicas");
        }
        Path yaml = Path.of(file).toAbsolutePath();
        try {
            config = GenericRestConfig.load(yaml);
        } catch (IOException e) {
            throw new IllegalArgumentException("cannot read " + yaml + ": " + e.getMessage(), e);
        }
        String db = p.getOrDefault("db", "postgres");
        if (!config.oracle().datasource().startsWith("jdbc:" + (db.equals("postgres") ? "postgresql" : db) + ":")) {
            throw new IllegalArgumentException("--db " + db + " does not match oracle.datasource "
                    + config.oracle().datasource());
        }
        if (config.start().compose() != null) {
            if (p.containsKey("environment")) {
                throw new IllegalArgumentException(
                        "pck starts this target from its Compose file, so it is TEST; drop --environment");
            }
            return ComposeTarget.start(yaml.resolveSibling(config.start().compose()), config);
        }
        return attach(config, p.get("environment"));
    }

    /** Attaches to a running environment; checks everything before the first request, and sends none. */
    private UrlTarget attach(GenericRestConfig config, String environment) {
        if (environment == null) {
            // The environment the guard checked is the runner's default for targets it starts; this one it did not.
            throw new IllegalArgumentException(
                    "start.url attaches to an environment pck did not start: say which with --environment TEST or"
                            + " STAGING");
        }
        URI base = URI.create(config.start().url());
        if (base.getPort() < 0 || !base.getScheme().startsWith("http")) {
            throw new IllegalArgumentException("start.url needs http or https and an explicit port: " + base);
        }
        if (config.oracle().datasource().contains("{{")) {
            throw new IllegalArgumentException("with start.url, oracle.datasource is the database's own JDBC URL");
        }
        String user = this.environment.get(ComposeTarget.USER_VARIABLE);
        String password = this.environment.get(ComposeTarget.PASSWORD_VARIABLE);
        if (user == null || user.isBlank() || password == null) {
            throw new IllegalArgumentException(
                    "start.url needs PCK_ORACLE_USER and PCK_ORACLE_PASSWORD in the environment: a database user that"
                            + " may only read");
        }
        return new UrlTarget(base, config.oracle().datasource(), user, password);
    }

    @Override
    public Operation operation(TargetHandle target, IntentId intentId) {
        own(target);
        GenericRestConfig.OperationTemplate op = config.operation();
        Optional<AccountRef> counterparty =
                Optional.ofNullable(op.counterparty()).map(AccountRef::new);
        return new Operation(
                intentId,
                counterparty.isPresent() ? OperationKind.TRANSFER : OperationKind.DEPOSIT,
                new AccountRef(op.account()),
                counterparty,
                new Money(op.amount(), Currency.getInstance(op.currency())));
    }

    @Override
    public AttemptOutcome send(
            TargetHandle target, URI endpoint, Operation operation, KeyPolicy keyPolicy, Duration timeout) {
        own(target);
        GenericRestConfig.OperationTemplate op = config.operation();
        HttpRequest request = HttpRequest.newBuilder(endpoint.resolve(op.path()))
                .timeout(timeout)
                .header(op.idempotencyHeader(), key(operation.intentId(), keyPolicy))
                .header("Content-Type", "application/json")
                .method(
                        op.method(),
                        HttpRequest.BodyPublishers.ofString(body(op.body(), operation), StandardCharsets.UTF_8))
                .build();
        long sent = System.nanoTime();
        try {
            HttpResponse<Void> response = http.send(request, HttpResponse.BodyHandlers.discarding());
            boolean replayed = op.replayedHeader() != null
                    && response.headers()
                            .firstValue(op.replayedHeader())
                            .filter("true"::equalsIgnoreCase)
                            .isPresent();
            return new HttpOutcome(response.statusCode(), Duration.ofNanos(System.nanoTime() - sent), replayed);
        } catch (HttpTimeoutException e) {
            return new TimedOut(timeout);
        } catch (IOException e) {
            return new ConnectionFailed(e.getClass().getSimpleName());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new ConnectionFailed("interrupted");
        }
    }

    @Override
    public LedgerOracle oracle(TargetHandle target) {
        return new JdbcLedgerOracle(
                dataSource(own(target)),
                config.oracle().executions(),
                config.oracle().balances());
    }

    @Override
    public CommitSignal commitSignal(TargetHandle target) {
        return new JdbcCommitSignal(
                dataSource(own(target)), committedSql(config.oracle().executions()), COMMIT_READ_INTERVAL);
    }

    /**
     * Seeded-defect mode: while enabled, every attempt carries a fresh key, so the target sees each retry as new, as
     * on the reference target. It needs nothing from the target, so every YAML target has it.
     */
    @Override
    public Optional<IdempotencyBypass> idempotencyBypass() {
        return Optional.of(new IdempotencyBypass() {
            @Override
            public void enable() {
                bypassed.set(true);
            }

            @Override
            public void disable() {
                bypassed.set(false);
            }
        });
    }

    @Override
    public void close() {
        http.close();
    }

    /**
     * The executions query, narrowed to one intent that executed at least once (ADR-0027). The id is compared as text,
     * so a UUID column and a text column both match.
     */
    static String committedSql(String executions) {
        // The oracle accepts one trailing semicolon and a trailing comment; inside the subquery the first would end
        // the statement and the second would swallow the closing parenthesis, so drop one and end the other's line.
        String query = executions.strip();
        if (query.endsWith(";")) {
            query = query.substring(0, query.length() - 1);
        }
        return "SELECT 1 FROM (" + query + "\n) pck_e"
                + " WHERE CAST(pck_e.intent_id AS CHAR(36)) = ? AND pck_e.executions > 0";
    }

    static String body(String template, Operation operation) {
        Money amount = operation.amount();
        return template.replace("{{intent_id}}", operation.intentId().value().toString())
                .replace(
                        "{{amount_minor}}",
                        amount.amount()
                                .movePointRight(amount.currency().getDefaultFractionDigits())
                                .toBigIntegerExact()
                                .toString())
                .replace("{{amount}}", amount.amount().toPlainString())
                .replace("{{currency}}", amount.currency().getCurrencyCode())
                .replace("{{account}}", operation.account().value())
                .replace(
                        "{{counterparty}}",
                        operation.counterparty().map(AccountRef::value).orElse(""));
    }

    String key(IntentId intent, KeyPolicy policy) {
        if (!bypassed.get()) {
            switch (policy) {
                case KeyPolicy.SameKey k -> {
                    return k.key();
                }
                case KeyPolicy.ReusedKeyDifferentPayload k -> {
                    return k.key();
                }
                case KeyPolicy.NoKey k -> {}
            }
        }
        int attempt =
                freshKeys.computeIfAbsent(intent, i -> new AtomicInteger()).incrementAndGet();
        return UUID.nameUUIDFromBytes((intent.value() + "/" + attempt).getBytes(StandardCharsets.UTF_8))
                .toString();
    }

    private GenericTarget own(TargetHandle target) {
        if (target instanceof GenericTarget t) {
            return t;
        }
        throw new IllegalArgumentException("not a generic-rest target: " + target);
    }

    /** Connects as the target's read-only user; the oracle opens every connection read-only too. */
    private static DataSource dataSource(GenericTarget target) {
        String url = target.oracleUrl();
        try {
            if (url.startsWith("jdbc:mariadb:")) {
                MariaDbDataSource ds = new MariaDbDataSource(url);
                ds.setUser(target.oracleUser());
                ds.setPassword(target.oraclePassword());
                return ds;
            }
            PGSimpleDataSource ds = new PGSimpleDataSource();
            ds.setUrl(url);
            ds.setUser(target.oracleUser());
            ds.setPassword(target.oraclePassword());
            return ds;
        } catch (SQLException e) {
            throw new IllegalArgumentException("oracle.datasource is not a valid JDBC URL: " + url, e);
        }
    }
}
