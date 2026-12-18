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

import org.dbunit.IDatabaseTester;
import org.dbunit.database.IDatabaseConnection;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Logs one warning, the first time it sees a connection whose autocommit is disabled, for a
 * connection dbUnit's own setup and teardown operations will run on. Those operations
 * ({@code CLEAN_INSERT}, {@code DELETE_ALL}, ...) do not manage a transaction of their own, and
 * {@link org.dbunit.operation.TransactionOperation} refuses a connection whose autocommit is
 * already off, so on such a connection their writes are not committed by dbUnit, which ends no
 * transaction it did not begin: invisible to other connections, discarded when the connection
 * closes (except on Oracle, which commits them then, and on Derby and DB2, which refuse to
 * close it), and - when the connection is kept across test methods - held as locks a
 * database's idle-in-transaction timeout may terminate mid-run.
 *
 * <p>Used as the {@code onAcquired} hook of a {@link TestScopedConnection} so the check runs
 * once per acquired connection at the single acquisition point. One instance per lifecycle
 * owner, such as a {@link org.dbunit.DefaultPrepAndExpectedTestCase}; it warns once
 * for a tester, regardless of how many times the connection is (re)acquired and of how
 * many lifecycle owners the tester serves, as it is the tester that hands out connections with
 * autocommit disabled. A tester
 * built for each test, as one in an instance field is under JUnit Jupiter's default of one test
 * instance per test method, is a new tester every time, so it is warned about in every test.
 * Without a tester to name, an instance warns once for itself.
 *
 * <p>The JUnit Jupiter {@code DbUnitExtension} offers the warning that
 * {@link #forDbUnitExtension(Class, IDatabaseTester)} creates each connection that the tester's
 * own {@code onSetup()} and {@code onTearDown()} retrieve. That warning names the test class and
 * comes once for it, not once for a tester, as a tester in an instance field is new for every
 * test. It leaves alone a connection that a Spring transaction holds, such as one of a
 * {@code TransactionAwareDataSourceProxy} in a {@code @Transactional} test, as that transaction
 * commits or rolls back dbUnit's writes with the test's; {@link SpringConnectionProxies} tells
 * which.
 *
 * <p>This type is internal to dbUnit; it is public only for use across dbUnit's packages and
 * may change in a minor release.
 *
 * @author Jeff Jensen
 * @since 3.6.0
 */
public class AutoCommitOffWarning implements Consumer<IDatabaseConnection>
{
    private static final Logger log = LoggerFactory.getLogger(AutoCommitOffWarning.class);

    private static final WarnedTesters TESTERS_WARNED_IN_THE_JVM = new WarnedTesters();

    private static final WarnedTestClasses TEST_CLASSES_WARNED_IN_THE_JVM =
            new WarnedTestClasses();

    private static final String WHAT_AUTOCOMMIT_OFF_DOES = "Operations such as CLEAN_INSERT and"
            + " DELETE_ALL do not commit, TransactionOperation refuses a connection with"
            + " autocommit off, and dbUnit ends no transaction it did not begin. So nothing"
            + " commits the setup and teardown writes: other connections do not see them, and"
            + " closing the connection discards them (Oracle commits them instead, and Derby and"
            + " DB2 refuse to close it). A connection that several tests share also holds their"
            + " locks, and the database's idle-in-transaction timeout may close it mid-run. Use a"
            + " connection with autocommit on.";

    private static final String SEE_AUTOCOMMIT =
            "See https://dbunit.github.io/dbunit-extension/connections.html#autocommit";

    private final Supplier<IDatabaseTester> tester;

    /** The tester this instance warned about last; {@code null} before its first warning. */
    private WeakReference<IDatabaseTester> warnedTester;

    /**
     * Creates the warning for one lifecycle owner.
     *
     * @param tester Supplies the database tester the connection comes from, read fresh each
     *            time as it can change between tests; may supply {@code null}, for which the
     *            warning is given once for this instance.
     */
    public AutoCommitOffWarning(final Supplier<IDatabaseTester> tester)
    {
        this.tester = tester;
    }

    /**
     * Creates the warning that the JUnit Jupiter {@code DbUnitExtension} gives about the
     * connections that the tester's own {@code onSetup()} and {@code onTearDown()} retrieve for
     * one test, once for the test class.
     *
     * @param testClass The class of the test that the extension runs.
     * @param tester The tester whose {@code onSetup()} or {@code onTearDown()} retrieves the
     *            connections.
     * @return A new warning for the test.
     */
    public static AutoCommitOffWarning forDbUnitExtension(final Class<?> testClass,
            final IDatabaseTester tester)
    {
        return forDbUnitExtension(testClass, tester, new SpringConnectionProxies());
    }

    /**
     * Creates the warning that the JUnit Jupiter {@code DbUnitExtension} gives, with the given
     * reader of Spring's connection proxies, so that a test can use stand-ins for Spring's types.
     *
     * @param testClass The class of the test that the extension runs.
     * @param tester The tester whose {@code onSetup()} or {@code onTearDown()} retrieves the
     *            connections.
     * @param springConnectionProxies Tells whether a Spring transaction holds a connection.
     * @return A new warning for the test.
     */
    static AutoCommitOffWarning forDbUnitExtension(final Class<?> testClass,
            final IDatabaseTester tester, final SpringConnectionProxies springConnectionProxies)
    {
        return new DbUnitExtensionWarning(testClass, tester, springConnectionProxies);
    }

    /**
     * Warns when {@code connection}'s autocommit is off, unless a warning has already been
     * logged for its tester, or by this instance without a tester, or the autocommit state
     * cannot be read.
     *
     * @param connection The connection just acquired.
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
        try
        {
            final Connection jdbcConnection = connection.getConnection();
            if (jdbcConnection == null || jdbcConnection.getAutoCommit())
            {
                return;
            }
        } catch (final SQLException e)
        {
            log.debug("AutoCommitOffWarning: could not read the connection's autocommit state",
                    e);
            return;
        }

        warnedTester = new WeakReference<>(databaseTester);
        final boolean isFirstWarning = isFirstWarningAbout(databaseTester);
        if (!isFirstWarning)
        {
            return;
        }
        warnThatAutoCommitIsOff(databaseTester);
    }

    /**
     * Records that a warning is about to be given about the tester, once for the tester in the
     * JVM; without a tester, the caller is to warn.
     *
     * @param databaseTester The tester the warning is about; may be {@code null}.
     * @return {@code true} when the caller is to warn.
     */
    boolean isFirstWarningAbout(final IDatabaseTester databaseTester)
    {
        if (databaseTester == null)
        {
            return true;
        }
        return TESTERS_WARNED_IN_THE_JVM.isFirstWarningAbout(databaseTester);
    }

    /**
     * Logs that the connection the tester's operations run on has autocommit disabled.
     *
     * @param databaseTester The tester the connection comes from; may be {@code null}.
     */
    void warnThatAutoCommitIsOff(final IDatabaseTester databaseTester)
    {
        log.warn("The connection that this test's dbUnit setup and teardown run on has"
                + " autocommit off. " + WHAT_AUTOCOMMIT_OFF_DOES + " " + SEE_AUTOCOMMIT);
    }

    /**
     * The warning of the JUnit Jupiter {@code DbUnitExtension}, which names the test class and the
     * tester, comes once for the test class, and leaves alone a connection that a Spring
     * transaction holds.
     */
    private static class DbUnitExtensionWarning extends AutoCommitOffWarning
    {
        private final Class<?> testClass;
        private final SpringConnectionProxies springConnectionProxies;

        DbUnitExtensionWarning(final Class<?> testClass, final IDatabaseTester tester,
                final SpringConnectionProxies springConnectionProxies)
        {
            super(() -> tester);
            this.testClass = testClass;
            this.springConnectionProxies = springConnectionProxies;
        }

        @Override
        public void accept(final IDatabaseConnection connection)
        {
            final boolean isHeldByASpringTransaction = isHeldByASpringTransaction(connection);
            if (isHeldByASpringTransaction)
            {
                return;
            }
            super.accept(connection);
        }

        private boolean isHeldByASpringTransaction(final IDatabaseConnection connection)
        {
            final Connection jdbcConnection;
            try
            {
                jdbcConnection = connection.getConnection();
            } catch (final SQLException e)
            {
                log.debug("AutoCommitOffWarning: could not read the JDBC connection", e);
                return false;
            }
            if (jdbcConnection == null)
            {
                return false;
            }
            final Connection target = springConnectionProxies.targetOf(jdbcConnection);
            return springConnectionProxies.isTransactionBound(jdbcConnection, target);
        }

        @Override
        boolean isFirstWarningAbout(final IDatabaseTester databaseTester)
        {
            return TEST_CLASSES_WARNED_IN_THE_JVM.isFirstWarningFor(testClass);
        }

        @Override
        void warnThatAutoCommitIsOff(final IDatabaseTester databaseTester)
        {
            log.warn("The connection that the database tester of {}, a {}, runs onSetup() and"
                    + " onTearDown() on has autocommit off. " + WHAT_AUTOCOMMIT_OFF_DOES
                    + " dbUnit logs this warning once for a test class. " + SEE_AUTOCOMMIT,
                    testClass.getName(), databaseTester.getClass().getName());
        }
    }
}
