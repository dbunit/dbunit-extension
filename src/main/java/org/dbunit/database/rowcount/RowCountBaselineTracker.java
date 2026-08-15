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
package org.dbunit.database.rowcount;

import java.sql.SQLException;
import java.util.concurrent.Callable;

import org.dbunit.DatabaseUnitException;
import org.dbunit.database.IDatabaseConnection;
import org.dbunit.dataset.IDataSet;

/**
 * Holds a {@link RowCountCheck} baseline across one caller's test lifecycle: resolves a
 * {@link RowCountCheck} from a connection's {@link org.dbunit.database.DatabaseConfig} for each
 * test, unless {@link #setRowCountCheck(RowCountCheck)} set one, captures a baseline,
 * verifies it later, and lets the baseline be discarded when a verify would be noise - e.g. the
 * caller's own test steps already failed, so the database is in an unknown state and a count
 * difference is not a finding worth its own report.
 * <p>
 * Holds no connection of its own; every method takes the connection to use, leaving
 * acquisition and closing entirely to the caller.
 * <p>
 * Safe to reuse across more than one test's lifecycle - e.g. one instance held by a
 * {@code DefaultPrepAndExpectedTestCase} that a dependency injection container shares: each
 * {@link #captureUnlessHeld(IDatabaseConnection, IDataSet...)} call that holds no baseline
 * resolves the {@link RowCountCheck} from the configuration of the connection that the caller
 * passes rather than reusing whatever an earlier test resolved, unless
 * {@link #setRowCountCheck(RowCountCheck)} set one - the tracker uses that one as-is for every
 * later test too, until a caller changes it or sets it to {@code null}.
 *
 * <p>This type is internal to dbUnit; it is public only for use across dbUnit's packages and
 * may change in a minor release.
 *
 * @author Jeff Jensen
 * @since 3.6.0
 */
public class RowCountBaselineTracker
{
    private RowCountCheck rowCountCheck;
    private boolean rowCountCheckSetExplicitly;
    private RowCountSnapshot baseline;

    /**
     * Checks that the check counts the tables of the given datasets, and then captures the
     * baseline, unless this tracker holds one that nothing has verified or discarded yet. It
     * checks the tables either way, so it checks the datasets of a later run on a held baseline
     * too: when the check counts a connection that names no schema in its current schema and
     * another schema holds a table of the datasets that the current schema lacks, it fails before
     * any count and captures no baseline. When that check fails, it also discards a held
     * baseline, as the run that left it never ended, and a later verification would report the
     * rows of that run on top of this failure. Without a held baseline, it resolves the
     * {@link RowCountCheck} from the {@link org.dbunit.database.DatabaseConfig} of the given
     * connection, unless {@link #setRowCountCheck(RowCountCheck)} set one, instead of reusing the
     * one that an earlier test on this instance resolved, and it checks the tables and captures
     * the baseline from one listing of the tables. A no-op that reads neither the connection nor
     * the datasets when the check is disabled.
     *
     * @param connection The connection to check and capture the baseline from.
     * @param dataSetsInUse The datasets whose tables the test sets up and verifies.
     * @throws DatabaseUnitException If another schema holds a table of the datasets that the
     *             current schema lacks, or if enumerating or filtering the tables fails.
     * @throws SQLException If reading the metadata or counting a table's rows fails.
     */
    public void captureUnlessHeld(final IDatabaseConnection connection,
            final IDataSet... dataSetsInUse) throws DatabaseUnitException, SQLException
    {
        final RowCountCheck check = resolveUnlessBaselineHeld(connection);
        captureUnlessHeld(check, connection, dataSetsInUse);
    }

    /**
     * Does what {@link #captureUnlessHeld(IDatabaseConnection, IDataSet...)} does, for datasets
     * that are costly to supply: it calls the supplier only when the check is enabled. A failure
     * of the supplier discards a held baseline too.
     *
     * @param connection The connection to check and capture the baseline from.
     * @param dataSetsInUse Supplies the datasets whose tables the test sets up and verifies.
     * @throws Exception If the supplier fails, or for the reasons that
     *             {@link #captureUnlessHeld(IDatabaseConnection, IDataSet...)} gives.
     */
    public void captureUnlessHeld(final IDatabaseConnection connection,
            final Callable<IDataSet[]> dataSetsInUse) throws Exception
    {
        final RowCountCheck check = resolveUnlessBaselineHeld(connection);
        IDataSet[] dataSets = new IDataSet[0];
        if (check.isEnabled())
        {
            try
            {
                dataSets = dataSetsInUse.call();
            } catch (final Throwable t)
            {
                baseline = null;
                throw t;
            }
        }
        captureUnlessHeld(check, connection, dataSets);
    }

    private void captureUnlessHeld(final RowCountCheck check,
            final IDatabaseConnection connection, final IDataSet... dataSetsInUse)
            throws DatabaseUnitException, SQLException
    {
        if (hasBaseline())
        {
            try
            {
                check.checkTablesInUse(connection, dataSetsInUse);
            } catch (final Throwable t)
            {
                baseline = null;
                throw t;
            }
            return;
        }

        baseline = check.capture(connection, dataSetsInUse);
    }

    /**
     * Returns the check for the next capture: the one that captured the held baseline, else the
     * one that {@link #setRowCountCheck(RowCountCheck)} set, else a new one from the
     * configuration of the connection.
     */
    private RowCountCheck resolveUnlessBaselineHeld(final IDatabaseConnection connection)
    {
        if (!hasBaseline() && !rowCountCheckSetExplicitly)
        {
            rowCountCheck = null;
        }
        return resolve(connection);
    }

    /**
     * Verifies the captured baseline against the given connection's current row counts, then
     * discards it, whether the verification passed or failed: a baseline is good for one
     * verification, so a later lifecycle on this instance that never captures one of its own is
     * not compared against the counts of the test before it. A no-op that never queries the
     * connection when no baseline was captured - the check is disabled,
     * {@link #captureUnlessHeld(IDatabaseConnection, IDataSet...)} was never called, or
     * {@link #discardBaseline()} was, or an earlier {@code verify} already used it.
     *
     * @param connection The connection to read the current row counts from.
     * @throws DatabaseUnitException If enumerating or filtering the tables fails, or if any
     *             table's row count no longer matches the baseline
     *             ({@link UnexpectedRowCountException}).
     * @throws SQLException If counting a table's rows fails.
     */
    public void verify(final IDatabaseConnection connection)
            throws DatabaseUnitException, SQLException
    {
        if (baseline == null)
        {
            return;
        }
        try
        {
            resolve(connection).verify(baseline, connection);
        } finally
        {
            baseline = null;
        }
    }

    /**
     * Discards the captured baseline, so a later {@link #verify(IDatabaseConnection)} call
     * skips silently instead of comparing against it.
     */
    public void discardBaseline()
    {
        baseline = null;
    }

    /**
     * Returns whether a baseline is currently held, so a caller can tell there is nothing to
     * verify - e.g. to skip acquiring a connection for {@link #verify(IDatabaseConnection)}
     * entirely - without needing one just to ask.
     *
     * @return {@code true} when a baseline was captured and neither consumed by
     *         {@link #verify(IDatabaseConnection)} or {@link #discardBaseline()} nor left
     *         uncaptured because the check was disabled.
     */
    public boolean hasBaseline()
    {
        return baseline != null;
    }

    private RowCountCheck resolve(final IDatabaseConnection connection)
    {
        if (rowCountCheck == null)
        {
            rowCountCheck =
                    new RowCountCheck(new RowCountCheckConfiguration(connection.getConfig()));
        }
        return rowCountCheck;
    }

    /**
     * Returns the {@link RowCountCheck} in use.
     *
     * @return The row count check, or {@code null} if none has been resolved or set yet.
     */
    public RowCountCheck getRowCountCheck()
    {
        return rowCountCheck;
    }

    /**
     * Sets the {@link RowCountCheck} to use, in place of the one otherwise resolved from the
     * configuration of a connection for each capture. A check set this way is used as-is for
     * every later test, until changed or set to {@code null}.
     *
     * @param rowCountCheck The row count check to use as-is, or {@code null} to resolve it
     *            from the connection's DatabaseConfig again for each capture.
     */
    public void setRowCountCheck(final RowCountCheck rowCountCheck)
    {
        this.rowCountCheck = rowCountCheck;
        this.rowCountCheckSetExplicitly = rowCountCheck != null;
    }
}
