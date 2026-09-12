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

import java.util.function.Consumer;
import java.util.function.Supplier;

import org.dbunit.DefaultDatabaseTester;
import org.dbunit.IDatabaseTester;
import org.dbunit.database.DatabaseDataSourceConnection;
import org.dbunit.database.IDatabaseConnection;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Logs one warning for a tester, the second time it sees a connection from it that is still
 * open and is going to be closed after the test while the tester hands out the same connection
 * again. The connection is going to be closed when {@link ConnectionOwnership#mayClose()} says
 * so: the {@code closeConnectionAfterTest} flag of the test case is {@code true} and the
 * operation listener of the tester is not the no-op one. A {@link DefaultDatabaseTester} hands it
 * out again, as it returns the connection it holds from every call. It cannot replace one it was
 * built over, a {@link DatabaseDataSourceConnection} aside, once that is closed, so every later
 * test that uses the tester finds it closed, while a
 * {@link org.dbunit.database.CachingConnectionProvider} replaces the one it holds at the cost of
 * a new connection for each test.
 *
 * <p>A connection that is already closed when the tester's second test acquires it is left to
 * {@link ClosedConnectionHandedOutWarning}, which names it in the test that is handed it, so one
 * cause gets one warning. This class warns about a connection that is still open at that point:
 * one that a {@code CachingConnectionProvider} handed out in place of the one an earlier test
 * closed, or a fixed one that an earlier test did not get to close.
 *
 * <p>This class ignores a {@link DatabaseDataSourceConnection}, whatever the tester. Closing one
 * closes its JDBC connection, which a pooling {@code DataSource} takes back into its pool, and
 * its next {@code getConnection()} checks out another, so a later test does not find it closed,
 * and the pool gets the connection back after each test instead of having it checked out for the
 * whole run.
 *
 * <p>Only a tester that serves a second test is warned about. Closing the connection is right
 * for a tester built for a single test, which never shows up a second time, and wrong for one
 * that hands the connection out again, where a later test finds it closed or gets a new one in
 * its place.
 * The tester is counted by identity, in a registry shared by the whole JVM that does not keep it
 * alive, once for each lifecycle of an owner that acquires a qualifying connection from it, so
 * the warning comes when the second test does, before the failure it explains. A lifecycle that
 * acquires the connection again, such as the clean up after a failed step, does not count twice:
 * the owner says when its lifecycle ends with {@link #lifecycleEnded()}. A lifecycle that ends
 * without the owner saying so, as that of a test case does whose caller runs no
 * {@code cleanupData()} after a failed {@code configureTest()}, is counted with the next one of
 * an owner that outlives a test, so there the warning can come one test late, after the failure
 * it explains.
 *
 * <p>It is the counterpart of {@link LeftOpenConnectionWarning}, which warns about a connection
 * that is left open when nothing else closes it. Any other tester is not judged, as nothing says
 * that it hands the connection out again, and closing the connection of a tester that opens a
 * new one on every call is right.
 *
 * <p>Used as an {@code onAcquired} hook of a {@link TestScopedConnection}, next to
 * {@link AutoCommitOffWarning}, so the check runs where a connection arrives. A tester is warned
 * about at most once, whichever lifecycle owners acquire connections from it; each later test
 * that finds the connection closed gets {@link ClosedConnectionHandedOutWarning}. This class checks
 * the connection's type and then the tester's class before it asks the ownership anything, so
 * neither a tester it does not judge nor one whose connection it does not judge sees a call.
 *
 * <p>This type is internal to dbUnit; it is public only for use across dbUnit's packages and
 * may change in a minor release.
 *
 * @author Jeff Jensen
 * @since 3.6.0
 */
public class ClosedFixedConnectionWarning implements Consumer<IDatabaseConnection>
{
    private static final Logger log = LoggerFactory.getLogger(ClosedFixedConnectionWarning.class);

    private static final UsedTesters TESTERS_OF_THE_JVM = new UsedTesters();

    private final ConnectionOwnership ownership;
    private final Supplier<IDatabaseTester> tester;
    private final UsedTesters usedTesters;

    /** The tester this owner has counted a use of in its current lifecycle, if any. */
    private IDatabaseTester testerUsedInThisLifecycle;

    /**
     * Creates the warning for one lifecycle owner.
     *
     * @param ownership Decides whether the connection is going to be closed.
     * @param tester Supplies the database tester the connection comes from, read fresh each
     *            time as it can change between tests; may supply {@code null}.
     */
    public ClosedFixedConnectionWarning(final ConnectionOwnership ownership,
            final Supplier<IDatabaseTester> tester)
    {
        this(ownership, tester, TESTERS_OF_THE_JVM);
    }

    ClosedFixedConnectionWarning(final ConnectionOwnership ownership,
            final Supplier<IDatabaseTester> tester, final UsedTesters usedTesters)
    {
        this.ownership = ownership;
        this.tester = tester;
        this.usedTesters = usedTesters;
    }

    /**
     * Warns when the connection is going to be closed, its tester is a
     * {@link DefaultDatabaseTester}, which hands it out again, the tester has served another test
     * before, and the connection is still open, unless a warning has already been logged for the
     * tester. A connection this owner acquires again from the same tester before its lifecycle
     * ends is not another use. A {@link DatabaseDataSourceConnection} reopens after a close, so
     * this method ignores it, and it leaves a connection that is already closed to
     * {@link ClosedConnectionHandedOutWarning}.
     *
     * @param connection The connection just acquired; this method reads its type, to tell a
     *            {@link DatabaseDataSourceConnection} from the others, and whether it is already
     *            closed, as the tester and the ownership decide the rest.
     */
    @Override
    public void accept(final IDatabaseConnection connection)
    {
        final boolean reopensAfterClose = connection instanceof DatabaseDataSourceConnection;
        if (reopensAfterClose)
        {
            return;
        }
        final IDatabaseTester databaseTester = tester.get();
        if (databaseTester == null || databaseTester == testerUsedInThisLifecycle)
        {
            return;
        }
        final boolean isDefaultDatabaseTester = databaseTester instanceof DefaultDatabaseTester;
        if (!isDefaultDatabaseTester)
        {
            return;
        }
        final boolean isGoingToClose = ownership.mayClose();
        if (!isGoingToClose)
        {
            return;
        }

        testerUsedInThisLifecycle = databaseTester;
        final int uses = usedTesters.recordUse(databaseTester);
        final boolean isSecondUse = uses == 2;
        if (!isSecondUse)
        {
            return;
        }
        final boolean isAlreadyClosed = ClosedConnectionHandedOutWarning.isClosed(connection);
        if (isAlreadyClosed)
        {
            return;
        }
        warnAboutADefaultDatabaseTester(databaseTester);
    }

    /**
     * Tells this warning that the lifecycle of its owner has ended, so that a connection the
     * owner acquires from the same tester for its next test counts as another use of the tester.
     * An owner reused across tests, such as a test case in a static field, calls it when each
     * test's lifecycle ends.
     */
    public void lifecycleEnded()
    {
        testerUsedInThisLifecycle = null;
    }

    private static void warnAboutADefaultDatabaseTester(final IDatabaseTester databaseTester)
    {
        log.warn("dbUnit will close the connection that this test's dbUnit steps share after"
                + " the test, but its database tester, {}, which served an earlier test or"
                + " another data source of this test, hands out the same connection on its next"
                + " call. If the tester wraps that connection itself, every later test that uses"
                + " the tester gets a closed connection; if a CachingConnectionProvider holds it,"
                + " the provider replaces it, at the cost of a new connection for each test. Keep"
                + " the connection open: give the tester"
                + " IOperationListener.NO_OP_OPERATION_LISTENER, call"
                + " setCloseConnectionAfterTest(false) on a custom test case, or call"
                + " closeConnectionAfterTest(false) on a MultiDataSourcePrepAndExpectedTestCase"
                + " builder. See"
                + " https://dbunit.github.io/dbunit-extension/connections.html"
                + "#cachingconnectionprovider",
                databaseTester.getClass().getName());
    }
}
