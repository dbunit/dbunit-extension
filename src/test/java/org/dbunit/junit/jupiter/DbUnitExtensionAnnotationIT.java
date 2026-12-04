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
import static org.junit.platform.testkit.engine.EventConditions.finishedWithFailure;
import static org.junit.platform.testkit.engine.TestExecutionResultConditions.instanceOf;
import static org.junit.platform.testkit.engine.TestExecutionResultConditions.message;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import org.dbunit.DatabaseEnvironment;
import org.dbunit.DatabaseProfile;
import org.dbunit.DatabaseUnitException;
import org.dbunit.DefaultDatabaseTester;
import org.dbunit.DefaultPrepAndExpectedTestCase;
import org.dbunit.IDatabaseTester;
import org.dbunit.IOperationListener;
import org.dbunit.JdbcDatabaseTester;
import org.dbunit.PrepAndExpectedTestCase;
import org.dbunit.VerifyTableDefinition;
import org.dbunit.annotation.DbUnitConfig;
import org.dbunit.annotation.DbUnitProperty;
import org.dbunit.annotation.DbUnitExpected;
import org.dbunit.annotation.DbUnitPrep;
import org.dbunit.annotation.DbUnitSetUpOperation;
import org.dbunit.annotation.DbUnitTearDownOperation;
import org.dbunit.annotation.DbUnitTestCase;
import org.dbunit.annotation.DbUnitTester;
import org.dbunit.annotation.DbUnitVerifyTable;
import org.dbunit.assertion.DbComparisonFailure;
import org.dbunit.assertion.comparer.value.ValueComparer;
import org.dbunit.database.CachingConnectionProvider;
import org.dbunit.database.IDatabaseConnection;
import org.dbunit.dataset.IDataSet;
import org.dbunit.operation.DatabaseOperation;
import org.dbunit.operation.DbUnitOperation;
import org.dbunit.util.fileloader.FlatXmlDataFileLoader;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.platform.engine.TestExecutionResult;
import org.junit.platform.testkit.engine.EngineExecutionResults;
import org.junit.platform.testkit.engine.EngineTestKit;

/**
 * Real-database (hsqldb) integration test of the annotation-driven path through
 * {@link DbUnitExtension}: {@code @DbUnitPrep} seeds, the test mutates, {@code @DbUnitExpected}
 * verifies, and {@code @DbUnitTearDownOperation} cleans up - plus a class-level
 * {@code @DbUnitSetUpOperation} operation staying in force across a method that declares its own
 * {@code @DbUnitPrep}, the override trap the split between the two annotations exists to prevent - and the
 * {@code @DbUnitTestCase}/{@code databaseTesterFactory()} resolution tiers, which
 * {@code AnnotatedTestExecutorTest}'s mocked tester/test case cannot prove actually drive a real
 * connection end to end.
 */
class DbUnitExtensionAnnotationIT
{
    private static final String TEST_TABLE = "TEST_TABLE";
    private static final String PK_TABLE = "PK_TABLE";

    @Test
    void testAfterTestExecution_classLevelDefinitionsClassAndBareExpected_appliesTheDefinitionsClassRulesToTheDatasetsTables()
            throws Exception
    {
        final DatabaseEnvironment environment = DatabaseEnvironment.getInstance();
        try
        {
            final IDatabaseConnection connection = environment.getConnection();
            DefinitionsClassRulesSample.databaseTester = new DefaultDatabaseTester(connection);
            DefinitionsClassRulesSample.databaseTester
                    .setOperationListener(IOperationListener.NO_OP_OPERATION_LISTENER);

            EngineTestKit.engine("junit-jupiter")
                    .selectors(selectClass(DefinitionsClassRulesSample.class)).execute()
                    .testEvents()
                    .assertStatistics(stats -> stats.started(1).succeeded(1));
        } finally
        {
            deleteAllRowsQuietly(environment, TEST_TABLE);
            environment.closeConnection();
        }
    }

    @Test
    void testAfterTestExecution_includeNamesNoColumn_failsTheTest() throws Exception
    {
        final DatabaseEnvironment environment = DatabaseEnvironment.getInstance();
        try
        {
            final IDatabaseConnection connection = environment.getConnection();
            MisspelledIncludeSample.databaseTester = new DefaultDatabaseTester(connection);
            MisspelledIncludeSample.databaseTester
                    .setOperationListener(IOperationListener.NO_OP_OPERATION_LISTENER);

            EngineTestKit.engine("junit-jupiter")
                    .selectors(selectClass(MisspelledIncludeSample.class)).execute().testEvents()
                    .assertThatEvents().haveExactly(1, finishedWithFailure(
                            instanceOf(DatabaseUnitException.class),
                            message(text -> text.contains("'COLUMN_1' to include for table"))));
        } finally
        {
            deleteAllRowsQuietly(environment, TEST_TABLE);
            environment.closeConnection();
        }
    }

    @Test
    void testAfterTestExecution_includeNamesNoColumnAndFailFeatureFalse_passesTheTest()
            throws Exception
    {
        final DatabaseEnvironment environment = DatabaseEnvironment.getInstance();
        try
        {
            final IDatabaseConnection connection = environment.getConnection();
            WarnedMisspelledIncludeSample.databaseTester = new DefaultDatabaseTester(connection);
            WarnedMisspelledIncludeSample.databaseTester
                    .setOperationListener(IOperationListener.NO_OP_OPERATION_LISTENER);

            EngineTestKit.engine("junit-jupiter")
                    .selectors(selectClass(WarnedMisspelledIncludeSample.class)).execute()
                    .testEvents().assertStatistics(stats -> stats.started(1).succeeded(1));
        } finally
        {
            deleteAllRowsQuietly(environment, TEST_TABLE);
            environment.closeConnection();
        }
    }

    @Test
    void testAfterTestExecution_prepMutateExpected_verifiesAndCleansUp() throws Exception
    {
        final DatabaseEnvironment environment = DatabaseEnvironment.getInstance();
        try
        {
            final IDatabaseConnection connection = environment.getConnection();
            PrepExpectedSample.databaseTester = new DefaultDatabaseTester(connection);
            PrepExpectedSample.databaseTester
                    .setOperationListener(IOperationListener.NO_OP_OPERATION_LISTENER);

            EngineTestKit.engine("junit-jupiter")
                    .selectors(selectClass(PrepExpectedSample.class)).execute().testEvents()
                    .assertStatistics(stats -> stats.started(1).succeeded(1));

            // The tester's no-op listener keeps the test case from closing the environment's
            // connection, so it is still open to verify with.
            final IDatabaseConnection verifyConnection = environment.getConnection();
            assertThat(rowCount(verifyConnection, TEST_TABLE))
                    .as("@DbUnitTearDownOperation(DELETE_ALL) must have cleaned up.")
                    .isZero();
        } finally
        {
            deleteAllRowsQuietly(environment, TEST_TABLE);
            environment.closeConnection();
        }
    }

    @Test
    void testAfterTestExecution_jsonPrepAndExpectedFiles_verifiesAndCleansUp() throws Exception
    {
        final DatabaseEnvironment environment = DatabaseEnvironment.getInstance();
        try
        {
            final IDatabaseConnection connection = environment.getConnection();
            JsonPrepExpectedSample.databaseTester = new DefaultDatabaseTester(connection);
            JsonPrepExpectedSample.databaseTester
                    .setOperationListener(IOperationListener.NO_OP_OPERATION_LISTENER);

            EngineTestKit.engine("junit-jupiter")
                    .selectors(selectClass(JsonPrepExpectedSample.class)).execute().testEvents()
                    .assertStatistics(stats -> stats.started(1).succeeded(1));

            final IDatabaseConnection verifyConnection = environment.getConnection();
            assertThat(rowCount(verifyConnection, TEST_TABLE))
                    .as("An annotated test must load a JSON @DbUnitPrep and @DbUnitExpected"
                            + " file through the default FileExtensionDataFileLoader (dispatched"
                            + " by the .json extension to JsonDataFileLoader), verify, and run"
                            + " @DbUnitTearDownOperation(DELETE_ALL) - end to end, the same as"
                            + " flat XML.")
                    .isZero();
        } finally
        {
            deleteAllRowsQuietly(environment, TEST_TABLE);
            environment.closeConnection();
        }
    }

    @Test
    void testBeforeTestExecution_classLevelSetupOperation_survivesMethodLevelPrep()
            throws Exception
    {
        final DatabaseEnvironment environment = DatabaseEnvironment.getInstance();
        try
        {
            final IDatabaseConnection connection = environment.getConnection();
            ClassLevelOperationSample.databaseTester = new DefaultDatabaseTester(connection);
            ClassLevelOperationSample.databaseTester
                    .setOperationListener(IOperationListener.NO_OP_OPERATION_LISTENER);
            try (Statement statement = connection.getConnection().createStatement())
            {
                statement.execute("INSERT INTO " + PK_TABLE
                        + " (PK0, PK1, PK2, NORMAL0) VALUES (997, 997, 997, 'preexisting')");
            }

            EngineTestKit.engine("junit-jupiter")
                    .selectors(selectClass(ClassLevelOperationSample.class)).execute()
                    .testEvents().assertStatistics(stats -> stats.started(1).succeeded(1));

            assertThat(rowCountForPks(connection, 997, 998))
                    .as("REFRESH (an upsert) must not have wiped the pre-existing row (PK 997)"
                            + " the way CLEAN_INSERT would have; the class-level"
                            + " @DbUnitSetUpOperation"
                            + " operation must have survived the method's own @DbUnitPrep"
                            + " (which seeds PK 998).")
                    .isEqualTo(2);
        } finally
        {
            deletePksQuietly(environment, 997, 998);
            environment.closeConnection();
        }
    }

    @Test
    void testBeforeTestExecution_classLevelSetupOperationWithExpected_survivesMethodLevelPrep()
            throws Exception
    {
        final DatabaseEnvironment environment = DatabaseEnvironment.getInstance();
        try
        {
            final IDatabaseConnection connection = environment.getConnection();
            ClassLevelOperationWithExpectedSample.databaseTester =
                    new DefaultDatabaseTester(connection);
            ClassLevelOperationWithExpectedSample.databaseTester
                    .setOperationListener(IOperationListener.NO_OP_OPERATION_LISTENER);
            // CLEAN_INSERT empties PK_TABLE first, so rows other integration tests left behind
            // cannot reach the whole-table comparison the sample ends with, while the sample's
            // REFRESH still has a row of its own to preserve.
            final IDataSet preexisting = new FlatXmlDataFileLoader()
                    .load("/org/dbunit/junit/jupiter/annotation-it-pk-preexisting.xml");
            DatabaseOperation.CLEAN_INSERT.execute(connection, preexisting);

            EngineTestKit.engine("junit-jupiter")
                    .selectors(selectClass(ClassLevelOperationWithExpectedSample.class)).execute()
                    .testEvents().assertStatistics(stats -> stats.started(1).succeeded(1));

            assertThat(rowCountForPks(connection, 895, 998))
                    .as("REFRESH (an upsert) must not have wiped the pre-existing row (PK 895)"
                            + " the way CLEAN_INSERT would have; the class-level"
                            + " @DbUnitSetUpOperation"
                            + " operation must apply together with @DbUnitExpected too.")
                    .isEqualTo(2);
        } finally
        {
            deletePksQuietly(environment, 895, 998);
            environment.closeConnection();
        }
    }

    @Test
    void testBeforeTestExecution_prepAloneAndTesterPresetToRefresh_runsTheTestersRefresh()
            throws Exception
    {
        final DatabaseEnvironment environment = DatabaseEnvironment.getInstance();
        try
        {
            final IDatabaseConnection connection = environment.getConnection();
            TestersOwnOperationSample.databaseTester = new DefaultDatabaseTester(connection);
            TestersOwnOperationSample.databaseTester
                    .setOperationListener(IOperationListener.NO_OP_OPERATION_LISTENER);
            TestersOwnOperationSample.databaseTester.setSetUpOperation(DatabaseOperation.REFRESH);
            try (Statement statement = connection.getConnection().createStatement())
            {
                statement.execute("INSERT INTO " + PK_TABLE
                        + " (PK0, PK1, PK2, NORMAL0) VALUES (997, 997, 997, 'preexisting')");
            }

            EngineTestKit.engine("junit-jupiter")
                    .selectors(selectClass(TestersOwnOperationSample.class)).execute()
                    .testEvents().assertStatistics(stats -> stats.started(1).succeeded(1));

            assertThat(rowCountForPks(connection, 997, 998))
                    .as("@DbUnitPrep alone names only the dataset, so the REFRESH the tester was"
                            + " preset to ran: it did not wipe the pre-existing row (PK 997) the"
                            + " way a CLEAN_INSERT would have, and it seeded the prep row (PK"
                            + " 998).")
                    .isEqualTo(2);
        } finally
        {
            deletePksQuietly(environment, 997, 998);
            environment.closeConnection();
        }
    }

    @Test
    void testAfterTestExecution_noPrepFilesAndDataSetFromBeforeEach_setsUpNothing()
            throws Exception
    {
        final DatabaseEnvironment environment = DatabaseEnvironment.getInstance();
        try
        {
            final IDatabaseConnection connection = environment.getConnection();
            TestersOwnDataSetSample.databaseTester = new DefaultDatabaseTester(connection);
            TestersOwnDataSetSample.databaseTester
                    .setOperationListener(IOperationListener.NO_OP_OPERATION_LISTENER);
            deleteAllRowsQuietly(environment, TEST_TABLE);

            EngineTestKit.engine("junit-jupiter")
                    .selectors(selectClass(TestersOwnDataSetSample.class)).execute().testEvents()
                    .assertStatistics(stats -> stats.started(1).succeeded(1));

            assertThat(rowCount(connection, TEST_TABLE))
                    .as("The dataset a @BeforeEach method gave the tester is not set up, which"
                            + " the sample asserts, so the table is still empty after the test.")
                    .isZero();
        } finally
        {
            deleteAllRowsQuietly(environment, TEST_TABLE);
            environment.closeConnection();
        }
    }

    @Test
    void testAfterTestExecution_injectedTestCaseBuiltWithItsTesterAndOperations_verifiesAndCleansUp()
            throws Exception
    {
        final DatabaseEnvironment environment = DatabaseEnvironment.getInstance();
        try
        {
            EngineTestKit.engine("junit-jupiter")
                    .selectors(selectClass(InjectedTestCaseSample.class)).execute().testEvents()
                    .assertStatistics(stats -> stats.started(1).succeeded(1));

            // The tester's no-op listener keeps the test case from closing the environment's
            // connection, so it is still open to verify with.
            final IDatabaseConnection verifyConnection = environment.getConnection();
            assertThat(rowCount(verifyConnection, TEST_TABLE))
                    .as("The DELETE_ALL teardown operation its tester was built with, driven"
                            + " through the @DbUnitTestCase-injected PrepAndExpectedTestCase,"
                            + " must have cleaned up.")
                    .isZero();
        } finally
        {
            deleteAllRowsQuietly(environment, TEST_TABLE);
            environment.closeConnection();
        }
    }

    @Test
    void testAfterTestExecution_realJdbcDatabaseTesterWithExpected_verifiesAndCleansUp()
            throws Exception
    {
        final DatabaseEnvironment environment = DatabaseEnvironment.getInstance();
        try
        {
            JdbcTesterWithExpectedSample.databaseTester = newJdbcDatabaseTester(environment);

            EngineTestKit.engine("junit-jupiter")
                    .selectors(selectClass(JdbcTesterWithExpectedSample.class)).execute()
                    .testEvents().assertStatistics(stats -> stats.started(1).succeeded(1));

            final IDatabaseConnection verifyConnection = environment.getConnection();
            assertThat(rowCount(verifyConnection, TEST_TABLE))
                    .as("A test with @DbUnitExpected driven through a real JdbcDatabaseTester - a"
                            + " fresh physical connection per getConnection() call, its default"
                            + " DefaultOperationListener left as it is, not a"
                            + " NO_OP-listener DefaultDatabaseTester as the samples above use -"
                            + " must still run setup, verify (against an injected Connection's"
                            + " mutation), and @DbUnitTearDownOperation(DELETE_ALL) end to end.")
                    .isZero();
        } finally
        {
            deleteAllRowsQuietly(environment, TEST_TABLE);
            environment.closeConnection();
        }
    }

    @Test
    void testAfterTestExecution_realJdbcDatabaseTesterNoExpected_setsUpAndTearsDown()
            throws Exception
    {
        final DatabaseEnvironment environment = DatabaseEnvironment.getInstance();
        try
        {
            JdbcTesterNoExpectedSample.databaseTester = newJdbcDatabaseTester(environment);

            EngineTestKit.engine("junit-jupiter")
                    .selectors(selectClass(JdbcTesterNoExpectedSample.class)).execute()
                    .testEvents().assertStatistics(stats -> stats.started(1).succeeded(1));

            final IDatabaseConnection verifyConnection = environment.getConnection();
            assertThat(rowCount(verifyConnection, TEST_TABLE))
                    .as("A test without @DbUnitExpected, driven through a real"
                            + " JdbcDatabaseTester - a fresh physical connection per"
                            + " getConnection() call, its default DefaultOperationListener left"
                            + " as it is - must still apply @DbUnitPrep and"
                            + " @DbUnitTearDownOperation(DELETE_ALL) end to end.")
                    .isZero();
        } finally
        {
            deleteAllRowsQuietly(environment, TEST_TABLE);
            environment.closeConnection();
        }
    }

    @Test
    void testAfterTestExecution_cachingProviderAndNoOpListener_reusesConnectionAcrossMethods()
            throws Exception
    {
        final DatabaseEnvironment environment = DatabaseEnvironment.getInstance();
        final DatabaseProfile profile = environment.getProfile();
        final CachingConnectionProvider provider = new CachingConnectionProvider();
        CachingProviderSample.connectionsSeen.clear();
        try
        {
            CachingProviderSample.databaseTester = new JdbcDatabaseTester(
                    profile.getDriverClass(), profile.getConnectionUrl(), profile.getUser(),
                    profile.getPassword(), profile.getSchema(), provider);
            CachingProviderSample.databaseTester
                    .setOperationListener(IOperationListener.NO_OP_OPERATION_LISTENER);

            EngineTestKit.engine("junit-jupiter")
                    .selectors(selectClass(CachingProviderSample.class)).execute().testEvents()
                    .assertStatistics(stats -> stats.started(2).succeeded(2));

            assertThat(CachingProviderSample.connectionsSeen)
                    .as("The no-op listener with a CachingConnectionProvider must hand both"
                            + " test methods the same physical Connection - the extension must"
                            + " not close the cached connection after the first test.")
                    .hasSize(2)
                    .satisfies(seen -> assertThat(seen.get(0)).isSameAs(seen.get(1)));
        } finally
        {
            deleteAllRowsQuietly(environment, TEST_TABLE);
            provider.close();
            environment.closeConnection();
        }
    }

    @Test
    void testTestFactory_threeDynamicTestsEachAddingARow_prepLoadsOnceAndVerifiesAfterTheLast()
            throws Exception
    {
        final DatabaseEnvironment environment = DatabaseEnvironment.getInstance();
        try
        {
            final IDatabaseConnection connection = environment.getConnection();
            AddingRowsFactorySample.databaseTester = new DefaultDatabaseTester(connection);
            AddingRowsFactorySample.databaseTester
                    .setOperationListener(IOperationListener.NO_OP_OPERATION_LISTENER);

            final EngineExecutionResults results = EngineTestKit.engine("junit-jupiter")
                    .selectors(selectClass(AddingRowsFactorySample.class)).execute();

            results.testEvents().assertStatistics(stats -> stats.started(3).succeeded(3));
            assertThat(containerFailures(results))
                    .as("The dynamic tests share one prep, and the verification sees the rows of"
                            + " all three.")
                    .isEmpty();
        } finally
        {
            AddingRowsFactorySample.databaseTester = null;
            deleteAllRowsQuietly(environment, TEST_TABLE);
            environment.closeConnection();
        }
    }

    @Test
    void testTestFactory_dynamicTestsWriteNothing_factoryContainerFailsTheVerification()
            throws Exception
    {
        final DatabaseEnvironment environment = DatabaseEnvironment.getInstance();
        try
        {
            final IDatabaseConnection connection = environment.getConnection();
            WritingNothingFactorySample.databaseTester = new DefaultDatabaseTester(connection);
            WritingNothingFactorySample.databaseTester
                    .setOperationListener(IOperationListener.NO_OP_OPERATION_LISTENER);

            final EngineExecutionResults results = EngineTestKit.engine("junit-jupiter")
                    .selectors(selectClass(WritingNothingFactorySample.class)).execute();

            results.testEvents().assertStatistics(stats -> stats.started(3).succeeded(3));
            assertThat(containerFailures(results))
                    .as("The verification runs once for the factory method and fails its"
                            + " container.")
                    .singleElement().isInstanceOf(DbComparisonFailure.class);
        } finally
        {
            WritingNothingFactorySample.databaseTester = null;
            deleteAllRowsQuietly(environment, TEST_TABLE);
            environment.closeConnection();
        }
    }

    @Test
    void testTestFactory_dynamicTestFails_verificationStillRuns() throws Exception
    {
        final DatabaseEnvironment environment = DatabaseEnvironment.getInstance();
        try
        {
            final IDatabaseConnection connection = environment.getConnection();
            FailingFactorySample.databaseTester = new DefaultDatabaseTester(connection);
            FailingFactorySample.databaseTester
                    .setOperationListener(IOperationListener.NO_OP_OPERATION_LISTENER);

            final EngineExecutionResults results = EngineTestKit.engine("junit-jupiter")
                    .selectors(selectClass(FailingFactorySample.class)).execute();

            results.testEvents().assertStatistics(stats -> stats.started(1).failed(1));
            assertThat(containerFailures(results))
                    .as("A failed dynamic test does not skip the verification of the factory"
                            + " method.")
                    .singleElement().isInstanceOf(DbComparisonFailure.class);
        } finally
        {
            FailingFactorySample.databaseTester = null;
            deleteAllRowsQuietly(environment, TEST_TABLE);
            environment.closeConnection();
        }
    }

    private static List<Throwable> containerFailures(final EngineExecutionResults results)
    {
        return results.containerEvents().failed().stream()
                .map(event -> event.getRequiredPayload(TestExecutionResult.class))
                .map(result -> result.getThrowable().orElse(null)).collect(Collectors.toList());
    }

    private static DynamicTest addRow(final IDatabaseTester databaseTester, final int number)
    {
        final String name = "row" + number;
        return DynamicTest.dynamicTest(name, () ->
        {
            final IDatabaseConnection connection = databaseTester.getConnection();
            assertThat(rowCount(connection, TEST_TABLE))
                    .as("The dynamic test sees the prep row and the rows added before it.")
                    .isEqualTo(number);
            try (Statement statement = connection.getConnection().createStatement())
            {
                statement.execute("INSERT INTO " + TEST_TABLE + " (COLUMN0, COLUMN1) VALUES ('"
                        + name + "', 'dynamic')");
            }
        });
    }

    private static IDatabaseTester newJdbcDatabaseTester(final DatabaseEnvironment environment)
            throws Exception
    {
        final DatabaseProfile profile = environment.getProfile();
        return new JdbcDatabaseTester(profile.getDriverClass(), profile.getConnectionUrl(),
                profile.getUser(), profile.getPassword(), profile.getSchema());
    }

    private static int rowCount(final IDatabaseConnection connection, final String tableName)
            throws Exception
    {
        try (Statement statement = connection.getConnection().createStatement();
                ResultSet resultSet =
                        statement.executeQuery("SELECT COUNT(*) FROM " + tableName))
        {
            resultSet.next();
            return resultSet.getInt(1);
        }
    }

    private static int rowCountForPks(final IDatabaseConnection connection, final int... pk0s)
            throws Exception
    {
        final String inList = pkInList(pk0s);
        try (Statement statement = connection.getConnection().createStatement();
                ResultSet resultSet = statement.executeQuery(
                        "SELECT COUNT(*) FROM " + PK_TABLE + " WHERE PK0 IN (" + inList + ")"))
        {
            resultSet.next();
            return resultSet.getInt(1);
        }
    }

    private static String pkInList(final int... pk0s)
    {
        final StringBuilder inList = new StringBuilder();
        for (int i = 0; i < pk0s.length; i++)
        {
            if (i > 0)
            {
                inList.append(',');
            }
            inList.append(pk0s[i]);
        }
        return inList.toString();
    }

    private static void deleteAllRowsQuietly(final DatabaseEnvironment environment,
            final String tableName)
    {
        try (Statement statement =
                environment.getConnection().getConnection().createStatement())
        {
            statement.execute("DELETE FROM " + tableName);
        } catch (final Exception e)
        {
            // best-effort cleanup only; a failure here must not fail the test that already ran
        }
    }

    private static void deletePksQuietly(final DatabaseEnvironment environment,
            final int... pk0s)
    {
        final String inList = pkInList(pk0s);
        try (Statement statement =
                environment.getConnection().getConnection().createStatement())
        {
            statement.execute("DELETE FROM " + PK_TABLE + " WHERE PK0 IN (" + inList + ")");
        } catch (final Exception e)
        {
            // best-effort cleanup only; a failure here must not fail the test that already ran
        }
    }

    /**
     * The expected dataset decides which tables are verified, and this verify table definitions
     * class supplies the
     * rules of the one it defines: only the table's COLUMN0 is compared, so the value the sample
     * leaves in COLUMN1, which the expected file does not hold, passes.
     */
    public static class ComparesOnlyColumn0DefinitionsClass
    {
        public static final VerifyTableDefinition TEST_TABLE_RULES = new VerifyTableDefinition(
                TEST_TABLE, (String[]) null, new String[] {"COLUMN0"}, (ValueComparer) null,
                (Map<String, ValueComparer>) null);
    }

    @ExtendWith(DbUnitExtension.class)
    @DbUnitConfig(verifyDefinitions = ComparesOnlyColumn0DefinitionsClass.class)
    static class DefinitionsClassRulesSample
    {
        @DbUnitTester
        static IDatabaseTester databaseTester;

        @Test
        @DbUnitPrep("annotation-it-prep.xml")
        @DbUnitExpected("annotation-it-expected.xml")
        @DbUnitTearDownOperation(DbUnitOperation.DELETE_ALL)
        void testMutateToAValueTheExpectedFileLacks_definitionsClassComparesOnlyColumn0() throws Exception
        {
            try (Statement statement =
                    databaseTester.getConnection().getConnection().createStatement())
            {
                statement.execute("UPDATE " + TEST_TABLE
                        + " SET COLUMN1 = 'not in the expected file' WHERE COLUMN0 = 'row0'");
            }
        }
    }

    @ExtendWith(DbUnitExtension.class)
    static class MisspelledIncludeSample
    {
        @DbUnitTester
        static IDatabaseTester databaseTester;

        @Test
        @DbUnitPrep("annotation-it-prep.xml")
        @DbUnitExpected(value = "annotation-it-expected.xml",
                verify = @DbUnitVerifyTable(value = TEST_TABLE, include = {"COLUMN0", "COLUMN_1"}))
        @DbUnitTearDownOperation(DbUnitOperation.DELETE_ALL)
        void testWithdraw_misspelledInclude_failsTheVerification() throws Exception
        {
            try (Statement statement =
                    databaseTester.getConnection().getConnection().createStatement())
            {
                statement.execute(
                        "UPDATE " + TEST_TABLE + " SET COLUMN1 = 'after' WHERE COLUMN0 = 'row0'");
            }
        }
    }

    @ExtendWith(DbUnitExtension.class)
    @DbUnitConfig(properties = @DbUnitProperty(name = "failOnUnknownVerifyColumnName", value = "false"))
    static class WarnedMisspelledIncludeSample
    {
        @DbUnitTester
        static IDatabaseTester databaseTester;

        @Test
        @DbUnitPrep("annotation-it-prep.xml")
        @DbUnitExpected(value = "annotation-it-expected.xml",
                verify = @DbUnitVerifyTable(value = TEST_TABLE, include = {"COLUMN0", "COLUMN_1"}))
        @DbUnitTearDownOperation(DbUnitOperation.DELETE_ALL)
        void testWithdraw_misspelledIncludeAndFeatureFalse_passesTheVerification() throws Exception
        {
            try (Statement statement =
                    databaseTester.getConnection().getConnection().createStatement())
            {
                statement.execute(
                        "UPDATE " + TEST_TABLE + " SET COLUMN1 = 'after' WHERE COLUMN0 = 'row0'");
            }
        }
    }

    @ExtendWith(DbUnitExtension.class)
    static class PrepExpectedSample
    {
        @DbUnitTester
        static IDatabaseTester databaseTester;

        @Test
        @DbUnitPrep("annotation-it-prep.xml")
        @DbUnitExpected(value = "annotation-it-expected.xml",
                verify = @DbUnitVerifyTable(value = TEST_TABLE,
                        include = {"COLUMN0", "COLUMN1"}))
        @DbUnitTearDownOperation(DbUnitOperation.DELETE_ALL)
        void testWithdraw_sufficientBalance_decrementsBalance() throws Exception
        {
            try (Statement statement =
                    databaseTester.getConnection().getConnection().createStatement())
            {
                statement.execute(
                        "UPDATE " + TEST_TABLE + " SET COLUMN1 = 'after' WHERE COLUMN0 = 'row0'");
            }
        }
    }

    @ExtendWith(DbUnitExtension.class)
    static class JsonPrepExpectedSample
    {
        @DbUnitTester
        static IDatabaseTester databaseTester;

        @Test
        @DbUnitPrep("annotation-it-prep.json")
        @DbUnitExpected(value = "annotation-it-expected.json",
                verify = @DbUnitVerifyTable(value = TEST_TABLE,
                        include = {"COLUMN0", "COLUMN1"}))
        @DbUnitTearDownOperation(DbUnitOperation.DELETE_ALL)
        void testWithdraw_sufficientBalance_decrementsBalance() throws Exception
        {
            try (Statement statement =
                    databaseTester.getConnection().getConnection().createStatement())
            {
                statement.execute(
                        "UPDATE " + TEST_TABLE + " SET COLUMN1 = 'after' WHERE COLUMN0 = 'row0'");
            }
        }
    }

    @ExtendWith(DbUnitExtension.class)
    static class JdbcTesterWithExpectedSample
    {
        @DbUnitTester
        static IDatabaseTester databaseTester;

        @Test
        @DbUnitPrep("annotation-it-prep.xml")
        @DbUnitExpected(value = "annotation-it-expected.xml",
                verify = @DbUnitVerifyTable(value = TEST_TABLE,
                        include = {"COLUMN0", "COLUMN1"}))
        @DbUnitTearDownOperation(DbUnitOperation.DELETE_ALL)
        void testUpdate_throughInjectedConnection_verifiesAndCleansUp(
                final IDatabaseConnection connection) throws Exception
        {
            try (Statement statement = connection.getConnection().createStatement())
            {
                statement.execute(
                        "UPDATE " + TEST_TABLE + " SET COLUMN1 = 'after' WHERE COLUMN0 = 'row0'");
            }
        }
    }

    @ExtendWith(DbUnitExtension.class)
    static class JdbcTesterNoExpectedSample
    {
        @DbUnitTester
        static IDatabaseTester databaseTester;

        @Test
        @DbUnitPrep("annotation-it-prep.xml")
        @DbUnitTearDownOperation(DbUnitOperation.DELETE_ALL)
        void testPrepSeedsRow_visibleThroughInjectedConnection(final IDatabaseConnection connection)
                throws Exception
        {
            try (Statement statement = connection.getConnection().createStatement();
                    ResultSet resultSet = statement.executeQuery(
                            "SELECT COUNT(*) FROM " + TEST_TABLE + " WHERE COLUMN0 = 'row0'"))
            {
                resultSet.next();
                assertThat(resultSet.getInt(1))
                        .as("@DbUnitPrep's CLEAN_INSERT must have seeded the row on the same"
                                + " connection the injected parameter hands back, before the"
                                + " test method body runs.")
                        .isEqualTo(1);
            }
        }
    }

    @ExtendWith(DbUnitExtension.class)
    static class CachingProviderSample
    {
        static final List<Connection> connectionsSeen = new ArrayList<>();

        @DbUnitTester
        static IDatabaseTester databaseTester;

        @Test
        @DbUnitPrep("annotation-it-prep.xml")
        @DbUnitTearDownOperation(DbUnitOperation.DELETE_ALL)
        void testMethodOne(final IDatabaseConnection connection) throws Exception
        {
            connectionsSeen.add(connection.getConnection());
        }

        @Test
        @DbUnitPrep("annotation-it-prep.xml")
        @DbUnitTearDownOperation(DbUnitOperation.DELETE_ALL)
        void testMethodTwo(final IDatabaseConnection connection) throws Exception
        {
            connectionsSeen.add(connection.getConnection());
        }
    }

    @ExtendWith(DbUnitExtension.class)
    // databaseTester wraps the outer test's own connection, reused below (rowCountForPks) after
    // this sample class finishes running, so its listener is the no-op one.
    @DbUnitSetUpOperation(DbUnitOperation.REFRESH)
    static class ClassLevelOperationSample
    {
        @DbUnitTester
        static IDatabaseTester databaseTester;

        @Test
        @DbUnitPrep("annotation-it-pk-prep.xml")
        void testPrepDeclaredOnMethod_classLevelSetupOperationAlsoDeclared_bothApply()
        {
        }
    }

    @ExtendWith(DbUnitExtension.class)
    // databaseTester wraps the outer test's own connection, reused below (rowCountForPks) after
    // this sample class finishes running, so its listener is the no-op one.
    @DbUnitSetUpOperation(DbUnitOperation.REFRESH)
    static class ClassLevelOperationWithExpectedSample
    {
        @DbUnitTester
        static IDatabaseTester databaseTester;

        // The expected dataset holds the REFRESH result - the pre-existing row plus the prep
        // row - so the verification itself proves the class-level @DbUnitSetUpOperation operation
        // was applied with @DbUnitExpected too, not just without it.
        @Test
        @DbUnitPrep("annotation-it-pk-prep.xml")
        @DbUnitExpected(value = "annotation-it-pk-refreshed-expected.xml",
                verify = @DbUnitVerifyTable(value = PK_TABLE,
                        include = {"PK0", "PK1", "PK2", "NORMAL0"}))
        void testPrepDeclaredOnMethod_expectedAndClassLevelSetupOperationDeclared_bothApply()
        {
        }
    }

    @ExtendWith(DbUnitExtension.class)
    static class TestersOwnOperationSample
    {
        @DbUnitTester
        static IDatabaseTester databaseTester;

        @Test
        @DbUnitPrep("annotation-it-pk-prep.xml")
        void testPrepDeclaredAlone_theTestersOwnOperationRuns()
        {
        }
    }

    @ExtendWith(DbUnitExtension.class)
    static class TestersOwnDataSetSample
    {
        @DbUnitTester
        static IDatabaseTester databaseTester;

        @BeforeEach
        void giveTheTesterItsDataSet() throws Exception
        {
            databaseTester.setDataSet(new FlatXmlDataFileLoader()
                    .load("/org/dbunit/junit/jupiter/annotation-it-prep.xml"));
        }

        @Test
        void testDataSetOfBeforeEach_isNotSetUpBeforeTheTest(final IDatabaseConnection connection)
                throws Exception
        {
            assertThat(rowCount(connection, TEST_TABLE))
                    .as("The dataset the @BeforeEach method gave the tester must not be set up:"
                            + " the test names no @DbUnitPrep file.")
                    .isZero();
        }
    }

    @ExtendWith(DbUnitExtension.class)
    static class AddingRowsFactorySample
    {
        @DbUnitTester
        static IDatabaseTester databaseTester;

        @TestFactory
        @DbUnitPrep("annotation-it-prep.xml")
        @DbUnitExpected(value = "annotation-it-factory-expected.xml",
                verify = @DbUnitVerifyTable(value = TEST_TABLE,
                        include = {"COLUMN0", "COLUMN1"}))
        @DbUnitTearDownOperation(DbUnitOperation.DELETE_ALL)
        Stream<DynamicTest> testFactory_threeDynamicTests_eachAddsARow()
        {
            return IntStream.rangeClosed(1, 3).mapToObj(number -> addRow(databaseTester, number));
        }
    }

    @ExtendWith(DbUnitExtension.class)
    static class WritingNothingFactorySample
    {
        @DbUnitTester
        static IDatabaseTester databaseTester;

        @TestFactory
        @DbUnitPrep("annotation-it-prep.xml")
        @DbUnitExpected(value = "annotation-it-expected.xml",
                verify = @DbUnitVerifyTable(value = TEST_TABLE,
                        include = {"COLUMN0", "COLUMN1"}))
        @DbUnitTearDownOperation(DbUnitOperation.DELETE_ALL)
        Stream<DynamicTest> testFactory_threeDynamicTests_writeNothing()
        {
            return IntStream.rangeClosed(1, 3)
                    .mapToObj(number -> DynamicTest.dynamicTest("idle" + number, () ->
                    {
                    }));
        }
    }

    @ExtendWith(DbUnitExtension.class)
    static class FailingFactorySample
    {
        @DbUnitTester
        static IDatabaseTester databaseTester;

        @TestFactory
        @DbUnitPrep("annotation-it-prep.xml")
        @DbUnitExpected(value = "annotation-it-expected.xml",
                verify = @DbUnitVerifyTable(value = TEST_TABLE,
                        include = {"COLUMN0", "COLUMN1"}))
        @DbUnitTearDownOperation(DbUnitOperation.DELETE_ALL)
        Stream<DynamicTest> testFactory_oneDynamicTest_fails()
        {
            return Stream.of(DynamicTest.dynamicTest("failing", () ->
            {
                throw new AssertionError("The dynamic test fails on purpose.");
            }));
        }
    }

    @ExtendWith(DbUnitExtension.class)
    static class InjectedTestCaseSample
    {
        // Used as it is built: with its loader and its tester, which carries the teardown
        // operation - see DbUnitExtension's tester/test case resolution order.
        @DbUnitTestCase
        static final DefaultPrepAndExpectedTestCase testCase = newTestCase();

        @Test
        @DbUnitPrep("annotation-it-prep.xml")
        @DbUnitExpected(value = "annotation-it-expected.xml",
                verify = @DbUnitVerifyTable(value = TEST_TABLE,
                        include = {"COLUMN0", "COLUMN1"}))
        void testWithdraw_sufficientBalance_decrementsBalance() throws Exception
        {
            final IDatabaseConnection connection = testCase.getDatabaseTester().getConnection();
            try (Statement statement = connection.getConnection().createStatement())
            {
                statement.execute(
                        "UPDATE " + TEST_TABLE + " SET COLUMN1 = 'after' WHERE COLUMN0 = 'row0'");
            }
        }

        private static DefaultPrepAndExpectedTestCase newTestCase()
        {
            try
            {
                final IDatabaseTester tester = new DefaultDatabaseTester(
                        DatabaseEnvironment.getInstance().getConnection());
                tester.setOperationListener(IOperationListener.NO_OP_OPERATION_LISTENER);
                tester.setTearDownOperation(DatabaseOperation.DELETE_ALL);
                return new DefaultPrepAndExpectedTestCase(new FlatXmlDataFileLoader(), tester);
            } catch (final Exception e)
            {
                throw new IllegalStateException("Cannot build the injected test case.", e);
            }
        }
    }
}
