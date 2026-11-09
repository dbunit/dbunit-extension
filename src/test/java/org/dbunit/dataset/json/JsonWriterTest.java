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

package org.dbunit.dataset.json;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.io.FilterWriter;
import java.io.IOException;
import java.io.StringReader;
import java.io.StringWriter;
import java.io.Writer;
import java.math.BigDecimal;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Collections;
import java.util.UUID;

import org.dbunit.Assertion;
import org.dbunit.dataset.AbstractDataSet;
import org.dbunit.dataset.Column;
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
import org.xml.sax.InputSource;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Tests for {@link JsonWriter}.
 *
 * @author Jeff Jensen
 */
public class JsonWriterTest
{
    private static IDataSet buildTwoTableDataSet() throws Exception
    {
        final String col0 = "COL0";
        final String col1 = "COL1";
        final Column[] columns =
                new Column[] {new Column(col0, DataType.UNKNOWN), new Column(col1, DataType.UNKNOWN)};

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

    private static IDataSet buildEmptyTableDataSet() throws DataSetException
    {
        final Column[] columns =
                new Column[] {new Column("COL0", DataType.UNKNOWN)};
        final DefaultTable table1 = new DefaultTable("TEST_TABLE", columns);
        table1.addRow();
        table1.setValue(0, "COL0", "value");
        final DefaultTable table2 = new DefaultTable("EMPTY_TABLE", columns);
        return new DefaultDataSet(table1, table2);
    }

    @Test
    void testWrite_withTwoTables_producesValidJsonWithExpectedStructure() throws Exception
    {
        final IDataSet dataSet = buildTwoTableDataSet();
        final StringWriter stringWriter = new StringWriter();
        new JsonWriter(stringWriter).write(dataSet);

        final ObjectMapper mapper = new ObjectMapper();
        final JsonNode root =
                mapper.readTree(new ByteArrayInputStream(
                        stringWriter.toString().getBytes(StandardCharsets.UTF_8)));

        assertThat(root.isObject()).as("root is object.").isTrue();
        assertThat(root.size()).as("table count.").isEqualTo(2);

        final JsonNode table1 = root.get("TABLE1");
        assertThat(table1.isArray()).as("TABLE1 is array.").isTrue();
        assertThat(table1.size()).as("TABLE1 row count.").isEqualTo(2);
        assertThat(table1.get(0).get("COL0").asText()).as("TABLE1 row 0 COL0.").isEqualTo("t1c0r0");
        assertThat(table1.get(0).get("COL1").asText()).as("TABLE1 row 0 COL1.").isEqualTo("t1c1r0");
        assertThat(table1.get(1).get("COL0").asText()).as("TABLE1 row 1 COL0.").isEqualTo("t1c0r1");
        assertThat(table1.get(1).get("COL1").asText()).as("TABLE1 row 1 COL1.").isEqualTo("t1c1r1");

        final JsonNode table2 = root.get("TABLE2");
        assertThat(table2.isArray()).as("TABLE2 is array.").isTrue();
        assertThat(table2.size()).as("TABLE2 row count.").isEqualTo(1);
        assertThat(table2.get(0).get("COL0").asText()).as("TABLE2 row 0 COL0.").isEqualTo("t2c0r0");
    }

    @Test
    void testWrite_withEmptyTable_producesEmptyArrayForEmptyTable() throws Exception
    {
        final IDataSet dataSet = buildEmptyTableDataSet();
        final StringWriter stringWriter = new StringWriter();
        new JsonWriter(stringWriter).write(dataSet);

        final ObjectMapper mapper = new ObjectMapper();
        final JsonNode root =
                mapper.readTree(new ByteArrayInputStream(
                        stringWriter.toString().getBytes(StandardCharsets.UTF_8)));

        final JsonNode emptyTable = root.get("EMPTY_TABLE");
        assertThat(emptyTable.isArray()).as("EMPTY_TABLE is array.").isTrue();
        assertThat(emptyTable.size()).as("EMPTY_TABLE row count.").isZero();
    }

    @Test
    void testWrite_withNullCellValue_omitsNullKeyFromJsonRow() throws Exception
    {
        final String col0 = "COL0";
        final String col1 = "COL1";
        final Column[] columns =
                new Column[] {new Column(col0, DataType.UNKNOWN), new Column(col1, DataType.UNKNOWN)};

        final DefaultTable table = new DefaultTable("TEST_TABLE", columns);
        table.addRow();
        table.setValue(0, col0, "c0r0");
        table.setValue(0, col1, "c1r0");
        table.addRow();
        table.setValue(1, col0, "c0r1");
        table.setValue(1, col1, null);

        final StringWriter stringWriter = new StringWriter();
        new JsonWriter(stringWriter).write(new DefaultDataSet(table));

        final ObjectMapper mapper = new ObjectMapper();
        final JsonNode root =
                mapper.readTree(new ByteArrayInputStream(
                        stringWriter.toString().getBytes(StandardCharsets.UTF_8)));

        final JsonNode rows = root.get("TEST_TABLE");
        assertThat(rows.get(0).has("COL1")).as("row 0 has COL1.").isTrue();
        assertThat(rows.get(1).has("COL1")).as("row 1 omits null COL1.").isFalse();
    }

    @Test
    void testWrite_withValidDataSet_writesAndReadsBackEquivalentData() throws Exception
    {
        final IDataSet expectedDataSet = buildTwoTableDataSet();
        final StringWriter stringWriter = new StringWriter();
        new JsonWriter(stringWriter).write(expectedDataSet);

        final IDataSet actualDataSet = new JsonDataSet(
                new ByteArrayInputStream(stringWriter.toString().getBytes(StandardCharsets.UTF_8)));

        assertThat(actualDataSet.getTableNames()).as("table names.")
                .containsExactly(expectedDataSet.getTableNames());
        Assertion.assertEquals(expectedDataSet, actualDataSet);
    }

    @Test
    void testWrite_withNoValueCells_writesNullInFirstRowAndLeavesKeyOutOfLaterRows()
            throws Exception
    {
        final String col0 = "COL0";
        final String col1 = "COL1";
        final String col2 = "COL2";
        final Column[] columns = new Column[] {new Column(col0, DataType.UNKNOWN),
                new Column(col1, DataType.UNKNOWN), new Column(col2, DataType.UNKNOWN)};

        final DefaultTable table = new DefaultTable("TEST_TABLE", columns);
        table.addRow();
        table.setValue(0, col0, "c0r0");
        table.setValue(0, col1, ITable.NO_VALUE);
        table.setValue(0, col2, "c2r0");
        table.addRow();
        table.setValue(1, col0, "c0r1");
        table.setValue(1, col1, "c1r1");
        table.setValue(1, col2, ITable.NO_VALUE);

        final StringWriter stringWriter = new StringWriter();
        new JsonWriter(stringWriter).write(new DefaultDataSet(table));

        final ObjectMapper mapper = new ObjectMapper();
        final JsonNode root = mapper.readTree(stringWriter.toString());
        final JsonNode rows = root.get("TEST_TABLE");
        assertThat(rows.get(0).has("COL1")).as("row 0 has COL1.").isTrue();
        assertThat(rows.get(0).get("COL1").isNull())
                .as("A cell with no value is written as null in the first row, which carries"
                        + " every column.")
                .isTrue();
        assertThat(rows.get(1).has("COL2"))
                .as("A cell with no value is left out of a later row, as a null is.").isFalse();
        assertThat(rows.get(1).get("COL1").asText()).as("row 1 COL1.").isEqualTo("c1r1");
    }

    @Test
    void testWrite_dateTimeAndTimestampValues_writesThemAsJdbcEscapeText() throws Exception
    {
        final Column[] columns = {new Column("D", DataType.DATE),
                new Column("TS", DataType.TIMESTAMP), new Column("T", DataType.TIME),
                new Column("LDT", DataType.TIMESTAMP)};
        final DefaultTable table = new DefaultTable("TEST_TABLE", columns);
        table.addRow(new Object[] {java.sql.Date.valueOf("2024-03-01"),
                java.sql.Timestamp.valueOf("2024-03-01 10:15:30"),
                java.sql.Time.valueOf("10:15:30"), LocalDateTime.of(2024, 3, 1, 10, 15, 30)});

        final StringWriter stringWriter = new StringWriter();
        new JsonWriter(stringWriter).write(new DefaultDataSet(table));

        final JsonNode row = new ObjectMapper().readTree(stringWriter.toString())
                .get("TEST_TABLE").get(0);
        final Object[] actual = {row.get("D").asText(), row.get("TS").asText(),
                row.get("T").asText(), row.get("LDT").asText()};
        assertThat(actual)
                .as("A date, a timestamp, a time and a java.time date and time are written as the"
                        + " text a column type parses, not as a number of milliseconds.")
                .containsExactly("2024-03-01", "2024-03-01 10:15:30.0", "10:15:30",
                        "2024-03-01 10:15:30.0");
        assertThat(row.get("D").isTextual()).as("The date is a JSON string.").isTrue();
    }

    @Test
    void testWrite_beanValue_writesItsToStringTextThatReadsBackAsTheText() throws Exception
    {
        final DefaultTable table = new DefaultTable("TEST_TABLE",
                new Column[] {new Column("BEAN", DataType.UNKNOWN)});
        table.addRow(new Object[] {new Bean("n1")});

        final String json = writeToJson(new DefaultDataSet(table));

        final JsonNode cell = new ObjectMapper().readTree(json).get("TEST_TABLE").get(0).get("BEAN");
        assertThat(cell.isTextual())
                .as("A value that Jackson would write as an object of its properties is written as"
                        + " a JSON string.")
                .isTrue();
        assertThat(readBack(json).getTable("TEST_TABLE").getValue(0, "BEAN"))
                .as("The value reads back as its toString() text, not as the JSON text of an"
                        + " object of its properties.")
                .isEqualTo("Bean(n1)");
    }

    @Test
    void testWrite_objectWithoutProperties_writesItsToStringTextInsteadOfFailing() throws Exception
    {
        final DefaultTable table = new DefaultTable("TEST_TABLE",
                new Column[] {new Column("EMPTY", DataType.UNKNOWN)});
        table.addRow(new Object[] {new Empty()});

        final String json = writeToJson(new DefaultDataSet(table));

        assertThat(readBack(json).getTable("TEST_TABLE").getValue(0, "EMPTY"))
                .as("A value with no properties, which Jackson refuses to write, is written as its"
                        + " toString() text.")
                .isEqualTo("empty");
    }

    @Test
    void testWrite_uuidUriEnumAndStringBuilderValues_writeTheirText() throws Exception
    {
        final UUID uuid = UUID.fromString("55a54008-ad1b-4c7a-8d4c-0a3c8f2b1e11");
        final DefaultTable table = new DefaultTable("TEST_TABLE",
                new Column[] {new Column("UUID_VALUE", DataType.UNKNOWN),
                        new Column("URI_VALUE", DataType.UNKNOWN),
                        new Column("ENUM_VALUE", DataType.UNKNOWN),
                        new Column("BUILDER_VALUE", DataType.UNKNOWN)});
        table.addRow(new Object[] {uuid, URI.create("http://x"), Thread.State.NEW,
                new StringBuilder("sb")});

        final ITable readBack = readBack(writeToJson(new DefaultDataSet(table))).getTable("TEST_TABLE");

        final Object[] row = {readBack.getValue(0, "UUID_VALUE"), readBack.getValue(0, "URI_VALUE"),
                readBack.getValue(0, "ENUM_VALUE"), readBack.getValue(0, "BUILDER_VALUE")};
        assertThat(row)
                .as("A UUID, a URI, an enum value and a StringBuilder are written as their text,"
                        + " as the YAML writer writes them.")
                .containsExactly(uuid.toString(), "http://x", "NEW", "sb");
    }

    @Test
    void testWrite_numberBooleanAndByteArrayValues_stayAsTheirJsonTypes() throws Exception
    {
        final DefaultTable table = new DefaultTable("TEST_TABLE",
                new Column[] {new Column("INT_VALUE", DataType.UNKNOWN),
                        new Column("DECIMAL_VALUE", DataType.UNKNOWN),
                        new Column("BOOLEAN_VALUE", DataType.UNKNOWN),
                        new Column("BYTES_VALUE", DataType.UNKNOWN)});
        table.addRow(new Object[] {7, new BigDecimal("1.50"), Boolean.TRUE, new byte[] {1, 2, 3}});

        final String json = writeToJson(new DefaultDataSet(table));

        final JsonNode row = new ObjectMapper().readTree(json).get("TEST_TABLE").get(0);
        final Object[] actual = {row.get("INT_VALUE").isNumber(), row.get("DECIMAL_VALUE").isNumber(),
                row.get("BOOLEAN_VALUE").isBoolean(), row.get("BYTES_VALUE").asText()};
        assertThat(actual)
                .as("A number and a boolean stay a JSON number and boolean, and a byte array stays"
                        + " the Base64 text that Jackson writes for it.")
                .containsExactly(true, true, true, "AQID");
    }

    @Test
    void testWrite_arrayCollectionAndMapValues_stayJsonStructuresThatReadBackAsJsonText()
            throws Exception
    {
        final DefaultTable table = new DefaultTable("TEST_TABLE",
                new Column[] {new Column("ARRAY_VALUE", DataType.UNKNOWN),
                        new Column("LIST_VALUE", DataType.UNKNOWN),
                        new Column("MAP_VALUE", DataType.UNKNOWN)});
        table.addRow(new Object[] {new Object[] {1, 2}, Arrays.asList("a", "b"),
                Collections.singletonMap("k", "v")});

        final String json = writeToJson(new DefaultDataSet(table));

        final JsonNode row = new ObjectMapper().readTree(json).get("TEST_TABLE").get(0);
        final Object[] structure = {row.get("ARRAY_VALUE").isArray(), row.get("LIST_VALUE").isArray(),
                row.get("MAP_VALUE").isObject()};
        assertThat(structure)
                .as("An array, a collection and a map stay a JSON array and a JSON object, which"
                        + " a json or jsonb column wants.")
                .containsExactly(true, true, true);
        final ITable readBack = readBack(json).getTable("TEST_TABLE");
        final Object[] text = {readBack.getValue(0, "ARRAY_VALUE"), readBack.getValue(0, "LIST_VALUE"),
                readBack.getValue(0, "MAP_VALUE")};
        assertThat(text)
                .as("The reader hands a JSON array or object to the column type as its compact"
                        + " JSON text.")
                .containsExactly("[1,2]", "[\"a\",\"b\"]", "{\"k\":\"v\"}");
    }

    private static String writeToJson(final IDataSet dataSet) throws DataSetException
    {
        final StringWriter stringWriter = new StringWriter();
        new JsonWriter(stringWriter).write(dataSet);
        return stringWriter.toString();
    }

    private static IDataSet readBack(final String json) throws DataSetException
    {
        return new JsonDataSet(new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)));
    }

    /**
     * A value that Jackson writes as an object of its getter properties, as the driver's object
     * for a column type that dbUnit does not recognize in a query table.
     */
    public static final class Bean
    {
        private final String _name;

        Bean(final String name)
        {
            this._name = name;
        }

        public String getName()
        {
            return _name;
        }

        @Override
        public String toString()
        {
            return "Bean(" + _name + ")";
        }
    }

    /**
     * A value with no properties, which Jackson refuses to write as an object.
     */
    public static final class Empty
    {
        @Override
        public String toString()
        {
            return "empty";
        }
    }

    @Test
    void testWrite_withColumnNullInEveryRow_preservesColumnOnRoundTrip() throws Exception
    {
        final String col0 = "COL0";
        final String col1 = "COL1";
        final Column[] columns =
                new Column[] {new Column(col0, DataType.UNKNOWN), new Column(col1, DataType.UNKNOWN)};

        final DefaultTable table = new DefaultTable("TEST_TABLE", columns);
        table.addRow();
        table.setValue(0, col0, "c0r0");
        table.setValue(0, col1, null);
        table.addRow();
        table.setValue(1, col0, "c0r1");
        table.setValue(1, col1, null);

        final StringWriter stringWriter = new StringWriter();
        new JsonWriter(stringWriter).write(new DefaultDataSet(table));

        final IDataSet actualDataSet = new JsonDataSet(
                new ByteArrayInputStream(stringWriter.toString().getBytes(StandardCharsets.UTF_8)));
        final ITable actualTable = actualDataSet.getTable("TEST_TABLE");

        assertThat(actualTable.getTableMetaData().getColumns())
                .as("column that is null in every row still exists after round-trip.").hasSize(2);
        assertThat(actualTable.getValue(0, col1)).as("row 0 COL1.").isNull();
        assertThat(actualTable.getValue(1, col1)).as("row 1 COL1.").isNull();
    }

    @Test
    void testWrite_withValidDataSet_doesNotCloseSuppliedWriter() throws Exception
    {
        final IDataSet dataSet = buildTwoTableDataSet();
        final StringWriter stringWriter = new StringWriter();
        final TrackedCloseWriter trackedWriter = new TrackedCloseWriter(stringWriter);

        new JsonWriter(trackedWriter).write(dataSet);

        assertThat(trackedWriter.closed).as("JsonWriter must not close the caller-supplied writer.").isFalse();
    }

    private static final class TrackedCloseWriter extends FilterWriter
    {
        private boolean closed;

        TrackedCloseWriter(final Writer out)
        {
            super(out);
        }

        @Override
        public void close() throws IOException
        {
            closed = true;
        }
    }

    @Test
    void testWrite_withRowsInTableWithNoColumns_preservesRowCountOnRoundTrip() throws Exception
    {
        final DefaultTable table = new DefaultTable("NO_COLUMNS");
        table.addRow();
        table.addRow();

        final StringWriter stringWriter = new StringWriter();
        new JsonWriter(stringWriter).write(new DefaultDataSet(table));

        final IDataSet actualDataSet = new JsonDataSet(
                new ByteArrayInputStream(stringWriter.toString().getBytes(StandardCharsets.UTF_8)));
        final ITable actualTable = actualDataSet.getTable("NO_COLUMNS");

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
        new JsonWriter(written).write(source);

        final IDataSet actual = new JsonDataSet(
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
        new JsonWriter(written).write(source);
        final IDataSet actual = new JsonDataSet(new ByteArrayInputStream(written.toString().getBytes(StandardCharsets.UTF_8)));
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
        new JsonWriter(written).write(source);
        final String text = written.toString();

        assertThat(text).as("The written JSON must carry V, null, for the first row with columns.")
                .contains("\"V\" : null");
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
