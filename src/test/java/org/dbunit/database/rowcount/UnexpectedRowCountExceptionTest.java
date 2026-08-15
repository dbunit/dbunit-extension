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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.junit.jupiter.api.Test;

class UnexpectedRowCountExceptionTest
{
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

    @Test
    void testGetMessage_singleDifference_namesTheTableAndBothCounts()
    {
        final List<RowCountDifference> differences =
                Collections.singletonList(new RowCountDifference("ACCOUNT_AUDIT", 0, 3));

        final UnexpectedRowCountException exception =
                new UnexpectedRowCountException(differences);

        assertThat(exception.getMessage())
                .as("The message must name the affected table and both its counts, and say when"
                        + " the check took them.")
                .contains("ACCOUNT_AUDIT").contains("0 -> 3")
                .startsWith("Row count check failed: 1 table has a different row count after the"
                        + " teardown than before the setup.");
    }

    @Test
    void testGetMessage_positiveAndNegativeDeltas_describesEachDirectionDistinctly()
    {
        final List<RowCountDifference> differences = Arrays.asList(
                new RowCountDifference("ACCOUNT_AUDIT", 0, 3),
                new RowCountDifference("COUNTRY_CODE", 12, 0));

        final UnexpectedRowCountException exception =
                new UnexpectedRowCountException(differences);

        assertThat(exception.getMessage())
                .as("The message must report both tables as a grid of table lines, then the"
                        + " advice for each kind of difference once, the way to exclude a table,"
                        + " and the page that covers the failure.")
                .isEqualTo(String.join(System.lineSeparator(),
                        "Row count check failed: 2 tables have a different row count after the"
                                + " teardown than before the setup.",
                        "  ACCOUNT_AUDIT  0 -> 3  (+3)  rows left behind",
                        "  COUNTRY_CODE  12 -> 0  (-12)  rows removed",
                        ROWS_LEFT_BEHIND_ADVICE, ROWS_REMOVED_ADVICE, EXCLUDE_ADVICE, SEE_THE_PAGE));
    }

    @Test
    void testGetMessage_onlyRowsLeftBehind_givesOnlyTheirAdvice()
    {
        final List<RowCountDifference> differences = Arrays.asList(
                new RowCountDifference("ACCOUNT_AUDIT", 0, 3),
                new RowCountDifference("CUSTOMER", 2, 5));

        final UnexpectedRowCountException exception =
                new UnexpectedRowCountException(differences);

        assertThat(exception.getMessage())
                .as("The message gives the advice of the kinds of difference present, once, and"
                        + " no other.")
                .isEqualTo(String.join(System.lineSeparator(),
                        "Row count check failed: 2 tables have a different row count after the"
                                + " teardown than before the setup.",
                        "  ACCOUNT_AUDIT  0 -> 3  (+3)  rows left behind",
                        "  CUSTOMER  2 -> 5  (+3)  rows left behind",
                        ROWS_LEFT_BEHIND_ADVICE, EXCLUDE_ADVICE, SEE_THE_PAGE));
    }

    @Test
    void testGetDifferences_afterConstruction_returnsSuppliedDifferences()
    {
        final List<RowCountDifference> differences =
                Collections.singletonList(new RowCountDifference("ACCOUNT_AUDIT", 0, 3));

        final UnexpectedRowCountException exception =
                new UnexpectedRowCountException(differences);

        assertThat(exception.getDifferences())
                .as("getDifferences() must return the differences the exception was built from.")
                .isEqualTo(differences);
    }

    @Test
    void testAddNote_oneNote_messageGivesTheNoteBeforeThePageAndKeepsTheDifferences()
    {
        final List<RowCountDifference> differences = Arrays.asList(
                new RowCountDifference("ACCOUNT_AUDIT", 0, 3),
                new RowCountDifference("COUNTRY_CODE", 12, 0));
        final UnexpectedRowCountException exception =
                new UnexpectedRowCountException(differences);

        exception.addNote("The note.");

        assertThat(exception.getMessage())
                .as("The note follows every difference and its advice, and the page that covers"
                        + " the failure ends the message.")
                .isEqualTo(String.join(System.lineSeparator(),
                        "Row count check failed: 2 tables have a different row count after the"
                                + " teardown than before the setup.",
                        "  ACCOUNT_AUDIT  0 -> 3  (+3)  rows left behind",
                        "  COUNTRY_CODE  12 -> 0  (-12)  rows removed",
                        ROWS_LEFT_BEHIND_ADVICE, ROWS_REMOVED_ADVICE, EXCLUDE_ADVICE, "The note.",
                        SEE_THE_PAGE));
        assertThat(exception.getDifferences())
                .as("An exception with a note reports the differences it was built from.")
                .isEqualTo(differences);
    }

    @Test
    void testAddNote_twoNotes_messageGivesEachNoteOnALineOfItsOwnInTheOrderAdded()
    {
        final UnexpectedRowCountException exception = new UnexpectedRowCountException(
                Collections.singletonList(new RowCountDifference("ACCOUNT_AUDIT", 0, 3)));

        exception.addNote("The first note.");
        exception.addNote("The second note.");

        assertThat(exception.getMessage())
                .as("A later note follows the earlier one, and the page still ends the message.")
                .endsWith(String.join(System.lineSeparator(), EXCLUDE_ADVICE, "The first note.",
                        "The second note.", SEE_THE_PAGE));
    }

    @Test
    void testAddNote_aNote_toStringGivesTheMessageWithTheNote()
    {
        final UnexpectedRowCountException exception = new UnexpectedRowCountException(
                Collections.singletonList(new RowCountDifference("ACCOUNT_AUDIT", 0, 3)));

        exception.addNote("The note.");

        assertThat(exception.toString())
                .as("A stack trace starts with toString(), so it must show the note too.")
                .isEqualTo(UnexpectedRowCountException.class.getName() + ": "
                        + exception.getMessage())
                .contains("The note.");
    }

    @Test
    void testAddNote_nullNote_throwsNullPointerException()
    {
        final UnexpectedRowCountException exception = new UnexpectedRowCountException(
                Collections.singletonList(new RowCountDifference("ACCOUNT_AUDIT", 0, 3)));

        assertThatThrownBy(() -> exception.addNote(null))
                .as("A null note is a caller's mistake, which addNote() names.")
                .isInstanceOf(NullPointerException.class)
                .hasMessage("note");
    }

    @Test
    void testSerialization_roundTripWithANote_keepsTheNote() throws Exception
    {
        final UnexpectedRowCountException exception = new UnexpectedRowCountException(
                Collections.singletonList(new RowCountDifference("ACCOUNT_AUDIT", 0, 3)));
        exception.addNote("The note.");

        final UnexpectedRowCountException deserialized =
                (UnexpectedRowCountException) roundTrip(exception);

        assertThat(deserialized.getMessage())
                .as("A forked or remote test launcher that serializes the failure must get the"
                        + " note back with the message.")
                .isEqualTo(exception.getMessage())
                .contains("The note.");
    }

    @Test
    void testSerialization_roundTrip_keepsTheMessageAndTheDifferences() throws Exception
    {
        final List<RowCountDifference> differences = Arrays.asList(
                new RowCountDifference("ACCOUNT_AUDIT", 0, 3),
                new RowCountDifference("COUNTRY_CODE", 12, 0));
        final UnexpectedRowCountException exception =
                new UnexpectedRowCountException(differences);

        final UnexpectedRowCountException deserialized =
                (UnexpectedRowCountException) roundTrip(exception);

        assertThat(deserialized.getMessage())
                .as("Test infrastructure that serializes a failure, such as a forked or remote"
                        + " test launcher, must get the message back.")
                .isEqualTo(exception.getMessage());
        assertThat(deserialized.getDifferences())
                .as("The differences must survive serialization too.")
                .isEqualTo(differences);
        assertThatThrownBy(() -> deserialized.getDifferences().clear())
                .as("The differences stay unmodifiable after serialization.")
                .isInstanceOf(UnsupportedOperationException.class);
    }

    private static Object roundTrip(final Object original) throws Exception
    {
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ObjectOutputStream out = new ObjectOutputStream(bytes))
        {
            out.writeObject(original);
        }
        try (ObjectInputStream in =
                new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray())))
        {
            return in.readObject();
        }
    }
}
