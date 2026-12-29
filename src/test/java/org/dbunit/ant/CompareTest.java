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

package org.dbunit.ant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.dbunit.ant.ExcelFileBuilder.row;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;

import org.dbunit.DatabaseUnitException;
import org.dbunit.assertion.DbComparisonFailure;
import org.dbunit.database.DatabaseConfig;
import org.dbunit.database.ForwardOnlyResultSetTable;
import org.dbunit.database.ForwardOnlyResultSetTableFactory;
import org.dbunit.database.IDatabaseConnection;
import org.dbunit.database.IResultSetTable;
import org.dbunit.database.InMemoryDatabaseConnection;
import org.dbunit.dataset.DataSetException;
import org.dbunit.dataset.ITableMetaData;
import org.dbunit.dataset.NoSuchTableException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Unit tests for {@link Compare}.
 *
 * @author Jeff Jensen
 * @since 3.7.0
 */
class CompareTest
{
    @TempDir
    Path directory;

    private IDatabaseConnection connection;

    @BeforeEach
    void createTable() throws Exception
    {
        connection = InMemoryDatabaseConnection.create();
        try (Statement statement = connection.getConnection().createStatement())
        {
            statement.execute("CREATE TABLE ACCOUNT (ID INT PRIMARY KEY, NAME VARCHAR(20),"
                    + " STATUS VARCHAR(20))");
            statement.execute("INSERT INTO ACCOUNT VALUES (1, 'Ann', 'OPEN')");
        }
    }

    @AfterEach
    void closeConnection() throws Exception
    {
        connection.close();
    }

    @Test
    void testExecute_sheetThatTheStepDoesNotCompareHasABlankCellBeforeAColumnName_logsAWarningToAnt()
            throws Exception
    {
        final File expected = new ExcelFileBuilder()
                .addSheet("ACCOUNT", row("ID", "NAME", "STATUS"), row(1, "Ann", "OPEN"))
                .addSheet("NOTES", row("TOPIC", null, "TEXT"), row("Ann", null, "a note"))
                .write(directory.resolve("expected.xls"));
        final Compare compare = makeCompare(expected);
        final List<String> warnings = AntWarningRecorder.record(compare);

        compare.execute(connection);

        assertThat(warnings)
                .as("The build must show what the blank cell hides, with or without a logging"
                        + " library.")
                .containsExactly("dbUnit will not use the columns [TEXT] of the sheet NOTES in the"
                        + " file " + expected.getAbsolutePath() + ", as the cell B1 before them is"
                        + " blank.");
    }

    @Test
    void testExecute_expectedSheetHidesAColumn_failsNamingTheCell() throws Exception
    {
        final File expected = new ExcelFileBuilder()
                .addSheet("ACCOUNT", row("ID", null, "STATUS"), row(1, "Ann", "WRONG"))
                .write(directory.resolve("expected.xls"));
        final Compare compare = makeCompare(expected);

        assertThatThrownBy(() -> compare.execute(connection))
                .as("A compare must not pass on values that it did not look at.")
                .isInstanceOf(DatabaseUnitException.class)
                .hasMessage("Could not compare the table ACCOUNT: dbUnit will not use the columns"
                        + " [STATUS] of the sheet ACCOUNT in the file " + expected.getAbsolutePath()
                        + ", as the cell B1 before them is blank.");
    }

    @Test
    void testExecute_expectedSheetHidesTheValuesOfItsLastColumn_failsNamingTheCell()
            throws Exception
    {
        final File expected = new ExcelFileBuilder()
                .addSheet("ACCOUNT", row("ID", "NAME"), row(1, "Ann", "WRONG"))
                .write(directory.resolve("expected.xls"));
        final Compare compare = makeCompare(expected);

        assertThatThrownBy(() -> compare.execute(connection))
                .as("A compare must not pass on values that it did not look at.")
                .isInstanceOf(DatabaseUnitException.class)
                .hasMessage("Could not compare the table ACCOUNT: dbUnit will not use the values"
                        + " below the cell C1 of the sheet ACCOUNT in the file "
                        + expected.getAbsolutePath() + ", as that cell holds no column name.");
    }

    @Test
    void testExecute_onlyAFirstRowWithABlankCell_passesForAnEmptyTable()
            throws Exception
    {
        deleteAccounts();
        final File expected = new ExcelFileBuilder().addSheet("ACCOUNT", row("ID", null, "STATUS"))
                .write(directory.resolve("expected.xls"));
        final Compare compare = makeCompare(expected);
        final List<String> warnings = AntWarningRecorder.record(compare);

        assertThatCode(() -> compare.execute(connection))
                .as("Two tables without rows are equal, whatever their columns.")
                .doesNotThrowAnyException();
        assertThat(warnings).as("The build must still show the blank cell.").hasSize(1);
    }

    @Test
    void testExecute_onlyAFirstRowWithABlankCellAndTheTableHasARow_failsWithTheRowCount()
            throws Exception
    {
        final File expected = new ExcelFileBuilder().addSheet("ACCOUNT", row("ID", null, "STATUS"))
                .write(directory.resolve("expected.xls"));
        final Compare compare = makeCompare(expected);

        assertThatThrownBy(() -> compare.execute(connection))
                .as("The row of the table is the difference, and not the blank cell.")
                .hasMessage("row count (table=ACCOUNT) expected:<0> but was:<1>");
    }

    @Test
    void testExecute_expectedSheetHasARowButNoFirstColumnName_failsForAnEmptyTable()
            throws Exception
    {
        deleteAccounts();
        final File expected = new ExcelFileBuilder()
                .addSheet("ACCOUNT", row(null, "NAME", "STATUS"), row(1, "Ann", "OPEN"))
                .write(directory.resolve("expected.xls"));
        final Compare compare = makeCompare(expected);

        assertThatThrownBy(() -> compare.execute(connection))
                .as("dbUnit reads no row of such a sheet, so it must not look like an empty one.")
                .isInstanceOf(DatabaseUnitException.class)
                .hasMessage("Could not compare the table ACCOUNT: dbUnit will not use the rows of"
                        + " the sheet ACCOUNT in the file " + expected.getAbsolutePath()
                        + ", as its cell A1 holds no column name.");
    }

    @Test
    void testExecute_noTableNamedAndASheetHidesAColumn_failsNamingTheCell() throws Exception
    {
        final File expected = new ExcelFileBuilder()
                .addSheet("ACCOUNT", row("ID", null, "STATUS"), row(1, "Ann", "WRONG"))
                .write(directory.resolve("expected.xls"));
        final Compare compare = new Compare();
        compare.setFormat("xls");
        compare.setSrc(expected);

        assertThatThrownBy(() -> compare.execute(connection))
                .as("Without a nested table, the step compares every sheet of the file.")
                .isInstanceOf(DatabaseUnitException.class)
                .hasMessageStartingWith("Could not compare the table ACCOUNT: ");
    }

    @Test
    void testExecute_tableNameInAnotherCaseThanTheSheet_failsNamingTheCell() throws Exception
    {
        final File expected = new ExcelFileBuilder()
                .addSheet("account", row("ID", null, "STATUS"), row(1, "Ann", "WRONG"))
                .write(directory.resolve("expected.xls"));
        final Compare compare = makeCompare(expected);

        assertThatThrownBy(() -> compare.execute(connection))
                .as("dbUnit matches the name of a sheet without regard to case.")
                .isInstanceOf(DatabaseUnitException.class)
                .hasMessageStartingWith("Could not compare the table ACCOUNT: ");
    }

    @Test
    void testExecute_expectedSheetLeavesAColumnOut_comparesTheOthers() throws Exception
    {
        final File expected = new ExcelFileBuilder()
                .addSheet("ACCOUNT", row("ID", "STATUS"), row(1, "OPEN"))
                .write(directory.resolve("expected.xls"));
        final Compare compare = makeCompare(expected);

        assertThatCode(() -> compare.execute(connection))
                .as("An expected file may leave out a column on purpose.")
                .doesNotThrowAnyException();
    }

    @Test
    void testExecute_secondFileInAnotherFormat_forgetsTheWarningsOfTheFirst() throws Exception
    {
        final File hidesAColumn = new ExcelFileBuilder()
                .addSheet("ACCOUNT", row("ID", null, "STATUS"), row(1, "Ann", "WRONG"))
                .write(directory.resolve("expected.xls"));
        final Path complete = directory.resolve("expected.xml");
        Files.write(complete, "<dataset><ACCOUNT ID='1' STATUS='OPEN'/></dataset>"
                .getBytes(StandardCharsets.UTF_8));
        final Compare compare = makeCompare(hidesAColumn);
        assertThatThrownBy(() -> compare.execute(connection))
                .as("The first file must fail, or this test shows nothing.")
                .isInstanceOf(DatabaseUnitException.class);

        compare.setFormat("flat");
        compare.setSrc(complete.toFile());

        assertThatCode(() -> compare.execute(connection))
                .as("A warning is about one file, not about each later one.")
                .doesNotThrowAnyException();
    }

    @Test
    void testExecute_sortAndColumnsInAnotherOrderThanTheTable_passes() throws Exception
    {
        execute("INSERT INTO ACCOUNT VALUES (2, 'Abe', 'OPEN')");
        final Compare compare = makeSortedCompare("<ACCOUNT NAME='Ann' ID='1'/>",
                "<ACCOUNT NAME='Abe' ID='2'/>");

        assertThatCode(() -> compare.execute(connection))
                .as("Both tables hold the same rows, so the order of the columns must not matter.")
                .doesNotThrowAnyException();
    }

    @Test
    void testExecute_sortAndANumberThatTheDatabaseWritesInAnotherWay_passes() throws Exception
    {
        execute("CREATE TABLE CUSTOMER (RATE DOUBLE, ID INT)");
        execute("INSERT INTO CUSTOMER VALUES (0.5, 1), (0.0001, 2)");
        final Compare compare = makeSortedCompare("<CUSTOMER RATE='0.5' ID='1'/>",
                "<CUSTOMER RATE='0.0001' ID='2'/>");

        assertThatCode(() -> compare.execute(connection))
                .as("The database gives 1.0E-4 for 0.0001, which is the same number.")
                .doesNotThrowAnyException();
    }

    @Test
    void testExecute_sortAndMoreThanNineNumberedRows_passes() throws Exception
    {
        execute("INSERT INTO ACCOUNT SELECT X, 'Bob ' || X, 'OPEN' FROM SYSTEM_RANGE(2, 10)");
        final String[] rows = IntStream.rangeClosed(1, 10)
                .mapToObj(id -> "<ACCOUNT ID='" + id + "' STATUS='OPEN'/>").toArray(String[]::new);
        final Compare compare = makeSortedCompare(rows);

        assertThatCode(() -> compare.execute(connection))
                .as("The text of the file and the numbers of the database must sort alike.")
                .doesNotThrowAnyException();
    }

    @Test
    void testExecute_sortAndAValueDiffers_failsInTheOrderOfTheExpectedColumns() throws Exception
    {
        execute("INSERT INTO ACCOUNT VALUES (2, 'Abe', 'OPEN')");
        final Compare compare = makeSortedCompare("<ACCOUNT NAME='Eve' ID='1'/>",
                "<ACCOUNT NAME='Abe' ID='2'/>");

        assertThatThrownBy(() -> compare.execute(connection))
                .as("The expected file sorts by NAME first, so Eve is in the second row.")
                .isInstanceOf(DbComparisonFailure.class)
                .hasMessage("value (table=ACCOUNT, row=1, col=NAME) expected:<Eve> but was:<Ann>");
    }

    @Test
    void testExecute_sortAndAColumnThatTheTableLacks_failsNamingTheColumns() throws Exception
    {
        final Compare compare = makeSortedCompare("<ACCOUNT CITY='Oslo' ID='1'/>");

        assertThatThrownBy(() -> compare.execute(connection))
                .as("The comparison must report the column, and not the sort.")
                .isInstanceOf(DbComparisonFailure.class)
                .hasMessageStartingWith("column count (table=ACCOUNT, expectedColCount=2,");
    }

    @Test
    void testExecute_forwardOnlyTablesAndTheTableHasMoreRows_failsWithTheRowCount() throws Exception
    {
        useForwardOnlyTables();
        execute("INSERT INTO ACCOUNT VALUES (2, 'Abe', 'OPEN')");
        final Compare compare = makeFlatCompare("<ACCOUNT ID='1' NAME='Ann'/>");

        assertThatThrownBy(() -> compare.execute(connection))
                .as("The file does not have the second row of the table.")
                .isInstanceOf(DbComparisonFailure.class)
                .hasMessage("row count (table=ACCOUNT) expected:<1> but was:<2>");
    }

    @Test
    void testExecute_forwardOnlyTablesAndAQueryGivesMoreRows_failsWithTheRowCount() throws Exception
    {
        useForwardOnlyTables();
        execute("INSERT INTO ACCOUNT VALUES (2, 'Abe', 'OPEN')");
        final Query query = new Query();
        query.setName("ACCOUNT");
        query.setSql("SELECT * FROM ACCOUNT ORDER BY ID");
        final Compare compare = makeFlatCompare("<ACCOUNT ID='1' NAME='Ann'/>");
        compare.addQuery(query);

        assertThatThrownBy(() -> compare.execute(connection))
                .as("The file does not have the second row of the query.")
                .isInstanceOf(DbComparisonFailure.class)
                .hasMessage("row count (table=ACCOUNT) expected:<1> but was:<2>");
    }

    @Test
    void testExecute_forwardOnlyTablesAndTheTableHasFewerRows_failsWithTheRowCount()
            throws Exception
    {
        useForwardOnlyTables();
        final Compare compare = makeFlatCompare("<ACCOUNT ID='1' NAME='Ann'/>",
                "<ACCOUNT ID='2' NAME='Abe'/>");

        assertThatThrownBy(() -> compare.execute(connection))
                .as("The table does not have the second row of the file.")
                .isInstanceOf(DbComparisonFailure.class)
                .hasMessage("row count (table=ACCOUNT) expected:<2> but was:<1>");
    }

    @Test
    void testExecute_forwardOnlyTablesAndNoRowAndNoCommonColumnInTheFile_failsWithTheRowCount()
            throws Exception
    {
        useForwardOnlyTables();
        final Compare compare = makeCsvCompare("CITY");

        assertThatThrownBy(() -> compare.execute(connection))
                .as("The rows of the table count even when the step compares none of its columns.")
                .isInstanceOf(DbComparisonFailure.class)
                .hasMessage("row count (table=ACCOUNT) expected:<0> but was:<1>");
    }

    @Test
    void testExecute_forwardOnlyTablesAndSort_passesForTheSameRowsInAnotherOrder() throws Exception
    {
        useForwardOnlyTables();
        execute("INSERT INTO ACCOUNT VALUES (2, 'Abe', 'OPEN')");
        final Compare compare =
                makeSortedCompare("<ACCOUNT ID='2' NAME='Abe'/>", "<ACCOUNT ID='1' NAME='Ann'/>");

        assertThatCode(() -> compare.execute(connection))
                .as("The sort must work with each result set table factory.")
                .doesNotThrowAnyException();
    }

    @Test
    void testExecute_forwardOnlyTablesAndTheSameRows_passes() throws Exception
    {
        useForwardOnlyTables();
        final Compare compare = makeFlatCompare("<ACCOUNT ID='1' NAME='Ann'/>");

        assertThatCode(() -> compare.execute(connection))
                .as("The file and the table hold the same row.").doesNotThrowAnyException();
    }

    @Test
    void testExecute_forwardOnlyTablesAndAColumnThatTheFileLacks_doesNotReadTheColumn()
            throws Exception
    {
        final List<String> reads = recordReadsOfForwardOnlyTables();
        final Compare compare = makeFlatCompare("<ACCOUNT ID='1' NAME='Ann'/>");

        compare.execute(connection);

        assertThat(reads).as("The column can be too large for the memory.")
                .containsExactly("ID 0", "NAME 0");
    }

    @Test
    void testExecute_forwardOnlyTablesAndTheFirstRowDiffers_doesNotReadTheLaterRows()
            throws Exception
    {
        final List<String> reads = recordReadsOfForwardOnlyTables();
        execute("INSERT INTO ACCOUNT VALUES (2, 'Abe', 'OPEN')");
        final Compare compare =
                makeFlatCompare("<ACCOUNT ID='1' NAME='Eve'/>", "<ACCOUNT ID='2' NAME='Abe'/>");

        assertThatThrownBy(() -> compare.execute(connection)).as("The names differ.")
                .isInstanceOf(DbComparisonFailure.class);
        assertThat(reads).as("The step must compare each row as it reads it, and not keep the rows.")
                .containsExactly("ID 0", "NAME 0");
    }

    @Test
    void testExecute_forwardOnlyTablesAndSortAndNoExpectedRow_readsOneColumnToCountTheRows()
            throws Exception
    {
        final List<String> reads = recordReadsOfForwardOnlyTables();
        execute("INSERT INTO ACCOUNT VALUES (2, 'Abe', 'OPEN')");
        final Compare compare = makeCsvCompare("ID,NAME");
        compare.setSort(true);

        assertThatThrownBy(() -> compare.execute(connection)).as("The table has rows.")
                .isInstanceOf(DbComparisonFailure.class)
                .hasMessage("row count (table=ACCOUNT) expected:<0> but was:<2>");
        assertThat(reads).as("Without a row to compare, the step needs no sort.")
                .containsExactly("ID 0", "ID 1");
    }

    @Test
    void testExecute_forwardOnlyTablesAndSortAndMoreRows_readsOneColumnOfTheRowsThatTheFileLacks()
            throws Exception
    {
        final List<String> reads = recordReadsOfForwardOnlyTables();
        execute("INSERT INTO ACCOUNT VALUES (2, 'Abe', 'OPEN'), (3, 'Eve', 'OPEN')");
        final Compare compare = makeSortedCompare("<ACCOUNT NAME='Ann' ID='1'/>");

        assertThatThrownBy(() -> compare.execute(connection)).as("The table has more rows.")
                .isInstanceOf(DbComparisonFailure.class)
                .hasMessage("row count (table=ACCOUNT) expected:<1> but was:<3>");
        assertThat(reads)
                .as("The rows that the file lacks can be too large for the memory, so the step must"
                        + " only count them.")
                .containsExactly("ID 0", "NAME 0", "ID 1", "ID 2");
    }

    @Test
    void testExecute_forwardOnlyTablesAndSortAndFewerRows_failsWithTheRowCount() throws Exception
    {
        useForwardOnlyTables();
        final Compare compare =
                makeSortedCompare("<ACCOUNT ID='1' NAME='Ann'/>", "<ACCOUNT ID='2' NAME='Abe'/>");

        assertThatThrownBy(() -> compare.execute(connection))
                .as("The table does not have the second row of the file.")
                .isInstanceOf(DbComparisonFailure.class)
                .hasMessage("row count (table=ACCOUNT) expected:<2> but was:<1>");
    }

    @Test
    void testExecute_forwardOnlyTablesAndSortAndAColumnThatTheTableLacks_readsNoValue()
            throws Exception
    {
        final List<String> reads = recordReadsOfForwardOnlyTables();
        final Compare compare = makeSortedCompare("<ACCOUNT ID='1' CITY='Bern'/>");

        assertThatThrownBy(() -> compare.execute(connection)).as("The table has no such column.")
                .isInstanceOf(DbComparisonFailure.class)
                .hasMessageStartingWith("column count (table=ACCOUNT, expectedColCount=2,");
        assertThat(reads).as("The comparison ends before the values, so the step needs no sort.")
                .isEmpty();
    }

    @Test
    void testExecute_fullXmlFileLacksAColumn_failsInPlaceOfComparingTheOthers() throws Exception
    {
        final Compare compare = makeFullXmlCompare("<table name='ACCOUNT'><column>ID</column>"
                + "<row><value>1</value><value>WRONG</value></row></table>");

        assertThatThrownBy(() -> compare.execute(connection))
                .as("A compare must not pass on a value that it did not look at.")
                .isInstanceOf(DataSetException.class)
                .hasMessage("Line 1: The row has more values than the table ACCOUNT has columns:"
                        + " [ID].");
    }

    @Test
    void testExecute_queryAndFileHaveAColumnTwice_failsNamingTheColumn() throws Exception
    {
        final Compare compare = makeFullXmlCompare("<table name='ACCOUNT'><column>ID</column>"
                + "<column>NAME</column><column>ID</column>"
                + "<row><value>99</value><value>Ann</value><value>7</value></row></table>");
        compare.addQuery(makeQuery("SELECT ID, NAME, 7 AS ID FROM ACCOUNT"));

        assertThatThrownBy(() -> compare.execute(connection))
                .as("The first ID of the file is wrong, and dbUnit does not read it.")
                .isInstanceOf(DbComparisonFailure.class)
                .hasMessageStartingWith(
                        "column ID more than once in the expected table (table=ACCOUNT)");
    }

    @Test
    void testExecute_queryGivesTheRepeatedColumnAnAlias_comparesBothColumns() throws Exception
    {
        final Compare compare = makeFullXmlCompare("<table name='ACCOUNT'><column>ID</column>"
                + "<column>NAME</column><column>ORDER_ID</column>"
                + "<row><value>99</value><value>Ann</value><value>7</value></row></table>");
        compare.addQuery(makeQuery("SELECT ID, NAME, 7 AS ORDER_ID FROM ACCOUNT"));

        assertThatThrownBy(() -> compare.execute(connection))
                .as("With two names, dbUnit reads both columns.")
                .isInstanceOf(DbComparisonFailure.class)
                .hasMessage("value (table=ACCOUNT, row=0, col=ID) expected:<99> but was:<1>");
    }

    @Test
    void testExecute_sortAndQueryHasAColumnTwiceWithTwoTypes_sortsByTheTypeOfTheLast()
            throws Exception
    {
        execute("INSERT INTO ACCOUNT VALUES (2, 'Abe', 'OPEN')");
        final Compare compare = makeFullXmlCompare("<table name='ACCOUNT'><column>ID</column>"
                + "<column>NAME</column><row><value>A2</value><value>Abe</value></row>"
                + "<row><value>A1</value><value>Ann</value></row></table>");
        compare.addQuery(makeQuery("SELECT ID, NAME, 'A' || ID AS ID FROM ACCOUNT"));
        compare.setSort(true);

        assertThatCode(() -> compare.execute(connection))
                .as("dbUnit reads the value of the last ID, so its type must decide the order.")
                .doesNotThrowAnyException();
    }

    @Test
    void testExecute_flatXmlFileWithTheFormatXml_failsInPlaceOfComparingNothing() throws Exception
    {
        final Compare compare = makeFullXmlCompare("<ACCOUNT ID='1' NAME='WRONG'/>");

        assertThatThrownBy(() -> compare.execute(connection))
                .as("Read as full XML, a flat XML file has no table to compare.")
                .isInstanceOf(DataSetException.class)
                .hasMessageStartingWith("Line 1: <ACCOUNT> is not an element of full XML. The file"
                        + " seems to be flat XML");
    }

    @Test
    void testExecute_fileLacksTheNamedTable_failsNamingTheFileAndTheFormat() throws Exception
    {
        final Compare compare =
                makeFullXmlCompare("<table name='ORDERS'><column>ID</column></table>");
        final Table table = new Table();
        table.setName("ACCOUNT");
        compare.addTable(table);

        assertThatThrownBy(() -> compare.execute(connection))
                .as("The step cannot compare a table that the file lacks.")
                .isInstanceOf(DatabaseUnitException.class)
                .hasMessage("Did not find table in source file '" + compare.getSrc()
                        + "' using format 'xml'")
                .cause().isInstanceOf(NoSuchTableException.class).hasMessage("ACCOUNT");
    }

    @Test
    void testExecute_onlyTheLaterPartOfATableHasTheWrongColumn_failsOnTheWrongValue()
            throws Exception
    {
        execute("INSERT INTO ACCOUNT VALUES (2, 'Bob', 'OPEN')");
        final Compare compare = makeFullXmlCompare("<table name='ACCOUNT'><column>ID</column>"
                + "<column>NAME</column><row><value>1</value><value>Ann</value></row></table>"
                + "<table name='ACCOUNT'><column>ID</column><column>NAME</column>"
                + "<column>STATUS</column>"
                + "<row><value>2</value><value>Bob</value><value>WRONG</value></row></table>");
        compare.addQuery(makeQuery("SELECT ID, NAME, CASE ID WHEN 2 THEN STATUS END AS STATUS"
                + " FROM ACCOUNT ORDER BY ID"));

        assertThatThrownBy(() -> compare.execute(connection))
                .as("The step must compare a column that only the later part of the table has.")
                .isInstanceOf(DbComparisonFailure.class)
                .hasMessage("value (table=ACCOUNT, row=1, col=STATUS)"
                        + " expected:<WRONG> but was:<OPEN>");
    }

    private static Query makeQuery(final String sql)
    {
        final Query query = new Query();
        query.setName("ACCOUNT");
        query.setSql(sql);
        return query;
    }

    private Compare makeFullXmlCompare(final String tables) throws Exception
    {
        final Path file = directory.resolve("expected.xml");
        final String xml = "<dataset>" + tables + "</dataset>";
        Files.write(file, xml.getBytes(StandardCharsets.UTF_8));
        final Compare compare = new Compare();
        compare.setFormat("xml");
        compare.setSrc(file.toFile());
        return compare;
    }

    private List<String> recordReadsOfForwardOnlyTables()
    {
        final List<String> reads = new ArrayList<>();
        connection.getConfig().setProperty(DatabaseConfig.PROPERTY_RESULTSET_TABLE_FACTORY,
                new ForwardOnlyResultSetTableFactory()
                {
                    @Override
                    public IResultSetTable createTable(final ITableMetaData metaData,
                            final IDatabaseConnection connection)
                            throws SQLException, DataSetException
                    {
                        return new ForwardOnlyResultSetTable(metaData, connection)
                        {
                            @Override
                            public Object getValue(final int row, final String columnName)
                                    throws DataSetException
                            {
                                final Object value = super.getValue(row, columnName);
                                reads.add(columnName + " " + row);
                                return value;
                            }
                        };
                    }
                });
        return reads;
    }

    private void useForwardOnlyTables()
    {
        connection.getConfig().setProperty(DatabaseConfig.PROPERTY_RESULTSET_TABLE_FACTORY,
                new ForwardOnlyResultSetTableFactory());
    }

    private void execute(final String sql) throws Exception
    {
        try (Statement statement = connection.getConnection().createStatement())
        {
            statement.execute(sql);
        }
    }

    private Compare makeCsvCompare(final String header) throws Exception
    {
        Files.write(directory.resolve("table-ordering.txt"),
                "ACCOUNT\n".getBytes(StandardCharsets.UTF_8));
        Files.write(directory.resolve("ACCOUNT.csv"),
                (header + "\n").getBytes(StandardCharsets.UTF_8));
        final Compare compare = new Compare();
        compare.setFormat("csv");
        compare.setSrc(directory.toFile());
        return compare;
    }

    private Compare makeSortedCompare(final String... rows) throws Exception
    {
        final Compare compare = makeFlatCompare(rows);
        compare.setSort(true);
        return compare;
    }

    private Compare makeFlatCompare(final String... rows) throws Exception
    {
        final Path expected = directory.resolve("expected.xml");
        final String content = "<dataset>" + String.join("", rows) + "</dataset>";
        Files.write(expected, content.getBytes(StandardCharsets.UTF_8));
        final Compare compare = new Compare();
        compare.setFormat("flat");
        compare.setSrc(expected.toFile());
        return compare;
    }

    private static Compare makeCompare(final File expected)
    {
        final Table table = new Table();
        table.setName("ACCOUNT");
        final Compare compare = new Compare();
        compare.setFormat("xls");
        compare.setSrc(expected);
        compare.addTable(table);
        return compare;
    }

    private void deleteAccounts() throws Exception
    {
        try (Statement statement = connection.getConnection().createStatement())
        {
            statement.execute("DELETE FROM ACCOUNT");
        }
    }
}
