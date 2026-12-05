package org.dbunit.assertion.comparer.value;

import java.util.Objects;

import org.dbunit.DatabaseUnitException;
import org.dbunit.dataset.ITable;
import org.dbunit.dataset.datatype.DataType;

/**
 * A {@link ValueComparer} that compares as the comparer it wraps does and answers {@code false}
 * from {@link #isSortableByExpectedValue()}, so its column is sorted after every other column
 * when the expected and the actual rows are lined up. Use it, through
 * {@link ValueComparers#unsortable(ValueComparer)}, for a column whose expected values do not
 * order the rows, such as the same lower bound for a generated id in every expected row, which
 * an order comparer would otherwise sort by.
 *
 * <p>It keeps no state of its own, so it is as safe to share as the comparer it wraps.
 *
 * @author Jeff Jensen
 * @since 3.6.0
 */
public class UnsortableValueComparer implements ValueComparer
{
    private final ValueComparer valueComparer;

    /**
     * Creates the decorator of a comparer.
     *
     * @param valueComparer The comparer that compares the values.
     * @throws NullPointerException If {@code valueComparer} is {@code null}.
     */
    public UnsortableValueComparer(final ValueComparer valueComparer)
    {
        this.valueComparer =
                Objects.requireNonNull(valueComparer, "valueComparer must not be null");
    }

    /**
     * Compares the values with the wrapped comparer.
     *
     * {@inheritDoc}
     */
    @Override
    public String compare(final ITable expectedTable, final ITable actualTable, final int rowNum,
            final String columnName, final DataType dataType, final Object expectedValue,
            final Object actualValue) throws DatabaseUnitException
    {
        return valueComparer.compare(expectedTable, actualTable, rowNum, columnName, dataType,
                expectedValue, actualValue);
    }

    /**
     * Returns false, whatever the wrapped comparer says, so the column is sorted after the
     * others.
     *
     * @return False.
     */
    @Override
    public boolean isSortableByExpectedValue()
    {
        return false;
    }

    /**
     * Returns a text that names the wrapped comparer.
     *
     * @return The text.
     */
    @Override
    public String toString()
    {
        return getClass().getSimpleName() + "[" + valueComparer + "]";
    }
}
