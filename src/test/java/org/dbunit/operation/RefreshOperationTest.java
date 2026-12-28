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
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.anyString;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

import org.dbunit.DatabaseUnitException;
import org.dbunit.database.MockDatabaseConnection;
import org.dbunit.dataset.Column;
import org.dbunit.dataset.DefaultDataSet;
import org.dbunit.dataset.DefaultTable;
import org.dbunit.dataset.DefaultTableMetaData;
import org.dbunit.dataset.IDataSet;
import org.dbunit.dataset.ITableMetaData;
import org.dbunit.dataset.datatype.DataType;
import org.dbunit.dataset.datatype.TypeCastException;
import org.junit.jupiter.api.Test;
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
}
