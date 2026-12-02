/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.adapter.fineract;

import com.codeaiforge.pck.core.versions.VersionsLock;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import javax.sql.DataSource;
import org.mariadb.jdbc.MariaDbDataSource;
import org.postgresql.ds.PGSimpleDataSource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.Network;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * The database Fineract runs on in a cell, PostgreSQL or MariaDB (the study's {@code PROTOCOL.md} §3), and everything
 * the target does differently on each. The rest of the adapter is the same on both.
 */
enum Database {
    POSTGRES("fineract-postgres", 5432, "org.postgresql.Driver", "jdbc:postgresql", "fineract"),

    /**
     * Run as Fineract's own MariaDB setup at the pinned commit runs it ({@code config/docker/mariadb} and {@code
     * config/docker/mysql}): snapshot isolation off, utf8mb4. Names are not resolved, so a client's host is its address
     * on the target's network, which the crash point needs (ADR-0022).
     */
    MARIADB("fineract-mariadb", 3306, "org.mariadb.jdbc.Driver", "jdbc:mariadb", "root");

    /** The database Fineract keeps its tenants in; the tenant's own database is {@link FineractTarget}'s. */
    static final String TENANTS_DB = "fineract_tenants";

    private final String image;
    private final int port;
    private final String driver;
    private final String scheme;
    private final String adminUser;

    Database(String image, int port, String driver, String scheme, String adminUser) {
        this.image = image;
        this.port = port;
        this.driver = driver;
        this.scheme = scheme;
        this.adminUser = adminUser;
    }

    /** @param name {@code postgres} or {@code mariadb}, as in a cell id */
    static Database named(String name) {
        return Arrays.stream(values())
                .filter(d -> d.name().toLowerCase(Locale.ROOT).equals(name))
                .findFirst()
                .orElseThrow(
                        () -> new IllegalArgumentException("unknown database '" + name + "': postgres or mariadb"));
    }

    int port() {
        return port;
    }

    String driver() {
        return driver;
    }

    String adminUser() {
        return adminUser;
    }

    /** @return the URL Fineract's replicas use, on the target's network */
    String internalUrl() {
        return scheme + "://db:" + port + "/" + TENANTS_DB;
    }

    /** @return the URL of {@code database} from this process */
    String url(GenericContainer<?> db, String database) {
        return scheme + "://" + db.getHost() + ":" + db.getMappedPort(port) + "/" + database;
    }

    /** The database container, holding {@link #TENANTS_DB}, reachable as {@code db} on {@code network}. */
    GenericContainer<?> container(String password, Network network) {
        DockerImageName image = DockerImageName.parse(VersionsLock.image(this.image));
        GenericContainer<?> db = switch (this) {
            case POSTGRES ->
                new PostgreSQLContainer(image.asCompatibleSubstituteFor("postgres"))
                        .withDatabaseName(TENANTS_DB)
                        .withUsername(adminUser)
                        .withPassword(password);
            case MARIADB ->
                new GenericContainer<>(image)
                        .withEnv("MARIADB_ROOT_PASSWORD", password)
                        .withEnv("MARIADB_DATABASE", TENANTS_DB)
                        .withCommand(
                                "--innodb-snapshot-isolation=OFF",
                                "--character-set-server=utf8mb4",
                                "--collation-server=utf8mb4_unicode_ci",
                                "--skip-name-resolve")
                        .withExposedPorts(port)
                        // The image's entrypoint starts a temporary server to initialise, then the real one.
                        .waitingFor(Wait.forLogMessage(".*ready for connections.*", 2));
        };
        return db.withNetwork(network).withNetworkAliases("db");
    }

    /**
     * Gives {@code user} read access to {@code database} and nothing else: the database refuses the oracle's writes,
     * whatever the driver does. Run once Fineract has migrated the tenant, so a table-level grant covers its tables.
     *
     * @param admin a connection to {@link #TENANTS_DB} as {@link #adminUser()}
     * @param tenant a connection to {@code database} as {@link #adminUser()}
     */
    void createReadOnlyUser(Connection admin, Connection tenant, String database, String user, String password)
            throws SQLException {
        List<String> admins;
        List<String> tenants;
        switch (this) {
            case POSTGRES -> {
                admins = List.of(
                        "CREATE ROLE " + user + " LOGIN PASSWORD '" + password + "'",
                        "GRANT CONNECT ON DATABASE " + database + " TO " + user);
                tenants = List.of(
                        "GRANT USAGE ON SCHEMA public TO " + user,
                        "GRANT SELECT ON ALL TABLES IN SCHEMA public TO " + user);
            }
            case MARIADB -> {
                admins = List.of(
                        "CREATE USER '" + user + "'@'%' IDENTIFIED BY '" + password + "'",
                        "GRANT SELECT ON " + database + ".* TO '" + user + "'@'%'");
                tenants = List.of();
            }
            default -> throw new IllegalStateException(name());
        }
        try (Statement s = admin.createStatement()) {
            for (String sql : admins) {
                s.execute(sql);
            }
        }
        try (Statement s = tenant.createStatement()) {
            for (String sql : tenants) {
                s.execute(sql);
            }
        }
    }

    /** A data source for {@code url} as {@code user}. */
    DataSource dataSource(String url, String user, String password) throws SQLException {
        return switch (this) {
            case POSTGRES -> {
                PGSimpleDataSource ds = new PGSimpleDataSource();
                ds.setUrl(url);
                ds.setUser(user);
                ds.setPassword(password);
                yield ds;
            }
            case MARIADB -> {
                MariaDbDataSource ds = new MariaDbDataSource(url);
                ds.setUser(user);
                ds.setPassword(password);
                yield ds;
            }
        };
    }

    /**
     * The address of every client session waiting on a lock the current session holds (ADR-0018): on PostgreSQL from
     * {@code pg_blocking_pids}, on MariaDB from InnoDB's lock waits, a host being {@code address:port}. InnoDB refreshes
     * those views only when they were not read for 100 ms, so they are polled more slowly than that (ADR-0022).
     */
    String blockedClientsSql() {
        return switch (this) {
            case POSTGRES ->
                "SELECT host(client_addr) FROM pg_stat_activity WHERE pg_backend_pid() = ANY(pg_blocking_pids(pid))";
            case MARIADB ->
                "SELECT SUBSTRING_INDEX(p.HOST, ':', 1) FROM information_schema.INNODB_LOCK_WAITS w"
                        + " JOIN information_schema.INNODB_TRX b ON b.trx_id = w.blocking_trx_id"
                        + " JOIN information_schema.INNODB_TRX r ON r.trx_id = w.requesting_trx_id"
                        + " JOIN information_schema.PROCESSLIST p ON p.ID = r.trx_mysql_thread_id"
                        + " WHERE b.trx_mysql_thread_id = CONNECTION_ID()";
        };
    }
}
