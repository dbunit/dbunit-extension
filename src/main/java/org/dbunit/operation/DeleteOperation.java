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

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.SQLTimeoutException;
import java.util.Arrays;
import java.util.BitSet;
import java.util.List;

import org.dbunit.DatabaseUnitException;
import org.dbunit.database.IDatabaseConnection;
import org.dbunit.dataset.Column;
import org.dbunit.dataset.DataSetException;
import org.dbunit.dataset.IDataSet;
import org.dbunit.dataset.ITable;
import org.dbunit.dataset.ITableIterator;
import org.dbunit.dataset.ITableMetaData;
import org.dbunit.dataset.NoPrimaryKeyException;

/**
 * Deletes only the dataset contents from the database. This operation does not
 * delete the entire table contents but only data that are present in the
 * dataset. This operation finds each row by its primary key, and fails for a
 * row without one.
 * <p>
 * A row that this operation cannot delete, such as one without a primary key,
 * one that a foreign key refers to, or one that a trigger protects, does not
 * keep it from the other rows: it tries each other row once, deletes those that
 * it can, and then fails. So one faulty row does not leave the data of the whole
 * dataset behind for the next test. After any other failure in a table, such as
 * a lock timeout, it goes on with the next table, so each locked table waits for
 * a timeout of its own. It stops when the connection is closed or the driver
 * reports that the transaction is aborted. It throws the first failure. The
 * first failure of each later table, and one that ends a table early, are its
 * suppressed exceptions. This operation logs each further row that it cannot
 * delete, at the debug level, and at the error level when its key does not fit
 * the column or is empty.
 * <p>
 * This operation knows by the SQL state that the database refused only one row.
 * A trigger on SQL Server or DB2, one that raises an unusual SQL state, or any
 * refusal by a driver that reports no SQL state can end the table, as a lock
 * timeout does.
 * <p>
 * A {@link TransactionOperation} rolls back all deletes of this operation when
 * it fails.
 *
 * @author Manuel Laflamme
 * @version $Revision$
 * @since Feb 19, 2002
 */
public class DeleteOperation extends AbstractBatchOperation
{

    /**
     * Logger for this class
     */
    private static final Logger logger = LoggerFactory.getLogger(DeleteOperation.class);

    /**
     * The classes of the SQL states for a refusal of one row: a value that the column does not take
     * (22), a constraint such as a foreign key (23), and a trigger (45, P0 on PostgreSQL, and 72 on
     * Oracle).
     */
    private static final List<String> ONE_ROW_CLASSES = Arrays.asList("22", "23", "45", "P0", "72");

    /**
     * The SQL state for an aborted transaction, which takes no more statements. The other states of
     * its class do not mean that, such as the one for a read-only transaction (25006).
     */
    private static final List<String> ABORTED_STATES = Arrays.asList("25P02");

    /** The class of the SQL states for a lost connection, also for one that a trigger opens. */
    private static final List<String> CONNECTION_CLASSES = Arrays.asList("08");

    /** How long to wait for the answer of a connection that may be lost. */
    private static final int VALIDATION_SECONDS = 5;

    DeleteOperation()
    {
        _reverseRowOrder = true;
    }

    @Override
    public void execute(final IDatabaseConnection connection, final IDataSet dataSet)
            throws DatabaseUnitException, SQLException
    {
        logger.debug("execute(connection={}, dataSet={}) - start", connection, dataSet);

        final Failures failures = new Failures();
        try
        {
            final ITableIterator iterator = iterator(dataSet);
            boolean canGoOn = true;
            while (canGoOn && iterator.next())
            {
                canGoOn = deleteTable(connection, iterator, failures);
            }
        } catch (final DatabaseUnitException | RuntimeException e)
        {
            failures.add(e);
        }
        failures.throwFirst();
    }

    /**
     * Deletes the rows of the current table, and returns whether a later table can still work. A
     * table that the dataset cannot give, such as one whose query fails, does not stop the others.
     */
    private boolean deleteTable(final IDatabaseConnection connection,
            final ITableIterator iterator, final Failures failures)
    {
        boolean canGoOn = true;
        try
        {
            final ITable table = iterator.getTable();
            if (!isEmpty(table))
            {
                final ITableMetaData metaData =
                        getOperationMetaData(connection, table.getTableMetaData());
                deleteRows(connection, table, metaData, failures);
            }
        } catch (final DatabaseUnitException | SQLException | RuntimeException e)
        {
            failures.add(e);
            canGoOn = !isUnusable(connection, e);
        }
        return canGoOn;
    }

    /**
     * Asks the connection. The SQL state alone does not tell, as not every driver reports a closed
     * connection by it, and a trigger can report it for a connection of its own. The driver of
     * MySQL does not count a lost connection as closed. With autocommit, no aborted transaction
     * outlives its statement.
     */
    private static boolean isUnusable(final IDatabaseConnection connection,
            final Exception failure)
    {
        try
        {
            final Connection jdbcConnection = connection.getConnection();
            final boolean isClosed = jdbcConnection.isClosed();
            final boolean isAborted = hasSqlStateOf(ABORTED_STATES, failure)
                    && !jdbcConnection.getAutoCommit();
            final boolean isReportedAsLost = hasSqlStateOf(CONNECTION_CLASSES, failure);
            return isClosed || isAborted || (isReportedAsLost && !isValid(jdbcConnection));
        } catch (final SQLException e)
        {
            logger.debug("isUnusable: could not ask the connection", e);
            return true;
        }
    }

    /**
     * A driver without this method throws an error or an exception, so only its
     * {@link Connection#isClosed()} counts.
     */
    private static boolean isValid(final Connection jdbcConnection)
    {
        try
        {
            return jdbcConnection.isValid(VALIDATION_SECONDS);
        } catch (final SQLException | AbstractMethodError e)
        {
            logger.debug("isValid: the driver cannot validate the connection", e);
            return true;
        }
    }

    private void deleteRows(final IDatabaseConnection connection, final ITable table,
            final ITableMetaData metaData, final Failures failures)
            throws DatabaseUnitException, SQLException
    {
        final int lastRow = table.getRowCount() - 1;
        try
        {
            executeRows(connection, table, metaData, lastRow, END_OF_TABLE);
        } catch (final DatabaseUnitException | RuntimeException e)
        {
            if (!isFailureOfOneRow(e))
            {
                throw e;
            }
            failures.add(e);
            deleteRowByRow(connection, table, metaData, lastRow);
        }
    }

    /**
     * Deletes each row with a statement of its own, so that a row that fails does not stop the
     * others. A row that is already gone changes nothing.
     */
    private void deleteRowByRow(final IDatabaseConnection connection, final ITable table,
            final ITableMetaData metaData, final int lastRow)
            throws DatabaseUnitException, SQLException
    {
        for (int row = lastRow; row >= 0; row--)
        {
            try
            {
                executeRows(connection, table, metaData, row, row - 1);
            } catch (final DatabaseUnitException | RuntimeException e)
            {
                if (!isFailureOfOneRow(e))
                {
                    throw e;
                }
                logger.debug("deleteRowByRow: could not delete row={}", row, e);
            }
        }
    }

    /**
     * Returns whether the other rows of the table can still work. After a failure of the
     * connection, a lock, or the transaction, each of them would only fail or wait again.
     */
    private static boolean isFailureOfOneRow(final Exception failure)
    {
        final Throwable cause = failure.getCause();
        final boolean isOfTheDatabase = cause instanceof SQLException;
        final boolean isTimeout = isOfTheDatabase && hasTimeout((SQLException) cause);
        final boolean isRefusalOfOneRow = !isTimeout && !hasSqlStateOf(ABORTED_STATES, cause)
                && !hasSqlStateOf(CONNECTION_CLASSES, cause)
                && hasSqlStateOf(ONE_ROW_CLASSES, cause);
        return !isOfTheDatabase || isRefusalOfOneRow;
    }

    /** Looks at the causes and next exceptions, too, as Oracle wraps the timeout of a batch. */
    private static boolean hasTimeout(final SQLException failure)
    {
        boolean isFound = false;
        for (final Throwable link : failure)
        {
            isFound = isFound || link instanceof SQLTimeoutException;
        }
        return isFound;
    }

    /**
     * Looks at the first failure of the database, with its causes and next exceptions, as a batch
     * can have an SQL state of its own.
     */
    private static boolean hasSqlStateOf(final List<String> classes, final Throwable failure)
    {
        Throwable cause = failure;
        while (cause != null && !(cause instanceof SQLException))
        {
            cause = cause.getCause();
        }

        boolean isFound = false;
        if (cause != null)
        {
            for (final Throwable link : (SQLException) cause)
            {
                isFound = isFound || isSqlStateOf(classes, link);
            }
        }
        return isFound;
    }

    private static boolean isSqlStateOf(final List<String> classes, final Throwable link)
    {
        final String sqlState =
                link instanceof SQLException ? ((SQLException) link).getSQLState() : null;
        return sqlState != null && classes.stream().anyMatch(sqlState::startsWith);
    }

    ////////////////////////////////////////////////////////////////////////////
    // AbstractBatchOperation class

    protected ITableIterator iterator(IDataSet dataSet) throws DatabaseUnitException
    {
        logger.debug("iterator(dataSet={}) - start", dataSet);
        return dataSet.reverseIterator();
    }

    @Override
    boolean isFindingRowsByPrimaryKey()
    {
        return true;
    }

    @Override
    String getAdviceForRowWithoutKey()
    {
        return "Give the row its key, or remove the row from the dataset. If the table has no"
                + " other rows to keep, DELETE_ALL removes this row, too.";
    }

    public OperationData getOperationData(ITableMetaData metaData, BitSet ignoreMapping, IDatabaseConnection connection) throws DataSetException
    {
    	if (logger.isDebugEnabled())
    	{
    		logger.debug("getOperationData(metaData={}, ignoreMapping={}, connection={}) - start",
    				metaData, ignoreMapping, connection);
    	}

        // cannot construct where clause if no primary key
        Column[] primaryKeys = metaData.getPrimaryKeys();
        if (primaryKeys.length == 0)
        {
            throw new NoPrimaryKeyException(metaData.getTableName());
        }

        // delete from
        final StringBuilder sqlBuffer = new StringBuilder(128);
        sqlBuffer.append("delete from ");
        sqlBuffer.append(getQualifiedName(connection.getSchema(),
                metaData.getTableName(), connection));

        // where
        sqlBuffer.append(" where ");
        for (int i = 0; i < primaryKeys.length; i++)
        {
            // escape column name
            String columnName = getQualifiedName(null,
                    primaryKeys[i].getColumnName(), connection);
            sqlBuffer.append(columnName);

            sqlBuffer.append(" = ?");
            if (i + 1 < primaryKeys.length)
            {
                sqlBuffer.append(" and ");
            }
        }

        return new OperationData(sqlBuffer.toString(), primaryKeys);
    }

    /** Keeps the first failure, with each later one as suppressed in it. */
    private static class Failures
    {
        private Exception first;

        void add(final Exception failure)
        {
            if (first == null)
            {
                first = failure;
            } else if (first != failure)
            {
                first.addSuppressed(failure);
            }
        }

        void throwFirst() throws DatabaseUnitException, SQLException
        {
            if (first instanceof DatabaseUnitException)
            {
                throw (DatabaseUnitException) first;
            }
            if (first instanceof SQLException)
            {
                throw (SQLException) first;
            }
            if (first != null)
            {
                throw (RuntimeException) first;
            }
        }
    }
}
