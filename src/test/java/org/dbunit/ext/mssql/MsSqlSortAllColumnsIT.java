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
package org.dbunit.ext.mssql;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.SQLException;
import java.sql.Statement;
import java.util.stream.Stream;

import org.dbunit.DatabaseEnvironment;
import org.dbunit.database.DatabaseConfig;
import org.dbunit.database.IDatabaseConnection;
import org.dbunit.dataset.ITable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Integration test for reading a SQL Server table without a primary key that has a column SQL Server
 * cannot order by, with
 * {@link DatabaseConfig#FEATURE_SORT_ALL_COLUMNS_WHEN_NO_PRIMARY_KEY} on (issue 1062).
 *
 * @author Jeff Jensen
 * @since 3.6.0
 */
@EnabledIfSystemProperty(named = "dbunit.profile", matches = "mssql")
class MsSqlSortAllColumnsIT
{
    private static final String TABLE_NAME = "SORT_ALL_NOTE";

    private IDatabaseConnection connection;

    @BeforeEach
    void setUp() throws Exception
    {
        connection = DatabaseEnvironment.getInstance().getConnection();
    }

    @AfterEach
    void tearDown() throws Exception
    {
        try
        {
            execute("DROP TABLE " + TABLE_NAME);
        }
        finally
        {
            // Closing the connection also discards the configuration the test changed.
            connection.close();
        }
    }

    static Stream<Arguments> unorderableColumns()
    {
        return Stream.of(
                Arguments.of("text", "'a'"),
                Arguments.of("ntext", "N'a'"),
                Arguments.of("image", "0x01"),
                Arguments.of("xml", "'<a/>'"),
                Arguments.of("geography", "geography::Point(47.65, -122.34, 4326)"),
                Arguments.of("geometry", "geometry::Point(1, 2, 0)"));
    }

    @ParameterizedTest
    @MethodSource("unorderableColumns")
    void testGetTable_noPrimaryKeyUnorderableColumnAndSortAllColumns_readsTheRows(
            final String type, final String value) throws Exception
    {
        execute("CREATE TABLE " + TABLE_NAME + " (ID INTEGER, NOTE_VALUE " + type + ")");
        execute("INSERT INTO " + TABLE_NAME + " VALUES (1, " + value + ")");
        // A new connection sees the table that the statements above created.
        connection.close();
        connection = DatabaseEnvironment.getInstance().getConnection();
        final DatabaseConfig config = connection.getConfig();
        config.setProperty(DatabaseConfig.PROPERTY_DATATYPE_FACTORY, new MsSqlDataTypeFactory());
        config.setProperty(DatabaseConfig.FEATURE_SORT_ALL_COLUMNS_WHEN_NO_PRIMARY_KEY, true);

        final ITable table = connection.createDataSet().getTable(TABLE_NAME);

        assertThat(table.getRowCount())
                .as("The table has no primary key, so the read orders by every column SQL Server"
                        + " can order by, which leaves out the %s column.", type)
                .isEqualTo(1);
    }

    private void execute(final String sql) throws SQLException
    {
        try (Statement statement = connection.getConnection().createStatement())
        {
            statement.execute(sql);
        }
    }
}
