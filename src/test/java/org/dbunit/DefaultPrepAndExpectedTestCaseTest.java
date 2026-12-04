package org.dbunit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

import org.dbunit.assertion.DbComparisonFailure;
import org.dbunit.assertion.DbUnitAssertBase;
import org.dbunit.assertion.DiffCollectingFailureHandler;
import org.dbunit.assertion.comparer.value.RegularExpressionValueComparer;
import org.dbunit.assertion.comparer.value.ValueComparer;
import org.dbunit.assertion.comparer.value.ValueComparers;
import org.dbunit.assertion.comparer.value.builder.ColumnValueComparerMapBuilder;
import org.dbunit.database.CachingConnectionProvider;
import org.dbunit.database.DatabaseConfig;
import org.dbunit.database.DatabaseDataSourceConnection;
import org.dbunit.database.IDatabaseConnection;
import org.dbunit.database.MockDatabaseConnection;
import org.dbunit.database.connection.ClosedConnectionHandedOutWarning;
import org.dbunit.database.connection.ClosedFixedConnectionWarning;
import org.dbunit.database.connection.LeftOpenConnectionWarning;
import org.dbunit.database.rowcount.ClearRowCountCheckSystemProperties;
import org.dbunit.database.rowcount.RowCountCheck;
import org.dbunit.database.rowcount.RowCountCheckOverride;
import org.dbunit.database.rowcount.RowCountDifference;
import org.dbunit.database.rowcount.RowCountSnapshot;
import org.dbunit.database.rowcount.UnexpectedRowCountException;
import org.dbunit.database.statement.IBatchStatement;
import org.dbunit.database.statement.MockBatchStatement;
import org.dbunit.database.statement.MockStatementFactory;
import org.dbunit.dataset.Column;
import org.dbunit.dataset.ColumnFilterTable;
import org.dbunit.dataset.DataSetException;
import org.dbunit.dataset.DefaultDataSet;
import org.dbunit.dataset.DefaultTable;
import org.dbunit.dataset.IDataSet;
import org.dbunit.dataset.ITable;
import org.dbunit.dataset.datatype.DataType;
import org.dbunit.dataset.datatype.DefaultDataTypeFactory;
import org.dbunit.dataset.datatype.TypeCastException;
import org.dbunit.operation.DatabaseOperation;
import org.dbunit.util.fileloader.DataFileLoader;
import org.dbunit.util.fileloader.FlatXmlDataFileLoader;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.LoggerFactory;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

@ExtendWith(MockitoExtension.class)
@ClearRowCountCheckSystemProperties
class DefaultPrepAndExpectedTestCaseTest
{
    @Mock
    private Connection mockConnection;

    private static final String PREP_DATA_FILE_NAME =
            "/xml/flatXmlDataSetTest.xml";
    private static final String EXP_DATA_FILE_NAME =
            "/xml/flatXmlDataSetTest.xml";
    private static final String MISSING_DATA_FILE_NAME =
            "/xml/noSuchDataSetFile.xml";

    private final DataFileLoader dataFileLoader = new FlatXmlDataFileLoader();
    private IDatabaseTester databaseTester;
    private DefaultPrepAndExpectedTestCase tc;

    @BeforeEach
    void setUp() throws Exception
    {
        // built here, not via field initializers, because @Mock injection
        // (MockitoExtension) runs after field initializers but before
        // @BeforeEach
        databaseTester = makeDatabaseTester();
        tc = new DefaultPrepAndExpectedTestCase(dataFileLoader, databaseTester);
    }

    @Test
    void testConfigureTest_withTablesAndDataFiles_setsConfiguredState() throws Exception
    {
        final String[] prepDataFiles = {PREP_DATA_FILE_NAME};
        final String[] expectedDataFiles = {EXP_DATA_FILE_NAME};
        final VerifyTableDefinition[] tables = {};

        tc.configureTest(tables, prepDataFiles, expectedDataFiles);

        assertThat(tables).as("Configured tables do not match expected.")
                .isEqualTo(tc.getVerifyTableDefs());

        final IDataSet expPrepDs = dataFileLoader.load(PREP_DATA_FILE_NAME);
        Assertion.assertEquals(expPrepDs, tc.getPrepDataset());

        final IDataSet expExpDs = dataFileLoader.load(EXP_DATA_FILE_NAME);
        Assertion.assertEquals(expExpDs, tc.getExpectedDataset());
    }

    @Test
    void testConfigureTest_everyExpectedTableBundle_verifiesEachTableOfTheExpectedDataset()
            throws Exception
    {
        final String[] expectedTableNames =
                dataFileLoader.load(EXP_DATA_FILE_NAME).getTableNames();

        tc.configureTest(PrepAndExpectedTestData.verifyingExpectedTables(
                new String[] {PREP_DATA_FILE_NAME}, new String[] {EXP_DATA_FILE_NAME}));

        assertThat(tc.getVerifyTableDefs()).extracting(VerifyTableDefinition::getTableName)
                .as("One default definition per table of the expected dataset it loaded.")
                .containsExactly(expectedTableNames);
        Assertion.assertEquals(dataFileLoader.load(PREP_DATA_FILE_NAME), tc.getPrepDataset());
        Assertion.assertEquals(dataFileLoader.load(EXP_DATA_FILE_NAME),
                tc.getExpectedDataset());
    }

    @Test
    void testConfigureTest_everyExpectedTableBundleWithRules_usesThemForTheTablesTheyDefine()
            throws Exception
    {
        final String[] expectedTableNames =
                dataFileLoader.load(EXP_DATA_FILE_NAME).getTableNames();
        final VerifyTableDefinition rules = new VerifyTableDefinition(
                expectedTableNames[0].toLowerCase(), new String[] {"IGNORED"});
        final VerifyTableDefinition forATableTheDatasetLacks =
                new VerifyTableDefinition("NOT_IN_THE_EXPECTED_DATASET", (String[]) null);

        tc.configureTest(PrepAndExpectedTestData.verifyingExpectedTables(
                new String[] {PREP_DATA_FILE_NAME}, new String[] {EXP_DATA_FILE_NAME},
                new VerifyTableDefinition[] {rules, forATableTheDatasetLacks}));

        assertThat(tc.getVerifyTableDefs()).extracting(VerifyTableDefinition::getTableName)
                .as("The expected dataset decides which tables are verified.")
                .doesNotContain("NOT_IN_THE_EXPECTED_DATASET")
                .hasSize(expectedTableNames.length);
        assertThat(tc.getVerifyTableDefs())
                .as("A table the rules define, found ignoring case, is verified with them.")
                .contains(rules)
                .doesNotContain(forATableTheDatasetLacks);
    }

    @Test
    void testConfigureTest_everyExpectedTableBundleWithRulesAndSubclassOverridingConfigureTest_passesTheRulesToIt()
            throws Exception
    {
        final List<VerifyTableDefinition[]> given = new ArrayList<>();
        final DefaultPrepAndExpectedTestCase subclass =
                new DefaultPrepAndExpectedTestCase(dataFileLoader, databaseTester)
                {
                    @Override
                    public void configureTest(final VerifyTableDefinition[] verifyTables,
                            final String[] prepDataFiles, final String[] expectedDataFiles)
                            throws Exception
                    {
                        given.add(verifyTables);
                        super.configureTest(verifyTables, prepDataFiles, expectedDataFiles);
                    }
                };
        final String[] expectedTableNames =
                dataFileLoader.load(EXP_DATA_FILE_NAME).getTableNames();
        final VerifyTableDefinition rules =
                new VerifyTableDefinition(expectedTableNames[0], new String[] {"IGNORED"});

        subclass.configureTest(PrepAndExpectedTestData.verifyingExpectedTables(
                new String[] {PREP_DATA_FILE_NAME}, new String[] {EXP_DATA_FILE_NAME},
                new VerifyTableDefinition[] {rules}));

        assertThat(given).as("The override is called once.").hasSize(1);
        assertThat(given.get(0)).as("It gets the rules for the table they define.")
                .contains(rules);
        assertThat(given.get(0)).extracting(VerifyTableDefinition::getTableName)
                .containsExactly(expectedTableNames);
    }

    @Test
    void testConfigureTest_everyExpectedTableBundleAndSubclassOverridingConfigureTest_passesTheDerivedDefinitionsToIt()
            throws Exception
    {
        final List<VerifyTableDefinition[]> given = new ArrayList<>();
        final DefaultPrepAndExpectedTestCase subclass =
                new DefaultPrepAndExpectedTestCase(dataFileLoader, databaseTester)
                {
                    @Override
                    public void configureTest(final VerifyTableDefinition[] verifyTables,
                            final String[] prepDataFiles, final String[] expectedDataFiles)
                            throws Exception
                    {
                        given.add(verifyTables);
                        super.configureTest(verifyTables, prepDataFiles, expectedDataFiles);
                    }
                };

        subclass.configureTest(PrepAndExpectedTestData.verifyingExpectedTables(
                new String[] {PREP_DATA_FILE_NAME}, new String[] {EXP_DATA_FILE_NAME}));

        assertThat(given).as("The override is called once.").hasSize(1);
        assertThat(given.get(0)).extracting(VerifyTableDefinition::getTableName)
                .as("A subclass that overrides configureTest() may expect the definitions it is"
                        + " given, so it gets one per table of the expected dataset.")
                .containsExactly(dataFileLoader.load(EXP_DATA_FILE_NAME).getTableNames());
        assertThat(subclass.getVerifyTableDefs()).as("They are the ones configured.")
                .containsExactly(given.get(0));
    }

    @Test
    void testConfigureTest_everyExpectedTableBundleAndSubclassKeepingConfigureTest_verifiesEachTableOfTheExpectedDataset()
            throws Exception
    {
        final DefaultPrepAndExpectedTestCase subclass =
                new DefaultPrepAndExpectedTestCase(dataFileLoader, databaseTester)
                {
                };

        subclass.configureTest(PrepAndExpectedTestData.verifyingExpectedTables(
                new String[] {PREP_DATA_FILE_NAME}, new String[] {EXP_DATA_FILE_NAME}));

        assertThat(subclass.getVerifyTableDefs())
                .as("A subclass that keeps this class's configureTest(), for example one that"
                        + " only overrides compareData(), verifies each table too.")
                .hasSize(subclass.getExpectedDataset().getTableNames().length);
    }

    @Test
    void testConfigureTest_everyExpectedTableBundleAndExpectedFileMissing_releasesTheConnectionItAcquired()
            throws Exception
    {
        assertThatThrownBy(() -> tc.configureTest(PrepAndExpectedTestData.verifyingExpectedTables(
                new String[] {PREP_DATA_FILE_NAME}, new String[] {MISSING_DATA_FILE_NAME})))
                        .as("A missing expected data file must fail the configuration.")
                        .isInstanceOf(DatabaseUnitRuntimeException.class);

        final MockDatabaseConnection connection =
                (MockDatabaseConnection) databaseTester.getConnection();
        connection.setExpectedCloseCalls(1);
        connection.verify();
    }

    @Test
    void testConfigureTest_subclassOverridingConfigureTestAndExpectedFileMissing_failsWithoutAcquiringAConnection()
            throws Exception
    {
        final DefaultPrepAndExpectedTestCase subclass =
                new DefaultPrepAndExpectedTestCase(dataFileLoader, databaseTester)
                {
                    @Override
                    public void configureTest(final VerifyTableDefinition[] verifyTables,
                            final String[] prepDataFiles, final String[] expectedDataFiles)
                            throws Exception
                    {
                        super.configureTest(verifyTables, prepDataFiles, expectedDataFiles);
                    }
                };

        assertThatThrownBy(() -> subclass.configureTest(
                PrepAndExpectedTestData.verifyingExpectedTables(
                        new String[] {PREP_DATA_FILE_NAME},
                        new String[] {MISSING_DATA_FILE_NAME})))
                                .as("Deriving the definitions for the override must fail on a"
                                        + " missing expected data file too.")
                                .isInstanceOf(DatabaseUnitRuntimeException.class);

        final MockDatabaseConnection connection =
                (MockDatabaseConnection) databaseTester.getConnection();
        connection.setExpectedCloseCalls(0);
        connection.verify();
    }

    @Test
    void testPreTest_everyExpectedTableBundle_configuresEveryTableThenSetsUpTheDatabase()
            throws Exception
    {
        final RecordingDatabaseOperation setUpOperation = new RecordingDatabaseOperation();
        databaseTester.setSetUpOperation(setUpOperation);

        tc.preTest(PrepAndExpectedTestData.verifyingExpectedTables(
                new String[] {PREP_DATA_FILE_NAME}, new String[] {EXP_DATA_FILE_NAME}));

        assertThat(tc.getVerifyTableDefs()).extracting(VerifyTableDefinition::getTableName)
                .as("preTest() with the bundle must configure every expected table.")
                .containsExactly(dataFileLoader.load(EXP_DATA_FILE_NAME).getTableNames());
        assertThat(setUpOperation.getExecutedTableNames())
                .as("preTest() with the bundle must set up the prep data.")
                .containsExactly(
                        Arrays.asList(dataFileLoader.load(PREP_DATA_FILE_NAME).getTableNames()));
    }

    @Test
    void testRunTest_everyExpectedTableBundle_configuresEveryTableBeforeTheTestSteps()
            throws Exception
    {
        final List<Integer> verifiedTableCounts = new ArrayList<>();
        databaseTester.setSetUpOperation(new RecordingDatabaseOperation());
        final DefaultPrepAndExpectedTestCase recording =
                new DefaultPrepAndExpectedTestCase(dataFileLoader, databaseTester)
                {
                    @Override
                    public void verifyData() throws Exception
                    {
                        verifiedTableCounts.add(getVerifyTableDefs().length);
                    }
                };

        final Object result = recording.runTest(PrepAndExpectedTestData.verifyingExpectedTables(
                new String[] {PREP_DATA_FILE_NAME}, new String[] {EXP_DATA_FILE_NAME}),
                () -> "steps ran");

        assertThat(result).as("The steps' result is returned.").isEqualTo("steps ran");
        assertThat(verifiedTableCounts)
                .as("verifyData() runs once, after every expected table was configured.")
                .containsExactly(dataFileLoader.load(EXP_DATA_FILE_NAME).getTableNames().length);
    }

    @Test
    void testConfigureTest_subclassOverridingConfigureTestAndExpectedFileMissing_emptiesTheDataOfTheEarlierRun()
            throws Exception
    {
        final DefaultPrepAndExpectedTestCase subclass =
                new DefaultPrepAndExpectedTestCase(dataFileLoader, databaseTester)
                {
                    @Override
                    public void configureTest(final VerifyTableDefinition[] verifyTables,
                            final String[] prepDataFiles, final String[] expectedDataFiles)
                            throws Exception
                    {
                        super.configureTest(verifyTables, prepDataFiles, expectedDataFiles);
                    }
                };
        subclass.configureTest(PrepAndExpectedTestData.verifyingExpectedTables(
                new String[] {PREP_DATA_FILE_NAME}, new String[] {EXP_DATA_FILE_NAME}));

        assertThatThrownBy(() -> subclass.configureTest(
                PrepAndExpectedTestData.verifyingExpectedTables(new String[0],
                        new String[] {MISSING_DATA_FILE_NAME})))
                                .as("Deriving the definitions for the override must fail on a"
                                        + " missing expected data file.")
                                .isInstanceOf(DatabaseUnitRuntimeException.class);

        assertThat(subclass.getPrepDataset().getTableNames())
                .as("A configureTest() that fails leaves no prep data of an earlier test behind"
                        + " for the cleanupData() that follows, whether or not a subclass"
                        + " overrides configureTest().")
                .isEmpty();
        assertThat(subclass.getExpectedDataset().getTableNames())
                .as("Nor expected data.").isEmpty();
        assertThat(subclass.getVerifyTableDefs()).as("Nor verify table definitions.")
                .isEmpty();
    }

    @Test
    void testRunTest_everyExpectedTableBundleWithMissingFileAfterAnEarlierRunOfASubclassOverridingConfigureTest_tearsDownNothingOfTheEarlierRun()
            throws Exception
    {
        final RecordingDatabaseOperation tearDownOperation = new RecordingDatabaseOperation();
        databaseTester.setSetUpOperation(new RecordingDatabaseOperation());
        databaseTester.setTearDownOperation(tearDownOperation);
        final DefaultPrepAndExpectedTestCase reused =
                new DefaultPrepAndExpectedTestCase(dataFileLoader, databaseTester)
                {
                    @Override
                    public void configureTest(final VerifyTableDefinition[] verifyTables,
                            final String[] prepDataFiles, final String[] expectedDataFiles)
                            throws Exception
                    {
                        super.configureTest(verifyTables, prepDataFiles, expectedDataFiles);
                    }

                    @Override
                    public void verifyData() throws Exception
                    {
                    }
                };
        reused.runTest(PrepAndExpectedTestData.verifyingExpectedTables(
                new String[] {PREP_DATA_FILE_NAME}, new String[] {EXP_DATA_FILE_NAME}),
                () -> "first run");

        assertThatThrownBy(() -> reused.runTest(
                PrepAndExpectedTestData.verifyingExpectedTables(new String[0],
                        new String[] {MISSING_DATA_FILE_NAME}),
                () -> "second run"))
                        .as("A missing expected data file fails the second run.")
                        .isInstanceOf(DatabaseUnitRuntimeException.class);

        final List<List<String>> tornDown = tearDownOperation.getExecutedTableNames();
        assertThat(tornDown).as("Each run cleans up.").hasSize(2);
        assertThat(tornDown.get(1))
                .as("The failed run names no table, so it tears down none, and not the tables of"
                        + " the earlier run, which something else may have filled with rows"
                        + " since.")
                .isEmpty();
    }

    @Test
    void testPreTest_everyExpectedTableBundleAndSubclassOverridingPreTest_callsTheOverrideWithTheDerivedDefinitions()
            throws Exception
    {
        databaseTester.setSetUpOperation(new RecordingDatabaseOperation());
        final List<VerifyTableDefinition[]> given = new ArrayList<>();
        final DefaultPrepAndExpectedTestCase subclass =
                new DefaultPrepAndExpectedTestCase(dataFileLoader, databaseTester)
                {
                    @Override
                    public void preTest(final VerifyTableDefinition[] tables,
                            final String[] prepDataFiles, final String[] expectedDataFiles)
                            throws Exception
                    {
                        given.add(tables);
                        super.preTest(tables, prepDataFiles, expectedDataFiles);
                    }
                };

        subclass.preTest(PrepAndExpectedTestData.verifyingExpectedTables(
                new String[] {PREP_DATA_FILE_NAME}, new String[] {EXP_DATA_FILE_NAME}));

        assertThat(given)
                .as("A subclass that overrides preTest() with the three arrays is called for a"
                        + " bundle that verifies every expected table too, once, as for any other"
                        + " bundle.")
                .hasSize(1);
        assertThat(given.get(0)).extracting(VerifyTableDefinition::getTableName)
                .as("It gets one definition per table of the expected dataset, which it may"
                        + " expect, as an override of configureTest() does.")
                .containsExactly(dataFileLoader.load(EXP_DATA_FILE_NAME).getTableNames());
        assertThat(subclass.getVerifyTableDefs()).as("They are the ones configured.")
                .containsExactly(given.get(0));
    }

    @Test
    void testPreTest_everyExpectedTableBundleWithMissingFileAndSubclassOverridingPreTest_emptiesTheDataOfTheEarlierRun()
            throws Exception
    {
        databaseTester.setSetUpOperation(new RecordingDatabaseOperation());
        final DefaultPrepAndExpectedTestCase subclass =
                new DefaultPrepAndExpectedTestCase(dataFileLoader, databaseTester)
                {
                    @Override
                    public void preTest(final VerifyTableDefinition[] tables,
                            final String[] prepDataFiles, final String[] expectedDataFiles)
                            throws Exception
                    {
                        super.preTest(tables, prepDataFiles, expectedDataFiles);
                    }
                };
        subclass.configureTest(PrepAndExpectedTestData.verifyingExpectedTables(
                new String[] {PREP_DATA_FILE_NAME}, new String[] {EXP_DATA_FILE_NAME}));

        assertThatThrownBy(() -> subclass.preTest(
                PrepAndExpectedTestData.verifyingExpectedTables(new String[0],
                        new String[] {MISSING_DATA_FILE_NAME})))
                                .as("Deriving the definitions for the override must fail on a"
                                        + " missing expected data file.")
                                .isInstanceOf(DatabaseUnitRuntimeException.class);

        assertThat(subclass.getPrepDataset().getTableNames())
                .as("A preTest() that fails before it can configure leaves no prep data of an"
                        + " earlier test behind for the cleanupData() that follows.")
                .isEmpty();
        assertThat(subclass.getExpectedDataset().getTableNames())
                .as("Nor expected data.").isEmpty();
    }

    @Test
    void testRunTest_everyExpectedTableBundleAndSubclassOverridingRunTest_callsTheOverrideWithTheDerivedDefinitions()
            throws Exception
    {
        databaseTester.setSetUpOperation(new RecordingDatabaseOperation());
        final List<VerifyTableDefinition[]> given = new ArrayList<>();
        final DefaultPrepAndExpectedTestCase subclass =
                new DefaultPrepAndExpectedTestCase(dataFileLoader, databaseTester)
                {
                    @Override
                    public Object runTest(final VerifyTableDefinition[] verifyTables,
                            final String[] prepDataFiles, final String[] expectedDataFiles,
                            final PrepAndExpectedTestCaseSteps testSteps) throws Exception
                    {
                        given.add(verifyTables);
                        return super.runTest(verifyTables, prepDataFiles, expectedDataFiles,
                                testSteps);
                    }

                    @Override
                    public void verifyData() throws Exception
                    {
                    }
                };

        final Object result = subclass.runTest(PrepAndExpectedTestData.verifyingExpectedTables(
                new String[] {PREP_DATA_FILE_NAME}, new String[] {EXP_DATA_FILE_NAME}),
                () -> "steps ran");

        assertThat(result).as("The steps' result is returned.").isEqualTo("steps ran");
        assertThat(given)
                .as("A subclass that overrides runTest() with the three arrays and the steps,"
                        + " for example to wrap the steps or to log, is called for a bundle that"
                        + " verifies every expected table too, once, as for any other bundle.")
                .hasSize(1);
        assertThat(given.get(0)).extracting(VerifyTableDefinition::getTableName)
                .as("It gets one definition per table of the expected dataset.")
                .containsExactly(dataFileLoader.load(EXP_DATA_FILE_NAME).getTableNames());
    }

    @Test
    void testRunTest_everyExpectedTableBundleWithMissingFileAndSubclassOverridingRunTest_emptiesTheDataOfTheEarlierRun()
            throws Exception
    {
        databaseTester.setSetUpOperation(new RecordingDatabaseOperation());
        final DefaultPrepAndExpectedTestCase subclass =
                new DefaultPrepAndExpectedTestCase(dataFileLoader, databaseTester)
                {
                    @Override
                    public Object runTest(final VerifyTableDefinition[] verifyTables,
                            final String[] prepDataFiles, final String[] expectedDataFiles,
                            final PrepAndExpectedTestCaseSteps testSteps) throws Exception
                    {
                        return super.runTest(verifyTables, prepDataFiles, expectedDataFiles,
                                testSteps);
                    }
                };
        subclass.configureTest(PrepAndExpectedTestData.verifyingExpectedTables(
                new String[] {PREP_DATA_FILE_NAME}, new String[] {EXP_DATA_FILE_NAME}));

        assertThatThrownBy(() -> subclass.runTest(
                PrepAndExpectedTestData.verifyingExpectedTables(new String[0],
                        new String[] {MISSING_DATA_FILE_NAME}),
                () -> "steps ran"))
                        .as("Deriving the definitions for the override must fail on a missing"
                                + " expected data file.")
                        .isInstanceOf(DatabaseUnitRuntimeException.class);

        assertThat(subclass.getPrepDataset().getTableNames())
                .as("A runTest() that fails before it can configure leaves no prep data of an"
                        + " earlier test behind for the cleanupData() that follows.")
                .isEmpty();
        assertThat(subclass.getExpectedDataset().getTableNames())
                .as("Nor expected data.").isEmpty();
    }

    @Test
    void testConfigureTest_prepAndExpectedTestDataOverload_configuresSameStateAsArrayOverload()
            throws Exception
    {
        final VerifyTableDefinition[] tables = {};
        final PrepAndExpectedTestData testData = new PrepAndExpectedTestData(
                tables, new String[] {PREP_DATA_FILE_NAME},
                new String[] {EXP_DATA_FILE_NAME});

        tc.configureTest(testData);

        assertThat(tc.getVerifyTableDefs())
                .as("The bundle overload must configure the same verify"
                        + " definitions as the array overload.")
                .isEqualTo(tables);

        final IDataSet expPrepDs = dataFileLoader.load(PREP_DATA_FILE_NAME);
        Assertion.assertEquals(expPrepDs, tc.getPrepDataset());

        final IDataSet expExpDs = dataFileLoader.load(EXP_DATA_FILE_NAME);
        Assertion.assertEquals(expExpDs, tc.getExpectedDataset());
    }

    @Test
    void testConfigureTest_calledAlone_leavesConnectionOpen() throws Exception
    {
        tc.configureTest(new VerifyTableDefinition[] {}, new String[] {},
                new String[] {});

        final MockDatabaseConnection connection =
                (MockDatabaseConnection) databaseTester.getConnection();
        // configureTest() leaves the connection open for setupData()/
        // verifyData()/cleanupData() to reuse, aligning it with those other
        // lifecycle methods; called standalone here, cleanupData() never
        // runs (#800, #825)
        connection.setExpectedCloseCalls(0);
        connection.verify();
    }

    @Test
    void testConfigureTest_expectedFileMissing_releasesTheConnectionItAcquired() throws Exception
    {
        final VerifyTableDefinition[] tables = {};
        final String[] prepDataFiles = {PREP_DATA_FILE_NAME};
        final String[] missingExpectedDataFiles = {MISSING_DATA_FILE_NAME};

        assertThatThrownBy(
                () -> tc.configureTest(tables, prepDataFiles, missingExpectedDataFiles))
                        .as("A missing expected data file must fail configureTest().")
                        .isInstanceOf(DatabaseUnitRuntimeException.class);

        final MockDatabaseConnection connection =
                (MockDatabaseConnection) databaseTester.getConnection();
        // the case sensitivity lookup acquired the shared connection, and no cleanupData() follows
        // a failed configureTest() on the annotation path, so nothing else would release it
        connection.setExpectedCloseCalls(1);
        connection.verify();
    }

    @Test
    void testConfigureTest_expectedFileMissingAfterEarlierSuccess_clearsPerTestState()
            throws Exception
    {
        final VerifyTableDefinition[] firstTestTables =
                {new VerifyTableDefinition("TEST_TABLE", new String[] {})};
        tc.configureTest(firstTestTables, new String[] {PREP_DATA_FILE_NAME},
                new String[] {EXP_DATA_FILE_NAME});

        assertThatThrownBy(() -> tc.configureTest(new VerifyTableDefinition[] {},
                new String[] {PREP_DATA_FILE_NAME}, new String[] {MISSING_DATA_FILE_NAME}))
                        .as("A missing expected data file must fail configureTest().")
                        .isInstanceOf(DatabaseUnitRuntimeException.class);

        Assertion.assertEquals(new DefaultDataSet(), tc.getPrepDataset());
        Assertion.assertEquals(new DefaultDataSet(), tc.getExpectedDataset());
        assertThat(tc.getVerifyTableDefs())
                .as("A failed configureTest() must not leave the new prep data paired with the"
                        + " previous test's expected data and verify definitions, because a"
                        + " cleanupData() that follows would clean the wrong tables.")
                .isEmpty();
    }

    @Test
    void testConfigureTest_connectionAlreadyResolvedAndExpectedFileMissing_leavesItOpen()
            throws Exception
    {
        tc.getReusableConnection();

        assertThatThrownBy(() -> tc.configureTest(new VerifyTableDefinition[] {},
                new String[] {PREP_DATA_FILE_NAME}, new String[] {MISSING_DATA_FILE_NAME}))
                        .as("A missing expected data file must fail configureTest().")
                        .isInstanceOf(DatabaseUnitRuntimeException.class);

        final MockDatabaseConnection connection =
                (MockDatabaseConnection) databaseTester.getConnection();
        // the caller resolved the connection before configureTest() ran, for example by injecting
        // it into a @BeforeEach parameter, so this call did not acquire it and must not close it
        connection.setExpectedCloseCalls(0);
        connection.verify();
    }

    @Test
    void testConfigureTest_nullArguments_configuresEmptyState() throws Exception
    {
        tc.configureTest(null, null, null);

        Assertion.assertEquals(new DefaultDataSet(), tc.getPrepDataset());
        Assertion.assertEquals(new DefaultDataSet(), tc.getExpectedDataset());
        assertThat(tc.getVerifyTableDefs())
                .as("Null verify table definitions mean none to verify, not a null that fails"
                        + " later with a NullPointerException.")
                .isEmpty();
    }

    @Test
    void testConfigureTest_nullDatabaseTester_throwsIllegalStateException()
    {
        final DefaultPrepAndExpectedTestCase noTesterTestCase =
                new DefaultPrepAndExpectedTestCase(dataFileLoader, null);

        assertThatThrownBy(() -> noTesterTestCase.configureTest(new VerifyTableDefinition[] {},
                new String[] {}, new String[] {}))
                        .as("A missing database tester must be reported with an"
                                + " IllegalStateException, not a JUnit assertion error thrown"
                                + " from main code.")
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessageContaining("databaseTester is null");
    }

    @Test
    void testCleanupData_nullDatabaseTester_throwsIllegalStateException()
    {
        final DefaultPrepAndExpectedTestCase noTesterTestCase =
                new DefaultPrepAndExpectedTestCase(dataFileLoader, null);

        assertThatThrownBy(noTesterTestCase::cleanupData)
                .as("A missing database tester must be reported with an IllegalStateException"
                        + " before any other step fails differently.")
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("databaseTester is null");
    }

    @Test
    void testSetupData_nullDatabaseTester_throwsIllegalStateException()
    {
        final DefaultPrepAndExpectedTestCase noTesterTestCase =
                new DefaultPrepAndExpectedTestCase(dataFileLoader, null);

        assertThatThrownBy(noTesterTestCase::setupData)
                .as("A missing database tester must be reported with an IllegalStateException.")
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("databaseTester is null");
    }

    @Test
    void testVerifyData_nullDatabaseTester_throwsIllegalStateException()
    {
        final DefaultPrepAndExpectedTestCase noTesterTestCase =
                new DefaultPrepAndExpectedTestCase(dataFileLoader, null);

        assertThatThrownBy(noTesterTestCase::verifyData)
                .as("A missing database tester must be reported with an IllegalStateException.")
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("databaseTester is null");
    }

    @Test
    void testConfigureTest_withDatabaseConfigPropertiesSet_appliesThemToTheSharedConnection()
            throws Exception
    {
        final Properties properties = new Properties();
        properties.setProperty("batchSize", "50");
        tc.setDatabaseConfigProperties(properties);

        tc.configureTest(new VerifyTableDefinition[] {}, new String[] {}, new String[] {});

        final MockDatabaseConnection connection =
                (MockDatabaseConnection) databaseTester.getConnection();
        assertThat(connection.getConfig().getProperty(DatabaseConfig.PROPERTY_BATCH_SIZE))
                .as("setDatabaseConfigProperties() values must reach the connection shared by"
                        + " setupData()/verifyData()/cleanupData(), the same way overriding"
                        + " setUpDatabaseConfig() would for a subclass.")
                .isEqualTo(50);
    }

    @Test
    void testCleanupData_connectionKeptAndPropertiesSet_putsReplacedValuesBack() throws Exception
    {
        final DefaultPrepAndExpectedTestCase keepingTestCase =
                new DefaultPrepAndExpectedTestCase(dataFileLoader, databaseTester, false);
        keepingTestCase.setDatabaseConfigProperties(batchSizeProperties("50"));
        keepingTestCase.configureTest(new VerifyTableDefinition[] {}, new String[] {},
                new String[] {});
        final DatabaseConfig config = databaseTester.getConnection().getConfig();
        assertThat(config.getProperty(DatabaseConfig.PROPERTY_BATCH_SIZE))
                .as("The property must be in force while the test runs.").isEqualTo(50);

        keepingTestCase.cleanupData();

        assertThat(config.getProperty(DatabaseConfig.PROPERTY_BATCH_SIZE))
                .as("A connection kept open past the test must not carry the test's property"
                        + " values into whatever uses it next.")
                .isEqualTo(new DatabaseConfig().getProperty(DatabaseConfig.PROPERTY_BATCH_SIZE));
    }

    @Test
    void testCleanupData_tearDownFailsAndConnectionKept_stillPutsReplacedValuesBack()
            throws Exception
    {
        final DefaultPrepAndExpectedTestCase keepingTestCase =
                new DefaultPrepAndExpectedTestCase(dataFileLoader, databaseTester, false);
        keepingTestCase.setDatabaseConfigProperties(batchSizeProperties("50"));
        keepingTestCase.configureTest(new VerifyTableDefinition[] {}, new String[] {},
                new String[] {});
        databaseTester.setTearDownOperation(new FailingDatabaseOperation());
        final DatabaseConfig config = databaseTester.getConnection().getConfig();

        assertThatThrownBy(keepingTestCase::cleanupData)
                .as("The tear down failure must still surface.")
                .isInstanceOf(DatabaseUnitException.class);

        assertThat(config.getProperty(DatabaseConfig.PROPERTY_BATCH_SIZE))
                .as("A failed cleanup must not leave the test's property values on a connection"
                        + " kept open past the test.")
                .isEqualTo(new DatabaseConfig().getProperty(DatabaseConfig.PROPERTY_BATCH_SIZE));
    }

    @Test
    void testConfigureTest_connectionKeptFromAnEarlierTestWhosePropertiesWereRestored_appliesThemAgain()
            throws Exception
    {
        final DefaultPrepAndExpectedTestCase keepingTestCase =
                new DefaultPrepAndExpectedTestCase(dataFileLoader, databaseTester, false);
        keepingTestCase.setDatabaseConfigProperties(batchSizeProperties("50"));
        keepingTestCase.configureTest(new VerifyTableDefinition[] {}, new String[] {},
                new String[] {});
        keepingTestCase.cleanupData();

        keepingTestCase.configureTest(new VerifyTableDefinition[] {}, new String[] {},
                new String[] {});

        final DatabaseConfig config = databaseTester.getConnection().getConfig();
        assertThat(config.getProperty(DatabaseConfig.PROPERTY_BATCH_SIZE))
                .as("configureTest() and the row count baseline read the connection's"
                        + " DatabaseConfig before setupData() retrieves it again, so the next"
                        + " test's properties must already be in force on the kept connection.")
                .isEqualTo(50);
    }

    @Test
    void testSetupDataThenCleanupData_withDatabaseConfigProperties_appliesThemOncePerConnection()
            throws Exception
    {
        CountingDataTypeFactory.resetInstanceCount();
        // executeOperation() only retrieves the connection through the listener when the
        // operation is not NONE
        databaseTester.setTearDownOperation(DatabaseOperation.DELETE_ALL);
        final Properties properties = new Properties();
        properties.setProperty("datatypeFactory", CountingDataTypeFactory.class.getName());
        tc.setDatabaseConfigProperties(properties);

        tc.configureTest(new VerifyTableDefinition[] {}, new String[] {}, new String[] {});
        tc.setupData();
        tc.cleanupData();

        assertThat(CountingDataTypeFactory.getInstanceCount())
                .as("The properties must not be applied again, instantiating every class-valued"
                        + " property again, each time the lifecycle retrieves the connection it"
                        + " already applied them to.")
                .isEqualTo(1);
    }

    @Test
    void testSetupDataThenCleanupData_testersListenerSetsTheSamePropertyEachTime_propertiesWinBothTimes()
            throws Exception
    {
        final RecordingBatchSizeOperation setUpOperation = new RecordingBatchSizeOperation();
        final RecordingBatchSizeOperation tearDownOperation = new RecordingBatchSizeOperation();
        databaseTester.setSetUpOperation(setUpOperation);
        databaseTester.setTearDownOperation(tearDownOperation);
        databaseTester.setOperationListener(new BatchSizeSettingListener(99));
        tc.setDatabaseConfigProperties(batchSizeProperties("7"));

        tc.configureTest(new VerifyTableDefinition[] {}, new String[] {}, new String[] {});
        tc.setupData();
        tc.cleanupData();

        assertThat(setUpOperation.getBatchSize())
                .as("The values this instance applies win over the tester's listener when set up.")
                .isEqualTo(7);
        assertThat(tearDownOperation.getBatchSize())
                .as("They must win again when tearing down, as the tester's listener sets its own"
                        + " value on every connection it is told about.")
                .isEqualTo(7);
    }

    @Test
    void testSetDatabaseConfigProperties_valuesAlreadyApplied_putsReplacedValuesBack()
            throws Exception
    {
        tc.setDatabaseConfigProperties(batchSizeProperties("50"));
        tc.configureTest(new VerifyTableDefinition[] {}, new String[] {}, new String[] {});
        final DatabaseConfig config = databaseTester.getConnection().getConfig();

        tc.setDatabaseConfigProperties(null);

        assertThat(config.getProperty(DatabaseConfig.PROPERTY_BATCH_SIZE))
                .as("Replacing the properties must put back what the old ones had changed, so"
                        + " restoring an injected instance's own properties after a test also"
                        + " clears the old values off its connection.")
                .isEqualTo(new DatabaseConfig().getProperty(DatabaseConfig.PROPERTY_BATCH_SIZE));
    }

    @Test
    void testSetDatabaseConfigProperties_callerMutatesPropertiesAfterward_doesNotAffectConfiguredValue()
            throws Exception
    {
        final Properties properties = new Properties();
        properties.setProperty("batchSize", "50");
        tc.setDatabaseConfigProperties(properties);

        properties.setProperty("batchSize", "999");

        tc.configureTest(new VerifyTableDefinition[] {}, new String[] {}, new String[] {});

        final MockDatabaseConnection connection =
                (MockDatabaseConnection) databaseTester.getConnection();
        assertThat(connection.getConfig().getProperty(DatabaseConfig.PROPERTY_BATCH_SIZE))
                .as("setDatabaseConfigProperties() must copy the given Properties so a caller"
                        + " mutating its own instance afterward cannot silently change what"
                        + " was already configured.")
                .isEqualTo(50);
    }

    @Test
    void testSetDatabaseConfigProperties_invalidBooleanValue_throwsIllegalArgumentException()
    {
        final Properties properties = new Properties();
        properties.setProperty("batchedStatements", "yes");

        assertThatThrownBy(() -> tc.setDatabaseConfigProperties(properties))
                .as("A value that is neither true nor false is rejected when it is set, not read"
                        + " as false when it is applied.")
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("batchedStatements").hasMessageContaining("'yes'");
    }

    @Test
    void testSetDatabaseConfigProperties_invalidValue_keepsThePreviousProperties()
    {
        tc.setDatabaseConfigProperties(batchSizeProperties("50"));
        final Properties invalid = batchSizeProperties("abc");

        assertThatThrownBy(() -> tc.setDatabaseConfigProperties(invalid))
                .as("A value that does not suit its property is rejected.")
                .isInstanceOf(IllegalArgumentException.class);

        assertThat(tc.getDatabaseConfigProperties())
                .as("A call that fails changes nothing, so the properties set before stay.")
                .isEqualTo(batchSizeProperties("50"));
    }

    @Test
    void testSetDatabaseConfigProperties_unknownOrWronglyCasedName_throwsAndKeepsThePreviousProperties()
    {
        tc.setDatabaseConfigProperties(batchSizeProperties("50"));
        final Properties misspelled = new Properties();
        misspelled.setProperty("caseSensitiveTableName", "true");
        final Properties wronglyCased = new Properties();
        wronglyCased.setProperty("BatchSize", "7");

        assertThatThrownBy(() -> tc.setDatabaseConfigProperties(misspelled))
                .as("A name DatabaseConfig does not know is rejected, as the annotations reject"
                        + " it, rather than skipped when it is applied.")
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageStartingWith("'caseSensitiveTableName' is not the name of a"
                        + " DatabaseConfig property.");
        assertThatThrownBy(() -> tc.setDatabaseConfigProperties(wronglyCased))
                .as("A short name matches in its own case only.")
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageStartingWith("'BatchSize' is not the name of a DatabaseConfig"
                        + " property.");
        assertThat(tc.getDatabaseConfigProperties())
                .as("A call that fails changes nothing, so the properties set before stay.")
                .isEqualTo(batchSizeProperties("50"));
    }

    @Test
    void testConfigureTest_withUninstantiableDatabaseConfigProperty_throwsIllegalStateException()
    {
        tc.setDatabaseConfigProperties(uninstantiableDataTypeFactoryProperties());

        final Throwable thrown = catchThrowable(() -> tc.configureTest(
                new VerifyTableDefinition[] {}, new String[] {}, new String[] {}));

        assertThat(thrown).as("A property value that fails when it is applied must be reported"
                + " clearly, not left as the raw failure of its constructor surfacing from deep"
                + " inside connection resolution.").isInstanceOf(IllegalStateException.class)
                .hasMessage("Failed to apply a databaseConfigProperties value.")
                .hasCauseInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void testSetDatabaseTester_afterConfigureTestWithDifferentTester_runsOnTheNewTestersConnection()
            throws Exception
    {
        tc.configureTest(new VerifyTableDefinition[] {}, new String[] {}, new String[] {});
        final MockDatabaseConnection firstConnection =
                (MockDatabaseConnection) databaseTester.getConnection();
        final MockDatabaseConnection secondConnection =
                (MockDatabaseConnection) makeDatabaseConnection();

        tc.setDatabaseTester(new DefaultDatabaseTester(secondConnection));

        // configureTest() acquired the first connection for this instance, so replacing its
        // tester releases it
        firstConnection.setExpectedCloseCalls(1);
        firstConnection.verify();
        assertThat(tc.getReusableConnection())
                .as("After the tester is replaced, the shared connection must come from the new"
                        + " tester, not stay the one acquired from the old tester.")
                .isSameAs(secondConnection);

        tc.cleanupData();

        secondConnection.setExpectedCloseCalls(1);
        secondConnection.verify();
        firstConnection.setExpectedCloseCalls(1);
        firstConnection.verify();
    }

    @Test
    void testSetDatabaseTester_closeOfTheReplacedConnectionThrowsSQLException_logsItAndReplacesTheTester()
            throws Exception
    {
        final SQLException closeFailure = new SQLException("close failed");
        final DefaultPrepAndExpectedTestCase swapping = new DefaultPrepAndExpectedTestCase(
                dataFileLoader, new DefaultDatabaseTester(
                        configured(new CloseFailingDatabaseConnection(closeFailure))));
        swapping.configureTest(new VerifyTableDefinition[] {}, new String[] {}, new String[] {});
        final IDatabaseTester newTester = new DefaultDatabaseTester(makeDatabaseConnection());
        final ListAppender<ILoggingEvent> appender =
                startCapturingLogOf(DefaultPrepAndExpectedTestCase.class);
        try
        {
            swapping.setDatabaseTester(newTester);

            assertThat(appender.list).filteredOn(event -> event.getLevel() == Level.WARN)
                    .as("An exception from closing the replaced tester's connection is logged,"
                            + " not thrown, as the connection is being discarded either way.")
                    .singleElement()
                    .satisfies(event -> assertThat(event.getThrowableProxy().getMessage())
                            .isEqualTo("close failed"));
        } finally
        {
            stopCapturingLogOf(DefaultPrepAndExpectedTestCase.class, appender);
        }
        assertThat(swapping.getDatabaseTester()).as("The swap completes.").isSameAs(newTester);
    }

    @Test
    void testSetDatabaseTester_closeOfTheReplacedConnectionThrowsAnError_replacesTheTesterThenThrowsIt()
            throws Exception
    {
        final AssertionError closeFailure = new AssertionError("close was not expected");
        final DefaultPrepAndExpectedTestCase swapping = new DefaultPrepAndExpectedTestCase(
                dataFileLoader, new DefaultDatabaseTester(
                        configured(new CloseFailingDatabaseConnection(closeFailure))));
        swapping.configureTest(new VerifyTableDefinition[] {}, new String[] {}, new String[] {});
        final IDatabaseConnection newConnection = makeDatabaseConnection();
        final IDatabaseTester newTester = new DefaultDatabaseTester(newConnection);

        final Throwable thrown = catchThrowable(() -> swapping.setDatabaseTester(newTester));

        assertThat(thrown)
                .as("An Error from the close, such as a verifying test double's, must still"
                        + " reach the caller.")
                .isSameAs(closeFailure);
        assertThat(swapping.getDatabaseTester())
                .as("The swap completes before the Error is thrown, as the other closes go on"
                        + " with the steps after a close that fails.")
                .isSameAs(newTester);
        assertThat(swapping.getReusableConnection())
                .as("The next step acquires its connection from the new tester.")
                .isSameAs(newConnection);
    }

    @Test
    void testSetDatabaseTester_sameTesterInstance_keepsTheSharedConnection() throws Exception
    {
        tc.configureTest(new VerifyTableDefinition[] {}, new String[] {}, new String[] {});

        tc.setDatabaseTester(databaseTester);

        final MockDatabaseConnection connection =
                (MockDatabaseConnection) databaseTester.getConnection();
        connection.setExpectedCloseCalls(0);
        connection.verify();
        assertThat(tc.getReusableConnection())
                .as("Setting the tester it already has must not discard the shared connection.")
                .isSameAs(connection);
    }

    @Test
    void testSetDatabaseTester_closeConnectionAfterTestFalse_forgetsButDoesNotCloseTheOldConnection()
            throws Exception
    {
        final DefaultPrepAndExpectedTestCase keepingTestCase =
                new DefaultPrepAndExpectedTestCase(dataFileLoader, databaseTester, false);
        keepingTestCase.configureTest(new VerifyTableDefinition[] {}, new String[] {},
                new String[] {});
        final MockDatabaseConnection firstConnection =
                (MockDatabaseConnection) databaseTester.getConnection();
        final MockDatabaseConnection secondConnection =
                (MockDatabaseConnection) makeDatabaseConnection();

        keepingTestCase.setDatabaseTester(new DefaultDatabaseTester(secondConnection));

        // closeConnectionAfterTest=false says the first connection belongs to its real owner
        firstConnection.setExpectedCloseCalls(0);
        firstConnection.verify();
        assertThat(keepingTestCase.getReusableConnection())
                .as("The replaced tester's connection must be forgotten even when it is left"
                        + " open for its owner.")
                .isSameAs(secondConnection);
    }

    @Test
    void testSetDatabaseTester_replacedTesterListenerIsNoOp_doesNotCloseTheOldConnection()
            throws Exception
    {
        databaseTester.setOperationListener(IOperationListener.NO_OP_OPERATION_LISTENER);
        tc.configureTest(new VerifyTableDefinition[] {}, new String[] {}, new String[] {});
        final MockDatabaseConnection firstConnection =
                (MockDatabaseConnection) databaseTester.getConnection();
        final MockDatabaseConnection secondConnection =
                (MockDatabaseConnection) makeDatabaseConnection();

        tc.setDatabaseTester(new DefaultDatabaseTester(secondConnection));

        // the replaced tester said its connection is managed elsewhere, and the decision must
        // read that tester's listener rather than the new tester's
        firstConnection.setExpectedCloseCalls(0);
        firstConnection.verify();
        assertThat(tc.getReusableConnection())
                .as("The replaced tester's connection must be forgotten even when its no-op"
                        + " listener leaves it open.")
                .isSameAs(secondConnection);
    }

    @Test
    void testConfigureTest_withUninstantiableDatabaseConfigProperty_releasesTheConnectionTheTesterHandedOut()
            throws Exception
    {
        final FreshConnectionDatabaseTester freshTester =
                new FreshConnectionDatabaseTester(this::makeDatabaseConnection);
        final DefaultPrepAndExpectedTestCase freshTestCase =
                new DefaultPrepAndExpectedTestCase(dataFileLoader, freshTester);
        freshTestCase.setDatabaseConfigProperties(uninstantiableDataTypeFactoryProperties());

        assertThatThrownBy(() -> freshTestCase.configureTest(new VerifyTableDefinition[] {},
                new String[] {}, new String[] {}))
                        .as("An invalid property value must fail configureTest().")
                        .isInstanceOf(IllegalStateException.class);

        assertThat(freshTester.getHandedOut())
                .as("configureTest() must have acquired exactly one connection.").hasSize(1);
        final MockDatabaseConnection handedOut =
                (MockDatabaseConnection) freshTester.getHandedOut().get(0);
        // the tester hands out a new connection on every call, so one that never reaches the
        // shared connection holder is referenced by nothing and can only leak
        handedOut.setExpectedCloseCalls(1);
        handedOut.verify();
    }

    @Test
    void testConfigureTest_withUninstantiableDatabaseConfigPropertyAndCloseConnectionAfterTestFalse_leavesTheConnectionOpen()
            throws Exception
    {
        final FreshConnectionDatabaseTester freshTester =
                new FreshConnectionDatabaseTester(this::makeDatabaseConnection);
        final DefaultPrepAndExpectedTestCase keepingTestCase =
                new DefaultPrepAndExpectedTestCase(dataFileLoader, freshTester, false);
        keepingTestCase.setDatabaseConfigProperties(uninstantiableDataTypeFactoryProperties());

        assertThatThrownBy(() -> keepingTestCase.configureTest(new VerifyTableDefinition[] {},
                new String[] {}, new String[] {}))
                        .as("An invalid property value must fail configureTest().")
                        .isInstanceOf(IllegalStateException.class);

        final MockDatabaseConnection handedOut =
                (MockDatabaseConnection) freshTester.getHandedOut().get(0);
        // closeConnectionAfterTest=false says the connection belongs to its real owner
        handedOut.setExpectedCloseCalls(0);
        handedOut.verify();
    }

    @Test
    void testPreTest_withTablesAndDataFiles_configuresDatasetAndExecutesSetUpOperation()
            throws Exception
    {
        final VerifyTableDefinition[] tables = {};
        final String[] prepDataFiles = {};
        final String[] expectedDataFiles = {};

        tc.preTest(tables, prepDataFiles, expectedDataFiles);

        assertThat(tc.getVerifyTableDefs())
                .as("Configured tables do not match expected.")
                .isEqualTo(tables);

        final MockDatabaseConnection connection =
                (MockDatabaseConnection) databaseTester.getConnection();
        // configureTest()'s case-sensitivity feature lookup and setupData()'s
        // CLEAN_INSERT now share the same connection instead of configureTest
        // closing its own and setupData() reacquiring a second one; it stays
        // open since cleanupData() has not run yet to close it (#800, #825)
        connection.setExpectedCloseCalls(0);
        connection.verify();
    }

    @Test
    void testPreTest_prepAndExpectedTestDataOverload_configuresDatasetAndExecutesSetUpOperation()
            throws Exception
    {
        final PrepAndExpectedTestData testData = new PrepAndExpectedTestData(
                new VerifyTableDefinition[] {}, new String[] {}, new String[] {});

        tc.preTest(testData);

        assertThat(tc.getVerifyTableDefs())
                .as("The bundle overload must configure the same verify"
                        + " definitions as the array overload.")
                .isEmpty();

        final MockDatabaseConnection connection =
                (MockDatabaseConnection) databaseTester.getConnection();
        // same connection sharing as the array preTest() overload: the
        // case-sensitivity feature lookup and setupData()'s CLEAN_INSERT share
        // one connection, left open until cleanupData() closes it (#800, #825)
        connection.setExpectedCloseCalls(0);
        connection.verify();
    }

    @Test
    void testRunTest_withTestSteps_executesStepsAndReturnsTrueResult() throws Exception
    {
        final VerifyTableDefinition[] tables = {};
        final String[] prepDataFiles = {};
        final String[] expectedDataFiles = {};
        final PrepAndExpectedTestCaseSteps testSteps = () -> {
            System.out.println("This message represents the test steps.");
            return Boolean.TRUE;
        };

        final Boolean actual = (Boolean) tc.runTest(tables, prepDataFiles,
                expectedDataFiles, testSteps);
        assertThat(actual).as("Did not receive expected value from runTest().")
                .isTrue();
    }

    @Test
    void testRunTest_prepAndExpectedTestDataOverload_executesStepsAndReturnsResult()
            throws Exception
    {
        final PrepAndExpectedTestCaseSteps testSteps = () -> Boolean.TRUE;

        final Boolean actual =
                (Boolean) tc.runTest(PrepAndExpectedTestData.NONE, testSteps);

        assertThat(actual)
                .as("Did not receive expected value from"
                        + " runTest(PrepAndExpectedTestData, steps).")
                .isTrue();
    }

    @Test
    void testRunTest_whenTestStepsAndCleanupBothFail_throwsTestFailureWithCleanupSuppressed()
            throws Exception
    {
        final RuntimeException cleanupFailure =
                new RuntimeException("cleanup boom");
        final DefaultPrepAndExpectedTestCase throwingTc =
                new DefaultPrepAndExpectedTestCase(dataFileLoader,
                        databaseTester)
                {
                    @Override
                    public void cleanupData() throws Exception
                    {
                        throw cleanupFailure;
                    }
                };

        final RuntimeException testFailure = new RuntimeException("test boom");
        final PrepAndExpectedTestCaseSteps steps = () -> {
            throw testFailure;
        };

        final Throwable thrown = catchThrowable(() -> throwingTc.runTest(
                new VerifyTableDefinition[] {}, new String[] {}, new String[] {},
                steps));

        assertThat(thrown)
                .as("runTest() must rethrow the original test failure, not the"
                        + " cleanup failure.")
                .isSameAs(testFailure);
        assertThat(thrown.getSuppressed())
                .as("The cleanup failure must be attached as suppressed, not lost.")
                .containsExactly(cleanupFailure);
    }

    @Test
    void testRunTest_whenTestStepsAndCleanupThrowTheSameFailure_throwsItUnchanged()
            throws Exception
    {
        final RuntimeException sharedFailure = new RuntimeException("one failure for both");
        final DefaultPrepAndExpectedTestCase throwingTc =
                new DefaultPrepAndExpectedTestCase(dataFileLoader, databaseTester)
                {
                    @Override
                    public void cleanupData() throws Exception
                    {
                        throw sharedFailure;
                    }
                };
        final PrepAndExpectedTestCaseSteps steps = () -> {
            throw sharedFailure;
        };

        final Throwable thrown = catchThrowable(() -> throwingTc.runTest(
                new VerifyTableDefinition[] {}, new String[] {}, new String[] {}, steps));

        assertThat(thrown)
                .as("A failure that both the test steps and the clean up throw must be thrown as"
                        + " it is, not replaced by the IllegalArgumentException that adding a"
                        + " throwable to its own suppressed ones throws.")
                .isSameAs(sharedFailure);
        assertThat(thrown.getSuppressed())
                .as("A failure is not suppressed by itself.")
                .isEmpty();
    }

    @Test
    void testPostTest_withVerifyDataDefaultTrue_verifiesDataAndClosesConnectionOnce()
            throws Exception
    {
        tc.postTest();

        final MockDatabaseConnection connection =
                (MockDatabaseConnection) databaseTester.getConnection();
        // configureTest() was not called, so verifyData() is the first to
        // acquire the shared connection; cleanupData()'s fallback feature
        // lookup then finds it already acquired and reuses it rather than
        // opening a separate one, so cleanupData()'s own close is the only
        // close for the whole lifecycle (#801)
        connection.setExpectedCloseCalls(1);
        connection.verify();
    }

    @Test
    void testPostTest_withVerifyDataFalse_skipsVerifyAndOnlyRunsCleanup()
            throws Exception
    {
        tc.postTest(false);

        final MockDatabaseConnection connection =
                (MockDatabaseConnection) databaseTester.getConnection();
        // verifyData is skipped, so cleanupData()'s own fallback
        // case-sensitivity feature lookup (configureTest() was not called)
        // is the first to acquire a connection; its tearDownOperation
        // defaults to NONE so no further connection use happens, and
        // cleanupData()'s final close is the single close for the lifecycle
        connection.setExpectedCloseCalls(1);
        connection.verify();
    }

    @Test
    void testPostTest_whenVerifyFailsAndCleanupFails_throwsCleanupFailureWithVerifySuppressed()
            throws Exception
    {
        final Error verifyFailure = new AssertionError("verify boom");
        final RuntimeException cleanupFailure =
                new RuntimeException("cleanup boom");
        final DefaultPrepAndExpectedTestCase throwingTc =
                new DefaultPrepAndExpectedTestCase(dataFileLoader,
                        databaseTester)
                {
                    @Override
                    public void verifyData() throws Exception
                    {
                        throw verifyFailure;
                    }

                    @Override
                    public void cleanupData() throws Exception
                    {
                        throw cleanupFailure;
                    }
                };

        final Throwable thrown =
                catchThrowable(() -> throwingTc.postTest(true));

        assertThat(thrown)
                .as("postTest() must rethrow the cleanup failure, which"
                        + " deliberately shadows the verify failure to"
                        + " signal an unknown database state.")
                .isSameAs(cleanupFailure);
        assertThat(thrown.getSuppressed())
                .as("The shadowed verify failure must be attached as"
                        + " suppressed instead of lost.")
                .containsExactly(verifyFailure);
    }

    @Test
    void testPostTest_whenVerifyFailsAndCleanupThrowsError_throwsCleanupErrorWithVerifySuppressed()
            throws Exception
    {
        final RuntimeException verifyFailure =
                new RuntimeException("verify boom");
        final Error cleanupFailure = new AssertionError("cleanup boom");
        final DefaultPrepAndExpectedTestCase throwingTc =
                new DefaultPrepAndExpectedTestCase(dataFileLoader,
                        databaseTester)
                {
                    @Override
                    public void verifyData() throws Exception
                    {
                        throw verifyFailure;
                    }

                    @Override
                    public void cleanupData() throws Exception
                    {
                        throw cleanupFailure;
                    }
                };

        final Throwable thrown =
                catchThrowable(() -> throwingTc.postTest(true));

        assertThat(thrown)
                .as("postTest() must rethrow the cleanup Error, which"
                        + " deliberately shadows the verify failure to"
                        + " signal an unknown database state, the same as"
                        + " when cleanup throws a checked Exception.")
                .isSameAs(cleanupFailure);
        assertThat(thrown.getSuppressed())
                .as("The shadowed verify failure must be attached as"
                        + " suppressed instead of lost, even when the"
                        + " cleanup failure is an Error rather than an"
                        + " Exception.")
                .containsExactly(verifyFailure);
    }

    @Test
    void testPostTest_whenVerifyAndCleanupThrowTheSameFailure_throwsItUnchanged()
            throws Exception
    {
        final RuntimeException sharedFailure = new RuntimeException("one failure for both");
        final DefaultPrepAndExpectedTestCase throwingTc =
                new DefaultPrepAndExpectedTestCase(dataFileLoader, databaseTester)
                {
                    @Override
                    public void verifyData() throws Exception
                    {
                        throw sharedFailure;
                    }

                    @Override
                    public void cleanupData() throws Exception
                    {
                        throw sharedFailure;
                    }
                };

        final Throwable thrown = catchThrowable(() -> throwingTc.postTest(true));

        assertThat(thrown)
                .as("A failure that both the verification and the clean up throw must be thrown"
                        + " as it is, not replaced by the IllegalArgumentException that adding a"
                        + " throwable to its own suppressed ones throws.")
                .isSameAs(sharedFailure);
        assertThat(thrown.getSuppressed())
                .as("A failure is not suppressed by itself.")
                .isEmpty();
    }

    @Test
    void testPostTest_whenVerifyFailsAndCleanupSucceeds_throwsVerifyFailureUnchanged()
            throws Exception
    {
        final Error verifyFailure = new AssertionError("verify boom");
        final DefaultPrepAndExpectedTestCase throwingTc =
                new DefaultPrepAndExpectedTestCase(dataFileLoader,
                        databaseTester)
                {
                    @Override
                    public void verifyData() throws Exception
                    {
                        throw verifyFailure;
                    }
                };

        final Throwable thrown =
                catchThrowable(() -> throwingTc.postTest(true));

        assertThat(thrown)
                .as("postTest() must rethrow the verify failure unchanged"
                        + " when cleanup succeeds.")
                .isSameAs(verifyFailure);
        assertThat(thrown.getSuppressed())
                .as("No exception is suppressed when cleanup succeeds.")
                .isEmpty();
    }

    @Test
    void testPostTest_whenVerifyAndCleanupBothSucceed_doesNotThrow()
    {
        assertThatCode(() -> tc.postTest(true))
                .as("postTest() must not throw when both verifyData() and"
                        + " cleanupData() succeed.")
                .doesNotThrowAnyException();
    }

    @Test
    void testSetupData_withDefaultConfiguration_executesSetUpOperation()
            throws Exception
    {
        tc.setupData();

        final MockDatabaseConnection connection =
                (MockDatabaseConnection) databaseTester.getConnection();
        // setupData() leaves the connection open for verifyData()/
        // cleanupData() to reuse; only cleanupData() closes it (#800)
        connection.setExpectedCloseCalls(0);
        connection.verify();
    }

    @Test
    void testSetupData_withUserDefinedOperationListener_invokesConnectionRetrievedButNotSetUpFinished()
            throws Exception
    {
        final IOperationListener mockOperationListener =
                Mockito.mock(IOperationListener.class);
        final DefaultPrepAndExpectedTestCase listenerTc =
                new DefaultPrepAndExpectedTestCase(dataFileLoader,
                        databaseTester)
                {
                    @Override
                    protected IOperationListener getOperationListener()
                    {
                        return mockOperationListener;
                    }
                };

        listenerTc.setupData();

        Mockito.verify(mockOperationListener)
                .connectionRetrieved(Mockito.any(IDatabaseConnection.class));
        Mockito.verify(mockOperationListener, Mockito.never())
                .operationSetUpFinished(Mockito.any(IDatabaseConnection.class));

        final MockDatabaseConnection connection =
                (MockDatabaseConnection) databaseTester.getConnection();
        // A user-defined listener's connectionRetrieved() must still run
        // (e.g. for DatabaseConfig setup), but operationSetUpFinished() must
        // stay suppressed regardless of what the configured listener would
        // otherwise do with it (the default listener closes on it), since
        // this instance owns the shared connection's lifecycle (#801)
        connection.setExpectedCloseCalls(0);
        connection.verify();
    }

    @Test
    void testSetupData_databaseTesterHasItsOwnListener_tellsItAboutTheConnectionButNeverFinishes()
            throws Exception
    {
        final IOperationListener testersListener = Mockito.mock(IOperationListener.class);
        databaseTester.setOperationListener(testersListener);

        tc.setupData();

        final MockDatabaseConnection connection =
                (MockDatabaseConnection) databaseTester.getConnection();
        // once when the shared connection was acquired and once before the operation
        Mockito.verify(testersListener, Mockito.times(2)).connectionRetrieved(connection);
        Mockito.verify(testersListener, Mockito.never())
                .operationSetUpFinished(Mockito.any(IDatabaseConnection.class));
        // the listener may configure the connection, but this instance owns closing it
        connection.setExpectedCloseCalls(0);
        connection.verify();
    }

    @Test
    void testCleanupData_databaseTesterHasItsOwnListener_tellsItAboutTheConnectionButNeverFinishes()
            throws Exception
    {
        final IOperationListener testersListener = Mockito.mock(IOperationListener.class);
        databaseTester.setOperationListener(testersListener);
        // executeOperation() only calls the listener when the tear down operation is not NONE
        databaseTester.setTearDownOperation(DatabaseOperation.DELETE_ALL);

        tc.cleanupData();

        final MockDatabaseConnection connection =
                (MockDatabaseConnection) databaseTester.getConnection();
        // once when the shared connection was acquired and once before the operation
        Mockito.verify(testersListener, Mockito.times(2)).connectionRetrieved(connection);
        Mockito.verify(testersListener, Mockito.never())
                .operationTearDownFinished(Mockito.any(IDatabaseConnection.class));
    }

    @Test
    void testSetupData_setUpOperationIsNone_tellsNeitherListenerAboutAConnection()
            throws Exception
    {
        final IOperationListener testersListener = Mockito.mock(IOperationListener.class);
        final IOperationListener ownListener = Mockito.mock(IOperationListener.class);
        databaseTester.setOperationListener(testersListener);
        databaseTester.setSetUpOperation(DatabaseOperation.NONE);
        final DefaultPrepAndExpectedTestCase noneTestCase = makeTestCaseWithListener(ownListener);

        noneTestCase.setupData();

        Mockito.verifyNoInteractions(testersListener, ownListener);
    }

    @Test
    void testCleanupData_tearDownOperationIsNone_tellsTheTestersListenerOnlyWhenAcquiringTheConnection()
            throws Exception
    {
        final IOperationListener testersListener = Mockito.mock(IOperationListener.class);
        final IOperationListener ownListener = Mockito.mock(IOperationListener.class);
        databaseTester.setOperationListener(testersListener);
        databaseTester.setTearDownOperation(DatabaseOperation.NONE);
        final DefaultPrepAndExpectedTestCase noneTestCase = makeTestCaseWithListener(ownListener);

        noneTestCase.cleanupData();

        final MockDatabaseConnection connection =
                (MockDatabaseConnection) databaseTester.getConnection();
        // cleanupData() acquires the shared connection to read the case sensitivity, which tells
        // the tester's listener once; the NONE operation retrieves nothing, so it tells no one
        Mockito.verify(testersListener).connectionRetrieved(connection);
        Mockito.verifyNoMoreInteractions(testersListener);
        Mockito.verifyNoInteractions(ownListener);
    }

    @Test
    void testSetupData_subclassOverridesGetDataSet_runsTheOperationOnThatDataSet()
            throws Exception
    {
        final ConnectionRecordingOperation setUpOperation = new ConnectionRecordingOperation();
        databaseTester.setSetUpOperation(setUpOperation);
        final DefaultPrepAndExpectedTestCase overriding =
                new DefaultPrepAndExpectedTestCase(dataFileLoader, databaseTester)
                {
                    @Override
                    public IDataSet getDataSet() throws Exception
                    {
                        return new DefaultDataSet(new DefaultTable("OVERRIDDEN_TABLE"));
                    }
                };

        overriding.setupData();

        assertThat(setUpOperation.getTableNames())
                .as("setupData() has always run the set up operation on getDataSet(), which a"
                        + " subclass may override.")
                .containsExactly(Arrays.asList("OVERRIDDEN_TABLE"));
    }

    @Test
    void testSetupData_subclassOverridesGetSetUpOperation_runsThatOperationNotTheTesters()
            throws Exception
    {
        final RecordingDatabaseOperation testersOperation = new RecordingDatabaseOperation();
        final RecordingDatabaseOperation overridingOperation = new RecordingDatabaseOperation();
        databaseTester.setSetUpOperation(testersOperation);
        final DefaultPrepAndExpectedTestCase overriding =
                new DefaultPrepAndExpectedTestCase(dataFileLoader, databaseTester)
                {
                    @Override
                    protected DatabaseOperation getSetUpOperation() throws Exception
                    {
                        return overridingOperation;
                    }
                };
        overriding.setPrepDs(new DefaultDataSet(new DefaultTable("PREP_ONLY_TABLE")));

        overriding.setupData();

        assertThat(overridingOperation.getExecutedTableNames())
                .as("The protected getSetUpOperation() has always been the subclass's way to"
                        + " choose the operation.")
                .containsExactly(Arrays.asList("PREP_ONLY_TABLE"));
        assertThat(testersOperation.getExecutedTableNames())
                .as("The tester's own operation must not run beside the overriding one.")
                .isEmpty();
    }

    @Test
    void testCleanupData_subclassOverridesGetTearDownOperation_runsThatOperationNotTheTesters()
            throws Exception
    {
        final RecordingDatabaseOperation testersOperation = new RecordingDatabaseOperation();
        final RecordingDatabaseOperation overridingOperation = new RecordingDatabaseOperation();
        databaseTester.setTearDownOperation(testersOperation);
        final DefaultPrepAndExpectedTestCase overriding =
                new DefaultPrepAndExpectedTestCase(dataFileLoader, databaseTester)
                {
                    @Override
                    protected DatabaseOperation getTearDownOperation() throws Exception
                    {
                        return overridingOperation;
                    }
                };
        overriding.setPrepDs(new DefaultDataSet(new DefaultTable("PREP_ONLY_TABLE")));
        overriding.setExpectedDs(new DefaultDataSet(new DefaultTable("EXPECTED_ONLY_TABLE")));

        overriding.cleanupData();

        assertThat(overridingOperation.getExecutedTableNames())
                .as("The protected getTearDownOperation() has always been the subclass's way to"
                        + " choose the operation, and it runs over the prep and expected tables.")
                .containsExactly(Arrays.asList("PREP_ONLY_TABLE", "EXPECTED_ONLY_TABLE"));
        assertThat(testersOperation.getExecutedTableNames())
                .as("The tester's own operation must not run beside the overriding one.")
                .isEmpty();
    }

    @Test
    void testSetupData_setUpOperationSet_runsItNotTheTestersAndLeavesTheTesterAlone()
            throws Exception
    {
        final RecordingDatabaseOperation testersOperation = new RecordingDatabaseOperation();
        final RecordingDatabaseOperation ownOperation = new RecordingDatabaseOperation();
        databaseTester.setSetUpOperation(testersOperation);
        tc.setPrepDs(new DefaultDataSet(new DefaultTable("PREP_ONLY_TABLE")));
        tc.setSetUpOperation(ownOperation);

        tc.setupData();

        assertThat(ownOperation.getExecutedTableNames())
                .as("An operation set on the test case runs on the prep dataset.")
                .containsExactly(Arrays.asList("PREP_ONLY_TABLE"));
        assertThat(testersOperation.getExecutedTableNames())
                .as("The tester's own operation does not run beside it.").isEmpty();
        assertThat(databaseTester.getSetUpOperation())
                .as("Setting the test case's operation writes nothing to the tester, which"
                        + " other test cases may share.")
                .isSameAs(testersOperation);
    }

    @Test
    void testSetupData_setUpOperationSetBackToNull_runsTheTestersOperationAgain()
            throws Exception
    {
        final RecordingDatabaseOperation testersOperation = new RecordingDatabaseOperation();
        final RecordingDatabaseOperation ownOperation = new RecordingDatabaseOperation();
        databaseTester.setSetUpOperation(testersOperation);
        tc.setPrepDs(new DefaultDataSet(new DefaultTable("PREP_ONLY_TABLE")));
        tc.setSetUpOperation(ownOperation);
        tc.setSetUpOperation(null);

        tc.setupData();

        assertThat(testersOperation.getExecutedTableNames())
                .as("Null returns to the tester's own operation.")
                .containsExactly(Arrays.asList("PREP_ONLY_TABLE"));
        assertThat(ownOperation.getExecutedTableNames())
                .as("The operation that was set and then cleared does not run.").isEmpty();
    }

    @Test
    void testSetupData_setUpOperationSetAndSubclassOverridesGetSetUpOperation_runsTheOverride()
            throws Exception
    {
        final RecordingDatabaseOperation ownOperation = new RecordingDatabaseOperation();
        final RecordingDatabaseOperation overridingOperation = new RecordingDatabaseOperation();
        final DefaultPrepAndExpectedTestCase overriding =
                new DefaultPrepAndExpectedTestCase(dataFileLoader, databaseTester)
                {
                    @Override
                    protected DatabaseOperation getSetUpOperation() throws Exception
                    {
                        return overridingOperation;
                    }
                };
        overriding.setPrepDs(new DefaultDataSet(new DefaultTable("PREP_ONLY_TABLE")));
        overriding.setSetUpOperation(ownOperation);

        overriding.setupData();

        assertThat(overridingOperation.getExecutedTableNames())
                .as("A subclass that overrides getSetUpOperation() decides for itself.")
                .containsExactly(Arrays.asList("PREP_ONLY_TABLE"));
        assertThat(ownOperation.getExecutedTableNames()).isEmpty();
    }

    @Test
    void testCleanupData_tearDownOperationSet_runsItNotTheTestersAndLeavesTheTesterAlone()
            throws Exception
    {
        final RecordingDatabaseOperation testersOperation = new RecordingDatabaseOperation();
        final RecordingDatabaseOperation ownOperation = new RecordingDatabaseOperation();
        databaseTester.setTearDownOperation(testersOperation);
        tc.setPrepDs(new DefaultDataSet(new DefaultTable("PREP_ONLY_TABLE")));
        tc.setExpectedDs(new DefaultDataSet(new DefaultTable("EXPECTED_ONLY_TABLE")));
        tc.setTearDownOperation(ownOperation);

        tc.cleanupData();

        assertThat(ownOperation.getExecutedTableNames())
                .as("An operation set on the test case runs over the prep and expected tables.")
                .containsExactly(Arrays.asList("PREP_ONLY_TABLE", "EXPECTED_ONLY_TABLE"));
        assertThat(testersOperation.getExecutedTableNames())
                .as("The tester's own operation does not run beside it.").isEmpty();
        assertThat(databaseTester.getTearDownOperation())
                .as("Setting the test case's operation writes nothing to the tester, which"
                        + " other test cases may share.")
                .isSameAs(testersOperation);
    }

    @Test
    void testCleanupData_tearDownOperationSetBackToNull_runsTheTestersOperationAgain()
            throws Exception
    {
        final RecordingDatabaseOperation testersOperation = new RecordingDatabaseOperation();
        final RecordingDatabaseOperation ownOperation = new RecordingDatabaseOperation();
        databaseTester.setTearDownOperation(testersOperation);
        tc.setPrepDs(new DefaultDataSet(new DefaultTable("PREP_ONLY_TABLE")));
        tc.setTearDownOperation(ownOperation);
        tc.setTearDownOperation(null);

        tc.cleanupData();

        assertThat(testersOperation.getExecutedTableNames())
                .as("Null returns to the tester's own operation.")
                .containsExactly(Arrays.asList("PREP_ONLY_TABLE"));
        assertThat(ownOperation.getExecutedTableNames())
                .as("The operation that was set and then cleared does not run.").isEmpty();
    }

    @Test
    void testSetupData_operationRuns_receivesTheSharedConnectionTheTestersListenerWasTold()
            throws Exception
    {
        final ConnectionRecordingOperation setUpOperation = new ConnectionRecordingOperation();
        final IOperationListener testersListener = Mockito.mock(IOperationListener.class);
        databaseTester.setOperationListener(testersListener);
        databaseTester.setSetUpOperation(setUpOperation);

        tc.setupData();

        final IDatabaseConnection shared = tc.getReusableConnection();
        assertThat(setUpOperation.getConnections())
                .as("The set up operation must run on the connection shared with the rest of"
                        + " the test's lifecycle, not on one of its own.")
                .containsExactly(shared);
        Mockito.verify(testersListener, Mockito.atLeastOnce()).connectionRetrieved(shared);
    }

    @Test
    void testSetupData_testersListenerThrowsOnConnectionRetrieved_propagatesItAndRunsNoOperation()
            throws Exception
    {
        final IllegalStateException listenerFailure = new IllegalStateException("listener failed");
        final IOperationListener failingListener = Mockito.mock(IOperationListener.class);
        Mockito.doThrow(listenerFailure).when(failingListener)
                .connectionRetrieved(Mockito.any(IDatabaseConnection.class));
        final ConnectionRecordingOperation setUpOperation = new ConnectionRecordingOperation();
        databaseTester.setOperationListener(failingListener);
        databaseTester.setSetUpOperation(setUpOperation);

        assertThat(catchThrowable(() -> tc.setupData()))
                .as("A failure of the listener the caller's tester carries must propagate"
                        + " unchanged.")
                .isSameAs(listenerFailure);

        assertThat(setUpOperation.getTableNames())
                .as("The operation must not run on a connection the listener failed on.")
                .isEmpty();
        Mockito.verify(failingListener, Mockito.never())
                .operationSetUpFinished(Mockito.any(IDatabaseConnection.class));
    }

    @Test
    void testSetupData_operationThrows_propagatesItAndNeverFinishesTheOperation()
            throws Exception
    {
        final DatabaseUnitException operationFailure =
                new DatabaseUnitException("operation failed");
        final IOperationListener testersListener = Mockito.mock(IOperationListener.class);
        databaseTester.setOperationListener(testersListener);
        databaseTester.setSetUpOperation(new DatabaseOperation()
        {
            @Override
            public void execute(final IDatabaseConnection connection, final IDataSet dataSet)
                    throws DatabaseUnitException
            {
                throw operationFailure;
            }
        });

        assertThat(catchThrowable(() -> tc.setupData()))
                .as("A failure of the operation must propagate unchanged.")
                .isSameAs(operationFailure);

        Mockito.verify(testersListener, Mockito.never())
                .operationSetUpFinished(Mockito.any(IDatabaseConnection.class));
    }

    @Test
    void testSetupData_databaseTesterListenerIsTheTestCasesOwnListener_tellsItOnce()
            throws Exception
    {
        final IOperationListener sharedListener = Mockito.mock(IOperationListener.class);
        databaseTester.setOperationListener(sharedListener);
        final DefaultPrepAndExpectedTestCase sharingTestCase =
                new DefaultPrepAndExpectedTestCase(dataFileLoader, databaseTester)
                {
                    @Override
                    protected IOperationListener getOperationListener()
                    {
                        return sharedListener;
                    }
                };

        sharingTestCase.setupData();

        Mockito.verify(sharedListener, Mockito.times(1))
                .connectionRetrieved(Mockito.any(IDatabaseConnection.class));
    }

    @Test
    void testSetupData_bothListenersSet_tellsTheTestersBeforeTheTestCasesOwn() throws Exception
    {
        // the values this instance applies, such as databaseConfigProperties, must win over
        // those the caller's listener sets, so its own listener runs second
        final IOperationListener testersListener = Mockito.mock(IOperationListener.class);
        final IOperationListener ownListener = Mockito.mock(IOperationListener.class);
        databaseTester.setOperationListener(testersListener);
        final DefaultPrepAndExpectedTestCase ownListenerTestCase =
                new DefaultPrepAndExpectedTestCase(dataFileLoader, databaseTester)
                {
                    @Override
                    protected IOperationListener getOperationListener()
                    {
                        return ownListener;
                    }
                };

        ownListenerTestCase.setupData();

        final InOrder inOrder = Mockito.inOrder(testersListener, ownListener);
        inOrder.verify(testersListener, Mockito.atLeastOnce())
                .connectionRetrieved(Mockito.any(IDatabaseConnection.class));
        inOrder.verify(ownListener).connectionRetrieved(Mockito.any(IDatabaseConnection.class));
    }

    @Test
    void testPostTest_testersListenerEnablesTheRowCountCheck_failsWhenARowIsLeftBehind()
            throws Exception
    {
        final MockDatabaseConnection connectionGainingARow = makeConnectionWhoseTableGainsARow();
        final IDatabaseTester ownTester = new DefaultDatabaseTester(connectionGainingARow);
        ownTester.setOperationListener(new RowCountCheckEnablingListener());
        final DefaultPrepAndExpectedTestCase testCase =
                new DefaultPrepAndExpectedTestCase(dataFileLoader, ownTester);
        testCase.preTest();

        final Throwable thrown = catchThrowable(() -> testCase.postTest());

        assertThat(thrown)
                .as("A row left behind must fail the test when the tester's own listener enables"
                        + " the row count check on the connection it is told about, as it does"
                        + " when the tester drives onSetup() and onTearDown() itself.")
                .isInstanceOf(UnexpectedRowCountException.class);
    }

    @Test
    void testPreTest_testersListenerHasItsOwnListener_toldBeforeTheTableListIsFirstRead()
            throws Exception
    {
        final List<String> events = new ArrayList<>();
        final MockDatabaseConnection connectionGainingARow = makeConnectionWhoseTableGainsARow();
        Mockito.lenient().doAnswer(invocation ->
        {
            events.add("createDataSet");
            return invocation.callRealMethod();
        }).when(connectionGainingARow).createDataSet();
        final IOperationListener testersListener = Mockito.mock(IOperationListener.class);
        Mockito.doAnswer(invocation ->
        {
            events.add("connectionRetrieved");
            return null;
        }).when(testersListener).connectionRetrieved(Mockito.any(IDatabaseConnection.class));
        final IDatabaseTester ownTester = new DefaultDatabaseTester(connectionGainingARow);
        ownTester.setOperationListener(testersListener);
        final DefaultPrepAndExpectedTestCase testCase =
                new DefaultPrepAndExpectedTestCase(dataFileLoader, ownTester);
        testCase.setRowCountCheckOverride(new RowCountCheckOverride(true, new String[0]));

        testCase.preTest();

        assertThat(events).first()
                .as("The first read of the connection's tables builds the metadata the connection"
                        + " keeps, from the configuration in force at that moment, so the"
                        + " listener that may configure it must have been told before.")
                .isEqualTo("connectionRetrieved");
    }

    @Test
    void testVerifyData_setUpAndTearDownOperationsAreNone_tellsTheTestersListenerAboutTheConnection()
            throws Exception
    {
        final IOperationListener testersListener = Mockito.mock(IOperationListener.class);
        databaseTester.setOperationListener(testersListener);
        databaseTester.setSetUpOperation(DatabaseOperation.NONE);
        databaseTester.setTearDownOperation(DatabaseOperation.NONE);

        tc.verifyData();

        final MockDatabaseConnection connection =
                (MockDatabaseConnection) databaseTester.getConnection();
        Mockito.verify(testersListener).connectionRetrieved(connection);
        // verifyData() leaves the connection open for cleanupData(), which never runs here
        connection.setExpectedCloseCalls(0);
        connection.verify();
    }

    @Test
    void testVerifyData_withNoVerifyTableDefinitions_completesWithoutThrowing()
            throws Exception
    {
        tc.verifyData();

        final MockDatabaseConnection connection =
                (MockDatabaseConnection) databaseTester.getConnection();
        // verifyData() leaves the connection open for cleanupData() to
        // close; called standalone here, cleanupData() never runs (#800)
        connection.setExpectedCloseCalls(0);
        connection.verify();
    }

    @Test
    void testVerifyData_withTwoTablesAndColumnFilters_passesWhenEqual()
            throws Exception
    {
        final Column[] columns = {new Column("COL1", DataType.VARCHAR),
                new Column("COL2", DataType.VARCHAR),
                new Column("COL3", DataType.VARCHAR)};

        final DefaultTable expectedTable = new DefaultTable("TEST_TABLE", columns);
        expectedTable.addRow(new Object[] {"a", "b", "expected-only"});

        final DefaultTable actualTable = new DefaultTable("TEST_TABLE", columns);
        actualTable.addRow(new Object[] {"a", "b", "actual-only"});

        final String[] excludeColumns = {"COL3"};
        final String[] includeColumns = null;

        assertThatCode(() -> tc.verifyData(expectedTable, actualTable,
                excludeColumns, includeColumns, null, null))
                        .as("Tables differing only in an excluded column must verify as equal.")
                        .doesNotThrowAnyException();
    }

    @Test
    void testVerifyData_withSortOnFilteredColumnsOnlyFalse_generatedIdOutOfDataOrder_throwsOnMismatch()
            throws Exception
    {
        final Column[] actualColumns = {new Column("ID", DataType.INTEGER),
                new Column("COL1", DataType.VARCHAR)};
        final DefaultTable actualTable =
                new DefaultTable("TEST_TABLE", actualColumns);
        actualTable.addRow(new Object[] {2, "Apple"});
        actualTable.addRow(new Object[] {1, "Banana"});

        final Column[] expectedColumns = {new Column("COL1", DataType.VARCHAR)};
        final DefaultTable expectedTable =
                new DefaultTable("TEST_TABLE", expectedColumns);
        expectedTable.addRow(new Object[] {"Apple"});
        expectedTable.addRow(new Object[] {"Banana"});

        final String[] excludeColumns = {"ID"};

        final Throwable thrown = catchThrowable(() -> tc.verifyData(
                expectedTable, actualTable, excludeColumns, null, null, null,
                false));

        assertThat(thrown)
                .as("Default sortOnFilteredColumnsOnly=false must sort the"
                        + " actual table primarily by its excluded ID column,"
                        + " misaligning same-data rows and failing the"
                        + " comparison.")
                .isInstanceOf(DbComparisonFailure.class);
    }

    @Test
    void testVerifyData_defaultSortExpectedOmitsAColumnAndFilteredSortPasses_failureCarriesTheRemedyAsSuppressed()
            throws Exception
    {
        final ITable actualTable = makeIdAndCol1Table(2, "Apple", 1, "Banana");
        final ITable expectedTable = makeCol1Table("Apple", "Banana");

        final ListAppender<ILoggingEvent> appender =
                startCapturingLogOf(DefaultPrepAndExpectedTestCase.class);
        try
        {
            final Throwable thrown = catchThrowable(() -> tc.verifyData(expectedTable,
                    actualTable, new String[] {"ID"}, null, null, null, false));

            assertThat(thrown).as("The misaligned rows must fail the comparison.")
                    .isInstanceOf(DbComparisonFailure.class);
            assertThat(thrown.getSuppressed())
                    .as("A failure that passes when sorted by only the compared columns must carry"
                            + " the remedy, once.")
                    .hasSize(1);
            assertThat(thrown.getSuppressed()[0])
                    .as("The remedy must name the table and the setting that fixes it.")
                    .isInstanceOf(DatabaseUnitRuntimeException.class)
                    .hasMessageContaining("TEST_TABLE")
                    .hasMessageContaining("setSortOnFilteredColumnsOnly(true)");
            assertThat(appender.list).filteredOn(event -> event.getLevel() == Level.WARN)
                    .extracting(ILoggingEvent::getFormattedMessage)
                    .as("The remedy is also logged, once, for a build that trims the suppressed"
                            + " exception from the failure.")
                    .containsExactly(thrown.getSuppressed()[0].getMessage());
        } finally
        {
            stopCapturingLogOf(DefaultPrepAndExpectedTestCase.class, appender);
        }
    }

    @Test
    void testVerifyData_collectingHandlerAndFilteredSortPasses_logsTheRemedyOnce()
            throws Exception
    {
        final ITable actualTable = makeIdAndCol1Table(2, "Apple", 1, "Banana");
        final ITable expectedTable = makeCol1Table("Apple", "Banana");
        final DiffCollectingFailureHandler collectingHandler = new DiffCollectingFailureHandler();
        tc.setFailureHandler(collectingHandler);

        final ListAppender<ILoggingEvent> appender =
                startCapturingLogOf(DefaultPrepAndExpectedTestCase.class);
        try
        {
            tc.verifyData(expectedTable, actualTable, new String[] {"ID"}, null, null, null,
                    false);

            assertThat(collectingHandler.getDiffList())
                    .as("The misaligned rows are collected, not thrown.").isNotEmpty();
            assertThat(appender.list).filteredOn(event -> event.getLevel() == Level.WARN)
                    .extracting(ILoggingEvent::getFormattedMessage)
                    .as("A handler that collects throws nothing to attach the remedy to, so it"
                            + " is logged, once, naming the table and the setting.")
                    .singleElement().asString().contains("TEST_TABLE")
                    .contains("setSortOnFilteredColumnsOnly(true)");
            assertThat(collectingHandler.getHints())
                    .as("The handler holds the remedy too, for the failure it creates for the"
                            + " collected differences.")
                    .singleElement().isInstanceOf(DatabaseUnitRuntimeException.class)
                    .extracting(Throwable::getMessage).asString()
                    .contains("setSortOnFilteredColumnsOnly(true)");
            assertThat(collectingHandler.createFailureForCollectedDifferences().getSuppressed())
                    .as("The failure for the collected differences carries the remedy.")
                    .containsExactlyElementsOf(collectingHandler.getHints());
        } finally
        {
            stopCapturingLogOf(DefaultPrepAndExpectedTestCase.class, appender);
        }
    }

    @Test
    void testVerifyData_collectingHandlerAndSameBoundInEveryRowOfALeadingId_logsAComparerColumnsLastHint()
            throws Exception
    {
        final ITable actualTable = makeLeadingIdActualTable();
        final ITable expectedTable = makeLeadingIdExpectedTable("1", "1");
        final Map<String, ValueComparer> comparers = new ColumnValueComparerMapBuilder()
                .add("ID", ValueComparers.isActualGreaterThanOrEqualToExpected).build();
        final DiffCollectingFailureHandler collectingHandler = new DiffCollectingFailureHandler();
        tc.setFailureHandler(collectingHandler);

        final ListAppender<ILoggingEvent> appender =
                startCapturingLogOf(DefaultPrepAndExpectedTestCase.class);
        try
        {
            tc.verifyData(expectedTable, actualTable, new String[0], new String[0], null,
                    comparers, false);

            assertThat(collectingHandler.getDiffList())
                    .as("The rows paired by the expected ids are collected, not thrown.")
                    .isNotEmpty();
            assertThat(appender.list).filteredOn(event -> event.getLevel() == Level.WARN)
                    .extracting(ILoggingEvent::getFormattedMessage)
                    .as("The hint that sorting the comparer columns last passes is logged, once.")
                    .singleElement().asString().contains("table 'ACCOUNT'")
                    .contains("comparers of ID can order")
                    .contains("isSortableByExpectedValue() returns false");
            assertThat(collectingHandler.getHints())
                    .as("The handler holds the hint too, for the failure it creates for the"
                            + " collected differences.")
                    .singleElement().isInstanceOf(DatabaseUnitRuntimeException.class)
                    .extracting(Throwable::getMessage).asString()
                    .contains("comparers of ID can order");
        } finally
        {
            stopCapturingLogOf(DefaultPrepAndExpectedTestCase.class, appender);
        }
    }

    @Test
    void testVerifyData_collectingHandlerAndAGenuineDifference_logsNoHint() throws Exception
    {
        final ITable actualTable = makeIdAndCol1Table(1, "Apple", 2, "Cherry");
        final ITable expectedTable = makeCol1Table("Apple", "Banana");
        final DiffCollectingFailureHandler collectingHandler = new DiffCollectingFailureHandler();
        tc.setFailureHandler(collectingHandler);

        final ListAppender<ILoggingEvent> appender =
                startCapturingLogOf(DefaultPrepAndExpectedTestCase.class);
        try
        {
            tc.verifyData(expectedTable, actualTable, new String[] {"ID"}, null, null, null,
                    false);

            assertThat(collectingHandler.getDiffList()).as("The difference is collected.")
                    .hasSize(1);
            assertThat(appender.list).filteredOn(event -> event.getLevel() == Level.WARN)
                    .as("The comparison does not pass sorted by the compared columns either, so"
                            + " no sort setting explains it and no hint is logged.")
                    .isEmpty();
            assertThat(collectingHandler.getHints())
                    .as("No hint is added to the handler either.").isEmpty();
        } finally
        {
            stopCapturingLogOf(DefaultPrepAndExpectedTestCase.class, appender);
        }
    }

    @Test
    void testVerifyData_patternComparerOnALeadingGeneratedIdAndIdsOutOfDataOrder_alignsTheRowsByTheOtherColumns()
            throws Exception
    {
        final ITable actualTable = makeLeadingIdActualTable();
        final ITable expectedTable = makeLeadingIdExpectedTable("[0-9]+", "[0-9]+");
        final Map<String, ValueComparer> comparers = new ColumnValueComparerMapBuilder()
                .add("ID", new RegularExpressionValueComparer()).build();

        assertThatCode(() -> tc.verifyData(expectedTable, actualTable, new String[0],
                new String[0], null, comparers, false))
                        .as("The expected rows hold the same pattern in the ID column, so the"
                                + " rows must be lined up by the columns whose values are exact,"
                                + " not by the generated ids.")
                        .doesNotThrowAnyException();
    }

    @Test
    void testVerifyData_patternComparerOnALeadingGeneratedIdWhenSortingOnFilteredColumnsOnly_alignsTheRowsByTheOtherColumns()
            throws Exception
    {
        final ITable actualTable = makeLeadingIdActualTable();
        final ITable expectedTable = makeLeadingIdExpectedTable("[0-9]+", "[0-9]+");
        final Map<String, ValueComparer> comparers = new ColumnValueComparerMapBuilder()
                .add("ID", new RegularExpressionValueComparer()).build();

        assertThatCode(() -> tc.verifyData(expectedTable, actualTable, new String[0],
                new String[0], null, comparers, true))
                        .as("Sorting on the filtered columns only keeps the column whose"
                                + " comparer cannot order the rows last in the sort key too.")
                        .doesNotThrowAnyException();
    }

    @Test
    void testVerifyData_differentPatternsInANumericIdColumn_sortsWithoutTypingThePatterns()
            throws Exception
    {
        final ITable actualTable = makeLeadingIdActualTable();
        final ITable expectedTable = makeLeadingIdExpectedTable("8[0-9]*", "7[0-9]*");
        final Map<String, ValueComparer> comparers = new ColumnValueComparerMapBuilder()
                .add("ID", new RegularExpressionValueComparer()).build();

        assertThatCode(() -> tc.verifyData(expectedTable, actualTable, new String[0],
                new String[0], null, comparers, false))
                        .as("Rows that differ in the other columns are ordered before the ID"
                                + " column is reached, so its patterns are never compared as"
                                + " numbers.")
                        .doesNotThrowAnyException();
    }

    @Test
    void testVerifyData_rowsTyingOnTheOtherColumnsWithDifferentPatternsInANumericId_throwsNamingTheTableAndTheColumn()
            throws Exception
    {
        final ITable actualTable = makeTiedNamesActualTable();
        final ITable expectedTable = makeTiedNamesExpectedTable("1|2", "[12]");
        final Map<String, ValueComparer> comparers = new ColumnValueComparerMapBuilder()
                .add("ID", new RegularExpressionValueComparer()).build();

        final Throwable thrown = catchThrowable(() -> tc.verifyData(expectedTable, actualTable,
                new String[0], new String[0], null, comparers, false));

        assertThat(thrown)
                .as("Expected rows that tie on NAME are ordered by their ID patterns, which a"
                        + " numeric column cannot compare, so the sort fails and says which table"
                        + " and column to look at, instead of with a bare TypeCastException.")
                .isInstanceOf(DatabaseUnitException.class)
                .isNotInstanceOf(TypeCastException.class)
                .hasMessageContaining("table ACCOUNT")
                .hasMessageContaining("cannot order them (ID)")
                .hasMessageContaining("Give the rows that tie the same value in those columns")
                .hasCauseInstanceOf(TypeCastException.class);
    }

    @Test
    void testVerifyData_rowsTyingOnTheOtherColumnsWithTheSamePatternInANumericId_passes()
            throws Exception
    {
        final ITable actualTable = makeTiedNamesActualTable();
        final ITable expectedTable = makeTiedNamesExpectedTable("[12]", "[12]");
        final Map<String, ValueComparer> comparers = new ColumnValueComparerMapBuilder()
                .add("ID", new RegularExpressionValueComparer()).build();

        assertThatCode(() -> tc.verifyData(expectedTable, actualTable, new String[0],
                new String[0], null, comparers, false))
                        .as("Equal patterns compare equal without being typed, so rows that tie"
                                + " on the other columns and hold the same pattern pass.")
                        .doesNotThrowAnyException();
    }

    @Test
    void testVerifyData_everyColumnHasAComparerAndThePatternsDiffer_throwsNamingTheTable()
            throws Exception
    {
        final DefaultTable actualTable = new DefaultTable("ACCOUNT",
                new Column[] {new Column("ID", DataType.BIGINT)});
        actualTable.addRow(new Object[] {1L});
        actualTable.addRow(new Object[] {2L});
        final DefaultTable expectedTable = new DefaultTable("ACCOUNT",
                new Column[] {new Column("ID", DataType.UNKNOWN)});
        expectedTable.addRow(new Object[] {"1|2"});
        expectedTable.addRow(new Object[] {"[12]"});
        final Map<String, ValueComparer> comparers = new ColumnValueComparerMapBuilder()
                .add("ID", new RegularExpressionValueComparer()).build();

        final Throwable thrown = catchThrowable(() -> tc.verifyData(expectedTable, actualTable,
                new String[0], new String[0], null, comparers, false));

        assertThat(thrown)
                .as("With no other column to order the rows, the patterns decide, and the sort"
                        + " fails with the message that names the table and the column.")
                .isInstanceOf(DatabaseUnitException.class)
                .hasMessageContaining("table ACCOUNT")
                .hasMessageContaining("cannot order them (ID)");
    }

    @Test
    void testVerifyData_unparseableValueInAColumnWithoutAComparer_throwsTheTypeCastExceptionAsBefore()
            throws Exception
    {
        final DefaultTable actualTable = new DefaultTable("ACCOUNT",
                new Column[] {new Column("ID", DataType.BIGINT),
                        new Column("QTY", DataType.BIGINT)});
        actualTable.addRow(new Object[] {1L, 5L});
        actualTable.addRow(new Object[] {2L, 6L});
        final DefaultTable expectedTable = new DefaultTable("ACCOUNT",
                new Column[] {new Column("ID", DataType.UNKNOWN),
                        new Column("QTY", DataType.UNKNOWN)});
        expectedTable.addRow(new Object[] {"[0-9]+", "abc"});
        expectedTable.addRow(new Object[] {"[0-9]+", "def"});
        final Map<String, ValueComparer> comparers = new ColumnValueComparerMapBuilder()
                .add("ID", new RegularExpressionValueComparer()).build();

        final Throwable thrown = catchThrowable(() -> tc.verifyData(expectedTable, actualTable,
                new String[0], new String[0], null, comparers, false));

        assertThat(thrown)
                .as("QTY has no comparer and holds text no number type can parse, so the failure"
                        + " is not the pattern column's and must not be blamed on it.")
                .isInstanceOf(TypeCastException.class);
    }

    @Test
    void testVerifyData_comparerOfAnotherColumnAndIdsOutOfDataOrder_stillSortsByTheLeadingColumn()
            throws Exception
    {
        final ITable actualTable = makeLeadingIdActualTable();
        final ITable expectedTable = makeLeadingIdExpectedTable("7", "8");
        final Map<String, ValueComparer> comparers = new ColumnValueComparerMapBuilder()
                .add("NAME", ValueComparers.isActualEqualToExpected).build();

        final Throwable thrown = catchThrowable(() -> tc.verifyData(expectedTable, actualTable,
                new String[0], new String[0], null, comparers, false));

        assertThat(thrown)
                .as("An equality comparer on NAME keeps NAME in its place, so both tables"
                        + " sort by ID: the actual rows are 7/b and 8/a, which are not the"
                        + " expected 7/a and 8/b.")
                .isInstanceOf(DbComparisonFailure.class);
    }

    @Test
    void testVerifyData_sameBoundInEveryRowOfALeadingGreaterThanOrEqualId_failsWithAComparerColumnsLastHint()
            throws Exception
    {
        final ITable actualTable = makeLeadingIdActualTable();
        final ITable expectedTable = makeLeadingIdExpectedTable("1", "1");
        final Map<String, ValueComparer> comparers = new ColumnValueComparerMapBuilder()
                .add("ID", ValueComparers.isActualGreaterThanOrEqualToExpected).build();

        final Throwable thrown = catchThrowable(() -> tc.verifyData(expectedTable, actualTable,
                new String[0], new String[0], null, comparers, false));

        assertThat(thrown)
                .as("Every expected row holds the bound 1, so the expected rows are ordered by"
                        + " NAME and the actual rows by their ids, which pairs a with b.")
                .isInstanceOf(DbComparisonFailure.class);
        assertThat(thrown.getSuppressed())
                .as("Sorted with ID last the comparison passes, so the failure says that the"
                        + " expected ids do not order the rows and how to fix it.")
                .singleElement().isInstanceOf(DatabaseUnitRuntimeException.class)
                .extracting(Throwable::getMessage).asString()
                .contains("table 'ACCOUNT'")
                .contains("comparers of ID can order")
                .contains("isSortableByExpectedValue() returns false")
                .contains("ValueComparers.unsortable()").contains("sortable = false");
    }

    @Test
    void testVerifyData_sameBoundInEveryRowOfALeadingIdWithAnUnsortableComparer_passes()
            throws Exception
    {
        final ITable actualTable = makeLeadingIdActualTable();
        final ITable expectedTable = makeLeadingIdExpectedTable("1", "1");
        final ValueComparer unsortableBound =
                ValueComparers.unsortable(ValueComparers.isActualGreaterThanOrEqualToExpected);
        final Map<String, ValueComparer> comparers =
                new ColumnValueComparerMapBuilder().add("ID", unsortableBound).build();

        final Throwable thrown = catchThrowable(() -> tc.verifyData(expectedTable, actualTable,
                new String[0], new String[0], null, comparers, false));

        assertThat(thrown)
                .as("Wrapped with ValueComparers.unsortable(), the ID column is sorted last, so"
                        + " the rows line up by NAME and every actual id meets the bound 1.")
                .isNull();
    }

    @Test
    void testVerifyData_sameBoundInEveryRowAndAGenuineDifference_failsWithoutAHint()
            throws Exception
    {
        final ITable actualTable = makeLeadingIdActualTable();
        final DefaultTable expectedTable = new DefaultTable("ACCOUNT",
                new Column[] {new Column("ID", DataType.UNKNOWN),
                        new Column("NAME", DataType.UNKNOWN)});
        expectedTable.addRow(new Object[] {"1", "a"});
        expectedTable.addRow(new Object[] {"1", "c"});
        final Map<String, ValueComparer> comparers = new ColumnValueComparerMapBuilder()
                .add("ID", ValueComparers.isActualGreaterThanOrEqualToExpected).build();

        final Throwable thrown = catchThrowable(() -> tc.verifyData(expectedTable, actualTable,
                new String[0], new String[0], null, comparers, false));

        assertThat(thrown).as("No actual row has the NAME c.")
                .isInstanceOf(DbComparisonFailure.class);
        assertThat(thrown.getSuppressed())
                .as("The comparison also fails with ID sorted last, so no sort explains it.")
                .isEmpty();
    }

    @Test
    void testVerifyData_patternComparerFailing_failsWithoutAComparerColumnsLastHint()
            throws Exception
    {
        final ITable actualTable = makeLeadingIdActualTable();
        final ITable expectedTable = makeLeadingIdExpectedTable("9", "9");
        final Map<String, ValueComparer> comparers = new ColumnValueComparerMapBuilder()
                .add("ID", new RegularExpressionValueComparer()).build();

        final Throwable thrown = catchThrowable(() -> tc.verifyData(expectedTable, actualTable,
                new String[0], new String[0], null, comparers, false));

        assertThat(thrown).as("No actual id matches the pattern 9.")
                .isInstanceOf(DbComparisonFailure.class);
        assertThat(thrown.getSuppressed())
                .as("The pattern column is already sorted last, so there is nothing to hint.")
                .isEmpty();
    }

    @Test
    void testVerifyData_greaterThanOrEqualComparerOnALeadingIdAndAnExcludedColumnOutOfIdOrder_sortsByTheIds()
            throws Exception
    {
        final ITable actualTable = makeLeadingIdNoteAndNameActualTable();
        final DefaultTable expectedTable = new DefaultTable("ACCOUNT",
                new Column[] {new Column("ID", DataType.UNKNOWN),
                        new Column("NAME", DataType.UNKNOWN)});
        expectedTable.addRow(new Object[] {"7", "b"});
        expectedTable.addRow(new Object[] {"8", "a"});
        final Map<String, ValueComparer> comparers = new ColumnValueComparerMapBuilder()
                .add("ID", ValueComparers.isActualGreaterThanOrEqualToExpected).build();

        assertThatCode(() -> tc.verifyData(expectedTable, actualTable,
                new String[] {"NOTE"}, new String[0], null, comparers, false))
                        .as("The expected ids are in the order of the actual ids, so ID keeps"
                                + " its place first in the sort and lines each row up with its"
                                + " counterpart; sorted last, the rows would be ordered by NOTE"
                                + " on the actual side and by NAME on the expected side.")
                        .doesNotThrowAnyException();
    }

    @Test
    void testVerifyData_comparerKeyedInAnotherCaseThanItsColumn_comparesTheColumnWithIt()
            throws Exception
    {
        final ITable actualTable = makeLeadingIdActualTable();
        final ITable expectedTable = makeLeadingIdExpectedTable("[0-9]+", "[0-9]+");
        final Map<String, ValueComparer> comparers = new ColumnValueComparerMapBuilder()
                .add("id", new RegularExpressionValueComparer()).build();

        assertThatCode(() -> tc.verifyData(expectedTable, actualTable, new String[0],
                new String[0], null, comparers, false))
                        .as("A comparer keyed id must compare the ID column, as the column names"
                                + " of the exclude and include filters match without regard"
                                + " to case.")
                        .doesNotThrowAnyException();
    }

    @Test
    void testVerifyData_comparersKeyedByNamesDifferingOnlyInCase_throwsIllegalArgumentException()
            throws Exception
    {
        final ITable actualTable = makeLeadingIdActualTable();
        final ITable expectedTable = makeLeadingIdExpectedTable("[0-9]+", "[0-9]+");
        final Map<String, ValueComparer> comparers = new ColumnValueComparerMapBuilder()
                .add("ID", new RegularExpressionValueComparer())
                .add("id", ValueComparers.isActualEqualToExpected).build();

        assertThatThrownBy(() -> tc.verifyData(expectedTable, actualTable, new String[0],
                new String[0], null, comparers, false))
                        .as("Two comparers keyed by names that differ only in case name one"
                                + " column, so they must be rejected instead of one silently"
                                + " winning.")
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessageContaining("'ID'")
                        .hasMessageContaining("'id'");
    }

    @Test
    void testVerifyData_defaultSortExpectedOmitsAColumnAndComparisonPasses_throwsNothing()
            throws Exception
    {
        final ITable actualTable = makeIdAndCol1Table(1, "Apple", 2, "Banana");
        final ITable expectedTable = makeCol1Table("Apple", "Banana");

        assertThatCode(() -> tc.verifyData(expectedTable, actualTable, new String[] {"ID"}, null,
                null, null, false))
                        .as("A comparison that passes has nothing to hint at, even when the two"
                                + " sides sort by different columns.")
                        .doesNotThrowAnyException();
    }

    @Test
    void testVerifyData_sortOnFilteredColumnsOnlyAndComparisonFails_failureCarriesNoHint()
            throws Exception
    {
        final ITable actualTable = makeIdAndCol1Table(1, "Apple", 2, "Banana");
        final ITable expectedTable = makeCol1Table("Apple", "Cherry");

        final Throwable thrown = catchThrowable(() -> tc.verifyData(expectedTable, actualTable,
                new String[] {"ID"}, null, null, null, true));

        assertThat(thrown).as("The genuine mismatch must fail the comparison.")
                .isInstanceOf(DbComparisonFailure.class);
        assertThat(thrown.getSuppressed())
                .as("Both sides already sort by the compared columns only, so the remedy is"
                        + " already in use.")
                .isEmpty();
    }

    @Test
    void testVerifyData_defaultSortExpectedHasEveryColumnAndComparisonFails_failureCarriesNoHint()
            throws Exception
    {
        final ITable actualTable = makeIdAndCol1Table(1, "Apple", 2, "Banana");
        final ITable expectedTable = makeIdAndCol1Table(1, "Apple", 2, "Cherry");

        final Throwable thrown = catchThrowable(() -> tc.verifyData(expectedTable, actualTable,
                null, null, null, null, false));

        assertThat(thrown).as("The genuine mismatch must fail the comparison.")
                .isInstanceOf(DbComparisonFailure.class);
        assertThat(thrown.getSuppressed())
                .as("Both sides sort by the same columns, so row order is not the suspect.")
                .isEmpty();
    }

    @Test
    void testVerifyData_defaultSortAndTheOmittedColumnIsNotExcluded_columnCountFailureCarriesNoHint()
            throws Exception
    {
        final ITable actualTable = makeIdAndCol1Table(2, "Apple", 1, "Banana");
        final ITable expectedTable = makeCol1Table("Apple", "Banana");

        final ListAppender<ILoggingEvent> appender = startCapturingLogOf(DbUnitAssertBase.class);
        try
        {
            final Throwable thrown = catchThrowable(() -> tc.verifyData(expectedTable,
                    actualTable, null, null, null, null, false));

            assertThat(thrown).as("The omitted column that is not excluded must fail.")
                    .isInstanceOf(DbComparisonFailure.class).hasMessageContaining("column count");
            assertThat(thrown.getSuppressed())
                    .as("Sorting by the compared columns cannot make different columns match.")
                    .isEmpty();
            assertThat(appender.list).filteredOn(event -> event.getLevel() == Level.ERROR)
                    .as("Only the comparison itself logs the column mismatch, not a second"
                            + " comparison that tries the remedy.")
                    .hasSize(1);
        } finally
        {
            stopCapturingLogOf(DbUnitAssertBase.class, appender);
        }
    }

    @Test
    void testVerifyData_defaultSortAndTheRowCountsDiffer_rowCountFailureCarriesNoHint()
            throws Exception
    {
        final DefaultTable actualTable = makeIdAndCol1Table(1, "Apple", 2, "Banana");
        actualTable.addRow(new Object[] {3, "Cherry"});
        final ITable expectedTable = makeCol1Table("Apple", "Banana");

        final ListAppender<ILoggingEvent> appender = startCapturingLogOf(DbUnitAssertBase.class);
        try
        {
            final Throwable thrown = catchThrowable(() -> tc.verifyData(expectedTable,
                    actualTable, new String[] {"ID"}, null, null, null, false));

            assertThat(thrown).as("The extra actual row must fail the comparison.")
                    .isInstanceOf(DbComparisonFailure.class).hasMessageContaining("row count");
            assertThat(thrown.getSuppressed())
                    .as("Sorting by the compared columns cannot make different row counts match.")
                    .isEmpty();
            assertThat(appender.list).filteredOn(event -> event.getLevel() == Level.ERROR)
                    .as("Only the comparison itself logs the row count mismatch, not a second"
                            + " comparison that tries the remedy.")
                    .hasSize(1);
        } finally
        {
            stopCapturingLogOf(DbUnitAssertBase.class, appender);
        }
    }

    @Test
    void testVerifyData_defaultSortExpectedOmitsAColumnAndTheDataDiffers_failureCarriesNoHint()
            throws Exception
    {
        final ITable actualTable = makeIdAndCol1Table(1, "Apple", 2, "Banana");
        final ITable expectedTable = makeCol1Table("Apple", "Cherry");

        final ListAppender<ILoggingEvent> appender =
                startCapturingLogOf(DefaultPrepAndExpectedTestCase.class);
        try
        {
            final Throwable thrown = catchThrowable(() -> tc.verifyData(expectedTable,
                    actualTable, new String[] {"ID"}, null, null, null, false));

            assertThat(thrown).as("The genuine mismatch must fail the comparison.")
                    .isInstanceOf(DbComparisonFailure.class);
            assertThat(thrown.getSuppressed())
                    .as("The comparison still fails when sorted by only the compared columns, so"
                            + " the remedy would not help.")
                    .isEmpty();
            assertThat(appender.list).filteredOn(event -> event.getLevel() == Level.WARN)
                    .as("The remedy would not help, so it is not logged either.").isEmpty();
        } finally
        {
            stopCapturingLogOf(DefaultPrepAndExpectedTestCase.class, appender);
        }
    }

    @Test
    void testVerifyData_defaultValueComparerMakesTheFilteredSortPass_failureCarriesTheHint()
            throws Exception
    {
        final ITable actualTable = makeIdAndCol1Table(2, "APPLE", 1, "BANANA");
        final ITable expectedTable = makeCol1Table("apple", "banana");

        final Throwable thrown = catchThrowable(() -> tc.verifyData(expectedTable, actualTable,
                new String[] {"ID"}, null, IGNORING_CASE, null, false));

        assertThat(thrown).as("The misaligned rows must fail the comparison.")
                .isInstanceOf(DbComparisonFailure.class);
        assertThat(thrown.getSuppressed())
                .as("The values differ in case, so the sorted-by-compared-columns check passes"
                        + " only when it uses the same default value comparer.")
                .hasSize(1);
    }

    @Test
    void testVerifyData_columnValueComparerMakesTheFilteredSortPass_failureCarriesTheHint()
            throws Exception
    {
        final ITable actualTable = makeIdAndCol1Table(2, "APPLE", 1, "BANANA");
        final ITable expectedTable = makeCol1Table("apple", "banana");
        final Map<String, ValueComparer> columnValueComparers =
                Collections.singletonMap("COL1", IGNORING_CASE);

        final Throwable thrown = catchThrowable(() -> tc.verifyData(expectedTable, actualTable,
                new String[] {"ID"}, null, null, columnValueComparers, false));

        assertThat(thrown).as("The misaligned rows must fail the comparison.")
                .isInstanceOf(DbComparisonFailure.class);
        assertThat(thrown.getSuppressed())
                .as("The values differ in case, so the sorted-by-compared-columns check passes"
                        + " only when it uses the same column value comparers.")
                .hasSize(1);
    }

    @Test
    void testVerifyData_theCheckOfTheFilteredSortThrows_theOriginalFailureIsThrownWithoutHint()
            throws Exception
    {
        final ITable actualTable = makeIdAndCol1Table(2, "Apple", 1, "Banana");
        final ITable expectedTable = makeCol1Table("Apple", "Banana");
        final AtomicInteger comparisons = new AtomicInteger();
        final ValueComparer failsOnceThenThrows = (expected, actual, rowNum, columnName, dataType,
                expectedValue, actualValue) -> {
            if (comparisons.incrementAndGet() == 1)
            {
                return "differs";
            }
            throw new IllegalStateException("The check of the remedy fails.");
        };

        final Throwable thrown = catchThrowable(() -> tc.verifyData(expectedTable, actualTable,
                new String[] {"ID"}, null, failsOnceThenThrows, null, false));

        assertThat(thrown)
                .as("The check of the remedy must never replace the failure it explains.")
                .isInstanceOf(DbComparisonFailure.class);
        assertThat(thrown.getSuppressed()).as("A check that failed has no remedy to hint at.")
                .isEmpty();
    }

    @Test
    void testVerifyData_withSortOnFilteredColumnsOnlyTrue_generatedIdOutOfDataOrder_passesWhenEqual()
            throws Exception
    {
        final Column[] actualColumns = {new Column("ID", DataType.INTEGER),
                new Column("COL1", DataType.VARCHAR)};
        final DefaultTable actualTable =
                new DefaultTable("TEST_TABLE", actualColumns);
        actualTable.addRow(new Object[] {2, "Apple"});
        actualTable.addRow(new Object[] {1, "Banana"});

        final Column[] expectedColumns = {new Column("COL1", DataType.VARCHAR)};
        final DefaultTable expectedTable =
                new DefaultTable("TEST_TABLE", expectedColumns);
        expectedTable.addRow(new Object[] {"Apple"});
        expectedTable.addRow(new Object[] {"Banana"});

        final String[] excludeColumns = {"ID"};

        assertThatCode(() -> tc.verifyData(expectedTable, actualTable,
                excludeColumns, null, null, null, true))
                        .as("sortOnFilteredColumnsOnly=true must sort both"
                                + " tables by only COL1, ignoring the excluded"
                                + " ID column, so same-data rows line up"
                                + " regardless of ID order.")
                        .doesNotThrowAnyException();
    }

    @Test
    void testVerifyData_withSortOnFilteredColumnsOnlyTrueAndWildcardExclude_sortsWithoutTheMatchedColumn()
            throws Exception
    {
        final Column[] actualColumns = {new Column("GEN_ID", DataType.INTEGER),
                new Column("COL1", DataType.VARCHAR)};
        final DefaultTable actualTable = new DefaultTable("TEST_TABLE", actualColumns);
        actualTable.addRow(new Object[] {2, "Apple"});
        actualTable.addRow(new Object[] {1, "Banana"});

        final Column[] expectedColumns = {new Column("COL1", DataType.VARCHAR)};
        final DefaultTable expectedTable = new DefaultTable("TEST_TABLE", expectedColumns);
        expectedTable.addRow(new Object[] {"Apple"});
        expectedTable.addRow(new Object[] {"Banana"});

        final String[] excludeColumns = {"gen_*"};

        assertThatCode(() -> tc.verifyData(expectedTable, actualTable, excludeColumns, null, null,
                null, true))
                        .as("The sort key must drop a column the exclude pattern matches, with"
                                + " the same wildcard and case-insensitive matching as the"
                                + " comparison, so same-data rows line up.")
                        .doesNotThrowAnyException();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void testVerifyData_typedExpectedColumnsInDifferentOrder_passesWhenEqual(
            final boolean sortOnFilteredColumnsOnly) throws Exception
    {
        final Column[] actualColumns = {new Column("ID", DataType.INTEGER),
                new Column("NAME", DataType.VARCHAR)};
        final DefaultTable actualTable = new DefaultTable("TEST_TABLE", actualColumns);
        actualTable.addRow(new Object[] {1, "b"});
        actualTable.addRow(new Object[] {2, "a"});

        final Column[] expectedColumns = {new Column("NAME", DataType.VARCHAR),
                new Column("ID", DataType.INTEGER)};
        final DefaultTable expectedTable = new DefaultTable("TEST_TABLE", expectedColumns);
        expectedTable.addRow(new Object[] {"b", 1});
        expectedTable.addRow(new Object[] {"a", 2});

        assertThatCode(() -> tc.verifyData(expectedTable, actualTable, null, null, null, null,
                sortOnFilteredColumnsOnly))
                        .as("Typed expected columns declared in another order than the database's"
                                + " must sort in the database's order, the same as the actual"
                                + " table, so the same rows line up.")
                        .doesNotThrowAnyException();
    }

    @Test
    void testVerifyData_typedIntegerColumnWithTwoAndTen_sortsNumericallyOnBothSides()
            throws Exception
    {
        final Column[] columns = {new Column("ID", DataType.INTEGER)};
        final DefaultTable actualTable = new DefaultTable("TEST_TABLE", columns);
        actualTable.addRow(new Object[] {10});
        actualTable.addRow(new Object[] {2});

        final DefaultTable expectedTable = new DefaultTable("TEST_TABLE", columns);
        expectedTable.addRow(new Object[] {2});
        expectedTable.addRow(new Object[] {10});

        assertThatCode(() -> tc.verifyData(expectedTable, actualTable, null, null, null, null,
                false))
                        .as("Integer values must sort numerically, so 2 sorts before 10 on both"
                                + " sides, not as text.")
                        .doesNotThrowAnyException();
    }

    @Test
    void testVerifyData_mismatchWithWildcardExclude_failureMessageOmitsTheExcludedColumn()
            throws Exception
    {
        final ITable expectedTable = makeAdditionalInfoTable("expectedName", "expectedCreated");
        final ITable actualTable = makeAdditionalInfoTable("actualName", "actualCreated");

        final Throwable thrown = catchThrowable(() -> tc.verifyData(expectedTable, actualTable,
                new String[] {"CREATED_*"}, null, null, null, false));

        assertThat(thrown).as("The NAME mismatch must fail the verification.")
                .isInstanceOf(DbComparisonFailure.class);
        assertThat(thrown.getMessage())
                .as("A column the exclude pattern matches is not compared, so its values must not"
                        + " be listed as additional row info.")
                .doesNotContain("CREATED_AT");
    }

    @Test
    void testVerifyData_mismatchWithIncludeAndExcludeColumns_failureMessageListsTheOtherColumnsWithoutNoise()
            throws Exception
    {
        final ITable expectedTable = makeAdditionalInfoTable("expectedName", "expectedCreated");
        final ITable actualTable = makeAdditionalInfoTable("actualName", "actualCreated");

        final Throwable thrown = catchThrowable(() -> tc.verifyData(expectedTable, actualTable,
                new String[] {"CODE"}, new String[] {"ID", "NAME", "CODE"}, null, null, false));

        assertThat(thrown).as("The NAME mismatch must fail the verification.")
                .isInstanceOf(DbComparisonFailure.class);
        assertThat(thrown.getMessage())
                .as("CREATED_AT, which only the include filter drops, must be found and listed with"
                        + " its values even though an exclude filter is also set, and the excluded"
                        + " CODE must not be listed.")
                .contains("('CREATED_AT': expected=<expectedCreated>, actual=<actualCreated>)")
                .doesNotContain("'CODE'").doesNotContain("!!!!!");
    }

    @Test
    void testVerifyData_mismatchWithIncludeColumns_failureMessageAlsoListsTheNotIncludedColumns()
            throws Exception
    {
        final ITable expectedTable = makeAdditionalInfoTable("expectedName", "expectedCreated");
        final ITable actualTable = makeAdditionalInfoTable("actualName", "actualCreated");

        final Throwable thrown = catchThrowable(() -> tc.verifyData(expectedTable, actualTable,
                null, new String[] {"ID", "NAME"}, null, null, false));

        assertThat(thrown).as("The NAME mismatch must fail the verification.")
                .isInstanceOf(DbComparisonFailure.class);
        assertThat(thrown.getMessage())
                .as("A column the include filter drops is not compared, but its values still help"
                        + " to identify the mismatching row, so they are listed as additional row"
                        + " info.")
                .contains("('CREATED_AT': expected=<expectedCreated>, actual=<actualCreated>)")
                .contains("('CODE': expected=<c>, actual=<c>)").doesNotContain("!!!!!");
    }

    @Test
    void testVerifyData_actualTableHasOnlyTheComparedColumns_failureMessageListsOnlyColumnsBothTablesHave()
            throws Exception
    {
        final ITable expectedTable = makeAdditionalInfoTable("expectedName", "expectedCreated");
        final Column[] comparedColumns = {new Column("ID", DataType.VARCHAR),
                new Column("NAME", DataType.VARCHAR)};
        final DefaultTable actualTable = new DefaultTable("TEST_TABLE", comparedColumns);
        actualTable.addRow(new Object[] {"1", "actualName"});

        final Throwable thrown = catchThrowable(() -> tc.verifyData(expectedTable, actualTable,
                null, new String[] {"ID", "NAME"}, null, null, true));

        assertThat(thrown).as("The NAME mismatch must fail the verification.")
                .isInstanceOf(DbComparisonFailure.class);
        assertThat(thrown.getMessage())
                .as("The actual table was loaded without the columns the include filter drops, so"
                        + " they cannot be listed, and trying to would add a not found message.")
                .contains("('ID': expected=<1>, actual=<1>)")
                .contains("('NAME': expected=<expectedName>, actual=<actualName>)")
                .doesNotContain("CREATED_AT").doesNotContain("'CODE'").doesNotContain("!!!!!");
    }

    @Test
    void testMakeAdditionalColumnInfo_lowerCaseExclude_removesUpperCaseColumn() throws Exception
    {
        final Column createdAt = new Column("CREATED_AT", DataType.VARCHAR);
        final Column name = new Column("NAME", DataType.VARCHAR);

        final Column[] additionalColumnInfo =
                tc.makeAdditionalColumnInfo(new String[] {"created_at"},
                        new Column[] {name, createdAt});

        assertThat(additionalColumnInfo)
                .as("An exclude pattern matches without regard to case, as the column filters"
                        + " do.")
                .containsExactly(name);
    }

    @Test
    void testApplyColumnFilters_withExcludeAndInclude_filtersWithOneWrapperOverTheUnfilteredTable()
            throws DataSetException
    {
        final Column[] columns = {new Column("COL1", DataType.VARCHAR),
                new Column("COL2", DataType.VARCHAR), new Column("COL3", DataType.VARCHAR)};
        final ITable table = new DefaultTable("test_table", columns);

        final ITable filtered = tc.applyColumnFilters(table, new String[] {"COL1"},
                new String[] {"COL1", "COL2"});

        assertThat(filtered).as("Filtering must wrap the table.")
                .isInstanceOf(ColumnFilterTable.class);
        assertThat(((ColumnFilterTable) filtered).getOriginalMetaData().getColumns())
                .as("The wrapper must sit directly on the unfiltered table, as a failure message"
                        + " finds a column a wrapper drops only one wrapper deep.")
                .isEqualTo(columns);
        assertThat(filtered.getTableMetaData().getColumns())
                .as("Both filters must apply: COL1 is excluded and COL3 is not included.")
                .containsExactly(new Column("COL2", DataType.VARCHAR));
    }

    @Test
    void testVerifyData_withSortOnFilteredColumnsOnlyTrueAndAllColumnsExcluded_doesNotThrow()
            throws Exception
    {
        final Column[] columns = {new Column("COL1", DataType.VARCHAR)};

        final DefaultTable expectedTable =
                new DefaultTable("TEST_TABLE", columns);
        expectedTable.addRow(new Object[] {"expected-only"});

        final DefaultTable actualTable = new DefaultTable("TEST_TABLE", columns);
        actualTable.addRow(new Object[] {"actual-only"});

        final String[] excludeColumns = {"COL1"};

        // Excluding every column leaves filterColumns() with nothing to
        // sort by; confirm SortedTable tolerates a zero-length sort-column
        // list (a no-op, stable sort) instead of throwing.
        assertThatCode(() -> tc.verifyData(expectedTable, actualTable,
                excludeColumns, null, null, null, true))
                        .as("Excluding every column must not throw even"
                                + " though it leaves no columns to sort by.")
                        .doesNotThrowAnyException();
    }

    @Test
    @TurkishDefaultLocale
    void testVerifyData_withTurkishDefaultLocale_matchesAsciiIColumns()
            throws Exception
    {
        final Column[] actualColumns = {new Column("ID", DataType.VARCHAR)};
        final DefaultTable actualTable =
                new DefaultTable("TEST_TABLE", actualColumns);
        actualTable.addRow(new Object[] {"1"});

        // expected column is DataType.UNKNOWN, as expected files normally
        // are, so verifyData() must merge in the actual column via
        // case-insensitive name matching; a Turkish default locale's
        // dotless-i breaks that match ("ID".toLowerCase() becomes "ıd")
        // unless the match pins Locale.ENGLISH
        final Column[] expectedColumns =
                {new Column("id", DataType.UNKNOWN)};
        final DefaultTable expectedTable =
                new DefaultTable("TEST_TABLE", expectedColumns);
        expectedTable.addRow(new Object[] {"1"});

        assertThatCode(() -> tc.verifyData(expectedTable, actualTable,
                null, null, null, null))
                        .as("Column matching must use Locale.ENGLISH so a"
                                + " Turkish default locale does not break"
                                + " case-insensitive column matching.")
                        .doesNotThrowAnyException();
    }

    @Test
    void testGetFailureHandler_withDefaultConfiguration_returnsNull()
    {
        assertThat(tc.getFailureHandler())
                .as("Default must be null so verifyData() keeps using"
                        + " Assertion's own default FailureHandler, matching"
                        + " pre-existing behavior for callers who have not"
                        + " configured a custom FailureHandler.")
                .isNull();
    }

    @Test
    void testVerifyData_withMismatchAndNoFailureHandlerConfigured_throwsError()
            throws Exception
    {
        final Column[] columns = {new Column("COL1", DataType.VARCHAR)};

        final DefaultTable expectedTable =
                new DefaultTable("TEST_TABLE", columns);
        expectedTable.addRow(new Object[] {"expected"});

        final DefaultTable actualTable =
                new DefaultTable("TEST_TABLE", columns);
        actualTable.addRow(new Object[] {"actual"});

        final Throwable thrown = catchThrowable(() -> tc.verifyData(
                expectedTable, actualTable, null, null, null, null));

        assertThat(thrown)
                .as("Without a configured FailureHandler, verifyData() must"
                        + " keep failing fast on the first mismatch, matching"
                        + " pre-existing behavior.")
                .isInstanceOf(DbComparisonFailure.class);
    }

    @Test
    void testVerifyData_withMismatchAndDiffCollectingFailureHandlerConfigured_collectsDifferenceInsteadOfThrowing()
            throws Exception
    {
        final Column[] columns = {new Column("COL1", DataType.VARCHAR)};

        final DefaultTable expectedTable =
                new DefaultTable("TEST_TABLE", columns);
        expectedTable.addRow(new Object[] {"expected"});

        final DefaultTable actualTable =
                new DefaultTable("TEST_TABLE", columns);
        actualTable.addRow(new Object[] {"actual"});

        final DiffCollectingFailureHandler diffCollectingFailureHandler =
                new DiffCollectingFailureHandler();
        tc.setFailureHandler(diffCollectingFailureHandler);

        assertThatCode(() -> tc.verifyData(expectedTable, actualTable, null,
                null, null, null))
                        .as("A configured FailureHandler that collects"
                                + " differences instead of throwing must be"
                                + " used instead of the default fail-fast"
                                + " handler.")
                        .doesNotThrowAnyException();

        assertThat(diffCollectingFailureHandler.getDiffList())
                .as("The mismatch must be recorded by the configured"
                        + " DiffCollectingFailureHandler.")
                .hasSize(1);
    }

    @Test
    void testCleanupData_withDeleteAllTearDownOperation_executesTearDownOperation()
            throws Exception
    {
        databaseTester.setTearDownOperation(DatabaseOperation.DELETE_ALL);

        tc.cleanupData();

        final MockDatabaseConnection connection =
                (MockDatabaseConnection) databaseTester.getConnection();
        // configureTest() was not called, so cleanupData() falls back to its
        // own case-sensitivity feature lookup; that connection is left open
        // for the DELETE_ALL tear down operation to reuse instead of
        // reacquiring a second one, so cleanupData()'s final close is the
        // only close for the whole call (#800, #825)
        connection.setExpectedCloseCalls(1);
        connection.verify();
    }

    @Test
    void testCleanupData_testCaseListenerIsNoOp_leavesTheSharedConnectionOpen() throws Exception
    {
        // A NO_OP operation listener is the established signal that the connection is managed
        // elsewhere and must not be closed - honored now on this path too, not only by the
        // annotation runtime.
        final DefaultPrepAndExpectedTestCase noOpListenerTc =
                new DefaultPrepAndExpectedTestCase(dataFileLoader, databaseTester)
                {
                    @Override
                    protected IOperationListener getOperationListener()
                    {
                        return IOperationListener.NO_OP_OPERATION_LISTENER;
                    }
                };

        noOpListenerTc.cleanupData();

        final MockDatabaseConnection connection =
                (MockDatabaseConnection) databaseTester.getConnection();
        connection.setExpectedCloseCalls(0);
        connection.verify();
    }

    @Test
    void testCleanupData_databaseTesterListenerIsNoOp_leavesTheSharedConnectionOpen()
            throws Exception
    {
        // The tester, not the test case, is what a caller configures with the NO_OP listener to
        // say its connection is managed elsewhere; the test case must honor that signal too.
        databaseTester.setOperationListener(IOperationListener.NO_OP_OPERATION_LISTENER);

        tc.cleanupData();

        final MockDatabaseConnection connection =
                (MockDatabaseConnection) databaseTester.getConnection();
        connection.setExpectedCloseCalls(0);
        connection.verify();
    }

    @Test
    void testCleanupData_databaseTesterListenerIsDefault_closesTheSharedConnection()
            throws Exception
    {
        databaseTester.setOperationListener(new DefaultOperationListener());

        tc.cleanupData();

        final MockDatabaseConnection connection =
                (MockDatabaseConnection) databaseTester.getConnection();
        connection.setExpectedCloseCalls(1);
        connection.verify();
    }

    @Test
    void testCleanupData_withUserDefinedOperationListener_invokesConnectionRetrievedButNotTearDownFinished()
            throws Exception
    {
        // executeOperation() only calls the listener when the tear down
        // operation is not NONE (the untouched default)
        databaseTester.setTearDownOperation(DatabaseOperation.DELETE_ALL);
        final IOperationListener mockOperationListener =
                Mockito.mock(IOperationListener.class);
        final DefaultPrepAndExpectedTestCase listenerTc =
                new DefaultPrepAndExpectedTestCase(dataFileLoader,
                        databaseTester)
                {
                    @Override
                    protected IOperationListener getOperationListener()
                    {
                        return mockOperationListener;
                    }
                };

        listenerTc.cleanupData();

        Mockito.verify(mockOperationListener)
                .connectionRetrieved(Mockito.any(IDatabaseConnection.class));
        Mockito.verify(mockOperationListener, Mockito.never())
                .operationTearDownFinished(
                        Mockito.any(IDatabaseConnection.class));

        final MockDatabaseConnection connection =
                (MockDatabaseConnection) databaseTester.getConnection();
        // cleanupData() itself closes the shared connection exactly once
        // (closeReusableConnection()); operationTearDownFinished() must stay
        // suppressed so a configured listener cannot also close it (#801)
        connection.setExpectedCloseCalls(1);
        connection.verify();
    }

    @Test
    void testTearDown_withRecordingTearDownOperation_runsTearDownOperationOnce() throws Exception
    {
        final RecordingDatabaseOperation tearDownOperation = new RecordingDatabaseOperation();
        databaseTester.setTearDownOperation(tearDownOperation);
        tc.setPrepDs(new DefaultDataSet(new DefaultTable("PREP_ONLY_TABLE")));
        tc.setExpectedDs(new DefaultDataSet(new DefaultTable("EXPECTED_ONLY_TABLE")));

        tc.tearDown();

        assertThat(tearDownOperation.getExecutedTableNames())
                .as("The legacy tearDown() must clean up the prep and expected tables once,"
                        + " through cleanupData(), not again through the inherited"
                        + " DatabaseTestCase.tearDown().")
                .containsExactly(Arrays.asList("PREP_ONLY_TABLE", "EXPECTED_ONLY_TABLE"));
    }

    @Test
    void testTearDown_databaseTesterListenerIsNoOpAndDataSetSet_leavesBothUnchanged()
            throws Exception
    {
        final IDataSet testersDataSet = new DefaultDataSet();
        databaseTester.setDataSet(testersDataSet);
        databaseTester.setOperationListener(IOperationListener.NO_OP_OPERATION_LISTENER);
        tc.configureTest(new VerifyTableDefinition[] {}, new String[] {}, new String[] {});

        tc.tearDown();

        assertThat(databaseTester.getOperationListener())
                .as("The caller's no-op listener says the connection is managed elsewhere, so"
                        + " tearDown() must not replace it with the default closing listener.")
                .isSameAs(IOperationListener.NO_OP_OPERATION_LISTENER);
        assertThat(((AbstractDatabaseTester) databaseTester).getDataSet())
                .as("tearDown() must not overwrite the dataset of the tester the caller handed in.")
                .isSameAs(testersDataSet);
        final MockDatabaseConnection connection =
                (MockDatabaseConnection) databaseTester.getConnection();
        connection.setExpectedCloseCalls(0);
        connection.verify();
    }

    @Test
    void testTearDownWithThrowable_testFailureInFlight_cleansPrepAndExpectedTablesOnce()
            throws Exception
    {
        final RecordingDatabaseOperation tearDownOperation = new RecordingDatabaseOperation();
        databaseTester.setTearDownOperation(tearDownOperation);
        tc.setPrepDs(new DefaultDataSet(new DefaultTable("PREP_ONLY_TABLE")));
        tc.setExpectedDs(new DefaultDataSet(new DefaultTable("EXPECTED_ONLY_TABLE")));
        final AssertionError testFailure = new AssertionError("The test failed.");

        final Throwable thrown = catchThrowable(() -> tc.tearDown(testFailure));

        assertThat(thrown).as("The test failure in flight must be the one thrown.")
                .isSameAs(testFailure);
        assertThat(tearDownOperation.getExecutedTableNames())
                .as("tearDown(Throwable) must clean the prep and expected tables once, through"
                        + " cleanupData(), not only the prep tables through the inherited"
                        + " DatabaseTestCase.tearDown(Throwable).")
                .containsExactly(Arrays.asList("PREP_ONLY_TABLE", "EXPECTED_ONLY_TABLE"));
    }

    @Test
    void testTearDownWithThrowable_cleanupFails_throwsTestFailureWithCleanupSuppressed()
            throws Exception
    {
        databaseTester.setTearDownOperation(new FailingDatabaseOperation());
        final AssertionError testFailure = new AssertionError("The test failed.");

        final Throwable thrown = catchThrowable(() -> tc.tearDown(testFailure));

        assertThat(thrown).as("A clean up failure must not replace the test failure in flight.")
                .isSameAs(testFailure);
        assertThat(thrown.getSuppressed())
                .as("The clean up failure must ride along as suppressed.")
                .singleElement().isInstanceOf(DatabaseUnitException.class);
    }

    @Test
    void testTearDownWithThrowable_cleanupFailsWithTheTestFailureItself_throwsItUnchanged()
            throws Exception
    {
        final DatabaseUnitException failure =
                new DatabaseUnitException("The test and its clean up failed the same way.");
        databaseTester.setTearDownOperation(new FailingDatabaseOperation(failure));

        final Throwable thrown = catchThrowable(() -> tc.tearDown(failure));

        assertThat(thrown)
                .as("A throwable cannot suppress itself, so it must be thrown unchanged rather"
                        + " than as the IllegalArgumentException that attempt raises.")
                .isSameAs(failure);
        assertThat(thrown.getSuppressed()).as("Nothing may be attached to itself.").isEmpty();
    }

    @Test
    void testSetUp_withPrepDataSet_runsSetUpOperationOnTheSharedConnection() throws Exception
    {
        final RecordingDatabaseOperation setUpOperation = new RecordingDatabaseOperation();
        databaseTester.setSetUpOperation(setUpOperation);
        tc.setPrepDs(new DefaultDataSet(new DefaultTable("PREP_ONLY_TABLE")));

        tc.setUp();
        tc.cleanupData();

        assertThat(setUpOperation.getExecutedTableNames())
                .as("setUp() must run the set up operation once over the prep tables.")
                .containsExactly(Arrays.asList("PREP_ONLY_TABLE"));
        final MockDatabaseConnection connection =
                (MockDatabaseConnection) databaseTester.getConnection();
        // setUp() leaves the shared connection open for the rest of the lifecycle, so the one
        // close in the whole sequence is cleanupData()'s
        connection.setExpectedCloseCalls(1);
        connection.verify();
    }

    @Test
    void testSetUp_databaseTesterListenerIsNoOpAndDataSetSet_leavesBothUnchanged()
            throws Exception
    {
        final IDataSet testersDataSet = new DefaultDataSet();
        databaseTester.setDataSet(testersDataSet);
        databaseTester.setOperationListener(IOperationListener.NO_OP_OPERATION_LISTENER);

        tc.setUp();

        assertThat(databaseTester.getOperationListener())
                .as("setUp() must not replace the caller's no-op listener with the default"
                        + " closing listener.")
                .isSameAs(IOperationListener.NO_OP_OPERATION_LISTENER);
        assertThat(((AbstractDatabaseTester) databaseTester).getDataSet())
                .as("setUp() must not overwrite the dataset of the tester the caller handed in.")
                .isSameAs(testersDataSet);
        final MockDatabaseConnection connection =
                (MockDatabaseConnection) databaseTester.getConnection();
        connection.setExpectedCloseCalls(0);
        connection.verify();
    }

    @Test
    void testSetUp_rowCountCheckEnabled_capturesTheBaselineBeforeSettingUpData() throws Exception
    {
        final RowCountCheck mockRowCountCheck = Mockito.mock(RowCountCheck.class);
        final DatabaseOperation setUpOperation = Mockito.mock(DatabaseOperation.class);
        tc.setRowCountCheck(mockRowCountCheck);
        databaseTester.setSetUpOperation(setUpOperation);

        tc.setUp();

        final InOrder inOrder = Mockito.inOrder(mockRowCountCheck, setUpOperation);
        inOrder.verify(mockRowCountCheck).capture(Mockito.any());
        inOrder.verify(setUpOperation).execute(Mockito.any(), Mockito.any());
    }

    @Test
    void testTearDown_rowCountCheckEnabledAndARowLeftBehind_throwsUnexpectedRowCountException()
            throws Exception
    {
        final DefaultPrepAndExpectedTestCase testCase = makeCheckedTestCaseWhoseTableGainsARow();
        testCase.setUp();

        final Throwable thrown = catchThrowable(() -> testCase.tearDown());

        assertThat(thrown)
                .as("A test driven through the legacy hooks must fail for a row left behind.")
                .isInstanceOf(UnexpectedRowCountException.class);
    }

    @Test
    void testSetUp_setupDataFails_discardsTheBaselineSoTearDownVerifiesNothing() throws Exception
    {
        final DefaultPrepAndExpectedTestCase testCase = makeCheckedTestCaseWhoseTableGainsARow();
        final DatabaseUnitException prepFailure = new DatabaseUnitException("The prep failed.");
        testCase.setSetUpOperation(new FailingDatabaseOperation(prepFailure));

        assertThatThrownBy(() -> testCase.setUp()).as("The prep failure propagates unchanged.")
                .isSameAs(prepFailure);

        assertThatCode(() -> testCase.tearDown())
                .as("The rows of a half done prep are no finding on top of the prep failure.")
                .doesNotThrowAnyException();
    }

    @Test
    void testTearDownThrowable_testFailedAndARowLeftBehind_throwsOnlyTheTestFailure()
            throws Exception
    {
        final DefaultPrepAndExpectedTestCase testCase = makeCheckedTestCaseWhoseTableGainsARow();
        testCase.setUp();
        final AssertionError testFailure = new AssertionError("The test failed.");

        final Throwable thrown = catchThrowable(() -> testCase.tearDown(testFailure));

        assertThat(thrown).as("The test failure in flight must be the one thrown.")
                .isSameAs(testFailure);
        assertThat(thrown.getSuppressed())
                .as("A failed test gets no row count failure on top of its own.").isEmpty();
    }

    @Test
    void testTearDown_afterRunTest_verifiesNoRowCountAgain() throws Exception
    {
        final RowCountCheck mockRowCountCheck = Mockito.mock(RowCountCheck.class);
        final RowCountSnapshot baseline =
                new RowCountSnapshot(Collections.singletonMap("ACCOUNT", 5));
        Mockito.when(mockRowCountCheck.capture(Mockito.any())).thenReturn(baseline);
        tc.setRowCountCheck(mockRowCountCheck);
        tc.runTest(new VerifyTableDefinition[] {}, new String[] {}, new String[] {}, () -> null);

        tc.tearDown();

        Mockito.verify(mockRowCountCheck, Mockito.times(1)).verify(Mockito.eq(baseline),
                Mockito.any());
    }

    @Test
    void testSetUp_rowCountCheckDisabled_capturesNoBaseline() throws Exception
    {
        final MockDatabaseConnection connectionGainingARow = makeConnectionWhoseTableGainsARow();
        final DefaultPrepAndExpectedTestCase testCase = new DefaultPrepAndExpectedTestCase(
                dataFileLoader, new DefaultDatabaseTester(connectionGainingARow));
        testCase.setRowCountCheckOverride(new RowCountCheckOverride(false, new String[0]));

        testCase.setUp();
        testCase.tearDown();

        Mockito.verify(connectionGainingARow, Mockito.never()).getRowCount(Mockito.anyString());
    }

    @Test
    void testPreTest_rowCountCheckEnabledAfterSetUp_keepsTheBaselineOfSetUp() throws Exception
    {
        final RowCountCheck mockRowCountCheck = makeMockRowCountCheckWithABaseline();
        tc.setRowCountCheck(mockRowCountCheck);
        tc.setUp();

        tc.preTest();

        Mockito.verify(mockRowCountCheck, Mockito.times(1)).capture(Mockito.any());
    }

    @Test
    void testSetUp_rowCountCheckEnabledAfterPreTest_keepsTheBaselineOfPreTest() throws Exception
    {
        final RowCountCheck mockRowCountCheck = makeMockRowCountCheckWithABaseline();
        tc.setRowCountCheck(mockRowCountCheck);
        tc.preTest();

        tc.setUp();

        Mockito.verify(mockRowCountCheck, Mockito.times(1)).capture(Mockito.any());
    }

    @Test
    void testPreTest_rowCountCheckEnabledAfterPostTest_capturesAFreshBaseline() throws Exception
    {
        final RowCountCheck mockRowCountCheck = makeMockRowCountCheckWithABaseline();
        tc.setRowCountCheck(mockRowCountCheck);
        tc.preTest();
        tc.postTest();

        tc.preTest();

        Mockito.verify(mockRowCountCheck, Mockito.times(2)).capture(Mockito.any());
    }

    @Test
    void testPreTest_setupDataFails_discardsTheBaselineSoCleanupDataVerifiesNothing()
            throws Exception
    {
        final DefaultPrepAndExpectedTestCase testCase = makeCheckedTestCaseWhoseTableGainsARow();
        final DatabaseUnitException prepFailure = new DatabaseUnitException("The prep failed.");
        testCase.setSetUpOperation(new FailingDatabaseOperation(prepFailure));

        assertThatThrownBy(() -> testCase.preTest()).as("The prep failure propagates unchanged.")
                .isSameAs(prepFailure);

        assertThatCode(() -> testCase.cleanupData())
                .as("The rows of a half done prep are no finding on top of the prep failure.")
                .doesNotThrowAnyException();
    }

    @Test
    void testSetUp_setupDataFailsAfterPreTest_discardsTheBaselineOfPreTest() throws Exception
    {
        final DefaultPrepAndExpectedTestCase testCase = makeCheckedTestCaseWhoseTableGainsARow();
        testCase.preTest();
        final DatabaseUnitException prepFailure = new DatabaseUnitException("The prep failed.");
        testCase.setSetUpOperation(new FailingDatabaseOperation(prepFailure));

        assertThatThrownBy(() -> testCase.setUp()).as("The prep failure propagates unchanged.")
                .isSameAs(prepFailure);

        assertThatCode(() -> testCase.cleanupData())
                .as("A failed prep leaves the database in an unknown state, so no row count is"
                        + " verified.")
                .doesNotThrowAnyException();
    }

    @Test
    void testVerifyData_withVerifyTableDefinitions_verifiesActualTableFromConnection()
            throws Exception
    {
        final Column[] columns = {new Column("COL1", DataType.VARCHAR)};
        final DefaultTable table = new DefaultTable("TEST_TABLE", columns);
        table.addRow(new Object[] {"a"});

        final MockDatabaseConnection connection =
                (MockDatabaseConnection) databaseTester.getConnection();
        connection.setupDataSet(table);

        tc.setExpectedDs(new DefaultDataSet(table));
        tc.setVerifyTableDefs(new VerifyTableDefinition[] {
                new VerifyTableDefinition("TEST_TABLE", new String[] {})});

        assertThatCode(() -> tc.verifyData())
                .as("verifyData() must verify the actual table read from"
                        + " the connection.")
                .doesNotThrowAnyException();
    }

    private DefaultTable makeIdAndNameTable(final String name)
            throws Exception
    {
        final Column[] columns = {new Column("ID", DataType.INTEGER),
                new Column("NAME", DataType.VARCHAR)};
        final DefaultTable table = new DefaultTable("TEST_TABLE", columns);
        table.addRow(new Object[] {1, name});
        return table;
    }

    private void verifyWithIncludeColumns(final DefaultTable expected,
            final DefaultTable actual, final boolean sortOnFilteredColumnsOnly,
            final String... includeColumns) throws Exception
    {
        final MockDatabaseConnection connection =
                (MockDatabaseConnection) databaseTester.getConnection();
        connection.setupDataSet(actual);
        tc.setExpectedDs(new DefaultDataSet(expected));
        tc.setVerifyTableDefs(new VerifyTableDefinition[] {
                new VerifyTableDefinition("TEST_TABLE", new String[] {},
                        includeColumns, null, null, sortOnFilteredColumnsOnly)});

        tc.verifyData();
    }

    @Test
    void testVerifyData_includeColumnMatchesNoColumn_failsNamingTheColumnAndTheTable()
            throws Exception
    {
        final DefaultTable expected = makeIdAndNameTable("a");
        final DefaultTable actual = makeIdAndNameTable("zzz");

        assertThatThrownBy(() -> verifyWithIncludeColumns(expected, actual,
                false, "NMAE"))
                        .as("A misspelled include name must fail instead of verifying no column.")
                        .isInstanceOf(DatabaseUnitException.class)
                        .hasMessage("The column name 'NMAE' to include for table TEST_TABLE"
                                + " matches no column of the table, whose columns are ID, NAME,"
                                + " so the table would be verified without it. Correct the name"
                                + " in the VerifyTableDefinition or @DbUnitVerifyTable, or set the"
                                + " feature http://www.dbunit.org/features/failOnUnknownVerifyColumnName"
                                + " to false to log a warning instead of failing.");
    }

    @Test
    void testVerifyData_includeColumnMatchesNoColumnAndFeatureTrue_fails()
            throws Exception
    {
        final DefaultTable expected = makeIdAndNameTable("a");
        final DefaultTable actual = makeIdAndNameTable("zzz");
        setFailOnUnknownVerifyColumnName(true);

        assertThatThrownBy(() -> verifyWithIncludeColumns(expected, actual, false, "NMAE"))
                .as("A misspelled include name must fail when the feature is set to true.")
                .isInstanceOf(DatabaseUnitException.class)
                .hasMessageContaining("'NMAE'");
    }

    @Test
    void testVerifyData_includeColumnMatchesNoColumnAndFeatureFalse_warnsAndVerifiesWithoutIt()
            throws Exception
    {
        final DefaultTable expected = makeIdAndNameTable("a");
        final DefaultTable actual = makeIdAndNameTable("zzz");
        setFailOnUnknownVerifyColumnName(false);
        final ListAppender<ILoggingEvent> appender =
                startCapturingLogOf(VerifyColumnNamesCheck.class);
        try
        {
            assertThatCode(() -> verifyWithIncludeColumns(expected, actual,
                    false, "NMAE"))
                            .as("A misspelled include name must not fail when the feature is set"
                                    + " to false.")
                            .doesNotThrowAnyException();

            assertThat(warnMessagesOf(appender))
                    .as("The misspelled include name must be logged as one warning.")
                    .containsExactly("The column name 'NMAE' to include for table TEST_TABLE"
                            + " matches no column of the table, whose columns are ID, NAME,"
                            + " so the table would be verified without it. Correct the name"
                            + " in the VerifyTableDefinition or @DbUnitVerifyTable.");
        } finally
        {
            stopCapturingLogOf(VerifyColumnNamesCheck.class, appender);
        }
    }

    @Test
    void testVerifyData_oneOfTwoIncludeColumnsMatchesNoColumnAndFeatureFalse_warnsAndComparesTheOther()
            throws Exception
    {
        final DefaultTable expected = makeIdAndNameTable("a");
        final DefaultTable actual = makeIdAndNameTable("zzz");
        setFailOnUnknownVerifyColumnName(false);
        final ListAppender<ILoggingEvent> appender =
                startCapturingLogOf(VerifyColumnNamesCheck.class);
        try
        {
            assertThatThrownBy(() -> verifyWithIncludeColumns(expected, actual, false, "NAME",
                    "NMAE"))
                            .as("The valid include name is still compared when the feature is"
                                    + " set to false.")
                            .isInstanceOf(AssertionError.class)
                            .isNotInstanceOf(DatabaseUnitException.class);

            assertThat(warnMessagesOf(appender))
                    .as("Only the misspelled include name must be logged as a warning.")
                    .hasSize(1).allMatch(message -> message.contains("'NMAE'"));
        } finally
        {
            stopCapturingLogOf(VerifyColumnNamesCheck.class, appender);
        }
    }

    @Test
    void testVerifyData_oneOfTwoIncludeColumnsMatchesNoColumn_fails()
            throws Exception
    {
        final DefaultTable expected = makeIdAndNameTable("a");
        final DefaultTable actual = makeIdAndNameTable("zzz");

        assertThatThrownBy(() -> verifyWithIncludeColumns(expected, actual, false, "ID", "NMAE"))
                .as("One misspelled include name among valid ones must fail.")
                .isInstanceOf(DatabaseUnitException.class)
                .hasMessageContaining("'NMAE'");
    }

    @Test
    void testVerifyData_includeColumnIsWildcardMatchingAColumn_stillComparesThatColumn()
            throws Exception
    {
        final DefaultTable expected = makeIdAndNameTable("a");
        final DefaultTable actual = makeIdAndNameTable("zzz");

        assertThatThrownBy(() -> verifyWithIncludeColumns(expected, actual, false, "N*E"))
                .as("A wildcard that matches a column passes the check and the column is compared.")
                .isInstanceOf(AssertionError.class)
                .isNotInstanceOf(DatabaseUnitException.class);
    }

    @Test
    void testVerifyData_includeColumnInOtherCase_passesTheCheck()
            throws Exception
    {
        final DefaultTable table = makeIdAndNameTable("a");

        assertThatCode(() -> verifyWithIncludeColumns(table, table, false, "name"))
                .as("An include name matches a column without regard to case.")
                .doesNotThrowAnyException();
    }

    @Test
    void testVerifyData_includeColumnWithEmptyExpectedTable_passes()
            throws Exception
    {
        final DefaultTable expected = new DefaultTable("TEST_TABLE", new Column[0]);
        final DefaultTable actual = new DefaultTable("TEST_TABLE",
                new Column[] {new Column("ID", DataType.INTEGER),
                        new Column("NAME", DataType.VARCHAR)});

        assertThatCode(() -> verifyWithIncludeColumns(expected, actual, false, "NAME"))
                .as("A name that matches a column of the database table passes although the"
                        + " expected table lists no column.")
                .doesNotThrowAnyException();
    }

    private void verifyWithColumnComparer(final DefaultTable table,
            final String columnName) throws Exception
    {
        final MockDatabaseConnection connection =
                (MockDatabaseConnection) databaseTester.getConnection();
        connection.setupDataSet(table);
        tc.setExpectedDs(new DefaultDataSet(table));
        final Map<String, ValueComparer> comparers = new java.util.HashMap<>();
        comparers.put(columnName, new RegularExpressionValueComparer());
        tc.setVerifyTableDefs(new VerifyTableDefinition[] {
                new VerifyTableDefinition("TEST_TABLE", new String[] {}, new String[] {}, null,
                        comparers, false)});

        tc.verifyData();
    }

    private void setFailOnUnknownVerifyColumnName(final boolean fail) throws Exception
    {
        final DatabaseConfig config = databaseTester.getConnection().getConfig();
        config.setFeature(DatabaseConfig.FEATURE_FAIL_ON_UNKNOWN_VERIFY_COLUMN_NAME, fail);
    }

    private static List<String> warnMessagesOf(final ListAppender<ILoggingEvent> appender)
    {
        return appender.list.stream().filter(event -> event.getLevel() == Level.WARN)
                .map(ILoggingEvent::getFormattedMessage).collect(Collectors.toList());
    }

    @Test
    void testVerifyData_columnComparerMatchesNoColumn_failsNamingTheColumnAndTheTable()
            throws Exception
    {
        final DefaultTable table = makeIdAndNameTable("a");

        assertThatThrownBy(() -> verifyWithColumnComparer(table, "NMAE"))
                .as("A misspelled column comparer name must fail instead of leaving the column"
                        + " on the default comparer.")
                .isInstanceOf(DatabaseUnitException.class)
                .hasMessage("The column name 'NMAE' of a column comparer for table TEST_TABLE"
                        + " matches no column of the table, whose columns are ID, NAME, so the"
                        + " comparer would not be used. Correct the name in the"
                        + " VerifyTableDefinition or @DbUnitColumnComparer, or set the feature"
                        + " http://www.dbunit.org/features/failOnUnknownVerifyColumnName to false"
                        + " to log a warning instead of failing.");
    }

    @Test
    void testVerifyData_columnComparerMatchesNoColumnAndFeatureTrue_fails()
            throws Exception
    {
        final DefaultTable table = makeIdAndNameTable("a");
        setFailOnUnknownVerifyColumnName(true);

        assertThatThrownBy(() -> verifyWithColumnComparer(table, "NMAE"))
                .as("A misspelled column comparer name must fail when the feature is set to"
                        + " true.")
                .isInstanceOf(DatabaseUnitException.class)
                .hasMessageContaining("'NMAE'");
    }

    @Test
    void testVerifyData_columnComparerMatchesNoColumnAndFeatureFalse_warnsAndVerifies()
            throws Exception
    {
        final DefaultTable table = makeIdAndNameTable("a");
        setFailOnUnknownVerifyColumnName(false);
        final ListAppender<ILoggingEvent> appender =
                startCapturingLogOf(VerifyColumnNamesCheck.class);
        try
        {
            assertThatCode(() -> verifyWithColumnComparer(table, "NMAE"))
                    .as("A misspelled column comparer name must not fail when the feature is"
                            + " set to false.")
                    .doesNotThrowAnyException();

            assertThat(warnMessagesOf(appender))
                    .as("The misspelled column comparer name must be logged as one warning.")
                    .containsExactly("The column name 'NMAE' of a column comparer for table"
                            + " TEST_TABLE matches no column of the table, whose columns are"
                            + " ID, NAME, so the comparer would not be used. Correct the name"
                            + " in the VerifyTableDefinition or @DbUnitColumnComparer.");
        } finally
        {
            stopCapturingLogOf(VerifyColumnNamesCheck.class, appender);
        }
    }

    @Test
    void testVerifyData_loadTableDataFromDatabaseOverriddenToLoadMoreColumns_checksIncludeColumnsAgainstTheLoadedTable()
            throws Exception
    {
        final DefaultTable viewTable = makeIdNameAndViewOnlyTable();

        final DefaultPrepAndExpectedTestCase overriding =
                makeLoadingTestCase(viewTable, viewTable, "VIEW_ONLY");

        assertThatCode(() -> overriding.verifyData())
                .as("A subclass that loads the actual table itself may load columns the table"
                        + " lacks, and an include name of one of them names a column of the"
                        + " table it loads.")
                .doesNotThrowAnyException();
    }

    @Test
    void testVerifyData_loadTableDataFromDatabaseOverridden_failsForAnIncludeNameTheLoadedTableLacks()
            throws Exception
    {
        final DefaultTable table = makeIdAndNameTable("a");
        final DefaultTable viewTable = makeIdNameAndViewOnlyTable();

        final DefaultPrepAndExpectedTestCase overriding =
                makeLoadingTestCase(table, viewTable, "NMAE");

        assertThatThrownBy(() -> overriding.verifyData())
                .as("The columns of the table the subclass loads are the columns the include"
                        + " names are checked against.")
                .isInstanceOf(DatabaseUnitException.class)
                .hasMessageContaining("The column name 'NMAE' to include for table TEST_TABLE"
                        + " matches no column of the table, whose columns are ID, NAME,"
                        + " VIEW_ONLY,");
    }

    private DefaultTable makeIdNameAndViewOnlyTable() throws Exception
    {
        final Column[] columns = {new Column("ID", DataType.INTEGER),
                new Column("NAME", DataType.VARCHAR),
                new Column("VIEW_ONLY", DataType.VARCHAR)};
        final DefaultTable viewTable = new DefaultTable("TEST_TABLE", columns);
        viewTable.addRow(new Object[] {1, "a", "v"});
        return viewTable;
    }

    private DefaultPrepAndExpectedTestCase makeLoadingTestCase(final DefaultTable table,
            final DefaultTable loadedTable, final String includeColumn) throws Exception
    {
        final DefaultPrepAndExpectedTestCase overriding =
                new DefaultPrepAndExpectedTestCase(dataFileLoader, databaseTester)
                {
                    @Override
                    public ITable loadTableDataFromDatabase(final String tableName,
                            final IDatabaseConnection connection)
                            throws DataSetException
                    {
                        return loadedTable;
                    }
                };
        overriding.setExpectedDs(new DefaultDataSet(table));
        overriding.setVerifyTableDefs(new VerifyTableDefinition[] {
                new VerifyTableDefinition("TEST_TABLE", new String[] {},
                        new String[] {includeColumn})});
        final MockDatabaseConnection connection =
                (MockDatabaseConnection) databaseTester.getConnection();
        connection.setupDataSet(table);
        return overriding;
    }

    @Test
    void testRunTest_withNonDefaultTearDown_reusesOneConnectionAcrossLifecycle()
            throws Exception
    {
        final IDatabaseTester spyDatabaseTester = Mockito.spy(databaseTester);
        tc.setDatabaseTester(spyDatabaseTester);
        spyDatabaseTester.setTearDownOperation(DatabaseOperation.DELETE_ALL);

        final Column[] columns = {new Column("COL1", DataType.VARCHAR)};
        final DefaultTable table = new DefaultTable("TEST_TABLE", columns);
        table.addRow(new Object[] {"a"});
        final MockDatabaseConnection connection =
                (MockDatabaseConnection) databaseTester.getConnection();
        connection.setupDataSet(table);

        final VerifyTableDefinition[] tables = {
                new VerifyTableDefinition("TEST_TABLE", new String[] {})};
        tc.configureTest(tables, new String[] {}, new String[] {});
        // configureTest() built an empty expected dataset from the (empty)
        // expectedDataFiles array above; replace it with one that matches
        // the actual table so verifyData() passes
        tc.setExpectedDs(new DefaultDataSet(table));

        tc.preTest();
        tc.postTest();

        // configureTest() acquires the one connection reused by setupData(),
        // verifyData(), and by cleanupData()'s DELETE_ALL tear down
        // operation, instead of configureTest closing its own and each
        // later step reacquiring (#800, #825)
        Mockito.verify(spyDatabaseTester, Mockito.times(1)).getConnection();
        // cleanupData()'s final close is the only close across the whole
        // configureTest/setupData/verifyData/cleanupData lifecycle
        connection.setExpectedCloseCalls(1);
        connection.verify();
    }

    @Test
    void testGetReusableConnection_connectionAutoCommitDisabled_logsExactlyOneWarning()
            throws Exception
    {
        Mockito.when(mockConnection.getAutoCommit()).thenReturn(false);

        final Logger testCaseLogger = (Logger) LoggerFactory
                .getLogger(org.dbunit.database.connection.AutoCommitOffWarning.class);
        final ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        testCaseLogger.addAppender(appender);
        try
        {
            tc.configureTest(new VerifyTableDefinition[] {}, new String[] {}, new String[] {});
            tc.preTest();
            tc.postTest();

            assertThat(appender.list)
                    .filteredOn(event -> event.getLevel() == Level.WARN
                            && event.getFormattedMessage().contains("autocommit disabled"))
                    .as("A non-autocommit connection must be warned about exactly once for the"
                            + " whole configureTest/preTest/postTest lifecycle, not once per"
                            + " getReusableConnection() call.")
                    .hasSize(1);
        } finally
        {
            testCaseLogger.detachAppender(appender);
            appender.stop();
        }
    }

    @Test
    void testGetReusableConnection_connectionInAutoCommitMode_logsNoWarning() throws Exception
    {
        final Logger testCaseLogger = (Logger) LoggerFactory
                .getLogger(org.dbunit.database.connection.AutoCommitOffWarning.class);
        final ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        testCaseLogger.addAppender(appender);
        try
        {
            tc.configureTest(new VerifyTableDefinition[] {}, new String[] {}, new String[] {});
            tc.preTest();
            tc.postTest();

            assertThat(appender.list)
                    .filteredOn(event -> event.getLevel() == Level.WARN
                            && event.getFormattedMessage().contains("autocommit disabled"))
                    .as("An autocommit connection is the supported case and must not warn.")
                    .isEmpty();
        } finally
        {
            testCaseLogger.detachAppender(appender);
            appender.stop();
        }
    }

    @Test
    void testGetReusableConnection_closeAfterTestFalseAndTesterOpensNewConnectionOnEachCall_logsExactlyOneWarning()
            throws Exception
    {
        tc.setDatabaseTester(makeJdbcDatabaseTesterReturning(databaseTester.getConnection(), null));
        tc.setCloseConnectionAfterTest(false);
        final ListAppender<ILoggingEvent> appender =
                startCapturingLogOf(LeftOpenConnectionWarning.class);
        try
        {
            tc.configureTest(new VerifyTableDefinition[] {}, new String[] {}, new String[] {});
            tc.preTest();
            tc.postTest();

            assertThat(appender.list).filteredOn(event -> event.getLevel() == Level.WARN)
                    .as("A connection left open with nothing to close it must be warned about"
                            + " exactly once for the whole configureTest/preTest/postTest"
                            + " lifecycle, not once per getReusableConnection() call.")
                    .hasSize(1);
        } finally
        {
            stopCapturingLogOf(LeftOpenConnectionWarning.class, appender);
        }
    }

    @Test
    void testGetReusableConnection_noOpListenerOnTesterThatOpensNewConnectionOnEachCall_logsWarning()
            throws Exception
    {
        final JdbcDatabaseTester jdbcTester =
                makeJdbcDatabaseTesterReturning(databaseTester.getConnection(), null);
        jdbcTester.setOperationListener(IOperationListener.NO_OP_OPERATION_LISTENER);
        tc.setDatabaseTester(jdbcTester);
        final ListAppender<ILoggingEvent> appender =
                startCapturingLogOf(LeftOpenConnectionWarning.class);
        try
        {
            tc.configureTest(new VerifyTableDefinition[] {}, new String[] {}, new String[] {});
            tc.preTest();
            tc.postTest();

            assertThat(appender.list).filteredOn(event -> event.getLevel() == Level.WARN)
                    .as("The no-op listener leaves the connection open even with"
                            + " closeConnectionAfterTest at its default, so it must be warned"
                            + " about too.")
                    .hasSize(1);
        } finally
        {
            stopCapturingLogOf(LeftOpenConnectionWarning.class, appender);
        }
    }

    @Test
    void testGetReusableConnection_closeAfterTestFalseAndTesterReusesItsConnection_logsNoWarning()
            throws Exception
    {
        tc.setDatabaseTester(makeJdbcDatabaseTesterReturning(databaseTester.getConnection(),
                new CachingConnectionProvider()));
        tc.setCloseConnectionAfterTest(false);
        final ListAppender<ILoggingEvent> appender =
                startCapturingLogOf(LeftOpenConnectionWarning.class);
        try
        {
            tc.configureTest(new VerifyTableDefinition[] {}, new String[] {}, new String[] {});
            tc.preTest();
            tc.postTest();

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
    void testGetReusableConnection_connectionClosedAfterTestAndTesterOpensNewConnectionOnEachCall_logsNoWarning()
            throws Exception
    {
        tc.setDatabaseTester(makeJdbcDatabaseTesterReturning(databaseTester.getConnection(), null));
        final ListAppender<ILoggingEvent> appender =
                startCapturingLogOf(LeftOpenConnectionWarning.class);
        try
        {
            tc.configureTest(new VerifyTableDefinition[] {}, new String[] {}, new String[] {});
            tc.preTest();
            tc.postTest();

            assertThat(appender.list)
                    .as("With the default closeConnectionAfterTest the connection is closed by"
                            + " cleanupData(), so nothing is left open to warn about.")
                    .isEmpty();
        } finally
        {
            stopCapturingLogOf(LeftOpenConnectionWarning.class, appender);
        }
    }

    @Test
    void testGetReusableConnection_defaultDatabaseTesterUsedForOneTest_logsNoClosedFixedConnectionWarning()
            throws Exception
    {
        final ListAppender<ILoggingEvent> appender =
                startCapturingLogOf(ClosedFixedConnectionWarning.class);
        try
        {
            tc.configureTest(new VerifyTableDefinition[] {}, new String[] {}, new String[] {});
            tc.preTest();
            tc.postTest();

            assertThat(appender.list).filteredOn(event -> event.getLevel() == Level.WARN)
                    .as("A tester built for one test is right to have its connection closed, so"
                            + " nothing is warned about until a second test uses the tester.")
                    .isEmpty();
        } finally
        {
            stopCapturingLogOf(ClosedFixedConnectionWarning.class, appender);
        }
    }

    @Test
    void testRunTest_defaultDatabaseTesterAndConfigureTestFails_logsNoClosedFixedConnectionWarning()
            throws Exception
    {
        final ListAppender<ILoggingEvent> appender =
                startCapturingLogOf(ClosedFixedConnectionWarning.class);
        try
        {
            final Throwable thrown = catchThrowable(() -> tc.runTest(
                    new VerifyTableDefinition[] {}, new String[] {MISSING_DATA_FILE_NAME},
                    new String[] {}, () -> null));

            assertThat(thrown).as("The missing prep file fails the test.").isNotNull();
            assertThat(appender.list).filteredOn(event -> event.getLevel() == Level.WARN)
                    .as("The clean up after the failed configureTest() acquires the connection"
                            + " again within the same test, which is not a second test using the"
                            + " tester.")
                    .isEmpty();
        } finally
        {
            stopCapturingLogOf(ClosedFixedConnectionWarning.class, appender);
        }
    }

    @Test
    void testGetReusableConnection_sameTestCaseServingSeveralTestsWithTheSameTester_logsExactlyOneWarning()
            throws Exception
    {
        final ListAppender<ILoggingEvent> appender =
                startCapturingLogOf(ClosedFixedConnectionWarning.class);
        try
        {
            for (int test = 0; test < 3; test++)
            {
                tc.configureTest(new VerifyTableDefinition[] {}, new String[] {},
                        new String[] {});
                tc.preTest();
                tc.postTest();
            }

            assertThat(appender.list).filteredOn(event -> event.getLevel() == Level.WARN)
                    .as("A test case reused across tests, such as one in a static field, serves"
                            + " each test with the same tester, so its second test is the"
                            + " tester's second use and is warned about once.")
                    .hasSize(1);
        } finally
        {
            stopCapturingLogOf(ClosedFixedConnectionWarning.class, appender);
        }
    }

    @Test
    void testGetReusableConnection_defaultDatabaseTesterServingSeveralTests_logsExactlyOneWarning()
            throws Exception
    {
        final DefaultPrepAndExpectedTestCase secondTc =
                new DefaultPrepAndExpectedTestCase(dataFileLoader, databaseTester);
        final DefaultPrepAndExpectedTestCase thirdTc =
                new DefaultPrepAndExpectedTestCase(dataFileLoader, databaseTester);
        final ListAppender<ILoggingEvent> appender =
                startCapturingLogOf(ClosedFixedConnectionWarning.class);
        try
        {
            for (final DefaultPrepAndExpectedTestCase testCase : Arrays.asList(tc, secondTc,
                    thirdTc))
            {
                testCase.configureTest(new VerifyTableDefinition[] {}, new String[] {},
                        new String[] {});
                testCase.preTest();
                testCase.postTest();
            }

            assertThat(appender.list).filteredOn(event -> event.getLevel() == Level.WARN)
                    .as("A DefaultDatabaseTester hands out the connection it holds again and"
                            + " cleanupData() closes it with the default closeConnectionAfterTest,"
                            + " so the tester must be warned about exactly once, when the second"
                            + " test uses it: not for the first test, not once per test case and"
                            + " not once per getReusableConnection() call.")
                    .hasSize(1);
        } finally
        {
            stopCapturingLogOf(ClosedFixedConnectionWarning.class, appender);
        }
    }

    @Test
    void testGetReusableConnection_defaultDatabaseTesterOverDataSourceConnectionServingSeveralTests_logsNoClosedFixedConnectionWarning()
            throws Exception
    {
        final JdbcDataSource dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:closed_fixed_data_source_connection");
        final IDatabaseTester dataSourceTester =
                new DefaultDatabaseTester(new DatabaseDataSourceConnection(dataSource));
        final ListAppender<ILoggingEvent> appender =
                startCapturingLogOf(ClosedFixedConnectionWarning.class);
        try
        {
            for (int test = 0; test < 3; test++)
            {
                final DefaultPrepAndExpectedTestCase testCase =
                        new DefaultPrepAndExpectedTestCase(dataFileLoader, dataSourceTester);
                testCase.configureTest(new VerifyTableDefinition[] {}, new String[] {},
                        new String[] {});
                testCase.preTest();
                testCase.postTest();
            }

            assertThat(appender.list).filteredOn(event -> event.getLevel() == Level.WARN)
                    .as("A DefaultDatabaseTester over a DatabaseDataSourceConnection has its"
                            + " connection closed after each test and checks out another for the"
                            + " next one, so closing it is right and no test finds it closed.")
                    .isEmpty();
        } finally
        {
            stopCapturingLogOf(ClosedFixedConnectionWarning.class, appender);
        }
    }

    @Test
    void testGetReusableConnection_defaultDatabaseTesterWithNoOpListener_logsNoClosedFixedConnectionWarning()
            throws Exception
    {
        databaseTester.setOperationListener(IOperationListener.NO_OP_OPERATION_LISTENER);
        final ListAppender<ILoggingEvent> appender =
                startCapturingLogOf(ClosedFixedConnectionWarning.class);
        try
        {
            tc.configureTest(new VerifyTableDefinition[] {}, new String[] {}, new String[] {});
            tc.preTest();
            tc.postTest();

            assertThat(appender.list)
                    .as("The no-op listener leaves the connection open, so nothing the next test"
                            + " needs is closed.")
                    .isEmpty();
        } finally
        {
            stopCapturingLogOf(ClosedFixedConnectionWarning.class, appender);
        }
    }

    @Test
    void testGetReusableConnection_defaultDatabaseTesterAndCloseAfterTestFalse_logsNoClosedFixedConnectionWarning()
            throws Exception
    {
        tc.setCloseConnectionAfterTest(false);
        final ListAppender<ILoggingEvent> appender =
                startCapturingLogOf(ClosedFixedConnectionWarning.class);
        try
        {
            tc.configureTest(new VerifyTableDefinition[] {}, new String[] {}, new String[] {});
            tc.preTest();
            tc.postTest();

            assertThat(appender.list)
                    .as("closeConnectionAfterTest false leaves the connection open for its owner,"
                            + " so nothing the next test needs is closed.")
                    .isEmpty();
        } finally
        {
            stopCapturingLogOf(ClosedFixedConnectionWarning.class, appender);
        }
    }

    @Test
    void testGetReusableConnection_customTesterHandsOutItsFixedConnectionClosed_warnsOnce()
            throws Exception
    {
        final IDatabaseConnection fixedConnection = databaseTester.getConnection();
        tc.setDatabaseTester(new AbstractDatabaseTester()
        {
            @Override
            public IDatabaseConnection getConnection()
            {
                return fixedConnection;
            }
        });
        Mockito.when(mockConnection.isClosed()).thenReturn(true);
        final ListAppender<ILoggingEvent> appender =
                startCapturingLogOf(ClosedConnectionHandedOutWarning.class);
        try
        {
            tc.getReusableConnection();

            assertThat(appender.list).filteredOn(event -> event.getLevel() == Level.WARN)
                    .as("A tester that hands the test case a connection that is already closed is"
                            + " warned about, whatever kind of tester it is.")
                    .hasSize(1);
        } finally
        {
            stopCapturingLogOf(ClosedConnectionHandedOutWarning.class, appender);
        }
    }

    @Test
    void testGetReusableConnection_customTesterHandsOutItsFixedConnectionOpen_doesNotWarn()
            throws Exception
    {
        final IDatabaseConnection fixedConnection = databaseTester.getConnection();
        tc.setDatabaseTester(new AbstractDatabaseTester()
        {
            @Override
            public IDatabaseConnection getConnection()
            {
                return fixedConnection;
            }
        });
        final ListAppender<ILoggingEvent> appender =
                startCapturingLogOf(ClosedConnectionHandedOutWarning.class);
        try
        {
            tc.getReusableConnection();

            assertThat(appender.list)
                    .as("A connection that is open is nothing to warn about.")
                    .isEmpty();
        } finally
        {
            stopCapturingLogOf(ClosedConnectionHandedOutWarning.class, appender);
        }
    }

    @Test
    void testConfigureTest_reusedTestCaseWhoseFailedConfigureTestClosedTheFixedConnection_warnsInTheNextTest()
            throws Exception
    {
        final ListAppender<ILoggingEvent> appender =
                startCapturingLogOf(ClosedConnectionHandedOutWarning.class);
        try
        {
            final Throwable firstFailure = catchThrowable(() -> tc.configureTest(
                    new VerifyTableDefinition[] {}, new String[] {MISSING_DATA_FILE_NAME},
                    new String[] {}));
            // the clean up of the failed configureTest() closed the fixed connection, and no
            // cleanupData() ended the lifecycle, as when the annotation runtime drives the test
            Mockito.when(mockConnection.isClosed()).thenReturn(true);

            assertThat(firstFailure).as("The missing prep file fails the first test.")
                    .isNotNull();
            assertThat(appender.list).filteredOn(event -> event.getLevel() == Level.WARN)
                    .as("The first test is handed the connection open.").isEmpty();

            tc.configureTest(new VerifyTableDefinition[] {}, new String[] {}, new String[] {});

            assertThat(appender.list).filteredOn(event -> event.getLevel() == Level.WARN)
                    .as("The test that is handed the connection the earlier test closed is told"
                            + " so, whether or not the earlier lifecycle ended with"
                            + " cleanupData().")
                    .hasSize(1);
        } finally
        {
            stopCapturingLogOf(ClosedConnectionHandedOutWarning.class, appender);
        }
    }

    @Test
    void testGetReusableConnection_testDoubleWithNullJdbcConnection_doesNotThrow()
            throws Exception
    {
        final IDatabaseConnection connectionWithNullJdbc =
                Mockito.mock(IDatabaseConnection.class);
        Mockito.when(connectionWithNullJdbc.getConfig()).thenReturn(new DatabaseConfig());
        // getConnection() left unstubbed - a test double returning null
        final DefaultPrepAndExpectedTestCase tcNullJdbc = new DefaultPrepAndExpectedTestCase(
                dataFileLoader, new DefaultDatabaseTester(connectionWithNullJdbc));

        assertThatCode(() -> tcNullJdbc.configureTest(new VerifyTableDefinition[] {},
                new String[] {}, new String[] {}))
                .as("A test double whose IDatabaseConnection.getConnection() returns null"
                        + " must not NullPointerException the autocommit / liveness checks.")
                .doesNotThrowAnyException();
    }

    @Test
    void testIsCloseConnectionAfterTest_withDefaultConfiguration_returnsTrue()
    {
        assertThat(tc.isCloseConnectionAfterTest())
                .as("Default must close the connection, matching pre-existing"
                        + " behavior for callers who have not opted into a"
                        + " shared CachingConnectionProvider.")
                .isTrue();
    }

    @Test
    void testConfigureTest_withCloseConnectionAfterTestFalse_leavesConnectionOpen()
            throws Exception
    {
        tc.setCloseConnectionAfterTest(false);

        tc.configureTest(new VerifyTableDefinition[] {}, new String[] {},
                new String[] {});

        final MockDatabaseConnection connection =
                (MockDatabaseConnection) databaseTester.getConnection();
        // with closing disabled, configureTest()'s case-sensitivity feature
        // lookup must leave a shared CachingConnectionProvider's connection
        // open for other tests to keep reusing (#801)
        connection.setExpectedCloseCalls(0);
        connection.verify();
    }

    @Test
    void testCleanupData_withCloseConnectionAfterTestFalse_leavesConnectionOpen()
            throws Exception
    {
        databaseTester.setTearDownOperation(DatabaseOperation.DELETE_ALL);
        tc.setCloseConnectionAfterTest(false);

        tc.cleanupData();

        final MockDatabaseConnection connection =
                (MockDatabaseConnection) databaseTester.getConnection();
        // with closing disabled, neither cleanupData's fallback feature
        // lookup nor its own closeReusableConnection() may close the
        // connection a shared CachingConnectionProvider is still using (#801)
        connection.setExpectedCloseCalls(0);
        connection.verify();
    }

    @Test
    void testCleanupData_checkDisabled_doesNotCaptureABaseline() throws Exception
    {
        // MockDatabaseConnection's dataset/getRowCount() are unconfigured here, so a real
        // capture()/verify() attempt would throw; reaching the end proves the disabled
        // default RowCountCheck no-opped instead of querying the connection (#939)
        tc.preTest();
        tc.cleanupData();

        assertThat(tc.getRowCountCheck())
                .as("preTest() must still lazily resolve a RowCountCheck even though the"
                        + " check is disabled, proving the disabled path was actually"
                        + " exercised rather than skipped outright.")
                .isNotNull();
    }

    @Test
    void testSetRowCountCheckOverride_disabled_winsOverConnectionsOwnEnabledConfig()
            throws Exception
    {
        // MockDatabaseConnection's dataset/getRowCount() are unconfigured here, so a real
        // capture() attempt would throw; reaching the end proves the override actually
        // disabled the check rather than the connection's own FEATURE_ROW_COUNT_CHECK - true
        // here - winning instead.
        databaseTester.getConnection().getConfig()
                .setFeature(DatabaseConfig.FEATURE_ROW_COUNT_CHECK, true);
        tc.setRowCountCheckOverride(new RowCountCheckOverride(false, new String[0]));

        tc.preTest();
        tc.cleanupData();

        assertThat(tc.getRowCountCheck())
                .as("preTest() must still lazily resolve a RowCountCheck from the override,"
                        + " proving the override path was actually exercised rather than"
                        + " skipped outright.")
                .isNotNull();
    }

    @Test
    void testGetRowCountCheckOverride_noneSet_returnsNull()
    {
        assertThat(tc.getRowCountCheckOverride())
                .as("A new test case resolves the check from the connection's DatabaseConfig.")
                .isNull();
    }

    @Test
    void testGetRowCountCheckOverride_afterSetAndAfterSetToNull_returnsWhatWasSet()
    {
        final RowCountCheckOverride override =
                new RowCountCheckOverride(true, new String[] {"AUDIT_LOG"});

        tc.setRowCountCheckOverride(override);
        assertThat(tc.getRowCountCheckOverride()).as("The override set is the one returned.")
                .isEqualTo(override);

        tc.setRowCountCheckOverride(null);
        assertThat(tc.getRowCountCheckOverride())
                .as("Setting null returns to resolving from the connection's DatabaseConfig.")
                .isNull();
    }

    @Test
    void testCleanupData_calledTwiceWithNoBaseline_acquiresOnlyOneConnection() throws Exception
    {
        final IDatabaseTester countingTester = Mockito.spy(databaseTester);
        final DefaultPrepAndExpectedTestCase countingTestCase =
                new DefaultPrepAndExpectedTestCase(dataFileLoader, countingTester);
        countingTestCase.configureTest(new VerifyTableDefinition[] {}, new String[] {},
                new String[] {});

        countingTestCase.cleanupData();
        countingTestCase.cleanupData();

        // The first cleanupData() closes the connection configureTest() acquired. The second has
        // no baseline to verify and the tear down operation is NONE, so it needs none of its own.
        Mockito.verify(countingTester, Mockito.times(1)).getConnection();
    }

    @Test
    void testCleanupData_noBaselineCaptured_skipsTheCheck() throws Exception
    {
        final RowCountCheck mockRowCountCheck = Mockito.mock(RowCountCheck.class);
        tc.setRowCountCheck(mockRowCountCheck);

        // cleanupData() called directly, without preTest() first, so no baseline was captured
        tc.cleanupData();

        Mockito.verify(mockRowCountCheck, Mockito.never())
                .verify(Mockito.any(), Mockito.any());
    }

    @Test
    void testPreTest_baselineCaptureFailsWithAnError_releasesTheConnectionItAcquired()
            throws Exception
    {
        final RowCountCheck mockRowCountCheck = Mockito.mock(RowCountCheck.class);
        Mockito.when(mockRowCountCheck.capture(Mockito.any()))
                .thenThrow(new AssertionError("capture boom"));
        tc.setRowCountCheck(mockRowCountCheck);

        assertThatThrownBy(tc::preTest)
                .as("The capture failure propagates unchanged.")
                .isInstanceOf(AssertionError.class).hasMessage("capture boom");

        final MockDatabaseConnection connection =
                (MockDatabaseConnection) databaseTester.getConnection();
        // the baseline capture acquired the shared connection, and preTest() failed before
        // setupData(), so no cleanupData() follows to release it
        connection.setExpectedCloseCalls(1);
        connection.verify();
    }

    @Test
    void testPostTest_testStepsFailed_skipsTheCheck() throws Exception
    {
        final RowCountCheck mockRowCountCheck = Mockito.mock(RowCountCheck.class);
        final RowCountSnapshot baseline =
                new RowCountSnapshot(Collections.singletonMap("ACCOUNT", 5));
        Mockito.when(mockRowCountCheck.capture(Mockito.any())).thenReturn(baseline);
        tc.setRowCountCheck(mockRowCountCheck);

        tc.preTest();
        tc.postTest(false);

        Mockito.verify(mockRowCountCheck, Mockito.never())
                .verify(Mockito.any(), Mockito.any());
    }

    @Test
    void testPostTest_verifyDataFailed_skipsTheRowCountCheckSoTheVerifyFailureIsThrown()
            throws Exception
    {
        final RowCountCheck mockRowCountCheck = Mockito.mock(RowCountCheck.class);
        final RowCountSnapshot baseline =
                new RowCountSnapshot(Collections.singletonMap("ACCOUNT", 5));
        Mockito.when(mockRowCountCheck.capture(Mockito.any())).thenReturn(baseline);
        final AssertionError verifyFailure = new AssertionError("verify boom");
        final DefaultPrepAndExpectedTestCase failingVerifyTc =
                new DefaultPrepAndExpectedTestCase(dataFileLoader, databaseTester)
                {
                    @Override
                    public void verifyData() throws Exception
                    {
                        throw verifyFailure;
                    }
                };
        failingVerifyTc.setRowCountCheck(mockRowCountCheck);
        failingVerifyTc.preTest();

        final Throwable thrown = catchThrowable(() -> failingVerifyTc.postTest());

        assertThat(thrown)
                .as("The comparison failure names what differs and is the finding to fix first, so"
                        + " a row count difference must not replace it.")
                .isSameAs(verifyFailure);
        Mockito.verify(mockRowCountCheck, Mockito.never())
                .verify(Mockito.any(), Mockito.any());
    }

    @Test
    void testCleanupData_rowCountChanged_throwsAndStillClosesTheConnection() throws Exception
    {
        final RowCountCheck mockRowCountCheck = Mockito.mock(RowCountCheck.class);
        final RowCountSnapshot baseline =
                new RowCountSnapshot(Collections.singletonMap("ACCOUNT_AUDIT", 0));
        Mockito.when(mockRowCountCheck.capture(Mockito.any())).thenReturn(baseline);
        final UnexpectedRowCountException failure = new UnexpectedRowCountException(
                Collections.singletonList(new RowCountDifference("ACCOUNT_AUDIT", 0, 3)));
        Mockito.doThrow(failure).when(mockRowCountCheck).verify(Mockito.any(), Mockito.any());
        tc.setRowCountCheck(mockRowCountCheck);
        tc.preTest();

        assertThat(catchThrowable(() -> tc.cleanupData()))
                .as("A row count difference detected during cleanup must propagate as-is,"
                        + " the same as any other cleanupData() failure.")
                .isSameAs(failure);

        final MockDatabaseConnection connection =
                (MockDatabaseConnection) databaseTester.getConnection();
        // the existing catch block in cleanupData() must still close the connection even
        // though the row count check, not the tear down operation, is what failed (#939)
        connection.setExpectedCloseCalls(1);
        connection.verify();
    }

    @Test
    void testCleanupData_testersListenerThrowsAnErrorOnConnectionRetrieved_propagatesItAndClosesTheConnection()
            throws Exception
    {
        // an Error, as opposed to an Exception, such as the AssertionError a listener asserting
        // on the connection it is handed throws
        final AssertionError listenerFailure = new AssertionError("listener assertion");
        final IOperationListener failingListener = Mockito.mock(IOperationListener.class);
        Mockito.doThrow(listenerFailure).when(failingListener)
                .connectionRetrieved(Mockito.any(IDatabaseConnection.class));
        databaseTester.setTearDownOperation(DatabaseOperation.DELETE_ALL);
        databaseTester.setOperationListener(failingListener);

        assertThat(catchThrowable(() -> tc.cleanupData()))
                .as("An Error thrown while tearing down must propagate unchanged.")
                .isSameAs(listenerFailure);

        final MockDatabaseConnection connection =
                (MockDatabaseConnection) databaseTester.getConnection();
        // the shared connection must be released for an Error as it is for an Exception
        connection.setExpectedCloseCalls(1);
        connection.verify();
    }

    @Test
    void testCleanupData_tearDownAndCloseThrowTheSameFailure_throwsItUnchanged() throws Exception
    {
        final RuntimeException sharedFailure = new RuntimeException("one failure for both");
        final IDatabaseConnection brokenConnection = Mockito.mock(IDatabaseConnection.class);
        final Connection brokenJdbcConnection = Mockito.mock(Connection.class);
        Mockito.when(brokenConnection.getConnection()).thenReturn(brokenJdbcConnection);
        Mockito.when(brokenConnection.getConfig()).thenReturn(new DatabaseConfig());
        Mockito.lenient().when(brokenJdbcConnection.getAutoCommit()).thenReturn(true);
        Mockito.doThrow(sharedFailure).when(brokenConnection).close();
        final IDatabaseTester brokenTester = new DefaultDatabaseTester(brokenConnection);
        brokenTester.setTearDownOperation(new DatabaseOperation()
        {
            @Override
            public void execute(final IDatabaseConnection connection, final IDataSet dataSet)
            {
                throw sharedFailure;
            }
        });
        final DefaultPrepAndExpectedTestCase brokenTc =
                new DefaultPrepAndExpectedTestCase(dataFileLoader, brokenTester);

        final Throwable thrown = catchThrowable(() -> brokenTc.cleanupData());

        assertThat(thrown)
                .as("A failure that both the tear down operation and closing the connection throw"
                        + " must be thrown as it is, not replaced by the IllegalArgumentException"
                        + " that adding a throwable to its own suppressed ones throws.")
                .isSameAs(sharedFailure);
        assertThat(thrown.getSuppressed())
                .as("A failure is not suppressed by itself.")
                .isEmpty();
    }

    @Test
    void testCleanupData_afterPostTestAlreadyVerifiedTheBaseline_doesNotVerifyTheSpentBaselineAgain()
            throws Exception
    {
        final RowCountCheck mockRowCountCheck = Mockito.mock(RowCountCheck.class);
        final RowCountSnapshot baseline =
                new RowCountSnapshot(Collections.singletonMap("ACCOUNT", 5));
        Mockito.when(mockRowCountCheck.capture(Mockito.any())).thenReturn(baseline);
        final UnexpectedRowCountException staleBaselineFailure = new UnexpectedRowCountException(
                Collections.singletonList(new RowCountDifference("ACCOUNT", 5, 8)));
        Mockito.doNothing().doThrow(staleBaselineFailure).when(mockRowCountCheck)
                .verify(Mockito.any(), Mockito.any());
        tc.setRowCountCheck(mockRowCountCheck);
        tc.preTest();
        tc.postTest();
        tc.setupData();

        assertThatCode(() -> tc.cleanupData())
                .as("A lifecycle that never captured a baseline of its own - the legacy setUp()"
                        + " and tearDown() hooks, or setupData() and cleanupData() called by"
                        + " hand - must not verify the previous test's spent baseline against"
                        + " its own row counts.")
                .doesNotThrowAnyException();
    }

    @Test
    void testCleanupData_testerReplacedAfterTheBaselineWasCaptured_doesNotVerifyTheOldTestersBaseline()
            throws Exception
    {
        final RowCountCheck mockRowCountCheck = Mockito.mock(RowCountCheck.class);
        final RowCountSnapshot baseline =
                new RowCountSnapshot(Collections.singletonMap("ACCOUNT", 5));
        Mockito.when(mockRowCountCheck.capture(Mockito.any())).thenReturn(baseline);
        final UnexpectedRowCountException otherDatabaseFailure = new UnexpectedRowCountException(
                Collections.singletonList(new RowCountDifference("ACCOUNT", 5, 8)));
        Mockito.lenient().doThrow(otherDatabaseFailure).when(mockRowCountCheck)
                .verify(Mockito.any(), Mockito.any());
        tc.setRowCountCheck(mockRowCountCheck);
        tc.preTest();
        tc.setDatabaseTester(new DefaultDatabaseTester(makeDatabaseConnection()));

        assertThatCode(() -> tc.cleanupData())
                .as("A baseline captured from the replaced tester's database says nothing about"
                        + " the new tester's, so cleanupData() must not verify it there.")
                .doesNotThrowAnyException();
    }

    @Test
    void testCleanupData_tearDownFails_doesNotVerifyTheBaselineInALaterCleanupData()
            throws Exception
    {
        final RowCountCheck mockRowCountCheck = Mockito.mock(RowCountCheck.class);
        final RowCountSnapshot baseline =
                new RowCountSnapshot(Collections.singletonMap("ACCOUNT", 5));
        Mockito.when(mockRowCountCheck.capture(Mockito.any())).thenReturn(baseline);
        tc.setRowCountCheck(mockRowCountCheck);
        tc.preTest();
        databaseTester.setTearDownOperation(new FailingDatabaseOperation());
        assertThatThrownBy(() -> tc.cleanupData())
                .as("The tear down failure must surface.")
                .isInstanceOf(DatabaseUnitException.class);
        databaseTester.setTearDownOperation(DatabaseOperation.NONE);

        tc.cleanupData();

        Mockito.verify(mockRowCountCheck, Mockito.never())
                .verify(Mockito.any(), Mockito.any());
    }

    @Test
    void testCleanupData_tearDownFailsAndCloseThrowsAnError_keepsTheTearDownFailureAndRestoresValues()
            throws Exception
    {
        final AssertionError closeError = new AssertionError("close asserted");
        final DatabaseConfig connectionConfig = new DatabaseConfig();
        final IDatabaseConnection brokenConnection = Mockito.mock(IDatabaseConnection.class);
        final Connection brokenJdbcConnection = Mockito.mock(Connection.class);
        Mockito.when(brokenConnection.getConnection()).thenReturn(brokenJdbcConnection);
        Mockito.when(brokenConnection.getConfig()).thenReturn(connectionConfig);
        Mockito.lenient().when(brokenJdbcConnection.getAutoCommit()).thenReturn(true);
        Mockito.doThrow(closeError).when(brokenConnection).close();
        final IDatabaseTester brokenTester = new DefaultDatabaseTester(brokenConnection);
        brokenTester.setTearDownOperation(new FailingDatabaseOperation());
        final DefaultPrepAndExpectedTestCase brokenTc =
                new DefaultPrepAndExpectedTestCase(dataFileLoader, brokenTester);
        brokenTc.setDatabaseConfigProperties(batchSizeProperties("50"));
        brokenTc.configureTest(new VerifyTableDefinition[] {}, new String[] {},
                new String[] {});

        final Throwable thrown = catchThrowable(() -> brokenTc.cleanupData());

        assertThat(thrown)
                .as("The tear down failure must stay the failure that surfaces, not be replaced"
                        + " by the Error from closing the connection.")
                .isInstanceOf(DatabaseUnitException.class);
        assertThat(thrown.getSuppressed())
                .as("The Error from closing the connection must ride along, not replace it.")
                .containsExactly(closeError);
        assertThat(connectionConfig.getProperty(DatabaseConfig.PROPERTY_BATCH_SIZE))
                .as("An Error from closing the connection must not skip putting back the"
                        + " property values the test replaced.")
                .isEqualTo(new DatabaseConfig().getProperty(DatabaseConfig.PROPERTY_BATCH_SIZE));
    }

    @Test
    void testConfigureTestThenSetupData_withCloseDisabledNoProvider_doesNotReacquireConnection()
            throws Exception
    {
        final IDatabaseTester spyDatabaseTester = Mockito.spy(databaseTester);
        tc.setDatabaseTester(spyDatabaseTester);
        tc.setCloseConnectionAfterTest(false);

        tc.configureTest(new VerifyTableDefinition[] {}, new String[] {},
                new String[] {});
        tc.setupData();

        // closeReusableConnection() must keep the connection field set (not
        // null it out) when it skips closing, or setupData() would silently
        // orphan the connection configureTest() acquired and open a second
        // one - a real leak for anyone who sets this flag without also
        // pairing a CachingConnectionProvider (#801)
        Mockito.verify(spyDatabaseTester, Mockito.times(1)).getConnection();
    }

    @Test
    void testMakeCompositeDataSet_withDataFiles_returnsDataSetWithMatchingTableNames()
            throws Exception
    {
        final String[] dataFiles = {PREP_DATA_FILE_NAME};

        final IDataSet actual = tc.makeCompositeDataSet(dataFiles, "test");

        final IDataSet expected = dataFileLoader.load(PREP_DATA_FILE_NAME);
        assertThat(actual.getTableNames())
                .as("Composite dataset table names do not match expected.")
                .isEqualTo(expected.getTableNames());
    }

    @Test
    void testApplyColumnFiltersBothNull_withNoFilters_returnsAllColumnsUnfiltered()
            throws DataSetException
    {
        final Column[] columns = {new Column("COL1", DataType.VARCHAR),
                new Column("COL2", DataType.VARCHAR),
                new Column("COL3", DataType.VARCHAR)};
        final ITable table = new DefaultTable("test_table", columns);
        final String[] excludeColumns = null;
        final String[] includeColumns = null;

        final ITable filtered =
                tc.applyColumnFilters(table, excludeColumns, includeColumns);

        assertThat(filtered.getTableMetaData().getColumns())
                .as("Columns should be unfiltered when both exclude and include are null.")
                .isEqualTo(columns);
    }

    @Test
    void testApplyColumnFilters_withEmptyIncludeColumns_keepsEveryColumn() throws DataSetException
    {
        final Column[] columns = {new Column("COL1", DataType.VARCHAR),
                new Column("COL2", DataType.VARCHAR)};
        final ITable table = new DefaultTable("test_table", columns);

        final ITable filtered = tc.applyColumnFilters(table, null, new String[] {});

        assertThat(filtered.getTableMetaData().getColumns())
                .as("An include filter with no patterns accepts every column, the same as null,"
                        + " so an empty array does not mean to compare nothing.")
                .isEqualTo(columns);
    }

    @Test
    void testVerifyData_withEmptyIncludeColumnsAndMismatch_comparesEveryColumn() throws Exception
    {
        final ITable expectedTable = makeAdditionalInfoTable("expectedName", "created");
        final ITable actualTable = makeAdditionalInfoTable("actualName", "created");

        final Throwable thrown = catchThrowable(() -> tc.verifyData(expectedTable, actualTable,
                null, new String[] {}, null, null, false));

        assertThat(thrown)
                .as("An empty include array includes every column, so the NAME mismatch must be"
                        + " found rather than nothing being compared.")
                .isInstanceOf(DbComparisonFailure.class);
    }

    @Test
    void testApplyColumnFiltersBothNotNull_withExcludeAndInclude_includeAppliesBeforeExclude()
            throws DataSetException
    {
        final Column[] columns = {new Column("COL1", DataType.VARCHAR),
                new Column("COL2", DataType.VARCHAR),
                new Column("COL3", DataType.VARCHAR)};
        final ITable table = new DefaultTable("test_table", columns);
        final String[] excludeColumns = {"COL1"};
        final String[] includeColumns = {"COL2"};

        final ITable filtered =
                tc.applyColumnFilters(table, excludeColumns, includeColumns);

        assertThat(filtered.getTableMetaData().getColumns())
                .as("Include is applied before exclude, so only the included COL2 should remain.")
                .containsExactly(new Column("COL2", DataType.VARCHAR));
    }

    private static final ValueComparer IGNORING_CASE = (expectedTable, actualTable, rowNum,
            columnName, dataType, expectedValue, actualValue) -> String.valueOf(expectedValue)
                    .equalsIgnoreCase(String.valueOf(actualValue)) ? null : "differs";

    private static DefaultTable makeIdAndCol1Table(final int firstId, final String firstCol1,
            final int secondId, final String secondCol1) throws DataSetException
    {
        final Column[] columns = {new Column("ID", DataType.INTEGER),
                new Column("COL1", DataType.VARCHAR)};
        final DefaultTable table = new DefaultTable("TEST_TABLE", columns);
        table.addRow(new Object[] {firstId, firstCol1});
        table.addRow(new Object[] {secondId, secondCol1});
        return table;
    }

    /**
     * An actual table of a database-generated {@code ID} column that leads and a {@code NAME}
     * column, whose generated ids are in the opposite order to the names.
     */
    private static DefaultTable makeLeadingIdActualTable() throws DataSetException
    {
        final Column[] columns = {new Column("ID", DataType.BIGINT),
                new Column("NAME", DataType.VARCHAR)};
        final DefaultTable table = new DefaultTable("ACCOUNT", columns);
        table.addRow(new Object[] {7L, "b"});
        table.addRow(new Object[] {8L, "a"});
        return table;
    }

    /**
     * An expected table of the columns of {@link #makeLeadingIdActualTable()} that holds a
     * pattern in its {@code ID} column, as a dataset file does, and whose columns are untyped.
     */
    private static DefaultTable makeLeadingIdExpectedTable(final String firstIdPattern,
            final String secondIdPattern) throws DataSetException
    {
        final Column[] columns = {new Column("ID", DataType.UNKNOWN),
                new Column("NAME", DataType.UNKNOWN)};
        final DefaultTable table = new DefaultTable("ACCOUNT", columns);
        table.addRow(new Object[] {firstIdPattern, "a"});
        table.addRow(new Object[] {secondIdPattern, "b"});
        return table;
    }

    /**
     * An actual table of a leading {@code ID} column, a {@code NOTE} column that an expected
     * table leaves out, and a {@code NAME} column, whose notes are in the order of the ids and
     * whose names are in the opposite order.
     */
    private static DefaultTable makeLeadingIdNoteAndNameActualTable() throws DataSetException
    {
        final Column[] columns = {new Column("ID", DataType.BIGINT),
                new Column("NOTE", DataType.VARCHAR), new Column("NAME", DataType.VARCHAR)};
        final DefaultTable table = new DefaultTable("ACCOUNT", columns);
        table.addRow(new Object[] {7L, "y", "b"});
        table.addRow(new Object[] {8L, "z", "a"});
        return table;
    }

    /** An actual table of two rows that tie on {@code NAME}, whose {@code ID}s are numbers. */
    private static DefaultTable makeTiedNamesActualTable() throws DataSetException
    {
        final Column[] columns = {new Column("ID", DataType.BIGINT),
                new Column("NAME", DataType.VARCHAR)};
        final DefaultTable table = new DefaultTable("ACCOUNT", columns);
        table.addRow(new Object[] {1L, "a"});
        table.addRow(new Object[] {2L, "a"});
        return table;
    }

    /**
     * An expected table of the columns of {@link #makeTiedNamesActualTable()} that holds a
     * pattern in its {@code ID} column, as a dataset file does, and whose columns are untyped.
     */
    private static DefaultTable makeTiedNamesExpectedTable(final String firstIdPattern,
            final String secondIdPattern) throws DataSetException
    {
        final Column[] columns = {new Column("ID", DataType.UNKNOWN),
                new Column("NAME", DataType.UNKNOWN)};
        final DefaultTable table = new DefaultTable("ACCOUNT", columns);
        table.addRow(new Object[] {firstIdPattern, "a"});
        table.addRow(new Object[] {secondIdPattern, "a"});
        return table;
    }

    private static DefaultTable makeCol1Table(final String firstCol1, final String secondCol1)
            throws DataSetException
    {
        final Column[] columns = {new Column("COL1", DataType.VARCHAR)};
        final DefaultTable table = new DefaultTable("TEST_TABLE", columns);
        table.addRow(new Object[] {firstCol1});
        table.addRow(new Object[] {secondCol1});
        return table;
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

    private static DefaultTable makeAdditionalInfoTable(final String name, final String createdAt)
            throws DataSetException
    {
        final Column[] columns = {new Column("ID", DataType.VARCHAR),
                new Column("NAME", DataType.VARCHAR), new Column("CREATED_AT", DataType.VARCHAR),
                new Column("CODE", DataType.VARCHAR)};
        final DefaultTable table = new DefaultTable("TEST_TABLE", columns);
        table.addRow(new Object[] {"1", name, createdAt, "c"});
        return table;
    }

    private static Properties uninstantiableDataTypeFactoryProperties()
    {
        final Properties properties = new Properties();
        properties.setProperty("datatypeFactory", UninstantiableDataTypeFactory.class.getName());
        return properties;
    }

    private static Properties batchSizeProperties(final String batchSize)
    {
        final Properties properties = new Properties();
        properties.setProperty("batchSize", batchSize);
        return properties;
    }

    /**
     * A data type factory whose constructor throws, so a property value naming it passes the
     * check of the value and fails when it is applied.
     */
    public static class UninstantiableDataTypeFactory extends DefaultDataTypeFactory
    {
        /** Fails, as a constructor of a factory that cannot be created would. */
        public UninstantiableDataTypeFactory()
        {
            throw new UnsupportedOperationException("This data type factory cannot be created.");
        }
    }

    /** Data type factory that counts how often a property value instantiates it. */
    public static class CountingDataTypeFactory extends DefaultDataTypeFactory
    {
        private static final AtomicInteger INSTANCE_COUNT = new AtomicInteger();

        public CountingDataTypeFactory()
        {
            INSTANCE_COUNT.incrementAndGet();
        }

        static void resetInstanceCount()
        {
            INSTANCE_COUNT.set(0);
        }

        static int getInstanceCount()
        {
            return INSTANCE_COUNT.get();
        }
    }

    /** Tester that hands out a new connection on every call, as a pool or a JDBC URL does. */
    private static final class FreshConnectionDatabaseTester extends AbstractDatabaseTester
    {
        private final Callable<IDatabaseConnection> connectionFactory;
        private final List<IDatabaseConnection> handedOut = new ArrayList<>();

        private FreshConnectionDatabaseTester(final Callable<IDatabaseConnection> connectionFactory)
        {
            this.connectionFactory = connectionFactory;
        }

        @Override
        public IDatabaseConnection getConnection() throws Exception
        {
            final IDatabaseConnection connection = connectionFactory.call();
            handedOut.add(connection);
            return connection;
        }

        private List<IDatabaseConnection> getHandedOut()
        {
            return handedOut;
        }
    }

    private static final class FailingDatabaseOperation extends DatabaseOperation
    {
        private final DatabaseUnitException failure;

        private FailingDatabaseOperation()
        {
            this(new DatabaseUnitException("Tear down failed on purpose."));
        }

        private FailingDatabaseOperation(final DatabaseUnitException failure)
        {
            this.failure = failure;
        }

        @Override
        public void execute(final IDatabaseConnection connection, final IDataSet dataSet)
                throws DatabaseUnitException
        {
            throw failure;
        }
    }

    private static final class RecordingBatchSizeOperation extends DatabaseOperation
    {
        private Object batchSize;

        @Override
        public void execute(final IDatabaseConnection connection, final IDataSet dataSet)
                throws DatabaseUnitException
        {
            batchSize = connection.getConfig().getProperty(DatabaseConfig.PROPERTY_BATCH_SIZE);
        }

        private Object getBatchSize()
        {
            return batchSize;
        }
    }

    private static final class BatchSizeSettingListener implements IOperationListener
    {
        private final int batchSize;

        private BatchSizeSettingListener(final int batchSize)
        {
            this.batchSize = batchSize;
        }

        @Override
        public void connectionRetrieved(final IDatabaseConnection connection)
        {
            connection.getConfig().setProperty(DatabaseConfig.PROPERTY_BATCH_SIZE, batchSize);
        }

        @Override
        public void operationSetUpFinished(final IDatabaseConnection connection)
        {
            // nothing to do
        }

        @Override
        public void operationTearDownFinished(final IDatabaseConnection connection)
        {
            // nothing to do
        }
    }

    /** Enables the row count check on every connection it is told about, as a user listener may. */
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
            // nothing to do
        }

        @Override
        public void operationTearDownFinished(final IDatabaseConnection connection)
        {
            // nothing to do
        }
    }

    /**
     * A spy of the mock connection whose dataset lists the table LEAKY, and which counts no rows
     * in it the first time it is asked and one row every time after, as when a test leaves a
     * row behind.
     */
    private MockDatabaseConnection makeConnectionWhoseTableGainsARow() throws Exception
    {
        final MockDatabaseConnection spied =
                Mockito.spy((MockDatabaseConnection) makeDatabaseConnection());
        spied.setupDataSet(new DefaultTable("LEAKY"));
        Mockito.lenient().doReturn(0).doReturn(1).when(spied).getRowCount("LEAKY");
        return spied;
    }

    private static RowCountCheck makeMockRowCountCheckWithABaseline() throws Exception
    {
        final RowCountCheck mockRowCountCheck = Mockito.mock(RowCountCheck.class);
        final RowCountSnapshot baseline =
                new RowCountSnapshot(Collections.singletonMap("ACCOUNT", 5));
        Mockito.when(mockRowCountCheck.capture(Mockito.any())).thenReturn(baseline);
        return mockRowCountCheck;
    }

    private DefaultPrepAndExpectedTestCase makeCheckedTestCaseWhoseTableGainsARow()
            throws Exception
    {
        final MockDatabaseConnection connectionGainingARow = makeConnectionWhoseTableGainsARow();
        final DefaultPrepAndExpectedTestCase testCase = new DefaultPrepAndExpectedTestCase(
                dataFileLoader, new DefaultDatabaseTester(connectionGainingARow));
        testCase.setRowCountCheckOverride(new RowCountCheckOverride(true, new String[0]));
        return testCase;
    }

    private static DefaultPrepAndExpectedTestCase makeTestCaseWithListener(
            final IOperationListener ownListener, final DataFileLoader loader,
            final IDatabaseTester tester)
    {
        return new DefaultPrepAndExpectedTestCase(loader, tester)
        {
            @Override
            protected IOperationListener getOperationListener()
            {
                return ownListener;
            }
        };
    }

    private DefaultPrepAndExpectedTestCase makeTestCaseWithListener(
            final IOperationListener ownListener)
    {
        return makeTestCaseWithListener(ownListener, dataFileLoader, databaseTester);
    }

    /**
     * Records the connections and the tables of the datasets an operation runs on.
     */
    private static final class ConnectionRecordingOperation extends DatabaseOperation
    {
        private final List<IDatabaseConnection> connections = new ArrayList<>();
        private final List<List<String>> tableNames = new ArrayList<>();

        @Override
        public void execute(final IDatabaseConnection connection, final IDataSet dataSet)
                throws DatabaseUnitException
        {
            connections.add(connection);
            tableNames.add(Arrays.asList(dataSet.getTableNames()));
        }

        private List<IDatabaseConnection> getConnections()
        {
            return connections;
        }

        private List<List<String>> getTableNames()
        {
            return tableNames;
        }
    }

    private static final class RecordingDatabaseOperation extends DatabaseOperation
    {
        private final List<List<String>> executedTableNames = new ArrayList<>();

        @Override
        public void execute(final IDatabaseConnection connection, final IDataSet dataSet)
                throws DatabaseUnitException
        {
            executedTableNames.add(Arrays.asList(dataSet.getTableNames()));
        }

        private List<List<String>> getExecutedTableNames()
        {
            return executedTableNames;
        }
    }

    /**
     * A real {@link JdbcDatabaseTester}, so the code under test sees the real class and its
     * real answer to isReusingConnection(), whose getConnection() hands out {@code returned}
     * instead of opening a database connection.
     */
    private static JdbcDatabaseTester makeJdbcDatabaseTesterReturning(
            final IDatabaseConnection returned, final CachingConnectionProvider provider)
            throws Exception
    {
        final JdbcDatabaseTester jdbcTester = Mockito.spy(new JdbcDatabaseTester("org.h2.Driver",
                "jdbc:h2:mem:left_open_connection_wiring", null, null, null, provider));
        Mockito.doReturn(returned).when(jdbcTester).getConnection();
        return jdbcTester;
    }

    private IDatabaseTester makeDatabaseTester() throws Exception
    {
        final IDatabaseConnection databaseConnection = makeDatabaseConnection();
        return new DefaultDatabaseTester(databaseConnection);
    }

    protected IDatabaseConnection makeDatabaseConnection() throws Exception
    {
        return configured(new MockDatabaseConnection());
    }

    /**
     * Sets up {@code mockDbConnection} as {@link #makeDatabaseConnection()} sets up the one it
     * makes.
     */
    private <T extends MockDatabaseConnection> T configured(final T mockDbConnection)
            throws Exception
    {
        final MockStatementFactory mockStatementFactory =
                new MockStatementFactory();
        final IBatchStatement mockBatchStatement = new MockBatchStatement();
        mockStatementFactory.setupStatement(mockBatchStatement);

        mockDbConnection.setupConnection(mockConnection);
        mockDbConnection.setupStatementFactory(mockStatementFactory);
        // the supported case: an autocommit connection. Individual tests
        // re-stub this to false to exercise the non-autocommit warning.
        Mockito.lenient().when(mockConnection.getAutoCommit()).thenReturn(true);

        final DatabaseConfig config = mockDbConnection.getConfig();
        config.setFeature(DatabaseConfig.FEATURE_CASE_SENSITIVE_TABLE_NAMES,
                true);

        return mockDbConnection;
    }

    /**
     * A connection whose {@code close()} counts the call and then throws the given failure,
     * whether an {@link SQLException} or an {@link Error}.
     */
    private static class CloseFailingDatabaseConnection extends MockDatabaseConnection
    {
        private final Throwable closeFailure;

        CloseFailingDatabaseConnection(final Throwable closeFailure)
        {
            this.closeFailure = closeFailure;
        }

        @Override
        public void close() throws SQLException
        {
            super.close();
            if (closeFailure instanceof SQLException)
            {
                throw (SQLException) closeFailure;
            }
            throw (Error) closeFailure;
        }
    }
}
