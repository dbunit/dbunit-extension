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

import java.util.List;

import org.springframework.test.context.BootstrapUtils;
import org.springframework.test.context.ContextConfigurationAttributes;
import org.springframework.test.context.ContextCustomizer;
import org.springframework.test.context.ContextCustomizerFactory;
import org.springframework.test.context.TestContextBootstrapper;
import org.springframework.test.context.TestExecutionListener;

/**
 * Fails a test class that uses dbUnit annotations while its {@code @TestExecutionListeners}
 * declaration leaves {@link DbUnitTestExecutionListener} out, which would otherwise pass with
 * none of its prep, verification or teardown run.
 *
 * <p>
 * A {@code @TestExecutionListeners} declaration replaces Spring's default listeners, the
 * listener among them, unless it says {@code mergeMode = MERGE_WITH_DEFAULTS}. Spring loads
 * every {@link ContextCustomizerFactory} of {@code META-INF/spring.factories} whatever a class
 * declares about its listeners, so this factory sees each test class that loads an application
 * context. It checks the class only when the listener would act on it, by the rules of
 * {@link DbUnitTestExecutionListener#usesDbUnitAnnotations(Class)}: an
 * {@code org.dbunit.annotation} annotation or a {@code @DbUnitTester} or {@code @DbUnitTestCase}
 * field, but not {@code @DbUnitSpringTest} alone, and never for a class that JUnit Jupiter runs
 * with {@code DbUnitExtension}. It adds nothing to the context and nothing to its cache key.
 *
 * <p>
 * It does nothing on a Spring Framework older than 6.0, where the listener does nothing either.
 *
 * <p>This type is internal to dbUnit; Spring instantiates it from {@code spring.factories}.
 *
 * @author Jeff Jensen
 * @since 3.6.0
 */
class DbUnitListenerRegistrationCheck implements ContextCustomizerFactory
{
    private final DbUnitTestExecutionListener listener = new DbUnitTestExecutionListener();

    private final boolean springIsRecentEnough = DbUnitTestExecutionListener
            .newSpringVersionCheck(DbUnitListenerRegistrationCheck.class.getClassLoader())
            .getAsBoolean();

    /**
     * Fails the test class when it uses dbUnit annotations and its listeners leave
     * {@link DbUnitTestExecutionListener} out.
     *
     * @param testClass The test class.
     * @param configAttributes The context configuration attributes of the test class.
     * @return Always {@code null}, as the check customizes no context.
     * @throws IllegalStateException If the test class uses dbUnit annotations and its listeners
     *             leave {@link DbUnitTestExecutionListener} out.
     */
    @Override
    public ContextCustomizer createContextCustomizer(final Class<?> testClass,
            final List<ContextConfigurationAttributes> configAttributes)
    {
        if (!springIsRecentEnough)
        {
            return null;
        }
        final boolean usesDbUnitAnnotations = listener.usesDbUnitAnnotations(testClass);
        if (usesDbUnitAnnotations && !registersTheListener(testClass))
        {
            throw new IllegalStateException(testClass.getName() + " uses dbUnit annotations,"
                    + " but its @TestExecutionListeners declaration replaces Spring's default"
                    + " test execution listeners and leaves out DbUnitTestExecutionListener, so"
                    + " dbUnit would run none of its prep, verification or teardown and its"
                    + " tests would pass unchecked. Add mergeMode = MERGE_WITH_DEFAULTS to the"
                    + " declaration, which keeps Spring's own listeners as well, or name"
                    + " DbUnitTestExecutionListener in it.");
        }
        return null;
    }

    private static boolean registersTheListener(final Class<?> testClass)
    {
        final TestContextBootstrapper bootstrapper =
                BootstrapUtils.resolveTestContextBootstrapper(testClass);
        final List<TestExecutionListener> listeners = bootstrapper.getTestExecutionListeners();
        return listeners.stream()
                .anyMatch(DbUnitTestExecutionListener.class::isInstance);
    }
}
