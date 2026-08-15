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
package org.dbunit.database.rowcount;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.dbunit.DatabaseUnitException;
import org.dbunit.database.AbstractDatabaseConnection;
import org.dbunit.database.DatabaseConfig;
import org.dbunit.database.DatabaseDataSet;
import org.dbunit.database.IDatabaseConnection;
import org.dbunit.database.IMetadataHandler;
import org.dbunit.dataset.DataSetException;
import org.dbunit.dataset.IDataSet;
import org.dbunit.dataset.filter.ExcludeTableFilter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Compares a database's table row counts before and after a test, to catch a table the test
 * left dirty - either one it should have cleaned up and did not, or a reference table it wrongly
 * cleaned. Writes no data of its own and ends no transaction: on an autocommit-off connection
 * its reads join whatever transaction the connection's owner has open, and the owner ends it.
 * <p>
 * Every method is a no-op, and never queries the connection, when
 * {@link RowCountCheckConfiguration#isEnabled()} is {@code false} - the check costs nothing
 * when a caller has not opted in.
 * <p>
 * It counts the tables its connection lists. A dbUnit connection, an
 * {@link AbstractDatabaseConnection}, keeps the dataset of its first listing for its lifetime, so
 * the check lists the tables of such a connection anew for each snapshot, through the metadata of
 * its JDBC connection. The check therefore counts a table the test creates or drops as empty in
 * the snapshot it is missing from, and lists a connection that narrows its dataset by overriding
 * {@link IDatabaseConnection#createDataSet()} in full, which leaves such tables to the exclude
 * patterns. It lists any other implementation of {@link IDatabaseConnection} through its own
 * {@code createDataSet()}, except one that the check counts through the schema it works in, as
 * the next sentence describes. A connection that names no schema is counted through the schema it
 * works in, as its metadata handler reports it with
 * {@link IMetadataHandler#getCurrentSchema(Connection)}: by default the current schema of its
 * JDBC connection, and with {@code MySqlMetadataHandler} the database a MySQL or MariaDB
 * connection works in. The check then does not meet the system schemas of a database such as
 * H2, or the tables of other schemas or databases, even those the connection reaches by their
 * unqualified names through a schema search path, such as PostgreSQL's {@code search_path}.
 * {@link #capture(IDatabaseConnection)} fails when that schema holds no table, as the check would
 * then check nothing. When the handler reports none, the connection is counted as it is.
 * <p>
 * It counts each table by its name as the connection lists it, unquoted unless the
 * {@code escapePattern} property of the connection is set. A table whose name needs quoting, such
 * as Flyway's {@code flyway_schema_history} on H2, cannot be counted that way, and the failure
 * names the exclusion and the property as the ways out. The failure also carries the message of
 * the counter's failure, which names the table when the {@link RowCounter} does: the default
 * {@link QueryPerTableRowCounter} always does.
 *
 * @author dbunit
 * @since 3.6.0
 */
public class RowCountCheck
{
    private static final Logger log = LoggerFactory.getLogger(RowCountCheck.class);

    private static final String COUNT_FAILED_MESSAGE = "The row count check failed";

    private static final String COUNT_FAILED_WITHOUT_REASON =
            "The row count check could not count the rows of a table it listed";

    private static final String COUNT_FAILED_ADVICE = "If the name of a table needs quoting, such"
            + " as Flyway's flyway_schema_history on H2, whose name the database stores in a case"
            + " it does not fold unquoted names to, it cannot be counted by its unquoted name:"
            + " exclude it from the check, or set the escapePattern property, which quotes every"
            + " table and column name dbUnit writes into SQL, so every dataset must then name its"
            + " tables as the database stores them.";

    private final RowCountCheckConfiguration configuration;

    /**
     * Creates a check using the given configuration.
     *
     * @param configuration Resolves whether the check is enabled, the excluded table patterns,
     *            and the {@link RowCounter} to use.
     */
    public RowCountCheck(final RowCountCheckConfiguration configuration)
    {
        this.configuration = configuration;
    }

    /**
     * Captures the baseline row counts to later {@link #verify(RowCountSnapshot, IDatabaseConnection)}
     * against, of every table {@code connection} exposes that survives the configured exclude
     * patterns. A connection that names no schema and is counted in its current schema fails when
     * that schema holds no table, before any exclusion, as the check would then check nothing: the
     * tables are then likely in another schema, which the database reaches by unqualified names
     * through its search path.
     *
     * @param connection The connection to capture the baseline from.
     * @return The baseline snapshot, or {@code null} when the check is disabled.
     * @throws DatabaseUnitException If enumerating or filtering the tables fails, or if the
     *             connection names no schema and its current schema holds no table.
     * @throws SQLException If counting a table's rows fails. The message gives the counter's
     *             message, which names the table when the counter does, and the ways out, and
     *             the cause is the counter's failure.
     */
    public RowCountSnapshot capture(final IDatabaseConnection connection)
            throws DatabaseUnitException, SQLException
    {
        if (!configuration.isEnabled())
        {
            return null;
        }

        final IDatabaseConnection countingConnection = connectionToCountThrough(connection);
        final String[] allTableNames = tableNamesListedAfresh(countingConnection);
        final boolean countedInTheCurrentSchema =
                countingConnection instanceof CurrentSchemaConnection;
        if (countedInTheCurrentSchema && allTableNames.length == 0)
        {
            final String message = noTableInTheCurrentSchemaMessage(countingConnection.getSchema());
            throw new DatabaseUnitException(message);
        }
        return snapshot(countingConnection, allTableNames);
    }

    /**
     * Verifies that {@code connection}'s current row counts still match {@code baseline}.
     * A no-op that never queries the connection when the check is disabled or when
     * {@code baseline} is {@code null} - the latter meaning no baseline was captured, e.g.
     * because the caller intentionally skipped {@link #capture(IDatabaseConnection)}.
     *
     * @param baseline The baseline to compare against; {@code null} to skip the check silently.
     * @param connection The connection to read the current row counts from.
     * @throws DatabaseUnitException If enumerating or filtering the tables fails, or if any
     *             table's row count no longer matches the baseline
     *             ({@link UnexpectedRowCountException}).
     * @throws SQLException If counting a table's rows fails. The message gives the counter's
     *             message, which names the table when the counter does, and the ways out, and
     *             the cause is the counter's failure.
     */
    public void verify(final RowCountSnapshot baseline, final IDatabaseConnection connection)
            throws DatabaseUnitException, SQLException
    {
        if (!configuration.isEnabled() || baseline == null)
        {
            return;
        }

        final RowCountSnapshot current = snapshot(connection);
        final List<RowCountDifference> differences = baseline.difference(current);
        if (!differences.isEmpty())
        {
            throw new UnexpectedRowCountException(differences);
        }
    }

    private RowCountSnapshot snapshot(final IDatabaseConnection connection)
            throws DatabaseUnitException, SQLException
    {
        final IDatabaseConnection countingConnection = connectionToCountThrough(connection);
        final String[] allTableNames = tableNamesListedAfresh(countingConnection);
        return snapshot(countingConnection, allTableNames);
    }

    /**
     * Counts the rows of the tables {@code countingConnection} listed that survive the configured
     * exclude patterns.
     */
    private RowCountSnapshot snapshot(final IDatabaseConnection countingConnection,
            final String[] allTableNames) throws DatabaseUnitException, SQLException
    {
        final ExcludeTableFilter excludeTableFilter = configuration.getExcludeTableFilter();

        final List<String> tableNames = new ArrayList<>();
        for (final String tableName : allTableNames)
        {
            if (excludeTableFilter.isValidName(tableName))
            {
                tableNames.add(tableName);
            }
        }

        final Map<String, Integer> rowCounts = countRows(countingConnection, tableNames);
        return new RowCountSnapshot(rowCounts);
    }

    /**
     * Counts the rows of {@code tableNames} with the configured counter. A counter that fails
     * gives the driver's error alone, which does not name the check, so the failure is rethrown
     * with the message of the counter's failure, which names the table when the counter does, and
     * the ways out of a table that cannot be counted, and the original as its cause.
     */
    private Map<String, Integer> countRows(final IDatabaseConnection countingConnection,
            final List<String> tableNames) throws DatabaseUnitException, SQLException
    {
        try
        {
            return configuration.getRowCounter().countRows(countingConnection, tableNames);
        } catch (final SQLException e)
        {
            throw new SQLException(countFailedMessage(e), e.getSQLState(), e.getErrorCode(), e);
        }
    }

    /**
     * Returns the message for a current schema that holds no table: what the check found, the
     * likely cause, and the ways out.
     */
    private static String noTableInTheCurrentSchemaMessage(final String currentSchema)
    {
        return "The row count check found no table in schema " + currentSchema
                + ", the current schema of a connection that names no schema, so it would check"
                + " nothing. The tables the test works on are likely in another schema, which the"
                + " database reaches by their unqualified names through its search path, as"
                + " PostgreSQL's search_path does when a schema named after the user exists. Name"
                + " the schema that holds them on the connection, as"
                + " new DatabaseConnection(connection, schema) does, or turn the check off.";
    }

    /**
     * Returns the message for a counter's failure: that the check failed, the counter's own
     * message, which says what it could not count and names the table when the counter does, and
     * the ways out. A failure without a message says what the check could not do instead.
     */
    private static String countFailedMessage(final SQLException counterFailure)
    {
        final String reason = counterFailure.getMessage();
        if (reason == null || reason.trim().isEmpty())
        {
            return COUNT_FAILED_WITHOUT_REASON + ". " + COUNT_FAILED_ADVICE;
        }
        final String reasonWithoutEndingPeriods = reason.trim().replaceAll("\\.+$", "");
        return COUNT_FAILED_MESSAGE + ": " + reasonWithoutEndingPeriods + ". "
                + COUNT_FAILED_ADVICE;
    }

    /**
     * Returns the connection to list and count the tables through: {@code connection} itself,
     * unless it names no schema and its metadata handler reports a current one, in which case a
     * view of it that names that schema. Without a schema a connection lists the tables of every
     * schema it can see, the system schemas of a database such as H2 among them, and counts them
     * by names that carry no schema, so a table of another schema cannot be counted.
     *
     * @param connection The connection the check was asked to count.
     * @return The connection to count through.
     * @throws SQLException If reading the JDBC connection fails.
     */
    private IDatabaseConnection connectionToCountThrough(final IDatabaseConnection connection)
            throws SQLException
    {
        final String currentSchema = currentSchemaOf(connection);
        if (currentSchema == null)
        {
            return connection;
        }

        log.debug("connectionToCountThrough: the connection names no schema, so counting the"
                + " tables of the current schema '{}'", currentSchema);
        return new CurrentSchemaConnection(connection, currentSchema);
    }

    /**
     * Returns the schema that a connection which names none works in, as its metadata handler
     * reports it for its JDBC connection, or null when there is none to count in: the connection
     * names a schema, or its table names already carry theirs, or it has no JDBC connection, or
     * the handler reports no current schema, fails to report it, or reads it from a driver that
     * predates JDBC 4.1 and cannot.
     *
     * @param connection The connection the check was asked to count.
     * @return The current schema, or null if the connection is to be counted as it is.
     * @throws SQLException If reading the JDBC connection of the connection fails.
     */
    private String currentSchemaOf(final IDatabaseConnection connection) throws SQLException
    {
        if (connection.getSchema() != null)
        {
            return null;
        }

        final Connection jdbcConnection = connection.getConnection();
        if (jdbcConnection == null)
        {
            return null;
        }

        final DatabaseConfig config = connection.getConfig();
        final IMetadataHandler metadataHandler =
                (IMetadataHandler) config.getProperty(DatabaseConfig.PROPERTY_METADATA_HANDLER);
        final String currentSchema = currentSchemaReportedBy(metadataHandler, jdbcConnection);
        if (currentSchema == null || currentSchema.isEmpty())
        {
            return null;
        }

        final boolean tableNamesCarryTheirSchema =
                config.getFeature(DatabaseConfig.FEATURE_QUALIFIED_TABLE_NAMES);
        if (tableNamesCarryTheirSchema)
        {
            return null;
        }
        return currentSchema;
    }

    /**
     * Lists the tables of a connection for one snapshot. An {@link AbstractDatabaseConnection}
     * keeps the dataset of its first listing for its lifetime, so this lists the tables of such a
     * connection anew, through a new {@link DatabaseDataSet} like the one its first listing built,
     * and sees the tables that exist when the snapshot is taken, whether or not the connection
     * names a schema. It lists any other implementation of {@link IDatabaseConnection} through
     * its own {@link IDatabaseConnection#createDataSet()}, as it cannot know how that one lists.
     *
     * @param connection The connection to count through.
     * @return The names of the tables the connection lists.
     * @throws SQLException If reading the metadata of the connection fails.
     * @throws DataSetException If listing the tables fails.
     */
    private static String[] tableNamesListedAfresh(final IDatabaseConnection connection)
            throws SQLException, DataSetException
    {
        if (connection instanceof AbstractDatabaseConnection)
        {
            final boolean caseSensitiveTableNames = connection.getConfig()
                    .getFeature(DatabaseConfig.FEATURE_CASE_SENSITIVE_TABLE_NAMES);
            final IDataSet dataSet = new DatabaseDataSet(connection, caseSensitiveTableNames);
            return dataSet.getTableNames();
        }

        final IDataSet dataSet = connection.createDataSet();
        return dataSet.getTableNames();
    }

    private String currentSchemaReportedBy(final IMetadataHandler metadataHandler,
            final Connection jdbcConnection)
    {
        try
        {
            return metadataHandler.getCurrentSchema(jdbcConnection);
        }
        catch (final SQLException | AbstractMethodError e)
        {
            log.debug("currentSchemaReportedBy: the metadata handler does not report the current"
                    + " schema of the JDBC connection", e);
            return null;
        }
    }
}
