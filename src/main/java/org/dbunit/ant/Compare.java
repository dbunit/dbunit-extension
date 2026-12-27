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
package org.dbunit.ant;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.dbunit.Assertion;
import org.dbunit.DatabaseUnitException;
import org.dbunit.database.IDatabaseConnection;
import org.dbunit.dataset.Column;
import org.dbunit.dataset.Columns;
import org.dbunit.dataset.DataSetException;
import org.dbunit.dataset.IDataSet;
import org.dbunit.dataset.ITable;
import org.dbunit.dataset.NoSuchTableException;
import org.dbunit.dataset.SortedTable;
import org.dbunit.dataset.ITableMetaData;
import org.dbunit.dataset.UncountedTableReader;
import org.dbunit.dataset.filter.DefaultColumnFilter;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * The <code>Compare</code> class is the step that compare the content of the
 * database against the specified dataset.
 *
 * @author Manuel Laflamme
 * @version $Revision$
 * @since Apr 3, 2004
 * @see DbUnitTaskStep
 */
public class Compare extends AbstractStep
{

    /**
     * Logger for this class
     */
    private static final Logger logger = LoggerFactory.getLogger(Compare.class);

    private static final String DEFAULT_FORMAT = FORMAT_FLAT;

    private String _format;
    private File _src;
    private List _tables = new ArrayList();
    private boolean _sort = false;

    /**
     * Returns the source file containing the expected dataset.
     * @return the source file containing the expected dataset.
     */
    public File getSrc()
    {
        return _src;
    }

    /**
     * Sets the source file containing the expected dataset.
     * @param src the source file containing the expected dataset.
     */
    public void setSrc(File src)
    {
        logger.debug("setSrc(src={}) - start", src);

        _src = src;
    }

    /**
     * Sets whether the step sorts the compared tables before the comparison. It sorts both by the
     * columns of the expected table, in its order, with the data types of the database.
     * @param sort <code>true</code> to sort the compared tables before the comparison.
     */
    public void setSort(boolean sort)
    {
        logger.debug("setSort(sort={}) - start", String.valueOf(sort));

        _sort = sort;
    }

    /**
     * Returns the format of the source file.
     * @return the format of the source file.
     */
    public String getFormat()
    {
        return _format != null ? _format : DEFAULT_FORMAT;
    }

    /**
     * Sets the format of the source file.
     * @param format the format of the source file.
     */
    public void setFormat(String format)
    {
        logger.debug("setFormat(format={}) - start", format);

        // Check if the given format is accepted
        checkDataFormat(format);
        // If we get here the given format is a valid data format
        _format = format;
    }

    /**
     * Returns the tables and queries to compare.
     * @return the tables and queries to compare.
     */
    public List getTables()
    {
        return _tables;
    }

    /**
     * Adds a table to compare.
     * @param table the table to compare.
     */
    public void addTable(Table table)
    {
        logger.debug("addTable(table={}) - start", table);

        _tables.add(table);
    }

    /**
     * Adds a query to compare.
     * @param query the query to compare.
     */
    public void addQuery(Query query)
    {
        logger.debug("addQuery(query={}) - start", query);

        _tables.add(query);
    }

    public void execute(IDatabaseConnection connection) throws DatabaseUnitException
    {
        logger.debug("execute(connection={}) - start", connection);

        IDataSet expectedDataset = getSrcDataSet(_src, getFormat(), false);
        IDataSet actualDataset = getDatabaseDataSet(connection, _tables);

        String[] tableNames = null;
        if (_tables.size() == 0)
        {
            // No tables specified, assume must compare all tables from
            // expected dataset
            tableNames = expectedDataset.getTableNames();
        }
        else
        {
            tableNames = actualDataset.getTableNames();
        }

        for (int i = 0; i < tableNames.length; i++)
        {
            String tableName = tableNames[i];
            ITable expectedTable;
			try {
				expectedTable = expectedDataset.getTable(tableName);
			} catch (NoSuchTableException e) {
				throw new DatabaseUnitException("Did not find table in source file '" + 
						_src + "' using format '" + getFormat() + "'", e);
			}
            ITableMetaData expectedMetaData = expectedTable.getTableMetaData();
            if (canHaveValues(expectedTable))
            {
                failOnUnusedValues(tableName, expectedMetaData.getTableName());
            }

            ITable actualTable;
			try {
				actualTable = actualDataset.getTable(tableName);
			} catch (NoSuchTableException e) {
				throw new DatabaseUnitException("Did not find table in actual dataset '" + 
						actualDataset + "' via db connection '" + connection + "'", e);
			}
            // Only compare columns present in expected table. Extra columns
            // are filtered out from actual database table.
            actualTable = DefaultColumnFilter.includedColumnsTable(
                    actualTable, expectedMetaData.getColumns());

            if (_sort)
            {
                Column[] sortColumns =
                        findSortColumns(expectedMetaData, actualTable.getTableMetaData());
                if (isReadingValues(expectedTable, sortColumns))
                {
                    expectedTable = sortByValue(expectedTable, sortColumns);
                    actualTable = sortActualTable(actualTable, sortColumns,
                            expectedTable.getRowCount());
                }
            }
            Assertion.assertEquals(expectedTable, actualTable);
        }
    }

    /**
     * Returns false when the comparison ends before it reads a value, as the source has no row, or
     * as the tables have different columns. It then needs no sort, which keeps rows in memory.
     */
    private static boolean isReadingValues(ITable expectedTable, Column[] sortColumns)
            throws DataSetException
    {
        int columnCount = expectedTable.getTableMetaData().getColumns().length;
        return expectedTable.getRowCount() > 0 && columnCount > 0
                && sortColumns.length == columnCount;
    }

    /**
     * Sorts the database table. Of a table that does not know its row count, such as a forward-only
     * one, it keeps no more rows in memory than the source has, as another row count ends the
     * comparison.
     */
    private static ITable sortActualTable(ITable actualTable, Column[] sortColumns,
            int expectedRowCount) throws DataSetException
    {
        if (UncountedTableReader.isRowCountKnown(actualTable))
        {
            return sortByValue(actualTable, sortColumns);
        }

        UncountedTableReader reader = new UncountedTableReader(actualTable);
        ITable rows = reader.readRows(actualTable.getTableMetaData().getColumns(), expectedRowCount);
        boolean isComplete = rows.getRowCount() <= expectedRowCount;
        return isComplete ? sortByValue(rows, sortColumns) : rows;
    }

    /**
     * Returns the columns of the actual table in the order of the expected table. Leaves out a
     * column that the actual table lacks, so that the comparison reports it, and not the sort. Of a
     * column that the actual table has twice, it takes the last one, as a table gives the value of
     * that one.
     */
    private static Column[] findSortColumns(ITableMetaData expectedMetaData,
            ITableMetaData actualMetaData) throws DataSetException
    {
        Column[] actualColumns = actualMetaData.getColumns();
        List<Column> sortColumns = new ArrayList<>();
        for (Column expectedColumn : expectedMetaData.getColumns())
        {
            String columnName = expectedColumn.getColumnName();
            boolean isInActualTable = Columns.getColumn(columnName, actualColumns) != null;
            if (isInActualTable)
            {
                int columnIndex = actualMetaData.getColumnIndex(columnName);
                sortColumns.add(actualColumns[columnIndex]);
            }
        }
        return sortColumns.toArray(new Column[0]);
    }

    /** Sorts by the data types of the columns, as the two tables can write a value differently. */
    private static ITable sortByValue(ITable table, Column[] sortColumns) throws DataSetException
    {
        SortedTable sortedTable = new SortedTable(table, sortColumns, true);
        sortedTable.setUseComparable(true);
        return sortedTable;
    }

    /** Fails, as a comparison without the values that dbUnit does not use could pass wrongly. */
    private void failOnUnusedValues(String tableName, String expectedTableName)
            throws DatabaseUnitException
    {
        String warning = getSourceWarnings().get(expectedTableName);
        if (warning != null)
        {
            throw new DatabaseUnitException("Could not compare the table " + tableName + ": "
                    + warning);
        }
    }

    /**
     * Returns false when the source has columns but no row, as dbUnit then compares only the row
     * counts. A sheet whose first column has no name gives a table without columns and rows, although
     * the sheet can have values.
     */
    private static boolean canHaveValues(ITable expectedTable) throws DatabaseUnitException
    {
        int columnCount = expectedTable.getTableMetaData().getColumns().length;
        return columnCount == 0 || expectedTable.getRowCount() > 0;
    }

    public String getLogMessage()
    {
        return "Executing compare: "
                + "\n          from file: " + ((_src == null) ? null : _src.getAbsolutePath())
                + "\n          with format: " + _format;
    }

    public String toString()
    {
        StringBuilder result = new StringBuilder();
        result.append("Compare: ");
        result.append(" src=");
        result.append((_src == null ? "null" : _src.getAbsolutePath()));
        result.append(", format= ");
        result.append(_format);
        result.append(", tables= ");
        result.append(_tables);

        return result.toString();
    }
}

