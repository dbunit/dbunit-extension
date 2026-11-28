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

import java.sql.SQLException;
import java.util.function.BooleanSupplier;

import org.dbunit.AbstractDatabaseTester;
import org.dbunit.DatabaseUnitException;
import org.dbunit.DatabaseUnitRuntimeException;
import org.dbunit.IDatabaseTester;
import org.dbunit.database.IDatabaseConnection;
import org.dbunit.database.connection.TestScopedConnection;
import org.dbunit.database.rowcount.RowCountBaselineTracker;
import org.dbunit.database.rowcount.RowCountCheckConfiguration;
import org.dbunit.database.rowcount.UnexpectedRowCountException;
import org.dbunit.operation.DatabaseOperation;

/**
 * The row count check for {@link TesterLifecycle}: captures a baseline before
 * {@code onSetup()} and verifies it after {@code onTearDown()}, so a table the test left
 * dirty - one it should have cleaned and did not, or a reference table it wrongly cleaned -
 * fails the test. Whether the check is enabled is the connection's {@code DatabaseConfig}'s to
 * say, or the {@code dbunit.rowCountCheck} system property's.
 *
 * <p>Capturing that baseline needs a connection - to read whether the check is even enabled -
 * but resolving one just for that would cost a plain {@code JdbcDatabaseTester} an extra
 * physical connection every test, even when the check turns out disabled. So the baseline is
 * captured from whichever connection ends up cheapest:
 *
 * <ul>
 * <li>when {@link #canPiggybackBaselineOn(DatabaseOperation)} can prove {@code onSetup()} is
 * about to retrieve one on its own, {@link #adoptAndCaptureBaselineOnFirstConnection(IDatabaseConnection)}
 * piggybacks on that connection - via the {@link BaselineOperationListener} - so no connection
 * is resolved here at all;</li>
 * <li>otherwise - a custom {@link IDatabaseTester}, a {@link DatabaseOperation#NONE} setup
 * operation, a connection already in hand, or a tester
 * that cannot report its listener, leaving none to piggyback on - {@link #captureBaselineEagerly()}
 * resolves one eagerly, <em>before</em> {@code onSetup()}, but only when the check can be on
 * and the connection costs nothing: see {@link #captureBaselineEagerly()}.</li>
 * </ul>
 *
 * <p>Either way a baseline is always decided - captured, or found disabled - before the test
 * method runs; which route got there differs only in cost. {@link TesterLifecycle}
 * re-runs {@link #captureBaselineEagerly()} after {@code onSetup()} as a last-resort net for a
 * piggyback it trusted that still did not fire ({@link #isBaselineAttempted()} reports whether
 * that is needed).
 *
 * <p>Holds no connection of its own; every route takes the shared {@link TestScopedConnection}.
 * A connection resolved eagerly for a check that is disabled is released at once; see
 * {@link #captureBaselineEagerly()}.
 *
 * @author Jeff Jensen
 * @since 3.6.0
 */
class TesterRowCountCheck
{
    private final IDatabaseTester tester;
    private final TestScopedConnection connection;
    private final BooleanSupplier operationListenerInPlace;
    private final BooleanSupplier inSpringTestTransaction;
    private final RowCountBaselineTracker baselineTracker = new RowCountBaselineTracker();
    private final DefaultMethodOverrideCheck overrideCheck = new DefaultMethodOverrideCheck();

    private boolean baselineAttempted;

    /**
     * Creates the row count check for one test.
     *
     * @param tester The tester being driven.
     * @param connection The shared per-test connection holder.
     * @param operationListenerInPlace Supplies whether the {@link BaselineOperationListener}
     *            installed for this test still hears the tester's callbacks, read when the
     *            setup is about to run - false for a tester that cannot report its listener,
     *            where none was installed, and for one that does not carry it, such as a tester
     *            whose {@code setOperationListener()} ignores it.
     * @param inSpringTestTransaction Supplies whether a Spring test-managed transaction is
     *            active, in which the check cannot run, so an enabled check fails the test
     *            before it counts anything.
     */
    TesterRowCountCheck(final IDatabaseTester tester, final TestScopedConnection connection,
            final BooleanSupplier operationListenerInPlace,
            final BooleanSupplier inSpringTestTransaction)
    {
        this.inSpringTestTransaction = inSpringTestTransaction;
        this.tester = tester;
        this.connection = connection;
        this.operationListenerInPlace = operationListenerInPlace;
    }

    /**
     * Returns whether {@code onSetup()} can be trusted to retrieve a connection and notify
     * {@link BaselineOperationListener#connectionRetrieved(IDatabaseConnection)} on its own, so
     * the baseline can be captured from that connection via
     * {@link #adoptAndCaptureBaselineOnFirstConnection(IDatabaseConnection)} instead of
     * {@link #captureBaselineEagerly()} resolving a separate one just to find out whether the
     * check is even enabled.
     *
     * <p>True only when this is provably safe: the {@link BaselineOperationListener} installed on
     * the tester is still there to piggyback on, not replaced since by one that would never
     * pass the connection on, which would leave only a capture after {@code onSetup()} had
     * already inserted its rows; {@code tester} is dbUnit's own {@link AbstractDatabaseTester}
     * <em>and does not override {@code onSetup()}</em>,
     * so {@code executeOperation()} - known by reading its source, not by assuming it - runs and
     * calls {@code getConnection()} and notifies the listener <em>before</em> the operation
     * touches any data, whenever the operation is not {@link DatabaseOperation#NONE}; and no
     * connection is already in hand, since piggybacking on a second, different connection than one already in hand
     * would orphan the first rather than reuse it. A custom
     * {@link IDatabaseTester}, or an
     * {@link AbstractDatabaseTester} subclass that overrides {@code onSetup()} and might apply
     * the setup operation some other way, is never assumed to behave the same way -
     * {@link #captureBaselineEagerly()} runs for it instead, <em>before</em> {@code onSetup()},
     * so the baseline never picks up rows {@code onSetup()} inserts.
     *
     * @param resolvedSetUpOperation The setup operation {@code onSetup()} is about to run.
     * @return True when a piggyback is provably safe.
     */
    boolean canPiggybackBaselineOn(final DatabaseOperation resolvedSetUpOperation)
    {
        return operationListenerInPlace.getAsBoolean() && !connection.isResolved()
                && tester instanceof AbstractDatabaseTester && !testerOverridesOnSetup()
                && resolvedSetUpOperation != DatabaseOperation.NONE;
    }

    /**
     * Returns whether {@link #tester}'s runtime type overrides
     * {@link AbstractDatabaseTester#onSetup()} somewhere below {@link AbstractDatabaseTester}
     * itself, rather than inheriting it - in which case {@code onSetup()} is not guaranteed to
     * route through {@code executeOperation()} and notify the operation listener, so
     * {@link #canPiggybackBaselineOn(DatabaseOperation)} cannot trust it. Only reached once
     * {@link #canPiggybackBaselineOn(DatabaseOperation)} has established {@link #tester} is an
     * {@link AbstractDatabaseTester}, so the walk always terminates at that ceiling.
     */
    private boolean testerOverridesOnSetup()
    {
        return overrideCheck.declaresBelow(tester.getClass(), AbstractDatabaseTester.class,
                "onSetup");
    }

    /**
     * Eagerly resolves the shared connection and captures the baseline from it. The route taken
     * when {@link #canPiggybackBaselineOn(DatabaseOperation)} said no connection is coming from
     * {@code onSetup()} on its own, and, run again by {@link TesterLifecycle} after
     * {@code onSetup()}, the last-resort net for a piggyback that was trusted but never fired.
     *
     * <p>When this call resolved the connection and the check turns out disabled, nothing needs
     * the connection any more, so it is released at once under the same {@link
     * TestScopedConnection#release()} ownership rule as at the end of the test: a test holds no
     * connection it does not use while its method runs, which a bounded pool needs. A
     * connection already resolved before this call is left to the test.
     *
     * @throws Exception If resolving the connection, capturing the baseline or releasing the
     *             connection fails.
     */
    void captureBaselineEagerly() throws Exception
    {
        if (!mayResolveConnectionForBaseline())
        {
            baselineAttempted = true;
            return;
        }
        final boolean resolvedBefore = connection.isResolved();
        captureBaseline(connection.getConnection());
        final boolean needsNoConnection = !resolvedBefore && !baselineTracker.hasBaseline();
        if (needsNoConnection)
        {
            connection.release();
        }
    }

    /**
     * Returns whether a connection may be resolved to take the baseline: when the check can be
     * on, and a connection to read it from costs nothing. Whether the check is on is known
     * without a connection only from the {@code dbunit.rowCountCheck} system property, which
     * wins over every configuration. Without it, the connection's {@code DatabaseConfig} says,
     * and for a tester that opens a new connection on every call, a connection opened just to
     * read it is a cost the test would not have without the feature, for a check that is off by
     * default. So such a tester gets no baseline here unless the system property turns the check
     * on. A tester that reuses one connection hands it out again, so its configuration is read
     * at no cost. A connection already resolved is read as well.
     */
    private boolean mayResolveConnectionForBaseline()
    {
        if (connection.isResolved())
        {
            return true;
        }
        final Boolean systemPropertyEnabled = RowCountCheckConfiguration.getSystemPropertyEnabled();
        if (systemPropertyEnabled != null)
        {
            return systemPropertyEnabled;
        }
        return tester.isReusingConnection();
    }

    /**
     * Captures the baseline from {@code retrieved} - the tester's own, just retrieved by its
     * {@code onSetup()} - the first time this is called for the current test; a no-op on any
     * later call (e.g. {@code onTearDown()} later notifying the same listener). Memoizes
     * {@code retrieved} into the shared holder the same way {@link TestScopedConnection#getConnection()}
     * would, so every other caller this test - the later verify, a parameter injection, the
     * end-of-test close - reuses this exact connection.
     *
     * <p>Called only from {@link BaselineOperationListener}, which declares no checked
     * exceptions, so a failure here is wrapped in a {@link DatabaseUnitRuntimeException} rather
     * than a checked one.
     *
     * @param retrieved The connection the tester just retrieved.
     */
    void adoptAndCaptureBaselineOnFirstConnection(final IDatabaseConnection retrieved)
    {
        if (baselineAttempted)
        {
            return;
        }
        connection.adopt(retrieved);
        try
        {
            captureBaseline(retrieved);
        } catch (final DatabaseUnitException | SQLException e)
        {
            throw new DatabaseUnitRuntimeException(e);
        }
    }

    /**
     * Captures the baseline from {@code from}, marking a baseline as having been attempted
     * either way - including when {@code from} is {@code null} (e.g. a test double) or the
     * check turns out disabled - so a piggyback prediction is never retried nor second-guessed
     * later in the same test.
     */
    private void captureBaseline(final IDatabaseConnection from)
            throws DatabaseUnitException, SQLException
    {
        baselineAttempted = true;
        if (from == null)
        {
            return;
        }
        rejectEnabledCheckInSpringTestTransaction(from);
        baselineTracker.capture(from);
    }

    /**
     * Fails the test when the check is enabled and a Spring test-managed transaction is active:
     * the check counts the writes that the transaction rolls back as rows left behind, so it
     * would fail the test for a reason that its message cannot name.
     */
    private void rejectEnabledCheckInSpringTestTransaction(final IDatabaseConnection from)
    {
        if (!inSpringTestTransaction.getAsBoolean())
        {
            return;
        }
        final RowCountCheckConfiguration configuration =
                new RowCountCheckConfiguration(from.getConfig());
        if (configuration.isEnabled())
        {
            throw new IllegalStateException(SpringTestTransactionCheck.rowCountCheckFailure());
        }
    }

    /**
     * Returns whether a baseline capture has been attempted this test - captured, found
     * disabled, or found to have no connection. {@link TesterLifecycle} checks this
     * after {@code onSetup()} to decide whether the last-resort eager capture is still needed.
     *
     * @return True once a capture has been attempted.
     */
    boolean isBaselineAttempted()
    {
        return baselineAttempted;
    }

    /**
     * Verifies the captured baseline against the shared connection's current row counts, unless
     * no baseline was captured (the check is disabled, or there was no connection).
     *
     * @throws Exception If resolving the connection or verifying fails, including
     *             {@link UnexpectedRowCountException} on a mismatch.
     */
    void verify() throws Exception
    {
        if (!baselineTracker.hasBaseline())
        {
            return;
        }
        final IDatabaseConnection against = connection.getConnection();
        if (against == null)
        {
            return;
        }
        baselineTracker.verify(against);
    }
}
