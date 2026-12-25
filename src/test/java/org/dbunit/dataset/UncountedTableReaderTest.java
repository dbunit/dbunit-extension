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
package org.dbunit.dataset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Types;

import org.dbunit.dataset.datatype.DataType;
import org.dbunit.dataset.datatype.StringDataType;
import org.dbunit.dataset.filter.DefaultColumnFilter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Unit tests for {@link UncountedTableReader}.
 */
class UncountedTableReaderTest
{
    private static final Column[] COLUMNS =
            {new Column("CONTENT", DataType.CLOB), new Column("ID", DataType.INTEGER)};

    @Test
    void testCountRows_callerReadSomeRows_readsASmallColumnOfTheOthers() throws Exception
    {
        final ReadRecordingTable table = new ReadRecordingTable(makeAccounts(4));

        final int rowCount = new UncountedTableReader(table).countRows(2);

        assertThat(rowCount).as("The count has the rows that the caller read.").isEqualTo(4);
        assertThat(table.getReads()).as("A large object is no value to count by.")
                .containsExactly("ID 2", "ID 3");
    }

    @ParameterizedTest
    @ValueSource(ints = {Types.BLOB, Types.CLOB, Types.NCLOB, Types.LONGVARBINARY,
            Types.LONGVARCHAR, Types.LONGNVARCHAR, Types.SQLXML})
    void testCountRows_firstColumnIsALargeObject_readsTheOtherColumn(final int sqlType)
            throws Exception
    {
        final DataType largeType = new StringDataType("LARGE", sqlType);
        final Column[] columns =
                {new Column("CONTENT", largeType), new Column("ID", DataType.INTEGER)};
        final DefaultTable accounts = new DefaultTable("ACCOUNT", columns);
        accounts.addRow(new Object[] {"content", 1});
        final ReadRecordingTable table = new ReadRecordingTable(accounts);

        new UncountedTableReader(table).countRows(0);

        assertThat(table.getReads()).as("A large object is no value to count by.")
                .containsExactly("ID 0");
    }

    @Test
    void testCountRows_severalFiltersLeaveNoColumn_readsAColumnThatTheyHide() throws Exception
    {
        final ReadRecordingTable table = new ReadRecordingTable(makeAccounts(2));
        final ITable withoutId =
                DefaultColumnFilter.excludedColumnsTable(table, new String[] {"ID"});
        final ITable withoutColumns =
                DefaultColumnFilter.excludedColumnsTable(withoutId, new String[] {"CONTENT"});
        final ITable filteredAgain =
                DefaultColumnFilter.excludedColumnsTable(withoutColumns, new String[0]);

        final int rowCount = new UncountedTableReader(filteredAgain).countRows(0);

        assertThat(rowCount).as("A filter hides columns, and not rows.").isEqualTo(2);
        assertThat(table.getReads()).as("The innermost filter that has a column gives it.")
                .containsExactly("CONTENT 0", "CONTENT 1");
    }

    @Test
    void testCountRows_tableCannotReadItsRows_failsNamingTheReason() throws Exception
    {
        final ITable part = new ForwardOnlyTable(makeAccounts(2));
        final ITable table = new CompositeTable(part, new ForwardOnlyTable(makeAccounts(2)));
        final UncountedTableReader reader = new UncountedTableReader(table);

        assertThatThrownBy(() -> reader.countRows(0))
                .as("The table itself fails without a message.")
                .isInstanceOf(UnsupportedOperationException.class)
                .hasMessage("dbUnit cannot read the rows to count them");
    }

    @Test
    void testCountRows_compositeTableWithoutAColumn_failsNamingTheReason() throws Exception
    {
        final Column[] noColumns = {};
        final ITable part = new ForwardOnlyTable(new DefaultTable("ACCOUNT", noColumns));
        final ITable otherPart = new ForwardOnlyTable(new DefaultTable("ACCOUNT", noColumns));
        final ITable table = new CompositeTable(part, otherPart);
        final UncountedTableReader reader = new UncountedTableReader(table);

        assertThatThrownBy(() -> reader.countRows(0))
                .as("The table itself fails without a message.")
                .isInstanceOf(UnsupportedOperationException.class)
                .hasMessage("the table has no column to read");
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 1, 2})
    void testReadRows_noMoreRowsThanTheMaximum_returnsAllRows(final int rowCount) throws Exception
    {
        final ITable table = new ForwardOnlyTable(makeAccounts(rowCount));

        final ITable rows = new UncountedTableReader(table).readRows(COLUMNS, 2);

        assertThat(rows.getRowCount()).as("The caller can sort all rows.").isEqualTo(rowCount);
        for (int row = 0; row < rowCount; row++)
        {
            assertThat(rows.getValue(row, "CONTENT")).as("The copy has each value of its source.")
                    .isEqualTo("content " + row);
            assertThat(rows.getValue(row, "ID")).as("The copy has each value of its source.")
                    .isEqualTo(row);
        }
    }

    @Test
    void testReadRows_moreRowsThanTheMaximum_returnsOnlyTheRowCount() throws Exception
    {
        final ReadRecordingTable table = new ReadRecordingTable(makeAccounts(4));

        final ITable rows = new UncountedTableReader(table).readRows(COLUMNS, 1);

        assertThat(rows.getRowCount()).as("The failure of the comparison needs the row count.")
                .isEqualTo(4);
        assertThat(table.getReads()).as("The other rows can be too large for the memory.")
                .containsExactly("CONTENT 0", "ID 0", "ID 1", "ID 2", "ID 3");
        assertThatThrownBy(() -> rows.getValue(0, "ID"))
                .as("A part of the rows must not look like all of them.")
                .isInstanceOf(DataSetException.class)
                .hasMessage("Could not read the row 0 (table=ACCOUNT), as the table has more rows"
                        + " than expected, and dbUnit only counted them.");
    }

    private static ITable makeAccounts(final int rowCount) throws Exception
    {
        final DefaultTable table = new DefaultTable("ACCOUNT", COLUMNS);
        for (int row = 0; row < rowCount; row++)
        {
            table.addRow(new Object[] {"content " + row, row});
        }
        return table;
    }
}
