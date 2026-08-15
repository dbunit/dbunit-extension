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
package org.dbunit.ext.postgresql;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import java.io.StringReader;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;

import org.dbunit.DatabaseEnvironment;
import org.dbunit.DatabaseProfile;
import org.dbunit.DatabaseUnitException;
import org.dbunit.DefaultDatabaseTester;
import org.dbunit.DefaultPrepAndExpectedTestCase;
import org.dbunit.IDatabaseTester;
import org.dbunit.database.DatabaseConfig;
import org.dbunit.database.DatabaseConnection;
import org.dbunit.database.IDatabaseConnection;
import org.dbunit.database.rowcount.ClearRowCountCheckSystemProperties;
import org.dbunit.database.rowcount.RowCountDifference;
import org.dbunit.database.rowcount.UnexpectedRowCountException;
import org.dbunit.dataset.IDataSet;
import org.dbunit.dataset.xml.FlatXmlDataSetBuilder;
import org.dbunit.operation.DatabaseOperation;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.xml.sax.InputSource;

/**
 * The row count check of {@link DefaultPrepAndExpectedTestCase} on a connection that names no
 * schema, whose current schema is not the schema of the test's tables, while PostgreSQL's
 * {@code search_path} reaches those tables by their unqualified names. The default
 * {@code search_path}, {@code "$user", public}, does this when a schema with the user's name
 * exists and the tables are in {@code public}; this test sets the {@code search_path} of a
 * connection of its own instead, so that no other test sees it.
 *
 * @author Jeff Jensen
 */
@ClearRowCountCheckSystemProperties
@EnabledIfSystemProperty(named = "dbunit.profile", matches = "postgresql")
class PostgresqlSearchPathRowCountCheckIT
{
    private static final String CURRENT_SCHEMA = "rcsp_current";
    private static final String TABLES_SCHEMA = "rcsp_tables";

    private Connection jdbcConnection;

    @BeforeEach
    void setUp() throws Exception
    {
        jdbcConnection = newJdbcConnection();
        try (Statement statement = jdbcConnection.createStatement())
        {
            dropSchemas(statement);
            statement.execute("CREATE SCHEMA " + TABLES_SCHEMA);
            statement.execute("CREATE TABLE " + TABLES_SCHEMA + ".rcsp_account (id INTEGER)");
            statement.execute("CREATE TABLE " + TABLES_SCHEMA + ".rcsp_audit (id INTEGER)");
            statement.execute("CREATE TABLE " + TABLES_SCHEMA + ".rcsp_ref_data (id INTEGER)");
            statement.execute("CREATE SCHEMA " + CURRENT_SCHEMA);
            statement.execute("CREATE TABLE " + CURRENT_SCHEMA + ".rcsp_history (id INTEGER)");
            statement.execute("CREATE TABLE " + CURRENT_SCHEMA + ".rcsp_orders (id INTEGER)");
            statement.execute("SET search_path TO " + CURRENT_SCHEMA + ", " + TABLES_SCHEMA);
        }
    }

    @AfterEach
    void tearDown() throws Exception
    {
        try (Connection cleanupConnection = newJdbcConnection();
                Statement statement = cleanupConnection.createStatement())
        {
            dropSchemas(statement);
        } finally
        {
            jdbcConnection.close();
        }
    }

    @Test
    void testPreTest_tablesInAnotherSchemaOfTheSearchPath_failsNamingThatSchema()
            throws Exception
    {
        final DefaultPrepAndExpectedTestCase testCase =
                checkedTestCase(new DatabaseConnection(jdbcConnection));
        testCase.setPrepDs(dataSet("<dataset><RCSP_ACCOUNT ID='1'/></dataset>"));

        final Throwable thrown = catchThrowable(() -> testCase.preTest());

        assertThat(thrown)
                .as("A prep table that the current schema lacks and another schema of the"
                        + " search_path holds must fail the test, naming that schema in the way"
                        + " out, though the dataset spells the table in upper case.")
                .isExactlyInstanceOf(DatabaseUnitException.class)
                .hasMessageContaining("RCSP_ACCOUNT, which schema " + TABLES_SCHEMA + " holds")
                .hasMessageContaining(
                        "new DatabaseConnection(connection, \"" + TABLES_SCHEMA + "\")");
    }

    @Test
    void testPostTest_connectionNamesTheSchemaOfTheTables_reportsARowLeftInAnUnlistedTable()
            throws Exception
    {
        final DefaultPrepAndExpectedTestCase testCase =
                checkedTestCase(new DatabaseConnection(jdbcConnection, TABLES_SCHEMA));
        testCase.setPrepDs(dataSet("<dataset><RCSP_ACCOUNT ID='1'/></dataset>"));
        testCase.preTest();
        execute("INSERT INTO rcsp_audit VALUES (7)");

        final Throwable thrown = catchThrowable(() -> testCase.postTest());

        assertThat(thrown)
                .as("With the schema that the failure names on the connection, the check counts"
                        + " that schema and reports a row left in a table no dataset names.")
                .isInstanceOf(UnexpectedRowCountException.class);
        assertThat(differenceFor((UnexpectedRowCountException) thrown, "rcsp_audit").getDelta())
                .as("The test left a row behind, so the delta must be 1.")
                .isEqualTo(1);
    }

    @Test
    void testPreTest_dataSetsAlsoNameATableOfTheCurrentSchema_failsAdvisingTheExclusion()
            throws Exception
    {
        final DefaultPrepAndExpectedTestCase testCase =
                checkedTestCase(new DatabaseConnection(jdbcConnection));
        testCase.setPrepDs(
                dataSet("<dataset><RCSP_ORDERS ID='1'/><RCSP_REF_DATA ID='1'/></dataset>"));

        final Throwable thrown = catchThrowable(() -> testCase.preTest());

        assertThat(thrown)
                .as("Datasets that span the current schema and another one must fail the test"
                        + " with the exclusion as the way out.")
                .isExactlyInstanceOf(DatabaseUnitException.class)
                .hasMessageContaining("RCSP_REF_DATA, which schema " + TABLES_SCHEMA + " holds")
                .hasMessageContaining("exclude the tables of the other schemas");
    }

    @Test
    void testPostTest_tablesOfTheOtherSchemaExcluded_reportsARowLeftInTheCurrentSchema()
            throws Exception
    {
        final IDatabaseConnection connection = new DatabaseConnection(jdbcConnection);
        connection.getConfig().setProperty(
                DatabaseConfig.PROPERTY_ROW_COUNT_CHECK_EXCLUDE_TABLES,
                new String[] {"rcsp_ref_data"});
        final DefaultPrepAndExpectedTestCase testCase = checkedTestCase(connection);
        testCase.setPrepDs(
                dataSet("<dataset><RCSP_ORDERS ID='1'/><RCSP_REF_DATA ID='1'/></dataset>"));
        testCase.preTest();
        execute("INSERT INTO rcsp_history VALUES (3)");

        final Throwable thrown = catchThrowable(() -> testCase.postTest());

        assertThat(thrown)
                .as("With the other schema's table excluded, the test runs, and the check"
                        + " counts the current schema and reports a row left there.")
                .isInstanceOf(UnexpectedRowCountException.class);
        assertThat(differenceFor((UnexpectedRowCountException) thrown, "rcsp_history").getDelta())
                .as("The test left a row behind, so the delta must be 1.")
                .isEqualTo(1);
    }

    private DefaultPrepAndExpectedTestCase checkedTestCase(final IDatabaseConnection connection)
    {
        final DatabaseConfig config = connection.getConfig();
        config.setProperty(DatabaseConfig.PROPERTY_DATATYPE_FACTORY,
                new PostgresqlDataTypeFactory());
        config.setFeature(DatabaseConfig.FEATURE_ROW_COUNT_CHECK, true);
        final IDatabaseTester tester = new DefaultDatabaseTester(connection);
        tester.setTearDownOperation(DatabaseOperation.DELETE_ALL);
        final DefaultPrepAndExpectedTestCase testCase = new DefaultPrepAndExpectedTestCase();
        testCase.setDatabaseTester(tester);
        return testCase;
    }

    private void execute(final String sql) throws Exception
    {
        try (Statement statement = jdbcConnection.createStatement())
        {
            statement.execute(sql);
        }
    }

    private static IDataSet dataSet(final String xml) throws Exception
    {
        return new FlatXmlDataSetBuilder().build(new InputSource(new StringReader(xml)));
    }

    private static RowCountDifference differenceFor(final UnexpectedRowCountException exception,
            final String tableName)
    {
        return exception.getDifferences().stream()
                .filter(difference -> difference.getTableName().equalsIgnoreCase(tableName))
                .findFirst().orElseThrow(() -> new AssertionError(
                        "No difference for " + tableName + " in " + exception.getDifferences()));
    }

    private static Connection newJdbcConnection() throws Exception
    {
        final DatabaseProfile profile = DatabaseEnvironment.getInstance().getProfile();
        Class.forName(profile.getDriverClass());
        return DriverManager.getConnection(profile.getConnectionUrl(), profile.getUser(),
                profile.getPassword());
    }

    private static void dropSchemas(final Statement statement) throws Exception
    {
        statement.execute("DROP SCHEMA IF EXISTS " + CURRENT_SCHEMA + " CASCADE");
        statement.execute("DROP SCHEMA IF EXISTS " + TABLES_SCHEMA + " CASCADE");
    }
}
