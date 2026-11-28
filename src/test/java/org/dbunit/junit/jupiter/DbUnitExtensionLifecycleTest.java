/*
 *
 * The DbUnit Database Testing Framework
 * Copyright (C)2002-2025, DbUnit.org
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
import static org.assertj.core.api.Assertions.fail;
import static org.junit.platform.engine.discovery.DiscoverySelectors.selectClass;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.sql.Connection;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.dbunit.IOperationListener;
import org.dbunit.IDatabaseTester;
import org.dbunit.database.DatabaseConfig;
import org.dbunit.database.rowcount.ClearRowCountCheckSystemProperties;
import org.dbunit.database.rowcount.RowCountCheckConfiguration;
import org.dbunit.database.IDatabaseConnection;
import org.dbunit.dataset.DefaultDataSet;
import org.dbunit.dataset.IDataSet;
import org.dbunit.operation.DatabaseOperation;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.BeforeTestExecutionCallback;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.platform.engine.TestExecutionResult;
import org.junit.platform.testkit.engine.EngineExecutionResults;
import org.junit.platform.testkit.engine.EngineTestKit;

/**
 * Lifecycle integration tests for {@link DbUnitExtension} that verify execution
 * ordering and teardown behavior under failure using {@link EngineTestKit}.
 */
@ClearRowCountCheckSystemProperties
class DbUnitExtensionLifecycleTest {

    @Test
    void testBeforeAndAfterTestExecution_testMethodSucceeds_callbacksRunInOrder() {
        EngineTestKit.engine("junit-jupiter")
                .selectors(selectClass(LifecycleOrderSample.class))
                .execute()
                .testEvents()
                .assertStatistics(stats -> stats.started(1).succeeded(1));
    }

    @Test
    void testAfterTestExecution_testMethodFails_onTearDownCalled() {
        FailingTestSample.CALL_LOG.clear();

        EngineTestKit.engine("junit-jupiter")
                .selectors(selectClass(FailingTestSample.class))
                .execute()
                .testEvents()
                .assertStatistics(stats -> stats.started(1).failed(1));

        assertThat(FailingTestSample.CALL_LOG)
                .as("onTearDown() must be called even when the test method fails.")
                .contains("onTearDown");
    }

    @Test
    void testBeforeTestExecution_onSetupFails_onTearDownCalledAndTestMethodSkipped() {
        FailingSetupSample.CALL_LOG.clear();

        EngineTestKit.engine("junit-jupiter")
                .selectors(selectClass(FailingSetupSample.class))
                .execute()
                .testEvents()
                .assertStatistics(stats -> stats.started(1).failed(1));

        assertThat(FailingSetupSample.CALL_LOG)
                .as("The test method must not run and onTearDown() must still be called"
                        + " when onSetup() throws.")
                .containsExactly("onTearDown");
    }

    /**
     * Sample test class with a known-good lifecycle that verifies call ordering.
     * Assertions inside verify that onSetup runs after @BeforeEach and onTearDown
     * runs before @AfterEach; a failure here surfaces as a test failure in
     * the outer EngineTestKit assertion.
     */
    @ExtendWith(DbUnitExtension.class)
    static class LifecycleOrderSample {
        private final List<String> callLog = new ArrayList<>();
        IDatabaseTester databaseTester = new CallLoggingTester(callLog);

        @BeforeEach
        void beforeEach() {
            callLog.add("beforeEach");
        }

        @AfterEach
        void afterEach() {
            assertThat(callLog)
                    .as("Execution order must be: beforeEach, onSetup, test, onTearDown.")
                    .containsExactly("beforeEach", "onSetup", "test", "onTearDown");
        }

        @Test
        void testOrderVerification() {
            assertThat(callLog)
                    .as("onSetup() must run after @BeforeEach and before the test method.")
                    .containsExactly("beforeEach", "onSetup");
            callLog.add("test");
        }
    }

    @Test
    void testBeforeAndAfterTestExecution_testerWithCustomListener_listenerWrappedForTheTestAndPutBack() {
        final CallLoggingTester tester = new CallLoggingTester(new ArrayList<>());
        final IOperationListener original = IOperationListener.NO_OP_OPERATION_LISTENER;
        tester.setOperationListener(original);
        CustomListenerSample.tester = tester;
        tester.setOperationListenerCalls = 0;

        EngineTestKit.engine("junit-jupiter")
                .selectors(selectClass(CustomListenerSample.class))
                .execute()
                .testEvents()
                .assertStatistics(stats -> stats.started(1).succeeded(1));

        assertThat(tester.setOperationListenerCalls)
                .as("The tester's IOperationListener is wrapped for the test, and put back,"
                        + " nothing more.")
                .isEqualTo(2);
        assertThat(tester.getOperationListener())
                .as("The tester's original listener must be the one it carries after the test.")
                .isSameAs(original);
    }

    @Test
    void testAfterTestExecution_onTearDownFailsAfterPassingTest_reportsTheTeardownFailure() {
        final EngineExecutionResults results = EngineTestKit.engine("junit-jupiter")
                .selectors(selectClass(FailingTearDownSample.class)).execute();

        results.testEvents().assertStatistics(stats -> stats.started(1).failed(1));
        final Throwable reported = results.testEvents().failed().stream().findFirst()
                .flatMap(event -> event.getRequiredPayload(TestExecutionResult.class)
                        .getThrowable())
                .orElseThrow(() -> new AssertionError("Expected a reported throwable."));
        assertThat(reported)
                .as("A teardown that fails after a passing test fails the test with its own"
                        + " failure.")
                .hasMessage("intentional teardown failure");
    }

    @Test
    void testAfterTestExecution_anotherExtensionsBeforeTestExecutionFails_tearsDownAndReleasesTheConnection()
            throws Exception {
        final IDatabaseConnection connection = mock(IDatabaseConnection.class);
        final Connection jdbcConnection = mock(Connection.class);
        when(connection.getConnection()).thenReturn(jdbcConnection);
        final DatabaseConfig config = new DatabaseConfig();
        config.setFeature(DatabaseConfig.FEATURE_ROW_COUNT_CHECK, true);
        when(connection.getConfig()).thenReturn(config);
        when(connection.createDataSet()).thenReturn(new DefaultDataSet());
        final ConnectedFailingTearDownTester tester = new ConnectedFailingTearDownTester(connection);
        FailingBeforeTestExecutionSample.tester = tester;
        System.setProperty(RowCountCheckConfiguration.DBUNIT_ROW_COUNT_CHECK, "true");

        EngineTestKit.engine("junit-jupiter")
                .selectors(selectClass(FailingBeforeTestExecutionSample.class)).execute()
                .testEvents().assertStatistics(stats -> stats.started(1).failed(1));

        assertThat(tester.callLog)
                .as("JUnit runs afterTestExecution() of dbUnit's extension, so the tester is torn"
                        + " down, after the other extension's beforeTestExecution() failed.")
                .contains("onTearDown");
        verify(connection, atLeastOnce())
                .close();
    }

    /**
     * Sample test class whose single test intentionally fails, used to verify
     * that onTearDown is still called when the test method throws.
     */
    @ExtendWith(DbUnitExtension.class)
    static class FailingTestSample {
        static final List<String> CALL_LOG = Collections.synchronizedList(new ArrayList<>());
        IDatabaseTester databaseTester = new CallLoggingTester(CALL_LOG);

        @Test
        void testThatFails() {
            CALL_LOG.add("test");
            fail("intentional failure to verify onTearDown still runs");
        }
    }

    /**
     * Sample test class whose {@link IDatabaseTester} fails during {@code onSetup()}, used to
     * verify that {@code onTearDown()} still runs and the test method itself never executes.
     */
    @ExtendWith(DbUnitExtension.class)
    static class FailingSetupSample {
        static final List<String> CALL_LOG = Collections.synchronizedList(new ArrayList<>());
        IDatabaseTester databaseTester = new CallLoggingTester(CALL_LOG, true);

        @Test
        void testThatNeverRuns() {
            CALL_LOG.add("test");
            fail("test method must not run when onSetup() throws");
        }
    }

    @ExtendWith(DbUnitExtension.class)
    static class CustomListenerSample {
        static CallLoggingTester tester;

        IDatabaseTester databaseTester = tester;

        @Test
        void testPutsTheListenerBack() {
            // the assertion is in the outer test method, against tester.setOperationListenerCalls
        }
    }

    @ExtendWith(DbUnitExtension.class)
    static class FailingTearDownSample {
        IDatabaseTester databaseTester = new FailingTearDownTester();

        @Test
        void testThatPasses() {
        }
    }

    @ExtendWith({DbUnitExtension.class, FailingBeforeTestExecution.class})
    static class FailingBeforeTestExecutionSample {
        static ConnectedFailingTearDownTester tester;

        IDatabaseTester databaseTester = tester;

        @Test
        void testThatNeverRuns() {
            fail("test method must not run when a beforeTestExecution() fails");
        }
    }

    static class FailingBeforeTestExecution implements BeforeTestExecutionCallback {
        @Override
        public void beforeTestExecution(final ExtensionContext context) {
            throw new IllegalStateException("another extension fails");
        }
    }

    private static class FailingTearDownTester extends CallLoggingTester {
        FailingTearDownTester() {
            super(new ArrayList<>());
        }

        @Override
        public void onTearDown() throws Exception {
            throw new Exception("intentional teardown failure");
        }
    }

    /** Hands out one connection that a mock reports, and records its teardown. */
    private static class ConnectedFailingTearDownTester extends CallLoggingTester {
        private final List<String> callLog;
        private final IDatabaseConnection connection;

        ConnectedFailingTearDownTester(final IDatabaseConnection connection) {
            this(connection, new ArrayList<>());
        }

        private ConnectedFailingTearDownTester(final IDatabaseConnection connection,
                final List<String> callLog) {
            super(callLog);
            this.callLog = callLog;
            this.connection = connection;
        }

        @Override
        public IDatabaseConnection getConnection() {
            return connection;
        }
    }

    private static class CallLoggingTester implements IDatabaseTester {
        private final List<String> callLog;
        private final boolean failOnSetup;
        IOperationListener operationListener;
        int setOperationListenerCalls;

        CallLoggingTester(final List<String> callLog) {
            this(callLog, false);
        }

        CallLoggingTester(final List<String> callLog, final boolean failOnSetup) {
            this.callLog = callLog;
            this.failOnSetup = failOnSetup;
        }

        @Override
        public void onSetup() throws Exception {
            if (failOnSetup) {
                throw new Exception("intentional setup failure to verify onTearDown still runs");
            }
            callLog.add("onSetup");
        }

        @Override
        public void onTearDown() throws Exception {
            callLog.add("onTearDown");
        }

        @Override
        public IDatabaseConnection getConnection() throws Exception {
            return null;
        }

        @Override
        public IDataSet getDataSet() {
            return null;
        }

        @Override
        public void setDataSet(final IDataSet dataSet) {
        }

        @Override
        public DatabaseOperation getSetUpOperation() {
            return null;
        }

        @Override
        public DatabaseOperation getTearDownOperation() {
            return null;
        }

        @Override
        public void setSetUpOperation(final DatabaseOperation setUpOperation) {
        }

        @Override
        public void setTearDownOperation(final DatabaseOperation tearDownOperation) {
        }

        @Override
        public void setOperationListener(final IOperationListener operationListener) {
            setOperationListenerCalls++;
            this.operationListener = operationListener;
        }

        @Override
        public IOperationListener getOperationListener() {
            return operationListener;
        }

        @Override
        @Deprecated
        public void closeConnection(final IDatabaseConnection connection) throws Exception {
        }

        @Override
        @Deprecated
        public void setSchema(final String schema) {
        }
    }
}
