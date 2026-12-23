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

package org.dbunit.dataset.datatype;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.when;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Time;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

import org.dbunit.DefaultTimeZone;
import org.dbunit.dataset.ITable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * @author Manuel Laflamme
 * @version $Revision$
 */
@ExtendWith(MockitoExtension.class)
@DefaultTimeZone("Europe/Berlin")
class DateDataTypeTest extends AbstractDataTypeTest
{
    private final static DataType THIS_TYPE = DataType.DATE;

    @Mock
    private ResultSet mockedResultSet;

    @Override
    @Test
    public void testToString_withDataType_returnsExpectedString() throws Exception
    {
        assertThat(THIS_TYPE).as("name").hasToString("DATE");
    }

    @Override
    @Test
    public void testGetTypeClass_returnsExpectedClass() throws Exception
    {
        assertThat(THIS_TYPE.getTypeClass()).as("class")
                .isEqualTo(java.sql.Date.class);
    }

    @Override
    @Test
    public void testIsNumber_returnsExpectedBoolean() throws Exception
    {
        assertThat(THIS_TYPE.isNumber()).as("is number").isFalse();
    }

    @Override
    @Test
    public void testIsDateTime_returnsExpectedBoolean() throws Exception
    {
        assertThat(THIS_TYPE.isDateTime()).as("is date/time").isTrue();
    }

    @Override
    @Test
    public void testTypeCast_withCompatibleInput_returnsExpectedValue() throws Exception
    {
        final Object[] values = {null, new java.sql.Date(1234), new Time(1234),
                new Timestamp(1234), new java.sql.Date(1234).toString(),
                new Timestamp(1234).toString(), new java.util.Date(1234),};

        final java.sql.Date[] expected = {null, new java.sql.Date(1234),
                new java.sql.Date(new Time(1234).getTime()),
                new java.sql.Date(new Timestamp(1234).getTime()),
                java.sql.Date.valueOf(new java.sql.Date(1234).toString()),
                new java.sql.Date(Timestamp
                        .valueOf(new Timestamp(1234).toString()).getTime()),
                new java.sql.Date(1234),};

        assertThat(expected).as("actual vs expected count")
                .hasSize(values.length);

        for (int i = 0; i < values.length; i++)
        {
            assertThat(THIS_TYPE.typeCast(values[i])).as("typecast " + i)
                    .isEqualTo(expected[i]);
        }
    }

    @Test
    void testTypeCast_isoTimestampWithoutOffset_returnsTheDateOfTheWrittenTime() throws Exception
    {
        final Object actual = THIS_TYPE.typeCast("2024-01-15T23:30:00");

        assertThat(((java.sql.Date) actual).toLocalDate())
                .as("The date of the time as written, in the JVM's zone.")
                .isEqualTo(LocalDate.of(2024, 1, 15));
    }

    @Test
    @DefaultTimeZone("America/Nuuk")
    void testTypeCast_timestampWithOffsetInDstGapThatEndsAtMidnight_returnsTheWrittenDate()
            throws Exception
    {
        assertThat(THIS_TYPE.typeCast("2026-03-28 23:30:00 +0100"))
                .as("The date as written, not the next day, to which the gap of the JVM's zone"
                        + " moves the time.")
                .isEqualTo(java.sql.Date.valueOf("2026-03-28"));
    }

    @Test
    @DefaultTimeZone("America/Chicago")
    void testTypeCast_isoTimestampWithOffset_returnsTheWrittenDate() throws Exception
    {
        final String[] values = {"2024-01-15T23:30:00-08:00", "2024-01-15 23:30:00 -0800",
                "2024-01-15T00:30:00+01:00", "2024-01-15T23:30:00Z",
                " 2024-01-15 23:30:00 -0800", "2024-01-15\t-0800", "2024-01-15:-0800"};

        for (final String value : values)
        {
            final Object actual = THIS_TYPE.typeCast(value);

            assertThat(((java.sql.Date) actual).toLocalDate())
                    .as("A DATE column keeps the date as written, whatever the offset and the"
                            + " JVM's zone: " + value + ".")
                    .isEqualTo(LocalDate.of(2024, 1, 15));
        }
    }

    @Test
    void testTypeCast_timestampWithOffsetOnJulianLeapDay_returnsTheWrittenDate() throws Exception
    {
        final String[] values = {"1500-02-29 10:00:00 +0100", "1500-02-29T10:00:00Z",
                "1500-02-28 24:00:00 +0100"};
        final java.sql.Date expected = java.sql.Date.valueOf("1500-02-29");

        for (final String value : values)
        {
            assertThat(THIS_TYPE.typeCast(value))
                    .as("A leap day that only the Julian calendar has must read as it does"
                            + " without an offset: " + value + ".")
                    .isEqualTo(expected);
        }
    }

    @Test
    void testTypeCast_timestampWithOffsetInYearZero_returnsTheWrittenDate() throws Exception
    {
        assertThat(THIS_TYPE.typeCast("0000-01-01 10:00:00 +0100"))
                .as("The year 0 is the year 1 BC, as it is without an offset, not the year 1.")
                .isEqualTo(java.sql.Date.valueOf("0000-01-01"));
    }

    @Override
    @Test
    public void testTypeCastNone_withNullInput_returnsNull() throws Exception
    {
        assertThat(THIS_TYPE.typeCast(ITable.NO_VALUE)).as("typecast").isNull();
    }

    @Override
    @Test
    public void testTypeCastInvalid_withIncompatibleInput_throwsTypeCastException() throws Exception
    {
        final Object[] values =
                {Integer.valueOf(1234), new Object(), "bla", "2000.05.05",};

        for (int i = 0; i < values.length; i++)
        {
            final int id = i;
            assertThrows(TypeCastException.class,
                    () -> THIS_TYPE.typeCast(values[id]),
                    "Should throw TypeCastException - " + id);
        }
    }

    @Test
    void testTypeCastRelative_withRelativeDateSyntax_returnsExpectedDate() throws Exception
    {
        // @formatter:off
        final Object[] values = {
                "[now]",
                "[Now+1d]",
                "[noW+24h]",
                "[nOw -4y-2d]",
                "[NOW+5d-2M+3y]",
        };

        final Clock clock = DataType.RELATIVE_DATE_TIME_PARSER.getClock();

        final LocalDate today = LocalDate.now(clock);
        final java.sql.Date[] expected = {
                java.sql.Date.valueOf(today),
                java.sql.Date.valueOf(today.plus(1, ChronoUnit.DAYS)),
                java.sql.Date.valueOf(today.plus(1, ChronoUnit.DAYS)),
                java.sql.Date.valueOf(today.plus(-2, ChronoUnit.DAYS)
                        .plus(-4L, ChronoUnit.YEARS)),
                java.sql.Date.valueOf(today.plus(5, ChronoUnit.DAYS)
                        .plus(-2L, ChronoUnit.MONTHS)
                        .plus(3L, ChronoUnit.YEARS)),
        };
        // @formatter:on

        assertThat(expected).as("actual vs expected count")
                .hasSize(values.length);

        // Create a new instance to test relative date/time.
        final DateDataType thisType = new DateDataType();
        for (int i = 0; i < values.length; i++)
        {
            assertThat(thisType.typeCast(values[i])).as("typecast " + i)
                    .isEqualTo(expected[i]);
        }
    }

    @Override
    @Test
    public void testCompareEquals_withEqualValues_returnsZero() throws Exception
    {
        final Object[] values1 = {null, new java.sql.Date(1234), new Time(1234),
                new Timestamp(1234), new java.sql.Date(1234).toString(),
                new java.util.Date(1234), "2003-01-30"};

        final Object[] values2 = {null, new java.sql.Date(1234),
                new java.sql.Date(new Time(1234).getTime()),
                new java.sql.Date(new Timestamp(1234).getTime()),
                java.sql.Date.valueOf(new java.sql.Date(1234).toString()),
                new java.sql.Date(1234), java.sql.Date.valueOf("2003-01-30"),};

        assertThat(values2).as("values count").hasSize(values1.length);

        for (int i = 0; i < values1.length; i++)
        {
            assertThat(THIS_TYPE.compare(values1[i], values2[i]))
                    .as("compare1 " + i).isZero();
            assertThat(THIS_TYPE.compare(values2[i], values1[i]))
                    .as("compare2 " + i).isZero();
        }
    }

    @Override
    @Test
    public void testCompareInvalid_withInvalidInput_throwsTypeCastException() throws Exception
    {
        final Object[] values1 =
                {Integer.valueOf(1234), new Object(), "bla", "2000.05.05",};
        final Object[] values2 = {null, null, null, null,};

        assertThat(values2).as("values count").hasSize(values1.length);

        for (int i = 0; i < values1.length; i++)
        {
            final int id = i;
            assertThrows(TypeCastException.class,
                    () -> THIS_TYPE.compare(values1[id], values2[id]),
                    "Should throw TypeCastException - " + id);
            assertThrows(TypeCastException.class,
                    () -> THIS_TYPE.compare(values1[id], values2[id]),
                    "Should throw TypeCastException - " + id);
        }
    }

    @Override
    @Test
    public void testCompareDifferent_withDifferentValues_returnsNonZero() throws Exception
    {
        final Object[] less = {null, new java.sql.Date(0), "1974-06-23"};

        final Object[] greater = {new java.sql.Date(1234),
                new java.sql.Date(System.currentTimeMillis()),
                java.sql.Date.valueOf("2003-01-30"),};

        assertThat(greater).as("values count").hasSize(less.length);

        for (int i = 0; i < less.length; i++)
        {
            assertThat(THIS_TYPE.compare(less[i], greater[i])).as("less " + i)
                    .isNegative();
            assertThat(THIS_TYPE.compare(greater[i], less[i]))
                    .as("greater " + i).isPositive();
        }
    }

    @Override
    @Test
    public void testSqlType_returnsExpectedSqlType() throws Exception
    {
        assertThat(DataType.forSqlType(Types.DATE)).isEqualTo(THIS_TYPE);
        assertThat(DataType.forSqlTypeName(THIS_TYPE.toString()))
                .as("forSqlTypeName").isEqualTo(THIS_TYPE);
        assertThat(THIS_TYPE.getSqlType()).isEqualTo(Types.DATE);
    }

    @Override
    @Test
    public void testForObject_withValidInput_returnsDataType() throws Exception
    {
        assertThat(DataType.forObject(new java.sql.Date(1234)))
                .isEqualTo(THIS_TYPE);
    }

    @Override
    @Test
    public void testAsString_withValidInput_returnsStringRepresentation() throws Exception
    {
        final java.sql.Date[] values = {new java.sql.Date(1234),};

        final String[] expected = {new java.sql.Date(1234).toString(),};

        assertThat(values).as("actual vs expected count")
                .hasSize(expected.length);

        for (int i = 0; i < values.length; i++)
        {
            assertThat(DataType.asString(values[i])).as("asString " + i)
                    .isEqualTo(expected[i]);
        }
    }

    @Override
    @Test
    public void testGetSqlValue_withValidStatement_returnsExpectedValue() throws Exception
    {
        final java.sql.Date[] expected = {null, new java.sql.Date(1234),};

        when(mockedResultSet.getDate(1)).thenReturn(expected[0]);
        when(mockedResultSet.getDate(2)).thenReturn(expected[1]);
        for (int i = 0; i < expected.length; i++)
        {
            final Object expectedValue = expected[i];
            final Object actualValue =
                    THIS_TYPE.getSqlValue(i + 1, mockedResultSet);
            assertThat(actualValue).as("value").isEqualTo(expectedValue);
        }
    }

    /**
     * Assert calls ResultSet.getDate(columnIndex) before ResultSet.wasNull().
     */
    @Test
    public void testGetSqlValueCallOrder_afterGetSqlValue_callsGetDateBeforeWasNull()
            throws TypeCastException, SQLException
    {
        final int columnIndex = 1;

        DataType.DATE.getSqlValue(columnIndex, mockedResultSet);

        final InOrder inOrder = Mockito.inOrder(mockedResultSet);
        inOrder.verify(mockedResultSet).getDate(columnIndex);
        inOrder.verify(mockedResultSet).wasNull();
    }
}
