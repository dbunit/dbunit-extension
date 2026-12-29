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

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.util.stream.Stream;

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
import org.dbunit.dataset.IDataSet;
import org.dbunit.dataset.ITable;
import org.dbunit.dataset.NoSuchColumnException;
import org.dbunit.dataset.datatype.DataType;
import org.dbunit.dataset.datatype.TypeCastException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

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
    void testExecute_withCompositeTablePartMissingPrimaryKeyColumn_throwsNoSuchColumnException()
            throws Exception
    {
        // A CompositeTable part missing a column is tolerated by InsertOperation
        // (issue #708, an optional data column), but DeleteOperation has no
        // equivalent ignore-mapping: every primary key column is bound directly
        // into the WHERE clause, so a part missing the key itself must still
        // throw rather than silently bind SQL NULL and delete zero rows.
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
        statement.setExpectedExecuteBatchCalls(0);
        statement.setExpectedClearBatchCalls(0);
        statement.setExpectedCloseCalls(1);

        final MockStatementFactory factory = new MockStatementFactory();
        factory.setExpectedCreatePreparedStatementCalls(1);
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
