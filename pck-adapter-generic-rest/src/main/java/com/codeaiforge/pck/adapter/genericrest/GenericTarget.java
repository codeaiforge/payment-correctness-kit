/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.adapter.genericrest;

import com.codeaiforge.pck.core.target.TargetHandle;

/** A generic-rest target, started from its Compose file or attached to by URL, and how its oracle connects. */
sealed interface GenericTarget extends TargetHandle permits ComposeTarget, UrlTarget {

    /** @return the oracle's JDBC URL */
    String oracleUrl();

    /** @return the read-only database user the oracle connects as */
    String oracleUser();

    /** @return that user's password */
    String oraclePassword();
}
