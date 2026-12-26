/*
 *
 *  The DbUnit Database Testing Framework
 *  Copyright (C)2002-2008, DbUnit.org
 *
 *  This library is free software; you can redistribute it and/or
 *  modify it under the terms of the GNU Lesser General Public
 *  License as published by the Free Software Foundation; either
 *  version 2.1 of the License, or (at your option) any later version.
 *
 *  This library is distributed in the hope that it will be useful,
 *  but WITHOUT ANY WARRANTY; without even the implied warranty of
 *  MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the GNU
 *  Lesser General Public License for more details.
 *
 *  You should have received a copy of the GNU Lesser General Public
 *  License along with this library; if not, write to the Free Software
 *  Foundation, Inc., 59 Temple Place, Suite 330, Boston, MA  02111-1307  USA
 *
 */
package org.dbunit.assertion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.dbunit.DatabaseUnitException;
import org.dbunit.TurkishDefaultLocale;
import org.dbunit.assertion.comparer.value.ValueComparer;
import org.dbunit.dataset.Column;
import org.dbunit.dataset.CompositeTable;
import org.dbunit.dataset.DataSetException;
import org.dbunit.dataset.DefaultTable;
import org.dbunit.dataset.ForwardOnlyTable;
import org.dbunit.dataset.IDataSet;
import org.dbunit.dataset.ITable;
import org.dbunit.dataset.NoSuchColumnException;
import org.dbunit.dataset.ReadRecordingTable;
import org.dbunit.dataset.RowOutOfBoundsException;
import org.dbunit.dataset.SortedTable;
import org.dbunit.dataset.datatype.DataType;
import org.dbunit.dataset.filter.DefaultColumnFilter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * Unit tests for {@link DbUnitAssertBase}.
 */
@ExtendWith(MockitoExtension.class)
class DbUnitAssertBaseTest
{
    private final DbUnitAssertBase assertBase = new DbUnitAssertBase();

    @Mock
    private IDataSet dataSet;

    @Test
    @TurkishDefaultLocale
    void testGetSortedTableNames_turkishLocaleUppercaseI_sortsAsEnglish() throws Exception
    {
        when(dataSet.getTableNames())
                .thenReturn(new String[] {"island", "beta"});
        when(dataSet.isCaseSensitiveTableNames()).thenReturn(false);

        final String[] actual = assertBase.getSortedTableNames(dataSet);

        assertThat(actual)
                .as("Table-name folding must use Locale.ENGLISH so a Turkish"
                        + " default locale does not turn a lower-case 'i' into"
                        + " a dotted capital I (U+0130) instead of ASCII 'I'.")
                .containsExactly("BETA", "ISLAND");
    }

    @Test
    void testGetSortedTableNames_calledTwice_doesNotMutateDataSetArray() throws Exception
    {
        final String[] backing = {"beta", "island"};
        when(dataSet.getTableNames()).thenReturn(backing);
        when(dataSet.isCaseSensitiveTableNames()).thenReturn(false);

        assertBase.getSortedTableNames(dataSet);
        assertBase.getSortedTableNames(dataSet);

        assertThat(backing)
                .as("getSortedTableNames() must operate on a clone so repeated"
                        + " calls never mutate the array instance returned by"
                        + " IDataSet.getTableNames(), since the interface does"
                        + " not guarantee callers receive a fresh copy.")
                .containsExactly("beta", "island");
    }

    @ParameterizedTest
    @CsvSource({"1, 2", "1, 6", "0, 2", "3, 2", "1, 0"})
    void testAssertWithValueComparer_actualTableWithoutARowCountHasOtherRows_failsWithBothCounts(
            final int expectedRows, final int actualRows) throws Exception
    {
        final ITable expected = makeAccounts(expectedRows);
        final ITable actual = new ForwardOnlyTable(makeAccounts(actualRows));

        assertThatThrownBy(comparison(expected, actual, null))
                .as("The error must be the one of a table that knows its row count.")
                .isInstanceOf(DbComparisonFailure.class)
                .hasMessage("row count (table=ACCOUNT) expected:<" + expectedRows + "> but was:<"
                        + actualRows + ">");
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 1, 3})
    void testAssertWithValueComparer_actualTableWithoutARowCountHasTheSameRows_passes(
            final int rows) throws Exception
    {
        final ITable expected = makeAccounts(rows);
        final ITable actual = new ForwardOnlyTable(makeAccounts(rows));

        assertThatCode(comparison(expected, actual, null)).as("Both tables hold the same rows.")
                .doesNotThrowAnyException();
    }

    @Test
    void testAssertWithValueComparer_handlerCollectsADifferenceAndThereAreMoreRows_keepsItAndFails()
            throws Exception
    {
        final DefaultTable expected = makeAccounts(1);
        expected.setValue(0, "NAME", "Eve");
        final ITable actual = new ForwardOnlyTable(makeAccounts(2));
        final DiffCollectingFailureHandler handler = new DiffCollectingFailureHandler();

        assertThatThrownBy(comparison(expected, actual, handler))
                .as("The handler collects only the differences of values.")
                .isInstanceOf(DbComparisonFailure.class)
                .hasMessage("row count (table=ACCOUNT) expected:<1> but was:<2>");
        assertThat(handler.getDiffList()).as("dbUnit compares the values before it finds the row.")
                .hasSize(1);
    }

    @Test
    void testAssertWithValueComparer_noExpectedRowAndActualTableWithoutColumnsAndRows_passes()
            throws Exception
    {
        final ITable expected = new DefaultTable("ACCOUNT", new Column[0]);
        final ITable actual = new ForwardOnlyTable(new DefaultTable("ACCOUNT", new Column[0]));

        assertThatCode(comparison(expected, actual, null)).as("Two tables without rows are equal.")
                .doesNotThrowAnyException();
    }

    @Test
    void testAssertWithValueComparer_actualTableWithoutColumnsHasNoRow_failsWithBothCounts()
            throws Exception
    {
        final ITable expected = makeAccounts(1);
        final ITable actual = new ForwardOnlyTable(new DefaultTable("ACCOUNT", new Column[0]));

        assertThatThrownBy(comparison(expected, actual, null)).as("The actual table has no row.")
                .isInstanceOf(DbComparisonFailure.class)
                .hasMessage("row count (table=ACCOUNT) expected:<1> but was:<0>");
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 2})
    void testAssertWithValueComparer_actualTableWithoutARowCountAndNoColumns_failsNamingTheReason(
            final int actualRows) throws Exception
    {
        final DefaultTable expected = new DefaultTable("ACCOUNT", new Column[0]);
        expected.addRow(new Object[0]);
        final DefaultTable rows = new DefaultTable("ACCOUNT", new Column[0]);
        for (int i = 0; i < actualRows; i++)
        {
            rows.addRow(new Object[0]);
        }
        final ITable actual = new ForwardOnlyTable(rows);

        assertThatThrownBy(comparison(expected, actual, null))
                .as("dbUnit cannot tell whether the row counts are equal, so it must not pass.")
                .isInstanceOf(DatabaseUnitException.class)
                .hasMessageStartingWith("Could not compare the row counts (table=ACCOUNT)")
                .hasMessageContaining("CachedResultSetTableFactory");
    }

    @Test
    void testAssertWithValueComparer_noExpectedRowAndOtherColumnsAndNoActualRow_passes()
            throws Exception
    {
        final ITable expected = new DefaultTable("ACCOUNT", new Column[0]);
        final ITable actual = new ForwardOnlyTable(makeAccounts(0));

        assertThatCode(comparison(expected, actual, null))
                .as("The columns do not matter for two tables without rows.")
                .doesNotThrowAnyException();
    }

    @Test
    void testAssertWithValueComparer_noExpectedRowAndOtherColumnsAndActualRows_failsWithBothCounts()
            throws Exception
    {
        final ITable expected = new DefaultTable("ACCOUNT", new Column[0]);
        final ITable actual = new ForwardOnlyTable(makeAccounts(2));

        assertThatThrownBy(comparison(expected, actual, null))
                .as("The rows are the difference, and not the columns.")
                .isInstanceOf(DbComparisonFailure.class)
                .hasMessage("row count (table=ACCOUNT) expected:<0> but was:<2>");
    }

    @Test
    void testAssertWithValueComparer_everyColumnFilteredAndTheSameRowCount_passes() throws Exception
    {
        final ITable expected = withoutColumns(makeAccounts(2));
        final ITable actual = withoutColumns(new ForwardOnlyTable(makeAccounts(2)));

        assertThatCode(comparison(expected, actual, null))
                .as("dbUnit can count the rows by a column that the filter hides.")
                .doesNotThrowAnyException();
    }

    @ParameterizedTest
    @CsvSource({"1, 2", "2, 1", "1, 0"})
    void testAssertWithValueComparer_everyColumnFilteredAndAnotherRowCount_failsWithBothCounts(
            final int expectedRows, final int actualRows) throws Exception
    {
        final ITable expected = withoutColumns(makeAccounts(expectedRows));
        final ITable actual = withoutColumns(new ForwardOnlyTable(makeAccounts(actualRows)));

        assertThatThrownBy(comparison(expected, actual, null))
                .as("The rows count even when the comparison has no column.")
                .isInstanceOf(DbComparisonFailure.class).hasMessage("row count (table=ACCOUNT)"
                        + " expected:<" + expectedRows + "> but was:<" + actualRows + ">");
    }

    @Test
    void testAssertWithValueComparer_everyColumnFilteredTwiceAndTheSameRowCount_passes()
            throws Exception
    {
        final ITable expected = withoutColumns(withoutColumns(makeAccounts(2)));
        final ITable actual =
                withoutColumns(withoutColumns(new ForwardOnlyTable(makeAccounts(2))));

        assertThatCode(comparison(expected, actual, null))
                .as("dbUnit can count the rows by a column that both filters hide.")
                .doesNotThrowAnyException();
    }

    @Test
    void testAssertWithValueComparer_everyColumnFilteredTwiceAndMoreRows_failsWithBothCounts()
            throws Exception
    {
        final ITable expected = withoutColumns(withoutColumns(makeAccounts(1)));
        final ITable actual =
                withoutColumns(withoutColumns(new ForwardOnlyTable(makeAccounts(2))));

        assertThatThrownBy(comparison(expected, actual, null))
                .as("The rows count even when the comparison has no column.")
                .isInstanceOf(DbComparisonFailure.class)
                .hasMessage("row count (table=ACCOUNT) expected:<1> but was:<2>");
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 1})
    void testAssertWithValueComparer_firstColumnIsALargeObject_countsTheRowsByAnotherColumn(
            final int expectedRows) throws Exception
    {
        final Column[] columns =
                {new Column("CONTENT", DataType.BLOB), new Column("ID", DataType.INTEGER)};
        final DefaultTable expected = new DefaultTable("ACCOUNT", columns);
        final DefaultTable rows = new DefaultTable("ACCOUNT", columns);
        for (int i = 0; i < 3; i++)
        {
            final Object[] row = {new byte[] {1}, i};
            rows.addRow(row);
            if (i < expectedRows)
            {
                expected.addRow(row);
            }
        }
        final ReadRecordingTable actual = new ReadRecordingTable(rows);

        assertThatThrownBy(comparison(expected, actual, null)).as("The table has more rows.")
                .isInstanceOf(DbComparisonFailure.class);
        assertThat(actual.getReads())
                .as("dbUnit must not read a large object only to count its row.")
                .contains("ID 2").doesNotContain("CONTENT " + expectedRows, "CONTENT 2");
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 1})
    void testAssertWithValueComparer_actualTableCannotReadItsRows_failsNamingTheReason(
            final int expectedRows) throws Exception
    {
        final ITable expected = makeAccounts(expectedRows);
        final ITable part = new ForwardOnlyTable(makeAccounts(2));
        final ITable actual = new CompositeTable(part, new ForwardOnlyTable(makeAccounts(2)));

        assertThatThrownBy(comparison(expected, actual, null))
                .as("A table that cannot read a row can still have it.")
                .isInstanceOf(DatabaseUnitException.class)
                .hasMessageStartingWith("Could not compare the row counts (table=ACCOUNT)")
                .hasCauseInstanceOf(UnsupportedOperationException.class);
    }

    @ParameterizedTest
    @CsvSource({"0, dbUnit cannot read the rows to count them", "2, dbUnit cannot read its row 1"})
    void testAssertWithValueComparer_actualTableCannotReadALaterRow_namesTheReason(
            final int expectedRows, final String reason) throws Exception
    {
        final ITable expected = makeAccounts(expectedRows);
        final ITable actual = new ForwardOnlyTable(makeAccounts(3))
        {
            @Override
            public Object getValue(final int row, final String column) throws DataSetException
            {
                if (row == 1)
                {
                    throw new UnsupportedOperationException();
                }
                return super.getValue(row, column);
            }
        };

        assertThatThrownBy(comparison(expected, actual, null))
                .as("The message must say what dbUnit could not do.")
                .isInstanceOf(DatabaseUnitException.class)
                .hasMessageContaining("does not know its row count, and " + reason + ".");
    }

    @Test
    void testAssertWithValueComparer_comparerIsUnsupportedAndNoRowCount_keepsTheErrorOfTheComparer()
            throws Exception
    {
        final ITable expected = makeAccounts(1);
        final ITable actual = new ForwardOnlyTable(makeAccounts(1));
        final ValueComparer comparer = (expectedTable, actualTable, rowNum, columnName, dataType,
                expectedValue, actualValue) -> {
            throw new UnsupportedOperationException("The comparer supports no numbers.");
        };

        assertThatThrownBy(() -> assertBase.assertWithValueComparer(expected, actual, null,
                comparer, null)).as("dbUnit can read the row, so the defect is not in the table.")
                        .isInstanceOf(UnsupportedOperationException.class)
                        .hasMessage("The comparer supports no numbers.");
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void testAssertWithValueComparer_sortedTableWithoutARowCountAndNoRows_passes(
            final boolean isColumnIgnored) throws Exception
    {
        final ITable expected = makeSortedAccounts(makeAccounts(0), isColumnIgnored);
        final ITable actual =
                makeSortedAccounts(new ForwardOnlyTable(makeAccounts(0)), isColumnIgnored);

        assertThatCode(comparison(expected, actual, null))
                .as("Two tables without rows are equal, and have nothing to sort.")
                .doesNotThrowAnyException();
    }

    @ParameterizedTest
    @CsvSource({"0, 2, false", "0, 2, true", "1, 2, false", "1, 2, true", "2, 1, false"})
    void testAssertWithValueComparer_sortedTableWithoutARowCountHasOtherRows_failsWithBothCounts(
            final int expectedRows, final int actualRows, final boolean isColumnIgnored)
            throws Exception
    {
        final ITable expected = makeSortedAccounts(makeAccounts(expectedRows), isColumnIgnored);
        final ITable actual = makeSortedAccounts(new ForwardOnlyTable(makeAccounts(actualRows)),
                isColumnIgnored);

        assertThatThrownBy(comparison(expected, actual, null))
                .as("dbUnit can count the rows that it cannot sort.")
                .isInstanceOf(DbComparisonFailure.class).hasMessage("row count (table=ACCOUNT)"
                        + " expected:<" + expectedRows + "> but was:<" + actualRows + ">");
    }

    @Test
    void testAssertWithValueComparer_sortedTableWithoutARowCountHasTheSameRowCount_failsNamingTheFix()
            throws Exception
    {
        final ITable expected = new SortedTable(makeAccounts(1));
        final ITable actual = new SortedTable(new ForwardOnlyTable(makeAccounts(1)));

        assertThatThrownBy(comparison(expected, actual, null))
                .as("The sort would keep every row in memory, so the database has to sort.")
                .isInstanceOf(DatabaseUnitException.class)
                .hasMessageStartingWith("Could not sort the rows (table=ACCOUNT)")
                .hasMessageContaining("ORDER BY");
    }

    @Test
    void testAssertWithValueComparer_actualTableLacksARowThatItsRowCountHas_keepsTheErrorOfTheTable()
            throws Exception
    {
        final ITable expected = makeAccounts(1);
        final ITable actual = new ForwardOnlyTable(makeAccounts(0))
        {
            @Override
            public int getRowCount()
            {
                return 1;
            }
        };

        assertThatThrownBy(comparison(expected, actual, null))
                .as("The row counts are equal, so the defect is in the table.")
                .isInstanceOf(RowOutOfBoundsException.class);
    }

    @ParameterizedTest
    @CsvSource({"false, false", "false, true", "true, false", "true, true"})
    void testAssertWithValueComparer_comparerReadsALeftOutColumn_failsNamingTheColumn(
            final boolean isRowCountKnown, final boolean isExpectedTableRead) throws Exception
    {
        final String[] leftOutColumns = {"NAME"};
        final ITable rows =
                isRowCountKnown ? makeAccounts(1) : new ForwardOnlyTable(makeAccounts(1));
        final ITable expected =
                DefaultColumnFilter.excludedColumnsTable(makeAccounts(1), leftOutColumns);
        final ITable actual = DefaultColumnFilter.excludedColumnsTable(rows, leftOutColumns);
        final ValueComparer nameReader = (expectedTable, actualTable, rowNum, columnName, dataType,
                expectedValue, actualValue) -> {
            final ITable table = isExpectedTableRead ? expectedTable : actualTable;
            table.getValue(rowNum, "NAME");
            return null;
        };

        assertThatThrownBy(() -> assertBase.assertWithValueComparer(expected, actual, null,
                nameReader, null))
                        .as("The test leaves the column out, so no comparer may depend on it.")
                        .isInstanceOf(DataSetException.class)
                        .hasMessage("Could not compare the values (table=ACCOUNT, row=0, col=ID):"
                                + " The value comparer reads the column NAME, but the comparison"
                                + " has only the columns [ID]. Correct the name, compare the column"
                                + " too, or use a comparer that does not need it.");
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void testAssertWithValueComparer_comparerReadsAColumnLeftOutBelowASortedTable_failsNamingTheColumn(
            final boolean isExpectedTableRead) throws Exception
    {
        final String[] leftOutColumns = {"NAME"};
        final ITable expected = new SortedTable(
                DefaultColumnFilter.excludedColumnsTable(makeAccounts(1), leftOutColumns));
        final ITable actual = new SortedTable(
                DefaultColumnFilter.excludedColumnsTable(makeAccounts(1), leftOutColumns));
        final ValueComparer nameReader = (expectedTable, actualTable, rowNum, columnName, dataType,
                expectedValue, actualValue) -> {
            final ITable table = isExpectedTableRead ? expectedTable : actualTable;
            table.getValue(rowNum, "NAME");
            return null;
        };

        assertThatThrownBy(() -> assertBase.assertWithValueComparer(expected, actual, null,
                nameReader, null))
                        .as("A table that wraps the filtered one leaves out the same columns.")
                        .isInstanceOf(DataSetException.class)
                        .hasMessageContaining("The value comparer reads the column NAME, but the"
                                + " comparison has only the columns [ID].");
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void testAssertWithValueComparer_comparerCatchesTheReadOfALeftOutColumn_getsNoValue(
            final boolean isSorted) throws Exception
    {
        final String[] leftOutColumns = {"NAME"};
        final ITable expected =
                DefaultColumnFilter.excludedColumnsTable(makeAccounts(1), leftOutColumns);
        final ITable actual =
                DefaultColumnFilter.excludedColumnsTable(makeAccounts(1), leftOutColumns);
        final List<Object> values = new ArrayList<>();
        final ValueComparer nameReader = (expectedTable, actualTable, rowNum, columnName, dataType,
                expectedValue, actualValue) -> {
            values.add(readValueOrDefault(expectedTable, rowNum, "NAME", "no column"));
            values.add(readValueOrDefault(actualTable, rowNum, "NAME", "no column"));
            return null;
        };

        assertBase.assertWithValueComparer(isSorted ? new SortedTable(expected) : expected,
                isSorted ? new SortedTable(actual) : actual, null, nameReader, null);

        assertThat(values).as("For the comparer, the column does not exist.")
                .containsExactly("no column", "no column");
    }

    @Test
    void testAssertWithValueComparer_comparerLooksForAColumnThatNoTableHas_canCatchTheException()
            throws Exception
    {
        final ITable expected = makeAccounts(1);
        final ITable actual = makeAccounts(1);
        final ValueComparer currencyReader = (expectedTable, actualTable, rowNum, columnName,
                dataType, expectedValue, actualValue) -> {
            final Object currency = readValueOrDefault(actualTable, rowNum, "CURRENCY", "USD");
            return "USD".equals(currency) ? null : "The currency is " + currency;
        };

        assertThatCode(() -> assertBase.assertWithValueComparer(expected, actual, null,
                currencyReader, null))
                        .as("ITable.getValue() reports a missing column with this exception.")
                        .doesNotThrowAnyException();
    }

    @Test
    void testAssertWithValueComparer_comparerReadsAMisspelledColumn_failsNamingTheColumns()
            throws Exception
    {
        final ITable expected = makeAccounts(1);
        final ITable actual = makeAccounts(1);
        final ValueComparer nameReader = (expectedTable, actualTable, rowNum, columnName, dataType,
                expectedValue, actualValue) -> {
            actualTable.getValue(rowNum, "NMAE");
            return null;
        };

        assertThatThrownBy(() -> assertBase.assertWithValueComparer(expected, actual, null,
                nameReader, null)).as("The list of the columns must show the misspelling.")
                        .isInstanceOf(DataSetException.class)
                        .hasMessage("Could not compare the values (table=ACCOUNT, row=0, col=ID):"
                                + " The value comparer reads the column NMAE, but the comparison"
                                + " has only the columns [ID, NAME]. Correct the name, compare the"
                                + " column too, or use a comparer that does not need it.");
    }

    @Test
    void testAssertWithValueComparer_comparerPrintsATable_getsTheTextOfTheTable() throws Exception
    {
        final ITable expected = makeAccounts(1);
        final ITable actual = new SortedTable(makeAccounts(1));
        final List<String> texts = new ArrayList<>();
        final ValueComparer printer = (expectedTable, actualTable, rowNum, columnName, dataType,
                expectedValue, actualValue) -> {
            texts.add(expectedTable.toString());
            texts.add(actualTable.toString());
            return null;
        };

        assertBase.assertWithValueComparer(expected, actual, null, printer, null);

        assertThat(texts).as("The text of the view must describe the table.")
                .containsOnly(expected.toString(), actual.toString());
    }

    @Test
    void testAssertWithValueComparer_comparerReadsTheRowCount_getsThatOfEachTable()
            throws Exception
    {
        final List<Integer> rowCounts = new ArrayList<>();
        final ValueComparer rowCounter = (expectedTable, actualTable, rowNum, columnName, dataType,
                expectedValue, actualValue) -> {
            rowCounts.add(expectedTable.getRowCount());
            rowCounts.add(actualTable.getRowCount());
            return null;
        };

        assertBase.assertWithValueComparer(makeAccounts(2), makeAccounts(2), null, rowCounter,
                null);

        assertThat(rowCounts).as("The view has the rows of its table.").containsOnly(2);
    }

    private ThrowingCallable comparison(final ITable expected, final ITable actual,
            final FailureHandler failureHandler)
    {
        return () -> assertBase.assertWithValueComparer(expected, actual, failureHandler, null,
                null);
    }

    private static ITable makeSortedAccounts(final ITable accounts, final boolean isColumnIgnored)
            throws Exception
    {
        final ITable sortedAccounts = new SortedTable(accounts);
        return isColumnIgnored
                ? DefaultColumnFilter.excludedColumnsTable(sortedAccounts, new String[] {"NAME"})
                : sortedAccounts;
    }

    private static ITable withoutColumns(final ITable table) throws Exception
    {
        return DefaultColumnFilter.excludedColumnsTable(table, new String[] {"*"});
    }

    private static Object readValueOrDefault(final ITable table, final int rowNum,
            final String columnName, final Object defaultValue) throws DataSetException
    {
        try
        {
            return table.getValue(rowNum, columnName);
        } catch (final NoSuchColumnException e)
        {
            return defaultValue;
        }
    }

    private static DefaultTable makeAccounts(final int rows) throws Exception
    {
        final DefaultTable table = new DefaultTable("ACCOUNT", new Column[] {
                new Column("ID", DataType.INTEGER), new Column("NAME", DataType.VARCHAR)});
        for (int i = 1; i <= rows; i++)
        {
            table.addRow(new Object[] {i, "Ann " + i});
        }
        return table;
    }
}
