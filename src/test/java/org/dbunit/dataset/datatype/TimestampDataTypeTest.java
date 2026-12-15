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
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.sql.Date;
import java.sql.ParameterMetaData;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Time;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Calendar;
import java.util.GregorianCalendar;
import java.util.Locale;
import java.util.TimeZone;

import org.dbunit.DefaultTimeZone;
import org.dbunit.dataset.ITable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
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
class TimestampDataTypeTest extends AbstractDataTypeTest
{
    private final static DataType THIS_TYPE = DataType.TIMESTAMP;

    @Mock
    private ResultSet mockedResultSet;

    @Mock
    private PreparedStatement mockedStatement;

    @Mock
    private ParameterMetaData mockedParameterMetaData;

    @Override
    @Test
    public void testToString_withDataType_returnsExpectedString() throws Exception
    {
        assertThat(THIS_TYPE).as("name").hasToString("TIMESTAMP");
    }

    @Override
    @Test
    public void testGetTypeClass_returnsExpectedClass() throws Exception
    {
        assertThat(THIS_TYPE.getTypeClass()).as("class")
                .isEqualTo(Timestamp.class);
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

    private static Timestamp makeTimestamp(final int year, final int month,
            final int day, final int hour, final int minute, final int second,
            final int millis, final TimeZone timeZone)
    {
        final Calendar cal = new GregorianCalendar(timeZone);
        cal.clear();
        cal.set(year, month, day, hour, minute, second);
        cal.set(Calendar.MILLISECOND, millis);
        return new Timestamp(cal.getTime().getTime());
    }

    private static Timestamp makeTimestamp(final int year, final int month,
            final int day, final int hour, final int minute, final int second,
            final int millis, final String timeZone)
    {
        return makeTimestamp(year, month, day, hour, minute, second, millis,
                TimeZone.getTimeZone(timeZone));
    }

    private static Timestamp makeTimestamp(final int year, final int month,
            final int day, final int hour, final int minute, final int second,
            final int millis)
    {
        return makeTimestamp(year, month, day, hour, minute, second, millis,
                TimeZone.getDefault());
    }

    private static Timestamp makeTimestamp(final int year, final int month,
            final int day, final int hour, final int minute, final int second,
            final String timeZone)
    {
        return makeTimestamp(year, month, day, hour, minute, second, 0,
                TimeZone.getTimeZone(timeZone));
    }

    private static Timestamp makeTimestamp(final int year, final int month,
            final int day, final int hour, final int minute, final int second)
    {
        return makeTimestamp(year, month, day, hour, minute, second, 0,
                TimeZone.getDefault());
    }

    @Test
    void testWithTimezone_LocalTZ() throws Exception
    {
        final Timestamp ts1 =
                makeTimestamp(2013, 0, 27, 1, 22, 41, 900, "GMT+1");
        final String ts2 = "2013-01-27 01:22:41.900 +0100";
        assertThat(THIS_TYPE.typeCast(ts2)).isEqualTo(ts1);
    }

    @Test
    void testWithTimezone_GMT6() throws Exception
    {
        final Timestamp ts1 =
                makeTimestamp(2013, 0, 27, 1, 22, 41, 900, "GMT+6");
        final String ts2 = "2013-01-27 01:22:41.900 +0600";
        assertThat(THIS_TYPE.typeCast(ts2)).isEqualTo(ts1);
    }

    @Test
    void testWithTimezone_DaylightSavingTime() throws Exception
    {
        final Timestamp ts1 =
                makeTimestamp(2021, 5, 26, 18, 42, 50, 900, "Europe/Helsinki");
        final String ts2 = "2021-06-26 18:42:50.900 +0300";
        assertThat(THIS_TYPE.typeCast(ts2)).isEqualTo(ts1);
    }

    @Test
    void testWithTimezone_StandardTime() throws Exception
    {
        final Timestamp ts1 =
                makeTimestamp(2021, 1, 14, 18, 42, 50, 900, "Europe/Helsinki");
        final String ts2 = "2021-02-14 18:42:50.900 +0200";
        assertThat(THIS_TYPE.typeCast(ts2)).isEqualTo(ts1);
    }

    @Test
    void testTypeCast_isoTimestampWithoutOffset_returnsTheLocalTimeOfTheJvmZone() throws Exception
    {
        final Timestamp expected = makeTimestamp(2024, 0, 15, 10, 0, 0);

        final Object actual = THIS_TYPE.typeCast("2024-01-15T10:00:00");

        assertThat(actual).as("The T form is read in the JVM's zone, as the space form is.")
                .isEqualTo(expected)
                .isEqualTo(THIS_TYPE.typeCast("2024-01-15 10:00:00"));
    }

    @Test
    void testTypeCast_isoTimestampWithLowerCaseTAndFraction_returnsTheLocalTime()
            throws Exception
    {
        final Timestamp expected = makeTimestamp(2024, 0, 15, 10, 0, 0, 500);

        final Object actual = THIS_TYPE.typeCast("2024-01-15t10:00:00.5");

        assertThat(actual).isEqualTo(expected);
    }

    @Test
    void testTypeCast_isoTimestampWithZ_returnsTheUtcInstant() throws Exception
    {
        final Timestamp expected = makeTimestamp(2024, 0, 15, 10, 0, 0, "GMT+00:00");

        final Object actual = THIS_TYPE.typeCast("2024-01-15T10:00:00Z");

        assertThat(actual).as("The Z offset is UTC, whatever the JVM's zone.")
                .isEqualTo(expected);
    }

    @Test
    void testTypeCast_isoTimestampWithColonOffset_returnsTheInstantOfThatOffset()
            throws Exception
    {
        final Timestamp expected = makeTimestamp(2021, 5, 26, 18, 42, 50, 900, "GMT+05:30");

        final Object actual = THIS_TYPE.typeCast("2021-06-26T18:42:50.900+05:30");

        assertThat(actual).isEqualTo(expected);
    }

    @Test
    void testTypeCast_yamlTimestampWithSpacedHourOffset_returnsTheInstantOfThatOffset()
            throws Exception
    {
        final Timestamp expected = makeTimestamp(2001, 11, 14, 21, 59, 43, 100, "GMT-05:00");

        final Object actual = THIS_TYPE.typeCast("2001-12-14 21:59:43.10 -5");

        assertThat(actual).isEqualTo(expected);
    }

    @Test
    void testTypeCast_isoTimestampWithoutOffsetInAZoneWestOfUtc_isTheLocalTimeNotShifted()
            throws Exception
    {
        final TimeZone original = TimeZone.getDefault();
        TimeZone.setDefault(TimeZone.getTimeZone("America/Chicago"));
        try
        {
            final Object actual = THIS_TYPE.typeCast("2024-01-15T10:00:00");

            assertThat(actual).as("10:00 in Chicago, as written, not 10:00 UTC shifted.")
                    .isEqualTo(Timestamp.valueOf("2024-01-15 10:00:00"));
        } finally
        {
            TimeZone.setDefault(original);
        }
    }

    @Test
    void testTypeCast_withNonZeroMinutesTimezoneOffset_returnsCorrectTimestamp()
            throws Exception
    {
        final Timestamp ts1 =
                makeTimestamp(2021, 5, 26, 18, 42, 50, 900, "Asia/Kolkata");
        final String ts2 = "2021-06-26 18:42:50.900 +0530";
        assertThat(THIS_TYPE.typeCast(ts2)).as("IST +0530 timestamp.").isEqualTo(ts1);
    }

    @Test
    void testTypeCast_withDateOnlyStringAndTimezoneOffset_returnsUtcMidnightTimestamp()
            throws Exception
    {
        final Timestamp ts1 = makeTimestamp(2013, 0, 27, 0, 0, 0, "GMT+00:00");
        final String ts2 = "2013-01-27 +0000";
        assertThat(THIS_TYPE.typeCast(ts2))
                .as("date-only string with UTC offset.")
                .isEqualTo(ts1);
    }

    @Override
    @Test
    public void testTypeCast_withCompatibleInput_returnsExpectedValue() throws Exception
    {
        // Useful when manually testing this for other timezones
        // Default setting is to test from default timezone
        // TimeZone testTimeZone = TimeZone.getTimeZone("America/New_York");
        // TimeZone testTimeZone = TimeZone.getTimeZone("Europe/Berlin");
        // TimeZone.setDefault(testTimeZone);

        // @formatter:off
        final Object[] values = {
                null,
                new Timestamp(1234),
                new Date(1234),
                new Time(1234),
                new Timestamp(1234).toString(),
                new Date(1234).toString(),
                new java.util.Date(1234),
                "1995-01-07 01:22:41.9 -0500",
                "1995-01-07 01:22:41.923 -0500",
                "1995-01-07 01:22:41.9",
                "1995-01-07 01:22:41.923",
                "1995-01-07 01:22:41 -0500",
                "1995-01-07 01:22:41",
                "2008-11-27 14:52:38 +0100"
        };

        final Timestamp[] expected = {
                null,
                new Timestamp(1234),
                new Timestamp(new Date(1234).getTime()),
                new Timestamp(new Time(1234).getTime()),
                new Timestamp(1234),
                new Timestamp(Date.valueOf((new Date(1234).toString())).getTime()),
                new Timestamp(1234),
                makeTimestamp(1995, 0, 7, 1, 22, 41, 900, "America/New_York"),
                makeTimestamp(1995, 0, 7, 1, 22, 41, 923, "America/New_York"),
                makeTimestamp(1995, 0, 7, 1, 22, 41, 900),
                makeTimestamp(1995, 0, 7, 1, 22, 41, 923),
                makeTimestamp(1995, 0, 7, 1, 22, 41, "America/New_York"),
                makeTimestamp(1995, 0, 7, 1, 22, 41),
                makeTimestamp(2008, 10, 27, 14, 52, 38, "Europe/Berlin")
        };
        // @formatter:on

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
    void testTypeCast_withTimestampInput_returnsSameInstance() throws Exception
    {
        final Timestamp input = new Timestamp(1234);
        assertThat(THIS_TYPE.typeCast(input))
                .as("typeCast of a Timestamp should return the same instance.")
                .isSameAs(input);
    }

    @Test
    void testTypeCast_withLongValue_returnsTimestampWithSameEpochMillis() throws Exception
    {
        final long epochMillis = 1359245761900L;
        assertThat(THIS_TYPE.typeCast(epochMillis))
                .as("Long value should be cast to a Timestamp with the same epoch millis.")
                .isEqualTo(new Timestamp(epochMillis));
    }

    @Test
    void testTypeCast_withDateOnlyStringWithoutTimezone_returnsTimestampAtLocalMidnight()
            throws Exception
    {
        final String dateString = "2013-01-27";
        final Timestamp expected =
                new Timestamp(Date.valueOf(dateString).getTime());
        assertThat(THIS_TYPE.typeCast(dateString))
                .as("date-only string without timezone should parse as local-timezone midnight.")
                .isEqualTo(expected);
    }

    @Test
    void testTypeCast_withStringShorterThanTimezoneSuffixMinimumLength_throwsTypeCastException()
            throws Exception
    {
        assertThatExceptionOfType(TypeCastException.class)
                .as("A string shorter than the minimum possible timezone-suffix length "
                        + "must still throw TypeCastException, not an index exception, "
                        + "when the cheap timezone-suffix gate skips the regex.")
                .isThrownBy(() -> THIS_TYPE.typeCast("a"));
    }

    @Test
    void testTypeCast_withDateOnlyStringAndNegativeTimezoneOffset_returnsCorrectTimestamp()
            throws Exception
    {
        final Timestamp expected = makeTimestamp(2013, 0, 27, 0, 0, 0, "GMT-05:00");
        final String ts = "2013-01-27 -0500";
        assertThat(THIS_TYPE.typeCast(ts))
                .as("date-only string with negative UTC offset.")
                .isEqualTo(expected);
    }

    @Test
    void testTypeCast_withNanosecondPrecisionAndTimezoneOffset_preservesNanoseconds()
            throws Exception
    {
        final Timestamp expected =
                makeTimestamp(2013, 0, 27, 1, 22, 41, 123, "GMT+01:00");
        expected.setNanos(123456789);
        final String ts = "2013-01-27 01:22:41.123456789 +0100";
        assertThat(THIS_TYPE.typeCast(ts))
                .as("sub-millisecond nanoseconds should survive the timezone offset arithmetic.")
                .isEqualTo(expected);
    }

    @Test
    void testTypeCast_withTimezoneOffsetAndWallClockInDefaultZoneDstGap_returnsInstantOfSuffix()
            throws Exception
    {
        final Object actual =
                THIS_TYPE.typeCast("2026-03-29 02:30:00 +0100");
        assertThat(actual)
                .as("A wall-clock time in the spring-forward gap of the JVM"
                        + " default time zone must not shift the instant of"
                        + " a value with its own offset.")
                .isEqualTo(Timestamp.from(Instant.parse("2026-03-29T01:30:00Z")));
    }

    @Test
    void testTypeCast_withTimezoneOffsetAndFractionInDefaultZoneDstGap_preservesNanoseconds()
            throws Exception
    {
        final Object actual =
                THIS_TYPE.typeCast("2026-03-29 02:30:00.123456789 +0100");
        assertThat(actual)
                .as("A fractional second in the spring-forward gap of the JVM"
                        + " default time zone must keep its nanoseconds.")
                .isEqualTo(Timestamp
                        .from(Instant.parse("2026-03-29T01:30:00.123456789Z")));
    }

    @Test
    void testTypeCast_withTimezoneOffsetAndWallClockAfterDefaultZoneDstGap_returnsInstantOfSuffix()
            throws Exception
    {
        final Object actual =
                THIS_TYPE.typeCast("2026-03-29 04:30:00 +0200");
        assertThat(actual)
                .as("A wall-clock time after the spring-forward gap of the JVM"
                        + " default time zone keeps the instant of its offset.")
                .isEqualTo(Timestamp.from(Instant.parse("2026-03-29T02:30:00Z")));
    }

    @Test
    void testTypeCast_withStandardTimeOffsetAndWallClockInDefaultZoneDstOverlap_returnsInstantOfSuffix()
            throws Exception
    {
        final Object actual =
                THIS_TYPE.typeCast("2026-10-25 02:30:00 +0100");
        assertThat(actual)
                .as("The standard time offset selects the later of the two"
                        + " instants of a wall-clock time in the fall-back"
                        + " overlap of the JVM default time zone.")
                .isEqualTo(Timestamp.from(Instant.parse("2026-10-25T01:30:00Z")));
    }

    @Test
    void testTypeCast_withDaylightSavingTimeOffsetAndWallClockInDefaultZoneDstOverlap_returnsInstantOfSuffix()
            throws Exception
    {
        final Object actual =
                THIS_TYPE.typeCast("2026-10-25 02:30:00 +0200");
        assertThat(actual)
                .as("The daylight saving time offset selects the earlier of"
                        + " the two instants of a wall-clock time in the"
                        + " fall-back overlap of the JVM default time zone.")
                .isEqualTo(Timestamp.from(Instant.parse("2026-10-25T00:30:00Z")));
    }

    @Test
    void testTypeCast_withTimezoneOffsetAndOutOfRangeFields_rollsFieldsOver()
            throws Exception
    {
        final Object actual = THIS_TYPE.typeCast("2026-02-30 25:61:-1 +0100");
        assertThat(actual)
                .as("Fields out of their range must roll over, as they do in"
                        + " a value without an offset.")
                .isEqualTo(Timestamp.from(Instant.parse("2026-03-03T01:00:59Z")));
    }

    @Test
    void testTypeCast_withTimezoneOffsetAndDateBeforeGregorianCutover_readsTheJulianCalendar()
            throws Exception
    {
        final Timestamp expected = makeTimestamp(1, 0, 1, 0, 0, 0, "GMT+01:00");
        assertThat(THIS_TYPE.typeCast("0001-01-01 00:00:00 +0100"))
                .as("A date before 1582 must be read in the Julian calendar, as a value"
                        + " without an offset is.")
                .isEqualTo(expected);
    }

    @Test
    void testTypeCast_preEpochFractionalSecondWithTimezone_correctInstant()
            throws Exception
    {
        final Timestamp expected =
                makeTimestamp(1969, 11, 31, 23, 59, 58, 500, "GMT+01:00");
        final String ts = "1969-12-31 23:59:58.5 +0100";
        assertThat(THIS_TYPE.typeCast(ts))
                .as("Truncating (not flooring) division on a negative"
                        + " pre-epoch millis value shifted the result a full"
                        + " second late.")
                .isEqualTo(expected);
    }

    @Test
    void testTypeCast_offsetProducesNegativeEncodedTime_normalizesNanos()
            throws Exception
    {
        final Timestamp expected =
                makeTimestamp(1969, 11, 31, 20, 0, 0, "GMT+00:00");
        expected.setNanos(500);
        final String ts = "1970-01-01 10:00:00.000000500 +1400";
        assertThat(THIS_TYPE.typeCast(ts))
                .as("An extreme positive zone offset applied to a timestamp"
                        + " with sub-millisecond nanoseconds can drive the"
                        + " internal encoded value negative; construction"
                        + " must not throw IllegalArgumentException from a"
                        + " negative nanos value.")
                .isEqualTo(expected);
    }

    @Override
    @Test
    public void testTypeCastInvalid_withIncompatibleInput_throwsTypeCastException() throws Exception
    {
        // @formatter:off
        final Object[] values = {
                Integer.valueOf(1234),
                new Object(),
                "bla",
                "2000.05.05",
        };
        // @formatter:on

        for (int i = 0; i < values.length; i++)
        {
            final int id = i;
            assertThrows(TypeCastException.class,
                    () -> THIS_TYPE.typeCast(values[id]),
                    "Should throw TypeCastException - " + id);
        }
    }

    @Test
    void testTypeCastRelative_withRelativeTimestampSyntax_returnsExpectedTimestamp() throws Exception
    {
        // @formatter:off
        final Object[] values = {
                "[NOW]",
                "[now+1h]",
                "[NOW +4d 11:22:33]",
                "[Now-2y 19:00]",
        };

        final Clock clock = DataType.RELATIVE_DATE_TIME_PARSER.getClock();

        final LocalDateTime now      = LocalDateTime.now(clock);
        final Timestamp[]   expected = {
                Timestamp.valueOf(now),
                Timestamp.valueOf(now.plus(1, ChronoUnit.HOURS)),
                Timestamp.valueOf(LocalDateTime.of(now.toLocalDate(),
                        LocalTime.of(11, 22, 33)).plus(4, ChronoUnit.DAYS)),
                Timestamp.valueOf(LocalDateTime.of(now.toLocalDate(),
                        LocalTime.of(19, 0)).plus(-2, ChronoUnit.YEARS)),
        };
        // @formatter:on

        assertThat(expected).as("actual vs expected count")
                .hasSameSizeAs(values);

        // Create a new instance to test relative date/time.
        final TimestampDataType thisType = new TimestampDataType();
        for (int i = 0; i < values.length; i++)
        {
            assertThat(((Timestamp) thisType.typeCast(values[i])).getTime())
                    .as("typecast " + i).isEqualTo(expected[i].getTime());
        }
    }

    @Test
    void testTypeCastRelative_InvalidTimeFormat() throws Exception
    {

        final TypeCastException exception = assertThrows(
                TypeCastException.class, () -> THIS_TYPE.typeCast("[NOW 1:23]"),
                "DateTimeParseException must be thrown when time format is invalid.");

        assertThat(exception).hasMessageContaining("[NOW 1:23]");
    }

    @Override
    @Test
    public void testCompareEquals_withEqualValues_returnsZero() throws Exception
    {
        // @formatter:off
        final Object[] values1 = {
                null,
                new Timestamp(1234),
                new Date(1234),
                new Time(1234),
                new Timestamp(1234).toString(),
                new java.util.Date(1234),
                "1970-01-01 00:00:00.0",
        };

        final Timestamp[] values2 = {
                null,
                new Timestamp(1234),
                new Timestamp(new Date(1234).getTime()),
                new Timestamp(new Time(1234).getTime()),
                Timestamp.valueOf(new Timestamp(1234).toString()),
                new Timestamp(1234),
                Timestamp.valueOf("1970-01-01 00:00:00.0"),
        };

        assertThat(values2).as("values count").hasSameSizeAs(values1);
        // @formatter:on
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
        // @formatter:off
        final Object[] values1 = {
                Integer.valueOf(1234),
                new Object(),
                "bla",
                "2000.05.05",
        };
        final Object[] values2 = {
                null,
                null,
                null,
                null,
        };
        // @formatter:on

        assertThat(values2).as("values count").hasSameSizeAs(values1);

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
        // @formatter:off
        final Object[] less = {
                null,
                new java.sql.Date(0),
                "1974-06-23 23:40:00.0"
        };

        final Object[] greater = {
                new java.sql.Date(1234),
                new java.sql.Date(System.currentTimeMillis()),
                Timestamp.valueOf("2003-01-30 11:42:00.0"),
        };
        // @formatter:on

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
        assertThat(DataType.forSqlType(Types.TIMESTAMP)).isEqualTo(THIS_TYPE);
        assertThat(DataType.forSqlTypeName(THIS_TYPE.toString()))
                .as("forSqlTypeName").isEqualTo(THIS_TYPE);
        assertThat(THIS_TYPE.getSqlType()).isEqualTo(Types.TIMESTAMP);
    }

    @Override
    @Test
    public void testForObject_withValidInput_returnsDataType() throws Exception
    {
        assertThat(DataType.forObject(new Timestamp(1234)))
                .isEqualTo(THIS_TYPE);
    }

    @Override
    @Test
    public void testAsString_withValidInput_returnsStringRepresentation() throws Exception
    {
        // @formatter:off
        final java.sql.Timestamp[] values = {
                new java.sql.Timestamp(1234),
        };
        // @formatter:on

        // @formatter:off
        final String[] expected = {
                new java.sql.Timestamp(1234).toString(),
        };
        // @formatter:on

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
        // @formatter:off
        final Timestamp[] expected = {
                null,
                new Timestamp(1234),
        };
        // @formatter:on

        lenient().when(mockedResultSet.getTimestamp(2)).thenReturn(expected[1]);
        for (int i = 0; i < expected.length; i++)
        {
            final Object expectedValue = expected[i];
            final Object actualValue =
                    THIS_TYPE.getSqlValue(i + 1, mockedResultSet);
            assertThat(actualValue).as("value").isEqualTo(expectedValue);
        }
    }

    /**
     * Assert calls ResultSet.getTimestamp(columnIndex) before
     * ResultSet.wasNull().
     */
    @Test
    public void testGetSqlValueCallOrder_afterGetSqlValue_callsGetTimestampBeforeWasNull()
            throws TypeCastException, SQLException
    {
        final int columnIndex = 1;

        DataType.TIMESTAMP.getSqlValue(columnIndex, mockedResultSet);

        final InOrder inOrder = Mockito.inOrder(mockedResultSet);
        inOrder.verify(mockedResultSet).getTimestamp(columnIndex);
        inOrder.verify(mockedResultSet).wasNull();
    }

    @Test
    void testGetSqlValue_whenWasNullIsTrue_returnsNullRegardlessOfColumnValue()
            throws TypeCastException, SQLException
    {
        when(mockedResultSet.getTimestamp(1)).thenReturn(new Timestamp(1234));
        when(mockedResultSet.wasNull()).thenReturn(true);

        assertThat(THIS_TYPE.getSqlValue(1, mockedResultSet))
                .as("getSqlValue should return null when wasNull() is true.")
                .isNull();
    }

    @Test
    void testSetSqlValue_withUtcOffsetString_callsSetTimestampWithUtcCalendar()
            throws TypeCastException, SQLException
    {
        final ArgumentCaptor<Calendar> calCaptor =
                ArgumentCaptor.forClass(Calendar.class);

        new TimestampDataType().setSqlValue("2024-03-31 00:00:00 +0000", 1,
                mockedStatement);

        verify(mockedStatement).setTimestamp(eq(1), any(Timestamp.class),
                calCaptor.capture());
        assertThat(calCaptor.getValue().getTimeZone().getRawOffset())
                .as("calendar timezone raw offset for GMT+00:00.")
                .isZero();
    }

    @Test
    void testSetSqlValue_withPositiveOffsetString_callsSetTimestampWithMatchingCalendar()
            throws TypeCastException, SQLException
    {
        final ArgumentCaptor<Calendar> calCaptor =
                ArgumentCaptor.forClass(Calendar.class);

        new TimestampDataType().setSqlValue("2024-03-31 00:00:00 +0800", 1,
                mockedStatement);

        verify(mockedStatement).setTimestamp(eq(1), any(Timestamp.class),
                calCaptor.capture());
        assertThat(calCaptor.getValue().getTimeZone().getRawOffset())
                .as("calendar timezone raw offset for GMT+08:00.")
                .isEqualTo(8 * 3600 * 1000);
    }

    @Test
    void testSetSqlValue_withNegativeOffsetString_callsSetTimestampWithMatchingCalendar()
            throws TypeCastException, SQLException
    {
        final ArgumentCaptor<Calendar> calCaptor =
                ArgumentCaptor.forClass(Calendar.class);

        new TimestampDataType().setSqlValue("1995-01-07 01:22:41.9 -0500", 1,
                mockedStatement);

        verify(mockedStatement).setTimestamp(eq(1), any(Timestamp.class),
                calCaptor.capture());
        assertThat(calCaptor.getValue().getTimeZone().getRawOffset())
                .as("calendar timezone raw offset for GMT-05:00.")
                .isEqualTo(-5 * 3600 * 1000);
    }

    @Test
    void testSetSqlValue_withIsoOffsetString_callsSetTimestampWithMatchingCalendar()
            throws TypeCastException, SQLException
    {
        final ArgumentCaptor<Calendar> calCaptor =
                ArgumentCaptor.forClass(Calendar.class);

        new TimestampDataType().setSqlValue("1995-01-07T01:22:41.9-05:00", 1,
                mockedStatement);

        verify(mockedStatement).setTimestamp(eq(1), any(Timestamp.class),
                calCaptor.capture());
        assertThat(calCaptor.getValue().getTimeZone().getRawOffset())
                .as("calendar timezone raw offset for the ISO offset -05:00.")
                .isEqualTo(-5 * 3600 * 1000);
    }

    @Test
    void testSetSqlValue_withIsoStringWithoutOffset_callsSetTimestampWithoutCalendar()
            throws TypeCastException, SQLException
    {
        new TimestampDataType().setSqlValue("1995-01-07T01:22:41.9", 1, mockedStatement);

        verify(mockedStatement).setTimestamp(eq(1), any(Timestamp.class));
        verify(mockedStatement, never()).setTimestamp(eq(1), any(Timestamp.class),
                any(Calendar.class));
    }

    @Test
    void testSetSqlValue_withNoTimezoneString_callsSetTimestampWithoutCalendar()
            throws TypeCastException, SQLException
    {
        new TimestampDataType().setSqlValue("1995-01-07 01:22:41.9", 1,
                mockedStatement);

        verify(mockedStatement).setTimestamp(eq(1), any(Timestamp.class));
        verify(mockedStatement, never()).setTimestamp(anyInt(),
                any(Timestamp.class), any(Calendar.class));
    }

    @Test
    void testSetSqlValue_withTimestampObject_callsSetTimestampWithoutCalendar()
            throws TypeCastException, SQLException
    {
        new TimestampDataType().setSqlValue(new Timestamp(1234), 1,
                mockedStatement);

        verify(mockedStatement).setTimestamp(eq(1), any(Timestamp.class));
        verify(mockedStatement, never()).setTimestamp(anyInt(),
                any(Timestamp.class), any(Calendar.class));
    }

    @Test
    void testSetSqlValue_withUtilDateObject_callsSetTimestampWithoutCalendar()
            throws TypeCastException, SQLException
    {
        new TimestampDataType().setSqlValue(new java.util.Date(1234), 1,
                mockedStatement);

        verify(mockedStatement).setTimestamp(eq(1), any(Timestamp.class));
        verify(mockedStatement, never()).setTimestamp(anyInt(),
                any(Timestamp.class), any(Calendar.class));
    }

    @Test
    void testSetSqlValue_withLongValue_callsSetTimestampWithoutCalendar()
            throws TypeCastException, SQLException
    {
        new TimestampDataType().setSqlValue(1234L, 1, mockedStatement);

        verify(mockedStatement).setTimestamp(eq(1), any(Timestamp.class));
        verify(mockedStatement, never()).setTimestamp(anyInt(),
                any(Timestamp.class), any(Calendar.class));
    }

    @Test
    void testSetSqlValue_withNullValue_callsSetTimestampWithNullTimestamp()
            throws TypeCastException, SQLException
    {
        final ArgumentCaptor<Timestamp> tsCaptor =
                ArgumentCaptor.forClass(Timestamp.class);

        new TimestampDataType().setSqlValue(null, 1, mockedStatement);

        verify(mockedStatement).setTimestamp(eq(1), tsCaptor.capture());
        assertThat(tsCaptor.getValue()).as("timestamp for null input should be null.").isNull();
        verify(mockedStatement, never()).setTimestamp(anyInt(),
                any(Timestamp.class), any(Calendar.class));
    }

    @Test
    void testSetSqlValue_withDateOnlyString_callsSetTimestampWithoutCalendar()
            throws TypeCastException, SQLException
    {
        new TimestampDataType().setSqlValue("2024-03-31", 1, mockedStatement);

        verify(mockedStatement).setTimestamp(eq(1), any(Timestamp.class));
        verify(mockedStatement, never()).setTimestamp(anyInt(),
                any(Timestamp.class), any(Calendar.class));
    }

    @Test
    void testSetSqlValue_withRelativeSyntaxString_callsSetTimestampWithoutCalendar()
            throws TypeCastException, SQLException
    {
        new TimestampDataType().setSqlValue("[NOW]", 1, mockedStatement);

        verify(mockedStatement).setTimestamp(eq(1), any(Timestamp.class));
        verify(mockedStatement, never()).setTimestamp(anyInt(),
                any(Timestamp.class), any(Calendar.class));
    }

    @Test
    void testSetSqlValue_withTimeObject_callsSetTimestampWithoutCalendar()
            throws TypeCastException, SQLException
    {
        new TimestampDataType().setSqlValue(new java.sql.Time(1234), 1,
                mockedStatement);

        verify(mockedStatement).setTimestamp(eq(1), any(Timestamp.class));
        verify(mockedStatement, never()).setTimestamp(anyInt(),
                any(Timestamp.class), any(Calendar.class));
    }

    @Test
    void testSetSqlValue_withNonZeroMinutesOffsetString_callsSetTimestampWithMatchingCalendar()
            throws TypeCastException, SQLException
    {
        final ArgumentCaptor<Calendar> calCaptor =
                ArgumentCaptor.forClass(Calendar.class);

        new TimestampDataType().setSqlValue("2021-06-26 18:42:50.900 +0530", 1,
                mockedStatement);

        verify(mockedStatement).setTimestamp(eq(1), any(Timestamp.class),
                calCaptor.capture());
        assertThat(calCaptor.getValue().getTimeZone().getRawOffset())
                .as("calendar timezone raw offset for GMT+05:30.")
                .isEqualTo((5 * 60 + 30) * 60 * 1000);
    }

    @Test
    void testSetSqlValue_withOffsetStringInLocaleWithOwnDigits_callsSetTimestampWithMatchingCalendar()
            throws TypeCastException, SQLException
    {
        final ArgumentCaptor<Calendar> calCaptor =
                ArgumentCaptor.forClass(Calendar.class);
        // ar-EG formats numbers with Arabic-Indic digits, which no time zone id has
        final Locale original = Locale.getDefault(Locale.Category.FORMAT);
        Locale.setDefault(Locale.Category.FORMAT, Locale.forLanguageTag("ar-EG"));
        try
        {
            new TimestampDataType().setSqlValue("2024-03-01 10:00:00.0 +0530", 1,
                    mockedStatement);
        } finally
        {
            Locale.setDefault(Locale.Category.FORMAT, original);
        }

        verify(mockedStatement).setTimestamp(eq(1), any(Timestamp.class),
                calCaptor.capture());
        assertThat(calCaptor.getValue().getTimeZone().getRawOffset())
                .as("The calendar must have the value's offset, GMT+05:30, in a locale with"
                        + " digits of its own too, not GMT.")
                .isEqualTo((5 * 60 + 30) * 60 * 1000);
    }

    @Test
    void testSetSqlValue_withOffsetStringInLocaleWithOwnDigitsAndTimestampWithTimeZoneColumn_callsSetObjectWithThatOffset()
            throws TypeCastException, SQLException
    {
        when(mockedStatement.getParameterMetaData())
                .thenReturn(mockedParameterMetaData);
        when(mockedParameterMetaData.getParameterType(1))
                .thenReturn(Types.TIMESTAMP_WITH_TIMEZONE);
        final ArgumentCaptor<OffsetDateTime> odtCaptor =
                ArgumentCaptor.forClass(OffsetDateTime.class);
        final Locale original = Locale.getDefault(Locale.Category.FORMAT);
        Locale.setDefault(Locale.Category.FORMAT, Locale.forLanguageTag("ar-EG"));
        try
        {
            new TimestampDataType().setSqlValue("2024-03-01 10:00:00.0 +0530", 1,
                    mockedStatement);
        } finally
        {
            Locale.setDefault(Locale.Category.FORMAT, original);
        }

        verify(mockedStatement).setObject(eq(1), odtCaptor.capture());
        // AssertJ compares OffsetDateTime values by instant, which GMT shares, so compare the
        // text, which holds the offset
        assertThat(odtCaptor.getValue())
                .as("A TIMESTAMP WITH TIME ZONE column must receive the value in its own offset"
                        + " in a locale with digits of its own too, not in GMT.")
                .hasToString("2024-03-01T10:00+05:30");
    }

    @Test
    void testSetSqlValue_withDateOnlyStringAndTimezone_callsSetTimestampWithCalendar()
            throws TypeCastException, SQLException
    {
        final ArgumentCaptor<Calendar> calCaptor =
                ArgumentCaptor.forClass(Calendar.class);

        new TimestampDataType().setSqlValue("2013-01-27 +0000", 1,
                mockedStatement);

        verify(mockedStatement).setTimestamp(eq(1), any(Timestamp.class),
                calCaptor.capture());
        assertThat(calCaptor.getValue().getTimeZone().getRawOffset())
                .as("calendar timezone raw offset for GMT+00:00.")
                .isZero();
    }

    @Test
    void testSetSqlValue_withTimezoneString_passesTypeCastResultAsTimestamp()
            throws TypeCastException, SQLException
    {
        final String tsString = "2013-01-27 01:22:41.900 +0100";
        final TimestampDataType type = new TimestampDataType();
        final Timestamp expectedTs = (Timestamp) type.typeCast(tsString);
        final ArgumentCaptor<Timestamp> tsCaptor =
                ArgumentCaptor.forClass(Timestamp.class);

        type.setSqlValue(tsString, 1, mockedStatement);

        verify(mockedStatement).setTimestamp(eq(1), tsCaptor.capture(),
                any(Calendar.class));
        assertThat(tsCaptor.getValue())
                .as("timestamp passed to setTimestamp should match typeCast result.")
                .isEqualTo(expectedTs);
    }

    @Test
    void testSetSqlValue_withTimezoneStringAndTimestampWithTimeZoneColumn_callsSetObjectWithOffsetDateTime()
            throws TypeCastException, SQLException
    {
        when(mockedStatement.getParameterMetaData())
                .thenReturn(mockedParameterMetaData);
        when(mockedParameterMetaData.getParameterType(1))
                .thenReturn(Types.TIMESTAMP_WITH_TIMEZONE);
        final ArgumentCaptor<OffsetDateTime> odtCaptor =
                ArgumentCaptor.forClass(OffsetDateTime.class);

        new TimestampDataType().setSqlValue("2026-07-22 15:00:00 -0200", 1,
                mockedStatement);

        verify(mockedStatement).setObject(eq(1), odtCaptor.capture());
        verify(mockedStatement, never()).setTimestamp(anyInt(),
                any(Timestamp.class), any(Calendar.class));
        assertThat(odtCaptor.getValue())
                .as("a TIMESTAMP WITH TIME ZONE column must receive the dataset's own "
                        + "offset rather than being routed through Calendar-based "
                        + "setTimestamp, which some drivers tag with the JVM default "
                        + "zone instead.")
                .isEqualTo(OffsetDateTime.parse("2026-07-22T15:00:00-02:00"));
    }

    @Test
    void testSetSqlValue_withTimezoneStringAndParameterMetaDataUnavailable_fallsBackToSetTimestampWithCalendar()
            throws TypeCastException, SQLException
    {
        when(mockedStatement.getParameterMetaData())
                .thenThrow(new SQLException("parameter metadata not supported"));

        new TimestampDataType().setSqlValue("2026-07-22 15:00:00 -0200", 1,
                mockedStatement);

        verify(mockedStatement).setTimestamp(eq(1), any(Timestamp.class),
                any(Calendar.class));
        verify(mockedStatement, never()).setObject(anyInt(), any());
    }

    @Test
    void testSetSqlValue_withNoValue_callsSetTimestampWithNull()
            throws TypeCastException, SQLException
    {
        final ArgumentCaptor<Timestamp> tsCaptor =
                ArgumentCaptor.forClass(Timestamp.class);

        new TimestampDataType().setSqlValue(ITable.NO_VALUE, 1, mockedStatement);

        verify(mockedStatement).setTimestamp(eq(1), tsCaptor.capture());
        assertThat(tsCaptor.getValue())
                .as("ITable.NO_VALUE should result in a null Timestamp.")
                .isNull();
        verify(mockedStatement, never()).setTimestamp(anyInt(),
                any(Timestamp.class), any(Calendar.class));
    }

    @Test
    void testCompare_withSameMomentInDifferentTimezones_returnsZero()
            throws Exception
    {
        final String ts1 = "2013-01-27 01:22:41.900 +0100";
        final String ts2 = "2013-01-27 00:22:41.900 +0000";
        assertThat(THIS_TYPE.compare(ts1, ts2))
                .as("same moment expressed in UTC+1 and UTC should compare equal.")
                .isZero();
    }

    @Test
    void testCompare_withDifferentMomentsInDifferentTimezones_returnsNonZero()
            throws Exception
    {
        final String earlier = "2013-01-27 01:22:41.900 +0100";
        final String later = "2013-01-27 01:22:41.900 +0000";
        assertThat(THIS_TYPE.compare(earlier, later))
                .as("UTC+1 wall-clock time is 1 hour earlier than same wall-clock in UTC.")
                .isNegative();
    }

    @Test
    void testCompare_withNullAndTimezoneString_returnsNegative() throws Exception
    {
        assertThat(THIS_TYPE.compare(null, "2013-01-27 01:22:41.900 +0100"))
                .as("null should compare less than a non-null timezone-aware timestamp.")
                .isNegative();
    }

    @Test
    void testCompare_withTimestampAndEquivalentTimezoneString_returnsZero()
            throws Exception
    {
        final Timestamp ts = makeTimestamp(2013, 0, 27, 1, 22, 41, 900, "GMT+01:00");
        final String tsStr = "2013-01-27 01:22:41.900 +0100";
        assertThat(THIS_TYPE.compare(ts, tsStr))
                .as("Timestamp and its equivalent timezone string should compare equal.")
                .isZero();
    }
}
