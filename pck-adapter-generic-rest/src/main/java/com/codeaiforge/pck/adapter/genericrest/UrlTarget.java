/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.adapter.genericrest;

import java.net.URI;

/**
 * A running environment pck did not start and never stops (ADR-0030). Its oracle connects with credentials from
 * pck's own environment, never from the YAML.
 *
 * @param baseUri where attempts go
 * @param oracleUrl the oracle's JDBC URL
 * @param oracleUser a database user that may only read
 * @param oraclePassword its password
 */
record UrlTarget(URI baseUri, String oracleUrl, String oracleUser, String oraclePassword) implements GenericTarget {

    /** pck did not start it, so there is nothing to stop. */
    @Override
    public void close() {}

    @Override
    public String toString() {
        // The password must never reach a log or an exception message.
        return "UrlTarget[" + baseUri + ", " + oracleUrl + ", user " + oracleUser + "]";
    }
}
