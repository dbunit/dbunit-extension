/*
 *
 * The DbUnit Database Testing Framework
 * Copyright (C)2002-2008, DbUnit.org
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

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.dbunit.assertion.DbComparisonFailure;
import org.dbunit.database.IDatabaseConnection;
import org.dbunit.operation.DatabaseOperation;
import org.dbunit.util.fileloader.DataFileLoader;
import org.dbunit.util.fileloader.FlatXmlDataFileLoader;
import org.junit.jupiter.api.Test;

/**
 * Proves that {@link DefaultPrepAndExpectedTestCase} lines up the rows of a
 * table whose generated primary key is the first column and whose expected
 * table omits that key, whichever order the rows were inserted in.
 * <p>
 * When production code inserts the rows in an order uncorrelated with their
 * data - for example Hibernate reordering a batch insert - the database
 * assigns identity values in that same uncorrelated order. A sort of the
 * actual table by its identity column would then compare same-data rows
 * against the wrong counterpart.
 * {@link DefaultPrepAndExpectedTestCase#verifyData} sorts both tables by the
 * columns that the expected table declares, so the omitted identity column
 * never participates in the sort, with or without
 * {@link VerifyTableDefinition#setSortOnFilteredColumnsOnly(boolean)}.
 * <p>
 * Tracked as GitHub issue #672 "PrepAndExpectedTestCase should only sort on
 * filtered columns" (bug report), with companion feature request #676 "Allow
 * PrepAndExpectedTestCase to sort only on filtered columns instead of all
 * columns" - this class's fix.
 *
 * @author Jeff Jensen jeffjensen AT users.sourceforge.net
 * @since 3.5.0
 */
class DefaultPrepAndExpectedTestCaseGeneratedIdRowOrderIT
{
    private static final String IDENTITY_TABLE_NAME = "IDENTITY_TABLE";
    private static final String IDENTITY_TABLE_ID_COLUMN =
            "IDENTITY_TABLE_ID";

    private static final String PREP_DATA_FILE_NAME =
            "/xml/generatedIdRowOrderPrep.xml";
    private static final String EXPECTED_MATCH_DATA_FILE_NAME =
            "/xml/generatedIdRowOrderExpectedMatch.xml";
    private static final String EXPECTED_MISMATCH_DATA_FILE_NAME =
            "/xml/generatedIdRowOrderExpectedMismatch.xml";

    private final DataFileLoader dataFileLoader = new FlatXmlDataFileLoader();

    @Test
    void testVerifyData_defaultSort_rowsInsertedInDifferentOrderButSameData_doesNotThrow()
            throws Exception
    {
        final DefaultPrepAndExpectedTestCase tc = makeTestCase();
        tc.configureTest(makeVerifyTableDefinitions(false),
                new String[] {PREP_DATA_FILE_NAME},
                new String[] {EXPECTED_MATCH_DATA_FILE_NAME});
        tc.preTest();

        // Both sides hold the same two rows, only their insertion/generated-ID
        // order differs. The expected file omits the identity column, so it
        // orders neither table.
        assertThatCode(() -> tc.postTest())
                .as("Expected the default sort to leave out the identity"
                        + " column, which the expected file omits, so"
                        + " tc.postTest() does not throw, but it did.")
                .doesNotThrowAnyException();
    }

    @Test
    void testVerifyData_sortOnFilteredColumnsOnly_rowsInsertedInDifferentOrderButSameData_doesNotThrow()
            throws Exception
    {
        final DefaultPrepAndExpectedTestCase tc = makeTestCase();
        tc.configureTest(makeVerifyTableDefinitions(true),
                new String[] {PREP_DATA_FILE_NAME},
                new String[] {EXPECTED_MATCH_DATA_FILE_NAME});
        tc.preTest();

        // sortOnFilteredColumnsOnly also leaves the identity column out of the
        // sort of both sides, so same-data rows line up regardless of
        // insertion order and the comparison passes.
        assertThatCode(() -> tc.postTest())
                .as("Expected sortOnFilteredColumnsOnly=true to leave out the"
                        + " identity column, so tc.postTest() does not throw,"
                        + " but it did.")
                .doesNotThrowAnyException();
    }

    @Test
    void testVerifyData_sortOnFilteredColumnsOnly_rowsWithGenuineDataMismatch_throwsDbComparisonFailure()
            throws Exception
    {
        final DefaultPrepAndExpectedTestCase tc = makeTestCase();
        tc.configureTest(makeVerifyTableDefinitions(true),
                new String[] {PREP_DATA_FILE_NAME},
                new String[] {EXPECTED_MISMATCH_DATA_FILE_NAME});
        tc.preTest();

        // Control case: sortOnFilteredColumnsOnly=true must not mask a
        // genuine data mismatch (not just a row order difference).
        assertThatThrownBy(() -> tc.postTest())
                .as("Expected tc.postTest() to throw DbComparisonFailure for"
                        + " genuinely mismatched data even with"
                        + " sortOnFilteredColumnsOnly=true, but it didn't.")
                .isInstanceOf(DbComparisonFailure.class);
    }

    private VerifyTableDefinition[] makeVerifyTableDefinitions(
            final boolean sortOnFilteredColumnsOnly)
    {
        final VerifyTableDefinition identityTable = new VerifyTableDefinition(
                IDENTITY_TABLE_NAME, new String[] {IDENTITY_TABLE_ID_COLUMN});
        identityTable
                .setSortOnFilteredColumnsOnly(sortOnFilteredColumnsOnly);
        return new VerifyTableDefinition[] {identityTable};
    }

    private DefaultPrepAndExpectedTestCase makeTestCase() throws Exception
    {
        return new DefaultPrepAndExpectedTestCase(dataFileLoader,
                makeDatabaseTester());
    }

    private IDatabaseTester makeDatabaseTester() throws Exception
    {
        final DatabaseEnvironment dbEnv = DatabaseEnvironment.getInstance();
        final IDatabaseConnection connection = dbEnv.getConnection();
        final IDatabaseTester databaseTester =
                new DefaultDatabaseTester(connection);
        databaseTester.setTearDownOperation(DatabaseOperation.DELETE_ALL);
        return databaseTester;
    }
}
