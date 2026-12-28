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
import static org.junit.jupiter.api.Assertions.fail;
import static org.mockito.Mockito.lenient;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Stream;

import org.dbunit.dataset.ITable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * @author Manuel Laflamme
 * @version $Revision$
 */
@ExtendWith(MockitoExtension.class)
class IntegerDataTypeTest extends AbstractDataTypeTest
{
    private final static DataType[] TYPES =
            {DataType.TINYINT, DataType.SMALLINT, DataType.INTEGER,};

    @Mock
    private ResultSet mockedResultSet;

    /**
     *
     */
    @Override
    @Test
    public void testToString_withDataType_returnsExpectedString() throws Exception
    {
        final String[] expected = {"TINYINT", "SMALLINT", "INTEGER",};

        assertThat(TYPES).as("type count").hasSameSizeAs(expected);
        for (int i = 0; i < TYPES.length; i++)
        {
            assertThat(TYPES[i]).as("name").hasToString(expected[i]);
        }
    }

    @Override
    @Test
    public void testGetTypeClass_returnsExpectedClass() throws Exception
    {
        for (final DataType element : TYPES)
        {
            assertThat(element.getTypeClass()).as("class")
                    .isEqualTo(Integer.class);
        }
    }

    @Override
    @Test
    public void testIsNumber_returnsExpectedBoolean() throws Exception
    {
        for (final DataType element : TYPES)
        {
            assertThat(element.isNumber()).as("is number").isTrue();
        }
    }

    @Override
    @Test
    public void testIsDateTime_returnsExpectedBoolean() throws Exception
    {
        for (final DataType element : TYPES)
        {
            assertThat(element.isDateTime()).as("is date/time").isFalse();
        }
    }

    @Override
    @Test
    public void testTypeCast_withCompatibleInput_returnsExpectedValue() throws Exception
    {
        final Object[] values = {null, "5", Long.valueOf(Integer.MAX_VALUE - 1),
                Double.valueOf(Integer.MIN_VALUE + 1), "-7500",
                Long.valueOf(Integer.MAX_VALUE),
                Double.valueOf(Integer.MIN_VALUE), Float.valueOf("0"),
                Double.valueOf(3), "3.0", "1e3", "-99.00",
                Double.valueOf(1.5E2), new BigDecimal((double) 1234),
                "2147483647", "-2147483648", new BigDecimal("2147483647.0"),
                BigInteger.TEN, new AtomicLong(7), " 5 ",};

        final Integer[] expected = {null, 5, Integer.MAX_VALUE - 1,
                Integer.MIN_VALUE + 1, -7500, Integer.MAX_VALUE,
                Integer.MIN_VALUE, 0, 3, 3, 1000, -99, 150, 1234,
                Integer.MAX_VALUE, Integer.MIN_VALUE, Integer.MAX_VALUE, 10, 7,
                5,};

        assertThat(expected).as("actual vs expected count")
                .hasSameSizeAs(values);

        for (final DataType element : TYPES)
        {
            for (int j = 0; j < values.length; j++)
            {
                assertThat(element.typeCast(values[j])).as("typecast " + j)
                        .isEqualTo(expected[j]);
            }
        }
    }

    /**
     * Empty string should be treated the same as null
     *
     * @throws Exception
     * @since 2.4.6
     */
    @Test
    void testTypeCastEmptyString_withEmptyStringValue_returnsNull() throws Exception
    {
        final String emptyString = "";
        for (final DataType type : TYPES)
        {
            assertThat(type.typeCast(emptyString)).as("typecast " + type)
                    .isNull();
        }
    }

    @Override
    @Test
    public void testTypeCastNone_withNullInput_returnsNull() throws Exception
    {
        for (final DataType type : TYPES)
        {
            assertThat(type.typeCast(ITable.NO_VALUE)).as("typecast " + type)
                    .isNull();
        }
    }

    @Test
    void testTypeCastBool_withBoolStringValue_returnsIntegerZeroOrOne() throws Exception
    {
        for (final DataType type : TYPES)
        {
            assertThat(type.typeCast("false")).as("typecast " + type)
                    .isEqualTo(0);
            assertThat(type.typeCast("FALSE")).as("typecast " + type)
                    .isEqualTo(0);
            assertThat(type.typeCast("true")).as("typecast " + type)
                    .isEqualTo(1);
            assertThat(type.typeCast("TRUE")).as("typecast " + type)
                    .isEqualTo(1);
        }
    }

    @Test
    void testTypeCastBool_withBooleanValue_returnsIntegerZeroOrOne() throws Exception
    {
        for (final DataType type : TYPES)
        {
            assertThat(type.typeCast(Boolean.FALSE))
                    .as("A Boolean false is typecast to 0 by " + type + ".")
                    .isEqualTo(0);
            assertThat(type.typeCast(Boolean.TRUE))
                    .as("A Boolean true is typecast to 1 by " + type + ".")
                    .isEqualTo(1);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " "})
    void testSetSqlValue_withBlankText_setsNull(final String value) throws Exception
    {
        for (final DataType type : TYPES)
        {
            final PreparedStatement statement = Mockito.mock(PreparedStatement.class);

            type.setSqlValue(value, 1, statement);

            Mockito.verify(statement).setNull(1, type.getSqlType());
            Mockito.verifyNoMoreInteractions(statement);
        }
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
        for (final DataType type : TYPES)
        {
            assertThatThrownBy(() -> type.typeCast(value))
                    .as("The cast must not drop the fraction.")
                    .isInstanceOf(TypeCastException.class)
                    .hasMessage("Unable to typecast value <" + value + "> of type <"
                            + value.getClass().getName() + "> to " + type
                            + ": the value has a fraction");
        }
    }

    static Stream<Object> valuesOutOfRange()
    {
        return Stream.of("4930123456", Long.valueOf(4930123456L), "2147483648",
                "-2147483649", Double.valueOf(1E10),
                new BigInteger("18446744073709551616"), "1e1000000000");
    }

    @ParameterizedTest
    @MethodSource("valuesOutOfRange")
    void testTypeCast_withValueOutOfRange_throwsTypeCastExceptionWithTheReason(final Object value)
    {
        for (final DataType type : TYPES)
        {
            assertThatThrownBy(() -> type.typeCast(value))
                    .as("The cast must not turn the value into another number.")
                    .isInstanceOf(TypeCastException.class)
                    .hasMessage("Unable to typecast value <" + value + "> of type <"
                            + value.getClass().getName() + "> to " + type
                            + ": the value is out of the range of a Java int, -2147483648 to 2147483647");
        }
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
        for (final DataType type : TYPES)
        {
            assertThatThrownBy(() -> type.typeCast(value))
                    .as("The cast must not turn a value that is no number into 0.")
                    .isInstanceOf(TypeCastException.class)
                    .hasMessage("Unable to typecast value <" + value + "> of type <"
                            + value.getClass().getName() + "> to " + type
                            + ": the value is not a number")
                    .hasCauseInstanceOf(NumberFormatException.class);
        }
    }

    @Override
    @Test
    public void testTypeCastInvalid_withIncompatibleInput_throwsTypeCastException() throws Exception
    {
        final Object[] values = {new Object(), "bla", new java.util.Date()};

        for (final DataType element : TYPES)
        {
            for (final Object value : values)
            {
                try
                {
                    element.typeCast(value);
                    fail("Should throw TypeCastException");
                } catch (final TypeCastException e)
                {
                }
            }
        }
    }

    @Override
    @Test
    public void testCompareEquals_withEqualValues_returnsZero() throws Exception
    {
        final Object[] values1 = {null, "5",
                Long.valueOf(Integer.MAX_VALUE - 1),
                Double.valueOf(Integer.MIN_VALUE + 1), "-7500",
                Long.valueOf(Integer.MAX_VALUE),
                Double.valueOf(Integer.MIN_VALUE), Float.valueOf("0"),
                Double.valueOf(0), Double.valueOf(5), "-99.0",
                Double.valueOf(1.5E2), new BigDecimal((double) 1234),};

        final Object[] values2 = {null, Integer.valueOf(5),
                Integer.valueOf(Integer.MAX_VALUE - 1),
                Integer.valueOf(Integer.MIN_VALUE + 1), Integer.valueOf(-7500),
                Integer.valueOf(Integer.MAX_VALUE),
                Integer.valueOf(Integer.MIN_VALUE), Integer.valueOf(0),
                Integer.valueOf(0), Integer.valueOf(5), Integer.valueOf(-99),
                Integer.valueOf(150), Integer.valueOf(1234),};

        assertThat(values2).as("values count").hasSameSizeAs(values1);

        for (final DataType element : TYPES)
        {
            for (int j = 0; j < values1.length; j++)
            {
                assertThat(element.compare(values1[j], values2[j]))
                        .as("compare1 " + j).isZero();
                assertThat(element.compare(values2[j], values1[j]))
                        .as("compare2 " + j, 0).isZero();
            }
        }
    }

    @Override
    @Test
    public void testCompareInvalid_withInvalidInput_throwsTypeCastException() throws Exception
    {
        final Object[] values1 = {new Object(), "bla", new java.util.Date()};
        final Object[] values2 = {null, null, null};

        assertThat(values2).as("values count").hasSameSizeAs(values1);

        for (int i = 0; i < TYPES.length; i++)
        {
            for (int j = 0; j < values1.length; j++)
            {
                final int id = i;
                final int jd = j;
                assertThrows(TypeCastException.class,
                        () -> TYPES[id].compare(values1[jd], values2[jd]),
                        "Should throw TypeCastException");

                assertThrows(TypeCastException.class,
                        () -> TYPES[id].compare(values2[jd], values1[jd]),
                        "Should throw TypeCastException");
            }
        }
    }

    @Override
    @Test
    public void testCompareDifferent_withDifferentValues_returnsNonZero() throws Exception
    {
        final Object[] less = {null, "-7500", Double.valueOf(0),};

        final Object[] greater = {"0", "5", Float.valueOf(5),};

        assertThat(greater).as("values count").hasSameSizeAs(less);

        for (final DataType element : TYPES)
        {
            for (int j = 0; j < less.length; j++)
            {
                assertThat(element.compare(less[j], greater[j])).as("less " + j)
                        .isNegative();
                assertThat(element.compare(greater[j], less[j]))
                        .as("greater " + j).isPositive();
            }
        }
    }

    @Override
    @Test
    public void testSqlType_returnsExpectedSqlType() throws Exception
    {
        final int[] sqlTypes = {Types.TINYINT, Types.SMALLINT, Types.INTEGER,};

        assertThat(TYPES.length).as("count").isEqualTo(sqlTypes.length);
        for (int i = 0; i < TYPES.length; i++)
        {
            assertThat(DataType.forSqlType(sqlTypes[i])).as("forSqlType")
                    .isEqualTo(TYPES[i]);
            assertThat(DataType.forSqlTypeName(TYPES[i].toString()))
                    .as("forSqlTypeName").isEqualTo(TYPES[i]);
            assertThat(TYPES[i].getSqlType()).as("getSqlType")
                    .isEqualTo(sqlTypes[i]);
        }
    }

    /**
     *
     */
    @Override
    @Test
    public void testForObject_withValidInput_returnsDataType() throws Exception
    {
        assertThat(DataType.forObject(Integer.valueOf(1234)))
                .isEqualTo(DataType.INTEGER);
    }

    @Override
    @Test
    public void testAsString_withValidInput_returnsStringRepresentation() throws Exception
    {
        final Object[] values = {Integer.valueOf("1234"),};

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
        final Integer[] expected =
                {null, 5, Integer.MAX_VALUE - 1, Integer.MIN_VALUE + 1, -7500,};

        lenient().when(mockedResultSet.getInt(2)).thenReturn(expected[1]);
        lenient().when(mockedResultSet.getInt(3)).thenReturn(expected[2]);
        lenient().when(mockedResultSet.getInt(4)).thenReturn(expected[3]);
        lenient().when(mockedResultSet.getInt(5)).thenReturn(expected[4]);
        lenient().when(mockedResultSet.wasNull()).thenReturn(true)
                .thenReturn(true).thenReturn(true).thenReturn(false);
        for (int i = 0; i < expected.length; i++)
        {
            final Object expectedValue = expected[i];

            for (int j = 0; j < TYPES.length; j++)
            {
                final DataType dataType = TYPES[j];
                final Object actualValue =
                        dataType.getSqlValue(i + 1, mockedResultSet);
                assertThat(actualValue).as("value " + j)
                        .isEqualTo(expectedValue);
            }
        }
    }

    /**
     * Assert calls ResultSet.getInt(columnIndex) before ResultSet.wasNull().
     */
    @Test
    public void testGetSqlValueCallOrder_afterGetSqlValue_callsGetIntBeforeWasNull()
            throws TypeCastException, SQLException
    {
        final int columnIndex = 1;

        DataType.INTEGER.getSqlValue(columnIndex, mockedResultSet);

        final InOrder inOrder = Mockito.inOrder(mockedResultSet);
        inOrder.verify(mockedResultSet).getInt(columnIndex);
        inOrder.verify(mockedResultSet).wasNull();
    }
}
