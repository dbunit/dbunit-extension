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
package org.dbunit.annotation.runtime;

import java.lang.reflect.Method;

import org.dbunit.DefaultPrepAndExpectedTestCase;
import org.dbunit.operation.DatabaseOperation;
import org.dbunit.operation.DbUnitOperation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Reads the setup and teardown operations that a {@link DefaultPrepAndExpectedTestCase} runs,
 * which its {@code getSetUpOperation()} and {@code getTearDownOperation()} return and a subclass
 * can override. Both getters are {@code protected}, so this class calls them reflectively, which
 * dispatches to an override.
 *
 * @author Jeff Jensen
 * @since 3.6.0
 */
class TestCaseOperations
{
    private static final Logger log = LoggerFactory.getLogger(TestCaseOperations.class);

    private final DefaultPrepAndExpectedTestCase testCase;

    /**
     * Creates the reader for one test case.
     *
     * @param testCase The test case to read the operations of.
     */
    TestCaseOperations(final DefaultPrepAndExpectedTestCase testCase)
    {
        this.testCase = testCase;
    }

    /**
     * Returns the name of {@code operation} for a message: the {@link DbUnitOperation} constant
     * that stands for it, else its class name.
     *
     * @param operation The operation to name.
     * @return The name of the operation.
     */
    static String nameOf(final DatabaseOperation operation)
    {
        for (final DbUnitOperation candidate : DbUnitOperation.values())
        {
            if (candidate.toDatabaseOperation() == operation)
            {
                return candidate.name();
            }
        }
        return operation.getClass().getName();
    }

    /**
     * Tells whether a {@link DbUnitOperation} constant stands for {@code operation}.
     *
     * @param operation The operation to look up.
     * @return Whether the operation is one of those the constants stand for.
     */
    static boolean isDbUnitOperation(final DatabaseOperation operation)
    {
        for (final DbUnitOperation candidate : DbUnitOperation.values())
        {
            if (candidate.toDatabaseOperation() == operation)
            {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns the setup operation the test case runs.
     *
     * @return The operation, or {@code null} when the getter returns none or throws.
     */
    DatabaseOperation setUpOperation()
    {
        return read("getSetUpOperation");
    }

    /**
     * Returns the teardown operation the test case runs.
     *
     * @return The operation, or {@code null} when the getter returns none or throws.
     */
    DatabaseOperation tearDownOperation()
    {
        return read("getTearDownOperation");
    }

    private DatabaseOperation read(final String getterName)
    {
        try
        {
            final Method getter =
                    DefaultPrepAndExpectedTestCase.class.getDeclaredMethod(getterName);
            getter.setAccessible(true);
            return (DatabaseOperation) getter.invoke(testCase);
        } catch (final ReflectiveOperationException | RuntimeException e)
        {
            log.debug("The test case's {}() could not be read.", getterName, e);
            return null;
        }
    }
}
