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
package org.dbunit.ext.oracle;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import java.sql.Types;

import org.dbunit.Assertion;
import org.dbunit.dataset.Column;
import org.dbunit.dataset.DataSetException;
import org.dbunit.dataset.DefaultTable;
import org.dbunit.dataset.ITable;
import org.dbunit.dataset.datatype.AbstractDataTypeFactoryTest;
import org.dbunit.dataset.datatype.DataType;
import org.dbunit.dataset.datatype.IDataTypeFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * @author Manuel Laflamme
 * @since Aug 13, 2003
 * @version $Revision$
 */
class OracleDataTypeFactoryTest extends AbstractDataTypeFactoryTest
{

    @Override
    public IDataTypeFactory createFactory() throws Exception
    {
        return new OracleDataTypeFactory();
    }

    @Override
    @Test
    public void testCreateBlobDataType_withBlobSqlType_returnsBlobDataType() throws Exception
    {
        final int sqlType = Types.OTHER;
        final String sqlTypeName = "BLOB";

        final DataType expected = OracleDataTypeFactory.ORACLE_BLOB;
        final DataType actual =
                createFactory().createDataType(sqlType, sqlTypeName);
        assertThat(actual).as("type").isSameAs(expected);
    }

    @Override
    @Test
    public void testCreateClobDataType_withClobSqlType_returnsClobDataType() throws Exception
    {
        final int sqlType = Types.OTHER;
        final String sqlTypeName = "CLOB";

        final DataType expected = OracleDataTypeFactory.ORACLE_CLOB;
        final DataType actual =
                createFactory().createDataType(sqlType, sqlTypeName);
        assertThat(actual).as("type").isSameAs(expected);
    }

    @Test
    public void testCreateNClobDataType_withNClobSqlTypeName_returnsNClobDataType() throws Exception
    {
        final int sqlType = Types.OTHER;
        final String sqlTypeName = "NCLOB";

        final DataType expected = OracleDataTypeFactory.ORACLE_NCLOB;
        final DataType actual =
                createFactory().createDataType(sqlType, sqlTypeName);
        assertThat(actual).as("type").isSameAs(expected);
    }

    @Test
    public void testCreateLongRawDataType_withLongRawTypeName_returnsLongVarbinaryType() throws Exception
    {
        final int sqlType = Types.LONGVARBINARY;
        final String sqlTypeName = "LONG RAW";

        final DataType expected = OracleDataTypeFactory.LONG_RAW;
        final DataType actual =
                createFactory().createDataType(sqlType, sqlTypeName);
        assertThat(actual).as("type").isSameAs(expected);
    }

    @Test
    public void testCreateTimestampDataType_withTimestampTypeName_returnsTimestampDataType() throws Exception
    {
        final int sqlType = Types.OTHER;
        final String sqlTypeName = "TIMESTAMP(6)";

        final DataType expected = DataType.TIMESTAMP;
        final DataType actual =
                createFactory().createDataType(sqlType, sqlTypeName);
        assertThat(actual).as("type").isSameAs(expected);
    }

    @Override
    @Test
    public void testCreateDateDataType_withDateSqlType_returnsDateDataType() throws Exception
    {
        final int sqlType = Types.DATE;
        final String sqlTypeName = "DATE";

        final DataType expected = DataType.TIMESTAMP;
        final DataType actual =
                createFactory().createDataType(sqlType, sqlTypeName);
        assertThat(actual).as("type").isSameAs(expected);
    }

    @Test
    public void testCreateNChar2DataType_withNChar2TypeName_returnsCharDataType() throws Exception
    {
        final int sqlType = Types.OTHER;
        final String sqlTypeName = "NCHAR2";

        final DataType expected = DataType.CHAR;
        final DataType actual =
                createFactory().createDataType(sqlType, sqlTypeName);
        assertThat(actual).as("type").isSameAs(expected);
    }

    @Test
    public void testCreateNVarChar2DataType_withNVarChar2TypeName_returnsVarCharDataType() throws Exception
    {
        final int sqlType = Types.OTHER;
        final String sqlTypeName = "NVARCHAR2";

        final DataType expected = DataType.VARCHAR;
        final DataType actual =
                createFactory().createDataType(sqlType, sqlTypeName);
        assertThat(actual).as("type").isSameAs(expected);
    }

    @Test
    public void testCreateFloatDataType_withFloatTypeName_returnsFloatDataType() throws Exception
    {
        final int sqlType = Types.OTHER;
        final String sqlTypeName = "FLOAT";

        final DataType expected = DataType.FLOAT;
        final DataType actual =
                createFactory().createDataType(sqlType, sqlTypeName);
        assertThat(actual).as("type").isSameAs(expected);
    }

    @Test
    public void testCreateBinaryDoubleDataType_withBinaryDoubleTypeName_returnsDoubleDataType() throws Exception
    {
        final int sqlType = Types.OTHER;
        final String sqlTypeName = "BINARY_DOUBLE";

        final DataType expected = DataType.DOUBLE;
        final DataType actual =
                createFactory().createDataType(sqlType, sqlTypeName);
        assertThat(actual).as("type").isSameAs(expected);
    }

    @Test
    public void testCreateBinaryFloatDataType_withBinaryFloatTypeName_returnsFloatDataType() throws Exception
    {
        final int sqlType = Types.OTHER;
        final String sqlTypeName = "BINARY_FLOAT";

        final DataType expected = DataType.FLOAT;
        final DataType actual =
                createFactory().createDataType(sqlType, sqlTypeName);
        assertThat(actual).as("type").isSameAs(expected);
    }

    @Test
    public void testCreateSdoGeometryDataType_withSdoGeometryTypeName_returnsSdoGeometryDataType() throws Exception
    {
        final int sqlType = Types.STRUCT;
        final String sqlTypeName = "SDO_GEOMETRY";

        final DataType expected =
                OracleDataTypeFactory.ORACLE_SDO_GEOMETRY_TYPE;
        final DataType actual =
                createFactory().createDataType(sqlType, sqlTypeName);
        assertThat(actual).as("type").isSameAs(expected);
    }

    @ParameterizedTest
    @CsvSource({"-1, LONG", "-4, LONG RAW"})
    void testCreateDataType_longAndLongRaw_isNotOrderable(final int sqlType,
            final String sqlTypeName) throws Exception
    {
        final DataType actual = createFactory().createDataType(sqlType, sqlTypeName);

        assertThat(actual.isOrderable())
                .as("Oracle refuses a %s column in an ORDER BY, so the sort-all order must"
                        + " leave it out.", sqlTypeName)
                .isFalse();
    }

    @ParameterizedTest
    @CsvSource({"-1, LONG, LONGVARCHAR", "-4, LONG RAW, LONG RAW"})
    void testCreateDataType_longAndLongRaw_keepsTheNameAndSqlType(final int sqlType,
            final String sqlTypeName, final String expectedName) throws Exception
    {
        final DataType actual = createFactory().createDataType(sqlType, sqlTypeName);

        assertThat(actual.toString())
                .as("A %s column keeps its data type name.", sqlTypeName)
                .isEqualTo(expectedName);
        assertThat(actual.getSqlType())
                .as("A %s column keeps its SQL type.", sqlTypeName)
                .isEqualTo(sqlType);
    }

    @Test
    void testCreateDataType_varchar2_isOrderable() throws Exception
    {
        final DataType actual = createFactory().createDataType(Types.VARCHAR, "VARCHAR2");

        assertThat(actual.isOrderable())
                .as("Oracle orders by a VARCHAR2 column, so the sort-all order must keep it.")
                .isTrue();
    }

    @ParameterizedTest
    @CsvSource({"12, VARCHAR2", "2005, CLOB"})
    void testCreateDataType_longColumn_comparesWithVarchar(final int otherSqlType,
            final String otherSqlTypeName) throws Exception
    {
        final DataType longType = createFactory().createDataType(Types.LONGVARCHAR, "LONG");
        final DataType otherType = createFactory().createDataType(otherSqlType, otherSqlTypeName);
        final ITable expected = makeDocTable(longType, "text");
        final ITable actual = makeDocTable(otherType, "text");

        assertThatCode(() -> Assertion.assertEquals(expected, actual))
                .as("An expected LONG column that cannot be sorted must still compare with a %s"
                        + " column.", otherSqlTypeName)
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
