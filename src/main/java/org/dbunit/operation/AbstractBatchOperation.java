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

package org.dbunit.operation;

import java.sql.SQLException;
import java.util.BitSet;

import org.dbunit.DatabaseUnitException;
import org.dbunit.database.DatabaseConfig;
import org.dbunit.database.IDatabaseConnection;
import org.dbunit.database.statement.IPreparedBatchStatement;
import org.dbunit.database.statement.IStatementFactory;
import org.dbunit.dataset.Column;
import org.dbunit.dataset.DataSetException;
import org.dbunit.dataset.IDataSet;
import org.dbunit.dataset.ITable;
import org.dbunit.dataset.ITableIterator;
import org.dbunit.dataset.ITableMetaData;
import org.dbunit.dataset.NoSuchColumnException;
import org.dbunit.dataset.RowOutOfBoundsException;
import org.dbunit.dataset.datatype.DataType;
import org.dbunit.dataset.datatype.TypeCastException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Base implementation for database operation that are executed in batch.
 *
 * @author Manuel Laflamme
 * @version $Revision$
 * @since Feb 19, 2002
 */
public abstract class AbstractBatchOperation extends AbstractOperation
{
    /**
     * Logger for this class
     */
    private static final Logger logger =
            LoggerFactory.getLogger(AbstractBatchOperation.class);

    private static final BitSet EMPTY_BITSET = new BitSet();

    /** The end of a table for both row orders, as no table has this row. */
    static final int END_OF_TABLE = -1;

    /**
     * Whether the tables of the dataset are processed in reverse order, as
     * needed by operations (for example deletes) that must respect
     * foreign-key dependency order in the opposite direction of inserts.
     */
    protected boolean _reverseRowOrder = false;

    /**
     * Default constructor.
     */
    protected AbstractBatchOperation()
    {
    }

    static boolean isEmpty(ITable table) throws DataSetException
    {
        logger.debug("isEmpty(table={}) - start", table);

        Column[] columns = table.getTableMetaData().getColumns();

        // No columns = empty
        if (columns.length == 0)
        {
            return true;
        }

        // Try to fetch first table value
        try
        {
            table.getValue(0, columns[0].getColumnName());
            return false;
        } catch (RowOutOfBoundsException e)
        {
            // Not able to access first row thus empty
            return true;
        }
    }

    /**
     * Returns list of tables this operation is applied to. This method allow
     * subclass to do filtering.
     *
     * @param dataSet the dataset whose tables are to be iterated.
     * @return an iterator over the tables this operation applies to.
     * @throws DatabaseUnitException if the iterator cannot be created.
     */
    protected ITableIterator iterator(IDataSet dataSet)
            throws DatabaseUnitException
    {
        return dataSet.iterator();
    }

    /**
     * Returns mapping of columns to ignore by this operation. Each bit set
     * represent a column to ignore.
     */
    BitSet getIgnoreMapping(ITable table, int row) throws DataSetException
    {
        return EMPTY_BITSET;
    }

    /**
     * Returns false if the specified table row have a different ignore mapping
     * than the specified mapping.
     */
    boolean equalsIgnoreMapping(BitSet ignoreMapping, ITable table, int row)
            throws DataSetException
    {
        return true;
    }

    /**
     * Returns whether this operation finds each row by its primary key, so that
     * it must refuse a row whose key is null: SQL finds no row by a null.
     */
    boolean isFindingRowsByPrimaryKey()
    {
        return false;
    }

    /** Returns what the user can do about a row without a key, for the message. */
    String getAdviceForRowWithoutKey()
    {
        return "Give the row its key, or remove the row from the dataset.";
    }

    /**
     * Looks at how many rows the database changed for the rows of one statement.
     *
     * @param tableName The table of the rows.
     * @param rowCount The number of rows that the dataset has for the statement.
     * @param changedRowCount The number of rows that the database changed, which is negative when
     *            the driver does not report it.
     */
    void handleChangedRowCount(final String tableName, final int rowCount,
            final int changedRowCount)
    {
        // only some operations expect the database to change a row for each row
    }

    abstract OperationData getOperationData(ITableMetaData metaData,
            BitSet ignoreMapping, IDatabaseConnection connection)
            throws DataSetException;

    ////////////////////////////////////////////////////////////////////////////
    // DatabaseOperation class

    @Override
    public void execute(IDatabaseConnection connection, IDataSet dataSet)
            throws DatabaseUnitException, SQLException
    {
        logger.debug("execute(connection={}, dataSet={}) - start", connection,
                dataSet);

        // for each table
        ITableIterator iterator = iterator(dataSet);
        while (iterator.next())
        {
            ITable table = iterator.getTable();

            // Do not process empty table
            if (isEmpty(table))
            {
                continue;
            }

            ITableMetaData metaData =
                    getOperationMetaData(connection, table.getTableMetaData());
            int firstRow = _reverseRowOrder ? table.getRowCount() - 1 : 0;
            executeRows(connection, table, metaData, firstRow, END_OF_TABLE);
        }
    }

    /**
     * Executes this operation on some rows of one table, in the row order of the operation.
     *
     * @param firstRow The first row.
     * @param endRow The row after the last one, or {@link #END_OF_TABLE} for all other rows.
     */
    void executeRows(final IDatabaseConnection connection, final ITable table,
            final ITableMetaData metaData, final int firstRow, final int endRow)
            throws DatabaseUnitException, SQLException
    {
        String tableName = table.getTableMetaData().getTableName();
        logger.trace("execute: processing table='{}'", tableName);

        DatabaseConfig databaseConfig = connection.getConfig();
        IStatementFactory factory = (IStatementFactory) databaseConfig
                .getProperty(DatabaseConfig.PROPERTY_STATEMENT_FACTORY);
        boolean allowEmptyFields =
                databaseConfig.getFeature(DatabaseConfig.FEATURE_ALLOW_EMPTY_FIELDS);

        BitSet ignoreMapping = null;
        OperationData operationData = null;
        IPreparedBatchStatement statement = null;
        int rowCount = 0;

        try
        {
            // For each row
            int increment = _reverseRowOrder ? -1 : 1;

            try
            {
                for (int row = firstRow; row != endRow; row = row + increment)
                {
                    // If current row have a different ignore value mapping
                    // than
                    // previous one, we generate a new statement
                    if (ignoreMapping == null
                            || !equalsIgnoreMapping(ignoreMapping, table,
                                    row))
                    {
                        // Execute and close previous statement
                        if (statement != null)
                        {
                            executeBatch(statement, tableName, rowCount);
                            statement.close();
                            rowCount = 0;
                        }

                        ignoreMapping = getIgnoreMapping(table, row);
                        operationData = getOperationData(metaData,
                                ignoreMapping, connection);
                        statement = factory.createPreparedBatchStatement(
                                operationData.getSql(), connection);
                    }

                    if (isFindingRowsByPrimaryKey())
                    {
                        checkRowHasKey(metaData, table, row, getAdviceForRowWithoutKey());
                    }

                    // for each column
                    Column[] columns = operationData.getColumns();
                    for (int j = 0; j < columns.length; j++)
                    {
                        // Bind value only if not in ignore mapping
                        if (!ignoreMapping.get(j))
                        {
                            Column column = columns[j];
                            String columnName = column.getColumnName();
                            try
                            {
                                DataType dataType = column.getDataType();
                                Object value =
                                        table.getValue(row, columnName);

                                if ("".equals(value) && !allowEmptyFields)
                                {
                                    handleColumnHasNoValue(tableName,
                                            columnName);
                                }

                                statement.addValue(value, dataType);
                            } catch (TypeCastException e)
                            {
                                final String msg =
                                        makeCastErrorMessage(tableName, columnName, row, e);
                                logger.error("execute: {}", msg);
                                throw new TypeCastException(msg, e);
                            }
                        }
                    }
                    statement.addBatch();
                    rowCount++;
                }
            } catch (RowOutOfBoundsException e)
            {
                // This exception occurs when records are exhausted
                // and we reach the end of the table. Ignore this error

                // end of table
            }

            executeBatch(statement, tableName, rowCount);
        } catch (SQLException e)
        {
            final String msg =
                    "Exception processing table name='" + tableName + "'";
            throw new DatabaseUnitException(msg, e);
        } finally
        {
            if (statement != null)
            {
                statement.close();
            }
        }
    }

    private void executeBatch(final IPreparedBatchStatement statement, final String tableName,
            final int rowCount) throws SQLException
    {
        final int changedRowCount = statement.executeBatch();
        statement.clearBatch();
        handleChangedRowCount(tableName, rowCount, changedRowCount);
    }

    /**
     * Fails for a row whose key is null in the database, as SQL finds no row by it.
     *
     * @throws NoSuchColumnException If the table of the row has no column for the key.
     */
    static void checkRowHasKey(final ITableMetaData metaData, final ITable table, final int row,
            final String advice) throws DataSetException
    {
        final String tableName = table.getTableMetaData().getTableName();
        for (final Column key : metaData.getPrimaryKeys())
        {
            final String columnName = key.getColumnName();
            final String found;
            try
            {
                final Object value = table.getValue(row, columnName);
                found = describeNullKey(value, key.getDataType());
            } catch (final NoSuchColumnException e)
            {
                throw new NoSuchColumnException(
                        makeMissingKeyMessage(tableName, columnName, row, "no column", advice), e);
            } catch (final TypeCastException e)
            {
                throw new TypeCastException(
                        makeCastErrorMessage(tableName, columnName, row, e), e);
            }
            if (found != null)
            {
                throw new DataSetException(
                        makeMissingKeyMessage(tableName, columnName, row, found, advice));
            }
        }
    }

    private static String makeMissingKeyMessage(final String tableName, final String columnName,
            final int row, final String found, final String advice)
    {
        return "Could not find the row in the database, as the dataset has " + found
                + " for its primary key (table=" + tableName + ", row=" + row + ", col="
                + columnName + "). " + advice;
    }

    /** Returns what the dataset has for a key that is null in the database, or null for a key. */
    private static String describeNullKey(final Object value, final DataType dataType)
            throws TypeCastException
    {
        final String found;
        if (value == ITable.NO_VALUE)
        {
            found = "no value";
        } else if (value == null)
        {
            found = "null";
        } else if (value instanceof String && ((String) value).trim().isEmpty()
                && dataType.typeCast(value) == null)
        {
            found = "a blank text";
        } else
        {
            found = null;
        }
        return found;
    }

    /**
     * Reports that a column required to have a value was empty, respecting
     * the {@code DatabaseConfig.FEATURE_ALLOW_EMPTY_FIELDS} setting.
     *
     * @param tableName the name of the table containing the column.
     * @param columnName the name of the column that had no value.
     */
    protected void handleColumnHasNoValue(String tableName, String columnName)
    {
        final String tableColumnName = tableName + "." + columnName;
        final String msg = "table.column=" + tableColumnName
                + " value is empty but must contain a value"
                + " (to disable this feature check,"
                + " set DatabaseConfig.FEATURE_ALLOW_EMPTY_FIELDS to true)";
        logger.error("execute: {}", msg);

        throw new IllegalArgumentException(msg);
    }

    @Override
    public String toString()
    {
        final StringBuilder sb = new StringBuilder();
        sb.append(getClass().getName()).append("[");
        sb.append("_reverseRowOrder=").append(this._reverseRowOrder);
        sb.append(", super=").append(super.toString());
        sb.append("]");
        return sb.toString();
    }
}
