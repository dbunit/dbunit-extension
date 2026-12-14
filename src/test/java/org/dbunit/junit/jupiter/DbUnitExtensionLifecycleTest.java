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

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.dbunit.IOperationListener;
import org.dbunit.IDatabaseTester;
import org.dbunit.database.IDatabaseConnection;
import org.dbunit.dataset.IDataSet;
import org.dbunit.operation.DatabaseOperation;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.platform.testkit.engine.EngineTestKit;

/**
 * Lifecycle integration tests for {@link DbUnitExtension} that verify execution
 * ordering and teardown behavior under failure using {@link EngineTestKit}.
 */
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

    @Test
    void testBeforeAndAfterTestExecution_extensionRegisteredTwice_runsSetupAndTeardownOnce() {
        RegisteredTwiceSample.CALL_LOG.clear();

        EngineTestKit.engine("junit-jupiter")
                .selectors(selectClass(RegisteredTwiceSample.class))
                .execute()
                .testEvents()
                .assertStatistics(stats -> stats.started(1).succeeded(1));

        assertThat(RegisteredTwiceSample.CALL_LOG)
                .as("A test class that registers DbUnitExtension with @ExtendWith and with a"
                        + " @RegisterExtension field must run onSetup() and onTearDown() once.")
                .containsExactly("onSetup", "test", "onTearDown");
    }

    @Test
    void testBeforeTestExecution_extensionRegisteredTwiceAndOnSetupFails_onTearDownCalledOnce() {
        RegisteredTwiceFailingSetupSample.CALL_LOG.clear();

        EngineTestKit.engine("junit-jupiter")
                .selectors(selectClass(RegisteredTwiceFailingSetupSample.class))
                .execute()
                .testEvents()
                .assertStatistics(stats -> stats.started(1).failed(1));

        assertThat(RegisteredTwiceFailingSetupSample.CALL_LOG)
                .as("When onSetup() throws, the test method must not run and onTearDown() must"
                        + " run once, however many times the test class registers"
                        + " DbUnitExtension.")
                .containsExactly("onTearDown");
    }

    @Test
    void testAfterTestExecution_closeableTester_isClosedOnceAfterTheTearDown() {
        CloseableTesterSample.CALL_LOG.clear();

        EngineTestKit.engine("junit-jupiter")
                .selectors(selectClass(CloseableTesterSample.class))
                .execute()
                .testEvents()
                .assertStatistics(stats -> stats.started(1).succeeded(1));

        assertThat(CloseableTesterSample.CALL_LOG)
                .as("JUnit must close a tester that can be closed after the tear down.")
                .containsExactly("onSetup", "test", "onTearDown", "close");
    }

    @Test
    void testAfterTestExecution_closeableTesterAndExtensionRegisteredTwice_isClosedOnceAfterTheTearDown() {
        RegisteredTwiceCloseableTesterSample.CALL_LOG.clear();

        EngineTestKit.engine("junit-jupiter")
                .selectors(selectClass(RegisteredTwiceCloseableTesterSample.class))
                .execute()
                .testEvents()
                .assertStatistics(stats -> stats.started(1).succeeded(1));

        assertThat(RegisteredTwiceCloseableTesterSample.CALL_LOG)
                .as("JUnit must close a tester that can be closed once, after the one tear down,"
                        + " however many times the test class registers DbUnitExtension.")
                .containsExactly("onSetup", "test", "onTearDown", "close");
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

    /**
     * Sample test class that registers {@link DbUnitExtension} twice, with {@code @ExtendWith}
     * and with a {@code @RegisterExtension} field, so JUnit Jupiter calls two instances of it.
     */
    @ExtendWith(DbUnitExtension.class)
    static class RegisteredTwiceSample {
        static final List<String> CALL_LOG = Collections.synchronizedList(new ArrayList<>());

        @RegisterExtension
        static DbUnitExtension dbUnitExtension = new DbUnitExtension();

        IDatabaseTester databaseTester = new CallLoggingTester(CALL_LOG);

        @Test
        void testRunsOnce() {
            CALL_LOG.add("test");
        }
    }

    /**
     * Sample test class that registers {@link DbUnitExtension} twice and whose
     * {@link IDatabaseTester} fails during {@code onSetup()}.
     */
    @ExtendWith(DbUnitExtension.class)
    static class RegisteredTwiceFailingSetupSample {
        static final List<String> CALL_LOG = Collections.synchronizedList(new ArrayList<>());

        @RegisterExtension
        static DbUnitExtension dbUnitExtension = new DbUnitExtension();

        IDatabaseTester databaseTester = new CallLoggingTester(CALL_LOG, true);

        @Test
        void testThatNeverRuns() {
            CALL_LOG.add("test");
            fail("test method must not run when onSetup() throws");
        }
    }

    /**
     * Sample test class whose {@link IDatabaseTester} can be closed.
     */
    @ExtendWith(DbUnitExtension.class)
    static class CloseableTesterSample {
        static final List<String> CALL_LOG = Collections.synchronizedList(new ArrayList<>());

        IDatabaseTester databaseTester = new CloseableCallLoggingTester(CALL_LOG);

        @Test
        void testRunsOnce() {
            CALL_LOG.add("test");
        }
    }

    /**
     * Sample test class that registers {@link DbUnitExtension} twice and whose
     * {@link IDatabaseTester} can be closed.
     */
    @ExtendWith(DbUnitExtension.class)
    static class RegisteredTwiceCloseableTesterSample {
        static final List<String> CALL_LOG = Collections.synchronizedList(new ArrayList<>());

        @RegisterExtension
        static DbUnitExtension dbUnitExtension = new DbUnitExtension();

        IDatabaseTester databaseTester = new CloseableCallLoggingTester(CALL_LOG);

        @Test
        void testRunsOnce() {
            CALL_LOG.add("test");
        }
    }

    /**
     * A tester that JUnit closes with the store that holds it. It implements the deprecated
     * {@code CloseableResource}, because JUnit 5.7, the oldest version that the extension
     * supports, does not close an {@link AutoCloseable}.
     */
    @SuppressWarnings("deprecation")
    private static class CloseableCallLoggingTester extends CallLoggingTester
            implements ExtensionContext.Store.CloseableResource {
        private final List<String> callLog;

        CloseableCallLoggingTester(final List<String> callLog) {
            super(callLog);
            this.callLog = callLog;
        }

        @Override
        public void close() {
            callLog.add("close");
        }
    }

    private static class CallLoggingTester implements IDatabaseTester {
        private final List<String> callLog;
        private final boolean failOnSetup;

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
