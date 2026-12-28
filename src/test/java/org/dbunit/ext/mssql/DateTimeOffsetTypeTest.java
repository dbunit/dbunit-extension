/*
 *
 * The DbUnit Database Testing Framework
 * Copyright (C)2002-2019, DbUnit.org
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
package org.dbunit.ext.mssql;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;

import org.dbunit.dataset.ITable;
import org.dbunit.dataset.datatype.TypeCastException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class DateTimeOffsetTypeTest
{
    private DateTimeOffsetType type;

    @BeforeEach
    protected void setUp() throws Exception
    {
        type = new DateTimeOffsetType();
    }

    @Test
    void testTypeCastWithNull_withNullInput_returnsNull() throws TypeCastException
    {
        final Object result = type.typeCast(null);
        assertThat(result).isNull();
    }

    @Test
    void testTypeCastWithOffsetDateTime_withOffsetDateTimeInput_returnsSameInstance() throws TypeCastException
    {
        final Object result = type.typeCast(OffsetDateTime.MIN);
        assertThat(result).isSameAs(OffsetDateTime.MIN);
    }

    @Test
    void testTypeCastWithValidTemporalAccessor_withZonedDateTime_returnsEquivalentOffsetDateTime() throws TypeCastException
    {
        final ZonedDateTime now = ZonedDateTime.now();
        final Object result = type.typeCast(now);
        assertThat(result).isEqualTo(now.toOffsetDateTime());
    }

    @Test
    void testTypeCastWithInvalidTemporalAccessor_withLocalDateTimeInput_throwsTypeCastException() throws TypeCastException
    {
        assertThrows(TypeCastException.class,
                () -> type.typeCast(LocalDateTime.now()),
                "Should not be possible to convert due to insufficient information");

    }

    @Test
    void testTypeCastWithISO_8601_String_withIso8601String_returnsExpectedOffsetDateTime() throws TypeCastException
    {
        final Object result = type.typeCast("2000-01-01T01:00:00Z");
        assertThat(result).isEqualTo(
                OffsetDateTime.of(2000, 1, 1, 1, 0, 0, 0, ZoneOffset.UTC));
    }

    @Test
    void testTypeCastWithSqlServerStringWithoutNanos_withSqlServerFormatWithoutNanos_returnsExpectedOffsetDateTime() throws TypeCastException
    {
        final Object result = type.typeCast("2000-01-01 01:00:00 +00:00");
        assertThat(result).isEqualTo(
                OffsetDateTime.of(2000, 1, 1, 1, 0, 0, 0, ZoneOffset.UTC));
    }

    @Test
    void testTypeCastWithSqlServerStringWithNanos_withSqlServerFormatWithNanos_returnsExpectedOffsetDateTime() throws TypeCastException
    {
        final Object result =
                type.typeCast("2000-01-01 01:00:00.123000 +00:00");
        assertThat(result).isEqualTo(
                OffsetDateTime.of(2000, 1, 1, 1, 0, 0, 123000000, ZoneOffset.UTC));
    }

    @Test
    void testTypeCast_withTextInAnotherFormat_namesTheValueTheTypeAndTheReason()
    {
        assertThatThrownBy(() -> type.typeCast("2026-13-45"))
                .as("The error must name the value, the data type, and the formats.")
                .isInstanceOf(TypeCastException.class)
                .hasMessage("Unable to typecast value <2026-13-45> of type <java.lang.String> to"
                        + " datetimeoffset: the value has neither the ISO 8601 format nor the one"
                        + " of SQL Server");
    }

    @Test
    void testTypeCast_withValueWithoutAnOffset_namesTheValueAndTheType()
    {
        final LocalDateTime value = LocalDateTime.of(2026, 1, 2, 3, 4, 5);

        assertThatThrownBy(() -> type.typeCast(value))
                .as("The error must name the value and the data type.")
                .isInstanceOf(TypeCastException.class)
                .hasMessage("Unable to typecast value <2026-01-02T03:04:05> of type"
                        + " <java.time.LocalDateTime> to datetimeoffset");
    }

    @Test
    void testTypeCast_withFractionInTheSqlServerFormat_equalsTheIsoFormat() throws Exception
    {
        for (final String fraction : new String[] {"", ".5", ".5000000", ".1234567", ".123456789"})
        {
            final Object iso = type.typeCast("2026-01-02T03:04:05" + fraction + "+01:00");

            final Object actual = type.typeCast("2026-01-02 03:04:05" + fraction + " +01:00");

            assertThat(actual).as("Both formats must give the same time for " + fraction + ".")
                    .isEqualTo(iso);
        }
    }

    @Test
    void testTypeCastWithInvalidObject_withPlainObjectInput_throwsTypeCastException() throws TypeCastException
    {
        assertThrows(TypeCastException.class, () -> type.typeCast(new Object()),
                "Should not be possible to convert due to invalid string format");
    }

    @Test
    void testTypeCast_noValue_returnsNull() throws TypeCastException
    {
        assertThat(type.typeCast(ITable.NO_VALUE))
                .as("typeCast(ITable.NO_VALUE) should return null, as for null.")
                .isNull();
    }
}
