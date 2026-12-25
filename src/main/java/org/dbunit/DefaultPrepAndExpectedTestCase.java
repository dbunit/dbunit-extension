/*
 *
 * The DbUnit Database Testing Framework
 * Copyright (C)2002-2008, DbUnit.org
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

import java.sql.DatabaseMetaData;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import org.dbunit.assertion.FailureHandler;
import org.dbunit.assertion.comparer.value.ValueComparer;
import org.dbunit.database.DatabaseConfig;
import org.dbunit.database.IDatabaseConnection;
import org.dbunit.database.IResultSetTableFactory;
import org.dbunit.database.QuotedColumnsTableMetaData;
import org.dbunit.database.connection.AutoCommitOffWarning;
import org.dbunit.database.connection.ClosedConnectionHandedOutWarning;
import org.dbunit.database.connection.ClosedFixedConnectionWarning;
import org.dbunit.database.connection.ConnectionOwnership;
import org.dbunit.database.connection.LeftOpenConnectionWarning;
import org.dbunit.database.connection.TestScopedConnection;
import org.dbunit.database.rowcount.RowCountBaselineTracker;
import org.dbunit.database.rowcount.RowCountCheck;
import org.dbunit.database.rowcount.RowCountDifference;
import org.dbunit.database.rowcount.UnexpectedRowCountException;
import org.dbunit.dataset.Column;
import org.dbunit.dataset.ColumnFilterTable;
import org.dbunit.dataset.CompositeDataSet;
import org.dbunit.dataset.DataSetException;
import org.dbunit.dataset.DefaultDataSet;
import org.dbunit.dataset.DefaultTableMetaData;
import org.dbunit.dataset.FilteredTableMetaData;
import org.dbunit.dataset.IDataSet;
import org.dbunit.dataset.ITable;
import org.dbunit.dataset.ITableMetaData;
import org.dbunit.dataset.SortedTable;
import org.dbunit.dataset.UncountedTableReader;
import org.dbunit.dataset.filter.DefaultColumnFilter;
import org.dbunit.operation.DatabaseOperation;
import org.dbunit.util.TableFormatter;
import org.dbunit.util.fileloader.DataFileLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Test case base class supporting prep data and expected data. Prep data is the
 * data needed for the test to run. Expected data is the data needed to compare
 * if the test ran successfully.
 * <p>
 * configureTest(), setupData(), verifyData(), and cleanupData() share one
 * {@link org.dbunit.database.IDatabaseConnection} for a test's lifecycle,
 * acquired lazily on first use and closed once by cleanupData(), instead of
 * each acquiring (and often closing) its own. Calling any of those methods
 * without an eventual cleanupData() call - e.g. testing them individually
 * rather than through preTest()/postTest() - leaves that connection open.
 * <p>
 * If databaseTester is configured with a
 * {@link org.dbunit.database.CachingConnectionProvider} shared across test
 * methods, pair databaseTester with
 * {@link IOperationListener#NO_OP_OPERATION_LISTENER}, as the provider needs
 * anyway, or set {@link #setCloseConnectionAfterTest(boolean)} to false, so
 * cleanupData() does not close a connection other tests still expect to
 * reuse; the provider's owner is then responsible for closing it once,
 * itself, when the whole run finishes. The no-op listener as this instance's
 * own {@link #getOperationListener()} leaves the connection open too.
 * <p>
 * Leaving the connection open requires a databaseTester that hands out the
 * same connection on repeated calls, as one over a CachingConnectionProvider or
 * over one fixed connection does. With one that hands out a new connection each
 * time, such as a {@link JdbcDatabaseTester} without a CachingConnectionProvider
 * or a {@link DataSourceDatabaseTester} or {@link JndiDatabaseTester} over a
 * connection pool, nothing closes the connection left open. An instance used
 * for one test leaves one open after it. An instance reused across tests keeps
 * one for its next test, and leaves
 * another open each time a failure makes this class forget the connection so
 * that the next step acquires another, as a failed clean up, a failed row
 * count check, a failure to set up a new connection, or a failure to capture
 * the row count baseline on a connection acquired for it does. A failure of
 * the test steps, of the verification, or of setupData() alone keeps the
 * connection. This class logs a warning when it
 * detects a {@link JdbcDatabaseTester} without a CachingConnectionProvider in
 * that situation, and when a {@link DataSourceDatabaseTester} or
 * {@link JndiDatabaseTester} without one hands a test that leaves its connection
 * open a new connection of a database while a connection of the database that an
 * earlier test left open is still open, whichever data source handed it out. A
 * connection of Spring's TransactionAwareDataSourceProxy, not of another proxy
 * such as LazyConnectionDataSourceProxy, that a
 * test acquired inside a Spring transaction gets no warning, as the transaction
 * manager closes it when the transaction ends.
 * <p>
 * Closing the connection is as much a mistake for a databaseTester that hands
 * out the same connection again. A {@link DefaultDatabaseTester} over one fixed
 * connection has no way to replace it once closed, so every later test that
 * uses the databaseTester finds it closed, and one over a
 * {@link org.dbunit.database.CachingConnectionProvider} gets a new connection
 * for each test. This class logs a warning when it gets a connection that is
 * already closed, and when it is about to close the still open connection of a
 * DefaultDatabaseTester for a second test, as a databaseTester built for one
 * test is right to have its connection closed. The no-op listener on the
 * databaseTester or {@link #setCloseConnectionAfterTest(boolean)} set to false
 * prevents it. A
 * {@link org.dbunit.database.DatabaseDataSourceConnection} is not a fixed
 * connection in this sense: closing it closes its JDBC connection, which a
 * pooling DataSource takes back into its pool, and its next getConnection()
 * checks out another, so a databaseTester over one keeps the default listener,
 * closes its connection after each test, and gets no warning.
 * <p>
 * This class tells the databaseTester's own {@link IOperationListener} about
 * the shared connection through {@link IOperationListener#connectionRetrieved}
 * when it acquires the connection, before the row count check baseline or any
 * other step reads the connection's configuration, and again before each of
 * setupData()'s and cleanupData()'s operations. A listener that configures
 * every connection therefore runs here as it does when the tester drives
 * onSetup() and onTearDown() itself. The listener never hears that an
 * operation finished, as this class decides when the shared connection closes.
 * <p>
 * The connection must be in autocommit mode. The setup and teardown
 * operations run here (CLEAN_INSERT, DELETE_ALL, ...) do not manage a
 * transaction of their own, and {@link org.dbunit.operation.TransactionOperation}
 * refuses a connection whose autocommit is already off, so on a
 * non-autocommit connection dbUnit does not commit the prep and teardown
 * writes, and it ends no transaction it did not begin: they are invisible to
 * any other connection until the connection's owner ends the transaction,
 * and - with {@link #setCloseConnectionAfterTest(boolean)} false - held as
 * locks on a connection the database's idle-in-transaction timeout may
 * terminate mid-run. This class logs a warning, once for a databaseTester,
 * when it detects such a connection.
 * <p>
 * The {@code verifyData()} method hands assertion failures to
 * {@link org.dbunit.assertion.DefaultFailureHandler} by default, which throws
 * on the first mismatch found. Set {@link #setFailureHandler(FailureHandler)}
 * to, for example, a {@link org.dbunit.assertion.DiffCollectingFailureHandler}
 * to collect every {@link org.dbunit.assertion.Difference} instead; that is
 * not the default since most tests want to keep failing fast.
 * <p>
 * Not thread-safe. An instance holds the state of one test at a time: its
 * datasets, verify table definitions, shared connection, and row count
 * baseline. Use one instance
 * per concurrently running test, for example a Spring prototype bean, or turn
 * off parallel execution for tests that share an instance, such as one in a
 * static field. Otherwise concurrent tests overwrite each other's datasets and
 * close each other's connection.
 *
 * @see "org.dbunit.DefaultPrepAndExpectedTestCaseDiIT, a composition-based (DI) usage example in the test sources"
 * @see "org.dbunit.DefaultPrepAndExpectedTestCaseExtIT, an inheritance-based usage example in the test sources"
 *
 * @author Jeff Jensen jeffjensen AT users.sourceforge.net
 * @author Last changed by: $Author$
 * @version $Revision$ $Date$
 * @since 2.4.8
 */
public class DefaultPrepAndExpectedTestCase extends DBTestCase
        implements PrepAndExpectedTestCase
{
    private static final Logger log = LoggerFactory.getLogger(DefaultPrepAndExpectedTestCase.class);

    private static final String DATABASE_TESTER_IS_NULL_MSG =
            "databaseTester is null; must configure or set it first";

    /** Message prefix used for wrapped test failures. */
    public static final String TEST_ERROR_MSG = "DbUnit test error.";

    private IDatabaseTester databaseTester;
    private DataFileLoader dataFileLoader;

    /**
     * Whether lookupFeatureValue() and cleanupData() close the connection
     * they are done with; false when databaseTester shares a
     * CachingConnectionProvider across test methods and this instance must
     * not close a connection other tests still expect to reuse. The no-op
     * operation listener leaves the connection open even when this is true,
     * see {@link #getOwnershipListener()}.
     *
     * @since 3.4.0
     */
    private boolean closeConnectionAfterTest = true;

    // per test data
    private IDataSet prepDataSet = new DefaultDataSet();
    private IDataSet expectedDataSet = new DefaultDataSet();
    private VerifyTableDefinition[] verifyTableDefs = {};

    /**
     * The failure of the last configureTest(), until a setter or a later
     * configureTest() sets test data; null when there is none.
     *
     * @since 3.5.4
     */
    private Throwable configureTestFailure;

    /**
     * Decides whether this instance may close the connection it shares across a
     * test's lifecycle. It reads {@link #closeConnectionAfterTest} and
     * {@link #getOwnershipListener()} each time it is asked, as both can still
     * change after construction.
     *
     * @since 3.6.0
     */
    private final ConnectionOwnership connectionOwnership =
            new ConnectionOwnership(() -> closeConnectionAfterTest,
                    this::getOwnershipListener);

    /**
     * Warns, once the databaseTester serves a second test, that the connection
     * it may hand out again is going to be closed. Told when each lifecycle of
     * this instance ends, at the end of {@link #cleanupData()}, so that an
     * instance reused across tests counts each test once.
     *
     * @since 3.6.0
     */
    private final ClosedFixedConnectionWarning closedFixedConnectionWarning =
            new ClosedFixedConnectionWarning(connectionOwnership,
                    this::getDatabaseTester);

    /**
     * Connection shared by setupData()/verifyData()/cleanupData() for one
     * test's lifecycle instead of each acquiring (and often closing) its own:
     * acquired lazily on first use through {@link #getReusableConnection()},
     * closed once by cleanupData() unless {@link #connectionOwnership} leaves
     * it open for another owner, and acquired again when it was closed in
     * between. The warnings of {@link #newConnectionWarnings()} check each
     * connection it acquires.
     *
     * @since 3.6.0
     */
    private final TestScopedConnection reusableConnectionHolder =
            new TestScopedConnection(this::acquireConnection,
                    connectionOwnership, newConnectionWarnings());

    /**
     * isCaseSensitiveTableNames as resolved by configureTest(), cached so
     * cleanupData() does not need a second connection just to re-read this
     * same DatabaseConfig feature flag.
     *
     * @since 3.4.0
     */
    private Boolean cachedIsCaseSensitiveTableNames;

    /**
     * Manages the row count check baseline used by preTest() and cleanupData()
     * to detect a table the test left dirty - either one it should have cleaned
     * up and did not, or a reference table it wrongly cleaned.
     *
     * @since 3.6.0
     */
    private final RowCountBaselineTracker rowCountBaselineTracker =
            new RowCountBaselineTracker();

    private ExpectedDataSetAndVerifyTableDefinitionVerifier expectedDataSetAndVerifyTableDefinitionVerifier =
            new DefaultExpectedDataSetAndVerifyTableDefinitionVerifier();

    /**
     * FailureHandler for verifyData()'s assertion failures. Null (the
     * default) leaves compareData() using
     * {@link org.dbunit.Assertion#assertWithValueComparer(ITable, ITable, Column[], ValueComparer, Map)}'s
     * own {@link org.dbunit.assertion.DefaultFailureHandler}, configured with
     * the additionalColumnInfo computed by {@link #makeAdditionalColumnInfo};
     * that default is intentional so most tests keep failing fast on the
     * first mismatch. Set this, for example to a
     * {@link org.dbunit.assertion.DiffCollectingFailureHandler}, only when a
     * test needs to collect every {@link org.dbunit.assertion.Difference}
     * instead.
     *
     * @since 3.5.0
     */
    private FailureHandler failureHandler;

    final TableFormatter tableFormatter = new TableFormatter();

    /** Create new instance. */
    public DefaultPrepAndExpectedTestCase()
    {
    }

    /**
     * Create new instance with specified dataFileLoader and databaseTester.
     *
     * @param dataFileLoader
     *            Load to use for loading the data files.
     * @param databaseTester
     *            Tester to use for database manipulation.
     */
    public DefaultPrepAndExpectedTestCase(final DataFileLoader dataFileLoader,
            final IDatabaseTester databaseTester)
    {
        this.dataFileLoader = dataFileLoader;
        this.databaseTester = databaseTester;
    }

    /**
     * Create new instance with specified dataFileLoader and databaseTester.
     *
     * @param dataFileLoader
     *            Load to use for loading the data files.
     * @param databaseTester
     *            Tester to use for database manipulation.
     * @param closeConnectionAfterTest
     *            Whether or not to close the database connection after each test.
     *
     * @since 3.4.0
     */
    public DefaultPrepAndExpectedTestCase(final DataFileLoader dataFileLoader,
            final IDatabaseTester databaseTester,
            final boolean closeConnectionAfterTest)
    {
        this.dataFileLoader = dataFileLoader;
        this.databaseTester = databaseTester;
        this.closeConnectionAfterTest = closeConnectionAfterTest;
    }

    /**
     * Create new instance with specified test case name.
     *
     * @param name
     *            The test case name.
     */
    public DefaultPrepAndExpectedTestCase(final String name)
    {
        super(name);
    }

    /**
     * {@inheritDoc} This implementation returns the databaseTester set by the
     * test.
     */
    @Override
    public IDatabaseTester newDatabaseTester() throws Exception
    {
        // questionable, but there is not a "setter" for any parent...
        return databaseTester;
    }

    /**
     * {@inheritDoc} Returns the prep dataset.
     * <p>
     * The setup loads the dataset that this method returns, while the teardown
     * operation cleans the tables of the datasets that
     * {@link #setPrepDs(IDataSet)} and {@link #setExpectedDs(IDataSet)} set, or
     * that preTest() loads from the files. So the teardown does not clean the
     * tables of a dataset that only an override of this method supplies, and
     * their rows stay for the next test. Prefer {@link #setPrepDs(IDataSet)} to
     * an override.
     */
    @Override
    public IDataSet getDataSet() throws Exception
    {
        return prepDataSet;
    }

    /**
     * {@inheritDoc}
     * <p>
     * Executes against the connection shared with setupData(), verifyData()
     * and cleanupData() for this test's lifecycle rather than a fresh one,
     * and leaves it open; cleanupData() closes it. See #800.
     * <p>
     * A null argument means none. When this fails, for example because a data
     * file is missing or invalid, this instance is left with no prep data,
     * expected data, or verify table definitions, so a cleanupData() that
     * follows cleans nothing left over from an earlier test. The shared
     * connection it acquired is released too. A verifyData() that follows fails
     * and names this failure, and a cleanupData() that follows does nothing
     * without a connection, rather than acquire another one. A connection that
     * an earlier lifecycle step had already acquired is left for cleanupData()
     * to release, and one that this instance leaves open for another owner is
     * kept for the steps that follow.
     */
    @Override
    public void configureTest(
            final VerifyTableDefinition[] verifyTableDefinitions,
            final String[] prepDataFiles, final String[] expectedDataFiles)
            throws Exception
    {
        log.debug("configureTest: saving instance variables");

        final boolean acquiredConnectionHere = !isSharingConnection();
        try
        {
            final boolean isCaseSensitiveTableNames = lookupFeatureValue(
                    DatabaseConfig.FEATURE_CASE_SENSITIVE_TABLE_NAMES);
            log.debug("configureTest: using case sensitive table names={}",
                    isCaseSensitiveTableNames);

            final IDataSet newPrepDataSet = makeCompositeDataSet(prepDataFiles,
                    "prep", isCaseSensitiveTableNames);
            final IDataSet newExpectedDataSet = makeCompositeDataSet(
                    expectedDataFiles, "expected", isCaseSensitiveTableNames);

            this.cachedIsCaseSensitiveTableNames = isCaseSensitiveTableNames;
            this.prepDataSet = newPrepDataSet;
            this.expectedDataSet = newExpectedDataSet;
            this.verifyTableDefs = verifyTableDefinitions == null
                    ? new VerifyTableDefinition[0]
                    : verifyTableDefinitions;
            this.configureTestFailure = null;
        } catch (final Throwable t)
        {
            clearPerTestData();
            configureTestFailure = t;
            if (acquiredConnectionHere && connectionOwnership.mayClose())
            {
                closeReusableConnectionSuppressing(t);
            }
            throw t;
        }
    }

    /**
     * Returns whether the last configureTest() failed and left neither test
     * data nor a connection behind, so that cleanupData() has nothing to do. It
     * would otherwise acquire another connection, and a failure of its own could
     * hide the one of configureTest().
     */
    private boolean hasNothingConfigured()
    {
        return configureTestFailure != null && !isSharingConnection();
    }

    /**
     * Returns whether a step of this test's lifecycle has acquired the shared
     * connection, without acquiring one.
     */
    private boolean isSharingConnection()
    {
        return reusableConnectionHolder.peekConnection() != null;
    }

    /**
     * Empties the per-test data, so that a cleanupData() following a failed
     * configureTest() runs against nothing rather than against a mix of the
     * new prep data and the previous test's expected data.
     */
    private void clearPerTestData()
    {
        this.prepDataSet = new DefaultDataSet();
        this.expectedDataSet = new DefaultDataSet();
        this.verifyTableDefs = new VerifyTableDefinition[0];
    }

    private boolean lookupFeatureValue(final String featureName)
            throws Exception
    {
        final boolean acquiredConnectionHere = !isSharingConnection();
        try
        {
            final IDatabaseConnection reusableConnection =
                    getReusableConnection();
            final DatabaseConfig config = reusableConnection.getConfig();
            return config.getFeature(featureName);
        } catch (final Exception e)
        {
            if (acquiredConnectionHere)
            {
                closeReusableConnectionSuppressing(e);
            }
            throw e;
        }
    }

    /**
     * Makes the warnings about a newly acquired connection. Each reads the
     * databaseTester when it runs, as the databaseTester can change between
     * tests.
     *
     * @return The warnings, run in turn on each connection acquired.
     */
    private Consumer<IDatabaseConnection> newConnectionWarnings()
    {
        final AutoCommitOffWarning autoCommitOffWarning =
                new AutoCommitOffWarning(this::getDatabaseTester);
        final ClosedConnectionHandedOutWarning closedConnectionHandedOutWarning =
                new ClosedConnectionHandedOutWarning(this::getDatabaseTester);
        final LeftOpenConnectionWarning leftOpenConnectionWarning =
                new LeftOpenConnectionWarning(connectionOwnership,
                        this::getDatabaseTester);
        return autoCommitOffWarning.andThen(closedConnectionHandedOutWarning)
                .andThen(leftOpenConnectionWarning)
                .andThen(closedFixedConnectionWarning);
    }

    /**
     * Return the connection shared by lookupFeatureValue(), setupData(),
     * verifyData() and cleanupData() for the current test's lifecycle,
     * acquiring it on first use instead of a fresh connection at each step.
     * <p>
     * The connection can be closed behind this instance's back: by the test, or,
     * when it is kept across test methods for another owner, by a pool
     * max-lifetime or reap, a bounced application context, or a
     * {@link org.dbunit.database.CachingConnectionProvider#close()}. A closed
     * one is discarded here before it is handed back, so the call acquires
     * another from databaseTester - letting a
     * {@link org.dbunit.database.CachingConnectionProvider} behind it supply a
     * live replacement - rather than this instance reusing a connection every
     * later lifecycle step would only fail on. Whether it is closed is what
     * {@link java.sql.Connection#isClosed()} reports, which is cheap and free of
     * side effects. A connection the server dropped before the driver noticed
     * reads open, so this method hands it back and the next statement on it
     * fails; {@link #closeReusableConnectionSuppressing(Throwable)} then forgets
     * it, so the following test acquires another.
     *
     * @return The shared connection.
     * @throws Exception On dbUnit errors.
     * @since 3.4.0
     */
    private IDatabaseConnection getReusableConnection() throws Exception
    {
        return reusableConnectionHolder.getConnection();
    }

    /**
     * Acquire the connection {@link #getReusableConnection()} shares: the
     * databaseTester's connection, which this tells the databaseTester's own
     * listener about first, as the tester does when it drives onSetup() itself,
     * and then applies {@link #setUpDatabaseConfig(DatabaseConfig)} to, as
     * {@link #getConnection()} does, so this instance's values win over what the
     * listener sets. Every step gets the connection through here, so the
     * listener has run before any of them reads the connection's configuration.
     * <p>
     * {@link #getConnection()} cannot release a connection whose configuration
     * fails to apply, for example because a subclass's setUpDatabaseConfig()
     * sets a property to a value of the wrong type, so one the databaseTester
     * hands out afresh on each call would be referenced by nothing and leak.
     * This releases it, closing it only when {@link #cleanupData()} would,
     * before the failure propagates.
     *
     * @return The connection, configured.
     * @throws Exception
     *             If there is no databaseTester, it supplies no connection, its
     *             listener fails, or applying the configuration fails.
     */
    private IDatabaseConnection acquireConnection() throws Exception
    {
        final IDatabaseTester tester = getDatabaseTester();
        if (tester == null)
        {
            throw new IllegalStateException(DATABASE_TESTER_IS_NULL_MSG);
        }

        final IDatabaseConnection acquired = tester.getConnection();
        if (acquired == null)
        {
            throw new IllegalStateException("The database tester, a "
                    + tester.getClass().getName() + ", returned null from"
                    + " getConnection(); the test's setup, verification, and"
                    + " teardown need a connection.");
        }
        try
        {
            tellTestersListenerAboutConnection(acquired);
            setUpDatabaseConfig(acquired.getConfig());
        } catch (final Throwable t)
        {
            reusableConnectionHolder.adopt(acquired);
            closeReusableConnectionSuppressing(t);
            throw t;
        }
        return acquired;
    }

    /**
     * Returns the listener that {@link #connectionOwnership} consults to decide
     * whether this instance may close the shared connection. The no-op listener
     * is the established signal that a connection is managed elsewhere, as for a
     * tester over a {@link org.dbunit.database.CachingConnectionProvider} or a
     * fixed connection, and a caller sets it on whichever it controls: the
     * tester it hands this instance, or - for a subclass - this instance's own
     * {@link #getOperationListener()}. Either one being the no-op listener
     * therefore wins.
     *
     * @return The no-op listener if either listener is it, otherwise this
     *         instance's own listener.
     * @since 3.6.0
     */
    private IOperationListener getOwnershipListener()
    {
        final IOperationListener testersListener = getTestersListener();
        if (testersListener == IOperationListener.NO_OP_OPERATION_LISTENER)
        {
            return testersListener;
        }
        return getOperationListener();
    }

    /**
     * Returns the databaseTester's own listener.
     *
     * @return The listener, or null when databaseTester is not set or cannot
     *         report its listener.
     * @since 3.6.0
     */
    private IOperationListener getTestersListener()
    {
        final IDatabaseTester tester = getDatabaseTester();
        return tester == null ? null : tester.getOperationListener();
    }

    /**
     * Release the connection shared by lookupFeatureValue(), setupData(),
     * verifyData() and cleanupData(), if one was acquired: closes it and
     * forgets it by default; when {@link #connectionOwnership} leaves it open
     * for another owner, keeps it, so a later lifecycle step's
     * getReusableConnection() call keeps reusing it rather than acquiring - and
     * silently orphaning - another one, even without a
     * {@link org.dbunit.database.CachingConnectionProvider} backing
     * databaseTester.
     *
     * @throws Exception On close errors.
     * @since 3.4.0
     */
    private void closeReusableConnection() throws Exception
    {
        reusableConnectionHolder.release();
    }

    /**
     * Close the reusable connection, attaching any close failure, an
     * {@link Error} included, to the given primary throwable via
     * {@link Throwable#addSuppressed(Throwable)} rather than letting it
     * replace and hide the primary, unless the close failure is the primary
     * itself, which a throwable cannot suppress. Mirrors the exception safety
     * of {@link #runTest} and {@code DatabaseTestCase.tearDown(Throwable)}.
     * <p>
     * Only ever called from a lifecycle step that has already failed, so it
     * also forgets the shared connection when {@link #closeReusableConnection()}
     * left it open for another owner: a step that just threw may have broken
     * it, so the next {@link #getReusableConnection()} acquires another rather
     * than reusing it. Any
     * {@link org.dbunit.database.CachingConnectionProvider} behind
     * {@code databaseTester} still owns closing it.
     *
     * @param primary
     *            The exception already in flight to attach a close failure
     *            to.
     * @since 3.4.0
     */
    private void closeReusableConnectionSuppressing(final Throwable primary)
    {
        reusableConnectionHolder.releaseSuppressing(primary);
    }

    /**
     * Runs a set up or tear down operation on the shared connection, after
     * telling the listeners about it: the databaseTester's own first, then this
     * instance's, which by default applies
     * {@link #setUpDatabaseConfig(DatabaseConfig)}, so the values this instance
     * applies win. A NONE operation retrieves no
     * connection and tells no listener, as when a databaseTester runs it. No
     * listener is ever told the operation finished, as this instance, not a
     * listener, decides when the shared connection closes.
     *
     * @param operation
     *            The operation to run.
     * @param dataSet
     *            The dataset to run it against.
     * @throws Exception
     *             On dbUnit errors.
     * @since 3.6.0
     */
    private void runOperation(final DatabaseOperation operation,
            final IDataSet dataSet) throws Exception
    {
        if (operation == DatabaseOperation.NONE)
        {
            return;
        }

        final IDatabaseConnection sharedConnection = getReusableConnection();
        tellTestersListenerAboutConnection(sharedConnection);
        getOperationListener().connectionRetrieved(sharedConnection);
        operation.execute(sharedConnection, dataSet);
    }

    /**
     * Tells the databaseTester's own listener about the shared connection,
     * unless the databaseTester reports none or shares this instance's listener,
     * which {@link #runOperation} tells on its own.
     *
     * @param sharedConnection
     *            The connection to tell the listener about.
     */
    private void tellTestersListenerAboutConnection(
            final IDatabaseConnection sharedConnection)
    {
        final IOperationListener testersListener = getTestersListener();
        if (testersListener == null || testersListener == getOperationListener())
        {
            return;
        }
        testersListener.connectionRetrieved(sharedConnection);
    }

    /**
     * {@inheritDoc}
     * <p>
     * Captures the row count check baseline, if enabled, before setting up the
     * prep data - see {@link RowCountCheck#capture(IDatabaseConnection, IDataSet...)}. Keeps
     * a baseline this instance already holds, one that {@code setUp()} or an
     * earlier {@code preTest()} captured and nothing has verified or discarded,
     * as it predates the prep data set up since. A run on a reused instance
     * that ends without {@link #cleanupData()} therefore leaves its baseline to
     * the next run. When setting up fails, discards the baseline.
     * <p>
     * Before that, on a connection that names no schema, which the check
     * counts in its current schema, fails when another schema holds a table of
     * the prep or expected dataset that the current schema lacks, and names that
     * schema: the database reaches such a table through its search path, and
     * the check would miss the rows a test leaves in that schema. It checks
     * the tables also when it keeps a held baseline, and discards that
     * baseline when the check fails.
     */
    @Override
    public void preTest() throws Exception
    {
        setupDataWithRowCountBaseline();
    }

    /**
     * Runs {@link #setupData()} after capturing the row count check baseline,
     * and discards the baseline when setupData() fails.
     *
     * @throws Exception On dbUnit errors.
     */
    private void setupDataWithRowCountBaseline() throws Exception
    {
        captureRowCountBaselineUnlessHeld();
        try
        {
            setupData();
        } catch (final Throwable t)
        {
            rowCountBaselineTracker.discardBaseline();
            throw t;
        }
    }

    /**
     * Capture the row count check baseline, using the connection shared with
     * the rest of this test's lifecycle, after checking that the check counts
     * the tables of the dataset that {@link #getDataSet()} returns, which the
     * setup loads, and of the expected dataset: on a connection that names
     * no schema, it fails when another schema holds one of their tables that
     * the current schema lacks, as the check would count the wrong tables. A
     * no-op that leaves no baseline captured when the check is disabled, and
     * one that keeps the baseline when this instance already holds one, though
     * it still checks the tables of the datasets. When the check or the capture
     * fails, an {@link Error} included, releases the shared connection if this
     * method is what acquired it, and leaves one that an earlier step acquired
     * for {@link #cleanupData()}.
     *
     * @throws Exception On dbUnit errors.
     * @since 3.6.0
     */
    private void captureRowCountBaselineUnlessHeld() throws Exception
    {
        final boolean acquiredConnectionHere = !isSharingConnection();
        try
        {
            rowCountBaselineTracker.captureUnlessHeld(getReusableConnection(),
                    this::dataSetsInUse);
        } catch (final Throwable t)
        {
            if (acquiredConnectionHere)
            {
                closeReusableConnectionSuppressing(t);
            }
            throw t;
        }
    }

    /**
     * Returns the datasets that this test sets up and verifies. A
     * {@link #getDataSet()} override may return null, for which the setup loads
     * nothing.
     */
    private IDataSet[] dataSetsInUse() throws Exception
    {
        final IDataSet setUpDataSet = getDataSet();
        if (setUpDataSet == null)
        {
            return new IDataSet[] {expectedDataSet};
        }
        return new IDataSet[] {setUpDataSet, expectedDataSet};
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void preTest(final VerifyTableDefinition[] tables,
            final String[] prepDataFiles, final String[] expectedDataFiles)
            throws Exception
    {
        configureTest(tables, prepDataFiles, expectedDataFiles);
        preTest();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Object runTest(final VerifyTableDefinition[] verifyTables,
            final String[] prepDataFiles, final String[] expectedDataFiles,
            final PrepAndExpectedTestCaseSteps testSteps) throws Exception
    {
        final Object result;

        try
        {
            preTest(verifyTables, prepDataFiles, expectedDataFiles);
            log.info("runTest: running test steps");
            result = runTestSteps(testSteps);
        } catch (final Throwable e)
        {
            log.error(TEST_ERROR_MSG, e);
            // don't verify table data when test execution has errors as:
            // * a verify data failure masks the test error exception
            // * tables in unknown state and therefore probably not accurate
            try
            {
                postTest(false);
            } catch (final Throwable cleanupFailure)
            {
                // never let a cleanup failure replace and hide the real test
                // failure; keep e as the thrown exception, cleanupFailure alongside,
                // unless it is e itself, which a throwable cannot suppress
                if (cleanupFailure != e)
                {
                    e.addSuppressed(cleanupFailure);
                }
            }
            throw e;
        }

        postTest();

        return result;
    }

    /**
     * Run the provided test steps. Override as necessary for custom logic.
     *
     * @param testSteps
     *            The test steps to run.
     * @return the user-defined object returned by the test steps.
     * @throws Exception if the test steps fail.
     */
    protected Object runTestSteps(final PrepAndExpectedTestCaseSteps testSteps)
            throws Exception
    {
        return testSteps.run();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void postTest() throws Exception
    {
        postTest(true);
    }

    /**
     * {@inheritDoc}
     * <p>
     * When {@code verifyData} is false - the test steps already failed -
     * discards any captured row count check baseline, so cleanupData() skips
     * that check too: the database is in an unknown state, so a count
     * difference would be noise around the real failure, not a finding worth
     * its own report. A verification failure that is thrown discards it the
     * same way, so cleanupData() does not throw a row count difference in its
     * place: the comparison failure names what differs and is the one to fix
     * first, while a cleanup failure still shadows it as before. A
     * {@link org.dbunit.assertion.DiffCollectingFailureHandler} throws nothing
     * for a value that differs, so the baseline stays and cleanupData() still
     * throws a row count difference; the differences stay in the handler for
     * the caller to read.
     */
    @Override
    public void postTest(final boolean verifyData) throws Exception
    {
        Throwable verifyFailure = null;
        try
        {
            if (verifyData)
            {
                verifyData();
            } else
            {
                rowCountBaselineTracker.discardBaseline();
            }
        } catch (final Throwable t)
        {
            verifyFailure = t;
            rowCountBaselineTracker.discardBaseline();
            throw t;
        } finally
        {
            // it is deliberate to have cleanup exceptions shadow verify
            // failures so user knows db is probably in unknown state (for
            // those not using an in-memory db or transaction rollback),
            // otherwise would mask probable cause of subsequent test
            // failures; the verify failure rides along as suppressed on the
            // cleanup exception so it is not lost entirely, unless it is the
            // cleanup exception itself, which a throwable cannot suppress
            try
            {
                cleanupData();
            } catch (final Throwable cleanupFailure)
            {
                if (verifyFailure != null && cleanupFailure != verifyFailure)
                {
                    cleanupFailure.addSuppressed(verifyFailure);
                }
                throw cleanupFailure;
            }
        }
    }

    /**
     * {@inheritDoc}
     * <p>
     * Does nothing after a configureTest() that failed and left no shared
     * connection, as nothing was set up, so a tear down operation that ignores
     * its dataset does not run then either. A setter that gives the test new
     * data or definitions ends that state.
     * <p>
     * Runs the tear down operation against the connection shared with
     * setupData() and verifyData() for this test's lifecycle, then closes it,
     * unless {@link #isCloseConnectionAfterTest()} is false or databaseTester's
     * or this instance's own operation listener is
     * {@link IOperationListener#NO_OP_OPERATION_LISTENER}. See #800. Verifies
     * the row count check baseline after the tear down operation, if one was
     * captured. A failure of the tear down operation or of the row count check,
     * an {@link Error} such as an {@link AssertionError} included, releases the
     * connection the same way and propagates unchanged. Such a failure discards
     * the row count check baseline too, so a later cleanupData() on this
     * instance, such as the legacy tearDown(), does not verify it. Either way
     * this test's lifecycle ends here.
     */
    @Override
    public void cleanupData() throws Exception
    {
        try
        {
            cleanUpAndRelease();
        } finally
        {
            closedFixedConnectionWarning.lifecycleEnded();
        }
    }

    /**
     * Runs the tear down operation and the row count check, and releases the
     * shared connection, also when either fails.
     */
    private void cleanUpAndRelease() throws Exception
    {
        if (hasNothingConfigured())
        {
            log.debug("cleanupData: configureTest() failed, so nothing to clean up");
            return;
        }

        try
        {
            final boolean isCaseSensitiveTableNames;
            if (cachedIsCaseSensitiveTableNames == null)
            {
                isCaseSensitiveTableNames = lookupFeatureValue(
                        DatabaseConfig.FEATURE_CASE_SENSITIVE_TABLE_NAMES);
            } else
            {
                isCaseSensitiveTableNames = cachedIsCaseSensitiveTableNames;
            }
            log.debug("cleanupData: using case sensitive table names={}",
                    isCaseSensitiveTableNames);

            final IDataSet[] dataSets = {prepDataSet, expectedDataSet};
            final IDataSet dataset = new CompositeDataSet(dataSets, true,
                    isCaseSensitiveTableNames);
            final String[] tableNames = dataset.getTableNames();
            final int count = tableNames.length;
            log.info("cleanupData: about to clean up {} tables={}", count,
                    tableNames);

            runOperation(getTearDownOperation(), dataset);
            log.debug("cleanupData: Clean up done");
            verifyRowCountUnchanged();
            closeReusableConnection();
        } catch (final Throwable t)
        {
            rowCountBaselineTracker.discardBaseline();
            log.error("cleanupData: Exception:", t);
            closeReusableConnectionSuppressing(t);
            throw t;
        }
    }

    /**
     * Verify the row count check baseline, if one was captured, using the
     * connection shared with the rest of this test's lifecycle. A no-op when no
     * baseline was captured - the check is disabled, capture never ran,
     * {@link #postTest(boolean)} or {@link #tearDown(Throwable)} discarded it
     * because the test already failed, {@link #setUp()} or {@link #preTest()}
     * discarded it because the prep failed, or an earlier
     * {@link #cleanupData()} discarded it because its tear down failed - which
     * does not acquire a connection just to find that out. When the teardown
     * operation is {@link DatabaseOperation#NONE} and a table gained rows, the
     * failure ends with a note that names that operation as the likely cause.
     *
     * @throws Exception
     *            On dbUnit errors, including
     *            {@link org.dbunit.database.rowcount.UnexpectedRowCountException}
     *            when a table's row count no longer matches the baseline.
     * @since 3.6.0
     */
    private void verifyRowCountUnchanged() throws Exception
    {
        if (rowCountBaselineTracker.hasBaseline())
        {
            try
            {
                rowCountBaselineTracker.verify(getReusableConnection());
            } catch (final UnexpectedRowCountException e)
            {
                addANoteOnATearDownThatRemovesNoRows(e);
                throw e;
            }
        }
    }

    /**
     * Adds a note that names the teardown operation to {@code failure} when
     * that operation is {@link DatabaseOperation#NONE}, the tester's default,
     * and a table gained rows, and leaves it as it is otherwise. The note goes
     * on the check's own failure, so the differences appear once, under the
     * stack trace of the check. The note names
     * {@link DatabaseOperation#DELETE_ALL} only for a table that was empty at
     * the baseline, as it would remove the rows that a table held at the
     * baseline too. It names nothing for a table that lost rows, as
     * {@code NONE} removes none.
     *
     * @param failure
     *            The row count check's failure.
     * @throws Exception
     *            If reading the teardown operation fails.
     */
    private void addANoteOnATearDownThatRemovesNoRows(
            final UnexpectedRowCountException failure) throws Exception
    {
        if (getTearDownOperation() != DatabaseOperation.NONE)
        {
            return;
        }

        final List<String> tablesEmptyAtTheBaseline = new ArrayList<>();
        final List<String> tablesWithRowsAtTheBaseline = new ArrayList<>();
        for (final RowCountDifference difference : failure.getDifferences())
        {
            if (difference.getDelta() > 0)
            {
                if (difference.getBaselineCount() == 0)
                {
                    tablesEmptyAtTheBaseline.add(difference.getTableName());
                } else
                {
                    tablesWithRowsAtTheBaseline.add(difference.getTableName());
                }
            }
        }
        if (tablesEmptyAtTheBaseline.isEmpty() && tablesWithRowsAtTheBaseline.isEmpty())
        {
            return;
        }

        final StringBuilder note = new StringBuilder("The tester's teardown operation is"
                + " DatabaseOperation.NONE, its default, which removes no rows. Set one that"
                + " removes rows with the tester's setTearDownOperation()");
        if (tablesEmptyAtTheBaseline.isEmpty())
        {
            note.append('.');
        } else
        {
            final String wasEmpty =
                    tablesEmptyAtTheBaseline.size() == 1 ? ", which was" : ", which were";
            note.append(": DatabaseOperation.DELETE_ALL suits ")
                    .append(String.join(", ", tablesEmptyAtTheBaseline)).append(wasEmpty)
                    .append(" empty before the setup.");
        }
        if (!tablesWithRowsAtTheBaseline.isEmpty())
        {
            note.append(' ').append(String.join(", ", tablesWithRowsAtTheBaseline))
                    .append(" held rows before the setup, which DELETE_ALL would remove too;"
                            + " DatabaseOperation.DELETE removes only the rows that the prep and"
                            + " expected datasets list.");
        }

        failure.addNote(note.toString());
    }

    /**
     * Legacy JUnit-3-era set-up hook. Not invoked automatically under JUnit 5;
     * kept for subclasses that drive the lifecycle manually. Captures the row
     * count check baseline, if enabled, or keeps the one already held, as
     * {@link #preTest()} does, and then runs {@link #setupData()}, on the
     * connection shared with the rest of this test's lifecycle, leaving the
     * databaseTester's dataset and operation listener as the caller set them.
     * When setupData() fails, discards the baseline, so a later
     * {@link #tearDown()} does not report the rows of a half done prep on top
     * of that failure.
     * <p>
     * Like {@link #preTest()}, it calls neither
     * {@link IDatabaseTester#onSetup()} of the databaseTester nor
     * {@link IOperationListener#operationSetUpFinished(IDatabaseConnection)} of
     * an operation listener. Put work that must follow the set up operation
     * into an override of {@link #setupData()}.
     * <p>
     * When this fails, it releases the shared connection it acquired, since a
     * caller that runs it ahead of its try block never reaches
     * {@link #tearDown()}; it leaves one that an earlier lifecycle step had
     * already acquired for {@link #cleanupData()} to release.
     */
    @Override
    protected void setUp() throws Exception
    {
        final boolean acquiredConnectionHere = !isSharingConnection();
        try
        {
            setupDataWithRowCountBaseline();
        } catch (final Throwable t)
        {
            if (acquiredConnectionHere)
            {
                closeReusableConnectionSuppressing(t);
            }
            throw t;
        }
    }

    /**
     * Legacy JUnit-3-era tear-down hook. Not invoked automatically under JUnit 5;
     * kept for subclasses that drive the lifecycle manually. Runs
     * {@link #cleanupData()}, which tears down the prep and expected tables once
     * and releases the shared connection. Calling it after a full
     * {@link #runTest} or {@link #postTest} cycle cleans up a second time, as
     * both already ran cleanupData(), without verifying the row count check
     * baseline again, which that cleanupData() already used. After
     * {@link #setUp()}, it verifies the baseline that method captured. This
     * method cannot tell a failed test, so after one it still verifies that
     * baseline; call {@link #tearDown(Throwable)} with the test failure for a
     * test that wants no row count failure after it failed. With a tear down
     * operation other than NONE, that second clean up acquires the connection
     * again, which {@link ClosedFixedConnectionWarning} counts as the
     * databaseTester's next test, so that warning can come in the first test.
     * <p>
     * Like {@link #postTest()}, it calls neither
     * {@link IDatabaseTester#onTearDown()} of the databaseTester nor
     * {@link IOperationListener#operationTearDownFinished(IDatabaseConnection)}
     * of an operation listener. Put work that must follow the tear down
     * operation into an override of {@link #cleanupData()}.
     */
    @Override
    protected void tearDown() throws Exception
    {
        cleanupData();
    }

    /**
     * Legacy JUnit-3-era tear-down hook for a test whose failure is already in
     * flight. Runs {@link #cleanupData()} the same way as {@link #tearDown()},
     * except that it first discards the row count check baseline, as
     * {@code postTest(false)} does, so a failed test gets no row count failure
     * on top of its own. Throws {@code testFailure} afterward, with any clean
     * up failure attached to it as suppressed rather than replacing it.
     *
     * @param testFailure
     *            The throwable already in flight from the test body, or
     *            <code>null</code> if there is none, in which case this
     *            behaves the same as {@link #tearDown()}.
     * @throws Throwable
     *             The testFailure, if not <code>null</code>; otherwise a clean up
     *             failure, if one occurred.
     */
    @Override
    protected void tearDown(final Throwable testFailure) throws Throwable
    {
        if (testFailure == null)
        {
            cleanupData();
            return;
        }

        rowCountBaselineTracker.discardBaseline();
        try
        {
            cleanupData();
        } catch (final Throwable cleanupFailure)
        {
            if (cleanupFailure != testFailure)
            {
                testFailure.addSuppressed(cleanupFailure);
            }
        }
        throw testFailure;
    }

    /**
     * Use the provided databaseTester to prep the database with the provided
     * prep dataset. See {@link org.dbunit.IDatabaseTester#onSetup()}.
     * <p>
     * Executes against the connection shared with verifyData() and
     * cleanupData() for this test's lifecycle rather than a fresh one, and
     * leaves it open; cleanupData() closes it. See #800.
     *
     * @throws Exception if preparing the data fails.
     */
    public void setupData() throws Exception
    {
        requireDatabaseTester();
        log.info("setupData: setting prep dataset and inserting rows");

        try
        {
            runOperation(getSetUpOperation(), getDataSet());
        } catch (final Exception e)
        {
            log.error("setupData: Exception with setting up data:", e);
            throw e;
        }
    }

    /**
     * Fails fast, the same way for every lifecycle step, when no databaseTester
     * was set.
     *
     * @throws IllegalStateException
     *             If databaseTester is null.
     */
    private void requireDatabaseTester()
    {
        if (databaseTester == null)
        {
            throw new IllegalStateException(DATABASE_TESTER_IS_NULL_MSG);
        }
    }

    @Override
    protected DatabaseOperation getSetUpOperation() throws Exception
    {
        requireDatabaseTester();
        return databaseTester.getSetUpOperation();
    }

    @Override
    protected DatabaseOperation getTearDownOperation() throws Exception
    {
        requireDatabaseTester();
        return databaseTester.getTearDownOperation();
    }

    /**
     * {@inheritDoc} Uses the connection from the provided databaseTester,
     * shared with setupData() and cleanupData() for this test's lifecycle.
     * Left open on return; cleanupData() closes it. See #800.
     * <p>
     * Fails after a configureTest() that failed, with a message that names that
     * failure, as there is nothing to verify. A setter that gives the test new
     * data or definitions ends that state.
     */
    @Override
    public void verifyData() throws Exception
    {
        requireDatabaseTester();

        if (configureTestFailure != null)
        {
            throw nothingToVerify(configureTestFailure);
        }

        final IDatabaseConnection reusableConnection = getReusableConnection();

        final DatabaseConfig config = reusableConnection.getConfig();
        expectedDataSetAndVerifyTableDefinitionVerifier.verify(verifyTableDefs,
                expectedDataSet, config);

        try
        {
            final int tableDefsCount = verifyTableDefs.length;
            if (tableDefsCount == 0)
            {
                log.info("verifyData: No tables to verify as"
                        + " no VerifyTableDefinitions specified");
            } else
            {
                log.info(
                        "verifyData: about to verify {} tables"
                                + " using verifyTableDefinitions={}",
                        tableDefsCount, verifyTableDefs);
            }

            for (int i = 0; i < tableDefsCount; i++)
            {
                final VerifyTableDefinition td = verifyTableDefs[i];
                verifyData(reusableConnection, td);
            }
        } catch (final Exception e)
        {
            log.error("verifyData: Exception:", e);
            throw e;
        }
    }

    /**
     * Makes the failure of a verifyData() that follows a failed configureTest().
     * It has the stack trace and the cause of the given failure but does not
     * refer to it. A caller, such as JUnit, may add the result to that failure
     * as suppressed, and some loggers overflow the stack on such a cycle.
     */
    private static DatabaseUnitRuntimeException nothingToVerify(
            final Throwable configureTestFailure)
    {
        final DatabaseUnitRuntimeException failure =
                new DatabaseUnitRuntimeException(
                        "configureTest() failed, so verifyData() has nothing to verify: "
                                + configureTestFailure,
                        configureTestFailure.getCause());
        failure.setStackTrace(configureTestFailure.getStackTrace());
        return failure;
    }

    /**
     * Verifies a single table's actual data against its expected data.
     *
     * <p>
     * Since 3.6.0 the verification fails when a column name to include, or the
     * column name of a column comparer, matches no column of the table, as such
     * a misspelled name would otherwise leave the column out of the comparison
     * or on the default comparer unnoticed, and when a column comparer names a
     * column that the include or exclude column names leave out, as dbUnit will
     * then not use the comparer. It also fails when a name is in both the
     * include and the exclude names, and when the two together leave no column
     * to compare. The columns of the table are those the
     * comparison reads, so a column of a type the data type factory does not
     * know counts, and so does a column added since the connection first read
     * the table. When a subclass overrides
     * {@link #loadTableDataFromDatabase(String, IDatabaseConnection)}, they are
     * the columns of the table it loads. Setting
     * {@link DatabaseConfig#FEATURE_FAIL_ON_UNKNOWN_VERIFY_COLUMN_NAME} to
     * false logs a warning for such a name or comparer instead of failing.
     * dbUnit skips the check when it cannot read the table's columns.
     *
     * @param connection the database connection to load the actual data from.
     * @param verifyTableDefinition the table definition to verify.
     * @throws Exception if verifying the table fails.
     */
    protected void verifyData(final IDatabaseConnection connection,
            final VerifyTableDefinition verifyTableDefinition) throws Exception
    {
        final String tableName = verifyTableDefinition.getTableName();
        log.debug("verifyData: Verifying table '{}'", tableName);

        final String[] excludeColumns =
                verifyTableDefinition.getColumnExclusionFilters();
        final String[] includeColumns =
                verifyTableDefinition.getColumnInclusionFilters();
        final Map<String, ValueComparer> columnValueComparers =
                verifyTableDefinition.getColumnValueComparers();
        final ValueComparer defaultValueComparer =
                verifyTableDefinition.getDefaultValueComparer();
        final boolean sortOnFilteredColumnsOnly =
                verifyTableDefinition.isSortOnFilteredColumnsOnly();

        final boolean hasColumnNamesToCheck =
                hasColumnNamesToCheck(includeColumns, columnValueComparers);

        final ITable expectedTable = loadTableDataFromDataSet(tableName);
        final ITable actualTable;
        if (sortOnFilteredColumnsOnly
                && !isLoadTableDataFromDatabaseOverridden())
        {
            final Column[] tableColumns =
                    new FreshTableColumns(connection).read(tableName);
            if (hasColumnNamesToCheck)
            {
                checkColumnNames(connection, tableName, tableColumns,
                        excludeColumns, includeColumns, columnValueComparers);
            }
            actualTable = loadComparedColumnsFromDatabase(tableName,
                    connection, tableColumns, excludeColumns, includeColumns);
        } else
        {
            actualTable = loadTableDataFromDatabase(tableName, connection);
            if (hasColumnNamesToCheck)
            {
                checkColumnNames(connection, tableName,
                        columnsOf(actualTable), excludeColumns,
                        includeColumns, columnValueComparers);
            }
        }

        if (sortOnFilteredColumnsOnly)
        {
            verifyData(expectedTable, actualTable, excludeColumns,
                    includeColumns, defaultValueComparer, columnValueComparers,
                    true);
        } else
        {
            verifyData(expectedTable, actualTable, excludeColumns,
                    includeColumns, defaultValueComparer,
                    columnValueComparers);
        }
    }

    private boolean hasColumnNamesToCheck(final String[] includeColumns,
            final Map<String, ValueComparer> columnValueComparers)
    {
        final boolean hasIncludeColumns =
                includeColumns != null && includeColumns.length > 0;
        final boolean hasColumnComparers =
                columnValueComparers != null && !columnValueComparers.isEmpty();
        return hasIncludeColumns || hasColumnComparers;
    }

    /**
     * Fails when a column name to include, or the column name of a column
     * comparer, matches no column of the table, when the include and exclude
     * column names share a name or together leave no column, or when a column
     * comparer names a column that the include or exclude column names leave
     * out. Logs a warning for it instead when
     * {@link DatabaseConfig#FEATURE_FAIL_ON_UNKNOWN_VERIFY_COLUMN_NAME} is
     * false. Skips the check when the table's columns are null, as the
     * connection has no JDBC connection to read them through.
     */
    private void checkColumnNames(final IDatabaseConnection connection,
            final String tableName, final Column[] tableColumns,
            final String[] excludeColumns, final String[] includeColumns,
            final Map<String, ValueComparer> columnValueComparers)
            throws DatabaseUnitException
    {
        if (tableColumns == null)
        {
            return;
        }

        final boolean failOnUnknownColumnName =
                connection.getConfig().getFeature(
                        DatabaseConfig.FEATURE_FAIL_ON_UNKNOWN_VERIFY_COLUMN_NAME);
        final VerifyColumnNamesCheck check = new VerifyColumnNamesCheck(
                tableName, tableColumns, failOnUnknownColumnName);
        check.checkIncludeColumns(includeColumns);
        check.checkIncludeAgainstExcludeColumns(excludeColumns, includeColumns);
        check.checkColumnValueComparers(columnValueComparers, excludeColumns,
                includeColumns);
    }

    private Column[] columnsOf(final ITable table)
    {
        if (table == null)
        {
            return null;
        }
        final ITableMetaData tableMetaData = table.getTableMetaData();
        try
        {
            return tableMetaData.getColumns();
        } catch (final DataSetException e)
        {
            log.debug("columnsOf: Cannot determine the columns of table {},"
                    + " not checking its column names",
                    tableMetaData.getTableName(), e);
            return null;
        }
    }

    /**
     * Loads the given table's expected data from the expected dataset.
     *
     * @param tableName the name of the table to load.
     * @return the table's expected data.
     * @throws DataSetException if loading the table fails.
     */
    public ITable loadTableDataFromDataSet(final String tableName)
            throws DataSetException
    {
        ITable table = null;

        final String methodName = "loadTableDataFromDataSet";

        log.debug("{}: Loading table {} from expected dataset", methodName,
                tableName);
        try
        {
            table = expectedDataSet.getTable(tableName);
        } catch (final Exception e)
        {
            final String msg = methodName + ": Problem obtaining table '"
                    + tableName + "' from expected dataset";
            log.error(msg, e);
            throw new DataSetException(msg, e);
        }
        return table;
    }

    /**
     * Loads the given table's actual data from the database.
     *
     * @param tableName the name of the table to load.
     * @param connection the database connection to load the data from.
     * @return the table's actual data.
     * @throws Exception if loading the table fails.
     */
    public ITable loadTableDataFromDatabase(final String tableName,
            final IDatabaseConnection connection) throws Exception
    {
        ITable table = null;

        final String methodName = "loadTableDataFromDatabase";

        log.debug("{}: Loading table {} from database", methodName, tableName);
        try
        {
            table = connection.createTable(tableName);
        } catch (final Exception e)
        {
            final String msg = methodName + ": Problem obtaining table '"
                    + tableName + "' from database";
            log.error(msg, e);
            throw new DataSetException(msg, e);
        }
        return table;
    }

    /**
     * Loads the given table's actual data from the database selecting only
     * the columns that survive the exclude and include column filters, which
     * are the only ones that play a part when sorting only on the filtered
     * columns and comparing. An excluded column, often a large one such as a
     * BLOB or CLOB, is not fetched. The columns are those of the table as the
     * comparison reads them, so one of a type the data type factory does not
     * know is selected, and so is one added since the connection first read
     * the table, and the table is made by the connection's configured
     * {@link DatabaseConfig#PROPERTY_RESULTSET_TABLE_FACTORY}. With no
     * {@link DatabaseConfig#PROPERTY_ESCAPE_PATTERN escape pattern} set, the
     * selected column names are written between the database's identifier quote
     * string, so that a column named as a reserved word or in mixed case is
     * selected as the database stores it. When the table's columns could not be
     * read, when none of them is filtered out, so that selecting them by name
     * saves nothing, or when all of them are filtered out, which would leave
     * nothing to select, it loads every column as
     * {@link #loadTableDataFromDatabase(String, IDatabaseConnection)} does.
     *
     * @param tableName
     *            The name of the table to load.
     * @param connection
     *            The database connection to load the data from.
     * @param tableColumns
     *            The columns of the table, or null when they could not be read.
     * @param excludeColumns
     *            The column names to exclude; null or empty to exclude none.
     * @param includeColumns
     *            The column names to only include; null or empty to include
     *            all.
     * @return The table's actual data for the compared columns.
     * @throws Exception
     *             If loading the table fails.
     */
    private ITable loadComparedColumnsFromDatabase(final String tableName,
            final IDatabaseConnection connection, final Column[] tableColumns,
            final String[] excludeColumns, final String[] includeColumns)
            throws Exception
    {
        final String methodName = "loadComparedColumnsFromDatabase";

        final ITableMetaData comparedMetaData = findComparedColumns(tableName,
                connection, tableColumns, excludeColumns, includeColumns);
        if (comparedMetaData == null)
        {
            return loadTableDataFromDatabase(tableName, connection);
        }

        log.debug("{}: Loading table {} from database, selecting only the"
                + " compared columns", methodName, tableName);
        try
        {
            final IResultSetTableFactory tableFactory =
                    (IResultSetTableFactory) connection.getConfig().getProperty(
                            DatabaseConfig.PROPERTY_RESULTSET_TABLE_FACTORY);
            final ITableMetaData selectMetaData =
                    quoteColumnNamesUnlessEscaped(comparedMetaData, connection);
            return tableFactory.createTable(selectMetaData, connection);
        } catch (final Exception e)
        {
            final String msg = methodName + ": Problem obtaining table '"
                    + tableName + "' from database";
            log.error(msg, e);
            throw new DataSetException(msg, e);
        }
    }

    /**
     * Finds the given table's columns that survive the exclude and include
     * column filters.
     *
     * @param tableName
     *            The name of the table.
     * @param connection
     *            The database connection whose dataset knows the table's
     *            primary key, when it has read the table.
     * @param tableColumns
     *            The columns of the table, or null when they could not be read.
     * @param excludeColumns
     *            The column names to exclude; null or empty to exclude none.
     * @param includeColumns
     *            The column names to only include; null or empty to include
     *            all.
     * @return The metadata of just those columns, with those of the table's
     *         primary key that are among them, or null when the table's
     *         columns could not be read, no column is filtered out, or no
     *         column is left.
     */
    private ITableMetaData findComparedColumns(final String tableName,
            final IDatabaseConnection connection, final Column[] tableColumns,
            final String[] excludeColumns, final String[] includeColumns)
    {
        if (tableColumns == null)
        {
            log.debug("findComparedColumns: Cannot determine the columns of"
                    + " table {}, selecting every column", tableName);
            return null;
        }

        final Column[] comparedColumns = filterColumns(tableColumns,
                excludeColumns, includeColumns, tableName);
        if (comparedColumns.length == 0)
        {
            log.debug("findComparedColumns: No column of table {} is"
                    + " compared, selecting every column", tableName);
            return null;
        }
        if (comparedColumns.length == tableColumns.length)
        {
            log.debug("findComparedColumns: No column of table {} is"
                    + " filtered out, selecting every column", tableName);
            return null;
        }
        final Column[] comparedPrimaryKeys = findComparedPrimaryKeys(tableName,
                connection, comparedColumns);
        return new DefaultTableMetaData(tableName, comparedColumns,
                comparedPrimaryKeys);
    }

    /**
     * Wraps the metadata so that the select of its columns writes each column
     * name between the database's identifier quote string, which the names, as
     * the database's own metadata gave them, need to be read as stored. With an
     * escape pattern set, or when the driver cannot quote, the metadata is
     * returned as it is, and the escape pattern or the plain name applies.
     */
    private ITableMetaData quoteColumnNamesUnlessEscaped(
            final ITableMetaData metaData, final IDatabaseConnection connection)
    {
        final String escapePattern = (String) connection.getConfig()
                .getProperty(DatabaseConfig.PROPERTY_ESCAPE_PATTERN);
        if (escapePattern != null)
        {
            return metaData;
        }

        final String quoteString = findIdentifierQuoteString(connection);
        if (quoteString == null)
        {
            return metaData;
        }
        return new QuotedColumnsTableMetaData(metaData, quoteString);
    }

    /**
     * Finds the string the database quotes identifiers with.
     *
     * @return The quote string, or null when the driver cannot quote or does
     *         not tell.
     */
    private String findIdentifierQuoteString(
            final IDatabaseConnection connection)
    {
        try
        {
            final DatabaseMetaData databaseMetaData =
                    connection.getConnection().getMetaData();
            final String quoteString =
                    databaseMetaData.getIdentifierQuoteString();
            if (quoteString == null || quoteString.trim().isEmpty())
            {
                return null;
            }
            return quoteString.trim();
        } catch (final SQLException e)
        {
            log.debug("findIdentifierQuoteString: Cannot determine the quote"
                    + " string of the database, selecting the column names as"
                    + " they are", e);
            return null;
        }
    }

    /**
     * Finds the columns of the table's primary key that are among the compared
     * columns, in the order of the key, so that the select of the compared
     * columns is ordered by the key as it is for the whole table. The key comes
     * from the connection's cached {@link org.dbunit.database.DatabaseDataSet}
     * when it has read the table; a key column that the dataset does not list
     * among the compared columns is left out, and with no key known the select
     * has no order.
     */
    private Column[] findComparedPrimaryKeys(final String tableName,
            final IDatabaseConnection connection, final Column[] comparedColumns)
    {
        final List<Column> comparedPrimaryKeys = new ArrayList<>();
        try
        {
            final IDataSet databaseDataSet = connection.createDataSet();
            if (databaseDataSet == null)
            {
                return new Column[0];
            }

            final ITableMetaData databaseMetaData =
                    databaseDataSet.getTableMetaData(tableName);
            for (final Column primaryKey : databaseMetaData.getPrimaryKeys())
            {
                final String primaryKeyName = primaryKey.getColumnName();
                for (final Column comparedColumn : comparedColumns)
                {
                    if (comparedColumn.getColumnName()
                            .equalsIgnoreCase(primaryKeyName))
                    {
                        comparedPrimaryKeys.add(comparedColumn);
                    }
                }
            }
        } catch (final SQLException | DataSetException e)
        {
            log.debug("findComparedPrimaryKeys: Cannot determine the primary"
                    + " key of table {}, selecting without an order", tableName,
                    e);
            return new Column[0];
        }
        return comparedPrimaryKeys.toArray(new Column[0]);
    }

    /**
     * Returns whether a subclass overrides
     * {@link #loadTableDataFromDatabase(String, IDatabaseConnection)}, for
     * example to add a where clause, in which case it, not this class,
     * decides what is loaded.
     *
     * @return True if a subclass overrides it.
     */
    private boolean isLoadTableDataFromDatabaseOverridden()
    {
        try
        {
            final Class<?> declaringClass = getClass().getMethod(
                    "loadTableDataFromDatabase", String.class,
                    IDatabaseConnection.class).getDeclaringClass();
            return declaringClass != DefaultPrepAndExpectedTestCase.class;
        } catch (final NoSuchMethodException e)
        {
            return true;
        }
    }

    /**
     * For the specified expected and actual tables (and excluding and including
     * the specified columns), verify the actual data is as expected.
     *
     * @param expectedTable
     *            The expected table to compare the actual table to.
     * @param actualTable
     *            The actual table to compare to the expected table.
     * @param excludeColumns
     *            The column names to exclude from comparison. See
     *            {@link org.dbunit.dataset.filter.DefaultColumnFilter#excludeColumn(String)}
     *            .
     * @param includeColumns
     *            The column names to only include in comparison. See
     *            {@link org.dbunit.dataset.filter.DefaultColumnFilter#includeColumn(String)}
     *            .
     * @param defaultValueComparer
     *            {@link ValueComparer} to use with column value comparisons
     *            when the column name for the table is not in the
     *            columnValueComparers {@link Map}. Can be <code>null</code> and
     *            will default.
     * @param columnValueComparers
     *            {@link Map} of {@link ValueComparer}s to use for specific
     *            columns. Key is column name, value is the
     *            {@link ValueComparer}. Can be <code>null</code> and will
     *            default to defaultValueComparer for all columns in all tables.
     *            Since 3.5.4 a key matches its column without regard to case,
     *            as the column names of excludeColumns and includeColumns do.
     * @throws DatabaseUnitException if the tables' row counts, columns, or data do not match.
     * @throws IllegalArgumentException if two keys of columnValueComparers
     *             differ only in case, as they name the same column.
     * @see #verifyData(ITable, ITable, String[], String[], ValueComparer, Map, boolean)
     *      to also control whether sorting considers only the filtered
     *      columns; this overload always sorts by all of the expected
     *      table's columns.
     */
    protected void verifyData(final ITable expectedTable,
            final ITable actualTable, final String[] excludeColumns,
            final String[] includeColumns,
            final ValueComparer defaultValueComparer,
            final Map<String, ValueComparer> columnValueComparers)
            throws DatabaseUnitException
    {
        verifyData(expectedTable, actualTable, excludeColumns, includeColumns,
                defaultValueComparer, columnValueComparers, false);
    }

    /**
     * For the specified expected and actual tables (and excluding and including
     * the specified columns), verify the actual data is as expected.
     * <p>
     * The expected table decides which rows this method compares with each
     * other: it sorts both tables by the columns that the expected table
     * declares, in the order in which the expected table declares them, with
     * the actual table's data types. A column that the expected table omits
     * does not order the rows.
     *
     * @param expectedTable
     *            The expected table to compare the actual table to.
     * @param actualTable
     *            The actual table to compare to the expected table.
     * @param excludeColumns
     *            The column names to exclude from comparison. See
     *            {@link org.dbunit.dataset.filter.DefaultColumnFilter#excludeColumn(String)}
     *            .
     * @param includeColumns
     *            The column names to only include in comparison. See
     *            {@link org.dbunit.dataset.filter.DefaultColumnFilter#includeColumn(String)}
     *            .
     * @param defaultValueComparer
     *            {@link ValueComparer} to use with column value comparisons
     *            when the column name for the table is not in the
     *            columnValueComparers {@link Map}. Can be <code>null</code> and
     *            will default.
     * @param columnValueComparers
     *            {@link Map} of {@link ValueComparer}s to use for specific
     *            columns. Key is column name, value is the
     *            {@link ValueComparer}. Can be <code>null</code> and will
     *            default to defaultValueComparer for all columns in all tables.
     *            Since 3.5.4 a key matches its column without regard to case,
     *            as the column names of excludeColumns and includeColumns do.
     * @param sortOnFilteredColumnsOnly
     *            True to sort the expected and actual tables by only the
     *            columns that survive excludeColumns/includeColumns, instead
     *            of by all of the expected table's columns; see
     *            {@link VerifyTableDefinition#isSortOnFilteredColumnsOnly()}.
     * @throws DatabaseUnitException if the tables' row counts, columns, or data do not match.
     * @throws IllegalArgumentException if two keys of columnValueComparers
     *             differ only in case, as they name the same column.
     * @since 3.5.0
     */
    protected void verifyData(final ITable expectedTable,
            final ITable actualTable, final String[] excludeColumns,
            final String[] includeColumns,
            final ValueComparer defaultValueComparer,
            final Map<String, ValueComparer> columnValueComparers,
            final boolean sortOnFilteredColumnsOnly)
            throws DatabaseUnitException
    {
        final String methodName = "verifyData";

        final Map<String, ValueComparer> caseInsensitiveComparers =
                withColumnNamesIgnoringCase(columnValueComparers);

        final ITableMetaData actualTableMetaData =
                actualTable.getTableMetaData();
        final ITableMetaData expectedTableMetaData =
                expectedTable.getTableMetaData();

        final Column[] actualTableColumns = actualTableMetaData.getColumns();
        final Column[] expectedTableColumns = makeExpectedTableColumns(
                actualTableColumns, expectedTableMetaData);
        final String tableName = actualTableMetaData.getTableName();

        final Column[] sortColumns;
        if (sortOnFilteredColumnsOnly)
        {
            log.debug(
                    "{}: Sorting using only the expected table's filtered columns",
                    methodName);
            sortColumns = filterColumns(expectedTableColumns, excludeColumns,
                    includeColumns, tableName);
        } else
        {
            log.debug("{}: Sorting using all of the expected table's columns",
                    methodName);
            sortColumns = expectedTableColumns;
        }

        final SortedTable expectedSortedTable =
                new SortedTable(expectedTable, sortColumns, true);
        expectedSortedTable.setUseComparable(true);
        log.trace("{}: Sorted expected table={}", methodName,
                expectedSortedTable);

        final boolean isReadingValues = isReadingValues(expectedTable,
                actualTableColumns, excludeColumns, includeColumns);
        final ITable actualSortedTable =
                sortActualTable(actualTable, sortColumns, expectedTable,
                        isReadingValues);
        log.trace("{}: Sorted actual table={}", methodName, actualSortedTable);

        // Filter out the columns from the expected and actual results
        log.debug(
                "{}: Applying column exclude and include filters to sorted expected table",
                methodName);
        final ITable expectedFilteredTable = applyColumnFilters(
                expectedSortedTable, excludeColumns, includeColumns);
        log.debug(
                "{}: Applying column exclude and include filters to sorted actual table",
                methodName);
        final ITable actualFilteredTable = applyColumnFilters(actualSortedTable,
                excludeColumns, includeColumns);

        log.debug("{}: Creating additionalColumnInfo for expected table",
                methodName);
        final Column[] allAdditionalColumnInfo =
                makeAdditionalColumnInfo(expectedTable, excludeColumns);
        final Column[] additionalColumnInfo =
                columnsNamedIn(allAdditionalColumnInfo, actualTableColumns);
        log.trace("{}: additionalColumnInfo={}", methodName,
                additionalColumnInfo);

        logSortedTables(expectedSortedTable, actualSortedTable);

        addDefaultsOfTheMap(caseInsensitiveComparers, columnValueComparers,
                expectedFilteredTable);

        log.debug("{}: Comparing expected table to actual table", methodName);
        compareData(expectedFilteredTable, actualFilteredTable,
                additionalColumnInfo, defaultValueComparer,
                caseInsensitiveComparers);
    }

    /**
     * Returns false when the comparison ends before it reads a value, as the
     * expected table has no row, or as the tables have no column to compare or
     * different ones.
     */
    private boolean isReadingValues(final ITable expectedTable,
            final Column[] actualColumns, final String[] excludeColumns,
            final String[] includeColumns) throws DataSetException
    {
        if (expectedTable.getRowCount() == 0)
        {
            return false;
        }

        final ITableMetaData expectedMetaData = expectedTable.getTableMetaData();
        final String tableName = expectedMetaData.getTableName();
        final Column[] comparedExpectedColumns =
                filterColumns(expectedMetaData.getColumns(), excludeColumns,
                        includeColumns, tableName);
        final Column[] comparedActualColumns = filterColumns(actualColumns,
                excludeColumns, includeColumns, tableName);
        final Column[] commonColumns =
                columnsNamedIn(comparedActualColumns, comparedExpectedColumns);
        return commonColumns.length > 0
                && commonColumns.length == comparedActualColumns.length
                && commonColumns.length == comparedExpectedColumns.length;
    }

    /**
     * Sorts the actual table. Of a table that does not know its row count, such
     * as a forward-only one, it keeps no more rows in memory than expected, as
     * another row count ends the comparison. When the comparison reads no
     * value, returns such a table as it is.
     */
    private ITable sortActualTable(final ITable actualTable,
            final Column[] sortColumns, final ITable expectedTable,
            final boolean isReadingValues) throws DataSetException
    {
        if (UncountedTableReader.isRowCountKnown(actualTable))
        {
            return sortByValue(actualTable, sortColumns);
        }
        if (!isReadingValues)
        {
            return actualTable;
        }

        // The failure message can have a column that the comparison leaves out
        final Column[] columns =
                columnsNamedIn(actualTable.getTableMetaData().getColumns(),
                        expectedTable.getTableMetaData().getColumns());
        final int expectedRowCount = expectedTable.getRowCount();
        final UncountedTableReader reader =
                new UncountedTableReader(actualTable);
        final ITable rows = reader.readRows(columns, expectedRowCount);
        final boolean isComplete = rows.getRowCount() <= expectedRowCount;
        return isComplete ? sortByValue(rows, sortColumns) : rows;
    }

    private static ITable sortByValue(final ITable table,
            final Column[] sortColumns) throws DataSetException
    {
        final SortedTable sortedTable = new SortedTable(table, sortColumns);
        sortedTable.setUseComparable(true);
        return sortedTable;
    }

    /**
     * Returns a copy of the column value comparers whose keys match the column
     * names without regard to case, as the column names of the exclude and
     * include filters do, so that a comparer keyed {@code created} compares a
     * {@code CREATED} column. A null key names no column, so the copy leaves it
     * out.
     *
     * @param columnValueComparers
     *            The value comparers of the columns that have one; can be null.
     * @return The copy, or null when columnValueComparers is null, so that the
     *         comparison still falls back to its default comparers.
     * @throws IllegalArgumentException
     *             If two keys differ only in case, as they name the same
     *             column.
     */
    private static Map<String, ValueComparer> withColumnNamesIgnoringCase(
            final Map<String, ValueComparer> columnValueComparers)
    {
        if (columnValueComparers == null)
        {
            return null;
        }

        final TreeMap<String, ValueComparer> ignoringCase =
                new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (final Map.Entry<String, ValueComparer> entry : columnValueComparers
                .entrySet())
        {
            final String columnName = entry.getKey();
            if (columnName != null)
            {
                if (ignoringCase.containsKey(columnName))
                {
                    final String existingKey = ignoringCase.floorKey(columnName);
                    throw new IllegalArgumentException(
                            "columnValueComparers has the keys '" + existingKey
                                    + "' and '" + columnName
                                    + "', which name the same column, as a key"
                                    + " matches its column without regard to"
                                    + " case; keep one of them.");
                }
                ignoringCase.put(columnName, entry.getValue());
            }
        }
        return ignoringCase;
    }

    /**
     * Adds to the copy that {@link #withColumnNamesIgnoringCase(Map)} made the
     * comparer that the caller's map returns for a column that none of its keys
     * names. Only a map whose {@code get()} supplies a default returns one, and
     * the copy does not hold it, as it is no entry of the map.
     *
     * @param ignoringCase
     *            The copy to add to; null when columnValueComparers is null.
     * @param columnValueComparers
     *            The caller's map; can be null.
     * @param table
     *            The table whose columns the comparison compares.
     * @throws DataSetException
     *             If the table cannot name its columns.
     */
    private static void addDefaultsOfTheMap(
            final Map<String, ValueComparer> ignoringCase,
            final Map<String, ValueComparer> columnValueComparers,
            final ITable table) throws DataSetException
    {
        if (columnValueComparers == null)
        {
            return;
        }

        for (final Column column : table.getTableMetaData().getColumns())
        {
            final String columnName = column.getColumnName();
            final boolean isNamed = ignoringCase.containsKey(columnName);
            if (!isNamed)
            {
                final ValueComparer defaultOfTheMap =
                        columnValueComparers.get(columnName);
                if (defaultOfTheMap != null)
                {
                    ignoringCase.put(columnName, defaultOfTheMap);
                }
            }
        }
    }

    /**
     * Reduces the given columns to those that survive the given exclude and
     * include column filters, using the same matching semantics - including
     * {@link DefaultColumnFilter}'s wildcard pattern support - as
     * {@link #applyColumnFilters(ITable, String[], String[])}, so the sort
     * key always matches the columns that end up compared.
     *
     * @param columns
     *            The columns to filter.
     * @param excludeColumns
     *            The column names to exclude; null or empty to exclude none.
     * @param includeColumns
     *            The column names to only include; null to include all.
     * @param tableName
     *            The table name, which may be null; passed only to
     *            {@link DefaultColumnFilter#accept(String, Column)} for its
     *            debug logging.
     * @return The filtered columns, in columns' original order.
     */
    private Column[] filterColumns(final Column[] columns,
            final String[] excludeColumns, final String[] includeColumns,
            final String tableName)
    {
        final DefaultColumnFilter columnFilter =
                makeColumnFilter(excludeColumns, includeColumns);
        return FilteredTableMetaData.getFilteredColumns(tableName, columns,
                columnFilter);
    }

    /**
     * Makes the column filter for the given exclude and include column
     * patterns, which {@link DefaultColumnFilter} matches without regard to
     * case and with its wildcard support.
     *
     * @param excludeColumns
     *            The column names to exclude; null or empty to exclude none.
     * @param includeColumns
     *            The column names to only include; null or empty to include
     *            all.
     * @return The filter accepting the columns that are included and not
     *         excluded.
     */
    private DefaultColumnFilter makeColumnFilter(final String[] excludeColumns,
            final String[] includeColumns)
    {
        final DefaultColumnFilter columnFilter = new DefaultColumnFilter();
        if (includeColumns != null)
        {
            for (final String includeColumn : includeColumns)
            {
                columnFilter.includeColumn(includeColumn);
            }
        }
        if (excludeColumns != null)
        {
            for (final String excludeColumn : excludeColumns)
            {
                columnFilter.excludeColumn(excludeColumn);
            }
        }
        return columnFilter;
    }

    /**
     * Make the expected table's columns from the actual table's column
     * definitions, so the expected data is sorted and compared the same way as
     * the actual data whichever types its source declared. They keep the
     * expected table's column order, as that order sorts both tables. With no
     * expected columns, none are made.
     *
     * @throws DataSetException If the expected table's columns cannot be retrieved.
     */
    private Column[] makeExpectedTableColumns(final Column[] actualColumns,
            final ITableMetaData expectedTableMetaData) throws DataSetException
    {
        final Column[] expectedColumns = expectedTableMetaData.getColumns();
        return makeExpectedTableColumns(actualColumns, expectedColumns);
    }

    /**
     * Make expected Column[] from actual table column definitions so expected
     * data comparisons use data types from database (and expected data columns
     * handled same as actual data in comparisons), in the order of the expected
     * columns. Don't include columns from actual that are not in expected.
     */
    private Column[] makeExpectedTableColumns(final Column[] actualColumns,
            final Column[] expectedColumns)
    {
        final Set<Column> columns = new LinkedHashSet<>();
        for (final Column expectedColumn : expectedColumns)
        {
            final Column[] namedColumn = {expectedColumn};
            final Column[] definitions =
                    columnsNamedIn(actualColumns, namedColumn);
            columns.addAll(Arrays.asList(definitions));
        }
        return columns.toArray(new Column[0]);
    }

    /**
     * Keeps the columns whose name, without regard to case, is also the name of
     * one of the given other columns.
     *
     * @param columns
     *            The columns to keep from.
     * @param namedColumns
     *            The columns whose names decide which of columns to keep.
     * @return The kept columns, in columns' original order.
     */
    private Column[] columnsNamedIn(final Column[] columns,
            final Column[] namedColumns)
    {
        final Set<String> names =
                Arrays.stream(namedColumns).map(Column::getColumnName)
                        .map(name -> name.toLowerCase(Locale.ENGLISH))
                        .collect(Collectors.toSet());

        final List<Column> keptColumns = Arrays.stream(columns)
                .filter(col -> names.contains(
                        col.getColumnName().toLowerCase(Locale.ENGLISH)))
                .collect(Collectors.toList());
        return keptColumns.toArray(new Column[keptColumns.size()]);
    }

    private void logSortedTables(final SortedTable expectedSortedTable,
            final ITable actualSortedTable)
    {
        if (log.isTraceEnabled())
        {
            logSortedTable("expectedSortedTable", expectedSortedTable);
            if (actualSortedTable instanceof SortedTable)
            {
                logSortedTable("actualSortedTable",
                        (SortedTable) actualSortedTable);
            } else
            {
                // dbUnit can read the rows only once, and the comparison needs them
                log.trace("logSortedTables: actual table is not sorted");
            }
        }
    }

    private void logSortedTable(final String tableTypeName,
            final SortedTable table)
    {
        final String methodName = "logSortedTable:";
        final Column[] sortColumns = table.getSortColumns();
        log.trace("{} {} sortColumns={}", methodName, tableTypeName,
                sortColumns);
        try
        {
            final String tableContents = tableFormatter.format(table);
            log.trace("{} {} tableContents={}", methodName, tableTypeName,
                    tableContents);
        } catch (final DataSetException e)
        {
            log.error("{} Error trying to log table={}", methodName,
                    tableTypeName, e);
        }
    }

    /**
     * Compare the tables, enables easy overriding.
     * <p>
     * Uses {@link #failureHandler} when set; otherwise defers to
     * {@link Assertion#assertWithValueComparer(ITable, ITable, Column[], ValueComparer, Map)}'s
     * own {@link org.dbunit.assertion.DefaultFailureHandler}, configured with
     * additionalColumnInfo.
     *
     * @param expectedTable the table containing all expected results.
     * @param actualTable the table containing all actual results.
     * @param additionalColumnInfo the additional columns to include in failure messages.
     * @param defaultValueComparer the value comparer used when no more specific comparer is configured.
     * @param columnValueComparers the per-column value comparers to use;
     *            verifyData passes a copy whose keys match the column names
     *            without regard to case, or null when it has none.
     * @throws DatabaseUnitException if the tables' row counts, columns, or data do not match.
     */
    protected void compareData(final ITable expectedTable,
            final ITable actualTable, final Column[] additionalColumnInfo,
            final ValueComparer defaultValueComparer,
            final Map<String, ValueComparer> columnValueComparers)
            throws DatabaseUnitException
    {
        if (failureHandler == null)
        {
            Assertion.assertWithValueComparer(expectedTable, actualTable,
                    additionalColumnInfo, defaultValueComparer,
                    columnValueComparers);
        } else
        {
            Assertion.assertWithValueComparer(expectedTable, actualTable,
                    failureHandler, defaultValueComparer,
                    columnValueComparers);
        }
    }

    /**
     * Don't add excluded columns to additionalColumnInfo as they are not
     * compared. The verification then drops, from what this returns, the
     * columns the actual table does not have, for example one that was not
     * loaded from the database, as the fail message would show a not found
     * message for them.
     *
     * @param expectedTable
     *            Not null.
     * @param excludeColumns
     *            Nullable.
     * @return the additional column info, excluding excludeColumns.
     * @throws DataSetException if the expected table's columns cannot be retrieved.
     */
    protected Column[] makeAdditionalColumnInfo(final ITable expectedTable,
            final String[] excludeColumns) throws DataSetException
    {
        final Column[] allColumns =
                expectedTable.getTableMetaData().getColumns();

        return excludeColumns == null ? allColumns
                : makeAdditionalColumnInfo(excludeColumns, allColumns);
    }

    /**
     * Don't add excluded columns to additionalColumnInfo as they are not
     * compared. The exclude patterns match the way the column filters applied
     * to the compared tables do: without regard to case, and with
     * {@link DefaultColumnFilter}'s wildcard support. The verification then
     * drops, from what this returns, the columns the actual table does not
     * have, for example one that was not loaded from the database, as the fail
     * message would show a not found message for them.
     *
     * @param excludeColumns
     *            Not null.
     * @param allColumns
     *            Not null.
     * @return the additional column info, excluding excludeColumns.
     */
    protected Column[] makeAdditionalColumnInfo(final String[] excludeColumns,
            final Column[] allColumns)
    {
        return filterColumns(allColumns, excludeColumns, null, null);
    }

    /**
     * Make a <code>IDataSet</code> from the specified files with case sensitive
     * table names as false.
     *
     * @param dataFiles
     *            Represents the array of dbUnit data files.
     * @param dataFilesName
     *            Concept name of the data files, e.g. prep, expected.
     * @return The composite dataset.
     * @throws DataSetException
     *             On dbUnit errors.
     */
    public IDataSet makeCompositeDataSet(final String[] dataFiles,
            final String dataFilesName) throws DataSetException
    {
        return makeCompositeDataSet(dataFiles, dataFilesName, false);
    }

    /**
     * Make a <code>IDataSet</code> from the specified files. A table that
     * several files have takes its columns from the first of them that has any
     * column for it. dbUnit does not use a column that only a later file has,
     * and logs a warning when that file has a row of the table.
     *
     * @param dataFiles
     *            Represents the array of dbUnit data files; null is treated as
     *            none.
     * @param dataFilesName
     *            Concept name of the data files, e.g. prep, expected.
     * @param isCaseSensitiveTableNames
     *            true if case sensitive table names is on.
     * @return The composite dataset.
     * @throws DataSetException
     *             On dbUnit errors.
     */
    public IDataSet makeCompositeDataSet(final String[] dataFiles,
            final String dataFilesName, final boolean isCaseSensitiveTableNames)
            throws DataSetException
    {
        if (dataFileLoader == null)
        {
            throw new IllegalStateException(
                    "dataFileLoader is null; must configure or set it first");
        }

        final String[] files;
        if (dataFiles == null)
        {
            log.debug("makeCompositeDataSet: {} dataFiles is null, using none",
                    dataFilesName);
            files = new String[0];
        } else
        {
            files = dataFiles;
        }

        final int count = files.length;
        log.debug("makeCompositeDataSet: {} dataFiles count={}", dataFilesName,
                count);
        if (count == 0)
        {
            log.info("makeCompositeDataSet: Specified zero {} data files",
                    dataFilesName);
        }

        final UnusedFileColumnsWarning unusedFileColumnsWarning =
                new UnusedFileColumnsWarning(isCaseSensitiveTableNames);
        final IDataSet[] dataSets = new IDataSet[count];
        for (int i = 0; i < count; i++)
        {
            dataSets[i] = dataFileLoader.load(files[i]);
            unusedFileColumnsWarning.check(files[i], dataSets[i]).forEach(log::warn);
        }

        return new CompositeDataSet(dataSets, true, isCaseSensitiveTableNames);
    }

    /**
     * Apply the specified exclude and include column filters to the specified
     * table.
     *
     * @param table
     *            The table to apply the filters to.
     * @param excludeColumns
     *            The exclude filters; use null or empty array to mean exclude
     *            none.
     * @param includeColumns
     *            The include filters; use null or empty array to mean include
     *            all.
     * @return The filtered table.
     * @throws DataSetException if applying the filters fails.
     */
    public ITable applyColumnFilters(final ITable table,
            final String[] excludeColumns, final String[] includeColumns)
            throws DataSetException
    {
        if (table == null)
        {
            throw new IllegalArgumentException("table is null");
        }

        ITable filteredTable = table;

        // note: a filter with no include patterns accepts every column, so an
        // empty inclusion array includes all, the same as null
        if (includeColumns == null)
        {
            log.debug("applyColumnFilters: including columns=(all)");
        } else
        {
            log.debug("applyColumnFilters: including columns='{}'",
                    Arrays.toString(includeColumns));
        }

        if (excludeColumns == null || excludeColumns.length == 0)
        {
            log.debug("applyColumnFilters: excluding columns=(none)");
        } else
        {
            log.debug("applyColumnFilters: excluding columns='{}'",
                    Arrays.toString(excludeColumns));
        }

        // one filter over the unfiltered table, not one wrapper per filter: a
        // failure message looks a dropped column up only one wrapper deep
        if (includeColumns != null
                || (excludeColumns != null && excludeColumns.length > 0))
        {
            final DefaultColumnFilter columnFilter =
                    makeColumnFilter(excludeColumns, includeColumns);
            filteredTable = new ColumnFilterTable(table, columnFilter);
        }

        return filteredTable;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public IDataSet getPrepDataset()
    {
        return prepDataSet;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public IDataSet getExpectedDataset()
    {
        return expectedDataSet;
    }

    /**
     * Get the databaseTester.
     *
     * @see #databaseTester
     *
     * @return The databaseTester.
     */
    @Override
    public IDatabaseTester getDatabaseTester()
    {
        return databaseTester;
    }

    /**
     * Set the databaseTester. Replacing a different one first releases the
     * shared connection acquired from it, closing it only when
     * {@link #cleanupData()} would, and forgets what was resolved from it, so
     * the next step acquires its connection and case sensitivity setting from
     * the new one. An exception from that close is logged, not thrown, as the
     * connection is being discarded either way. An {@link Error} from it, such
     * as a verifying test double's, is thrown once the databaseTester is
     * replaced.
     *
     * @see #databaseTester
     *
     * @param databaseTester
     *            The databaseTester to set.
     */
    public void setDatabaseTester(final IDatabaseTester databaseTester)
    {
        if (databaseTester == this.databaseTester)
        {
            return;
        }

        try
        {
            releaseReplacedTestersConnection();
        } finally
        {
            this.databaseTester = databaseTester;
            this.cachedIsCaseSensitiveTableNames = null;
        }
    }

    /**
     * Release the shared connection acquired from the databaseTester about to
     * be replaced, closing it only when this instance owns it, and forget it
     * so the next step acquires one from the new databaseTester. Also discards
     * the row count check baseline captured from that connection, which says
     * nothing about the new databaseTester's database. Called before
     * the field is reassigned because {@link #connectionOwnership} reads the
     * outgoing databaseTester's listener to decide whether to close. An
     * exception from the close is logged, not thrown, as the connection is
     * being discarded either way; an {@link Error} is thrown, after the
     * connection is forgotten.
     */
    private void releaseReplacedTestersConnection()
    {
        rowCountBaselineTracker.discardBaseline();
        if (!isSharingConnection())
        {
            return;
        }

        try
        {
            closeReusableConnection();
        } catch (final Exception e)
        {
            log.warn("setDatabaseTester: could not close the connection of the"
                    + " tester it replaced", e);
        } finally
        {
            reusableConnectionHolder.discardOnFailure();
        }
    }

    /**
     * Get whether the connection lookupFeatureValue() and cleanupData() are
     * done with is closed.
     *
     * @see #closeConnectionAfterTest
     *
     * @return True if it is closed, false if not.
     * @since 3.4.0
     */
    public boolean isCloseConnectionAfterTest()
    {
        return closeConnectionAfterTest;
    }

    /**
     * Set whether the connection lookupFeatureValue() and cleanupData() are
     * done with is closed. Default is true. Set to false when databaseTester
     * shares a {@link org.dbunit.database.CachingConnectionProvider} across
     * test methods with a listener other than
     * {@link IOperationListener#NO_OP_OPERATION_LISTENER}, so this instance
     * does not close a connection other tests still expect to reuse. With the
     * no-op listener on databaseTester, or as this instance's own
     * {@link #getOperationListener()}, the connection is left open even when
     * this is true. Either way, the databaseTester must hand out the same
     * connection on repeated calls, or nothing closes the one left open; see the
     * class description.
     *
     * @see #closeConnectionAfterTest
     *
     * @param closeConnectionAfterTest
     *            True to close it, false to leave it open.
     * @since 3.4.0
     */
    public void setCloseConnectionAfterTest(
            final boolean closeConnectionAfterTest)
    {
        this.closeConnectionAfterTest = closeConnectionAfterTest;
    }

    /**
     * Get the dataFileLoader.
     *
     * @see #dataFileLoader
     *
     * @return The dataFileLoader.
     */
    public DataFileLoader getDataFileLoader()
    {
        return dataFileLoader;
    }

    /**
     * Set the dataFileLoader.
     *
     * @see #dataFileLoader
     *
     * @param dataFileLoader
     *            The dataFileLoader to set.
     */
    public void setDataFileLoader(final DataFileLoader dataFileLoader)
    {
        this.dataFileLoader = dataFileLoader;
    }

    /**
     * Set the prepDs.
     *
     * @see #prepDataSet
     *
     * @param prepDataSet
     *            The prepDs to set.
     */
    public void setPrepDs(final IDataSet prepDataSet)
    {
        this.prepDataSet = prepDataSet;
        this.configureTestFailure = null;
    }

    /**
     * Set the expectedDs.
     *
     * @see #expectedDataSet
     *
     * @param expectedDataSet
     *            The expectedDs to set.
     */
    public void setExpectedDs(final IDataSet expectedDataSet)
    {
        this.expectedDataSet = expectedDataSet;
        this.configureTestFailure = null;
    }

    /**
     * Get the tableDefs.
     *
     * @see #verifyTableDefs
     *
     * @return The tableDefs.
     */
    public VerifyTableDefinition[] getVerifyTableDefs()
    {
        return verifyTableDefs;
    }

    /**
     * Set the tableDefs.
     *
     * @see #verifyTableDefs
     *
     * @param verifyTableDefs
     *            The tableDefs to set.
     */
    public void setVerifyTableDefs(
            final VerifyTableDefinition[] verifyTableDefs)
    {
        this.verifyTableDefs = verifyTableDefs;
        this.configureTestFailure = null;
    }

    /**
     * Returns the verifier used to check that verify table definitions and the expected dataset agree.
     *
     * @return the verifier used to check that verify table definitions and the expected dataset agree.
     */
    public ExpectedDataSetAndVerifyTableDefinitionVerifier getExpectedDataSetAndVerifyTableDefinitionVerifier()
    {
        return expectedDataSetAndVerifyTableDefinitionVerifier;
    }

    /**
     * Sets the verifier used to check that verify table definitions and the expected dataset agree.
     *
     * @param expectedDataSetAndVerifyTableDefinitionVerifier the verifier to use.
     */
    public void setExpectedDataSetAndVerifyTableDefinitionVerifier(
            final ExpectedDataSetAndVerifyTableDefinitionVerifier expectedDataSetAndVerifyTableDefinitionVerifier)
    {
        this.expectedDataSetAndVerifyTableDefinitionVerifier =
                expectedDataSetAndVerifyTableDefinitionVerifier;
    }

    /**
     * Get the failureHandler.
     *
     * @see #failureHandler
     *
     * @return The failureHandler.
     * @since 3.5.0
     */
    public FailureHandler getFailureHandler()
    {
        return failureHandler;
    }

    /**
     * Set the failureHandler.
     *
     * @see #failureHandler
     *
     * @param failureHandler
     *            The failureHandler to set.
     * @since 3.5.0
     */
    public void setFailureHandler(final FailureHandler failureHandler)
    {
        this.failureHandler = failureHandler;
    }

    /**
     * Get the RowCountCheck in use.
     *
     * @see #rowCountBaselineTracker
     *
     * @return The RowCountCheck, or null if none has been resolved or set yet.
     * @since 3.6.0
     */
    public RowCountCheck getRowCountCheck()
    {
        return rowCountBaselineTracker.getRowCountCheck();
    }

    /**
     * Set the RowCountCheck, in place of the one otherwise resolved from the
     * shared connection's DatabaseConfig for each test. A check set here is
     * used as-is for every later test, until changed or set to null.
     *
     * @see #rowCountBaselineTracker
     *
     * @param rowCountCheck
     *            The RowCountCheck to use as-is, or null to resolve it from the
     *            shared connection's DatabaseConfig again for each test.
     * @since 3.6.0
     */
    public void setRowCountCheck(final RowCountCheck rowCountCheck)
    {
        rowCountBaselineTracker.setRowCountCheck(rowCountCheck);
    }
}
