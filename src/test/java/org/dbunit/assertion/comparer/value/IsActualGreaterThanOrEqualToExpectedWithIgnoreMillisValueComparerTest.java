package org.dbunit.assertion.comparer.value;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.Date;

import org.dbunit.DatabaseUnitException;
import org.dbunit.dataset.ITable;
import org.dbunit.dataset.datatype.DataType;
import org.dbunit.dataset.datatype.TypeCastException;
import org.junit.jupiter.api.Test;

class IsActualGreaterThanOrEqualToExpectedWithIgnoreMillisValueComparerTest
{
    private static final LocalDateTime NOW = LocalDateTime.now();

    private static final Timestamp TS_NOW = Timestamp.valueOf(NOW);
    private static final Timestamp TS_TOMORROW =
            Timestamp.valueOf(NOW.plusDays(1L));

    private final IsActualGreaterThanOrEqualToExpectedWithIgnoreMillisValueComparer sut =
            new IsActualGreaterThanOrEqualToExpectedWithIgnoreMillisValueComparer();

    @Test
    void testIsExpected_AllNulls_True() throws DatabaseUnitException
    {
        final ITable expectedTable = null;
        final ITable actualTable = null;
        final int rowNum = 0;
        final String columnName = null;
        final DataType dataType = DataType.TIMESTAMP;
        final Object expectedValue = null;
        final Object actualValue = null;

        final boolean actual = sut.isExpected(expectedTable, actualTable,
                rowNum, columnName, dataType, expectedValue, actualValue);
        assertThat(actual).as("All null should have been true.").isTrue();
    }

    @Test
    void testIsExpected_ActualEqualToExpected_True()
            throws DatabaseUnitException
    {
        final ITable expectedTable = null;
        final ITable actualTable = null;
        final int rowNum = 0;
        final String columnName = null;
        final DataType dataType = DataType.TIMESTAMP;
        final Object expectedValue = TS_NOW;
        final Object actualValue = TS_NOW;

        final boolean actual = sut.isExpected(expectedTable, actualTable,
                rowNum, columnName, dataType, expectedValue, actualValue);
        assertThat(actual)
                .as("Actual is equal to expected, should have been true.")
                .isTrue();
    }

    @Test
    void testIsExpected_ActualGreaterThanExpected_True()
            throws DatabaseUnitException
    {
        final ITable expectedTable = null;
        final ITable actualTable = null;
        final int rowNum = 0;
        final String columnName = null;
        final DataType dataType = DataType.TIMESTAMP;
        final Object expectedValue = TS_NOW;
        final Object actualValue = TS_TOMORROW;

        final boolean actual = sut.isExpected(expectedTable, actualTable,
                rowNum, columnName, dataType, expectedValue, actualValue);
        assertThat(actual)
                .as("Actual is greater than expected, should have been true.")
                .isTrue();
    }

    @Test
    void testIsExpected_ActualLessThanExpected_False()
            throws DatabaseUnitException
    {
        final ITable expectedTable = null;
        final ITable actualTable = null;
        final int rowNum = 0;
        final String columnName = null;
        final DataType dataType = DataType.TIMESTAMP;
        final Object expectedValue = TS_TOMORROW;
        final Object actualValue = TS_NOW;

        final boolean actual = sut.isExpected(expectedTable, actualTable,
                rowNum, columnName, dataType, expectedValue, actualValue);
        assertThat(actual)
                .as("Actual is less than expected, should not have been true.")
                .isFalse();
    }

    @Test
    void testIsExpected_ExpectedIsLongOfALaterTime_False() throws DatabaseUnitException
    {
        final boolean actual = isExpected(TS_TOMORROW.getTime(), TS_NOW);

        assertThat(actual).as("An actual timestamp before the expected one must not pass, whatever"
                + " type the expected value has.").isFalse();
    }

    @Test
    void testIsExpected_ExpectedIsDateOfALaterTime_False() throws DatabaseUnitException
    {
        final boolean actual = isExpected(new Date(TS_TOMORROW.getTime()), TS_NOW);

        assertThat(actual).as("An actual timestamp before the expected one must not pass, whatever"
                + " type the expected value has.").isFalse();
    }

    @Test
    void testIsExpected_ActualIsLongOfALaterTime_True() throws DatabaseUnitException
    {
        final boolean actual = isExpected(TS_NOW, TS_TOMORROW.getTime());

        assertThat(actual).as("An actual value should also count as the timestamp that it stands"
                + " for, whatever its type.").isTrue();
    }

    @Test
    void testIsExpected_ExpectedHasNoValueActualNotNull_False() throws DatabaseUnitException
    {
        final boolean actual = isExpected(ITable.NO_VALUE, TS_NOW);

        assertThat(actual).as("A cell without a value should compare as a null, which matches only"
                + " a null.").isFalse();
    }

    @Test
    void testIsExpected_ExpectedHasNoValueActualNull_True() throws DatabaseUnitException
    {
        final boolean actual = isExpected(ITable.NO_VALUE, null);

        assertThat(actual).as("A cell without a value should compare as a null, which matches only"
                + " a null.").isTrue();
    }

    @Test
    void testIsExpected_ExpectedNullActualHasNoValue_True() throws DatabaseUnitException
    {
        final boolean actual = isExpected(null, ITable.NO_VALUE);

        assertThat(actual).as("A cell without a value should compare as a null, which matches only"
                + " a null.").isTrue();
    }

    @Test
    void testIsExpected_ExpectedTextHasAFraction_True() throws DatabaseUnitException
    {
        final Timestamp actualValue = Timestamp.valueOf("2026-01-02 10:00:00");

        final boolean actual = isExpected("2026-01-01 10:00:00.0", actualValue);

        assertThat(actual).as("The comparer should read a timestamp as dbUnit exports it.")
                .isTrue();
    }

    @Test
    void testIsExpected_ExpectedTextIsNoTimestamp_ThrowsTypeCastException()
    {
        assertThatThrownBy(() -> isExpected("2O26-01-01 10:00:00", TS_NOW))
                .as("The assertion can name the place only of an error that is a"
                        + " DatabaseUnitException.")
                .isInstanceOf(TypeCastException.class)
                .hasMessageContaining("<2O26-01-01 10:00:00>");
    }

    private boolean isExpected(final Object expectedValue, final Object actualValue)
            throws DatabaseUnitException
    {
        return sut.isExpected(null, null, 0, "CREATED", DataType.TIMESTAMP, expectedValue,
                actualValue);
    }

    @Test
    void testIsExpected_EarlierFractionOfTheSameSecondBefore1970_True()
            throws DatabaseUnitException
    {
        final Timestamp secondStart = Timestamp.valueOf("1955-03-04 10:00:00.0");
        final Timestamp sameSecond = Timestamp.valueOf("1955-03-04 10:00:00.5");

        final boolean actual = sut.isExpected(null, null, 0, "CREATED", DataType.TIMESTAMP,
                sameSecond, secondStart);

        assertThat(actual).as("The comparer should ignore the fraction of a time before 1970 too.")
                .isTrue();
    }

    @Test
    void testIsExpected_PreviousSecondBefore1970_False() throws DatabaseUnitException
    {
        final Timestamp secondStart = Timestamp.valueOf("1955-03-04 10:00:01.0");
        final Timestamp previousSecond = Timestamp.valueOf("1955-03-04 10:00:00.5");

        final boolean actual = sut.isExpected(null, null, 0, "CREATED", DataType.TIMESTAMP,
                secondStart, previousSecond);

        assertThat(actual).as("The comparer should tell the previous second before 1970 apart.")
                .isFalse();
    }

    @Test
    void testGetFailPhrase_returnsNonNullPhrase() throws Exception
    {
        final String actual = sut.getFailPhrase();

        assertThat(actual).as("Should have fail phrase.").isNotNull()
                .contains("not greater than or equal to");
    }
}
