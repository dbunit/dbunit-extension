/*
 *
 * The DbUnit Database Testing Framework
 * Copyright (C)2002-2004, DbUnit.org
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
package org.dbunit.ant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.Mockito.when;

import java.io.File;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.sql.Statement;

import org.dbunit.Assertion;
import org.dbunit.database.DatabaseConfig;
import org.dbunit.database.ForwardOnlyResultSetTableFactory;
import org.dbunit.database.IDatabaseConnection;
import org.dbunit.database.InMemoryDatabaseConnection;
import org.dbunit.dataset.Column;
import org.dbunit.dataset.DefaultDataSet;
import org.dbunit.dataset.DefaultTable;
import org.dbunit.dataset.IDataSet;
import org.dbunit.dataset.ITable;
import org.dbunit.dataset.datatype.DataType;
import org.dbunit.dataset.json.JsonDataSet;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * Unit tests for {@link Export}.
 */
@ExtendWith(MockitoExtension.class)
class ExportTest
{
    @Mock
    private IDatabaseConnection connection;

    @Test
    void testExecute_withUppercaseCsvFormat_writesCsvOutput(
            @TempDir final File tempDir) throws Exception
    {
        stubConnection();

        final File dest = tempDir.toPath().resolve("csv-out").toFile();
        final Export export = new Export();
        export.setFormat("CSV");
        export.setDest(dest);

        export.execute(connection);

        assertThat(dest.toPath().resolve("TEST_TABLE.csv").toFile())
                .as("CSV export must create a per-table file inside the"
                        + " destination directory even when the format"
                        + " attribute is given in upper case.")
                .exists();
    }

    @Test
    void testExecute_withJsonFormat_writesJsonOutput(
            @TempDir final File tempDir) throws Exception
    {
        stubConnection();

        final File dest = tempDir.toPath().resolve("json-out.json").toFile();
        final Export export = new Export();
        export.setFormat("json");
        export.setDest(dest);

        export.execute(connection);

        assertThat(dest)
                .as("JSON export must create the destination file.")
                .exists();
        final IDataSet actualDataSet;
        try (InputStream in = Files.newInputStream(dest.toPath()))
        {
            actualDataSet = new JsonDataSet(in);
        }
        Assertion.assertEquals(buildDataSet(), actualDataSet);
    }

    @Test
    void testExecute_withUnsupportedFormat_throwsWithoutCreatingDestinationFile(
            @TempDir final File tempDir) throws Exception
    {
        final File dest = tempDir.toPath().resolve("unsupported-out").toFile();
        final Export export = new Export();
        export.setDest(dest);
        setFormatField(export, "bogus");

        assertThatExceptionOfType(IllegalArgumentException.class)
                .as("An unrecognized format must be rejected before any"
                        + " destination file is created.")
                .isThrownBy(() -> export.execute(connection));

        assertThat(dest)
                .as("No destination file must be left behind for an"
                        + " unsupported format.")
                .doesNotExist();
    }

    @Test
    void testExecute_twoQuerySetsOfOneTableWithForwardOnlyFactory_writesTheRowsOfEach(
            @TempDir final File tempDir) throws Exception
    {
        final File dest = tempDir.toPath().resolve("accounts.json").toFile();
        final Export export = new Export();
        export.setFormat("json");
        export.setDest(dest);
        export.addQuerySet(makeQuerySet("ACCOUNT", "SELECT * FROM ACCOUNT WHERE ID = 1"));
        // dbUnit matches table names without regard to case
        export.addQuerySet(makeQuerySet("account", "SELECT * FROM ACCOUNT WHERE ID = 2"));

        final IDatabaseConnection forwardOnly = createForwardOnlyConnection();
        try
        {
            export.execute(forwardOnly);
        } finally
        {
            forwardOnly.close();
        }

        final ITable accounts = new JsonDataSet(dest).getTable("ACCOUNT");
        assertThat(accounts.getRowCount())
                .as("The export must write the rows of both querysets of the table.").isEqualTo(2);
        assertThat(accounts.getValue(0, "NAME")).as("The first queryset comes first.")
                .isEqualTo("Ann");
        assertThat(accounts.getValue(1, "NAME")).as("The second queryset comes next.")
                .isEqualTo("Bob");
    }

    @Test
    void testGetExportDataSet_querySetsOfDifferentTablesWithForwardOnlyFactory_readsForwardOnly()
            throws Exception
    {
        final Export export = new Export();
        export.addQuerySet(makeQuerySet("ACCOUNT", "SELECT * FROM ACCOUNT"));
        export.addQuerySet(makeQuerySet("CUSTOMER", "SELECT * FROM CUSTOMER"));

        final IDatabaseConnection forwardOnly = createForwardOnlyConnection();
        try
        {
            final ITable accounts = export.getExportDataSet(forwardOnly).getTable("ACCOUNT");

            assertThatExceptionOfType(UnsupportedOperationException.class)
                    .as("The export must not read a, possibly large, table into memory without"
                            + " need, and only a table in memory knows its row count.")
                    .isThrownBy(accounts::getRowCount);
        } finally
        {
            forwardOnly.close();
        }
    }

    private static QuerySet makeQuerySet(final String tableName, final String sql)
    {
        final Query query = new Query();
        query.setName(tableName);
        query.setSql(sql);
        final QuerySet querySet = new QuerySet();
        querySet.addQuery(query);
        return querySet;
    }

    private static IDatabaseConnection createForwardOnlyConnection() throws Exception
    {
        final IDatabaseConnection connection = InMemoryDatabaseConnection.create();
        connection.getConfig().setProperty(DatabaseConfig.PROPERTY_RESULTSET_TABLE_FACTORY,
                new ForwardOnlyResultSetTableFactory());
        try (Statement statement = connection.getConnection().createStatement())
        {
            statement.execute("CREATE TABLE ACCOUNT (ID INT PRIMARY KEY, NAME VARCHAR(20))");
            statement.execute("CREATE TABLE CUSTOMER (ID INT PRIMARY KEY, NAME VARCHAR(20))");
            statement.execute("INSERT INTO ACCOUNT VALUES (1, 'Ann'), (2, 'Bob')");
        }
        return connection;
    }

    private void stubConnection() throws Exception
    {
        when(connection.getConfig()).thenReturn(new DatabaseConfig());
        when(connection.createDataSet()).thenReturn(buildDataSet());
    }

    private static IDataSet buildDataSet() throws Exception
    {
        final Column[] columns = {new Column("COL0", DataType.UNKNOWN)};
        final DefaultTable table = new DefaultTable("TEST_TABLE", columns);
        table.addRow();
        table.setValue(0, "COL0", "value");
        return new DefaultDataSet(table);
    }

    private static void setFormatField(final Export export, final String format)
            throws Exception
    {
        final Field field = Export.class.getDeclaredField("_format");
        field.setAccessible(true);
        field.set(export, format);
    }
}
