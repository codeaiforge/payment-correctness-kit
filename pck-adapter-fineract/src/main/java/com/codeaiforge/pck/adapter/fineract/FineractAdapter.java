/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.adapter.fineract;

import com.codeaiforge.pck.core.model.AccountRef;
import com.codeaiforge.pck.core.model.AttemptOutcome;
import com.codeaiforge.pck.core.model.AttemptOutcome.ConnectionFailed;
import com.codeaiforge.pck.core.model.AttemptOutcome.HttpOutcome;
import com.codeaiforge.pck.core.model.AttemptOutcome.TimedOut;
import com.codeaiforge.pck.core.model.IntentId;
import com.codeaiforge.pck.core.model.KeyPolicy;
import com.codeaiforge.pck.core.model.Money;
import com.codeaiforge.pck.core.model.Operation;
import com.codeaiforge.pck.core.target.CommitSignal;
import com.codeaiforge.pck.core.target.CrashPoint;
import com.codeaiforge.pck.core.target.EnvironmentGuard;
import com.codeaiforge.pck.core.target.KeyPurge;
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
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Currency;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Target adapter for Apache Fineract®, at the commit the Fineract idempotency study pins. Decisions: ADR-0011 to
 * ADR-0015.
 *
 * <ul>
 *   <li>A target runs one endpoint, from {@link TargetConfig#properties()} {@code endpoint}: {@code repayment},
 *       {@code deposit} or {@code transfer} (ADR-0013), and creates one fresh account per trial at start, {@code trials}
 *       of them (ADR-0014).
 *   <li>Every request carries the intent id as its payment detail's {@code receiptNumber}, with {@code paymentTypeId}
 *       1 (ADR-0012). {@link KeyPolicy.NoKey} sends no {@code Idempotency-Key} header, so Fineract generates a key and
 *       treats the retry as new; any other policy sends its key, at most 50 characters, Fineract's column size.
 *   <li>The oracle and the commit signal connect as a database role that may only read (ADR-0007, ADR-0015).
 *   <li>Response bodies are discarded unread; they are never stored or logged.
 * </ul>
 *
 * <p>This project is independent and is not affiliated with or endorsed by the Apache Software Foundation.
 */
public final class FineractAdapter implements TargetAdapter {

    /** Fineract's {@code m_portfolio_command_source.idempotency_key} is {@code VARCHAR(50)}. */
    static final int MAX_KEY_LENGTH = 50;

    /** The amount every operation moves. */
    static final Money AMOUNT = new Money(new BigDecimal("1.00"), Currency.getInstance(FineractTarget.CURRENCY));

    // A loan's balance is its outstanding principal (disbursements minus repayments); a savings account's is its
    // deposits minus its withdrawals, transfer legs included. Reversed rows and reversal rows are left out.
    static final String BALANCES_SQL = """
            SELECT CONCAT('loan-', l.id) AS account_id,
                   sum(CASE t.transaction_type_enum WHEN 1 THEN t.amount WHEN 2 THEN -t.amount ELSE 0 END) AS balance,
                   l.currency_code AS currency
              FROM m_loan l JOIN m_loan_transaction t ON t.loan_id = l.id
             WHERE NOT t.is_reversed
             GROUP BY l.id, l.currency_code
            UNION ALL
            SELECT CONCAT('savings-', s.id),
                   sum(CASE t.transaction_type_enum WHEN 1 THEN t.amount WHEN 2 THEN -t.amount ELSE 0 END),
                   s.currency_code
              FROM m_savings_account s JOIN m_savings_account_transaction t ON t.savings_account_id = s.id
             WHERE NOT t.is_reversed AND NOT t.is_reversal
             GROUP BY s.id, s.currency_code""";

    private static final Duration COMMIT_READ_INTERVAL = Duration.ofMillis(10);
    private static final String API = "/fineract-provider/api/v1";
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd MMMM yyyy", Locale.ENGLISH);

    private final HttpClient http = HttpClient.newHttpClient();
    private final Clock clock;
    private Endpoint endpoint;

    /** For {@link java.util.ServiceLoader}; the endpoint comes from {@link #start}. */
    public FineractAdapter() {
        // ponytail: the adapter is where the business date enters; Fineract's tenant runs in UTC as well.
        this(null, Clock.systemUTC());
    }

    FineractAdapter(Endpoint endpoint, Clock clock) {
        this.endpoint = endpoint;
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    @Override
    public String name() {
        return "fineract";
    }

    /**
     * @param config needs {@code endpoint} ({@code repayment}, {@code deposit} or {@code transfer}) and {@code
     *     trials}, the number of operations the run will ask for, controls included; {@code replicas}, the Fineract
     *     instances behind HAProxy, is 1 unless given
     */
    @Override
    public TargetHandle start(TargetConfig config) {
        EnvironmentGuard.requireNonProduction(config);
        Endpoint chosen = Endpoint.named(property(config, "endpoint"));
        int accounts;
        try {
            accounts = Integer.parseInt(property(config, "trials"));
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(
                    "trials must be a number: " + config.properties().get("trials"), e);
        }
        if (accounts < 1) {
            throw new IllegalArgumentException("trials must be >= 1: " + accounts);
        }
        int replicas;
        try {
            replicas = Integer.parseInt(config.properties().getOrDefault("replicas", "1"));
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(
                    "replicas must be a number: " + config.properties().get("replicas"), e);
        }
        if (replicas < 1) {
            throw new IllegalArgumentException("replicas must be >= 1: " + replicas);
        }
        this.endpoint = chosen;
        return FineractTarget.start(Map.of(chosen, accounts), LocalDate.now(clock), replicas);
    }

    /** A fresh account for every call (ADR-0014), moving {@link #AMOUNT}. */
    @Override
    public Operation operation(TargetHandle target, IntentId intentId) {
        FineractTarget.Account account = own(target).take(endpoint());
        return switch (account.endpoint()) {
            case REPAYMENT ->
                new Operation(intentId, account.endpoint().kind(), loan(account.id()), Optional.empty(), AMOUNT);
            case DEPOSIT ->
                new Operation(intentId, account.endpoint().kind(), savings(account.id()), Optional.empty(), AMOUNT);
            case TRANSFER ->
                new Operation(
                        intentId,
                        account.endpoint().kind(),
                        savings(account.id()),
                        Optional.of(savings(account.counterparty())),
                        AMOUNT);
        };
    }

    @Override
    public AttemptOutcome send(
            TargetHandle target, URI endpointUri, Operation operation, KeyPolicy keyPolicy, Duration timeout) {
        FineractTarget t = own(target);
        String date = DATE.format(LocalDate.now(clock));
        String receipt = ",\"paymentTypeId\":1,\"receiptNumber\":"
                + json(operation.intentId().value().toString()) + ",\"dateFormat\":\"dd MMMM yyyy\",\"locale\":\"en\"}";
        String amount = operation.amount().amount().toPlainString();
        String path;
        String body;
        switch (operation.kind()) {
            case REPAYMENT -> {
                path = "/loans/" + id(operation.account(), "loan-") + "/transactions?command=repayment";
                body = "{\"transactionDate\":\"" + date + "\",\"transactionAmount\":" + amount + receipt;
            }
            case DEPOSIT -> {
                path = "/savingsaccounts/" + id(operation.account(), "savings-") + "/transactions?command=deposit";
                body = "{\"transactionDate\":\"" + date + "\",\"transactionAmount\":" + amount + receipt;
            }
            case TRANSFER -> {
                path = "/accounttransfers";
                body = "{\"fromOfficeId\":1,\"fromClientId\":" + t.clientId() + ",\"fromAccountType\":2,"
                        + "\"fromAccountId\":" + id(operation.account(), "savings-")
                        + ",\"toOfficeId\":1,\"toClientId\":" + t.clientId() + ",\"toAccountType\":2,"
                        + "\"toAccountId\":" + id(operation.counterparty().orElseThrow(), "savings-")
                        + ",\"transferDate\":\"" + date + "\",\"transferAmount\":" + amount
                        + ",\"transferDescription\":\"pck\"" + receipt;
            }
            default ->
                throw new IllegalArgumentException("Fineract takes REPAYMENT, DEPOSIT or TRANSFER operations only");
        }
        HttpRequest.Builder request = HttpRequest.newBuilder(endpointUri.resolve(API + path))
                .timeout(timeout)
                .header("Authorization", t.authorization())
                .header("Fineract-Platform-TenantId", FineractTarget.TENANT)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
        key(keyPolicy).ifPresent(k -> request.header("Idempotency-Key", k));
        long sent = System.nanoTime();
        try {
            HttpResponse<Void> response = http.send(request.build(), HttpResponse.BodyHandlers.discarding());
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
        Endpoint e = endpoint();
        return new JdbcLedgerOracle(own(target).readOnlyDataSource(), e.executionsSql(), BALANCES_SQL);
    }

    @Override
    public CommitSignal commitSignal(TargetHandle target) {
        Endpoint e = endpoint();
        return new JdbcCommitSignal(own(target).readOnlyDataSource(), e.committedSql(), COMMIT_READ_INTERVAL);
    }

    /** Purges processed commands through Fineract's own job, its threshold at 0 days (ADR-0020). */
    @Override
    public Optional<KeyPurge> keyPurge(TargetHandle target) {
        return Optional.of(new FineractKeyPurge(own(target)));
    }

    /** Kills the replica that claimed an operation, before its outcome (ADR-0018). */
    @Override
    public Optional<CrashPoint> crashPoint(TargetHandle target) {
        return Optional.of(new FineractCrashPoint(own(target)));
    }

    @Override
    public void close() {
        http.close();
    }

    /** @return the header value, empty for {@link KeyPolicy.NoKey} */
    static Optional<String> key(KeyPolicy policy) {
        String key = switch (policy) {
            case KeyPolicy.NoKey k -> null;
            case KeyPolicy.SameKey k -> k.key();
            case KeyPolicy.ReusedKeyDifferentPayload k -> k.key();
        };
        if (key != null && key.length() > MAX_KEY_LENGTH) {
            throw new IllegalArgumentException(
                    "Fineract keeps idempotency keys of at most " + MAX_KEY_LENGTH + " characters: " + key.length());
        }
        return Optional.ofNullable(key);
    }

    private Endpoint endpoint() {
        if (endpoint == null) {
            throw new IllegalStateException("start the target first: the endpoint comes from its configuration");
        }
        return endpoint;
    }

    private static AccountRef loan(long id) {
        return new AccountRef("loan-" + id);
    }

    private static AccountRef savings(long id) {
        return new AccountRef("savings-" + id);
    }

    private static long id(AccountRef account, String prefix) {
        if (!account.value().startsWith(prefix)) {
            throw new IllegalArgumentException("not a Fineract " + prefix + " account: " + account.value());
        }
        return Long.parseLong(account.value().substring(prefix.length()));
    }

    private static String property(TargetConfig config, String name) {
        String value = config.properties().get(name);
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("the fineract target needs '" + name + "'"
                    + ("endpoint".equals(name) ? ": repayment, deposit or transfer (pck --endpoint)" : ""));
        }
        return value;
    }

    private static FineractTarget own(TargetHandle target) {
        if (target instanceof FineractTarget t) {
            return t;
        }
        throw new IllegalArgumentException("not a Fineract target: " + target);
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
