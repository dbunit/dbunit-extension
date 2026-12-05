/*
 *
 * The DbUnit Database Testing Framework
 * Copyright (C)2002-2004, DbUnit.org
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

import static org.junit.jupiter.api.Assertions.assertNotNull;

import org.dbunit.database.DatabaseConfig;
import org.dbunit.database.IDatabaseConnection;
import org.dbunit.database.rowcount.RowCountCheckNotRunWarning;
import org.dbunit.dataset.IDataSet;
import org.dbunit.operation.DatabaseOperation;
import org.junit.jupiter.api.extension.InvocationInterceptor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Convenience class for writing JUnit tests with dbunit easily.
 * <br />
 * Note that there are some even more convenient classes available such
 * as {@link DBTestCase}.
 *
 * @author Manuel Laflamme
 * @version $Revision$
 * @since 1.0 (Feb 17, 2002)
 */
public abstract class DatabaseTestCase implements InvocationInterceptor {
    private static final Logger logger = LoggerFactory.getLogger(DatabaseTestCase.class);

    private IDatabaseTester tester;

    private IOperationListener operationListener;

    private boolean inItsOwnSetUpOrTearDown;

    private final String name;

    /**
     * Default constructor.
     */
    protected DatabaseTestCase() {
        this.name = null;
    }

    /**
     * Constructs a test case with the given name.
     *
     * @param name the test case name.
     */
    protected DatabaseTestCase(final String name) {
        this.name = name;
    }

    /**
     * Returns this test case's name.
     *
     * @return this test case's name.
     */
    public String getName() {
        return this.name;
    }

    /**
     * Returns the test database connection.
     *
     * @return the test database connection.
     * @throws Exception if the connection cannot be retrieved or created.
     */
    protected abstract IDatabaseConnection getConnection() throws Exception;

    /**
     * Returns the test dataset.
     *
     * @return the test dataset.
     * @throws Exception if the dataset cannot be retrieved or created.
     */
    protected abstract IDataSet getDataSet() throws Exception;

    /**
     * Creates a IDatabaseTester for this testCase.<br>
     *
     * A {@link DefaultDatabaseTester} is used by default.
     *
     * @return the newly created database tester.
     * @throws Exception if the database tester cannot be created.
     */
    protected IDatabaseTester newDatabaseTester() throws Exception{
        logger.debug("newDatabaseTester() - start");

        final IDatabaseConnection connection = getConnection();
        getOperationListener().connectionRetrieved(connection);
        final IDatabaseTester tester = new DefaultDatabaseTester(connection);
        return tester;
    }

    /**
     * Designed to be overridden by subclasses in order to set additional configuration
     * parameters for the {@link IDatabaseConnection}.
     * @param config The settings of the current {@link IDatabaseConnection} to be configured
     */
    protected void setUpDatabaseConfig(final DatabaseConfig config)
    {
        // Designed to be overridden.
    }

    /**
     * Gets the IDatabaseTester for this testCase.<br>
     * If the IDatabaseTester is not set yet, this method calls
     * newDatabaseTester() to obtain a new instance.
     *
     * @return the IDatabaseTester for this testCase.
     * @throws Exception if a new database tester cannot be created.
     */
    protected IDatabaseTester getDatabaseTester() throws Exception {
        if ( this.tester == null ) {
            this.tester = newDatabaseTester();
        }
        return this.tester;
    }

    /**
     * Close the specified connection. Override this method of you want to
     * keep your connection alive between tests.
     *
     * @param connection the connection to close.
     * @throws Exception if the connection cannot be closed.
     * @deprecated since 2.4.4 define a user defined {@link #getOperationListener()} in advance
     */
    @Deprecated
    protected void closeConnection(final IDatabaseConnection connection) throws Exception
    {
        logger.debug("closeConnection(connection={}) - start", connection);

        assertNotNull(getDatabaseTester(), "DatabaseTester is not set" );
        getDatabaseTester().closeConnection( connection );
    }

    /**
     * Returns the database operation executed in test setup.
     *
     * @return the database operation executed in test setup.
     * @throws Exception if the operation cannot be determined.
     */
    protected DatabaseOperation getSetUpOperation() throws Exception
    {
        return DatabaseOperation.CLEAN_INSERT;
    }

    /**
     * Returns the database operation executed in test cleanup.
     *
     * @return the database operation executed in test cleanup.
     * @throws Exception if the operation cannot be determined.
     */
    protected DatabaseOperation getTearDownOperation() throws Exception
    {
        return DatabaseOperation.NONE;
    }

    ////////////////////////////////////////////////////////////////////////////
    // TestCase class

    /**
     * Prepares the database, using the database tester, connection, and dataset from
     * {@link #getDatabaseTester()}, {@link #getConnection()}, and {@link #getDataSet()}.
     *
     * <p>The row count check does not run for a test that this method and {@link #tearDown()}
     * drive. When the configuration of a connection that the tester retrieves here or in the
     * teardown turns the check on, dbUnit logs a warning that says so, once in the JVM.
     *
     * @throws Exception if the setup operation fails.
     */
    protected void setUp() throws Exception
    {
        logger.debug("setUp() - start");

        inItsOwnSetUpOrTearDown = true;
        try
        {
            final IDatabaseTester databaseTester = getDatabaseTester();
            assertNotNull(databaseTester, "DatabaseTester is not set");
            databaseTester.setSetUpOperation(getSetUpOperation());
            databaseTester.setDataSet(getDataSet());
            databaseTester.setOperationListener(getOperationListener());
            databaseTester.onSetup();
        } finally
        {
            inItsOwnSetUpOrTearDown = false;
        }
    }

    /**
     * Runs the tear-down operation and releases the database tester.
     *
     * @throws Exception if the tear-down operation fails.
     */
    protected void tearDown() throws Exception
    {
        logger.debug("tearDown() - start");

        try {
            runTearDownOperation();
        } finally {
            tester = null;
        }
    }

    /**
     * Runs tear down the same as {@link #tearDown()}, for use when a test
     * failure is already in flight (e.g. calling this from a catch/finally
     * around the test body). A tear-down failure never replaces the given
     * testFailure; it is instead attached via {@link Throwable#addSuppressed}
     * so the original failure remains the one reported, with the tear-down
     * failure still visible alongside it. A tear down that throws testFailure
     * itself, such as a connection that throws its stored failure again,
     * leaves testFailure as it is.
     *
     * @param testFailure
     *            The throwable already in flight from the test body, or
     *            <code>null</code> if there is none, in which case this
     *            behaves the same as {@link #tearDown()}.
     * @throws Throwable
     *             testFailure, if not <code>null</code>; otherwise a
     *             tear-down failure, if one occurred.
     * @since 3.4.0
     */
    protected void tearDown(final Throwable testFailure) throws Throwable
    {
        logger.debug("tearDown(testFailure={}) - start", testFailure);

        if (testFailure == null)
        {
            tearDown();
            return;
        }

        try {
            try {
                runTearDownOperation();
            } finally {
                tester = null;
            }
        } catch (final Throwable tearDownFailure) {
            if (tearDownFailure != testFailure) {
                testFailure.addSuppressed(tearDownFailure);
            }
        }

        throw testFailure;
    }

    private void runTearDownOperation() throws Exception
    {
        inItsOwnSetUpOrTearDown = true;
        try
        {
            final IDatabaseTester databaseTester = getDatabaseTester();
            assertNotNull(databaseTester, "DatabaseTester is not set");
            databaseTester.setTearDownOperation(getTearDownOperation());
            databaseTester.setDataSet(getDataSet());
            databaseTester.setOperationListener(getOperationListener());
            databaseTester.onTearDown();
        } finally
        {
            inItsOwnSetUpOrTearDown = false;
        }
    }

    /**
     * Returns the operation listener used by the database tester, creating a default one on
     * first access.
     *
     * <p>{@link #setUp()}, {@link #tearDown()} and {@link #tearDown(Throwable)} install the
     * returned listener on whatever {@link #getDatabaseTester()} returns, replacing the listener
     * that tester already has. A subclass that returns a database tester it does not own, such
     * as one shared with other tests, therefore overrides this method to return the listener
     * that tester should keep. The default listener also calls
     * {@link #setUpDatabaseConfig(DatabaseConfig)} whenever the tester retrieves a connection,
     * and during {@link #setUp()} and {@link #tearDown()} warns when that configuration turns on
     * the row count check, which does not run for this test, so a replacement that does not,
     * such as {@link IOperationListener#NO_OP_OPERATION_LISTENER}, skips that configuration and
     * the warning too.
     *
     * @return The {@link IOperationListener} to be used by the {@link IDatabaseTester}.
     * @since 2.4.4
     */
    protected IOperationListener getOperationListener()
    {
        logger.debug("getOperationListener() - start");
        if(this.operationListener==null){
            this.operationListener = new DefaultOperationListener(){
                @Override
                public void connectionRetrieved(final IDatabaseConnection connection) {
                    super.connectionRetrieved(connection);
                    // When a new connection has been created then invoke the setUp method
                    // so that user defined DatabaseConfig parameters can be set.
                    setUpDatabaseConfig(connection.getConfig());
                    if (inItsOwnSetUpOrTearDown)
                    {
                        warnIfTheRowCountCheckIsOn(connection.getConfig());
                    }
                }
            };
        }
        return this.operationListener;
    }

    /**
     * Warns, once in the JVM, when {@code config} turns on the row count check, which does not
     * run for a test that {@link #setUp()} and {@link #tearDown()} drive. The default operation
     * listener calls it for each connection that the tester retrieves during them.
     *
     * @param config The configuration of the connection that the tester retrieved.
     */
    void warnIfTheRowCountCheckIsOn(final DatabaseConfig config)
    {
        RowCountCheckNotRunWarning.IN_THE_JVM.warnIfEnabled(getClass(), config);
    }
}
