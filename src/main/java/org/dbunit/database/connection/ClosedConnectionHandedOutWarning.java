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
package org.dbunit.database.connection;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.function.Consumer;
import java.util.function.Supplier;

import org.dbunit.IDatabaseTester;
import org.dbunit.database.IDatabaseConnection;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Logs one warning, the first time its tester hands a test a connection that is already closed.
 * A tester that hands out one fixed connection from every call hands it out closed once
 * something has closed it, and the test then fails on it with nothing that says why. Two closes
 * leave it closed:
 *
 * <ul>
 * <li>The tester's operation listener closes it after an operation, as the
 * {@link org.dbunit.DefaultOperationListener} does after each setup and teardown operation that
 * the tester runs.</li>
 * <li>dbUnit closes it after an earlier test. A {@link org.dbunit.DefaultPrepAndExpectedTestCase}
 * closes the connection it shares unless the tester's listener is the no-op one or its
 * {@code closeConnectionAfterTest} is {@code false}.</li>
 * </ul>
 *
 * <p>{@link org.dbunit.IOperationListener#NO_OP_OPERATION_LISTENER} keeps the connection open
 * from both, so the warning names it. The warning comes when a closed connection arrives, not
 * when it is closed: only then is it known that the tester hands out the same connection again,
 * and closing the connection of a tester that opens a new one on every call is right.
 *
 * <p>Offered every connection the tester hands the test, as an {@code onAcquired} hook of a
 * {@link TestScopedConnection} next to {@link AutoCommitOffWarning}, so the check runs where a
 * connection arrives, including one that is acquired again after the earlier one was found
 * closed. One instance for each lifecycle owner, such as a test case, which warns at most once.
 * With a test case built for each test, every test that is handed a closed connection, and then
 * fails on it, says why in its own output. {@link ClosedFixedConnectionWarning} leaves such a
 * connection to this class, and warns once for a tester whose connection is still open at its
 * second test and is going to be closed.
 *
 * <p>This type is internal to dbUnit; it is public only for use across dbUnit's packages and
 * may change in a minor release.
 *
 * @author Jeff Jensen
 * @since 3.6.0
 */
public class ClosedConnectionHandedOutWarning implements Consumer<IDatabaseConnection>
{
    private static final Logger log =
            LoggerFactory.getLogger(ClosedConnectionHandedOutWarning.class);

    private final Supplier<IDatabaseTester> tester;

    private boolean isAlreadyWarned;

    /**
     * Creates the warning for one lifecycle owner.
     *
     * @param tester Supplies the database tester that hands out the connections, named in the
     *            warning, read fresh each time as it can change between tests; may supply
     *            {@code null}.
     */
    public ClosedConnectionHandedOutWarning(final Supplier<IDatabaseTester> tester)
    {
        this.tester = tester;
    }

    /**
     * Warns when {@code connection} is already closed, unless this instance has warned already
     * or there is no tester to name.
     *
     * @param connection The connection the tester just handed out; may be {@code null}, as a
     *            test double may hand out none.
     */
    @Override
    public void accept(final IDatabaseConnection connection)
    {
        if (isAlreadyWarned || !isClosed(connection))
        {
            return;
        }
        final IDatabaseTester databaseTester = tester.get();
        if (databaseTester == null)
        {
            return;
        }

        isAlreadyWarned = true;
        log.warn("The database tester {} handed this test a closed connection, so every step"
                + " that uses it fails. The tester hands out the same connection on every call,"
                + " and something closed it: its operation listener, as the"
                + " DefaultOperationListener does after each setup and teardown operation, or"
                + " dbUnit at the end of an earlier test, unless the tester's listener is the"
                + " no-op one. Keep the connection open: give the tester"
                + " IOperationListener.NO_OP_OPERATION_LISTENER (or return it from"
                + " getOperationListener() of a tester that is not an AbstractDatabaseTester),"
                + " call setCloseConnectionAfterTest(false) on a custom test case, or call"
                + " closeConnectionAfterTest(false) on a MultiDataSourcePrepAndExpectedTestCase"
                + " builder. See"
                + " https://dbunit.github.io/dbunit-extension/connections.html"
                + "#cachingconnectionprovider",
                databaseTester.getClass().getName());
    }

    /**
     * Returns whether the JDBC connection of {@code connection} reports that it is closed. A
     * connection that has no JDBC connection, or cannot report whether it is closed, is not
     * known to be.
     */
    static boolean isClosed(final IDatabaseConnection connection)
    {
        if (connection == null)
        {
            return false;
        }
        try
        {
            final Connection jdbcConnection = connection.getConnection();
            return jdbcConnection != null && jdbcConnection.isClosed();
        } catch (final SQLException e)
        {
            log.debug("ClosedConnectionHandedOutWarning: could not read whether the connection"
                    + " is closed", e);
            return false;
        }
    }
}
