/*
 *
 * The DbUnit Database Testing Framework
 * Copyright (C)2002-2025, DbUnit.org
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
package org.dbunit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import java.sql.SQLException;

import org.dbunit.database.IDatabaseConnection;
import org.dbunit.database.MockDatabaseConnection;
import org.dbunit.dataset.DefaultDataSet;
import org.dbunit.dataset.IDataSet;
import org.dbunit.operation.DatabaseOperation;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for {@link DatabaseTestCase} that need no database.
 */
class DatabaseTestCaseTest
{
    @Test
    void testTearDownWithThrowable_tearDownThrowsTheTestFailureItself_throwsItUnchanged()
    {
        // a connection that stored its failure throws that same instance again on every call
        final SQLException failure = new SQLException("The connection is broken.");
        final DatabaseTestCase testSubject = makeTestSubject(failure);

        final Throwable thrown = catchThrowable(() -> testSubject.tearDown(failure));

        assertThat(thrown)
                .as("A failure that both the test and the tear down throw must be thrown as it"
                        + " is, not replaced by the IllegalArgumentException that adding a"
                        + " throwable to its own suppressed ones throws.")
                .isSameAs(failure);
        assertThat(thrown.getSuppressed())
                .as("A failure is not suppressed by itself.")
                .isEmpty();
    }

    @Test
    void testTearDownWithThrowable_tearDownThrowsAnotherFailure_throwsTestFailureWithItSuppressed()
    {
        final SQLException tearDownFailure = new SQLException("The tear down failed.");
        final DatabaseTestCase testSubject = makeTestSubject(tearDownFailure);
        final RuntimeException testFailure = new RuntimeException("The test failed.");

        final Throwable thrown = catchThrowable(() -> testSubject.tearDown(testFailure));

        assertThat(thrown)
                .as("The test failure in flight must be the one thrown.")
                .isSameAs(testFailure);
        assertThat(thrown.getSuppressed())
                .as("A tear down failure that is another instance must ride along as"
                        + " suppressed.")
                .containsExactly(tearDownFailure);
    }

    /**
     * Makes a test case whose tear down operation throws the given failure.
     */
    private static DatabaseTestCase makeTestSubject(final SQLException tearDownFailure)
    {
        return new DatabaseTestCase()
        {
            @Override
            protected IDatabaseConnection getConnection()
            {
                return new MockDatabaseConnection();
            }

            @Override
            protected IDataSet getDataSet()
            {
                return new DefaultDataSet();
            }

            @Override
            protected DatabaseOperation getTearDownOperation()
            {
                return new DatabaseOperation()
                {
                    @Override
                    public void execute(final IDatabaseConnection connection,
                            final IDataSet dataSet) throws SQLException
                    {
                        throw tearDownFailure;
                    }
                };
            }
        };
    }
}
