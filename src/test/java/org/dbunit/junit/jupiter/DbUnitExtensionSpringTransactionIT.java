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
import static org.junit.platform.engine.discovery.DiscoverySelectors.selectClass;

import java.sql.Connection;
import java.sql.Statement;
import java.util.List;
import java.util.stream.Collectors;

import javax.sql.DataSource;

import org.dbunit.DataSourceDatabaseTester;
import org.dbunit.DatabaseEnvironment;
import org.dbunit.DatabaseProfile;
import org.dbunit.DefaultDatabaseTester;
import org.dbunit.IDatabaseTester;
import org.dbunit.IOperationListener;
import org.dbunit.database.DatabaseConfig;
import org.dbunit.database.IDatabaseConnection;
import org.dbunit.database.rowcount.ClearRowCountCheckSystemProperties;
import org.dbunit.dataset.xml.FlatXmlDataSetBuilder;
import org.dbunit.operation.DatabaseOperation;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.platform.engine.TestExecutionResult;
import org.junit.platform.testkit.engine.EngineTestKit;
import org.junit.platform.testkit.engine.Event;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.TransactionAwareDataSourceProxy;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

/**
 * Integration test of what {@link DbUnitExtension} does when a test runs in a transaction that
 * Spring's test context framework manages, which {@code SpringExtension} starts for a
 * {@code @Transactional} test before the extension's steps run. The tests with a tester of its
 * own change no data, so they cannot wait for a lock of the test transaction; the test with a
 * tester on a {@code TransactionAwareDataSourceProxy} changes the rows its setup seeded, inside
 * the transaction that dbUnit then joins.
 */
@ClearRowCountCheckSystemProperties
class DbUnitExtensionSpringTransactionIT
{
    private static final String TEST_TABLE = "TEST_TABLE";

    @Test
    void testBeforeTestExecution_transactionalSpringTest_warnsOnceForTheClass() throws Exception
    {
        final DatabaseEnvironment environment = DatabaseEnvironment.getInstance();
        TransactionalSample.tester = noOpListenerTesterOf(environment);

        final List<ILoggingEvent> warnings = warningsWhileRunning(TransactionalSample.class, 2);

        assertThat(warnings).as("Two transactional test methods warn once for their class.")
                .hasSize(1);
        assertThat(warnings.get(0).getFormattedMessage())
                .as("The warning names the test class, the effect and the ways out.")
                .contains(TransactionalSample.class.getName(), "Spring test-managed transaction",
                        "TransactionAwareDataSourceProxy", "@Transactional")
                .doesNotContain("@DbUnit");
    }

    @Test
    void testBeforeTestExecution_transactionAwareTesterThatVerifiesTheTestsChange_passesAndWarns()
            throws Exception
    {
        final DatabaseEnvironment environment = DatabaseEnvironment.getInstance();
        TransactionAwareTesterSample.profile = environment.getProfile();

        final List<ILoggingEvent> warnings =
                warningsWhileRunning(TransactionAwareTesterSample.class, 1);

        assertThat(warnings).as("The warning does not tell the two kinds of tester apart, so it"
                + " is logged for a tester that joins the transaction too.").hasSize(1);
    }

    @Test
    void testBeforeTestExecution_springTestWithoutATransaction_doesNotWarn() throws Exception
    {
        final DatabaseEnvironment environment = DatabaseEnvironment.getInstance();
        NonTransactionalSample.tester = noOpListenerTesterOf(environment);

        final List<ILoggingEvent> warnings =
                warningsWhileRunning(NonTransactionalSample.class, 2);

        assertThat(warnings).as("A Spring test with no test-managed transaction is not warned"
                + " about.").isEmpty();
    }

    @Test
    void testBeforeTestExecution_rowCountCheckEnabledInATransaction_failsBeforeCounting()
            throws Exception
    {
        final DatabaseEnvironment environment = DatabaseEnvironment.getInstance();
        try
        {
            final DefaultDatabaseTester tester = noOpListenerTesterOf(environment);
            tester.getConnection().getConfig()
                    .setFeature(DatabaseConfig.FEATURE_ROW_COUNT_CHECK, true);
            CheckedTransactionalSample.tester = tester;

            final Event failed = EngineTestKit.engine("junit-jupiter")
                    .selectors(selectClass(CheckedTransactionalSample.class)).execute()
                    .testEvents().failed().stream().findFirst().orElseThrow(
                            () -> new AssertionError("Expected one failed test event."));

            final Throwable reported = failed.getRequiredPayload(TestExecutionResult.class)
                    .getThrowable().orElseThrow(
                            () -> new AssertionError("Expected a reported throwable."));
            assertThat(reported)
                    .as("The row count check cannot run in the transaction, which the failure"
                            + " says, with the ways out.")
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("Spring test-managed transaction")
                    .hasMessageContaining("-Ddbunit.rowCountCheck=false");
        } finally
        {
            environment.getConnection().getConfig()
                    .setFeature(DatabaseConfig.FEATURE_ROW_COUNT_CHECK, false);
            environment.closeConnection();
        }
    }

    private static List<ILoggingEvent> warningsWhileRunning(final Class<?> sampleClass,
            final int tests)
    {
        final Logger logger = (Logger) LoggerFactory.getLogger(DbUnitExtension.class);
        final ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try
        {
            EngineTestKit.engine("junit-jupiter").selectors(selectClass(sampleClass)).execute()
                    .testEvents()
                    .assertStatistics(stats -> stats.started(tests).succeeded(tests));
        } finally
        {
            logger.detachAppender(appender);
            appender.stop();
            deleteAllRowsQuietly();
        }
        return appender.list.stream().filter(event -> event.getLevel() == Level.WARN)
                .collect(Collectors.toList());
    }

    private static DefaultDatabaseTester noOpListenerTesterOf(
            final DatabaseEnvironment environment) throws Exception
    {
        final IDatabaseConnection connection = environment.getConnection();
        connection.getConfig().setFeature(DatabaseConfig.FEATURE_ROW_COUNT_CHECK, false);
        final DefaultDatabaseTester tester = new DefaultDatabaseTester(connection);
        tester.setOperationListener(IOperationListener.NO_OP_OPERATION_LISTENER);
        tester.setSetUpOperation(DatabaseOperation.NONE);
        tester.setTearDownOperation(DatabaseOperation.NONE);
        return tester;
    }

    private static void deleteAllRowsQuietly()
    {
        try (Statement statement = DatabaseEnvironment.getInstance().getConnection()
                .getConnection().createStatement())
        {
            statement.execute("DELETE FROM " + TEST_TABLE);
        } catch (final Exception e)
        {
            // best-effort cleanup only; a failure here must not fail the test that already ran
        }
    }

    @Configuration
    static class TransactionConfig
    {
        @Bean
        DataSource dataSource() throws Exception
        {
            final DatabaseProfile profile = DatabaseEnvironment.getInstance().getProfile();
            return new DriverManagerDataSource(profile.getConnectionUrl(), profile.getUser(),
                    profile.getPassword());
        }

        @Bean
        PlatformTransactionManager transactionManager(final DataSource dataSource)
        {
            return new DataSourceTransactionManager(dataSource);
        }
    }

    @ExtendWith({SpringExtension.class, DbUnitExtension.class})
    @ContextConfiguration(classes = TransactionConfig.class)
    static class TransactionalSample
    {
        static IDatabaseTester tester;

        IDatabaseTester databaseTester = tester;

        @Test
        @Transactional
        void firstTransactionalTest()
        {
        }

        @Test
        @Transactional
        void secondTransactionalTest()
        {
        }
    }

    @ExtendWith({SpringExtension.class, DbUnitExtension.class})
    @ContextConfiguration(classes = TransactionConfig.class)
    static class CheckedTransactionalSample
    {
        static IDatabaseTester tester;

        IDatabaseTester databaseTester = tester;

        @Test
        @Transactional
        void transactionalTestWithTheCheckOn()
        {
        }
    }

    @ExtendWith({SpringExtension.class, DbUnitExtension.class})
    @ContextConfiguration(classes = TransactionConfig.class)
    static class TransactionAwareTesterSample
    {
        static DatabaseProfile profile;

        @Autowired
        DataSource dataSource;

        IDatabaseTester databaseTester;

        @BeforeEach
        void joinTheTransaction() throws Exception
        {
            final DataSourceDatabaseTester tester = new DataSourceDatabaseTester(
                    new TransactionAwareDataSourceProxy(dataSource), profile.getSchema());
            tester.setDataSet(new FlatXmlDataSetBuilder()
                    .build(getClass().getResource("it-prep.xml")));
            tester.setSetUpOperation(DatabaseOperation.CLEAN_INSERT);
            tester.setTearDownOperation(DatabaseOperation.DELETE_ALL);
            databaseTester = tester;
        }

        @Test
        @Transactional
        void mutateTheSeededRow() throws Exception
        {
            final Connection connection = DataSourceUtils.getConnection(dataSource);
            try (Statement statement = connection.createStatement())
            {
                statement.execute("UPDATE " + TEST_TABLE
                        + " SET COLUMN1 = 'after' WHERE COLUMN0 = 'row0'");
            }
        }
    }

    @ExtendWith({SpringExtension.class, DbUnitExtension.class})
    @ContextConfiguration(classes = TransactionConfig.class)
    static class NonTransactionalSample
    {
        static IDatabaseTester tester;

        IDatabaseTester databaseTester = tester;

        @Test
        void firstTest()
        {
        }

        @Test
        void secondTest()
        {
        }
    }
}
