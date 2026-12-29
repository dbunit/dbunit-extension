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

package org.dbunit.dataset;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.dbunit.dataset.stream.IDataSetConsumer;
import org.dbunit.dataset.stream.IDataSetProducer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Hold copy of another dataset or a consumed provider content.
 *
 * @author Manuel Laflamme
 * @author Last changed by: $Author$
 * @version $Revision$ $Date$
 * @since 1.x (Apr 18, 2003)
 */
public class CachedDataSet extends AbstractDataSet implements IDataSetConsumer
{
    private static final Logger logger = LoggerFactory.getLogger(CachedDataSet.class);

    private static final int NOT_FOUND = -1;

    private DefaultTable _activeTable;

    /**
     * Default constructor.
     *
     * @throws DataSetException if initialization fails.
     */
    public CachedDataSet() throws DataSetException {
        super();
        initialize();
    }

    /**
     * Creates a copy of the specified dataset.
     *
     * @param dataSet the dataset to copy.
     * @throws DataSetException if copying the dataset fails.
     */
    public CachedDataSet(IDataSet dataSet) throws DataSetException
    {
        super(dataSet.isCaseSensitiveTableNames());
        initialize();

        final ITableIterator iterator = dataSet.iterator();
        while (iterator.next())
         {
            final ITable table = iterator.getTable();
            _orderedTableNameMap.add(table.getTableMetaData().getTableName(),
                    new CachedTable(table));
        }
    }

    /**
     * Creates a CachedDataSet that synchronously consume the specified producer.
     *
     * @param producer the producer to consume.
     * @throws DataSetException if consuming the producer fails.
     */
    public CachedDataSet(IDataSetProducer producer) throws DataSetException
    {
        this(producer, false);
    }

    /**
     * Creates a CachedDataSet that synchronously consume the specified producer.
     * @param producer the producer to consume.
     * @param caseSensitiveTableNames Whether or not case sensitive table names should be used
     * @throws DataSetException if consuming the producer fails.
     */
    public CachedDataSet(IDataSetProducer producer, boolean caseSensitiveTableNames) throws DataSetException
    {
        super(caseSensitiveTableNames);
        initialize();

        producer.setConsumer(this);
        producer.produce();
    }

    ////////////////////////////////////////////////////////////////////////////
    // AbstractDataSet class

    protected ITableIterator createIterator(boolean reversed)
            throws DataSetException
    {
        if(logger.isDebugEnabled())
            logger.debug("createIterator(reversed={}) - start", String.valueOf(reversed));

        ITable[] tables = (ITable[])_orderedTableNameMap.orderedValues().toArray(new ITable[0]);
        return new DefaultTableIterator(tables, reversed);
    }

    ////////////////////////////////////////////////////////////////////////
    // IDataSetConsumer interface

    public void startDataSet() throws DataSetException
    {
        logger.debug("startDataSet() - start");
        _orderedTableNameMap = super.createTableNameMap();
    }

    public void endDataSet() throws DataSetException
    {
        logger.debug("endDataSet() - start");
        logger.debug("endDataSet() - the final tableMap is: " + _orderedTableNameMap);
    }

    public void startTable(ITableMetaData metaData) throws DataSetException
    {
        logger.debug("startTable(metaData={}) - start", metaData);
        _activeTable = new DefaultTable(metaData);
    }

    public void endTable() throws DataSetException
    {
        logger.debug("endTable() - start");
        String tableName = _activeTable.getTableMetaData().getTableName();
        // Check whether the table appeared once before
        if(_orderedTableNameMap.containsTable(tableName))
        {
            DefaultTable existingTable = (DefaultTable)_orderedTableNameMap.get(tableName);
            // Add all newly collected columns and rows to the existing table
            DefaultTable mergedTable = mergeTables(existingTable, _activeTable);
            _orderedTableNameMap.update(tableName, mergedTable);
        }
        else
        {
            _orderedTableNameMap.add(tableName, _activeTable);
        }
        _activeTable = null;
    }

    public void row(Object[] values) throws DataSetException
    {
        logger.debug("row(values={}) - start", values);
        _activeTable.addRow(values);
    }

    /**
     * Adds the rows of a later part of a table to the table, and the columns that only the later part
     * has. A row has no value for a column that its part lacks.
     *
     * @return The given table, or a new one when the later part has a new column.
     */
    private static DefaultTable mergeTables(DefaultTable table, DefaultTable laterPart)
            throws DataSetException
    {
        ITableMetaData metaData = table.getTableMetaData();
        Column[] tableColumns = metaData.getColumns();
        Column[] mergedColumns =
                mergeColumns(tableColumns, laterPart.getTableMetaData().getColumns());

        DefaultTable mergedTable = table;
        if (mergedColumns.length > tableColumns.length)
        {
            mergedTable = new DefaultTable(new DefaultTableMetaData(metaData.getTableName(),
                    mergedColumns, metaData.getPrimaryKeys()));
            addRows(mergedTable, mergedColumns, table);
        }
        addRows(mergedTable, mergedColumns, laterPart);
        return mergedTable;
    }

    /**
     * Returns the columns of the table, and then those that only the later part has. When the part
     * names a column more often than the table, the result has it as often as the part, so that a
     * comparison can refuse the repeated column.
     */
    private static Column[] mergeColumns(Column[] tableColumns, Column[] partColumns)
    {
        List<Column> mergedColumns = new ArrayList<>(Arrays.asList(tableColumns));
        boolean[] usedTableColumns = new boolean[tableColumns.length];
        for (Column partColumn : partColumns)
        {
            int position = findUnusedColumn(tableColumns, partColumn, usedTableColumns);
            if (position == NOT_FOUND)
            {
                mergedColumns.add(partColumn);
            } else
            {
                usedTableColumns[position] = true;
            }
        }
        return mergedColumns.toArray(new Column[0]);
    }

    private static void addRows(DefaultTable target, Column[] targetColumns, DefaultTable source)
            throws DataSetException
    {
        int[] positions =
                findSourcePositions(targetColumns, source.getTableMetaData().getColumns());
        int rowCount = source.getRowCount();
        for (int row = 0; row < rowCount; row++)
        {
            Object[] sourceValues = source.getRowValues(row);
            Object[] targetValues = new Object[positions.length];
            for (int i = 0; i < positions.length; i++)
            {
                targetValues[i] = positions[i] == NOT_FOUND ? ITable.NO_VALUE
                        : sourceValues[positions[i]];
            }
            target.addRow(targetValues);
        }
    }

    /**
     * Finds the source column for each target column. When the target repeats a column more often than
     * the source, the last source column with the name serves the rest: a table gives the value of the
     * last column with a name, so the value stays readable.
     */
    private static int[] findSourcePositions(Column[] targetColumns, Column[] sourceColumns)
    {
        int[] positions = new int[targetColumns.length];
        boolean[] usedSourceColumns = new boolean[sourceColumns.length];
        for (int i = 0; i < targetColumns.length; i++)
        {
            int position = findUnusedColumn(sourceColumns, targetColumns[i], usedSourceColumns);
            if (position == NOT_FOUND)
            {
                position = findLastColumn(sourceColumns, targetColumns[i]);
            } else
            {
                usedSourceColumns[position] = true;
            }
            positions[i] = position;
        }
        return positions;
    }

    private static int findUnusedColumn(Column[] columns, Column column, boolean[] usedColumns)
    {
        for (int i = 0; i < columns.length; i++)
        {
            if (!usedColumns[i] && hasSameName(columns[i], column))
            {
                return i;
            }
        }
        return NOT_FOUND;
    }

    private static int findLastColumn(Column[] columns, Column column)
    {
        for (int i = columns.length - 1; i >= 0; i--)
        {
            if (hasSameName(columns[i], column))
            {
                return i;
            }
        }
        return NOT_FOUND;
    }

    private static boolean hasSameName(Column column, Column otherColumn)
    {
        return column.getColumnName().equalsIgnoreCase(otherColumn.getColumnName());
    }
}
