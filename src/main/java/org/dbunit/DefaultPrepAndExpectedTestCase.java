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
import java.util.Properties;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import org.dbunit.assertion.DefaultFailureHandler;
import org.dbunit.assertion.DiffCollectingFailureHandler;
import org.dbunit.assertion.FailureHandler;
import org.dbunit.assertion.comparer.value.ValueComparer;
import org.dbunit.database.DatabaseConfig;
import org.dbunit.database.DatabaseConfigOverrides;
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
import org.dbunit.database.rowcount.RowCountCheckOverride;
import org.dbunit.dataset.Column;
import org.dbunit.dataset.ColumnFilterTable;
import org.dbunit.dataset.Columns;
import org.dbunit.dataset.CompositeDataSet;
import org.dbunit.dataset.DataSetException;
import org.dbunit.dataset.DefaultDataSet;
import org.dbunit.dataset.DefaultTableMetaData;
import org.dbunit.dataset.FilteredTableMetaData;
import org.dbunit.dataset.IDataSet;
import org.dbunit.dataset.ITable;
import org.dbunit.dataset.ITableMetaData;
import org.dbunit.dataset.SortedTable;
import org.dbunit.dataset.datatype.TypeCastException;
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
 * methods, set {@link #setCloseConnectionAfterTest(boolean)} to false so
 * cleanupData() does not close a connection other tests still expect to
 * reuse; the provider's owner is then responsible for closing it once,
 * itself, when the whole run finishes. Leaving the connection open, which a
 * no-op listener on the databaseTester does too, requires a databaseTester
 * that hands out the same connection on repeated calls, as one over a
 * CachingConnectionProvider or over one fixed connection does. With one that
 * hands out a new connection each time, such as a
 * {@link JdbcDatabaseTester} without a CachingConnectionProvider or a
 * {@link DataSourceDatabaseTester} over a connection pool, nothing closes the
 * connection left open. An instance used for one test leaves one open after
 * it. An instance reused across tests keeps one for its next test, and leaves
 * another open each time a failure makes this class forget the connection so
 * that the next step acquires another. The tear down operation or the row
 * count check failing does that, as does a failure to set up a new
 * connection, or of a step that acquired it while configuring the test or
 * capturing the row count baseline. A failure of the test steps, of the
 * verification or of the setup operation alone keeps the connection.
 * This class logs a warning when it detects a {@link JdbcDatabaseTester}
 * without a CachingConnectionProvider in that situation.
 * <p>
 * Closing the connection is as much a mistake for a databaseTester that hands
 * out the same connection again. A {@link DefaultDatabaseTester} over one fixed
 * connection has no way to replace it once closed, so every later test that
 * uses the databaseTester finds it closed, and a databaseTester that reports no
 * operation listener cannot say that it keeps its connection open for another
 * owner. This class logs a warning when it is about to close the connection of
 * either for a second test, as a databaseTester built for one test is right to
 * have its connection closed. The no-op listener on the databaseTester or
 * {@link #setCloseConnectionAfterTest(boolean)} set to false prevents it. A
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
 * onSetup() and onTearDown() itself. The listener never hears that an operation
 * finished, as this class decides when the shared connection closes.
 * <p>
 * The connection must be in autocommit mode. The setup and teardown
 * operations run here (CLEAN_INSERT, DELETE_ALL, ...) do not manage a
 * transaction of their own, and {@link org.dbunit.operation.TransactionOperation}
 * refuses a connection whose autocommit is already off, so on a
 * non-autocommit connection dbUnit does not commit the prep and teardown
 * writes, and it ends no transaction it did not begin: they are invisible
 * to any other connection until the connection's owner ends the transaction,
 * and - with
 * {@link #setCloseConnectionAfterTest(boolean)} false - held as locks on a
 * connection the database's idle-in-transaction timeout may terminate
 * mid-run. This class logs a warning when it detects such a connection.
 * <p>
 * The {@code verifyData()} method hands assertion failures to
 * {@link org.dbunit.assertion.DefaultFailureHandler} by default, which throws
 * on the first mismatch found. Set {@link #setFailureHandler(FailureHandler)}
 * to, for example, a {@link org.dbunit.assertion.DiffCollectingFailureHandler}
 * to collect every {@link org.dbunit.assertion.Difference} instead; that is
 * not the default since most tests want to keep failing fast. A collecting
 * handler does not fail {@code verifyData()}: whoever calls it reads the
 * handler's list afterwards. The annotation runtime ({@code DbUnitExtension},
 * {@code DbUnitTestExecutionListener}), which drives an instance it builds or
 * one injected with {@code @DbUnitTestCase}, does so: it fails the test with
 * the collected differences after {@code postTest()}.
 * <p>
 * Not thread-safe. An instance holds the state of one test at a time: its
 * datasets, verify table definitions, shared connection and row count
 * baseline. Use one instance per concurrently running test, for example a
 * Spring prototype bean, or turn off parallel execution for tests that share
 * an instance, such as one in a static {@code @DbUnitTestCase} field.
 * Otherwise concurrent tests overwrite each other's datasets and close each
 * other's connection.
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
     * not close a connection other tests still expect to reuse.
     *
     * @since 3.4.0
     */
    private boolean closeConnectionAfterTest = true;

    /**
     * The operation setupData() runs, instead of the databaseTester's own; null, the default,
     * runs the databaseTester's.
     *
     * @since 3.6.0
     */
    private DatabaseOperation setUpOperation;

    /**
     * The operation cleanupData() runs, instead of the databaseTester's own; null, the default,
     * runs the databaseTester's.
     *
     * @since 3.6.0
     */
    private DatabaseOperation tearDownOperation;

    // per test data
    private IDataSet prepDataSet = new DefaultDataSet();
    private IDataSet expectedDataSet = new DefaultDataSet();
    private VerifyTableDefinition[] verifyTableDefs = {};

    /**
     * Decides whether this instance may close the connection it shares across a test's
     * lifecycle. It reads {@link #closeConnectionAfterTest} and {@link #getOwnershipListener()}
     * each time it is asked, as both can still change after construction.
     *
     * @since 3.6.0
     */
    private final ConnectionOwnership connectionOwnership = new ConnectionOwnership(
            () -> closeConnectionAfterTest, this::getOwnershipListener);

    /**
     * Warns, once the databaseTester serves a second test, that the connection it may hand out
     * again is going to be closed. Told when each lifecycle of this instance ends, at the end of
     * {@link #cleanupData()}, so that an instance reused across tests counts each test once,
     * except one whose lifecycle ended without it, see {@link ClosedFixedConnectionWarning}.
     *
     * @since 3.6.0
     */
    private final ClosedFixedConnectionWarning closedFixedConnectionWarning =
            new ClosedFixedConnectionWarning(connectionOwnership, () -> databaseTester);

    /**
     * Connection shared by setupData()/verifyData()/cleanupData() for one
     * test's lifecycle instead of each acquiring (and often closing) its own:
     * acquired lazily on first use from the databaseTester, through
     * {@link #getReusableConnection()}, closed once
     * by cleanupData() unless {@link #closeConnectionAfterTest} is false or
     * the tester's or this instance's operation listener is the no-op one,
     * and re-acquired if the pool or server closed it between reused test
     * methods.
     *
     * @since 3.6.0
     */
    private final TestScopedConnection reusableConnectionHolder = newReusableConnectionHolder();

    /**
     * Builds {@link #reusableConnectionHolder}. Its {@link ConnectionOwnership}
     * reads {@link #closeConnectionAfterTest} and {@link #getOwnershipListener()}
     * fresh at release time. Since 3.6.0 a listener that is
     * {@link IOperationListener#NO_OP_OPERATION_LISTENER} keeps
     * cleanupData() from closing the connection even when
     * {@link #closeConnectionAfterTest} is true - the established signal that the
     * connection is owned elsewhere, now honored on this path too and not only
     * by the annotation runtime. On each connection it acquires, it logs the warnings of
     * {@link AutoCommitOffWarning}, {@link ClosedConnectionHandedOutWarning},
     * {@link LeftOpenConnectionWarning} and {@link ClosedFixedConnectionWarning}, the last three
     * reading the databaseTester when they run, as the databaseTester can change between tests.
     *
     * @return The holder.
     */
    private TestScopedConnection newReusableConnectionHolder()
    {
        final ClosedConnectionHandedOutWarning closedConnectionHandedOutWarning =
                new ClosedConnectionHandedOutWarning(() -> databaseTester);
        final LeftOpenConnectionWarning leftOpenConnectionWarning =
                new LeftOpenConnectionWarning(connectionOwnership, () -> databaseTester);
        final Consumer<IDatabaseConnection> warnings =
                new AutoCommitOffWarning(() -> databaseTester)
                .andThen(closedConnectionHandedOutWarning).andThen(leftOpenConnectionWarning)
                .andThen(closedFixedConnectionWarning);
        return new TestScopedConnection(this::acquireSharedConnection, connectionOwnership,
                warnings);
    }

    /**
     * Acquires the connection {@link #reusableConnectionHolder} shares: the databaseTester's
     * connection, which this method tells the databaseTester's own listener about first, as the
     * tester does when it drives onSetup() itself, and then applies
     * {@link #setUpDatabaseConfig(DatabaseConfig)} to, as {@link #getConnection()} does, so this
     * instance's values win over what the listener sets. Every step that reads the connection's
     * configuration, among them the case sensitivity {@link #configureTest} resolves and the row
     * count check baseline, gets the connection through here, so the listener has run before any
     * of them. {@link #getConnection()} cannot release a connection whose configuration fails to
     * apply, for example because a {@code databaseConfigProperties} value is invalid, so one the
     * databaseTester hands out afresh on each call would be referenced by nothing and leak. This
     * releases it, honoring who owns it, before the failure propagates, whether the listener or
     * the configuration failed.
     *
     * @return The connection, configured.
     * @throws Exception If the databaseTester cannot supply a connection, its listener fails, or
     *             applying the configuration fails.
     */
    private IDatabaseConnection acquireSharedConnection() throws Exception
    {
        requireDatabaseTester();

        final IDatabaseConnection connection = databaseTester.getConnection();
        if (connection == null)
        {
            throw new IllegalStateException("databaseTester.getConnection() returned null; a test"
                    + " lifecycle needs a connection to run its operations on.");
        }
        try
        {
            tellTestersListenerAboutConnection(connection);
            setUpDatabaseConfig(connection.getConfig());
        } catch (final Throwable t)
        {
            reusableConnectionHolder.adopt(connection);
            closeReusableConnectionSuppressing(t);
            throw t;
        }
        return connection;
    }

    /**
     * Returns the listener {@link ConnectionOwnership} consults to decide whether this
     * instance may close the shared connection. The no-op listener is the signal that a
     * connection is managed elsewhere, and a caller sets it on whichever it controls: the
     * tester it hands this instance, or - for a subclass - this instance's own
     * {@link #getOperationListener()}. Either one being the no-op listener therefore wins;
     * otherwise this instance's own listener is returned.
     *
     * @return The no-op listener, if either listener is it; otherwise this instance's own
     *         listener.
     */
    private IOperationListener getOwnershipListener()
    {
        final IOperationListener ownListener = getOperationListener();
        if (databaseTester == null)
        {
            return ownListener;
        }

        final IOperationListener testerListener = databaseTester.getOperationListener();
        if (testerListener == IOperationListener.NO_OP_OPERATION_LISTENER)
        {
            return testerListener;
        }
        return ownListener;
    }

    /**
     * isCaseSensitiveTableNames as resolved by configureTest(), cached so
     * cleanupData() does not need a second connection just to re-read this
     * same DatabaseConfig feature flag.
     *
     * @since 3.4.0
     */
    private Boolean cachedIsCaseSensitiveTableNames;

    /**
     * Manages the row count check baseline used by preTest() and cleanupData() to detect a
     * table the test left dirty - either one it should have cleaned up and did not, or a
     * reference table it wrongly cleaned.
     *
     * @since 3.6.0
     */
    private final RowCountBaselineTracker rowCountBaselineTracker = new RowCountBaselineTracker();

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
     * instead. Such a handler does not throw, so the caller of
     * verifyData() has to read its collected differences; the annotation
     * runtime does and fails the test with them.
     *
     * @since 3.5.0
     */
    private FailureHandler failureHandler;

    /**
     * DatabaseConfig property name/value pairs applied to the connection shared by
     * setupData(), verifyData() and cleanupData(), when {@link #getReusableConnection()}
     * acquires it and again on a connection kept from an earlier test - see
     * {@link #setUpDatabaseConfig(DatabaseConfig)}. Null (the default) applies none.
     *
     * @since 3.6.0
     */
    private Properties databaseConfigProperties;

    /**
     * Applies {@link #databaseConfigProperties} to a connection's {@link DatabaseConfig} and
     * puts back what they replaced when this test's lifecycle ends, so a connection kept past
     * the test - {@link #closeConnectionAfterTest} false, or the no-op listener - carries none
     * of this test's values into whatever uses it next.
     *
     * @since 3.6.0
     */
    private DatabaseConfigOverrides databaseConfigOverrides =
            new DatabaseConfigOverrides(new Properties());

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
     * expected data or verify table definitions, so a cleanupData() that
     * follows cleans nothing left over from an earlier test. The shared
     * connection it acquired is released too; one the caller had already
     * resolved, for example by injecting it into a test method parameter, is
     * left open for the caller.
     */
    @Override
    public void configureTest(
            final VerifyTableDefinition[] verifyTableDefinitions,
            final String[] prepDataFiles, final String[] expectedDataFiles)
            throws Exception
    {
        requireDatabaseTester();
        log.debug("configureTest: saving instance variables");

        configuringTest(() -> configure(verifyTableDefinitions, prepDataFiles,
                expectedDataFiles));
    }

    /**
     * {@inheritDoc}
     * <p>
     * Honors {@link PrepAndExpectedTestData#verifyingExpectedTables(String[], String[])}: one
     * {@link VerifyTableDefinition} per table of the expected dataset this loads, the one the
     * bundle defines for the table when it does and a default one otherwise, so each expected
     * data file is parsed once. A subclass that overrides
     * {@link #configureTest(VerifyTableDefinition[], String[], String[])} may expect the
     * definitions it is given, so for it they are derived by loading the expected data files
     * first, and passed on. {@link #preTest(PrepAndExpectedTestData)} and
     * {@link #runTest(PrepAndExpectedTestData, PrepAndExpectedTestCaseSteps)} do the same for a
     * subclass that overrides the array {@code preTest} or {@code runTest}. Fails and cleans up
     * as {@code configureTest} does, also when loading the expected data files for such a
     * subclass fails.
     */
    @Override
    public void configureTest(final PrepAndExpectedTestData testData) throws Exception
    {
        if (testData.isVerifyingEveryExpectedTable())
        {
            configureVerifyingEveryExpectedTable(testData.getPrepDataFiles(),
                    testData.getExpectedDataFiles(), testData.getVerifyTableDefinitions());
        } else
        {
            PrepAndExpectedTestCase.super.configureTest(testData);
        }
    }

    /**
     * Configures the test to verify every table of the expected data files, each with its
     * definition from {@code definitions} when that has one and a default one otherwise.
     */
    private void configureVerifyingEveryExpectedTable(final String[] prepDataFiles,
            final String[] expectedDataFiles, final VerifyTableDefinition[] definitions)
            throws Exception
    {
        if (isArrayConfigureTestOverridden())
        {
            configuringTest(() ->
            {
                final VerifyTableDefinition[] derived =
                        deriveVerifyTableDefinitions(expectedDataFiles, definitions);
                configureTest(derived, prepDataFiles, expectedDataFiles);
            });
            return;
        }

        configuringTest(() ->
        {
            configureTest(new VerifyTableDefinition[0], prepDataFiles, expectedDataFiles);
            this.verifyTableDefs =
                    makeVerifyTableDefinitions(expectedDataSet.getTableNames(), definitions);
        });
    }

    /**
     * Loads the prep and expected datasets, combined by the shared connection's case
     * sensitivity, and keeps them with the verify table definitions for this test.
     */
    private void configure(final VerifyTableDefinition[] verifyTableDefinitions,
            final String[] prepDataFiles, final String[] expectedDataFiles) throws Exception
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
    }

    /**
     * Runs a step that configures the test, emptying the per-test data when it fails - see
     * {@link #clearPerTestData()} - and releasing the shared connection as
     * {@link #releasingIfAcquiredOnFailure(LifecycleStep)} does. Both are idempotent, so a step
     * that calls configureTest(), which runs through here too, cleans up the same way.
     */
    private void configuringTest(final LifecycleStep step) throws Exception
    {
        try
        {
            releasingIfAcquiredOnFailure(step);
        } catch (final Throwable t)
        {
            clearPerTestData();
            throw t;
        }
    }

    /**
     * Runs a lifecycle step, and when it fails, an {@link Error} included, releases the shared
     * connection if the step is what acquired it, attaching a close failure to the step's
     * failure: a caller that runs no postTest() after a step that failed before setupData(), as
     * the annotation runtime does when configureTest() fails, would have nothing else release it,
     * while runTest() runs postTest(false), and so cleanupData(), after any failed step. A
     * connection already acquired before the step, for example by injecting it into a test
     * method parameter, is left open for the caller.
     */
    private void releasingIfAcquiredOnFailure(final LifecycleStep step) throws Exception
    {
        final boolean acquiredConnectionHere = reusableConnectionHolder.peekConnection() == null;
        try
        {
            step.run();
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
     * One step of this test's lifecycle that may acquire the shared connection.
     */
    @FunctionalInterface
    private interface LifecycleStep
    {
        void run() throws Exception;
    }

    /**
     * Makes one {@link VerifyTableDefinition} per table of the expected data files, read with
     * the dataFileLoader, in first-seen order. Reads the files only to list their tables, for a
     * subclass that expects the definitions
     * {@link #configureTest(VerifyTableDefinition[], String[], String[])} is given.
     */
    private VerifyTableDefinition[] deriveVerifyTableDefinitions(
            final String[] expectedDataFiles, final VerifyTableDefinition[] definitions)
            throws DataSetException
    {
        final Set<String> tableNames = new LinkedHashSet<>();
        for (final String path : expectedDataFiles)
        {
            tableNames.addAll(Arrays.asList(dataFileLoader.load(path).getTableNames()));
        }
        return makeVerifyTableDefinitions(tableNames.toArray(new String[0]), definitions);
    }

    /**
     * Derives the definitions of a bundle that verifies every expected table, for a subclass
     * that overrides the array {@code preTest} or {@code runTest} and so expects them, as it
     * does for an overridden array {@code configureTest}. Empties the per-test data when loading
     * the expected data files fails, as {@link #configuringTest(LifecycleStep)} does, so the
     * {@code cleanupData()} that follows cleans nothing left over from an earlier test.
     */
    private VerifyTableDefinition[] deriveVerifyTableDefinitions(
            final PrepAndExpectedTestData testData) throws DataSetException
    {
        try
        {
            return deriveVerifyTableDefinitions(testData.getExpectedDataFiles(),
                    testData.getVerifyTableDefinitions());
        } catch (final Throwable t)
        {
            clearPerTestData();
            throw t;
        }
    }

    /**
     * Makes one {@link VerifyTableDefinition} per table: the one {@code definitions} holds for
     * the table, matched by name ignoring case, and a default one for the others.
     */
    private VerifyTableDefinition[] makeVerifyTableDefinitions(final String[] tableNames,
            final VerifyTableDefinition[] definitions)
    {
        final VerifyTableDefinition[] made = new VerifyTableDefinition[tableNames.length];
        for (int i = 0; i < tableNames.length; i++)
        {
            made[i] = definitionFor(tableNames[i], definitions);
        }
        return made;
    }

    private static VerifyTableDefinition definitionFor(final String tableName,
            final VerifyTableDefinition[] definitions)
    {
        for (final VerifyTableDefinition definition : definitions)
        {
            if (definition.getTableName().equalsIgnoreCase(tableName))
            {
                return definition;
            }
        }
        return new VerifyTableDefinition(tableName, (String[]) null);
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

    /**
     * {@inheritDoc} Applies {@link #databaseConfigProperties}, when set - the composition-based
     * equivalent of overriding this method, for a caller that cannot subclass to do so directly
     * (e.g. {@code org.dbunit.annotation}'s {@code @DbUnitProperty}). The values replaced are
     * put back when this test's lifecycle ends - see {@link #cleanupData()}.
     *
     * <p>The lifecycle retrieves its connection several times, and each retrieval calls this
     * method. The values are applied once per {@link DatabaseConfig} until they are put back, and
     * a later call does nothing, so a property set on the {@link DatabaseConfig} directly in
     * between is not overwritten. The exception is a database tester with an operation listener
     * of its own, which may change any of the values at each set up and tear down operation: the
     * values are applied again directly after it, so they still win.
     *
     * <p><strong>Note:</strong> a subclass overriding this method must call
     * {@code super.setUpDatabaseConfig(config)} to keep
     * {@link #setDatabaseConfigProperties(java.util.Properties)} - and therefore
     * {@code @DbUnitProperty} on the annotation-driven path - working.
     *
     * @throws IllegalStateException If a property value is invalid for its target
     *             {@link DatabaseConfig} entry.
     */
    @Override
    protected void setUpDatabaseConfig(final DatabaseConfig config)
    {
        if (databaseConfigOverrides.hasAppliedTo(config))
        {
            return;
        }

        applyDatabaseConfigProperties(config);
    }

    /**
     * Applies {@link #databaseConfigProperties} to a connection's {@link DatabaseConfig},
     * whether or not they are already in force, remembering what they replace.
     *
     * @param config The configuration to apply them to.
     * @throws IllegalStateException If a property value is invalid for its target
     *             {@link DatabaseConfig} entry, or the class it names fails to instantiate.
     */
    private void applyDatabaseConfigProperties(final DatabaseConfig config)
    {
        try
        {
            databaseConfigOverrides.applyTo(config);
        } catch (final Exception e)
        {
            throw new IllegalStateException("Failed to apply a databaseConfigProperties value.",
                    e);
        }
    }

    /**
     * Reads a feature of the shared connection's {@link DatabaseConfig}, acquiring the
     * connection on first use. Its callers, configureTest() and cleanupData(), release that
     * connection when they fail.
     */
    private boolean lookupFeatureValue(final String featureName)
            throws Exception
    {
        final IDatabaseConnection reusableConnection = getReusableConnection();
        final DatabaseConfig config = reusableConnection.getConfig();
        return config.getFeature(featureName);
    }

    /**
     * Return the connection shared by lookupFeatureValue(), setupData(),
     * verifyData() and cleanupData() for the current test's lifecycle,
     * acquiring it on first use instead of a fresh connection at each step.
     * <p>
     * When {@link #closeConnectionAfterTest} is false this connection is kept
     * across test methods, where the connection pool can close it between
     * tests, as can a bounced application context or a
     * {@link org.dbunit.database.CachingConnectionProvider#close()}. A closed
     * one is discarded before it is handed back, so the next call re-acquires
     * from databaseTester - letting a
     * {@link org.dbunit.database.CachingConnectionProvider} behind it supply a
     * live replacement - rather than this instance reusing a connection every
     * later lifecycle step would only fail on. Whether it is closed is what
     * {@link java.sql.Connection#isClosed()} reports: a {@code close()} call, and
     * possibly a failure the driver has already noticed. A connection the server
     * dropped before anything noticed reads open, so this method hands it back
     * and the next use of it fails.
     * <p>
     * This method is for the annotation runtime in {@code org.dbunit.annotation.runtime}, which
     * calls it to share this connection with the parameters it injects. It is public because that
     * runtime lives in another package. Test code should not rely on it.
     *
     * @return The shared connection.
     * @throws Exception On dbUnit errors.
     * @since 3.6.0
     */
    public IDatabaseConnection getReusableConnection() throws Exception
    {
        final IDatabaseConnection connection = reusableConnectionHolder.getConnection();
        applyDatabaseConfigPropertiesToKeptConnection(connection);
        return connection;
    }

    /**
     * Applies {@link #databaseConfigProperties} to a connection kept from an earlier test, whose
     * values {@link #restoreDatabaseConfig()} put back at the end of it. A newly acquired
     * connection already has them, from {@link #setUpDatabaseConfig(DatabaseConfig)}; a kept one
     * is handed back without that running again, and the first reads of its
     * {@link DatabaseConfig} - the case sensitivity {@link #configureTest} resolves, the row
     * count check baseline - come before {@link #setupData()} retrieves it through the listener.
     *
     * @param connection The connection about to be handed out; may be null.
     */
    private void applyDatabaseConfigPropertiesToKeptConnection(
            final IDatabaseConnection connection)
    {
        if (connection == null || databaseConfigOverrides.isEmpty())
        {
            return;
        }

        final DatabaseConfig config = connection.getConfig();
        if (databaseConfigOverrides.hasAppliedTo(config))
        {
            return;
        }
        setUpDatabaseConfig(config);
    }

    /**
     * Puts back the {@link DatabaseConfig} values {@link #databaseConfigProperties} replaced, at
     * the end of this test's lifecycle or when the properties change.
     */
    private void restoreDatabaseConfig()
    {
        databaseConfigOverrides.restore();
    }

    /**
     * Release the connection shared by lookupFeatureValue(), setupData(),
     * verifyData() and cleanupData(), if one was acquired: closes it and
     * forgets it when {@link #closeConnectionAfterTest} is true (the default)
     * and neither the tester's nor this instance's operation listener leaves
     * every connection open, as the no-op listener does; otherwise
     * leaves it open for its real owner - a
     * {@link org.dbunit.database.CachingConnectionProvider}, an
     * externally-supplied fixed connection - and keeps it memoized so a later
     * lifecycle step reuses it rather than orphaning another. A kept connection
     * the pool or server has since closed is dropped and re-acquired on the
     * next {@link #getReusableConnection()}.
     *
     * @throws Exception On close errors.
     * @since 3.4.0
     */
    private void closeReusableConnection() throws Exception
    {
        try
        {
            reusableConnectionHolder.release();
        } finally
        {
            restoreDatabaseConfig();
        }
    }

    /**
     * Close the reusable connection, attaching any close failure to the given
     * primary throwable via {@link Throwable#addSuppressed(Throwable)} rather
     * than letting it replace and hide the primary. Mirrors the exception
     * safety of {@link #runTest} and {@code DatabaseTestCase.tearDown(Throwable)}.
     * <p>
     * Only ever called from a lifecycle step that has already failed, so it also
     * forgets the shared connection even when {@link #closeConnectionAfterTest}
     * is false and {@link #closeReusableConnection()} therefore left it open: a
     * step that just threw may have broken it, so the next
     * {@link #getReusableConnection()} re-acquires rather than reusing it. Any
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
        restoreDatabaseConfig();
    }

    /**
     * Runs a set up or tear down operation on the shared connection
     * {@link #getReusableConnection()} hands out, after telling the listeners about it with
     * {@link #tellListenersAboutConnection(IDatabaseConnection)}. A NONE operation retrieves no
     * connection and tells no listener, as when a databaseTester runs it; the databaseTester's
     * own listener has heard about the shared connection anyway, when it was acquired. No
     * listener is ever told the operation finished, as this instance, not a listener, decides
     * when the shared connection closes.
     *
     * @param operation
     *            The operation to run.
     * @param dataSet
     *            The dataset to run it against.
     * @throws Exception
     *             On dbUnit errors.
     * @since 3.6.0
     */
    private void runOperation(final DatabaseOperation operation, final IDataSet dataSet)
            throws Exception
    {
        if (operation == DatabaseOperation.NONE)
        {
            return;
        }

        final IDatabaseConnection connection = getReusableConnection();
        tellListenersAboutConnection(connection);
        operation.execute(connection, dataSet);
    }

    /**
     * Tells the listeners about a connection a set up or tear down operation is about to run
     * on. When the databaseTester has a listener of its own, a caller's way to configure every
     * connection, it is told first, as it is when the tester drives onSetup()/onTearDown()
     * itself, and this instance's own listener, which applies
     * {@link #setUpDatabaseConfig(DatabaseConfig)}, second, so the values this instance applies
     * win. As that call does nothing for a connection the values are already applied to, they
     * are applied again directly after the databaseTester's listener, which may have changed
     * any of them. The databaseTester's listener heard about the connection when it was
     * acquired too, see {@link #tellTestersListenerAboutConnection(IDatabaseConnection)}, and
     * hears about it again here, as the tester's own listener does at each operation the tester
     * runs. A databaseTester listener that is this instance's own, or the no-op listener, is
     * not told again.
     *
     * @param connection
     *            The connection the operation runs on.
     */
    private void tellListenersAboutConnection(final IDatabaseConnection connection)
    {
        final IOperationListener testersListener = getTestersListenerToTell();
        if (testersListener != null)
        {
            testersListener.connectionRetrieved(connection);
            applyDatabaseConfigProperties(connection.getConfig());
        }
        getOperationListener().connectionRetrieved(connection);
    }

    /**
     * Tells the databaseTester's own listener about the connection this instance has just
     * acquired, before any step reads its configuration. Does nothing when
     * {@link #getTestersListenerToTell()} finds no listener to tell.
     *
     * @param connection
     *            The connection just acquired from the databaseTester.
     */
    private void tellTestersListenerAboutConnection(final IDatabaseConnection connection)
    {
        final IOperationListener testersListener = getTestersListenerToTell();
        if (testersListener != null)
        {
            testersListener.connectionRetrieved(connection);
        }
    }

    /**
     * Returns the databaseTester's own listener when this instance tells it about a
     * connection, and null when it does not: the databaseTester has none, the listener is this
     * instance's own, which is told on its own, or it is the no-op listener, which does
     * nothing.
     *
     * @return The listener to tell, or null if there is none.
     */
    private IOperationListener getTestersListenerToTell()
    {
        final IOperationListener testersListener = getTestersOwnListener();
        if (testersListener == null || testersListener == getOperationListener()
                || testersListener == IOperationListener.NO_OP_OPERATION_LISTENER)
        {
            return null;
        }
        return testersListener;
    }

    /**
     * Returns the databaseTester's own listener. The plain {@link DefaultOperationListener}
     * every {@link AbstractDatabaseTester} starts with counts as none, as it does nothing when a
     * connection is retrieved; a subclass of it does not.
     *
     * @return The databaseTester's own listener, or null if it has none.
     */
    private IOperationListener getTestersOwnListener()
    {
        if (databaseTester == null)
        {
            return null;
        }

        final IOperationListener testersListener = databaseTester.getOperationListener();
        if (testersListener != null && testersListener.getClass() == DefaultOperationListener.class)
        {
            return null;
        }
        return testersListener;
    }

    /**
     * {@inheritDoc}
     * <p>
     * Captures the row count check baseline, if enabled, before setting up the prep data - see
     * {@link RowCountCheck#capture(IDatabaseConnection)}. Keeps a baseline this instance
     * already holds, one that {@code setUp()} or an earlier {@code preTest()} captured and
     * nothing has verified or discarded, as it predates the prep data set up since. A run on a
     * reused instance that ends without {@link #cleanupData()} therefore leaves its baseline
     * to the next run. When setting up fails, discards the baseline.
     */
    @Override
    public void preTest() throws Exception
    {
        setupDataWithRowCountBaseline();
    }

    /**
     * Runs {@link #setupData()} after capturing the row count check baseline, and discards the
     * baseline when setupData() fails.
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
     * Capture the row count check baseline, using the connection shared with the rest of this
     * test's lifecycle. A no-op that leaves no baseline captured when the check is disabled,
     * and one that keeps the baseline when this instance already holds one.
     *
     * @throws Exception On dbUnit errors.
     * @since 3.6.0
     */
    private void captureRowCountBaselineUnlessHeld() throws Exception
    {
        if (rowCountBaselineTracker.hasBaseline())
        {
            return;
        }
        releasingIfAcquiredOnFailure(
                () -> rowCountBaselineTracker.capture(getReusableConnection()));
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
     * <p>
     * A bundle that verifies every expected table configures the test as
     * {@link #configureTest(PrepAndExpectedTestData)} does, then sets up the database. A
     * subclass that overrides {@link #preTest(VerifyTableDefinition[], String[], String[])} is
     * called instead, as it is for any other bundle, with the definitions derived by loading the
     * expected data files first.
     */
    @Override
    public void preTest(final PrepAndExpectedTestData testData) throws Exception
    {
        if (testData.isVerifyingEveryExpectedTable())
        {
            preTestVerifyingEveryExpectedTable(testData);
        } else
        {
            PrepAndExpectedTestCase.super.preTest(testData);
        }
    }

    /**
     * Sets up the test for a bundle that verifies every expected table: through the array
     * {@code preTest} when a subclass overrides it, as for any other bundle, else by
     * configuring the test from the bundle and setting up the database.
     */
    private void preTestVerifyingEveryExpectedTable(final PrepAndExpectedTestData testData)
            throws Exception
    {
        if (isArrayPreTestOverridden())
        {
            final VerifyTableDefinition[] derived = deriveVerifyTableDefinitions(testData);
            preTest(derived, testData.getPrepDataFiles(), testData.getExpectedDataFiles());
            return;
        }

        configureTest(testData);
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
        return runPreparedTest(() -> preTest(verifyTables, prepDataFiles, expectedDataFiles),
                testSteps);
    }

    /**
     * {@inheritDoc}
     * <p>
     * A bundle that verifies every expected table prepares the test as
     * {@link #preTest(PrepAndExpectedTestData)} does. A subclass that overrides
     * {@link #runTest(VerifyTableDefinition[], String[], String[], PrepAndExpectedTestCaseSteps)}
     * is called instead, as it is for any other bundle, with the definitions derived by loading
     * the expected data files first. When loading them fails, nothing has run yet, and the
     * per-test data is emptied.
     */
    @Override
    public Object runTest(final PrepAndExpectedTestData testData,
            final PrepAndExpectedTestCaseSteps testSteps) throws Exception
    {
        if (testData.isVerifyingEveryExpectedTable())
        {
            return runTestVerifyingEveryExpectedTable(testData, testSteps);
        }
        return PrepAndExpectedTestCase.super.runTest(testData, testSteps);
    }

    /**
     * Runs the test for a bundle that verifies every expected table: through the array
     * {@code runTest} when a subclass overrides it, as for any other bundle, else by preparing
     * the test from the bundle and running the steps.
     */
    private Object runTestVerifyingEveryExpectedTable(final PrepAndExpectedTestData testData,
            final PrepAndExpectedTestCaseSteps testSteps) throws Exception
    {
        if (isArrayRunTestOverridden())
        {
            final VerifyTableDefinition[] derived = deriveVerifyTableDefinitions(testData);
            return runTest(derived, testData.getPrepDataFiles(), testData.getExpectedDataFiles(),
                    testSteps);
        }

        return runPreparedTest(() -> preTest(testData), testSteps);
    }

    private Object runPreparedTest(final LifecycleStep preTestStep,
            final PrepAndExpectedTestCaseSteps testSteps) throws Exception
    {
        final Object result;

        try
        {
            preTestStep.run();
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
     * When {@code verifyData} is false - the test steps already failed - discards any
     * captured row count check baseline, so cleanupData() skips that check too: the database
     * is in an unknown state, so a count difference would be noise around the real failure,
     * not a finding worth its own report. A verification failure that is thrown discards it
     * the same way, so cleanupData() does not throw a row count difference in its place: the
     * comparison failure names what differs and is the one to fix first, while a cleanup
     * failure still shadows it as before. A {@link DiffCollectingFailureHandler} throws
     * nothing for a value that differs, so the baseline stays and cleanupData() still throws a
     * row count difference; the differences stay in the handler for the caller to read, and
     * the annotation-driven lifecycle fails the test with them and attaches the row count
     * difference as a suppressed exception.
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
     * Runs the tear down operation against the connection shared with
     * setupData() and verifyData() for this test's lifecycle, then closes it.
     * See #800. A failure of the tear down operation or of the row count
     * check, an {@link Error} such as an {@link AssertionError} from the
     * tester's listener included, releases the connection the same way and
     * propagates unchanged. Such a failure discards the row count check
     * baseline too, so a later cleanupData() on this instance, such as the
     * legacy tearDown(), does not verify it. Either way this test's lifecycle
     * ends here.
     */
    @Override
    public void cleanupData() throws Exception
    {
        requireDatabaseTester();
        try
        {
            cleanUpAndRelease();
        } finally
        {
            closedFixedConnectionWarning.lifecycleEnded();
        }
    }

    /**
     * Runs the tear down operation and the row count check, and releases the shared connection,
     * also when either fails.
     */
    private void cleanUpAndRelease() throws Exception
    {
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
     * Verify the row count check baseline, if one was captured, using the connection shared
     * with the rest of this test's lifecycle. A no-op when no baseline was captured - the
     * check is disabled, capture never ran, {@link #postTest(boolean)} or
     * {@link #tearDown(Throwable)} discarded it because the test already failed,
     * {@link #setUp()} or {@link #preTest()} discarded it because the prep failed, or an earlier
     * {@link #cleanupData()} discarded it because its tear down failed - which does not
     * acquire a connection just to find that out.
     *
     * @throws Exception On dbUnit errors, including {@link org.dbunit.database.rowcount.UnexpectedRowCountException}
     *             when a table's row count no longer matches the baseline.
     * @since 3.6.0
     */
    private void verifyRowCountUnchanged() throws Exception
    {
        if (rowCountBaselineTracker.hasBaseline())
        {
            rowCountBaselineTracker.verify(getReusableConnection());
        }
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
     */
    @Override
    protected void setUp() throws Exception
    {
        setupDataWithRowCountBaseline();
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
     * test that wants no row count failure after it failed.
     * With a teardown operation other than {@code NONE}, that second clean up
     * acquires the connection again, which
     * {@link org.dbunit.database.connection.ClosedFixedConnectionWarning} counts
     * as the tester's next test, so that warning can come in the first test.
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
     * Fails fast, the same way for every lifecycle step, when no databaseTester was set.
     *
     * @throws IllegalStateException If databaseTester is null.
     */
    private void requireDatabaseTester()
    {
        if (databaseTester == null)
        {
            throw new IllegalStateException(DATABASE_TESTER_IS_NULL_MSG);
        }
    }

    /**
     * {@inheritDoc} Returns the operation set with {@link #setSetUpOperation(DatabaseOperation)},
     * or the databaseTester's own when none is set.
     */
    @Override
    protected DatabaseOperation getSetUpOperation() throws Exception
    {
        if (setUpOperation != null)
        {
            return setUpOperation;
        }

        requireDatabaseTester();
        return databaseTester.getSetUpOperation();
    }

    /**
     * {@inheritDoc} Returns the operation set with
     * {@link #setTearDownOperation(DatabaseOperation)}, or the databaseTester's own when none is
     * set.
     */
    @Override
    protected DatabaseOperation getTearDownOperation() throws Exception
    {
        if (tearDownOperation != null)
        {
            return tearDownOperation;
        }

        requireDatabaseTester();
        return databaseTester.getTearDownOperation();
    }

    /**
     * {@inheritDoc} Uses the connection from the provided databaseTester,
     * shared with setupData() and cleanupData() for this test's lifecycle.
     * Left open on return; cleanupData() closes it. See #800.
     */
    @Override
    public void verifyData() throws Exception
    {
        requireDatabaseTester();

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
     * Verifies a single table's actual data against its expected data.
     *
     * <p>
     * Since 3.6.0 the verification fails when a column name to include, or the
     * column name of a column comparer, matches no column of the table, as such
     * a misspelled name would otherwise leave the column out of the comparison
     * or on the default comparer unnoticed, and when a column comparer names a
     * column that the include or exclude column names leave out, as the
     * comparer would then not be used. The columns of the table are those the
     * comparison reads, so a column of a type the data type factory does not
     * know counts, and so does a column added since the connection first read
     * the table. When a subclass overrides
     * {@link #loadTableDataFromDatabase(String, IDatabaseConnection)}, they are
     * the columns of the table it loads. Setting
     * {@link DatabaseConfig#FEATURE_FAIL_ON_UNKNOWN_VERIFY_COLUMN_NAME} to
     * false logs a warning for such a name or comparer instead of failing. The
     * check is skipped when the table's columns cannot be read.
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
     * comparer, matches no column of the table, or when a column comparer names
     * a column that the include or exclude column names leave out. Logs a
     * warning for it instead when
     * {@link DatabaseConfig#FEATURE_FAIL_ON_UNKNOWN_VERIFY_COLUMN_NAME} is
     * false. The check is skipped when the table's columns are null, as the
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
     * @param tableName The name of the table to load.
     * @param connection The database connection to load the data from.
     * @return The table's actual data.
     * @throws Exception If loading the table fails.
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
        return isOverriddenBySubclass("loadTableDataFromDatabase", String.class,
                IDatabaseConnection.class);
    }

    /**
     * Returns whether a subclass overrides
     * {@link #configureTest(VerifyTableDefinition[], String[], String[])}, in which case a
     * bundle that verifies every expected table passes it the definitions it expects.
     *
     * @return True if a subclass overrides it.
     */
    private boolean isArrayConfigureTestOverridden()
    {
        return isOverriddenBySubclass("configureTest", VerifyTableDefinition[].class,
                String[].class, String[].class);
    }

    /**
     * Returns whether a subclass overrides
     * {@link #preTest(VerifyTableDefinition[], String[], String[])}, in which case a bundle that
     * verifies every expected table passes it the definitions it expects.
     *
     * @return True if a subclass overrides it.
     */
    private boolean isArrayPreTestOverridden()
    {
        return isOverriddenBySubclass("preTest", VerifyTableDefinition[].class, String[].class,
                String[].class);
    }

    /**
     * Returns whether a subclass overrides
     * {@link #runTest(VerifyTableDefinition[], String[], String[], PrepAndExpectedTestCaseSteps)},
     * in which case a bundle that verifies every expected table passes it the definitions it
     * expects.
     *
     * @return True if a subclass overrides it.
     */
    private boolean isArrayRunTestOverridden()
    {
        return isOverriddenBySubclass("runTest", VerifyTableDefinition[].class, String[].class,
                String[].class, PrepAndExpectedTestCaseSteps.class);
    }

    /**
     * Returns whether a subclass overrides the public method of this class with the given name
     * and parameter types, in which case it, not this class, decides what that method does.
     *
     * @param methodName
     *            The name of the method.
     * @param parameterTypes
     *            The parameter types of the method.
     * @return True if a subclass overrides it.
     */
    private boolean isOverriddenBySubclass(final String methodName,
            final Class<?>... parameterTypes)
    {
        try
        {
            final Class<?> declaringClass =
                    getClass().getMethod(methodName, parameterTypes).getDeclaringClass();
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
     *            Since 3.6.0 a key matches its column without regard to case.
     * @throws DatabaseUnitException if the tables' row counts, columns, or data do not match.
     * @throws IllegalArgumentException if two keys of columnValueComparers
     *             differ only in case, as they name the same column.
     * @see #verifyData(ITable, ITable, String[], String[], ValueComparer, Map, boolean)
     *      to also control whether sorting considers only the filtered
     *      columns; this overload always sorts by all native columns.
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
     *
     * <p>Since 3.6.0 the columns whose comparer in columnValueComparers cannot
     * order the rows by its expected values, as
     * {@link ValueComparer#isSortableByExpectedValue()} says, come last in the
     * sort key. Expected rows that tie on every other column are ordered
     * by their values in those columns, which the type of a column may not be able to
     * compare, a pattern in a numeric column for example. The verification then fails
     * with a {@link DatabaseUnitException} that names the table and the columns, with
     * the {@link TypeCastException} as its cause.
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
     *            Since 3.6.0 the columns whose comparer here cannot order the
     *            rows by its expected values come last in the sort key of both
     *            tables, so a comparer that matches a pattern, on a generated
     *            id for example, does not line the rows up against the wrong
     *            counterparts. A column compared by order or by a tolerance,
     *            such as a sequence of generated ids compared with "greater
     *            than or equal to", keeps its place. When a comparison
     *            fails while such a column kept its place, and passes with
     *            every column that has a comparer here sorted last, the
     *            failure carries a suppressed exception that names those
     *            columns. Also
     *            since 3.6.0 a key matches its column without regard to case,
     *            as the column names of excludeColumns and includeColumns do.
     * @param sortOnFilteredColumnsOnly
     *            True to sort the expected and actual tables by only the
     *            columns that survive excludeColumns/includeColumns, instead
     *            of by all of the actual table's native columns; see
     *            {@link VerifyTableDefinition#isSortOnFilteredColumnsOnly()}.
     *            When false and the expected table omits columns of the actual
     *            table, so the two sort by different columns, a failed
     *            comparison that passes when sorted by only the filtered
     *            columns carries a suppressed exception naming this as the
     *            remedy. A failure handler that collects the differences,
     *            such as {@link DiffCollectingFailureHandler}, throws nothing
     *            to carry it, so the remedy is logged as a warning and added
     *            to the handler, which attaches it to the failure it creates
     *            for the collected differences, as is the hint of the columns
     *            of columnValueComparers.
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
        final Column[] expectedTableColumns = columnsNamedIn(actualTableColumns,
                expectedTableMetaData.getColumns());
        final String tableName = actualTableMetaData.getTableName();
        final boolean sortKeysDiffer = !sortOnFilteredColumnsOnly
                && expectedTableColumns.length < actualTableColumns.length;

        final Column[] actualSortColumns;
        final Column[] expectedSortColumns;
        if (sortOnFilteredColumnsOnly)
        {
            log.debug("{}: Sorting using only filtered columns", methodName);
            actualSortColumns = filterColumns(actualTableColumns,
                    excludeColumns, includeColumns, tableName);
            expectedSortColumns = filterColumns(expectedTableColumns,
                    excludeColumns, includeColumns, tableName);
        } else
        {
            log.debug("{}: Sorting using all columns", methodName);
            actualSortColumns = actualTableColumns;
            expectedSortColumns = expectedTableColumns;
        }

        final Column[] expectedSortKey = moveColumnsThatCannotOrderTheRowsLast(
                expectedSortColumns, caseInsensitiveComparers);
        final Column[] actualSortKey = moveColumnsThatCannotOrderTheRowsLast(
                actualSortColumns, caseInsensitiveComparers);

        final SortedTable expectedSortedTable =
                sortByColumns(expectedTable, expectedSortKey, true);
        sortToReportComparerColumnsThatCannotOrderTheRows(tableName, expectedTable,
                expectedSortedTable, expectedSortKey, caseInsensitiveComparers);
        log.trace("{}: Sorted expected table={}", methodName,
                expectedSortedTable);

        final SortedTable actualSortedTable =
                sortByColumns(actualTable, actualSortKey, false);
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

        final Supplier<DatabaseUnitRuntimeException> findSortHint = () -> {
            final boolean passesWhenSortedOnFilteredColumnsOnly = sortKeysDiffer
                    && passesWhenSortedOnFilteredColumnsOnly(expectedTable,
                            actualTable, excludeColumns, includeColumns,
                            defaultValueComparer, caseInsensitiveComparers);
            if (passesWhenSortedOnFilteredColumnsOnly)
            {
                return makeSortHint(tableName, actualTableColumns.length,
                        expectedTableColumns.length);
            }

            final SortKeys sortKeys = new SortKeys(expectedSortColumns,
                    actualSortColumns, expectedSortKey, actualSortKey);
            return findHintWhenComparerColumnsLastPass(tableName, expectedTable,
                    actualTable, sortKeys, excludeColumns, includeColumns,
                    defaultValueComparer, caseInsensitiveComparers);
        };

        final DiffCollectingFailureHandler collectingHandler =
                collectingHandlerOrNull();
        final int collectedBefore = countCollectedDifferences(collectingHandler);
        log.debug("{}: Comparing expected table to actual table", methodName);
        try
        {
            compareData(expectedFilteredTable, actualFilteredTable,
                    additionalColumnInfo, defaultValueComparer,
                    caseInsensitiveComparers);
        } catch (final AssertionError e)
        {
            final DatabaseUnitRuntimeException hint = findSortHint.get();
            if (hint != null)
            {
                addHint(e, hint);
            }
            throw e;
        }

        final boolean differencesWereCollected =
                countCollectedDifferences(collectingHandler) > collectedBefore;
        if (differencesWereCollected)
        {
            final DatabaseUnitRuntimeException hint = findSortHint.get();
            if (hint != null)
            {
                collectingHandler.addHint(hint);
                log.warn(hint.getMessage());
            }
        }
    }

    /**
     * Returns the failure handler when it collects the differences instead of
     * throwing, as such a comparison does not fail, so the hint about the sort
     * has no failure to be attached to here: it goes to the handler, which
     * attaches it to the failure that it creates.
     *
     * @return The collecting failure handler, or null when there is none.
     */
    private DiffCollectingFailureHandler collectingHandlerOrNull()
    {
        if (failureHandler instanceof DiffCollectingFailureHandler)
        {
            return (DiffCollectingFailureHandler) failureHandler;
        }
        return null;
    }

    private static int countCollectedDifferences(
            final DiffCollectingFailureHandler collectingHandler)
    {
        if (collectingHandler == null)
        {
            return 0;
        }
        return collectingHandler.getDiffList().size();
    }

    /**
     * Attaches the hint to the failure as a suppressed exception and logs it as
     * a warning, as a build that trims stack traces, for example Surefire with
     * trimStackTrace, drops suppressed exceptions.
     *
     * @param failure
     *            The failed comparison.
     * @param hint
     *            The hint.
     */
    private void addHint(final AssertionError failure,
            final DatabaseUnitRuntimeException hint)
    {
        failure.addSuppressed(hint);
        log.warn(hint.getMessage());
    }

    /**
     * The columns that the expected and the actual table were sorted by,
     * before and after the columns whose comparer cannot order the rows were
     * moved last.
     */
    private static class SortKeys
    {
        private final Column[] expectedSortColumns;
        private final Column[] actualSortColumns;
        private final Column[] expectedSortKey;
        private final Column[] actualSortKey;

        SortKeys(final Column[] expectedSortColumns,
                final Column[] actualSortColumns, final Column[] expectedSortKey,
                final Column[] actualSortKey)
        {
            this.expectedSortColumns = expectedSortColumns;
            this.actualSortColumns = actualSortColumns;
            this.expectedSortKey = expectedSortKey;
            this.actualSortKey = actualSortKey;
        }
    }

    /**
     * Finds the hint for a failed comparison when a column that has a value
     * comparer kept its place in the sort, as its comparer can order the rows
     * by its expected values, and the comparison passes when every column that
     * has a comparer is sorted after the others. The expected values of such a
     * column then do not order the rows as the actual values do, for example
     * when every expected row holds the same bound for a generated id. Nothing
     * is compared again when no such column kept its place, as the sort would
     * not change.
     *
     * @param tableName
     *            The name of the table, for the hint.
     * @param expectedTable
     *            The expected table.
     * @param actualTable
     *            The actual table.
     * @param sortKeys
     *            The columns the tables were sorted by.
     * @param excludeColumns
     *            The column names to exclude from comparison.
     * @param includeColumns
     *            The column names to only include in comparison.
     * @param defaultValueComparer
     *            The value comparer for columns without one in
     *            columnValueComparers; can be null.
     * @param columnValueComparers
     *            The value comparers for specific columns; can be null.
     * @return The hint, or null when the comparison does not pass with the
     *         comparer columns sorted last.
     */
    private DatabaseUnitRuntimeException findHintWhenComparerColumnsLastPass(
            final String tableName,
            final ITable expectedTable, final ITable actualTable,
            final SortKeys sortKeys, final String[] excludeColumns,
            final String[] includeColumns,
            final ValueComparer defaultValueComparer,
            final Map<String, ValueComparer> columnValueComparers)
    {
        if (columnValueComparers == null || columnValueComparers.isEmpty())
        {
            return null;
        }

        final Predicate<Column> hasAComparer = column -> columnValueComparers
                .containsKey(column.getColumnName());
        final Column[] expectedComparersLastKey =
                moveColumnsLast(sortKeys.expectedSortColumns, hasAComparer);
        final Column[] actualComparersLastKey =
                moveColumnsLast(sortKeys.actualSortColumns, hasAComparer);
        final boolean expectedSortChanges = !Arrays
                .equals(expectedComparersLastKey, sortKeys.expectedSortKey);
        final boolean actualSortChanges =
                !Arrays.equals(actualComparersLastKey, sortKeys.actualSortKey);
        if (!expectedSortChanges && !actualSortChanges)
        {
            return null;
        }

        final boolean passes = passesWhenSortedBy(expectedTable, actualTable,
                expectedComparersLastKey, actualComparersLastKey,
                excludeColumns, includeColumns, defaultValueComparer,
                columnValueComparers);
        if (passes)
        {
            final String columnNames = Arrays
                    .stream(sortKeys.expectedSortColumns).filter(hasAComparer)
                    .filter(column -> !cannotOrderTheRows(column,
                            columnValueComparers))
                    .map(Column::getColumnName)
                    .collect(Collectors.joining(", "));
            return makeComparerColumnsLastHint(tableName, columnNames);
        }
        return null;
    }

    /**
     * Makes the hint for a failed comparison that passes when every column
     * that has a value comparer is sorted after the others.
     *
     * @param tableName
     *            The name of the table that failed the comparison.
     * @param columnNames
     *            The names of the columns whose comparer kept them in their
     *            place in the sort.
     * @return The hint, to attach to the failure as suppressed.
     */
    private DatabaseUnitRuntimeException makeComparerColumnsLastHint(
            final String tableName, final String columnNames)
    {
        final String message = "verifyData: The comparison of table '"
                + tableName + "' failed, but it passes when the columns that"
                + " have a value comparer are sorted after the other columns."
                + " The value comparers of " + columnNames + " can order"
                + " the rows by their expected values, so these columns kept"
                + " their place in the sort, but here their expected values do"
                + " not put the expected rows in the order of the actual rows,"
                + " for example when every expected row holds the same bound"
                + " for a generated id. Give the expected rows values in those"
                + " columns that are in the order of the actual values, such as"
                + " the ids 1, 2 and 3 for a greater than or equal to comparer,"
                + " or compare such a column with a ValueComparer whose"
                + " isSortableByExpectedValue() returns false: wrap its"
                + " comparer with ValueComparers.unsortable(), or give its"
                + " @DbUnitColumnComparer the attribute sortable = false.";
        return new DatabaseUnitRuntimeException(message);
    }

    /**
     * Sorts the table by the given columns, comparing the values as the
     * columns' data types do instead of as text.
     *
     * @param table
     *            The table to sort.
     * @param sortColumns
     *            The columns to sort by.
     * @param useSpecifiedColumns
     *            True to use the column definitions of sortColumns in the
     *            sorted table, as the expected table does to follow the actual
     *            table's; false to use the table's own.
     * @return The sorted view of the table.
     * @throws DataSetException
     *             If a sort column does not exist in the table.
     */
    private SortedTable sortByColumns(final ITable table,
            final Column[] sortColumns, final boolean useSpecifiedColumns)
            throws DataSetException
    {
        final SortedTable sortedTable =
                new SortedTable(table, sortColumns, useSpecifiedColumns);
        sortedTable.setUseComparable(true);
        return sortedTable;
    }

    /**
     * Sorts the expected table now when its sort key holds a column whose value comparer cannot
     * order the rows, to tell a failure that those columns cause from any other. A table sorts
     * when its first value is read, and expected rows that tie on every other column are ordered
     * by those columns, last in the key, by the values of the expected dataset. A pattern in a
     * numeric column is a value that the data type of the column cannot compare,
     * so the sort fails with a {@link TypeCastException} that names neither the table nor the
     * column. The failure is translated only when the sort passes without the comparer
     * columns, so one that a value of another column causes stays as it is.
     *
     * @param tableName
     *            The name of the table, for the message.
     * @param expectedTable
     *            The expected table.
     * @param expectedSortedTable
     *            The expected table sorted by the sort key.
     * @param sortKey
     *            The sort key of the expected table, with the columns whose comparer cannot
     *            order the rows last, as
     *            {@link #moveColumnsThatCannotOrderTheRowsLast(Column[], Map)} returns it.
     * @param columnValueComparers
     *            The value comparers of the columns that have one, keyed without regard to
     *            case; can be null.
     * @throws DatabaseUnitException
     *             If the comparer columns make the sort fail.
     */
    private void sortToReportComparerColumnsThatCannotOrderTheRows(final String tableName,
            final ITable expectedTable, final SortedTable expectedSortedTable,
            final Column[] sortKey, final Map<String, ValueComparer> columnValueComparers)
            throws DatabaseUnitException
    {
        final List<Column> comparerColumns =
                columnsThatCannotOrderTheRows(sortKey, columnValueComparers);
        final boolean rowsToOrder =
                !comparerColumns.isEmpty() && expectedSortedTable.getRowCount() > 1;
        if (!rowsToOrder)
        {
            return;
        }

        final String firstColumnName = sortKey[0].getColumnName();
        try
        {
            expectedSortedTable.getValue(0, firstColumnName);
        } catch (final TypeCastException sortFailure)
        {
            final int otherColumnCount = sortKey.length - comparerColumns.size();
            final Column[] otherColumns = Arrays.copyOf(sortKey, otherColumnCount);
            final boolean otherColumnsSort =
                    sortsWithoutTypeCastFailure(expectedTable, otherColumns, firstColumnName);
            if (!otherColumnsSort)
            {
                throw sortFailure;
            }

            final String columnNames = comparerColumns.stream().map(Column::getColumnName)
                    .collect(Collectors.joining(", "));
            throw new DatabaseUnitException("Cannot line up the expected rows of table "
                    + tableName + " with the actual rows: expected rows that tie on every other"
                    + " column are ordered by the columns whose value comparer cannot order"
                    + " them (" + columnNames + "), and the data type of such a column cannot"
                    + " compare their"
                    + " expected values (" + sortFailure.getMessage() + "). Give the rows that"
                    + " tie the same value in those columns, or a column that tells them apart.",
                    sortFailure);
        }
    }

    private List<Column> columnsThatCannotOrderTheRows(final Column[] sortColumns,
            final Map<String, ValueComparer> columnValueComparers)
    {
        final List<Column> comparerColumns = new ArrayList<>();
        if (columnValueComparers == null)
        {
            return comparerColumns;
        }

        for (final Column column : sortColumns)
        {
            if (cannotOrderTheRows(column, columnValueComparers))
            {
                comparerColumns.add(column);
            }
        }
        return comparerColumns;
    }

    /**
     * Returns whether the column has a value comparer of its own whose
     * expected values cannot order the rows, as
     * {@link ValueComparer#isSortableByExpectedValue()} says. A column without
     * one, compared by the default value comparer, can.
     *
     * @param column
     *            The column.
     * @param columnValueComparers
     *            The value comparers of the columns that have one; not null.
     * @return True if the column's comparer cannot order the rows.
     */
    private boolean cannotOrderTheRows(final Column column,
            final Map<String, ValueComparer> columnValueComparers)
    {
        final String columnName = column.getColumnName();
        final ValueComparer valueComparer =
                columnValueComparers.get(columnName);
        return valueComparer != null
                && !valueComparer.isSortableByExpectedValue();
    }

    private boolean sortsWithoutTypeCastFailure(final ITable table, final Column[] sortColumns,
            final String columnName) throws DataSetException
    {
        final SortedTable sortedTable = sortByColumns(table, sortColumns, true);
        try
        {
            sortedTable.getValue(0, columnName);
            return true;
        } catch (final TypeCastException e)
        {
            return false;
        }
    }

    /**
     * Returns the sort columns with the ones whose value comparer in
     * {@code columnValueComparers} cannot order the rows by its expected
     * values moved after the others, each group in its original order. Such a
     * column, compared by a pattern for example, holds a value in the expected
     * table that does not order the rows as the actual value does, so ordering
     * the rows by it first lines them up against the wrong counterparts, for
     * example by the generated ids of the actual rows when every expected row
     * holds the same pattern in that column. Ordered last, such a column only
     * orders the rows that tie on every other one. A column compared by order
     * or by a tolerance keeps its place, so a leading sequence of generated
     * ids compared with "greater than or equal to" still orders the rows.
     *
     * @param sortColumns
     *            The columns to sort by.
     * @param columnValueComparers
     *            The value comparers of the columns that have one, keyed
     *            without regard to case as verifyData keys them, so that the
     *            sort and the comparison find the same columns; can be null.
     * @return The sort columns with those whose comparer cannot order the
     *         rows last, or sortColumns itself when no column has a comparer.
     */
    private Column[] moveColumnsThatCannotOrderTheRowsLast(final Column[] sortColumns,
            final Map<String, ValueComparer> columnValueComparers)
    {
        if (columnValueComparers == null || columnValueComparers.isEmpty())
        {
            return sortColumns;
        }

        return moveColumnsLast(sortColumns,
                column -> cannotOrderTheRows(column, columnValueComparers));
    }

    /**
     * Returns the sort columns with the ones that the predicate accepts moved
     * after the others, each group in its original order.
     *
     * @param sortColumns
     *            The columns to sort by.
     * @param isMovedLast
     *            Accepts the columns to move last.
     * @return The reordered sort columns.
     */
    private Column[] moveColumnsLast(final Column[] sortColumns,
            final Predicate<Column> isMovedLast)
    {
        final List<Column> sortedColumns = new ArrayList<>();
        final List<Column> lastColumns = new ArrayList<>();
        for (final Column column : sortColumns)
        {
            if (isMovedLast.test(column))
            {
                lastColumns.add(column);
            } else
            {
                sortedColumns.add(column);
            }
        }
        sortedColumns.addAll(lastColumns);
        return sortedColumns.toArray(new Column[sortedColumns.size()]);
    }

    /**
     * Returns a copy of the column value comparers whose keys match the column
     * names without regard to case, as the column names of the exclude and
     * include filters do, so that a comparer keyed {@code id} compares an
     * {@code ID} column. A null key names no column, so the copy leaves it out.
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
     * Returns whether comparing the tables passes when both are sorted by only
     * the columns that survive the exclude and include column filters, as
     * {@code sortOnFilteredColumnsOnly} sorts them, compared as
     * {@link #passesWhenSortedBy} compares them.
     *
     * @param expectedTable
     *            The expected table.
     * @param actualTable
     *            The actual table.
     * @param excludeColumns
     *            The column names to exclude from comparison.
     * @param includeColumns
     *            The column names to only include in comparison.
     * @param defaultValueComparer
     *            The value comparer for columns without one in
     *            columnValueComparers; can be null.
     * @param columnValueComparers
     *            The value comparers for specific columns; can be null.
     * @return True if the comparison passes with that sort.
     */
    private boolean passesWhenSortedOnFilteredColumnsOnly(
            final ITable expectedTable, final ITable actualTable,
            final String[] excludeColumns, final String[] includeColumns,
            final ValueComparer defaultValueComparer,
            final Map<String, ValueComparer> columnValueComparers)
    {
        final String methodName = "passesWhenSortedOnFilteredColumnsOnly";
        try
        {
            final ITableMetaData actualTableMetaData =
                    actualTable.getTableMetaData();
            final ITableMetaData expectedTableMetaData =
                    expectedTable.getTableMetaData();
            final Column[] actualTableColumns =
                    actualTableMetaData.getColumns();
            final Column[] expectedTableColumns = columnsNamedIn(actualTableColumns,
                    expectedTableMetaData.getColumns());
            final String tableName = actualTableMetaData.getTableName();

            final Column[] actualSortColumns = filterColumns(
                    actualTableColumns, excludeColumns, includeColumns,
                    tableName);
            final Column[] expectedSortColumns = filterColumns(
                    expectedTableColumns, excludeColumns, includeColumns,
                    tableName);
            final Column[] expectedSortKey = moveColumnsThatCannotOrderTheRowsLast(
                    expectedSortColumns, columnValueComparers);
            final Column[] actualSortKey = moveColumnsThatCannotOrderTheRowsLast(
                    actualSortColumns, columnValueComparers);
            return passesWhenSortedBy(expectedTable, actualTable,
                    expectedSortKey, actualSortKey, excludeColumns,
                    includeColumns, defaultValueComparer, columnValueComparers);
        } catch (final DataSetException e)
        {
            log.debug("{}: Cannot read the columns to sort by", methodName, e);
            return false;
        }
    }

    /**
     * Returns whether comparing the tables passes when they are sorted by the
     * given columns. It compares with a fresh
     * {@link DefaultFailureHandler} and no additional column info, instead of
     * through {@link #compareData} and the {@link #failureHandler}, so that it
     * neither runs a subclass's comparison nor records differences in a
     * handler that collects them. It does not compare tables of different
     * columns or row counts, which cannot pass. Whatever it throws means that
     * it does not pass: this check explains a failure and must never replace
     * it.
     *
     * @param expectedTable
     *            The expected table.
     * @param actualTable
     *            The actual table.
     * @param expectedSortKey
     *            The columns to sort the expected table by.
     * @param actualSortKey
     *            The columns to sort the actual table by.
     * @param excludeColumns
     *            The column names to exclude from comparison.
     * @param includeColumns
     *            The column names to only include in comparison.
     * @param defaultValueComparer
     *            The value comparer for columns without one in
     *            columnValueComparers; can be null.
     * @param columnValueComparers
     *            The value comparers for specific columns; can be null.
     * @return True if the comparison passes with that sort.
     */
    private boolean passesWhenSortedBy(final ITable expectedTable,
            final ITable actualTable, final Column[] expectedSortKey,
            final Column[] actualSortKey, final String[] excludeColumns,
            final String[] includeColumns,
            final ValueComparer defaultValueComparer,
            final Map<String, ValueComparer> columnValueComparers)
    {
        final String methodName = "passesWhenSortedBy";
        try
        {
            final SortedTable expectedSortedTable =
                    sortByColumns(expectedTable, expectedSortKey, true);
            final SortedTable actualSortedTable =
                    sortByColumns(actualTable, actualSortKey, false);
            final ITable expectedFilteredTable = applyColumnFilters(
                    expectedSortedTable, excludeColumns, includeColumns);
            final ITable actualFilteredTable = applyColumnFilters(
                    actualSortedTable, excludeColumns, includeColumns);

            if (!haveSameColumnsAndRowCount(expectedFilteredTable,
                    actualFilteredTable))
            {
                return false;
            }

            Assertion.assertWithValueComparer(expectedFilteredTable,
                    actualFilteredTable, new DefaultFailureHandler(),
                    defaultValueComparer, columnValueComparers);
            return true;
        } catch (final AssertionError | Exception e)
        {
            log.debug("{}: The comparison does not pass sorted by {}",
                    methodName, Arrays.toString(expectedSortKey), e);
            return false;
        }
    }

    /**
     * Returns whether the tables have the same columns, without regard to case,
     * and the same number of rows. Comparing tables that differ in either fails
     * before any value is compared, and logs an error.
     *
     * @param expectedTable
     *            The expected table.
     * @param actualTable
     *            The actual table.
     * @return True if both have the same columns and row count.
     * @throws DataSetException
     *             If the columns cannot be retrieved.
     */
    private boolean haveSameColumnsAndRowCount(final ITable expectedTable,
            final ITable actualTable) throws DataSetException
    {
        final ITableMetaData expectedMetaData =
                expectedTable.getTableMetaData();
        final ITableMetaData actualMetaData = actualTable.getTableMetaData();
        final Columns.ColumnDiff columnDiff =
                Columns.getColumnDiff(expectedMetaData, actualMetaData);
        final boolean sameColumns = !columnDiff.hasDifference();
        final int expectedRowCount = expectedTable.getRowCount();
        final int actualRowCount = actualTable.getRowCount();
        final boolean sameRowCount = expectedRowCount == actualRowCount;
        return sameColumns && sameRowCount;
    }

    /**
     * Makes the hint for a failed comparison that passes when sorted by only
     * the filtered columns: the actual table was sorted by all of its columns
     * and the expected table by only the columns it declares, which can compare
     * rows that are equal against different counterparts.
     *
     * @param tableName
     *            The name of the table that failed the comparison.
     * @param actualColumnCount
     *            The number of columns the actual table was sorted by.
     * @param expectedColumnCount
     *            The number of columns the expected table was sorted by.
     * @return The hint, to attach to the failure as suppressed.
     */
    private DatabaseUnitRuntimeException makeSortHint(final String tableName,
            final int actualColumnCount, final int expectedColumnCount)
    {
        final String message = "verifyData: The comparison of table '"
                + tableName + "' failed, but it passes when both tables are"
                + " sorted by only the compared columns. The actual table was"
                + " sorted by all " + actualColumnCount
                + " of its columns and the expected table by only the "
                + expectedColumnCount + " it declares, so rows that are equal"
                + " on the compared columns can be matched against different"
                + " counterparts, for example when the columns the expected"
                + " table omits are generated. Sort by only the compared"
                + " columns with setSortOnFilteredColumnsOnly(true) on the"
                + " table's VerifyTableDefinition, or sortOnFilteredColumnsOnly"
                + " = true on its @DbUnitVerifyTable.";
        return new DatabaseUnitRuntimeException(message);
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
     * Keeps the columns whose name, without regard to case, is also the name of
     * one of the given other columns.
     *
     * <p>
     * Used to make the expected table's columns from the actual table's column
     * definitions, so the expected data is sorted and compared the same way as
     * the actual data - with the data types and column order of the database -
     * whichever types and order its source declared. Columns of the actual table
     * that the expected table does not have are left out, and with no expected
     * columns none are kept.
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
            final SortedTable actualSortedTable)
    {
        if (log.isTraceEnabled())
        {
            logSortedTable("expectedSortedTable", expectedSortedTable);
            logSortedTable("actualSortedTable", actualSortedTable);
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
     * additionalColumnInfo. A handler that is set brings its own row
     * information: it is not given additionalColumnInfo.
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
     * Make a <code>IDataSet</code> from the specified files.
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

        final IDataSet[] dataSets = new IDataSet[count];
        for (int i = 0; i < count; i++)
        {
            dataSets[i] = dataFileLoader.load(files[i]);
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
     * the field is reassigned because {@link ConnectionOwnership} reads the
     * outgoing databaseTester's listener to decide whether to close. An
     * exception from the close is logged, not thrown, as the connection is
     * being discarded either way; an {@link Error} is thrown, after the
     * connection is forgotten.
     */
    private void releaseReplacedTestersConnection()
    {
        rowCountBaselineTracker.discardBaseline();
        if (!reusableConnectionHolder.isResolved())
        {
            return;
        }

        try
        {
            closeReusableConnection();
        } catch (final Exception e)
        {
            log.warn("setDatabaseTester: releasing the replaced tester's"
                    + " connection failed", e);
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
     * Gets whether cleanupData() leaves the connection this instance shares across a test's
     * lifecycle open for another owner to close. That is the case when
     * {@link #isCloseConnectionAfterTest()} is false, and when the databaseTester's operation
     * listener or this instance's own {@link #getOperationListener()} is
     * {@link IOperationListener#NO_OP_OPERATION_LISTENER}. Whoever else holds that connection,
     * such as the executor of the annotation runtime that resolved it for a test method
     * parameter, must leave it open too.
     * <p>
     * This method is for the annotation runtime in {@code org.dbunit.annotation.runtime}, which
     * calls it to decide whether it may close a connection it resolved. It is public because that
     * runtime lives in another package. Test code should not rely on it.
     *
     * @return {@code true} when cleanupData() leaves the connection open, {@code false} when it
     *         may close it.
     * @since 3.6.0
     */
    public boolean isConnectionLeftOpen()
    {
        return connectionOwnership.isLeftOpenByConfiguration();
    }

    /**
     * Set whether the connection lookupFeatureValue() and cleanupData() are
     * done with is closed. Default is true. Set to false when databaseTester
     * shares a {@link org.dbunit.database.CachingConnectionProvider} across
     * test methods, so this instance does not close a connection other tests
     * still expect to reuse. False requires a databaseTester that hands out
     * the same connection on repeated calls: with one that hands out a new
     * connection each time, nothing closes the connection left open after a
     * test, nor one this instance forgets after a failure, such as a failed
     * clean up. A warning is logged when databaseTester is a
     * {@link JdbcDatabaseTester} without a CachingConnectionProvider.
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
     * Set the operation setupData() runs on the prep dataset, instead of the databaseTester's
     * own set up operation, which the databaseTester keeps unchanged. A caller that configures
     * one test case without touching the databaseTester other test cases share, such as the
     * annotation runtime for {@code @DbUnitSetUpOperation}, sets it here. A subclass overriding
     * {@link #getSetUpOperation()} decides for itself and ignores it; the annotation runtime
     * fails a test that declares another operation for such a subclass, or for one whose
     * override of this method drops the operation, when the subclass runs another
     * {@code DbUnitOperation}. It does not check an operation of the subclass's own, such as a
     * wrapper.
     *
     * @see #setupData()
     *
     * @param setUpOperation
     *            The operation to run; null, the default, runs the databaseTester's own.
     * @since 3.6.0
     */
    public void setSetUpOperation(final DatabaseOperation setUpOperation)
    {
        this.setUpOperation = setUpOperation;
    }

    /**
     * Set the operation cleanupData() runs over the prep and expected datasets, instead of the
     * databaseTester's own tear down operation, which the databaseTester keeps unchanged. A
     * caller that configures one test case without touching the databaseTester other test cases
     * share, such as the annotation runtime for {@code @DbUnitTearDownOperation}, sets it
     * here. A subclass overriding {@link #getTearDownOperation()} decides for itself and
     * ignores it; the annotation runtime fails a test that declares another operation for such
     * a subclass, or for one whose override of this method drops the operation, when the
     * subclass runs another {@code DbUnitOperation}. It does not check an operation of the
     * subclass's own, such as a wrapper.
     *
     * @see #cleanupData()
     *
     * @param tearDownOperation
     *            The operation to run; null, the default, runs the databaseTester's own.
     * @since 3.6.0
     */
    public void setTearDownOperation(final DatabaseOperation tearDownOperation)
    {
        this.tearDownOperation = tearDownOperation;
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
     * Set the RowCountCheck, overriding the one otherwise lazily built from the shared
     * connection's DatabaseConfig. A check set here wins over any override set with
     * {@link #setRowCountCheckOverride(RowCountCheckOverride)}, including the one a
     * {@code @DbUnitRowCountCheck} annotation declares: the check is used as-is for every
     * later test, and the first test that finds an override set logs a warning that it has
     * no effect.
     *
     * @see #rowCountBaselineTracker
     *
     * @param rowCountCheck
     *            The RowCountCheck to use as-is, or null to resolve it from the override and
     *            the shared connection's DatabaseConfig again.
     * @since 3.6.0
     */
    public void setRowCountCheck(final RowCountCheck rowCountCheck)
    {
        rowCountBaselineTracker.setRowCountCheck(rowCountCheck);
    }

    /**
     * Get the enabled flag and excluded table patterns the RowCountCheck is resolved from.
     *
     * @see #rowCountBaselineTracker
     *
     * @return The override, or null when the RowCountCheck is resolved from the shared
     *         connection's DatabaseConfig.
     * @since 3.6.0
     */
    public RowCountCheckOverride getRowCountCheckOverride()
    {
        return rowCountBaselineTracker.getOverride();
    }

    /**
     * Set the enabled flag and excluded table patterns to resolve a RowCountCheck from - the
     * values an annotation such as {@code @DbUnitRowCountCheck} declares. The enabled flag
     * replaces the one of the shared connection's DatabaseConfig, and the patterns add to the
     * ones it configures. A RowCountCheck set with {@link #setRowCountCheck(RowCountCheck)}
     * wins over this override.
     *
     * <p>A caller reusing one instance across several tests that drive it themselves - e.g. a
     * test case in a static field whose tests each call {@code runTest()} - must set the
     * override back to what it was, null for none, once a test that set one is over, so that
     * test's override does not silently carry over onto the next one. The annotation runtime
     * puts the override back itself for an instance it drives through a
     * {@code @DbUnitTestCase} field.
     *
     * @see #rowCountBaselineTracker
     *
     * @param rowCountCheckOverride
     *            The enabled flag and excluded table patterns to resolve from, or null to
     *            resolve from the shared connection's DatabaseConfig again.
     * @since 3.6.0
     */
    public void setRowCountCheckOverride(final RowCountCheckOverride rowCountCheckOverride)
    {
        rowCountBaselineTracker.setOverride(rowCountCheckOverride);
    }

    /**
     * Get the DatabaseConfig property name/value pairs applied to the connection shared by
     * setupData(), verifyData() and cleanupData().
     *
     * @see #setDatabaseConfigProperties(Properties)
     *
     * @return A copy of the properties, or null if none are set.
     * @since 3.6.0
     */
    public Properties getDatabaseConfigProperties()
    {
        if (databaseConfigProperties == null)
        {
            return null;
        }

        final Properties copy = new Properties();
        copy.putAll(databaseConfigProperties);
        return copy;
    }

    /**
     * Set DatabaseConfig property name/value pairs to apply to the connection shared by
     * setupData(), verifyData() and cleanupData(), when {@link #getReusableConnection()}
     * acquires it and again on a connection kept from an earlier test.
     *
     * <p>
     * Puts back, first, whatever the previous properties replaced, so that changing them - as
     * the annotation runtime does to restore an injected instance's own properties after a
     * test - leaves nothing of the old values on a connection kept open.
     *
     * @see #databaseConfigProperties
     *
     * @param databaseConfigProperties
     *            The properties to apply; null or empty applies none.
     * @throws IllegalArgumentException
     *             If a name is not the long or the short form of a {@link DatabaseConfig}
     *             property, or a value does not suit the type of its property, as
     *             {@link DatabaseConfigOverrides#DatabaseConfigOverrides(Properties)} describes.
     *             The properties set before stay as they were then.
     * @since 3.6.0
     */
    public void setDatabaseConfigProperties(final Properties databaseConfigProperties)
    {
        if (databaseConfigProperties == null)
        {
            restoreDatabaseConfig();
            this.databaseConfigProperties = null;
            this.databaseConfigOverrides = new DatabaseConfigOverrides(new Properties());
        } else
        {
            final Properties copy = new Properties();
            copy.putAll(databaseConfigProperties);
            final DatabaseConfigOverrides overrides = new DatabaseConfigOverrides(copy);
            restoreDatabaseConfig();
            this.databaseConfigProperties = copy;
            this.databaseConfigOverrides = overrides;
        }
    }
}
