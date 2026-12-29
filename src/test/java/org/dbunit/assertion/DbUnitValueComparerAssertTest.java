/*
 *
 *  The DbUnit Database Testing Framework
 *  Copyright (C)2002-2008, DbUnit.org
 *
 *  This library is free software; you can redistribute it and/or
 *  modify it under the terms of the GNU Lesser General Public
 *  License as published by the Free Software Foundation; either
 *  version 2.1 of the License, or (at your option) any later version.
 *
 *  This library is distributed in the hope that it will be useful,
 *  but WITHOUT ANY WARRANTY; without even the implied warranty of
 *  MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the GNU
 *  Lesser General Public License for more details.
 *
 *  You should have received a copy of the GNU Lesser General Public
 *  License along with this library; if not, write to the Free Software
 *  Foundation, Inc., 59 Temple Place, Suite 330, Boston, MA  02111-1307  USA
 *
 */
package org.dbunit.assertion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

import org.dbunit.DatabaseUnitException;
import org.dbunit.assertion.comparer.value.ValueComparer;
import org.dbunit.assertion.comparer.value.ValueComparers;
import org.dbunit.dataset.Column;
import org.dbunit.dataset.DataSetBuilder;
import org.dbunit.dataset.DataSetException;
import org.dbunit.dataset.DefaultDataSet;
import org.dbunit.dataset.DefaultTable;
import org.dbunit.dataset.IDataSet;
import org.dbunit.dataset.ITable;
import org.dbunit.dataset.datatype.DataType;
import org.dbunit.dataset.datatype.TypeCastException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Unit tests for {@link DbUnitValueComparerAssert} using in-memory datasets.
 */
class DbUnitValueComparerAssertTest
{
    private final DbUnitValueComparerAssert assertion = new DbUnitValueComparerAssert();

    // -------------------------------------------------------------------------
    // assertWithValueComparer(ITable, ITable) — default comparer
    // -------------------------------------------------------------------------

    @Test
    void testAssertWithValueComparer_withIdenticalTables_doesNotThrow()
            throws DatabaseUnitException
    {
        final IDataSet ds = new DataSetBuilder()
                .table("T").columns("ID", "NAME")
                .row(1, "Alice")
                .build();

        final ITable table = ds.getTable("T");

        // Same instance — fast path skips comparison
        assertion.assertWithValueComparer(table, table);
    }

    @Test
    void testAssertWithValueComparer_withEqualTables_doesNotThrow()
            throws DatabaseUnitException
    {
        final IDataSet expected = new DataSetBuilder()
                .table("T").columns("ID", "NAME")
                .row(1, "Alice")
                .build();

        final IDataSet actual = new DataSetBuilder()
                .table("T").columns("ID", "NAME")
                .row(1, "Alice")
                .build();

        assertion.assertWithValueComparer(expected.getTable("T"), actual.getTable("T"));
    }

    @Test
    void testAssertWithValueComparer_withMismatch_throwsError()
            throws DatabaseUnitException
    {
        final IDataSet expected = new DataSetBuilder()
                .table("T").columns("ID", "NAME")
                .row(1, "Alice")
                .build();

        final IDataSet actual = new DataSetBuilder()
                .table("T").columns("ID", "NAME")
                .row(1, "Bob")
                .build();

        assertThatThrownBy(() -> assertion.assertWithValueComparer(
                expected.getTable("T"), actual.getTable("T")))
                        .as("value mismatch throws.")
                        .isInstanceOf(Error.class);
    }

    // -------------------------------------------------------------------------
    // assertWithValueComparer(ITable, ITable, ValueComparer)
    // -------------------------------------------------------------------------

    @Test
    void testAssertWithValueComparer_withIsEqualComparer_andMatchingValues_doesNotThrow()
            throws DatabaseUnitException
    {
        final IDataSet expected = new DataSetBuilder()
                .table("T").columns("ID", "NAME")
                .row(1, "Alice")
                .build();

        final IDataSet actual = new DataSetBuilder()
                .table("T").columns("ID", "NAME")
                .row(1, "Alice")
                .build();

        assertion.assertWithValueComparer(
                expected.getTable("T"), actual.getTable("T"),
                ValueComparers.isActualEqualToExpected);
    }

    @Test
    void testAssertWithValueComparer_withNeverFailsComparer_andMismatch_doesNotThrow()
            throws DatabaseUnitException
    {
        final IDataSet expected = new DataSetBuilder()
                .table("T").columns("ID", "NAME")
                .row(1, "Alice")
                .build();

        final IDataSet actual = new DataSetBuilder()
                .table("T").columns("ID", "NAME")
                .row(1, "Bob")
                .build();

        // neverFails comparer always returns null (no failure) — no exception expected
        assertion.assertWithValueComparer(
                expected.getTable("T"), actual.getTable("T"),
                ValueComparers.neverFails);
    }

    // -------------------------------------------------------------------------
    // assertWithValueComparer(ITable, ITable, ValueComparer, Map<String,ValueComparer>)
    // -------------------------------------------------------------------------

    @Test
    void testAssertWithValueComparer_withColumnSpecificComparer_usesColumnComparer()
            throws DatabaseUnitException
    {
        final IDataSet expected = new DataSetBuilder()
                .table("T").columns("ID", "NAME")
                .row(1, "Alice")
                .build();

        final IDataSet actual = new DataSetBuilder()
                .table("T").columns("ID", "NAME")
                .row(1, "SomethingElse")
                .build();

        final Map<String, ValueComparer> columnComparers = new HashMap<>();
        // Override NAME column to never fail
        columnComparers.put("NAME", ValueComparers.neverFails);

        // ID uses the default (equality), NAME uses neverFails — should pass
        assertion.assertWithValueComparer(
                expected.getTable("T"), actual.getTable("T"),
                ValueComparers.isActualEqualToExpected, columnComparers);
    }

    @Test
    void testAssertWithValueComparer_withEmptyColumnComparersMap_usesDefaultComparer()
            throws DatabaseUnitException
    {
        final IDataSet expected = new DataSetBuilder()
                .table("T").columns("ID", "NAME")
                .row(1, "Alice")
                .build();

        final IDataSet actual = new DataSetBuilder()
                .table("T").columns("ID", "NAME")
                .row(1, "Alice")
                .build();

        assertion.assertWithValueComparer(
                expected.getTable("T"), actual.getTable("T"),
                ValueComparers.isActualEqualToExpected, new HashMap<>());
    }

    // -------------------------------------------------------------------------
    // assertWithValueComparer(ITable, ITable, Column[], ValueComparer, Map)
    // -------------------------------------------------------------------------

    @Test
    void testAssertWithValueComparer_withAdditionalColumnInfo_andMismatch_throwsError()
            throws DatabaseUnitException
    {
        final IDataSet expected = new DataSetBuilder()
                .table("T").columns("ID", "NAME")
                .row(1, "Alice")
                .build();

        final IDataSet actual = new DataSetBuilder()
                .table("T").columns("ID", "NAME")
                .row(1, "Wrong")
                .build();

        final Column[] additionalInfo = new Column[] {new Column("ID", DataType.UNKNOWN)};

        assertThatThrownBy(() -> assertion.assertWithValueComparer(
                expected.getTable("T"), actual.getTable("T"),
                additionalInfo,
                ValueComparers.isActualEqualToExpected,
                new HashMap<>()))
                        .as("mismatch with additional info throws.")
                        .isInstanceOf(Error.class);
    }

    // -------------------------------------------------------------------------
    // assertWithValueComparer(IDataSet, IDataSet) — default comparer
    // -------------------------------------------------------------------------

    @Test
    void testAssertWithValueComparer_withIdenticalDataSets_doesNotThrow()
            throws DatabaseUnitException
    {
        final IDataSet ds = new DataSetBuilder()
                .table("T").columns("ID", "NAME")
                .row(1, "Alice")
                .build();

        // Same instance — fast path
        assertion.assertWithValueComparer(ds, ds);
    }

    @Test
    void testAssertWithValueComparer_withEqualDataSets_doesNotThrow()
            throws DatabaseUnitException
    {
        final IDataSet expected = new DataSetBuilder()
                .table("T").columns("ID", "NAME")
                .row(1, "Alice")
                .build();

        final IDataSet actual = new DataSetBuilder()
                .table("T").columns("ID", "NAME")
                .row(1, "Alice")
                .build();

        assertion.assertWithValueComparer(expected, actual);
    }

    @Test
    void testAssertWithValueComparer_withDifferentDataSetValues_throwsError()
            throws DatabaseUnitException
    {
        final IDataSet expected = new DataSetBuilder()
                .table("T").columns("ID", "NAME")
                .row(1, "Alice")
                .build();

        final IDataSet actual = new DataSetBuilder()
                .table("T").columns("ID", "NAME")
                .row(1, "Wrong")
                .build();

        assertThatThrownBy(() -> assertion.assertWithValueComparer(expected, actual))
                .as("dataset value mismatch throws.")
                .isInstanceOf(Error.class);
    }

    // -------------------------------------------------------------------------
    // assertWithValueComparer(IDataSet, IDataSet, ValueComparer)
    // -------------------------------------------------------------------------

    @Test
    void testAssertWithValueComparer_withDataSetAndNeverFailsComparer_andMismatch_doesNotThrow()
            throws DatabaseUnitException
    {
        final IDataSet expected = new DataSetBuilder()
                .table("T").columns("ID", "NAME")
                .row(1, "Alice")
                .build();

        final IDataSet actual = new DataSetBuilder()
                .table("T").columns("ID", "NAME")
                .row(1, "Bob")
                .build();

        assertion.assertWithValueComparer(expected, actual, ValueComparers.neverFails);
    }

    // -------------------------------------------------------------------------
    // assertWithValueComparer(IDataSet, IDataSet, ValueComparer, Map<String,Map>)
    // -------------------------------------------------------------------------

    @Test
    void testAssertWithValueComparer_withTableColumnComparers_usesColumnSpecificComparer()
            throws DatabaseUnitException
    {
        final IDataSet expected = new DataSetBuilder()
                .table("T").columns("ID", "NAME")
                .row(1, "Alice")
                .build();

        final IDataSet actual = new DataSetBuilder()
                .table("T").columns("ID", "NAME")
                .row(1, "Different")
                .build();

        final Map<String, ValueComparer> columnComparers = new HashMap<>();
        columnComparers.put("NAME", ValueComparers.neverFails);

        final Map<String, Map<String, ValueComparer>> tableColumnComparers = new HashMap<>();
        tableColumnComparers.put("T", columnComparers);

        // ID must match (equality), NAME uses neverFails
        assertion.assertWithValueComparer(expected, actual,
                ValueComparers.isActualEqualToExpected, tableColumnComparers);
    }

    @Test
    void testAssertWithValueComparer_columnKeyInAnotherCase_usesItsComparer() throws Exception
    {
        final Map<String, ValueComparer> comparers =
                Collections.singletonMap("name", ValueComparers.isActualNotEqualToExpected);

        assertThatCode(() -> assertion.assertWithValueComparer(accountTable("Alice"),
                accountTable("Bob"), ValueComparers.isActualEqualToExpected, comparers))
                        .as("The key 'name' must match the column NAME, so its comparer accepts"
                                + " the different values.")
                        .doesNotThrowAnyException();
    }

    @Test
    void testAssertWithValueComparer_columnKeysThatDifferOnlyInCase_throwsIllegalArgumentException()
            throws Exception
    {
        final Map<String, ValueComparer> comparers = new HashMap<>();
        comparers.put("NAME", ValueComparers.isActualNotEqualToExpected);
        comparers.put("name", ValueComparers.isActualEqualToExpected);
        final ITable expected = emptyAccountTable();
        final ITable actual = emptyAccountTable();

        assertThatThrownBy(() -> assertion.assertWithValueComparer(expected, actual,
                ValueComparers.isActualEqualToExpected, comparers))
                        .as("Two keys that name one column must fail, even for a table without"
                                + " rows, instead of leaving one comparer unused.")
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessageContaining("columnValueComparers for table account")
                        .hasMessageContaining("'NAME'")
                        .hasMessageContaining("'name'");
    }

    @Test
    void testAssertWithValueComparer_columnKeysOfOneTableThatDifferOnlyInCase_namesTheTable()
            throws Exception
    {
        final Map<String, ValueComparer> columnComparers = new HashMap<>();
        columnComparers.put("NAME", ValueComparers.isActualNotEqualToExpected);
        columnComparers.put("name", ValueComparers.isActualEqualToExpected);
        final Map<String, Map<String, ValueComparer>> comparers = new HashMap<>();
        comparers.put("account", columnComparers);
        final IDataSet expected = new DefaultDataSet(accountTable("Alice"));
        final IDataSet actual = new DefaultDataSet(accountTable("Alice"));

        assertThatThrownBy(() -> assertion.assertWithValueComparer(expected, actual,
                ValueComparers.isActualEqualToExpected, comparers))
                        .as("The failure must name the table, as a dataset can have comparers"
                                + " for many.")
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessageContaining("columnValueComparers for table account");
    }

    @Test
    void testAssertWithValueComparer_nullKey_ignoresIt() throws Exception
    {
        final Map<String, ValueComparer> comparers = new HashMap<>();
        comparers.put(null, ValueComparers.isActualEqualToExpected);
        comparers.put("name", ValueComparers.isActualNotEqualToExpected);

        assertThatCode(() -> assertion.assertWithValueComparer(accountTable("Alice"),
                accountTable("Bob"), ValueComparers.isActualEqualToExpected, comparers))
                        .as("A null key names no column, so it must not fail the assertion.")
                        .doesNotThrowAnyException();
    }

    @Test
    void testAssertWithValueComparer_mapThatSuppliesADefault_usesTheDefault() throws Exception
    {
        final Map<String, ValueComparer> comparers = new HashMap<String, ValueComparer>()
        {
            private static final long serialVersionUID = 1L;

            @Override
            public ValueComparer get(final Object columnName)
            {
                return getOrDefault(columnName, ValueComparers.isActualNotEqualToExpected);
            }
        };
        comparers.put("id", ValueComparers.isActualEqualToExpected);

        assertThatCode(() -> assertion.assertWithValueComparer(accountTable("Alice"),
                accountTable("Bob"), ValueComparers.isActualEqualToExpected, comparers))
                        .as("The comparer that the map returns for a column without a key must"
                                + " still compare that column.")
                        .doesNotThrowAnyException();
    }

    @ParameterizedTest
    @ValueSource(strings = {"account", "Account", "ACCOUNT"})
    void testAssertWithValueComparer_tableKeyInAnyCase_usesItsComparers(final String tableKey)
            throws Exception
    {
        final IDataSet expected = new DefaultDataSet(accountTable("Alice"));
        final IDataSet actual = new DefaultDataSet(accountTable("Bob"));
        final Map<String, Map<String, ValueComparer>> comparers = Collections.singletonMap(
                tableKey,
                Collections.singletonMap("NAME", ValueComparers.isActualNotEqualToExpected));

        assertThatCode(() -> assertion.assertWithValueComparer(expected, actual,
                ValueComparers.isActualEqualToExpected, comparers))
                        .as("The key must match the table 'account' in any case, its own"
                                + " included, as the dataset ignores the case of table names.")
                        .doesNotThrowAnyException();
    }

    @Test
    void testAssertWithValueComparer_tableKeysThatDifferOnlyInCase_throwsIllegalArgumentException()
            throws Exception
    {
        final IDataSet expected = new DefaultDataSet(accountTable("Alice"));
        final IDataSet actual = new DefaultDataSet(accountTable("Alice"));
        final Map<String, Map<String, ValueComparer>> comparers = new HashMap<>();
        comparers.put("ACCOUNT", Collections.emptyMap());
        comparers.put("account", Collections.emptyMap());

        assertThatThrownBy(() -> assertion.assertWithValueComparer(expected, actual,
                ValueComparers.isActualEqualToExpected, comparers))
                        .as("Two keys that name one table must fail, instead of leaving the"
                                + " comparers of one unused.")
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessageContaining("tableColumnValueComparers")
                        .hasMessageContaining("'ACCOUNT'")
                        .hasMessageContaining("'account'");
    }

    @Test
    void testAssertWithValueComparer_caseSensitiveTableNames_matchesTheTableKeyExactly()
            throws Exception
    {
        final DefaultDataSet expected = new DefaultDataSet(true);
        expected.addTable(accountTable("Alice"));
        final DefaultDataSet actual = new DefaultDataSet(true);
        actual.addTable(accountTable("Bob"));
        final Map<String, Map<String, ValueComparer>> comparers = new HashMap<>();
        comparers.put("ACCOUNT",
                Collections.singletonMap("NAME", ValueComparers.isActualEqualToExpected));
        comparers.put("account",
                Collections.singletonMap("NAME", ValueComparers.isActualNotEqualToExpected));

        assertThatCode(() -> assertion.assertWithValueComparer(expected, actual,
                ValueComparers.isActualEqualToExpected, comparers))
                        .as("In a dataset with case-sensitive table names, 'ACCOUNT' and"
                                + " 'account' are two tables, so each key must match only its"
                                + " own.")
                        .doesNotThrowAnyException();
    }

    private static ITable accountTable(final String name) throws DataSetException
    {
        final DefaultTable table = emptyAccountTable();
        table.addRow(new Object[] {1, name});
        return table;
    }

    private static DefaultTable emptyAccountTable()
    {
        final Column[] columns = {new Column("ID", DataType.INTEGER),
                new Column("NAME", DataType.VARCHAR)};
        return new DefaultTable("account", columns);
    }

    @Test
    void testAssertWithValueComparer_withMultipleTablesAndMismatchInOne_throwsError()
            throws DatabaseUnitException
    {
        final IDataSet expected = new DataSetBuilder()
                .table("A").columns("VAL").row("same")
                .table("B").columns("VAL").row("expected")
                .build();

        final IDataSet actual = new DataSetBuilder()
                .table("A").columns("VAL").row("same")
                .table("B").columns("VAL").row("different")
                .build();

        assertThatThrownBy(() -> assertion.assertWithValueComparer(expected, actual,
                ValueComparers.isActualEqualToExpected, null))
                        .as("mismatch in one table throws.")
                        .isInstanceOf(Error.class);
    }

    @Test
    void testAssertWithValueComparer_withDiffCollectingHandler_collectsDifference()
            throws DatabaseUnitException
    {
        final IDataSet expected = new DataSetBuilder()
                .table("T").columns("ID", "NAME")
                .row(1, "Alice")
                .build();

        final IDataSet actual = new DataSetBuilder()
                .table("T").columns("ID", "NAME")
                .row(1, "Wrong")
                .build();

        final DiffCollectingFailureHandler handler = new DiffCollectingFailureHandler();

        assertion.assertWithValueComparer(expected.getTable("T"), actual.getTable("T"),
                handler, ValueComparers.isActualEqualToExpected, null);

        assertThat(handler.getDiffList()).as("one difference collected.").hasSize(1);

        final Difference diff = (Difference) handler.getDiffList().get(0);
        assertThat(diff.getColumnName()).as("column name.").isEqualTo("NAME");
        assertThat(diff.getExpectedValue()).as("expected value.").isEqualTo("Alice");
        assertThat(diff.getActualValue()).as("actual value.").isEqualTo("Wrong");
    }

    @Test
    void testAssertWithValueComparer_expectedCellHasNoValue_messageSaysNoValue() throws Exception
    {
        final Column[] columns = {new Column("NAME", DataType.VARCHAR)};
        final DefaultTable expected = new DefaultTable("ACCOUNT", columns);
        expected.addRow(new Object[] {ITable.NO_VALUE});
        final DefaultTable actual = new DefaultTable("ACCOUNT", columns);
        actual.addRow(new Object[] {"Ann"});

        assertThatThrownBy(() -> assertion.assertWithValueComparer(expected, actual,
                ValueComparers.isActualEqualToExpected))
                        .as("The message must say that the expected table has no value there.")
                        .isInstanceOf(Error.class).hasMessageContaining("Ann")
                        .hasMessageContaining("no value")
                        .hasMessageNotContaining("java.lang.Object");
    }

    // -------------------------------------------------------------------------
    // a comparer that throws
    // -------------------------------------------------------------------------

    @Test
    void testAssertWithValueComparer_textInANumericColumn_throwsNamingTheTableRowAndColumn()
            throws DatabaseUnitException
    {
        final DefaultTable expected = makeAccountTable(DataType.UNKNOWN, "1", "1O");
        final DefaultTable actual = makeAccountTable(DataType.BIGINT, 1L, 2L);

        assertThatThrownBy(() -> assertion.assertWithValueComparer(expected, actual,
                ValueComparers.isActualGreaterThanOrEqualToExpected))
                        .as("The error should say where the value is that the comparer cannot"
                                + " compare.")
                        .isExactlyInstanceOf(TypeCastException.class)
                        .hasMessage("Could not compare the values (table=ACCOUNT, row=1, col=ID):"
                                + " Unable to typecast value <1O> of type <java.lang.String> to"
                                + " BIGINT: the value is not a number")
                        .hasCauseInstanceOf(TypeCastException.class);
    }

    @Test
    void testAssertEquals_textInANumericColumn_throwsATypeCastExceptionNamingThePlace()
            throws DatabaseUnitException
    {
        final DefaultTable expected = makeAccountTable(DataType.UNKNOWN, "1", "1O");
        final DefaultTable actual = makeAccountTable(DataType.BIGINT, 1L, 2L);

        assertThatThrownBy(() -> new DbUnitAssert().assertEquals(expected, actual))
                .as("A test that uses no comparer should get the type of error that it got before"
                        + " 3.7.0.")
                .isExactlyInstanceOf(TypeCastException.class)
                .hasMessageStartingWith("Could not compare the values (table=ACCOUNT, row=1, col=ID):");
    }

    @Test
    void testAssertWithValueComparer_comparerThrowsADataSetException_throwsADataSetException()
            throws DatabaseUnitException
    {
        final DefaultTable expected = makeAccountTable(DataType.BIGINT, 1L);
        final DefaultTable actual = makeAccountTable(DataType.BIGINT, 1L);
        final DataSetException comparerFailure = new DataSetException("No such unit.");
        final ValueComparer failingComparer = (expectedTable, actualTable, rowNum, columnName,
                dataType, expectedValue, actualValue) -> {
            throw comparerFailure;
        };

        assertThatThrownBy(() -> assertion.assertWithValueComparer(expected, actual,
                failingComparer))
                        .as("Code that catches a DataSetException should still catch the error.")
                        .isExactlyInstanceOf(DataSetException.class)
                        .hasMessage("Could not compare the values (table=ACCOUNT, row=0, col=ID):"
                                + " No such unit.")
                        .hasCause(comparerFailure);
    }

    @Test
    void testAssertWithValueComparer_comparerThrowsADatabaseUnitException_keepsItAsTheCause()
            throws DatabaseUnitException
    {
        final DefaultTable expected = makeAccountTable(DataType.BIGINT, 1L);
        final DefaultTable actual = makeAccountTable(DataType.BIGINT, 1L);
        final DatabaseUnitException comparerFailure = new DatabaseUnitException("No such unit.");
        final ValueComparer failingComparer = (expectedTable, actualTable, rowNum, columnName,
                dataType, expectedValue, actualValue) -> {
            throw comparerFailure;
        };

        assertThatThrownBy(() -> assertion.assertWithValueComparer(expected, actual,
                failingComparer))
                        .as("The error of a user's own comparer should say where the values are,"
                                + " too.")
                        .hasMessage("Could not compare the values (table=ACCOUNT, row=0, col=ID):"
                                + " No such unit.")
                        .hasCause(comparerFailure);
    }

    @Test
    void testAssertWithValueComparer_comparerThrowsARuntimeException_throwsThatException()
            throws DatabaseUnitException
    {
        final DefaultTable expected = makeAccountTable(DataType.BIGINT, 1L);
        final DefaultTable actual = makeAccountTable(DataType.BIGINT, 1L);
        final RuntimeException comparerFailure = new IllegalStateException("A bug.");
        final ValueComparer failingComparer = (expectedTable, actualTable, rowNum, columnName,
                dataType, expectedValue, actualValue) -> {
            throw comparerFailure;
        };

        assertThatThrownBy(() -> assertion.assertWithValueComparer(expected, actual,
                failingComparer))
                        .as("A runtime exception is no failure to compare the values, so it"
                                + " should stay as it is.")
                        .isSameAs(comparerFailure);
    }

    private static DefaultTable makeAccountTable(final DataType idType, final Object... ids)
            throws DataSetException
    {
        final Column[] columns = {new Column("ID", idType)};
        final DefaultTable table = new DefaultTable("ACCOUNT", columns);
        for (final Object id : ids)
        {
            table.addRow(new Object[] {id});
        }
        return table;
    }
}
