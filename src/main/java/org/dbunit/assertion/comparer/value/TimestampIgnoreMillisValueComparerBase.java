package org.dbunit.assertion.comparer.value;

import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

import org.dbunit.DatabaseUnitException;
import org.dbunit.dataset.ITable;
import org.dbunit.dataset.datatype.DataType;
import org.dbunit.dataset.datatype.TypeCastException;

/**
 * Base class for {@link ValueComparer} implementations that verify Timestamps,
 * ignoring the milliseconds.
 *
 * @author Jeff Jensen
 * @since 3.1.0
 */
public abstract class TimestampIgnoreMillisValueComparerBase
        extends ValueComparerTemplateBase
{
    private static final int ONE_SECOND_IN_MILLIS = 1000;

    @Override
    protected boolean isExpected(final ITable expectedTable,
            final ITable actualTable, final int rowNum, final String columnName,
            final DataType dataType, final Object expectedValue,
            final Object actualValue) throws DatabaseUnitException
    {
        final boolean isExpected;
        // a cell without a value, such as <none/> in an XML dataset, compares as a null
        final Object expected = expectedValue == ITable.NO_VALUE ? null : expectedValue;
        final Object actual = actualValue == ITable.NO_VALUE ? null : actualValue;

        if (expected == null || actual == null)
        {
            isExpected = isExpectedWithNull(expected, actual);
        } else
        {
            isExpected = isExpectedWithoutNull(dataType, expected, actual);
        }

        return isExpected;
    }

    /**
     * Determines whether the actual value matches the expected value when at least one of them
     * is <code>null</code>.
     *
     * @param expectedValue the expected value, possibly <code>null</code>.
     * @param actualValue the actual value, possibly <code>null</code>.
     * @return <code>true</code> if the values are considered equal.
     */
    protected boolean isExpectedWithNull(final Object expectedValue,
            final Object actualValue)
    {
        final boolean isExpected;

        if (expectedValue == null)
        {
            isExpected = actualValue == null;
        } else
        {
            isExpected = expectedValue.equals(actualValue);
        }

        return isExpected;
    }

    /**
     * Determines whether the actual value matches the expected value, ignoring milliseconds,
     * given that neither is <code>null</code>. Converts both values to a {@link Timestamp} first,
     * as {@link DataType#TIMESTAMP} does.
     *
     * @param dataType the column's data type.
     * @param expectedValue the expected value, never <code>null</code>.
     * @param actualValue the actual value, never <code>null</code>.
     * @return <code>true</code> if the values are considered equal, ignoring milliseconds.
     * @throws TypeCastException Signals that this method could not convert a value to a
     *             {@link Timestamp}.
     */
    protected boolean isExpectedWithoutNull(final DataType dataType,
            final Object expectedValue, final Object actualValue)
            throws TypeCastException
    {
        assertNotNull(expectedValue, "expectedValue is null.");
        assertNotNull(actualValue, "actualValue is null.");

        final Object actualTimestamp = DataType.TIMESTAMP.typeCast(actualValue);
        final Object expectedTimestamp = DataType.TIMESTAMP.typeCast(expectedValue);

        long actualTime = convertValueToTimeInMillis(actualTimestamp);
        long expectedTime = convertValueToTimeInMillis(expectedTimestamp);

        actualTime = truncateToSecond(actualTime);
        expectedTime = truncateToSecond(expectedTime);

        return compareTimestamps(dataType, actualTime, expectedTime);
    }

    private long truncateToSecond(final long timeInMilliseconds)
    {
        // rounds down: a plain division moves a time before 1970 to the next second
        final long seconds = Math.floorDiv(timeInMilliseconds, ONE_SECOND_IN_MILLIS);
        return ONE_SECOND_IN_MILLIS * seconds;
    }

    /**
     * Converts the given value to milliseconds since the epoch.
     * {@link #isExpectedWithoutNull(DataType, Object, Object)} passes a {@link Timestamp}. Convert
     * a value of another type to one before calling this method, as 0 is a time in 1970.
     *
     * @param timestampValue the value to convert, a {@link Timestamp} or a {@link String}
     *            formatted as <code>yyyy-MM-dd HH:mm:ss</code>.
     * @return the value converted to milliseconds since the epoch, or 0 if the value is neither.
     */
    protected long convertValueToTimeInMillis(final Object timestampValue)
    {
        final Timestamp timestamp;
        if (timestampValue instanceof Timestamp)
        {
            timestamp = (Timestamp) timestampValue;
        } else if (timestampValue instanceof String)
        {
            final DateTimeFormatter dateFormat =
                    DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
            final LocalDateTime parsedDate =
                    LocalDateTime.parse((String) timestampValue, dateFormat);
            timestamp = Timestamp.valueOf(parsedDate);
        } else
        {
            timestamp = null;
        }

        final long time;
        if (timestamp == null)
        {
            time = 0L;
        } else
        {
            time = timestamp.getTime();
        }
        return time;
    }

    abstract boolean compareTimestamps(final DataType dataType,
            final long actualTime, final long expectedTime)
            throws TypeCastException;
}
