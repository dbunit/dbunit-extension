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
import static org.mockito.Mockito.mock;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.dbunit.database.IDatabaseConnection;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

/**
 * Tests {@link SpringTestTransactionWarning} with a stand-in for Spring's check, as the test
 * class path has no Spring.
 */
class SpringTestTransactionWarningTest
{
    private final Logger logger =
            (Logger) LoggerFactory.getLogger(SpringTestTransactionWarning.class);
    private final ListAppender<ILoggingEvent> appender = new ListAppender<>();
    private final IDatabaseConnection connection = mock(IDatabaseConnection.class);

    @BeforeEach
    void setUp()
    {
        appender.start();
        logger.addAppender(appender);
    }

    @AfterEach
    void tearDown()
    {
        logger.detachAppender(appender);
        appender.stop();
    }

    @Test
    void testWarnIfOutsideTheTransaction_transactionActiveAndAConnectionOfItsOwn_warnsNamingTheTestClassAndTheWayOut()
    {
        final SpringTestTransactionWarning warning = new SpringTestTransactionWarning(
                testClass -> () -> true, newRecord(), heldConnection -> false);

        warning.warnIfOutsideTheTransaction(FirstTest.class, connection);

        assertThat(warnings())
                .as("The warning names the test class, the calls that run in the transaction's"
                        + " window, and the way out, and nothing that 3.6.0 does not have.")
                .singleElement().asString()
                .contains(FirstTest.class.getName(), "@Transactional", "onSetup()",
                        "onTearDown()", "TransactionAwareDataSourceProxy", "PostgreSQL")
                .doesNotContain("@DbUnit", "row count");
    }

    @Test
    void testWarnIfOutsideTheTransaction_transactionBoundConnection_logsNoWarning()
    {
        final SpringTestTransactionWarning warning = new SpringTestTransactionWarning(
                testClass -> () -> true, newRecord(), heldConnection -> true);

        warning.warnIfOutsideTheTransaction(FirstTest.class, connection);

        assertThat(warnings())
                .as("A tester on the transaction's connection runs its setup and teardown in the"
                        + " transaction, so it gets no Spring warning.")
                .isEmpty();
    }

    @Test
    void testWarnIfOutsideTheTransaction_noTransaction_logsNoWarning()
    {
        final SpringTestTransactionWarning warning = new SpringTestTransactionWarning(
                testClass -> () -> false, newRecord(), heldConnection -> false);

        warning.warnIfOutsideTheTransaction(FirstTest.class, connection);

        assertThat(warnings()).as("A test outside a Spring transaction has nothing to fear.")
                .isEmpty();
    }

    @Test
    void testWarnIfOutsideTheTransaction_sameTestClassTwice_warnsOnce()
    {
        final SpringTestTransactionWarning warning = new SpringTestTransactionWarning(
                testClass -> () -> true, newRecord(), heldConnection -> false);

        warning.warnIfOutsideTheTransaction(FirstTest.class, connection);
        warning.warnIfOutsideTheTransaction(FirstTest.class, connection);

        assertThat(warnings()).as("Every test of a class runs alike, so one warning tells it.")
                .hasSize(1);
    }

    @Test
    void testWarnIfOutsideTheTransaction_twoTestClasses_warnsForEach()
    {
        final SpringTestTransactionWarning warning = new SpringTestTransactionWarning(
                testClass -> () -> true, newRecord(), heldConnection -> false);

        warning.warnIfOutsideTheTransaction(FirstTest.class, connection);
        warning.warnIfOutsideTheTransaction(SecondTest.class, connection);

        assertThat(warnings()).as("Each test class is told of its own transaction.")
                .hasSize(2);
    }

    @Test
    void testWarnIfOutsideTheTransaction_twoWarningsSharingTheRecord_warnOnceForATestClass()
    {
        final Function<Class<?>, AtomicBoolean> record = newRecord();

        new SpringTestTransactionWarning(testClass -> () -> true, record, heldConnection -> false)
                .warnIfOutsideTheTransaction(FirstTest.class, connection);
        new SpringTestTransactionWarning(testClass -> () -> true, record, heldConnection -> false)
                .warnIfOutsideTheTransaction(FirstTest.class, connection);

        assertThat(warnings())
                .as("A non-static @RegisterExtension field gets a new extension for every test,"
                        + " which must not warn again for the same test class.")
                .hasSize(1);
    }

    @Test
    void testWarnIfOutsideTheTransaction_springNotOnTheClassPath_logsNoWarning()
    {
        final SpringTestTransactionWarning warning = new SpringTestTransactionWarning();

        warning.warnIfOutsideTheTransaction(FirstTest.class, connection);

        assertThat(warnings()).as("Without Spring there is no Spring transaction to warn of.")
                .isEmpty();
    }

    @Test
    void testForConnectionsOf_connectionOfItsOwnInATransaction_warns()
    {
        final SpringTestTransactionWarning warning = new SpringTestTransactionWarning(
                testClass -> () -> true, newRecord(), heldConnection -> false);

        warning.forConnectionsOf(FirstTest.class).accept(connection);

        assertThat(warnings())
                .as("The warning that the extension offers each connection warns about the"
                        + " test class it was made for.")
                .singleElement().asString().contains(FirstTest.class.getName());
    }

    /**
     * Returns a record of its own of the test classes warned about, so that a test starts with
     * none, as the JVM-wide record that the extension uses would carry over between tests.
     */
    private static Function<Class<?>, AtomicBoolean> newRecord()
    {
        final Map<Class<?>, AtomicBoolean> warned = new ConcurrentHashMap<>();
        return testClass -> warned.computeIfAbsent(testClass, key -> new AtomicBoolean());
    }

    private List<String> warnings()
    {
        return appender.list.stream().filter(event -> event.getLevel() == Level.WARN)
                .map(ILoggingEvent::getFormattedMessage).collect(Collectors.toList());
    }

    static class FirstTest
    {
    }

    static class SecondTest
    {
    }
}
