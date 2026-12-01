/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.adapter.reference;

import com.codeaiforge.pck.core.target.TargetHandle;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.Properties;
import javax.sql.DataSource;
import org.postgresql.ds.PGSimpleDataSource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.Network;
import org.testcontainers.containers.wait.strategy.Wait;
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

    private final Network network;
    private final PostgreSQLContainer postgres;
    private final List<GenericContainer<?>> dependencies;
    private final GenericContainer<?> service;
    private final String token;
    private final DataSource readOnlyDataSource;

    private ReferenceTarget(
            Network network,
            PostgreSQLContainer postgres,
            List<GenericContainer<?>> dependencies,
            GenericContainer<?> service,
            String token,
            DataSource readOnlyDataSource) {
        this.network = network;
        this.postgres = postgres;
        this.dependencies = dependencies;
        this.service = service;
        this.token = token;
        this.readOnlyDataSource = readOnlyDataSource;
    }

    static ReferenceTarget start() {
        Properties images = versionsLock();
        // Credentials are made per run and never leave this process and its containers.
        SecureRandom secrets = new SecureRandom();
        String jwtSecret = hex(secrets, 32);
        String oraclePassword = hex(secrets, 16);

        Network network = Network.newNetwork();
        PostgreSQLContainer postgres = new PostgreSQLContainer(image(images, "postgres", "postgres"))
                .withNetwork(network)
                .withNetworkAliases("postgres")
                .withDatabaseName("payments");
        KafkaContainer kafka = new KafkaContainer(image(images, "kafka", "apache/kafka"))
                .withNetwork(network)
                .withNetworkAliases("kafka")
                .withListener("kafka:19092");
        GenericContainer<?> registry = new GenericContainer<>(image(images, "schema-registry", null))
                .withNetwork(network)
                .withNetworkAliases("schema-registry")
                .withEnv("APICURIO_RULES_GLOBAL_COMPATIBILITY", "FULL_TRANSITIVE")
                .withExposedPorts(8080)
                .waitingFor(Wait.forHttp("/apis/registry/v3/system/info"));
        GenericContainer<?> accountSystem = new GenericContainer<>(image(images, "wiremock", null))
                .withNetwork(network)
                .withNetworkAliases("account-system")
                .withCopyToContainer(
                        MountableFile.forClasspathResource("com/codeaiforge/pck/adapter/reference/accounts.json"),
                        "/home/wiremock/mappings/accounts.json")
                .withExposedPorts(8080)
                .waitingFor(Wait.forHttp("/__admin/mappings"));
        String externalSystems = "http://account-system:8080";
        GenericContainer<?> service = new GenericContainer<>(image(images, "java-payment-service", null))
                .withNetwork(network)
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

        List<GenericContainer<?>> dependencies = List.of(kafka, registry, accountSystem);
        try {
            Startables.deepStart(postgres, kafka, registry, accountSystem).join();
            service.start();
            createReadOnlyRole(postgres, oraclePassword);
        } catch (RuntimeException e) {
            stop(service, dependencies, postgres, network);
            throw e;
        }
        PGSimpleDataSource readOnly = new PGSimpleDataSource();
        readOnly.setUrl(postgres.getJdbcUrl());
        readOnly.setUser(ORACLE_ROLE);
        readOnly.setPassword(oraclePassword);
        return new ReferenceTarget(
                network, postgres, dependencies, service, LocalToken.forCustomer(CUSTOMER, jwtSecret), readOnly);
    }

    @Override
    public URI baseUri() {
        return URI.create("http://" + service.getHost() + ":" + service.getMappedPort(8080));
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
        stop(service, dependencies, postgres, network);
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
            GenericContainer<?> service,
            List<GenericContainer<?>> dependencies,
            PostgreSQLContainer postgres,
            Network network) {
        service.stop();
        dependencies.forEach(GenericContainer::stop);
        postgres.stop();
        network.close();
    }

    private static Properties versionsLock() {
        Properties p = new Properties();
        try (InputStream in = ReferenceTarget.class.getResourceAsStream("/versions.lock")) {
            if (in == null) {
                throw new IllegalStateException("versions.lock is missing from the classpath");
            }
            p.load(in);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return p;
    }

    private static DockerImageName image(Properties lock, String name, String compatibleWith) {
        String ref = lock.getProperty(name);
        if (ref == null || !ref.contains("@sha256:") || ref.endsWith("PENDING")) {
            throw new IllegalStateException("versions.lock has no digest for " + name);
        }
        DockerImageName image = DockerImageName.parse(ref);
        return compatibleWith == null ? image : image.asCompatibleSubstituteFor(compatibleWith);
    }

    private static String hex(SecureRandom random, int bytes) {
        byte[] b = new byte[bytes];
        random.nextBytes(b);
        return HexFormat.of().formatHex(b);
    }
}
