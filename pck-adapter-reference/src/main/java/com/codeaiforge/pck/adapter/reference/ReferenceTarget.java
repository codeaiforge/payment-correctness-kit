/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.adapter.reference;

import com.codeaiforge.pck.core.target.TargetHandle;
import com.codeaiforge.pck.core.versions.VersionsLock;
import com.github.dockerjava.api.DockerClient;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import javax.sql.DataSource;
import org.postgresql.ds.PGSimpleDataSource;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.Network;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.images.builder.Transferable;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.lifecycle.Startables;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import org.testcontainers.utility.MountableFile;

/**
 * A running reference target: {@code java-payment-service} with its PostgreSQL, Kafka, schema registry and a WireMock
 * stand-in for the external systems, on one private network (ADR-0001, ADR-0005). Closing it stops everything.
 */
final class ReferenceTarget implements TargetHandle {

    static final String CUSTOMER = "CUST-1001";

    private static final String ORACLE_ROLE = "pck_oracle";
    private static final String SERVICE = "payment-service";
    private static final int STATS_PORT = 8404;

    // One server, re-resolved through Docker's DNS so a restarted service is found at whatever address it gets.
    // Timeouts far beyond the client's 5 s, so HAProxy never answers in the service's place.
    private static final String HAPROXY_CONFIG = """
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
              default_backend service
            backend service
              option httpchk GET /actuator/health
              server payment-service payment-service:8080 check inter 1s resolvers docker init-addr none
            listen stats
              bind :8404
              stats enable
              stats uri /stats
            """;

    private final Network network;
    private final PostgreSQLContainer postgres;
    private final List<GenericContainer<?>> dependencies;
    private final GenericContainer<?> service;
    private final GenericContainer<?> haproxy;
    private final String token;
    private final DataSource readOnlyDataSource;

    private ReferenceTarget(
            Network network,
            PostgreSQLContainer postgres,
            List<GenericContainer<?>> dependencies,
            GenericContainer<?> service,
            GenericContainer<?> haproxy,
            String token,
            DataSource readOnlyDataSource) {
        this.network = network;
        this.postgres = postgres;
        this.dependencies = dependencies;
        this.service = service;
        this.haproxy = haproxy;
        this.token = token;
        this.readOnlyDataSource = readOnlyDataSource;
    }

    static ReferenceTarget start() {
        // Credentials are made per run and never leave this process and its containers.
        SecureRandom secrets = new SecureRandom();
        String jwtSecret = hex(secrets, 32);
        String oraclePassword = hex(secrets, 16);

        Network network = Network.newNetwork();
        PostgreSQLContainer postgres = new PostgreSQLContainer(image("postgres", "postgres"))
                .withNetwork(network)
                .withNetworkAliases("postgres")
                .withDatabaseName("payments");
        KafkaContainer kafka = new KafkaContainer(image("kafka", "apache/kafka"))
                .withNetwork(network)
                .withNetworkAliases("kafka")
                .withListener("kafka:19092");
        GenericContainer<?> registry = new GenericContainer<>(image("schema-registry", null))
                .withNetwork(network)
                .withNetworkAliases("schema-registry")
                .withEnv("APICURIO_RULES_GLOBAL_COMPATIBILITY", "FULL_TRANSITIVE")
                .withExposedPorts(8080)
                .waitingFor(Wait.forHttp("/apis/registry/v3/system/info"));
        GenericContainer<?> accountSystem = new GenericContainer<>(image("wiremock", null))
                .withNetwork(network)
                .withNetworkAliases("account-system")
                .withCopyToContainer(
                        MountableFile.forClasspathResource("com/codeaiforge/pck/adapter/reference/accounts.json"),
                        "/home/wiremock/mappings/accounts.json")
                .withExposedPorts(8080)
                .waitingFor(Wait.forHttp("/__admin/mappings"));
        String externalSystems = "http://account-system:8080";
        GenericContainer<?> service = new GenericContainer<>(image("java-payment-service", null))
                .withNetwork(network)
                .withNetworkAliases(SERVICE)
                .withEnv("SPRING_PROFILES_ACTIVE", "local")
                .withEnv("PAYMENT_SECURITY_LOCALJWTSECRET", jwtSecret)
                .withEnv("SPRING_DATASOURCE_URL", "jdbc:postgresql://postgres:5432/payments")
                .withEnv("SPRING_DATASOURCE_USERNAME", postgres.getUsername())
                .withEnv("SPRING_DATASOURCE_PASSWORD", postgres.getPassword())
                .withEnv("SPRING_KAFKA_BOOTSTRAP_SERVERS", "kafka:19092")
                .withEnv(
                        "SPRING_KAFKA_PROPERTIES_APICURIO_REGISTRY_URL", "http://schema-registry:8080/apis/registry/v3")
                .withEnv("ACCOUNT_SYSTEM_URL", externalSystems)
                .withEnv("AUTHORIZATION_SYSTEM_URL", externalSystems)
                .withEnv("LIMIT_SYSTEM_URL", externalSystems)
                .withEnv("PAYMENT_SYSTEM_URL", externalSystems)
                // 10 payments a minute per customer by default; a run sends thousands (ADR-0001).
                .withEnv("PAYMENT_RATELIMIT_PAYMENTSPERMINUTE", "1000000")
                .withEnv("PAYMENT_RATELIMIT_REQUESTSPERSECOND", "1000000")
                .withEnv("MANAGEMENT_TRACING_SAMPLING_PROBABILITY", "0.0")
                .withExposedPorts(8080)
                .waitingFor(Wait.forHttp("/actuator/health").forStatusCode(200))
                .withStartupTimeout(Duration.ofMinutes(3));

        // HAProxy gives the service an address that survives a restart (ADR-0019); it re-resolves the service's name.
        GenericContainer<?> haproxy = new GenericContainer<>(image("haproxy", null))
                .withNetwork(network)
                .withCopyToContainer(Transferable.of(HAPROXY_CONFIG), "/usr/local/etc/haproxy/haproxy.cfg")
                .withExposedPorts(8080, STATS_PORT)
                .waitingFor(Wait.forHttp("/stats").forPort(STATS_PORT));

        List<GenericContainer<?>> dependencies = List.of(kafka, registry, accountSystem);
        try {
            Startables.deepStart(postgres, kafka, registry, accountSystem).join();
            service.start();
            haproxy.start();
            awaitService(haproxy, true);
            createReadOnlyRole(postgres, oraclePassword);
        } catch (RuntimeException e) {
            stop(haproxy, service, dependencies, postgres, network);
            throw e;
        }
        PGSimpleDataSource readOnly = new PGSimpleDataSource();
        readOnly.setUrl(postgres.getJdbcUrl());
        readOnly.setUser(ORACLE_ROLE);
        readOnly.setPassword(oraclePassword);
        return new ReferenceTarget(
                network,
                postgres,
                dependencies,
                service,
                haproxy,
                LocalToken.forCustomer(CUSTOMER, jwtSecret),
                readOnly);
    }

    @Override
    public URI baseUri() {
        return URI.create("http://" + haproxy.getHost() + ":" + haproxy.getMappedPort(8080));
    }

    /**
     * Opens a connection with full rights on the service's database, for the crash point alone (ADR-0019). The oracle
     * never uses it.
     */
    Connection adminConnection() throws SQLException {
        return postgres.createConnection("");
    }

    /** Kills the service with SIGKILL, starts the same container again, and returns once HAProxy reports it up. */
    void killAndRestartService() {
        DockerClient docker = DockerClientFactory.instance().client();
        docker.killContainerCmd(service.getContainerId()).withSignal("SIGKILL").exec();
        awaitService(haproxy, false);
        docker.startContainerCmd(service.getContainerId()).exec();
        awaitService(haproxy, true);
    }

    String token() {
        return token;
    }

    /** Connects as a role that may only read, so the database refuses writes whatever the driver does. */
    DataSource readOnlyDataSource() {
        return readOnlyDataSource;
    }

    @Override
    public void close() {
        stop(haproxy, service, dependencies, postgres, network);
    }

    // Polls HAProxy's own health view, which checks the service every second; no fault depends on this wait.
    private static void awaitService(GenericContainer<?> haproxy, boolean up) {
        URI stats = URI.create("http://" + haproxy.getHost() + ":" + haproxy.getMappedPort(STATS_PORT) + "/stats;csv");
        long deadline = System.nanoTime() + Duration.ofMinutes(3).toNanos();
        try (HttpClient http = HttpClient.newHttpClient()) {
            while (System.nanoTime() < deadline) {
                String csv = http.send(HttpRequest.newBuilder(stats).build(), HttpResponse.BodyHandlers.ofString())
                        .body();
                List<String> header = Arrays.asList(
                        csv.lines().findFirst().orElseThrow().replace("# ", "").split(","));
                int svname = header.indexOf("svname");
                int status = header.indexOf("status");
                boolean isUp = csv.lines()
                        .map(l -> l.split(","))
                        .filter(f -> f.length > status && f[svname].equals(SERVICE))
                        .anyMatch(f -> f[status].startsWith("UP"));
                if (isUp == up) {
                    return;
                }
                Thread.sleep(500);
            }
        } catch (IOException e) {
            throw new IllegalStateException("could not read HAProxy's statistics: " + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted while waiting for the service", e);
        }
        throw new IllegalStateException("the service did not become " + (up ? "up" : "down") + " within 3 minutes");
    }

    // Run once Flyway has migrated, so the grant covers the service's tables. The role lives only in this
    // throw-away database.
    private static void createReadOnlyRole(PostgreSQLContainer postgres, String password) {
        try (Connection c = postgres.createConnection("");
                Statement s = c.createStatement()) {
            s.execute("CREATE ROLE " + ORACLE_ROLE + " LOGIN PASSWORD '" + password + "'");
            s.execute("GRANT CONNECT ON DATABASE payments TO " + ORACLE_ROLE);
            s.execute("GRANT USAGE ON SCHEMA public TO " + ORACLE_ROLE);
            s.execute("GRANT SELECT ON ALL TABLES IN SCHEMA public TO " + ORACLE_ROLE);
        } catch (SQLException e) {
            throw new IllegalStateException("could not create the oracle's read-only role", e);
        }
    }

    private static void stop(
            GenericContainer<?> haproxy,
            GenericContainer<?> service,
            List<GenericContainer<?>> dependencies,
            PostgreSQLContainer postgres,
            Network network) {
        haproxy.stop();
        service.stop();
        dependencies.forEach(GenericContainer::stop);
        postgres.stop();
        network.close();
    }

    private static DockerImageName image(String name, String compatibleWith) {
        DockerImageName image = DockerImageName.parse(VersionsLock.image(name));
        return compatibleWith == null ? image : image.asCompatibleSubstituteFor(compatibleWith);
    }

    private static String hex(SecureRandom random, int bytes) {
        byte[] b = new byte[bytes];
        random.nextBytes(b);
        return HexFormat.of().formatHex(b);
    }
}
