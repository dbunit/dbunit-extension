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

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

import org.dbunit.DatabaseUnitException;
import org.dbunit.database.IDatabaseConnection;

/**
 * Thrown by {@link RowCountCheck#verify(RowCountSnapshot, IDatabaseConnection)} when one or
 * more tables' row counts no longer match the baseline. The message gives one line to every
 * affected table, with both counts and the signed delta, and names the table in the form a
 * reader can paste straight into a dataset or an exclude list. Below the lines, it gives the
 * advice for each kind of difference present, once, the way to exclude a table from the check,
 * the notes that a caller added with {@link #addNote(String)}, and the site page that covers the
 * failure.
 *
 * @author dbunit
 * @since 3.6.0
 */
public class UnexpectedRowCountException extends DatabaseUnitException
{
    private static final long serialVersionUID = 1L;

    private static final String ROWS_LEFT_BEHIND_ADVICE = "Rows left behind: add the table to the"
            + " prep or expected dataset, and set a teardown operation that removes rows, such as"
            + " DatabaseOperation.DELETE_ALL. For a table that held rows before the setup,"
            + " DELETE_ALL removes those rows too, and DatabaseOperation.DELETE removes only the"
            + " rows that the prep and expected datasets list.";

    private static final String ROWS_REMOVED_ADVICE = "Rows removed: a CLEAN_INSERT setup, and a"
            + " DELETE_ALL or TRUNCATE_TABLE teardown, remove every row of the tables in the"
            + " datasets. Remove the table from the prep and expected datasets, so setup and"
            + " teardown do not touch it. If the test needs the table in the prep dataset, use an"
            + " INSERT setup operation and a DELETE teardown operation, which keep the rows that"
            + " the datasets do not list.";

    private static final String EXCLUDE_ADVICE = "To exclude a table from the check instead, add"
            + " it to DatabaseConfig.PROPERTY_ROW_COUNT_CHECK_EXCLUDE_TABLES or the"
            + " dbunit.rowCountCheckExcludeTables system property.";

    private static final String SEE_THE_PAGE = "See"
            + " https://dbunit.github.io/dbunit-extension/components/rowcountcheck.html"
            + "#failure-message";

    private final List<RowCountDifference> differences;

    private String note;

    /**
     * Creates an exception reporting the given differences.
     *
     * @param differences The tables whose row counts no longer match the baseline; must not be
     *            empty.
     */
    public UnexpectedRowCountException(final List<RowCountDifference> differences)
    {
        this.differences = Collections.unmodifiableList(new ArrayList<>(differences));
    }

    /**
     * Returns the tables whose row counts no longer match the baseline.
     *
     * @return The differences, one per affected table.
     */
    public List<RowCountDifference> getDifferences()
    {
        return differences;
    }

    /**
     * Adds {@code note} to the message, after the advice and any note added before it, for a
     * caller that knows a likely cause of the differences that the check cannot see, such as a
     * teardown operation that removes no rows. The caller throws this exception with the note,
     * so the differences appear once, under the stack trace of the check that found them.
     *
     * @param note The sentences to add, on a line of their own before the site page that ends
     *            the message.
     * @throws NullPointerException If {@code note} is null.
     */
    public void addNote(final String note)
    {
        Objects.requireNonNull(note, "note");
        if (this.note == null)
        {
            this.note = note;
        } else
        {
            this.note = this.note + System.lineSeparator() + note;
        }
    }

    /**
     * Returns the message: one line to every affected table, the advice for each kind of
     * difference present, the way to exclude a table, the notes that callers added, and the
     * site page that covers the failure.
     *
     * @return The message, with every note added so far.
     */
    @Override
    public String getMessage()
    {
        return buildMessage(differences, note);
    }

    private static String buildMessage(final List<RowCountDifference> differences,
            final String note)
    {
        final int count = differences.size();
        final String tableWord = count == 1 ? " table has" : " tables have";

        final StringBuilder message = new StringBuilder();
        message.append("Row count check failed: ").append(count).append(tableWord)
                .append(" a different row count after the teardown than before the setup.");
        boolean hasRowsLeftBehind = false;
        boolean hasRowsRemoved = false;
        for (final RowCountDifference difference : differences)
        {
            message.append(System.lineSeparator()).append("  ").append(difference);
            if (difference.getDelta() > 0)
            {
                hasRowsLeftBehind = true;
            } else
            {
                hasRowsRemoved = true;
            }
        }
        if (hasRowsLeftBehind)
        {
            appendLine(message, ROWS_LEFT_BEHIND_ADVICE);
        }
        if (hasRowsRemoved)
        {
            appendLine(message, ROWS_REMOVED_ADVICE);
        }
        appendLine(message, EXCLUDE_ADVICE);
        if (note != null)
        {
            appendLine(message, note);
        }
        appendLine(message, SEE_THE_PAGE);
        return message.toString();
    }

    private static void appendLine(final StringBuilder message, final String line)
    {
        message.append(System.lineSeparator()).append(line);
    }
}
