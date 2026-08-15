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
package org.dbunit.database.rowcount;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import org.dbunit.DatabaseUnitException;
import org.dbunit.database.DatabaseConfig;
import org.dbunit.database.DatabaseConnection;
import org.dbunit.database.DefaultMetadataHandler;
import org.dbunit.database.IDatabaseConnection;
import org.dbunit.database.InMemoryDatabaseConnection;
import org.dbunit.dataset.DefaultDataSet;
import org.dbunit.dataset.DefaultTable;
import org.dbunit.dataset.IDataSet;
import org.dbunit.dataset.ITable;
import org.junit.jupiter.api.Test;

@ClearRowCountCheckSystemProperties
class RowCountCheckTest
{
    private static final String EXCLUDE_SUCH_A_TABLE = "Exclude such a table from the check: add"
            + " it to DatabaseConfig.PROPERTY_ROW_COUNT_CHECK_EXCLUDE_TABLES or the"
            + " dbunit.rowCountCheckExcludeTables system property.";

    private static final String COUNT_ADVICE = "Without the escapePattern property, the check"
            + " counts each table by its unquoted name, so it cannot count a table whose stored"
            + " name needs quotes, such as Flyway's flyway_schema_history, which H2 stores in"
            + " lowercase. " + EXCLUDE_SUCH_A_TABLE + " Or set the escapePattern property, which"
            + " quotes every table and column name that dbUnit writes into SQL; every dataset must"
            + " then name its tables exactly as the database stores them. See"
            + " https://dbunit.github.io/dbunit-extension/components/rowcountcheck.html"
            + "#which-tables";

    @Test
    void testCapture_disabled_returnsNullAndDoesNotQueryTheConnection() throws Exception
    {
        final RowCountCheck check = new RowCountCheck(
                new RowCountCheckConfiguration(new DatabaseConfig()));
        final IDatabaseConnection connection = mock(IDatabaseConnection.class);

        final RowCountSnapshot result = check.capture(connection);

        assertThat(result).as("A disabled check must not capture a baseline.").isNull();
        verifyNoInteractions(connection);
    }

    @Test
    void testVerify_disabled_doesNotQueryTheConnection() throws Exception
    {
        final RowCountCheck check = new RowCountCheck(
                new RowCountCheckConfiguration(new DatabaseConfig()));
        final IDatabaseConnection connection = mock(IDatabaseConnection.class);
        final RowCountSnapshot baseline = new RowCountSnapshot(mapOf("ACCOUNT", 5));

        assertThatCode(() -> check.verify(baseline, connection))
                .as("A disabled check must not verify, even with a real baseline.")
                .doesNotThrowAnyException();
        verifyNoInteractions(connection);
    }

    @Test
    void testVerify_nullBaseline_doesNotThrow() throws Exception
    {
        final RowCountCheck check =
                new RowCountCheck(new RowCountCheckConfiguration(enabledDatabaseConfig()));
        final IDatabaseConnection connection = mock(IDatabaseConnection.class);

        assertThatCode(() -> check.verify(null, connection))
                .as("A null baseline means no baseline was captured; the check must skip"
                        + " silently rather than fail.")
                .doesNotThrowAnyException();
        verifyNoInteractions(connection);
    }

    @Test
    void testVerify_countsUnchanged_doesNotThrow() throws Exception
    {
        final RowCounter rowCounter = mock(RowCounter.class);
        final RowCountCheck check = new RowCountCheck(
                new RowCountCheckConfiguration(enabledDatabaseConfig(rowCounter)));
        final IDatabaseConnection connection = connectionWithTables("ACCOUNT", "ACCOUNT_AUDIT");
        when(rowCounter.countRows(any(), any()))
                .thenReturn(mapOf("ACCOUNT", 5, "ACCOUNT_AUDIT", 0));
        final RowCountSnapshot baseline = new RowCountSnapshot(mapOf("ACCOUNT", 5, "ACCOUNT_AUDIT", 0));

        assertThatCode(() -> check.verify(baseline, connection))
                .as("Matching current counts must not be reported as a failure.")
                .doesNotThrowAnyException();
    }

    @Test
    void testCapture_counterThrowsSQLException_namesTheWaysOutAndKeepsTheCause() throws Exception
    {
        final RowCounter rowCounter = mock(RowCounter.class);
        final SQLException driverFailure = new SQLException("Table not found", "42S02", 42103);
        when(rowCounter.countRows(any(), any())).thenThrow(driverFailure);
        final RowCountCheck check = new RowCountCheck(
                new RowCountCheckConfiguration(enabledDatabaseConfig(rowCounter)));
        final IDatabaseConnection connection = connectionWithTables("ACCOUNT");

        assertThatThrownBy(() -> check.capture(connection))
                .as("A table that cannot be counted must name the exclusion and escapePattern,"
                        + " and keep the driver's error as the cause.")
                .isInstanceOf(SQLException.class)
                .hasMessageContaining(EXCLUDE_SUCH_A_TABLE)
                .hasMessageContaining("escapePattern")
                .hasCause(driverFailure)
                .satisfies(e -> {
                    final SQLException thrown = (SQLException) e;
                    assertThat(thrown.getSQLState())
                            .as("The SQL state of the cause is kept.").isEqualTo("42S02");
                    assertThat(thrown.getErrorCode())
                            .as("The error code of the cause is kept.").isEqualTo(42103);
                });
    }

    @Test
    void testCapture_counterFailureNamesTheTable_messageStatesTheTableName() throws Exception
    {
        final RowCounter rowCounter = mock(RowCounter.class);
        final SQLException counterFailure = new SQLException(
                "Could not count the rows of table ACCOUNT_AUDIT.", "42S02", 42103);
        when(rowCounter.countRows(any(), any())).thenThrow(counterFailure);
        final RowCountCheck check = new RowCountCheck(
                new RowCountCheckConfiguration(enabledDatabaseConfig(rowCounter)));
        final IDatabaseConnection connection = connectionWithTables("ACCOUNT", "ACCOUNT_AUDIT");

        assertThatThrownBy(() -> check.capture(connection))
                .as("The failure the user sees must state the table the counter named, once"
                        + " and without a doubled period, and say what could not be counted only"
                        + " once.")
                .isInstanceOf(SQLException.class)
                .hasMessageStartingWith("Row count check error. Could not count the rows of"
                        + " table ACCOUNT_AUDIT. Without the escapePattern property")
                .hasMessageContaining(EXCLUDE_SUCH_A_TABLE);
    }

    @Test
    void testVerify_counterFailureNamesTheTable_messageStatesTheTableName() throws Exception
    {
        final RowCounter rowCounter = mock(RowCounter.class);
        final SQLException counterFailure = new SQLException(
                "Could not count the rows of table ACCOUNT_AUDIT");
        when(rowCounter.countRows(any(), any())).thenThrow(counterFailure);
        final RowCountCheck check = new RowCountCheck(
                new RowCountCheckConfiguration(enabledDatabaseConfig(rowCounter)));
        final IDatabaseConnection connection = connectionWithTables("ACCOUNT", "ACCOUNT_AUDIT");
        final RowCountSnapshot baseline = new RowCountSnapshot(mapOf("ACCOUNT", 5));

        assertThatThrownBy(() -> check.verify(baseline, connection))
                .as("The verification counts the same way, so it states the same table.")
                .isInstanceOf(SQLException.class)
                .hasMessageContaining("Could not count the rows of table ACCOUNT_AUDIT."
                        + " Without the escapePattern property");
    }

    @Test
    void testCapture_defaultCounterFailsOnATable_messageStatesTheTableNameAndTheDatabasesReason()
            throws Exception
    {
        final IDatabaseConnection connection = connectionWithTables("ACCOUNT", "ACCOUNT_AUDIT");
        when(connection.getRowCount("ACCOUNT")).thenReturn(5);
        when(connection.getRowCount("ACCOUNT_AUDIT")).thenThrow(
                new SQLException("ORA-00942: table or view does not exist", "42000", 942));
        final RowCountCheck check =
                new RowCountCheck(new RowCountCheckConfiguration(enabledDatabaseConfig()));

        assertThatThrownBy(() -> check.capture(connection))
                .as("The failure the user sees must state the table, as the database's message"
                        + " may not, and the database's reason.")
                .isInstanceOf(SQLException.class)
                .hasMessage("Row count check error. Could not count the rows of table"
                        + " ACCOUNT_AUDIT: ORA-00942: table or view does not exist. " + COUNT_ADVICE);
    }

    @Test
    void testCapture_counterFailureHasNoMessage_messageStillNamesTheWaysOut() throws Exception
    {
        final RowCounter rowCounter = mock(RowCounter.class);
        when(rowCounter.countRows(any(), any())).thenThrow(new SQLException());
        final RowCountCheck check = new RowCountCheck(
                new RowCountCheckConfiguration(enabledDatabaseConfig(rowCounter)));
        final IDatabaseConnection connection = connectionWithTables("ACCOUNT");

        assertThatThrownBy(() -> check.capture(connection))
                .as("A counter failure without a message must not put null in the message.")
                .isInstanceOf(SQLException.class)
                .hasMessage("Row count check error. Could not count the rows of a table; the row"
                        + " counter gave no reason. " + COUNT_ADVICE);
    }

    @Test
    void testVerify_counterThrowsSQLException_namesTheWaysOutAndKeepsTheCause() throws Exception
    {
        final RowCounter rowCounter = mock(RowCounter.class);
        final SQLException driverFailure = new SQLException("Table not found", "42S02", 42103);
        when(rowCounter.countRows(any(), any())).thenThrow(driverFailure);
        final RowCountCheck check = new RowCountCheck(
                new RowCountCheckConfiguration(enabledDatabaseConfig(rowCounter)));
        final IDatabaseConnection connection = connectionWithTables("ACCOUNT");
        final RowCountSnapshot baseline = new RowCountSnapshot(mapOf("ACCOUNT", 5));

        assertThatThrownBy(() -> check.verify(baseline, connection))
                .as("The verification counts the same way, so it names the same ways out.")
                .isInstanceOf(SQLException.class)
                .hasMessageContaining(EXCLUDE_SUCH_A_TABLE)
                .hasMessageContaining("escapePattern")
                .hasCause(driverFailure);
    }

    @Test
    void testVerify_countsChanged_throwsUnexpectedRowCountExceptionNamingEveryTable()
            throws Exception
    {
        final RowCounter rowCounter = mock(RowCounter.class);
        final RowCountCheck check = new RowCountCheck(
                new RowCountCheckConfiguration(enabledDatabaseConfig(rowCounter)));
        final IDatabaseConnection connection =
                connectionWithTables("ACCOUNT_AUDIT", "COUNTRY_CODE");
        when(rowCounter.countRows(any(), any()))
                .thenReturn(mapOf("ACCOUNT_AUDIT", 3, "COUNTRY_CODE", 0));
        final RowCountSnapshot baseline =
                new RowCountSnapshot(mapOf("ACCOUNT_AUDIT", 0, "COUNTRY_CODE", 12));

        assertThatThrownBy(() -> check.verify(baseline, connection))
                .as("Every table whose count changed must be named in the failure, regardless"
                        + " of which direction it changed.")
                .isInstanceOf(UnexpectedRowCountException.class)
                .hasMessageContaining("ACCOUNT_AUDIT").hasMessageContaining("COUNTRY_CODE");
    }

    @Test
    void testCaptureThenVerify_tableDroppedBeforeVerify_reportsItWithZeroCurrentCount()
            throws Exception
    {
        final RowCounter rowCounter = mock(RowCounter.class);
        final RowCountCheck check = new RowCountCheck(
                new RowCountCheckConfiguration(enabledDatabaseConfig(rowCounter)));
        final IDatabaseConnection connection =
                connectionWithSequentialTables(new String[] {"ACCOUNT", "COUNTRY_CODE"},
                        new String[] {"ACCOUNT"});
        when(rowCounter.countRows(any(), any()))
                .thenReturn(mapOf("ACCOUNT", 5, "COUNTRY_CODE", 12))
                .thenReturn(mapOf("ACCOUNT", 5));

        final RowCountSnapshot baseline = check.capture(connection);

        assertThatThrownBy(() -> check.verify(baseline, connection))
                .as("A table the connection no longer enumerates at verify time - dropped, or"
                        + " a differently-scoped connection - must be reported with a"
                        + " negative delta to zero, not throw a NullPointerException.")
                .isInstanceOf(UnexpectedRowCountException.class)
                .hasMessageContaining("COUNTRY_CODE").hasMessageContaining("12 -> 0");
    }

    @Test
    void testCaptureThenVerify_tableAddedBeforeVerify_reportsItWithZeroBaselineCount()
            throws Exception
    {
        final RowCounter rowCounter = mock(RowCounter.class);
        final RowCountCheck check = new RowCountCheck(
                new RowCountCheckConfiguration(enabledDatabaseConfig(rowCounter)));
        final IDatabaseConnection connection = connectionWithSequentialTables(
                new String[] {"ACCOUNT"}, new String[] {"ACCOUNT", "COUNTRY_CODE"});
        when(rowCounter.countRows(any(), any()))
                .thenReturn(mapOf("ACCOUNT", 5))
                .thenReturn(mapOf("ACCOUNT", 5, "COUNTRY_CODE", 12));

        final RowCountSnapshot baseline = check.capture(connection);

        assertThatThrownBy(() -> check.verify(baseline, connection))
                .as("A table the connection newly enumerates at verify time - created since"
                        + " the baseline, or a differently-scoped connection - must be"
                        + " reported with a positive delta from zero, naming it even though"
                        + " the baseline never saw it.")
                .isInstanceOf(UnexpectedRowCountException.class)
                .hasMessageContaining("COUNTRY_CODE").hasMessageContaining("0 -> 12");
    }

    @Test
    void testCapture_configuredCounter_delegatesToItWithTheFilteredTableNames() throws Exception
    {
        final RowCounter rowCounter = mock(RowCounter.class);
        final RowCountCheck check = new RowCountCheck(
                new RowCountCheckConfiguration(enabledDatabaseConfig(rowCounter)));
        final IDatabaseConnection connection = connectionWithTables("ACCOUNT", "ACCOUNT_AUDIT");
        when(rowCounter.countRows(any(), any()))
                .thenReturn(mapOf("ACCOUNT", 5, "ACCOUNT_AUDIT", 0));

        check.capture(connection);

        verify(rowCounter).countRows(connection, Arrays.asList("ACCOUNT", "ACCOUNT_AUDIT"));
    }

    @Test
    void testCapture_excludedTables_areNotPassedToTheCounter() throws Exception
    {
        final RowCounter rowCounter = mock(RowCounter.class);
        final DatabaseConfig databaseConfig = enabledDatabaseConfig(rowCounter);
        databaseConfig.setProperty(DatabaseConfig.PROPERTY_ROW_COUNT_CHECK_EXCLUDE_TABLES,
                new String[] {"AUDIT_*"});
        final RowCountCheck check = new RowCountCheck(new RowCountCheckConfiguration(databaseConfig));
        final IDatabaseConnection connection = connectionWithTables("ACCOUNT", "AUDIT_LOG");
        when(rowCounter.countRows(any(), any())).thenReturn(mapOf("ACCOUNT", 5));

        check.capture(connection);

        verify(rowCounter).countRows(connection, Collections.singletonList("ACCOUNT"));
    }

    @Test
    void testCapture_customCounter_usesItInsteadOfTheDefault() throws Exception
    {
        final RowCounter customRowCounter = mock(RowCounter.class);
        final RowCountCheck check = new RowCountCheck(
                new RowCountCheckConfiguration(enabledDatabaseConfig(customRowCounter)));
        final IDatabaseConnection connection = connectionWithTables("ACCOUNT");
        when(customRowCounter.countRows(any(), any())).thenReturn(mapOf("ACCOUNT", 42));

        final RowCountSnapshot snapshot = check.capture(connection);

        assertThat(snapshot.getRowCounts())
                .as("The configured custom counter's result must be used, not the default"
                        + " QueryPerTableRowCounter's.")
                .containsEntry("ACCOUNT", 42);
    }

    @Test
    void testCapture_connectionAutoCommitOff_leavesTheOwnersTransactionAlone() throws Exception
    {
        final RowCounter rowCounter = mock(RowCounter.class);
        when(rowCounter.countRows(any(), any())).thenReturn(mapOf("ACCOUNT", 1));
        final RowCountCheck check = new RowCountCheck(
                new RowCountCheckConfiguration(enabledDatabaseConfig(rowCounter)));
        final Connection jdbcConnection = mock(Connection.class);
        when(jdbcConnection.getAutoCommit()).thenReturn(false);
        final IDatabaseConnection connection =
                connectionWithTablesAndJdbcConnection(jdbcConnection, "ACCOUNT");

        check.capture(connection);

        verify(jdbcConnection, never())
                .rollback();
        verify(jdbcConnection, never())
                .commit();
    }

    @Test
    void testVerify_connectionAutoCommitOff_leavesTheOwnersTransactionAlone() throws Exception
    {
        final RowCounter rowCounter = mock(RowCounter.class);
        when(rowCounter.countRows(any(), any())).thenReturn(mapOf("ACCOUNT", 1));
        final RowCountCheck check = new RowCountCheck(
                new RowCountCheckConfiguration(enabledDatabaseConfig(rowCounter)));
        final Connection jdbcConnection = mock(Connection.class);
        when(jdbcConnection.getAutoCommit()).thenReturn(false);
        final IDatabaseConnection connection =
                connectionWithTablesAndJdbcConnection(jdbcConnection, "ACCOUNT");

        check.verify(new RowCountSnapshot(mapOf("ACCOUNT", 1)), connection);

        verify(jdbcConnection, never())
                .rollback();
        verify(jdbcConnection, never())
                .commit();
    }

    @Test
    void testCapture_connectionAutoCommitOn_leavesTransactionControlAlone() throws Exception
    {
        final RowCounter rowCounter = mock(RowCounter.class);
        when(rowCounter.countRows(any(), any())).thenReturn(mapOf("ACCOUNT", 1));
        final RowCountCheck check = new RowCountCheck(
                new RowCountCheckConfiguration(enabledDatabaseConfig(rowCounter)));
        final Connection jdbcConnection = mock(Connection.class);
        when(jdbcConnection.getAutoCommit()).thenReturn(true);
        final IDatabaseConnection connection =
                connectionWithTablesAndJdbcConnection(jdbcConnection, "ACCOUNT");

        check.capture(connection);

        verify(jdbcConnection, never())
                .rollback();
        verify(jdbcConnection, never())
                .commit();
    }

    @Test
    void testCapture_connectionWithoutASchema_countsOnlyTheTablesOfTheCurrentSchema()
            throws Exception
    {
        final IDatabaseConnection connection = InMemoryDatabaseConnection.create();
        try
        {
            execute(connection, "create table ACCOUNT (ID int)",
                    "insert into ACCOUNT values (1)", "insert into ACCOUNT values (2)",
                    "create table ACCOUNT_AUDIT (ID int)", "create schema OTHER",
                    "create table OTHER.ELSEWHERE (ID int)");
            final RowCountCheck check =
                    new RowCountCheck(new RowCountCheckConfiguration(enabledDatabaseConfig()));

            final RowCountSnapshot baseline = check.capture(connection);

            assertThat(baseline.getRowCounts())
                    .as("A connection that names no schema must count the tables of the JDBC"
                            + " connection's current schema, not the system tables of the"
                            + " database or the tables of another schema, which cannot be"
                            + " counted by their unqualified names.")
                    .containsOnlyKeys("ACCOUNT", "ACCOUNT_AUDIT")
                    .containsEntry("ACCOUNT", 2).containsEntry("ACCOUNT_AUDIT", 0);
        } finally
        {
            connection.close();
        }
    }

    @Test
    void testCapture_connectionWithoutASchemaAndACurrentSchemaNamedWithAHyphen_countsItsTables()
            throws Exception
    {
        assertCapturesTheTablesOfCurrentSchema("\"app-data\"", null);
    }

    @Test
    void testCapture_connectionWithoutASchemaAndACurrentSchemaInLowerCase_countsItsTables()
            throws Exception
    {
        assertCapturesTheTablesOfCurrentSchema("\"appdata\"", null);
    }

    @Test
    void testCapture_connectionWithoutASchemaAndAnEscapePattern_countsTheQuotedCurrentSchema()
            throws Exception
    {
        assertCapturesTheTablesOfCurrentSchema("\"app-data\"", "\"?\"");
    }

    private void assertCapturesTheTablesOfCurrentSchema(final String quotedSchema,
            final String escapePattern) throws Exception
    {
        final IDatabaseConnection connection = InMemoryDatabaseConnection.create();
        try
        {
            execute(connection, "create schema " + quotedSchema, "set schema " + quotedSchema,
                    "create table ACCOUNT (ID int)", "insert into ACCOUNT values (1)");
            connection.getConfig().setProperty(DatabaseConfig.PROPERTY_ESCAPE_PATTERN,
                    escapePattern);
            final RowCountCheck check =
                    new RowCountCheck(new RowCountCheckConfiguration(enabledDatabaseConfig()));

            final RowCountSnapshot baseline = check.capture(connection);

            assertThat(baseline.getRowCounts())
                    .as("A current schema whose stored name needs quoting must be counted"
                            + " through that name, quoted, not through an unquoted prefix.")
                    .containsOnlyKeys("ACCOUNT").containsEntry("ACCOUNT", 1);
        } finally
        {
            connection.close();
        }
    }

    @Test
    void testCaptureThenVerify_connectionWithoutASchema_reportsARowLeftBehind() throws Exception
    {
        final IDatabaseConnection connection = InMemoryDatabaseConnection.create();
        try
        {
            execute(connection, "create table ACCOUNT (ID int)");
            final RowCountCheck check =
                    new RowCountCheck(new RowCountCheckConfiguration(enabledDatabaseConfig()));
            final RowCountSnapshot baseline = check.capture(connection);
            execute(connection, "insert into ACCOUNT values (1)");

            assertThatThrownBy(() -> check.verify(baseline, connection))
                    .as("A row added to a table of the current schema must be reported on a"
                            + " connection that names no schema, by the name the table has"
                            + " there.")
                    .isInstanceOf(UnexpectedRowCountException.class)
                    .hasMessageContaining("ACCOUNT").hasMessageContaining("0 -> 1");
        } finally
        {
            connection.close();
        }
    }

    @Test
    void testCapture_currentSchemaListsNoTable_failsNamingTheSchema() throws Exception
    {
        final IDatabaseConnection connection = InMemoryDatabaseConnection.create();
        try
        {
            execute(connection, "create table ACCOUNT (ID int)", "create schema APP",
                    "set schema APP", "set schema_search_path APP, PUBLIC");
            final RowCountCheck check =
                    new RowCountCheck(new RowCountCheckConfiguration(enabledDatabaseConfig()));

            assertThatThrownBy(() -> check.capture(connection))
                    .as("A connection whose current schema holds no table fails the capture"
                            + " with the schema's name.")
                    .isExactlyInstanceOf(DatabaseUnitException.class)
                    .hasMessage("Row count check error. The connection names no schema, and its"
                            + " current schema, APP, holds no table, so the check has no table to"
                            + " count. The test's tables are likely in another schema that the"
                            + " database finds through its search path, as PostgreSQL's"
                            + " search_path does when the database holds a schema with the user's"
                            + " name. Pass that schema to the connection:"
                            + " new DatabaseConnection(connection, schema). See"
                            + " https://dbunit.github.io/dbunit-extension/components/"
                            + "rowcountcheck.html#which-tables");
        } finally
        {
            connection.close();
        }
    }

    @Test
    void testCapture_everyTableExcluded_returnsAnEmptySnapshot() throws Exception
    {
        final IDatabaseConnection connection = InMemoryDatabaseConnection.create();
        try
        {
            execute(connection, "create table ACCOUNT (ID int)");
            final DatabaseConfig databaseConfig = enabledDatabaseConfig();
            databaseConfig.setProperty(DatabaseConfig.PROPERTY_ROW_COUNT_CHECK_EXCLUDE_TABLES,
                    new String[] {"ACCOUNT"});
            final RowCountCheck check =
                    new RowCountCheck(new RowCountCheckConfiguration(databaseConfig));

            final RowCountSnapshot baseline = check.capture(connection);

            assertThat(baseline.getRowCounts())
                    .as("Exclusions that leave no table are the user's choice and do not fail.")
                    .isEmpty();
        } finally
        {
            connection.close();
        }
    }

    @Test
    void testVerify_everyTableOfTheCurrentSchemaDroppedSinceTheBaseline_reportsTheDifferences()
            throws Exception
    {
        final IDatabaseConnection connection = InMemoryDatabaseConnection.create();
        try
        {
            execute(connection, "create table ACCOUNT (ID int)", "insert into ACCOUNT values (1)");
            final RowCountCheck check =
                    new RowCountCheck(new RowCountCheckConfiguration(enabledDatabaseConfig()));
            final RowCountSnapshot baseline = check.capture(connection);
            execute(connection, "drop table ACCOUNT");

            assertThatThrownBy(() -> check.verify(baseline, connection))
                    .as("A verification whose listing is empty reports the dropped tables, not"
                            + " an empty listing.")
                    .isInstanceOf(UnexpectedRowCountException.class)
                    .hasMessageContaining("ACCOUNT").hasMessageContaining("1 -> 0");
        } finally
        {
            connection.close();
        }
    }

    @Test
    void testCapture_connectionNamingAnEmptySchema_returnsAnEmptySnapshot() throws Exception
    {
        final IDatabaseConnection connection = InMemoryDatabaseConnection.create("APP");
        try
        {
            execute(connection, "create table ACCOUNT (ID int)", "create schema APP");
            final RowCountCheck check =
                    new RowCountCheck(new RowCountCheckConfiguration(enabledDatabaseConfig()));

            final RowCountSnapshot baseline = check.capture(connection);

            assertThat(baseline.getRowCounts())
                    .as("A connection that names its schema is counted in that schema, empty or"
                            + " not, as its operations fail on a table it does not hold.")
                    .isEmpty();
        } finally
        {
            connection.close();
        }
    }

    @Test
    void testCapture_connectionWithoutASchemaAndAHandlerReportingItsCurrentSchema_countsTheTablesOfThatSchema()
            throws Exception
    {
        final IDatabaseConnection connection = InMemoryDatabaseConnection.create();
        try
        {
            execute(connection, "create table ACCOUNT (ID int)", "create schema OTHER",
                    "create table OTHER.ELSEWHERE (ID int)",
                    "insert into OTHER.ELSEWHERE values (1)");
            connection.getConfig().setProperty(DatabaseConfig.PROPERTY_METADATA_HANDLER,
                    new DefaultMetadataHandler()
                    {
                        @Override
                        public String getCurrentSchema(final Connection jdbcConnection)
                        {
                            return "OTHER";
                        }
                    });
            final RowCountCheck check =
                    new RowCountCheck(new RowCountCheckConfiguration(enabledDatabaseConfig()));

            final RowCountSnapshot baseline = check.capture(connection);

            assertThat(baseline.getRowCounts())
                    .as("A connection that names no schema must be counted in the schema its"
                            + " metadata handler reports, as MySqlMetadataHandler reports the"
                            + " database of a MySQL connection, and not in the one the JDBC"
                            + " connection reports.")
                    .containsOnlyKeys("ELSEWHERE")
                    .containsEntry("ELSEWHERE", 1);
        } finally
        {
            connection.close();
        }
    }

    @Test
    void testCapture_connectionNamingItsSchema_countsTheTablesOfThatSchemaOnly() throws Exception
    {
        final IDatabaseConnection connection = InMemoryDatabaseConnection.create("PUBLIC");
        try
        {
            execute(connection, "create table ACCOUNT (ID int)",
                    "insert into ACCOUNT values (1)", "create schema OTHER",
                    "create table OTHER.ELSEWHERE (ID int)", "set schema OTHER");
            final RowCountCheck check =
                    new RowCountCheck(new RowCountCheckConfiguration(enabledDatabaseConfig()));

            final RowCountSnapshot baseline = check.capture(connection);

            assertThat(baseline.getRowCounts())
                    .as("A connection that names its schema keeps counting that schema's tables,"
                            + " whatever the current schema of its JDBC connection is.")
                    .containsOnlyKeys("ACCOUNT")
                    .containsEntry("ACCOUNT", 1);
        } finally
        {
            connection.close();
        }
    }

    @Test
    void testCaptureThenVerify_connectionNamingItsSchemaAndATableCreatedSinceTheBaseline_reportsItsRows()
            throws Exception
    {
        final IDatabaseConnection connection = InMemoryDatabaseConnection.create("PUBLIC");
        try
        {
            execute(connection, "create table ACCOUNT (ID int)");
            final RowCountCheck check =
                    new RowCountCheck(new RowCountCheckConfiguration(enabledDatabaseConfig()));
            final RowCountSnapshot baseline = check.capture(connection);
            execute(connection, "create table ACCOUNT_AUDIT (ID int)",
                    "insert into ACCOUNT_AUDIT values (1)");

            assertThatThrownBy(() -> check.verify(baseline, connection))
                    .as("A table the test created and left a row in must be reported on a"
                            + " connection that names its schema, as the verification lists the"
                            + " tables again.")
                    .isInstanceOf(UnexpectedRowCountException.class)
                    .hasMessageContaining("ACCOUNT_AUDIT").hasMessageContaining("0 -> 1");
        } finally
        {
            connection.close();
        }
    }

    @Test
    void testCaptureThenVerify_connectionNamingItsSchemaAndATableDroppedSinceTheBaseline_reportsItsRowsAsRemoved()
            throws Exception
    {
        final IDatabaseConnection connection = InMemoryDatabaseConnection.create("PUBLIC");
        try
        {
            execute(connection, "create table ACCOUNT (ID int)",
                    "create table COUNTRY_CODE (ID int)", "insert into COUNTRY_CODE values (1)",
                    "insert into COUNTRY_CODE values (2)");
            final RowCountCheck check =
                    new RowCountCheck(new RowCountCheckConfiguration(enabledDatabaseConfig()));
            final RowCountSnapshot baseline = check.capture(connection);
            execute(connection, "drop table COUNTRY_CODE");

            assertThatThrownBy(() -> check.verify(baseline, connection))
                    .as("A table the test dropped must be reported with its rows removed on a"
                            + " connection that names its schema, not fail the count of a table"
                            + " that no longer exists.")
                    .isInstanceOf(UnexpectedRowCountException.class)
                    .hasMessageContaining("COUNTRY_CODE").hasMessageContaining("2 -> 0");
        } finally
        {
            connection.close();
        }
    }

    @Test
    void testCaptureThenVerify_connectionListedBeforeATableWasCreated_countsThatTable()
            throws Exception
    {
        final IDatabaseConnection connection = InMemoryDatabaseConnection.create("PUBLIC");
        try
        {
            execute(connection, "create table ACCOUNT (ID int)");
            assertThat(connection.createDataSet().getTableNames())
                    .as("Precondition: the connection keeps the dataset of this first listing,"
                            + " as a connection kept across tests keeps the one an earlier test"
                            + " asked for.")
                    .containsExactly("ACCOUNT");
            execute(connection, "create table ACCOUNT_AUDIT (ID int)");
            final RowCountCheck check =
                    new RowCountCheck(new RowCountCheckConfiguration(enabledDatabaseConfig()));
            final RowCountSnapshot baseline = check.capture(connection);
            execute(connection, "insert into ACCOUNT_AUDIT values (1)");

            assertThatThrownBy(() -> check.verify(baseline, connection))
                    .as("A table created after the connection first listed its tables, such as"
                            + " one a later test's migration creates, must be counted.")
                    .isInstanceOf(UnexpectedRowCountException.class)
                    .hasMessageContaining("ACCOUNT_AUDIT").hasMessageContaining("0 -> 1");
        } finally
        {
            connection.close();
        }
    }

    @Test
    void testCapture_connectionOfAnotherImplementation_listsTheTablesOfItsOwnDataSet()
            throws Exception
    {
        final RowCounter rowCounter = mock(RowCounter.class);
        final RowCountCheck check = new RowCountCheck(
                new RowCountCheckConfiguration(enabledDatabaseConfig(rowCounter)));
        final IDatabaseConnection connection = connectionWithTablesAndJdbcConnection(
                mock(Connection.class), "ACCOUNT", "ACCOUNT_AUDIT");
        when(rowCounter.countRows(any(), any()))
                .thenReturn(mapOf("ACCOUNT", 5, "ACCOUNT_AUDIT", 0));

        check.capture(connection);

        verify(connection).createDataSet();
        verify(rowCounter).countRows(connection, Arrays.asList("ACCOUNT", "ACCOUNT_AUDIT"));
    }

    @Test
    void testCapture_connectionWithoutASchemaAndTheDriverReportsNone_countsThroughTheConnectionItself()
            throws Exception
    {
        final Connection jdbcConnection = mock(Connection.class);
        final RowCounter rowCounter = mock(RowCounter.class);
        final IDatabaseConnection connection =
                connectionWithTablesAndJdbcConnection(jdbcConnection, "ACCOUNT");
        when(rowCounter.countRows(any(), any())).thenReturn(mapOf("ACCOUNT", 5));
        final RowCountCheck check = new RowCountCheck(
                new RowCountCheckConfiguration(enabledDatabaseConfig(rowCounter)));

        check.capture(connection);

        verify(rowCounter).countRows(connection, Arrays.asList("ACCOUNT"));
    }

    @Test
    void testCapture_connectionWithoutASchemaAndTheDriverReportsAnEmptyOne_countsThroughTheConnectionItself()
            throws Exception
    {
        final Connection jdbcConnection = mock(Connection.class);
        when(jdbcConnection.getSchema()).thenReturn("");
        final RowCounter rowCounter = mock(RowCounter.class);
        final IDatabaseConnection connection =
                connectionWithTablesAndJdbcConnection(jdbcConnection, "ACCOUNT");
        when(rowCounter.countRows(any(), any())).thenReturn(mapOf("ACCOUNT", 5));
        final RowCountCheck check = new RowCountCheck(
                new RowCountCheckConfiguration(enabledDatabaseConfig(rowCounter)));

        check.capture(connection);

        verify(rowCounter).countRows(connection, Arrays.asList("ACCOUNT"));
    }

    @Test
    void testCapture_connectionWithoutASchemaAndQualifiedTableNames_countsTheTablesOfEverySchema()
            throws Exception
    {
        final IDatabaseConnection connection = InMemoryDatabaseConnection.create();
        try
        {
            execute(connection, "create table ACCOUNT (ID int)", "create schema OTHER",
                    "create table OTHER.ELSEWHERE (ID int)",
                    "insert into OTHER.ELSEWHERE values (1)");
            connection.getConfig().setFeature(DatabaseConfig.FEATURE_QUALIFIED_TABLE_NAMES,
                    true);
            final RowCountCheck check =
                    new RowCountCheck(new RowCountCheckConfiguration(enabledDatabaseConfig()));

            final RowCountSnapshot baseline = check.capture(connection);

            assertThat(baseline.getRowCounts())
                    .as("A connection whose table names carry their schema is counted as it is,"
                            + " by the qualified names of the tables of every schema it lists,"
                            + " and not in its current schema only.")
                    .containsEntry("PUBLIC.ACCOUNT", 0)
                    .containsEntry("OTHER.ELSEWHERE", 1);
        } finally
        {
            connection.close();
        }
    }

    @Test
    void testCapture_connectionWithoutASchemaAndTheDriverFailsToReportOne_countsThroughTheConnectionItself()
            throws Exception
    {
        final Connection jdbcConnection = mock(Connection.class);
        when(jdbcConnection.getSchema()).thenThrow(new SQLException("not supported"));
        final RowCounter rowCounter = mock(RowCounter.class);
        final IDatabaseConnection connection =
                connectionWithTablesAndJdbcConnection(jdbcConnection, "ACCOUNT");
        when(rowCounter.countRows(any(), any())).thenReturn(mapOf("ACCOUNT", 5));
        final RowCountCheck check = new RowCountCheck(
                new RowCountCheckConfiguration(enabledDatabaseConfig(rowCounter)));

        check.capture(connection);

        verify(rowCounter).countRows(connection, Arrays.asList("ACCOUNT"));
    }

    @Test
    void testCapture_connectionWithoutASchemaAndTheDriverLacksJdbc41_countsThroughTheConnectionItself()
            throws Exception
    {
        final Connection jdbcConnection = mock(Connection.class);
        when(jdbcConnection.getSchema()).thenThrow(new AbstractMethodError());
        final RowCounter rowCounter = mock(RowCounter.class);
        final IDatabaseConnection connection =
                connectionWithTablesAndJdbcConnection(jdbcConnection, "ACCOUNT");
        when(rowCounter.countRows(any(), any())).thenReturn(mapOf("ACCOUNT", 5));
        final RowCountCheck check = new RowCountCheck(
                new RowCountCheckConfiguration(enabledDatabaseConfig(rowCounter)));

        check.capture(connection);

        verify(rowCounter).countRows(connection, Arrays.asList("ACCOUNT"));
    }

    @Test
    void testCheckTablesInUse_anotherSchemaOfTheSearchPathHoldsADataSetTable_failsNamingThatSchema()
            throws Exception
    {
        final IDatabaseConnection connection = InMemoryDatabaseConnection.create();
        try
        {
            execute(connection, "create table ACCOUNT (ID int)", "create schema APP",
                    "create table APP.H (ID int)", "set schema APP",
                    "set schema_search_path APP, PUBLIC");
            final RowCountCheck check =
                    new RowCountCheck(new RowCountCheckConfiguration(enabledDatabaseConfig()));

            assertThatThrownBy(() -> check.checkTablesInUse(connection, dataSet("ACCOUNT"),
                    dataSet("ACCOUNT")))
                    .as("A table of the datasets that the current schema lacks and another"
                            + " schema holds fails the check once, naming that schema.")
                    .isExactlyInstanceOf(DatabaseUnitException.class)
                    .hasMessage("Row count check error. The connection names no schema, so the"
                            + " check counts the tables of its current schema, APP, but the test's"
                            + " datasets name tables that the check does not count there: ACCOUNT,"
                            + " which schema PUBLIC holds. When the test reaches them through the"
                            + " database's search path, the check would miss the rows that it"
                            + " leaves in them and in the other tables of their"
                            + " schema. Pass that schema to the connection:"
                            + " new DatabaseConnection(connection, \"PUBLIC\")."
                            + " If the test means a view in APP, or a table that it creates"
                            + " there, pass APP to the connection instead:"
                            + " new DatabaseConnection(connection, \"APP\"). See"
                            + " https://dbunit.github.io/dbunit-extension/components/"
                            + "rowcountcheck.html#which-tables");
        } finally
        {
            connection.close();
        }
    }

    @Test
    void testCheckTablesInUse_dataSetSpellsTheTableInAnotherCase_failsNamingItsSchema()
            throws Exception
    {
        final IDatabaseConnection connection = InMemoryDatabaseConnection.create();
        try
        {
            execute(connection, "create table ACCOUNT (ID int)", "create schema APP",
                    "create table APP.H (ID int)", "set schema APP",
                    "set schema_search_path APP, PUBLIC");
            final RowCountCheck check =
                    new RowCountCheck(new RowCountCheckConfiguration(enabledDatabaseConfig()));

            assertThatThrownBy(() -> check.checkTablesInUse(connection, dataSet("account")))
                    .as("The check finds the schema of a table that the dataset spells in"
                            + " another case than the database stores it.")
                    .isExactlyInstanceOf(DatabaseUnitException.class)
                    .hasMessageContaining("account, which schema PUBLIC holds");
        } finally
        {
            connection.close();
        }
    }

    @Test
    void testCheckTablesInUse_nameWithAnUnderscore_namesOnlyTheSchemaHoldingThatName()
            throws Exception
    {
        final IDatabaseConnection connection = InMemoryDatabaseConnection.create();
        try
        {
            execute(connection, "create table REF_DATA (ID int)", "create schema OTHER",
                    "create table OTHER.REFXDATA (ID int)", "create schema APP",
                    "create table APP.H (ID int)", "set schema APP",
                    "set schema_search_path APP, PUBLIC");
            final RowCountCheck check =
                    new RowCountCheck(new RowCountCheckConfiguration(enabledDatabaseConfig()));

            assertThatThrownBy(() -> check.checkTablesInUse(connection, dataSet("REF_DATA")))
                    .as("The check matches a name with an underscore exactly, not as a pattern"
                            + " in which the underscore stands for any character.")
                    .isExactlyInstanceOf(DatabaseUnitException.class)
                    .hasMessageContaining("REF_DATA, which schema PUBLIC holds")
                    .hasMessageNotContaining("OTHER");
        } finally
        {
            connection.close();
        }
    }

    @Test
    void testCheckTablesInUse_dataSetsAlsoNameATableOfTheCurrentSchema_failsAdvisingTheExclusion()
            throws Exception
    {
        final IDatabaseConnection connection = InMemoryDatabaseConnection.create();
        try
        {
            execute(connection, "create table REF_DATA (ID int)", "create schema APP",
                    "create table APP.ORDERS (ID int)", "set schema APP",
                    "set schema_search_path APP, PUBLIC");
            final RowCountCheck check =
                    new RowCountCheck(new RowCountCheckConfiguration(enabledDatabaseConfig()));

            assertThatThrownBy(
                    () -> check.checkTablesInUse(connection, dataSet("ORDERS", "REF_DATA")))
                    .as("Datasets that span the current schema and another one fail the check"
                            + " with the exclusion as the way out, as no schema that the"
                            + " connection names reaches them all.")
                    .isExactlyInstanceOf(DatabaseUnitException.class)
                    .hasMessage("Row count check error. The connection names no schema, so the"
                            + " check counts the tables of its current schema, APP, but the test's"
                            + " datasets name tables that the check does not count there: REF_DATA,"
                            + " which schema PUBLIC holds. When the test reaches them through the"
                            + " database's search path, the check would miss the rows that it"
                            + " leaves in them and in the other tables of their"
                            + " schema. The datasets also name tables of APP, so no one schema"
                            + " that the connection names reaches them all: exclude the tables"
                            + " of the other schemas from the check instead, with"
                            + " DatabaseConfig.PROPERTY_ROW_COUNT_CHECK_EXCLUDE_TABLES or the"
                            + " dbunit.rowCountCheckExcludeTables system property, and the check"
                            + " then counts only the tables of APP."
                            + " If the test means a view in APP, or a table that it creates"
                            + " there, pass APP to the connection instead:"
                            + " new DatabaseConnection(connection, \"APP\"). See"
                            + " https://dbunit.github.io/dbunit-extension/components/"
                            + "rowcountcheck.html#which-tables");
        } finally
        {
            connection.close();
        }
    }

    @Test
    void testCheckTablesInUse_twoOtherSchemasHoldTheTable_failsNamingBoth() throws Exception
    {
        final IDatabaseConnection connection = InMemoryDatabaseConnection.create();
        try
        {
            execute(connection, "create table ACCOUNT (ID int)", "create schema OTHER",
                    "create table OTHER.ACCOUNT (ID int)", "create schema APP",
                    "create table APP.H (ID int)", "set schema APP",
                    "set schema_search_path APP, PUBLIC");
            final RowCountCheck check =
                    new RowCountCheck(new RowCountCheckConfiguration(enabledDatabaseConfig()));

            assertThatThrownBy(() -> check.checkTablesInUse(connection, dataSet("ACCOUNT")))
                    .as("A table that two other schemas hold fails the check naming both, with"
                            + " the exclusion as the way out.")
                    .isExactlyInstanceOf(DatabaseUnitException.class)
                    .hasMessageContaining("ACCOUNT, which schemas OTHER and PUBLIC hold")
                    .hasMessageContaining("The datasets name tables of more than one other"
                            + " schema, so no one schema that the connection names reaches them"
                            + " all: exclude the tables of the other schemas");
        } finally
        {
            connection.close();
        }
    }

    @Test
    void testCheckTablesInUse_tableOfTheCurrentSchemaInAnotherCase_doesNotThrow() throws Exception
    {
        final IDatabaseConnection connection = InMemoryDatabaseConnection.create();
        try
        {
            execute(connection, "create table ACCOUNT (ID int)", "create schema OTHER",
                    "create table OTHER.ACCOUNT (ID int)");
            final RowCountCheck check =
                    new RowCountCheck(new RowCountCheckConfiguration(enabledDatabaseConfig()));

            assertThatCode(() -> check.checkTablesInUse(connection, dataSet("account")))
                    .as("A table of the current schema that the dataset spells in another case"
                            + " is among the counted tables.")
                    .doesNotThrowAnyException();
        } finally
        {
            connection.close();
        }
    }

    @Test
    void testCheckTablesInUse_excludedTableOfAnotherSchema_doesNotThrow() throws Exception
    {
        final IDatabaseConnection connection = InMemoryDatabaseConnection.create();
        try
        {
            execute(connection, "create table ACCOUNT (ID int)", "create schema APP",
                    "create table APP.H (ID int)", "set schema APP",
                    "set schema_search_path APP, PUBLIC");
            final DatabaseConfig databaseConfig = enabledDatabaseConfig();
            databaseConfig.setProperty(DatabaseConfig.PROPERTY_ROW_COUNT_CHECK_EXCLUDE_TABLES,
                    new String[] {"account"});
            final RowCountCheck check =
                    new RowCountCheck(new RowCountCheckConfiguration(databaseConfig));

            assertThatCode(() -> check.checkTablesInUse(connection, dataSet("ACCOUNT")))
                    .as("A table that an exclude pattern names is the user's choice to leave"
                            + " out, wherever it is.")
                    .doesNotThrowAnyException();
        } finally
        {
            connection.close();
        }
    }

    @Test
    void testCheckTablesInUse_tableThatNoSchemaHolds_doesNotThrow() throws Exception
    {
        final IDatabaseConnection connection = InMemoryDatabaseConnection.create();
        try
        {
            execute(connection, "create schema APP", "create table APP.H (ID int)",
                    "set schema APP", "set schema_search_path APP, PUBLIC");
            final RowCountCheck check =
                    new RowCountCheck(new RowCountCheckConfiguration(enabledDatabaseConfig()));

            assertThatCode(() -> check.checkTablesInUse(connection, dataSet("NEW_TABLE")))
                    .as("The check leaves a table that no schema holds yet, such as one the"
                            + " test creates, to the operations, which report a missing table.")
                    .doesNotThrowAnyException();
        } finally
        {
            connection.close();
        }
    }

    @Test
    void testCheckTablesInUse_viewOfTheCurrentSchema_doesNotThrow() throws Exception
    {
        final IDatabaseConnection connection = InMemoryDatabaseConnection.create();
        try
        {
            execute(connection, "create table ACCOUNT (ID int)",
                    "create view ACCOUNT_VIEW as select ID from ACCOUNT");
            final RowCountCheck check =
                    new RowCountCheck(new RowCountCheckConfiguration(enabledDatabaseConfig()));

            assertThatCode(() -> check.checkTablesInUse(connection, dataSet("ACCOUNT_VIEW")))
                    .as("A view that an expected dataset names is not a table of another"
                            + " schema, though the check does not count it.")
                    .doesNotThrowAnyException();
        } finally
        {
            connection.close();
        }
    }

    @Test
    void testCheckTablesInUse_currentSchemaHoldsNoTable_doesNotThrow() throws Exception
    {
        final IDatabaseConnection connection = InMemoryDatabaseConnection.create();
        try
        {
            execute(connection, "create table ACCOUNT (ID int)", "create schema APP",
                    "set schema APP", "set schema_search_path APP, PUBLIC");
            final RowCountCheck check =
                    new RowCountCheck(new RowCountCheckConfiguration(enabledDatabaseConfig()));

            assertThatCode(() -> check.checkTablesInUse(connection, dataSet("ACCOUNT")))
                    .as("The check leaves an empty current schema to capture(), which fails"
                            + " for it.")
                    .doesNotThrowAnyException();
        } finally
        {
            connection.close();
        }
    }

    @Test
    void testCheckTablesInUse_connectionNamesASchema_doesNotThrow() throws Exception
    {
        final IDatabaseConnection connection = InMemoryDatabaseConnection.create("APP");
        try
        {
            execute(connection, "create table ACCOUNT (ID int)", "create schema APP",
                    "create table APP.H (ID int)");
            final RowCountCheck check =
                    new RowCountCheck(new RowCountCheckConfiguration(enabledDatabaseConfig()));

            assertThatCode(() -> check.checkTablesInUse(connection, dataSet("ACCOUNT")))
                    .as("The check counts a connection that names its schema in that schema, as"
                            + " its operations fail on a table it does not hold.")
                    .doesNotThrowAnyException();
        } finally
        {
            connection.close();
        }
    }

    @Test
    void testCheckTablesInUse_checkDisabled_readsNeitherTheConnectionNorTheDataSets()
            throws Exception
    {
        final IDatabaseConnection connection = mock(IDatabaseConnection.class);
        final IDataSet dataSet = mock(IDataSet.class);
        final RowCountCheck check =
                new RowCountCheck(new RowCountCheckConfiguration(new DatabaseConfig()));

        check.checkTablesInUse(connection, dataSet);

        verifyNoInteractions(connection, dataSet);
    }

    @Test
    void testCapture_dataSetsNameTablesOfTheCurrentSchema_listsTheTablesOnce()
            throws Exception
    {
        final IDatabaseConnection connection = InMemoryDatabaseConnection.create();
        try
        {
            execute(connection, "create table ACCOUNT (ID int)", "create schema APP",
                    "create table APP.H (ID int)", "insert into APP.H values (1)",
                    "set schema APP", "set schema_search_path APP, PUBLIC");
            final AtomicInteger listingsOfTheCurrentSchema = new AtomicInteger();
            connection.getConfig().setProperty(DatabaseConfig.PROPERTY_METADATA_HANDLER,
                    new DefaultMetadataHandler()
                    {
                        @Override
                        public ResultSet getTables(final DatabaseMetaData metaData,
                                final String schemaName, final String[] tableType)
                                throws SQLException
                        {
                            if ("APP".equals(schemaName))
                            {
                                listingsOfTheCurrentSchema.incrementAndGet();
                            }
                            return super.getTables(metaData, schemaName, tableType);
                        }
                    });
            final RowCountCheck check =
                    new RowCountCheck(new RowCountCheckConfiguration(enabledDatabaseConfig()));

            final RowCountSnapshot baseline =
                    check.capture(connection, dataSet("H"), dataSet("H"));

            assertThat(baseline.getRowCounts())
                    .as("The capture must count the tables of the current schema.")
                    .isEqualTo(Collections.singletonMap("H", 1));
            assertThat(listingsOfTheCurrentSchema)
                    .as("The check of the tables in use and the capture must share one listing"
                            + " of the current schema's tables, as listing them is slow on some"
                            + " databases.")
                    .hasValue(1);
        } finally
        {
            connection.close();
        }
    }

    @Test
    void testCapture_anotherSchemaOfTheSearchPathHoldsADataSetTable_failsBeforeCounting()
            throws Exception
    {
        final IDatabaseConnection connection = InMemoryDatabaseConnection.create();
        try
        {
            execute(connection, "create table ACCOUNT (ID int)", "create schema APP",
                    "create table APP.H (ID int)", "set schema APP",
                    "set schema_search_path APP, PUBLIC");
            final RowCounter rowCounter = mock(RowCounter.class);
            final RowCountCheck check = new RowCountCheck(
                    new RowCountCheckConfiguration(enabledDatabaseConfig(rowCounter)));

            assertThatThrownBy(
                    () -> check.capture(connection, dataSet("ACCOUNT")))
                    .as("A table of the datasets that another schema holds must fail the"
                            + " capture, naming that schema.")
                    .isExactlyInstanceOf(DatabaseUnitException.class)
                    .hasMessageContaining("ACCOUNT, which schema PUBLIC holds");
            verifyNoInteractions(rowCounter);
        } finally
        {
            connection.close();
        }
    }

    @Test
    void testCapture_currentSchemaHoldsNoTableAndAnotherHoldsADataSetTable_failsNamingTheEmptySchema()
            throws Exception
    {
        final IDatabaseConnection connection = InMemoryDatabaseConnection.create();
        try
        {
            execute(connection, "create table ACCOUNT (ID int)", "create schema APP",
                    "set schema APP", "set schema_search_path APP, PUBLIC");
            final RowCountCheck check =
                    new RowCountCheck(new RowCountCheckConfiguration(enabledDatabaseConfig()));

            assertThatThrownBy(
                    () -> check.capture(connection, dataSet("ACCOUNT")))
                    .as("An empty current schema must fail the capture with its own message,"
                            + " and not as a table of another schema.")
                    .isExactlyInstanceOf(DatabaseUnitException.class)
                    .hasMessageContaining("its current schema, APP, holds no table");
        } finally
        {
            connection.close();
        }
    }

    @Test
    void testCapture_checkDisabled_readsNeitherTheConnectionNorTheDataSets()
            throws Exception
    {
        final IDatabaseConnection connection = mock(IDatabaseConnection.class);
        final IDataSet dataSet = mock(IDataSet.class);
        final RowCountCheck check =
                new RowCountCheck(new RowCountCheckConfiguration(new DatabaseConfig()));

        final RowCountSnapshot baseline = check.capture(connection, dataSet);

        assertThat(baseline).as("A disabled check captures no baseline.").isNull();
        verifyNoInteractions(connection, dataSet);
    }

    @Test
    void testCheckTablesInUse_viewWhoseNameAnotherSchemaHoldsAsATable_failsAdvisingTheCurrentSchema()
            throws Exception
    {
        final IDatabaseConnection connection = InMemoryDatabaseConnection.create();
        try
        {
            execute(connection, "create table BASE (ID int)", "create schema OTHER",
                    "create table OTHER.CUSTOMER (ID int)",
                    "create view CUSTOMER as select ID from BASE");
            final RowCountCheck check =
                    new RowCountCheck(new RowCountCheckConfiguration(enabledDatabaseConfig()));

            assertThatThrownBy(() -> check.checkTablesInUse(connection, dataSet("CUSTOMER")))
                    .as("A connection that names no schema does not tell whether the test means"
                            + " the view or the table of the other schema, so the message gives"
                            + " the way out for each.")
                    .isExactlyInstanceOf(DatabaseUnitException.class)
                    .hasMessageContaining("CUSTOMER, which schema OTHER holds")
                    .hasMessageContaining("new DatabaseConnection(connection, \"OTHER\")")
                    .hasMessageContaining("If the test means a view in PUBLIC, or a table that it"
                            + " creates there, pass PUBLIC to the connection instead:"
                            + " new DatabaseConnection(connection, \"PUBLIC\").")
                    .hasMessageNotContaining("does not hold");
        } finally
        {
            connection.close();
        }
    }

    @Test
    void testCapture_connectionNamesTheSchemaOfAViewThatAnotherSchemaHoldsAsATable_capturesTheBaseline()
            throws Exception
    {
        final IDatabaseConnection connection = InMemoryDatabaseConnection.create();
        try
        {
            execute(connection, "create table BASE (ID int)", "create schema OTHER",
                    "create table OTHER.CUSTOMER (ID int)",
                    "create view CUSTOMER as select ID from BASE");
            final IDatabaseConnection publicConnection =
                    new DatabaseConnection(connection.getConnection(), "PUBLIC");
            final RowCountCheck check =
                    new RowCountCheck(new RowCountCheckConfiguration(enabledDatabaseConfig()));

            final RowCountSnapshot baseline =
                    check.capture(publicConnection, dataSet("CUSTOMER"));

            assertThat(baseline)
                    .as("Naming the current schema, as the message advises, lets the check count"
                            + " its tables.")
                    .isEqualTo(new RowCountSnapshot(Collections.singletonMap("BASE", 0)));
        } finally
        {
            connection.close();
        }
    }

    @Test
    void testCapture_caseSensitiveNamesAndTableInAnotherCase_throwsNamingTheOtherSchema()
            throws Exception
    {
        final IDatabaseConnection connection = InMemoryDatabaseConnection.create();
        try
        {
            execute(connection, "create table ACCOUNT (ID int)", "create schema OTHER",
                    "create table OTHER.\"account\" (ID int)");
            connection.getConfig().setFeature(DatabaseConfig.FEATURE_CASE_SENSITIVE_TABLE_NAMES,
                    true);
            final RowCountCheck check =
                    new RowCountCheck(new RowCountCheckConfiguration(enabledDatabaseConfig()));

            assertThatThrownBy(() -> check.capture(connection, dataSet("account")))
                    .as("With case sensitive table names, ACCOUNT of the current schema is not"
                            + " the table account that the dataset names.")
                    .isExactlyInstanceOf(DatabaseUnitException.class)
                    .hasMessageContaining("account, which schema OTHER holds");
        } finally
        {
            connection.close();
        }
    }

    @Test
    void testVerify_currentSchemaChangedAndRowLeftInTheFirst_throwsNamingTheTable()
            throws Exception
    {
        final IDatabaseConnection connection = InMemoryDatabaseConnection.create();
        try
        {
            execute(connection, "create table AUDIT (ID int)", "create schema OTHER",
                    "create table OTHER.AUDIT (ID int)", "insert into OTHER.AUDIT values (1)");
            final RowCountCheck check =
                    new RowCountCheck(new RowCountCheckConfiguration(enabledDatabaseConfig()));
            final RowCountSnapshot baseline = check.capture(connection);
            execute(connection, "insert into AUDIT values (1), (2)", "set schema OTHER");

            assertThatThrownBy(() -> check.verify(baseline, connection))
                    .as("The check counts the schema of the baseline, whatever schema the test"
                            + " leaves the connection in.")
                    .isInstanceOf(UnexpectedRowCountException.class)
                    .hasMessageContaining("AUDIT  0 -> 2");
        } finally
        {
            connection.close();
        }
    }

    @Test
    void testVerify_currentSchemaChangedAndNothingLeft_passes() throws Exception
    {
        final IDatabaseConnection connection = InMemoryDatabaseConnection.create();
        try
        {
            execute(connection, "create table AUDIT (ID int)", "create schema OTHER",
                    "create table OTHER.AUDIT (ID int)", "insert into OTHER.AUDIT values (1)");
            final RowCountCheck check =
                    new RowCountCheck(new RowCountCheckConfiguration(enabledDatabaseConfig()));
            final RowCountSnapshot baseline = check.capture(connection);
            execute(connection, "set schema OTHER");

            assertThatCode(() -> check.verify(baseline, connection))
                    .as("The rows that the other schema's table of the same name holds are no"
                            + " difference.")
                    .doesNotThrowAnyException();
        } finally
        {
            connection.close();
        }
    }

    @Test
    void testCapture_counterOmitsATable_throwsNamingTheCounterAndTheTable() throws Exception
    {
        final RowCounter rowCounter =
                (countedConnection, tableNames) -> Collections.singletonMap("ACCOUNT", 0);
        final IDatabaseConnection connection = InMemoryDatabaseConnection.create();
        try
        {
            execute(connection, "create table ACCOUNT (ID int)", "create table AUDIT (ID int)");
            final RowCountCheck check = new RowCountCheck(
                    new RowCountCheckConfiguration(enabledDatabaseConfig(rowCounter)));

            assertThatThrownBy(() -> check.capture(connection))
                    .as("A table that the counter leaves out would hide every row left in it.")
                    .isExactlyInstanceOf(DatabaseUnitException.class)
                    .hasMessageStartingWith("Row count check error. The row counter ")
                    .hasMessageContaining(rowCounter.getClass().getName())
                    .hasMessageContaining("returned no count for AUDIT.");
        } finally
        {
            connection.close();
        }
    }

    @Test
    void testCapture_counterReturnsNull_throwsNamingTheCounter() throws Exception
    {
        final RowCounter rowCounter = (countedConnection, tableNames) -> null;
        final IDatabaseConnection connection = InMemoryDatabaseConnection.create();
        try
        {
            execute(connection, "create table ACCOUNT (ID int)", "create table AUDIT (ID int)");
            final RowCountCheck check = new RowCountCheck(
                    new RowCountCheckConfiguration(enabledDatabaseConfig(rowCounter)));

            assertThatThrownBy(() -> check.capture(connection))
                    .as("A null result counts no table.")
                    .isExactlyInstanceOf(DatabaseUnitException.class)
                    .hasMessageStartingWith("Row count check error. The row counter ")
                    .hasMessageContaining(rowCounter.getClass().getName())
                    .hasMessageContaining("returned no count for ACCOUNT, AUDIT.");
        } finally
        {
            connection.close();
        }
    }

    @Test
    void testCapture_counterReturnsANullCount_throwsNamingTheTable() throws Exception
    {
        final RowCounter rowCounter = (countedConnection, tableNames) -> {
            final Map<String, Integer> rowCounts = new LinkedHashMap<>();
            rowCounts.put("ACCOUNT", 0);
            rowCounts.put("AUDIT", null);
            return rowCounts;
        };
        final IDatabaseConnection connection = InMemoryDatabaseConnection.create();
        try
        {
            execute(connection, "create table ACCOUNT (ID int)", "create table AUDIT (ID int)");
            final RowCountCheck check = new RowCountCheck(
                    new RowCountCheckConfiguration(enabledDatabaseConfig(rowCounter)));

            assertThatThrownBy(() -> check.capture(connection))
                    .as("A null count is no count.")
                    .isExactlyInstanceOf(DatabaseUnitException.class)
                    .hasMessageStartingWith("Row count check error. The row counter ")
                    .hasMessageContaining(rowCounter.getClass().getName())
                    .hasMessageContaining("returned no count for AUDIT.");
        } finally
        {
            connection.close();
        }
    }

    private static void execute(final IDatabaseConnection connection, final String... statements)
            throws SQLException
    {
        try (Statement statement = connection.getConnection().createStatement())
        {
            for (final String sql : statements)
            {
                statement.execute(sql);
            }
        }
    }

    private static IDataSet dataSet(final String... tableNames) throws Exception
    {
        final ITable[] tables = new ITable[tableNames.length];
        for (int i = 0; i < tableNames.length; i++)
        {
            tables[i] = new DefaultTable(tableNames[i]);
        }
        return new DefaultDataSet(tables);
    }

    private static DatabaseConfig enabledDatabaseConfig()
    {
        final DatabaseConfig databaseConfig = new DatabaseConfig();
        databaseConfig.setFeature(DatabaseConfig.FEATURE_ROW_COUNT_CHECK, true);
        return databaseConfig;
    }

    private static DatabaseConfig enabledDatabaseConfig(final RowCounter rowCounter)
    {
        final DatabaseConfig databaseConfig = enabledDatabaseConfig();
        databaseConfig.setProperty(DatabaseConfig.PROPERTY_ROW_COUNTER, rowCounter);
        return databaseConfig;
    }

    private static IDatabaseConnection connectionWithTables(final String... tableNames)
            throws Exception
    {
        final IDataSet dataSet = mock(IDataSet.class);
        when(dataSet.getTableNames()).thenReturn(tableNames);
        final IDatabaseConnection connection = mock(IDatabaseConnection.class);
        when(connection.createDataSet()).thenReturn(dataSet);
        return connection;
    }

    private static IDatabaseConnection connectionWithTablesAndJdbcConnection(
            final Connection jdbcConnection, final String... tableNames) throws Exception
    {
        final IDatabaseConnection connection = connectionWithTables(tableNames);
        when(connection.getConnection()).thenReturn(jdbcConnection);
        when(connection.getConfig()).thenReturn(new DatabaseConfig());
        return connection;
    }

    /**
     * A connection whose enumerated tables differ between its first {@code createDataSet()}
     * call and every call after, simulating a table dropped or created between a baseline
     * capture and a later verify - or two calls that simply reach different connections.
     */
    private static IDatabaseConnection connectionWithSequentialTables(
            final String[] firstCallTableNames, final String[] laterCallsTableNames)
            throws Exception
    {
        final IDataSet dataSet = mock(IDataSet.class);
        when(dataSet.getTableNames()).thenReturn(firstCallTableNames, laterCallsTableNames);
        final IDatabaseConnection connection = mock(IDatabaseConnection.class);
        when(connection.createDataSet()).thenReturn(dataSet);
        return connection;
    }

    private static Map<String, Integer> mapOf(final Object... tableNameAndCountPairs)
    {
        final Map<String, Integer> rowCounts = new LinkedHashMap<>();
        for (int i = 0; i < tableNameAndCountPairs.length; i += 2)
        {
            rowCounts.put((String) tableNameAndCountPairs[i],
                    (Integer) tableNameAndCountPairs[i + 1]);
        }
        return rowCounts;
    }
}
