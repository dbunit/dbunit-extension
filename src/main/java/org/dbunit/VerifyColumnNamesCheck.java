package org.dbunit;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import org.dbunit.assertion.comparer.value.ValueComparer;
import org.dbunit.database.DatabaseConfig;
import org.dbunit.dataset.Column;
import org.dbunit.dataset.filter.DefaultColumnFilter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Checks that each column name a table's verification gives matches a column of
 * the table, so that a misspelled name fails the verification instead of
 * silently leaving a column out of the comparison, that the include and exclude
 * column names do not cancel each other out, and that no column comparer
 * names a column that the include or exclude column names leave out. When
 * {@link DatabaseConfig#FEATURE_FAIL_ON_UNKNOWN_VERIFY_COLUMN_NAME} is false,
 * it logs a warning for such a name or comparer instead of failing.
 *
 * <p>
 * This class is internal to dbUnit's test cases; do not use it directly.
 *
 * @author Jeff Jensen
 * @since 3.6.0
 */
class VerifyColumnNamesCheck
{
    private static final Logger log =
            LoggerFactory.getLogger(VerifyColumnNamesCheck.class);

    private final String tableName;
    private final Column[] tableColumns;
    private final boolean failOnUnknownColumnName;

    /**
     * Creates a check against the columns of one table.
     *
     * @param tableName
     *            The name of the table, used in the message.
     * @param tableColumns
     *            The columns of the table as the comparison reads them.
     * @param failOnUnknownColumnName
     *            True to fail when a name matches no column; false to log a
     *            warning instead.
     */
    VerifyColumnNamesCheck(final String tableName, final Column[] tableColumns,
            final boolean failOnUnknownColumnName)
    {
        this.tableName = tableName;
        this.tableColumns = tableColumns;
        this.failOnUnknownColumnName = failOnUnknownColumnName;
    }

    /**
     * Reports each column name to include that matches no column of the table,
     * by failing or by logging a warning. The names match as
     * {@link DefaultColumnFilter} matches them: without regard to case, and
     * with its wildcards.
     *
     * @param includeColumns
     *            The column names to include; null or empty for none.
     * @throws DatabaseUnitException
     *             If a name matches no column of the table and the check fails
     *             for it.
     */
    void checkIncludeColumns(final String[] includeColumns)
            throws DatabaseUnitException
    {
        if (includeColumns == null)
        {
            return;
        }

        for (final String includeColumn : includeColumns)
        {
            if (!isMatchingAnyColumn(includeColumn))
            {
                final String problem = String.format(Locale.ENGLISH,
                        "The column name '%s' to include for table %s matches"
                                + " no column of the table, whose columns are %s,"
                                + " so dbUnit will verify the table without it.",
                        includeColumn, tableName, describeTableColumns());
                reportProblem(problem,
                        "Correct the name in the VerifyTableDefinition");
            }
        }
    }

    /**
     * Reports include and exclude column names that cancel each other out, by
     * failing or by logging a warning: the names that are in both lists,
     * compared without regard to case, or else lists that together leave no
     * column of the table to compare, though the include names match one. It
     * reports nothing without include names, as excluding every column then
     * asks for a check of the row count alone.
     *
     * @param excludeColumns
     *            The column names to exclude; null or empty for none.
     * @param includeColumns
     *            The column names to include; null or empty for none.
     * @throws DatabaseUnitException
     *             If the names cancel each other out and the check fails for
     *             it.
     */
    void checkIncludeAgainstExcludeColumns(final String[] excludeColumns,
            final String[] includeColumns) throws DatabaseUnitException
    {
        if (includeColumns == null || includeColumns.length == 0
                || excludeColumns == null || excludeColumns.length == 0)
        {
            return;
        }

        final Set<String> namesInBoth =
                findNamesInBoth(excludeColumns, includeColumns);
        if (!namesInBoth.isEmpty())
        {
            final String problem = String.format(Locale.ENGLISH,
                    "The column names %s for table %s are in both the include"
                            + " and the exclude names, so dbUnit will not"
                            + " compare those columns.",
                    namesInBoth, tableName);
            reportProblem(problem, "Remove each of them from one of the two in"
                    + " the VerifyTableDefinition");
        } else if (isLeavingNoColumn(excludeColumns, includeColumns))
        {
            final String problem = String.format(Locale.ENGLISH,
                    "The include names %s and the exclude names %s leave no"
                            + " column of table %s to compare, so dbUnit will"
                            + " compare only its row count.",
                    Arrays.toString(includeColumns),
                    Arrays.toString(excludeColumns), tableName);
            reportProblem(problem,
                    "Correct the names in the VerifyTableDefinition");
        }
    }

    private Set<String> findNamesInBoth(final String[] excludeColumns,
            final String[] includeColumns)
    {
        final Set<String> excludedNames =
                new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        excludedNames.addAll(Arrays.asList(excludeColumns));
        final Set<String> namesInBoth =
                new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for (final String includeColumn : includeColumns)
        {
            if (excludedNames.contains(includeColumn))
            {
                namesInBoth.add(includeColumn);
            }
        }
        return namesInBoth;
    }

    private boolean isLeavingNoColumn(final String[] excludeColumns,
            final String[] includeColumns)
    {
        boolean isAnyColumnIncluded = false;
        for (final Column tableColumn : tableColumns)
        {
            if (isLeftOut(tableColumn, includeColumns, true))
            {
                continue;
            }
            isAnyColumnIncluded = true;
            if (!isLeftOut(tableColumn, excludeColumns, false))
            {
                return false;
            }
        }
        return isAnyColumnIncluded;
    }

    /**
     * Reports each column comparer that the verification would not use, by
     * failing or by logging a warning: one whose column name matches no column
     * of the table, and one whose column the include or exclude column names
     * leave out of the comparison. The names of the comparers match without
     * regard to case, as the comparers are keyed, and the include and exclude
     * names as {@link DefaultColumnFilter} matches them. A null name names no
     * column and is left out, as the comparison leaves it out.
     *
     * @param columnValueComparers
     *            The comparers by column name; null or empty for none.
     * @param excludeColumns
     *            The column names to exclude; null or empty for none.
     * @param includeColumns
     *            The column names to include; null or empty for none.
     * @throws DatabaseUnitException
     *             If dbUnit will not use a comparer and the check fails for it.
     */
    void checkColumnValueComparers(
            final Map<String, ValueComparer> columnValueComparers,
            final String[] excludeColumns, final String[] includeColumns)
            throws DatabaseUnitException
    {
        if (columnValueComparers == null)
        {
            return;
        }

        for (final String columnName : columnValueComparers.keySet())
        {
            if (columnName == null)
            {
                continue;
            }

            final Column tableColumn = findColumnNamed(columnName);
            if (tableColumn == null)
            {
                final String problem = String.format(Locale.ENGLISH,
                        "The column name '%s' of a column comparer for table %s"
                                + " matches no column of the table, whose columns"
                                + " are %s, so dbUnit will not use the comparer.",
                        columnName, tableName, describeTableColumns());
                reportProblem(problem,
                        "Correct the name in the VerifyTableDefinition");
            } else if (isLeftOut(tableColumn, includeColumns, true))
            {
                reportLeftOutComparer(columnName, "include", includeColumns,
                        "leave the column out of",
                        "Add the column to the include names, or remove its"
                                + " comparer,");
            } else if (isLeftOut(tableColumn, excludeColumns, false))
            {
                reportLeftOutComparer(columnName, "exclude", excludeColumns,
                        "remove the column from",
                        "Remove the column from the exclude names, or remove"
                                + " its comparer,");
            }
        }
    }

    private void reportLeftOutComparer(final String columnName,
            final String filterKind, final String[] filterColumns,
            final String effect, final String correction)
            throws DatabaseUnitException
    {
        final String problem = String.format(Locale.ENGLISH,
                "dbUnit will not use the column comparer for column '%s' of"
                        + " table %s: the %s names %s %s the comparison.",
                columnName, tableName, filterKind,
                Arrays.toString(filterColumns), effect);
        reportProblem(problem, correction + " in the VerifyTableDefinition");
    }

    private boolean isLeftOut(final Column tableColumn,
            final String[] filterColumns, final boolean isInclude)
    {
        if (filterColumns == null || filterColumns.length == 0)
        {
            return false;
        }

        final DefaultColumnFilter columnFilter = new DefaultColumnFilter();
        for (final String filterColumn : filterColumns)
        {
            if (isInclude)
            {
                columnFilter.includeColumn(filterColumn);
            } else
            {
                columnFilter.excludeColumn(filterColumn);
            }
        }
        return !columnFilter.accept(tableName, tableColumn);
    }

    private void reportProblem(final String problem,
            final String correction) throws DatabaseUnitException
    {
        if (failOnUnknownColumnName)
        {
            final String message = problem + " " + correction
                    + ", or set"
                    + " DatabaseConfig.FEATURE_FAIL_ON_UNKNOWN_VERIFY_COLUMN_NAME"
                    + " to false to log a warning instead of failing.";
            throw new DatabaseUnitException(message);
        }

        log.warn("{} {}.", problem, correction);
    }

    private boolean isMatchingAnyColumn(final String includeColumn)
    {
        final DefaultColumnFilter columnFilter = new DefaultColumnFilter();
        columnFilter.includeColumn(includeColumn);
        for (final Column tableColumn : tableColumns)
        {
            if (columnFilter.accept(tableName, tableColumn))
            {
                return true;
            }
        }
        return false;
    }

    private Column findColumnNamed(final String columnName)
    {
        for (final Column tableColumn : tableColumns)
        {
            final String tableColumnName = tableColumn.getColumnName();
            if (tableColumnName.equalsIgnoreCase(columnName))
            {
                return tableColumn;
            }
        }
        return null;
    }

    private String describeTableColumns()
    {
        final List<String> names = new ArrayList<>();
        for (final Column tableColumn : tableColumns)
        {
            names.add(tableColumn.getColumnName());
        }
        if (names.isEmpty())
        {
            return "none";
        }
        return String.join(", ", names);
    }
}
