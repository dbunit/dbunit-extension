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
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.catchThrowable;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import org.dbunit.database.DatabaseConfig;
import org.dbunit.database.DatabaseConnection;
import org.dbunit.database.IDatabaseConnection;
import org.dbunit.database.rowcount.ClearRowCountCheckSystemProperties;
import org.dbunit.database.rowcount.RowCountCheckConfiguration;
import org.dbunit.database.rowcount.UnexpectedRowCountException;
import org.dbunit.dataset.datatype.IDataTypeFactory;
import org.dbunit.ext.hsqldb.HsqldbDataTypeFactory;
import org.dbunit.operation.DatabaseOperation;
import org.dbunit.util.fileloader.FlatXmlDataFileLoader;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Integration test of {@link MultiDataSourcePrepAndExpectedTestCase} with two data sources,
 * {@code orders} and {@code audit}, over one in-memory HSQLDB database, so the row count check of
 * each counts the tables of both. Each data source's test case is a
 * {@link DefaultPrepAndExpectedTestCase} that overrides
 * {@link DefaultPrepAndExpectedTestCase#setUpDatabaseConfig(DatabaseConfig)}, the way the
 * Data Sources That Share Tables section of the site page sets each data source's row count
 * settings.
 *
 * @since 3.6.0
 */
@ClearRowCountCheckSystemProperties
class MultiDataSourcePrepAndExpectedTestCaseSharedTablesIT
{
    private static final String ORDERS = "orders";

    private static final String AUDIT = "audit";

    private static final String ORDERS_PREP = "/xml/multiDataSourceSharedOrdersPrep.xml";

    private static final String ORDERS_EXPECTED = "/xml/multiDataSourceSharedOrdersExpected.xml";

    private static final String AUDIT_PREP_AND_EXPECTED = "/xml/multiDataSourceSharedAudit.xml";

    private static final AtomicInteger RUN_COUNTER = new AtomicInteger();

    private Connection stepsJdbcConnection;

    private Connection ordersJdbcConnection;

    private Connection auditJdbcConnection;

    private IDatabaseConnection ordersConnection;

    private IDatabaseConnection auditConnection;

    @BeforeEach
    void setUp() throws Exception
    {
        final String dbName = "mem:multiDsShared" + RUN_COUNTER.incrementAndGet();
        stepsJdbcConnection = HypersonicEnvironment.createJdbcConnection(dbName);
        try (Statement statement = stepsJdbcConnection.createStatement())
        {
            statement.execute("CREATE TABLE ORDERS (ID INTEGER PRIMARY KEY)");
            statement.execute("CREATE TABLE AUDIT_LOG (ID INTEGER PRIMARY KEY)");
        }
        ordersJdbcConnection = HypersonicEnvironment.createJdbcConnection(dbName);
        auditJdbcConnection = HypersonicEnvironment.createJdbcConnection(dbName);
        ordersConnection = new DatabaseConnection(ordersJdbcConnection);
        auditConnection = new DatabaseConnection(auditJdbcConnection);
    }

    @AfterEach
    void tearDown()
    {
        closeQuietly(stepsJdbcConnection);
        closeQuietly(ordersJdbcConnection);
        closeQuietly(auditJdbcConnection);
    }

    @Test
    void testRunTest_bothDataSourcesCheckRowCounts_failsTheLaterDeclaredOnesCheckOnOrders()
    {
        final MultiDataSourcePrepAndExpectedTestCase testCase =
                testCase(this::checkRowCounts, this::checkRowCounts);

        final Throwable thrown = catchThrowable(() -> testCase.runTest(data(), this::addOrder));

        assertThat(thrown)
                .as("The audit check counts the order that the steps added before the orders"
                        + " teardown removes it, so the run fails for a correct test.")
                .isInstanceOf(MultiDataSourceAssertionError.class)
                .hasMessageContaining(AUDIT).hasMessageNotContaining(ORDERS + " (");
        assertThat(thrown.getCause())
                .as("The audit failure is a row count difference of the ORDERS table.")
                .isInstanceOf(UnexpectedRowCountException.class).hasMessageContaining("ORDERS");
    }

    @Test
    void testRunTest_laterDataSourceTurnsTheCheckOffInItsOverride_doesNotThrow()
    {
        final MultiDataSourcePrepAndExpectedTestCase testCase =
                testCase(this::checkRowCounts, this::skipRowCounts);

        assertThatCode(() -> testCase.runTest(data(), this::addOrder))
                .as("With the audit check off, the orders check, which runs after every"
                        + " teardown, is the only one, and it passes.")
                .doesNotThrowAnyException();
    }

    @Test
    void testRunTest_laterDataSourceTurnsTheCheckOffAndTheSystemPropertyTurnsItOn_throws()
    {
        System.setProperty(RowCountCheckConfiguration.DBUNIT_ROW_COUNT_CHECK, "true");
        final MultiDataSourcePrepAndExpectedTestCase testCase =
                testCase(this::checkRowCounts, this::skipRowCounts);

        final Throwable thrown = catchThrowable(() -> testCase.runTest(data(), this::addOrder));

        assertThat(thrown)
                .as("The system property wins over the feature an override sets, so the audit"
                        + " check runs again and fails.")
                .isInstanceOf(MultiDataSourceAssertionError.class)
                .hasMessageContaining(AUDIT);
    }

    @Test
    void testRunTest_eachDataSourceExcludesTheOthersTableAndTheSystemPropertyIsOn_doesNotThrow()
    {
        System.setProperty(RowCountCheckConfiguration.DBUNIT_ROW_COUNT_CHECK, "true");
        final MultiDataSourcePrepAndExpectedTestCase testCase =
                testCase(config -> checkRowCountsExcluding(config, "AUDIT_LOG"),
                        config -> checkRowCountsExcluding(config, "ORDERS"));

        assertThatCode(() -> testCase.runTest(data(), this::addOrder))
                .as("Each check counts only the table of its own data source, so the order"
                        + " the steps added is counted once, by the orders check.")
                .doesNotThrowAnyException();
    }

    @Test
    void testRunTest_eachDataSourceSetsItsOwnDataTypeFactory_eachConnectionKeepsItsOwn()
            throws Exception
    {
        final IDataTypeFactory ordersFactory = new HsqldbDataTypeFactory();
        final IDataTypeFactory auditFactory = new HsqldbDataTypeFactory();
        final MultiDataSourcePrepAndExpectedTestCase testCase = testCase(
                config -> config.setProperty(DatabaseConfig.PROPERTY_DATATYPE_FACTORY,
                        ordersFactory),
                config -> config.setProperty(DatabaseConfig.PROPERTY_DATATYPE_FACTORY,
                        auditFactory));

        testCase.runTest(data(), this::addOrder);

        assertThat(ordersConnection.getConfig()
                .getProperty(DatabaseConfig.PROPERTY_DATATYPE_FACTORY))
                .as("The orders override sets the factory of the orders connection.")
                .isSameAs(ordersFactory);
        assertThat(auditConnection.getConfig()
                .getProperty(DatabaseConfig.PROPERTY_DATATYPE_FACTORY))
                .as("The audit override sets the factory of the audit connection, not the one"
                        + " of the orders connection.")
                .isSameAs(auditFactory);
    }

    private MultiDataSourcePrepAndExpectedTestCase testCase(
            final Consumer<DatabaseConfig> ordersConfig, final Consumer<DatabaseConfig> auditConfig)
    {
        return MultiDataSourcePrepAndExpectedTestCase.builder()
                .add(ORDERS, testCaseFor(ordersConnection, ordersConfig))
                .add(AUDIT, testCaseFor(auditConnection, auditConfig)).build();
    }

    private static PrepAndExpectedTestCase testCaseFor(final IDatabaseConnection connection,
            final Consumer<DatabaseConfig> configure)
    {
        final IDatabaseTester tester = new DefaultDatabaseTester(connection);
        tester.setTearDownOperation(DatabaseOperation.DELETE_ALL);
        return new DefaultPrepAndExpectedTestCase(new FlatXmlDataFileLoader(), tester)
        {
            @Override
            protected void setUpDatabaseConfig(final DatabaseConfig config)
            {
                super.setUpDatabaseConfig(config);
                configure.accept(config);
            }
        };
    }

    private void checkRowCounts(final DatabaseConfig config)
    {
        config.setProperty(DatabaseConfig.FEATURE_ROW_COUNT_CHECK, true);
    }

    private void skipRowCounts(final DatabaseConfig config)
    {
        config.setProperty(DatabaseConfig.FEATURE_ROW_COUNT_CHECK, false);
    }

    private void checkRowCountsExcluding(final DatabaseConfig config, final String table)
    {
        checkRowCounts(config);
        config.setProperty(DatabaseConfig.PROPERTY_ROW_COUNT_CHECK_EXCLUDE_TABLES,
                new String[] {table});
    }

    private static Map<String, PrepAndExpectedTestData> data()
    {
        final Map<String, PrepAndExpectedTestData> data = new LinkedHashMap<>();
        data.put(ORDERS, new PrepAndExpectedTestData(
                new VerifyTableDefinition[] {new VerifyTableDefinition("ORDERS", new String[0])},
                new String[] {ORDERS_PREP}, new String[] {ORDERS_EXPECTED}));
        data.put(AUDIT, new PrepAndExpectedTestData(
                new VerifyTableDefinition[] {
                        new VerifyTableDefinition("AUDIT_LOG", new String[0])},
                new String[] {AUDIT_PREP_AND_EXPECTED}, new String[] {AUDIT_PREP_AND_EXPECTED}));
        return data;
    }

    /**
     * Stands in for the application: adds an order through a connection of its own.
     */
    private Object addOrder() throws SQLException
    {
        try (Statement statement = stepsJdbcConnection.createStatement())
        {
            statement.execute("INSERT INTO ORDERS VALUES (2)");
        }
        return null;
    }

    private static void closeQuietly(final Connection connection)
    {
        try
        {
            connection.close();
        } catch (final SQLException ignored)
        {
            // the test's outcome is already decided
        }
    }
}
