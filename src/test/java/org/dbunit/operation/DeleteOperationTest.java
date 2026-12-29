/*
 *
 * The DbUnit Database Testing Framework
 * Copyright (C)2002-2004, DbUnit.org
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

package org.dbunit.operation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.AdditionalMatchers.gt;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import java.sql.SQLTimeoutException;
import java.util.stream.Stream;

import org.dbunit.DatabaseUnitException;
import org.dbunit.database.DatabaseConfig;
import org.dbunit.database.MockDatabaseConnection;
import org.dbunit.database.statement.MockBatchStatement;
import org.dbunit.database.statement.MockStatementFactory;
import org.dbunit.database.statement.PreparedStatementFactory;
import org.dbunit.dataset.Column;
import org.dbunit.dataset.CompositeTable;
import org.dbunit.dataset.DataSetException;
import org.dbunit.dataset.DefaultDataSet;
import org.dbunit.dataset.DefaultTable;
import org.dbunit.dataset.DefaultTableMetaData;
import org.dbunit.dataset.ForwardOnlyDataSet;
import org.dbunit.dataset.IDataSet;
import org.dbunit.dataset.ITable;
import org.dbunit.dataset.ITableIterator;
import org.dbunit.dataset.NoSuchColumnException;
import org.dbunit.dataset.datatype.DataType;
import org.dbunit.dataset.datatype.TypeCastException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Unit tests for {@link DeleteOperation} using mock objects.
 *
 * @author Manuel Laflamme
 * @version $Revision$
 * @since Feb 19, 2002
 */
class DeleteOperationTest
{
    @Test
    void testExecute_withKeyThatTheColumnRefusesInTheFirstRow_namesTheRowOfTheDataset() throws Exception
    {
        final Column[] columns = {new Column("ID", DataType.INTEGER)};
        final String[] primaryKeys = {"ID"};
        final DefaultTable table =
                new DefaultTable(new DefaultTableMetaData("ACCOUNT", columns, primaryKeys));
        table.addRow(new Object[] {"1.9"});
        table.addRow(new Object[] {"2"});
        final IDataSet dataSet = new DefaultDataSet(table);

        final Connection jdbcConnection = mock(Connection.class);
        when(jdbcConnection.prepareStatement(anyString())).thenReturn(mock(PreparedStatement.class));
        final MockDatabaseConnection connection = new MockDatabaseConnection();
        connection.setupDataSet(dataSet);
        connection.setupSchema("schema");
        connection.setupConnection(jdbcConnection);
        connection.setupStatementFactory(new PreparedStatementFactory());

        assertThatThrownBy(() -> new DeleteOperation().execute(connection, dataSet))
                .as("The error must count the row from the start of the table, although the delete"
                        + " starts with the last row.")
                .isInstanceOf(TypeCastException.class)
                .hasMessageStartingWith(
                        "Error casting value for table 'ACCOUNT' and column 'ID' (row=0): ");
    }

    @Test
    void testExecute_withMockObjects_deletesRowsWithPrimaryKeyInWhereClause() throws Exception
    {
        final String schemaName = "schema";
        final String tableName1 = "table1";
        final String tableName2 = "table2";
        final String[] expected = {
                "delete from schema.table2 where c2 = 1234 and c1 = 'toto'",
                "delete from schema.table2 where c2 = 123.45 and c1 = 'qwerty'",
                "delete from schema.table1 where c2 = 1234 and c1 = 'toto'",
                "delete from schema.table1 where c2 = 123.45 and c1 = 'qwerty'",};

        final Column[] columns =
                new Column[] {new Column("c1", DataType.VARCHAR),
                        new Column("c2", DataType.NUMERIC),
                        new Column("c3", DataType.BOOLEAN),};
        final String[] primaryKeys = {"c2", "c1"};

        final DefaultTable table1 = new DefaultTable(
                new DefaultTableMetaData(tableName1, columns, primaryKeys));
        table1.addRow(
                new Object[] {"qwerty", Double.valueOf("123.45"), "true"});
        table1.addRow(new Object[] {"toto", "1234", Boolean.FALSE});
        final DefaultTable table2 = new DefaultTable(
                new DefaultTableMetaData(tableName2, columns, primaryKeys));
        table2.addTableRows(table1);
        final IDataSet dataSet = new DefaultDataSet(table1, table2);

        // setup mock objects
        final MockBatchStatement statement = new MockBatchStatement();
        statement.addExpectedBatchStrings(expected);
        statement.setExpectedExecuteBatchCalls(2);
        statement.setExpectedClearBatchCalls(2);
        statement.setExpectedCloseCalls(2);

        final MockStatementFactory factory = new MockStatementFactory();
        factory.setExpectedCreatePreparedStatementCalls(2);
        factory.setupStatement(statement);

        final MockDatabaseConnection connection = new MockDatabaseConnection();
        connection.setupDataSet(dataSet);
        connection.setupSchema(schemaName);
        connection.setupStatementFactory(factory);
        connection.setExpectedCloseCalls(0);

        // execute operation
        new DeleteOperation().execute(connection, dataSet);

        statement.verify();
        factory.verify();
        connection.verify();
    }

    @Test
    void testExecute_withEscapePatternConfigured_columnAndTableNamesEscaped() throws Exception
    {
        final String schemaName = "schema";
        final String tableName = "table";
        final String[] expected = {
                "delete from [schema].[table] where [c2] = 123.45 and [c1] = 'qwerty'",
                "delete from [schema].[table] where [c2] = 1234 and [c1] = 'toto'",};

        final Column[] columns =
                new Column[] {new Column("c1", DataType.VARCHAR),
                        new Column("c2", DataType.NUMERIC),
                        new Column("c3", DataType.BOOLEAN),};
        final String[] primaryKeys = {"c2", "c1"};

        final DefaultTable table = new DefaultTable(
                new DefaultTableMetaData(tableName, columns, primaryKeys));
        table.addRow(new Object[] {"toto", "1234", Boolean.FALSE});
        table.addRow(new Object[] {"qwerty", Double.valueOf("123.45"), "true"});
        final IDataSet dataSet = new DefaultDataSet(table);

        // setup mock objects
        final MockBatchStatement statement = new MockBatchStatement();
        statement.addExpectedBatchStrings(expected);
        statement.setExpectedExecuteBatchCalls(1);
        statement.setExpectedClearBatchCalls(1);
        statement.setExpectedCloseCalls(1);

        final MockStatementFactory factory = new MockStatementFactory();
        factory.setExpectedCreatePreparedStatementCalls(1);
        factory.setupStatement(statement);

        final MockDatabaseConnection connection = new MockDatabaseConnection();
        connection.setupDataSet(dataSet);
        connection.setupSchema(schemaName);
        connection.setupStatementFactory(factory);
        connection.setExpectedCloseCalls(0);

        // execute operation
        connection.getConfig()
                .setProperty(DatabaseConfig.PROPERTY_ESCAPE_PATTERN, "[?]");
        new DeleteOperation().execute(connection, dataSet);

        statement.verify();
        factory.verify();
        connection.verify();
    }

    @Test
    void testExecute_withEmptyTable_noStatementCreated() throws Exception
    {
        final Column[] columns = {new Column("c1", DataType.VARCHAR)};
        final ITable table = new DefaultTable(
                new DefaultTableMetaData("name", columns, columns));
        final IDataSet dataSet = new DefaultDataSet(table);

        // setup mock objects
        final MockStatementFactory factory = new MockStatementFactory();
        factory.setExpectedCreatePreparedStatementCalls(0);

        final MockDatabaseConnection connection = new MockDatabaseConnection();
        connection.setupDataSet(dataSet);
        connection.setupStatementFactory(factory);
        connection.setExpectedCloseCalls(0);

        // execute operation
        new DeleteOperation().execute(connection, dataSet);

        factory.verify();
        connection.verify();
    }

    @Test
    void testExecute_withCompositeTablePartMissingPrimaryKeyColumn_deletesTheOtherPartAndThrowsNoSuchColumnException()
            throws Exception
    {
        // A CompositeTable part missing a column is tolerated by InsertOperation
        // (issue #708, an optional data column), but DeleteOperation has no
        // equivalent ignore-mapping: every primary key column is bound directly
        // into the WHERE clause, so a part missing the key itself must still
        // throw rather than silently bind SQL NULL and delete zero rows. The rows
        // of the other part have their key, so the operation deletes them first.
        final String tableName = "TABLE_1";
        final Column[] columnsWithKey = new Column[] {
                new Column("ID", DataType.INTEGER),
                new Column("NAME", DataType.VARCHAR)};
        final String[] primaryKeys = {"ID"};
        final DefaultTable partWithKey = new DefaultTable(
                new DefaultTableMetaData(tableName, columnsWithKey, primaryKeys));
        partWithKey.addRow(new Object[] {1, "first"});

        final Column[] columnsWithoutKey =
                new Column[] {new Column("NAME", DataType.VARCHAR)};
        final DefaultTable partWithoutKey =
                new DefaultTable(tableName, columnsWithoutKey);
        partWithoutKey.addRow(new Object[] {"second"});

        final CompositeTable combinedTable = new CompositeTable(
                partWithKey.getTableMetaData(),
                new ITable[] {partWithKey, partWithoutKey});
        final IDataSet dataSet = new DefaultDataSet(combinedTable);

        final MockBatchStatement statement = new MockBatchStatement();
        statement.addExpectedBatchString("delete from TABLE_1 where ID = 1");
        statement.setExpectedExecuteBatchCalls(1);
        statement.setExpectedClearBatchCalls(1);
        statement.setExpectedCloseCalls(3);

        final MockStatementFactory factory = new MockStatementFactory();
        factory.setExpectedCreatePreparedStatementCalls(3);
        factory.setupStatement(statement);

        final MockDatabaseConnection connection = new MockDatabaseConnection();
        connection.setupDataSet(dataSet);
        connection.setupStatementFactory(factory);
        connection.setExpectedCloseCalls(0);

        assertThatThrownBy(() -> new DeleteOperation().execute(connection, dataSet))
                .as("a primary key column missing from a CompositeTable part must"
                        + " not be silently treated as not-supplied.")
                .isInstanceOf(NoSuchColumnException.class);

        statement.verify();
        factory.verify();
        connection.verify();
    }

    @ParameterizedTest
    @MethodSource("keysThatAreNullInTheDatabase")
    void testExecute_rowHasNoKey_failsNamingTheRowAndTheKey(final Object key, final String found)
            throws Exception
    {
        final DefaultTable table = makeAccountTable();
        table.addRow(new Object[] {1, "Ann"});
        table.addRow(new Object[] {key, "Bob"});
        final IDataSet dataSet = new DefaultDataSet(table);
        final MockDatabaseConnection connection = makeConnection(dataSet);

        assertThatThrownBy(() -> new DeleteOperation().execute(connection, dataSet))
                .as("The operation must not skip a row that it cannot find.")
                .isInstanceOf(DataSetException.class)
                .hasMessage("Could not find the row in the database, as the dataset has " + found
                        + " for its primary key (table=ACCOUNT, row=1, col=ID). Give the row its key,"
                        + " or remove the row from the dataset. If the table has no other rows to"
                        + " keep, DELETE_ALL removes this row, too.");
    }

    @Test
    void testExecute_rowHasNoKey_deletesTheOtherRowsOfAllTables() throws Exception
    {
        final DefaultTable account = makeAccountTable();
        account.addRow(new Object[] {1, "Ann"});
        account.addRow(new Object[] {2, "Bob"});
        account.addRow(new Object[] {null, "Cid"});
        final IDataSet dataSet = new DefaultDataSet(makeLogTable(), account);
        final MockBatchStatement statement = new MockBatchStatement();
        final MockStatementFactory factory = new MockStatementFactory();
        factory.setupStatement(statement);
        final MockDatabaseConnection connection = makeConnection(dataSet);
        connection.setupStatementFactory(factory);

        assertThatThrownBy(() -> new DeleteOperation().execute(connection, dataSet))
                .as("The operation must still report the row.").isInstanceOf(DataSetException.class);
        assertThat(statement.getCapturedSql())
                .as("A row without a key must not leave the other rows of the dataset behind.")
                .containsExactly("delete from schema.ACCOUNT where ID = 2",
                        "delete from schema.ACCOUNT where ID = 1",
                        "delete from schema.LOG where ID = 7");
    }

    @Test
    void testExecute_dataSetCannotGoBackward_failsWithTheErrorOfTheDataSet() throws Exception
    {
        final IDataSet dataSet = new DefaultDataSet(makeLogTable());
        final MockDatabaseConnection connection = makeConnection(dataSet);

        assertThatThrownBy(
                () -> new DeleteOperation().execute(connection, new ForwardOnlyDataSet(dataSet)))
                        .as("The operation must not hide that it deleted nothing.")
                        .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void testExecute_dataSetCannotGiveATable_deletesTheRowsOfTheOtherTables() throws Exception
    {
        final DefaultTable account = makeAccountTable();
        account.addRow(new Object[] {1, "Ann"});
        final DefaultTable log = makeLogTable();
        final DataSetException failure = new DataSetException("The query of the table failed.");
        final ITableIterator iterator = mock(ITableIterator.class);
        when(iterator.next()).thenReturn(true, true, true, false);
        when(iterator.getTable()).thenReturn(account).thenThrow(failure).thenReturn(log);
        final IDataSet dataSet = mock(IDataSet.class);
        when(dataSet.reverseIterator()).thenReturn(iterator);
        final MockBatchStatement statement = new MockBatchStatement();
        final MockStatementFactory factory = new MockStatementFactory();
        factory.setupStatement(statement);
        final MockDatabaseConnection connection = makeConnection(new DefaultDataSet(log, account));
        connection.setupStatementFactory(factory);

        assertThatThrownBy(() -> new DeleteOperation().execute(connection, dataSet))
                .as("The operation must still report the table.").isSameAs(failure);
        assertThat(statement.getCapturedSql())
                .as("The rows of the table after the one that the dataset cannot give.")
                .containsExactly("delete from schema.ACCOUNT where ID = 1",
                        "delete from schema.LOG where ID = 7");
    }

    @Test
    void testExecute_dataSetFailsAfterARefusedRow_throwsTheRefusalFirst() throws Exception
    {
        final DefaultTable account = makeAccountTable();
        account.addRow(new Object[] {null, "Bob"});
        final RuntimeException failure = new IllegalStateException("The dataset is closed.");
        final ITableIterator iterator = mock(ITableIterator.class);
        when(iterator.next()).thenReturn(true).thenThrow(failure);
        when(iterator.getTable()).thenReturn(account);
        final IDataSet dataSet = mock(IDataSet.class);
        when(dataSet.reverseIterator()).thenReturn(iterator);
        final MockDatabaseConnection connection = makeConnection(new DefaultDataSet(account));

        final Throwable thrown =
                catchThrowable(() -> new DeleteOperation().execute(connection, dataSet));

        assertThat(thrown).as("The first failure must not get lost.")
                .hasMessageContaining("has null for its primary key (table=ACCOUNT, row=0, col=ID)");
        assertThat(thrown.getSuppressed()).as("The later failure must stay visible.")
                .containsExactly(failure);
    }

    @Test
    void testExecute_onlyRowsWithoutKey_executesNoEmptyBatch() throws Exception
    {
        final DefaultTable account = makeAccountTable();
        account.addRow(new Object[] {null, "Bob"});
        final IDataSet dataSet = new DefaultDataSet(account);
        final MockBatchStatement statement = new MockBatchStatement();
        statement.setExpectedExecuteBatchCalls(0);
        statement.setExpectedClearBatchCalls(0);
        statement.setExpectedCloseCalls(2);
        final MockStatementFactory factory = new MockStatementFactory();
        factory.setupStatement(statement);
        final MockDatabaseConnection connection = makeConnection(dataSet);
        connection.setupStatementFactory(factory);

        assertThatThrownBy(() -> new DeleteOperation().execute(connection, dataSet))
                .as("The operation must still report the row.").isInstanceOf(DataSetException.class);
        statement.verify();
    }

    @ParameterizedTest
    @MethodSource("refusalsOfTheDatabase")
    void testExecute_databaseRefusesARow_goesOnAsFarAsItHelps(final SQLException refusal,
            final int expectedExecutions, final String reason) throws Exception
    {
        final DefaultTable account = makeAccountTable();
        account.addRow(new Object[] {1, "Ann"});
        account.addRow(new Object[] {2, "Bob"});
        final IDataSet dataSet = new DefaultDataSet(makeLogTable(), account);
        final PreparedStatement accountStatement = mock(PreparedStatement.class);
        when(accountStatement.execute()).thenThrow(refusal);
        final PreparedStatement logStatement = mock(PreparedStatement.class);
        final Connection jdbcConnection = mock(Connection.class);
        when(jdbcConnection.isValid(gt(0))).thenReturn(true);
        when(jdbcConnection.getAutoCommit()).thenReturn(true);
        when(jdbcConnection.prepareStatement("delete from schema.ACCOUNT where ID = ?"))
                .thenReturn(accountStatement);
        when(jdbcConnection.prepareStatement("delete from schema.LOG where ID = ?"))
                .thenReturn(logStatement);
        final MockDatabaseConnection connection = makeConnection(dataSet);
        connection.setupConnection(jdbcConnection);

        assertThatThrownBy(() -> new DeleteOperation().execute(connection, dataSet))
                .as("The operation must report the refusal.")
                .isInstanceOf(DatabaseUnitException.class).hasCause(refusal)
                .hasNoSuppressedExceptions();
        verify(accountStatement, times(expectedExecutions).description(reason)).execute();
        verify(logStatement, times(1).description("The next table can still work.")).execute();
    }

    private static Stream<Arguments> refusalsOfTheDatabase()
    {
        final SQLException refusalInABatch = new SQLException("The batch failed.", "XJ208");
        refusalInABatch.setNextException(new SQLException("A row refers to this row.", "23503"));
        final SQLException timeoutInABatch = new SQLException("The batch failed.", "72000",
                new SQLTimeoutException("Canceled.", "72000", new Exception("ORA-01013")));
        final SQLException refusalThenLostConnection =
                new SQLException("A row refers to this row.", "23503");
        refusalThenLostConnection.setNextException(new SQLException("Lost.", "08006"));
        final String triesEachRow = "The rows together, then each of the two rows.";
        final String triesNoOtherRow = "Each other row would only fail or wait again.";
        return Stream.of(
                Arguments.of(new SQLException("A row refers to this row.", "23503"), 3, triesEachRow),
                Arguments.of(refusalInABatch, 3, triesEachRow),
                Arguments.of(new SQLException("No uuid.", "22P02"), 3, triesEachRow),
                Arguments.of(new SQLException("A trigger refuses it.", "45000"), 3, triesEachRow),
                Arguments.of(new SQLException("A trigger refuses it.", "P0001"), 3, triesEachRow),
                Arguments.of(new SQLException("A trigger refuses it.", "72000"), 3, triesEachRow),
                Arguments.of(new SQLTimeoutException("Canceled.", "72000"), 1, triesNoOtherRow),
                Arguments.of(timeoutInABatch, 1, triesNoOtherRow),
                Arguments.of(refusalThenLostConnection, 1, triesNoOtherRow),
                Arguments.of(new SQLException("Lock timeout.", "HYT00"), 1, triesNoOtherRow),
                Arguments.of(new SQLException("A trigger cannot reach its server.", "08001"), 1,
                        triesNoOtherRow),
                Arguments.of(new SQLException("The server of a trigger is read-only.", "25006"), 1,
                        triesNoOtherRow),
                Arguments.of(new SQLException("The transaction of a trigger is aborted.", "25P02"),
                        1, triesNoOtherRow),
                Arguments.of(new SQLException("No SQL state."), 1, triesNoOtherRow));
    }

    @ParameterizedTest
    @ValueSource(strings = {"08003", "25P02"})
    void testExecute_connectionOrTransactionIsGone_triesNoFurtherTable(final String sqlState)
            throws Exception
    {
        final DefaultTable account = makeAccountTable();
        account.addRow(new Object[] {1, "Ann"});
        final IDataSet dataSet = new DefaultDataSet(makeLogTable(), account);
        final PreparedStatement accountStatement = mock(PreparedStatement.class);
        when(accountStatement.execute()).thenThrow(new SQLException("Gone.", sqlState));
        final PreparedStatement logStatement = mock(PreparedStatement.class);
        final Connection jdbcConnection = mock(Connection.class);
        when(jdbcConnection.prepareStatement("delete from schema.ACCOUNT where ID = ?"))
                .thenReturn(accountStatement);
        when(jdbcConnection.prepareStatement("delete from schema.LOG where ID = ?"))
                .thenReturn(logStatement);
        final MockDatabaseConnection connection = makeConnection(dataSet);
        connection.setupConnection(jdbcConnection);

        assertThatThrownBy(() -> new DeleteOperation().execute(connection, dataSet))
                .as("The operation must report the failure once.")
                .isInstanceOf(DatabaseUnitException.class).hasNoSuppressedExceptions();
        verify(logStatement, times(0).description("No further statement can work.")).execute();
    }

    @Test
    void testExecute_connectionIsClosedWithoutAKnownState_triesNoFurtherTable() throws Exception
    {
        final Connection jdbcConnection = mock(Connection.class);
        when(jdbcConnection.isClosed()).thenReturn(true);

        assertTriesOnlyTheFirstTable(jdbcConnection);
    }

    @Test
    void testExecute_connectionCannotTellWhetherItIsClosed_triesNoFurtherTable() throws Exception
    {
        final Connection jdbcConnection = mock(Connection.class);
        when(jdbcConnection.isClosed()).thenThrow(new SQLException("Gone."));

        assertTriesOnlyTheFirstTable(jdbcConnection);
    }

    @ParameterizedTest
    @MethodSource("answersOfADriverThatCannotValidate")
    void testExecute_driverCannotValidateTheConnection_goesOnWithTheNextTable(
            final Throwable answer) throws Exception
    {
        final Connection jdbcConnection = mock(Connection.class);
        when(jdbcConnection.isValid(anyInt())).thenThrow(answer);

        assertGoesOnWithTheNextTable(jdbcConnection,
                new SQLException("The database does not exist.", "08004"));
    }

    private static Stream<Throwable> answersOfADriverThatCannotValidate()
    {
        return Stream.of(new AbstractMethodError(),
                new SQLFeatureNotSupportedException("Not yet implemented.", "0A000"),
                new SQLException("Not yet implemented.", "0A000"));
    }

    @Test
    void testExecute_serverOfATriggerIsReadOnlyInATransaction_goesOnWithTheNextTable()
            throws Exception
    {
        final Connection jdbcConnection = mock(Connection.class);
        when(jdbcConnection.getAutoCommit()).thenReturn(false);

        assertGoesOnWithTheNextTable(jdbcConnection,
                new SQLException("The server of a trigger is read-only.", "25006"));
    }

    private void assertGoesOnWithTheNextTable(final Connection jdbcConnection,
            final SQLException failure) throws Exception
    {
        final DefaultTable account = makeAccountTable();
        account.addRow(new Object[] {1, "Ann"});
        final IDataSet dataSet = new DefaultDataSet(makeLogTable(), account);
        final PreparedStatement accountStatement = mock(PreparedStatement.class);
        when(accountStatement.execute()).thenThrow(failure);
        final PreparedStatement logStatement = mock(PreparedStatement.class);
        when(jdbcConnection.prepareStatement("delete from schema.ACCOUNT where ID = ?"))
                .thenReturn(accountStatement);
        when(jdbcConnection.prepareStatement("delete from schema.LOG where ID = ?"))
                .thenReturn(logStatement);
        final MockDatabaseConnection connection = makeConnection(dataSet);
        connection.setupConnection(jdbcConnection);

        assertThatThrownBy(() -> new DeleteOperation().execute(connection, dataSet))
                .as("The operation must report the failure of the table.")
                .isInstanceOf(DatabaseUnitException.class).hasCause(failure)
                .hasNoSuppressedExceptions();
        verify(logStatement, times(1).description("The next table can still work.")).execute();
    }

    private void assertTriesOnlyTheFirstTable(final Connection jdbcConnection) throws Exception
    {
        final DefaultTable account = makeAccountTable();
        account.addRow(new Object[] {1, "Ann"});
        final IDataSet dataSet = new DefaultDataSet(makeLogTable(), account);
        when(jdbcConnection.prepareStatement(anyString())).thenThrow(new SQLException("Failed."));
        final MockDatabaseConnection connection = makeConnection(dataSet);
        connection.setupConnection(jdbcConnection);

        assertThatThrownBy(() -> new DeleteOperation().execute(connection, dataSet))
                .as("The operation must report the failure once.")
                .isInstanceOf(DatabaseUnitException.class).hasNoSuppressedExceptions();
        verify(jdbcConnection, times(1).description("No further statement can work."))
                .prepareStatement(anyString());
    }

    @Test
    void testExecute_twoTablesThrowTheSameFailure_failsWithIt() throws Exception
    {
        final DefaultTable account = makeAccountTable();
        account.addRow(new Object[] {1, "Ann"});
        final IDataSet dataSet = new DefaultDataSet(makeLogTable(), account);
        final SQLException stored = new SQLException("The stored failure of the connection.");
        final PreparedStatement statement = mock(PreparedStatement.class);
        doThrow(stored).when(statement).close();
        final Connection jdbcConnection = mock(Connection.class);
        when(jdbcConnection.prepareStatement(anyString())).thenReturn(statement);
        final MockDatabaseConnection connection = makeConnection(dataSet);
        connection.setupConnection(jdbcConnection);

        assertThatThrownBy(() -> new DeleteOperation().execute(connection, dataSet))
                .as("An exception cannot suppress itself.").isSameAs(stored)
                .hasNoSuppressedExceptions();
    }

    @Test
    void testExecute_refusalAbortsTheTransaction_triesNoFurtherRowOfTheTable() throws Exception
    {
        final DefaultTable account = makeAccountTable();
        account.addRow(new Object[] {1, "Ann"});
        account.addRow(new Object[] {2, "Bob"});
        account.addRow(new Object[] {3, "Cid"});
        final IDataSet dataSet = new DefaultDataSet(account);
        final SQLException refusal = new SQLException("A row refers to this row.", "23503");
        final SQLException aborted =
                new SQLException("The transaction is aborted.", "25P02", refusal);
        final PreparedStatement statement = mock(PreparedStatement.class);
        when(statement.execute()).thenThrow(refusal, aborted);
        final Connection jdbcConnection = mock(Connection.class);
        when(jdbcConnection.prepareStatement("delete from schema.ACCOUNT where ID = ?"))
                .thenReturn(statement);
        final MockDatabaseConnection connection = makeConnection(dataSet);
        connection.setupConnection(jdbcConnection);

        final Throwable thrown =
                catchThrowable(() -> new DeleteOperation().execute(connection, dataSet));

        assertThat(thrown).as("The refusal is the reason of the aborted transaction.")
                .hasCause(refusal);
        assertThat(thrown.getSuppressed()).as("The aborted transaction must stay visible.")
                .hasSize(1);
        assertThat(thrown.getSuppressed()[0]).as("The later failure.").hasCause(aborted);
        verify(statement, times(2).description(
                "PostgreSQL names the refusal as the cause of each failure in the transaction."))
                        .execute();
    }

    @Test
    void testExecute_rowHasNoKeyAndALaterTableFails_failsForTheRowWithTheOtherFailureSuppressed()
            throws Exception
    {
        final DefaultTable account = makeAccountTable();
        account.addRow(new Object[] {null, "Bob"});
        final IDataSet dataSet = new DefaultDataSet(makeLogTable(), account);
        final SQLException refusal = new SQLException("A row of ACCOUNT refers to this row.");
        final Connection jdbcConnection = mock(Connection.class);
        when(jdbcConnection.prepareStatement("delete from schema.ACCOUNT where ID = ?"))
                .thenReturn(mock(PreparedStatement.class));
        when(jdbcConnection.prepareStatement("delete from schema.LOG where ID = ?"))
                .thenThrow(refusal);
        final MockDatabaseConnection connection = makeConnection(dataSet);
        connection.setupConnection(jdbcConnection);

        final Throwable thrown =
                catchThrowable(() -> new DeleteOperation().execute(connection, dataSet));

        assertThat(thrown).as("The row without a key can be the reason of the later failure.")
                .hasMessageContaining("has null for its primary key (table=ACCOUNT, row=0, col=ID)");
        assertThat(thrown.getSuppressed()).as("The later failure must stay visible.").hasSize(1);
        assertThat(thrown.getSuppressed()[0]).as("The later failure.").hasCause(refusal);
    }

    @Test
    void testExecute_laterPartOfACompositeKeyIsNull_failsNamingTheColumn() throws Exception
    {
        final Column[] columns = {new Column("ID", DataType.INTEGER),
                new Column("REGION", DataType.INTEGER), new Column("NAME", DataType.VARCHAR)};
        final DefaultTable table = new DefaultTable(new DefaultTableMetaData("ACCOUNT", columns,
                new String[] {"ID", "REGION"}));
        table.addRow(new Object[] {1, null, "Ann"});
        final IDataSet dataSet = new DefaultDataSet(table);
        final MockDatabaseConnection connection = makeConnection(dataSet);

        assertThatThrownBy(() -> new DeleteOperation().execute(connection, dataSet))
                .as("SQL finds no row when one part of the key is null.")
                .isInstanceOf(DataSetException.class)
                .hasMessageContaining("has null for its primary key (table=ACCOUNT, row=0, col=REGION)");
    }

    @Test
    void testExecute_keyIsABlankTextInATextColumn_doesNotFail() throws Exception
    {
        final Column[] columns =
                {new Column("ID", DataType.VARCHAR), new Column("NAME", DataType.VARCHAR)};
        final DefaultTable table = new DefaultTable(
                new DefaultTableMetaData("ACCOUNT", columns, new String[] {"ID"}));
        table.addRow(new Object[] {" ", "Ann"});
        final IDataSet dataSet = new DefaultDataSet(table);
        final MockDatabaseConnection connection = makeConnection(dataSet);

        assertThatCode(() -> new DeleteOperation().execute(connection, dataSet))
                .as("A blank text is a key like any other in a text column.")
                .doesNotThrowAnyException();
    }

    @Test
    void testExecute_tableHasNoKeyColumn_failsNamingTheRowAndTheKey() throws Exception
    {
        final Column[] columns = {new Column("NAME", DataType.VARCHAR)};
        final DefaultTable table = new DefaultTable("ACCOUNT", columns);
        table.addRow(new Object[] {"Ann"});
        final MockDatabaseConnection connection =
                makeConnection(new DefaultDataSet(makeAccountTable()));

        assertThatThrownBy(
                () -> new DeleteOperation().execute(connection, new DefaultDataSet(table)))
                        .as("The message must say what the dataset lacks and what to do.")
                        .isInstanceOf(NoSuchColumnException.class)
                        .hasMessage("Could not find the row in the database, as the dataset has no"
                                + " column for its primary key (table=ACCOUNT, row=0, col=ID). "
                                + "Give the row its key, or remove the row from the dataset."
                                + " If the table has no other rows to keep, DELETE_ALL removes this"
                                + " row, too.");
    }

    private static Stream<Arguments> keysThatAreNullInTheDatabase()
    {
        return Stream.of(Arguments.of(null, "null"), Arguments.of(ITable.NO_VALUE, "no value"),
                Arguments.of(" ", "a blank text"), Arguments.of("", "a blank text"));
    }

    @Test
    void testExecute_tableHasNoRows_doesNotFail() throws Exception
    {
        final IDataSet dataSet = new DefaultDataSet(new DefaultTable("LOG"), makeAccountTable());
        final MockDatabaseConnection connection = makeConnection(dataSet);

        assertThatCode(() -> new DeleteOperation().execute(connection, dataSet))
                .as("A table without rows has no row to find.").doesNotThrowAnyException();
    }

    private static DefaultTable makeLogTable() throws DataSetException
    {
        final Column[] columns = {new Column("ID", DataType.INTEGER)};
        final DefaultTable table = new DefaultTable(
                new DefaultTableMetaData("LOG", columns, new String[] {"ID"}));
        table.addRow(new Object[] {7});
        return table;
    }

    private static DefaultTable makeAccountTable()
    {
        final Column[] columns =
                {new Column("ID", DataType.INTEGER), new Column("NAME", DataType.VARCHAR)};
        return new DefaultTable(new DefaultTableMetaData("ACCOUNT", columns, new String[] {"ID"}));
    }

    private static MockDatabaseConnection makeConnection(final IDataSet dataSet) throws Exception
    {
        final Connection jdbcConnection = mock(Connection.class);
        when(jdbcConnection.prepareStatement(anyString())).thenReturn(mock(PreparedStatement.class));
        final MockDatabaseConnection connection = new MockDatabaseConnection();
        connection.setupDataSet(dataSet);
        connection.setupSchema("schema");
        connection.setupConnection(jdbcConnection);
        connection.setupStatementFactory(new PreparedStatementFactory());
        return connection;
    }
}
