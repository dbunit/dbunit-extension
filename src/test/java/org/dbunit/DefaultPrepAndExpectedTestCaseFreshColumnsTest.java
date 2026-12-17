package org.dbunit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.StringReader;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;

import org.dbunit.database.CachedResultSetTableFactory;
import org.dbunit.database.DatabaseConfig;
import org.dbunit.database.IDatabaseConnection;
import org.dbunit.database.IResultSetTable;
import org.dbunit.database.IResultSetTableFactory;
import org.dbunit.database.InMemoryDatabaseConnection;
import org.dbunit.dataset.Column;
import org.dbunit.dataset.DataSetException;
import org.dbunit.dataset.IDataSet;
import org.dbunit.dataset.ITable;
import org.dbunit.dataset.ITableMetaData;
import org.dbunit.dataset.xml.FlatXmlDataSetBuilder;
import org.dbunit.util.fileloader.FlatXmlDataFileLoader;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Tests that {@link DefaultPrepAndExpectedTestCase} verifies a table by the
 * columns it has in the database at that time, in H2, with
 * {@link VerifyTableDefinition#isSortOnFilteredColumnsOnly()} too, which selects
 * the compared columns by name: a column of a type the default data type
 * factory does not know, a column added after the set up read the table, and a
 * column named as a reserved word or in mixed case.
 *
 * @since 3.6.0
 */
class DefaultPrepAndExpectedTestCaseFreshColumnsTest
{
    private static final String PREP_U = "<dataset><U/></dataset>";
    private static final String EXPECTED_U_TWO_ROWS_IN_REVERSE = "<dataset>"
            + "<U ID='2' IV='INTERVAL &apos;3&apos; DAY'/>"
            + "<U ID='1' IV='INTERVAL &apos;2&apos; DAY'/></dataset>";
    private static final String INSERT_U_TWO_ROWS = "INSERT INTO U (ID, IV)"
            + " VALUES (1, INTERVAL '2' DAY), (2, INTERVAL '3' DAY)";
    private static final String INSERT_U_CHANGED_ROW = "INSERT INTO U (ID, IV)"
            + " VALUES (1, INTERVAL '2' DAY), (2, INTERVAL '4' DAY)";
    private static final String PREP_S = "<dataset><S ID='1'/><S ID='2'/></dataset>";
    private static final String EXPECTED_S_TWO_ROWS_IN_REVERSE = "<dataset>"
            + "<S ID='2' NAME='x'/><S ID='1' NAME='x'/></dataset>";
    private static final String ADD_NAME_TO_S =
            "ALTER TABLE S ADD COLUMN NAME VARCHAR(20) DEFAULT 'x'";

    private IDatabaseConnection connection;
    private DefaultPrepAndExpectedTestCase testCase;

    @BeforeEach
    void setUp() throws Exception
    {
        connection = InMemoryDatabaseConnection.create();
        try (Statement statement = connection.getConnection().createStatement())
        {
            statement.execute("CREATE TABLE U (ID INT PRIMARY KEY, IV INTERVAL DAY, G GEOMETRY,"
                    + " OTHER VARCHAR(10))");
            statement.execute("CREATE TABLE S (ID INT PRIMARY KEY, OTHER VARCHAR(10))");
            statement.execute(
                    "CREATE TABLE Q1 (ID INT PRIMARY KEY, \"VALUE\" INT, OTHER VARCHAR(10))");
            statement.execute("CREATE TABLE Q2 (ID INT PRIMARY KEY,"
                    + " \"mixedCase\" VARCHAR(10), OTHER VARCHAR(10))");
        }
        final IDatabaseTester databaseTester = new DefaultDatabaseTester(connection);
        testCase = new DefaultPrepAndExpectedTestCase(new FlatXmlDataFileLoader(),
                databaseTester);
    }

    @AfterEach
    void tearDown() throws Exception
    {
        connection.close();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void testVerifyData_includeOfColumnOfUnknownType_passesAndComparesTheColumn(
            final boolean sortOnFilteredColumnsOnly) throws Exception
    {
        final VerifyTableDefinition definition = definition("U",
                new String[] {}, new String[] {"ID", "IV"}, sortOnFilteredColumnsOnly);

        assertThatCode(() -> verify(PREP_U, EXPECTED_U_TWO_ROWS_IN_REVERSE, definition,
                INSERT_U_TWO_ROWS))
                        .as("An include name of a column of a type the data type factory does not"
                                + " know names a column of the table.")
                        .doesNotThrowAnyException();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void testVerifyData_includeOfColumnOfUnknownTypeWithChangedValue_failsTheComparison(
            final boolean sortOnFilteredColumnsOnly) throws Exception
    {
        final VerifyTableDefinition definition = definition("U",
                new String[] {}, new String[] {"ID", "IV"}, sortOnFilteredColumnsOnly);

        assertThatThrownBy(() -> verify(PREP_U, EXPECTED_U_TWO_ROWS_IN_REVERSE, definition,
                INSERT_U_CHANGED_ROW))
                        .as("The column of the unknown type is compared, so its changed value"
                                + " fails.")
                        .isInstanceOf(AssertionError.class)
                        .hasMessageContaining("IV");
    }

    @Test
    void testVerifyData_sortOnFilteredColumnsOnlyOnTableWithPrimaryKey_projectionKeepsTheKeyForTheOrder()
            throws Exception
    {
        final RecordingKeysResultSetTableFactory recording =
                new RecordingKeysResultSetTableFactory();
        connection.getConfig().setProperty(
                DatabaseConfig.PROPERTY_RESULTSET_TABLE_FACTORY, recording);
        final VerifyTableDefinition definition = definition("U",
                new String[] {"G", "OTHER"}, new String[] {}, true);

        verify(PREP_U, EXPECTED_U_TWO_ROWS_IN_REVERSE, definition, INSERT_U_TWO_ROWS);

        assertThat(recording.getRequestedPrimaryKeyNames())
                .as("The select of the compared columns must be ordered by the table's primary"
                        + " key as the select of the whole table is.")
                .containsExactly(Arrays.asList("ID"));
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void testVerifyData_includeOfColumnTheStepAdds_passesAndComparesTheColumn(
            final boolean sortOnFilteredColumnsOnly) throws Exception
    {
        final VerifyTableDefinition definition = definition("S",
                new String[] {}, new String[] {"ID", "NAME"}, sortOnFilteredColumnsOnly);

        assertThatCode(() -> verify(PREP_S, EXPECTED_S_TWO_ROWS_IN_REVERSE, definition,
                ADD_NAME_TO_S))
                        .as("A column that the test step adds is a column of the table the"
                                + " comparison reads, although the set up read the table"
                                + " before.")
                        .doesNotThrowAnyException();
    }

    @Test
    void testVerifyData_sortOnFilteredColumnsOnlyWithoutJdbcConnection_passesOnTheWholeTable()
            throws Exception
    {
        final ITable wholeTable =
                dataSet("<dataset><S ID='1' OTHER='a'/></dataset>").getTable("S");
        final IDatabaseConnection withoutJdbcConnection = mock(IDatabaseConnection.class);
        when(withoutJdbcConnection.createTable("S")).thenReturn(wholeTable);
        testCase.setExpectedDs(dataSet("<dataset><S ID='1'/></dataset>"));
        final VerifyTableDefinition definition =
                definition("S", new String[] {"OTHER"}, new String[] {}, true);

        assertThatCode(() -> testCase.verifyData(withoutJdbcConnection, definition))
                .as("With no JDBC connection to read the columns through, the whole table must"
                        + " be loaded as in the default mode.")
                .doesNotThrowAnyException();
    }

    @Test
    void testVerifyData_sortOnFilteredColumnsOnlyWithEveryColumnExcluded_readsTheTableAndPasses()
            throws Exception
    {
        final VerifyTableDefinition definition = new VerifyTableDefinition("S",
                new String[] {"*"}, null, null, null, true);

        assertThatCode(() -> verify(PREP_S, PREP_S, definition, null))
                .as("With no column left to compare, dbUnit reads the whole table to compare the"
                        + " row count, as a query needs a column to select.")
                .doesNotThrowAnyException();
    }

    @ParameterizedTest
    @CsvSource({"false, true", "true, false"})
    void testVerifyData_includeLeavesOutColumnAndRowDiffers_rowInfoListsItOnlyWhenItIsSelected(
            final boolean sortOnFilteredColumnsOnly, final boolean isListed) throws Exception
    {
        final VerifyTableDefinition definition = definition("Q1",
                new String[] {}, new String[] {"VALUE"}, sortOnFilteredColumnsOnly);

        final Throwable failure = catchThrowable(() -> verify("<dataset><Q1/></dataset>",
                "<dataset><Q1 ID='1' VALUE='7' OTHER='a'/></dataset>", definition,
                "INSERT INTO Q1 (ID, \"VALUE\", OTHER) VALUES (1, 8, 'a')"));

        assertThat(failure).as("The compared column differs, so the verification must fail.")
                .isInstanceOf(AssertionError.class);
        assertThat(failure.getMessage().contains("OTHER"))
                .as("The additional row info of '%s' can list a column that the include names"
                        + " leave out only when the verification selects it.",
                        failure.getMessage())
                .isEqualTo(isListed);
    }

    static Stream<Arguments> quotedColumnTables()
    {
        return Stream.of(
                Arguments.of("Q1", "VALUE",
                        "INSERT INTO Q1 (ID, \"VALUE\", OTHER) VALUES (1, 7, 'a')",
                        "INSERT INTO Q1 (ID, \"VALUE\", OTHER) VALUES (1, 8, 'a')",
                        "<dataset><Q1 ID='1' VALUE='7' OTHER='a'/></dataset>"),
                Arguments.of("Q2", "mixedCase",
                        "INSERT INTO Q2 (ID, \"mixedCase\", OTHER) VALUES (1, 'x', 'a')",
                        "INSERT INTO Q2 (ID, \"mixedCase\", OTHER) VALUES (1, 'y', 'a')",
                        "<dataset><Q2 ID='1' mixedCase='x' OTHER='a'/></dataset>"));
    }

    @ParameterizedTest
    @MethodSource("quotedColumnTables")
    void testVerifyData_sortOnFilteredColumnsOnlyWithNoFilterOnQuotedColumn_passesSelectingEveryColumn(
            final String tableName, final String columnName, final String insertSql,
            final String changedInsertSql, final String expectedXml) throws Exception
    {
        final RecordingKeysResultSetTableFactory recording =
                new RecordingKeysResultSetTableFactory();
        connection.getConfig().setProperty(
                DatabaseConfig.PROPERTY_RESULTSET_TABLE_FACTORY, recording);
        final VerifyTableDefinition definition =
                definition(tableName, new String[] {}, new String[] {}, true);

        verify("<dataset><" + tableName + "/></dataset>", expectedXml, definition, insertSql);

        assertThat(recording.getRequestedPrimaryKeyNames())
                .as("Nothing is filtered out, so naming the columns would save nothing and must"
                        + " not be done: every column is selected as the default mode does.")
                .isEmpty();
    }

    @ParameterizedTest
    @MethodSource("quotedColumnTables")
    void testVerifyData_sortOnFilteredColumnsOnlyWithNoFilterOnQuotedColumnWithChangedValue_fails(
            final String tableName, final String columnName, final String insertSql,
            final String changedInsertSql, final String expectedXml) throws Exception
    {
        final VerifyTableDefinition definition =
                definition(tableName, new String[] {}, new String[] {}, true);

        assertThatThrownBy(() -> verify("<dataset><" + tableName + "/></dataset>", expectedXml,
                definition, changedInsertSql))
                        .as("The quoted column is compared, so its changed value fails.")
                        .isInstanceOf(AssertionError.class)
                        .hasMessageContaining(columnName);
    }

    @ParameterizedTest
    @MethodSource("quotedColumnTables")
    void testVerifyData_sortOnFilteredColumnsOnlyWithExcludeOnQuotedColumn_passesSelectingTheQuotedColumn(
            final String tableName, final String columnName, final String insertSql,
            final String changedInsertSql, final String expectedXml) throws Exception
    {
        final RecordingKeysResultSetTableFactory recording =
                new RecordingKeysResultSetTableFactory();
        connection.getConfig().setProperty(
                DatabaseConfig.PROPERTY_RESULTSET_TABLE_FACTORY, recording);
        final VerifyTableDefinition definition = definition(tableName,
                new String[] {"OTHER"}, new String[] {}, true);

        verify("<dataset><" + tableName + "/></dataset>", expectedXml, definition, insertSql);

        assertThat(recording.getRequestedPrimaryKeyNames())
                .as("A column is filtered out, so the compared columns are selected by name,"
                        + " the reserved word or mixed case one quoted as stored.")
                .containsExactly(Arrays.asList("ID"));
    }

    @ParameterizedTest
    @MethodSource("quotedColumnTables")
    void testVerifyData_sortOnFilteredColumnsOnlyWithExcludeOnQuotedColumnWithChangedValue_fails(
            final String tableName, final String columnName, final String insertSql,
            final String changedInsertSql, final String expectedXml) throws Exception
    {
        final VerifyTableDefinition definition = definition(tableName,
                new String[] {"OTHER"}, new String[] {}, true);

        assertThatThrownBy(() -> verify("<dataset><" + tableName + "/></dataset>", expectedXml,
                definition, changedInsertSql))
                        .as("The quoted column is selected and compared, so its changed value"
                                + " fails.")
                        .isInstanceOf(AssertionError.class)
                        .hasMessageContaining(columnName);
    }

    @ParameterizedTest
    @MethodSource("quotedColumnTables")
    void testVerifyData_sortOnFilteredColumnsOnlyWithExcludeAndEscapePattern_passesWithThePattern(
            final String tableName, final String columnName, final String insertSql,
            final String changedInsertSql, final String expectedXml) throws Exception
    {
        connection.getConfig().setProperty(DatabaseConfig.PROPERTY_ESCAPE_PATTERN, "\"?\"");
        final VerifyTableDefinition definition = definition(tableName,
                new String[] {"OTHER"}, new String[] {}, true);

        assertThatCode(() -> verify("<dataset><" + tableName + "/></dataset>", expectedXml,
                definition, insertSql))
                        .as("The escape pattern escapes the column names as it always has.")
                        .doesNotThrowAnyException();
    }

    private static VerifyTableDefinition definition(final String tableName,
            final String[] excludeColumns, final String[] includeColumns,
            final boolean sortOnFilteredColumnsOnly)
    {
        return new VerifyTableDefinition(tableName, excludeColumns, includeColumns, null, null,
                sortOnFilteredColumnsOnly);
    }

    private void verify(final String prepXml, final String expectedXml,
            final VerifyTableDefinition definition, final String stepSql) throws Exception
    {
        testCase.setPrepDs(dataSet(prepXml));
        testCase.setExpectedDs(dataSet(expectedXml));
        testCase.setVerifyTableDefs(new VerifyTableDefinition[] {definition});
        testCase.setupData();
        if (stepSql != null)
        {
            final Connection jdbcConnection = connection.getConnection();
            try (Statement statement = jdbcConnection.createStatement())
            {
                statement.execute(stepSql);
            }
        }

        testCase.verifyData();
    }

    private static IDataSet dataSet(final String xml) throws Exception
    {
        return new FlatXmlDataSetBuilder().build(new StringReader(xml));
    }

    private static final class RecordingKeysResultSetTableFactory implements IResultSetTableFactory
    {
        private final IResultSetTableFactory delegate = new CachedResultSetTableFactory();
        private final List<List<String>> requestedPrimaryKeyNames = new ArrayList<>();

        List<List<String>> getRequestedPrimaryKeyNames()
        {
            return requestedPrimaryKeyNames;
        }

        @Override
        public IResultSetTable createTable(final String tableName, final String selectStatement,
                final IDatabaseConnection connection) throws SQLException, DataSetException
        {
            return delegate.createTable(tableName, selectStatement, connection);
        }

        @Override
        public IResultSetTable createTable(final ITableMetaData metaData,
                final IDatabaseConnection connection) throws SQLException, DataSetException
        {
            final List<String> primaryKeyNames = new ArrayList<>();
            for (final Column primaryKey : metaData.getPrimaryKeys())
            {
                primaryKeyNames.add(primaryKey.getColumnName());
            }
            requestedPrimaryKeyNames.add(primaryKeyNames);
            return delegate.createTable(metaData, connection);
        }

        @Override
        public IResultSetTable createTable(final String tableName,
                final PreparedStatement preparedStatement, final IDatabaseConnection connection)
                throws SQLException, DataSetException
        {
            return delegate.createTable(tableName, preparedStatement, connection);
        }
    }
}
