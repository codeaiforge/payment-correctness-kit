/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noCodeUnits;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noFields;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.Dependency;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClass.Predicates;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Module boundaries and determinism rules (CLAUDE.md). Only production classes are analysed; {@code
 * RulesCatchViolationsTest} proves each rule fires. Do not disable or weaken these rules.
 */
@AnalyzeClasses(packages = "com.codeaiforge.pck", importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureTest {

    @ArchTest
    static final ArchRule CORE_DEPENDS_ONLY_ON_JDK_AND_SLF4J = classes()
            .that()
            .resideInAPackage("..pck.core..")
            .should()
            .onlyDependOnClassesThat()
            .resideInAnyPackage("..pck.core..", "java..", "javax..", "org.slf4j..");

    @ArchTest
    static final ArchRule NOTHING_BUT_ADAPTERS_KNOWS_ADAPTERS = noClasses()
            .that()
            .resideInAnyPackage(
                    "..pck.core..",
                    "..pck.faults..",
                    "..pck.oracle..",
                    "..pck.scenarios..",
                    "..pck.runner..",
                    "..pck.report..")
            .should()
            .dependOnClassesThat()
            .resideInAPackage("..pck.adapter..");

    @ArchTest
    static final ArchRule ADAPTERS_ARE_INDEPENDENT =
            slices().matching("..pck.adapter.(*)..").should().notDependOnEachOther();

    @ArchTest
    static final ArchRule INTERNALS_STAY_IN_THEIR_MODULE = classes().should(notAccessInternalsOfAnotherModule());

    @ArchTest
    static final ArchRule ONLY_SEEDED_RANDOMNESS = noClasses()
            .should()
            .callMethod(UUID.class, "randomUUID")
            .orShould()
            .callMethod(Math.class, "random")
            .orShould()
            .callConstructor(Random.class);

    @ArchTest
    static final ArchRule TIME_ONLY_FROM_AN_INJECTED_CLOCK = noClasses()
            .should()
            .callMethod(Instant.class, "now")
            .orShould()
            .callMethod(LocalDateTime.class, "now")
            .orShould()
            .callMethod(System.class, "currentTimeMillis");

    @ArchTest
    static final ArchRule NO_DOUBLE_FIELDS_IN_MODEL = noFields()
            .that()
            .areDeclaredInClassesThat()
            .resideInAPackage("..pck.core.model..")
            .should()
            .haveRawType(double.class)
            .orShould()
            .haveRawType(Double.class);

    @ArchTest
    static final ArchRule NO_DOUBLE_PARAMETERS_IN_MODEL = noCodeUnits()
            .that()
            .areDeclaredInClassesThat()
            .resideInAPackage("..pck.core.model..")
            .should()
            .haveRawParameterTypes(anyDouble());

    private static final Pattern INTERNAL = Pattern.compile("^(com\\.codeaiforge\\.pck\\..*?)\\.internal(\\..*)?$");

    private static ArchCondition<JavaClass> notAccessInternalsOfAnotherModule() {
        return new ArchCondition<>("not access ..internal.. packages of another module") {
            @Override
            public void check(JavaClass origin, ConditionEvents events) {
                for (Dependency d : origin.getDirectDependenciesFromSelf()) {
                    Matcher m = INTERNAL.matcher(d.getTargetClass().getPackageName());
                    if (m.matches() && !isWithin(origin.getPackageName(), m.group(1))) {
                        events.add(SimpleConditionEvent.violated(d, d.getDescription()));
                    }
                }
            }
        };
    }

    private static boolean isWithin(String pkg, String root) {
        return pkg.equals(root) || pkg.startsWith(root + ".");
    }

    private static DescribedPredicate<List<JavaClass>> anyDouble() {
        DescribedPredicate<JavaClass> isDouble =
                Predicates.equivalentTo(double.class).or(Predicates.equivalentTo(Double.class));
        return DescribedPredicate.describe(
                "any double or Double", types -> types.stream().anyMatch(isDouble));
    }
}
