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

package org.dbunit.dataset.yaml;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.StringReader;
import java.io.StringWriter;
import java.math.BigDecimal;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.UUID;

import org.dbunit.dataset.AbstractDataSet;
import org.dbunit.dataset.Column;
import org.dbunit.dataset.DataSetBuilder;
import org.dbunit.dataset.DataSetException;
import org.dbunit.dataset.DefaultDataSet;
import org.dbunit.dataset.DefaultTable;
import org.dbunit.dataset.IDataSet;
import org.dbunit.dataset.ITable;
import org.dbunit.dataset.ITableIterator;
import org.dbunit.dataset.DefaultTableIterator;
import org.dbunit.dataset.datatype.DataType;
import org.dbunit.dataset.stream.StreamingDataSet;
import org.dbunit.dataset.xml.FlatXmlProducer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.xml.sax.InputSource;

/**
 * @author Björn Beskow
 * @version $Revision$ $Date$
 */
public class YmlWriterTest
{

    public static DefaultDataSet getDefaultDataSet() throws Exception
    {
        final String col0 = "COL0";
        final String col1 = "COL1";
        final Column[] columns =
                new Column[] {new Column(col0, DataType.UNKNOWN),
                        new Column(col1, DataType.UNKNOWN)};

        final DefaultTable table1 = new DefaultTable("TABLE1", columns);
        table1.addRow();
        table1.setValue(0, col0, "t1c0r0");
        table1.setValue(0, col1, "t1c1r0");
        table1.addRow();
        table1.setValue(1, col0, "t1c0r1");
        table1.setValue(1, col1, "t1c1r1");

        final DefaultTable table2 = new DefaultTable("TABLE2", columns);
        table2.addRow();
        table2.setValue(0, col0, "t2c0r0");
        table2.setValue(0, col1, "t2c1r0");

        return new DefaultDataSet(table1, table2);
    }

    @Test
    void testWrite_withTwoTables_writesExpectedYamlOutput() throws Exception
    {
        final String expectedOutput = "TABLE1:\n" + "  - COL0: t1c0r0\n"
                + "    COL1: t1c1r0\n" + "  - COL0: t1c0r1\n"
                + "    COL1: t1c1r1\n" + "TABLE2:\n" + "  - COL0: t2c0r0\n"
                + "    COL1: t2c1r0\n";

        final IDataSet dataSet = getDefaultDataSet();

        final StringWriter stringWriter = new StringWriter();
        final YamlWriter yamlWriter = new YamlWriter(stringWriter);
        yamlWriter.write(dataSet);

        final String actualOutput = stringWriter.toString();
        assertThat(actualOutput).as("output").isEqualTo(expectedOutput);
    }

    @Test
    void testWriteEmptyTable_withOneEmptyTable_writesEmptyArraySyntax() throws Exception
    {
        final String expectedOutput =
                "TEST_TABLE:\n" + "  - COL0: value\n" + "EMPTY_TABLE: []\n";

        final IDataSet dataSet = getEmptyTableDataSet();

        final StringWriter stringWriter = new StringWriter();
        final YamlWriter yamlWriter = new YamlWriter(stringWriter);
        yamlWriter.write(dataSet);

        final String actualOutput = stringWriter.toString();
        assertThat(actualOutput).as("output").isEqualTo(expectedOutput);
    }

    @Test
    void testWriteNullValue_withNullCellValue_omitsNullKeyFromYamlRow() throws Exception
    {
        final String expectedOutput = "TEST_TABLE:\n" + "  - COL0: c0r0\n"
                + "    COL1: c1r0\n" + "  - COL0: c0r1\n";

        final String col0 = "COL0";
        final String col1 = "COL1";
        final Column[] columns =
                new Column[] {new Column(col0, DataType.UNKNOWN),
                        new Column(col1, DataType.UNKNOWN)};

        final DefaultTable table = new DefaultTable("TEST_TABLE", columns);
        table.addRow();
        table.setValue(0, col0, "c0r0");
        table.setValue(0, col1, "c1r0");
        table.addRow();
        table.setValue(1, col0, "c0r1");
        table.setValue(1, col1, null);

        final StringWriter stringWriter = new StringWriter();
        final YamlWriter yamlWriter = new YamlWriter(stringWriter);
        yamlWriter.write(new DefaultDataSet(table));

        final String actualOutput = stringWriter.toString();
        assertThat(actualOutput).as("output").isEqualTo(expectedOutput);
    }

    @Test
    void testWriteNoValueCell_withNoValueCellValue_omitsKeyFromYamlRow() throws Exception
    {
        final String expectedOutput = "TEST_TABLE:\n" + "  - COL0: c0r0\n"
                + "    COL1: c1r0\n" + "  - COL0: c0r1\n";

        final String col0 = "COL0";
        final String col1 = "COL1";
        final Column[] columns =
                new Column[] {new Column(col0, DataType.UNKNOWN),
                        new Column(col1, DataType.UNKNOWN)};

        final DefaultTable table = new DefaultTable("TEST_TABLE", columns);
        table.addRow();
        table.setValue(0, col0, "c0r0");
        table.setValue(0, col1, "c1r0");
        table.addRow();
        table.setValue(1, col0, "c0r1");
        table.setValue(1, col1, ITable.NO_VALUE);

        final StringWriter stringWriter = new StringWriter();
        final YamlWriter yamlWriter = new YamlWriter(stringWriter);
        yamlWriter.write(new DefaultDataSet(table));

        final String actualOutput = stringWriter.toString();
        assertThat(actualOutput).as("output").isEqualTo(expectedOutput);
    }

    @Test
    void testWriteNullValue_withNullCellInEveryRow_writesNullKeyInFirstRowOnly() throws Exception
    {
        final String expectedOutput = "TEST_TABLE:\n" + "  - COL0: c0r0\n"
                + "    COL1: null\n" + "  - COL0: c0r1\n";

        final String col0 = "COL0";
        final String col1 = "COL1";
        final Column[] columns =
                new Column[] {new Column(col0, DataType.UNKNOWN),
                        new Column(col1, DataType.UNKNOWN)};

        final DefaultTable table = new DefaultTable("TEST_TABLE", columns);
        table.addRow();
        table.setValue(0, col0, "c0r0");
        table.setValue(0, col1, null);
        table.addRow();
        table.setValue(1, col0, "c0r1");
        table.setValue(1, col1, null);

        final StringWriter stringWriter = new StringWriter();
        final YamlWriter yamlWriter = new YamlWriter(stringWriter);
        yamlWriter.write(new DefaultDataSet(table));

        final String actualOutput = stringWriter.toString();
        assertThat(actualOutput)
                .as("The first row carries every column, with null for a null cell, so that a"
                        + " column that is null in every row survives a read-back; a later row"
                        + " leaves the null cell out.")
                .isEqualTo(expectedOutput);
    }

    @Test
    void testWriteNoValueCell_withNoValueCellInFirstRow_writesNullKeyInFirstRow() throws Exception
    {
        final String expectedOutput = "TEST_TABLE:\n" + "  - COL0: c0r0\n"
                + "    COL1: null\n" + "  - COL0: c0r1\n"
                + "    COL1: c1r1\n";

        final String col0 = "COL0";
        final String col1 = "COL1";
        final Column[] columns =
                new Column[] {new Column(col0, DataType.UNKNOWN),
                        new Column(col1, DataType.UNKNOWN)};

        final DefaultTable table = new DefaultTable("TEST_TABLE", columns);
        table.addRow();
        table.setValue(0, col0, "c0r0");
        table.setValue(0, col1, ITable.NO_VALUE);
        table.addRow();
        table.setValue(1, col0, "c0r1");
        table.setValue(1, col1, "c1r1");

        final StringWriter stringWriter = new StringWriter();
        final YamlWriter yamlWriter = new YamlWriter(stringWriter);
        yamlWriter.write(new DefaultDataSet(table));

        final String actualOutput = stringWriter.toString();
        assertThat(actualOutput)
                .as("A cell with no value in the first row is written as null, as the first row"
                        + " carries every column.")
                .isEqualTo(expectedOutput);
    }

    @Test
    void testWriteFlow_withFlowStyleEnabled_writesFlowStyleOutput() throws Exception
    {
        final String expectedOutput = "{\n" + "  TABLE1: [\n" + "    {\n"
                + "      COL0: t1c0r0,\n" + "      COL1: t1c1r0\n" + "    },\n"
                + "    {\n" + "      COL0: t1c0r1,\n" + "      COL1: t1c1r1\n"
                + "    }\n" + "  ]\n" + "  ,\n" + "  TABLE2: [\n" + "    {\n"
                + "      COL0: t2c0r0,\n" + "      COL1: t2c1r0\n" + "    }\n"
                + "  ]\n" + "  \n" + "}\n";

        final IDataSet dataSet = getDefaultDataSet();

        final StringWriter stringWriter = new StringWriter();
        final YamlWriter yamlWriter = new YamlWriter(stringWriter);
        yamlWriter.setUseFlowStyle(true);
        yamlWriter.write(dataSet);

        final String actualOutput = stringWriter.toString();
        assertThat(actualOutput).as("output").isEqualTo(expectedOutput);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void testWrite_valuesStartingWithABracketOrBrace_readBackAsTheSameText(final boolean flowStyle)
            throws Exception
    {
        final IDataSet dataSet = new DataSetBuilder().table("PLACEHOLDER")
                .columns("NULL_PLACEHOLDER", "RELATIVE_DATE", "BINARY", "LIST_LIKE", "MAPPING_LIKE")
                .row("[NULL]", "[now-1d]", "[TEXT]hello", "[1, 2]", "{a: 1}").build();
        final StringWriter stringWriter = new StringWriter();
        final YamlWriter yamlWriter = new YamlWriter(stringWriter, flowStyle);

        yamlWriter.write(dataSet);
        final IDataSet readBack = new YamlDataSet(new ByteArrayInputStream(
                stringWriter.toString().getBytes(StandardCharsets.UTF_8)));

        final ITable table = readBack.getTable("PLACEHOLDER");
        final Object[] row = {table.getValue(0, "NULL_PLACEHOLDER"),
                table.getValue(0, "RELATIVE_DATE"), table.getValue(0, "BINARY"),
                table.getValue(0, "LIST_LIKE"), table.getValue(0, "MAPPING_LIKE")};
        assertThat(row)
                .as("The writer quotes a value that starts with a square bracket or a curly"
                        + " brace, in the block and in the flow style, so that the reader, which"
                        + " rejects the list or the mapping that YAML builds from an unquoted one,"
                        + " reads back the same text.")
                .containsExactly("[NULL]", "[now-1d]", "[TEXT]hello", "[1, 2]", "{a: 1}");
    }

    @Test
    void testWrite_valuesOfOtherTypes_writeTheirTextAndReadBackAsTheText() throws Exception
    {
        final UUID uuid = UUID.fromString("55a54008-ad1b-4c7a-8d4c-0a3c8f2b1e11");
        final IDataSet dataSet = new DataSetBuilder().table("OTHER_TYPES")
                .columns("UUID_VALUE", "URI_VALUE", "ENUM_VALUE", "BUILDER_VALUE")
                .row(uuid, URI.create("http://x"), Thread.State.NEW, new StringBuilder("sb"))
                .build();
        final StringWriter stringWriter = new StringWriter();
        final YamlWriter yamlWriter = new YamlWriter(stringWriter);

        yamlWriter.write(dataSet);
        final IDataSet readBack = new YamlDataSet(new ByteArrayInputStream(
                stringWriter.toString().getBytes(StandardCharsets.UTF_8)));

        final ITable table = readBack.getTable("OTHER_TYPES");
        final Object[] row = {table.getValue(0, "UUID_VALUE"), table.getValue(0, "URI_VALUE"),
                table.getValue(0, "ENUM_VALUE"), table.getValue(0, "BUILDER_VALUE")};
        assertThat(stringWriter.toString())
                .as("The writer writes no global tag, which the reader refuses.")
                .doesNotContain("!!");
        assertThat(row)
                .as("The writer writes a value of another type as its text, instead of a global"
                        + " tag, or an empty mapping that loses the value.")
                .containsExactly(uuid.toString(), "http://x", "NEW", "sb");
    }

    @Test
    void testWrite_wholeNumberDecimals_writeIntegersThatReadBackWithEveryDigit() throws Exception
    {
        final BigDecimal[] amounts = {new BigDecimal("123456789012345678901234567890"),
                new BigDecimal("9007199254740993"), new BigDecimal("5"), new BigDecimal("-12"),
                new BigDecimal("12.50"), new BigDecimal("1E+3")};
        final DefaultTable table =
                new DefaultTable("AMOUNTS", new Column[] {new Column("AMOUNT", DataType.NUMERIC)});
        for (final BigDecimal amount : amounts)
        {
            table.addRow(new Object[] {amount});
        }
        final String expectedOutput = "AMOUNTS:\n" + "  - AMOUNT: 123456789012345678901234567890\n"
                + "  - AMOUNT: 9007199254740993\n" + "  - AMOUNT: 5\n" + "  - AMOUNT: -12\n"
                + "  - AMOUNT: 12.50\n" + "  - AMOUNT: 1E+3\n";
        final StringWriter stringWriter = new StringWriter();
        final YamlWriter yamlWriter = new YamlWriter(stringWriter);

        yamlWriter.write(new DefaultDataSet(table));

        assertThat(stringWriter.toString())
                .as("A decimal without a fraction is written as a plain integer, where SnakeYAML"
                        + " would write it with the tag !!float, which the reader reads as a"
                        + " double.")
                .isEqualTo(expectedOutput);
        final ITable readBackTable = new YamlDataSet(new ByteArrayInputStream(
                stringWriter.toString().getBytes(StandardCharsets.UTF_8))).getTable("AMOUNTS");
        final BigDecimal[] readBackAmounts = new BigDecimal[amounts.length];
        for (int row = 0; row < amounts.length; row++)
        {
            final Object readBackValue = readBackTable.getValue(row, "AMOUNT");
            readBackAmounts[row] = (BigDecimal) DataType.NUMERIC.typeCast(readBackValue);
        }
        assertThat(readBackAmounts)
                .as("Every decimal reads back with every digit, as a number that the column type"
                        + " parses.")
                .usingElementComparator(BigDecimal::compareTo).containsExactly(amounts);
    }

    @Test
    void testWrite_arrayAndListValues_writeASequenceTheReaderRejects() throws Exception
    {
        final IDataSet dataSet = new DataSetBuilder().table("SEQUENCES")
                .columns("ARRAY_VALUE", "LIST_VALUE")
                .row(new Object[] {1, 2}, Arrays.asList("a", "b")).build();
        final StringWriter stringWriter = new StringWriter();
        final YamlWriter yamlWriter = new YamlWriter(stringWriter);

        yamlWriter.write(dataSet);

        assertThat(stringWriter.toString())
                .as("An array and a list are written as YAML sequences, and not as the text of"
                        + " the array object.")
                .doesNotContain("[Ljava").doesNotContain("@");
        assertThatThrownBy(() -> new YamlDataSet(new ByteArrayInputStream(
                stringWriter.toString().getBytes(StandardCharsets.UTF_8))))
                        .as("The reader rejects a sequence in a cell, as for a document that"
                                + " holds one.")
                        .isInstanceOf(DataSetException.class);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void testWrite_textWithAControlCharacter_readsBackAsTheSameText(final boolean flowStyle)
            throws Exception
    {
        final String formFeed = "form\fFeed";
        final String nul = "nul\u0000x";
        final String escape = "esc\u001B[0m";
        final String delete = "del\u007Fx";
        final String c1Control = "c1\u0090dcs";
        final IDataSet dataSet = new DataSetBuilder().table("CONTROL_CHARACTERS")
                .columns("FORM_FEED", "NUL", "ESCAPE", "DELETE", "C1_CONTROL")
                .row(formFeed, nul, escape, delete, c1Control).build();
        final StringWriter stringWriter = new StringWriter();
        final YamlWriter yamlWriter = new YamlWriter(stringWriter, flowStyle);

        yamlWriter.write(dataSet);
        final IDataSet readBack = new YamlDataSet(new ByteArrayInputStream(
                stringWriter.toString().getBytes(StandardCharsets.UTF_8)));

        final ITable table = readBack.getTable("CONTROL_CHARACTERS");
        final Object[] row = {table.getValue(0, "FORM_FEED"), table.getValue(0, "NUL"),
                table.getValue(0, "ESCAPE"), table.getValue(0, "DELETE"),
                table.getValue(0, "C1_CONTROL")};
        assertThat(stringWriter.toString())
                .as("The writer writes text with a control character as a quoted value with YAML"
                        + " escapes, not as a !!binary value.")
                .doesNotContain("!!binary");
        assertThat(row)
                .as("The text with a control character reads back as the same text, in the block"
                        + " and in the flow style, where a !!binary value would read back as bytes.")
                .containsExactly(formFeed, nul, escape, delete, c1Control);
    }

    @ParameterizedTest
    @ValueSource(strings = {"a\uD83Db", "a\uD83D b", "a\uD83D\uD83D\uDE00"})
    void testWrite_unpairedSurrogateBeforeAnotherCharacter_throwsDataSetException(
            final String text) throws Exception
    {
        final IDataSet dataSet = new DataSetBuilder().table("CUSTOMER").columns("ID", "NAME")
                .row(1, "valid").row(2, text).build();
        final YamlWriter yamlWriter = new YamlWriter(new StringWriter());

        assertThatThrownBy(() -> yamlWriter.write(dataSet))
                .as("SnakeYAML would write a high surrogate and the character behind it as"
                        + " another character, so the writer must refuse the text and say where"
                        + " it is.")
                .isInstanceOf(DataSetException.class)
                .hasMessageContaining("'NAME'")
                .hasMessageContaining("'CUSTOMER'")
                .hasMessageContaining("row 1");
    }

    @Test
    void testWrite_surrogatesSnakeYamlKeeps_readBackAsTheSameText() throws Exception
    {
        final String pair = "pair \uD83D\uDE00 x";
        final String highAtTheEnd = "high\uD83D";
        final String lowAlone = "low\uDE00x";
        final IDataSet dataSet = new DataSetBuilder().table("CUSTOMER")
                .columns("PAIR", "HIGH_AT_THE_END", "LOW_ALONE")
                .row(pair, highAtTheEnd, lowAlone).build();
        final StringWriter stringWriter = new StringWriter();
        final YamlWriter yamlWriter = new YamlWriter(stringWriter);

        yamlWriter.write(dataSet);
        final IDataSet readBack = new YamlDataSet(new ByteArrayInputStream(
                stringWriter.toString().getBytes(StandardCharsets.UTF_8)));

        final ITable table = readBack.getTable("CUSTOMER");
        final Object[] row = {table.getValue(0, "PAIR"), table.getValue(0, "HIGH_AT_THE_END"),
                table.getValue(0, "LOW_ALONE")};
        assertThat(row)
                .as("SnakeYAML writes these surrogates as they are or escapes each one, so the"
                        + " writer must not refuse them.")
                .containsExactly(pair, highAtTheEnd, lowAlone);
    }

    @Test
    void testWrite_textWithTabLineFeedAndCarriageReturn_readsBackAsTheSameText() throws Exception
    {
        final String text = "tab\tnl\ncr\r";
        final IDataSet dataSet = new DataSetBuilder().table("WHITESPACE").columns("TEXT")
                .row(text).build();
        final StringWriter stringWriter = new StringWriter();
        final YamlWriter yamlWriter = new YamlWriter(stringWriter);

        yamlWriter.write(dataSet);
        final IDataSet readBack = new YamlDataSet(new ByteArrayInputStream(
                stringWriter.toString().getBytes(StandardCharsets.UTF_8)));

        assertThat(readBack.getTable("WHITESPACE").getValue(0, "TEXT"))
                .as("The tab, the line feed and the carriage return are printable to YAML, and"
                        + " the text with them reads back as the same text.")
                .isEqualTo(text);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void testWrite_textWithANextLine_readsBackAsTheSameText(final boolean flowStyle)
            throws Exception
    {
        final String nextLine = "nel\u0085x";
        final String nextLineAndLineFeed = "nel\u0085x\nlf";
        final IDataSet dataSet = new DataSetBuilder().table("NEXT_LINES")
                .columns("NEXT_LINE", "NEXT_LINE_AND_LINE_FEED")
                .row(nextLine, nextLineAndLineFeed).build();
        final StringWriter stringWriter = new StringWriter();
        final YamlWriter yamlWriter = new YamlWriter(stringWriter, flowStyle);

        yamlWriter.write(dataSet);
        final IDataSet readBack = new YamlDataSet(new ByteArrayInputStream(
                stringWriter.toString().getBytes(StandardCharsets.UTF_8)));

        final ITable table = readBack.getTable("NEXT_LINES");
        final Object[] row =
                {table.getValue(0, "NEXT_LINE"), table.getValue(0, "NEXT_LINE_AND_LINE_FEED")};
        assertThat(row)
                .as("Text with a NEL, a C1 control character that YAML 1.1 reads as a line"
                        + " break, reads back as the same text, in the block and in the flow"
                        + " style, where a block value would read the NEL back as a line feed.")
                .containsExactly(nextLine, nextLineAndLineFeed);
    }

    @Test
    void testWrite_byteArrayValue_stillWritesBinaryThatReadsBackAsTheBytes() throws Exception
    {
        final byte[] bytes = {0, 1, 2, 12, 27, 127};
        final IDataSet dataSet = new DataSetBuilder().table("BLOBS").columns("BLOB_VALUE")
                .row((Object) bytes).build();
        final StringWriter stringWriter = new StringWriter();
        final YamlWriter yamlWriter = new YamlWriter(stringWriter);

        yamlWriter.write(dataSet);
        final IDataSet readBack = new YamlDataSet(new ByteArrayInputStream(
                stringWriter.toString().getBytes(StandardCharsets.UTF_8)));

        assertThat(stringWriter.toString())
                .as("A byte array is not text, so the writer writes it as a !!binary value.")
                .contains("!!binary");
        assertThat(readBack.getTable("BLOBS").getValue(0, "BLOB_VALUE"))
                .as("The !!binary value reads back as the same bytes.").isEqualTo(bytes);
    }

    public static IDataSet getEmptyTableDataSet() throws DataSetException
    {
        final String col0 = "COL0";
        final Column[] columns =
                new Column[] {new Column(col0, DataType.UNKNOWN),};

        final DefaultTable table1 = new DefaultTable("TEST_TABLE", columns);
        table1.addRow();
        table1.setValue(0, col0, "value");
        final DefaultTable table2 = new DefaultTable("EMPTY_TABLE", columns);
        return new DefaultDataSet(table1, table2);
    }


    @Test
    void testWrite_withRowsInTableWithNoColumns_preservesRowCountOnRoundTrip() throws Exception
    {
        final DefaultTable table = new DefaultTable("NO_COLUMNS");
        table.addRow();
        table.addRow();

        final StringWriter stringWriter = new StringWriter();
        new YamlWriter(stringWriter).write(new DefaultDataSet(table));

        final IDataSet readBack = new YamlDataSet(new ByteArrayInputStream(
                stringWriter.toString().getBytes(StandardCharsets.UTF_8)));
        final ITable actualTable = readBack.getTable("NO_COLUMNS");

        assertThat(actualTable.getRowCount()).as("Rows of a table with no columns survive the round-trip.")
                .isEqualTo(2);
    }

    @Test
    void testWrite_streamingTableWithNoColumns_writesTheTableWithNoRows() throws Exception
    {
        final String xml = "<dataset><T/><U ID=\"1\"/></dataset>";
        final IDataSet source = new StreamingDataSet(
                new FlatXmlProducer(new InputSource(new StringReader(xml))));

        final StringWriter written = new StringWriter();
        new YamlWriter(written).write(source);

        final IDataSet actual = new YamlDataSet(
                new ByteArrayInputStream(written.toString().getBytes(StandardCharsets.UTF_8)));
        assertThat(actual.getTable("T").getRowCount())
                .as("A streaming table with no columns has no row count, so it is written with no rows.")
                .isEqualTo(0);
        assertThat(actual.getTable("U").getRowCount()).as("The row of U after it.").isEqualTo(1);
    }

    @Test
    void testWrite_tableNameTwiceAndAColumnOnlyItsLaterOccurrenceHoldsNull_keepsTheColumnOnReadBack()
            throws Exception
    {
        final DefaultTable first = new DefaultTable("T1", new Column[] {new Column("ID", DataType.UNKNOWN)});
        first.addRow();
        first.setValue(0, "ID", "1");
        final DefaultTable second = new DefaultTable("T1",
                new Column[] {new Column("ID", DataType.UNKNOWN), new Column("V", DataType.UNKNOWN)});
        second.addRow();
        second.setValue(0, "ID", "2");
        second.setValue(0, "V", null);
        final IDataSet source = dataSetYieldingInOrder(first, second);

        final StringWriter written = new StringWriter();
        new YamlWriter(written).write(source);
        final IDataSet actual = new YamlDataSet(new ByteArrayInputStream(written.toString().getBytes(StandardCharsets.UTF_8)));
        final ITable actualTable = actual.getTable("T1");

        assertThat(actualTable.getTableMetaData().getColumns()).as("The columns of T1.")
                .extracting(Column::getColumnName).containsExactly("ID", "V");
        assertThat(actualTable.getRowCount()).as("Both rows of T1.").isEqualTo(2);
        assertThat(actualTable.getValue(0, "V")).as("V of row 0.").isNull();
        assertThat(actualTable.getValue(1, "V")).as("V of row 1.").isNull();
    }

    @Test
    void testWrite_tableNameTwiceWithAZeroColumnOccurrenceFirst_writesTheNullsOfTheFirstRowWithColumns()
            throws Exception
    {
        final DefaultTable noColumns = new DefaultTable("T1");
        noColumns.addRow();
        final DefaultTable withColumns = new DefaultTable("T1",
                new Column[] {new Column("ID", DataType.UNKNOWN), new Column("V", DataType.UNKNOWN)});
        withColumns.addRow();
        withColumns.setValue(0, "ID", "2");
        withColumns.setValue(0, "V", null);
        final IDataSet source = dataSetYieldingInOrder(noColumns, withColumns);

        final StringWriter written = new StringWriter();
        new YamlWriter(written).write(source);
        final String text = written.toString();

        assertThat(text).as("The written YAML must carry V, null, for the first row with columns.")
                .contains("V: null");
    }

    private static IDataSet dataSetYieldingInOrder(final ITable... tables) throws DataSetException
    {
        return new AbstractDataSet()
        {
            @Override
            protected ITableIterator createIterator(final boolean reversed) throws DataSetException
            {
                return new DefaultTableIterator(tables, reversed);
            }
        };
    }
}
