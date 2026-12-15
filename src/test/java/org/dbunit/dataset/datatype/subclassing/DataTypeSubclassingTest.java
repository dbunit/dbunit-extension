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
package org.dbunit.dataset.datatype.subclassing;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.sql.Types;

import org.dbunit.dataset.datatype.BitDataType;
import org.dbunit.dataset.datatype.BooleanDataType;
import org.dbunit.dataset.datatype.DataType;
import org.dbunit.dataset.datatype.DateDataType;
import org.dbunit.dataset.datatype.DoubleDataType;
import org.dbunit.dataset.datatype.FloatDataType;
import org.dbunit.dataset.datatype.IntegerDataType;
import org.dbunit.dataset.datatype.LongDataType;
import org.dbunit.dataset.datatype.NumberDataType;
import org.dbunit.dataset.datatype.NumberTolerantDataType;
import org.dbunit.dataset.datatype.TimeDataType;
import org.dbunit.dataset.datatype.TimestampDataType;
import org.dbunit.dataset.datatype.ToleratedDeltaMap.Precision;
import org.dbunit.dataset.datatype.UnknownDataType;
import org.dbunit.dataset.datatype.UuidAwareBytesDataType;
import org.junit.jupiter.api.Test;

/**
 * Verifies that the default data types can be subclassed from a package other
 * than {@code org.dbunit.dataset.datatype}, i.e. that their constructors are
 * accessible to subclasses outside the package. The test compiles only when
 * every constructor listed here is {@code public} or {@code protected}.
 */
class DataTypeSubclassingTest
{
    private static final String CUSTOM_NAME = "CUSTOM";
    private static final int CUSTOM_SQL_TYPE = Types.OTHER;

    @Test
    void testSubclass_ofBitDataType_isCreatedOutsidePackage()
    {
        final DataType type = new BitDataType()
        {
        };

        assertThat(type.getSqlType()).as("SQL type is BIT.").isEqualTo(Types.BIT);
    }

    @Test
    void testSubclass_ofBooleanDataType_isCreatedOutsidePackage()
    {
        final DataType type = new BooleanDataType()
        {
        };

        assertThat(type.getSqlType()).as("SQL type is BOOLEAN.")
                .isEqualTo(Types.BOOLEAN);
    }

    @Test
    void testSubclass_ofBooleanDataTypeWithNameAndSqlType_isCreatedOutsidePackage()
    {
        final DataType type = new BooleanDataType(CUSTOM_NAME, CUSTOM_SQL_TYPE)
        {
        };

        assertThat(type.getSqlType()).as("SQL type is the given one.")
                .isEqualTo(CUSTOM_SQL_TYPE);
    }

    @Test
    void testSubclass_ofDateDataType_isCreatedOutsidePackage()
    {
        final DataType type = new DateDataType()
        {
        };

        assertThat(type.getSqlType()).as("SQL type is DATE.").isEqualTo(Types.DATE);
    }

    @Test
    void testSubclass_ofDoubleDataType_isCreatedOutsidePackage()
    {
        final DataType type = new DoubleDataType(CUSTOM_NAME, CUSTOM_SQL_TYPE)
        {
        };

        assertThat(type.getSqlType()).as("SQL type is the given one.")
                .isEqualTo(CUSTOM_SQL_TYPE);
    }

    @Test
    void testSubclass_ofFloatDataType_isCreatedOutsidePackage()
    {
        final DataType type = new FloatDataType()
        {
        };

        assertThat(type.getSqlType()).as("SQL type is REAL.").isEqualTo(Types.REAL);
    }

    @Test
    void testSubclass_ofIntegerDataType_isCreatedOutsidePackage()
    {
        final DataType type = new IntegerDataType(CUSTOM_NAME, CUSTOM_SQL_TYPE)
        {
        };

        assertThat(type.getSqlType()).as("SQL type is the given one.")
                .isEqualTo(CUSTOM_SQL_TYPE);
    }

    @Test
    void testSubclass_ofLongDataType_isCreatedOutsidePackage()
    {
        final DataType type = new LongDataType()
        {
        };

        assertThat(type.getSqlType()).as("SQL type is BIGINT.")
                .isEqualTo(Types.BIGINT);
    }

    @Test
    void testSubclass_ofNumberDataType_isCreatedOutsidePackage()
    {
        final DataType type = new NumberDataType(CUSTOM_NAME, CUSTOM_SQL_TYPE)
        {
        };

        assertThat(type.getSqlType()).as("SQL type is the given one.")
                .isEqualTo(CUSTOM_SQL_TYPE);
    }

    @Test
    void testSubclass_ofNumberTolerantDataType_isCreatedOutsidePackage()
    {
        final Precision precision = new Precision(BigDecimal.ONE);

        final DataType type = new NumberTolerantDataType(CUSTOM_NAME,
                CUSTOM_SQL_TYPE, precision)
        {
        };

        assertThat(type.getSqlType()).as("SQL type is the given one.")
                .isEqualTo(CUSTOM_SQL_TYPE);
    }

    @Test
    void testSubclass_ofTimeDataType_isCreatedOutsidePackage()
    {
        final DataType type = new TimeDataType()
        {
        };

        assertThat(type.getSqlType()).as("SQL type is TIME.").isEqualTo(Types.TIME);
    }

    @Test
    void testSubclass_ofTimestampDataType_isCreatedOutsidePackage()
    {
        final DataType type = new TimestampDataType()
        {
        };

        assertThat(type.getSqlType()).as("SQL type is TIMESTAMP.")
                .isEqualTo(Types.TIMESTAMP);
    }

    @Test
    void testSubclass_ofUnknownDataType_isCreatedOutsidePackage()
    {
        final DataType type = new UnknownDataType()
        {
        };

        assertThat(type.getSqlType()).as("SQL type is OTHER.").isEqualTo(Types.OTHER);
    }

    @Test
    void testSubclass_ofUuidAwareBytesDataType_isCreatedOutsidePackage()
    {
        final DataType type = new UuidAwareBytesDataType(CUSTOM_NAME,
                CUSTOM_SQL_TYPE)
        {
        };

        assertThat(type.getSqlType()).as("SQL type is the given one.")
                .isEqualTo(CUSTOM_SQL_TYPE);
    }
}
