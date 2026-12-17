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

import java.util.HashMap;
import java.util.Map;

import org.dbunit.assertion.DbComparisonFailure;
import org.dbunit.assertion.comparer.value.ValueComparer;
import org.dbunit.assertion.comparer.value.ValueComparers;
import org.dbunit.database.IDatabaseConnection;
import org.dbunit.operation.DatabaseOperation;
import org.dbunit.util.fileloader.DataFileLoader;
import org.dbunit.util.fileloader.FlatXmlDataFileLoader;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Proves on each database that the expected file decides which rows
 * {@link DefaultPrepAndExpectedTestCase} compares with each other: it sorts both tables by the
 * columns that the file declares, in the order in which the file declares them.
 * <p>
 * The files hold 11 rows, so ids sorted as text are in another order than as numbers. The expected
 * files number the rows from 1, while the database holds ids from 41, inserted out of order, and
 * every other column is in an order of its own. {@code PK_TABLE} has the columns {@code PK0},
 * {@code PK1}, {@code PK2}, {@code NORMAL0}, and {@code NORMAL1}, in this order.
 */
class DefaultPrepAndExpectedTestCaseRowOrderIT
{
    private static final String ID_FIRST_IN_TABLE_PREP = "/xml/rowOrderIdFirstInTablePrep.xml";
    private static final String ID_FIRST_EXPECTED = "/xml/rowOrderIdFirstExpected.xml";
    private static final String ID_OMITTED_EXPECTED = "/xml/rowOrderIdOmittedExpected.xml";
    private static final String ID_THIRD_IN_TABLE_PREP = "/xml/rowOrderIdThirdInTablePrep.xml";
    private static final String ID_THIRD_IN_TABLE_EXPECTED =
            "/xml/rowOrderIdThirdInTableExpected.xml";

    private static final ValueComparer GREATER_THAN_OR_EQUAL =
            ValueComparers.isActualGreaterThanOrEqualToExpected;

    private final DataFileLoader dataFileLoader = new FlatXmlDataFileLoader();

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void testPostTest_numberedIdFirstWithGreaterThanOrEqual_passes(
            final boolean sortOnFilteredColumnsOnly) throws Exception
    {
        final DefaultPrepAndExpectedTestCase tc = makePreparedTestCase(ID_FIRST_IN_TABLE_PREP,
                ID_FIRST_EXPECTED, new String[] {"PK1"},
                makeComparers("PK0", GREATER_THAN_OR_EQUAL), sortOnFilteredColumnsOnly);

        assertThatCode(() -> tc.postTest())
                .as("The numbered ids must pair each expected row with its actual row.")
                .doesNotThrowAnyException();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void testPostTest_numberedIdFirstWithNotNull_passes(final boolean sortOnFilteredColumnsOnly)
            throws Exception
    {
        final DefaultPrepAndExpectedTestCase tc = makePreparedTestCase(ID_FIRST_IN_TABLE_PREP,
                ID_FIRST_EXPECTED, new String[] {"PK1"},
                makeComparers("PK0", ValueComparers.isActualNotNullValueComparer),
                sortOnFilteredColumnsOnly);

        assertThatCode(() -> tc.postTest())
                .as("The numbered ids must pair the rows whichever value comparer checks them.")
                .doesNotThrowAnyException();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void testPostTest_idOmitted_passes(final boolean sortOnFilteredColumnsOnly) throws Exception
    {
        final DefaultPrepAndExpectedTestCase tc = makePreparedTestCase(ID_FIRST_IN_TABLE_PREP,
                ID_OMITTED_EXPECTED, new String[] {"PK0", "PK1", "NORMAL0"}, null,
                sortOnFilteredColumnsOnly);

        assertThatCode(() -> tc.postTest())
                .as("The columns that the file omits must not order the actual rows.")
                .doesNotThrowAnyException();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void testPostTest_numberedIdFirstInTheFileOnly_passes(final boolean sortOnFilteredColumnsOnly)
            throws Exception
    {
        final Map<String, ValueComparer> comparers = makeComparers("PK2", GREATER_THAN_OR_EQUAL);
        comparers.put("PK0", GREATER_THAN_OR_EQUAL);
        final DefaultPrepAndExpectedTestCase tc = makePreparedTestCase(ID_THIRD_IN_TABLE_PREP,
                ID_THIRD_IN_TABLE_EXPECTED, new String[] {"PK1"}, comparers,
                sortOnFilteredColumnsOnly);

        assertThatCode(() -> tc.postTest())
                .as("The column order of the file must sort both tables, not the database's.")
                .doesNotThrowAnyException();
    }

    @Test
    void testPostTest_numberedIdsThatAreNotInTheOrderOfTheActualIds_fails() throws Exception
    {
        final DefaultPrepAndExpectedTestCase tc = makePreparedTestCase(ID_THIRD_IN_TABLE_PREP,
                ID_FIRST_EXPECTED, new String[] {"PK1", "PK2"},
                makeComparers("PK0", GREATER_THAN_OR_EQUAL), false);

        assertThatThrownBy(() -> tc.postTest())
                .as("PK0 holds the rows in the opposite order here, so the numbers of the file"
                        + " pair rows with different names, which must fail.")
                .isInstanceOf(DbComparisonFailure.class);
    }

    private static Map<String, ValueComparer> makeComparers(final String idColumn,
            final ValueComparer idComparer)
    {
        final Map<String, ValueComparer> comparers = new HashMap<>();
        comparers.put(idColumn, idComparer);
        comparers.put("NORMAL0", ValueComparers.isActualContainingExpectedStringValueComparer);
        return comparers;
    }

    private DefaultPrepAndExpectedTestCase makePreparedTestCase(final String prepFile,
            final String expectedFile, final String[] excludeColumns,
            final Map<String, ValueComparer> comparers, final boolean sortOnFilteredColumnsOnly)
            throws Exception
    {
        final VerifyTableDefinition definition = new VerifyTableDefinition("PK_TABLE",
                excludeColumns, null, comparers, sortOnFilteredColumnsOnly);
        final IDatabaseConnection connection = DatabaseEnvironment.getInstance().getConnection();
        final IDatabaseTester databaseTester = new DefaultDatabaseTester(connection);
        databaseTester.setTearDownOperation(DatabaseOperation.DELETE_ALL);
        final DefaultPrepAndExpectedTestCase tc =
                new DefaultPrepAndExpectedTestCase(dataFileLoader, databaseTester);
        tc.configureTest(new VerifyTableDefinition[] {definition}, new String[] {prepFile},
                new String[] {expectedFile});
        tc.preTest();
        return tc;
    }
}
