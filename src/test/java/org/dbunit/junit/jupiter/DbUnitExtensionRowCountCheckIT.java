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
 * Real-database integration test of the row count check around a {@link DbUnitExtension} test:
 * a leaked row in a table the test never lists, and the exclude list silencing a legitimate case
 * of that. The connection's {@link DatabaseConfig} enables the check.
 */
@ClearRowCountCheckSystemProperties
class DbUnitExtensionRowCountCheckIT
{
    private static final String EMPTY_TABLE = "EMPTY_TABLE";

    @Test
    void testAfterTestExecution_rowLeakedIntoUnlistedTable_failsNamingIt() throws Exception
    {
        final DatabaseEnvironment environment = DatabaseEnvironment.getInstance();
        try
        {
            final IDatabaseConnection connection = environment.getConnection();
            connection.getConfig().setFeature(DatabaseConfig.FEATURE_ROW_COUNT_CHECK, true);
            LeakedRowSample.tester = newTester(connection);

            final Event failedEvent = EngineTestKit.engine("junit-jupiter")
                    .selectors(selectClass(LeakedRowSample.class)).execute().testEvents()
                    .failed().stream().findFirst().orElseThrow(
                            () -> new AssertionError("Expected one failed test event."));

            final Throwable reported = failedEvent
                    .getRequiredPayload(TestExecutionResult.class).getThrowable()
                    .orElseThrow(() -> new AssertionError("Expected a reported throwable."));
            assertThat(reported)
                    .as("A row left behind in a table absent from teardown must fail the"
                            + " test with UnexpectedRowCountException.")
                    .isInstanceOf(UnexpectedRowCountException.class);
            assertThat(((UnexpectedRowCountException) reported).getDifferences())
                    .as("The failure must name the table the row leaked into; table name"
                            + " casing is database-dependent (PostgreSQL folds it to"
                            + " lowercase), so match case-insensitively.")
                    .anyMatch(difference -> difference.getTableName()
                            .equalsIgnoreCase(EMPTY_TABLE));
        } finally
        {
            environment.getConnection().getConfig()
                    .setFeature(DatabaseConfig.FEATURE_ROW_COUNT_CHECK, false);
            deleteAllRowsQuietly(environment, EMPTY_TABLE);
            environment.closeConnection();
        }
    }

    @Test
    void testAfterTestExecution_excludedTableLeaksRows_passes() throws Exception
    {
        final DatabaseEnvironment environment = DatabaseEnvironment.getInstance();
        try
        {
            final IDatabaseConnection connection = environment.getConnection();
            final DatabaseConfig config = connection.getConfig();
            config.setFeature(DatabaseConfig.FEATURE_ROW_COUNT_CHECK, true);
            config.setProperty(DatabaseConfig.PROPERTY_ROW_COUNT_CHECK_EXCLUDE_TABLES,
                    new String[] {EMPTY_TABLE});
            ExcludedTableSample.tester = newTester(connection);

            EngineTestKit.engine("junit-jupiter")
                    .selectors(selectClass(ExcludedTableSample.class)).execute().testEvents()
                    .assertStatistics(stats -> stats.started(1).succeeded(1));
        } finally
        {
            final IDatabaseConnection connection = environment.getConnection();
            connection.getConfig().setFeature(DatabaseConfig.FEATURE_ROW_COUNT_CHECK, false);
            connection.getConfig().setProperty(
                    DatabaseConfig.PROPERTY_ROW_COUNT_CHECK_EXCLUDE_TABLES, new String[0]);
            deleteAllRowsQuietly(environment, EMPTY_TABLE);
            environment.closeConnection();
        }
    }

    private static IDatabaseTester newTester(final IDatabaseConnection connection)
    {
        final IDatabaseTester tester = new DefaultDatabaseTester(connection);
        tester.setOperationListener(IOperationListener.NO_OP_OPERATION_LISTENER);
        tester.setSetUpOperation(DatabaseOperation.NONE);
        tester.setTearDownOperation(DatabaseOperation.NONE);
        return tester;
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

    private static void insertLeakedRow(final IDatabaseTester tester) throws Exception
    {
        try (Statement statement = tester.getConnection().getConnection().createStatement())
        {
            statement.execute("INSERT INTO " + EMPTY_TABLE + " (COLUMN0) VALUES ('leaked')");
        }
    }

    @ExtendWith(DbUnitExtension.class)
    static class LeakedRowSample
    {
        static IDatabaseTester tester;

        IDatabaseTester databaseTester = tester;

        @Test
        void testInsertRow_intoUnlistedTable_leavesRowForRowCountCheckToDetect()
                throws Exception
        {
            insertLeakedRow(databaseTester);
        }
    }

    @ExtendWith(DbUnitExtension.class)
    static class ExcludedTableSample
    {
        static IDatabaseTester tester;

        IDatabaseTester databaseTester = tester;

        @Test
        void testInsertRow_intoExcludedTable_rowCountCheckIgnoresIt() throws Exception
        {
            insertLeakedRow(databaseTester);
        }
    }
}
