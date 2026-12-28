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

package org.dbunit.dataset.datatype;

import java.math.BigDecimal;
import java.math.BigInteger;

/**
 * The number of a value that a data type can hold only when it is a whole number.
 *
 * <p>The conversions of {@link Number}, such as {@link Number#intValue()}, turn a number that does
 * not fit into another one without an error. This class refuses such a number with a
 * {@link TypeCastException} that says why, so that dbUnit does not store or compare a number that
 * the dataset does not hold.
 *
 * @since 3.7.0
 */
class WholeNumber
{
    private final Object value;
    private final DataType dataType;
    private final BigDecimal number;

    private WholeNumber(final Object value, final DataType dataType, final BigDecimal number)
    {
        this.value = value;
        this.dataType = dataType;
        this.number = number;
    }

    /**
     * Reads the whole number of a value.
     *
     * @param value The value to read, which the message of an error shows.
     * @param text The text of the value, which this method parses unless the value is a
     *            {@link BigDecimal}, a {@link Double}, or a {@link Float}.
     * @param dataType The data type to cast the value to, which the message of an error names.
     * @return The whole number of the value.
     * @throws TypeCastException If the value is not a number, or has a fraction other than zero.
     */
    static WholeNumber of(final Object value, final String text, final DataType dataType)
            throws TypeCastException
    {
        final BigDecimal number;
        try
        {
            number = toBigDecimal(value, text);
        } catch (final NumberFormatException e)
        {
            final String reason = dataType.isNumber() ? "the value is not a number"
                    : "the value is not true, false, or a number";
            throw new TypeCastException(value, dataType, reason, e);
        }

        final boolean hasFraction = number.scale() > 0 && number.stripTrailingZeros().scale() > 0;
        if (hasFraction)
        {
            throw new TypeCastException(value, dataType, "the value has a fraction");
        }
        return new WholeNumber(value, dataType, number);
    }

    private static BigDecimal toBigDecimal(final Object value, final String text)
    {
        if (value instanceof BigDecimal)
        {
            return (BigDecimal) value;
        }
        if (value instanceof Double || value instanceof Float)
        {
            // The text of a double can be another whole number than the one that the double holds.
            final double doubleValue = ((Number) value).doubleValue();
            return new BigDecimal(doubleValue);
        }
        return new BigDecimal(text);
    }

    /**
     * Returns the number as an <code>int</code>.
     *
     * @return The number.
     * @throws TypeCastException If the number is out of the range of an <code>int</code>.
     */
    int toInt() throws TypeCastException
    {
        requireInRange("int", Integer.MIN_VALUE, Integer.MAX_VALUE);
        return number.intValueExact();
    }

    /**
     * Returns the number as a <code>long</code>.
     *
     * @return The number.
     * @throws TypeCastException If the number is out of the range of a <code>long</code>.
     */
    long toLong() throws TypeCastException
    {
        requireInRange("long", Long.MIN_VALUE, Long.MAX_VALUE);
        return number.longValueExact();
    }

    private void requireInRange(final String javaType, final long min, final long max)
            throws TypeCastException
    {
        final boolean isTooSmall = number.compareTo(BigDecimal.valueOf(min)) < 0;
        final boolean isTooLarge = number.compareTo(BigDecimal.valueOf(max)) > 0;
        if (isTooSmall || isTooLarge)
        {
            throw new TypeCastException(value, dataType, "the value is out of the range of a Java "
                    + javaType + ", " + min + " to " + max);
        }
    }

    /**
     * Returns the number with all its digits, whatever its size.
     *
     * @return The number.
     */
    BigInteger toBigInteger()
    {
        return number.toBigIntegerExact();
    }

    /**
     * Returns whether the number is zero.
     *
     * @return <code>true</code> if the number is zero.
     */
    boolean isZero()
    {
        return number.signum() == 0;
    }
}
