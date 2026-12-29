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
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.util.Collections;
import java.util.List;
import java.util.stream.Stream;

import org.dbunit.database.DatabaseConfig;
import org.dbunit.database.MockDatabaseConnection;
import org.dbunit.database.statement.MockBatchStatement;
import org.dbunit.database.statement.MockStatementFactory;
import org.dbunit.database.statement.PreparedStatementFactory;
import org.dbunit.dataset.Column;
import org.dbunit.dataset.DataSetException;
import org.dbunit.dataset.DefaultDataSet;
import org.dbunit.dataset.DefaultTable;
import org.dbunit.dataset.DefaultTableMetaData;
import org.dbunit.dataset.IDataSet;
import org.dbunit.dataset.ITable;
import org.dbunit.dataset.NoSuchColumnException;
import org.dbunit.dataset.datatype.DataType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.slf4j.LoggerFactory;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

/**
 * Unit tests for {@link UpdateOperation} using mock objects.
 *
 * @author Manuel Laflamme
 * @version $Revision$
 * @since Feb 19, 2002
 */
class UpdateOperationTest
{
    @Test
    void testExecute_withMockObjects_updatesColumnsWithPrimaryKeyInWhereClause() throws Exception
    {
        final String schemaName = "schema";
        final String tableName = "table";
        final String[] expected = {
                "update schema.table set c2 = 1234, c3 = 'false' where c4 = 0 and c1 = 'toto'",
                "update schema.table set c2 = 123.45, c3 = NULL where c4 = 0 and c1 = 'qwerty'",};

        final Column[] columns =
                new Column[] {new Column("c1", DataType.VARCHAR),
                        new Column("c2", DataType.NUMERIC),
                        new Column("c3", DataType.VARCHAR),
                        new Column("c4", DataType.NUMERIC),};
        final String[] primaryKeys = {"c4", "c1"};
        final DefaultTable table = new DefaultTable(
                new DefaultTableMetaData(tableName, columns, primaryKeys));
        table.addRow(new Object[] {"toto", "1234", "false", "0"});
        table.addRow(new Object[] {"qwerty", new Double("123.45"), null, "0"});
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
        new UpdateOperation().execute(connection, dataSet);

        statement.verify();
        factory.verify();
        connection.verify();
    }

    @Test
    void testExecute_withBlanksDisabledAndEmptyStringValue_throwsIllegalArgumentException() throws Exception
    {
        final String schemaName = "schema";
        final String tableName = "table";

        final Column[] columns =
                new Column[] {new Column("c3", DataType.VARCHAR),
                        new Column("c4", DataType.NUMERIC),};
        final String[] primaryKeys = {"c4"};
        final DefaultTable table = new DefaultTable(
                new DefaultTableMetaData(tableName, columns, primaryKeys));
        table.addRow(new Object[] {"", "1"});
        final IDataSet dataSet = new DefaultDataSet(table);

        // setup mock objects
        final MockBatchStatement statement = new MockBatchStatement();
        statement.setExpectedExecuteBatchCalls(0);
        statement.setExpectedClearBatchCalls(0);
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
                .setFeature(DatabaseConfig.FEATURE_ALLOW_EMPTY_FIELDS, false);
        assertThrows(IllegalArgumentException.class,
                () -> new UpdateOperation().execute(connection, dataSet),
                "Update should not succedd");
        statement.verify();
        factory.verify();
        connection.verify();
    }

    @Test
    void testExecute_withBlanksDisabledAndNonEmptyValues_updatesSuccessfully() throws Exception
    {
        final String schemaName = "schema";
        final String tableName = "table";
        final String[] expected = {
                String.format("update %s.%s set c3 = 'not-empty' where c4 = 1",
                        schemaName, tableName),
                String.format("update %s.%s set c3 = NULL where c4 = 2",
                        schemaName, tableName)};

        final Column[] columns =
                new Column[] {new Column("c3", DataType.VARCHAR),
                        new Column("c4", DataType.NUMERIC),};
        final String[] primaryKeys = {"c4"};
        final DefaultTable table = new DefaultTable(
                new DefaultTableMetaData(tableName, columns, primaryKeys));
        table.addRow(new Object[] {"not-empty", "1"});
        table.addRow(new Object[] {null, "2"});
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
                .setFeature(DatabaseConfig.FEATURE_ALLOW_EMPTY_FIELDS, false);
        new UpdateOperation().execute(connection, dataSet);

        statement.verify();
        factory.verify();
        connection.verify();
    }

    @Test
    void testExecute_withBlanksAllowed_includesEmptyStringInUpdate() throws Exception
    {
        final String schemaName = "schema";
        final String tableName = "table";
        final String[] expected = {
                String.format("update %s.%s set c3 = 'not-empty' where c4 = 1",
                        schemaName, tableName),
                String.format("update %s.%s set c3 = NULL where c4 = 2",
                        schemaName, tableName),
                String.format("update %s.%s set c3 = '' where c4 = 3",
                        schemaName, tableName),};

        final Column[] columns =
                new Column[] {new Column("c3", DataType.VARCHAR),
                        new Column("c4", DataType.NUMERIC),};
        final String[] primaryKeys = {"c4"};
        final DefaultTable table = new DefaultTable(
                new DefaultTableMetaData(tableName, columns, primaryKeys));
        table.addRow(new Object[] {"not-empty", "1"});
        table.addRow(new Object[] {null, "2"});
        table.addRow(new Object[] {"", "3"});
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
                .setFeature(DatabaseConfig.FEATURE_ALLOW_EMPTY_FIELDS, true);
        new UpdateOperation().execute(connection, dataSet);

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
                "update [schema].[table] set [c2] = 1234, [c3] = 'false' where [c4] = 0 and [c1] = 'toto'",
                "update [schema].[table] set [c2] = 123.45, [c3] = NULL where [c4] = 0 and [c1] = 'qwerty'",};

        final Column[] columns =
                new Column[] {new Column("c1", DataType.VARCHAR),
                        new Column("c2", DataType.NUMERIC),
                        new Column("c3", DataType.VARCHAR),
                        new Column("c4", DataType.NUMERIC),};
        final String[] primaryKeys = {"c4", "c1"};
        final DefaultTable table = new DefaultTable(
                new DefaultTableMetaData(tableName, columns, primaryKeys));
        table.addRow(new Object[] {"toto", "1234", "false", "0"});
        table.addRow(new Object[] {"qwerty", new Double("123.45"), null, "0"});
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
        new UpdateOperation().execute(connection, dataSet);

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
        new UpdateOperation().execute(connection, dataSet);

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

        assertThatThrownBy(() -> new UpdateOperation().execute(connection, dataSet))
                .as("The operation must not skip a row that it cannot find.")
                .isInstanceOf(DataSetException.class)
                .hasMessage("Could not find the row in the database, as the dataset has " + found
                        + " for its primary key (table=ACCOUNT, row=1, col=ID). Give the row its key,"
                        + " or remove the row from the dataset.");
    }

    @ParameterizedTest
    @MethodSource("changedRowCounts")
    void testExecute_databaseChangesRows_logsAWarningOnlyForFewerRowsThanTheDataset(
            final int countOfFirstRow, final int countOfSecondRow, final List<String> expected)
            throws Exception
    {
        final DefaultTable table = makeAccountTable();
        table.addRow(new Object[] {1, "Ann"});
        table.addRow(new Object[] {5, "Bob"});
        final IDataSet dataSet = new DefaultDataSet(table);
        final PreparedStatement statement = mock(PreparedStatement.class);
        when(statement.getUpdateCount()).thenReturn(countOfFirstRow, countOfSecondRow);
        final Connection jdbcConnection = mock(Connection.class);
        when(jdbcConnection.prepareStatement(anyString())).thenReturn(statement);
        final MockDatabaseConnection connection = makeConnection(dataSet);
        connection.setupConnection(jdbcConnection);
        final Logger logger = (Logger) LoggerFactory.getLogger(UpdateOperation.class);
        final ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try
        {
            new UpdateOperation().execute(connection, dataSet);
        } finally
        {
            logger.detachAppender(appender);
        }

        assertThat(appender.list).as("The warnings of the operation.")
                .filteredOn(event -> event.getLevel() == Level.WARN)
                .extracting(ILoggingEvent::getFormattedMessage).isEqualTo(expected);
    }

    private static Stream<Arguments> changedRowCounts()
    {
        final String warning = "UPDATE changed fewer rows in the database than the dataset has"
                + " (table=ACCOUNT, rows in the dataset=2, changed rows=%d). It changes nothing for a"
                + " row whose primary key the database does not have. Check the keys, or use REFRESH"
                + " to insert the missing rows.";
        final List<String> noWarning = Collections.emptyList();
        final int notReported = -1;
        return Stream.of(
                Arguments.of(1, 0, Collections.singletonList(String.format(warning, 1))),
                Arguments.of(0, 0, Collections.singletonList(String.format(warning, 0))),
                Arguments.of(1, 1, noWarning), Arguments.of(2, 1, noWarning),
                Arguments.of(notReported, notReported, noWarning));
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

        assertThatThrownBy(() -> new UpdateOperation().execute(connection, dataSet))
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

        assertThatCode(() -> new UpdateOperation().execute(connection, dataSet))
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
                () -> new UpdateOperation().execute(connection, new DefaultDataSet(table)))
                        .as("The message must say what the dataset lacks and what to do.")
                        .isInstanceOf(NoSuchColumnException.class)
                        .hasMessage("Could not find the row in the database, as the dataset has no"
                                + " column for its primary key (table=ACCOUNT, row=0, col=ID). "
                                + "Give the row its key, or remove the row from the dataset.");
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

        assertThatCode(() -> new UpdateOperation().execute(connection, dataSet))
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
