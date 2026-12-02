/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.adapter.fineract;

import com.codeaiforge.pck.core.target.TargetHandle;
import com.codeaiforge.pck.core.versions.VersionsLock;
import com.github.dockerjava.api.DockerClient;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Queue;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.sql.DataSource;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.Network;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.images.builder.Transferable;
import org.testcontainers.utility.DockerImageName;

/**
 * Apache Fineract® and its database, PostgreSQL or MariaDB, from the images in {@code versions.lock} (ADR-0011), with a pool of fresh
 * accounts per endpoint created through Fineract's API before any trial (ADR-0014).
 *
 * <p>One or more Fineract replicas share the database behind an HAProxy round-robin load balancer, whatever their
 * number, so cells with one and three replicas differ in the replicas alone (the study's {@code PROTOCOL.md} §3).
 * {@link #baseUri()} is HAProxy's, and the fault proxy sits in front of it (ADR-0008); the oracle and the signals read
 * the shared database.
 *
 * <p>Setup calls are not attempts: they carry no intent, no payment detail with a receipt number, and their responses
 * are read only for the ids they return.
 */
final class FineractTarget implements TargetHandle {

    /** Every account, loan and transfer is in this currency; amounts have two fraction digits. */
    static final String CURRENCY = "USD";

    static final String TENANT = "default";

    /** What every loan disburses. */
    static final int PRINCIPAL = 1000;

    private static final String ORACLE_ROLE = "pck_oracle";
    private static final String TENANT_DB = "fineract_default";
    private static final String CONTEXT = "/fineract-provider";
    private static final int STATS_PORT = 8404;
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd MMMM yyyy", Locale.ENGLISH);
    private static final Pattern RESOURCE_ID = Pattern.compile("\"resourceId\"\\s*:\\s*(\\d+)");
    private static final Pattern ID = Pattern.compile("\"id\"\\s*:\\s*(\\d+)");
    private static final Pattern STRING_VALUE = Pattern.compile("\"stringValue\"\\s*:\\s*\"([^\"]*)\"");
    private static final Pattern PURGE_JOB =
            Pattern.compile("\"jobId\"\\s*:\\s*(\\d+)[^}]*\"displayName\"\\s*:\\s*\"Purge Processed Commands\"");

    /**
     * One trial's account. For a transfer, {@code id} is the funded source and {@code counterparty} the destination.
     */
    record Account(Endpoint endpoint, long id, long counterparty) {}

    private final Network network;
    private final Database database;
    private final GenericContainer<?> db;
    private final String dbPassword;
    private final List<GenericContainer<?>> replicas;
    private final GenericContainer<?> haproxy;
    private final DataSource readOnlyDataSource;
    private final String authorization;
    private final long clientId;
    private final Map<Endpoint, Queue<Account>> pools;
    private final Set<String> recoverable = new HashSet<>();
    private boolean purgeConfigured;
    private long purgeJobId;

    private FineractTarget(
            Network network,
            Database database,
            GenericContainer<?> db,
            String dbPassword,
            List<GenericContainer<?>> replicas,
            GenericContainer<?> haproxy,
            DataSource readOnlyDataSource,
            String authorization,
            long clientId,
            Map<Endpoint, Queue<Account>> pools) {
        this.network = network;
        this.database = database;
        this.db = db;
        this.dbPassword = dbPassword;
        this.replicas = replicas;
        this.haproxy = haproxy;
        this.readOnlyDataSource = readOnlyDataSource;
        this.authorization = authorization;
        this.clientId = clientId;
        this.pools = pools;
    }

    /** Starts the build under test on PostgreSQL; see {@link #start(Map, LocalDate, int, String, Database)}. */
    static FineractTarget start(Map<Endpoint, Integer> accounts, LocalDate today, int replicaCount) {
        return start(accounts, today, replicaCount, "fineract", Database.POSTGRES);
    }

    /**
     * Starts Fineract and creates the accounts.
     *
     * @param accounts how many fresh accounts each endpoint needs; one per trial
     * @param today the business date of every setup call
     * @param replicaCount Fineract instances behind HAProxy, {@code >= 1}
     * @param image the {@code versions.lock} entry every replica runs: {@code fineract}, or {@code
     *     fineract-seeded-defect} for the seeded-defect control (#14)
     * @param database what Fineract runs on (#16)
     */
    static FineractTarget start(
            Map<Endpoint, Integer> accounts, LocalDate today, int replicaCount, String image, Database database) {
        if (replicaCount < 1) {
            throw new IllegalArgumentException("replicas must be >= 1: " + replicaCount);
        }
        // Credentials are made per run and never leave this process and its containers.
        SecureRandom secrets = new SecureRandom();
        String dbPassword = hex(secrets, 16);
        String oraclePassword = hex(secrets, 16);

        Network network = Network.newNetwork();
        GenericContainer<?> db = database.container(dbPassword, network);
        List<GenericContainer<?>> replicas = new ArrayList<>();
        for (int i = 1; i <= replicaCount; i++) {
            replicas.add(replica(image, database, i, dbPassword, network));
        }
        GenericContainer<?> haproxy = new GenericContainer<>(DockerImageName.parse(VersionsLock.image("haproxy")))
                .withNetwork(network)
                .withCopyToContainer(Transferable.of(haproxyConfig(replicaCount)), "/usr/local/etc/haproxy/haproxy.cfg")
                .withExposedPorts(8080, STATS_PORT)
                .waitingFor(Wait.forHttp("/stats").forPort(STATS_PORT));
        DataSource readOnly;
        try {
            db.start();
            String tenants = database.url(db, Database.TENANTS_DB);
            try (Connection c = DriverManager.getConnection(tenants, database.adminUser(), dbPassword);
                    Statement s = c.createStatement()) {
                s.execute("CREATE DATABASE " + TENANT_DB);
            } catch (SQLException e) {
                throw new IllegalStateException("could not create Fineract's tenant database", e);
            }
            // One at a time: every replica takes Liquibase's lock at startup, even on a migrated schema, and two
            // replicas taking it together on PostgreSQL failed one of them ("could not serialize access").
            replicas.forEach(GenericContainer::start);
            haproxy.start();
            String tenant = database.url(db, TENANT_DB);
            try (Connection admin = DriverManager.getConnection(tenants, database.adminUser(), dbPassword);
                    Connection own = DriverManager.getConnection(tenant, database.adminUser(), dbPassword)) {
                database.createReadOnlyUser(admin, own, TENANT_DB, ORACLE_ROLE, oraclePassword);
                readOnly = database.dataSource(tenant, ORACLE_ROLE, oraclePassword);
            } catch (SQLException e) {
                throw new IllegalStateException("could not create the oracle's read-only user", e);
            }
        } catch (RuntimeException e) {
            stop(haproxy, replicas, db, network);
            throw e;
        }
        // Fineract's demo administrator, which exists only in this throw-away tenant.
        String authorization =
                "Basic " + Base64.getEncoder().encodeToString("mifos:password".getBytes(StandardCharsets.UTF_8));
        URI base = URI.create("http://" + haproxy.getHost() + ":" + haproxy.getMappedPort(8080));
        try (HttpClient http = HttpClient.newHttpClient()) {
            Setup setup = new Setup(http, base, authorization, DATE.format(today));
            long client = setup.client();
            Map<Endpoint, Queue<Account>> pools = new EnumMap<>(Endpoint.class);
            accounts.forEach((endpoint, n) -> pools.put(endpoint, setup.pool(endpoint, n, client)));
            return new FineractTarget(
                    network, database, db, dbPassword, replicas, haproxy, readOnly, authorization, client, pools);
        } catch (RuntimeException e) {
            stop(haproxy, replicas, db, network);
            throw e;
        }
    }

    @Override
    public URI baseUri() {
        return URI.create("http://" + haproxy.getHost() + ":" + haproxy.getMappedPort(8080));
    }

    /** HAProxy's statistics as CSV, one row per replica with its request count ({@code stot}). */
    URI statsUri() {
        return URI.create("http://" + haproxy.getHost() + ":" + haproxy.getMappedPort(STATS_PORT) + "/stats;csv");
    }

    String authorization() {
        return authorization;
    }

    long clientId() {
        return clientId;
    }

    /**
     * @return the next fresh account for {@code endpoint}
     * @throws IllegalStateException if the pool is exhausted: the run needs more accounts than it asked for
     */
    synchronized Account take(Endpoint endpoint) {
        Queue<Account> pool = pools.get(endpoint);
        Account next = pool == null ? null : pool.poll();
        if (next == null) {
            throw new IllegalStateException("no fresh " + endpoint.name().toLowerCase(Locale.ROOT)
                    + " account left: start the target with one account per trial");
        }
        return next;
    }

    /**
     * Opens a connection with full rights on the tenant, for the crash point's lock alone (ADR-0018). The oracle never
     * uses it.
     */
    Connection adminConnection() throws SQLException {
        return DriverManager.getConnection(database.url(db, TENANT_DB), database.adminUser(), dbPassword);
    }

    /** @return every replica's container id, in replica order */
    List<String> replicaIds() {
        return replicas.stream().map(GenericContainer::getContainerId).toList();
    }

    /**
     * @param address a database client's address on the target's network
     * @return the replica at that address
     */
    Optional<GenericContainer<?>> replicaAt(String address) {
        return replicas.stream()
                .filter(r -> DockerClientFactory.instance()
                        .client()
                        .inspectContainerCmd(r.getContainerId())
                        .exec()
                        .getNetworkSettings()
                        .getNetworks()
                        .values()
                        .stream()
                        .anyMatch(n -> address.equals(n.getIpAddress())))
                .findFirst();
    }

    /**
     * Kills a replica with SIGKILL, starts the same container again, and returns once HAProxy reports it up.
     *
     * @param replica one of this target's replicas
     */
    void killAndRestart(GenericContainer<?> replica) {
        String id = replica.getContainerId();
        String name = replica.getNetworkAliases().stream()
                .filter(a -> a.startsWith("fineract-"))
                .findFirst()
                .orElseThrow();
        DockerClient docker = DockerClientFactory.instance().client();
        docker.killContainerCmd(id).withSignal("SIGKILL").exec();
        awaitReplica(name, false);
        docker.startContainerCmd(id).exec();
        awaitReplica(name, true);
    }

    // HAProxy checks every second; a restarted Fineract needs up to a few minutes on a busy machine.
    private void awaitReplica(String name, boolean up) {
        long deadline = System.nanoTime() + Duration.ofMinutes(5).toNanos();
        try (HttpClient http = HttpClient.newHttpClient()) {
            while (System.nanoTime() < deadline) {
                String csv = http.send(HttpRequest.newBuilder(statsUri()).build(), HttpResponse.BodyHandlers.ofString())
                        .body();
                List<String> header = Arrays.asList(
                        csv.lines().findFirst().orElseThrow().replace("# ", "").split(","));
                int svname = header.indexOf("svname");
                int status = header.indexOf("status");
                boolean isUp = csv.lines()
                        .map(l -> l.split(","))
                        .filter(f -> f.length > status && f[svname].equals(name))
                        .anyMatch(f -> f[status].startsWith("UP"));
                if (isUp == up) {
                    return;
                }
                // ponytail: polls HAProxy's health view, which checks every second; no fault depends on this wait.
                Thread.sleep(500);
            }
        } catch (IOException e) {
            throw new IllegalStateException("could not read HAProxy's statistics: " + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted while waiting for " + name, e);
        }
        throw new IllegalStateException(name + " did not become " + (up ? "up" : "down") + " within 5 minutes");
    }

    /**
     * Runs Fineract's own "Purge Processed Commands" job once, with its threshold set to 0 days, so every processed
     * command row, and with it every stored idempotency key, is deleted (ADR-0020). The job runs asynchronously; the
     * caller waits for the rows to disappear.
     */
    synchronized void purgeProcessedCommands() {
        try (HttpClient http = HttpClient.newHttpClient()) {
            if (!purgeConfigured) {
                String config =
                        call(http, "GET", "/configurations/name/purge-processed-commands-older-than-days", null);
                Matcher id = ID.matcher(config);
                if (!id.find()) {
                    throw new IllegalStateException("no purge threshold setting in this Fineract: " + config);
                }
                call(http, "PUT", "/configurations/" + id.group(1), "{\"enabled\":true,\"value\":0}");
                Matcher job = PURGE_JOB.matcher(call(http, "GET", "/jobs", null));
                if (!job.find()) {
                    throw new IllegalStateException("no \"Purge Processed Commands\" job in this Fineract");
                }
                purgeJobId = Long.parseLong(job.group(1));
                purgeConfigured = true;
            }
            // Fineract runs a job only on the node it is assigned to, node 1, so this call skips HAProxy's round robin.
            GenericContainer<?> node1 = replicas.getFirst();
            URI direct = URI.create("http://" + node1.getHost() + ":" + node1.getMappedPort(8080));
            call(http, direct, "POST", "/jobs/" + purgeJobId + "?command=executeJob", "{}");
        }
    }

    /**
     * Adds {@code code} to Fineract's {@code idempotency-recoverable-error-codes}, once per target (ADR-0023): an error
     * with a listed code frees the request's idempotency key.
     */
    synchronized void listRecoverable(String code) {
        if (recoverable.contains(code)) {
            return;
        }
        try (HttpClient http = HttpClient.newHttpClient()) {
            String config = call(http, "GET", "/configurations/name/idempotency-recoverable-error-codes", null);
            Matcher id = ID.matcher(config);
            Matcher listed = STRING_VALUE.matcher(config);
            if (!id.find()) {
                throw new IllegalStateException("no idempotency-recoverable-error-codes setting in this Fineract");
            }
            String codes = listed.find() && !listed.group(1).isBlank() ? listed.group(1) + "," + code : code;
            call(http, "PUT", "/configurations/" + id.group(1), "{\"enabled\":true,\"stringValue\":\"" + codes + "\"}");
        }
        recoverable.add(code);
    }

    /** One call to Fineract's API that must succeed; the body is read only for what the caller needs. */
    String api(String method, String path, String body) {
        try (HttpClient http = HttpClient.newHttpClient()) {
            return call(http, method, path, body);
        }
    }

    private String call(HttpClient http, String method, String path, String body) {
        return call(http, baseUri(), method, path, body);
    }

    private String call(HttpClient http, URI base, String method, String path, String body) {
        HttpRequest request = HttpRequest.newBuilder(base.resolve(CONTEXT + "/api/v1" + path))
                .timeout(Duration.ofSeconds(60))
                .header("Authorization", authorization)
                .header("Fineract-Platform-TenantId", TENANT)
                .header("Content-Type", "application/json")
                .method(
                        method,
                        body == null
                                ? HttpRequest.BodyPublishers.noBody()
                                : HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                .build();
        try {
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() / 100 != 2) {
                throw new IllegalStateException("Fineract " + method + " " + path + " answered " + response.statusCode()
                        + ": " + response.body());
            }
            return response.body();
        } catch (IOException e) {
            throw new IllegalStateException("Fineract " + method + " " + path + " failed: " + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted calling Fineract", e);
        }
    }

    Database database() {
        return database;
    }

    /** Connects as a role that may only read, so the database refuses writes whatever the driver does. */
    DataSource readOnlyDataSource() {
        return readOnlyDataSource;
    }

    @Override
    public void close() {
        stop(haproxy, replicas, db, network);
    }

    /** Fineract's setup calls; each must succeed, or the target does not start. */
    private record Setup(HttpClient http, URI base, String authorization, String date) {

        private static final String DATED = "\"dateFormat\":\"dd MMMM yyyy\",\"locale\":\"en\"";

        long client() {
            return post(
                    "/clients",
                    "{\"officeId\":1,\"legalFormId\":1,\"firstname\":\"Payment\",\"lastname\":\"Correctness Kit\","
                            + "\"active\":true,\"activationDate\":\"" + date + "\"," + DATED + "}");
        }

        Queue<Account> pool(Endpoint endpoint, int n, long client) {
            Queue<Account> pool = new ArrayDeque<>(n);
            switch (endpoint) {
                case REPAYMENT -> {
                    long product = loanProduct("pck loan", "PLR");
                    for (int i = 0; i < n; i++) {
                        pool.add(new Account(endpoint, loan(client, product), 0));
                    }
                }
                case DEPOSIT -> {
                    long product = savingsProduct("pck savings deposit", "PSD");
                    for (int i = 0; i < n; i++) {
                        pool.add(new Account(endpoint, savings(client, product), 0));
                    }
                }
                case TRANSFER -> {
                    long product = savingsProduct("pck savings transfer", "PST");
                    for (int i = 0; i < n; i++) {
                        long from = savings(client, product);
                        post(
                                "/savingsaccounts/" + from + "/transactions?command=deposit",
                                "{\"transactionDate\":\"" + date + "\",\"transactionAmount\":1000,\"paymentTypeId\":1,"
                                        + DATED + "}");
                        pool.add(new Account(endpoint, from, savings(client, product)));
                    }
                }
            }
            return pool;
        }

        // Zero interest, one instalment: a loan's outstanding balance is what was disbursed minus what was repaid.
        // Names are unique within the tenant: one product per endpoint.
        private long loanProduct(String name, String shortName) {
            return post(
                    "/loanproducts",
                    "{\"name\":\"" + name + "\",\"shortName\":\"" + shortName + "\","
                            + "\"currencyCode\":\"" + CURRENCY + "\",\"digitsAfterDecimal\":2,\"inMultiplesOf\":0,"
                            + "\"principal\":1000,\"numberOfRepayments\":1,\"repaymentEvery\":1,"
                            + "\"repaymentFrequencyType\":2,\"interestRatePerPeriod\":0,\"interestRateFrequencyType\":2,"
                            + "\"amortizationType\":1,\"interestType\":0,\"interestCalculationPeriodType\":1,"
                            + "\"transactionProcessingStrategyCode\":\"mifos-standard-strategy\",\"accountingRule\":1,"
                            + "\"daysInYearType\":1,\"daysInMonthType\":1,\"isInterestRecalculationEnabled\":false,"
                            + "\"inArrearsTolerance\":0,\"loanScheduleType\":\"CUMULATIVE\",\"locale\":\"en\"}");
        }

        private long loan(long client, long product) {
            long loan = post(
                    "/loans",
                    "{\"clientId\":" + client + ",\"productId\":" + product + ",\"principal\":" + PRINCIPAL + ","
                            + "\"loanTermFrequency\":1,\"loanTermFrequencyType\":2,\"numberOfRepayments\":1,"
                            + "\"repaymentEvery\":1,\"repaymentFrequencyType\":2,\"interestRatePerPeriod\":0,"
                            + "\"amortizationType\":1,\"interestType\":0,\"interestCalculationPeriodType\":1,"
                            + "\"transactionProcessingStrategyCode\":\"mifos-standard-strategy\","
                            + "\"expectedDisbursementDate\":\"" + date + "\",\"submittedOnDate\":\"" + date + "\","
                            + "\"loanType\":\"individual\"," + DATED + "}");
            post("/loans/" + loan + "?command=approve", "{\"approvedOnDate\":\"" + date + "\"," + DATED + "}");
            post(
                    "/loans/" + loan + "?command=disburse",
                    "{\"actualDisbursementDate\":\"" + date + "\",\"transactionAmount\":" + PRINCIPAL + "," + DATED
                            + "}");
            return loan;
        }

        private long savingsProduct(String name, String shortName) {
            return post(
                    "/savingsproducts",
                    "{\"name\":\"" + name + "\",\"shortName\":\"" + shortName + "\","
                            + "\"currencyCode\":\"" + CURRENCY + "\",\"digitsAfterDecimal\":2,\"inMultiplesOf\":0,"
                            + "\"nominalAnnualInterestRate\":0,\"interestCompoundingPeriodType\":1,"
                            + "\"interestPostingPeriodType\":4,\"interestCalculationType\":1,"
                            + "\"interestCalculationDaysInYearType\":365,\"accountingRule\":1,\"locale\":\"en\"}");
        }

        private long savings(long client, long product) {
            long account = post(
                    "/savingsaccounts",
                    "{\"clientId\":" + client + ",\"productId\":" + product + ",\"submittedOnDate\":\"" + date + "\","
                            + DATED + "}");
            post(
                    "/savingsaccounts/" + account + "?command=approve",
                    "{\"approvedOnDate\":\"" + date + "\"," + DATED + "}");
            post(
                    "/savingsaccounts/" + account + "?command=activate",
                    "{\"activatedOnDate\":\"" + date + "\"," + DATED + "}");
            return account;
        }

        private long post(String path, String body) {
            HttpRequest request = HttpRequest.newBuilder(base.resolve(CONTEXT + "/api/v1" + path))
                    .timeout(Duration.ofSeconds(60))
                    .header("Authorization", authorization)
                    .header("Fineract-Platform-TenantId", TENANT)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                    .build();
            HttpResponse<String> response;
            try {
                response = http.send(request, HttpResponse.BodyHandlers.ofString());
            } catch (IOException e) {
                throw new IllegalStateException("Fineract setup call " + path + " failed: " + e.getMessage(), e);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("interrupted during Fineract setup", e);
            }
            Matcher id = RESOURCE_ID.matcher(response.body());
            if (response.statusCode() / 100 != 2 || !id.find()) {
                // Setup bodies hold only the demo tenant's ids and validation messages, never account data of a user.
                throw new IllegalStateException(
                        "Fineract setup call " + path + " answered " + response.statusCode() + ": " + response.body());
            }
            return Long.parseLong(id.group(1));
        }
    }

    private static GenericContainer<?> replica(
            String image, Database database, int i, String dbPassword, Network network) {
        return new GenericContainer<>(DockerImageName.parse(VersionsLock.image(image)))
                .withNetwork(network)
                .withNetworkAliases("fineract-" + i)
                .withEnv("FINERACT_NODE_ID", Integer.toString(i))
                .withEnv("FINERACT_HIKARI_DRIVER_SOURCE_CLASS_NAME", database.driver())
                .withEnv("FINERACT_HIKARI_JDBC_URL", database.internalUrl())
                .withEnv("FINERACT_HIKARI_USERNAME", database.adminUser())
                .withEnv("FINERACT_HIKARI_PASSWORD", dbPassword)
                .withEnv("FINERACT_DEFAULT_TENANTDB_HOSTNAME", "db")
                .withEnv("FINERACT_DEFAULT_TENANTDB_PORT", Integer.toString(database.port()))
                .withEnv("FINERACT_DEFAULT_TENANTDB_UID", database.adminUser())
                .withEnv("FINERACT_DEFAULT_TENANTDB_PWD", dbPassword)
                .withEnv("FINERACT_DEFAULT_TENANTDB_IDENTIFIER", TENANT)
                .withEnv("FINERACT_DEFAULT_TENANTDB_NAME", TENANT_DB)
                .withEnv("FINERACT_DEFAULT_TENANTDB_TIMEZONE", "UTC")
                .withEnv("FINERACT_SERVER_SSL_ENABLED", "false")
                .withEnv("FINERACT_SERVER_PORT", "8080")
                .withEnv("FINERACT_MANAGEMENT_ENDPOINT_WEB_EXPOSURE_INCLUDE", "health")
                .withExposedPorts(8080)
                .waitingFor(Wait.forHttp(CONTEXT + "/actuator/health").forStatusCode(200))
                .withStartupTimeout(Duration.ofMinutes(5));
    }

    // Round robin over every replica. Server timeouts are far beyond the client's 5 s, so HAProxy never answers in
    // Fineract's place; it retries only connections that failed before the request was sent (its default). Names are
    // re-resolved through Docker's DNS, so a restarted replica is found at whatever address it gets (ADR-0018).
    static String haproxyConfig(int replicaCount) {
        StringBuilder cfg = new StringBuilder("""
                resolvers docker
                  nameserver dns 127.0.0.11:53
                  hold valid 1s
                defaults
                  mode http
                  timeout connect 5s
                  timeout client 120s
                  timeout server 120s
                frontend api
                  bind :8080
                  default_backend fineract
                backend fineract
                  balance roundrobin
                  option httpchk GET %s/actuator/health
                """.formatted(CONTEXT));
        for (int i = 1; i <= replicaCount; i++) {
            cfg.append("  server fineract-")
                    .append(i)
                    .append(" fineract-")
                    .append(i)
                    .append(":8080 check inter 1s resolvers docker init-addr none\n");
        }
        return cfg.append("""
                listen stats
                  bind :%d
                  stats enable
                  stats uri /stats
                """.formatted(STATS_PORT)).toString();
    }

    private static void stop(
            GenericContainer<?> haproxy, List<GenericContainer<?>> replicas, GenericContainer<?> db, Network network) {
        haproxy.stop();
        replicas.forEach(GenericContainer::stop);
        db.stop();
        network.close();
    }

    private static String hex(SecureRandom random, int bytes) {
        byte[] b = new byte[bytes];
        random.nextBytes(b);
        return HexFormat.of().formatHex(b);
    }
}
