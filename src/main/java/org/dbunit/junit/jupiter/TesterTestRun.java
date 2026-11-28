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
package org.dbunit.junit.jupiter;

import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import org.dbunit.IDatabaseTester;
import org.dbunit.IOperationListener;
import org.dbunit.database.IDatabaseConnection;
import org.dbunit.database.connection.AutoCommitOffWarning;
import org.dbunit.database.connection.ClosedConnectionHandedOutWarning;
import org.dbunit.database.connection.ConnectionOwnership;
import org.dbunit.database.connection.LeftOpenConnectionWarning;
import org.dbunit.database.connection.TestScopedConnection;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Runs one test of {@link DbUnitExtension} against the {@link IDatabaseTester} of the test class:
 * the tester's own {@code onSetup()} before the test method and {@code onTearDown()} after it,
 * as {@code DbUnitExtension} ran them in 3.5.0, with the row count check around them (see
 * {@link TesterLifecycle}), and the connection the run resolved itself closed after the test.
 *
 * <p>The tester's {@link IOperationListener} is wrapped for the test by a
 * {@link BaselineOperationListener} and put back when the test is over, so the row count check
 * baseline is taken from the connection {@code onSetup()} retrieves, and a tester shared across
 * tests carries nothing onto the next one. A tester that does not report the listener it carries,
 * so the listener can be neither read to wrap nor compared to put back, is left as it is: the
 * baseline is then taken from a connection this run resolves.
 *
 * <p>The connection {@code onSetup()} retrieves stays the tester's listener's to close or to keep
 * open, as in 3.5.0. A connection this run resolved itself is closed after the test, unless the
 * tester is known to hand out one fixed connection, see {@link FixedConnectionCheck}, or its
 * listener is the no-op listener, which says that something else manages its connections; see
 * {@link ConnectionOwnership}.
 *
 * <p>Each connection that {@code onSetup()} or {@code onTearDown()} retrieves is checked for the
 * two misconfigurations that go without a word otherwise, as {@code DefaultPrepAndExpectedTestCase}
 * checks its own: autocommit off, which leaves the writes of the operations uncommitted, see
 * {@link AutoCommitOffWarning}, and a connection left open that a tester building a new one on
 * every call leaves for nothing to close, see {@link LeftOpenConnectionWarning}. Each warns once
 * for a tester, and the extension asks for the warnings only from the first test of a class, so a
 * tester built afresh for every test does not repeat them in every test of the class.
 *
 * @author Jeff Jensen
 * @since 3.6.0
 */
class TesterTestRun
{
    private static final Logger log = LoggerFactory.getLogger(TesterTestRun.class);

    private final IDatabaseTester tester;
    private final TestScopedConnection testScopedConnection;
    private final TesterLifecycle lifecycle;
    private final ClosedConnectionHandedOutWarning closedConnectionWarning;
    private final AutoCommitOffWarning autoCommitOffWarning;
    private final LeftOpenConnectionWarning leftOpenConnectionWarning;
    private final boolean warnAboutConnections;

    private boolean beforeTestRan;
    private boolean afterTestRan;
    private BaselineOperationListener installedListener;
    private IOperationListener listenerToRestore;

    /**
     * Creates the run for one test. Wraps the tester's operation listener when the tester reports
     * it, which {@link #afterTest(boolean)}, or {@link #releaseIfAfterTestDidNotRun()}, puts back.
     *
     * @param tester The tester to drive.
     * @param warnAboutConnections Whether to warn about a connection that {@code onSetup()} or
     *            {@code onTearDown()} retrieves with autocommit off, or that is left open with
     *            nothing to close it.
     * @param inSpringTestTransaction Supplies whether a Spring test-managed transaction is
     *            active, in which an enabled row count check fails the test.
     */
    TesterTestRun(final IDatabaseTester tester, final boolean warnAboutConnections,
            final BooleanSupplier inSpringTestTransaction)
    {
        this.tester = tester;
        this.warnAboutConnections = warnAboutConnections;
        this.closedConnectionWarning = new ClosedConnectionHandedOutWarning(() -> tester);
        final FixedConnectionCheck handsOutOneFixedConnection = new FixedConnectionCheck(tester);
        final ConnectionOwnership ownership = new ConnectionOwnership(
                () -> !handsOutOneFixedConnection.getAsBoolean(), this::testersOperationListener);
        this.autoCommitOffWarning = new AutoCommitOffWarning(() -> tester);
        this.leftOpenConnectionWarning = new LeftOpenConnectionWarning(ownership, () -> tester);
        final Consumer<IDatabaseConnection> onAcquired =
                closedConnectionWarning.andThen(this::notifyTesterListenerOfRetrieval);
        this.testScopedConnection =
                new TestScopedConnection(() -> tester.getConnection(), ownership, onAcquired);
        this.lifecycle = new TesterLifecycle(tester, testScopedConnection,
                this::isInstalledListenerInPlace, inSpringTestTransaction);
        if (exposesOperationListener(tester))
        {
            installOperationListener();
        } else
        {
            log.debug("{} reports no operation listener, so its operation listener cannot be"
                    + " read to wrap and put back; leaving it as it is.",
                    tester.getClass().getName());
        }
    }

    /**
     * Creates the run for one test that is not in a Spring test-managed transaction.
     *
     * @param tester The tester to drive.
     * @param warnAboutConnections Whether to warn about a connection that {@code onSetup()} or
     *            {@code onTearDown()} retrieves with autocommit off, or that is left open with
     *            nothing to close it.
     */
    TesterTestRun(final IDatabaseTester tester, final boolean warnAboutConnections)
    {
        this(tester, warnAboutConnections, () -> false);
    }

    /**
     * Returns whether {@code tester} reports the listener it carries, which
     * {@link #installOperationListener()} needs to wrap it and {@link #restoreOperationListener()}
     * to put it back: {@link IDatabaseTester#getOperationListener()} returns one, as
     * {@link org.dbunit.AbstractDatabaseTester} always does; the default method reports none.
     * Replacing the listener of a tester that reports none would discard the one it has, and
     * leave the replacement on it for good.
     */
    private static boolean exposesOperationListener(final IDatabaseTester tester)
    {
        return tester.getOperationListener() != null;
    }

    /**
     * Returns the tester's own listener: the one this run's wrapper forwards to, so
     * {@link ConnectionOwnership} sees the no-op listener a tester was given through it.
     */
    private IOperationListener testersOperationListener()
    {
        return withoutRunListener(tester.getOperationListener());
    }

    /**
     * Returns whether the {@link BaselineOperationListener} {@link #installOperationListener()}
     * put on the tester still hears its callbacks: the tester still carries it. False when none
     * was installed, and when the tester does not carry it - one whose
     * {@code setOperationListener()} ignores it, say - as the tester's {@code onSetup()} would
     * then never pass its connection on for the row count check baseline.
     */
    private boolean isInstalledListenerInPlace()
    {
        return installedListener != null && tester.getOperationListener() == installedListener;
    }

    /**
     * Calls {@link IOperationListener#connectionRetrieved(IDatabaseConnection)} on the tester's
     * own listener for a connection this run resolved itself rather than through the tester's
     * {@code onSetup()}/{@code onTearDown()}, which would have notified it. That callback is the
     * documented place to configure a connection's {@code DatabaseConfig}, for example to enable
     * the row count check, so skipping it here would leave a check enabled that way running on
     * one route and silently off on another. This run's own listener is bypassed: it would offer
     * the connection to the baseline capture again.
     */
    private void notifyTesterListenerOfRetrieval(final IDatabaseConnection connection)
    {
        final IOperationListener testersOwnListener =
                withoutRunListener(tester.getOperationListener());
        if (testersOwnListener == null)
        {
            return;
        }
        testersOwnListener.connectionRetrieved(connection);
    }

    /**
     * Wraps the tester's operation listener in a {@link BaselineOperationListener}, so that the
     * row count check baseline can be captured from whatever connection {@code onSetup()}
     * retrieves on its own. The tester's own listener keeps every callback, and so every close,
     * it had in the 3.5.0 lifecycle. {@link #restoreOperationListener()} puts the tester's own
     * listener back once the test is over.
     */
    private void installOperationListener()
    {
        listenerToRestore = withoutRunListener(tester.getOperationListener());
        installedListener = new BaselineOperationListener(listenerToRestore,
                this::onListenerConnectionRetrieved);
        tester.setOperationListener(installedListener);
    }

    /**
     * Returns {@code listener} with a wrapper a run installed on an earlier test peeled off, so
     * re-wrapping a tester shared across tests does not nest one layer per test. Anything else
     * is returned as it is.
     */
    private static IOperationListener withoutRunListener(final IOperationListener listener)
    {
        if (listener instanceof BaselineOperationListener)
        {
            return ((BaselineOperationListener) listener).getDelegate();
        }
        return listener;
    }

    /**
     * Puts back the listener the tester carried before {@link #installOperationListener()},
     * unless something else has replaced the run's since - a test that installs a listener of its
     * own mid-test owns it, and the run's listener, left in its chain, is deactivated. A no-op
     * when nothing was installed, or it was already put back.
     */
    private void restoreOperationListener()
    {
        if (installedListener == null)
        {
            return;
        }
        installedListener.deactivate();
        if (tester.getOperationListener() == installedListener)
        {
            tester.setOperationListener(listenerToRestore);
        }
        installedListener = null;
    }

    /**
     * Runs when the tester's own {@code onSetup()}/{@code onTearDown()} retrieves a connection
     * and notifies the installed {@link BaselineOperationListener}: warns when the connection is
     * already closed, with autocommit off, or left open with nothing to close it, and offers it to {@link TesterRowCountCheck} for the piggybacked baseline
     * capture.
     */
    private void onListenerConnectionRetrieved(final IDatabaseConnection connection)
    {
        closedConnectionWarning.accept(connection);
        if (warnAboutConnections)
        {
            autoCommitOffWarning.accept(connection);
            leftOpenConnectionWarning.accept(connection);
        }
        lifecycle.adoptAndCaptureBaselineOnFirstConnection(connection);
    }

    /**
     * Runs {@link TesterLifecycle#before()}.
     *
     * <p>Runs the steps once for this run: a second call does nothing. A test class that registers
     * {@code DbUnitExtension} twice, for example with {@code @ExtendWith} and a
     * {@code @RegisterExtension} field, has two extension instances sharing the one run of the
     * test, and each of them calls this method.
     *
     * @throws Exception If any step fails.
     */
    void beforeTest() throws Exception
    {
        if (beforeTestRan)
        {
            log.debug("beforeTest() ignored: the steps already ran, so the extension is"
                    + " probably registered twice.");
            return;
        }

        beforeTestRan = true;
        lifecycle.before();
    }

    /**
     * Runs {@link TesterLifecycle#after(boolean)}, then closes the connection
     * {@link #testScopedConnection} memoized, if one was ever resolved, so a difference reported
     * by the row count check still leaves it closed.
     *
     * <p>When both the step and closing the connection fail, the step's failure is the one
     * thrown, with the close failure attached to it via
     * {@link Throwable#addSuppressed(Throwable)} rather than replacing it. The step's failure is
     * caught as {@link Throwable}, not just {@link Exception}, and rethrown with its original
     * static type preserved, so an {@link Error} also closes the connection.
     *
     * <p>Runs the steps once for this run: a second call does nothing, as the first one verified
     * and tore down. See {@link #beforeTest()}.
     *
     * @param testFailed Whether the test method itself already threw; when {@code true},
     *            verification is skipped so a difference does not mask the real failure.
     * @throws Exception If any step fails with a checked exception.
     * @throws Error If any step fails with an {@code Error}.
     */
    void afterTest(final boolean testFailed) throws Exception
    {
        if (afterTestRan)
        {
            log.debug("afterTest() ignored: the steps already ran, so the extension is"
                    + " probably registered twice.");
            return;
        }

        afterTestRan = true;
        try
        {
            runAfterStepThenRelease(testFailed);
        } finally
        {
            restoreOperationListener();
        }
    }

    private void runAfterStepThenRelease(final boolean testFailed) throws Exception
    {
        try
        {
            lifecycle.after(testFailed);
        } catch (final Throwable primaryFailure)
        {
            try
            {
                testScopedConnection.releaseUnlessAdopted();
            } catch (final Throwable closeFailure)
            {
                // a connection that rethrows the failure already in flight cannot have it
                // suppress itself
                if (closeFailure != primaryFailure)
                {
                    primaryFailure.addSuppressed(closeFailure);
                }
            }
            throw primaryFailure;
        }
        testScopedConnection.releaseUnlessAdopted();
    }

    /**
     * Closes the connection {@link #testScopedConnection} memoized, when
     * {@link #afterTest(boolean)} never ran, and puts the tester's listener back. A no-op when
     * {@link #afterTest(boolean)} already ran. Closes under the same
     * {@link ConnectionOwnership#mayClose()} rules as {@link #afterTest(boolean)}. A failure from
     * closing the connection, whether an {@link Exception} or an {@link Error}, does not stop
     * this method from restoring the tester's listener: it throws the first failure last and
     * attaches any later one to it as suppressed.
     *
     * @throws Exception If closing the connection fails.
     * @throws Error If closing the connection fails with an {@code Error}.
     */
    void releaseIfAfterTestDidNotRun() throws Exception
    {
        if (afterTestRan)
        {
            return;
        }
        Throwable failure = null;
        try
        {
            testScopedConnection.releaseUnlessAdopted();
        } catch (final Throwable releaseFailure)
        {
            failure = releaseFailure;
        }
        try
        {
            restoreOperationListener();
        } catch (final RuntimeException restoreFailure)
        {
            failure = withSuppressed(failure, restoreFailure);
        }
        throwIfFailed(failure);
    }

    /**
     * Returns {@code primary}, with {@code later} attached to it as suppressed, or {@code later}
     * itself when nothing has failed yet - so the first failure is the one that surfaces and a
     * cleanup step after it cannot replace it. A later failure that is the very instance of the
     * first is not attached, as a throwable cannot suppress itself.
     */
    private static Throwable withSuppressed(final Throwable primary, final Throwable later)
    {
        if (primary == null)
        {
            return later;
        }
        if (primary != later)
        {
            primary.addSuppressed(later);
        }
        return primary;
    }

    /**
     * Throws {@code failure} as the kind of throwable it is, an {@link Error} as an {@code Error}
     * and anything else as an {@link Exception}, which is all the steps of
     * {@link #releaseIfAfterTestDidNotRun()} can throw. Does nothing when nothing failed.
     */
    private static void throwIfFailed(final Throwable failure) throws Exception
    {
        if (failure instanceof Error)
        {
            throw (Error) failure;
        }
        if (failure != null)
        {
            throw (Exception) failure;
        }
    }
}
