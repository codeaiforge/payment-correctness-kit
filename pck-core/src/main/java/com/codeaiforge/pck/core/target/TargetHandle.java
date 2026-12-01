/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.core.target;

import java.net.URI;

/** A started or attached target. Closing it stops what the adapter started. */
public interface TargetHandle extends AutoCloseable {

    /** @return the base URI attempts are sent to */
    URI baseUri();

    @Override
    void close();
}
