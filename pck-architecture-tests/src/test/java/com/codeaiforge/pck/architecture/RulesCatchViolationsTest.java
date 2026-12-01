/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.architecture;

import static org.assertj.core.api.Assertions.assertThat;

import com.codeaiforge.pck.adapter.fixturea.FixtureA;
import com.codeaiforge.pck.adapter.fixtureb.FixtureB;
import com.codeaiforge.pck.core.model.fixture.ViolatesCore;
import com.codeaiforge.pck.oracle.fixture.SameModule;
import com.codeaiforge.pck.oracle.internal.fixture.Hidden;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.lang.ArchRule;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/** Each architecture rule must report the deliberate violations in the fixtures, so none can pass vacuously. */
class RulesCatchViolationsTest {

    static final JavaClasses FIXTURES = new ClassFileImporter()
            .importClasses(ViolatesCore.class, FixtureA.class, FixtureB.class, Hidden.class, SameModule.class);

    static Stream<ArchRule> rules() {
        return Stream.of(
                ArchitectureTest.CORE_DEPENDS_ONLY_ON_JDK_AND_SLF4J,
                ArchitectureTest.NOTHING_BUT_ADAPTERS_KNOWS_ADAPTERS,
                ArchitectureTest.ADAPTERS_ARE_INDEPENDENT,
                ArchitectureTest.INTERNALS_STAY_IN_THEIR_MODULE,
                ArchitectureTest.ONLY_SEEDED_RANDOMNESS,
                ArchitectureTest.TIME_ONLY_FROM_AN_INJECTED_CLOCK,
                ArchitectureTest.NO_DOUBLE_FIELDS_IN_MODEL,
                ArchitectureTest.NO_DOUBLE_PARAMETERS_IN_MODEL);
    }

    @ParameterizedTest
    @MethodSource("rules")
    void ruleReportsTheFixture(ArchRule rule) {
        assertThat(rule.evaluate(FIXTURES).hasViolation())
                .as(rule.getDescription())
                .isTrue();
    }

    @Test
    void ownModuleMayUseItsInternals() {
        JavaClasses own = new ClassFileImporter().importClasses(SameModule.class, Hidden.class);
        assertThat(ArchitectureTest.INTERNALS_STAY_IN_THEIR_MODULE.evaluate(own).hasViolation())
                .isFalse();
    }
}
