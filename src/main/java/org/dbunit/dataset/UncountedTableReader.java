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
package org.dbunit.dataset;

import java.sql.Types;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Reads a table that does not know its row count, such as a forward-only one, and never keeps more
 * rows in memory than its caller asks for, as the table can be too large.
 *
 * <p>
 * This class is internal to dbUnit's assertions, test cases, and Ant task; do not use it directly.
 *
 * @author Jeff Jensen
 * @since 3.7.0
 */
public class UncountedTableReader
{
    private static final Logger log = LoggerFactory.getLogger(UncountedTableReader.class);

    /** The types whose values can be too large to read only for counting a row. */
    private static final Set<Integer> LARGE_OBJECT_TYPES = Collections.unmodifiableSet(
            new HashSet<>(Arrays.asList(Types.BLOB, Types.CLOB, Types.NCLOB, Types.LONGVARBINARY,
                    Types.LONGVARCHAR, Types.LONGNVARCHAR, Types.SQLXML)));

    private final ITable table;

    /**
     * Creates a reader of the given table.
     *
     * @param table
     *            The table that does not know its row count.
     */
    public UncountedTableReader(final ITable table)
    {
        this.table = table;
    }

    /**
     * Tells whether a table knows its row count.
     *
     * @param table
     *            The table to ask.
     * @return False for a table that reads its rows only once, such as a forward-only one.
     */
    public static boolean isRowCountKnown(final ITable table)
    {
        try
        {
            table.getRowCount();
            return true;
        } catch (final UnsupportedOperationException e)
        {
            return false;
        }
    }

    /**
     * Counts the rows by reading one value of each row that the caller did not read yet. Keeps no
     * row in memory, and reads no large object when the table has another column.
     *
     * @param readRowCount
     *            The number of rows that the caller read already.
     * @return The number of all rows, with those that the caller read.
     * @throws UnsupportedOperationException
     *             If the table has rows but no column, or cannot read these rows. The message is
     *             a clause that gives the reason.
     * @throws DataSetException
     *             If reading a value fails.
     */
    public int countRows(final int readRowCount) throws DataSetException
    {
        final Column[] columns = findColumnsToCountBy();
        if (columns.length == 0)
        {
            if (readRowCount == 0 && hasNoRow())
            {
                return 0;
            }
            throw new UnsupportedOperationException("the table has no column to read");
        }

        final String columnName = findSmallColumn(columns).getColumnName();
        int rowCount = readRowCount;
        try
        {
            while (true)
            {
                table.getValue(rowCount, columnName);
                rowCount++;
            }
        } catch (final RowOutOfBoundsException e)
        {
            return rowCount;
        } catch (final UnsupportedOperationException e)
        {
            throw new UnsupportedOperationException("dbUnit cannot read the rows to count them", e);
        }
    }

    /**
     * Tells whether the table has no row when it has no column either. Asks for the first row by a
     * name that no column has, as a table looks for the row before the column.
     */
    private boolean hasNoRow() throws DataSetException
    {
        try
        {
            table.getValue(0, "");
            return false;
        } catch (final RowOutOfBoundsException e)
        {
            return true;
        } catch (final NoSuchColumnException | UnsupportedOperationException e)
        {
            return false;
        }
    }

    /**
     * Reads the rows into memory for a sort, up to a maximum, and only counts the others. A
     * comparison needs no more rows than it expects, as another row count ends it.
     *
     * @param columns
     *            The columns to read, at least one.
     * @param maxRowCount
     *            The largest number of rows to keep in memory.
     * @return A table with all rows, or, when there are more than the maximum, a table that has the
     *         row count but no value.
     * @throws DataSetException
     *             If reading a value fails.
     */
    public ITable readRows(final Column[] columns, final int maxRowCount) throws DataSetException
    {
        final String tableName = table.getTableMetaData().getTableName();
        log.debug("Reading at most {} rows of the table {} into memory, as it does not know its"
                + " row count.", maxRowCount, tableName);

        final ITableMetaData metaData = new DefaultTableMetaData(tableName, columns);
        final DefaultTable rows = new DefaultTable(metaData);
        try
        {
            for (int row = 0; row < maxRowCount; row++)
            {
                rows.addRow(readRow(columns, row));
            }
        } catch (final RowOutOfBoundsException e)
        {
            return rows;
        }

        final int rowCount = countRows(maxRowCount);
        return rowCount == maxRowCount ? rows : new RowCountTable(metaData, rowCount);
    }

    private Object[] readRow(final Column[] columns, final int row) throws DataSetException
    {
        final Object[] values = new Object[columns.length];
        for (int i = 0; i < columns.length; i++)
        {
            values[i] = table.getValue(row, columns[i].getColumnName());
        }
        return values;
    }

    /** Returns the columns of the table, or those that its column filters hide when it has none. */
    private Column[] findColumnsToCountBy() throws DataSetException
    {
        ITable source = table;
        Column[] columns = source.getTableMetaData().getColumns();
        while (columns.length == 0 && source instanceof ColumnFilterTable)
        {
            source = ((ColumnFilterTable) source).getOriginalTable();
            columns = source.getTableMetaData().getColumns();
        }
        return columns;
    }

    /** Returns the first column without large objects, or the first one when there is none. */
    private static Column findSmallColumn(final Column[] columns)
    {
        for (final Column column : columns)
        {
            final int sqlType = column.getDataType().getSqlType();
            if (!LARGE_OBJECT_TYPES.contains(sqlType))
            {
                return column;
            }
        }
        return columns[0];
    }

    /** The row count of a table that has more rows than its reader keeps. */
    private static class RowCountTable extends AbstractTable
    {
        private final ITableMetaData metaData;
        private final int rowCount;

        RowCountTable(final ITableMetaData metaData, final int rowCount)
        {
            this.metaData = metaData;
            this.rowCount = rowCount;
        }

        @Override
        public ITableMetaData getTableMetaData()
        {
            return metaData;
        }

        @Override
        public int getRowCount()
        {
            return rowCount;
        }

        @Override
        public Object getValue(final int row, final String columnName) throws DataSetException
        {
            throw new DataSetException("Could not read the row " + row + " (table="
                    + metaData.getTableName() + "), as the table has more rows than expected, and"
                    + " dbUnit only counted them.");
        }
    }
}
