/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.adapter.reference;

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
import com.codeaiforge.pck.core.target.CrashPoint;
import com.codeaiforge.pck.core.target.EnvironmentGuard;
import com.codeaiforge.pck.core.target.IdempotencyBypass;
import com.codeaiforge.pck.core.target.LedgerOracle;
import com.codeaiforge.pck.core.target.TargetAdapter;
import com.codeaiforge.pck.core.target.TargetConfig;
import com.codeaiforge.pck.core.target.TargetHandle;
import com.codeaiforge.pck.oracle.JdbcCommitSignal;
import com.codeaiforge.pck.oracle.JdbcLedgerOracle;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Currency;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Target adapter for the reference system, {@code codeaiforge/java-payment-service}: the system the controls are
 * proven on first. Decisions: ADR-0001 to ADR-0007.
 *
 * <ul>
 *   <li>One operation is one {@code POST /payments} from {@code account} to {@code counterparty} with {@code
 *       reference} = the intent id, so only {@link OperationKind#TRANSFER} is accepted.
 *   <li>{@link KeyPolicy.NoKey}, and every key while the {@linkplain #idempotencyBypass() bypass} is on, sends a fresh
 *       key per attempt, derived from the intent id and the attempt's order, as the service refuses requests without
 *       one (ADR-0003).
 *   <li>The oracle and the commit signal connect as a database role that may only read.
 *   <li>Response bodies are discarded unread; they are never stored or logged.
 * </ul>
 *
 * <p>The stand-in account system knows {@link #ACCOUNT} and {@link #COUNTERPARTY}, both EUR, both held by the
 * customer every request is signed for.
 */
public final class ReferenceAdapter implements TargetAdapter {

    /** The source account the stand-in account system knows. */
    public static final String ACCOUNT = "ACC-10001";

    /** The destination account the stand-in account system knows. */
    public static final String COUNTERPARTY = "ACC-20001";

    static final String EXECUTIONS_SQL =
            "SELECT reference AS intent_id, count(*) AS executions FROM payment GROUP BY reference";

    static final String BALANCES_SQL = """
            SELECT account_id, sum(delta) AS balance, currency FROM (
              SELECT source_account_id AS account_id, currency, -amount AS delta
                FROM payment WHERE status NOT IN ('CANCELLED', 'FAILED')
              UNION ALL
              SELECT destination_account_id, currency, amount
                FROM payment WHERE status NOT IN ('CANCELLED', 'FAILED')
            ) d GROUP BY account_id, currency""";

    static final String COMMITTED_SQL = "SELECT 1 FROM payment WHERE reference = ?";

    private static final Duration COMMIT_READ_INTERVAL = Duration.ofMillis(10);

    private final HttpClient http = HttpClient.newHttpClient();
    private final AtomicBoolean bypassed = new AtomicBoolean();
    private final Map<IntentId, AtomicInteger> freshKeys = new ConcurrentHashMap<>();

    @Override
    public String name() {
        return "reference";
    }

    @Override
    public TargetHandle start(TargetConfig config) {
        EnvironmentGuard.requireNonProduction(config);
        if (config.properties().containsKey("endpoint")) {
            // One operation only (ADR-0001): accepting an endpoint would label a cell with something it never ran.
            throw new IllegalArgumentException(
                    "the reference target has one endpoint, POST /payments; drop --endpoint");
        }
        if (!config.properties().getOrDefault("db", "postgres").equals("postgres")) {
            throw new IllegalArgumentException("the reference target runs on PostgreSQL only; drop --db");
        }
        if (!config.properties().getOrDefault("replicas", "1").equals("1")) {
            throw new IllegalArgumentException("the reference target runs one instance; drop --replicas");
        }
        if (config.properties().containsKey("config")) {
            throw new IllegalArgumentException("the reference target takes no YAML; drop --config");
        }
        if (config.properties().containsKey("environment")) {
            throw new IllegalArgumentException(
                    "the reference target is containers pck starts itself, so TEST; drop --environment");
        }
        return ReferenceTarget.start();
    }

    /** A transfer of 1.00 EUR from {@link #ACCOUNT} to {@link #COUNTERPARTY}. */
    @Override
    public Operation operation(TargetHandle target, IntentId intentId) {
        own(target);
        return new Operation(
                intentId,
                OperationKind.TRANSFER,
                new AccountRef(ACCOUNT),
                Optional.of(new AccountRef(COUNTERPARTY)),
                new Money(new BigDecimal("1.00"), Currency.getInstance("EUR")));
    }

    @Override
    public AttemptOutcome send(
            TargetHandle target, URI endpoint, Operation operation, KeyPolicy keyPolicy, Duration timeout) {
        ReferenceTarget t = own(target);
        if (operation.kind() != OperationKind.TRANSFER) {
            throw new IllegalArgumentException("the reference target takes TRANSFER operations only");
        }
        String body = "{\"sourceAccountId\":" + json(operation.account().value())
                + ",\"destinationAccountId\":"
                + json(operation.counterparty().orElseThrow().value())
                + ",\"amount\":" + operation.amount().amount().toPlainString()
                + ",\"currency\":" + json(operation.amount().currency().getCurrencyCode())
                + ",\"reference\":" + json(operation.intentId().value().toString()) + "}";
        HttpRequest request = HttpRequest.newBuilder(endpoint.resolve("/payments"))
                .timeout(timeout)
                .header("Authorization", "Bearer " + t.token())
                .header("Idempotency-Key", key(operation.intentId(), keyPolicy))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                .build();
        long sent = System.nanoTime();
        try {
            HttpResponse<Void> response = http.send(request, HttpResponse.BodyHandlers.discarding());
            return new HttpOutcome(response.statusCode(), Duration.ofNanos(System.nanoTime() - sent));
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
        return new JdbcLedgerOracle(own(target).readOnlyDataSource(), EXECUTIONS_SQL, BALANCES_SQL);
    }

    @Override
    public CommitSignal commitSignal(TargetHandle target) {
        return new JdbcCommitSignal(own(target).readOnlyDataSource(), COMMITTED_SQL, COMMIT_READ_INTERVAL);
    }

    /** Seeded-defect mode: while enabled, every attempt carries a fresh key, so the service sees each retry as new. */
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

    /** Kills the service after it claimed a key and before its payment commits (ADR-0019). */
    @Override
    public Optional<CrashPoint> crashPoint(TargetHandle target) {
        return Optional.of(new ReferenceCrashPoint(own(target)));
    }

    @Override
    public void close() {
        http.close();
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

    private static ReferenceTarget own(TargetHandle target) {
        if (target instanceof ReferenceTarget t) {
            return t;
        }
        throw new IllegalArgumentException("not a reference target: " + target);
    }

    private static String json(String s) {
        StringBuilder out = new StringBuilder("\"");
        for (char c : s.toCharArray()) {
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                default -> {
                    if (c < 0x20) {
                        out.append(String.format("\\u%04x", (int) c));
                    } else {
                        out.append(c);
                    }
                }
            }
        }
        return out.append('"').toString();
    }
}
