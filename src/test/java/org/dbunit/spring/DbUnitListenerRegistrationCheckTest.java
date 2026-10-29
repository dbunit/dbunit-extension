/*
 *
 * The DbUnit Database Testing Framework
 * Copyright (C)2002-2026, DbUnit.org
 *
 * This library is free software; you can redistribute it and/or
 * modify it under the terms of the GNU Lesser General Public
 * License as published by the Free Software Foundation; either
 * version 2.1 of the License, or (at your option) any later version.
 *
 * This library is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the GNU
 * Lesser General Public License for more details.
 *
 * You should have received a copy of the GNU Lesser General Public
 * License along with this library; if not, write to the Free Software
 * Foundation, Inc., 59 Temple Place, Suite 330, Boston, MA  02111-1307  USA
 *
 */
package org.dbunit.spring;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.platform.engine.discovery.DiscoverySelectors.selectClass;

import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

import org.dbunit.annotation.DbUnitExpected;
import org.dbunit.annotation.DbUnitPrep;
import org.dbunit.junit.jupiter.DbUnitTest;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.platform.engine.TestExecutionResult;
import org.junit.platform.testkit.engine.EngineExecutionResults;
import org.junit.platform.testkit.engine.EngineTestKit;
import org.junit.platform.testkit.engine.Event;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.ContextConfigurationAttributes;
import org.springframework.test.context.ContextCustomizer;
import org.springframework.test.context.NestedTestConfiguration;
import org.springframework.test.context.NestedTestConfiguration.EnclosingConfiguration;
import org.springframework.test.context.TestExecutionListeners;
import org.springframework.test.context.TestExecutionListeners.MergeMode;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.context.support.DependencyInjectionTestExecutionListener;

/**
 * Proves, through {@link EngineTestKit} and Spring's {@code SpringExtension}, that a test class
 * that uses dbUnit annotations under a {@code @TestExecutionListeners} declaration that leaves
 * {@link DbUnitTestExecutionListener} out fails, instead of passing with none of its prep,
 * verification or teardown run.
 */
class DbUnitListenerRegistrationCheckTest
{
    @Test
    void testCreateContextCustomizer_replacingDeclarationWithDbUnitAnnotation_failsTheClassNamingTheFix()
    {
        final EngineExecutionResults results = execute(ReplacingDeclarationWithExpected.class);

        final List<Throwable> failures = failuresOf(results.containerEvents().failed().list());
        assertThat(failures).as("The class container fails, with one exception.").hasSize(1);
        assertThat(failures.get(0))
                .as("A class whose listeners leave dbUnit out must fail, not pass.")
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(ReplacingDeclarationWithExpected.class.getName())
                .hasMessageContaining("mergeMode = MERGE_WITH_DEFAULTS");
        assertThat(results.testEvents().started().count())
                .as("A class whose listeners leave dbUnit out runs none of its tests.").isZero();
    }

    @Test
    void testCreateContextCustomizer_replacingDeclarationNamingTheListener_returnsNull()
    {
        final ContextCustomizer customizer =
                createContextCustomizer(ReplacingDeclarationNamingTheListener.class);

        assertThat(customizer)
                .as("A declaration that names the listener keeps dbUnit, so the class passes the"
                        + " check.")
                .isNull();
    }

    @Test
    void testCreateContextCustomizer_mergingDeclaration_returnsNull()
    {
        final ContextCustomizer customizer = createContextCustomizer(MergingDeclaration.class);

        assertThat(customizer)
                .as("A declaration that merges with the defaults keeps the listener, so the class"
                        + " passes the check.")
                .isNull();
    }

    @Test
    void testCreateContextCustomizer_replacingDeclarationWithDbUnitExtension_returnsNull()
    {
        final ContextCustomizer customizer =
                createContextCustomizer(ReplacingDeclarationWithDbUnitExtension.class);

        assertThat(customizer)
                .as("DbUnitExtension runs dbUnit for the class, so it needs no listener.")
                .isNull();
    }

    @Test
    void testCreateContextCustomizer_noDbUnitAnnotation_returnsNull()
    {
        final ContextCustomizer customizer =
                createContextCustomizer(ReplacingDeclarationWithoutDbUnit.class);

        assertThat(customizer)
                .as("A class that uses no dbUnit annotation needs no listener.")
                .isNull();
    }

    @Test
    void testCreateContextCustomizer_dbUnitSpringTestWithoutDbUnitAnnotation_returnsNull()
    {
        final ContextCustomizer customizer =
                createContextCustomizer(DbUnitSpringTestWithoutDbUnitAnnotation.class);

        assertThat(customizer)
                .as("@DbUnitSpringTest alone opts no test into dbUnit, so the class loses nothing"
                        + " without the listener.")
                .isNull();
    }

    @Test
    void testCreateContextCustomizer_annotationOnEnclosingClassOfNestedClass_failsTheClass()
    {
        final DbUnitListenerRegistrationCheck check = new DbUnitListenerRegistrationCheck();
        final List<ContextConfigurationAttributes> attributes = Collections.emptyList();

        assertThatThrownBy(() -> check.createContextCustomizer(
                EnclosingWithPrep.NestedTests.class, attributes))
                        .as("A @Nested class inherits the listener declaration and the dbUnit"
                                + " annotations of the class around it.")
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessageContaining(EnclosingWithPrep.NestedTests.class.getName());
    }

    @Test
    void testCreateContextCustomizer_overrideNestedClassReplacingListenersWithoutOwnAnnotation_returnsNull()
    {
        final ContextCustomizer customizer =
                createContextCustomizer(EnclosingWithPrepAndOverrides.WithoutOwnPrep.class);

        assertThat(customizer)
                .as("An OVERRIDE nested class inherits no dbUnit annotation, so the check leaves"
                        + " it alone.")
                .isNull();
    }

    @Test
    void testCreateContextCustomizer_overrideNestedClassReplacingListenersWithOwnPrep_failsTheClass()
    {
        final DbUnitListenerRegistrationCheck check = new DbUnitListenerRegistrationCheck();
        final List<ContextConfigurationAttributes> attributes = Collections.emptyList();

        assertThatThrownBy(() -> check.createContextCustomizer(
                EnclosingWithPrepAndOverrides.WithOwnPrep.class, attributes))
                        .as("An OVERRIDE nested class that declares its own dbUnit annotation"
                                + " still needs the listener.")
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessageContaining(
                                EnclosingWithPrepAndOverrides.WithOwnPrep.class.getName());
    }

    @Test
    void testCreateContextCustomizer_overrideNestedClassUnderDbUnitExtension_returnsNull()
    {
        final ContextCustomizer customizer =
                createContextCustomizer(EnclosingWithDbUnitExtension.OverridingTests.class);

        assertThat(customizer)
                .as("A nested class whose enclosing class registers DbUnitExtension is left to"
                        + " the extension.")
                .isNull();
    }

    private static ContextCustomizer createContextCustomizer(final Class<?> testClass)
    {
        final DbUnitListenerRegistrationCheck check = new DbUnitListenerRegistrationCheck();
        final List<ContextConfigurationAttributes> attributes = Collections.emptyList();
        return check.createContextCustomizer(testClass, attributes);
    }

    private static EngineExecutionResults execute(final Class<?> testClass)
    {
        return EngineTestKit.engine("junit-jupiter").selectors(selectClass(testClass)).execute();
    }

    private static List<Throwable> failuresOf(final List<Event> events)
    {
        return events.stream().map(event -> event.getRequiredPayload(TestExecutionResult.class))
                .map(result -> result.getThrowable().orElse(null)).collect(Collectors.toList());
    }

    @ExtendWith(SpringExtension.class)
    @ContextConfiguration(classes = {})
    @TestExecutionListeners(DependencyInjectionTestExecutionListener.class)
    static class ReplacingDeclarationWithExpected
    {
        @Test
        @DbUnitExpected("/no-such-file.xml")
        void test()
        {
        }
    }

    @TestExecutionListeners({DependencyInjectionTestExecutionListener.class,
            DbUnitTestExecutionListener.class})
    static class ReplacingDeclarationNamingTheListener
    {
        @Test
        @DbUnitExpected("/no-such-file.xml")
        void test()
        {
        }
    }

    @TestExecutionListeners(listeners = DependencyInjectionTestExecutionListener.class,
            mergeMode = MergeMode.MERGE_WITH_DEFAULTS)
    static class MergingDeclaration
    {
        @Test
        @DbUnitExpected("/no-such-file.xml")
        void test()
        {
        }
    }

    @DbUnitTest
    @TestExecutionListeners(DependencyInjectionTestExecutionListener.class)
    static class ReplacingDeclarationWithDbUnitExtension
    {
        @Test
        @DbUnitExpected("/no-such-file.xml")
        void test()
        {
        }
    }

    @TestExecutionListeners(DependencyInjectionTestExecutionListener.class)
    static class ReplacingDeclarationWithoutDbUnit
    {
        @Test
        void test()
        {
        }
    }

    @DbUnitSpringTest
    @TestExecutionListeners(DependencyInjectionTestExecutionListener.class)
    static class DbUnitSpringTestWithoutDbUnitAnnotation
    {
        @Test
        void test()
        {
        }
    }

    @DbUnitPrep("/no-such-file.xml")
    static class EnclosingWithPrepAndOverrides
    {
        @Nested
        @NestedTestConfiguration(EnclosingConfiguration.OVERRIDE)
        @TestExecutionListeners(DependencyInjectionTestExecutionListener.class)
        class WithoutOwnPrep
        {
            @Test
            void test()
            {
            }
        }

        @Nested
        @NestedTestConfiguration(EnclosingConfiguration.OVERRIDE)
        @TestExecutionListeners(DependencyInjectionTestExecutionListener.class)
        class WithOwnPrep
        {
            @Test
            @DbUnitPrep("/no-such-file.xml")
            void test()
            {
            }
        }
    }

    @DbUnitTest
    static class EnclosingWithDbUnitExtension
    {
        @Nested
        @NestedTestConfiguration(EnclosingConfiguration.OVERRIDE)
        @TestExecutionListeners(DependencyInjectionTestExecutionListener.class)
        class OverridingTests
        {
            @Test
            @DbUnitPrep("/no-such-file.xml")
            void test()
            {
            }
        }
    }

    @TestExecutionListeners(DependencyInjectionTestExecutionListener.class)
    @DbUnitPrep("/no-such-file.xml")
    static class EnclosingWithPrep
    {
        @Nested
        class NestedTests
        {
            @Test
            void test()
            {
            }
        }
    }
}
