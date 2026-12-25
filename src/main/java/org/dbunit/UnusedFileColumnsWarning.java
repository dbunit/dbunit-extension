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

package org.dbunit;

import org.dbunit.dataset.Column;
import org.dbunit.dataset.Columns;
import org.dbunit.dataset.DataSetException;
import org.dbunit.dataset.IDataSet;
import org.dbunit.dataset.ITableIterator;
import org.dbunit.dataset.ITableMetaData;
import org.dbunit.dataset.OrderedTableNameMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Warns about the columns that dbUnit does not use because only a later data file has them: a
 * {@link org.dbunit.dataset.CompositeDataSet} takes the columns of a table from the first dataset
 * that has any column for it.
 *
 * <p>
 * This class is internal to dbUnit's test cases; do not use it directly.
 *
 * @author Jeff Jensen
 * @since 3.7.0
 */
class UnusedFileColumnsWarning
{
    private static final Logger log = LoggerFactory.getLogger(UnusedFileColumnsWarning.class);

    private final OrderedTableNameMap firstFiles;

    /**
     * Creates a warning for the files of one combined dataset.
     *
     * @param caseSensitiveTableNames
     *            True when the combined dataset matches table names with regard to case.
     */
    UnusedFileColumnsWarning(final boolean caseSensitiveTableNames)
    {
        firstFiles = new OrderedTableNameMap(caseSensitiveTableNames);
    }

    /**
     * Logs a warning for each table of the file that has a row, and a column which the first file
     * with columns for that table lacks. Without a row, the file has no value to lose. Call it for
     * each file, in the order in which dbUnit combines them.
     *
     * @param fileName
     *            The name of the file, used in the message.
     * @param dataSet
     *            The dataset of the file.
     * @throws DataSetException
     *             If the dataset cannot provide its tables, their columns, or their rows.
     */
    void check(final String fileName, final IDataSet dataSet) throws DataSetException
    {
        final ITableIterator tables = dataSet.iterator();
        while (tables.next())
        {
            final ITableMetaData metaData = tables.getTableMetaData();
            if (metaData.getColumns().length > 0)
            {
                checkTable(fileName, tables);
            }
        }
    }

    private void checkTable(final String fileName, final ITableIterator tables)
            throws DataSetException
    {
        final ITableMetaData metaData = tables.getTableMetaData();
        final String tableName = metaData.getTableName();
        final FirstFile firstFile = (FirstFile) firstFiles.get(tableName);
        if (firstFile == null)
        {
            firstFiles.add(tableName, new FirstFile(fileName, metaData));
        } else
        {
            warnOnUnusedColumns(firstFile, fileName, tables);
        }
    }

    private static void warnOnUnusedColumns(final FirstFile firstFile, final String fileName,
            final ITableIterator tables) throws DataSetException
    {
        final ITableMetaData metaData = tables.getTableMetaData();
        final Columns.ColumnDiff columnDiff =
                Columns.getColumnDiff(firstFile.metaData, metaData);
        final Column[] unusedColumns = columnDiff.getActual();
        // ask for the rows last, as a table of a custom loader may not support it
        if (unusedColumns.length > 0 && tables.getTable().getRowCount() > 0)
        {
            log.warn("dbUnit will not use the columns {} of the table {} in the file {}, as it"
                    + " takes the columns of a table from the first file that has any, {}. Give"
                    + " every file all the columns of the table.",
                    Columns.getColumnNamesAsString(unusedColumns), metaData.getTableName(),
                    fileName, firstFile.fileName);
        }
    }

    /** The first file that has columns for a table, and those columns. */
    private static class FirstFile
    {
        private final String fileName;
        private final ITableMetaData metaData;

        FirstFile(final String fileName, final ITableMetaData metaData)
        {
            this.fileName = fileName;
            this.metaData = metaData;
        }
    }
}
