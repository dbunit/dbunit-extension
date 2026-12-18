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
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

import org.dbunit.IDatabaseTester;
import org.dbunit.database.IDatabaseConnection;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

class AutoCommitOffWarningTest
{
    private final Logger logger =
            (Logger) LoggerFactory.getLogger(AutoCommitOffWarning.class);
    private final ListAppender<ILoggingEvent> appender = new ListAppender<>();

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

    private static IDatabaseConnection connectionWithAutoCommit(final boolean autoCommit)
            throws SQLException
    {
        final IDatabaseConnection connection = mock(IDatabaseConnection.class);
        final Connection jdbc = mock(Connection.class);
        when(connection.getConnection()).thenReturn(jdbc);
        when(jdbc.getAutoCommit()).thenReturn(autoCommit);
        return connection;
    }

    private static IDatabaseConnection over(final Connection jdbcConnection)
            throws SQLException
    {
        final IDatabaseConnection connection = mock(IDatabaseConnection.class);
        when(connection.getConnection()).thenReturn(jdbcConnection);
        return connection;
    }

    /**
     * A connection of Spring's transaction-aware proxy over the target, with autocommit off, as
     * a transaction manager turns it off for its transaction.
     */
    private static Connection springConnectionProxyWithAutoCommitOffOver(final Connection target)
            throws SQLException
    {
        final StandInSpringTransactions.ConnectionProxy proxy =
                mock(StandInSpringTransactions.ConnectionProxy.class);
        when(proxy.getTargetConnection()).thenReturn(target);
        when(proxy.getAutoCommit()).thenReturn(false);
        return proxy;
    }

    private List<String> warningMessages()
    {
        return appender.list.stream().filter(event -> event.getLevel() == Level.WARN)
                .map(ILoggingEvent::getFormattedMessage).collect(Collectors.toList());
    }

    private long warnings()
    {
        return appender.list.stream()
                .filter(event -> event.getLevel() == Level.WARN
                        && event.getFormattedMessage().contains("has autocommit off."))
                .count();
    }

    @Test
    void testAccept_autoCommitOff_warnsOnce() throws SQLException
    {
        final AutoCommitOffWarning warning = new AutoCommitOffWarning(() -> null);
        final IDatabaseConnection connection = connectionWithAutoCommit(false);

        warning.accept(connection);
        warning.accept(connection);

        assertThat(warnings()).as("Warns at most once per instance.").isEqualTo(1);
    }

    @Test
    void testAccept_supplierGivesAnotherTesterAfterAWarning_warnsAboutItToo() throws SQLException
    {
        final IDatabaseTester first = mock(IDatabaseTester.class);
        final IDatabaseTester second = mock(IDatabaseTester.class);
        final AtomicReference<IDatabaseTester> tester = new AtomicReference<>(first);
        final AutoCommitOffWarning warning = new AutoCommitOffWarning(tester::get);
        final IDatabaseConnection connection = connectionWithAutoCommit(false);

        warning.accept(connection);
        tester.set(second);
        warning.accept(connection);
        warning.accept(connection);
        tester.set(first);
        warning.accept(connection);

        assertThat(warnings())
                .as("A test case whose tester is replaced warns once for each tester.")
                .isEqualTo(2);
    }

    @Test
    void testAccept_twoInstancesForTheSameTester_warnOnceForTheTester() throws SQLException
    {
        final IDatabaseTester tester = mock(IDatabaseTester.class);
        final IDatabaseConnection connection = connectionWithAutoCommit(false);

        new AutoCommitOffWarning(() -> tester).accept(connection);
        new AutoCommitOffWarning(() -> tester).accept(connection);

        assertThat(warnings())
                .as("The condition belongs to the tester, so a second test case that the same"
                        + " tester serves does not repeat the warning.")
                .isEqualTo(1);
    }

    @Test
    void testAccept_twoInstancesForDifferentTesters_warnForEachTester() throws SQLException
    {
        final IDatabaseTester tester = mock(IDatabaseTester.class);
        final IDatabaseTester otherTester = mock(IDatabaseTester.class);
        final IDatabaseConnection connection = connectionWithAutoCommit(false);

        new AutoCommitOffWarning(() -> tester).accept(connection);
        new AutoCommitOffWarning(() -> otherTester).accept(connection);

        assertThat(warnings()).as("Another tester is warned about too.").isEqualTo(2);
    }

    @Test
    void testAccept_extensionWarningAutoCommitOff_warnsNamingTheTestClassAndTheTester()
            throws SQLException
    {
        final Class<?> testClass = new Object()
        {
        }.getClass();
        final IDatabaseTester tester = mock(IDatabaseTester.class);

        AutoCommitOffWarning.forDbUnitExtension(testClass, tester)
                .accept(connectionWithAutoCommit(false));

        assertThat(warningMessages())
                .as("The warning names the test class, the tester, and the calls whose writes"
                        + " dbUnit does not commit.")
                .singleElement().asString()
                .contains(testClass.getName(), tester.getClass().getName(), "onSetup()",
                        "onTearDown()", "has autocommit off.");
    }

    @Test
    void testAccept_extensionWarningsOfANewTesterForEachTestOfAClass_warnOnceForTheClass()
            throws SQLException
    {
        final Class<?> testClass = new Object()
        {
        }.getClass();
        final IDatabaseConnection connection = connectionWithAutoCommit(false);

        for (int test = 0; test < 3; test++)
        {
            final IDatabaseTester tester = mock(IDatabaseTester.class);
            AutoCommitOffWarning.forDbUnitExtension(testClass, tester).accept(connection);
        }

        assertThat(warnings())
                .as("A tester in an instance field is new for every test, and the class is"
                        + " warned about once.")
                .isEqualTo(1);
    }

    @Test
    void testAccept_extensionWarningsOfTwoTestClasses_warnForEach() throws SQLException
    {
        final Class<?> testClass = new Object()
        {
        }.getClass();
        final Class<?> otherTestClass = new Object()
        {
        }.getClass();
        final IDatabaseTester tester = mock(IDatabaseTester.class);
        final IDatabaseConnection connection = connectionWithAutoCommit(false);

        AutoCommitOffWarning.forDbUnitExtension(testClass, tester).accept(connection);
        AutoCommitOffWarning.forDbUnitExtension(otherTestClass, tester).accept(connection);

        assertThat(warnings()).as("Each test class is warned about on its own.").isEqualTo(2);
    }

    @Test
    void testAccept_connectionThatASpringTransactionHolds_doesNotWarn() throws SQLException
    {
        final IDatabaseTester tester = mock(IDatabaseTester.class);
        final Connection heldConnection = mock(Connection.class);
        StandInSpringTransactions.beginTransactionHolding(heldConnection);

        new AutoCommitOffWarning(() -> tester, StandInSpringTransactions.connectionProxies())
                .accept(over(springConnectionProxyWithAutoCommitOffOver(heldConnection)));

        assertThat(warnings())
                .as("The transaction that holds the connection commits or rolls back dbUnit's"
                        + " writes with the test's, as a @Transactional test over a"
                        + " TransactionAwareDataSourceProxy means it to.")
                .isZero();
    }

    @Test
    void testAccept_springConnectionProxyOutsideATransaction_warns() throws SQLException
    {
        final IDatabaseTester tester = mock(IDatabaseTester.class);

        new AutoCommitOffWarning(() -> tester, StandInSpringTransactions.connectionProxies())
                .accept(over(springConnectionProxyWithAutoCommitOffOver(mock(Connection.class))));

        assertThat(warnings())
                .as("No transaction holds the connection, so nothing commits dbUnit's writes.")
                .isEqualTo(1);
    }

    @Test
    void testAccept_extensionWarningConnectionThatASpringTransactionHolds_doesNotWarn()
            throws SQLException
    {
        final Class<?> testClass = new Object()
        {
        }.getClass();
        final Connection heldConnection = mock(Connection.class);
        StandInSpringTransactions.beginTransactionHolding(heldConnection);

        AutoCommitOffWarning
                .forDbUnitExtension(testClass, mock(IDatabaseTester.class),
                        StandInSpringTransactions.connectionProxies())
                .accept(over(springConnectionProxyWithAutoCommitOffOver(heldConnection)));

        assertThat(warnings())
                .as("The transaction that holds the connection commits or rolls back dbUnit's"
                        + " writes with the test's, as a @Transactional test means it to.")
                .isZero();
    }

    @Test
    void testAccept_extensionWarningSpringConnectionProxyOutsideATransaction_warns()
            throws SQLException
    {
        final Class<?> testClass = new Object()
        {
        }.getClass();

        AutoCommitOffWarning
                .forDbUnitExtension(testClass, mock(IDatabaseTester.class),
                        StandInSpringTransactions.connectionProxies())
                .accept(over(springConnectionProxyWithAutoCommitOffOver(mock(Connection.class))));

        assertThat(warnings())
                .as("No transaction holds the connection, so nothing commits dbUnit's writes.")
                .isEqualTo(1);
    }

    @Test
    void testAccept_extensionWarningAutoCommitOn_doesNotWarn() throws SQLException
    {
        final Class<?> testClass = new Object()
        {
        }.getClass();

        AutoCommitOffWarning.forDbUnitExtension(testClass, mock(IDatabaseTester.class))
                .accept(connectionWithAutoCommit(true));

        assertThat(warnings()).as("dbUnit's writes on an autocommit connection are committed.")
                .isZero();
    }

    @Test
    void testAccept_autoCommitOn_doesNotWarn() throws SQLException
    {
        new AutoCommitOffWarning(() -> null).accept(connectionWithAutoCommit(true));

        assertThat(warnings()).isZero();
    }

    @Test
    void testAccept_autoCommitStateUnreadable_doesNotWarn() throws SQLException
    {
        final IDatabaseConnection connection = mock(IDatabaseConnection.class);
        final Connection jdbc = mock(Connection.class);
        when(connection.getConnection()).thenReturn(jdbc);
        when(jdbc.getAutoCommit()).thenThrow(new SQLException("cannot read"));

        new AutoCommitOffWarning(() -> null).accept(connection);

        assertThat(warnings()).as("An unreadable autocommit state is not warned about.")
                .isZero();
    }
}
