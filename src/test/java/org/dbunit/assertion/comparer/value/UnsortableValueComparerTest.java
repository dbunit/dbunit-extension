package org.dbunit.assertion.comparer.value;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.dbunit.DatabaseUnitException;
import org.dbunit.dataset.datatype.DataType;
import org.junit.jupiter.api.Test;

class UnsortableValueComparerTest
{
    private final ValueComparer sut =
            ValueComparers.unsortable(ValueComparers.isActualGreaterThanOrEqualToExpected);

    @Test
    void testCompare_actualMeetsTheBound_returnsNullAsTheWrappedComparerDoes()
            throws DatabaseUnitException
    {
        final String result = sut.compare(null, null, 0, "ID", DataType.INTEGER, 1, 5);

        assertThat(result).as("An actual 5 is at least the expected 1, so the comparison passes.")
                .isNull();
    }

    @Test
    void testCompare_actualBelowTheBound_returnsTheWrappedComparersMessage()
            throws DatabaseUnitException
    {
        final String expected = ValueComparers.isActualGreaterThanOrEqualToExpected.compare(null,
                null, 0, "ID", DataType.INTEGER, 9, 5);

        final String result = sut.compare(null, null, 0, "ID", DataType.INTEGER, 9, 5);

        assertThat(result).as("The decorator fails with the message of the comparer it wraps.")
                .isNotNull().isEqualTo(expected);
    }

    @Test
    void testIsSortableByExpectedValue_aSortableComparerWrapped_returnsFalse()
    {
        assertThat(ValueComparers.isActualGreaterThanOrEqualToExpected.isSortableByExpectedValue())
                .as("The wrapped comparer can order the rows by its expected values.").isTrue();
        assertThat(sut.isSortableByExpectedValue())
                .as("The decorator exists to sort its column after the others.").isFalse();
    }

    @Test
    void testToString_aComparerWrapped_namesTheWrappedComparer()
    {
        assertThat(sut.toString())
                .as("The text names the comparer that does the comparing.")
                .contains(IsActualGreaterThanOrEqualToExpectedValueComparer.class.getSimpleName());
    }

    @Test
    void testUnsortable_nullComparer_throwsNamingTheParameter()
    {
        assertThatThrownBy(() -> ValueComparers.unsortable(null))
                .as("A decorator of nothing cannot compare.")
                .isInstanceOf(NullPointerException.class).hasMessageContaining("valueComparer");
    }
}
