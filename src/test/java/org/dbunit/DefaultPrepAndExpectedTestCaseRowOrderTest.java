package org.dbunit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.StringReader;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeSet;

import org.dbunit.assertion.DbComparisonFailure;
import org.dbunit.assertion.DiffCollectingFailureHandler;
import org.dbunit.assertion.Difference;
import org.dbunit.assertion.comparer.value.ValueComparer;
import org.dbunit.assertion.comparer.value.ValueComparers;
import org.dbunit.dataset.Column;
import org.dbunit.dataset.DataSetException;
import org.dbunit.dataset.DefaultDataSet;
import org.dbunit.dataset.DefaultTable;
import org.dbunit.dataset.IDataSet;
import org.dbunit.dataset.ITable;
import org.dbunit.dataset.ReplacementDataSet;
import org.dbunit.dataset.csv.CsvDataSet;
import org.dbunit.dataset.csv.CsvDataSetWriter;
import org.dbunit.dataset.datatype.DataType;
import org.dbunit.dataset.excel.XlsDataSet;
import org.dbunit.dataset.json.JsonDataSet;
import org.dbunit.dataset.xml.FlatXmlDataSet;
import org.dbunit.dataset.xml.FlatXmlDataSetBuilder;
import org.dbunit.dataset.xml.XmlDataSet;
import org.dbunit.dataset.yaml.YamlDataSet;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Covers which expected row {@link DefaultPrepAndExpectedTestCase} compares with which actual row:
 * it sorts both tables by the columns that the expected table declares, in the order in which the
 * expected table declares them.
 * <p>
 * The tables model the usual expected file. It numbers its rows from 1 in the {@code ID} column,
 * bounds the {@code CREATED} timestamp from below, and gives only a part of the {@code CODE}. The
 * actual rows hold generated ids in the same order, while every other column is in an order of its
 * own, so a sort that does not start with the ids pairs the wrong rows.
 */
class DefaultPrepAndExpectedTestCaseRowOrderTest
{
    private static final String TABLE_NAME = "ACCOUNT";

    /** More than 9 rows, so that ids sorted as text are in another order than as numbers. */
    private static final int ROW_COUNT = 11;

    private static final long FIRST_ACTUAL_ID = 41;

    private static final String[] ID_FIRST_IN_DATABASE =
            {"ID", "NOTE", "CREATED", "CODE", "NAME", "QTY"};

    private static final String[] ID_NOT_FIRST_IN_DATABASE =
            {"CREATED", "NOTE", "CODE", "ID", "NAME", "QTY"};

    private static final String[] EXPECTED_ID_FIRST = {"ID", "CREATED", "CODE", "NAME", "QTY"};

    private static final String[] EXCLUDE_NOTE = {"NOTE"};

    private final DefaultPrepAndExpectedTestCase tc = new DefaultPrepAndExpectedTestCase();

    @TempDir
    File tempDir;

    /** The ways in which a test verifies the generated id that its expected file numbers. */
    enum IdCheck
    {
        GREATER_THAN_OR_EQUAL(ValueComparers.isActualGreaterThanOrEqualToExpected),
        NOT_NULL(ValueComparers.isActualNotNullValueComparer);

        private final ValueComparer valueComparer;

        IdCheck(final ValueComparer valueComparer)
        {
            this.valueComparer = valueComparer;
        }
    }

    /** The dataset formats that an expected file can have. */
    enum Format
    {
        FLAT_XML, FULL_XML, JSON, YAML, CSV, XLS
    }

    @ParameterizedTest
    @CsvSource({"GREATER_THAN_OR_EQUAL, false", "GREATER_THAN_OR_EQUAL, true", "NOT_NULL, false",
            "NOT_NULL, true"})
    void testVerifyData_numberedIdFirstInBothTablesAndAnOmittedColumn_passes(final IdCheck idCheck,
            final boolean sortOnFilteredColumnsOnly) throws Exception
    {
        final ITable actualTable = makeActualTable(ID_FIRST_IN_DATABASE);
        final ITable expectedTable = makeExpectedTable(EXPECTED_ID_FIRST);

        assertThatCode(() -> tc.verifyData(expectedTable, actualTable, EXCLUDE_NOTE, null, null,
                makeComparers(idCheck), sortOnFilteredColumnsOnly))
                        .as("The numbered ids must pair each expected row with its actual row.")
                        .doesNotThrowAnyException();
    }

    @ParameterizedTest
    @CsvSource({"GREATER_THAN_OR_EQUAL, false", "GREATER_THAN_OR_EQUAL, true", "NOT_NULL, false",
            "NOT_NULL, true"})
    void testVerifyData_numberedIdFirstInTheExpectedTableOnly_passes(final IdCheck idCheck,
            final boolean sortOnFilteredColumnsOnly) throws Exception
    {
        final ITable actualTable = makeActualTable(ID_NOT_FIRST_IN_DATABASE);
        final ITable expectedTable = makeExpectedTable(EXPECTED_ID_FIRST);

        assertThatCode(() -> tc.verifyData(expectedTable, actualTable, EXCLUDE_NOTE, null, null,
                makeComparers(idCheck), sortOnFilteredColumnsOnly))
                        .as("The expected table's column order must sort both tables, not the"
                                + " database's, which starts with the CREATED bound.")
                        .doesNotThrowAnyException();
    }

    @Test
    void testVerifyData_numberedIdFirstAndExcluded_passes() throws Exception
    {
        final ITable actualTable = makeActualTable(ID_NOT_FIRST_IN_DATABASE);
        final ITable expectedTable = makeExpectedTable(EXPECTED_ID_FIRST);

        assertThatCode(() -> tc.verifyData(expectedTable, actualTable, new String[] {"ID", "NOTE"},
                null, null, makeComparers(null), false))
                        .as("A column that the expected table declares must order the rows even"
                                + " when the test excludes it from the comparison.")
                        .doesNotThrowAnyException();
    }

    @ParameterizedTest
    @EnumSource(IdCheck.class)
    void testVerifyData_numberedIdFirstAndRowsInsertedInAnotherOrder_fails(final IdCheck idCheck)
            throws Exception
    {
        final DefaultTable actualTable = makeActualTable(ID_FIRST_IN_DATABASE);
        swapIds(actualTable, 2, 5);
        final ITable expectedTable = makeExpectedTable(EXPECTED_ID_FIRST);

        assertThatThrownBy(() -> tc.verifyData(expectedTable, actualTable, EXCLUDE_NOTE, null,
                null, makeComparers(idCheck), false))
                        .as("The numbers state the order of the ids, so rows whose ids are in"
                                + " another order must fail.")
                        .isInstanceOf(DbComparisonFailure.class);
    }

    @ParameterizedTest
    @CsvSource({"GREATER_THAN_OR_EQUAL, false", "GREATER_THAN_OR_EQUAL, true", "NOT_NULL, false",
            "NOT_NULL, true"})
    void testVerifyData_numberedIdFirstAndOneWrongValue_reportsOnlyThatRow(final IdCheck idCheck,
            final boolean sortOnFilteredColumnsOnly) throws Exception
    {
        final int wrongRow = 4;
        final ITable actualTable = makeActualTable(ID_FIRST_IN_DATABASE);
        final DefaultTable expectedTable = makeExpectedTable(EXPECTED_ID_FIRST);
        expectedTable.setValue(wrongRow, "NAME", "another name");
        final DiffCollectingFailureHandler failureHandler = new DiffCollectingFailureHandler();
        tc.setFailureHandler(failureHandler);

        tc.verifyData(expectedTable, actualTable, EXCLUDE_NOTE, null, null, makeComparers(idCheck),
                sortOnFilteredColumnsOnly);

        assertThat(rowsOf(failureHandler))
                .as("The other rows must still meet their counterparts, so the one wrong row is the"
                        + " only one reported.")
                .containsExactly(wrongRow);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void testVerifyData_idOmittedAndRowsInsertedInAnotherOrder_passes(
            final boolean sortOnFilteredColumnsOnly) throws Exception
    {
        final ITable actualTable = makeActualTable(ID_FIRST_IN_DATABASE);
        final ITable expectedTable = makeExpectedTable("NAME", "QTY");
        final String[] excludeColumns = {"ID", "NOTE", "CREATED", "CODE"};

        assertThatCode(() -> tc.verifyData(expectedTable, actualTable, excludeColumns, null, null,
                null, sortOnFilteredColumnsOnly))
                        .as("A column that the expected table omits must not order the actual rows.")
                        .doesNotThrowAnyException();
    }

    @Test
    void testVerifyData_idOmittedAndOneWrongValue_fails() throws Exception
    {
        final ITable actualTable = makeActualTable(ID_FIRST_IN_DATABASE);
        final DefaultTable expectedTable = makeExpectedTable("NAME", "QTY");
        expectedTable.setValue(4, "QTY", "99");
        final String[] excludeColumns = {"ID", "NOTE", "CREATED", "CODE"};

        assertThatThrownBy(() -> tc.verifyData(expectedTable, actualTable, excludeColumns, null,
                null, null, false))
                        .as("Sorting without the omitted columns must not hide a wrong value.")
                        .isInstanceOf(DbComparisonFailure.class);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void testVerifyData_sameTextInEveryIdAndIdLast_passes(final boolean sortOnFilteredColumnsOnly)
            throws Exception
    {
        final ITable actualTable = makeActualTable(ID_FIRST_IN_DATABASE);
        final DefaultTable expectedTable = makeExpectedTable("NAME", "QTY", "CREATED", "ID");
        setEveryId(expectedTable, "any");

        assertThatCode(() -> tc.verifyData(expectedTable, actualTable,
                new String[] {"NOTE", "CODE"}, null, null, makeComparers(IdCheck.NOT_NULL),
                sortOnFilteredColumnsOnly))
                        .as("With the ids last, the exact columns before them must pair the rows.")
                        .doesNotThrowAnyException();
    }

    @Test
    void testVerifyData_sameTextInEveryIdAndIdFirst_fails() throws Exception
    {
        final ITable actualTable = makeActualTable(ID_FIRST_IN_DATABASE);
        final DefaultTable expectedTable = makeExpectedTable("ID", "NAME", "QTY", "CREATED");
        setEveryId(expectedTable, "any");

        assertThatThrownBy(() -> tc.verifyData(expectedTable, actualTable,
                new String[] {"NOTE", "CODE"}, null, null, makeComparers(IdCheck.NOT_NULL), false))
                        .as("Expected ids that are all the same do not say which row is which, so"
                                + " the Sort Mode documentation asks to put such a column last.")
                        .isInstanceOf(DbComparisonFailure.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"CREATED", "CODE"})
    void testVerifyData_looselyComparedColumnBeforeTheNumberedId_fails(final String leadingColumn)
            throws Exception
    {
        final ITable actualTable = makeActualTable(ID_FIRST_IN_DATABASE);
        final ITable expectedTable = makeExpectedTable(leadingColumn, "ID", "NAME", "QTY");
        final String[] excludeColumns =
                "CODE".equals(leadingColumn) ? new String[] {"NOTE", "CREATED"}
                        : new String[] {"NOTE", "CODE"};

        assertThatThrownBy(() -> tc.verifyData(expectedTable, actualTable, excludeColumns, null,
                null, makeComparers(IdCheck.GREATER_THAN_OR_EQUAL), false))
                        .as("The first column of the expected table sorts first, so the Sort Mode"
                                + " documentation asks to put the column that identifies a row"
                                + " before one whose expected values are all the same.")
                        .isInstanceOf(DbComparisonFailure.class);
    }

    @Test
    void testVerifyData_excludedColumnFirstInTheExpectedTable_ordersTheRowsOnlyByDefault()
            throws Exception
    {
        final ITable actualTable = makeActualTable(ID_FIRST_IN_DATABASE);
        final ITable expectedTable = makeExpectedTable("NOTE", "NAME", "QTY");
        final String[] excludeColumns = {"ID", "NOTE", "CREATED", "CODE"};

        assertThatThrownBy(() -> tc.verifyData(expectedTable, actualTable, excludeColumns, null,
                null, null, false))
                        .as("By default, the declared NOTE column must order the rows although it"
                                + " is excluded; its expected values are in another order.")
                        .isInstanceOf(DbComparisonFailure.class);
        assertThatCode(() -> tc.verifyData(expectedTable, actualTable, excludeColumns, null, null,
                null, true))
                        .as("sortOnFilteredColumnsOnly must leave the excluded column out of the"
                                + " sort.")
                        .doesNotThrowAnyException();
    }

    @Test
    void testVerifyData_expectedColumnNamesInLowerCase_sortsInTheExpectedOrder() throws Exception
    {
        final ITable actualTable = makeActualTable(ID_NOT_FIRST_IN_DATABASE);
        final ITable upperCaseTable = makeExpectedTable(EXPECTED_ID_FIRST);
        final Column[] lowerCaseColumns = Arrays.stream(EXPECTED_ID_FIRST)
                .map(name -> new Column(name.toLowerCase(Locale.ENGLISH),
                        DataType.UNKNOWN))
                .toArray(Column[]::new);
        final DefaultTable expectedTable = new DefaultTable(TABLE_NAME, lowerCaseColumns);
        expectedTable.addTableRows(upperCaseTable);

        assertThatCode(() -> tc.verifyData(expectedTable, actualTable, EXCLUDE_NOTE, null, null,
                makeComparers(IdCheck.GREATER_THAN_OR_EQUAL), false))
                        .as("The expected order must count whatever the case of its column names.")
                        .doesNotThrowAnyException();
    }

    @ParameterizedTest
    @EnumSource(Format.class)
    void testVerifyData_numberedIdFirstInAFileOfEachFormat_passes(final Format format)
            throws Exception
    {
        final ITable actualTable = makeActualTable(ID_NOT_FIRST_IN_DATABASE);
        final IDataSet writtenDataSet =
                new DefaultDataSet(makeExpectedTable(EXPECTED_ID_FIRST));
        final IDataSet fileDataSet = writeAndRead(writtenDataSet, format);
        final ITable expectedTable =
                new ReplacementDataSet(fileDataSet).getTable(TABLE_NAME);

        assertThatCode(() -> tc.verifyData(expectedTable, actualTable, EXCLUDE_NOTE, null, null,
                makeComparers(IdCheck.GREATER_THAN_OR_EQUAL), false))
                        .as("The column order of a " + format + " file must sort both tables.")
                        .doesNotThrowAnyException();
    }

    @Test
    void testVerifyData_flatXmlWithADtdThatDeclaresTheIdFirst_sortsInTheOrderOfTheDtd()
            throws Exception
    {
        final ITable actualTable = makeActualTable(ID_NOT_FIRST_IN_DATABASE);
        final StringBuilder xml = new StringBuilder("<!DOCTYPE dataset [<!ELEMENT dataset"
                + " (ACCOUNT*)><!ELEMENT ACCOUNT EMPTY><!ATTLIST ACCOUNT ID CDATA #IMPLIED"
                + " CREATED CDATA #IMPLIED NAME CDATA #IMPLIED>]><dataset>");
        for (int row = 0; row < ROW_COUNT; row++)
        {
            xml.append("<ACCOUNT CREATED='").append(expectedValue("CREATED", row))
                    .append("' NAME='").append(expectedValue("NAME", row)).append("' ID='")
                    .append(expectedValue("ID", row)).append("'/>");
        }
        xml.append("</dataset>");
        final ITable expectedTable = new FlatXmlDataSetBuilder().setDtdMetadata(true)
                .build(new StringReader(xml.toString())).getTable(TABLE_NAME);

        assertThatCode(() -> tc.verifyData(expectedTable, actualTable,
                new String[] {"NOTE", "CODE", "QTY"}, null, null,
                makeComparers(IdCheck.GREATER_THAN_OR_EQUAL), false))
                        .as("A DTD gives the columns of the table, so it also gives their order.")
                        .doesNotThrowAnyException();
    }

    /**
     * Generates tables of random sizes, values, and column orders, whose expected table has the
     * numbered id first. The seed is fixed, so every build checks the same tables.
     */
    @ParameterizedTest
    @EnumSource(IdCheck.class)
    void testVerifyData_generatedTablesWithTheNumberedIdFirst_passOnlyInTheOrderOfTheIds(
            final IdCheck idCheck) throws Exception
    {
        final Random random = new Random(2026);
        final Map<String, ValueComparer> comparers = makeComparers(idCheck);
        for (int tableNumber = 0; tableNumber < 40; tableNumber++)
        {
            final List<String> databaseColumns =
                    new ArrayList<>(Arrays.asList(ID_FIRST_IN_DATABASE));
            Collections.shuffle(databaseColumns, random);
            final List<String> expectedColumns =
                    new ArrayList<>(Arrays.asList("CREATED", "CODE", "NAME", "QTY"));
            Collections.shuffle(expectedColumns, random);
            expectedColumns.add(0, "ID");
            final int rowCount = 2 + random.nextInt(14);
            final List<Integer> rows = new ArrayList<>();
            for (int row = 0; row < rowCount; row++)
            {
                rows.add(random.nextInt(ROW_COUNT));
            }
            rows.set(0, 1);
            rows.set(1, 2);
            final String description = "Table " + tableNumber + " with the database columns "
                    + databaseColumns + " and the expected columns " + expectedColumns;

            final DefaultTable actualTable =
                    makeActualTable(rows, databaseColumns.toArray(new String[0]));
            final ITable expectedTable =
                    makeExpectedTable(rows, expectedColumns.toArray(new String[0]));
            assertThatCode(() -> tc.verifyData(expectedTable, actualTable, EXCLUDE_NOTE, null,
                    null, comparers, false)).as(description + " must pass.")
                            .doesNotThrowAnyException();

            swapIds(actualTable, 0, 1);
            assertThatThrownBy(() -> tc.verifyData(expectedTable, actualTable, EXCLUDE_NOTE, null,
                    null, comparers, false))
                            .as(description + " must fail once two rows exchange their ids.")
                            .isInstanceOf(DbComparisonFailure.class);
        }
    }

    private IDataSet writeAndRead(final IDataSet dataSet, final Format format) throws Exception
    {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        switch (format)
        {
            case FLAT_XML:
                FlatXmlDataSet.write(dataSet, out);
                return new FlatXmlDataSetBuilder().build(read(out));
            case FULL_XML:
                XmlDataSet.write(dataSet, out);
                return new XmlDataSet(read(out));
            case JSON:
                JsonDataSet.write(dataSet, out);
                return new JsonDataSet(read(out));
            case YAML:
                YamlDataSet.write(dataSet, out);
                return new YamlDataSet(read(out));
            case CSV:
                new CsvDataSetWriter(tempDir).write(dataSet);
                return new CsvDataSet(tempDir);
            case XLS:
                XlsDataSet.write(dataSet, out);
                return new XlsDataSet(read(out));
            default:
                throw new IllegalArgumentException("No such format: " + format);
        }
    }

    private static ByteArrayInputStream read(final ByteArrayOutputStream out)
    {
        return new ByteArrayInputStream(out.toByteArray());
    }

    private static Set<Integer> rowsOf(final DiffCollectingFailureHandler failureHandler)
    {
        final Set<Integer> rows = new TreeSet<>();
        for (final Object difference : failureHandler.getDiffList())
        {
            rows.add(((Difference) difference).getRowIndex());
        }
        return rows;
    }

    private static Map<String, ValueComparer> makeComparers(final IdCheck idCheck)
    {
        final Map<String, ValueComparer> comparers = new HashMap<>();
        comparers.put("CREATED", ValueComparers.isActualGreaterThanOrEqualToExpected);
        comparers.put("CODE", ValueComparers.isActualContainingExpectedStringValueComparer);
        if (idCheck != null)
        {
            comparers.put("ID", idCheck.valueComparer);
        }
        return comparers;
    }

    private static DefaultTable makeActualTable(final String... columnNames)
            throws DataSetException
    {
        return makeActualTable(everyRow(), columnNames);
    }

    /** Makes the actual table, with ids in the order of the given rows. */
    private static DefaultTable makeActualTable(final List<Integer> rows,
            final String... columnNames) throws DataSetException
    {
        final Column[] columns = new Column[columnNames.length];
        for (int i = 0; i < columns.length; i++)
        {
            columns[i] = new Column(columnNames[i], databaseType(columnNames[i]));
        }
        final DefaultTable table = new DefaultTable(TABLE_NAME, columns);
        for (int position = 0; position < rows.size(); position++)
        {
            final Object[] values = new Object[columnNames.length];
            for (int i = 0; i < values.length; i++)
            {
                values[i] = "ID".equals(columnNames[i]) ? Long.valueOf(FIRST_ACTUAL_ID + position)
                        : actualValue(columnNames[i], rows.get(position));
            }
            table.addRow(values);
        }
        return table;
    }

    private static DefaultTable makeExpectedTable(final String... columnNames)
            throws DataSetException
    {
        return makeExpectedTable(everyRow(), columnNames);
    }

    /** Makes the expected table as a file gives it: texts in untyped columns, numbered from 1. */
    private static DefaultTable makeExpectedTable(final List<Integer> rows,
            final String... columnNames) throws DataSetException
    {
        final Column[] columns = new Column[columnNames.length];
        for (int i = 0; i < columns.length; i++)
        {
            columns[i] = new Column(columnNames[i], DataType.UNKNOWN);
        }
        final DefaultTable table = new DefaultTable(TABLE_NAME, columns);
        for (int position = 0; position < rows.size(); position++)
        {
            final Object[] values = new Object[columnNames.length];
            for (int i = 0; i < values.length; i++)
            {
                values[i] = "ID".equals(columnNames[i]) ? String.valueOf(position + 1)
                        : expectedValue(columnNames[i], rows.get(position));
            }
            table.addRow(values);
        }
        return table;
    }

    private static List<Integer> everyRow()
    {
        final List<Integer> rows = new ArrayList<>();
        for (int row = 0; row < ROW_COUNT; row++)
        {
            rows.add(row);
        }
        return rows;
    }

    private static DataType databaseType(final String columnName)
    {
        switch (columnName)
        {
            case "ID":
            case "QTY":
                return DataType.BIGINT;
            case "CREATED":
                return DataType.TIMESTAMP;
            default:
                return DataType.VARCHAR;
        }
    }

    private static Object actualValue(final String columnName, final int row)
    {
        switch (columnName)
        {
            case "NOTE":
                return "note " + (99 - row);
            case "CREATED":
                return Timestamp.valueOf("2026-01-01 00:00:" + (10 + row * 5 % ROW_COUNT));
            case "CODE":
                return (char) ('z' - row) + "-code";
            case "NAME":
                return "name " + (10 + row * 7 % ROW_COUNT);
            case "QTY":
                return Long.valueOf(row * 3 % ROW_COUNT);
            default:
                throw new IllegalArgumentException("No such column: " + columnName);
        }
    }

    private static String expectedValue(final String columnName, final int row)
    {
        switch (columnName)
        {
            case "ID":
                return String.valueOf(row + 1);
            case "NOTE":
                return "note of row " + (10 + row);
            case "CREATED":
                return "2026-01-01 00:00:00";
            case "CODE":
                return "code";
            default:
                return String.valueOf(actualValue(columnName, row));
        }
    }

    private static void swapIds(final DefaultTable table, final int row, final int otherRow)
            throws DataSetException
    {
        final Object id = table.getValue(row, "ID");
        table.setValue(row, "ID", table.getValue(otherRow, "ID"));
        table.setValue(otherRow, "ID", id);
    }

    private static void setEveryId(final DefaultTable table, final String text)
            throws DataSetException
    {
        for (int row = 0; row < table.getRowCount(); row++)
        {
            table.setValue(row, "ID", text);
        }
    }
}
