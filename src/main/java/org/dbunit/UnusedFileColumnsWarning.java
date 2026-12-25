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

import java.util.ArrayList;
import java.util.List;

import org.dbunit.dataset.Column;
import org.dbunit.dataset.Columns;
import org.dbunit.dataset.DataSetException;
import org.dbunit.dataset.IDataSet;
import org.dbunit.dataset.ITableIterator;
import org.dbunit.dataset.ITableMetaData;
import org.dbunit.dataset.OrderedTableNameMap;

/**
 * Makes the warnings about the columns that dbUnit does not use because only a later data file has
 * them: a {@link org.dbunit.dataset.CompositeDataSet} takes the columns of a table from the first
 * dataset that has any column for it.
 *
 * <p>
 * This class is internal to dbUnit's test cases and Ant task; do not use it directly.
 *
 * @author Jeff Jensen
 * @since 3.7.0
 */
public class UnusedFileColumnsWarning
{
    private static final String FILE_MESSAGE = "dbUnit will not use the columns %1$s of the table"
            + " %2$s in the file %3$s, as it takes the columns of a table from the first file that"
            + " has any, %4$s. Give every file all the columns of the table.";

    private final OrderedTableNameMap firstFiles;
    private final String messageFormat;
    private final boolean isRowNeeded;

    /**
     * Creates a warning for the files of one combined dataset.
     *
     * @param caseSensitiveTableNames
     *            True when the combined dataset matches table names with regard to case.
     */
    public UnusedFileColumnsWarning(final boolean caseSensitiveTableNames)
    {
        this(caseSensitiveTableNames, FILE_MESSAGE, true);
    }

    /**
     * Creates a warning for the sources of one combined dataset that are not files, such as the
     * querysets of the Ant export.
     *
     * @param caseSensitiveTableNames
     *            True when the combined dataset matches table names with regard to case.
     * @param messageFormat
     *            The message, as {@link String#format(String, Object...)} takes it. Its arguments
     *            are the columns, the table, the source that has the columns, and the first source,
     *            in this order.
     * @param isRowNeeded
     *            True to warn only about a source that has a row, and so a value to lose. False when
     *            the caller uses only the columns, as for a DTD.
     */
    public UnusedFileColumnsWarning(final boolean caseSensitiveTableNames,
            final String messageFormat, final boolean isRowNeeded)
    {
        firstFiles = new OrderedTableNameMap(caseSensitiveTableNames);
        this.messageFormat = messageFormat;
        this.isRowNeeded = isRowNeeded;
    }

    /**
     * Makes a message for each table of the file that has a row, and a column which the first file
     * with columns for that table lacks. Without a row, the file has no value to lose; a caller that
     * uses only the columns gets the message for such a table too. Call it for each file, in the
     * order in which dbUnit combines them.
     *
     * @param fileName
     *            The name of the file, used in the message.
     * @param dataSet
     *            The dataset of the file.
     * @return The messages for the caller to log, or an empty list.
     * @throws DataSetException
     *             If the dataset cannot provide its tables, their columns, or their rows.
     */
    public List<String> check(final String fileName, final IDataSet dataSet)
            throws DataSetException
    {
        final List<String> messages = new ArrayList<>();
        final ITableIterator tables = dataSet.iterator();
        while (tables.next())
        {
            final ITableMetaData metaData = tables.getTableMetaData();
            if (metaData.getColumns().length > 0)
            {
                checkTable(fileName, tables, messages);
            }
        }
        return messages;
    }

    private void checkTable(final String fileName, final ITableIterator tables,
            final List<String> messages) throws DataSetException
    {
        final ITableMetaData metaData = tables.getTableMetaData();
        final String tableName = metaData.getTableName();
        final FirstFile firstFile = (FirstFile) firstFiles.get(tableName);
        if (firstFile == null)
        {
            firstFiles.add(tableName, new FirstFile(fileName, metaData));
        } else
        {
            checkColumns(firstFile, fileName, tables, messages);
        }
    }

    private void checkColumns(final FirstFile firstFile, final String fileName,
            final ITableIterator tables, final List<String> messages) throws DataSetException
    {
        final ITableMetaData metaData = tables.getTableMetaData();
        final Columns.ColumnDiff columnDiff =
                Columns.getColumnDiff(firstFile.metaData, metaData);
        final Column[] unusedColumns = columnDiff.getActual();
        // ask for the rows last, as a table of a custom loader may not support it
        if (unusedColumns.length > 0
                && (!isRowNeeded || tables.getTable().getRowCount() > 0))
        {
            final String columnNames = Columns.getColumnNamesAsString(unusedColumns);
            messages.add(String.format(messageFormat, columnNames, metaData.getTableName(),
                    fileName, firstFile.fileName));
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
