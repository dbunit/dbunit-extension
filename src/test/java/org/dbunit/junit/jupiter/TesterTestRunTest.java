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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import org.dbunit.AbstractDatabaseTester;
import org.dbunit.DatabaseUnitException;
import org.dbunit.DatabaseUnitRuntimeException;
import org.dbunit.DefaultDatabaseTester;
import org.dbunit.DefaultOperationListener;
import org.dbunit.DefaultPrepAndExpectedTestCase;
import org.dbunit.IDatabaseTester;
import org.dbunit.IOperationListener;
import org.dbunit.JdbcDatabaseTester;
import org.dbunit.VerifyTableDefinition;
import org.dbunit.database.CachingConnectionProvider;
import org.dbunit.database.DatabaseConfig;
import org.dbunit.database.IDatabaseConnection;
import org.dbunit.database.InMemoryDatabaseConnection;
import org.dbunit.database.connection.AutoCommitOffWarning;
import org.dbunit.database.connection.ClosedConnectionHandedOutWarning;
import org.dbunit.database.connection.LeftOpenConnectionWarning;
import org.dbunit.database.rowcount.ClearRowCountCheckSystemProperties;
import org.dbunit.database.rowcount.RowCountCheckConfiguration;
import org.dbunit.database.rowcount.RowCountDifference;
import org.dbunit.database.rowcount.UnexpectedRowCountException;
import org.dbunit.dataset.Column;
import org.dbunit.dataset.DataSetException;
import org.dbunit.dataset.DefaultDataSet;
import org.dbunit.dataset.DefaultTable;
import org.dbunit.dataset.IDataSet;
import org.dbunit.dataset.datatype.DataType;
import org.dbunit.operation.DatabaseOperation;
import org.dbunit.util.fileloader.DataFileLoader;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.LoggerFactory;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

@ExtendWith(MockitoExtension.class)
@ClearRowCountCheckSystemProperties
class TesterTestRunTest
{
    @Mock
    ListenerReportingTester tester;

    @Mock
    IDatabaseConnection connection;

    @Mock
    Connection jdbcConnection;

    @BeforeEach
    void resetRecordingPrepAndExpectedTestCase()
    {
        lenient().when(tester.getOperationListener()).thenReturn(new DefaultOperationListener());
        lenient().when(tester.getSetUpOperation()).thenReturn(DatabaseOperation.NONE);
        lenient().when(tester.getTearDownOperation()).thenReturn(DatabaseOperation.NONE);
        RecordingPrepAndExpectedTestCase.instance = null;
        RecordingPrepAndExpectedTestCase.lastTester = null;
        RecordingPrepAndExpectedTestCase.throwFromConstructor = false;
        PrepRowCountsTestCase.expectedDataset = null;
    }

    @Test
    void testAfterTest_beforeTestNeverRan_doesNotThrow() throws Exception
    {
        final TesterTestRun run = new TesterTestRun(tester, false);

        assertThatCode(() -> run.afterTest(true))
                .as("afterTest() with no preceding beforeTest() must be a no-op.")
                .doesNotThrowAnyException();
        verify(tester, never()).onTearDown();
    }

    @Test
    void testBeforeTest_onlyCallsOnSetupAndWritesNothing() throws Exception
    {
        final TesterTestRun run = new TesterTestRun(tester, false);

        run.beforeTest();

        verify(tester, never()).setDataSet(any());
        verify(tester, never()).setSetUpOperation(any());
        verify(tester).onSetup();
    }

    // ---- a second registration of the extension shares the run of the test ----

    @Test
    void testBeforeTest_calledTwice_runsOnSetupOnce() throws Exception
    {
        final RecordingAbstractDatabaseTester sharedTester = new RecordingAbstractDatabaseTester();
        final TesterTestRun run = new TesterTestRun(sharedTester, false);

        run.beforeTest();
        run.beforeTest();

        assertThat(sharedTester.setUpOperationsRun)
                .as("A second beforeTest() of the same test, as a second registration of the"
                        + " extension makes, must not set the database up again.")
                .hasSize(1);
    }

    @Test
    void testAfterTest_calledTwice_runsOnTearDownOnce() throws Exception
    {
        final RecordingAbstractDatabaseTester sharedTester = new RecordingAbstractDatabaseTester();
        final TesterTestRun run = new TesterTestRun(sharedTester, false);
        run.beforeTest();

        run.afterTest(false);
        run.afterTest(false);

        assertThat(sharedTester.tearDownOperationsRun)
                .as("A second afterTest() of the same test must not tear the database down"
                        + " again.")
                .hasSize(1);
    }

    // ---- teardown: the run's onTearDown(), and a failing postTest() ----

    @Test
    void testAfterTest_tearDownOperationSetBeforeEach_runsItAndLeavesTheTesterAlone()
            throws Exception
    {
        // A test method must run onTearDown() with the operation a @BeforeEach method
        // set (not a forced NONE - issue 945), and leave the tester exactly as it was found.
        final RecordingAbstractDatabaseTester sharedTester = new RecordingAbstractDatabaseTester();
        sharedTester.setTearDownOperation(DatabaseOperation.DELETE_ALL);
        final TesterTestRun run =
                new TesterTestRun(sharedTester, false);

        run.beforeTest();
        run.afterTest(false);

        assertThat(sharedTester.tearDownOperationsRun)
                .as("onTearDown() runs with the @BeforeEach-set DELETE_ALL, not a forced NONE.")
                .containsExactly(DatabaseOperation.DELETE_ALL);
        assertThat(sharedTester.getTearDownOperation())
                .as("The tester is left with the operation it came in with.")
                .isEqualTo(DatabaseOperation.DELETE_ALL);
    }

    @Test
    void testAfterTest_onTearDownThrows_isReportedUnchanged() throws Exception
    {
        final RuntimeException tearDownFailure = new RuntimeException("onTearDown failed");
        doThrow(tearDownFailure).when(tester).onTearDown();
        final TesterTestRun run = new TesterTestRun(tester, false);
        run.beforeTest();

        final Throwable thrown = catchThrowable(() -> run.afterTest(false));

        assertThat(thrown).as("The onTearDown() failure is what the test reports.")
                .isSameAs(tearDownFailure);
    }

    @Test
    void testBeforeAndAfterTest_testerOverridesOnSetup_callsOnSetupAndOnTearDown()
            throws Exception
    {
        final RecordingAbstractDatabaseTester ownTester = testerWithConnection();
        ownTester.setSetUpOperation(DatabaseOperation.NONE);
        final TesterTestRun run = new TesterTestRun(ownTester, false);

        run.beforeTest();
        run.afterTest(false);

        assertThat(ownTester.setUpOperationsRun)
                .as("A test keeps the 3.5.0 lifecycle: the tester's onSetup().")
                .containsExactly(DatabaseOperation.NONE);
        assertThat(ownTester.tearDownOperationsRun)
                .as("A test keeps the 3.5.0 lifecycle: the tester's"
                        + " onTearDown().")
                .containsExactly(DatabaseOperation.NONE);
    }

    @Test
    void testAfterTest_beforeTestThrewBeforeOnSetup_doesNotRunOnTearDown()
            throws Exception
    {
        // beforeTest() fails before onSetup() runs - here, resolving the connection for the row
        // count check baseline throws. afterTest() must not then call onTearDown(): it would act
        // on state onSetup() never established and throw a second exception masking the real
        // failure.
        System.setProperty(RowCountCheckConfiguration.DBUNIT_ROW_COUNT_CHECK, "true");
        when(tester.getConnection()).thenThrow(new SQLException("cannot connect"));
        final TesterTestRun run = new TesterTestRun(tester, false);

        assertThatThrownBy(run::beforeTest).isInstanceOf(SQLException.class);
        run.afterTest(true);

        verify(tester, never()).onSetup();
        verify(tester, never()).onTearDown();
    }

    @Test
    void testBeforeTest_realTesterWithFixedConnection_neverClosesConnectionDuringOnSetup()
            throws Exception
    {
        // DefaultDatabaseTester(connection) returns this same connection from every
        // getConnection() call, including the one onSetup() makes right after the row
        // count check captures its baseline; NONE + a non-closing listener isolates that
        // onSetup() call so any close() interaction can only have come from the check itself.
        final DatabaseConfig databaseConfig = new DatabaseConfig();
        databaseConfig.setFeature(DatabaseConfig.FEATURE_ROW_COUNT_CHECK, true);
        when(connection.getConfig()).thenReturn(databaseConfig);
        final IDataSet dataSet = mock(IDataSet.class);
        when(dataSet.getTableNames()).thenReturn(new String[] {"ACCOUNT"});
        when(connection.createDataSet()).thenReturn(dataSet);
        when(connection.getRowCount("ACCOUNT")).thenReturn(5);
        final IDatabaseTester fixedConnectionTester = new DefaultDatabaseTester(connection);
        fixedConnectionTester.setSetUpOperation(DatabaseOperation.NONE);
        fixedConnectionTester.setOperationListener(IOperationListener.NO_OP_OPERATION_LISTENER);
        final TesterTestRun run =
                new TesterTestRun(fixedConnectionTester, false);

        run.beforeTest();

        verify(connection, never()).close();
    }

    @Test
    void testConstructor_installedListenerNotifiedAboutAConnection_stillClosesIt()
            throws Exception
    {
        // The run's listener shields no connection: a tester that hands out a fresh
        // connection per call (e.g. a plain JdbcDatabaseTester) has that connection closed by its
        // own listener, as in the 3.5.0 lifecycle.
        new TesterTestRun(tester, false);
        final ArgumentCaptor<IOperationListener> captor =
                ArgumentCaptor.forClass(IOperationListener.class);
        verify(tester).setOperationListener(captor.capture());
        final IDatabaseConnection otherConnection = mock(IDatabaseConnection.class);

        captor.getValue().operationSetUpFinished(otherConnection);

        verify(otherConnection).close();
    }

    @Test
    void testConstructor_installedListenerNotifiedAboutAConnectionViaTearDown_stillClosesIt()
            throws Exception
    {
        // The teardown-side twin of
        // testConstructor_installedListenerNotifiedAboutAConnection_stillClosesIt.
        new TesterTestRun(tester, false);
        final ArgumentCaptor<IOperationListener> captor =
                ArgumentCaptor.forClass(IOperationListener.class);
        verify(tester).setOperationListener(captor.capture());
        final IDatabaseConnection otherConnection = mock(IDatabaseConnection.class);

        captor.getValue().operationTearDownFinished(otherConnection);

        verify(otherConnection).close();
    }

    @Test
    void testConstructor_baselineCaptureInsideTheListenerCallbackFails_wrapsItInADatabaseUnitRuntimeException()
            throws Exception
    {
        // captureRowCountBaselineOnFirstConnectionRetrieved() runs from
        // BaselineOperationListener.connectionRetrieved(), which declares no checked exception,
        // so a DatabaseUnitException/SQLException from the baseline capture there must surface
        // as an unchecked DatabaseUnitRuntimeException rather than be swallowed.
        final DatabaseConfig databaseConfig = new DatabaseConfig();
        databaseConfig.setFeature(DatabaseConfig.FEATURE_ROW_COUNT_CHECK, true);
        when(connection.getConfig()).thenReturn(databaseConfig);
        when(connection.createDataSet())
                .thenThrow(new SQLException("connection lost mid-capture"));
        new TesterTestRun(tester, false);
        final ArgumentCaptor<IOperationListener> captor =
                ArgumentCaptor.forClass(IOperationListener.class);
        verify(tester).setOperationListener(captor.capture());

        assertThatThrownBy(() -> captor.getValue().connectionRetrieved(connection))
                .as("A baseline-capture failure inside the listener callback must be wrapped,"
                        + " not swallowed.")
                .isInstanceOf(DatabaseUnitRuntimeException.class)
                .hasCauseInstanceOf(SQLException.class);
    }

    @Test
    void testAfterTest_listenerIsNoOpWrappedByTheRun_leavesConnectionOpen()
            throws Exception
    {
        System.setProperty(RowCountCheckConfiguration.DBUNIT_ROW_COUNT_CHECK, "true");
        when(tester.getOperationListener())
                .thenReturn(IOperationListener.NO_OP_OPERATION_LISTENER);
        final TesterTestRun run = new TesterTestRun(tester, false);
        final ArgumentCaptor<IOperationListener> installedListener =
                ArgumentCaptor.forClass(IOperationListener.class);
        verify(tester).setOperationListener(installedListener.capture());
        when(tester.getOperationListener()).thenReturn(installedListener.getValue());
        stubEnabledConnection("ACCOUNT");
        when(connection.getRowCount("ACCOUNT")).thenReturn(5);
        run.beforeTest();

        run.afterTest(false);

        verify(connection, never()).close();
    }

    @Test
    void testBeforeTest_connectionAutoCommitOff_doesNotWarn() throws Exception
    {
        // The run resolves this run's connection only for the read-only row
        // count check baseline - it never runs a write operation through it - so an
        // autocommit-off connection there is not a problem and must not warn.
        System.setProperty(RowCountCheckConfiguration.DBUNIT_ROW_COUNT_CHECK, "true");
        stubEnabledConnection("ACCOUNT");
        when(connection.getRowCount("ACCOUNT")).thenReturn(5);
        lenient().when(jdbcConnection.getAutoCommit()).thenReturn(false);
        final TesterTestRun run = new TesterTestRun(tester, false);
        final Logger warningLogger = (Logger) LoggerFactory
                .getLogger("org.dbunit.database.connection.AutoCommitOffWarning");
        final ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        warningLogger.addAppender(appender);
        try
        {
            run.beforeTest();
            run.afterTest(false);

            assertThat(appender.list).filteredOn(event -> event.getLevel() == Level.WARN)
                    .as("The run never warns about autocommit off.").isEmpty();
        } finally
        {
            warningLogger.detachAppender(appender);
            appender.stop();
        }
    }

    @Test
    void testBeforeTest_systemPropertyWithUnrecognizedValue_failsNamingTheProperty()
            throws Exception
    {
        System.setProperty(RowCountCheckConfiguration.DBUNIT_ROW_COUNT_CHECK, "yes");
        final TesterTestRun run = new TesterTestRun(tester, false);

        assertThatThrownBy(run::beforeTest)
                .as("The 3.5.0 lifecycle takes the baseline of the check too, so it rejects the"
                        + " value.")
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("dbunit.rowCountCheck")
                .hasMessageContaining("'yes'");
    }

    // ---- the 3.5.0 lifecycle, preserved ----

    @Test
    void testConstructor_testerReportsItsListener_wrapsItForTheTest()
    {

        new TesterTestRun(tester, false);

        verify(tester).setOperationListener(any(BaselineOperationListener.class));
    }

    @Test
    void testConstructor_testerCannotReportItsListener_leavesItInPlace()
    {
        // A from-scratch IDatabaseTester predating IDatabaseTester#getOperationListener() has a
        // listener this run cannot read, so wrapping it would discard it for good.
        final TesterNotReportingItsListener legacyTester =
                new TesterNotReportingItsListener(() -> connection);

        new TesterTestRun(legacyTester, false);

        assertThat(legacyTester.listenersSet)
                .as("The run must not replace a listener it cannot read and put back.")
                .isEmpty();
    }

    @Test
    void testAfterTest_testerCarriesCustomListener_forwardedEverythingAndPutBack()
            throws Exception
    {
        // The @ExtendWith(DbUnitExtension.class) style must keep a custom
        // IOperationListener the test author configured on the tester. It is wrapped for the
        // test only to take the row count baseline from the connection onSetup() retrieves, so
        // every callback still reaches it, closing included - none of the connections it
        // handles is shielded, as in the 3.5.0 lifecycle - and it is put back afterward.
        when(connection.getConfig()).thenReturn(new DatabaseConfig());
        stubOpenJdbcConnection();
        final IOperationListener custom = mock(IOperationListener.class);
        final IDatabaseTester realTester = new DefaultDatabaseTester(connection);
        realTester.setOperationListener(custom);
        final TesterTestRun run =
                new TesterTestRun(realTester, false);
        final IOperationListener duringTest = realTester.getOperationListener();

        duringTest.connectionRetrieved(connection);
        duringTest.operationSetUpFinished(connection);
        duringTest.operationTearDownFinished(connection);
        run.afterTest(false);

        verify(custom).connectionRetrieved(connection);
        verify(custom).operationSetUpFinished(connection);
        verify(custom).operationTearDownFinished(connection);
        assertThat(realTester.getOperationListener())
                .as("The run must put the tester's own IOperationListener back once the"
                        + " test is over.")
                .isSameAs(custom);
    }

    @Test
    void testAfterTest_testerIgnoresTheRunsListener_takesTheBaselineBeforeOnSetup()
            throws Exception
    {
        // A tester whose setOperationListener() ignores the listener the run installs never
        // hands the run the connection onSetup() retrieves, so the baseline must be taken
        // before onSetup() inserts the prep row, or the teardown that deletes it reads as a row
        // count difference. The tester keeps the no-op listener, so the fixed in-memory
        // connection stays open across the steps.
        final IDatabaseConnection database = InMemoryDatabaseConnection.create("PUBLIC");
        try
        {
            try (Statement statement = database.getConnection().createStatement())
            {
                statement.execute("CREATE TABLE ACCOUNT (ID INT PRIMARY KEY)");
            }
            database.getConfig().setFeature(DatabaseConfig.FEATURE_ROW_COUNT_CHECK, true);
            final DefaultTable account = new DefaultTable("ACCOUNT",
                    new Column[] {new Column("ID", DataType.INTEGER)});
            account.addRow(new Object[] {1});
            final DefaultDatabaseTester listenerIgnoringTester = new DefaultDatabaseTester(database)
            {
                {
                    super.setOperationListener(IOperationListener.NO_OP_OPERATION_LISTENER);
                }

                @Override
                public void setOperationListener(final IOperationListener operationListener)
                {
                    // deliberately ignores the run's listener
                }
            };
            listenerIgnoringTester.setDataSet(new DefaultDataSet(account));
            listenerIgnoringTester.setTearDownOperation(DatabaseOperation.DELETE_ALL);
            final TesterTestRun run =
                    new TesterTestRun(listenerIgnoringTester, false);

            run.beforeTest();
            final Throwable thrown = catchThrowable(() -> run.afterTest(false));

            assertThat(thrown)
                    .as("A test that deletes the row its prep inserted leaves every count as it"
                            + " found it, so the row count check must pass.")
                    .isNull();
        } finally
        {
            database.close();
        }
    }

    @Test
    void testAfterTest_listenerKeepsOnSetupConnectionOpen_leavesItOpen()
            throws Exception
    {
        // A fixed-connection tester whose listener keeps the connection open for later tests:
        // the connection onSetup() retrieved is the listener's to close, as in the 3.5.0
        // lifecycle, so the run that took it over for the row count baseline must not.
        when(connection.getConfig()).thenReturn(new DatabaseConfig());
        stubOpenJdbcConnection();
        final IOperationListener keepsConnectionsOpen = mock(IOperationListener.class);
        final IDatabaseTester realTester = new DefaultDatabaseTester(connection);
        realTester.setOperationListener(keepsConnectionsOpen);
        final TesterTestRun run =
                new TesterTestRun(realTester, false);
        final IOperationListener duringTest = realTester.getOperationListener();
        duringTest.connectionRetrieved(connection);
        duringTest.operationSetUpFinished(connection);

        run.afterTest(false);

        verify(connection, never()).close();
    }

    @Test
    void testAfterTest_fixedConnectionTesterWithNoneSetUp_leavesTheResolvedConnectionOpen()
            throws Exception
    {
        // A DefaultDatabaseTester hands out one fixed connection, and a listener that only
        // configures connections keeps it open without being the no-op one. The NONE setup
        // operation leaves onSetup() with no connection to take the baseline from, so the
        // run resolves the connection itself. It is the connection the next test needs, and
        // the 3.5.0 extension, which resolved none, never closed it.
        when(connection.getConfig()).thenReturn(new DatabaseConfig());
        stubOpenJdbcConnection();
        final IDatabaseTester fixedConnectionTester = new DefaultDatabaseTester(connection);
        fixedConnectionTester.setSetUpOperation(DatabaseOperation.NONE);
        fixedConnectionTester.setOperationListener(mock(IOperationListener.class));
        final TesterTestRun run =
                new TesterTestRun(fixedConnectionTester, false);
        run.beforeTest();

        run.afterTest(false);

        verify(connection, never()).close();
    }

    @Test
    void testAfterTest_fixedConnectionSharedByTwoTests_secondTestFindsItOpen()
            throws Exception
    {
        // The failure end to end on a real database: the first test closed the one connection
        // its tester hands out again to the second, which then had no open connection to count
        // the rows through.
        final IDatabaseConnection database = InMemoryDatabaseConnection.create("PUBLIC");
        try
        {
            try (Statement statement = database.getConnection().createStatement())
            {
                statement.execute("CREATE TABLE ACCOUNT (ID INT PRIMARY KEY)");
            }
            database.getConfig().setFeature(DatabaseConfig.FEATURE_ROW_COUNT_CHECK, true);
            final IDatabaseTester sharedTester = new DefaultDatabaseTester(database);
            sharedTester.setSetUpOperation(DatabaseOperation.NONE);
            sharedTester.setOperationListener(mock(IOperationListener.class));
            final TesterTestRun firstTest =
                    new TesterTestRun(sharedTester, false);
            firstTest.beforeTest();
            firstTest.afterTest(false);
            final TesterTestRun secondTest =
                    new TesterTestRun(sharedTester, false);

            final Throwable thrown = catchThrowable(() ->
            {
                secondTest.beforeTest();
                secondTest.afterTest(false);
            });

            assertThat(thrown)
                    .as("The second test must run on the connection the first one left open.")
                    .isNull();
            assertThat(database.getConnection().isClosed())
                    .as("The fixed connection must still be open after both tests.")
                    .isFalse();
        } finally
        {
            database.close();
        }
    }

    @Test
    void testAfterTest_testerReportsNoListenerAndNoneSetUp_opensNoConnection()
            throws Exception
    {
        // A from-scratch IDatabaseTester predating getOperationListener() reports no listener
        // and is not known to hand out one fixed connection, so whether the check is on cannot
        // be read without a connection that may be a new one. Nothing turns it on here.
        final AtomicInteger connectionRequests = new AtomicInteger();
        final TesterNotReportingItsListener legacyTester =
                new TesterNotReportingItsListener(() ->
                {
                    connectionRequests.incrementAndGet();
                    return connection;
                });
        legacyTester.setSetUpOperation(DatabaseOperation.NONE);
        final TesterTestRun run = new TesterTestRun(legacyTester, false);
        run.beforeTest();

        run.afterTest(false);

        assertThat(connectionRequests)
                .as("No connection is requested for a check that nothing turned on.")
                .hasValue(0);
    }

    @Test
    void testBeforeTest_fixedConnectionTheListenerOfTheTesterClosed_warnsWhenTheNextTestIsHandedItClosed()
            throws Exception
    {
        // The default listener closes the connection after each setup operation, as in 3.5.0,
        // so a DefaultDatabaseTester without the no-op listener hands its one fixed connection
        // out closed to the onSetup() of the next test.
        final IDatabaseConnection fixedConnection = InMemoryDatabaseConnection.create();
        final IDatabaseTester sharedTester = new DefaultDatabaseTester(fixedConnection);
        sharedTester.setDataSet(new DefaultDataSet());
        sharedTester.setSetUpOperation(new RecordingDatabaseOperation());
        final ListAppender<ILoggingEvent> appender =
                startCapturingLogOf(ClosedConnectionHandedOutWarning.class);
        try
        {
            final TesterTestRun firstTest =
                    new TesterTestRun(sharedTester, false);
            firstTest.beforeTest();
            firstTest.afterTest(false);

            assertThat(appender.list).filteredOn(event -> event.getLevel() == Level.WARN)
                    .as("The onSetup() of the first test is handed the connection open, so it"
                            + " warns about nothing.")
                    .isEmpty();

            final TesterTestRun secondTest =
                    new TesterTestRun(sharedTester, false);
            secondTest.beforeTest();
            secondTest.afterTest(false);

            assertThat(appender.list).filteredOn(event -> event.getLevel() == Level.WARN)
                    .as("The onSetup() of the second test is handed the connection the listener"
                            + " closed in the first, which must be warned about once.")
                    .hasSize(1);
        } finally
        {
            stopCapturingLogOf(ClosedConnectionHandedOutWarning.class, appender);
            fixedConnection.close();
        }
    }

    @Test
    void testAfterTest_customTesterOpeningANewConnectionOnEachCallAndNoneSetUp_opensNoConnection()
            throws Exception
    {
        // The NONE setup operation leaves onSetup() with no connection to take the row count
        // baseline from, and whether the check is on is known only from a connection, which a
        // tester that opens a new one on every call has none of yet. Nothing turns the check
        // on, so the run opens no connection for it.
        final TesterOpeningANewConnectionOnEachCall customTester =
                new TesterOpeningANewConnectionOnEachCall(false);
        customTester.setSetUpOperation(DatabaseOperation.NONE);
        final TesterTestRun run = new TesterTestRun(customTester, false);
        run.beforeTest();

        run.afterTest(false);

        assertThat(customTester.handedOut)
                .as("A check that nothing turned on costs a tester that opens a new connection on"
                        + " every call no connection.")
                .isEmpty();
    }

    @Test
    void testAfterTest_customTesterOpeningANewConnectionOnEachCallAndNoneSetUpAndSystemPropertyOn_closesTheResolvedConnection()
            throws Exception
    {
        // The system property turns the check on without a connection, so the run resolves one
        // for the baseline, and nothing but the run holds it.
        System.setProperty(RowCountCheckConfiguration.DBUNIT_ROW_COUNT_CHECK, "true");
        final TesterOpeningANewConnectionOnEachCall customTester =
                new TesterOpeningANewConnectionOnEachCall(false);
        customTester.setSetUpOperation(DatabaseOperation.NONE);
        final TesterTestRun run = new TesterTestRun(customTester, false);
        run.beforeTest();

        run.afterTest(false);

        assertThat(customTester.handedOut)
                .as("The NONE setup operation makes the run resolve one connection itself.")
                .hasSize(1);
        assertThat(isClosed(customTester.handedOut.get(0)))
                .as("Nothing but the run holds the connection a tester that opens a new one"
                        + " on every call handed it, so the run must close it.")
                .isTrue();
    }

    @Test
    void testAfterTest_customTesterOverridingOnSetup_closesTheConnectionTheRunResolved()
            throws Exception
    {
        // A tester that overrides onSetup() may not retrieve a connection the way the
        // AbstractDatabaseTester one does, so the run cannot take the baseline from it, and
        // opens none of its own for a check nothing turned on; the default listener closes
        // the connection onSetup() retrieves.
        final TesterOpeningANewConnectionOnEachCall customTester =
                new TesterOpeningANewConnectionOnEachCall(false)
                {
                    @Override
                    public void onSetup() throws Exception
                    {
                        super.onSetup();
                    }
                };
        customTester.setDataSet(new DefaultDataSet());
        final TesterTestRun run =
                new TesterTestRun(customTester, false);
        run.beforeTest();

        run.afterTest(false);

        assertThat(customTester.handedOut)
                .as("Only the one onSetup() retrieves.")
                .hasSize(1);
        assertThat(closedStatesOf(customTester.handedOut))
                .as("The default listener closes the one onSetup() retrieved, so none is left"
                        + " open.")
                .containsOnly(true);
    }

    @Test
    void testAfterTest_customTesterWithRowCountCheckOn_closesTheConnectionResolvedToVerify()
            throws Exception
    {
        // The default listener closes the connection onSetup() retrieved, so the run
        // resolves another to verify the baseline after onTearDown().
        final TesterOpeningANewConnectionOnEachCall customTester =
                new TesterOpeningANewConnectionOnEachCall(true);
        customTester.setDataSet(new DefaultDataSet());
        final TesterTestRun run =
                new TesterTestRun(customTester, false);
        run.beforeTest();

        run.afterTest(false);

        assertThat(customTester.handedOut)
                .as("One connection for onSetup() and one the run resolved to verify.")
                .hasSize(2);
        assertThat(closedStatesOf(customTester.handedOut))
                .as("No connection is left open, the one resolved to verify included.")
                .containsOnly(true);
    }

    @Test
    void testAfterTest_customTesterOverOneFixedConnectionWithNoOpListener_leavesTheResolvedConnectionOpen()
            throws Exception
    {
        // The no-op listener is the signal that a tester's connection is managed elsewhere, for a
        // tester of any kind.
        final IDatabaseConnection fixedConnection = InMemoryDatabaseConnection.create();
        try
        {
            final AbstractDatabaseTester customTester = new AbstractDatabaseTester()
            {
                @Override
                public IDatabaseConnection getConnection()
                {
                    return fixedConnection;
                }
            };
            customTester.setSetUpOperation(DatabaseOperation.NONE);
            customTester.setOperationListener(IOperationListener.NO_OP_OPERATION_LISTENER);
            final TesterTestRun run =
                    new TesterTestRun(customTester, false);
            run.beforeTest();

            run.afterTest(false);

            assertThat(isClosed(fixedConnection))
                    .as("The no-op listener says the connection is managed elsewhere, so the"
                            + " run must leave it open for the next test.")
                    .isFalse();
        } finally
        {
            fixedConnection.close();
        }
    }

    @Test
    void testAfterTest_jdbcTesterReusesItsConnection_leavesTheResolvedConnectionOpen()
            throws Exception
    {
        // The CachingConnectionProvider of the tester holds the connection it hands out again on
        // the next call, so closing it after every test only makes the next test open another.
        final JdbcDatabaseTester jdbcTester =
                jdbcTesterReturningTheConnection(new CachingConnectionProvider());
        jdbcTester.setSetUpOperation(DatabaseOperation.NONE);
        jdbcTester.setTearDownOperation(DatabaseOperation.NONE);
        final TesterTestRun run =
                new TesterTestRun(jdbcTester, false);
        run.beforeTest();

        run.afterTest(false);

        verify(connection, never()).close();
    }

    @Test
    void testAfterTest_jdbcTesterOpensANewConnectionOnEachCallAndNoSystemProperty_opensNoConnection()
            throws Exception
    {
        // The tester hands out a connection nothing else holds, and nothing turns the check on,
        // so the test must not cost one.
        final JdbcDatabaseTester jdbcTester = jdbcTesterOpeningANewConnectionOnEachCall();
        final TesterTestRun run = new TesterTestRun(jdbcTester, false);
        run.beforeTest();

        run.afterTest(false);

        verify(jdbcTester, never()).getConnection();
    }

    @Test
    void testBeforeTest_rowCountNotEnabledAndNoneSetUp_opensNoConnectionBeforeTheTestMethod()
            throws Exception
    {
        // A bounded pool must have its connection for the test method: the run opens none for a
        // check that nothing turned on.
        final JdbcDatabaseTester jdbcTester = jdbcTesterOpeningANewConnectionOnEachCall();
        final TesterTestRun run = new TesterTestRun(jdbcTester, false);

        run.beforeTest();

        verify(jdbcTester, never()).getConnection();
        run.afterTest(false);
        verify(jdbcTester, never()).getConnection();
    }

    @Test
    void testBeforeAndAfterTest_realAbstractDatabaseTester_opensOnlyTheConnectionsTheTesterOpens()
            throws Exception
    {
        // With the row count check off, as it is by default, the baseline has nothing to count,
        // so the run takes it from the connection onSetup() retrieves instead of
        // resolving one of its own: a plain JdbcDatabaseTester then opens the two connections
        // the 3.5.0 lifecycle did, one for onSetup() and one for onTearDown(), and never one
        // more, which a bounded pool sized for that lifecycle needs.
        final AtomicInteger getConnectionCalls = new AtomicInteger();
        final AbstractDatabaseTester realTester = new AbstractDatabaseTester()
        {
            @Override
            public IDatabaseConnection getConnection() throws Exception
            {
                getConnectionCalls.incrementAndGet();
                return InMemoryDatabaseConnection.create();
            }
        };
        realTester.setDataSet(new DefaultDataSet());
        realTester.setTearDownOperation(DatabaseOperation.DELETE_ALL);
        final IOperationListener testersOwnListener = realTester.getOperationListener();
        final TesterTestRun run =
                new TesterTestRun(realTester, false);

        run.beforeTest();
        run.afterTest(false);

        assertThat(getConnectionCalls.get())
                .as("The run must open only the connections onSetup() and onTearDown()"
                        + " retrieve, as the 3.5.0 lifecycle did.")
                .isEqualTo(2);
        assertThat(realTester.getOperationListener())
                .as("The listener the tester carried must be put back after the test.")
                .isSameAs(testersOwnListener);
    }

    @Test
    void testAfterTest_rowCountEnabledViaConnectionConfig_stillDetectsALeak()
            throws Exception
    {
        // The row count check, enabled via the connection's own DatabaseConfig, captures its
        // baseline before the test and verifies it after, failing when a count moved.
        // A tester that reuses its connection hands it out again, so reading its config is free.
        when(tester.isReusingConnection()).thenReturn(true);
        stubConnection(true, "ACCOUNT");
        when(connection.getRowCount("ACCOUNT")).thenReturn(5);
        final TesterTestRun run = new TesterTestRun(tester, false);
        run.beforeTest();
        when(connection.getRowCount("ACCOUNT")).thenReturn(6);

        final Throwable thrown = catchThrowable(() -> run.afterTest(false));

        assertThat(thrown)
                .as("A leaked row must still fail a test whose connection config"
                        + " enables the row count check.")
                .isInstanceOf(UnexpectedRowCountException.class);
    }

    @Test
    void testAfterTest_listenerEnablesTheCheckInConnectionRetrieved_stillDetectsALeak()
            throws Exception
    {
        // The documented place to configure a connection's DatabaseConfig - and so to enable the
        // row count check - is the tester's IOperationListener.connectionRetrieved(). The
        // connection the run resolves for the baseline is a connection retrieved from the
        // tester like any other, so that listener must run for it before its config is read.
        when(connection.getConfig()).thenReturn(new DatabaseConfig());
        stubOpenJdbcConnection();
        final IDataSet dataSet = mock(IDataSet.class);
        when(dataSet.getTableNames()).thenReturn(new String[] {"ACCOUNT"});
        when(connection.createDataSet()).thenReturn(dataSet);
        when(connection.getRowCount("ACCOUNT")).thenReturn(5);
        final IDatabaseTester realTester = new DefaultDatabaseTester(connection);
        realTester.setSetUpOperation(DatabaseOperation.NONE);
        realTester.setOperationListener(new RowCountCheckEnablingListener());
        final TesterTestRun run =
                new TesterTestRun(realTester, false);
        run.beforeTest();
        when(connection.getRowCount("ACCOUNT")).thenReturn(6);

        final Throwable thrown = catchThrowable(() -> run.afterTest(false));

        assertThat(thrown)
                .as("A leaked row must fail a test whose listener enables the row"
                        + " count check on the connection it is handed.")
                .isInstanceOf(UnexpectedRowCountException.class);
    }

    /** Enables the row count check on every connection it is handed, as a user listener may. */
    private static final class RowCountCheckEnablingListener implements IOperationListener
    {
        @Override
        public void connectionRetrieved(final IDatabaseConnection connection)
        {
            connection.getConfig().setFeature(DatabaseConfig.FEATURE_ROW_COUNT_CHECK, true);
        }

        @Override
        public void operationSetUpFinished(final IDatabaseConnection connection)
        {
        }

        @Override
        public void operationTearDownFinished(final IDatabaseConnection connection)
        {
        }
    }

    @Test
    void testBeforeTest_noneSetUpAndCheckDisabled_offersTheConnectionOnceToTheTestersOwnListener()
            throws Exception
    {
        // The tester's own listener, not the run's wrapper of it: the wrapper would also
        // offer the connection to the row count baseline capture.
        lenient().when(connection.getConfig()).thenReturn(new DatabaseConfig());
        stubOpenJdbcConnection();
        final IOperationListener testersListener = mock(IOperationListener.class);
        final IDatabaseTester realTester = new DefaultDatabaseTester(connection);
        realTester.setSetUpOperation(DatabaseOperation.NONE);
        realTester.setOperationListener(testersListener);
        final TesterTestRun run = new TesterTestRun(realTester, false);

        run.beforeTest();

        verify(testersListener, times(1)).connectionRetrieved(connection);
        verify(connection, never()).createDataSet();
    }

    // ---- BaselineOperationListener: delegate ordering ----

    @Test
    void testConnectionRetrieved_delegateConfiguresDatabaseConfig_rowCountCheckSeesTheChange()
            throws Exception
    {
        // The tester's own, pre-existing IOperationListener is the documented place to
        // configure a connection's DatabaseConfig - e.g. to enable the row count check, or set
        // a custom RowCounter - inside its own connectionRetrieved(). That must run before this
        // run reads the same DatabaseConfig for its own purposes (here, the row count
        // check's baseline capture), not after, or the delegate's configuration arrives too
        // late to matter: the check would still see the config as it was before the delegate
        // ever ran.
        final DatabaseConfig realConfig = new DatabaseConfig();
        when(connection.getConfig()).thenReturn(realConfig);
        when(connection.createDataSet()).thenReturn(new DefaultDataSet());
        final IOperationListener delegateListener = new IOperationListener()
        {
            @Override
            public void connectionRetrieved(final IDatabaseConnection retrieved)
            {
                realConfig.setFeature(DatabaseConfig.FEATURE_ROW_COUNT_CHECK, true);
            }

            @Override
            public void operationSetUpFinished(final IDatabaseConnection finished)
            {
            }

            @Override
            public void operationTearDownFinished(final IDatabaseConnection finished)
            {
            }
        };
        when(tester.getOperationListener()).thenReturn(delegateListener);
        new TesterTestRun(tester, false);
        final ArgumentCaptor<IOperationListener> installedListener =
                ArgumentCaptor.forClass(IOperationListener.class);
        verify(tester).setOperationListener(installedListener.capture());

        installedListener.getValue().connectionRetrieved(connection);

        verify(connection).createDataSet();
    }

    @Test
    void testAfterTest_tearDownAndCloseThrowTheSameFailure_throwsItUnchanged()
            throws Exception
    {
        final RuntimeException sharedFailure = new RuntimeException("one failure for both");
        // The check is enabled so the connection stays open until the test ends.
        System.setProperty(RowCountCheckConfiguration.DBUNIT_ROW_COUNT_CHECK, "true");
        stubConnection(true, "ACCOUNT");
        doThrow(sharedFailure).when(tester).onTearDown();
        doThrow(sharedFailure).when(connection).close();
        final TesterTestRun run = new TesterTestRun(tester, false);
        run.beforeTest();

        final Throwable thrown = catchThrowable(() -> run.afterTest(false));

        assertThat(thrown)
                .as("A failure that both onTearDown() and closing the connection throw must be"
                        + " thrown as it is, not replaced by the IllegalArgumentException that"
                        + " adding a throwable to its own suppressed ones throws.")
                .isSameAs(sharedFailure);
        assertThat(thrown.getSuppressed())
                .as("A failure is not suppressed by itself.")
                .isEmpty();
    }

    @Test
    void testAfterTest_trustedPiggybackNeverFires_safetyNetBaselineCatchesALeakedRow()
            throws Exception
    {
        // TesterRowCountCheck.canPiggybackBaselineOn() trusts a real AbstractDatabaseTester
        // that keeps the run's listener, does not override onSetup() and has a setup
        // operation other than NONE. This tester breaks that contract: its setup operation is
        // CLEAN_INSERT when the run asks and NONE once onSetup() runs, so onSetup()
        // retrieves no connection and the piggyback never fires. The safety net after onSetup()
        // must still capture a baseline, or the row the test leaves behind goes unnoticed.
        // The tester opens a connection per call as far as the run knows, so the system
        // property is what lets the safety net open one.
        System.setProperty(RowCountCheckConfiguration.DBUNIT_ROW_COUNT_CHECK, "true");
        final IDatabaseConnection database = InMemoryDatabaseConnection.create("PUBLIC");
        try
        {
            try (Statement statement = database.getConnection().createStatement())
            {
                statement.execute("CREATE TABLE ACCOUNT (ID INT PRIMARY KEY)");
            }
            database.getConfig().setFeature(DatabaseConfig.FEATURE_ROW_COUNT_CHECK, true);
            final AtomicInteger setUpOperationCalls = new AtomicInteger();
            final AbstractDatabaseTester contractBreakingTester = new AbstractDatabaseTester()
            {
                @Override
                public IDatabaseConnection getConnection()
                {
                    return database;
                }

                @Override
                public DatabaseOperation getSetUpOperation()
                {
                    return setUpOperationCalls.getAndIncrement() == 0
                            ? DatabaseOperation.CLEAN_INSERT
                            : DatabaseOperation.NONE;
                }
            };
            contractBreakingTester
                    .setOperationListener(IOperationListener.NO_OP_OPERATION_LISTENER);
            contractBreakingTester.setDataSet(new DefaultDataSet());
            final TesterTestRun run =
                    new TesterTestRun(contractBreakingTester, false);

            run.beforeTest();
            try (Statement statement = database.getConnection().createStatement())
            {
                statement.execute("INSERT INTO ACCOUNT VALUES (1)");
            }
            final Throwable thrown = catchThrowable(() -> run.afterTest(false));

            assertThat(thrown)
                    .as("The safety net captured a baseline after onSetup(), so the row the test"
                            + " left in ACCOUNT is caught as a leak.")
                    .isInstanceOf(UnexpectedRowCountException.class);
        } finally
        {
            database.close();
        }
    }

    // ---- helpers ----

    /**
     * A real {@link JdbcDatabaseTester}, so the code under test sees the real class and its
     * real answer to isReusingConnection(), whose getConnection() hands out the mocked
     * {@link #connection} instead of opening a database connection.
     */
    private JdbcDatabaseTester jdbcTesterReturningTheConnection(
            final CachingConnectionProvider provider) throws Exception
    {
        final JdbcDatabaseTester jdbcTester = spy(new JdbcDatabaseTester("org.h2.Driver",
                "jdbc:h2:mem:left_open_connection_executor", null, null, null, provider));
        lenient().doReturn(connection).when(jdbcTester).getConnection();
        // lenient(): a caller that only resolves and releases the connection never reads its
        // configuration, which strict stubbing would flag as an unused stubbing.
        lenient().when(connection.getConfig()).thenReturn(new DatabaseConfig());
        stubOpenJdbcConnection();
        return jdbcTester;
    }

    /**
     * A {@link #jdbcTesterReturningTheConnection(CachingConnectionProvider)} without a provider,
     * so it opens a new connection on every call, that runs no database operation, so only the
     * run under test decides what happens to the connection it resolves from it.
     */
    private JdbcDatabaseTester jdbcTesterOpeningANewConnectionOnEachCall() throws Exception
    {
        final JdbcDatabaseTester jdbcTester = jdbcTesterReturningTheConnection(null);
        jdbcTester.setSetUpOperation(DatabaseOperation.NONE);
        jdbcTester.setTearDownOperation(DatabaseOperation.NONE);
        return jdbcTester;
    }

    private static boolean isClosed(final IDatabaseConnection databaseConnection)
            throws SQLException
    {
        final Connection jdbcConnection = databaseConnection.getConnection();
        return jdbcConnection.isClosed();
    }

    private static List<Boolean> closedStatesOf(final List<IDatabaseConnection> connections)
            throws SQLException
    {
        final List<Boolean> closedStates = new ArrayList<>();
        for (final IDatabaseConnection databaseConnection : connections)
        {
            closedStates.add(isClosed(databaseConnection));
        }
        return closedStates;
    }

    private static ListAppender<ILoggingEvent> startCapturingLogOf(final Class<?> loggedClass)
    {
        final Logger logger = (Logger) LoggerFactory.getLogger(loggedClass);
        final ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        return appender;
    }

    private static void stopCapturingLogOf(final Class<?> loggedClass,
            final ListAppender<ILoggingEvent> appender)
    {
        final Logger logger = (Logger) LoggerFactory.getLogger(loggedClass);
        logger.detachAppender(appender);
        appender.stop();
    }

    private void stubDisabledConnection() throws Exception
    {
        when(tester.getConnection()).thenReturn(connection);
        when(connection.getConfig()).thenReturn(new DatabaseConfig());
        stubOpenJdbcConnection();
    }

    private void stubEnabledConnection(final String... tableNames) throws Exception
    {
        stubConnection(true, tableNames);
    }

    /**
     * Stubs a connection whose own {@link DatabaseConfig#FEATURE_ROW_COUNT_CHECK} is
     * {@code rowCountCheckFeature}, so a caller testing whether a system
     * property overrides that feature states its base config explicitly, instead of
     * stubbing one value here and immediately re-stubbing another.
     */
    private void stubConnection(final boolean rowCountCheckFeature, final String... tableNames)
            throws Exception
    {
        when(tester.getConnection()).thenReturn(connection);
        stubCountingConnection(rowCountCheckFeature, tableNames);
    }

    /**
     * Stubs {@link #connection} as {@link #stubConnection(boolean, String...)} does, for a test
     * whose own tester hands it out instead of the {@link #tester} mock.
     */
    private void stubCountingConnection(final boolean rowCountCheckFeature,
            final String... tableNames) throws Exception
    {
        final DatabaseConfig databaseConfig = new DatabaseConfig();
        databaseConfig.setFeature(DatabaseConfig.FEATURE_ROW_COUNT_CHECK, rowCountCheckFeature);
        when(connection.getConfig()).thenReturn(databaseConfig);
        final IDataSet dataSet = mock(IDataSet.class);
        when(dataSet.getTableNames()).thenReturn(tableNames);
        when(connection.createDataSet()).thenReturn(dataSet);
        stubOpenJdbcConnection();
    }

    /**
     * Stubs {@link #connection}'s raw JDBC {@link Connection} as not yet closed, the default
     * {@code TestScopedConnection.release()} expects before it will close a memoized
     * connection. A test exercising the already-closed guard re-stubs
     * {@code jdbcConnection.isClosed()} to {@code true} afterward.
     */
    private void stubOpenJdbcConnection() throws Exception
    {
        // lenient(): most callers only exercise beforeTest(), never reaching the release()
        // already-closed check this stubs for - strict stubbing would flag that as unused
        // rather than as the shared default it is.
        lenient().when(connection.getConnection()).thenReturn(jdbcConnection);
        lenient().when(jdbcConnection.isClosed()).thenReturn(false);
    }

    /**
     * A {@link RecordingAbstractDatabaseTester} that hands out the {@link #connection} mock, which
     * reports a default {@link DatabaseConfig} and an open JDBC connection.
     */
    private RecordingAbstractDatabaseTester testerWithConnection() throws Exception
    {
        final RecordingAbstractDatabaseTester ownTester = new RecordingAbstractDatabaseTester();
        ownTester.connection = connection;
        lenient().when(connection.getConfig()).thenReturn(new DatabaseConfig());
        stubOpenJdbcConnection();
        return ownTester;
    }

    // ---- warnings about the connections onSetup() and onTearDown() retrieve ----

    @Test
    void testConnectionRetrieved_autoCommitOffAndWarningsAsked_warnsAboutAutoCommit()
            throws Exception
    {
        lenient().when(connection.getConfig()).thenReturn(new DatabaseConfig());
        stubOpenJdbcConnection();
        lenient().when(jdbcConnection.getAutoCommit()).thenReturn(false);
        final TesterTestRun run = new TesterTestRun(tester, true);
        final ArgumentCaptor<IOperationListener> installedListener =
                ArgumentCaptor.forClass(IOperationListener.class);
        verify(tester).setOperationListener(installedListener.capture());
        final ListAppender<ILoggingEvent> appender =
                startCapturingLogOf(AutoCommitOffWarning.class);
        try
        {
            installedListener.getValue().connectionRetrieved(connection);

            assertThat(warnings(appender))
                    .as("A connection that onSetup() retrieves with autocommit off leaves the"
                            + " writes of the setup operation uncommitted, which the run must"
                            + " say, as DefaultPrepAndExpectedTestCase does.")
                    .hasSize(1);
        } finally
        {
            stopCapturingLogOf(AutoCommitOffWarning.class, appender);
        }
    }

    @Test
    void testConnectionRetrieved_autoCommitOffAndWarningsNotAsked_doesNotWarn()
            throws Exception
    {
        lenient().when(connection.getConfig()).thenReturn(new DatabaseConfig());
        stubOpenJdbcConnection();
        lenient().when(jdbcConnection.getAutoCommit()).thenReturn(false);
        final TesterTestRun run = new TesterTestRun(tester, false);
        final ArgumentCaptor<IOperationListener> installedListener =
                ArgumentCaptor.forClass(IOperationListener.class);
        verify(tester).setOperationListener(installedListener.capture());
        final ListAppender<ILoggingEvent> appender =
                startCapturingLogOf(AutoCommitOffWarning.class);
        try
        {
            installedListener.getValue().connectionRetrieved(connection);

            assertThat(warnings(appender))
                    .as("A test that is not the first of its class does not repeat the"
                            + " warning of the test before it.")
                    .isEmpty();
        } finally
        {
            stopCapturingLogOf(AutoCommitOffWarning.class, appender);
        }
    }

    @Test
    void testConnectionRetrieved_jdbcTesterWithNoOpListenerAndNoProvider_warnsAboutTheLeftOpenConnection()
            throws Exception
    {
        final JdbcDatabaseTester jdbcTester = jdbcTesterOpeningANewConnectionOnEachCall();
        jdbcTester.setOperationListener(IOperationListener.NO_OP_OPERATION_LISTENER);
        final TesterTestRun run = new TesterTestRun(jdbcTester, true);
        final ListAppender<ILoggingEvent> appender =
                startCapturingLogOf(LeftOpenConnectionWarning.class);
        try
        {
            jdbcTester.getOperationListener().connectionRetrieved(connection);

            assertThat(warnings(appender))
                    .as("A JdbcDatabaseTester that opens a new connection on every call, with"
                            + " the no-op listener that leaves every connection open, leaks one"
                            + " per test, which the run must say.")
                    .hasSize(1);
        } finally
        {
            stopCapturingLogOf(LeftOpenConnectionWarning.class, appender);
        }
    }

    private static List<ILoggingEvent> warnings(final ListAppender<ILoggingEvent> appender)
    {
        final List<ILoggingEvent> warnings = new ArrayList<>();
        for (final ILoggingEvent event : appender.list)
        {
            if (event.getLevel() == Level.WARN)
            {
                warnings.add(event);
            }
        }
        return warnings;
    }

    // ---- fixtures ----

    /**
     * A built test case whose {@code postTest()} reports the row count differences a test puts in
     * {@link #differences}, and whose prep dataset holds the {@code ACCOUNT} and {@code ORDERS}
     * tables. It runs no operation, so the setup and teardown operations it is given are only
     * read.
     */
    public static class PrepRowCountsTestCase extends DefaultPrepAndExpectedTestCase
    {
        static List<RowCountDifference> differences = new ArrayList<>();

        static IDataSet expectedDataset;

        public PrepRowCountsTestCase(final DataFileLoader dataFileLoader,
                final IDatabaseTester tester)
        {
            super(dataFileLoader, tester);
        }

        @Override
        public void configureTest(final VerifyTableDefinition[] verifyTableDefinitions,
                final String[] prepDataFiles, final String[] expectedDataFiles)
        {
        }

        @Override
        public void preTest()
        {
        }

        @Override
        public IDataSet getPrepDataset()
        {
            try
            {
                return new DefaultDataSet(new DefaultTable("ACCOUNT"), new DefaultTable("ORDERS"));
            } catch (final DataSetException e)
            {
                throw new IllegalStateException(e);
            }
        }

        @Override
        public IDataSet getExpectedDataset()
        {
            return expectedDataset;
        }

        @Override
        public void postTest(final boolean verifyData) throws Exception
        {
            throw new UnexpectedRowCountException(differences);
        }
    }

    /** Records the tables of every dataset it is run on and touches no database. */
    private static final class RecordingDatabaseOperation extends DatabaseOperation
    {
        private final List<List<String>> executedTableNames = new ArrayList<>();

        @Override
        public void execute(final IDatabaseConnection connection, final IDataSet dataSet)
                throws DatabaseUnitException
        {
            executedTableNames.add(Arrays.asList(dataSet.getTableNames()));
        }

        private List<List<String>> getExecutedTableNames()
        {
            return executedTableNames;
        }
    }

    /**
     * Records the constructor arguments and lifecycle calls it received, standing in for a real
     * {@link org.dbunit.DefaultPrepAndExpectedTestCase} so these tests do not need a real
     * database connection.
     */
    public static class RecordingPrepAndExpectedTestCase extends DefaultPrepAndExpectedTestCase
    {
        static RecordingPrepAndExpectedTestCase instance;
        static IDatabaseTester lastTester;
        static boolean throwFromConstructor;

        boolean preTestCalled;
        boolean postTestCalled;
        int preTestCount;
        int postTestCount;

        DatabaseOperation setUpOperationInEffect() throws Exception
        {
            return getSetUpOperation();
        }

        DatabaseOperation tearDownOperationInEffect() throws Exception
        {
            return getTearDownOperation();
        }

        public RecordingPrepAndExpectedTestCase(final DataFileLoader dataFileLoader,
                final IDatabaseTester tester)
        {
            super(dataFileLoader, tester);
            if (throwFromConstructor)
            {
                throw new RuntimeException("simulated constructor failure");
            }
            instance = this;
            lastTester = tester;
        }

        @Override
        public void configureTest(final VerifyTableDefinition[] verifyTableDefinitions,
                final String[] prepDataFiles, final String[] expectedDataFiles)
        {
        }

        @Override
        public void preTest()
        {
            preTestCalled = true;
            preTestCount++;
        }

        @Override
        public void postTest(final boolean verifyData) throws Exception
        {
            postTestCalled = true;
            postTestCount++;
        }
    }

    /**
     * A custom tester as a user writes one by extending {@link AbstractDatabaseTester}: it opens
     * a new connection to a database of its own on every call and holds none, so nothing but the
     * code that takes a connection from it can close that connection. Records every connection
     * it hands out.
     */
    static class TesterOpeningANewConnectionOnEachCall extends AbstractDatabaseTester
    {
        final List<IDatabaseConnection> handedOut = new ArrayList<>();

        private final boolean rowCountCheckEnabled;

        TesterOpeningANewConnectionOnEachCall(final boolean rowCountCheckEnabled)
        {
            this.rowCountCheckEnabled = rowCountCheckEnabled;
        }

        @Override
        public IDatabaseConnection getConnection() throws Exception
        {
            final IDatabaseConnection opened = InMemoryDatabaseConnection.create();
            final DatabaseConfig config = opened.getConfig();
            config.setFeature(DatabaseConfig.FEATURE_ROW_COUNT_CHECK, rowCountCheckEnabled);
            handedOut.add(opened);
            return opened;
        }
    }

    /**
     * An {@link IDatabaseTester} type that overrides {@code getOperationListener()}, as
     * {@link AbstractDatabaseTester} does, so a mock of it stands in for a tester that reports
     * the listener it carries. A mock of {@link IDatabaseTester} itself does not: Mockito leaves
     * the interface's default method where it is, so the mock's type does not override it.
     */
    abstract static class ListenerReportingTester implements IDatabaseTester
    {
        @Override
        public abstract IOperationListener getOperationListener();
    }

    /**
     * An {@link IDatabaseTester} written before {@code getOperationListener()} existed: it
     * stores the listener it is given and notifies it the way
     * {@link AbstractDatabaseTester#onSetup()} and {@code onTearDown()} do for an operation that
     * is not {@code NONE}, but, not overriding {@code getOperationListener()}, reports none.
     * Records every listener it is given, and runs no database operation.
     */
    static class TesterNotReportingItsListener implements IDatabaseTester
    {
        final List<IOperationListener> listenersSet = new ArrayList<>();
        Runnable onSetupAction = () ->
        {
        };
        int onSetupCalls;
        int onTearDownCalls;

        private final Supplier<IDatabaseConnection> connections;
        private IOperationListener listener;
        private IDataSet dataSet;
        private DatabaseOperation setUpOperation = DatabaseOperation.CLEAN_INSERT;
        private DatabaseOperation tearDownOperation = DatabaseOperation.NONE;

        TesterNotReportingItsListener(final Supplier<IDatabaseConnection> connections)
        {
            this.connections = connections;
        }

        @Override
        public void closeConnection(final IDatabaseConnection connection) throws Exception
        {
            connection.close();
        }

        @Override
        public IDatabaseConnection getConnection()
        {
            return connections.get();
        }

        @Override
        public IDataSet getDataSet()
        {
            return dataSet;
        }

        @Override
        public DatabaseOperation getSetUpOperation()
        {
            return setUpOperation;
        }

        @Override
        public DatabaseOperation getTearDownOperation()
        {
            return tearDownOperation;
        }

        @Override
        public void setDataSet(final IDataSet dataSet)
        {
            this.dataSet = dataSet;
        }

        @Override
        public void setSchema(final String schema)
        {
        }

        @Override
        public void setSetUpOperation(final DatabaseOperation setUpOperation)
        {
            this.setUpOperation = setUpOperation;
        }

        @Override
        public void setTearDownOperation(final DatabaseOperation tearDownOperation)
        {
            this.tearDownOperation = tearDownOperation;
        }

        @Override
        public void onSetup() throws Exception
        {
            onSetupCalls++;
            onSetupAction.run();
            runOperationNotifications(setUpOperation, true);
        }

        @Override
        public void onTearDown() throws Exception
        {
            onTearDownCalls++;
            runOperationNotifications(tearDownOperation, false);
        }

        @Override
        public void setOperationListener(final IOperationListener operationListener)
        {
            listenersSet.add(operationListener);
            listener = operationListener;
        }

        private void runOperationNotifications(final DatabaseOperation operation,
                final boolean setUp) throws Exception
        {
            if (operation == DatabaseOperation.NONE)
            {
                return;
            }
            if (listener == null)
            {
                listener = new DefaultOperationListener();
            }
            final IDatabaseConnection retrieved = getConnection();
            try
            {
                listener.connectionRetrieved(retrieved);
            } finally
            {
                if (setUp)
                {
                    listener.operationSetUpFinished(retrieved);
                } else
                {
                    listener.operationTearDownFinished(retrieved);
                }
            }
        }
    }

    /**
     * A real {@link AbstractDatabaseTester} (so its dataset / operation state is genuine) whose
     * {@code onSetup()}/{@code onTearDown()} touch no database - {@code onTearDown()} just
     * records the teardown operation in effect at the moment it ran. Used to prove
     * {@code TesterTestRun} restores a shared tester between methods.
     */
    static class RecordingAbstractDatabaseTester extends AbstractDatabaseTester
    {
        final List<DatabaseOperation> setUpOperationsRun = new ArrayList<>();
        final List<DatabaseOperation> tearDownOperationsRun = new ArrayList<>();

        /** The name of every setter called on this tester, in order. */
        final List<String> writes = new ArrayList<>();

        /** The connection to hand out; none unless a test gives one. */
        IDatabaseConnection connection;

        @Override
        public IDatabaseConnection getConnection()
        {
            return connection;
        }

        @Override
        public void setDataSet(final IDataSet dataSet)
        {
            writes.add("setDataSet");
            super.setDataSet(dataSet);
        }

        @Override
        public void setSetUpOperation(final DatabaseOperation setUpOperation)
        {
            writes.add("setSetUpOperation");
            super.setSetUpOperation(setUpOperation);
        }

        @Override
        public void setTearDownOperation(final DatabaseOperation tearDownOperation)
        {
            writes.add("setTearDownOperation");
            super.setTearDownOperation(tearDownOperation);
        }

        @Override
        public void setOperationListener(final IOperationListener operationListener)
        {
            writes.add("setOperationListener");
            super.setOperationListener(operationListener);
        }

        @Override
        public void onSetup()
        {
            setUpOperationsRun.add(getSetUpOperation());
        }

        @Override
        public void onTearDown()
        {
            tearDownOperationsRun.add(getTearDownOperation());
        }
    }
}
