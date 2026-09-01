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
import static org.assertj.core.api.Assertions.catchThrowable;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

import org.dbunit.database.DatabaseConnection;
import org.dbunit.database.IDatabaseConnection;
import org.dbunit.dataset.Column;
import org.dbunit.dataset.DataSetException;
import org.dbunit.dataset.DefaultDataSet;
import org.dbunit.dataset.DefaultTable;
import org.dbunit.dataset.IDataSet;
import org.dbunit.dataset.datatype.DataType;
import org.dbunit.operation.DatabaseOperation;
import org.dbunit.util.fileloader.FlatXmlDataFileLoader;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Integration tests of {@link DefaultPrepAndExpectedTestCase} on a connection with autocommit
 * disabled. Its setup and teardown operations do not manage a transaction, so dbUnit does not
 * commit their writes and, as it did not begin that transaction, does not end it either: the
 * connection's owner does. When the test case closes the connection, the database decides what
 * happens to the open transaction: Derby and DB2 refuse the close, which must fail with the
 * reason.
 *
 * <p>Only a real database shows what happens to the transaction, so
 * {@link DefaultPrepAndExpectedTestCaseTest} cannot cover this with its mocked connection.
 */
class DefaultPrepAndExpectedTestCaseAutoCommitOffIT
{
    private static final String TEST_TABLE = "TEST_TABLE";

    private DatabaseEnvironment environment;
    private Connection nonAutocommit;
    private IDatabaseTester databaseTester;
    private DefaultPrepAndExpectedTestCase testCase;

    @BeforeEach
    void setUp() throws Exception
    {
        environment = DatabaseEnvironment.getInstance();
        deleteAllRows();

        final DatabaseProfile profile = environment.getProfile();
        nonAutocommit = DriverManager.getConnection(profile.getConnectionUrl(),
                profile.getUser(), profile.getPassword());
        nonAutocommit.setAutoCommit(false);

        databaseTester = new DefaultDatabaseTester(
                new DatabaseConnection(nonAutocommit, profile.getSchema()));
        databaseTester.setTearDownOperation(DatabaseOperation.DELETE_ALL);
        testCase = new DefaultPrepAndExpectedTestCase(new FlatXmlDataFileLoader(),
                databaseTester);
        testCase.setPrepDs(makeDataSet("prep"));
    }

    @AfterEach
    void tearDown() throws Exception
    {
        if (!nonAutocommit.isClosed())
        {
            nonAutocommit.rollback();
            nonAutocommit.close();
        }
        deleteAllRows();
        environment.closeConnection();
    }

    @Test
    void testCleanupData_testCaseClosesTheConnection_failsOnlyWhereTheDriverRefusesTheClose()
            throws Exception
    {
        testCase.setupData();

        final Throwable failure = catchThrowable(() -> testCase.cleanupData());

        if (isCloseRefusedOverAnOpenTransaction())
        {
            assertThat(failure)
                    .as("A refused close must fail with the reason, as dbUnit does not end a"
                            + " transaction it did not begin.")
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining("does not end a transaction it did not begin")
                    .hasCauseInstanceOf(SQLException.class);
        } else
        {
            assertThat(failure).as("Any other database closes the connection.").isNull();
            assertThat(nonAutocommit.isClosed()).as("The test case closed the connection.")
                    .isTrue();
        }
    }

    @Test
    void testCleanupData_connectionLeftOpenForItsOwner_commitsNothing() throws Exception
    {
        DatabaseOperation.INSERT.execute(environment.getConnection(), makeDataSet("sentinel"));
        databaseTester.setOperationListener(IOperationListener.NO_OP_OPERATION_LISTENER);

        testCase.setupData();
        testCase.cleanupData();
        // the owner ends its transaction before another connection counts, as Derby would
        // otherwise block that count on the locks of the deleted rows
        nonAutocommit.rollback();

        assertThat(countRows())
                .as("The setup and the teardown deleted the committed row only inside the"
                        + " owner's transaction, so it survives the owner's rollback exactly"
                        + " when dbUnit committed nothing.")
                .isEqualTo(1);
    }

    private boolean isCloseRefusedOverAnOpenTransaction() throws Exception
    {
        final String activeProfile = environment.getProfile().getActiveProfile();
        return activeProfile.startsWith("derby") || activeProfile.startsWith("db2");
    }

    private void deleteAllRows() throws Exception
    {
        DatabaseOperation.DELETE_ALL.execute(environment.getConnection(), makeDataSet("any"));
    }

    private int countRows() throws Exception
    {
        final IDatabaseConnection connection = environment.getConnection();
        try (Statement statement = connection.getConnection().createStatement();
                ResultSet resultSet =
                        statement.executeQuery("SELECT COUNT(*) FROM " + TEST_TABLE))
        {
            resultSet.next();
            return resultSet.getInt(1);
        }
    }

    private static IDataSet makeDataSet(final String value) throws DataSetException
    {
        final Column[] columns = {new Column("COLUMN0", DataType.VARCHAR)};
        final DefaultTable table = new DefaultTable(TEST_TABLE, columns);
        table.addRow(new Object[] {value});
        return new DefaultDataSet(table);
    }
}
