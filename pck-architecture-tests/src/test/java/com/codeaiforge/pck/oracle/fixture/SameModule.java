/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.oracle.fixture;

import com.codeaiforge.pck.oracle.internal.fixture.Hidden;

/** Uses its own module's internals, which rule 4 allows. */
public class SameModule {

    public Object hidden() {
        return new Hidden();
    }
}
