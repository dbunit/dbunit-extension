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
package org.dbunit.junit.jupiter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.platform.engine.discovery.DiscoverySelectors.selectClass;

import org.dbunit.DatabaseEnvironment;
import org.dbunit.DefaultDatabaseTester;
import org.dbunit.IDatabaseTester;
import org.dbunit.IOperationListener;
import org.dbunit.database.IDatabaseConnection;
import org.dbunit.dataset.DefaultDataSet;
import org.dbunit.operation.DatabaseOperation;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.platform.testkit.engine.EngineTestKit;

/**
 * Real-database integration test proving a tester whose {@link IOperationListener} is the no-op
 * listener - the established signal that its connection is managed elsewhere - keeps that
 * connection open through a {@link DbUnitExtension} test, with the setup and teardown on a
 * database operation and with them off. {@link DatabaseEnvironment#getConnection()} silently
 * reopens a closed connection, so these tests assert on the very connection object handed to the
 * tester instead of re-asking the environment for one.
 */
class DbUnitExtensionNoOpListenerIT
{
    @Test
    void testAfterTestExecution_noOpTesterWithNoneOperations_leavesTheTestersConnectionOpen()
            throws Exception
    {
        assertConnectionStaysOpen(DatabaseOperation.NONE, DatabaseOperation.NONE);
    }

    @Test
    void testAfterTestExecution_noOpTesterWithDeleteAllOperations_leavesTheTestersConnectionOpen()
            throws Exception
    {
        assertConnectionStaysOpen(DatabaseOperation.DELETE_ALL, DatabaseOperation.DELETE_ALL);
    }

    private static void assertConnectionStaysOpen(final DatabaseOperation setUp,
            final DatabaseOperation tearDown) throws Exception
    {
        final DatabaseEnvironment environment = DatabaseEnvironment.getInstance();
        try
        {
            final IDatabaseConnection connection = environment.getConnection();
            final IDatabaseTester tester = new DefaultDatabaseTester(connection);
            tester.setOperationListener(IOperationListener.NO_OP_OPERATION_LISTENER);
            tester.setDataSet(new DefaultDataSet());
            tester.setSetUpOperation(setUp);
            tester.setTearDownOperation(tearDown);
            NoOpSample.tester = tester;

            EngineTestKit.engine("junit-jupiter").selectors(selectClass(NoOpSample.class))
                    .execute().testEvents()
                    .assertStatistics(stats -> stats.started(1).succeeded(1));

            assertThat(connection.getConnection().isClosed())
                    .as("A test must not close a connection whose tester has the no-op"
                            + " listener, because that connection is managed elsewhere.")
                    .isFalse();
        } finally
        {
            environment.closeConnection();
        }
    }

    @ExtendWith(DbUnitExtension.class)
    static class NoOpSample
    {
        static IDatabaseTester tester;

        IDatabaseTester databaseTester = tester;

        @Test
        void doNothing()
        {
        }
    }
}
