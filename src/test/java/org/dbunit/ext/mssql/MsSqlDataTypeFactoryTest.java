package org.dbunit.ext.mssql;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Types;

import org.dbunit.Assertion;
import org.dbunit.dataset.Column;
import org.dbunit.dataset.DataSetException;
import org.dbunit.dataset.DefaultTable;
import org.dbunit.dataset.ITable;
import org.dbunit.dataset.datatype.DataType;
import org.dbunit.dataset.datatype.IDataTypeFactory;
import org.dbunit.dataset.datatype.UuidAwareBytesDataType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Created By: fede Date: 8-set-2004 Time: 15.08.55
 *
 * Last Checkin: $Author$ Date: $Date$ Revision: $Revision$
 */
public class MsSqlDataTypeFactoryTest
{
    public IDataTypeFactory createFactory() throws Exception
    {
        return new MsSqlDataTypeFactory();
    }

    @Test
    void testCreateCharDataType_withNcharSqlType_returnsCharDataType() throws Exception
    {
        final int sqlType = MsSqlDataTypeFactory.NCHAR;
        final String sqlTypeName = "nchar";

        final DataType expected = DataType.CHAR;
        final DataType actual =
                createFactory().createDataType(sqlType, sqlTypeName);
        assertThat(actual).as("type").isEqualTo(expected);
    }

    @Test
    void testCreateVarcharDataType_withNvarcharSqlType_returnsVarcharDataType() throws Exception
    {
        final int sqlType = MsSqlDataTypeFactory.NVARCHAR;
        final String sqlTypeName = "nvarchar";

        final DataType expected = DataType.VARCHAR;
        final DataType actual =
                createFactory().createDataType(sqlType, sqlTypeName);
        assertThat(actual).as("type").isEqualTo(expected);
    }

    @Test
    void testCreateLongVarcharDataTypeFromNtext_withNtextSqlType_returnsLongVarcharDataType() throws Exception
    {
        final int sqlType = MsSqlDataTypeFactory.NTEXT;
        final String sqlTypeName = "ntext";

        final DataType expected = MsSqlDataTypeFactory.UNORDERABLE_LONGVARCHAR;
        final DataType actual =
                createFactory().createDataType(sqlType, sqlTypeName);
        assertThat(actual).as("type").isEqualTo(expected);
    }

    @Test
    void testCreateLongVarcharDataTypeFromNtextMsSql2005_withMsSql2005NtextType_returnsLongVarcharDataType() throws Exception
    {
        final int sqlType = MsSqlDataTypeFactory.NTEXT_MSSQL_2005;
        final String sqlTypeName = "ntext";

        final DataType expected = MsSqlDataTypeFactory.UNORDERABLE_LONGVARCHAR;
        final DataType actual =
                createFactory().createDataType(sqlType, sqlTypeName);
        assertThat(actual).as("type").isEqualTo(expected);
    }

    @Test
    void testCreateUniqueIdentifierType_withUniqueIdentifierTypeName_returnsUniqueIdentifierTypeInstance() throws Exception
    {
        final int sqlType = Types.CHAR;
        final String sqlTypeName = UniqueIdentifierType.UNIQUE_IDENTIFIER_TYPE;

        final DataType actual =
                createFactory().createDataType(sqlType, sqlTypeName);
        assertTrue(actual instanceof UniqueIdentifierType);
    }

    @Test
    void testCreateDateTimeOffsetType_withDateTimeOffsetTypeName_returnsDateTimeOffsetTypeInstance() throws Exception
    {
        final int sqlType = DateTimeOffsetType.TYPE;
        final String sqlTypeName = "datetimeoffset";

        final DataType actual =
                createFactory().createDataType(sqlType, sqlTypeName);
        assertTrue(actual instanceof DateTimeOffsetType);
    }

    @ParameterizedTest
    @CsvSource({"-1, text", "-1, TEXT", "-10, ntext", "-16, ntext", "-16, xml", "-4, image",
            "-3, geography", "-3, geometry"})
    void testCreateDataType_columnSqlServerCannotOrderBy_isNotOrderable(final int sqlType,
            final String sqlTypeName) throws Exception
    {
        final DataType actual = createFactory().createDataType(sqlType, sqlTypeName);

        assertThat(actual.isOrderable())
                .as("SQL Server refuses a %s column in an ORDER BY, so the sort-all order must"
                        + " leave it out.", sqlTypeName)
                .isFalse();
    }

    @ParameterizedTest
    @CsvSource({"-1, text, LONGVARCHAR, -1", "-10, ntext, LONGVARCHAR, -1",
            "-16, ntext, LONGVARCHAR, -1", "-16, xml, LONGVARCHAR, -1",
            "-4, image, LONGVARBINARY, -4", "-3, geography, VARBINARY, -3",
            "-3, geometry, VARBINARY, -3"})
    void testCreateDataType_columnSqlServerCannotOrderBy_keepsTheSqlTypeOfTheTypeItReplaces(
            final int sqlType, final String sqlTypeName, final String expectedName,
            final int expectedSqlType) throws Exception
    {
        final DataType actual = createFactory().createDataType(sqlType, sqlTypeName);

        assertThat(actual.toString())
                .as("A %s column keeps the name of the data type it replaces.", sqlTypeName)
                .isEqualTo(expectedName);
        assertThat(actual.getSqlType())
                .as("A %s column keeps the SQL type of the data type it replaces.", sqlTypeName)
                .isEqualTo(expectedSqlType);
    }

    @ParameterizedTest
    @CsvSource({"-4, image", "-3, geography", "-3, geometry"})
    void testCreateDataType_binaryColumnSqlServerCannotOrderBy_staysUuidAware(final int sqlType,
            final String sqlTypeName) throws Exception
    {
        final DataType actual = createFactory().createDataType(sqlType, sqlTypeName);

        final Object bytes = actual.typeCast("uuid'791ae85a-d8d0-11e2-8c43-50e549c9b654'");
        assertThat((byte[]) bytes)
                .as("A %s column still reads a uuid value as the 16 bytes of the UUID.",
                        sqlTypeName)
                .hasSize(16);
        assertThat(actual)
                .as("A %s column still compares with an expected column of the generic binary"
                        + " types.", sqlTypeName)
                .isInstanceOf(UuidAwareBytesDataType.class);
    }

    @ParameterizedTest
    @CsvSource({"-9, nvarchar", "-1, varchar", "-3, varbinary", "-4, varbinary"})
    void testCreateDataType_columnSqlServerOrdersBy_isOrderable(final int sqlType,
            final String sqlTypeName) throws Exception
    {
        final DataType actual = createFactory().createDataType(sqlType, sqlTypeName);

        assertThat(actual.isOrderable())
                .as("SQL Server orders by a %s column, so the sort-all order must keep it.",
                        sqlTypeName)
                .isTrue();
    }

    @ParameterizedTest
    @CsvSource({"-1, text, 12, varchar", "-1, text, -1, varchar", "-1, text, 2005, clob",
            "-16, ntext, -9, nvarchar", "-10, ntext, -9, nvarchar", "-16, xml, -9, nvarchar",
            "-4, image, -3, varbinary", "-3, geography, -4, varbinary",
            "-3, geometry, -4, varbinary"})
    void testCreateDataType_unorderableColumns_compareWithOtherTextAndBinaryColumns(
            final int sqlType, final String sqlTypeName, final int otherSqlType,
            final String otherSqlTypeName) throws Exception
    {
        final DataType unorderableType = createFactory().createDataType(sqlType, sqlTypeName);
        final DataType otherType = createFactory().createDataType(otherSqlType, otherSqlTypeName);
        // a value that both a text and a binary type read
        final String value = "[BASE64]AQI=";
        final ITable expected = makeDocTable(unorderableType, value);
        final ITable actual = makeDocTable(otherType, value);

        assertThatCode(() -> Assertion.assertEquals(expected, actual))
                .as("An expected %s column that cannot be sorted must still compare with a %s"
                        + " column.", sqlTypeName, otherSqlTypeName)
                .doesNotThrowAnyException();
    }

    private static ITable makeDocTable(final DataType dataType, final Object value)
            throws DataSetException
    {
        final DefaultTable table =
                new DefaultTable("DOCS", new Column[] {new Column("DOC", dataType)});
        table.addRow(new Object[] {value});
        return table;
    }
}
