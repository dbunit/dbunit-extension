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
package org.dbunit.operation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

import org.dbunit.DatabaseEnvironment;
import org.dbunit.database.DatabaseConfig;
import org.dbunit.database.IDatabaseConnection;
import org.dbunit.dataset.Column;
import org.dbunit.dataset.DataSetException;
import org.dbunit.dataset.DefaultDataSet;
import org.dbunit.dataset.DefaultTable;
import org.dbunit.dataset.ITable;
import org.dbunit.dataset.NoPrimaryKeyException;
import org.dbunit.dataset.NoSuchTableException;
import org.dbunit.dataset.datatype.DataType;
import org.dbunit.dataset.datatype.TypeCastException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Integration tests for what {@link DeleteOperation} leaves behind when it fails, with the foreign
 * keys and the errors of the database of the active Maven profile.
 *
 * @since 3.7.0
 */
class DeleteOperationFailureIT
{
    private static final String LOG = "DELETE_FAILURE_LOG";
    private static final String CUSTOMER = "DELETE_FAILURE_CUSTOMER";
    private static final String ACCOUNT = "DELETE_FAILURE_ACCOUNT";
    private static final String NOTE = "DELETE_FAILURE_NOTE";

    private IDatabaseConnection connection;

    @BeforeEach
    void setUp() throws Exception
    {
        // An earlier test class can leave a connection that remembers the tables of that time.
        final DatabaseEnvironment environment = DatabaseEnvironment.getInstance();
        environment.getConnection().close();
        connection = environment.getConnection();
        dropTablesQuietly();
        execute("CREATE TABLE " + LOG + " (ID INTEGER NOT NULL PRIMARY KEY)");
        execute("CREATE TABLE " + CUSTOMER + " (ID INTEGER NOT NULL PRIMARY KEY)");
        execute("CREATE TABLE " + ACCOUNT + " (ID INTEGER NOT NULL PRIMARY KEY, CUSTOMER_ID INTEGER,"
                + " FOREIGN KEY (CUSTOMER_ID) REFERENCES " + CUSTOMER + " (ID))");
        execute("CREATE TABLE " + NOTE + " (ID INTEGER)");
        execute("INSERT INTO " + LOG + " VALUES (7)");
        execute("INSERT INTO " + CUSTOMER + " VALUES (1)");
        execute("INSERT INTO " + CUSTOMER + " VALUES (2)");
        execute("INSERT INTO " + CUSTOMER + " VALUES (3)");
        execute("INSERT INTO " + ACCOUNT + " VALUES (1, 1)");
        execute("INSERT INTO " + ACCOUNT + " VALUES (2, 3)");
    }

    @AfterEach
    void tearDown() throws Exception
    {
        if (connection != null)
        {
            connection.getConfig().setFeature(DatabaseConfig.FEATURE_BATCHED_STATEMENTS, false);
            dropTablesQuietly();
            connection.close();
            connection = null;
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void testExecute_rowWithoutKeyBlocksARowOfAnotherTable_deletesEveryOtherRow(
            final boolean isBatched) throws Exception
    {
        final DefaultTable account = makeAccountTable();
        account.addRow(new Object[] {1, 1});
        account.addRow(new Object[] {null, 3});

        final Throwable thrown = delete(isBatched, makeLogTable(), makeCustomerTable(), account);

        assertThat(thrown).as("The first failure.").isInstanceOf(DataSetException.class)
                .hasMessageContaining("the dataset has null for its primary key");
        assertThat(thrown.getSuppressed()).as("The foreign key that refuses customer 3.").hasSize(1);
        assertThat(readIds(ACCOUNT)).as("The account that the dataset gives no key for.")
                .containsExactly(2);
        assertThat(readIds(CUSTOMER)).as("The customer of that account.").containsExactly(3);
        assertThat(readIds(LOG)).as("A table that has nothing to do with the failures.").isEmpty();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void testExecute_columnRefusesTheTextOfAKey_deletesEveryOtherRow(final boolean isBatched)
            throws Exception
    {
        final DefaultTable account = makeAccountTable();
        account.addRow(new Object[] {1, 1});
        account.addRow(new Object[] {"x", 1});
        account.addRow(new Object[] {2, 3});

        final Throwable thrown = delete(isBatched, makeLogTable(), makeCustomerTable(), account);

        assertThat(thrown).as("The only failure.").isInstanceOf(TypeCastException.class)
                .hasNoSuppressedExceptions();
        assertThat(readIds(ACCOUNT)).as("The accounts before and after the faulty row.").isEmpty();
        assertThat(readIds(CUSTOMER)).as("The customers.").isEmpty();
        assertThat(readIds(LOG)).as("A table that has nothing to do with the failure.").isEmpty();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void testExecute_tableHasNoPrimaryKey_deletesTheRowsOfTheOtherTables(final boolean isBatched)
            throws Exception
    {
        final DefaultTable note = makeTable(NOTE, "ID");
        note.addRow(new Object[] {1});

        final Throwable thrown = delete(isBatched, makeLogTable(), note);

        assertThat(thrown).as("The only failure.").isInstanceOf(NoPrimaryKeyException.class)
                .hasNoSuppressedExceptions();
        assertThat(readIds(LOG)).as("The next table.").isEmpty();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void testExecute_databaseDoesNotHaveATable_deletesTheRowsOfTheOtherTables(
            final boolean isBatched) throws Exception
    {
        final DefaultTable missing = makeTable("DELETE_FAILURE_MISSING", "ID");
        missing.addRow(new Object[] {1});

        final Throwable thrown = delete(isBatched, makeLogTable(), missing);

        assertThat(thrown).as("The only failure.").isInstanceOf(NoSuchTableException.class)
                .hasNoSuppressedExceptions();
        assertThat(readIds(LOG)).as("The next table.").isEmpty();
    }

    private Throwable delete(final boolean isBatched, final ITable... tables) throws Exception
    {
        connection.getConfig().setFeature(DatabaseConfig.FEATURE_BATCHED_STATEMENTS, isBatched);
        final DefaultDataSet dataSet = new DefaultDataSet(tables);
        return catchThrowable(() -> DatabaseOperation.DELETE.execute(connection, dataSet));
    }

    private static DefaultTable makeLogTable() throws DataSetException
    {
        final DefaultTable table = makeTable(LOG, "ID");
        table.addRow(new Object[] {7});
        return table;
    }

    private static DefaultTable makeCustomerTable() throws DataSetException
    {
        final DefaultTable table = makeTable(CUSTOMER, "ID");
        table.addRow(new Object[] {1});
        table.addRow(new Object[] {2});
        table.addRow(new Object[] {3});
        return table;
    }

    private static DefaultTable makeAccountTable()
    {
        return makeTable(ACCOUNT, "ID", "CUSTOMER_ID");
    }

    private static DefaultTable makeTable(final String tableName, final String... columnNames)
    {
        final Column[] columns = new Column[columnNames.length];
        for (int i = 0; i < columns.length; i++)
        {
            columns[i] = new Column(columnNames[i], DataType.UNKNOWN);
        }
        return new DefaultTable(tableName, columns);
    }

    private List<Integer> readIds(final String tableName) throws SQLException
    {
        final List<Integer> ids = new ArrayList<>();
        try (Statement statement = connection.getConnection().createStatement();
                ResultSet resultSet =
                        statement.executeQuery("SELECT ID FROM " + tableName + " ORDER BY ID"))
        {
            while (resultSet.next())
            {
                ids.add(resultSet.getInt(1));
            }
        }
        return ids;
    }

    private void dropTablesQuietly()
    {
        for (final String tableName : new String[] {ACCOUNT, CUSTOMER, LOG, NOTE})
        {
            try
            {
                execute("DROP TABLE " + tableName);
            } catch (final SQLException e)
            {
                // the table does not exist before the first test
            }
        }
    }

    private void execute(final String sql) throws SQLException
    {
        try (Statement statement = connection.getConnection().createStatement())
        {
            statement.execute(sql);
        }
    }
}
