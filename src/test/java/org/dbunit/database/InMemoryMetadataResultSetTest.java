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
 * Foundation, Inc., 51 Franklin Street, Fifth Floor, Boston, MA  02110-1301  USA
 *
 */

package org.dbunit.database;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.Test;

/**
 * Unit tests for {@link InMemoryMetadataResultSet}, focused on {@code merge()}'s handling of
 * closing multiple source result sets, and on {@code filter()} and {@code merge()} reading their
 * own results - {@code filter()}'s single-source row-selection behavior is already exercised via
 * {@link org.dbunit.ext.h2.H2MetadataHandlerTest}.
 *
 * @since 3.5.0
 */
class InMemoryMetadataResultSetTest
{
    @Test
    void testMerge_withOneSourceFailingToClose_stillClosesTheOthersAndRethrowsTheFirstFailure()
            throws SQLException
    {
        final ResultSet first = mockEmptyResultSet();
        final ResultSet second = mockEmptyResultSet();
        final SQLException closeFailure = new SQLException("boom");
        doThrow(closeFailure).when(second).close();
        final ResultSet third = mockEmptyResultSet();

        assertThatThrownBy(
                () -> InMemoryMetadataResultSet.merge(Arrays.asList(first, second, third)))
                        .as("the failure closing the middle source must still propagate.")
                        .isSameAs(closeFailure);

        verify(first).close();
        verify(second).close();
        verify(third).close();
    }

    @Test
    void testFilter_resultOfFilter_filtersAgain() throws SQLException
    {
        final ResultSet once =
                InMemoryMetadataResultSet.filter(mockRow("ACCOUNT", 7), row -> true);

        final ResultSet twice = InMemoryMetadataResultSet.filter(once,
                row -> "ACCOUNT".equals(row.getString("TABLE_NAME")));

        assertThat(twice.getMetaData().getColumnCount()).as("column count.").isEqualTo(2);
        assertThat(twice.next()).as("The second filter must keep the row.").isTrue();
        assertThat(twice.getString("TABLE_NAME")).as("text by name.").isEqualTo("ACCOUNT");
        assertThat(twice.getInt("DATA_TYPE")).as("number by name.").isEqualTo(7);
        assertThat(twice.next()).as("no second row.").isFalse();
    }

    @Test
    void testMerge_resultsOfFilter_mergesThem() throws SQLException
    {
        final ResultSet first =
                InMemoryMetadataResultSet.filter(mockRow("ACCOUNT", 7), row -> true);
        final ResultSet second =
                InMemoryMetadataResultSet.filter(mockRow("CUSTOMER", 9), row -> true);

        final ResultSet merged = InMemoryMetadataResultSet.merge(Arrays.asList(first, second));

        assertThat(merged.next()).as("first row present.").isTrue();
        assertThat(merged.getString("TABLE_NAME")).as("first row.").isEqualTo("ACCOUNT");
        assertThat(merged.next()).as("second row present.").isTrue();
        assertThat(merged.getString("TABLE_NAME")).as("second row.").isEqualTo("CUSTOMER");
        assertThat(merged.next()).as("no third row.").isFalse();
    }

    @Test
    void testGetObject_result_returnsTheValueAsTheSourceGaveIt() throws SQLException
    {
        final ResultSet result =
                InMemoryMetadataResultSet.filter(mockRow("ACCOUNT", 7), row -> true);

        assertThat(result.next()).as("row present.").isTrue();
        assertThat(result.getObject(2)).as("by index.").isEqualTo(7);
        assertThat(result.getObject("data_type")).as("by name.").isEqualTo(7);
    }

    @Test
    void testGetObject_typeGiven_throwsAsItIsNotSupported() throws SQLException
    {
        final ResultSet result =
                InMemoryMetadataResultSet.filter(mockRow("ACCOUNT", 7), row -> true);

        assertThat(result.next()).as("row present.").isTrue();
        assertThatThrownBy(() -> result.getObject(2, String.class))
                .as("The result set converts no value to a given type.")
                .isInstanceOf(UnsupportedOperationException.class)
                .hasMessage(
                        "InMemoryMetadataResultSet does not support getObject(int, Class)");
    }

    @Test
    void testGetColumnLabel_result_returnsTheLabelAsTheSourceGaveIt() throws SQLException
    {
        final ResultSet result =
                InMemoryMetadataResultSet.filter(mockRow("ACCOUNT", 7), row -> true);

        assertThat(result.getMetaData().getColumnLabel(1)).as("first label.")
                .isEqualTo("Table_Name");
    }

    /**
     * Mocks a result set with the columns {@code Table_Name} and {@code DATA_TYPE} and one row.
     */
    private static ResultSet mockRow(final String tableName, final int dataType)
            throws SQLException
    {
        final ResultSetMetaData metaData = mock(ResultSetMetaData.class);
        when(metaData.getColumnCount()).thenReturn(2);
        when(metaData.getColumnLabel(1)).thenReturn("Table_Name");
        when(metaData.getColumnLabel(2)).thenReturn("DATA_TYPE");

        final AtomicBoolean rowIsLeft = new AtomicBoolean(true);
        final ResultSet resultSet = mock(ResultSet.class);
        when(resultSet.getMetaData()).thenReturn(metaData);
        when(resultSet.next()).thenAnswer(invocation -> rowIsLeft.getAndSet(false));
        when(resultSet.getObject(1)).thenReturn(tableName);
        when(resultSet.getObject(2)).thenReturn(dataType);
        return resultSet;
    }

    private static ResultSet mockEmptyResultSet() throws SQLException
    {
        final ResultSetMetaData metaData = mock(ResultSetMetaData.class);
        when(metaData.getColumnCount()).thenReturn(0);
        final ResultSet resultSet = mock(ResultSet.class);
        when(resultSet.getMetaData()).thenReturn(metaData);
        when(resultSet.next()).thenReturn(false);
        return resultSet;
    }
}
