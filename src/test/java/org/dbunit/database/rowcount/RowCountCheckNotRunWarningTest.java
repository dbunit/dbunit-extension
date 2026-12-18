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
package org.dbunit.database.rowcount;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.stream.Collectors;

import org.dbunit.database.DatabaseConfig;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

@ClearRowCountCheckSystemProperties
class RowCountCheckNotRunWarningTest
{
    private final Logger logger =
            (Logger) LoggerFactory.getLogger(RowCountCheckNotRunWarning.class);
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
    }

    private static DatabaseConfig configWithTheCheck(final boolean enabled)
    {
        final DatabaseConfig config = new DatabaseConfig();
        config.setFeature(DatabaseConfig.FEATURE_ROW_COUNT_CHECK, enabled);
        return config;
    }

    private List<String> warnings()
    {
        return appender.list.stream().filter(event -> event.getLevel() == Level.WARN)
                .map(ILoggingEvent::getFormattedMessage).collect(Collectors.toList());
    }

    @Test
    void testWarnIfEnabled_checkEnabledByTheFeature_warnsOnceNamingTheTestClassAndTheWayOut()
    {
        final RowCountCheckNotRunWarning warning = new RowCountCheckNotRunWarning();

        warning.warnIfEnabled(String.class, configWithTheCheck(true));
        warning.warnIfEnabled(Integer.class, configWithTheCheck(true));

        assertThat(warnings()).as("The first test that the check skips is warned about, and no"
                + " later one, as every such test is skipped alike.").hasSize(1);
        assertThat(warnings().get(0))
                .as("The warning says where the check runs, and names the test class and the"
                        + " test style the check skips.")
                .isEqualTo("The row count check is on, but it runs only for tests of a"
                        + " DefaultPrepAndExpectedTestCase, so it does not check java.lang.String"
                        + " or any other test that the setUp() and tearDown() of DatabaseTestCase"
                        + " drive, such as a DBTestCase subclass: these pass whether or not they"
                        + " leave rows behind. To check them, run them through a"
                        + " DefaultPrepAndExpectedTestCase. dbUnit logs this warning once in the"
                        + " JVM.");
    }

    @Test
    void testWarnIfEnabled_warningForDbUnitExtension_warnsNamingTheTestClassTheExtensionAndTheWayOut()
    {
        final RowCountCheckNotRunWarning warning = RowCountCheckNotRunWarning.forDbUnitExtension();

        warning.warnIfEnabled(String.class, configWithTheCheck(true));
        warning.warnIfEnabled(Integer.class, configWithTheCheck(true));

        assertThat(warnings()).as("The first DbUnitExtension test that the check skips is warned"
                + " about, and no later one.").hasSize(1);
        assertThat(warnings().get(0))
                .as("The warning says where the check runs, and names the test class and the"
                        + " extension that runs it.")
                .isEqualTo("The row count check is on, but it runs only for tests of a"
                        + " DefaultPrepAndExpectedTestCase, so it does not check java.lang.String"
                        + " or any other test that DbUnitExtension runs: these pass whether or not"
                        + " they leave rows behind. To check them, run them through a"
                        + " DefaultPrepAndExpectedTestCase. dbUnit logs this warning once in the"
                        + " JVM.");
    }

    @Test
    void testWarnIfEnabled_warningsForBothTestStyles_eachWarnsOnce()
    {
        final RowCountCheckNotRunWarning databaseTestCases = new RowCountCheckNotRunWarning();
        final RowCountCheckNotRunWarning extensionTests =
                RowCountCheckNotRunWarning.forDbUnitExtension();

        databaseTestCases.warnIfEnabled(String.class, configWithTheCheck(true));
        extensionTests.warnIfEnabled(Integer.class, configWithTheCheck(true));

        assertThat(warnings()).as("A build with both kinds of test learns about each, as each"
                + " has its own way to be checked.").hasSize(2);
    }

    @Test
    void testWarnIfEnabled_checkEnabledByTheSystemProperty_warns()
    {
        final RowCountCheckNotRunWarning warning = new RowCountCheckNotRunWarning();
        System.setProperty(RowCountCheckConfiguration.DBUNIT_ROW_COUNT_CHECK, "true");

        warning.warnIfEnabled(String.class, configWithTheCheck(false));

        assertThat(warnings()).as("A build that force-enables the check with the system property"
                + " is the case the warning exists for.").hasSize(1);
    }

    @Test
    void testWarnIfEnabled_checkDisabled_logsNoWarning()
    {
        final RowCountCheckNotRunWarning warning = new RowCountCheckNotRunWarning();

        warning.warnIfEnabled(String.class, configWithTheCheck(false));

        assertThat(warnings()).as("A test with the check off loses nothing.").isEmpty();
    }

    @Test
    void testWarnIfEnabled_checkDisabledThenEnabled_warnsForTheEnabledOne()
    {
        final RowCountCheckNotRunWarning warning = new RowCountCheckNotRunWarning();

        warning.warnIfEnabled(String.class, configWithTheCheck(false));
        warning.warnIfEnabled(Integer.class, configWithTheCheck(true));

        assertThat(warnings()).as("A test with the check off does not use up the warning.")
                .singleElement().asString().contains("java.lang.Integer");
    }

    @Test
    void testWarnIfEnabled_invalidSystemProperty_logsNoWarningAndThrowsNothing()
    {
        final RowCountCheckNotRunWarning warning = new RowCountCheckNotRunWarning();
        System.setProperty(RowCountCheckConfiguration.DBUNIT_ROW_COUNT_CHECK, "yes");

        warning.warnIfEnabled(String.class, configWithTheCheck(true));

        assertThat(warnings()).as("A value the check rejects does not fail a test that the check"
                + " never runs for.").isEmpty();
    }
}
