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
package org.dbunit.database.connection;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.SQLException;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

import javax.sql.DataSource;

import org.dbunit.DataSourceDatabaseTester;
import org.dbunit.DefaultOperationListener;
import org.dbunit.IDatabaseTester;
import org.dbunit.IOperationListener;
import org.dbunit.JdbcDatabaseTester;
import org.dbunit.JndiDatabaseTester;
import org.dbunit.database.CachingConnectionProvider;
import org.dbunit.database.IDatabaseConnection;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

class LeftOpenConnectionWarningTest
{
    private static final String DRIVER_CLASS = "org.h2.Driver";
    private static final String CONNECTION_URL = "jdbc:h2:mem:left_open_connection_warning";

    private final Logger logger =
            (Logger) LoggerFactory.getLogger(LeftOpenConnectionWarning.class);
    private final ListAppender<ILoggingEvent> appender = new ListAppender<>();
    private final IDatabaseConnection connection = mock(IDatabaseConnection.class);

    @BeforeEach
    void attachAppender()
    {
        appender.start();
        logger.addAppender(appender);
    }

    @AfterEach
    void detachAppender()
    {
        logger.detachAppender(appender);
        appender.stop();
        StandInSpringTransactions.endTransaction();
    }

    private static ConnectionOwnership ownership(final boolean closeConnectionAfterTest,
            final IOperationListener testerListener)
    {
        return new ConnectionOwnership(() -> closeConnectionAfterTest, () -> testerListener);
    }

    private static ConnectionOwnership ownershipThatMustNotBeConsulted()
    {
        return new ConnectionOwnership(() -> {
            throw new AssertionError("The ownership must not be consulted.");
        }, () -> {
            throw new AssertionError("The ownership must not be consulted.");
        });
    }

    private static JdbcDatabaseTester testerOpeningANewConnectionOnEachCall()
            throws ClassNotFoundException
    {
        return new JdbcDatabaseTester(DRIVER_CLASS, CONNECTION_URL);
    }

    private static JdbcDatabaseTester testerReusingItsConnection() throws ClassNotFoundException
    {
        return new JdbcDatabaseTester(DRIVER_CLASS, CONNECTION_URL, null, null, null,
                new CachingConnectionProvider());
    }

    private List<ILoggingEvent> warnings()
    {
        return appender.list.stream().filter(event -> event.getLevel() == Level.WARN)
                .collect(Collectors.toList());
    }

    /**
     * The warning of a new test case, as each test has its own, over a tester that leaves its
     * connection open with the no-op listener.
     */
    private static LeftOpenConnectionWarning newTestCaseWarningFor(final IDatabaseTester tester)
    {
        return newTestCaseWarningFor(tester,
                ownership(true, IOperationListener.NO_OP_OPERATION_LISTENER));
    }

    private static LeftOpenConnectionWarning newTestCaseWarningFor(final IDatabaseTester tester,
            final ConnectionOwnership ownership)
    {
        return new LeftOpenConnectionWarning(ownership, () -> tester,
                StandInSpringTransactions.connectionProxies());
    }

    private static IDatabaseConnection over(final Connection jdbcConnection) throws SQLException
    {
        final IDatabaseConnection databaseConnection = mock(IDatabaseConnection.class);
        when(databaseConnection.getConnection()).thenReturn(jdbcConnection);
        return databaseConnection;
    }

    private static Connection openConnection()
    {
        return mock(Connection.class);
    }

    private static Connection closedConnection() throws SQLException
    {
        final Connection jdbcConnection = mock(Connection.class);
        when(jdbcConnection.isClosed()).thenReturn(true);
        return jdbcConnection;
    }

    private static Connection springConnectionProxy()
    {
        return mock(StandInSpringTransactions.ConnectionProxy.class);
    }

    private static StandInSpringTransactions.ConnectionProxy springConnectionProxyOver(
            final Connection target)
    {
        final StandInSpringTransactions.ConnectionProxy proxy =
                mock(StandInSpringTransactions.ConnectionProxy.class);
        when(proxy.getTargetConnection()).thenReturn(target);
        return proxy;
    }

    /**
     * A connection of Spring's transaction-aware proxy that a test acquires inside a Spring
     * transaction: the stand-in transaction holds the connection that the proxy wraps.
     */
    private static Connection transactionAwareProxyInATransaction()
    {
        final Connection heldConnection = openConnection();
        StandInSpringTransactions.beginTransactionHolding(heldConnection);
        return springConnectionProxyOver(heldConnection);
    }

    /**
     * An open connection whose metadata gives the URL; each test uses a URL of its own, as the
     * connections left open are remembered for the whole JVM.
     */
    private static Connection openConnectionTo(final String url) throws SQLException
    {
        final DatabaseMetaData metaData = mock(DatabaseMetaData.class);
        when(metaData.getURL()).thenReturn(url);
        final Connection jdbcConnection = mock(Connection.class);
        when(jdbcConnection.getMetaData()).thenReturn(metaData);
        return jdbcConnection;
    }

    private static Connection connectionWithUnreadableMetaData() throws SQLException
    {
        final Connection jdbcConnection = mock(Connection.class);
        when(jdbcConnection.getMetaData()).thenThrow(new SQLException("no metadata"));
        return jdbcConnection;
    }

    @Test
    void testAccept_flagFalseAndTesterOpensNewConnectionOnEachCall_warnsOnceNamingTesterCauseAndRemedy()
            throws Exception
    {
        final JdbcDatabaseTester tester = testerOpeningANewConnectionOnEachCall();
        final LeftOpenConnectionWarning warning = new LeftOpenConnectionWarning(
                ownership(false, new DefaultOperationListener()), () -> tester);

        warning.accept(connection);
        warning.accept(connection);

        assertThat(warnings()).as("Warns at most once per instance.").hasSize(1);
        assertThat(warnings().get(0).getFormattedMessage())
                .as("The warning names the tester's class, both ways the connection is left"
                        + " open, and the remedy.")
                .contains("JdbcDatabaseTester", "closeConnectionAfterTest", "no-op",
                        "CachingConnectionProvider")
                .startsWith("dbUnit leaves the connection that this test's steps share open"
                        + " after the test");
    }

    @Test
    void testAccept_twoInstancesForTheSameTester_warnOnceForTheTester() throws Exception
    {
        final JdbcDatabaseTester tester = testerOpeningANewConnectionOnEachCall();
        final ConnectionOwnership leftOpen = ownership(false, new DefaultOperationListener());

        new LeftOpenConnectionWarning(leftOpen, () -> tester).accept(connection);
        new LeftOpenConnectionWarning(leftOpen, () -> tester).accept(connection);

        assertThat(warnings())
                .as("The condition belongs to the tester, so a second test case that the same"
                        + " tester serves does not repeat the warning.")
                .hasSize(1);
    }

    @Test
    void testAccept_supplierGivesAnotherTesterAfterAWarning_warnsAboutItToo() throws Exception
    {
        final IDatabaseTester first = testerOpeningANewConnectionOnEachCall();
        final IDatabaseTester second = testerOpeningANewConnectionOnEachCall();
        final AtomicReference<IDatabaseTester> tester = new AtomicReference<>(first);
        final LeftOpenConnectionWarning warning = new LeftOpenConnectionWarning(
                ownership(true, IOperationListener.NO_OP_OPERATION_LISTENER), tester::get);

        warning.accept(connection);
        tester.set(second);
        warning.accept(connection);
        warning.accept(connection);
        tester.set(first);
        warning.accept(connection);

        assertThat(warnings())
                .as("A test case whose tester is replaced warns once for each tester.")
                .hasSize(2);
    }

    @Test
    void testAccept_twoInstancesForDifferentTesters_warnForEachTester() throws Exception
    {
        final ConnectionOwnership leftOpen = ownership(false, new DefaultOperationListener());
        final JdbcDatabaseTester tester = testerOpeningANewConnectionOnEachCall();
        final JdbcDatabaseTester otherTester = testerOpeningANewConnectionOnEachCall();

        new LeftOpenConnectionWarning(leftOpen, () -> tester).accept(connection);
        new LeftOpenConnectionWarning(leftOpen, () -> otherTester).accept(connection);

        assertThat(warnings()).as("Another tester is warned about too.").hasSize(2);
    }

    @Test
    void testAccept_noOpListenerAndTesterOpensNewConnectionOnEachCall_warns() throws Exception
    {
        final JdbcDatabaseTester tester = testerOpeningANewConnectionOnEachCall();
        final LeftOpenConnectionWarning warning = new LeftOpenConnectionWarning(
                ownership(true, IOperationListener.NO_OP_OPERATION_LISTENER), () -> tester);

        warning.accept(connection);

        assertThat(warnings())
                .as("A no-op listener leaves the connection open too, whatever the flag says.")
                .hasSize(1);
    }

    @Test
    void testAccept_ownershipClosesTheConnection_doesNotWarn() throws Exception
    {
        final JdbcDatabaseTester tester = testerOpeningANewConnectionOnEachCall();
        final LeftOpenConnectionWarning warning = new LeftOpenConnectionWarning(
                ownership(true, new DefaultOperationListener()), () -> tester);

        warning.accept(connection);

        assertThat(warnings())
                .as("A connection dbUnit closes after the test is not left open, so nothing"
                        + " leaks.")
                .isEmpty();
    }

    @Test
    void testAccept_testerReusesItsConnection_doesNotWarnAndDoesNotConsultOwnership()
            throws Exception
    {
        final JdbcDatabaseTester tester = testerReusingItsConnection();
        final LeftOpenConnectionWarning warning =
                new LeftOpenConnectionWarning(ownershipThatMustNotBeConsulted(), () -> tester);

        warning.accept(connection);

        assertThat(warnings())
                .as("A tester over a CachingConnectionProvider has an owner for the connection"
                        + " left open, so the tester is checked first and nothing is asked of"
                        + " the ownership.")
                .isEmpty();
    }

    @Test
    void testAccept_testerOfAnotherKind_doesNotWarnAndTouchesNothing()
    {
        final IDatabaseTester tester = mock(IDatabaseTester.class);
        final LeftOpenConnectionWarning warning =
                new LeftOpenConnectionWarning(ownershipThatMustNotBeConsulted(), () -> tester);

        warning.accept(connection);

        assertThat(warnings())
                .as("A tester that dbUnit does not know to create a new connection on every call"
                        + " is left alone.")
                .isEmpty();
        verifyNoInteractions(tester);
    }

    @Test
    void testAccept_dataSourceTesterHandsOutANewConnectionWhileThePreviousIsOpen_logsOneWarning()
            throws Exception
    {
        final DataSourceDatabaseTester tester =
                new DataSourceDatabaseTester(mock(DataSource.class));

        newTestCaseWarningFor(tester).accept(over(openConnection()));
        newTestCaseWarningFor(tester).accept(over(openConnection()));

        assertThat(warnings())
                .as("A second connection while the first one is still open leaks the first one.")
                .hasSize(1);
        assertThat(warnings().get(0).getFormattedMessage())
                .as("The warning names the tester's class, both ways the connection is left"
                        + " open, and the remedy.")
                .contains("DataSourceDatabaseTester", "closeConnectionAfterTest", "no-op",
                        "CachingConnectionProvider")
                .startsWith("An earlier test left a connection open, through the database tester,");
    }

    @Test
    void testAccept_jndiTesterHandsOutANewConnectionWhileThePreviousIsOpen_logsOneWarning()
            throws Exception
    {
        final JndiDatabaseTester tester = spy(new JndiDatabaseTester("jdbc/left-open"));
        doReturn(mock(DataSource.class)).when(tester).getDataSource();

        newTestCaseWarningFor(tester).accept(over(openConnection()));
        newTestCaseWarningFor(tester).accept(over(openConnection()));

        assertThat(warnings())
                .as("A JNDI tester takes a new connection from its data source on every call, as"
                        + " a DataSourceDatabaseTester does.")
                .hasSize(1);
    }

    @Test
    void testAccept_newTesterOverTheSameDataSource_logsOneWarning() throws Exception
    {
        final DataSource dataSource = mock(DataSource.class);

        newTestCaseWarningFor(new DataSourceDatabaseTester(dataSource))
                .accept(over(openConnection()));
        newTestCaseWarningFor(new DataSourceDatabaseTester(dataSource))
                .accept(over(openConnection()));

        assertThat(warnings())
                .as("A tester built for each test leaks through the data source they share.")
                .hasSize(1);
    }

    @Test
    void testAccept_newDataSourceOverTheSameDatabase_logsOneWarning() throws Exception
    {
        final String url = "jdbc:left-open-warning:data-source-per-test";

        newTestCaseWarningFor(new DataSourceDatabaseTester(mock(DataSource.class)))
                .accept(over(openConnectionTo(url)));
        newTestCaseWarningFor(new DataSourceDatabaseTester(mock(DataSource.class)))
                .accept(over(openConnectionTo(url)));

        assertThat(warnings())
                .as("A data source built for each test leaks through the database they share.")
                .hasSize(1);
    }

    @Test
    void testAccept_otherDatabase_logsNoWarning() throws Exception
    {
        final DataSourceDatabaseTester tester =
                new DataSourceDatabaseTester(mock(DataSource.class));

        newTestCaseWarningFor(tester)
                .accept(over(openConnectionTo("jdbc:left-open-warning:one-database")));
        newTestCaseWarningFor(tester)
                .accept(over(openConnectionTo("jdbc:left-open-warning:another-database")));

        assertThat(warnings())
                .as("A connection to another database says nothing about this one's.")
                .isEmpty();
    }

    @Test
    void testAccept_driverGivesNoUrlAndAnotherDataSource_logsNoWarning() throws Exception
    {
        newTestCaseWarningFor(new DataSourceDatabaseTester(mock(DataSource.class)))
                .accept(over(openConnectionTo(null)));
        newTestCaseWarningFor(new DataSourceDatabaseTester(mock(DataSource.class)))
                .accept(over(openConnectionTo(null)));

        assertThat(warnings())
                .as("Without a URL only the data source tells the connections of one database"
                        + " apart.")
                .isEmpty();
    }

    @Test
    void testAccept_metaDataUnreadableAndAnotherDataSource_logsNoWarning() throws Exception
    {
        newTestCaseWarningFor(new DataSourceDatabaseTester(mock(DataSource.class)))
                .accept(over(connectionWithUnreadableMetaData()));
        newTestCaseWarningFor(new DataSourceDatabaseTester(mock(DataSource.class)))
                .accept(over(connectionWithUnreadableMetaData()));

        assertThat(warnings())
                .as("Without metadata only the data source tells the connections of one database"
                        + " apart.")
                .isEmpty();
    }

    @Test
    void testAccept_laterTestClosesItsConnectionWhileAnEarlierOneIsOpen_logsNoWarning()
            throws Exception
    {
        final DataSourceDatabaseTester tester =
                new DataSourceDatabaseTester(mock(DataSource.class));

        newTestCaseWarningFor(tester).accept(over(openConnection()));
        newTestCaseWarningFor(tester, ownership(true, new DefaultOperationListener()))
                .accept(over(openConnection()));

        assertThat(warnings())
                .as("A test whose connection dbUnit closes leaks nothing, so it says nothing of an"
                        + " earlier connection, which its owner may keep open on purpose.")
                .isEmpty();
    }

    @Test
    void testAccept_testThatClosesItsConnectionBetweenTwoThatLeaveTheirsOpen_logsOneWarning()
            throws Exception
    {
        final DataSourceDatabaseTester tester =
                new DataSourceDatabaseTester(mock(DataSource.class));

        newTestCaseWarningFor(tester).accept(over(openConnection()));
        newTestCaseWarningFor(tester, ownership(true, new DefaultOperationListener()))
                .accept(over(openConnection()));
        newTestCaseWarningFor(tester).accept(over(openConnection()));

        assertThat(warnings())
                .as("A test whose connection dbUnit closes does not make the earlier connection"
                        + " left open forgotten.")
                .hasSize(1);
    }

    @Test
    void testAccept_dataSourceHandsBackTheSameConnection_logsNoWarning() throws Exception
    {
        final DataSourceDatabaseTester tester =
                new DataSourceDatabaseTester(mock(DataSource.class));
        final Connection sameConnection = openConnection();

        newTestCaseWarningFor(tester).accept(over(sameConnection));
        newTestCaseWarningFor(tester).accept(over(sameConnection));

        assertThat(warnings())
                .as("A data source that hands back the same connection leaks nothing.")
                .isEmpty();
    }

    @Test
    void testAccept_dataSourceTesterWithProvider_logsNoWarning() throws Exception
    {
        final DataSourceDatabaseTester tester = new DataSourceDatabaseTester(
                mock(DataSource.class), null, new CachingConnectionProvider());

        newTestCaseWarningFor(tester, ownershipThatMustNotBeConsulted())
                .accept(over(openConnection()));
        newTestCaseWarningFor(tester, ownershipThatMustNotBeConsulted())
                .accept(over(openConnection()));

        assertThat(warnings()).as("A provider keeps its connection open on purpose.").isEmpty();
    }

    @Test
    void testAccept_previousConnectionClosed_logsNoWarning() throws Exception
    {
        final DataSourceDatabaseTester tester =
                new DataSourceDatabaseTester(mock(DataSource.class));

        newTestCaseWarningFor(tester).accept(over(closedConnection()));
        newTestCaseWarningFor(tester).accept(over(openConnection()));

        assertThat(warnings()).as("A connection its owner closed is no leak.").isEmpty();
    }

    @Test
    void testAccept_connectionClosedByConfiguration_logsNoWarning() throws Exception
    {
        final DataSourceDatabaseTester tester =
                new DataSourceDatabaseTester(mock(DataSource.class));
        final ConnectionOwnership closedAfterTest =
                ownership(true, new DefaultOperationListener());

        newTestCaseWarningFor(tester, closedAfterTest).accept(over(openConnection()));
        newTestCaseWarningFor(tester, closedAfterTest).accept(over(openConnection()));

        assertThat(warnings()).as("A connection that dbUnit closes is no leak.").isEmpty();
    }

    @Test
    void testAccept_thirdConnectionOfTheSameDataSource_logsNoSecondWarning() throws Exception
    {
        final DataSourceDatabaseTester tester =
                new DataSourceDatabaseTester(mock(DataSource.class));

        newTestCaseWarningFor(tester).accept(over(openConnection()));
        newTestCaseWarningFor(tester).accept(over(openConnection()));
        newTestCaseWarningFor(tester).accept(over(openConnection()));

        assertThat(warnings()).as("A data source is warned about once.").hasSize(1);
    }

    @Test
    void testAccept_springConnectionProxyInsideASpringTransaction_logsNoWarning()
            throws Exception
    {
        final DataSourceDatabaseTester tester =
                new DataSourceDatabaseTester(mock(DataSource.class));

        newTestCaseWarningFor(tester).accept(over(transactionAwareProxyInATransaction()));
        StandInSpringTransactions.endTransaction();
        newTestCaseWarningFor(tester).accept(over(transactionAwareProxyInATransaction()));

        assertThat(warnings())
                .as("A transaction manager closes the connection of a transaction-aware proxy,"
                        + " so nothing leaks.")
                .isEmpty();
    }

    @Test
    void testAccept_springConnectionProxyThatTheTransactionDoesNotHoldInsideATransaction_logsOneWarning()
            throws Exception
    {
        final DataSourceDatabaseTester tester =
                new DataSourceDatabaseTester(mock(DataSource.class));

        StandInSpringTransactions.beginTransactionHolding(openConnection());
        newTestCaseWarningFor(tester).accept(over(springConnectionProxyOver(openConnection())));
        newTestCaseWarningFor(tester).accept(over(springConnectionProxyOver(openConnection())));

        assertThat(warnings())
                .as("Only a connection that the transaction holds is closed by it, so another"
                        + " proxy's connection left open leaks.")
                .hasSize(1);
    }

    @Test
    void testAccept_springConnectionProxyOutsideATransaction_logsOneWarning() throws Exception
    {
        final DataSourceDatabaseTester tester =
                new DataSourceDatabaseTester(mock(DataSource.class));

        newTestCaseWarningFor(tester).accept(over(springConnectionProxy()));
        newTestCaseWarningFor(tester).accept(over(springConnectionProxy()));

        assertThat(warnings())
                .as("Outside a transaction a transaction-aware proxy keeps its connection, which"
                        + " leaks.")
                .hasSize(1);
    }

    @Test
    void testAccept_springConnectionProxyFromATestWithoutATransactionThenATestInOne_logsNoWarning()
            throws Exception
    {
        final DataSourceDatabaseTester tester =
                new DataSourceDatabaseTester(mock(DataSource.class));

        newTestCaseWarningFor(tester).accept(over(springConnectionProxy()));
        newTestCaseWarningFor(tester).accept(over(transactionAwareProxyInATransaction()));

        assertThat(warnings())
                .as("A test inside a transaction leaves no connection open, so it says nothing of"
                        + " an earlier one.")
                .isEmpty();
    }

    @Test
    void testAccept_testInASpringTransactionBetweenTwoThatLeaveTheirConnectionOpen_logsOneWarning()
            throws Exception
    {
        final DataSourceDatabaseTester tester =
                new DataSourceDatabaseTester(mock(DataSource.class));

        newTestCaseWarningFor(tester).accept(over(springConnectionProxy()));
        newTestCaseWarningFor(tester).accept(over(transactionAwareProxyInATransaction()));
        StandInSpringTransactions.endTransaction();
        newTestCaseWarningFor(tester).accept(over(springConnectionProxy()));

        assertThat(warnings())
                .as("The transaction of the test that acquired the connection decides whether it"
                        + " leaks.")
                .hasSize(1);
    }

    @Test
    void testAccept_springConnectionProxiesOverTheSameConnection_logsNoWarning() throws Exception
    {
        final DataSourceDatabaseTester tester =
                new DataSourceDatabaseTester(mock(DataSource.class));
        final Connection sharedTarget = openConnection();

        newTestCaseWarningFor(tester).accept(over(springConnectionProxyOver(sharedTarget)));
        newTestCaseWarningFor(tester).accept(over(springConnectionProxyOver(sharedTarget)));

        assertThat(warnings())
                .as("Two proxies over one connection, as two of Spring's SingleConnectionDataSource"
                        + " over one connection hand out, leak nothing.")
                .isEmpty();
    }

    @Test
    void testAccept_springConnectionProxiesOverDifferentConnections_logsOneWarning()
            throws Exception
    {
        final DataSourceDatabaseTester tester =
                new DataSourceDatabaseTester(mock(DataSource.class));

        newTestCaseWarningFor(tester).accept(over(springConnectionProxyOver(openConnection())));
        newTestCaseWarningFor(tester).accept(over(springConnectionProxyOver(openConnection())));

        assertThat(warnings())
                .as("Proxies over two connections leak the first one.")
                .hasSize(1);
    }

    @Test
    void testAccept_springConnectionProxyLeftOpenEarlier_readsItsTargetOnlyWhenAcquired()
            throws Exception
    {
        final DataSourceDatabaseTester tester =
                new DataSourceDatabaseTester(mock(DataSource.class));
        final StandInSpringTransactions.ConnectionProxy earlier =
                springConnectionProxyOver(openConnection());

        newTestCaseWarningFor(tester).accept(over(earlier));
        when(earlier.isClosed()).thenReturn(true);
        newTestCaseWarningFor(tester).accept(over(springConnectionProxyOver(openConnection())));

        verify(earlier, times(1)).getTargetConnection();
        assertThat(warnings()).as("A connection its owner closed is no leak.").isEmpty();
    }

    @Test
    void testAccept_springConnectionProxyFromATestInATransactionThenATestWithoutOne_logsNoWarning()
            throws Exception
    {
        final DataSourceDatabaseTester tester =
                new DataSourceDatabaseTester(mock(DataSource.class));

        newTestCaseWarningFor(tester).accept(over(transactionAwareProxyInATransaction()));
        StandInSpringTransactions.endTransaction();
        newTestCaseWarningFor(tester).accept(over(springConnectionProxy()));

        assertThat(warnings())
                .as("A connection the transaction manager closed is no leak, whatever the next"
                        + " test runs in.")
                .isEmpty();
    }

    @Test
    void testAccept_extensionWarningJdbcTesterWithNoOpListener_warnsNamingTheTestClassAndTheWayOut()
            throws Exception
    {
        final Class<?> testClass = new Object()
        {
        }.getClass();
        final JdbcDatabaseTester tester = testerOpeningANewConnectionOnEachCall();
        tester.setOperationListener(IOperationListener.NO_OP_OPERATION_LISTENER);

        LeftOpenConnectionWarning.forDbUnitExtension(testClass, tester).accept(connection);

        assertThat(warnings()).as("The extension's tester leaves its connections open under the"
                + " no-op listener, and it creates a new one on every call.").hasSize(1);
        assertThat(warnings().get(0).getFormattedMessage())
                .as("The warning names the test class, the tester, the calls that leave the"
                        + " connections open, and the way out, and no flag the extension lacks.")
                .contains(testClass.getName(), "JdbcDatabaseTester", "onSetup()",
                        "onTearDown()", "no-op", "CachingConnectionProvider")
                .doesNotContain("closeConnectionAfterTest");
    }

    @Test
    void testAccept_extensionWarningsOfANewTesterForEachTestOfAClass_warnOnceForTheClass()
            throws Exception
    {
        final Class<?> testClass = new Object()
        {
        }.getClass();

        for (int test = 0; test < 3; test++)
        {
            final JdbcDatabaseTester tester = testerOpeningANewConnectionOnEachCall();
            tester.setOperationListener(IOperationListener.NO_OP_OPERATION_LISTENER);
            LeftOpenConnectionWarning.forDbUnitExtension(testClass, tester).accept(connection);
        }

        assertThat(warnings())
                .as("A tester in an instance field is new for every test, and the class is"
                        + " warned about once.")
                .hasSize(1);
    }

    @Test
    void testAccept_extensionWarningsOfTwoTestClasses_warnForEach() throws Exception
    {
        final Class<?> testClass = new Object()
        {
        }.getClass();
        final Class<?> otherTestClass = new Object()
        {
        }.getClass();
        final JdbcDatabaseTester tester = testerOpeningANewConnectionOnEachCall();
        tester.setOperationListener(IOperationListener.NO_OP_OPERATION_LISTENER);

        LeftOpenConnectionWarning.forDbUnitExtension(testClass, tester).accept(connection);
        LeftOpenConnectionWarning.forDbUnitExtension(otherTestClass, tester).accept(connection);

        assertThat(warnings()).as("Each test class is warned about on its own.").hasSize(2);
    }

    @Test
    void testAccept_extensionWarningJdbcTesterWithTheDefaultListener_logsNoWarning()
            throws Exception
    {
        final Class<?> testClass = new Object()
        {
        }.getClass();
        final JdbcDatabaseTester tester = testerOpeningANewConnectionOnEachCall();

        LeftOpenConnectionWarning.forDbUnitExtension(testClass, tester).accept(connection);

        assertThat(warnings())
                .as("The default listener closes each connection after the operation.")
                .isEmpty();
    }

    @Test
    void testAccept_extensionWarningDataSourceTesterGetsANewConnectionWhileThePreviousIsOpen_warns()
            throws Exception
    {
        final Class<?> testClass = new Object()
        {
        }.getClass();
        final DataSourceDatabaseTester tester =
                new DataSourceDatabaseTester(mock(DataSource.class));
        tester.setOperationListener(IOperationListener.NO_OP_OPERATION_LISTENER);

        LeftOpenConnectionWarning.forDbUnitExtension(testClass, tester)
                .accept(over(openConnection()));
        LeftOpenConnectionWarning.forDbUnitExtension(testClass, tester)
                .accept(over(openConnection()));

        assertThat(warnings())
                .as("The teardown gets another connection while the one of the setup is still"
                        + " open.")
                .hasSize(1);
        assertThat(warnings().get(0).getFormattedMessage())
                .as("The warning names the test class, the tester, the calls that leave the"
                        + " connections open, and the way out, and no flag the extension lacks.")
                .contains(testClass.getName(), "DataSourceDatabaseTester", "onSetup()",
                        "onTearDown()", "no-op", "CachingConnectionProvider")
                .doesNotContain("closeConnectionAfterTest");
    }

    @Test
    void testAccept_dataSourceTesterLeaksInItsFirstTest_warningDoesNotBlameAnEarlierTest()
            throws Exception
    {
        final Class<?> testClass = new Object()
        {
        }.getClass();
        final DataSourceDatabaseTester tester =
                new DataSourceDatabaseTester(mock(DataSource.class));
        tester.setOperationListener(IOperationListener.NO_OP_OPERATION_LISTENER);

        LeftOpenConnectionWarning.forDbUnitExtension(testClass, tester)
                .accept(over(openConnection()));
        LeftOpenConnectionWarning.forDbUnitExtension(testClass, tester)
                .accept(over(openConnection()));

        assertThat(warnings())
                .as("The teardown of the class's first test gets another connection while the"
                        + " one of its setup is still open.")
                .hasSize(1);
        assertThat(warnings().get(0).getFormattedMessage())
                .as("The warning in a class's first test names this test's setup as a possible"
                        + " source.")
                .contains("onSetup() or onTearDown(), of this test or an earlier one,")
                .doesNotContain("which an earlier test acquired");
    }

    @Test
    void testAccept_noTester_doesNotWarn()
    {
        final LeftOpenConnectionWarning warning =
                new LeftOpenConnectionWarning(ownershipThatMustNotBeConsulted(), () -> null);

        warning.accept(connection);

        assertThat(warnings()).as("No tester to inspect means nothing to warn about.")
                .isEmpty();
    }
}
