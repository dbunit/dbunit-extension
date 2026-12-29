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
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.stream.Stream;

import org.dbunit.DatabaseUnitException;
import org.dbunit.database.MockDatabaseConnection;
import org.dbunit.database.statement.PreparedStatementFactory;
import org.dbunit.dataset.Column;
import org.dbunit.dataset.DataSetException;
import org.dbunit.dataset.DefaultDataSet;
import org.dbunit.dataset.DefaultTable;
import org.dbunit.dataset.DefaultTableMetaData;
import org.dbunit.dataset.IDataSet;
import org.dbunit.dataset.ITable;
import org.dbunit.dataset.ITableMetaData;
import org.dbunit.dataset.NoSuchColumnException;
import org.dbunit.dataset.datatype.DataType;
import org.dbunit.dataset.datatype.TypeCastException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Mockito;

/**
 * Unit tests for {@link RefreshOperation} using mock objects.
 *
 * @since 3.4.0
 */
class RefreshOperationTest
{
    @Test
    void testExecute_whenRowProcessingAndStatementCloseBothFail_throwsRowFailureWithCloseSuppressed()
            throws Exception
    {
        final PreparedStatement mockPreparedStatement =
                Mockito.mock(PreparedStatement.class);
        final SQLException rowProcessingFailure =
                new SQLException("row processing boom");
        Mockito.when(mockPreparedStatement.execute())
                .thenThrow(rowProcessingFailure);
        final SQLException closeFailure = new SQLException("close boom");
        Mockito.doThrow(closeFailure).when(mockPreparedStatement).close();

        final Connection mockJdbcConnection = Mockito.mock(Connection.class);
        Mockito.when(mockJdbcConnection.prepareStatement(anyString()))
                .thenReturn(mockPreparedStatement);

        final MockDatabaseConnection connection = new MockDatabaseConnection();
        connection.setupConnection(mockJdbcConnection);
        connection.setExpectedCloseCalls(0);

        final Column[] columns = {new Column("ID", DataType.INTEGER),
                new Column("NAME", DataType.VARCHAR)};
        final String[] primaryKeys = {"ID"};
        final ITableMetaData metaData =
                new DefaultTableMetaData("MY_TABLE", columns, primaryKeys);
        final DefaultTable table = new DefaultTable(metaData);
        table.addRow(new Object[] {1, "a"});
        final IDataSet dataSet = new DefaultDataSet(table);
        // getOperationMetaData() cross-checks columns against the
        // connection's own view of the table
        connection.setupDataSet(table);

        final Throwable thrown = catchThrowable(
                () -> DatabaseOperation.REFRESH.execute(connection, dataSet));

        assertThat(thrown)
                .as("The row-processing failure must propagate, not the"
                        + " statement-close failure that happens while"
                        + " cleaning up after it.")
                .isInstanceOf(DatabaseUnitException.class)
                .hasCause(rowProcessingFailure);
        assertThat(thrown.getSuppressed())
                .as("The close failure must be attached as suppressed"
                        + " instead of being lost.")
                .containsExactly(closeFailure);
    }

    @Test
    void testExecute_whenBothStatementClosesFail_throwsTheFirstWithTheSecondSuppressed()
            throws Exception
    {
        // the update matches no row, so the insert runs too
        final PreparedStatement mockPreparedStatement =
                Mockito.mock(PreparedStatement.class);
        final SQLException updateCloseFailure =
                new SQLException("The update statement failed to close.");
        final SQLException insertCloseFailure =
                new SQLException("The insert statement failed to close.");
        Mockito.doThrow(updateCloseFailure).doThrow(insertCloseFailure)
                .when(mockPreparedStatement).close();

        final Throwable thrown = executeRefreshOfANewRow(mockPreparedStatement);

        Mockito.verify(mockPreparedStatement, Mockito.times(2)).close();
        assertThat(thrown)
                .as("The first close failure must be the one thrown.")
                .isSameAs(updateCloseFailure);
        assertThat(updateCloseFailure.getSuppressed())
                .as("The second close failure must be attached as suppressed"
                        + " instead of being lost.")
                .containsExactly(insertCloseFailure);
    }

    @Test
    void testExecute_whenBothStatementClosesThrowTheSameFailure_throwsItUnchanged()
            throws Exception
    {
        // the update matches no row, so the insert runs too, and both statements
        // throw the connection's stored failure when they close
        final PreparedStatement mockPreparedStatement =
                Mockito.mock(PreparedStatement.class);
        final SQLException closeFailure =
                new SQLException("The connection is broken.");
        Mockito.doThrow(closeFailure).when(mockPreparedStatement).close();

        final Throwable thrown = executeRefreshOfANewRow(mockPreparedStatement);

        Mockito.verify(mockPreparedStatement, Mockito.times(2)).close();
        assertThat(thrown)
                .as("A failure that both statements throw when they close must be"
                        + " thrown as it is, not replaced by the IllegalArgumentException"
                        + " that adding a throwable to its own suppressed ones throws.")
                .isSameAs(closeFailure);
        assertThat(closeFailure.getSuppressed())
                .as("A failure is not suppressed by itself.")
                .isEmpty();
    }

    /**
     * Refreshes one ACCOUNT row on a connection whose statements are the
     * given one, which reports no updated row, so the insert runs too.
     */
    private static Throwable executeRefreshOfANewRow(
            final PreparedStatement preparedStatement) throws Exception
    {
        final Connection mockJdbcConnection = Mockito.mock(Connection.class);
        Mockito.when(mockJdbcConnection.prepareStatement(anyString()))
                .thenReturn(preparedStatement);

        final MockDatabaseConnection connection = new MockDatabaseConnection();
        connection.setupConnection(mockJdbcConnection);
        connection.setExpectedCloseCalls(0);

        final Column[] columns = {new Column("ID", DataType.INTEGER),
                new Column("NAME", DataType.VARCHAR)};
        final String[] primaryKeys = {"ID"};
        final ITableMetaData metaData =
                new DefaultTableMetaData("ACCOUNT", columns, primaryKeys);
        final DefaultTable table = new DefaultTable(metaData);
        table.addRow(new Object[] {1, "a"});
        final IDataSet dataSet = new DefaultDataSet(table);
        connection.setupDataSet(table);

        return catchThrowable(
                () -> DatabaseOperation.REFRESH.execute(connection, dataSet));
    }

    @Test
    void testExecute_withValueThatTheColumnRefuses_namesTheTableTheColumnAndTheReason()
            throws Exception
    {
        final Column[] columns = {new Column("ID", DataType.INTEGER),
                new Column("QUANTITY", DataType.INTEGER)};
        final Object[][] rows = {{2, 1}, {1, "1.9"}};

        assertRefusal(columns, rows, "QUANTITY", 1);
    }

    @Test
    void testExecute_withKeyThatTheColumnRefusesAndOnlyKeyColumns_namesTheTableTheColumnAndTheReason()
            throws Exception
    {
        final Column[] columns = {new Column("ID", DataType.INTEGER)};
        final Object[][] rows = {{2}, {"1.9"}};

        assertRefusal(columns, rows, "ID", 1);
    }

    private void assertRefusal(final Column[] columns, final Object[][] rows,
            final String columnName, final int refusedRow) throws Exception
    {
        final PreparedStatement jdbcStatement = Mockito.mock(PreparedStatement.class);
        Mockito.when(jdbcStatement.executeQuery()).thenReturn(Mockito.mock(ResultSet.class));
        final Connection jdbcConnection = Mockito.mock(Connection.class);
        Mockito.when(jdbcConnection.prepareStatement(anyString())).thenReturn(jdbcStatement);
        final MockDatabaseConnection connection = new MockDatabaseConnection();
        connection.setupConnection(jdbcConnection);
        final String[] primaryKeys = {"ID"};
        final ITableMetaData metaData =
                new DefaultTableMetaData("ACCOUNT", columns, primaryKeys);
        final DefaultTable table = new DefaultTable(metaData);
        for (final Object[] row : rows)
        {
            table.addRow(row);
        }
        final IDataSet dataSet = new DefaultDataSet(table);
        connection.setupDataSet(table);

        final Throwable thrown = catchThrowable(
                () -> DatabaseOperation.REFRESH.execute(connection, dataSet));

        final String reason = "Unable to typecast value <1.9> of type <java.lang.String> to"
                + " INTEGER: the value has a fraction";
        assertThat(thrown).as("The error must name the table, the column, the row, and the reason.")
                .isInstanceOf(TypeCastException.class)
                .hasMessage("Error casting value for table 'ACCOUNT' and column '" + columnName
                        + "' (row=" + refusedRow + "): " + reason)
                .cause().hasMessage(reason);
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

        assertThatThrownBy(() -> new RefreshOperation().execute(connection, dataSet))
                .as("The operation must not insert a row that it cannot find.")
                .isInstanceOf(DataSetException.class)
                .hasMessage("Could not find the row in the database, as the dataset has " + found
                        + " for its primary key (table=ACCOUNT, row=1, col=ID). Give the row its key,"
                        + " or use INSERT for a key that the database generates.");
    }

    @Test
    void testExecute_withBlankKeyThatTheColumnRefuses_namesTheTableTheColumnAndTheRow() throws Exception
    {
        final Column[] columns =
                {new Column("ID", DataType.BIGINT), new Column("NAME", DataType.VARCHAR)};
        final DefaultTable table = new DefaultTable(
                new DefaultTableMetaData("ACCOUNT", columns, new String[] {"ID"}));
        table.addRow(new Object[] {1L, "Ann"});
        table.addRow(new Object[] {" ", "Bob"});
        final IDataSet dataSet = new DefaultDataSet(table);
        final MockDatabaseConnection connection = makeConnection(dataSet);

        assertThatThrownBy(() -> new RefreshOperation().execute(connection, dataSet))
                .as("The error must name the place, also when the check of the key finds it.")
                .isInstanceOf(TypeCastException.class)
                .hasMessageStartingWith("Error casting value for table 'ACCOUNT' and column 'ID' (row=1): ");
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

        assertThatThrownBy(() -> new RefreshOperation().execute(connection, dataSet))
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

        assertThatCode(() -> new RefreshOperation().execute(connection, dataSet))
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
                () -> new RefreshOperation().execute(connection, new DefaultDataSet(table)))
                        .as("The message must say what the dataset lacks and what to do.")
                        .isInstanceOf(NoSuchColumnException.class)
                        .hasMessage("Could not find the row in the database, as the dataset has no"
                                + " column for its primary key (table=ACCOUNT, row=0, col=ID). "
                                + "Give the row its key, or use INSERT for a key that the database"
                                + " generates.");
    }

    private static Stream<Arguments> keysThatAreNullInTheDatabase()
    {
        return Stream.of(Arguments.of(null, "null"), Arguments.of(ITable.NO_VALUE, "no value"),
                Arguments.of(" ", "a blank text"));
    }

    @Test
    void testExecute_tableHasNoRows_doesNotFail() throws Exception
    {
        final IDataSet dataSet = new DefaultDataSet(new DefaultTable("LOG"), makeAccountTable());
        final MockDatabaseConnection connection = makeConnection(dataSet);

        assertThatCode(() -> new RefreshOperation().execute(connection, dataSet))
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
