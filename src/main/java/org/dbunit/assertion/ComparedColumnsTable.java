package org.dbunit.assertion;

import org.dbunit.dataset.DataSetException;
import org.dbunit.dataset.ITable;
import org.dbunit.dataset.ITableMetaData;
import org.dbunit.dataset.NoSuchColumnException;

/**
 * The view of a table that dbUnit gives to a value comparer. It has only the columns that dbUnit
 * compares. A {@link org.dbunit.dataset.ColumnFilterTable} also returns the values of the columns
 * that it hides, as a failure message and the count of the rows need them, and so does a table that
 * wraps it, such as a {@link org.dbunit.dataset.SortedTable}. With such a table, a comparer could
 * decide by a column that the test leaves out, and nothing would report this error in the test.
 *
 * @since 3.7.0
 */
class ComparedColumnsTable implements ITable
{
    private final ITable table;

    ComparedColumnsTable(final ITable table)
    {
        this.table = table;
    }

    @Override
    public ITableMetaData getTableMetaData()
    {
        return table.getTableMetaData();
    }

    @Override
    public int getRowCount()
    {
        return table.getRowCount();
    }

    @Override
    public Object getValue(final int row, final String columnName) throws DataSetException
    {
        failIfLeftOut(columnName);
        return table.getValue(row, columnName);
    }

    private void failIfLeftOut(final String columnName) throws DataSetException
    {
        try
        {
            table.getTableMetaData().getColumnIndex(columnName);
        } catch (final NoSuchColumnException e)
        {
            throw new DataSetException("The value comparer reads the column " + columnName
                    + ", which the comparison leaves out. Compare the column too, or use a comparer"
                    + " that does not need it.", e);
        }
    }
}
