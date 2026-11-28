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

import org.dbunit.DataSourceDatabaseTester;
import org.dbunit.DatabaseEnvironment;
import org.dbunit.DefaultOperationListener;
import org.dbunit.IDatabaseTester;
import org.dbunit.database.DatabaseConfig;
import org.dbunit.database.IDatabaseConnection;
import org.dbunit.database.rowcount.ClearRowCountCheckSystemProperties;
import org.dbunit.dataset.xml.FlatXmlDataSetBuilder;
import org.dbunit.operation.DatabaseOperation;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.platform.testkit.engine.EngineTestKit;

/**
 * Real-database integration test that a {@link DbUnitExtension} test leaves the connection
 * ledger balanced: no connection the run opened is left unclosed, with the row count check off
 * and on. Runs each shape through a {@link DataSourceDatabaseTester} over a
 * {@link CountingDataSource}, which hands out real connections and tracks open/close and peak
 * concurrency.
 */
@ClearRowCountCheckSystemProperties
class DbUnitExtensionConnectionBalanceIT
{
    private static final String TEST_TABLE = "TEST_TABLE";

    @Test
    void testAfterTestExecution_rowCountCheckOff_leaksNoConnection() throws Exception
    {
        runBalanced(false);
    }

    @Test
    void testAfterTestExecution_rowCountCheckOn_leaksNoConnection() throws Exception
    {
        runBalanced(true);
    }

    private void runBalanced(final boolean rowCountCheckOn) throws Exception
    {
        final DatabaseEnvironment environment = DatabaseEnvironment.getInstance();
        final CountingDataSource dataSource = new CountingDataSource(environment.getProfile());
        deleteAllRowsQuietly(environment);
        try
        {
            final IDatabaseTester tester = new DataSourceDatabaseTester(dataSource,
                    environment.getProfile().getSchema());
            tester.setOperationListener(new ConfiguringListener(rowCountCheckOn));
            tester.setDataSet(new FlatXmlDataSetBuilder().build(
                    DbUnitExtensionConnectionBalanceIT.class
                            .getResource("it-prep.xml")));
            tester.setSetUpOperation(DatabaseOperation.CLEAN_INSERT);
            tester.setTearDownOperation(DatabaseOperation.DELETE_ALL);
            BalanceSample.tester = tester;

            EngineTestKit.engine("junit-jupiter").selectors(selectClass(BalanceSample.class))
                    .execute().testEvents()
                    .assertStatistics(stats -> stats.started(1).succeeded(1));

            assertThat(dataSource.opened())
                    .as("The run must have opened a connection, or this test proves nothing.")
                    .isPositive();
            assertThat(dataSource.leaked())
                    .as("The test must close every connection it opened.")
                    .isZero();
        } finally
        {
            deleteAllRowsQuietly(environment);
            environment.closeConnection();
        }
    }

    private static void deleteAllRowsQuietly(final DatabaseEnvironment environment)
    {
        try (Statement statement =
                environment.getConnection().getConnection().createStatement())
        {
            statement.execute("DELETE FROM " + TEST_TABLE);
        } catch (final Exception e)
        {
            // best-effort cleanup only; a failure here must not fail the test that already ran
        }
    }

    /** Sets the row count check, and otherwise acts as the default listener does. */
    private static final class ConfiguringListener extends DefaultOperationListener
    {
        private final boolean rowCountCheckOn;

        private ConfiguringListener(final boolean rowCountCheckOn)
        {
            this.rowCountCheckOn = rowCountCheckOn;
        }

        @Override
        public void connectionRetrieved(final IDatabaseConnection connection)
        {
            connection.getConfig().setFeature(DatabaseConfig.FEATURE_ROW_COUNT_CHECK,
                    rowCountCheckOn);
        }
    }

    @ExtendWith(DbUnitExtension.class)
    static class BalanceSample
    {
        static IDatabaseTester tester;

        IDatabaseTester databaseTester = tester;

        @Test
        void doNothing()
        {
        }
    }
}
