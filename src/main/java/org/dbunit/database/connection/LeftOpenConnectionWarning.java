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

import java.lang.ref.WeakReference;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.function.Consumer;
import java.util.function.Supplier;

import javax.sql.DataSource;

import org.dbunit.DataSourceDatabaseTester;
import org.dbunit.IDatabaseTester;
import org.dbunit.JdbcDatabaseTester;
import org.dbunit.JndiDatabaseTester;
import org.dbunit.database.IDatabaseConnection;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Logs one warning when it finds that a test leaves a connection open and nothing closes it,
 * because the tester that supplied it creates a new connection on every call. The configuration
 * leaves a connection open for its real owner to close, as
 * {@link ConnectionOwnership#isLeftOpenByConfiguration()} decides: the test case's
 * {@code closeConnectionAfterTest} flag is {@code false}, or an operation listener is the no-op
 * one. A tester built without a {@link org.dbunit.database.CachingConnectionProvider} has no such
 * owner: nothing else holds the connection it just handed out, and the next call hands out
 * another. A test case used for one test leaves one open after it, and one reused across tests
 * keeps one and leaves another each time a failure, such as a failed clean up, makes it forget
 * that one, so a long run can exhaust the database's connections, or a connection pool, even
 * while its tests pass.
 *
 * <p>It judges two kinds of tester, each in its own way:
 *
 * <ul>
 * <li>It warns about a {@link JdbcDatabaseTester} that, as
 * {@link JdbcDatabaseTester#isReusingConnection()} says, creates a new connection on every call
 * the first time the configuration leaves its connection open, as each call opens a new
 * connection to the database.</li>
 * <li>A {@link DataSourceDatabaseTester} or {@link JndiDatabaseTester} built without a provider
 * takes its connections from a data source, which may hand back the same connection, as one over
 * a single connection does. So it warns about one only when a connection that a test left open
 * is still open while a later test that leaves its connection open gets another connection of
 * the same database, through whichever tester and data source. {@link LeftOpenConnections}
 * remembers the last connection left open of each database, which the URL of the connection's
 * metadata names, or of each data source when the driver gives no URL; it tells the connections
 * apart by identity, two of Spring's connection proxies over one connection counting as one, and
 * reports a database once. A test whose connection dbUnit closes counts neither way, so a
 * connection that its owner keeps open on purpose, as Spring's {@code SingleConnectionDataSource}
 * does, is no leak to a later test that closes its own. Neither does a connection of Spring's
 * {@code TransactionAwareDataSourceProxy} that a test acquired inside a Spring transaction, as
 * the transaction manager closes it when the transaction ends, although the proxy's
 * {@code isClosed()} stays {@code false}. A connection of another proxy, such as Spring's
 * {@code LazyConnectionDataSourceProxy}, which the transaction does not hold, counts;
 * {@link SpringConnectionProxies} tells which.</li>
 * </ul>
 *
 * <p>Used as an {@code onAcquired} hook of a {@link TestScopedConnection}, next to
 * {@link AutoCommitOffWarning}, so the check runs where a connection arrives. One instance per
 * lifecycle owner; it warns at most once for a tester, regardless of how many times the
 * connection is (re)acquired. It warns once for a {@link JdbcDatabaseTester} however many
 * lifecycle owners it serves, as the condition is how the tester builds its connections. A
 * {@link JdbcDatabaseTester} built for each test, as one in an instance field is under JUnit
 * Jupiter's default of one test instance per test method, is a new tester every time, so the
 * warning comes in every test, each of which leaves a connection open. It warns about a database
 * once, however many testers and data sources reach it, at the second test that leaves one of its
 * connections open. A pool of one connection never hands out a second one, so it runs dry
 * without a warning. Two data sources that each keep their own connection of one database open
 * on purpose, such as two of Spring's {@code SingleConnectionDataSource}, get a warning although
 * nothing leaks; a {@link org.dbunit.database.CachingConnectionProvider} on their testers keeps it
 * away. It checks the tester before it asks the ownership anything, so a tester of another kind,
 * or one built with a provider, sees no extra calls.
 *
 * <p>The JUnit Jupiter {@code DbUnitExtension} offers the warning that
 * {@link #forDbUnitExtension(Class, IDatabaseTester)} creates each connection that the tester's
 * own {@code onSetup()} and {@code onTearDown()} retrieve. No {@code closeConnectionAfterTest}
 * flag exists there, so only the tester's no-op operation listener leaves a connection open, and
 * the warning names the test class, the tester's calls, and that listener. It warns about a
 * {@link JdbcDatabaseTester} once for a test class, not once for a tester, as a tester in an
 * instance field is new for every test.
 *
 * <p>This type is internal to dbUnit; it is public only for use across dbUnit's packages and
 * may change in a minor release.
 *
 * @author Jeff Jensen
 * @since 3.6.0
 */
public class LeftOpenConnectionWarning implements Consumer<IDatabaseConnection>
{
    private static final Logger log = LoggerFactory.getLogger(LeftOpenConnectionWarning.class);

    private static final WarnedTesters TESTERS_WARNED_IN_THE_JVM = new WarnedTesters();

    private static final WarnedTestClasses TEST_CLASSES_WARNED_IN_THE_JVM =
            new WarnedTestClasses();

    private static final LeftOpenConnections CONNECTIONS_LEFT_OPEN_IN_THE_JVM =
            new LeftOpenConnections();

    private static final String SEE_CACHING_CONNECTION_PROVIDER = "See"
            + " https://dbunit.github.io/dbunit-extension/connections.html"
            + "#cachingconnectionprovider";

    private final ConnectionOwnership ownership;
    private final Supplier<IDatabaseTester> tester;
    private final SpringConnectionProxies springConnectionProxies;

    /** The tester this instance warned about last; {@code null} before its first warning. */
    private WeakReference<IDatabaseTester> warnedTester;

    /**
     * Creates the warning for one lifecycle owner.
     *
     * @param ownership Decides whether the configuration leaves the connection open.
     * @param tester Supplies the database tester the connection comes from, read fresh each
     *            time as it can change between tests; may supply {@code null}.
     */
    public LeftOpenConnectionWarning(final ConnectionOwnership ownership,
            final Supplier<IDatabaseTester> tester)
    {
        this(ownership, tester, new SpringConnectionProxies());
    }

    /**
     * Creates the warning for one lifecycle owner with the given reader of Spring's connection
     * proxies, so that a test can use stand-ins for Spring's types.
     *
     * @param ownership Decides whether the configuration leaves the connection open.
     * @param tester Supplies the database tester the connection comes from, read fresh each
     *            time as it can change between tests; may supply {@code null}.
     * @param springConnectionProxies Tells whether a connection belongs to a Spring transaction,
     *            and which connection a Spring connection proxy wraps.
     */
    LeftOpenConnectionWarning(final ConnectionOwnership ownership,
            final Supplier<IDatabaseTester> tester,
            final SpringConnectionProxies springConnectionProxies)
    {
        this.ownership = ownership;
        this.tester = tester;
        this.springConnectionProxies = springConnectionProxies;
    }

    /**
     * Creates the warning that the JUnit Jupiter {@code DbUnitExtension} gives about the
     * connections that the tester's own {@code onSetup()} and {@code onTearDown()} retrieve for
     * one test. Only the tester's no-op operation listener leaves such a connection open, and the
     * warning about a {@link JdbcDatabaseTester} comes once for the test class.
     *
     * @param testClass The class of the test that the extension runs.
     * @param tester The tester whose {@code onSetup()} or {@code onTearDown()} retrieves the
     *            connections.
     * @return A new warning for the test.
     */
    public static LeftOpenConnectionWarning forDbUnitExtension(final Class<?> testClass,
            final IDatabaseTester tester)
    {
        final ConnectionOwnership ownership =
                new ConnectionOwnership(() -> true, tester::getOperationListener);
        return new DbUnitExtensionWarning(testClass, ownership, tester);
    }

    /**
     * Warns when the configuration leaves a connection open and nothing closes it, unless this
     * instance, or another one, has already logged a warning for the same tester or database.
     *
     * @param connection The connection that a test just acquired, which the warning inspects only
     *            for a {@link DataSourceDatabaseTester} or {@link JndiDatabaseTester}, whose data
     *            source may hand back the same connection.
     */
    @Override
    public void accept(final IDatabaseConnection connection)
    {
        final IDatabaseTester databaseTester = tester.get();
        final boolean isAlreadyWarned =
                warnedTester != null && warnedTester.get() == databaseTester;
        if (isAlreadyWarned)
        {
            return;
        }
        if (databaseTester instanceof JdbcDatabaseTester)
        {
            warnAboutJdbcTester((JdbcDatabaseTester) databaseTester);
            return;
        }
        final DataSource dataSource = dataSourceOfTesterWithoutProvider(databaseTester);
        if (dataSource != null)
        {
            warnAboutDataSource(dataSource, databaseTester, connection);
        }
    }

    private void warnAboutJdbcTester(final JdbcDatabaseTester jdbcTester)
    {
        final boolean isReusingConnection = jdbcTester.isReusingConnection();
        if (isReusingConnection)
        {
            return;
        }
        final boolean isLeftOpen = ownership.isLeftOpenByConfiguration();
        if (!isLeftOpen)
        {
            return;
        }

        warnedTester = new WeakReference<>(jdbcTester);
        final boolean isFirstWarning = isFirstWarningAbout(jdbcTester);
        if (!isFirstWarning)
        {
            return;
        }
        warnThatTheJdbcTesterLeavesConnectionsOpen(jdbcTester);
    }

    /**
     * Records that a warning is about to be given about the tester, once for the tester in the
     * JVM.
     *
     * @param jdbcTester The tester the warning is about.
     * @return {@code true} when the caller is to warn.
     */
    boolean isFirstWarningAbout(final JdbcDatabaseTester jdbcTester)
    {
        return TESTERS_WARNED_IN_THE_JVM.isFirstWarningAbout(jdbcTester);
    }

    /**
     * Logs that the configuration leaves the connections of a tester that creates a new
     * connection on every call open.
     *
     * @param jdbcTester The tester the warning is about.
     */
    void warnThatTheJdbcTesterLeavesConnectionsOpen(final JdbcDatabaseTester jdbcTester)
    {
        log.warn("dbUnit leaves the connection that this test's steps share open after the"
                + " test, because closeConnectionAfterTest is false or an operation listener is"
                + " the no-op one, and nothing else closes it: the database tester, {}, has no"
                + " CachingConnectionProvider, so it opens a new connection on every call. A test"
                + " case that serves one test leaves one connection open; one that serves many"
                + " tests leaves one open each time a failure, such as a failed cleanup, makes it"
                + " drop its connection. A long run can exhaust the database's connections. Give"
                + " the tester a CachingConnectionProvider, which hands out one connection that"
                + " its owner closes when the run ends, or let dbUnit close the connection: leave"
                + " closeConnectionAfterTest true, and do not use the no-op listener. "
                + SEE_CACHING_CONNECTION_PROVIDER, jdbcTester.getClass().getName());
    }

    /**
     * Returns the data source of a {@link DataSourceDatabaseTester} or
     * {@link JndiDatabaseTester} built without a provider.
     *
     * @param databaseTester The tester the connection comes from; may be {@code null}.
     * @return The tester's data source, or {@code null} when the tester is of another kind, was
     *         built with a provider, or has no data source.
     */
    private static DataSource dataSourceOfTesterWithoutProvider(
            final IDatabaseTester databaseTester)
    {
        if (databaseTester instanceof DataSourceDatabaseTester)
        {
            final DataSourceDatabaseTester dataSourceTester =
                    (DataSourceDatabaseTester) databaseTester;
            final boolean isReusingConnection = dataSourceTester.isReusingConnection();
            if (isReusingConnection)
            {
                return null;
            }
            return dataSourceTester.getDataSource();
        }
        if (databaseTester instanceof JndiDatabaseTester)
        {
            final JndiDatabaseTester jndiTester = (JndiDatabaseTester) databaseTester;
            final boolean isReusingConnection = jndiTester.isReusingConnection();
            if (isReusingConnection)
            {
                return null;
            }
            return jndiTester.getDataSource();
        }
        return null;
    }

    private void warnAboutDataSource(final DataSource dataSource,
            final IDatabaseTester databaseTester, final IDatabaseConnection connection)
    {
        final boolean isLeftOpenByConfiguration = ownership.isLeftOpenByConfiguration();
        if (!isLeftOpenByConfiguration)
        {
            return;
        }
        final Connection jdbcConnection;
        try
        {
            jdbcConnection = connection.getConnection();
        } catch (final SQLException e)
        {
            log.debug("LeftOpenConnectionWarning: could not read the JDBC connection", e);
            return;
        }
        if (jdbcConnection == null)
        {
            return;
        }
        final Connection target = springConnectionProxies.targetOf(jdbcConnection);
        final boolean isTransactionBound =
                springConnectionProxies.isTransactionBound(jdbcConnection, target);
        if (isTransactionBound)
        {
            return;
        }
        final boolean isLeakFound = CONNECTIONS_LEFT_OPEN_IN_THE_JVM.isLeakFoundAt(dataSource,
                jdbcConnection, target);
        if (!isLeakFound)
        {
            return;
        }

        warnedTester = new WeakReference<>(databaseTester);
        warnThatTheDataSourceLeaks(databaseTester);
    }

    /**
     * Logs that a connection of the database that an earlier test left open is still open, while
     * the tester took another one from its data source.
     *
     * @param databaseTester The tester that took the other connection.
     */
    void warnThatTheDataSourceLeaks(final IDatabaseTester databaseTester)
    {
        log.warn("An earlier test left a connection open, through the database tester, {}, or"
                + " another tester of the same database; it is still open, and this test took"
                + " another one. The earlier test left it open because closeConnectionAfterTest"
                + " was false or an operation listener was the no-op one, and nothing else closes"
                + " it: the tester has no CachingConnectionProvider, so it takes a new connection"
                + " from its data source on every call. Each test that leaves its connection open"
                + " keeps one more, so a connection pool runs dry after as many tests as it holds."
                + " Give the tester a CachingConnectionProvider, which hands out one connection"
                + " that its owner closes when the run ends, or let dbUnit close the connection:"
                + " leave closeConnectionAfterTest true, and do not use the no-op listener. "
                + SEE_CACHING_CONNECTION_PROVIDER, databaseTester.getClass().getName());
    }

    /**
     * The warning of the JUnit Jupiter {@code DbUnitExtension}, which names the test class and
     * the tester's calls, and warns about a {@link JdbcDatabaseTester} once for the test class.
     */
    private static class DbUnitExtensionWarning extends LeftOpenConnectionWarning
    {
        private final Class<?> testClass;

        DbUnitExtensionWarning(final Class<?> testClass, final ConnectionOwnership ownership,
                final IDatabaseTester tester)
        {
            super(ownership, () -> tester);
            this.testClass = testClass;
        }

        @Override
        boolean isFirstWarningAbout(final JdbcDatabaseTester jdbcTester)
        {
            return TEST_CLASSES_WARNED_IN_THE_JVM.isFirstWarningFor(testClass);
        }

        @Override
        void warnThatTheJdbcTesterLeavesConnectionsOpen(final JdbcDatabaseTester jdbcTester)
        {
            log.warn("The database tester of {}, a {}, leaves the connections of its onSetup()"
                    + " and onTearDown() open, because its operation listener is the no-op one,"
                    + " and nothing else closes them: the tester has no CachingConnectionProvider,"
                    + " so it opens a new connection on every call. Each test leaves the"
                    + " connections of its setup and its teardown open, so a long run can exhaust"
                    + " the database's connections. Give the tester a CachingConnectionProvider,"
                    + " which hands out one connection that its owner closes when the run ends, or"
                    + " remove the no-op listener, so the tester's listener closes them. dbUnit"
                    + " logs this warning once for a test class. "
                    + SEE_CACHING_CONNECTION_PROVIDER, testClass.getName(),
                    jdbcTester.getClass().getName());
        }

        @Override
        void warnThatTheDataSourceLeaks(final IDatabaseTester databaseTester)
        {
            log.warn("An earlier onSetup() or onTearDown(), of this test or an earlier one, left"
                    + " a connection open; it is still open, and this test's onSetup() or"
                    + " onTearDown() took another one of the same database through the database"
                    + " tester of {}, a {}. The tester's operation listener is the no-op one,"
                    + " which leaves each connection open, and nothing else closes them: the"
                    + " tester has no CachingConnectionProvider, so it takes a new connection from"
                    + " its data source on every call. Each setup and teardown keeps one more"
                    + " connection, so a connection pool runs dry. Give the tester a"
                    + " CachingConnectionProvider, which hands out one connection that its owner"
                    + " closes when the run ends, or remove the no-op listener, so the tester's"
                    + " listener closes them. " + SEE_CACHING_CONNECTION_PROVIDER,
                    testClass.getName(), databaseTester.getClass().getName());
        }
    }
}
