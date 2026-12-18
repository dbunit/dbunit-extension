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
import java.util.stream.Collectors;

import org.dbunit.DefaultDatabaseTester;
import org.dbunit.IDatabaseTester;
import org.dbunit.IOperationListener;
import org.dbunit.database.DatabaseConfig;
import org.dbunit.database.IDatabaseConnection;
import org.dbunit.database.InMemoryDatabaseConnection;
import org.dbunit.database.rowcount.ClearRowCountCheckSystemProperties;
import org.dbunit.database.rowcount.RowCountCheckConfiguration;
import org.dbunit.database.rowcount.RowCountCheckNotRunWarning;
import org.dbunit.dataset.DefaultDataSet;
import org.dbunit.dataset.IDataSet;
import org.dbunit.operation.DatabaseOperation;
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
 * real tester over an in-memory H2 database.
 */
@ClearRowCountCheckSystemProperties
class DbUnitExtensionWarningsTest
{
    private final Logger rowCountLogger =
            (Logger) LoggerFactory.getLogger(RowCountCheckNotRunWarning.class);
    private final ListAppender<ILoggingEvent> appender = new ListAppender<>();
    private final List<String> operations = new ArrayList<>();

    private IDatabaseConnection connection;
    private DefaultDatabaseTester tester;
    private DbUnitExtension extension;

    @BeforeEach
    void setUp() throws Exception
    {
        appender.start();
        rowCountLogger.addAppender(appender);
        connection = InMemoryDatabaseConnection.create();
        tester = new DefaultDatabaseTester(connection);
        tester.setDataSet(new DefaultDataSet());
        tester.setSetUpOperation(recordingOperation("setUp"));
        tester.setTearDownOperation(recordingOperation("tearDown"));
        extension = new DbUnitExtension(RowCountCheckNotRunWarning.forDbUnitExtension());
    }

    @AfterEach
    void tearDown() throws Exception
    {
        rowCountLogger.detachAppender(appender);
        appender.stop();
        connection.close();
    }

    @Test
    void testBeforeTestExecution_testersListenerTurnsTheRowCountCheckOn_warnsNamingTheTestClass()
            throws Exception
    {
        tester.setOperationListener(listenerSettingTheRowCountCheck(true));

        extension.beforeTestExecution(contextOf(new SampleTest(tester)));

        assertThat(warnings())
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

        assertThat(warnings()).as("A build that turns the check on with the system property is"
                + " the case the warning exists for.").hasSize(1);
    }

    @Test
    void testBeforeTestExecution_rowCountCheckOff_logsNoWarning() throws Exception
    {
        tester.setOperationListener(listenerSettingTheRowCountCheck(false));

        extension.beforeTestExecution(contextOf(new SampleTest(tester)));

        assertThat(warnings()).as("A test with the check off loses nothing.").isEmpty();
    }

    @Test
    void testAfterTestExecution_rowCountCheckOn_warns() throws Exception
    {
        tester.setOperationListener(listenerSettingTheRowCountCheck(true));

        extension.afterTestExecution(contextAfterTheSetupOf(tester));

        assertThat(warnings()).as("The teardown's connection tells as much as the setup's, as"
                + " for a test whose setup operation is NONE.").hasSize(1);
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
        assertThat(warnings()).as("dbUnit warns once in the JVM.").hasSize(1);
    }

    @Test
    void testBeforeTestExecution_testCallsOnSetupItselfLater_warnsNotForThatCall()
            throws Exception
    {
        tester.setOperationListener(listenerSettingTheRowCountCheck(false));
        extension.beforeTestExecution(contextOf(new SampleTest(tester)));
        tester.setOperationListener(listenerSettingTheRowCountCheck(true));

        tester.onSetup();

        assertThat(warnings()).as("Only the connections of the extension's own calls are"
                + " checked; a test method that calls onSetup() itself is another case.")
                .isEmpty();
    }

    private List<String> warnings()
    {
        return appender.list.stream().filter(event -> event.getLevel() == Level.WARN)
                .map(ILoggingEvent::getFormattedMessage).collect(Collectors.toList());
    }

    private static ExtensionContext contextOf(final Object testInstance)
    {
        final ExtensionContext context = mock(ExtensionContext.class);
        final ExtensionContext.Store store = mock(ExtensionContext.Store.class);
        when(context.getStore(any(ExtensionContext.Namespace.class))).thenReturn(store);
        when(context.getTestInstance()).thenReturn(Optional.of(testInstance));
        doReturn(testInstance.getClass()).when(context).getRequiredTestClass();
        return context;
    }

    private static ExtensionContext contextAfterTheSetupOf(final IDatabaseTester databaseTester)
    {
        final ExtensionContext context = mock(ExtensionContext.class);
        final ExtensionContext.Store store = mock(ExtensionContext.Store.class);
        when(context.getStore(any(ExtensionContext.Namespace.class))).thenReturn(store);
        when(store.get("databaseTester", IDatabaseTester.class)).thenReturn(databaseTester);
        doReturn(SampleTest.class).when(context).getRequiredTestClass();
        return context;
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
