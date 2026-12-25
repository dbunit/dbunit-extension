/*
 *
 * The DbUnit Database Testing Framework
 * Copyright (C)2002-2004, DbUnit.org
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
package org.dbunit.dataset.excel;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Calendar;
import java.util.GregorianCalendar;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.TimeZone;

import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.dbunit.dataset.AbstractTableTest;
import org.dbunit.dataset.Column;
import org.dbunit.dataset.IDataSet;
import org.dbunit.dataset.ITable;
import org.dbunit.dataset.datatype.DataType;
import org.dbunit.testutil.TestUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * @author Manuel Laflamme
 * @author Last changed by: $Author$
 * @version $Revision$ $Date$
 * @since Feb 21, 2003
 */
public class XlsTableTest extends AbstractTableTest
{
    // private static final long ONE_SECOND_IN_MILLIS = 1000;
    // private static final long ONE_MINUTE_IN_MILLIS = 60 * 1000;
    // private static final long ONE_HOUR_IN_MILLIS = 60 * ONE_MINUTE_IN_MILLIS;
    // private static final long ONE_DAY_IN_MILLIS = 24 * ONE_HOUR_IN_MILLIS;

    @Override
    protected ITable createTable() throws Exception
    {
        return createDataSet().getTable("TEST_TABLE");
    }

    protected IDataSet createDataSet() throws Exception
    {
        return new XlsDataSet(TestUtils.getFile("xml/tableTest.xls"));
    }

    @Override
    @Test
    public void testGetMissingValue_withMissingCells_returnsExpectedValues() throws Exception
    {
        final int row = 0;
        final Object[] expected = {"row 0 col 0", null, "row 0 col 2"};

        final ITable table = createDataSet().getTable("MISSING_VALUES");

        final Column[] columns = table.getTableMetaData().getColumns();
        assertThat(columns).as("column count").hasSameSizeAs(expected);
        assertThat(table.getRowCount()).as("row count").isEqualTo(1);
        for (int i = 0; i < columns.length; i++)
        {
            assertThat(table.getValue(row, columns[i].getColumnName()))
                    .as("value " + i).isEqualTo(expected[i]);
        }
    }

    @Test
    void testEmptyTableColumns_withEmptyTable_returnsDefinedColumns() throws Exception
    {
        final Column[] expectedColumns =
                new Column[] {new Column("COLUMN0", DataType.UNKNOWN),
                        new Column("COLUMN1", DataType.UNKNOWN),
                        new Column("COLUMN2", DataType.UNKNOWN),
                        new Column("COLUMN3", DataType.UNKNOWN)};
        final ITable table = createDataSet().getTable("EMPTY_TABLE");

        final Column[] columns = table.getTableMetaData().getColumns();
        assertThat(columns).as("Column count").hasSameSizeAs(expectedColumns);
        for (int i = 0; i < columns.length; i++)
        {
            assertThat(columns[i]).as("Column " + i)
                    .isEqualTo(expectedColumns[i]);
        }
    }

    @Test
    void testEmptySheet_withEmptyWorksheet_returnsEmptyColumns() throws Exception
    {
        final ITable table = createDataSet().getTable("EMPTY_SHEET");

        final Column[] columns = table.getTableMetaData().getColumns();
        assertThat(columns).as("Column count").isEmpty();
    }

    @Test
    void testDifferentDatatypes_withMixedColumnTypes_returnsCorrectValues() throws Exception
    {
        final int row = 0;
        final ITable table =
                createDataSet().getTable("TABLE_DIFFERENT_DATATYPES");

        // When cell type is numeric and cell value is datetime,
        // Apache-POI returns datetime with system default timezone offset.
        // And java.util.Date#getTime() returns time without timezone offset (=
        // UTC).
        // So actual time values in this case will be UTC time in the system
        // default timezone.
        // Expected time values also should be UTC time in the system default
        // timezone. Each is computed for its own date: the offset of a timezone
        // on a date can differ from the offset it has today, which
        // TimeZone#getRawOffset() returns.
        final Object[] expected = {
                // Long.valueOf(25569),// Dates stored as Long numbers
                // Long.valueOf(25569447916666668L),
                // Long.valueOf(563136574074074L),
                Long.valueOf(instantAtWallClock(0)), // Dates stored as Long numbers
                Long.valueOf(instantAtWallClock(38700000)),
                Long.valueOf(instantAtWallClock(-2209026545000L)),
                new BigDecimal("10000.00"), new BigDecimal("-200"),
                new BigDecimal("12345.123456789000"),
                Long.valueOf(instantAtWallClock(1233398764000L)),
                Long.valueOf(1233332866000L) // The last column is a
                                             // dbunit-date-formatted column in
                                             // the excel sheet
        };

        final Column[] columns = table.getTableMetaData().getColumns();
        assertThat(columns).as("column count").hasSameSizeAs(expected);
        for (int i = 0; i < columns.length; i++)
        {
            final Object actual =
                    table.getValue(row, columns[i].getColumnName());
            final String typesResult = " expected="
                    + (expected[i] != null ? expected[i].getClass().getName()
                            : "null")
                    + " - actual="
                    + (actual != null ? actual.getClass().getName() : "null");
            assertThat(actual).as("value " + i + " (" + typesResult + ")")
                    .isEqualTo(expected[i]);
        }
    }

    /**
     * Returns the instant at which the clock of the default timezone shows the
     * date and time that the given millis show in UTC, as Apache POI reads a
     * date cell.
     */
    private static long instantAtWallClock(final long wallClockMillisAsUtc)
    {
        final Calendar wallClock =
                new GregorianCalendar(TimeZone.getTimeZone("UTC"));
        wallClock.setTimeInMillis(wallClockMillisAsUtc);
        final Calendar local = new GregorianCalendar(TimeZone.getDefault());
        local.clear();
        local.set(wallClock.get(Calendar.YEAR), wallClock.get(Calendar.MONTH),
                wallClock.get(Calendar.DAY_OF_MONTH),
                wallClock.get(Calendar.HOUR_OF_DAY),
                wallClock.get(Calendar.MINUTE), wallClock.get(Calendar.SECOND));
        local.set(Calendar.MILLISECOND, wallClock.get(Calendar.MILLISECOND));
        return local.getTimeInMillis();
    }

    @Test
    void testNumberAsText_withNumericCellsAsText_returnsStringValues() throws Exception
    {
        final int row = 0;
        final ITable table = createDataSet().getTable("TABLE_NUMBER_AS_TEXT");

        final String[] expected = {"0", "666", "66.6", "66.6", "-6.66"};

        final Column[] columns = table.getTableMetaData().getColumns();
        assertThat(columns).as("column count").hasSameSizeAs(expected);
        for (int i = 0; i < columns.length; i++)
        {
            final String columnName = columns[i].getColumnName();
            final Object actual = table.getValue(row, columnName).toString();
            assertThat(actual).as(columns[i].getColumnName())
                    .isEqualTo(expected[i]);
        }
    }

    @Test
    void testConstructor_blankCellBeforeAColumnName_warnsNamingTheSheetTheCellAndTheColumns()
            throws Exception
    {
        final Sheet blankCell = makeSheet(row("ID", "", "STATUS", "CITY"), row(1, "Ann", "OPEN"));
        final Sheet missingCell =
                makeSheet(row("ID", null, "STATUS", "CITY"), row(1, "Ann", "OPEN"));
        final String expected = "dbUnit will not use the columns [STATUS, CITY] of the sheet"
                + " ACCOUNT, as the cell B1 before them is blank.";

        assertThat(warningOfReading(blankCell))
                .as("A column that a blank cell hides must not go unnoticed.")
                .contains(expected);
        assertThat(warningOfReading(missingCell))
                .as("A missing cell hides the columns after it as a blank cell does.")
                .contains(expected);
    }

    @Test
    void testConstructor_blankFirstCellAndNoRows_warnsNamingTheColumns() throws Exception
    {
        final Sheet sheet = makeSheet(row("", "NAME"));

        assertThat(warningOfReading(sheet))
                .as("A sheet without rows has only its columns to lose.")
                .contains("dbUnit will not use the columns [NAME] of the sheet ACCOUNT, as"
                        + " the cell A1 before them is blank.");
    }

    @Test
    void testConstructor_rowsWithoutAColumnName_warnsNamingTheSheet() throws Exception
    {
        final Sheet blankFirstCell = makeSheet(row("", "NAME"), row(1, "Ann"));
        final Sheet missingFirstRow = makeSheet(null, row(1, "Ann"));
        final String expected = "dbUnit will not use the rows of the sheet ACCOUNT, as its cell A1"
                + " holds no column name.";

        assertThat(warningOfReading(blankFirstCell))
                .as("Rows that dbUnit drops for want of a column must not go unnoticed.")
                .contains(expected);
        assertThat(warningOfReading(missingFirstRow))
                .as("A sheet without its first row loses its rows as well.")
                .contains(expected);
    }

    @Test
    void testConstructor_nothingToLose_doesNotWarn() throws Exception
    {
        assertThat(warningOfReading(makeSheet())).as("An empty sheet clears a table.")
                .isEmpty();
        assertThat(warningOfReading(makeSheet(row("ID", "NAME"))))
                .as("A sheet with only a header row is complete.").isEmpty();
        assertThat(warningOfReading(makeSheet(row("ID", "NAME", "", ""), row(1, "Ann"))))
                .as("Cells after the last name often have a format and no text.").isEmpty();
        assertThat(warningOfReading(makeSheet(row("ID", "", " "), row(1))))
                .as("A cell of spaces holds no column name.").isEmpty();
        assertThat(warningOfReading(makeSheet(null, row("", ""))))
                .as("Rows of blank cells hold no value.").isEmpty();
    }

    @Test
    void testConstructor_numberAfterABlankCell_readsTheColumnsBeforeItWithoutAWarning()
            throws Exception
    {
        final Sheet sheet = makeSheet(row("ID", "", 42), row(1));

        final XlsTable table = new XlsTable("ACCOUNT", sheet);

        assertThat(table.getTableMetaData().getColumns())
                .as("A number beside the table is no column name, and must not make the read fail.")
                .containsExactly(new Column("ID", DataType.UNKNOWN));
        assertThat(warningOfReading(sheet)).as("A number is no column name.").isEmpty();
    }

    @Test
    void testConstructor_valuesBelowABlankCellAfterTheLastColumnName_warnsNamingTheCell()
            throws Exception
    {
        final Sheet blankCell =
                makeSheet(row("ID", "NAME", ""), row(1, "Ann"), row(2, "Bob", "OPEN"));
        final Sheet missingCell = makeSheet(row("ID", "NAME"), row(1, "Ann", "OPEN"));
        final String expected = "dbUnit will not use the values below the cell C1 of the sheet"
                + " ACCOUNT, as that cell holds no column name.";

        assertThat(warningOfReading(blankCell))
                .as("Values that dbUnit drops for want of a column name must not go unnoticed.")
                .contains(expected);
        assertThat(warningOfReading(missingCell))
                .as("A missing cell names the column no more than a blank cell does.")
                .contains(expected);
    }

    @Test
    void testConstructor_valuesAfterAnEmptyColumn_doesNotWarn() throws Exception
    {
        final Sheet sheet = makeSheet(row("ID", "NAME"), row(1, "Ann", null, "a note"));

        assertThat(warningOfReading(sheet))
                .as("An empty column sets the notes beside a table apart from it.").isEmpty();
    }

    @Test
    void testConstructor_blankCellsBelowABlankCellAfterTheLastColumnName_doesNotWarn()
            throws Exception
    {
        final Sheet sheet = makeSheet(row("ID", "NAME", ""), row(1, "Ann", ""));

        assertThat(warningOfReading(sheet))
                .as("A cell with a format and no value loses nothing.").isEmpty();
    }

    @Test
    void testConstructor_formulaThatGivesANameAfterABlankCell_warnsNamingTheColumn()
            throws Exception
    {
        final Sheet sheet = makeSheet(row("ID"), row(1));
        final Cell formula = sheet.getRow(0).createCell(2);
        formula.setCellFormula("CONCATENATE(\"STA\",\"TUS\")");
        sheet.getWorkbook().getCreationHelper().createFormulaEvaluator()
                .evaluateFormulaCell(formula);

        assertThat(warningOfReading(sheet))
                .as("dbUnit reads the text of a formula as a column name, so it must miss it too.")
                .contains("dbUnit will not use the columns [STATUS] of the sheet ACCOUNT,"
                        + " as the cell B1 before them is blank.");
    }

    private static Optional<String> warningOfReading(final Sheet sheet) throws Exception
    {
        final XlsTable table = new XlsTable(sheet.getSheetName(), sheet);
        return table.getUnusedCellsWarning();
    }

    private static Object[] row(final Object... values)
    {
        return values;
    }

    /** A null row or value makes no row or cell, and an empty text makes a blank cell. */
    private static Sheet makeSheet(final Object[]... rows)
    {
        final Sheet sheet = new XSSFWorkbook().createSheet("ACCOUNT");
        for (int i = 0; i < rows.length; i++)
        {
            if (rows[i] != null)
            {
                fillRow(sheet.createRow(i), rows[i]);
            }
        }
        return sheet;
    }

    private static void fillRow(final Row row, final Object... values)
    {
        for (int i = 0; i < values.length; i++)
        {
            if (values[i] instanceof Number)
            {
                row.createCell(i).setCellValue(((Number) values[i]).doubleValue());
            } else if ("".equals(values[i]))
            {
                row.createCell(i).setBlank();
            } else if (values[i] != null)
            {
                row.createCell(i).setCellValue((String) values[i]);
            }
        }
    }

    @Test
    void testGetRowCount_emptySheet_returnsZero() throws Exception
    {
        final Workbook workbook = new XSSFWorkbook();
        final Sheet sheet = workbook.createSheet("EMPTY_NO_HEADER");

        final XlsTable table = new XlsTable("EMPTY_NO_HEADER", sheet);

        assertThat(table.getRowCount())
                .as("A sheet with no rows at all (not even a header) must"
                        + " report zero rows, not a negative count.")
                .isZero();
    }

    @Test
    void testGetRowCount_headerOnlySheet_returnsZero() throws Exception
    {
        final Workbook workbook = new XSSFWorkbook();
        final Sheet sheet = workbook.createSheet("HEADER_ONLY");
        final Row headerRow = sheet.createRow(0);
        headerRow.createCell(0).setCellValue("COLUMN0");

        final XlsTable table = new XlsTable("HEADER_ONLY", sheet);

        assertThat(table.getRowCount())
                .as("A sheet with only a header row and no data rows must"
                        + " report zero rows.")
                .isZero();
    }

    @Test
    void testGetValue_physicallyMissingRow_returnsNull() throws Exception
    {
        final Workbook workbook = new XSSFWorkbook();
        final Sheet sheet = workbook.createSheet("GAP_ROW");
        final Row headerRow = sheet.createRow(0);
        headerRow.createCell(0).setCellValue("COLUMN0");

        // Create then remove the row backing ITable row 0 (sheet row 1) to
        // force a physically-missing row inside the sheet.
        final Row gapRow = sheet.createRow(1);
        gapRow.createCell(0).setCellValue("will be removed");
        sheet.removeRow(gapRow);

        final Row dataRow = sheet.createRow(2);
        dataRow.createCell(0).setCellValue("row1value");

        final XlsTable table = new XlsTable("GAP_ROW", sheet);

        assertThat(table.getValue(0, "COLUMN0"))
                .as("A physically-missing row inside the sheet must produce"
                        + " a null cell value instead of"
                        + " NullPointerException.")
                .isNull();
        assertThat(table.getValue(1, "COLUMN0"))
                .as("A row after the gap must still be read correctly.")
                .isEqualTo("row1value");
    }

    @Test
    void testGetValue_negativeNumberWithDecimalFormatInLocaleWithOwnMinusSign_returnsShownValue()
            throws Exception
    {
        assertThat(formattedValueIn("sv-SE", "0.00", -1.006))
                .as("A negative number in a 0.00 cell must read as the cell shows it in a"
                        + " locale whose minus sign is U+2212, as in English.")
                .isEqualTo(new BigDecimal("-1.01"));
    }

    @Test
    void testGetValue_negativeNumberWithDecimalFormatInLocaleWithMarkBeforeMinusSign_returnsShownValue()
            throws Exception
    {
        assertThat(formattedValueIn("ar-EG", "0.00", -1.006))
                .as("A negative number in a 0.00 cell must read as the cell shows it in a"
                        + " locale that writes a direction mark before the minus sign, as in"
                        + " English.")
                .isEqualTo(new BigDecimal("-1.01"));
    }

    @Test
    void testGetValue_numberWithThousandsFormatInLocaleWithDotAsThousandsSeparator_returnsCellValue()
            throws Exception
    {
        assertThat(formattedValueIn("de-DE", "#,##0", 1234))
                .as("A number in a #,##0 cell must not read a thousand times smaller in a"
                        + " locale whose thousands separator is a dot.")
                .isEqualTo(new BigDecimal("1234"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"0.00E+00", "##0.0E+0", "_(* #,##0_);_(* (#,##0);_(* \"-\"_);_(@_)",
            "_(\"$\"* #,##0_);_(\"$\"* (#,##0);_(\"$\"* \"-\"_);_(@_)",
            "_(* #,##0.00_);_(* (#,##0.00);_(* \"-\"??_);_(@_)",
            "_(\"$\"* #,##0.00_);_(\"$\"* (#,##0.00);_(\"$\"* \"-\"??_);_(@_)"})
    void testGetValue_numberWithFormatThatDecimalFormatRejects_returnsCellValue(
            final String format) throws Exception
    {
        assertThat(formattedValueIn("en-US", format, -1234.567))
                .as("A number in a cell with a scientific or accounting format must read as the"
                        + " value that the cell holds.")
                .isEqualTo(new BigDecimal("-1234.567"));
    }

    private static Object formattedValueIn(final String languageTag, final String format,
            final double value) throws Exception
    {
        final Workbook workbook = new HSSFWorkbook();
        final Sheet sheet = workbook.createSheet("ACCOUNT");
        sheet.createRow(0).createCell(0).setCellValue("BALANCE");
        final CellStyle style = workbook.createCellStyle();
        style.setDataFormat(workbook.createDataFormat().getFormat(format));
        final Cell cell = sheet.createRow(1).createCell(0);
        cell.setCellValue(value);
        cell.setCellStyle(style);
        final Locale original = Locale.getDefault(Locale.Category.FORMAT);
        Locale.setDefault(Locale.Category.FORMAT, Locale.forLanguageTag(languageTag));
        try
        {
            final XlsTable table = new XlsTable("ACCOUNT", sheet);
            return table.getValue(0, "BALANCE");
        } finally
        {
            Locale.setDefault(Locale.Category.FORMAT, original);
        }
    }

    @Test
    void testGetValue_concurrentFirstReadsOfNumericCells_returnsTheSingleThreadedValues()
            throws Exception
    {
        final DecimalFormatSymbols symbols = new DecimalFormatSymbols();
        symbols.setDecimalSeparator('.');
        final int formatCount = 30;
        final Workbook workbook = new HSSFWorkbook();
        final Sheet sheet = workbook.createSheet("NUMERIC_SHEET");
        sheet.createRow(0).createCell(0).setCellValue("AMOUNT");
        final String[] formats = new String[formatCount];
        for (int i = 0; i < formatCount; i++)
        {
            formats[i] = "0." + repeated('0', i % 6 + 1) + repeated('#', i / 6);
            final CellStyle style = workbook.createCellStyle();
            style.setDataFormat(workbook.createDataFormat().getFormat(formats[i]));
            final Cell cell = sheet.createRow(i + 1).createCell(0);
            cell.setCellValue(i + 0.123456);
            cell.setCellStyle(style);
        }
        final XlsTable table = new XlsTable("NUMERIC_SHEET", sheet);
        final int threadCount = 8;
        final CyclicBarrier startTogether = new CyclicBarrier(threadCount);
        final ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        try
        {
            final List<Future<List<Object>>> futures = new ArrayList<>();
            for (int t = 0; t < threadCount; t++)
            {
                final Callable<List<Object>> reader = () -> {
                    startTogether.await();
                    final List<Object> values = new ArrayList<>();
                    for (int i = 0; i < formatCount; i++)
                    {
                        values.add(table.getValue(i, "AMOUNT"));
                    }
                    return values;
                };
                futures.add(executor.submit(reader));
            }

            final List<Object> expected = new ArrayList<>();
            for (int i = 0; i < formatCount; i++)
            {
                expected.add(new BigDecimal(
                        new DecimalFormat(formats[i], symbols).format(i + 0.123456)));
            }
            for (final Future<List<Object>> future : futures)
            {
                assertThat(future.get())
                        .as("Every thread must read the values of a single-threaded read.")
                        .isEqualTo(expected);
            }
        } finally
        {
            executor.shutdownNow();
        }
    }

    private static String repeated(final char character, final int count)
    {
        return new String(new char[count]).replace('\0', character);
    }

    @Test
    void testGetValue_manyNumericCellsSameFormat_returnsSameValuesAsUncached() throws Exception
    {
        final DecimalFormatSymbols symbols = new DecimalFormatSymbols();
        symbols.setDecimalSeparator('.');
        final String formatString = "0.00";

        final Workbook workbook = new XSSFWorkbook();
        final Sheet sheet = workbook.createSheet("NUMERIC_SHEET");
        final CellStyle style = workbook.createCellStyle();
        style.setDataFormat(workbook.createDataFormat().getFormat(formatString));

        final Row headerRow = sheet.createRow(0);
        headerRow.createCell(0).setCellValue("AMOUNT");

        final int rowCount = 50;
        for (int i = 0; i < rowCount; i++)
        {
            final Row row = sheet.createRow(i + 1);
            final Cell cell = row.createCell(0);
            cell.setCellValue(i + 0.125);
            cell.setCellStyle(style);
        }

        final XlsTable table = new XlsTable("NUMERIC_SHEET", sheet);

        for (int i = 0; i < rowCount; i++)
        {
            final BigDecimal expected = new BigDecimal(
                    new DecimalFormat(formatString, symbols).format(i + 0.125));

            final Object actual = table.getValue(i, "AMOUNT");

            assertThat(actual)
                    .as("row " + i
                            + " cached DecimalFormat result should match the uncached result.")
                    .isEqualTo(expected);
        }
    }
}
