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
package org.dbunit.dataset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.fail;

import java.io.Reader;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.dbunit.dataset.datatype.DataType;
import org.dbunit.dataset.xml.FlatXmlDataSetTest;
import org.dbunit.dataset.xml.FlatXmlProducer;
import org.dbunit.dataset.xml.XmlProducer;
import org.junit.jupiter.api.Test;
import org.xml.sax.InputSource;

/**
 * @author Manuel Laflamme
 * @author Last changed by: $Author$
 * @version $Revision$ $Date$
 * @since 1.x (Apr 18, 2003)
 */
class CachedDataSetTest extends AbstractDataSetDecoratorTest
{
    private static final Object NONE = ITable.NO_VALUE;

    private static final String ID_PART =
            "<table name='ACCOUNT'><column>ID</column><row><value>1</value></row></table>";
    private static final String ID_NAME_PART = "<table name='ACCOUNT'><column>ID</column>"
            + "<column>NAME</column><row><value>2</value><value>Bob</value></row></table>";

    /** A table gives the value of a column by its name, so only the last name, Dan, is readable. */
    private static final String NAME_TWICE_PART = "<table name='ACCOUNT'><column>ID</column>"
            + "<column>NAME</column><column>NAME</column>"
            + "<row><value>3</value><value>Cid</value><value>Dan</value></row></table>";

    @Override
    protected IDataSet createDataSet() throws Exception
    {
        final Reader reader =
                Files.newBufferedReader(FlatXmlDataSetTest.DATASET_FILE.toPath(), StandardCharsets.UTF_8);
        return new CachedDataSet(new FlatXmlProducer(new InputSource(reader)));
    }

    @Override
    @Test
    public void testGetTable_withKnownTableName_returnsTable() throws Exception
    {
        super.testGetTable_withKnownTableName_returnsTable();
    }

    /**
     * Test constructor CacheDataSet(IDataSet dataSet).
     *
     * The automated test inherited from AbstractDataSetDecoratorTest do not
     * test this constructor.
     */
    @Test
    void testCachedDataSetDataSetConstructor_withDataSetInput_cachesAllTables() throws Exception
    {
        final IDataSet cachedDataSetCreatedByProducer = createDataSet();

        // createDateSet() returns a CacheDataSet that was created using the
        // producer constructor. By wrapping its returned value in another
        // CachedDataSet, we test the CacheDataSet(IDataSet dataSet)
        // constructor which this test is designed for.
        final CachedDataSet cachedDataSetCreatedByDataSetConstructor =
                new CachedDataSet(cachedDataSetCreatedByProducer);

        // The test consist of iterating through all the tables found in
        // cachedDataSetCreatedByProducer and see if
        // cachedDataSetCreatedByDataSetConstructor has them also. If they
        // are missing, something went wrong.
        final ITableIterator iterator =
                cachedDataSetCreatedByProducer.iterator();
        while (iterator.next())
        {
            final String tableNameFromProducer =
                    iterator.getTable().getTableMetaData().getTableName();
            try
            {
                assertThat(cachedDataSetCreatedByDataSetConstructor
                        .getTable(tableNameFromProducer)).isNotNull();
            } catch (final Exception exception)
            {
                fail("Table " + tableNameFromProducer + " was not cached.");
            }
        }
    }

    @Test
    void testEndTable_laterPartHasANewColumn_addsTheColumnAndItsValues() throws Exception
    {
        final ITable table = readAccount(ID_PART + ID_NAME_PART);

        assertTable(table, "[ID, NAME]", row("1", NONE), row("2", "Bob"));
    }

    @Test
    void testEndTable_laterPartLacksAColumn_givesItsRowsNoValueThere() throws Exception
    {
        final ITable table = readAccount(ID_NAME_PART + ID_PART);

        assertTable(table, "[ID, NAME]", row("2", "Bob"), row("1", NONE));
    }

    @Test
    void testEndTable_anotherTableBetweenTheParts_mergesTheParts() throws Exception
    {
        final String orders =
                "<table name='ORDERS'><column>ID</column><row><value>9</value></row></table>";

        final ITable table = readAccount(ID_PART + orders + ID_NAME_PART);

        assertTable(table, "[ID, NAME]", row("1", NONE), row("2", "Bob"));
    }

    @Test
    void testEndTable_firstPartHasNoColumns_keepsTheRowsOfTheLaterPart() throws Exception
    {
        final ITable table = readAccount("<table name='ACCOUNT'/>" + ID_NAME_PART);

        assertTable(table, "[ID, NAME]", row("2", "Bob"));
    }

    @Test
    void testEndTable_laterPartHasNoColumns_keepsTheTable() throws Exception
    {
        final ITable table = readAccount(ID_NAME_PART + "<table name='ACCOUNT'/>");

        assertTable(table, "[ID, NAME]", row("2", "Bob"));
    }

    @Test
    void testEndTable_laterPartHasANewColumnAndNoRows_addsTheColumn() throws Exception
    {
        final ITable table = readAccount(ID_PART
                + "<table name='ACCOUNT'><column>ID</column><column>NAME</column></table>");

        assertTable(table, "[ID, NAME]", row("1", NONE));
    }

    @Test
    void testEndTable_laterPartHasAnotherOrderAndCase_putsEachValueInItsColumn() throws Exception
    {
        final ITable table = readAccount(ID_NAME_PART + "<table name='account'>"
                + "<column>name</column><column>id</column>"
                + "<row><value>Cid</value><value>3</value></row></table>");

        assertTable(table, "[ID, NAME]", row("2", "Bob"), row("3", "Cid"));
    }

    @Test
    void testEndTable_laterPartWithANewColumnSpellsTheNameInAnotherCase_keepsTheFirstName()
            throws Exception
    {
        final ITable table = readAccount(ID_PART + "<table name='account'><column>ID</column>"
                + "<column>NAME</column><row><value>2</value><value>Bob</value></row></table>");

        assertThat(table.getTableMetaData().getTableName())
                .as("The table must keep the name of its first part.").isEqualTo("ACCOUNT");
    }

    @Test
    void testEndTable_threePartsWithDifferentColumns_hasTheColumnsOfAll() throws Exception
    {
        final ITable table = readAccount(ID_PART + ID_NAME_PART + "<table name='ACCOUNT'>"
                + "<column>STATUS</column><column>ID</column>"
                + "<row><value>OPEN</value><value>3</value></row></table>");

        assertTable(table, "[ID, NAME, STATUS]", row("1", NONE, NONE), row("2", "Bob", NONE),
                row("3", NONE, "OPEN"));
    }

    @Test
    void testEndTable_laterPartNamesAColumnTwice_keepsBothColumnsAndEachReadableValue()
            throws Exception
    {
        final ITable table = readAccount(ID_NAME_PART + NAME_TWICE_PART);

        assertTable(table, "[ID, NAME, NAME]", row("2", "Bob", "Bob"), row("3", "Dan", "Dan"));
    }

    @Test
    void testEndTable_firstPartNamesAColumnTwice_keepsEachReadableValue() throws Exception
    {
        final ITable table = readAccount(NAME_TWICE_PART + ID_NAME_PART);

        assertTable(table, "[ID, NAME, NAME]", row("3", "Dan", "Dan"), row("2", "Bob", "Bob"));
    }

    @Test
    void testEndTable_laterPartNamesAColumnOnceMore_keepsTheLastValueReadable() throws Exception
    {
        final ITable table = readAccount(NAME_TWICE_PART + "<table name='ACCOUNT'>"
                + "<column>NAME</column><column>NAME</column><column>NAME</column></table>");

        assertTable(table, "[ID, NAME, NAME, NAME]", row("3", "Dan", "Dan", "Dan"));
    }

    @Test
    void testEndTable_laterPartHasANewColumn_keepsTheTypesAndThePrimaryKeys() throws Exception
    {
        final Column id = new Column("ID", DataType.INTEGER);
        final Column name = new Column("NAME", DataType.VARCHAR);
        final CachedDataSet dataSet = new CachedDataSet();
        dataSet.startDataSet();
        dataSet.startTable(
                new DefaultTableMetaData("ACCOUNT", new Column[] {id}, new Column[] {id}));
        dataSet.row(new Object[] {1});
        dataSet.endTable();
        dataSet.startTable(new DefaultTableMetaData("ACCOUNT", new Column[] {name}));
        dataSet.row(new Object[] {"Bob"});
        dataSet.endTable();
        dataSet.endDataSet();

        final ITableMetaData metaData = dataSet.getTable("ACCOUNT").getTableMetaData();

        assertThat(metaData.getColumns()).as("The columns of both parts.").containsExactly(id,
                name);
        assertThat(metaData.getPrimaryKeys()).as("The primary key of the first part.")
                .containsExactly(id);
    }

    private static ITable readAccount(final String tables) throws DataSetException
    {
        final String xml = "<dataset>" + tables + "</dataset>";
        final XmlProducer producer = new XmlProducer(new InputSource(new StringReader(xml)));
        return new CachedDataSet(producer).getTable("ACCOUNT");
    }

    private static List<Object> row(final Object... values)
    {
        return Arrays.asList(values);
    }

    @SafeVarargs
    private static void assertTable(final ITable table, final String columnNames,
            final List<Object>... rows) throws DataSetException
    {
        assertThat(columnNames(table)).as("The columns of the table.").isEqualTo(columnNames);

        final List<List<Object>> actualRows = new ArrayList<>();
        for (int row = 0; row < table.getRowCount(); row++)
        {
            final List<Object> values = new ArrayList<>();
            for (final Column column : table.getTableMetaData().getColumns())
            {
                values.add(table.getValue(row, column.getColumnName()));
            }
            actualRows.add(values);
        }
        assertThat(actualRows).as("The rows of the table.").containsExactly(rows);
    }

    private static String columnNames(final ITable table) throws DataSetException
    {
        final List<String> names = new ArrayList<>();
        for (final Column column : table.getTableMetaData().getColumns())
        {
            names.add(column.getColumnName());
        }
        return names.toString();
    }
}
