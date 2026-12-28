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
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.lenient;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.stream.Stream;

import org.dbunit.dataset.ITable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * @author Manuel Laflamme
 * @version $Revision$
 */
@ExtendWith(MockitoExtension.class)
public class LongDataTypeTest extends AbstractDataTypeTest
{
    private final static DataType THIS_TYPE = DataType.BIGINT_AUX_LONG;

    @Mock
    private ResultSet mockedResultSet;

    @Override
    @Test
    public void testToString_withDataType_returnsExpectedString() throws Exception
    {
        assertThat(THIS_TYPE.toString()).as("name").isEqualTo("BIGINT");
    }

    @Override
    @Test
    public void testGetTypeClass_returnsExpectedClass() throws Exception
    {
        assertThat(THIS_TYPE.getTypeClass()).as("class").isEqualTo(Long.class);
    }

    @Override
    @Test
    public void testIsNumber_returnsExpectedBoolean() throws Exception
    {
        assertThat(THIS_TYPE.isNumber()).as("is number").isTrue();
    }

    @Override
    @Test
    public void testIsDateTime_returnsExpectedBoolean() throws Exception
    {
        assertThat(THIS_TYPE.isDateTime()).as("is date/time").isFalse();
    }

    @Override
    @Test
    public void testTypeCast_withCompatibleInput_returnsExpectedValue() throws Exception
    {
        final Object[] values = {null, "5", Long.valueOf(1234),
                "9223372036854775807", Float.valueOf(Long.MIN_VALUE),
                "-7500", new BigDecimal("9223372036854775807.0"),
                Double.valueOf(Long.MIN_VALUE), Float.valueOf("0"),
                Double.valueOf(3), "3.0", "-99.00",
                Double.valueOf(1.5E6), new BigDecimal((double) 1234),
                Integer.valueOf(8),};

        final Long[] expected = {null, 5L, 1234L, Long.MAX_VALUE,
                Long.MIN_VALUE, -7500L, Long.MAX_VALUE, Long.MIN_VALUE, 0L, 3L,
                3L, -99L, 1500000L, 1234L, 8L,};

        assertThat(expected).as("actual vs expected count")
                .hasSameSizeAs(values);

        for (int i = 0; i < values.length; i++)
        {
            assertThat(THIS_TYPE.typeCast(values[i])).as("typecast " + i)
                    .isEqualTo(expected[i]);
        }
    }

    @Override
    @Test
    public void testTypeCastNone_withNullInput_returnsNull() throws Exception
    {
        assertThat(THIS_TYPE.typeCast(ITable.NO_VALUE)).as("typecast").isNull();
    }

    @Test
    void testTypeCastBool_withBoolStringValue_returnsLongZeroOrOne() throws Exception
    {
        assertThat(THIS_TYPE.typeCast("false"))
                .as("The text false is typecast to 0.").isEqualTo(0L);
        assertThat(THIS_TYPE.typeCast("FALSE"))
                .as("The text FALSE is typecast to 0.").isEqualTo(0L);
        assertThat(THIS_TYPE.typeCast("true"))
                .as("The text true is typecast to 1.").isEqualTo(1L);
        assertThat(THIS_TYPE.typeCast("TRUE"))
                .as("The text TRUE is typecast to 1.").isEqualTo(1L);
    }

    @Test
    void testTypeCastBool_withBooleanValue_returnsLongZeroOrOne() throws Exception
    {
        assertThat(THIS_TYPE.typeCast(Boolean.FALSE))
                .as("A Boolean false is typecast to 0.").isEqualTo(0L);
        assertThat(THIS_TYPE.typeCast(Boolean.TRUE))
                .as("A Boolean true is typecast to 1.").isEqualTo(1L);
    }

    static Stream<Object> valuesWithAFraction()
    {
        return Stream.of("1.9", "-99.9", "0.5", Float.valueOf("0.666"),
                Double.valueOf(5.49), Double.valueOf(28.999999999999996),
                new BigDecimal("1.50"));
    }

    @ParameterizedTest
    @MethodSource("valuesWithAFraction")
    void testTypeCast_withFraction_throwsTypeCastExceptionWithTheReason(final Object value)
    {
        assertThatThrownBy(() -> THIS_TYPE.typeCast(value))
                .as("The cast must not drop the fraction.")
                .isInstanceOf(TypeCastException.class)
                .hasMessage("Unable to typecast value <" + value + "> of type <"
                        + value.getClass().getName() + "> to " + THIS_TYPE
                        + ": the value has a fraction");
    }

    static Stream<Object> valuesOutOfRange()
    {
        return Stream.of("9223372036854775808", "-9223372036854775809",
                Float.valueOf(Long.MAX_VALUE), Double.valueOf(Long.MAX_VALUE),
                Double.valueOf(1E30), new BigDecimal("1e30"), "1e1000000000");
    }

    @ParameterizedTest
    @MethodSource("valuesOutOfRange")
    void testTypeCast_withValueOutOfRange_throwsTypeCastExceptionWithTheReason(final Object value)
    {
        assertThatThrownBy(() -> THIS_TYPE.typeCast(value))
                .as("The cast must not turn the value into another number.")
                .isInstanceOf(TypeCastException.class)
                .hasMessage("Unable to typecast value <" + value + "> of type <"
                        + value.getClass().getName() + "> to " + THIS_TYPE
                        + ": the value is out of the range of a Java long, -9223372036854775808 to 9223372036854775807");
    }

    static Stream<Object> valuesThatAreNoNumbers()
    {
        return Stream.of(Double.NaN, Double.POSITIVE_INFINITY,
                Float.NEGATIVE_INFINITY, "NaN");
    }

    @ParameterizedTest
    @MethodSource("valuesThatAreNoNumbers")
    void testTypeCast_withNoNumber_throwsTypeCastException(final Object value)
    {
        assertThatThrownBy(() -> THIS_TYPE.typeCast(value))
                .as("The cast must not turn a value that is no number into 0.")
                .isInstanceOf(TypeCastException.class)
                .hasMessage("Unable to typecast value <" + value + "> of type <"
                        + value.getClass().getName() + "> to " + THIS_TYPE
                        + ": the value is not a number")
                .hasCauseInstanceOf(NumberFormatException.class);
    }

    @Override
    @Test
    public void testTypeCastInvalid_withIncompatibleInput_throwsTypeCastException() throws Exception
    {
        final Object[] values = {new Object(), "bla", new java.util.Date()};

        for (int i = 0; i < values.length; i++)
        {
            final int id = i;
            assertThrows(TypeCastException.class,
                    () -> THIS_TYPE.typeCast(values[id]),
                    "Should throw TypeCastException");
        }
    }

    @Override
    @Test
    public void testCompareEquals_withEqualValues_returnsZero() throws Exception
    {
        final Object[] values1 = {null, "5", Long.valueOf(1234),
                "9223372036854775807", Float.valueOf(Long.MIN_VALUE),
                "-7500", new BigDecimal(Long.MAX_VALUE),
                Double.valueOf(Long.MIN_VALUE), Float.valueOf("0"),
                Double.valueOf(0), Double.valueOf(5), "-99.0",
                Double.valueOf(1.5E6), new BigDecimal((double) 1234),};

        final Object[] values2 = {null, Long.valueOf(5), Long.valueOf(1234),
                Long.valueOf(Long.MAX_VALUE), Long.valueOf(Long.MIN_VALUE),
                Long.valueOf(-7500), Long.valueOf(Long.MAX_VALUE),
                Long.valueOf(Long.MIN_VALUE), Long.valueOf(0), Long.valueOf(0),
                Long.valueOf(5), Long.valueOf(-99), Long.valueOf(1500000),
                Long.valueOf(1234),};

        assertThat(values2).as("values count").hasSameSizeAs(values1);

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
        final Object[] values1 = {new Object(), "bla", new java.util.Date()};
        final Object[] values2 = {null, null, null};

        assertThat(values2).as("values count").hasSameSizeAs(values1);

        for (int i = 0; i < values1.length; i++)
        {
            final int id = i;
            assertThrows(TypeCastException.class,
                    () -> THIS_TYPE.compare(values1[id], values2[id]),
                    "Should throw TypeCastException");

            assertThrows(TypeCastException.class,
                    () -> THIS_TYPE.compare(values2[id], values1[id]),
                    "Should throw TypeCastException");
        }
    }

    @Override
    @Test
    public void testCompareDifferent_withDifferentValues_returnsNonZero() throws Exception
    {
        final Object[] less = {null, null, "-7500",};

        final Object[] greater = {"0", Long.valueOf(-5), Long.valueOf(5),};

        assertThat(greater).as("values count").hasSameSizeAs(less);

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
        // This test was commented out in release 2.4.6 because the LongDataType
        // is not used anymore
        // by default for the SQL type BIGINT. This is due to a bug with values
        // that have more than 19 digits
        // where a BigInteger is now favored.
        // assertThat( DataType.forSqlType(Types.BIGINT)).isEqualTo(THIS_TYPE);
        // assertThat(
        // DataType.forSqlTypeName(THIS_TYPE.toString())).as("forSqlTypeName").isEqualTo(
        // THIS_TYPE);
        // assertThat( THIS_TYPE.getSqlType()).isEqualTo(Types.BIGINT);
    }

    @Override
    @Test
    public void testForObject_withValidInput_returnsDataType() throws Exception
    {
        final DataType actual = DataType.forObject(Long.valueOf(1234));
        assertThat(actual).isEqualTo(THIS_TYPE);
    }

    @Override
    @Test
    public void testAsString_withValidInput_returnsStringRepresentation() throws Exception
    {
        final Long[] values = {(long) 1234,};

        final String[] expected = {"1234",};

        assertThat(expected).as("actual vs expected count")
                .hasSameSizeAs(values);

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
        final Long[] expected =
                {null, 5L, 1234L, Long.MAX_VALUE, Long.MIN_VALUE, -7500L, 0L,};

        lenient().when(mockedResultSet.getLong(2)).thenReturn(expected[1]);
        lenient().when(mockedResultSet.getLong(3)).thenReturn(expected[2]);
        lenient().when(mockedResultSet.getLong(4)).thenReturn(expected[3]);
        lenient().when(mockedResultSet.getLong(5)).thenReturn(expected[4]);
        lenient().when(mockedResultSet.getLong(6)).thenReturn(expected[5]);
        lenient().when(mockedResultSet.getLong(7)).thenReturn(expected[6]);
        lenient().when(mockedResultSet.wasNull()).thenReturn(true)
                .thenReturn(false);
        for (int i = 0; i < expected.length; i++)
        {
            final Object expectedValue = expected[i];
            final Object actualValue =
                    THIS_TYPE.getSqlValue(i + 1, mockedResultSet);
            assertThat(actualValue).as("value").isEqualTo(expectedValue);
        }
    }

    /**
     * Assert calls ResultSet.Long(columnIndex) before ResultSet.wasNull().
     */
    @Test
    public void testGetSqlValueCallOrder_afterGetSqlValue_callsGetLongBeforeWasNull()
            throws TypeCastException, SQLException
    {
        final int columnIndex = 1;

        DataType.BIGINT_AUX_LONG.getSqlValue(columnIndex, mockedResultSet);

        final InOrder inOrder = Mockito.inOrder(mockedResultSet);
        inOrder.verify(mockedResultSet).getLong(columnIndex);
        inOrder.verify(mockedResultSet).wasNull();
    }
}
