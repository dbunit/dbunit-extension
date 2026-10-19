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
package org.dbunit.annotation.runtime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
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
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Deque;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

import org.dbunit.AbstractDatabaseTester;
import org.dbunit.DatabaseUnitRuntimeException;
import org.dbunit.ConnectionPreservingOperationListener;
import org.dbunit.DefaultDatabaseTester;
import org.dbunit.DefaultOperationListener;
import org.dbunit.DefaultPrepAndExpectedTestCase;
import org.dbunit.IDatabaseTester;
import org.dbunit.IOperationListener;
import org.dbunit.JdbcDatabaseTester;
import org.dbunit.PrepAndExpectedTestCase;
import org.dbunit.PrepAndExpectedTestData;
import org.dbunit.VerifyTableDefinition;
import org.dbunit.annotation.DbUnitConfig;
import org.dbunit.annotation.DbUnitExpected;
import org.dbunit.annotation.DbUnitPrep;
import org.dbunit.annotation.DbUnitProperty;
import org.dbunit.annotation.DbUnitRowCountCheck;
import org.dbunit.annotation.DbUnitSetup;
import org.dbunit.annotation.DbUnitTearDown;
import org.dbunit.annotation.DbUnitTestCase;
import org.dbunit.assertion.DefaultFailureHandler;
import org.dbunit.assertion.DiffCollectingFailureHandler;
import org.dbunit.assertion.FailureHandler;
import org.dbunit.database.CachingConnectionProvider;
import org.dbunit.database.DatabaseConfig;
import org.dbunit.database.IDatabaseConnection;
import org.dbunit.database.InMemoryDatabaseConnection;
import org.dbunit.database.connection.LeftOpenConnectionWarning;
import org.dbunit.database.rowcount.ClearRowCountCheckSystemProperties;
import org.dbunit.database.rowcount.RowCountCheck;
import org.dbunit.database.rowcount.RowCountCheckConfiguration;
import org.dbunit.database.rowcount.UnexpectedRowCountException;
import org.dbunit.dataset.Column;
import org.dbunit.dataset.DefaultDataSet;
import org.dbunit.dataset.DefaultTable;
import org.dbunit.dataset.IDataSet;
import org.dbunit.dataset.datatype.DataType;
import org.dbunit.operation.DatabaseOperation;
import org.dbunit.operation.DbUnitOperation;
import org.dbunit.util.fileloader.DataFileLoader;
import org.dbunit.util.fileloader.FlatXmlDataFileLoader;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.LoggerFactory;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

@ExtendWith(MockitoExtension.class)
@ClearRowCountCheckSystemProperties
class AnnotatedTestExecutorTest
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
        RecordingPrepAndExpectedTestCase.instance = null;
        RecordingPrepAndExpectedTestCase.lastTester = null;
        RecordingPrepAndExpectedTestCase.lastCloseConnectionAfterTest = false;
        RecordingPrepAndExpectedTestCase.throwFromConstructor = false;
    }

    // ---- setup/teardown path: setup ----

    @Test
    void testBeforeTest_setupTeardownPathWithPrepFiles_setsDataSetAndOperationThenOnSetup()
            throws Exception
    {
        stubDisabledConnection();
        final DbUnitPrep prep = WithPrep.class.getAnnotation(DbUnitPrep.class);
        final AnnotatedTestConfiguration configuration =
                AnnotatedTestConfiguration.from(WithPrep.class, null, prep, null, null, null,
                        null);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, null);

        executor.beforeTest();

        verify(tester).setDataSet(any(IDataSet.class));
        verify(tester).setSetUpOperation(DatabaseOperation.CLEAN_INSERT);
        verify(tester).onSetup();
    }

    @Test
    void testBeforeTest_multiplePrepFilesAndCaseSensitiveTableNames_doesNotMergeDifferentlyCasedTables()
            throws Exception
    {
        when(tester.getConnection()).thenReturn(connection);
        final DatabaseConfig databaseConfig = new DatabaseConfig();
        databaseConfig.setFeature(DatabaseConfig.FEATURE_CASE_SENSITIVE_TABLE_NAMES, true);
        when(connection.getConfig()).thenReturn(databaseConfig);
        stubOpenJdbcConnection();
        final DbUnitPrep prep =
                WithTwoDifferentlyCasedPrepFiles.class.getAnnotation(DbUnitPrep.class);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(WithTwoDifferentlyCasedPrepFiles.class, null, prep, null, null, null,
                        null);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, null);

        executor.beforeTest();

        final ArgumentCaptor<IDataSet> captor = ArgumentCaptor.forClass(IDataSet.class);
        verify(tester).setDataSet(captor.capture());
        assertThat(captor.getValue().getTableNames())
                .as("Combining multiple @DbUnitPrep files must honor the connection's"
                        + " FEATURE_CASE_SENSITIVE_TABLE_NAMES, the same feature"
                        + " DefaultPrepAndExpectedTestCase resolves for its own multi-file"
                        + " combining, instead of always combining case-insensitively and"
                        + " silently merging 'ACCOUNT' and 'account' into one table.")
                .containsExactlyInAnyOrder("ACCOUNT", "account");
    }

    @Test
    void testBeforeTest_multiplePrepFilesAndTesterConnectionNull_combinesCaseInsensitively()
            throws Exception
    {
        // A tester with no connection to ask (e.g. a test double) cannot report
        // FEATURE_CASE_SENSITIVE_TABLE_NAMES, so multi-file combining falls back to
        // case-insensitive - 'ACCOUNT' and 'account' merge into one table - without an NPE.
        when(tester.getConnection()).thenReturn(null);
        final DbUnitPrep prep =
                WithTwoDifferentlyCasedPrepFiles.class.getAnnotation(DbUnitPrep.class);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(WithTwoDifferentlyCasedPrepFiles.class, null, prep, null, null, null,
                        null);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, null);

        executor.beforeTest();

        final ArgumentCaptor<IDataSet> captor = ArgumentCaptor.forClass(IDataSet.class);
        verify(tester).setDataSet(captor.capture());
        assertThat(captor.getValue().getTableNames())
                .as("With no connection to read the feature from, the two files combine"
                        + " case-insensitively into one table.")
                .hasSize(1);
    }

    @Test
    void testAfterTest_setupTeardownPathBeforeTestNeverRan_doesNotThrow() throws Exception
    {
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(AnnotatedTestExecutorTest.class, null, null, null, null, null, null);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, null);

        assertThatCode(() -> executor.afterTest(true))
                .as("afterTest() with no preceding beforeTest() - so no tester-state snapshot"
                        + " was taken - must be a no-op, not an NPE restoring a null snapshot.")
                .doesNotThrowAnyException();
        verify(tester, never()).onTearDown();
    }

    @Test
    void testBeforeTest_prepDeclaredWithoutSetupAndTesterPresetToRefresh_appliesCleanInsertThenRestoresIt()
            throws Exception
    {
        // @DbUnitPrep alone means CLEAN_INSERT, so it replaces a different operation the tester
        // already carried, for the duration of the test only. A caller who wants to keep that
        // operation declares @DbUnitSetup alongside it.
        final RecordingAbstractDatabaseTester presetTester = new RecordingAbstractDatabaseTester();
        presetTester.setSetUpOperation(DatabaseOperation.REFRESH);
        final DbUnitPrep prep = WithPrep.class.getAnnotation(DbUnitPrep.class);
        final AnnotatedTestExecutor executor = new AnnotatedTestExecutor(
                AnnotatedTestConfiguration.from(WithPrep.class, null, prep, null, null, null,
                        null),
                presetTester, null);

        executor.beforeTest();

        assertThat(presetTester.setUpOperationsRun)
                .as("@DbUnitPrep without @DbUnitSetup runs the default CLEAN_INSERT, not the"
                        + " operation the tester was preset to.")
                .containsExactly(DatabaseOperation.CLEAN_INSERT);

        executor.afterTest(false);

        assertThat(presetTester.getSetUpOperation())
                .as("The tester's own operation is restored once the test is over.")
                .isEqualTo(DatabaseOperation.REFRESH);
    }

    @Test
    void testBeforeTest_setupTeardownPathNoPrepFiles_onlyCallsOnSetup() throws Exception
    {
        stubDisabledConnection();
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(AnnotatedTestExecutorTest.class, null, null, null, null, null, null);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, null);

        executor.beforeTest();

        verify(tester, never()).setDataSet(any());
        verify(tester, never()).setSetUpOperation(any());
        verify(tester).onSetup();
    }

    // ---- setup/teardown path: teardown ----

    @Test
    void testAfterTest_tearDownDeclared_setsOperationThenOnTearDown() throws Exception
    {
        final DbUnitTearDown tearDown =
                WithTearDown.class.getAnnotation(DbUnitTearDown.class);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(WithTearDown.class, null, null, null, null, tearDown, null);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, null);

        executor.beforeTest();
        executor.afterTest(false);

        verify(tester).setTearDownOperation(DatabaseOperation.DELETE_ALL);
        verify(tester).onTearDown();
    }

    @Test
    void testAfterTest_tearDownNotDeclared_runsWithAndRestoresTheBeforeEachSetTeardownOperation()
            throws Exception
    {
        // A @DbUnitTearDown-less method must run onTearDown() with the operation a @BeforeEach
        // method set (not a forced NONE - issue 945), then restore it so a shared tester is
        // left exactly as it was found.
        final RecordingAbstractDatabaseTester sharedTester = new RecordingAbstractDatabaseTester();
        sharedTester.setTearDownOperation(DatabaseOperation.DELETE_ALL);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(AnnotatedTestExecutorTest.class, null, null, null, null, null, null);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, sharedTester, null);

        executor.beforeTest();
        executor.afterTest(false);

        assertThat(sharedTester.tearDownOperationsRun)
                .as("onTearDown() runs with the @BeforeEach-set DELETE_ALL, not a forced NONE.")
                .containsExactly(DatabaseOperation.DELETE_ALL);
        assertThat(sharedTester.getTearDownOperation())
                .as("The tester is left with the operation it came in with.")
                .isEqualTo(DatabaseOperation.DELETE_ALL);
    }

    @Test
    void testAfterTest_setupTeardownPathOnTearDownThrowsAndRestoreAlsoThrows_reportsTearDownWithRestoreSuppressed()
            throws Exception
    {
        stubDisabledConnection();
        final IDataSet incoming = mock(IDataSet.class);
        when(tester.getDataSet()).thenReturn(incoming);
        final RuntimeException tearDownFailure = new RuntimeException("onTearDown failed");
        doThrow(tearDownFailure).when(tester).onTearDown();
        final RuntimeException restoreFailure = new RuntimeException("restore failed");
        doThrow(restoreFailure).when(tester).setDataSet(incoming);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(AnnotatedTestExecutorTest.class, null, null, null, null, null, null);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, null);
        executor.beforeTest();

        final Throwable thrown = catchThrowable(() -> executor.afterTest(false));

        assertThat(thrown)
                .as("The onTearDown() failure is the primary; a failure restoring the tester's"
                        + " incoming state must not replace it.")
                .isSameAs(tearDownFailure);
        assertThat(thrown.getSuppressed())
                .as("The restore failure is still visible, attached as suppressed.")
                .contains(restoreFailure);
    }

    @Test
    void testAfterTest_expectedPathPostTestThrowsAndRestoreAlsoThrows_reportsPostTestWithRestoreSuppressed()
            throws Exception
    {
        final IDataSet incoming = mock(IDataSet.class);
        when(tester.getDataSet()).thenReturn(incoming);
        final RuntimeException restoreFailure = new RuntimeException("restore failed");
        doThrow(restoreFailure).when(tester).setDataSet(incoming);
        final DbUnitExpected expected = WithExpected.class.getAnnotation(DbUnitExpected.class);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(WithExpected.class, null, null, null, expected, null, null);
        final PrepAndExpectedTestCase injected = mock(PrepAndExpectedTestCase.class);
        final RuntimeException postTestFailure = new RuntimeException("postTest failed");
        doThrow(postTestFailure).when(injected).postTest(true);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, injected);
        executor.beforeTest();

        final Throwable thrown = catchThrowable(() -> executor.afterTest(false));

        assertThat(thrown)
                .as("The postTest() failure is the primary on the prep/expected path too.")
                .isSameAs(postTestFailure);
        assertThat(thrown.getSuppressed())
                .as("The restore failure is attached as suppressed.")
                .contains(restoreFailure);
    }

    @Test
    void testAfterTest_sharedTesterAcrossMethods_aPrepExpectedMethodsOperationsDoNotBleedOntoABareMethod()
            throws Exception
    {
        // A prep/expected method and a bare setup/teardown method share one tester. The
        // prep/expected method declares both operations; without restoring them, the bare
        // method that follows would inherit the prep/expected method's NONE / NONE instead of
        // the tester's own baseline. E5 makes the prep/expected path restore too.
        final RecordingAbstractDatabaseTester sharedTester = new RecordingAbstractDatabaseTester();
        sharedTester.setSetUpOperation(DatabaseOperation.REFRESH);
        sharedTester.setTearDownOperation(DatabaseOperation.DELETE_ALL);
        final DbUnitSetup setup = WithSetupNoPrep.class.getAnnotation(DbUnitSetup.class);
        final DbUnitExpected expected = WithExpected.class.getAnnotation(DbUnitExpected.class);
        final DbUnitTearDown tearDown = WithBareTearDown.class.getAnnotation(DbUnitTearDown.class);
        final DefaultPrepAndExpectedTestCase injectedTestCase =
                mock(DefaultPrepAndExpectedTestCase.class);

        final AnnotatedTestExecutor prepExpectedMethod = new AnnotatedTestExecutor(
                AnnotatedTestConfiguration.from(WithExpected.class, null, null, setup, expected,
                        tearDown, null),
                sharedTester, injectedTestCase);
        prepExpectedMethod.beforeTest();

        assertThat(sharedTester.getSetUpOperation())
                .as("The prep/expected method's declared NONE is the setup operation while it"
                        + " runs.")
                .isEqualTo(DatabaseOperation.NONE);
        assertThat(sharedTester.getTearDownOperation())
                .as("The prep/expected method's declared NONE is the teardown operation while it"
                        + " runs.")
                .isEqualTo(DatabaseOperation.NONE);

        prepExpectedMethod.afterTest(false);

        assertThat(sharedTester.getSetUpOperation())
                .as("The prep/expected method's declared setup operation is undone after it.")
                .isEqualTo(DatabaseOperation.REFRESH);
        assertThat(sharedTester.getTearDownOperation())
                .as("The prep/expected method's declared teardown operation is undone after it.")
                .isEqualTo(DatabaseOperation.DELETE_ALL);

        final AnnotatedTestExecutor bareMethod = new AnnotatedTestExecutor(
                AnnotatedTestConfiguration.from(AnnotatedTestExecutorTest.class, null, null,
                        null, null, null, null),
                sharedTester, null);
        bareMethod.beforeTest();
        bareMethod.afterTest(false);

        assertThat(sharedTester.tearDownOperationsRun)
                .as("The bare method ran the tester's own DELETE_ALL baseline, not the"
                        + " prep/expected method's leftover NONE.")
                .containsExactly(DatabaseOperation.DELETE_ALL);
    }

    // ---- prep/expected path: operations are applied only when declared ----

    @Test
    void testBeforeTest_expectedPathNothingDeclared_keepsTheTestersOwnOperations()
            throws Exception
    {
        // A @BeforeEach method may set operations DbUnitOperation cannot express, such as a
        // CompositeOperation or a TransactionOperation; with no annotation declaring one,
        // the prep/expected path must run the tester with them.
        final RecordingAbstractDatabaseTester ownTester = new RecordingAbstractDatabaseTester();
        ownTester.setSetUpOperation(DatabaseOperation.REFRESH);
        ownTester.setTearDownOperation(DatabaseOperation.DELETE_ALL);
        final DbUnitExpected expected = WithExpected.class.getAnnotation(DbUnitExpected.class);
        final AnnotatedTestExecutor executor = new AnnotatedTestExecutor(
                AnnotatedTestConfiguration.from(WithExpected.class, null, null, null, expected,
                        null, null),
                ownTester, mock(DefaultPrepAndExpectedTestCase.class));

        executor.beforeTest();

        assertThat(ownTester.getSetUpOperation())
                .as("With no @DbUnitPrep and no @DbUnitSetup, the setup operation the tester"
                        + " already has must stay.")
                .isEqualTo(DatabaseOperation.REFRESH);
        assertThat(ownTester.getTearDownOperation())
                .as("With no @DbUnitTearDown, the teardown operation the tester already has,"
                        + " such as one a @BeforeEach method set, must stay.")
                .isEqualTo(DatabaseOperation.DELETE_ALL);
    }

    @Test
    void testBeforeTest_expectedPathSetupDeclared_replacesOnlyTheSetupOperation()
            throws Exception
    {
        final RecordingAbstractDatabaseTester ownTester = new RecordingAbstractDatabaseTester();
        ownTester.setSetUpOperation(DatabaseOperation.REFRESH);
        ownTester.setTearDownOperation(DatabaseOperation.DELETE_ALL);
        final DbUnitSetup setup = WithSetupNoPrep.class.getAnnotation(DbUnitSetup.class);
        final DbUnitExpected expected = WithExpected.class.getAnnotation(DbUnitExpected.class);
        final AnnotatedTestExecutor executor = new AnnotatedTestExecutor(
                AnnotatedTestConfiguration.from(WithExpected.class, null, null, setup, expected,
                        null, null),
                ownTester, mock(DefaultPrepAndExpectedTestCase.class));

        executor.beforeTest();

        assertThat(ownTester.getSetUpOperation())
                .as("A declared @DbUnitSetup operation must replace the tester's own.")
                .isEqualTo(DatabaseOperation.NONE);
        assertThat(ownTester.getTearDownOperation())
                .as("The teardown operation, which no @DbUnitTearDown declared, must stay.")
                .isEqualTo(DatabaseOperation.DELETE_ALL);
    }

    @Test
    void testBeforeTest_expectedPathPrepFilesWithoutSetup_replacesTheSetupOperationWithCleanInsert()
            throws Exception
    {
        final RecordingAbstractDatabaseTester ownTester = new RecordingAbstractDatabaseTester();
        ownTester.setSetUpOperation(DatabaseOperation.REFRESH);
        ownTester.setTearDownOperation(DatabaseOperation.DELETE_ALL);
        final DbUnitPrep prep = WithPrep.class.getAnnotation(DbUnitPrep.class);
        final DbUnitExpected expected = WithExpected.class.getAnnotation(DbUnitExpected.class);
        final AnnotatedTestExecutor executor = new AnnotatedTestExecutor(
                AnnotatedTestConfiguration.from(WithExpected.class, null, prep, null, expected,
                        null, null),
                ownTester, mock(DefaultPrepAndExpectedTestCase.class));

        executor.beforeTest();

        assertThat(ownTester.getSetUpOperation())
                .as("@DbUnitPrep without @DbUnitSetup means CLEAN_INSERT on this path too, so"
                        + " it replaces the operation the tester already has.")
                .isEqualTo(DatabaseOperation.CLEAN_INSERT);
        assertThat(ownTester.getTearDownOperation())
                .as("The teardown operation, which no @DbUnitTearDown declared, must stay.")
                .isEqualTo(DatabaseOperation.DELETE_ALL);
    }

    @Test
    void testBeforeTest_expectedPathTearDownDeclared_replacesOnlyTheTearDownOperation()
            throws Exception
    {
        final RecordingAbstractDatabaseTester ownTester = new RecordingAbstractDatabaseTester();
        ownTester.setSetUpOperation(DatabaseOperation.REFRESH);
        ownTester.setTearDownOperation(DatabaseOperation.TRUNCATE_TABLE);
        final DbUnitTearDown tearDown = WithTearDown.class.getAnnotation(DbUnitTearDown.class);
        final DbUnitExpected expected = WithExpected.class.getAnnotation(DbUnitExpected.class);
        final AnnotatedTestExecutor executor = new AnnotatedTestExecutor(
                AnnotatedTestConfiguration.from(WithExpected.class, null, null, null, expected,
                        tearDown, null),
                ownTester, mock(DefaultPrepAndExpectedTestCase.class));

        executor.beforeTest();

        assertThat(ownTester.getTearDownOperation())
                .as("A declared @DbUnitTearDown operation must replace the tester's own.")
                .isEqualTo(DatabaseOperation.DELETE_ALL);
        assertThat(ownTester.getSetUpOperation())
                .as("The setup operation, which neither @DbUnitPrep nor @DbUnitSetup declared,"
                        + " must stay.")
                .isEqualTo(DatabaseOperation.REFRESH);
    }

    @Test
    void testAfterTest_sharedTesterAcrossMethods_anEarlierMethodsTearDownOperationDoesNotBleedOver()
            throws Exception
    {
        // Two methods share one tester (a static @DbUnitTester field, or @TestInstance(PER_CLASS)).
        // Method A declares @DbUnitTearDown(DELETE_ALL); method B declares none. B must run
        // onTearDown() with the tester's baseline NONE, not A's leftover DELETE_ALL.
        final RecordingAbstractDatabaseTester sharedTester = new RecordingAbstractDatabaseTester();
        final DbUnitTearDown tearDown = WithTearDown.class.getAnnotation(DbUnitTearDown.class);

        final AnnotatedTestExecutor methodA = new AnnotatedTestExecutor(
                AnnotatedTestConfiguration.from(WithTearDown.class, null, null, null, null,
                        tearDown, null),
                sharedTester, null);
        methodA.beforeTest();
        methodA.afterTest(false);

        assertThat(sharedTester.getTearDownOperation())
                .as("Method A's @DbUnitTearDown is undone after A, not left on the shared tester.")
                .isEqualTo(DatabaseOperation.NONE);

        final AnnotatedTestExecutor methodB = new AnnotatedTestExecutor(
                AnnotatedTestConfiguration.from(AnnotatedTestExecutorTest.class, null, null, null,
                        null, null, null),
                sharedTester, null);
        methodB.beforeTest();
        methodB.afterTest(false);

        assertThat(sharedTester.tearDownOperationsRun)
                .as("A ran DELETE_ALL (its own annotation); B ran NONE (the tester baseline),"
                        + " not A's leftover DELETE_ALL.")
                .containsExactly(DatabaseOperation.DELETE_ALL, DatabaseOperation.NONE);
    }

    @Test
    void testAfterTest_tearDownNonNoneWithNoPrepAndNoDataset_warnsBeforeOnTearDown()
            throws Exception
    {
        // The teardown side of warnIfNonNoneOperationHasNoDataset(): a non-NONE
        // @DbUnitTearDown operation with no @DbUnitPrep files and no dataset on the tester
        // would run against a null dataset - a built-in tester NPEs deep inside the operation
        // with no hint - so warn, naming the fixes, rather than fail silently.
        final DbUnitTearDown tearDown = WithTearDown.class.getAnnotation(DbUnitTearDown.class);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(WithTearDown.class, null, null, null, null, tearDown, null);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, null);
        executor.beforeTest();
        final Logger lifecycleLogger =
                (Logger) LoggerFactory.getLogger(SetupTeardownLifecycle.class);
        final ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        lifecycleLogger.addAppender(appender);
        try
        {
            executor.afterTest(false);

            assertThat(appender.list)
                    .filteredOn(event -> event.getLevel() == Level.WARN)
                    .as("@DbUnitTearDown(operation = DELETE_ALL) with no @DbUnitPrep and no"
                            + " dataset on the tester must warn before onTearDown() - not fail"
                            + " silently or NPE with no hint - mirroring the setup-side"
                            + " warning.")
                    .hasSize(1)
                    .allSatisfy(event -> assertThat(event.getFormattedMessage())
                            .contains("@DbUnitTearDown").contains("onTearDown()")
                            .contains("NONE"));
        } finally
        {
            lifecycleLogger.detachAppender(appender);
        }
    }

    @Test
    void testAfterTest_bareTearDownNoneWithNoDataset_doesNotWarn() throws Exception
    {
        final DbUnitTearDown tearDown =
                WithBareTearDown.class.getAnnotation(DbUnitTearDown.class);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(WithBareTearDown.class, null, null, null, null, tearDown, null);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, null);
        executor.beforeTest();
        final Logger lifecycleLogger =
                (Logger) LoggerFactory.getLogger(SetupTeardownLifecycle.class);
        final ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        lifecycleLogger.addAppender(appender);
        try
        {
            executor.afterTest(false);

            assertThat(appender.list)
                    .filteredOn(event -> event.getLevel() == Level.WARN)
                    .as("A bare @DbUnitTearDown resolves to NONE, which needs no dataset, so"
                            + " this must not warn.")
                    .isEmpty();
        } finally
        {
            lifecycleLogger.detachAppender(appender);
        }
    }

    @Test
    void testAfterTest_beforeTestThrewBeforeOnSetup_doesNotRunOnTearDown() throws Exception
    {
        // beforeTest() fails before onSetup() runs - here, resolving the row count baseline
        // connection throws. afterTest() must not then call onTearDown(): it would act on state
        // onSetup() never established (a declared teardown operation against a null dataset,
        // say) and throw a second exception masking the real failure. Mirrors afterExpectedTest()'s
        // guard on the prep/expected path.
        when(tester.getConnection()).thenThrow(new SQLException("cannot connect"));
        final DbUnitTearDown tearDown = WithTearDown.class.getAnnotation(DbUnitTearDown.class);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(WithTearDown.class, null, null, null, null, tearDown, null);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, null);

        assertThatThrownBy(executor::beforeTest).isInstanceOf(SQLException.class);
        executor.afterTest(true);

        verify(tester, never()).onTearDown();
    }

    // ---- row count check wiring (base tiers; the annotation tier is WI-04) ----

    @Test
    void testBeforeTest_rowCountCheckEnabled_capturesBaselineWithoutClosingConnection()
            throws Exception
    {
        stubEnabledConnection("ACCOUNT");
        when(connection.getRowCount("ACCOUNT")).thenReturn(5);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(AnnotatedTestExecutorTest.class, null, null, null, null, null, null);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, null);

        executor.beforeTest();

        verify(connection).createDataSet();
        verify(connection, never()).close();
        verify(tester).onSetup();
    }

    @Test
    void testBeforeTest_rowCountCheckDisabled_neverQueriesTheConnection() throws Exception
    {
        stubDisabledConnection();
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(AnnotatedTestExecutorTest.class, null, null, null, null, null, null);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, null);

        executor.beforeTest();

        verify(connection, never()).createDataSet();
    }

    @Test
    void testAfterTest_testFailed_skipsRowCountVerification() throws Exception
    {
        stubEnabledConnection("ACCOUNT");
        when(connection.getRowCount("ACCOUNT")).thenReturn(5);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(AnnotatedTestExecutorTest.class, null, null, null, null, null, null);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, null);
        executor.beforeTest();

        executor.afterTest(true);

        verify(connection, times(1)).createDataSet();
        verify(tester).onTearDown();
    }

    @Test
    void testAfterTest_testPassed_verifiesRowCountAgainstBaseline() throws Exception
    {
        stubEnabledConnection("ACCOUNT");
        when(connection.getRowCount("ACCOUNT")).thenReturn(5);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(AnnotatedTestExecutorTest.class, null, null, null, null, null, null);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, null);
        executor.beforeTest();

        executor.afterTest(false);

        verify(connection, times(2)).createDataSet();
        verify(tester, times(1)).getConnection();
        verify(tester).onTearDown();
    }

    @Test
    void testAfterTest_expectedPathPostTestThrowsError_stillClosesConnectionAndPreservesErrorType()
            throws Exception
    {
        // A comparison mismatch fails via DbComparisonFailure, an Error subclass, not an
        // Exception - catching only Exception would skip closing the connection on every
        // ordinary verification failure, the single most common way this step throws at all.
        stubOpenJdbcConnection();
        final DbUnitExpected expected = WithExpected.class.getAnnotation(DbUnitExpected.class);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(WithExpected.class, null, null, null, expected, null, null);
        final PrepAndExpectedTestCase mockTestCase = mock(PrepAndExpectedTestCase.class);
        when(mockTestCase.isCloseConnectionAfterTest()).thenReturn(true);
        when(mockTestCase.getReusableConnection()).thenReturn(connection);
        final AssertionError verificationFailure = new AssertionError("expected mismatch");
        doThrow(verificationFailure).when(mockTestCase).postTest(true);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, mockTestCase);
        // Runs configureTest() so afterTest() actually calls postTest() below, instead of
        // skipping it the way it must for a test case whose configureTest() never ran.
        executor.beforeTest();
        // Memoizes a connection the way a Connection/IDatabaseConnection parameter injection
        // would, so there is something for afterTest() to close.
        executor.getConnection();

        final Throwable thrown = catchThrowable(() -> executor.afterTest(false));

        assertThat(thrown)
                .as("An Error - e.g. a comparison mismatch via DbComparisonFailure - must"
                        + " propagate with its original type, not be swallowed or wrapped in"
                        + " an Exception.")
                .isSameAs(verificationFailure);
        verify(connection).close();
    }

    @Test
    void testAfterTest_verifyThrowsAndClosingConnectionAlsoThrows_reportsVerifyFailureWithCloseFailureSuppressed()
            throws Exception
    {
        stubEnabledConnection("ACCOUNT");
        when(connection.getRowCount("ACCOUNT")).thenReturn(5);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(AnnotatedTestExecutorTest.class, null, null, null, null, null, null);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, null);
        executor.beforeTest();
        when(connection.getRowCount("ACCOUNT")).thenReturn(6);
        final SQLException closeFailure = new SQLException("connection lost");
        when(jdbcConnection.isClosed()).thenThrow(closeFailure);

        final Throwable thrown = catchThrowable(() -> executor.afterTest(false));

        assertThat(thrown)
                .as("The row count mismatch must be reported as the primary failure, not"
                        + " silently replaced by a later failure closing the connection - a"
                        + " plain finally block would let the SQLException from"
                        + " TestScopedConnection.release() do exactly that.")
                .isInstanceOf(UnexpectedRowCountException.class);
        assertThat(thrown.getSuppressed())
                .as("The failure closing the connection must still be visible, attached as"
                        + " suppressed onto the primary failure rather than discarded.")
                .containsExactly(closeFailure);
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
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(AnnotatedTestExecutorTest.class, null, null, null, null, null, null);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, fixedConnectionTester, null);

        executor.beforeTest();

        verify(connection, never()).close();
    }

    @Test
    void testConstructor_installedListenerNotifiedAboutTheMemoizedConnection_doesNotCloseIt()
            throws Exception
    {
        // Simulates what AbstractDatabaseTester.executeOperation() triggers internally during a
        // real onSetup(), for a tester with no listener of its own - so it would otherwise
        // default to a plain, closing DefaultOperationListener - and a non-NONE setup
        // operation: without this executor's protection, the connection already memoized here
        // for the row count check / parameter injection would be closed the instant setup
        // finished, long before afterTest() ever runs.
        stubEnabledConnection("ACCOUNT");
        when(connection.getRowCount("ACCOUNT")).thenReturn(5);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(AnnotatedTestExecutorTest.class, null, null, null, null, null, null);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, null);
        final ArgumentCaptor<IOperationListener> captor =
                ArgumentCaptor.forClass(IOperationListener.class);
        verify(tester).setOperationListener(captor.capture());
        executor.beforeTest();

        captor.getValue().operationSetUpFinished(connection);

        verify(connection, never()).close();
    }

    @Test
    void testConstructor_installedListenerNotifiedAboutADifferentConnection_stillClosesIt()
            throws Exception
    {
        // Guards the fix above against becoming a blanket suppression: a tester that hands out
        // a fresh connection per call (e.g. a plain JdbcDatabaseTester) must still have that
        // connection closed normally - only this executor's own memoized connection (never
        // resolved in this test) is protected.
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(AnnotatedTestExecutorTest.class, null, null, null, null, null, null);
        new AnnotatedTestExecutor(configuration, tester, null);
        final ArgumentCaptor<IOperationListener> captor =
                ArgumentCaptor.forClass(IOperationListener.class);
        verify(tester).setOperationListener(captor.capture());
        final IDatabaseConnection otherConnection = mock(IDatabaseConnection.class);

        captor.getValue().operationSetUpFinished(otherConnection);

        verify(otherConnection).close();
    }

    @Test
    void testConstructor_installedListenerNotifiedAboutTheMemoizedConnectionViaTearDown_doesNotCloseIt()
            throws Exception
    {
        // The teardown-side twin of
        // testConstructor_installedListenerNotifiedAboutTheMemoizedConnection_doesNotCloseIt:
        // a tester's onTearDown() notifies the same listener, and it must protect this
        // executor's memoized connection there too, so afterTest()'s own close is the only one
        // that ever touches it.
        stubEnabledConnection("ACCOUNT");
        when(connection.getRowCount("ACCOUNT")).thenReturn(5);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(AnnotatedTestExecutorTest.class, null, null, null, null, null, null);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, null);
        final ArgumentCaptor<IOperationListener> captor =
                ArgumentCaptor.forClass(IOperationListener.class);
        verify(tester).setOperationListener(captor.capture());
        executor.beforeTest();

        captor.getValue().operationTearDownFinished(connection);

        verify(connection, never()).close();
    }

    @Test
    void testConstructor_installedListenerNotifiedAboutADifferentConnectionViaTearDown_stillClosesIt()
            throws Exception
    {
        // The teardown-side twin of
        // testConstructor_installedListenerNotifiedAboutADifferentConnection_stillClosesIt:
        // a tester that hands out a fresh connection per call must still have that one closed
        // on teardown - only this executor's own memoized connection (never resolved here) is
        // protected.
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(AnnotatedTestExecutorTest.class, null, null, null, null, null, null);
        new AnnotatedTestExecutor(configuration, tester, null);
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
        // ExecutorOperationListener.connectionRetrieved(), which declares no checked exception,
        // so a DatabaseUnitException/SQLException from the baseline capture there must surface
        // as an unchecked DatabaseUnitRuntimeException rather than be swallowed.
        final DatabaseConfig databaseConfig = new DatabaseConfig();
        databaseConfig.setFeature(DatabaseConfig.FEATURE_ROW_COUNT_CHECK, true);
        when(connection.getConfig()).thenReturn(databaseConfig);
        when(connection.createDataSet())
                .thenThrow(new SQLException("connection lost mid-capture"));
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(AnnotatedTestExecutorTest.class, null, null, null, null, null, null);
        new AnnotatedTestExecutor(configuration, tester, null);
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
    void testBeforeTest_testerConnectionNull_doesNotThrowAndStillRunsOnSetup() throws Exception
    {
        when(tester.getConnection()).thenReturn(null);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(AnnotatedTestExecutorTest.class, null, null, null, null, null, null);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, null);

        assertThatCode(() -> executor.beforeTest())
                .as("A tester with no connection to inspect (e.g. a test double) must be"
                        + " tolerated, not throw a NullPointerException.")
                .doesNotThrowAnyException();
        verify(tester).onSetup();
    }

    @Test
    void testAfterTest_rowCountCheckDisabled_neverAcquiresASecondConnection() throws Exception
    {
        stubDisabledConnection();
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(AnnotatedTestExecutorTest.class, null, null, null, null, null, null);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, null);
        executor.beforeTest();

        executor.afterTest(false);

        verify(tester, times(1)).getConnection();
    }

    @Test
    void testAfterTest_connectionResolved_closesItByDefault() throws Exception
    {
        stubEnabledConnection("ACCOUNT");
        when(connection.getRowCount("ACCOUNT")).thenReturn(5);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(AnnotatedTestExecutorTest.class, null, null, null, null, null, null);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, null);
        executor.beforeTest();

        executor.afterTest(false);

        verify(connection).close();
    }

    @Test
    void testAfterTest_connectionAlreadyClosed_doesNotCloseItAgain() throws Exception
    {
        // Reproduces DefaultPrepAndExpectedTestCase's own cleanupData() independently closing
        // the connection this executor's own getConnection() also memoized - e.g. for an
        // injected IDatabaseConnection/Connection parameter - before afterTest()'s finally block
        // runs. isClosed() true here stands in for that prior close, without needing a real
        // DefaultPrepAndExpectedTestCase to exercise its own connection handling. Not
        // @DbUnitRowCountCheck-related - applyRowCountCheckOverride() needs no connection of
        // its own since the DefaultPrepAndExpectedTestCase pass-through fix, so a plain
        // @DbUnitExpected test double is enough to reproduce this.
        stubOpenJdbcConnection();
        when(jdbcConnection.isClosed()).thenReturn(true);
        final DbUnitExpected expected = WithExpected.class.getAnnotation(DbUnitExpected.class);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(WithExpected.class, null, null, null, expected, null, null);
        final DefaultPrepAndExpectedTestCase injected = mock(DefaultPrepAndExpectedTestCase.class);
        when(injected.isCloseConnectionAfterTest()).thenReturn(true);
        when(injected.getReusableConnection()).thenReturn(connection);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, injected);
        executor.getConnection();
        executor.beforeTest();

        executor.afterTest(false);

        verify(connection, never()).close();
    }

    @Test
    void testAfterTest_closeConnectionAfterTestFalse_leavesConnectionOpen() throws Exception
    {
        stubEnabledConnection("ACCOUNT");
        when(connection.getRowCount("ACCOUNT")).thenReturn(5);
        final DbUnitConfig config =
                WithCloseConnectionAfterTestFalse.class.getAnnotation(DbUnitConfig.class);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(WithCloseConnectionAfterTestFalse.class, config, null, null, null, null,
                        null);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, null);
        executor.beforeTest();

        executor.afterTest(false);

        verify(connection, never()).close();
    }

    @Test
    void testReleaseIfAfterTestDidNotRun_connectionResolvedButAfterTestNeverRan_closesIt()
            throws Exception
    {
        when(tester.getConnection()).thenReturn(connection);
        stubOpenJdbcConnection();
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(AnnotatedTestExecutorTest.class, null, null, null, null, null, null);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, null);
        // Resolved the way a @BeforeEach parameter resolves it, before beforeTest() would run.
        executor.getConnection();

        executor.releaseIfAfterTestDidNotRun();

        verify(connection).close();
    }

    @Test
    void testReleaseIfAfterTestDidNotRun_afterTestAlreadyRan_doesNotCloseAgain()
            throws Exception
    {
        stubEnabledConnection("ACCOUNT");
        when(connection.getRowCount("ACCOUNT")).thenReturn(5);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(AnnotatedTestExecutorTest.class, null, null, null, null, null, null);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, null);
        executor.beforeTest();
        executor.afterTest(false);
        // A connection resolved after afterTest(), as a binding's late parameter resolution
        // could, leaves something for a second release to close, so only the guard stops it.
        executor.getConnection();

        executor.releaseIfAfterTestDidNotRun();

        verify(connection, times(1)).close();
    }

    @Test
    void testReleaseIfAfterTestDidNotRun_noConnectionEverResolved_doesNotAcquireOne()
            throws Exception
    {
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(AnnotatedTestExecutorTest.class, null, null, null, null, null, null);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, null);

        executor.releaseIfAfterTestDidNotRun();

        verify(tester, never()).getConnection();
    }

    @Test
    void testAfterTest_listenerIsNoOp_leavesConnectionOpenEvenByDefault() throws Exception
    {
        when(tester.getOperationListener())
                .thenReturn(IOperationListener.NO_OP_OPERATION_LISTENER);
        stubEnabledConnection("ACCOUNT");
        when(connection.getRowCount("ACCOUNT")).thenReturn(5);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(AnnotatedTestExecutorTest.class, null, null, null, null, null, null);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, null);
        executor.beforeTest();

        executor.afterTest(false);

        verify(connection, never()).close();
    }

    @Test
    void testAfterTest_listenerIsNoOpWrappedByPropertyListener_leavesConnectionOpen()
            throws Exception
    {
        when(tester.getOperationListener())
                .thenReturn(IOperationListener.NO_OP_OPERATION_LISTENER);
        final DbUnitConfig config = WithProperties.class.getAnnotation(DbUnitConfig.class);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(WithProperties.class, config, null, null, null, null, null);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, null);
        final ArgumentCaptor<IOperationListener> installedListener =
                ArgumentCaptor.forClass(IOperationListener.class);
        verify(tester).setOperationListener(installedListener.capture());
        when(tester.getOperationListener()).thenReturn(installedListener.getValue());
        stubEnabledConnection("ACCOUNT");
        when(connection.getRowCount("ACCOUNT")).thenReturn(5);
        executor.beforeTest();

        executor.afterTest(false);

        verify(connection, never()).close();
    }

    @Test
    void testBeforeTest_setupTeardownPathConnectionAutoCommitOff_warnsOnce() throws Exception
    {
        // Issue #965 on the setup/teardown path: this executor's prep and teardown operations
        // run through the tester with no transaction, so on an autocommit-off connection their
        // writes are never committed - the same warning DefaultPrepAndExpectedTestCase already
        // gives the prep/expected path.
        stubDisabledConnection();
        when(jdbcConnection.getAutoCommit()).thenReturn(false);
        final DbUnitSetup setup = WithSetupNoPrep.class.getAnnotation(DbUnitSetup.class);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(WithSetupNoPrep.class, null, null, setup, null, null, null);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, null);
        final Logger warningLogger = (Logger) LoggerFactory
                .getLogger("org.dbunit.database.connection.AutoCommitOffWarning");
        final ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        warningLogger.addAppender(appender);
        try
        {
            executor.beforeTest();
            executor.afterTest(false);

            assertThat(appender.list)
                    .filteredOn(event -> event.getLevel() == Level.WARN
                            && event.getFormattedMessage().contains("autocommit disabled"))
                    .as("A setup/teardown-path test whose connection has autocommit off must be"
                            + " warned exactly once.")
                    .hasSize(1);
        } finally
        {
            warningLogger.detachAppender(appender);
            appender.stop();
        }
    }

    @Test
    void testBeforeTest_classicPathConnectionAutoCommitOff_doesNotWarn() throws Exception
    {
        // The classic path resolves this executor's connection only for the read-only row
        // count check baseline - it never runs a write operation through it - so an
        // autocommit-off connection there is not a problem and must not warn.
        stubEnabledConnection("ACCOUNT");
        when(connection.getRowCount("ACCOUNT")).thenReturn(5);
        lenient().when(jdbcConnection.getAutoCommit()).thenReturn(false);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(AnnotatedTestExecutorTest.class, null, null, null, null, null, null);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, null, false);
        final Logger warningLogger = (Logger) LoggerFactory
                .getLogger("org.dbunit.database.connection.AutoCommitOffWarning");
        final ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        warningLogger.addAppender(appender);
        try
        {
            executor.beforeTest();
            executor.afterTest(false);

            assertThat(appender.list).filteredOn(event -> event.getLevel() == Level.WARN)
                    .as("The classic path never warns about autocommit off.").isEmpty();
        } finally
        {
            warningLogger.detachAppender(appender);
            appender.stop();
        }
    }

    @Test
    void testBeforeTest_setupTeardownPathCloseAfterTestFalseAndTesterOpensNewConnectionOnEachCall_warnsOnce()
            throws Exception
    {
        // The connection is left open for a real owner, but a tester that opens a new
        // connection on every call has none, so every test would leave one open.
        final JdbcDatabaseTester jdbcTester = jdbcTesterReturningTheConnection(null);
        final DbUnitConfig config = WithCloseConnectionAfterTestFalseAndSetupNoPrep.class
                .getAnnotation(DbUnitConfig.class);
        final DbUnitSetup setup = WithCloseConnectionAfterTestFalseAndSetupNoPrep.class
                .getAnnotation(DbUnitSetup.class);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration.from(
                WithCloseConnectionAfterTestFalseAndSetupNoPrep.class, config, null, setup, null,
                null, null);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, jdbcTester, null);
        final ListAppender<ILoggingEvent> appender =
                startCapturingLogOf(LeftOpenConnectionWarning.class);
        try
        {
            executor.beforeTest();
            executor.afterTest(false);

            assertThat(appender.list).filteredOn(event -> event.getLevel() == Level.WARN)
                    .as("A setup/teardown-path test that leaves its connection open with a"
                            + " tester that opens a new one on every call must be warned"
                            + " exactly once.")
                    .hasSize(1);
        } finally
        {
            stopCapturingLogOf(LeftOpenConnectionWarning.class, appender);
        }
    }

    @Test
    void testBeforeTest_setupTeardownPathCloseAfterTestDefaultAndTesterOpensNewConnectionOnEachCall_doesNotWarn()
            throws Exception
    {
        final JdbcDatabaseTester jdbcTester = jdbcTesterReturningTheConnection(null);
        final DbUnitSetup setup = WithSetupNoPrep.class.getAnnotation(DbUnitSetup.class);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(WithSetupNoPrep.class, null, null, setup, null, null, null);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, jdbcTester, null);
        final ListAppender<ILoggingEvent> appender =
                startCapturingLogOf(LeftOpenConnectionWarning.class);
        try
        {
            executor.beforeTest();
            executor.afterTest(false);

            assertThat(appender.list)
                    .as("With the default closeConnectionAfterTest the executor closes the"
                            + " connection, so nothing is left open to warn about.")
                    .isEmpty();
        } finally
        {
            stopCapturingLogOf(LeftOpenConnectionWarning.class, appender);
        }
    }

    @Test
    void testBeforeTest_setupTeardownPathCloseAfterTestFalseAndTesterReusesItsConnection_doesNotWarn()
            throws Exception
    {
        final JdbcDatabaseTester jdbcTester =
                jdbcTesterReturningTheConnection(new CachingConnectionProvider());
        final DbUnitConfig config = WithCloseConnectionAfterTestFalseAndSetupNoPrep.class
                .getAnnotation(DbUnitConfig.class);
        final DbUnitSetup setup = WithCloseConnectionAfterTestFalseAndSetupNoPrep.class
                .getAnnotation(DbUnitSetup.class);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration.from(
                WithCloseConnectionAfterTestFalseAndSetupNoPrep.class, config, null, setup, null,
                null, null);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, jdbcTester, null);
        final ListAppender<ILoggingEvent> appender =
                startCapturingLogOf(LeftOpenConnectionWarning.class);
        try
        {
            executor.beforeTest();
            executor.afterTest(false);

            assertThat(appender.list)
                    .as("A tester over a CachingConnectionProvider is the supported way to leave"
                            + " the connection open, so it must not warn.")
                    .isEmpty();
        } finally
        {
            stopCapturingLogOf(LeftOpenConnectionWarning.class, appender);
        }
    }

    @Test
    void testConnectionRetrieved_setupTeardownPathTesterRetrievesConnectionAndCloseAfterTestFalse_warnsOnce()
            throws Exception
    {
        // On this path the tester's own onSetup() usually retrieves the connection, and the
        // listener this executor installs is how it learns of it: the executor adopts that
        // connection rather than acquiring one, so this is the other place the warning is made.
        final JdbcDatabaseTester jdbcTester = jdbcTesterReturningTheConnection(null);
        final DbUnitConfig config = WithCloseConnectionAfterTestFalseAndSetupNoPrep.class
                .getAnnotation(DbUnitConfig.class);
        final DbUnitSetup setup = WithCloseConnectionAfterTestFalseAndSetupNoPrep.class
                .getAnnotation(DbUnitSetup.class);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration.from(
                WithCloseConnectionAfterTestFalseAndSetupNoPrep.class, config, null, setup, null,
                null, null);
        new AnnotatedTestExecutor(configuration, jdbcTester, null);
        final ArgumentCaptor<IOperationListener> installedListener =
                ArgumentCaptor.forClass(IOperationListener.class);
        verify(jdbcTester).setOperationListener(installedListener.capture());
        final ListAppender<ILoggingEvent> appender =
                startCapturingLogOf(LeftOpenConnectionWarning.class);
        try
        {
            installedListener.getValue().connectionRetrieved(connection);
            installedListener.getValue().connectionRetrieved(connection);

            assertThat(appender.list).filteredOn(event -> event.getLevel() == Level.WARN)
                    .as("A connection the tester retrieves on its own and the listener hands to"
                            + " this executor must be warned about too, exactly once.")
                    .hasSize(1);
        } finally
        {
            stopCapturingLogOf(LeftOpenConnectionWarning.class, appender);
        }
    }

    // ---- @DbUnitRowCountCheck precedence ----

    @Test
    void testAfterTest_rowCountCheckWithPrepAndNoTeardown_exceptionNamesTheTeardownFix()
            throws Exception
    {
        // The classic first surprise: the baseline is captured before @DbUnitPrep loads, so a
        // prep dataset that is never torn down reads as leaked rows and fails the check. The
        // exception must name the fix - @DbUnitTearDown(DELETE_ALL) or an exclude - not just
        // the per-table delta.
        stubEnabledConnection("ACCOUNT");
        when(connection.getRowCount("ACCOUNT")).thenReturn(0);
        when(tester.getTearDownOperation()).thenReturn(DatabaseOperation.NONE);
        final DbUnitPrep prep = WithPrepAndRowCountCheck.class.getAnnotation(DbUnitPrep.class);
        final DbUnitRowCountCheck rowCountCheck =
                WithPrepAndRowCountCheck.class.getAnnotation(DbUnitRowCountCheck.class);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration.from(
                WithPrepAndRowCountCheck.class, null, prep, null, null, null, rowCountCheck);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, null);
        executor.beforeTest();
        when(connection.getRowCount("ACCOUNT")).thenReturn(5);

        final Throwable thrown = catchThrowable(() -> executor.afterTest(false));

        assertThat(thrown)
                .as("The mismatch must still be an UnexpectedRowCountException, so callers"
                        + " asserting on the type keep working.")
                .isInstanceOf(UnexpectedRowCountException.class);
        assertThat(thrown.getMessage())
                .as("The message must name the teardown fix and explain the before-prep"
                        + " baseline, on top of the standard per-table detail.")
                .contains("baseline is captured before @DbUnitPrep loads")
                .contains("@DbUnitTearDown(operation = DbUnitOperation.DELETE_ALL)")
                .contains("ACCOUNT");
    }

    @Test
    void testAfterTest_rowCountCheckWithPrepButTeardownDeletes_exceptionHasNoTeardownHint()
            throws Exception
    {
        // The hint is gated on the teardown operation that actually ran being NONE: with
        // DELETE_ALL declared, an unrelated count mismatch must not be misattributed to
        // un-torn-down prep.
        stubEnabledConnection("ACCOUNT");
        when(connection.getRowCount("ACCOUNT")).thenReturn(0);
        when(tester.getTearDownOperation()).thenReturn(DatabaseOperation.DELETE_ALL);
        final DbUnitPrep prep = WithPrepAndRowCountCheck.class.getAnnotation(DbUnitPrep.class);
        final DbUnitRowCountCheck rowCountCheck =
                WithPrepAndRowCountCheck.class.getAnnotation(DbUnitRowCountCheck.class);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration.from(
                WithPrepAndRowCountCheck.class, null, prep, null, null, null, rowCountCheck);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, null);
        executor.beforeTest();
        when(connection.getRowCount("ACCOUNT")).thenReturn(5);

        final Throwable thrown = catchThrowable(() -> executor.afterTest(false));

        assertThat(thrown).isInstanceOf(UnexpectedRowCountException.class);
        assertThat(thrown.getMessage())
                .as("No teardown hint when a non-NONE teardown operation ran.")
                .doesNotContain("@DbUnitTearDown(operation = DbUnitOperation.DELETE_ALL)");
    }

    @Test
    void testBeforeTest_systemPropertyFalseAndAnnotationPresent_disablesCheck()
            throws Exception
    {
        System.setProperty(RowCountCheckConfiguration.DBUNIT_ROW_COUNT_CHECK, "false");
        stubDisabledConnection();
        final DbUnitRowCountCheck rowCountCheck =
                WithBareRowCountCheck.class.getAnnotation(DbUnitRowCountCheck.class);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration.from(
                AnnotatedTestExecutorTest.class, null, null, null, null, null, rowCountCheck);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, null);

        executor.beforeTest();

        verify(connection, never()).createDataSet();
    }

    @Test
    void testBeforeTest_systemPropertyTrueAndNoAnnotation_enablesCheck() throws Exception
    {
        System.setProperty(RowCountCheckConfiguration.DBUNIT_ROW_COUNT_CHECK, "true");
        stubConnection(false, "ACCOUNT");
        when(connection.getRowCount("ACCOUNT")).thenReturn(5);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(AnnotatedTestExecutorTest.class, null, null, null, null, null, null);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, null);

        executor.beforeTest();

        verify(connection).createDataSet();
    }

    @Test
    void testBeforeTest_systemPropertyWithUnrecognizedValueAnnotationDriven_failsNamingTheProperty()
            throws Exception
    {
        System.setProperty(RowCountCheckConfiguration.DBUNIT_ROW_COUNT_CHECK, "yes");
        stubDisabledConnection();
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(AnnotatedTestExecutorTest.class, null, null, null, null, null, null);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, null);

        assertThatThrownBy(executor::beforeTest)
                .as("A value that would turn the check off for the whole run fails the test, so a"
                        + " CI run meant to turn the check on cannot pass without counting a"
                        + " table.")
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("dbunit.rowCountCheck")
                .hasMessageContaining("'yes'");
    }

    @Test
    void testBeforeTest_systemPropertyWithUnrecognizedValueClassic_failsNamingTheProperty()
            throws Exception
    {
        System.setProperty(RowCountCheckConfiguration.DBUNIT_ROW_COUNT_CHECK, "yes");
        stubDisabledConnection();
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(AnnotatedTestExecutorTest.class, null, null, null, null, null, null);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, null, false);

        assertThatThrownBy(executor::beforeTest)
                .as("The 3.5.0 lifecycle takes the baseline of the check too, so it rejects the"
                        + " value as the annotation-driven one does.")
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("dbunit.rowCountCheck")
                .hasMessageContaining("'yes'");
    }

    @Test
    void testBeforeTest_systemPropertyTrueAndAnnotationDisabled_leavesCheckDisabled()
            throws Exception
    {
        // A CI run forces the check on; a method that legitimately leaves rows behind opts out
        // with @DbUnitRowCountCheck(enabled = false), which must stay an opt-out there.
        System.setProperty(RowCountCheckConfiguration.DBUNIT_ROW_COUNT_CHECK, "true");
        stubDisabledConnection();
        final DbUnitRowCountCheck rowCountCheck =
                WithDisabledRowCountCheck.class.getAnnotation(DbUnitRowCountCheck.class);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration.from(
                AnnotatedTestExecutorTest.class, null, null, null, null, null, rowCountCheck);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, null);

        executor.beforeTest();

        verify(connection, never()).createDataSet();
    }

    @Test
    void testBeforeTest_excludeSystemPropertyAndAnnotationExclude_excludesBothTables()
            throws Exception
    {
        System.setProperty(RowCountCheckConfiguration.DBUNIT_ROW_COUNT_CHECK_EXCLUDE_TABLES,
                "SYSTEM_PROPERTY_TABLE");
        stubConnection(false, "ACCOUNT", "IGNORED_TABLE", "SYSTEM_PROPERTY_TABLE");
        when(connection.getRowCount("ACCOUNT")).thenReturn(5);
        final DbUnitRowCountCheck rowCountCheck =
                WithExcludedTable.class.getAnnotation(DbUnitRowCountCheck.class);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration.from(
                AnnotatedTestExecutorTest.class, null, null, null, null, null, rowCountCheck);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, null);

        executor.beforeTest();

        verify(connection, never()).getRowCount("IGNORED_TABLE");
        verify(connection, never()).getRowCount("SYSTEM_PROPERTY_TABLE");
        verify(connection).getRowCount("ACCOUNT");
    }

    @Test
    void testBeforeTest_annotationPresentAndFeatureFalse_enablesCheck() throws Exception
    {
        stubConnection(false, "ACCOUNT");
        when(connection.getRowCount("ACCOUNT")).thenReturn(5);
        final DbUnitRowCountCheck rowCountCheck =
                WithBareRowCountCheck.class.getAnnotation(DbUnitRowCountCheck.class);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration.from(
                AnnotatedTestExecutorTest.class, null, null, null, null, null, rowCountCheck);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, null);

        executor.beforeTest();

        verify(connection).createDataSet();
    }

    @Test
    void testBeforeTest_rowCountCheckExcludePatterns_excludedTableNeverQueried()
            throws Exception
    {
        stubConnection(false, "ACCOUNT", "IGNORED_TABLE");
        when(connection.getRowCount("ACCOUNT")).thenReturn(5);
        final DbUnitRowCountCheck rowCountCheck =
                WithExcludedTable.class.getAnnotation(DbUnitRowCountCheck.class);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration.from(
                AnnotatedTestExecutorTest.class, null, null, null, null, null, rowCountCheck);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, null);

        executor.beforeTest();

        verify(connection, never()).getRowCount("IGNORED_TABLE");
        verify(connection).getRowCount("ACCOUNT");
    }

    // ---- expected (prep/expected) path ----

    @Test
    void testBeforeTest_expectedPathWithInjectedTestCase_usesInjectedInstance()
            throws Exception
    {
        final DbUnitExpected expected = WithExpected.class.getAnnotation(DbUnitExpected.class);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(WithExpected.class, null, null, null, expected, null, null);
        final PrepAndExpectedTestCase injected = mock(PrepAndExpectedTestCase.class);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, injected);

        executor.beforeTest();

        final ArgumentCaptor<VerifyTableDefinition[]> definitions =
                ArgumentCaptor.forClass(VerifyTableDefinition[].class);
        final ArgumentCaptor<String[]> prepFiles = ArgumentCaptor.forClass(String[].class);
        final ArgumentCaptor<String[]> expectedFiles = ArgumentCaptor.forClass(String[].class);
        verify(injected).configureTest(definitions.capture(), prepFiles.capture(),
                expectedFiles.capture());
        assertThat(definitions.getValue()).extracting(VerifyTableDefinition::getTableName)
                .as("The tables derived from the expected dataset must be handed to the"
                        + " injected instance.")
                .containsExactly("ACCOUNT", "CUSTOMER");
        assertThat(prepFiles.getValue()).isEqualTo(configuration.getPrepDataFiles());
        assertThat(expectedFiles.getValue()).isEqualTo(configuration.getExpectedDataFiles());
        verify(injected).preTest();
    }

    @Test
    void testBeforeTest_expectedPathWithoutInjectedTestCase_constructsConfiguredClass()
            throws Exception
    {
        final DbUnitConfig config = WithRecordingTestCase.class.getAnnotation(DbUnitConfig.class);
        final DbUnitExpected expected =
                WithRecordingTestCase.class.getAnnotation(DbUnitExpected.class);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(WithRecordingTestCase.class, config, null, null, expected, null, null);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, null);

        executor.beforeTest();

        assertThat(RecordingPrepAndExpectedTestCase.lastTester)
                .as("The configured class must be constructed with this executor's tester.")
                .isSameAs(tester);
        assertThat(RecordingPrepAndExpectedTestCase.lastCloseConnectionAfterTest)
                .as("closeConnectionAfterTest must be forwarded from the configuration.")
                .isTrue();
        assertThat(RecordingPrepAndExpectedTestCase.instance.preTestCalled)
                .as("beforeTest() must invoke preTest() on the constructed test case.")
                .isTrue();
    }

    @Test
    void testBeforeTest_configuredClassConstructorThrows_surfacesCauseNotInvocationTargetException()
            throws Exception
    {
        final DbUnitConfig config = WithRecordingTestCase.class.getAnnotation(DbUnitConfig.class);
        final DbUnitExpected expected =
                WithRecordingTestCase.class.getAnnotation(DbUnitExpected.class);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(WithRecordingTestCase.class, config, null, null, expected, null, null);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, null);
        RecordingPrepAndExpectedTestCase.throwFromConstructor = true;

        assertThatThrownBy(executor::beforeTest)
                .as("A throwing DbUnitConfig.prepAndExpectedTestCase constructor must surface"
                        + " as an IllegalStateException naming the class, with the real"
                        + " failure as its cause - not a raw reflective"
                        + " InvocationTargetException, which every other reflective"
                        + " instantiation in this feature already avoids via"
                        + " ReflectiveInstantiation.")
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(RecordingPrepAndExpectedTestCase.class.getName())
                .cause()
                .hasMessage("simulated constructor failure");
    }

    @Test
    void testBeforeTest_configuredClassHasNoMatchingConstructor_throwsIllegalStateExceptionNamingClass()
            throws Exception
    {
        final DbUnitConfig config =
                WithNoMatchingConstructorTestCase.class.getAnnotation(DbUnitConfig.class);
        final DbUnitExpected expected =
                WithNoMatchingConstructorTestCase.class.getAnnotation(DbUnitExpected.class);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration.from(
                WithNoMatchingConstructorTestCase.class, config, null, null, expected, null,
                null);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, null);

        assertThatThrownBy(executor::beforeTest)
                .as("DbUnitConfig.prepAndExpectedTestCase naming a class with no"
                        + " (DataFileLoader, IDatabaseTester, boolean) constructor must be"
                        + " rejected with a clear message naming the class, not a raw"
                        + " NoSuchMethodException.")
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(NoMatchingConstructorTestCase.class.getName())
                .hasMessageContaining("no (DataFileLoader, IDatabaseTester, boolean)"
                        + " constructor");
    }

    @Test
    void testAfterTest_expectedPathBeforeTestNeverRan_doesNotThrow() throws Exception
    {
        final DbUnitExpected expected = WithExpected.class.getAnnotation(DbUnitExpected.class);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(WithExpected.class, null, null, null, expected, null, null);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, null);

        assertThatCode(() -> executor.afterTest(true))
                .as("afterTest() must tolerate a PrepAndExpectedTestCase that was never"
                        + " constructed - e.g. beforeTest() never ran, or failed before"
                        + " constructing one - rather than throwing a NullPointerException"
                        + " deep inside postTest().")
                .doesNotThrowAnyException();
    }

    @Test
    void testAfterTest_expectedPathBeforeTestFailsAfterInjectingTestCaseButBeforeConfigureTest_postTestNotCalled()
            throws Exception
    {
        final DbUnitConfig config =
                WithFailureHandlerAndExpected.class.getAnnotation(DbUnitConfig.class);
        final DbUnitExpected expected =
                WithFailureHandlerAndExpected.class.getAnnotation(DbUnitExpected.class);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(WithFailureHandlerAndExpected.class, config, null, null, expected, null,
                        null);
        final RecordingPrepAndExpectedTestCase reusedTestCase =
                new RecordingPrepAndExpectedTestCase(mock(DataFileLoader.class), tester, true);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, reusedTestCase);
        assertThatThrownBy(executor::beforeTest).isInstanceOf(IllegalStateException.class);

        executor.afterTest(true);

        assertThat(reusedTestCase.postTestCalled)
                .as("postTest() must not run against a test case whose configureTest() never"
                        + " completed this test - here, applyFailureHandler() failed fast"
                        + " first. A test case reused across several tests (e.g. a"
                        + " @DbUnitTestCase static field) would otherwise run cleanup against"
                        + " an earlier test's stale prep/expected state instead of nothing.")
                .isFalse();
    }

    @Test
    void testAfterTest_expectedPathInjectedTestCaseFailsBeforeConfigureTest_leavesItsCachedConnectionOpen()
            throws Exception
    {
        // A3: an injected @DbUnitTestCase instance caching getReusableConnection() across test
        // methods (a static field, or any field under @TestInstance(PER_CLASS)) must NOT have
        // that connection closed when beforeExpectedTest() fails fast before configureTest() -
        // a @BeforeEach parameter resolved it, postTest()/cleanupData() never runs to close it
        // the instance's own way, and closing it here would strand the instance holding a
        // closed connection for the next test method.
        final DbUnitSetup setup = WithSetupNoPrep.class.getAnnotation(DbUnitSetup.class);
        final DbUnitExpected expected = WithExpected.class.getAnnotation(DbUnitExpected.class);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(WithExpected.class, null, null, setup, expected, null, null);
        doThrow(new IllegalStateException("Set up failed on purpose.")).doNothing().when(tester)
                .setSetUpOperation(any());
        final CachingConnectionPrepAndExpectedTestCase injected =
                new CachingConnectionPrepAndExpectedTestCase(connection);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, injected);
        executor.getConnection();

        assertThatThrownBy(executor::beforeTest)
                .as("A failure before configureTest() must surface.")
                .isInstanceOf(IllegalStateException.class);
        executor.afterTest(true);

        verify(connection, never()).close();
        assertThat(injected.configureTestCalled)
                .as("configureTest() must not have run.")
                .isFalse();
    }

    @Test
    void testAfterTest_constructedTestCaseFailsBeforeConfigureTest_stillClosesItsConnection()
            throws Exception
    {
        // The mirror of the case above: a test case this executor constructed itself (via
        // @DbUnitConfig.prepAndExpectedTestCase, no @DbUnitTestCase field) is single-use and
        // discarded after this test, so its connection is still closed on an early failure
        // rather than leaked.
        when(tester.getConnection()).thenReturn(connection);
        stubOpenJdbcConnection();
        final DbUnitConfig config = WithConstructedCachingTestCase.class
                .getAnnotation(DbUnitConfig.class);
        final DbUnitSetup setup = WithSetupNoPrep.class.getAnnotation(DbUnitSetup.class);
        final DbUnitExpected expected = WithConstructedCachingTestCase.class
                .getAnnotation(DbUnitExpected.class);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration.from(
                WithConstructedCachingTestCase.class, config, null, setup, expected, null, null);
        doThrow(new IllegalStateException("Set up failed on purpose.")).doNothing().when(tester)
                .setSetUpOperation(any());
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, null);
        executor.getConnection();

        assertThatThrownBy(executor::beforeTest)
                .isInstanceOf(IllegalStateException.class);
        executor.afterTest(true);

        verify(connection).close();
    }

    @Test
    void testAfterTest_expectedPathTestPassed_postTestCalledWithTrue() throws Exception
    {
        final DbUnitExpected expected = WithExpected.class.getAnnotation(DbUnitExpected.class);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(WithExpected.class, null, null, null, expected, null, null);
        final PrepAndExpectedTestCase injected = mock(PrepAndExpectedTestCase.class);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, injected);
        executor.beforeTest();

        executor.afterTest(false);

        verify(injected).postTest(true);
    }

    @Test
    void testAfterTest_expectedPathTestFailed_postTestCalledWithFalse() throws Exception
    {
        final DbUnitExpected expected = WithExpected.class.getAnnotation(DbUnitExpected.class);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(WithExpected.class, null, null, null, expected, null, null);
        final PrepAndExpectedTestCase injected = mock(PrepAndExpectedTestCase.class);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, injected);
        executor.beforeTest();

        executor.afterTest(true);

        verify(injected).postTest(false);
    }

    @Test
    void testGetConnection_expectedPathWithInjectedTestCase_returnsItsConnectionNotTesters()
            throws Exception
    {
        final DbUnitExpected expected = WithExpected.class.getAnnotation(DbUnitExpected.class);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(WithExpected.class, null, null, null, expected, null, null);
        final PrepAndExpectedTestCase injected = mock(PrepAndExpectedTestCase.class);
        final IDatabaseConnection testCaseConnection = mock(IDatabaseConnection.class);
        when(injected.getReusableConnection()).thenReturn(testCaseConnection);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, injected);

        final IDatabaseConnection resolved = executor.getConnection();

        assertThat(resolved)
                .as("On the expected path, getConnection() must return the injected test"
                        + " case's own connection instead of resolving a second, independent"
                        + " one from the tester directly - otherwise a Connection/"
                        + "IDatabaseConnection parameter injection would not see the same"
                        + " connection the test case's own prep/verify/cleanup steps use.")
                .isSameAs(testCaseConnection);
        verify(tester, never()).getConnection();
    }

    @Test
    void testBeforeTest_expectedPathNoVerifySpecAndInjectedDefaultTestCase_asksItToVerifyEveryExpectedTable()
            throws Exception
    {
        final DbUnitExpected expected = WithExpected.class.getAnnotation(DbUnitExpected.class);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(WithExpected.class, null, null, null, expected, null, null);
        final DefaultPrepAndExpectedTestCase injected = mock(DefaultPrepAndExpectedTestCase.class);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, injected);

        executor.beforeTest();

        final ArgumentCaptor<PrepAndExpectedTestData> testData =
                ArgumentCaptor.forClass(PrepAndExpectedTestData.class);
        verify(injected).configureTest(testData.capture());
        assertThat(testData.getValue())
                .as("With no verify spec, the Default test case takes the tables to verify from"
                        + " the expected dataset it loads itself, with its own loader, which is"
                        + " also the one that later loads it for the comparison.")
                .isEqualTo(PrepAndExpectedTestData.verifyingExpectedTables(new String[0],
                        configuration.getExpectedDataFiles()));
    }

    @Test
    void testBeforeTest_expectedPathNoVerifySpecAndInjectedOtherTestCase_derivesTablesThroughTheConfiguredLoader()
            throws Exception
    {
        final DbUnitExpected expected = WithExpected.class.getAnnotation(DbUnitExpected.class);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(WithExpected.class, null, null, null, expected, null, null);
        final PrepAndExpectedTestCase injected = mock(PrepAndExpectedTestCase.class);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, injected);

        executor.beforeTest();

        final ArgumentCaptor<VerifyTableDefinition[]> definitions =
                ArgumentCaptor.forClass(VerifyTableDefinition[].class);
        verify(injected).configureTest(definitions.capture(), any(String[].class),
                any(String[].class));
        assertThat(definitions.getValue()).extracting(VerifyTableDefinition::getTableName)
                .as("A test case that cannot take the tables from the dataset it loads is given"
                        + " the tables of the expected dataset as the configured loader reads"
                        + " it.")
                .containsExactly("ACCOUNT", "CUSTOMER");
    }

    @Test
    void testAfterTest_expectedPathInjectedTestCaseKeepsItsConnectionOpen_leavesTheResolvedConnectionOpen()
            throws Exception
    {
        final DbUnitExpected expected = WithExpected.class.getAnnotation(DbUnitExpected.class);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(WithExpected.class, null, null, null, expected, null, null);
        final PrepAndExpectedTestCase injected = mock(PrepAndExpectedTestCase.class);
        when(injected.isCloseConnectionAfterTest()).thenReturn(false);
        when(injected.getReusableConnection()).thenReturn(connection);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, injected);
        executor.getConnection();
        executor.beforeTest();

        executor.afterTest(false);

        verify(connection, never()).close();
    }

    @Test
    void testAfterTest_expectedPathInjectedTestCaseClosesItsConnection_closesTheResolvedConnection()
            throws Exception
    {
        final DbUnitExpected expected = WithExpected.class.getAnnotation(DbUnitExpected.class);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(WithExpected.class, null, null, null, expected, null, null);
        final PrepAndExpectedTestCase injected = mock(PrepAndExpectedTestCase.class);
        when(injected.isCloseConnectionAfterTest()).thenReturn(true);
        when(injected.getReusableConnection()).thenReturn(connection);
        when(connection.getConnection()).thenReturn(jdbcConnection);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, injected);
        executor.getConnection();
        executor.beforeTest();

        executor.afterTest(false);

        verify(connection).close();
    }

    @Test
    void testConstructor_expectedPathListenerNotifiedDirectly_getConnectionStillReturnsTestCasesConnection()
            throws Exception
    {
        // Simulates a PrepAndExpectedTestCase implementation that - unlike
        // DefaultPrepAndExpectedTestCase - calls tester.onSetup()/onTearDown() directly instead
        // of driving its own internally-built tester with its own, separate listener; that
        // would notify this executor's installed listener with a connection from
        // tester.getConnection() directly, a different object than getReusableConnection()
        // returns.
        final DbUnitExpected expected = WithExpected.class.getAnnotation(DbUnitExpected.class);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(WithExpected.class, null, null, null, expected, null, null);
        final PrepAndExpectedTestCase injected = mock(PrepAndExpectedTestCase.class);
        final IDatabaseConnection testCaseConnection = mock(IDatabaseConnection.class);
        when(injected.getReusableConnection()).thenReturn(testCaseConnection);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, injected);
        final ArgumentCaptor<IOperationListener> installedListener =
                ArgumentCaptor.forClass(IOperationListener.class);
        verify(tester).setOperationListener(installedListener.capture());

        installedListener.getValue().connectionRetrieved(connection);
        final IDatabaseConnection resolved = executor.getConnection();

        assertThat(resolved)
                .as("Even when this executor's own listener is notified directly on the"
                        + " expected path, getConnection() must still return the injected test"
                        + " case's own connection, not the one the listener saw - otherwise a"
                        + " parameter injection would silently receive a different physical"
                        + " connection than the test case's own steps use, for any"
                        + " PrepAndExpectedTestCase implementation that triggers the listener"
                        + " this way.")
                .isSameAs(testCaseConnection);
    }

    @Test
    void testGetConnection_expectedPathNoInjectedTestCase_constructsOneAndReusesItsConnection()
            throws Exception
    {
        final DbUnitExpected expected = WithExpected.class.getAnnotation(DbUnitExpected.class);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(WithExpected.class, null, null, null, expected, null, null);
        when(tester.getConnection()).thenReturn(connection);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, null);

        final IDatabaseConnection resolved = executor.getConnection();

        assertThat(executor.getPrepAndExpectedTestCase())
                .as("getConnection() on the expected path must construct prepAndExpectedTestCase"
                        + " eagerly - e.g. for an early @BeforeEach parameter - rather than"
                        + " leaving nothing to delegate the connection to.")
                .isNotNull();
        assertThat(resolved)
                .as("getConnection() must resolve to the tester's connection when constructing"
                        + " prepAndExpectedTestCase eagerly.")
                .isSameAs(connection);
        verify(tester, times(1)).getConnection();
    }

    // ---- @DbUnitProperty listener installation ----

    @Test
    void testConstructor_propertiesConfigured_installsOperationListener()
    {
        final DbUnitConfig config = WithProperties.class.getAnnotation(DbUnitConfig.class);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(WithProperties.class, config, null, null, null, null, null);

        new AnnotatedTestExecutor(configuration, tester, null);

        verify(tester).setOperationListener(any());
    }

    @Test
    void testConstructor_noPropertiesConfigured_stillInstallsOperationListenerToProtectMemoizedConnection()
    {
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(AnnotatedTestExecutorTest.class, null, null, null, null, null, null);

        new AnnotatedTestExecutor(configuration, tester, null);

        verify(tester).setOperationListener(any());
    }

    @Test
    void testConstructor_propertiesConfiguredWithExistingListener_wrapsExistingListenerAsDelegate()
            throws Exception
    {
        final DbUnitConfig config = WithProperties.class.getAnnotation(DbUnitConfig.class);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(WithProperties.class, config, null, null, null, null, null);
        when(tester.getOperationListener())
                .thenReturn(IOperationListener.NO_OP_OPERATION_LISTENER);

        new AnnotatedTestExecutor(configuration, tester, null);

        final ArgumentCaptor<IOperationListener> installedListener =
                ArgumentCaptor.forClass(IOperationListener.class);
        verify(tester).setOperationListener(installedListener.capture());
        installedListener.getValue().operationSetUpFinished(connection);
        verify(connection, never()).close();
    }

    // ---- a tester given to an injected test case for one test ----

    @Test
    void testUnbindTesterFromInjectedTestCase_testerBoundOnSetupTeardownPath_givesTheTestCaseNoTesterAgain()
            throws Exception
    {
        stubDisabledConnection();
        final TesterHoldingTestCase testCase = new TesterHoldingTestCase();
        final AnnotatedTestExecutor executor = new AnnotatedTestExecutor(
                AnnotatedTestConfiguration.from(AnnotatedTestExecutorTest.class, null, null, null,
                        null, null, null),
                resolveBoundTo(testCase), true);
        executor.beforeTest();
        assertThat(testCase.getDatabaseTester())
                .as("The tester stays bound to the test case for the length of the test.")
                .isSameAs(tester);
        executor.afterTest(false);
        assertThat(testCase.getDatabaseTester())
                .as("The after-test steps leave the tester on the test case, for an @AfterEach"
                        + " method that still uses it.")
                .isSameAs(tester);

        executor.unbindTesterFromInjectedTestCase();

        assertThat(testCase.getDatabaseTester())
                .as("A tester the test case was only given for this test is taken off it when the"
                        + " whole test is over, on the setup/teardown path too, since a test case"
                        + " field can exist without @DbUnitExpected.")
                .isNull();
    }

    @Test
    void testUnbindTesterFromInjectedTestCase_testerBoundOnExpectedPath_givesTheTestCaseNoTesterAgain()
            throws Exception
    {
        final DbUnitExpected expected = WithExpected.class.getAnnotation(DbUnitExpected.class);
        final TesterHoldingTestCase testCase = new TesterHoldingTestCase();
        final AnnotatedTestExecutor executor = new AnnotatedTestExecutor(
                AnnotatedTestConfiguration.from(WithExpected.class, null, null, null, expected,
                        null, null),
                resolveBoundTo(testCase), true);
        executor.beforeTest();
        executor.afterTest(false);
        assertThat(testCase.postTestCalled)
                .as("The test case was driven through its lifecycle.").isTrue();
        assertThat(testCase.getDatabaseTester())
                .as("The after-test steps leave the tester on the test case.")
                .isNotNull();

        executor.unbindTesterFromInjectedTestCase();

        assertThat(testCase.getDatabaseTester())
                .as("A tester the test case was only given for this test is taken off it when the"
                        + " whole test is over.")
                .isNull();
    }

    @Test
    void testUnbindTesterFromInjectedTestCase_afterTestNeverRan_givesTheTestCaseNoTesterAgain()
            throws Exception
    {
        final TesterHoldingTestCase testCase = new TesterHoldingTestCase();
        final AnnotatedTestExecutor executor = new AnnotatedTestExecutor(
                AnnotatedTestConfiguration.from(AnnotatedTestExecutorTest.class, null, null, null,
                        null, null, null),
                resolveBoundTo(testCase), true);
        executor.releaseIfAfterTestDidNotRun();

        executor.unbindTesterFromInjectedTestCase();

        assertThat(testCase.getDatabaseTester())
                .as("A test whose after-test callback never ran, a failed @BeforeEach, must not"
                        + " leave the tester bound to the shared test case either.")
                .isNull();
    }

    @Test
    void testUnbindTesterFromInjectedTestCase_injectedTestCaseCarriedItsOwnTester_leavesItBound()
            throws Exception
    {
        final TesterHoldingTestCase testCase = new TesterHoldingTestCase();
        final IDatabaseTester owned = mock(IDatabaseTester.class);
        testCase.setDatabaseTester(owned);
        final TestInstanceTesterResolver.Resolution resolution = TestInstanceTesterResolver
                .resolve(Collections.<Object> singletonList(new HasInjectedTestCase(testCase)),
                        () -> tester);
        final AnnotatedTestExecutor executor = new AnnotatedTestExecutor(
                AnnotatedTestConfiguration.from(AnnotatedTestExecutorTest.class, null, null, null,
                        null, null, null),
                resolution, true);
        executor.beforeTest();
        executor.afterTest(false);

        executor.unbindTesterFromInjectedTestCase();

        assertThat(testCase.getDatabaseTester())
                .as("A tester the test case was built with is its owner's, not the executor's to"
                        + " take away.")
                .isSameAs(owned);
    }

    @Test
    void testUnbindTesterFromInjectedTestCase_closeConnectionAfterTestDeclaredFalse_doesNotLetTheTestCaseCloseItsConnection()
            throws Exception
    {
        // The test case closes the connection it holds when its tester is taken off, as its own
        // closeConnectionAfterTest says. The flag a test declares false is put back to the
        // instance's own once the test's configuration is undone, so the executor holds the
        // line for the declared value: that connection belongs to its real owner.
        final DbUnitConfig config =
                WithCloseConnectionAfterTestFalse.class.getAnnotation(DbUnitConfig.class);
        final TesterHoldingTestCase testCase = new TesterHoldingTestCase();
        final AnnotatedTestExecutor executor = new AnnotatedTestExecutor(
                AnnotatedTestConfiguration.from(WithCloseConnectionAfterTestFalse.class, config,
                        null, null, null, null, null),
                resolveBoundTo(testCase), true);

        executor.unbindTesterFromInjectedTestCase();

        assertThat(testCase.closeConnectionAfterTestWhenTesterTakenOff)
                .as("The test declared closeConnectionAfterTest false, so the test case must not"
                        + " close the connection it holds when the tester is taken off.")
                .isFalse();
        assertThat(testCase.isCloseConnectionAfterTest())
                .as("The instance's own setting is back once the tester is off.").isTrue();
        assertThat(testCase.getDatabaseTester()).as("The tester is off.").isNull();
    }

    @Test
    void testUnbindTesterFromInjectedTestCase_closeConnectionAfterTestNotDeclared_leavesTheDecisionToTheTestCase()
            throws Exception
    {
        final TesterHoldingTestCase testCase = new TesterHoldingTestCase();
        final AnnotatedTestExecutor executor = new AnnotatedTestExecutor(
                AnnotatedTestConfiguration.from(AnnotatedTestExecutorTest.class, null, null, null,
                        null, null, null),
                resolveBoundTo(testCase), true);

        executor.unbindTesterFromInjectedTestCase();

        assertThat(testCase.closeConnectionAfterTestWhenTesterTakenOff)
                .as("With nothing declared, the test case's own setting decides, as it does after"
                        + " any test.")
                .isTrue();
    }

    @Test
    void testUnbindTesterFromInjectedTestCase_calledTwice_takesOffOnlyWhatItGave() throws Exception
    {
        final TesterHoldingTestCase testCase = new TesterHoldingTestCase();
        final AnnotatedTestExecutor executor = new AnnotatedTestExecutor(
                AnnotatedTestConfiguration.from(AnnotatedTestExecutorTest.class, null, null, null,
                        null, null, null),
                resolveBoundTo(testCase), true);
        executor.unbindTesterFromInjectedTestCase();
        final IDatabaseTester later = mock(IDatabaseTester.class);
        testCase.setDatabaseTester(later);

        executor.unbindTesterFromInjectedTestCase();

        assertThat(testCase.getDatabaseTester())
                .as("A second call has nothing left to take off, so a tester given to the test"
                        + " case afterward stays.")
                .isSameAs(later);
    }

    private TestInstanceTesterResolver.Resolution resolveBoundTo(
            final TesterHoldingTestCase testCase) throws Exception
    {
        return TestInstanceTesterResolver.resolve(
                Collections.<Object> singletonList(new HasInjectedTestCase(testCase)),
                () -> tester);
    }

    // ---- a tester that cannot report its listener ----

    @Test
    void testConstructor_testerDoesNotOverrideGetOperationListener_neverReplacesItsListener()
    {
        final TesterNotReportingItsListener legacyTester =
                new TesterNotReportingItsListener(() -> connection);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(AnnotatedTestExecutorTest.class, null, null, null, null, null, null);

        new AnnotatedTestExecutor(configuration, legacyTester, null);

        assertThat(legacyTester.listenersSet)
                .as("A tester that does not override IDatabaseTester.getOperationListener()"
                        + " cannot report the listener it carries, so the executor can neither"
                        + " wrap it nor put it back, and must not replace it.")
                .isEmpty();
    }

    @Test
    void testBeforeTest_testerDoesNotOverrideGetOperationListenerAndCarriesNoOpListener_neverClosesWhatOnSetupRetrieves()
            throws Exception
    {
        // A tester that hands out a connection per call and carries the no-op listener, the
        // signal that its connections are managed elsewhere. Had the executor replaced that
        // listener with a closing one, the connection onSetup() retrieves - a different one than
        // the executor resolved for itself, so not shielded by identity - would be closed.
        when(connection.getConfig()).thenReturn(new DatabaseConfig());
        stubOpenJdbcConnection();
        final IDatabaseConnection retrievedByOnSetup = mock(IDatabaseConnection.class);
        final Deque<IDatabaseConnection> handedOut =
                new ArrayDeque<>(Arrays.asList(connection, retrievedByOnSetup));
        final TesterNotReportingItsListener legacyTester =
                new TesterNotReportingItsListener(handedOut::remove);
        legacyTester.setOperationListener(IOperationListener.NO_OP_OPERATION_LISTENER);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(AnnotatedTestExecutorTest.class, null, null, null, null, null, null);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, legacyTester, null);

        executor.beforeTest();

        assertThat(legacyTester.onSetupCalls)
                .as("onSetup() still runs on a tester that cannot report its listener.")
                .isEqualTo(1);
        verify(retrievedByOnSetup, never()).close();
    }

    @Test
    void testBeforeAndAfterTest_testerDoesNotOverrideGetOperationListenerAndOnSetupAddsARow_capturesBaselineBeforeOnSetupAndDetectsTheLeak()
            throws Exception
    {
        final DatabaseConfig enabled = new DatabaseConfig();
        enabled.setFeature(DatabaseConfig.FEATURE_ROW_COUNT_CHECK, true);
        when(connection.getConfig()).thenReturn(enabled);
        final IDataSet dataSet = mock(IDataSet.class);
        when(dataSet.getTableNames()).thenReturn(new String[] {"ACCOUNT"});
        when(connection.createDataSet()).thenReturn(dataSet);
        stubOpenJdbcConnection();
        final AtomicInteger accountRows = new AtomicInteger(5);
        when(connection.getRowCount("ACCOUNT")).thenAnswer(invocation -> accountRows.get());
        final TesterNotReportingItsListener legacyTester =
                new TesterNotReportingItsListener(() -> connection);
        legacyTester.onSetupAction = () -> accountRows.set(6);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(AnnotatedTestExecutorTest.class, null, null, null, null, null, null);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, legacyTester, null);

        executor.beforeTest();
        final Throwable thrown = catchThrowable(() -> executor.afterTest(false));

        assertThat(thrown)
                .as("With no listener to piggyback on, the baseline is captured eagerly before"
                        + " onSetup() (ACCOUNT = 5), so the row onSetup() left behind"
                        + " (ACCOUNT = 6) is caught as a leak rather than folded into the"
                        + " baseline.")
                .isInstanceOf(UnexpectedRowCountException.class);
        assertThat(legacyTester.onTearDownCalls)
                .as("onTearDown() still runs on a tester that cannot report its listener.")
                .isEqualTo(1);
    }

    // ---- classic path (annotationDriven = false): the 3.5.0 lifecycle, preserved ----

    @Test
    void testConstructor_classicPathTesterReportsItsListener_wrapsItForTheTest()
    {
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(AnnotatedTestExecutorTest.class, null, null, null, null, null, null);

        new AnnotatedTestExecutor(configuration, tester, null, false);

        verify(tester).setOperationListener(any(ExecutorOperationListener.class));
    }

    @Test
    void testConstructor_classicPathTesterCannotReportItsListener_leavesItInPlace()
    {
        // A from-scratch IDatabaseTester predating IDatabaseTester#getOperationListener() has a
        // listener this executor cannot read, so wrapping it would discard it for good.
        final TesterNotReportingItsListener legacyTester =
                new TesterNotReportingItsListener(() -> connection);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(AnnotatedTestExecutorTest.class, null, null, null, null, null, null);

        new AnnotatedTestExecutor(configuration, legacyTester, null, false);

        assertThat(legacyTester.listenersSet)
                .as("The classic path must not replace a listener it cannot read and put back.")
                .isEmpty();
    }

    @Test
    void testAfterTest_classicPathTesterCarriesCustomListener_forwardedEverythingAndPutBack()
            throws Exception
    {
        // The zero-annotation @ExtendWith(DbUnitExtension.class) style must keep a custom
        // IOperationListener the test author configured on the tester. It is wrapped for the
        // test only to take the row count baseline from the connection onSetup() retrieves, so
        // every callback still reaches it, closing included - none of the connections it
        // handles is shielded, as in the 3.5.0 lifecycle - and it is put back afterward.
        when(connection.getConfig()).thenReturn(new DatabaseConfig());
        stubOpenJdbcConnection();
        final IOperationListener custom = mock(IOperationListener.class);
        final IDatabaseTester realTester = new DefaultDatabaseTester(connection);
        realTester.setOperationListener(custom);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(AnnotatedTestExecutorTest.class, null, null, null, null, null, null);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, realTester, null, false);
        final IOperationListener duringTest = realTester.getOperationListener();

        duringTest.connectionRetrieved(connection);
        duringTest.operationSetUpFinished(connection);
        duringTest.operationTearDownFinished(connection);
        executor.afterTest(false);

        verify(custom).connectionRetrieved(connection);
        verify(custom).operationSetUpFinished(connection);
        verify(custom).operationTearDownFinished(connection);
        assertThat(realTester.getOperationListener())
                .as("The classic path must put the tester's own IOperationListener back once the"
                        + " test is over.")
                .isSameAs(custom);
    }

    @Test
    void testAfterTest_listenerReplacedAfterTheExecutorWasBuilt_takesTheBaselineBeforeOnSetup()
            throws Exception
    {
        // A @BeforeEach method given the tester as a parameter runs after the executor
        // installed its listener, and may replace it - here with the no-op listener the
        // CachingConnectionProvider pairing uses. onSetup() then never hands the executor its
        // connection, so the baseline must be taken before onSetup() inserts the prep row, or
        // the teardown that deletes it reads as a row count difference.
        final IDatabaseConnection database = InMemoryDatabaseConnection.create("PUBLIC");
        try
        {
            try (Statement statement = database.getConnection().createStatement())
            {
                statement.execute("CREATE TABLE ACCOUNT (ID INT PRIMARY KEY)");
            }
            final DefaultTable account = new DefaultTable("ACCOUNT",
                    new Column[] {new Column("ID", DataType.INTEGER)});
            account.addRow(new Object[] {1});
            final IDatabaseTester realTester = new DefaultDatabaseTester(database);
            realTester.setDataSet(new DefaultDataSet(account));
            realTester.setTearDownOperation(DatabaseOperation.DELETE_ALL);
            final DbUnitRowCountCheck rowCountCheck =
                    WithBareRowCountCheck.class.getAnnotation(DbUnitRowCountCheck.class);
            final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration.from(
                    AnnotatedTestExecutorTest.class, null, null, null, null, null, rowCountCheck);
            final AnnotatedTestExecutor executor =
                    new AnnotatedTestExecutor(configuration, realTester, null);
            realTester.setOperationListener(IOperationListener.NO_OP_OPERATION_LISTENER);

            executor.beforeTest();
            final Throwable thrown = catchThrowable(() -> executor.afterTest(false));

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
    void testAfterTest_classicPathListenerKeepsOnSetupConnectionOpen_leavesItOpen()
            throws Exception
    {
        // A fixed-connection tester whose listener keeps the connection open for later tests:
        // the connection onSetup() retrieved is the listener's to close, as in the 3.5.0
        // lifecycle, so the executor that took it over for the row count baseline must not.
        when(connection.getConfig()).thenReturn(new DatabaseConfig());
        stubOpenJdbcConnection();
        final IOperationListener keepsConnectionsOpen = mock(IOperationListener.class);
        final IDatabaseTester realTester = new DefaultDatabaseTester(connection);
        realTester.setOperationListener(keepsConnectionsOpen);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(AnnotatedTestExecutorTest.class, null, null, null, null, null, null);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, realTester, null, false);
        final IOperationListener duringTest = realTester.getOperationListener();
        duringTest.connectionRetrieved(connection);
        duringTest.operationSetUpFinished(connection);

        executor.afterTest(false);

        verify(connection, never()).close();
    }

    @Test
    void testBeforeTest_classicPathRowCountDisabled_doesNotCloseTheTesterConnectionBeforeOnSetup()
            throws Exception
    {
        // A fixed-connection tester (e.g. DefaultDatabaseTester) hands the same connection to
        // onSetup(). An earlier revision closed the eagerly-resolved baseline connection before
        // onSetup() to free a bounded pool - which ran onSetup() against a closed connection.
        // The classic path now holds that connection until afterTest(), honoring the 3.5.0
        // contract that the extension never closes a tester's connection early.
        stubDisabledConnection();
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(AnnotatedTestExecutorTest.class, null, null, null, null, null, null);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, null, false);

        executor.beforeTest();

        verify(connection, never()).close();
        verify(tester).onSetup();

        executor.afterTest(false);
        verify(connection).close();
    }

    @Test
    void testBeforeAndAfterTest_classicPathRealAbstractDatabaseTester_opensOnlyTheConnectionsTheTesterOpens()
            throws Exception
    {
        // With the row count check off, as it is by default, the baseline has nothing to count,
        // so the classic path takes it from the connection onSetup() retrieves instead of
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
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(AnnotatedTestExecutorTest.class, null, null, null, null, null, null);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, realTester, null, false);

        executor.beforeTest();
        executor.afterTest(false);

        assertThat(getConnectionCalls.get())
                .as("The classic path must open only the connections onSetup() and onTearDown()"
                        + " retrieve, as the 3.5.0 lifecycle did.")
                .isEqualTo(2);
        assertThat(realTester.getOperationListener())
                .as("The listener the tester carried must be put back after the test.")
                .isSameAs(testersOwnListener);
    }

    @Test
    void testAfterTest_classicPathRowCountEnabledViaConnectionConfig_stillDetectsALeak()
            throws Exception
    {
        // The issue #939 row count check still works on the classic path: enabled via the
        // connection's own DatabaseConfig (no @DbUnitRowCountCheck), the baseline is captured
        // before the test and verified after, failing when a count moved - exactly as
        // DbUnitExtension did in 3.5.0, just without leaking the connection it used.
        stubConnection(true, "ACCOUNT");
        when(connection.getRowCount("ACCOUNT")).thenReturn(5);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(AnnotatedTestExecutorTest.class, null, null, null, null, null, null);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, null, false);
        executor.beforeTest();
        when(connection.getRowCount("ACCOUNT")).thenReturn(6);

        final Throwable thrown = catchThrowable(() -> executor.afterTest(false));

        assertThat(thrown)
                .as("A leaked row must still fail a classic-path test whose connection config"
                        + " enables the row count check.")
                .isInstanceOf(UnexpectedRowCountException.class);
    }

    @Test
    void testAfterTest_classicPathListenerEnablesTheCheckInConnectionRetrieved_stillDetectsALeak()
            throws Exception
    {
        // The documented place to configure a connection's DatabaseConfig - and so to enable the
        // row count check - is the tester's IOperationListener.connectionRetrieved(). The
        // connection the executor resolves for the baseline is a connection retrieved from the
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
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(AnnotatedTestExecutorTest.class, null, null, null, null, null, null);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, realTester, null, false);
        executor.beforeTest();
        when(connection.getRowCount("ACCOUNT")).thenReturn(6);

        final Throwable thrown = catchThrowable(() -> executor.afterTest(false));

        assertThat(thrown)
                .as("A leaked row must fail a classic-path test whose listener enables the row"
                        + " count check on the connection it is handed.")
                .isInstanceOf(UnexpectedRowCountException.class);
    }

    @Test
    void testAfterTest_testerSharedAcrossMethods_putsTheTestersOwnListenerBack() throws Exception
    {
        // A tester shared across methods (a static @DbUnitTester field) must not keep the last
        // test's executor-installed wrapper - which holds that executor and applies its
        // @DbUnitProperty values - for whoever uses the tester next.
        when(connection.getConfig()).thenReturn(new DatabaseConfig());
        stubOpenJdbcConnection();
        final IOperationListener custom = mock(IOperationListener.class);
        final IDatabaseTester realTester = new DefaultDatabaseTester(connection);
        realTester.setSetUpOperation(DatabaseOperation.NONE);
        realTester.setOperationListener(custom);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(AnnotatedTestExecutorTest.class, null, null, null, null, null, null);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, realTester, null);
        executor.beforeTest();

        executor.afterTest(false);

        assertThat(realTester.getOperationListener())
                .as("The listener the tester carried into the test must be put back.")
                .isSameAs(custom);
    }

    @Test
    void testReleaseIfAfterTestDidNotRun_testerSharedAcrossMethods_putsTheTestersOwnListenerBack()
            throws Exception
    {
        final IOperationListener custom = mock(IOperationListener.class);
        final IDatabaseTester realTester = new DefaultDatabaseTester(connection);
        realTester.setOperationListener(custom);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(AnnotatedTestExecutorTest.class, null, null, null, null, null, null);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, realTester, null);

        executor.releaseIfAfterTestDidNotRun();

        assertThat(realTester.getOperationListener())
                .as("A test whose afterTest() never ran must still leave the listener the"
                        + " tester carried into it.")
                .isSameAs(custom);
    }

    @Test
    void testAfterTest_testMethodInstalledItsOwnListener_leavesThatListenerInPlace()
            throws Exception
    {
        when(connection.getConfig()).thenReturn(new DatabaseConfig());
        stubOpenJdbcConnection();
        final IDatabaseTester realTester = new DefaultDatabaseTester(connection);
        realTester.setSetUpOperation(DatabaseOperation.NONE);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(AnnotatedTestExecutorTest.class, null, null, null, null, null, null);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, realTester, null);
        executor.beforeTest();
        final IOperationListener installedByTheTest = mock(IOperationListener.class);
        realTester.setOperationListener(installedByTheTest);

        executor.afterTest(false);

        assertThat(realTester.getOperationListener())
                .as("A listener the test itself installed after the executor did is the test's"
                        + " to keep, not the executor's to overwrite.")
                .isSameAs(installedByTheTest);
    }

    @Test
    void testConstructor_testerCarriesAUserBlanketShield_keepsItUnderTheExecutorsListener()
    {
        // A caller who wraps a listener in a blanket ConnectionPreservingOperationListener owns
        // every connection the tester hands out; the executor adding its own scoped shield on
        // top must not discard that blanket and let the wrapped listener close the others.
        final IOperationListener userListener = mock(IOperationListener.class);
        final IDatabaseTester realTester = new DefaultDatabaseTester(connection);
        realTester.setOperationListener(new ConnectionPreservingOperationListener(userListener));
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(AnnotatedTestExecutorTest.class, null, null, null, null, null, null);
        new AnnotatedTestExecutor(configuration, realTester, null);
        final IDatabaseConnection otherConnection = mock(IDatabaseConnection.class);

        realTester.getOperationListener().operationSetUpFinished(otherConnection);

        verify(userListener, never()).operationSetUpFinished(otherConnection);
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
    void testGetConnection_expectedPath_doesNotOfferTheConnectionToTheTestersListener()
            throws Exception
    {
        // The prep/expected path's connection is the test case's own and never goes through the
        // tester's listener, so the tester's listener is not told about it.
        final DbUnitExpected expected = WithExpected.class.getAnnotation(DbUnitExpected.class);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(WithExpected.class, null, null, null, expected, null, null);
        final IOperationListener testersListener = mock(IOperationListener.class);
        final IDatabaseTester realTester = new DefaultDatabaseTester(connection);
        realTester.setOperationListener(testersListener);
        final PrepAndExpectedTestCase injected = mock(PrepAndExpectedTestCase.class);
        when(injected.getReusableConnection()).thenReturn(connection);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, realTester, injected);

        executor.getConnection();

        verify(testersListener, never()).connectionRetrieved(any());
    }

    @Test
    void testGetConnection_setupTeardownPathAnnotationDriven_offersTheConnectionOnceToTheTestersOwnListener()
            throws Exception
    {
        // The tester's own listener, not the executor's wrapper of it: the wrapper would also
        // offer the connection to the row count baseline capture, which waits for beforeTest().
        final DatabaseConfig enabled = new DatabaseConfig();
        enabled.setFeature(DatabaseConfig.FEATURE_ROW_COUNT_CHECK, true);
        lenient().when(connection.getConfig()).thenReturn(enabled);
        stubOpenJdbcConnection();
        final IOperationListener testersListener = mock(IOperationListener.class);
        final IDatabaseTester realTester = new DefaultDatabaseTester(connection);
        realTester.setOperationListener(testersListener);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(AnnotatedTestExecutorTest.class, null, null, null, null, null, null);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, realTester, null);

        executor.getConnection();

        verify(testersListener, times(1)).connectionRetrieved(connection);
        verify(connection, never()).createDataSet();
    }

    // ---- ExecutorOperationListener: delegate ordering ----

    @Test
    void testConnectionRetrieved_delegateConfiguresDatabaseConfig_rowCountCheckSeesTheChange()
            throws Exception
    {
        // The tester's own, pre-existing IOperationListener is the documented place to
        // configure a connection's DatabaseConfig - e.g. to enable the row count check, or set
        // a custom RowCounter - inside its own connectionRetrieved(). That must run before this
        // executor reads the same DatabaseConfig for its own purposes (here, the row count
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
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(AnnotatedTestExecutorTest.class, null, null, null, null, null, null);
        new AnnotatedTestExecutor(configuration, tester, null);
        final ArgumentCaptor<IOperationListener> installedListener =
                ArgumentCaptor.forClass(IOperationListener.class);
        verify(tester).setOperationListener(installedListener.capture());

        installedListener.getValue().connectionRetrieved(connection);

        verify(connection).createDataSet();
    }

    // ---- @DbUnitProperty timing ----

    @Test
    void testGetConnection_propertiesConfigured_appliesThemBeforeReturningConnection()
            throws Exception
    {
        final DbUnitConfig config = WithProperties.class.getAnnotation(DbUnitConfig.class);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(WithProperties.class, config, null, null, null, null, null);
        final DatabaseConfig realConfig = new DatabaseConfig();
        when(tester.getConnection()).thenReturn(connection);
        when(connection.getConfig()).thenReturn(realConfig);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, null);

        executor.getConnection();

        assertThat(realConfig.getProperty(DatabaseConfig.PROPERTY_BATCH_SIZE))
                .as("@DbUnitProperty values must be applied as soon as the connection is"
                        + " resolved - e.g. before the row count check captures its baseline -"
                        + " not only later, whenever onSetup()/onTearDown() happens to run.")
                .isEqualTo(50);
    }

    @Test
    void testBeforeTest_bothOperationsNoneAndPropertiesConfigured_stillAppliesPropertiesToTheConnection()
            throws Exception
    {
        final DbUnitConfig config =
                WithPropertiesAndSetupNone.class.getAnnotation(DbUnitConfig.class);
        final DbUnitSetup setup =
                WithPropertiesAndSetupNone.class.getAnnotation(DbUnitSetup.class);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(WithPropertiesAndSetupNone.class, config, null, setup, null, null, null);
        final DatabaseConfig realConfig = new DatabaseConfig();
        when(tester.getConnection()).thenReturn(connection);
        when(connection.getConfig()).thenReturn(realConfig);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, null);

        executor.beforeTest();

        assertThat(realConfig.getProperty(DatabaseConfig.PROPERTY_BATCH_SIZE))
                .as("@DbUnitProperty values must reach the connection even when both the setup"
                        + " and teardown operations resolve to NONE - a connection is always"
                        + " resolved once per setup/teardown-path test for the row count check baseline,"
                        + " regardless of the configured operations, so there is no"
                        + " configuration under which properties silently fail to apply.")
                .isEqualTo(50);
    }

    @Test
    void testBeforeTest_propertiesConfiguredWithNoneSetupAndTesterConnectionNull_doesNotThrow()
            throws Exception
    {
        final DbUnitConfig config =
                WithPropertiesAndSetupNone.class.getAnnotation(DbUnitConfig.class);
        final DbUnitSetup setup =
                WithPropertiesAndSetupNone.class.getAnnotation(DbUnitSetup.class);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(WithPropertiesAndSetupNone.class, config, null, setup, null, null, null);
        when(tester.getConnection()).thenReturn(null);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, null);

        assertThatCode(() ->
        {
            executor.beforeTest();
            executor.afterTest(false);
        }).as("@DbUnitProperty values, a NONE setup operation, and a tester with no connection"
                + " (a test double) together must be tolerated - the properties reach nothing,"
                + " without a NullPointerException.")
                .doesNotThrowAnyException();
        verify(tester).onSetup();
    }

    @Test
    void testGetConnection_invalidPropertyValue_throwsIllegalStateExceptionNotRawDatabaseUnitException()
            throws Exception
    {
        final DbUnitConfig config = WithInvalidProperty.class.getAnnotation(DbUnitConfig.class);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(WithInvalidProperty.class, config, null, null, null, null, null);
        when(tester.getConnection()).thenReturn(connection);
        when(connection.getConfig()).thenReturn(new DatabaseConfig());
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, null);

        assertThatThrownBy(executor::getConnection)
                .as("An invalid @DbUnitProperty value applied on the setup/teardown path - via"
                        + " getConnection()/the installed listener, not"
                        + " DefaultPrepAndExpectedTestCase's own setUpDatabaseConfig() - must"
                        + " be reported clearly, not left as a raw DatabaseUnitException"
                        + " surfacing from deep inside DatabaseConfig.")
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("@DbUnitProperty");
    }

    @Test
    void testAfterTest_keptConnectionWithProperties_putsReplacedValuesBack() throws Exception
    {
        final DbUnitConfig config =
                WithPropertiesOnKeptConnection.class.getAnnotation(DbUnitConfig.class);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(WithPropertiesOnKeptConnection.class, config, null, null, null, null, null);
        final DatabaseConfig realConfig = new DatabaseConfig();
        when(tester.getConnection()).thenReturn(connection);
        when(connection.getConfig()).thenReturn(realConfig);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, null);
        executor.beforeTest();
        assertThat(realConfig.getProperty(DatabaseConfig.PROPERTY_BATCH_SIZE))
                .as("The property must be in force while the test runs.").isEqualTo(50);

        executor.afterTest(false);

        assertThat(realConfig.getProperty(DatabaseConfig.PROPERTY_BATCH_SIZE))
                .as("A connection kept open past the test must not carry the test's"
                        + " @DbUnitProperty values into whatever uses it next.")
                .isEqualTo(new DatabaseConfig().getProperty(DatabaseConfig.PROPERTY_BATCH_SIZE));
    }

    @Test
    void testAfterTest_testersListenerSetTheSamePropertyFirst_putsBackTheListenersValue()
            throws Exception
    {
        final DbUnitConfig config =
                WithPropertiesOnKeptConnection.class.getAnnotation(DbUnitConfig.class);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(WithPropertiesOnKeptConnection.class, config, null, null, null, null, null);
        final DatabaseConfig realConfig = new DatabaseConfig();
        when(tester.getConnection()).thenReturn(connection);
        when(connection.getConfig()).thenReturn(realConfig);
        final IOperationListener testersListener = new IOperationListener()
        {
            @Override
            public void connectionRetrieved(final IDatabaseConnection retrieved)
            {
                retrieved.getConfig().setProperty(DatabaseConfig.PROPERTY_BATCH_SIZE, 10);
            }

            @Override
            public void operationSetUpFinished(final IDatabaseConnection retrieved)
            {
            }

            @Override
            public void operationTearDownFinished(final IDatabaseConnection retrieved)
            {
            }
        };
        when(tester.getOperationListener()).thenReturn(testersListener);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, null);
        executor.beforeTest();

        executor.afterTest(false);

        assertThat(realConfig.getProperty(DatabaseConfig.PROPERTY_BATCH_SIZE))
                .as("The tester's own listener is the documented place to configure a"
                        + " connection, so what it set - not dbUnit's default - is what the"
                        + " @DbUnitProperty value replaced and what must be put back.")
                .isEqualTo(10);
    }

    @Test
    void testReleaseIfAfterTestDidNotRun_keptConnectionWithPropertiesResolved_putsReplacedValuesBack()
            throws Exception
    {
        final DbUnitConfig config =
                WithPropertiesOnKeptConnection.class.getAnnotation(DbUnitConfig.class);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(WithPropertiesOnKeptConnection.class, config, null, null, null, null, null);
        final DatabaseConfig realConfig = new DatabaseConfig();
        when(tester.getConnection()).thenReturn(connection);
        when(connection.getConfig()).thenReturn(realConfig);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, null);
        executor.getConnection();

        executor.releaseIfAfterTestDidNotRun();

        assertThat(realConfig.getProperty(DatabaseConfig.PROPERTY_BATCH_SIZE))
                .as("A @BeforeEach that fails after a connection parameter resolved the"
                        + " connection must not leave the @DbUnitProperty values on a connection"
                        + " kept open past the test.")
                .isEqualTo(new DatabaseConfig().getProperty(DatabaseConfig.PROPERTY_BATCH_SIZE));
    }

    @Test
    void testGetConnection_expectedPathWithProperties_leavesApplyingAndRestoringToTheTestCase()
            throws Exception
    {
        final DbUnitConfig config =
                WithPropertiesAndExpected.class.getAnnotation(DbUnitConfig.class);
        final DbUnitExpected expected =
                WithPropertiesAndExpected.class.getAnnotation(DbUnitExpected.class);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(WithPropertiesAndExpected.class, config, null, null, expected, null, null);
        final DatabaseConfig realConfig = new DatabaseConfig();
        lenient().when(connection.getConfig()).thenReturn(realConfig);
        final DefaultPrepAndExpectedTestCase mockTestCase =
                mock(DefaultPrepAndExpectedTestCase.class);
        when(mockTestCase.getReusableConnection()).thenReturn(connection);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, mockTestCase);

        executor.getConnection();

        assertThat(realConfig.getProperty(DatabaseConfig.PROPERTY_BATCH_SIZE))
                .as("On the prep/expected path the test case applies the values to the"
                        + " connection it owns and puts them back when it finishes; the executor"
                        + " applying them as well would record the test case's values as the"
                        + " ones to restore and leave them on the connection.")
                .isEqualTo(new DatabaseConfig().getProperty(DatabaseConfig.PROPERTY_BATCH_SIZE));
    }

    @Test
    void testAfterTest_testersListenerWrappedMidTest_finishedExecutorsListenerAppliesNothingLater()
            throws Exception
    {
        final DbUnitConfig config =
                WithPropertiesOnKeptConnection.class.getAnnotation(DbUnitConfig.class);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(WithPropertiesOnKeptConnection.class, config, null, null, null, null, null);
        final DatabaseConfig realConfig = new DatabaseConfig();
        when(tester.getConnection()).thenReturn(connection);
        when(connection.getConfig()).thenReturn(realConfig);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, null);
        final ArgumentCaptor<IOperationListener> installed =
                ArgumentCaptor.forClass(IOperationListener.class);
        verify(tester).setOperationListener(installed.capture());
        final IOperationListener wrapper =
                new ConnectionPreservingOperationListener(installed.getValue());
        when(tester.getOperationListener()).thenReturn(wrapper);
        executor.beforeTest();
        executor.afterTest(false);

        wrapper.connectionRetrieved(connection);

        assertThat(realConfig.getProperty(DatabaseConfig.PROPERTY_BATCH_SIZE))
                .as("A test that wrapped the tester's listener keeps the finished executor's"
                        + " listener in the chain; it must not apply that test's values to the"
                        + " next test's connection, where nothing would put them back.")
                .isEqualTo(new DatabaseConfig().getProperty(DatabaseConfig.PROPERTY_BATCH_SIZE));
    }

    @Test
    void testGetConnection_expectedPathBeforeBeforeTest_connectionAlreadyHasTheAnnotationProperties()
            throws Exception
    {
        final DbUnitConfig config =
                WithPropertiesAndExpected.class.getAnnotation(DbUnitConfig.class);
        final DbUnitExpected expected =
                WithPropertiesAndExpected.class.getAnnotation(DbUnitExpected.class);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(WithPropertiesAndExpected.class, config, null, null, expected, null, null);
        final DatabaseConfig realConfig = new DatabaseConfig();
        when(tester.getConnection()).thenReturn(connection);
        when(connection.getConfig()).thenReturn(realConfig);
        stubOpenJdbcConnection();
        final DefaultPrepAndExpectedTestCase testCase =
                new DefaultPrepAndExpectedTestCase(new FlatXmlDataFileLoader(), tester);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, testCase);

        executor.getConnection();

        assertThat(realConfig.getProperty(DatabaseConfig.PROPERTY_BATCH_SIZE))
                .as("A @BeforeEach parameter resolves the connection before beforeTest() runs,"
                        + " and must already see the @DbUnitProperty values the test declares.")
                .isEqualTo(50);
    }

    @Test
    void testReleaseIfAfterTestDidNotRun_expectedPathTestCaseWithOwnPropertiesAndEarlyConnection_putsReplacedValuesBack()
            throws Exception
    {
        final DbUnitExpected expected = WithExpected.class.getAnnotation(DbUnitExpected.class);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(WithExpected.class, null, null, null, expected, null, null);
        final DatabaseConfig realConfig = new DatabaseConfig();
        when(tester.getConnection()).thenReturn(connection);
        when(connection.getConfig()).thenReturn(realConfig);
        stubOpenJdbcConnection();
        final DefaultPrepAndExpectedTestCase testCase =
                new DefaultPrepAndExpectedTestCase(new FlatXmlDataFileLoader(), tester, false);
        final Properties ownProperties = new Properties();
        ownProperties.setProperty("batchSize", "50");
        testCase.setDatabaseConfigProperties(ownProperties);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, testCase);
        executor.getConnection();
        assertThat(realConfig.getProperty(DatabaseConfig.PROPERTY_BATCH_SIZE))
                .as("The test case's own property must be in force on the early connection.")
                .isEqualTo(50);

        executor.releaseIfAfterTestDidNotRun();

        assertThat(realConfig.getProperty(DatabaseConfig.PROPERTY_BATCH_SIZE))
                .as("A @BeforeEach that fails after resolving the connection never reaches"
                        + " cleanupData(), so the test case's values must be put back here, not"
                        + " left on a connection kept past the test.")
                .isEqualTo(new DatabaseConfig().getProperty(DatabaseConfig.PROPERTY_BATCH_SIZE));
    }

    @Test
    void testReleaseIfAfterTestDidNotRun_releaseAndUndoBothFail_undoFailureIsSuppressedOnTheReleaseFailure()
            throws Exception
    {
        final DbUnitConfig config =
                WithThrowingUndoTestCase.class.getAnnotation(DbUnitConfig.class);
        final DbUnitExpected expected =
                WithThrowingUndoTestCase.class.getAnnotation(DbUnitExpected.class);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration.from(
                WithThrowingUndoTestCase.class, config, null, null, expected, null, null);
        when(tester.getConnection()).thenReturn(connection);
        stubOpenJdbcConnection();
        final SQLException closeFailure = new SQLException("Close failed on purpose.");
        doThrow(closeFailure).when(connection).close();
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, null);
        executor.getConnection();

        final Throwable thrown = catchThrowable(executor::releaseIfAfterTestDidNotRun);

        assertThat(thrown).as("The failure to close the connection is the one that surfaces.")
                .isSameAs(closeFailure);
        assertThat(thrown.getSuppressed())
                .as("A failure undoing the configuration must ride along, not replace it.")
                .hasSize(1);
    }

    @Test
    void testAfterTest_restoringTesterStateFails_stillUndoesTheTestCaseConfiguration()
            throws Exception
    {
        final DbUnitSetup setup = WithSetupNoPrep.class.getAnnotation(DbUnitSetup.class);
        final DbUnitExpected expected = WithExpected.class.getAnnotation(DbUnitExpected.class);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(WithExpected.class, null, null, setup, expected, null, null);
        // A DefaultPrepAndExpectedTestCase mock, so the properties accessors count as overridden.
        final DefaultPrepAndExpectedTestCase injected = mock(DefaultPrepAndExpectedTestCase.class);
        doNothing().doThrow(new IllegalStateException("Restore failed on purpose.")).when(tester)
                .setSetUpOperation(any());
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, injected);
        executor.beforeTest();

        assertThatThrownBy(() -> executor.afterTest(false))
                .as("The tester state restore failure must surface.")
                .isInstanceOf(IllegalStateException.class);

        verify(injected).setDatabaseConfigProperties(null);
    }

    @Test
    void testConstructor_secondExecutorSharesTesterAlreadyWrappingProperties_appliesPropertiesOnlyOnce()
            throws Exception
    {
        final DbUnitConfig config = WithProperties.class.getAnnotation(DbUnitConfig.class);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(WithProperties.class, config, null, null, null, null, null);
        final DatabaseConfig realConfig = spy(new DatabaseConfig());
        when(connection.getConfig()).thenReturn(realConfig);
        final IOperationListener originalListener = mock(IOperationListener.class);
        when(tester.getOperationListener()).thenReturn(originalListener);
        final ArgumentCaptor<IOperationListener> listenerCaptor =
                ArgumentCaptor.forClass(IOperationListener.class);

        new AnnotatedTestExecutor(configuration, tester, null);
        verify(tester).setOperationListener(listenerCaptor.capture());
        when(tester.getOperationListener()).thenReturn(listenerCaptor.getValue());

        new AnnotatedTestExecutor(configuration, tester, null);
        verify(tester, times(2)).setOperationListener(listenerCaptor.capture());

        listenerCaptor.getValue().connectionRetrieved(connection);

        // The second executor's wrapper must delegate straight through to the tester's
        // original listener instead of nesting on top of the first executor's wrapper, so a
        // shared tester does not grow one listener layer - and one redundant property
        // application - per test.
        verify(realConfig, times(1)).setPropertiesByString(any());
        verify(originalListener).connectionRetrieved(connection);
    }

    @Test
    void testBeforeTest_expectedPathWithProperties_appliesPropertiesToInjectedTestCase()
            throws Exception
    {
        final DbUnitConfig config =
                WithPropertiesAndExpected.class.getAnnotation(DbUnitConfig.class);
        final DbUnitExpected expected =
                WithPropertiesAndExpected.class.getAnnotation(DbUnitExpected.class);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(WithPropertiesAndExpected.class, config, null, null, expected, null, null);
        // A DefaultPrepAndExpectedTestCase mock, not a bare interface mock: Mockito's default
        // answer calls the interface's own no-op default methods (setDatabaseConfigProperties()
        // among them) rather than overriding them, so a bare PrepAndExpectedTestCase mock is
        // indistinguishable from a genuinely non-overriding implementation - see
        // applyDatabaseConfigProperties()'s IllegalStateException tests below for that case.
        final DefaultPrepAndExpectedTestCase mockTestCase =
                mock(DefaultPrepAndExpectedTestCase.class);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, mockTestCase);

        executor.beforeTest();

        final ArgumentCaptor<Properties> captor = ArgumentCaptor.forClass(Properties.class);
        verify(mockTestCase).setDatabaseConfigProperties(captor.capture());
        assertThat(captor.getValue().getProperty(DatabaseConfig.PROPERTY_BATCH_SIZE))
                .as("@DbUnitProperty values must reach the prep/expected path's injected"
                        + " PrepAndExpectedTestCase - the setup/teardown path's"
                        + " installOperationListener() is never triggered by"
                        + " setupData()/verifyData()/cleanupData().")
                .isEqualTo("50");
    }

    @Test
    void testBeforeTest_expectedPathPropertiesConfiguredAndTestCaseDoesNotOverrideSetter_throwsIllegalStateException()
            throws Exception
    {
        final DbUnitConfig config =
                WithPropertiesAndExpected.class.getAnnotation(DbUnitConfig.class);
        final DbUnitExpected expected =
                WithPropertiesAndExpected.class.getAnnotation(DbUnitExpected.class);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(WithPropertiesAndExpected.class, config, null, null, expected, null, null);
        final PrepAndExpectedTestCase nonOverridingTestCase =
                new RecordingPrepAndExpectedTestCase(mock(DataFileLoader.class), tester, true);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, nonOverridingTestCase);

        assertThatThrownBy(executor::beforeTest)
                .as("@DbUnitProperty values the injected test case cannot apply must fail"
                        + " loudly, since the prep/expected path has no other route to the"
                        + " connection at all - a silent no-op here would leave them applied"
                        + " nowhere.")
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("@DbUnitProperty")
                .hasMessageContaining(RecordingPrepAndExpectedTestCase.class.getName());
    }

    @Test
    void testBeforeTest_expectedPathSubclassOverridesSetUpDatabaseConfig_warnsPropertiesMayNotApply()
            throws Exception
    {
        // A DefaultPrepAndExpectedTestCase subclass overriding setUpDatabaseConfig() - the
        // pre-3.6.0 way to configure a DatabaseConfig - drops @DbUnitProperty values unless the
        // override calls super.setUpDatabaseConfig(config), since that hook is where they are
        // applied. Reflection cannot see whether super is called, so warn rather than fail.
        final DbUnitConfig config =
                WithPropertiesAndExpected.class.getAnnotation(DbUnitConfig.class);
        final DbUnitExpected expected =
                WithPropertiesAndExpected.class.getAnnotation(DbUnitExpected.class);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration.from(
                WithPropertiesAndExpected.class, config, null, null, expected, null, null);
        final PrepAndExpectedTestCase overriding =
                new OverridesSetUpDatabaseConfigTestCase(tester);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, overriding);
        final Logger configurerLogger =
                (Logger) LoggerFactory.getLogger(InjectedTestCaseConfigurer.class);
        final ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        configurerLogger.addAppender(appender);
        try
        {
            executor.beforeTest();

            assertThat(appender.list)
                    .filteredOn(event -> event.getLevel() == Level.WARN)
                    .as("A DefaultPrepAndExpectedTestCase subclass overriding"
                            + " setUpDatabaseConfig() alongside @DbUnitProperty must be warned"
                            + " that the values apply only if the override calls super.")
                    .hasSize(1)
                    .allSatisfy(event -> assertThat(event.getFormattedMessage())
                            .contains("setUpDatabaseConfig").contains("super"));
        } finally
        {
            configurerLogger.detachAppender(appender);
        }
    }

    @Test
    void testBeforeTest_expectedPathDefaultTestCaseWithProperties_doesNotWarnAboutSetUpDatabaseConfig()
            throws Exception
    {
        // A plain DefaultPrepAndExpectedTestCase (no setUpDatabaseConfig override) applies
        // @DbUnitProperty values through its own setUpDatabaseConfig - no trap, no warning.
        final DbUnitConfig config =
                WithPropertiesAndExpected.class.getAnnotation(DbUnitConfig.class);
        final DbUnitExpected expected =
                WithPropertiesAndExpected.class.getAnnotation(DbUnitExpected.class);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration.from(
                WithPropertiesAndExpected.class, config, null, null, expected, null, null);
        final DefaultPrepAndExpectedTestCase plain = mock(DefaultPrepAndExpectedTestCase.class);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, plain);
        final Logger configurerLogger =
                (Logger) LoggerFactory.getLogger(InjectedTestCaseConfigurer.class);
        final ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        configurerLogger.addAppender(appender);
        try
        {
            executor.beforeTest();

            assertThat(appender.list)
                    .filteredOn(event -> event.getLevel() == Level.WARN)
                    .as("A plain DefaultPrepAndExpectedTestCase must not trip the"
                            + " setUpDatabaseConfig-override warning.")
                    .isEmpty();
        } finally
        {
            configurerLogger.detachAppender(appender);
        }
    }

    @Test
    void testBeforeTest_expectedPathNoPropertiesAndTestCaseDoesNotOverrideSetter_doesNotThrow()
            throws Exception
    {
        final DbUnitExpected expected = WithExpected.class.getAnnotation(DbUnitExpected.class);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(WithExpected.class, null, null, null, expected, null, null);
        final PrepAndExpectedTestCase nonOverridingTestCase =
                new RecordingPrepAndExpectedTestCase(mock(DataFileLoader.class), tester, true);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, nonOverridingTestCase);

        assertThatCode(executor::beforeTest)
                .as("No @DbUnitProperty values configured means nothing for a non-overriding"
                        + " test case to fail to apply.")
                .doesNotThrowAnyException();
    }

    @Test
    void testBeforeTest_expectedPathWithFailureHandler_appliesToInjectedTestCase()
            throws Exception
    {
        final DbUnitConfig config =
                WithFailureHandlerAndExpected.class.getAnnotation(DbUnitConfig.class);
        final DbUnitExpected expected =
                WithFailureHandlerAndExpected.class.getAnnotation(DbUnitExpected.class);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration.from(
                WithFailureHandlerAndExpected.class, config, null, null, expected, null, null);
        // A DefaultPrepAndExpectedTestCase mock, not a bare interface mock: Mockito's default
        // answer calls the interface's own no-op default methods (setFailureHandler() among
        // them) rather than overriding them, so a bare PrepAndExpectedTestCase mock is
        // indistinguishable from a genuinely non-overriding implementation - see
        // applyFailureHandler()'s IllegalStateException tests below for that case.
        final DefaultPrepAndExpectedTestCase mockTestCase =
                mock(DefaultPrepAndExpectedTestCase.class);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, mockTestCase);

        executor.beforeTest();

        final ArgumentCaptor<FailureHandler> captor =
                ArgumentCaptor.forClass(FailureHandler.class);
        verify(mockTestCase).setFailureHandler(captor.capture());
        assertThat(captor.getValue())
                .as("@DbUnitConfig.failureHandler() must be applied to the prep/expected"
                        + " path's injected PrepAndExpectedTestCase.")
                .isInstanceOf(DiffCollectingFailureHandler.class);
    }

    @Test
    void testBeforeTest_expectedPathNoFailureHandler_leavesTheInstancesOwnHandlerAlone()
            throws Exception
    {
        final DbUnitExpected expected = WithExpected.class.getAnnotation(DbUnitExpected.class);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(WithExpected.class, null, null, null, expected, null, null);
        final PrepAndExpectedTestCase mockTestCase =
                mock(PrepAndExpectedTestCase.class);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, mockTestCase);

        executor.beforeTest();

        // Nothing configured is not a request to change the handler an injected instance was
        // built with; a reused instance is protected from an earlier test's handler by
        // restoring it afterward, not by overwriting it here.
        verify(mockTestCase, never()).setFailureHandler(any());
    }

    @Test
    void testBeforeTest_expectedPathFailureHandlerConfiguredAndTestCaseDoesNotOverrideSetter_throwsIllegalStateException()
            throws Exception
    {
        final DbUnitConfig config =
                WithFailureHandlerAndExpected.class.getAnnotation(DbUnitConfig.class);
        final DbUnitExpected expected =
                WithFailureHandlerAndExpected.class.getAnnotation(DbUnitExpected.class);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(WithFailureHandlerAndExpected.class, config, null, null, expected, null,
                        null);
        final PrepAndExpectedTestCase nonOverridingTestCase =
                new RecordingPrepAndExpectedTestCase(mock(DataFileLoader.class), tester, true);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, nonOverridingTestCase);

        assertThatThrownBy(executor::beforeTest)
                .as("A DbUnitConfig.failureHandler() the injected DbUnitTestCase cannot apply"
                        + " must fail loudly, since it would otherwise silently keep dbUnit's"
                        + " own default handler instead.")
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("failureHandler")
                .hasMessageContaining(RecordingPrepAndExpectedTestCase.class.getName());
    }

    @Test
    void testBeforeTest_expectedPathNoFailureHandlerAndTestCaseDoesNotOverrideSetter_doesNotThrow()
            throws Exception
    {
        final DbUnitExpected expected = WithExpected.class.getAnnotation(DbUnitExpected.class);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(WithExpected.class, null, null, null, expected, null, null);
        final PrepAndExpectedTestCase nonOverridingTestCase =
                new RecordingPrepAndExpectedTestCase(mock(DataFileLoader.class), tester, true);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, nonOverridingTestCase);

        assertThatCode(executor::beforeTest)
                .as("No DbUnitConfig.failureHandler() configured means there is nothing for a"
                        + " non-overriding test case to fail to apply, so this must not throw.")
                .doesNotThrowAnyException();
    }

    @Test
    void testBeforeTest_expectedPathWithRowCountCheck_appliesOverrideToInjectedTestCase()
            throws Exception
    {
        final DbUnitExpected expected =
                WithExpectedAndRowCountCheck.class.getAnnotation(DbUnitExpected.class);
        final DbUnitRowCountCheck rowCountCheck =
                WithExpectedAndRowCountCheck.class.getAnnotation(DbUnitRowCountCheck.class);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration.from(
                WithExpectedAndRowCountCheck.class, null, null, null, expected, null,
                rowCountCheck);
        // A DefaultPrepAndExpectedTestCase mock, not a bare interface mock: Mockito's default
        // answer calls the interface's own no-op default methods
        // (setRowCountCheckOverride() among them) rather than overriding them, so a bare
        // PrepAndExpectedTestCase mock is indistinguishable from a genuinely non-overriding
        // implementation - see applyRowCountCheckOverride()'s IllegalStateException test below
        // for that case.
        final DefaultPrepAndExpectedTestCase mockTestCase =
                mock(DefaultPrepAndExpectedTestCase.class);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, mockTestCase);

        executor.beforeTest();

        verify(mockTestCase).setRowCountCheckOverride(true, new String[0]);
    }

    @Test
    void testBeforeTest_expectedPathRowCountCheckAndTesterConnectionNull_stillAppliesOverrideWithoutResolvingConnection()
            throws Exception
    {
        final DbUnitExpected expected =
                WithExpectedAndRowCountCheck.class.getAnnotation(DbUnitExpected.class);
        final DbUnitRowCountCheck rowCountCheck =
                WithExpectedAndRowCountCheck.class.getAnnotation(DbUnitRowCountCheck.class);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration.from(
                WithExpectedAndRowCountCheck.class, null, null, null, expected, null,
                rowCountCheck);
        final DefaultPrepAndExpectedTestCase mockTestCase =
                mock(DefaultPrepAndExpectedTestCase.class);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, mockTestCase);

        executor.beforeTest();

        // tester.getConnection() is unstubbed here, so would return null (e.g. a test double
        // with no real connection) if ever called; the override must still apply, proving it
        // needs no connection of this executor's own to build - the wasted-connection bug this
        // pass-through exists to fix.
        verify(mockTestCase).setRowCountCheckOverride(true, new String[0]);
        verify(tester, never()).getConnection();
    }

    @Test
    void testBeforeTest_expectedPathRowCountCheckDeclaredAndTestCaseDoesNotOverrideSetter_throwsIllegalStateException()
            throws Exception
    {
        final DbUnitExpected expected =
                WithExpectedAndRowCountCheck.class.getAnnotation(DbUnitExpected.class);
        final DbUnitRowCountCheck rowCountCheck =
                WithExpectedAndRowCountCheck.class.getAnnotation(DbUnitRowCountCheck.class);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration.from(
                WithExpectedAndRowCountCheck.class, null, null, null, expected, null,
                rowCountCheck);
        final PrepAndExpectedTestCase nonOverridingTestCase =
                new RecordingPrepAndExpectedTestCase(mock(DataFileLoader.class), tester, true);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, nonOverridingTestCase);

        assertThatThrownBy(executor::beforeTest)
                .as("@DbUnitRowCountCheck declared on a test case that cannot apply the"
                        + " override must fail loudly, since the check would otherwise"
                        + " silently never run for this test at all.")
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("DbUnitRowCountCheck")
                .hasMessageContaining(RecordingPrepAndExpectedTestCase.class.getName());
    }

    @Test
    void testBeforeTest_expectedPathNoRowCountCheck_neverTouchesTheOverride()
            throws Exception
    {
        final DbUnitExpected expected = WithExpected.class.getAnnotation(DbUnitExpected.class);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(WithExpected.class, null, null, null, expected, null, null);
        final PrepAndExpectedTestCase mockTestCase =
                mock(PrepAndExpectedTestCase.class);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, mockTestCase);

        executor.beforeTest();

        verify(mockTestCase, never()).setRowCountCheckOverride(anyBoolean(), any());
        verify(mockTestCase, never()).clearRowCountCheckOverride();
    }

    @Test
    void testBeforeTest_expectedPathNoProperties_leavesTheInstancesOwnPropertiesAlone()
            throws Exception
    {
        final DbUnitExpected expected = WithExpected.class.getAnnotation(DbUnitExpected.class);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(WithExpected.class, null, null, null, expected, null, null);
        final PrepAndExpectedTestCase mockTestCase =
                mock(PrepAndExpectedTestCase.class);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, mockTestCase);

        executor.beforeTest();

        verify(mockTestCase, never()).setDatabaseConfigProperties(any());
    }

    @Test
    void testAfterTest_expectedPathDeclaredFailureHandlerOnSharedInstance_restoresTheInstancesOwn()
            throws Exception
    {
        final DbUnitConfig config =
                WithFailureHandlerAndExpected.class.getAnnotation(DbUnitConfig.class);
        final DbUnitExpected expected =
                WithFailureHandlerAndExpected.class.getAnnotation(DbUnitExpected.class);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(WithFailureHandlerAndExpected.class, config, null, null, expected, null,
                        null);
        final DefaultPrepAndExpectedTestCase shared = spy(
                new DefaultPrepAndExpectedTestCase(new FlatXmlDataFileLoader(), tester, true));
        final FailureHandler ownHandler = new DefaultFailureHandler();
        shared.setFailureHandler(ownHandler);
        doNothing().when(shared).configureTest(any(PrepAndExpectedTestData.class));
        doNothing().when(shared).preTest();
        doNothing().when(shared).postTest(anyBoolean());
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, shared);

        executor.beforeTest();

        assertThat(shared.getFailureHandler())
                .as("The declared handler is in effect for the test.")
                .isInstanceOf(DiffCollectingFailureHandler.class);

        executor.afterTest(false);

        assertThat(shared.getFailureHandler())
                .as("A shared instance gets its own handler back, so the next method does not"
                        + " inherit this method's.")
                .isSameAs(ownHandler);
    }

    @Test
    void testAfterTest_expectedPathPostTestFailsOnSharedInstance_stillRestoresTheInstancesOwn()
            throws Exception
    {
        final DbUnitConfig config =
                WithFailureHandlerAndExpected.class.getAnnotation(DbUnitConfig.class);
        final DbUnitExpected expected =
                WithFailureHandlerAndExpected.class.getAnnotation(DbUnitExpected.class);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(WithFailureHandlerAndExpected.class, config, null, null, expected, null,
                        null);
        final DefaultPrepAndExpectedTestCase shared = spy(
                new DefaultPrepAndExpectedTestCase(new FlatXmlDataFileLoader(), tester, true));
        final FailureHandler ownHandler = new DefaultFailureHandler();
        shared.setFailureHandler(ownHandler);
        doNothing().when(shared).configureTest(any(PrepAndExpectedTestData.class));
        doNothing().when(shared).preTest();
        doThrow(new AssertionError("verify boom")).when(shared).postTest(anyBoolean());
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, shared);
        executor.beforeTest();

        assertThatThrownBy(() -> executor.afterTest(false)).isInstanceOf(AssertionError.class);

        assertThat(shared.getFailureHandler())
                .as("The instance's own handler is restored even when postTest() failed.")
                .isSameAs(ownHandler);
    }

    @Test
    void testBeforeTest_expectedPathInjectedTestCaseWithDataFileLoader_appliesToInjectedInstance()
            throws Exception
    {
        final DbUnitConfig config =
                WithDataFileLoaderAndExpected.class.getAnnotation(DbUnitConfig.class);
        final DbUnitExpected expected =
                WithDataFileLoaderAndExpected.class.getAnnotation(DbUnitExpected.class);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration.from(
                WithDataFileLoaderAndExpected.class, config, null, null, expected, null, null);
        // A DefaultPrepAndExpectedTestCase mock, not a bare interface mock: Mockito's default
        // answer calls the interface's own no-op default methods (setDataFileLoader() among
        // them) rather than overriding them, so a bare PrepAndExpectedTestCase mock is
        // indistinguishable from a genuinely non-overriding implementation - see
        // applyDataFileLoader()'s IllegalStateException test below for that case.
        final DefaultPrepAndExpectedTestCase mockTestCase =
                mock(DefaultPrepAndExpectedTestCase.class);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, mockTestCase);

        executor.beforeTest();

        // A @DbUnitTestCase-injected PrepAndExpectedTestCase must receive
        // @DbUnitConfig.dataFileLoader() the same way a freshly-constructed instance already
        // receives it through its constructor - otherwise a @DbUnitTestCase field built with
        // the no-arg constructor fails every test with "dataFileLoader is null".
        verify(mockTestCase).setDataFileLoader(any(FlatXmlDataFileLoader.class));
    }

    @Test
    void testBeforeTest_expectedPathDataFileLoaderConfiguredAndTestCaseDoesNotOverrideSetter_throwsIllegalStateException()
            throws Exception
    {
        final DbUnitConfig config =
                WithDataFileLoaderAndExpected.class.getAnnotation(DbUnitConfig.class);
        final DbUnitExpected expected =
                WithDataFileLoaderAndExpected.class.getAnnotation(DbUnitExpected.class);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(WithDataFileLoaderAndExpected.class, config, null, null, expected, null,
                        null);
        final PrepAndExpectedTestCase nonOverridingTestCase =
                new RecordingPrepAndExpectedTestCase(mock(DataFileLoader.class), tester, true);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, nonOverridingTestCase);

        assertThatThrownBy(executor::beforeTest)
                .as("A DbUnitConfig.dataFileLoader() the injected test case cannot apply must"
                        + " fail loudly instead of silently loading with whatever loader it"
                        + " was already constructed with.")
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("dataFileLoader")
                .hasMessageContaining(RecordingPrepAndExpectedTestCase.class.getName());
    }

    @Test
    void testBeforeTest_expectedPathDefaultDataFileLoaderAndTestCaseDoesNotOverrideSetter_doesNotThrow()
            throws Exception
    {
        final DbUnitExpected expected = WithExpected.class.getAnnotation(DbUnitExpected.class);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(WithExpected.class, null, null, null, expected, null, null);
        final PrepAndExpectedTestCase nonOverridingTestCase =
                new RecordingPrepAndExpectedTestCase(mock(DataFileLoader.class), tester, true);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, nonOverridingTestCase);

        assertThatCode(executor::beforeTest)
                .as("The default DbUnitConfig.dataFileLoader() means nothing for a"
                        + " non-overriding test case to fail to apply.")
                .doesNotThrowAnyException();
    }

    @Test
    void testBeforeTest_expectedPathInjectedTestCaseWithCloseConnectionAfterTestFalse_appliesToInjectedInstance()
            throws Exception
    {
        final DbUnitConfig config = WithCloseConnectionAfterTestFalseAndExpected.class
                .getAnnotation(DbUnitConfig.class);
        final DbUnitExpected expected = WithCloseConnectionAfterTestFalseAndExpected.class
                .getAnnotation(DbUnitExpected.class);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration.from(
                WithCloseConnectionAfterTestFalseAndExpected.class, config, null, null, expected,
                null, null);
        final PrepAndExpectedTestCase mockTestCase =
                mock(PrepAndExpectedTestCase.class);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, mockTestCase);

        executor.beforeTest();

        // A @DbUnitTestCase-injected PrepAndExpectedTestCase must receive
        // @DbUnitConfig.closeConnectionAfterTest() the same way a freshly-constructed instance
        // already receives it through its constructor - otherwise a shared
        // CachingConnectionProvider connection gets closed out from under other tests.
        verify(mockTestCase).setCloseConnectionAfterTest(false);
    }

    @Test
    void testBeforeTest_closeConnectionAfterTestFalseAndTestCaseDoesNotOverrideSetter_logsWarning()
            throws Exception
    {
        final DbUnitConfig config = WithCloseConnectionAfterTestFalseAndExpected.class
                .getAnnotation(DbUnitConfig.class);
        final DbUnitExpected expected = WithCloseConnectionAfterTestFalseAndExpected.class
                .getAnnotation(DbUnitExpected.class);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration.from(
                WithCloseConnectionAfterTestFalseAndExpected.class, config, null, null, expected,
                null, null);
        final PrepAndExpectedTestCase nonOverridingTestCase =
                new RecordingPrepAndExpectedTestCase(mock(DataFileLoader.class), tester, true);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, nonOverridingTestCase);
        final Logger configurerLogger =
                (Logger) LoggerFactory.getLogger(InjectedTestCaseConfigurer.class);
        final ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        configurerLogger.addAppender(appender);
        try
        {
            // Unlike the other @DbUnitConfig-driven setters, this executor's own connection
            // still honors closeConnectionAfterTest regardless, so this must not throw - only
            // warn - even though the injected test case cannot apply it to its own connection.
            executor.beforeTest();

            assertThat(appender.list)
                    .as("A DbUnitConfig.closeConnectionAfterTest() the injected test case"
                            + " cannot apply must log a warning naming it, since a shared"
                            + " connection could otherwise be closed out from under other"
                            + " tests with no diagnostic at all.")
                    .hasSize(1);
            assertThat(appender.list.get(0).getLevel())
                    .as("Must log at WARN, not throw - see the test's leading comment.")
                    .isEqualTo(Level.WARN);
            assertThat(appender.list.get(0).getFormattedMessage())
                    .contains(RecordingPrepAndExpectedTestCase.class.getName());
        } finally
        {
            configurerLogger.detachAppender(appender);
        }
    }

    @Test
    void testBeforeTest_closeConnectionAfterTestDefaultAndTestCaseDoesNotOverrideSetter_doesNotLogWarning()
            throws Exception
    {
        final DbUnitExpected expected = WithExpected.class.getAnnotation(DbUnitExpected.class);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(WithExpected.class, null, null, null, expected, null, null);
        final PrepAndExpectedTestCase nonOverridingTestCase =
                new RecordingPrepAndExpectedTestCase(mock(DataFileLoader.class), tester, true);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, nonOverridingTestCase);
        final Logger configurerLogger =
                (Logger) LoggerFactory.getLogger(InjectedTestCaseConfigurer.class);
        final ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        configurerLogger.addAppender(appender);
        try
        {
            executor.beforeTest();

            assertThat(appender.list)
                    .as("The default DbUnitConfig.closeConnectionAfterTest() (true) means"
                            + " nothing for a non-overriding test case to fail to apply, so"
                            + " this must not warn.")
                    .isEmpty();
        } finally
        {
            configurerLogger.detachAppender(appender);
        }
    }

    @Test
    void testBeforeTest_setupDeclaredWithoutPrepFiles_appliesOperationWithoutChangingDataSet()
            throws Exception
    {
        stubDisabledConnection();
        final DbUnitSetup setup = WithSetupNoPrep.class.getAnnotation(DbUnitSetup.class);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(WithSetupNoPrep.class, null, null, setup, null, null, null);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, null);

        executor.beforeTest();

        verify(tester, never()).setDataSet(any());
        verify(tester).setSetUpOperation(DatabaseOperation.NONE);
        verify(tester).onSetup();
    }

    @Test
    void testBeforeTest_bareSetupNoPrepAndTesterHasNoDataset_warnsBeforeOnSetup()
            throws Exception
    {
        final DbUnitSetup setup = WithBareSetupNoPrep.class.getAnnotation(DbUnitSetup.class);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(WithBareSetupNoPrep.class, null, null, setup, null, null, null);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, null);
        final Logger lifecycleLogger =
                (Logger) LoggerFactory.getLogger(SetupTeardownLifecycle.class);
        final ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        lifecycleLogger.addAppender(appender);
        try
        {
            executor.beforeTest();

            assertThat(appender.list)
                    .filteredOn(event -> event.getLevel() == Level.WARN)
                    .as("A bare @DbUnitSetup (resolves to CLEAN_INSERT) with no @DbUnitPrep and"
                            + " no dataset on the tester must warn - a built-in tester will fail"
                            + " in onSetup() - not fail silently or throw (a custom tester or"
                            + " test double may legitimately source its dataset elsewhere).")
                    .hasSize(1)
                    .allSatisfy(event -> assertThat(event.getFormattedMessage())
                            .contains("@DbUnitSetup").contains("NONE"));
        } finally
        {
            lifecycleLogger.detachAppender(appender);
        }
    }

    @Test
    void testBeforeTest_setupNoneNoPrepAndTesterHasNoDataset_doesNotWarn() throws Exception
    {
        final DbUnitSetup setup = WithSetupNoPrep.class.getAnnotation(DbUnitSetup.class);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(WithSetupNoPrep.class, null, null, setup, null, null, null);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, tester, null);
        final Logger lifecycleLogger =
                (Logger) LoggerFactory.getLogger(SetupTeardownLifecycle.class);
        final ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        lifecycleLogger.addAppender(appender);
        try
        {
            executor.beforeTest();

            assertThat(appender.list)
                    .filteredOn(event -> event.getLevel() == Level.WARN)
                    .as("@DbUnitSetup(operation = NONE) with no dataset is the documented"
                            + " suppress-the-tester's-dataset case and must not warn.")
                    .isEmpty();
        } finally
        {
            lifecycleLogger.detachAppender(appender);
        }
    }

    // ---- row count check baseline: piggybacking on onSetup()'s own connection ----

    @Test
    void testBeforeTest_realAbstractDatabaseTesterDefaultOperationsNoRowCountCheckDeclared_resolvesExactlyOneConnection()
            throws Exception
    {
        // A mocked IDatabaseTester (as almost every other test in this file uses) never
        // exercises this path at all: canPiggybackRowCountBaseline() only predicts a piggyback
        // for a real AbstractDatabaseTester, and a plain Mockito mock of the IDatabaseTester
        // interface is never an instanceof it. Only a real subclass - and a real connection,
        // since onSetup() actually runs CLEAN_INSERT against it - can prove the optimization
        // itself: that no @DbUnitRowCountCheck declared, plus AbstractDatabaseTester's own
        // default (CLEAN_INSERT) setup operation, resolves exactly one physical connection -
        // shared between the row count check baseline and onSetup() - not two.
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
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(AnnotatedTestExecutorTest.class, null, null, null, null, null, null);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, realTester, null);

        executor.beforeTest();
        executor.afterTest(false);

        assertThat(getConnectionCalls.get())
                .as("With no @DbUnitRowCountCheck declared and the tester's default CLEAN_INSERT"
                        + " setup operation (not NONE, so onSetup() retrieves a connection on"
                        + " its own), the row count check baseline must piggyback on that same"
                        + " connection instead of this executor eagerly resolving a second,"
                        + " wasted one - the same physical-connection count as before the row"
                        + " count check baseline existed at all.")
                .isEqualTo(1);
    }

    @Test
    void testBeforeAndAfterTest_multiplePrepFilesOnPiggybackEligibleTester_stillResolvesExactlyOneConnection()
            throws Exception
    {
        // Combining two @DbUnitPrep files reads the connection's
        // FEATURE_CASE_SENSITIVE_TABLE_NAMES - but on a real AbstractDatabaseTester whose own
        // onSetup() retrieves a connection the row count baseline can piggyback on, resolving
        // one here just for that feature would rule the piggyback out and cost a fresh-connection
        // tester (a plain JdbcDatabaseTester) a second physical connection every test. So the
        // multi-file combine yields to the piggyback and is finished with the case sensitivity of
        // the connection onSetup() retrieves - off here, so it merges prep.xml's ACCOUNT and
        // prep-lowercase.xml's account into one table and CLEAN_INSERT against the single
        // pre-created ACCOUNT table succeeds - and exactly one connection is resolved.
        final IDatabaseConnection sharedConnection = InMemoryDatabaseConnection.create("PUBLIC");
        try
        {
            sharedConnection.getConnection().createStatement()
                    .execute("CREATE TABLE ACCOUNT (ID INTEGER)");
            final AtomicInteger getConnectionCalls = new AtomicInteger();
            final AbstractDatabaseTester realTester = new AbstractDatabaseTester()
            {
                @Override
                public IDatabaseConnection getConnection()
                {
                    getConnectionCalls.incrementAndGet();
                    return sharedConnection;
                }
            };
            realTester.setDataSet(new DefaultDataSet());
            final DbUnitPrep prep =
                    WithTwoDifferentlyCasedPrepFiles.class.getAnnotation(DbUnitPrep.class);
            final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration.from(
                    WithTwoDifferentlyCasedPrepFiles.class, null, prep, null, null, null, null);
            final AnnotatedTestExecutor executor =
                    new AnnotatedTestExecutor(configuration, realTester, null);

            executor.beforeTest();
            executor.afterTest(false);

            assertThat(getConnectionCalls.get())
                    .as("A multi-file @DbUnitPrep combine must not resolve a second connection"
                            + " just to read FEATURE_CASE_SENSITIVE_TABLE_NAMES when onSetup() is"
                            + " about to retrieve one the row count baseline can piggyback on.")
                    .isEqualTo(1);
        } finally
        {
            sharedConnection.close();
        }
    }

    @Test
    void testBeforeAndAfterTest_multiplePrepFilesCaseSensitiveOnPiggybackEligibleTester_doesNotMergeDifferentlyCasedTables()
            throws Exception
    {
        // The route the row count baseline takes must not change how @DbUnitPrep files merge:
        // a tester whose onSetup() retrieves the connection on its own has none resolved when
        // the datasets are combined, so the combine is finished once onSetup() reports the
        // connection, with the case sensitivity that connection has - here on, which keeps
        // prep.xml's ACCOUNT and prep-lowercase.xml's account as two tables - and still with
        // exactly one connection.
        final IDatabaseConnection sharedConnection = InMemoryDatabaseConnection.create("PUBLIC");
        try
        {
            sharedConnection.getConfig()
                    .setFeature(DatabaseConfig.FEATURE_CASE_SENSITIVE_TABLE_NAMES, true);
            final AtomicReference<IDataSet> datasetOperatedOn = new AtomicReference<>();
            final DatabaseOperation recordingOperation = new DatabaseOperation()
            {
                @Override
                public void execute(final IDatabaseConnection connection, final IDataSet dataSet)
                {
                    datasetOperatedOn.set(dataSet);
                }
            };
            final AtomicInteger getConnectionCalls = new AtomicInteger();
            final AbstractDatabaseTester realTester = new AbstractDatabaseTester()
            {
                @Override
                public IDatabaseConnection getConnection()
                {
                    getConnectionCalls.incrementAndGet();
                    return sharedConnection;
                }

                @Override
                public DatabaseOperation getSetUpOperation()
                {
                    return recordingOperation;
                }
            };
            final DbUnitPrep prep =
                    WithTwoDifferentlyCasedPrepFiles.class.getAnnotation(DbUnitPrep.class);
            final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration.from(
                    WithTwoDifferentlyCasedPrepFiles.class, null, prep, null, null, null, null);
            final AnnotatedTestExecutor executor =
                    new AnnotatedTestExecutor(configuration, realTester, null);

            executor.beforeTest();
            executor.afterTest(false);

            assertThat(datasetOperatedOn.get().getTableNames())
                    .as("With case sensitive table names on, the setup operation must run on a"
                            + " dataset that keeps the two differently cased tables apart, as"
                            + " it does when a connection was resolved before the files were"
                            + " combined.")
                    .containsExactlyInAnyOrder("ACCOUNT", "account");
            assertThat(getConnectionCalls.get())
                    .as("Finishing the combine with the connection onSetup() retrieves must not"
                            + " resolve another one.")
                    .isEqualTo(1);
        } finally
        {
            sharedConnection.close();
        }
    }

    @Test
    void testBeforeTest_piggybackTrustedButTesterSwallowsTheListener_safetyNetCapturesBaselineAfterOnSetup()
            throws Exception
    {
        // canPiggybackBaselineOn() trusts a real AbstractDatabaseTester that does not override
        // onSetup() - but this one swallows setOperationListener(), so the executor's wrapper is
        // never installed and onSetup()'s executeOperation() notifies a fresh DefaultOperationListener
        // instead. The prediction was wrong; the after-onSetup() safety net must still leave a
        // baseline captured rather than silently skip the check.
        final AbstractDatabaseTester listenerSwallowingTester = new AbstractDatabaseTester()
        {
            @Override
            public void setOperationListener(final IOperationListener operationListener)
            {
                // deliberately drops the executor's wrapper
            }

            @Override
            public IDatabaseConnection getConnection() throws Exception
            {
                return InMemoryDatabaseConnection.create("PUBLIC");
            }
        };
        listenerSwallowingTester.setDataSet(new DefaultDataSet());
        final DbUnitRowCountCheck rowCountCheck =
                WithBareRowCountCheck.class.getAnnotation(DbUnitRowCountCheck.class);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration.from(
                AnnotatedTestExecutorTest.class, null, null, null, null, null, rowCountCheck);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, listenerSwallowingTester, null);

        assertThatCode(() ->
        {
            executor.beforeTest();
            executor.afterTest(false);
        }).as("The safety net captures the baseline from a connection of its own after"
                + " onSetup(), and the empty dataset means the verify still passes.")
                .doesNotThrowAnyException();
    }

    @Test
    void testBeforeTest_expectedPathWithoutVerifySpec_parsesEachExpectedFileOnceAndVerifiesItsTables()
            throws Exception
    {
        CountingFlatXmlDataFileLoader.loadedPaths.clear();
        final AbstractDatabaseTester realTester = new AbstractDatabaseTester()
        {
            @Override
            public IDatabaseConnection getConnection() throws Exception
            {
                return InMemoryDatabaseConnection.create("PUBLIC");
            }
        };
        final DbUnitConfig config =
                WithCountingLoaderAndExpected.class.getAnnotation(DbUnitConfig.class);
        final DbUnitExpected expected =
                WithCountingLoaderAndExpected.class.getAnnotation(DbUnitExpected.class);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration.from(
                WithCountingLoaderAndExpected.class, config, null, null, expected, null, null);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, realTester, null);

        executor.beforeTest();

        assertThat(CountingFlatXmlDataFileLoader.loadedPaths)
                .as("With no verify spec declared, the tables to verify come from the expected"
                        + " dataset the test case loads anyway, so a file is parsed once per"
                        + " test, not once to list its tables and again to compare.")
                .hasSize(1);
        final DefaultPrepAndExpectedTestCase testCase =
                (DefaultPrepAndExpectedTestCase) executor.getPrepAndExpectedTestCase();
        assertThat(testCase.getVerifyTableDefs())
                .as("One default definition is still derived per table of the expected dataset.")
                .extracting(VerifyTableDefinition::getTableName)
                .containsExactly("ACCOUNT", "CUSTOMER");
        executor.afterTest(true);
    }

    @Test
    void testBeforeAndAfterTest_realDefaultPrepAndExpectedTestCaseWithRowCountCheck_resolvesExactlyOneConnection()
            throws Exception
    {
        // A mocked DefaultPrepAndExpectedTestCase (as the other @DbUnitExpected +
        // @DbUnitRowCountCheck tests in this file use) never exercises
        // DBTestCase.getConnection()'s real behavior at all - only a real
        // DefaultPrepAndExpectedTestCase, driven by a real AbstractDatabaseTester whose
        // getConnection() returns a genuinely distinct physical connection (a fresh H2
        // in-memory database) each call, can prove the fix end to end: that @DbUnitExpected +
        // @DbUnitRowCountCheck together resolves exactly one connection - not the second,
        // wasted one applyRowCountCheckOverride() used to open just to read
        // PROPERTY_ROW_COUNTER before handing off to DefaultPrepAndExpectedTestCase's own,
        // separate connection. The expected dataset here is empty specifically so
        // verifyData() has no tables to compare, needing no real schema in the H2 database.
        final AtomicInteger getConnectionCalls = new AtomicInteger();
        final AbstractDatabaseTester realTester = new AbstractDatabaseTester()
        {
            @Override
            public IDatabaseConnection getConnection() throws Exception
            {
                getConnectionCalls.incrementAndGet();
                // Schema-qualified so table enumeration for the row count check baseline sees
                // only PUBLIC's (zero) tables, not H2's own INFORMATION_SCHEMA ones too.
                return InMemoryDatabaseConnection.create("PUBLIC");
            }
        };
        final DbUnitExpected expected =
                WithEmptyExpectedAndRowCountCheck.class.getAnnotation(DbUnitExpected.class);
        final DbUnitRowCountCheck rowCountCheck =
                WithEmptyExpectedAndRowCountCheck.class.getAnnotation(DbUnitRowCountCheck.class);
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration.from(
                WithEmptyExpectedAndRowCountCheck.class, null, null, null, expected, null,
                rowCountCheck);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, realTester, null);

        executor.beforeTest();
        executor.afterTest(false);

        assertThat(getConnectionCalls.get())
                .as("@DbUnitExpected + @DbUnitRowCountCheck together must resolve exactly one"
                        + " physical connection through the real DefaultPrepAndExpectedTestCase"
                        + " machinery - the same count as @DbUnitExpected alone costs - not a"
                        + " second one opened just to build the row count check override before"
                        + " handing it off.")
                .isEqualTo(1);
    }

    @Test
    void testBeforeTest_abstractDatabaseTesterOverridesOnSetup_capturesBaselineEagerlyBeforeOnSetup()
            throws Exception
    {
        // A subclass that overrides onSetup() is not guaranteed to route through
        // executeOperation() and notify the listener, and might apply the setup operation some
        // other way. canPiggybackRowCountBaseline() must decline it, so the baseline is captured
        // eagerly BEFORE onSetup() - a baseline captured afterward (as the after-the-fact safety
        // net would) already includes the rows onSetup() inserts, hiding the very leak the check
        // exists to catch. Here onSetup() bumps ACCOUNT 5 -> 6; the baseline must read 5.
        final AtomicInteger accountRows = new AtomicInteger(5);
        stubEnabledConnection("ACCOUNT");
        when(connection.getRowCount("ACCOUNT")).thenAnswer(invocation -> accountRows.get());
        final AbstractDatabaseTester overridingTester = new AbstractDatabaseTester()
        {
            @Override
            public void onSetup()
            {
                // applies its setup some other way than executeOperation() - here, it adds a row
                accountRows.set(6);
            }

            @Override
            public IDatabaseConnection getConnection() throws Exception
            {
                return tester.getConnection();
            }
        };
        final AnnotatedTestConfiguration configuration = AnnotatedTestConfiguration
                .from(AnnotatedTestExecutorTest.class, null, null, null, null, null, null);
        final AnnotatedTestExecutor executor =
                new AnnotatedTestExecutor(configuration, overridingTester, null);

        executor.beforeTest();
        final Throwable thrown = catchThrowable(() -> executor.afterTest(false));

        assertThat(thrown)
                .as("The baseline must be captured before onSetup() (reading ACCOUNT = 5), so"
                        + " the row onSetup() left behind (ACCOUNT = 6) is caught as a leak"
                        + " rather than folded into the baseline.")
                .isInstanceOf(UnexpectedRowCountException.class);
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
        when(connection.getConfig()).thenReturn(new DatabaseConfig());
        stubOpenJdbcConnection();
        return jdbcTester;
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
     * {@code rowCountCheckFeature}, so a caller testing whether an annotation or system
     * property overrides that feature states its base config explicitly, instead of
     * stubbing one value here and immediately re-stubbing another.
     */
    private void stubConnection(final boolean rowCountCheckFeature, final String... tableNames)
            throws Exception
    {
        when(tester.getConnection()).thenReturn(connection);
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

    // ---- fixtures ----

    @DbUnitPrep("prep.xml")
    static class WithPrep
    {
    }

    @DbUnitPrep({"prep.xml", "prep-lowercase.xml"})
    static class WithTwoDifferentlyCasedPrepFiles
    {
    }

    @DbUnitConfig(closeConnectionAfterTest = false)
    static class WithCloseConnectionAfterTestFalse
    {
    }

    @DbUnitConfig(closeConnectionAfterTest = false)
    @DbUnitExpected("expected.xml")
    static class WithCloseConnectionAfterTestFalseAndExpected
    {
    }

    @DbUnitConfig(closeConnectionAfterTest = false)
    @DbUnitSetup(operation = DbUnitOperation.NONE)
    static class WithCloseConnectionAfterTestFalseAndSetupNoPrep
    {
    }

    @DbUnitConfig(dataFileLoader = FlatXmlDataFileLoader.class)
    @DbUnitExpected("expected.xml")
    static class WithDataFileLoaderAndExpected
    {
    }

    @DbUnitSetup(operation = DbUnitOperation.NONE)
    static class WithSetupNoPrep
    {
    }

    @DbUnitSetup
    static class WithBareSetupNoPrep
    {
    }

    @DbUnitTearDown(operation = DbUnitOperation.DELETE_ALL)
    static class WithTearDown
    {
    }

    @DbUnitTearDown
    static class WithBareTearDown
    {
    }

    @DbUnitRowCountCheck
    static class WithBareRowCountCheck
    {
    }

    @DbUnitPrep("prep.xml")
    @DbUnitRowCountCheck
    static class WithPrepAndRowCountCheck
    {
    }

    @DbUnitRowCountCheck(exclude = "IGNORED_TABLE")
    static class WithExcludedTable
    {
    }

    @DbUnitRowCountCheck(enabled = false)
    static class WithDisabledRowCountCheck
    {
    }

    @DbUnitExpected("expected.xml")
    static class WithExpected
    {
    }

    @DbUnitExpected("only-the-injected-loader-reads.custom")
    static class WithOnlyTheInjectedLoaderReadableExpected
    {
    }

    @DbUnitExpected("expected.xml")
    @DbUnitRowCountCheck
    static class WithExpectedAndRowCountCheck
    {
    }

    @DbUnitExpected("empty-expected.xml")
    @DbUnitRowCountCheck
    static class WithEmptyExpectedAndRowCountCheck
    {
    }

    @DbUnitConfig(dataFileLoader = CountingFlatXmlDataFileLoader.class)
    @DbUnitExpected("expected.xml")
    static class WithCountingLoaderAndExpected
    {
    }

    /** Records every path it is asked to load, to prove how often a file is parsed. */
    public static class CountingFlatXmlDataFileLoader extends FlatXmlDataFileLoader
    {
        static final List<String> loadedPaths = new ArrayList<>();

        @Override
        public IDataSet load(final String filename)
        {
            loadedPaths.add(filename);
            return super.load(filename);
        }
    }

    @DbUnitConfig(prepAndExpectedTestCase = RecordingPrepAndExpectedTestCase.class)
    @DbUnitExpected("expected.xml")
    static class WithRecordingTestCase
    {
    }

    @DbUnitConfig(prepAndExpectedTestCase = NoMatchingConstructorTestCase.class)
    @DbUnitExpected("expected.xml")
    static class WithNoMatchingConstructorTestCase
    {
    }

    @DbUnitConfig(properties = @DbUnitProperty(name = "batchSize", value = "50"))
    static class WithProperties
    {
    }

    @DbUnitConfig(closeConnectionAfterTest = false,
            properties = @DbUnitProperty(name = "batchSize", value = "50"))
    static class WithPropertiesOnKeptConnection
    {
    }

    @DbUnitConfig(
            properties = @DbUnitProperty(name = "datatypeFactory", value = "not.a.real.ClassName"))
    static class WithInvalidProperty
    {
    }

    @DbUnitConfig(properties = @DbUnitProperty(name = "batchSize", value = "50"))
    @DbUnitSetup(operation = DbUnitOperation.NONE)
    static class WithPropertiesAndSetupNone
    {
    }

    @DbUnitConfig(properties = @DbUnitProperty(name = "batchSize", value = "50"))
    @DbUnitExpected("expected.xml")
    static class WithPropertiesAndExpected
    {
    }

    @DbUnitConfig(prepAndExpectedTestCase = ThrowingUndoTestCase.class)
    @DbUnitExpected("expected.xml")
    static class WithThrowingUndoTestCase
    {
    }

    /**
     * A constructible test case reporting and setting its properties, whose setter fails: the
     * undo step the configurer records for it throws.
     */
    public static class ThrowingUndoTestCase extends CachingConnectionPrepAndExpectedTestCase
    {
        public ThrowingUndoTestCase(final DataFileLoader dataFileLoader,
                final IDatabaseTester tester, final boolean closeConnectionAfterTest)
                throws Exception
        {
            super(dataFileLoader, tester, closeConnectionAfterTest);
        }

        @Override
        public Properties getDatabaseConfigProperties()
        {
            return null;
        }

        @Override
        public void setDatabaseConfigProperties(final Properties databaseConfigProperties)
        {
            throw new IllegalStateException("Undo failed on purpose.");
        }
    }

    @DbUnitConfig(prepAndExpectedTestCase = CachingConnectionPrepAndExpectedTestCase.class)
    @DbUnitExpected("expected.xml")
    static class WithConstructedCachingTestCase
    {
    }

    @DbUnitConfig(failureHandler = DiffCollectingFailureHandler.class)
    @DbUnitExpected("expected.xml")
    static class WithFailureHandlerAndExpected
    {
    }

    /**
     * A {@link DefaultPrepAndExpectedTestCase} subclass overriding {@code setUpDatabaseConfig()}
     * without calling {@code super} - the pre-3.6.0 pattern that silently drops
     * {@code @DbUnitProperty} values - with its lifecycle methods stubbed to no-ops so the test
     * only exercises {@code applyDatabaseConfigProperties()}'s warning, not a real database.
     */
    public static class OverridesSetUpDatabaseConfigTestCase extends DefaultPrepAndExpectedTestCase
    {
        OverridesSetUpDatabaseConfigTestCase(final IDatabaseTester tester)
        {
            super(new FlatXmlDataFileLoader(), tester, true);
        }

        @Override
        protected void setUpDatabaseConfig(final DatabaseConfig config)
        {
            // deliberately does NOT call super.setUpDatabaseConfig(config)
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
        public void postTest(final boolean verifyData)
        {
        }
    }

    /**
     * Records the constructor arguments and lifecycle calls it received, standing in for
     * {@link org.dbunit.DefaultPrepAndExpectedTestCase} so these tests do not need a real
     * database connection.
     */
    public static class RecordingPrepAndExpectedTestCase implements PrepAndExpectedTestCase
    {
        static RecordingPrepAndExpectedTestCase instance;
        static IDatabaseTester lastTester;
        static boolean lastCloseConnectionAfterTest;
        static boolean throwFromConstructor;

        boolean preTestCalled;
        boolean postTestCalled;

        public RecordingPrepAndExpectedTestCase(final DataFileLoader dataFileLoader,
                final IDatabaseTester tester, final boolean closeConnectionAfterTest)
        {
            if (throwFromConstructor)
            {
                throw new RuntimeException("simulated constructor failure");
            }
            instance = this;
            lastTester = tester;
            lastCloseConnectionAfterTest = closeConnectionAfterTest;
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
        }

        @Override
        public void preTest(final VerifyTableDefinition[] verifyTables,
                final String[] prepDataFiles, final String[] expectedDataFiles)
                throws Exception
        {
            configureTest(verifyTables, prepDataFiles, expectedDataFiles);
            preTest();
        }

        @Override
        public Object runTest(final VerifyTableDefinition[] verifyTables,
                final String[] prepDataFiles, final String[] expectedDataFiles,
                final org.dbunit.PrepAndExpectedTestCaseSteps testSteps) throws Exception
        {
            return null;
        }

        @Override
        public void postTest()
        {
        }

        @Override
        public void postTest(final boolean verifyData)
        {
            postTestCalled = true;
        }

        @Override
        public void verifyData()
        {
        }

        @Override
        public void cleanupData()
        {
        }

        @Override
        public IDataSet getPrepDataset()
        {
            return null;
        }

        @Override
        public IDataSet getExpectedDataset()
        {
            return null;
        }
    }

    /**
     * A {@link PrepAndExpectedTestCase} with only a no-arg constructor, lacking the
     * {@code (DataFileLoader, IDatabaseTester, boolean)} constructor shape that
     * {@link AnnotatedTestExecutor} requires when it constructs the configured class.
     */
    public static class NoMatchingConstructorTestCase implements PrepAndExpectedTestCase
    {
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
        public void preTest(final VerifyTableDefinition[] verifyTables,
                final String[] prepDataFiles, final String[] expectedDataFiles)
        {
        }

        @Override
        public Object runTest(final VerifyTableDefinition[] verifyTables,
                final String[] prepDataFiles, final String[] expectedDataFiles,
                final org.dbunit.PrepAndExpectedTestCaseSteps testSteps)
        {
            return null;
        }

        @Override
        public void postTest()
        {
        }

        @Override
        public void postTest(final boolean verifyData)
        {
        }

        @Override
        public void verifyData()
        {
        }

        @Override
        public void cleanupData()
        {
        }

        @Override
        public IDataSet getPrepDataset()
        {
            return null;
        }

        @Override
        public IDataSet getExpectedDataset()
        {
            return null;
        }
    }

    /**
     * A {@link PrepAndExpectedTestCase} that caches its {@code getReusableConnection()} result
     * the way a real one reused across test methods would, and overrides no {@code @DbUnitConfig}
     * setter - so a configured {@code @DbUnitProperty} makes {@code beforeExpectedTest()} fail
     * fast before {@code configureTest()}. Two constructors: one for direct injection in a test,
     * one {@code (DataFileLoader, IDatabaseTester, boolean)} so {@code AnnotatedTestExecutor}
     * can construct it from {@code @DbUnitConfig.prepAndExpectedTestCase}.
     */
    public static class CachingConnectionPrepAndExpectedTestCase
            extends RecordingPrepAndExpectedTestCase
    {
        private final IDatabaseConnection cached;
        boolean configureTestCalled;

        CachingConnectionPrepAndExpectedTestCase(final IDatabaseConnection cached)
        {
            super(new FlatXmlDataFileLoader(), null, true);
            this.cached = cached;
        }

        CachingConnectionPrepAndExpectedTestCase(final DataFileLoader dataFileLoader,
                final IDatabaseTester tester, final boolean closeConnectionAfterTest)
                throws Exception
        {
            super(dataFileLoader, tester, closeConnectionAfterTest);
            this.cached = tester.getConnection();
        }

        @Override
        public IDatabaseConnection getReusableConnection()
        {
            return cached;
        }

        @Override
        public void configureTest(final VerifyTableDefinition[] verifyTableDefinitions,
                final String[] prepDataFiles, final String[] expectedDataFiles)
        {
            configureTestCalled = true;
        }
    }

    /** A test instance with a {@code @DbUnitTestCase} field, as a test class declares one. */
    static class HasInjectedTestCase
    {
        @DbUnitTestCase
        final PrepAndExpectedTestCase testCase;

        HasInjectedTestCase(final PrepAndExpectedTestCase testCase)
        {
            this.testCase = testCase;
        }
    }

    /**
     * A recording test case that, like {@code DefaultPrepAndExpectedTestCase}, holds the tester it
     * is given and hands it back.
     */
    public static class TesterHoldingTestCase extends RecordingPrepAndExpectedTestCase
    {
        // What the connection is closed by when the tester is taken off: its own flag, as
        // DefaultPrepAndExpectedTestCase reads it then.
        Boolean closeConnectionAfterTestWhenTesterTakenOff;

        private IDatabaseTester databaseTester;
        private boolean closeConnectionAfterTest = true;

        TesterHoldingTestCase()
        {
            super(null, null, true);
        }

        @Override
        public IDatabaseTester getDatabaseTester()
        {
            return databaseTester;
        }

        @Override
        public void setDatabaseTester(final IDatabaseTester databaseTester)
        {
            if (databaseTester == null)
            {
                closeConnectionAfterTestWhenTesterTakenOff = closeConnectionAfterTest;
            }
            this.databaseTester = databaseTester;
        }

        @Override
        public boolean isCloseConnectionAfterTest()
        {
            return closeConnectionAfterTest;
        }

        @Override
        public void setCloseConnectionAfterTest(final boolean closeConnectionAfterTest)
        {
            this.closeConnectionAfterTest = closeConnectionAfterTest;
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
     * {@code AnnotatedTestExecutor} restores a shared tester between methods.
     */
    static class RecordingAbstractDatabaseTester extends AbstractDatabaseTester
    {
        final List<DatabaseOperation> setUpOperationsRun = new ArrayList<>();
        final List<DatabaseOperation> tearDownOperationsRun = new ArrayList<>();

        @Override
        public IDatabaseConnection getConnection()
        {
            return null;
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
