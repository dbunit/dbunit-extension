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
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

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
 * {@link #capture(IDatabaseConnection, IDataSet...)} fails when that schema holds no table, as the
 * check would then check nothing, and when another schema holds a table of the test's datasets
 * that the current schema lacks, as the check would count the wrong tables. When the handler
 * reports none, the check counts the connection as it is.
 * <p>
 * It counts each table by its name as the connection lists it, unquoted unless the connection
 * sets the {@code escapePattern} property. It cannot count a table whose name needs quoting that
 * way, such as Flyway's {@code flyway_schema_history} on H2, and the failure names the exclusion
 * and the property as the ways out. The failure also carries the message of
 * the counter's failure, which names the table when the {@link RowCounter} does: the default
 * {@link QueryPerTableRowCounter} always does.
 *
 * @author dbunit
 * @since 3.6.0
 */
public class RowCountCheck
{
    private static final Logger log = LoggerFactory.getLogger(RowCountCheck.class);

    private static final String CHECK_ERROR = "Row count check error.";

    private static final String COUNT_FAILED_WITHOUT_REASON =
            "Could not count the rows of a table; the row counter gave no reason";

    private static final String SEE_WHICH_TABLES = "See"
            + " https://dbunit.github.io/dbunit-extension/components/rowcountcheck.html"
            + "#which-tables";

    private static final String COUNT_FAILED_ADVICE = "Without the escapePattern property, the"
            + " check counts each table by its unquoted name, so it cannot count a table whose"
            + " stored name needs quotes, such as Flyway's flyway_schema_history, which H2 stores"
            + " in lowercase. Exclude such a table from the check: add it to"
            + " DatabaseConfig.PROPERTY_ROW_COUNT_CHECK_EXCLUDE_TABLES or the"
            + " dbunit.rowCountCheckExcludeTables system property. Or set the escapePattern"
            + " property, which quotes every table and column name that dbUnit writes into SQL;"
            + " every dataset must then name its tables exactly as the database stores them. "
            + SEE_WHICH_TABLES;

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
     * Returns whether the configuration turns the check on, so that a caller can skip work that
     * only the check needs.
     *
     * @return {@code true} when the check is enabled.
     */
    boolean isEnabled()
    {
        return configuration.isEnabled();
    }

    /**
     * Captures the baseline row counts to later {@link #verify(RowCountSnapshot, IDatabaseConnection)}
     * against, of every table {@code connection} exposes that survives the configured exclude
     * patterns. When the check counts a connection that names no schema in its current schema, it
     * fails when that schema holds no table, before any exclusion, as the check would then check
     * nothing: the tables are then likely in another schema, which the database reaches by
     * unqualified names through its search path. It then also fails, before it counts any row,
     * when another schema holds a table of the given datasets that the current schema lacks, and
     * names that schema, as the check would count the wrong tables; it matches the names by the
     * connection's {@link DatabaseConfig#FEATURE_CASE_SENSITIVE_TABLE_NAMES} rule. It skips a
     * table that an exclude pattern names, and a name that no schema holds as a table, such as
     * that of a view or of a table that the test creates, which the operations reach or report as
     * they do without the check. When another schema does hold a table of such a name, it fails,
     * as it cannot tell which of the two the test means; naming the schema on the connection says
     * so.
     * It checks the datasets and counts the rows from one listing of the tables, as listing them is
     * slow on some databases.
     *
     * @param connection The connection to capture the baseline from.
     * @param dataSetsInUse The datasets whose tables the test sets up and verifies, or none.
     * @return The baseline snapshot, or {@code null} when the check is disabled.
     * @throws DatabaseUnitException If enumerating or filtering the tables or reading a dataset
     *             fails, if the row counter returns no count for a table, or if the connection
     *             names no schema and its current schema holds no table or lacks a table of the
     *             datasets that another schema holds.
     * @throws SQLException If reading the metadata of the connection or counting a table's rows
     *             fails. The message of a counting failure gives the counter's message, which
     *             names the table when the counter does, and the ways out, and the cause is the
     *             counter's failure.
     */
    public RowCountSnapshot capture(final IDatabaseConnection connection,
            final IDataSet... dataSetsInUse) throws DatabaseUnitException, SQLException
    {
        if (!configuration.isEnabled())
        {
            return null;
        }

        final IDatabaseConnection countingConnection = connectionToCountThrough(connection);
        final String[] allTableNames = tableNamesListedAfresh(countingConnection);
        if (countingConnection instanceof CurrentSchemaConnection)
        {
            if (allTableNames.length == 0)
            {
                final String message =
                        noTableInTheCurrentSchemaMessage(countingConnection.getSchema());
                throw new DatabaseUnitException(message);
            }
            checkTablesInUseAmong(allTableNames, connection, countingConnection, dataSetsInUse);
        }
        return snapshot(countingConnection, allTableNames);
    }

    /**
     * Checks, before a test sets up its data, that the check counts the tables of the test's
     * datasets, as {@link #capture(IDatabaseConnection, IDataSet...)} does, without counting any
     * row, for a test that keeps a baseline it captured earlier. The check counts a connection
     * that names no schema in its current schema, while the database finds a table by its
     * unqualified name in any schema of its search path, so the tables of the test can sit in a
     * schema that the check does not count. When another schema holds a table of the datasets
     * that the current schema lacks, this fails and names that schema. It skips every table when
     * the current schema holds none, which the capture reports. A no-op that reads neither the
     * connection nor the datasets when the check is disabled, and one that reads no dataset when
     * the connection names a schema or when the check counts it as it is.
     *
     * @param connection The connection the test sets up its data through.
     * @param dataSetsInUse The datasets whose tables the test sets up and verifies.
     * @throws DatabaseUnitException If another schema holds a table of the datasets that the
     *             current schema lacks, or if listing the tables or reading a dataset fails.
     * @throws SQLException If reading the metadata of the connection fails.
     */
    void checkTablesInUse(final IDatabaseConnection connection, final IDataSet... dataSetsInUse)
            throws DatabaseUnitException, SQLException
    {
        if (!configuration.isEnabled())
        {
            return;
        }

        final IDatabaseConnection countingConnection = connectionToCountThrough(connection);
        if (!(countingConnection instanceof CurrentSchemaConnection))
        {
            return;
        }

        final String[] countedTableNames = tableNamesListedAfresh(countingConnection);
        checkTablesInUseAmong(countedTableNames, connection, countingConnection, dataSetsInUse);
    }

    /**
     * Checks the tables of the datasets, as {@link #checkTablesInUse(IDatabaseConnection,
     * IDataSet...)} does, against a listing of the current schema's tables that the caller already
     * made, so that the capture counts the same listing.
     */
    private void checkTablesInUseAmong(final String[] countedTableNames,
            final IDatabaseConnection connection, final IDatabaseConnection countingConnection,
            final IDataSet... dataSetsInUse) throws DatabaseUnitException, SQLException
    {
        if (countedTableNames.length == 0)
        {
            return;
        }

        final boolean caseSensitive = connection.getConfig()
                .getFeature(DatabaseConfig.FEATURE_CASE_SENSITIVE_TABLE_NAMES);
        final Set<String> countedKeys = new HashSet<>();
        for (final String tableName : countedTableNames)
        {
            countedKeys.add(keyOf(tableName, caseSensitive));
        }

        final ExcludeTableFilter excludeTableFilter = configuration.getExcludeTableFilter();
        final Map<String, String> uncountedNames = new LinkedHashMap<>();
        boolean dataSetsNameACountedTable = false;
        for (final IDataSet dataSet : dataSetsInUse)
        {
            for (final String tableName : dataSet.getTableNames())
            {
                if (!excludeTableFilter.isValidName(tableName))
                {
                    continue;
                }
                final String key = keyOf(tableName, caseSensitive);
                if (countedKeys.contains(key))
                {
                    dataSetsNameACountedTable = true;
                } else
                {
                    uncountedNames.putIfAbsent(key, tableName);
                }
            }
        }
        if (uncountedNames.isEmpty())
        {
            return;
        }

        final Map<String, List<String>> schemasByKey =
                schemasHolding(connection, uncountedNames.keySet(), caseSensitive);
        final List<String> tablesInOtherSchemas = new ArrayList<>();
        final Set<String> otherSchemas = new LinkedHashSet<>();
        for (final Map.Entry<String, String> uncounted : uncountedNames.entrySet())
        {
            final List<String> schemas = schemasByKey.get(uncounted.getKey());
            if (schemas != null)
            {
                tablesInOtherSchemas.add(tableInOtherSchemas(uncounted.getValue(), schemas));
                otherSchemas.addAll(schemas);
            }
        }
        if (tablesInOtherSchemas.isEmpty())
        {
            return;
        }

        final String message = tablesInOtherSchemasMessage(countingConnection.getSchema(),
                tablesInOtherSchemas, otherSchemas, dataSetsNameACountedTable);
        throw new DatabaseUnitException(message);
    }


    /**
     * Verifies that {@code connection}'s current row counts still match {@code baseline}.
     * A no-op that never queries the connection when the check is disabled or when
     * {@code baseline} is {@code null} - the latter meaning no baseline was captured, e.g.
     * because the caller intentionally skipped {@link #capture(IDatabaseConnection, IDataSet...)}.
     * When the baseline counted the current schema of a connection that names none, this counts
     * that schema again, also when the test has since made another schema current.
     *
     * @param baseline The baseline to compare against; {@code null} to skip the check silently.
     * @param connection The connection to read the current row counts from.
     * @throws DatabaseUnitException If enumerating or filtering the tables fails, if the row
     *             counter returns no count for a table, or if any table's row count no longer
     *             matches the baseline ({@link UnexpectedRowCountException}).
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

        final IDatabaseConnection countingConnection =
                connectionToCountAgainThrough(connection, baseline.getCurrentSchema());
        final String[] allTableNames = tableNamesListedAfresh(countingConnection);
        final RowCountSnapshot current = snapshot(countingConnection, allTableNames);
        final List<RowCountDifference> differences = baseline.difference(current);
        if (!differences.isEmpty())
        {
            throw new UnexpectedRowCountException(differences);
        }
    }

    /**
     * Returns the connection to compare a baseline through: a view of {@code connection} that
     * names the schema the baseline counted, whichever schema is current now, or the connection
     * that {@link #connectionToCountThrough(IDatabaseConnection)} gives when the baseline counted
     * its connection as it is.
     */
    private IDatabaseConnection connectionToCountAgainThrough(
            final IDatabaseConnection connection, final String baselineSchema)
            throws SQLException
    {
        if (baselineSchema == null)
        {
            return connectionToCountThrough(connection);
        }
        return new CurrentSchemaConnection(connection, baselineSchema);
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
        final String currentSchema = countingConnection instanceof CurrentSchemaConnection
                ? countingConnection.getSchema()
                : null;
        return new RowCountSnapshot(rowCounts, currentSchema);
    }

    /**
     * Counts the rows of {@code tableNames} with the configured counter. A counter that fails
     * gives the driver's error alone, which does not name the check, so this method rethrows the
     * failure with the message of the counter's failure, which names the table when the counter
     * does, and the ways out of a table that the check cannot count, and the original as its
     * cause. It also fails when the counter returns no count for a table, as the check would then
     * miss every row left in that table.
     */
    private Map<String, Integer> countRows(final IDatabaseConnection countingConnection,
            final List<String> tableNames) throws DatabaseUnitException, SQLException
    {
        final RowCounter rowCounter = configuration.getRowCounter();
        final Map<String, Integer> rowCounts;
        try
        {
            rowCounts = rowCounter.countRows(countingConnection, tableNames);
        } catch (final SQLException e)
        {
            throw new SQLException(countFailedMessage(e), e.getSQLState(), e.getErrorCode(), e);
        }

        final List<String> uncountedTableNames = new ArrayList<>();
        for (final String tableName : tableNames)
        {
            if (rowCounts == null || rowCounts.get(tableName) == null)
            {
                uncountedTableNames.add(tableName);
            }
        }
        if (!uncountedTableNames.isEmpty())
        {
            final String message = noCountMessage(rowCounter, uncountedTableNames);
            throw new DatabaseUnitException(message);
        }
        if (rowCounts == null)
        {
            return Collections.emptyMap();
        }
        return rowCounts;
    }

    /**
     * Returns the message for a counter that returns no count for some of the tables it was
     * given: the counter, those tables, and what a counter must return.
     */
    private static String noCountMessage(final RowCounter rowCounter,
            final List<String> uncountedTableNames)
    {
        return CHECK_ERROR + " The row counter " + rowCounter.getClass().getName()
                + " returned no count for " + String.join(", ", uncountedTableNames)
                + ". A RowCounter must return a count for every table that the check gives it,"
                + " under the name that the check gives, as the check would otherwise miss the"
                + " rows that a test leaves in the table.";
    }

    /**
     * Returns the message for a current schema that holds no table: what the check found, the
     * likely cause, and the way out.
     */
    private static String noTableInTheCurrentSchemaMessage(final String currentSchema)
    {
        return CHECK_ERROR + " The connection names no schema, and its current schema, "
                + currentSchema + ", holds no table, so the check has no table to count. The"
                + " test's tables are likely in another schema that the database finds through"
                + " its search path, as PostgreSQL's search_path does when the database holds a"
                + " schema with the user's name. Pass that schema to the connection:"
                + " new DatabaseConnection(connection, schema). " + SEE_WHICH_TABLES;
    }

    /**
     * Returns the message for datasets whose tables other schemas hold: what the check counts,
     * the tables and their schemas, why it matters, and the way out. When the tables are in one
     * other schema and the datasets name no table of the current schema, the way out is to name
     * that schema on the connection; otherwise no one schema reaches every table, and the way
     * out is to exclude the tables of the other schemas. The current schema can hold a view of
     * the name, which the check does not count, or the test can create a table of the name there,
     * so the message also gives the way out for those: to name the current schema.
     */
    private static String tablesInOtherSchemasMessage(final String currentSchema,
            final List<String> tablesInOtherSchemas, final Set<String> otherSchemas,
            final boolean dataSetsNameACountedTable)
    {
        final StringBuilder message = new StringBuilder(CHECK_ERROR);
        message.append(" The connection names no schema, so the check counts the tables of its"
                + " current schema, ").append(currentSchema)
                .append(", but the test's datasets name tables that the check does not count"
                        + " there: ").append(String.join("; ", tablesInOtherSchemas))
                .append(". When the test reaches them through the database's search path, the"
                        + " check would miss the rows that it leaves in them and in the other"
                        + " tables of their schema.");
        if (dataSetsNameACountedTable || otherSchemas.size() > 1)
        {
            if (dataSetsNameACountedTable)
            {
                message.append(" The datasets also name tables of ").append(currentSchema);
            } else
            {
                message.append(" The datasets name tables of more than one other schema");
            }
            message.append(", so no one schema that the connection names reaches them all:"
                    + " exclude the tables of the other schemas from the check instead, with"
                    + " DatabaseConfig.PROPERTY_ROW_COUNT_CHECK_EXCLUDE_TABLES or the"
                    + " dbunit.rowCountCheckExcludeTables system property, and the check"
                    + " then counts only the tables of ")
                    .append(currentSchema).append('.');
        } else
        {
            final String otherSchema = otherSchemas.iterator().next();
            message.append(" Pass that schema to the connection: new DatabaseConnection(connection,"
                    + " \"").append(otherSchema).append("\").");
        }
        message.append(" If the test means a view in ").append(currentSchema)
                .append(", or a table that it creates there, pass ").append(currentSchema)
                .append(" to the connection instead: new DatabaseConnection(connection, \"")
                .append(currentSchema).append("\"). ").append(SEE_WHICH_TABLES);
        return message.toString();
    }

    /**
     * Describes a table of the datasets and the schemas that hold it, as "ACCOUNT, which schema
     * PUBLIC holds" or "ACCOUNT, which schemas OTHER and PUBLIC hold".
     */
    private static String tableInOtherSchemas(final String tableName, final List<String> schemas)
    {
        if (schemas.size() == 1)
        {
            return tableName + ", which schema " + schemas.get(0) + " holds";
        }
        return tableName + ", which schemas " + listed(schemas) + " hold";
    }

    /**
     * Joins names into a list in prose: "A and B", or "A, B, and C".
     */
    private static String listed(final List<String> names)
    {
        if (names.size() == 2)
        {
            return names.get(0) + " and " + names.get(1);
        }
        final List<String> allButLast = names.subList(0, names.size() - 1);
        return String.join(", ", allButLast) + ", and " + names.get(names.size() - 1);
    }

    /**
     * Returns the schemas that hold a table of each of the given keys, from one listing of the
     * tables of every schema, through the connection's metadata handler and of the table types
     * its configuration names, as the connection's own listing reads them. Matching listed names
     * rather than passing each name to the metadata as a pattern finds a table whatever case the
     * dataset spells it in, and reads no underscore or percent sign in a name as a wildcard.
     *
     * @param connection The connection the test sets up its data through.
     * @param keys The keys of the table names to look up, from {@link #keyOf(String, boolean)}.
     * @param caseSensitive Whether the table names are case sensitive.
     * @return The schemas of each key that some schema holds; a key that no schema holds is
     *         absent.
     * @throws SQLException If reading the metadata of the connection fails.
     */
    private static Map<String, List<String>> schemasHolding(final IDatabaseConnection connection,
            final Set<String> keys, final boolean caseSensitive) throws SQLException
    {
        final DatabaseConfig config = connection.getConfig();
        final IMetadataHandler metadataHandler =
                (IMetadataHandler) config.getProperty(DatabaseConfig.PROPERTY_METADATA_HANDLER);
        final String[] tableTypes =
                (String[]) config.getProperty(DatabaseConfig.PROPERTY_TABLE_TYPE);
        final DatabaseMetaData metaData = connection.getConnection().getMetaData();

        final Map<String, List<String>> schemasByKey = new HashMap<>();
        try (ResultSet tables = metadataHandler.getTables(metaData, null, tableTypes))
        {
            while (tables.next())
            {
                final String key = keyOf(tables.getString(3), caseSensitive);
                if (keys.contains(key))
                {
                    final String schema = metadataHandler.getSchema(tables);
                    schemasByKey.computeIfAbsent(key, k -> new ArrayList<>()).add(schema);
                }
            }
        }
        return schemasByKey;
    }

    /**
     * Returns the key to compare a table name by: the name itself when table names are case
     * sensitive, else the name in upper case, as dbUnit's table name maps compare them.
     */
    private static String keyOf(final String tableName, final boolean caseSensitive)
    {
        if (caseSensitive)
        {
            return tableName;
        }
        return tableName.toUpperCase(Locale.ENGLISH);
    }

    /**
     * Returns the message for a counter's failure: that the check could not run, the counter's
     * own message, which says what it could not count and names the table when the counter does,
     * and the ways out. For a failure without a message, it says that the counter gave no reason.
     */
    private static String countFailedMessage(final SQLException counterFailure)
    {
        final String reason = counterFailure.getMessage();
        if (reason == null || reason.trim().isEmpty())
        {
            return CHECK_ERROR + " " + COUNT_FAILED_WITHOUT_REASON + ". " + COUNT_FAILED_ADVICE;
        }
        final String reasonWithoutEndingPeriods = reason.trim().replaceAll("\\.+$", "");
        return CHECK_ERROR + " " + reasonWithoutEndingPeriods + ". " + COUNT_FAILED_ADVICE;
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
