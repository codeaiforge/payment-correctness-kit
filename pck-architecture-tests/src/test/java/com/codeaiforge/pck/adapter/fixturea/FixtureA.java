/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.adapter.fixturea;

import com.codeaiforge.pck.adapter.fixtureb.FixtureB;

/** Deliberately depends on another adapter (rule 3). */
public class FixtureA {

    public Object other() {
        return new FixtureB();
    }
}
