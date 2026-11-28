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

import java.sql.ResultSet;
import java.sql.Statement;

import org.dbunit.DatabaseEnvironment;
import org.dbunit.DatabaseProfile;
import org.dbunit.DefaultOperationListener;
import org.dbunit.IDatabaseTester;
import org.dbunit.JdbcDatabaseTester;
import org.dbunit.database.DatabaseConfig;
import org.dbunit.database.IDatabaseConnection;
import org.dbunit.database.rowcount.ClearRowCountCheckSystemProperties;
import org.dbunit.database.rowcount.UnexpectedRowCountException;
import org.dbunit.dataset.DefaultDataSet;
import org.dbunit.dataset.xml.FlatXmlDataSetBuilder;
import org.dbunit.operation.DatabaseOperation;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.platform.engine.TestExecutionResult;
import org.junit.platform.testkit.engine.EngineTestKit;
import org.junit.platform.testkit.engine.Event;

/**
 * Real-database integration test of the row count check around a {@link DbUnitExtension} test,
 * driven through a genuine {@link JdbcDatabaseTester} - a fresh physical connection per
 * {@code getConnection()} call, its own {@code DefaultOperationListener}, no
 * {@code CachingConnectionProvider} and no fixed connection. The other row count check ITs use a
 * {@code DefaultDatabaseTester} built from one connection with a no-op listener, so the
 * baseline and verification connections are never exercised against a real fresh-connection
 * tester end to end.
 */
@ClearRowCountCheckSystemProperties
class DbUnitExtensionRealTesterRowCountCheckIT
{
    private static final String TEST_TABLE = "TEST_TABLE";
    private static final String EMPTY_TABLE = "EMPTY_TABLE";

    @Test
    void testAfterTestExecution_testerSeedsAndTearsDownWithTheCheckOn_passesAndLeavesTheTableEmpty()
            throws Exception
    {
        final DatabaseEnvironment environment = DatabaseEnvironment.getInstance();
        try
        {
            environment.deleteAllRows(TEST_TABLE);
            final IDatabaseTester tester = newCheckEnabledJdbcDatabaseTester(environment);
            tester.setDataSet(new FlatXmlDataSetBuilder().build(
                    DbUnitExtensionRealTesterRowCountCheckIT.class
                            .getResource("it-prep.xml")));
            tester.setSetUpOperation(DatabaseOperation.CLEAN_INSERT);
            tester.setTearDownOperation(DatabaseOperation.DELETE_ALL);
            SeedingSample.tester = tester;

            EngineTestKit.engine("junit-jupiter").selectors(selectClass(SeedingSample.class))
                    .execute().testEvents()
                    .assertStatistics(stats -> stats.started(1).succeeded(1));

            assertThat(rowCount(environment.getConnection(), TEST_TABLE))
                    .as("The teardown commits, so a separate connection sees TEST_TABLE empty.")
                    .isZero();
        } finally
        {
            deleteAllRowsQuietly(environment, TEST_TABLE);
            environment.closeConnection();
        }
    }

    @Test
    void testAfterTestExecution_rowLeakedThroughARealTester_failsProvingTheCheckActuallyRan()
            throws Exception
    {
        final DatabaseEnvironment environment = DatabaseEnvironment.getInstance();
        try
        {
            final IDatabaseTester tester = newCheckEnabledJdbcDatabaseTester(environment);
            // a setup operation that is not NONE retrieves the connection the listener enables
            // the check on, which a tester that opens a new connection on every call has no
            // other way to tell the run about
            tester.setDataSet(new DefaultDataSet());
            tester.setSetUpOperation(DatabaseOperation.CLEAN_INSERT);
            tester.setTearDownOperation(DatabaseOperation.NONE);
            LeakThroughRealTesterSample.tester = tester;

            final Event failed = EngineTestKit.engine("junit-jupiter")
                    .selectors(selectClass(LeakThroughRealTesterSample.class)).execute()
                    .testEvents().failed().stream().findFirst().orElseThrow(
                            () -> new AssertionError("Expected one failed test event."));

            final Throwable reported = failed.getRequiredPayload(TestExecutionResult.class)
                    .getThrowable().orElseThrow(
                            () -> new AssertionError("Expected a reported throwable."));
            assertThat(reported)
                    .as("A row left in an unlisted table must fail with"
                            + " UnexpectedRowCountException even when the tester is a real"
                            + " fresh-connection JdbcDatabaseTester - proving the check is"
                            + " genuinely running, not silently no-op because a fresh"
                            + " connection defeated the baseline.")
                    .isInstanceOf(UnexpectedRowCountException.class);
        } finally
        {
            deleteAllRowsQuietly(environment, EMPTY_TABLE);
            environment.closeConnection();
        }
    }

    private static IDatabaseTester newCheckEnabledJdbcDatabaseTester(
            final DatabaseEnvironment environment) throws Exception
    {
        final DatabaseProfile profile = environment.getProfile();
        final IDatabaseTester tester = new JdbcDatabaseTester(profile.getDriverClass(),
                profile.getConnectionUrl(), profile.getUser(), profile.getPassword(),
                profile.getSchema());
        tester.setOperationListener(new CheckEnablingListener());
        return tester;
    }

    private static int rowCount(final IDatabaseConnection connection, final String tableName)
            throws Exception
    {
        try (Statement statement = connection.getConnection().createStatement();
                ResultSet resultSet =
                        statement.executeQuery("SELECT COUNT(*) FROM " + tableName))
        {
            resultSet.next();
            return resultSet.getInt(1);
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

    /** Turns the row count check on, and otherwise acts as the default listener does. */
    private static final class CheckEnablingListener extends DefaultOperationListener
    {
        @Override
        public void connectionRetrieved(final IDatabaseConnection connection)
        {
            connection.getConfig().setFeature(DatabaseConfig.FEATURE_ROW_COUNT_CHECK, true);
        }
    }

    @ExtendWith(DbUnitExtension.class)
    static class SeedingSample
    {
        static IDatabaseTester tester;

        IDatabaseTester databaseTester = tester;

        @Test
        void mutateTheSeededRow() throws Exception
        {
            try (Statement statement =
                    databaseTester.getConnection().getConnection().createStatement())
            {
                statement.execute("UPDATE " + TEST_TABLE
                        + " SET COLUMN1 = 'after' WHERE COLUMN0 = 'row0'");
            }
        }
    }

    @ExtendWith(DbUnitExtension.class)
    static class LeakThroughRealTesterSample
    {
        static IDatabaseTester tester;

        IDatabaseTester databaseTester = tester;

        @Test
        void leaveARowInAnUnlistedTable() throws Exception
        {
            try (Statement statement =
                    databaseTester.getConnection().getConnection().createStatement())
            {
                statement.execute("INSERT INTO " + EMPTY_TABLE + " (COLUMN0) VALUES ('leaked')");
            }
        }
    }
}
