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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

import org.dbunit.AbstractDatabaseTester;
import org.dbunit.DataSourceDatabaseTester;
import org.dbunit.DefaultDatabaseTester;
import org.dbunit.IDatabaseTester;
import org.dbunit.IOperationListener;
import org.dbunit.JdbcDatabaseTester;
import org.dbunit.database.DatabaseConfig;
import org.dbunit.database.IDatabaseConnection;
import org.dbunit.database.InMemoryDatabaseConnection;
import org.dbunit.database.connection.AutoCommitOffWarning;
import org.dbunit.database.connection.LeftOpenConnectionWarning;
import org.dbunit.database.rowcount.ClearRowCountCheckSystemProperties;
import org.dbunit.database.rowcount.RowCountCheckConfiguration;
import org.dbunit.database.rowcount.RowCountCheckNotRunWarning;
import org.dbunit.dataset.DefaultDataSet;
import org.dbunit.dataset.IDataSet;
import org.dbunit.operation.DatabaseOperation;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.slf4j.LoggerFactory;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

/**
 * Tests the warnings that {@link DbUnitExtension} gives about its tester's connections, with a
 * real tester over an in-memory H2 database, and about a Spring test transaction, with a
 * stand-in for Spring.
 */
@ClearRowCountCheckSystemProperties
class DbUnitExtensionWarningsTest
{
    private static final String H2_DRIVER = "org.h2.Driver";

    private static final AtomicInteger DATABASE_COUNTER = new AtomicInteger();

    private final Logger dbUnitLogger = (Logger) LoggerFactory.getLogger("org.dbunit");
    private final ListAppender<ILoggingEvent> appender = new ListAppender<>();
    private final List<String> operations = new ArrayList<>();
    private final List<Integer> operationsRunWhenSpringWasAsked = new ArrayList<>();
    private final List<IDatabaseConnection> testersConnections = new ArrayList<>();

    private boolean isInASpringTestTransaction;
    private boolean isTheTestersConnectionTransactionBound;

    private IDatabaseConnection connection;
    private DefaultDatabaseTester tester;
    private DbUnitExtension extension;

    @BeforeEach
    void setUp() throws Exception
    {
        appender.start();
        dbUnitLogger.addAppender(appender);
        connection = InMemoryDatabaseConnection.create();
        tester = new DefaultDatabaseTester(connection);
        tester.setDataSet(new DefaultDataSet());
        tester.setSetUpOperation(recordingOperation("setUp"));
        tester.setTearDownOperation(recordingOperation("tearDown"));
        extension = new DbUnitExtension(RowCountCheckNotRunWarning.forDbUnitExtension(),
                new SpringTestTransactionWarning(testClass -> this::askSpring,
                        testClass -> new AtomicBoolean(),
                        testersConnection -> isTheTestersConnectionTransactionBound));
    }

    @AfterEach
    void tearDown() throws Exception
    {
        dbUnitLogger.detachAppender(appender);
        appender.stop();
        connection.close();
        for (final IDatabaseConnection testersConnection : testersConnections)
        {
            testersConnection.close();
        }
    }

    @Test
    void testBeforeTestExecution_testersListenerTurnsTheRowCountCheckOn_warnsNamingTheTestClass()
            throws Exception
    {
        tester.setOperationListener(listenerSettingTheRowCountCheck(true));

        extension.beforeTestExecution(contextOf(new SampleTest(tester)));

        assertThat(warningsOf(RowCountCheckNotRunWarning.class))
                .as("The check is on for the connection the tester's setup runs on, after its"
                        + " listener configured it, and does not run for this test.")
                .singleElement().asString()
                .contains(SampleTest.class.getName(), "DbUnitExtension",
                        "DefaultPrepAndExpectedTestCase");
    }

    @Test
    void testBeforeTestExecution_rowCountCheckOnBySystemProperty_warns() throws Exception
    {
        System.setProperty(RowCountCheckConfiguration.DBUNIT_ROW_COUNT_CHECK, "true");
        tester.setOperationListener(listenerSettingTheRowCountCheck(false));

        extension.beforeTestExecution(contextOf(new SampleTest(tester)));

        assertThat(warningsOf(RowCountCheckNotRunWarning.class))
                .as("A build that turns the check on with the system property is the case the"
                        + " warning exists for.")
                .hasSize(1);
    }

    @Test
    void testBeforeTestExecution_rowCountCheckOff_logsNoWarning() throws Exception
    {
        tester.setOperationListener(listenerSettingTheRowCountCheck(false));

        extension.beforeTestExecution(contextOf(new SampleTest(tester)));

        assertThat(warningsOf(RowCountCheckNotRunWarning.class))
                .as("A test with the check off loses nothing.").isEmpty();
    }

    @Test
    void testAfterTestExecution_rowCountCheckOn_warns() throws Exception
    {
        tester.setOperationListener(listenerSettingTheRowCountCheck(true));

        extension.afterTestExecution(contextAfterTheSetupOf(tester));

        assertThat(warningsOf(RowCountCheckNotRunWarning.class))
                .as("The teardown's connection tells as much as the setup's, as for a test whose"
                        + " setup operation is NONE.")
                .hasSize(1);
    }

    @Test
    void testBeforeAndAfterTestExecution_rowCountCheckOn_runBothOperationsAndWarnOnce()
            throws Exception
    {
        tester.setOperationListener(listenerSettingTheRowCountCheck(true));

        extension.beforeTestExecution(contextOf(new SampleTest(tester)));
        extension.afterTestExecution(contextAfterTheSetupOf(tester));

        assertThat(operations).as("The warning must change nothing the tester does.")
                .containsExactly("setUp", "tearDown");
        assertThat(warningsOf(RowCountCheckNotRunWarning.class))
                .as("dbUnit warns once in the JVM.").hasSize(1);
    }

    @Test
    void testBeforeTestExecution_testCallsOnSetupItselfLater_warnsNotForThatCall()
            throws Exception
    {
        tester.setOperationListener(listenerSettingTheRowCountCheck(false));
        extension.beforeTestExecution(contextOf(new SampleTest(tester)));
        tester.setOperationListener(listenerSettingTheRowCountCheck(true));

        tester.onSetup();

        assertThat(warningsOf(RowCountCheckNotRunWarning.class))
                .as("Only the connections of the extension's own calls are checked; a test"
                        + " method that calls onSetup() itself is another case.")
                .isEmpty();
    }

    @Test
    void testBeforeTestExecution_springTransactionAndAConnectionOfItsOwn_warnsOnce()
            throws Exception
    {
        isInASpringTestTransaction = true;

        extension.beforeTestExecution(contextOf(new SampleTest(tester)));

        assertThat(warningsOf(SpringTestTransactionWarning.class))
                .as("Spring begins the transaction before the extension's setup and ends it"
                        + " after its teardown, and the transaction does not hold the tester's"
                        + " connection.")
                .singleElement().asString().isEqualTo(SampleTest.class.getName() + " runs in a"
                        + " Spring test-managed transaction, as a @Transactional test does, but its"
                        + " tester's onSetup() or onTearDown() took a connection that the"
                        + " transaction does not hold, so setup and teardown run outside the"
                        + " transaction. The teardown can then wait for the locks that the"
                        + " transaction holds on what the test method changed, and the transaction"
                        + " ends only after the teardown: the test fails at the database's lock"
                        + " timeout, or, on a database without one, such as PostgreSQL by default,"
                        + " waits forever. Build the tester on a TransactionAwareDataSourceProxy"
                        + " over the transaction manager's DataSource, so setup and teardown join"
                        + " the transaction and roll back with it, or remove @Transactional. dbUnit"
                        + " logs this warning once for a test class. See"
                        + " https://dbunit.github.io/dbunit-extension/testcases/DbUnitExtension.html");
        assertThat(operationsRunWhenSpringWasAsked)
                .as("The extension asks Spring once, before the setup operation runs on the"
                        + " connection, so the warning is in the log when the test hangs.")
                .containsExactly(0);
        assertThat(operations).as("The warning must change nothing the tester does.")
                .containsExactly("setUp");
    }

    @Test
    void testBeforeTestExecution_springTransactionAndATransactionBoundConnection_logsNoSpringWarning()
            throws Exception
    {
        isInASpringTestTransaction = true;
        isTheTestersConnectionTransactionBound = true;

        extension.beforeTestExecution(contextOf(new SampleTest(tester)));

        assertThat(warningsOf(SpringTestTransactionWarning.class))
                .as("A tester on the transaction's connection, as one on a"
                        + " TransactionAwareDataSourceProxy, runs its setup and teardown in the"
                        + " transaction, so its teardown waits for no lock of the transaction.")
                .isEmpty();
        assertThat(operations).as("The tester's setup still runs.").containsExactly("setUp");
    }

    @Test
    void testBeforeTestExecution_springTransactionAndNoneOperations_logsNoSpringWarning()
            throws Exception
    {
        isInASpringTestTransaction = true;
        tester.setSetUpOperation(DatabaseOperation.NONE);
        tester.setTearDownOperation(DatabaseOperation.NONE);

        extension.beforeTestExecution(contextOf(new SampleTest(tester)));
        extension.afterTestExecution(contextAfterTheSetupOf(tester));

        assertThat(warningsOf(SpringTestTransactionWarning.class))
                .as("A setup and teardown of NONE retrieve no connection and run nothing outside"
                        + " the transaction.")
                .isEmpty();
    }

    @Test
    void testAfterTestExecution_springTransactionAndAConnectionOfItsOwn_warnsBeforeTheTeardown()
            throws Exception
    {
        isInASpringTestTransaction = true;

        extension.afterTestExecution(contextAfterTheSetupOf(tester));

        assertThat(warningsOf(SpringTestTransactionWarning.class))
                .as("The teardown is where the tester's connection can wait for the locks of the"
                        + " transaction, so the teardown's connection warns too.")
                .singleElement().asString().contains(SampleTest.class.getName());
        assertThat(operationsRunWhenSpringWasAsked)
                .as("The extension asks Spring before the teardown operation runs.")
                .containsExactly(0);
    }

    @Test
    void testBeforeTestExecution_notInASpringTestTransaction_logsNoSpringWarning()
            throws Exception
    {
        extension.beforeTestExecution(contextOf(new SampleTest(tester)));

        assertThat(warningsOf(SpringTestTransactionWarning.class))
                .as("A test outside a Spring transaction has nothing to fear.").isEmpty();
    }

    @Test
    void testBeforeTestExecution_jdbcTesterWithoutProviderAndNoOpListener_warnsNamingTheWaysOut()
            throws Exception
    {
        final JdbcDatabaseTester jdbcTester = recordingJdbcTester();
        prepare(jdbcTester, IOperationListener.NO_OP_OPERATION_LISTENER);
        final SampleTest testInstance = new SampleTest(jdbcTester)
        {
        };

        extension.beforeTestExecution(contextOf(testInstance));

        assertThat(warningsOf(LeftOpenConnectionWarning.class))
                .as("A tester that opens a new connection on every call leaves each one open"
                        + " under the no-op listener, and nothing else closes it.")
                .singleElement().asString()
                .contains(testInstance.getClass().getName(), jdbcTester.getClass().getName(),
                        "onSetup()", "no-op", "CachingConnectionProvider",
                        "leaves the connections of its onSetup() and onTearDown() open")
                .doesNotContain("closeConnectionAfterTest");
        assertThat(operations).as("The warning must change nothing the tester does.")
                .containsExactly("setUp");
    }

    @Test
    void testBeforeTestExecution_newJdbcTesterWithNoOpListenerForEachTest_warnsOnceForTheClass()
            throws Exception
    {
        final Class<? extends SampleTest> testClass = new SampleTest(null)
        {
        }.getClass();

        for (int test = 0; test < 3; test++)
        {
            final JdbcDatabaseTester jdbcTester = recordingJdbcTester();
            prepare(jdbcTester, IOperationListener.NO_OP_OPERATION_LISTENER);
            extension.beforeTestExecution(contextOf(new SampleTest(jdbcTester), testClass));
        }

        assertThat(warningsOf(LeftOpenConnectionWarning.class))
                .as("A tester in an instance field is new for every test, and the test class"
                        + " is warned about once.")
                .hasSize(1);
    }

    @Test
    void testBeforeTestExecution_jdbcTesterWithTheDefaultListener_logsNoLeftOpenWarning()
            throws Exception
    {
        final JdbcDatabaseTester jdbcTester = recordingJdbcTester();
        prepare(jdbcTester, null);

        extension.beforeTestExecution(contextOf(new SampleTest(jdbcTester)
        {
        }));

        assertThat(warningsOf(LeftOpenConnectionWarning.class))
                .as("The default listener closes the connection after the operation.").isEmpty();
    }

    @Test
    void testBeforeAndAfterTestExecution_dataSourceTesterWithoutProviderAndNoOpListener_warns()
            throws Exception
    {
        final DataSourceDatabaseTester dataSourceTester = recordingDataSourceTester();
        prepare(dataSourceTester, IOperationListener.NO_OP_OPERATION_LISTENER);
        final SampleTest testInstance = new SampleTest(dataSourceTester)
        {
        };

        extension.beforeTestExecution(contextOf(testInstance));
        extension.afterTestExecution(
                contextAfterTheSetupOf(dataSourceTester, testInstance.getClass()));

        assertThat(warningsOf(LeftOpenConnectionWarning.class))
                .as("The teardown gets another connection of the database while the one of the"
                        + " setup is still open, so the data source hands out a new one each time.")
                .singleElement().asString()
                .contains(testInstance.getClass().getName(),
                        dataSourceTester.getClass().getName(), "onSetup()", "no-op",
                        "CachingConnectionProvider", "left a connection open; it is still open")
                .doesNotContain("closeConnectionAfterTest");
    }

    @Test
    void testBeforeTestExecution_connectionWithAutoCommitOff_warnsNamingTheTestClass()
            throws Exception
    {
        connection.getConnection().setAutoCommit(false);
        tester.setOperationListener(listenerSettingTheRowCountCheck(false));
        final SampleTest testInstance = new SampleTest(tester)
        {
        };

        extension.beforeTestExecution(contextOf(testInstance));

        assertThat(warningsOf(AutoCommitOffWarning.class))
                .as("dbUnit commits none of the setup's writes on a connection with autocommit"
                        + " off.")
                .singleElement().asString()
                .contains(testInstance.getClass().getName(),
                        "runs onSetup() and onTearDown() on has autocommit off.",
                        "once for a test class. See"
                                + " https://dbunit.github.io/dbunit-extension/connections.html"
                                + "#autocommit");
        assertThat(operations).as("The warning must change nothing the tester does.")
                .containsExactly("setUp");
    }

    @Test
    void testBeforeAndAfterTestExecution_newTesterWithAutoCommitOffForEachTest_warnsOnce()
            throws Exception
    {
        connection.getConnection().setAutoCommit(false);
        final Class<? extends SampleTest> testClass = new SampleTest(null)
        {
        }.getClass();

        for (int test = 0; test < 3; test++)
        {
            final DefaultDatabaseTester newTester = new DefaultDatabaseTester(connection);
            newTester.setDataSet(new DefaultDataSet());
            newTester.setOperationListener(listenerSettingTheRowCountCheck(false));
            extension.beforeTestExecution(contextOf(new SampleTest(newTester), testClass));
            extension.afterTestExecution(contextAfterTheSetupOf(newTester, testClass));
        }

        assertThat(warningsOf(AutoCommitOffWarning.class))
                .as("A tester in an instance field is new for every test, and the test class"
                        + " is warned about once.")
                .hasSize(1);
    }

    private List<String> warningsOf(final Class<?> loggerClass)
    {
        return appender.list.stream().filter(event -> event.getLevel() == Level.WARN)
                .filter(event -> event.getLoggerName().equals(loggerClass.getName()))
                .map(ILoggingEvent::getFormattedMessage).collect(Collectors.toList());
    }

    /**
     * Stands in for Spring's answer whether a test-managed transaction is active, and records
     * how many of the tester's operations had run when the extension asked.
     */
    private boolean askSpring()
    {
        operationsRunWhenSpringWasAsked.add(operations.size());
        return isInASpringTestTransaction;
    }

    private static ExtensionContext contextOf(final Object testInstance)
    {
        return contextOf(testInstance, testInstance.getClass());
    }

    /**
     * Returns the context of a test of the class, which a test instance of another class can
     * stand in for, as JUnit gives each test of a class a new instance of it.
     */
    private static ExtensionContext contextOf(final Object testInstance,
            final Class<?> testClass)
    {
        final ExtensionContext context = mock(ExtensionContext.class);
        final ExtensionContext.Store store = mock(ExtensionContext.Store.class);
        when(context.getStore(any(ExtensionContext.Namespace.class))).thenReturn(store);
        when(context.getTestInstance()).thenReturn(Optional.of(testInstance));
        doReturn(testClass).when(context).getRequiredTestClass();
        return context;
    }

    private static ExtensionContext contextAfterTheSetupOf(final IDatabaseTester databaseTester)
    {
        return contextAfterTheSetupOf(databaseTester, SampleTest.class);
    }

    private static ExtensionContext contextAfterTheSetupOf(final IDatabaseTester databaseTester,
            final Class<?> testClass)
    {
        final ExtensionContext context = mock(ExtensionContext.class);
        final ExtensionContext.Store store = mock(ExtensionContext.Store.class);
        when(context.getStore(any(ExtensionContext.Namespace.class))).thenReturn(store);
        when(store.get("databaseTester", IDatabaseTester.class)).thenReturn(databaseTester);
        doReturn(testClass).when(context).getRequiredTestClass();
        return context;
    }

    private static String newDatabaseUrl()
    {
        return "jdbc:h2:mem:dbunit_extension_warnings_" + DATABASE_COUNTER.incrementAndGet();
    }

    /**
     * Returns a tester that opens a new connection to a new in-memory database on every call,
     * and records each one, so that the test closes those the no-op listener leaves open.
     */
    private JdbcDatabaseTester recordingJdbcTester() throws ClassNotFoundException
    {
        return new JdbcDatabaseTester(H2_DRIVER, newDatabaseUrl())
        {
            @Override
            public IDatabaseConnection getConnection() throws Exception
            {
                return recorded(super.getConnection());
            }
        };
    }

    /**
     * Returns a tester that takes a new connection to a new in-memory database from its data
     * source on every call, and records each one.
     */
    private DataSourceDatabaseTester recordingDataSourceTester()
    {
        final JdbcDataSource dataSource = new JdbcDataSource();
        dataSource.setURL(newDatabaseUrl());
        return new DataSourceDatabaseTester(dataSource)
        {
            @Override
            public IDatabaseConnection getConnection() throws Exception
            {
                return recorded(super.getConnection());
            }
        };
    }

    private IDatabaseConnection recorded(final IDatabaseConnection testersConnection)
    {
        testersConnections.add(testersConnection);
        return testersConnection;
    }

    /**
     * Gives the tester an empty dataset, recording operations, and the listener, or keeps its
     * default listener for {@code null}.
     */
    private void prepare(final AbstractDatabaseTester databaseTester,
            final IOperationListener listener)
    {
        databaseTester.setDataSet(new DefaultDataSet());
        databaseTester.setSetUpOperation(recordingOperation("setUp"));
        databaseTester.setTearDownOperation(recordingOperation("tearDown"));
        if (listener != null)
        {
            databaseTester.setOperationListener(listener);
        }
    }

    /**
     * Returns a listener that sets the row count check feature on each connection and leaves
     * the connection open, so the setup and the teardown share it.
     */
    private static IOperationListener listenerSettingTheRowCountCheck(final boolean enabled)
    {
        return new IOperationListener()
        {
            @Override
            public void connectionRetrieved(final IDatabaseConnection retrieved)
            {
                retrieved.getConfig().setFeature(DatabaseConfig.FEATURE_ROW_COUNT_CHECK, enabled);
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
    }

    private DatabaseOperation recordingOperation(final String name)
    {
        return new DatabaseOperation()
        {
            @Override
            public void execute(final IDatabaseConnection operatedOn, final IDataSet dataSet)
            {
                operations.add(name);
            }
        };
    }

    static class SampleTest
    {
        final IDatabaseTester databaseTester;

        SampleTest(final IDatabaseTester databaseTester)
        {
            this.databaseTester = databaseTester;
        }
    }
}
