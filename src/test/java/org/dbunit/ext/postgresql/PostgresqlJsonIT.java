package org.dbunit.ext.postgresql;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import java.io.ByteArrayInputStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.sql.Statement;
import java.sql.Types;
import java.util.Objects;

import org.dbunit.Assertion;
import org.dbunit.DatabaseEnvironment;
import org.dbunit.database.DatabaseConfig;
import org.dbunit.database.IDatabaseConnection;
import org.dbunit.dataset.Column;
import org.dbunit.dataset.IDataSet;
import org.dbunit.dataset.ITable;
import org.dbunit.dataset.ITableMetaData;
import org.dbunit.dataset.ReplacementDataSet;
import org.dbunit.dataset.json.JsonDataSet;
import org.dbunit.dataset.xml.FlatXmlDataSetBuilder;
import org.dbunit.dataset.xml.XmlDataSet;
import org.dbunit.operation.DatabaseOperation;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.xml.sax.InputSource;

import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Integration test proving {@link JsonType} round-trips PostgreSQL
 * {@code json}/{@code jsonb} column values, including a null value, through
 * a real database (issue 574).
 *
 * @author Jeff Jensen
 * @since 3.5.0
 */
@EnabledIfSystemProperty(named = "dbunit.profile", matches = "postgresql")
class PostgresqlJsonIT
{
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    private IDatabaseConnection _connection;
    private final String testTable = "json_test";
    // @formatter:off
    private static final String xmlData = "<?xml version=\"1.0\"?>" +
            "<dataset>" +
            "<JSON_TEST ID=\"1\" DATA=\"{&quot;a&quot;:1}\" DATA_B=\"{&quot;b&quot;:2}\" />" +
            "<JSON_TEST ID=\"2\" DATA=\"[NULL]\" DATA_B=\"[NULL]\" />" +
            "</dataset>";
    // @formatter:on

    @BeforeEach
    protected void setUp() throws Exception
    {
        // Load active postgreSQL profile and connection from Maven pom.xml.
        _connection = DatabaseEnvironment.getInstance().getConnection();
        try (Statement stat = _connection.getConnection().createStatement())
        {
            stat.execute("DROP TABLE IF EXISTS " + testTable + ";");
            stat.execute("CREATE TABLE " + testTable
                    + "(ID INTEGER NOT NULL, DATA json, DATA_B jsonb);");
        }
        // Mirrors PostgresqlUuidIT: the table isn't visible to a fresh
        // dataset without reopening the connection.
        _connection.close();
        _connection = DatabaseEnvironment.getInstance().getConnection();
    }

    @AfterEach
    protected void tearDown() throws Exception
    {
        if (!Objects.isNull(_connection))
        {
            try (Statement stat =
                    _connection.getConnection().createStatement())
            {
                stat.execute("DROP TABLE IF EXISTS " + testTable + ";");
            } finally
            {
                _connection.close();
                _connection = null;
            }
        }
    }

    @Test
    void testJsonDataType_withJsonAndJsonbColumns_roundTripsThroughDatabase()
            throws Exception
    {
        assertThat(_connection).as("didn't get a connection.").isNotNull();
        final DatabaseConfig config = _connection.getConfig();
        config.setProperty(DatabaseConfig.PROPERTY_DATATYPE_FACTORY,
                new PostgresqlDataTypeFactory());

        final ReplacementDataSet dataSet =
                new ReplacementDataSet(new FlatXmlDataSetBuilder()
                        .build(new InputSource(new StringReader(xmlData))));
        dataSet.addReplacementObject("[NULL]", null);
        dataSet.setStrictReplacement(true);

        final IDataSet metaDataSet = _connection.createDataSet();
        final ITableMetaData itmd = metaDataSet.getTableMetaData(testTable);
        boolean dataChecked = false;
        boolean dataBChecked = false;
        for (final Column col : itmd.getColumns())
        {
            if ("DATA".equalsIgnoreCase(col.getColumnName()))
            {
                dataChecked = true;
                assertThat(col.getDataType().getSqlType())
                        .as("DATA column sql type.").isEqualTo(Types.OTHER);
                assertThat(col.getSqlTypeName()).as("DATA column sql type name.")
                        .isEqualTo("json");
            } else if ("DATA_B".equalsIgnoreCase(col.getColumnName()))
            {
                dataBChecked = true;
                assertThat(col.getDataType().getSqlType())
                        .as("DATA_B column sql type.").isEqualTo(Types.OTHER);
                assertThat(col.getSqlTypeName()).as("DATA_B column sql type name.")
                        .isEqualTo("jsonb");
            }
        }
        assertThat(dataChecked).as("The DATA column should be present in the metadata.")
                .isTrue();
        assertThat(dataBChecked).as("The DATA_B column should be present in the metadata.")
                .isTrue();

        DatabaseOperation.CLEAN_INSERT.execute(_connection, dataSet);

        final IDataSet actualDataSet = _connection.createDataSet();
        final ITable actualTable = actualDataSet.getTable(testTable);

        // PostgreSQL stores "json" verbatim but reformats "jsonb" on write
        // (e.g. inserted whitespace), so compare parsed document structure
        // rather than raw text.
        assertThat(OBJECT_MAPPER.readTree(
                String.valueOf(actualTable.getValue(0, "DATA"))))
                        .as("DATA (json) row 0 should round-trip the same document.")
                        .isEqualTo(OBJECT_MAPPER.readTree("{\"a\":1}"));
        assertThat(OBJECT_MAPPER.readTree(
                String.valueOf(actualTable.getValue(0, "DATA_B"))))
                        .as("DATA_B (jsonb) row 0 should round-trip the same document.")
                        .isEqualTo(OBJECT_MAPPER.readTree("{\"b\":2}"));

        assertThat(actualTable.getValue(1, "DATA"))
                .as("DATA (json) row 1 should be null.").isNull();
        assertThat(actualTable.getValue(1, "DATA_B"))
                .as("DATA_B (jsonb) row 1 should be null.").isNull();
    }

    @Test
    void testAssertEqualsByQuery_fullXmlNoneCells_matchDatabaseNulls() throws Exception
    {
        try (Statement stat = _connection.getConnection().createStatement())
        {
            stat.execute("INSERT INTO " + testTable + " VALUES (1, NULL, NULL)");
        }
        _connection.getConfig().setProperty(DatabaseConfig.PROPERTY_DATATYPE_FACTORY,
                new PostgresqlDataTypeFactory());
        // @formatter:off
        final IDataSet expected = new XmlDataSet(new StringReader("<dataset>"
                + "<table name=\"JSON_TEST\"><column>ID</column><column>DATA</column><column>DATA_B</column>"
                + "<row><value>1</value><none/><none/></row></table></dataset>"));
        // @formatter:on

        assertThatCode(() -> Assertion.assertEqualsByQuery(expected, _connection,
                "select * from " + testTable, "JSON_TEST", new String[0]))
                        .as("A full XML cell with no value should equal a null json and jsonb value.")
                        .doesNotThrowAnyException();
    }

    @Test
    void testJsonDataSet_withObjectAndArrayCells_storesTheJsonThroughDatabase() throws Exception
    {
        assertThat(_connection).as("didn't get a connection.").isNotNull();
        final DatabaseConfig config = _connection.getConfig();
        config.setProperty(DatabaseConfig.PROPERTY_DATATYPE_FACTORY,
                new PostgresqlDataTypeFactory());
        final String json = "{\"JSON_TEST\": [{\"ID\": 1,"
                + " \"DATA\": {\"type\": \"click\", \"n\": 1}, \"DATA_B\": [1, {\"x\": null}]}]}";
        final IDataSet dataSet =
                new JsonDataSet(new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)));

        DatabaseOperation.CLEAN_INSERT.execute(_connection, dataSet);

        final ITable actualTable = _connection.createDataSet().getTable(testTable);
        assertThat(OBJECT_MAPPER.readTree(String.valueOf(actualTable.getValue(0, "DATA"))))
                .as("A JSON object cell reaches a json column as JSON, which the database"
                        + " accepts and stores as the same document.")
                .isEqualTo(OBJECT_MAPPER.readTree("{\"type\":\"click\",\"n\":1}"));
        assertThat(OBJECT_MAPPER.readTree(String.valueOf(actualTable.getValue(0, "DATA_B"))))
                .as("A JSON array cell reaches a jsonb column as JSON, which the database"
                        + " accepts and stores as the same document.")
                .isEqualTo(OBJECT_MAPPER.readTree("[1,{\"x\":null}]"));
    }

    @Test
    void testGetTable_noPrimaryKeyJsonColumnAndSortAllColumns_readsTheRows() throws Exception
    {
        try (Statement stat = _connection.getConnection().createStatement())
        {
            stat.execute("INSERT INTO " + testTable + " VALUES (1, '{\"a\":1}', '{\"b\":2}')");
        }
        final DatabaseConfig config = _connection.getConfig();
        config.setProperty(DatabaseConfig.PROPERTY_DATATYPE_FACTORY,
                new PostgresqlDataTypeFactory());
        config.setProperty(DatabaseConfig.FEATURE_SORT_ALL_COLUMNS_WHEN_NO_PRIMARY_KEY, true);
        try
        {
            final ITable table = _connection.createDataSet().getTable(testTable);

            assertThat(table.getRowCount())
                    .as("The table has no primary key, so the read orders by every column"
                            + " PostgreSQL can order by, which leaves out the json column.")
                    .isEqualTo(1);
        }
        finally
        {
            config.setProperty(DatabaseConfig.FEATURE_SORT_ALL_COLUMNS_WHEN_NO_PRIMARY_KEY, false);
        }
    }
}
