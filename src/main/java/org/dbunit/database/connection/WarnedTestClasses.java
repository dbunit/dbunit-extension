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
package org.dbunit.database.connection;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Remembers, in the JVM, which test classes a kind of warning has been given for, without keeping
 * any class loader alive. The JUnit Jupiter {@code DbUnitExtension} gives its connection
 * warnings once for a test class, not once for a tester as {@link WarnedTesters} does: a test
 * class that holds its tester in an instance field gets a new tester for every test, under
 * JUnit Jupiter's default of one test instance per test method, so a warning given once for a
 * tester would come in every test. So each kind of warning keeps one of these.
 *
 * <p>Thread safe, as the tests of a class may run in parallel.
 *
 * @since 3.6.0
 */
class WarnedTestClasses
{
    private final ClassValue<AtomicBoolean> warnedFlags = new ClassValue<AtomicBoolean>()
    {
        @Override
        protected AtomicBoolean computeValue(final Class<?> testClass)
        {
            return new AtomicBoolean();
        }
    };

    /**
     * Records that a warning is about to be given for the test class.
     *
     * @param testClass The test class the warning is for; not {@code null}.
     * @return {@code true} when no warning has been recorded for the class yet, so the caller is
     *         to warn; {@code false} when it has been warned about already.
     */
    boolean isFirstWarningFor(final Class<?> testClass)
    {
        final AtomicBoolean warned = warnedFlags.get(testClass);
        return warned.compareAndSet(false, true);
    }
}
