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

import java.sql.Statement;
import java.util.concurrent.atomic.AtomicInteger;

import org.dbunit.DatabaseEnvironment;
import org.dbunit.DefaultDatabaseTester;
import org.dbunit.IDatabaseTester;
import org.dbunit.IOperationListener;
import org.dbunit.database.DatabaseConfig;
import org.dbunit.database.IDatabaseConnection;
import org.dbunit.database.rowcount.ClearRowCountCheckSystemProperties;
import org.dbunit.database.rowcount.UnexpectedRowCountException;
import org.dbunit.operation.DatabaseOperation;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.platform.engine.TestExecutionResult;
import org.junit.platform.testkit.engine.EngineTestKit;
import org.junit.platform.testkit.engine.Event;

/**
 * Real-database integration test proving the tester's own {@link IOperationListener} stays the
 * place to configure a connection for a {@link DbUnitExtension} test: it hears of the connection
 * the test run resolves, and a row count check that it enables in {@code connectionRetrieved()}
 * runs.
 */
@ClearRowCountCheckSystemProperties
class DbUnitExtensionTesterListenerIT
{
    private static final String EMPTY_TABLE = "EMPTY_TABLE";

    @Test
    void testBeforeTestExecution_listenerEnablesTheCheck_listenerHearsTheConnectionAndCheckRuns()
            throws Exception
    {
        final DatabaseEnvironment environment = DatabaseEnvironment.getInstance();
        try
        {
            final RecordingListener listener = new RecordingListener();
            final IDatabaseTester tester =
                    new DefaultDatabaseTester(environment.getConnection());
            tester.setOperationListener(listener);
            tester.setSetUpOperation(DatabaseOperation.NONE);
            tester.setTearDownOperation(DatabaseOperation.NONE);
            TesterListenerSample.tester = tester;

            final Event failedEvent = EngineTestKit.engine("junit-jupiter")
                    .selectors(selectClass(TesterListenerSample.class)).execute().testEvents()
                    .failed().stream().findFirst().orElseThrow(
                            () -> new AssertionError("Expected one failed test event."));

            final Throwable reported = failedEvent
                    .getRequiredPayload(TestExecutionResult.class).getThrowable()
                    .orElseThrow(() -> new AssertionError("Expected a reported throwable."));
            assertThat(reported)
                    .as("The row count check that the tester's listener enabled must run and"
                            + " find the leaked row.")
                    .isInstanceOf(UnexpectedRowCountException.class);
            assertThat(listener.getRetrievedCount())
                    .as("The tester's listener must hear of the connection the run resolved.")
                    .isPositive();
        } finally
        {
            deleteAllRowsQuietly(environment, EMPTY_TABLE);
            environment.closeConnection();
        }
    }

    private static void deleteAllRowsQuietly(final DatabaseEnvironment environment,
            final String tableName)
    {
        try (Statement statement =
                environment.getConnection().getConnection().createStatement())
        {
            statement.execute("DELETE FROM " + tableName);
        } catch (final Exception e)
        {
            // best-effort cleanup only; a failure here must not fail the test that already ran
        }
    }

    private static final class RecordingListener implements IOperationListener
    {
        private final AtomicInteger retrievedCount = new AtomicInteger();

        @Override
        public void connectionRetrieved(final IDatabaseConnection connection)
        {
            retrievedCount.incrementAndGet();
            connection.getConfig().setFeature(DatabaseConfig.FEATURE_ROW_COUNT_CHECK, true);
        }

        @Override
        public void operationSetUpFinished(final IDatabaseConnection connection)
        {
            // the environment owns the connection, so it is left open
        }

        @Override
        public void operationTearDownFinished(final IDatabaseConnection connection)
        {
            // the environment owns the connection, so it is left open
        }

        private int getRetrievedCount()
        {
            return retrievedCount.get();
        }
    }

    @ExtendWith(DbUnitExtension.class)
    static class TesterListenerSample
    {
        static IDatabaseTester tester;

        IDatabaseTester databaseTester = tester;

        @Test
        void leaveARowInAnUnlistedTable() throws Exception
        {
            try (Statement statement =
                    databaseTester.getConnection().getConnection().createStatement())
            {
                statement.execute(
                        "INSERT INTO " + EMPTY_TABLE + " (COLUMN0) VALUES ('leaked')");
            }
        }
    }
}
