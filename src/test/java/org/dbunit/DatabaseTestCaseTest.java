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
package org.dbunit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;

import org.dbunit.database.DatabaseConfig;
import org.dbunit.database.IDatabaseConnection;
import org.dbunit.dataset.DefaultDataSet;
import org.dbunit.dataset.IDataSet;
import org.dbunit.operation.DatabaseOperation;
import org.junit.jupiter.api.Test;

class DatabaseTestCaseTest
{
    private static final DatabaseOperation DOES_NOTHING = new DatabaseOperation()
    {
        @Override
        public void execute(final IDatabaseConnection connection, final IDataSet dataSet)
        {
            // Lets the tester retrieve its connection without touching a database.
        }
    };

    private static final DatabaseOperation FAILS = new DatabaseOperation()
    {
        @Override
        public void execute(final IDatabaseConnection connection, final IDataSet dataSet)
        {
            throw new IllegalStateException("The setup operation failed.");
        }
    };

    private final DatabaseConfig config = new DatabaseConfig();

    private final IDatabaseConnection connection = connection(config);

    private static IDatabaseConnection connection(final DatabaseConfig config)
    {
        final IDatabaseConnection connection = mock(IDatabaseConnection.class);
        when(connection.getConfig()).thenReturn(config);
        return connection;
    }

    /**
     * Records the configurations it offers to the row count check warning instead of resolving
     * them, so a test sees when the warning is consulted without the warning's state for the
     * whole JVM.
     */
    private static class RecordingTestCase extends DatabaseTestCase
    {
        private final IDatabaseConnection connection;

        private final DatabaseOperation operation;

        private final List<DatabaseConfig> offeredConfigs = new ArrayList<>();

        RecordingTestCase(final IDatabaseConnection connection,
                final DatabaseOperation operation)
        {
            this.connection = connection;
            this.operation = operation;
        }

        @Override
        protected IDatabaseConnection getConnection()
        {
            return connection;
        }

        @Override
        protected IDataSet getDataSet() throws Exception
        {
            return new DefaultDataSet();
        }

        @Override
        protected DatabaseOperation getSetUpOperation()
        {
            return operation;
        }

        @Override
        protected DatabaseOperation getTearDownOperation()
        {
            return operation;
        }

        @Override
        void warnIfTheRowCountCheckIsOn(final DatabaseConfig databaseConfig)
        {
            offeredConfigs.add(databaseConfig);
        }
    }

    @Test
    void testSetUp_testerRetrievesAConnection_offersItsConfigToTheRowCountCheckWarning()
            throws Exception
    {
        final RecordingTestCase testCase = new RecordingTestCase(connection, DOES_NOTHING);

        testCase.setUp();

        assertThat(testCase.offeredConfigs)
                .as("The check does not run for this test, so the configuration of the"
                        + " connection its setup retrieves decides whether to warn.")
                .isNotEmpty().containsOnly(config);
    }

    @Test
    void testTearDown_testerRetrievesAConnection_offersItsConfigToTheRowCountCheckWarning()
            throws Exception
    {
        final RecordingTestCase testCase = new RecordingTestCase(connection, DOES_NOTHING);
        testCase.setUp();
        testCase.offeredConfigs.clear();

        testCase.tearDown();

        assertThat(testCase.offeredConfigs)
                .as("A test whose setup retrieves no connection is still warned about from its"
                        + " teardown.")
                .isNotEmpty().containsOnly(config);
    }

    @Test
    void testOperationListener_connectionRetrievedOutsideSetUpAndTearDown_offersNothing()
            throws Exception
    {
        final RecordingTestCase testCase = new RecordingTestCase(connection, DOES_NOTHING);

        testCase.getOperationListener().connectionRetrieved(connection);

        assertThat(testCase.offeredConfigs)
                .as("DefaultPrepAndExpectedTestCase installs this listener for preTest() and"
                        + " postTest() too, which run the check, so only this class's own setUp()"
                        + " and tearDown() consult the warning.")
                .isEmpty();
    }

    @Test
    void testSetUp_setUpOperationFails_laterRetrievalOffersNothing() throws Exception
    {
        final RecordingTestCase testCase = new RecordingTestCase(connection, FAILS);
        assertThatThrownBy(testCase::setUp).as("The setup operation fails.")
                .isInstanceOf(IllegalStateException.class);
        testCase.offeredConfigs.clear();

        testCase.getOperationListener().connectionRetrieved(connection);

        assertThat(testCase.offeredConfigs)
                .as("A failed setUp() does not leave the warning consulted for later"
                        + " retrievals.")
                .isEmpty();
    }
}
