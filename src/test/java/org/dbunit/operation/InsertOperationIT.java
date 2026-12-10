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
package org.dbunit.operation;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.Reader;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.sql.SQLException;

import org.dbunit.AbstractDatabaseIT;
import org.dbunit.Assertion;
import org.dbunit.DatabaseEnvironment;
import org.dbunit.TestFeature;
import org.dbunit.database.DatabaseConfig;
import org.dbunit.dataset.Column;
import org.dbunit.dataset.CompositeDataSet;
import org.dbunit.dataset.DataSetUtils;
import org.dbunit.dataset.DefaultDataSet;
import org.dbunit.dataset.DefaultTable;
import org.dbunit.dataset.ForwardOnlyDataSet;
import org.dbunit.dataset.IDataSet;
import org.dbunit.dataset.ITable;
import org.dbunit.dataset.LowerCaseDataSet;
import org.dbunit.dataset.SortedTable;
import org.dbunit.dataset.datatype.DataType;
import org.dbunit.dataset.xml.FlatXmlDataSetBuilder;
import org.dbunit.dataset.xml.XmlDataSet;
import org.dbunit.testutil.TestUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

/**
 * @author Manuel Laflamme
 * @version $Revision$
 * @since Feb 19, 2002
 */
public class InsertOperationIT extends AbstractDatabaseIT
{

    @Test
    void testExecute_withClobData_insertsClobSuccessfully() throws Exception
    {
        // execute this test only if the target database support CLOB
        final DatabaseEnvironment environment =
                DatabaseEnvironment.getInstance();
        if (environment.support(TestFeature.CLOB))
        {
            final String tableName = "CLOB_TABLE";

            final Reader in =
                    Files.newBufferedReader(TestUtils.getFile("xml/clobInsertTest.xml").toPath(), StandardCharsets.UTF_8);
            final IDataSet xmlDataSet = new FlatXmlDataSetBuilder().build(in);

            assertThat(_connection.getRowCount(tableName)).as("count before")
                    .isEqualTo(0);

            DatabaseOperation.INSERT.execute(_connection, xmlDataSet);

            final ITable tableAfter =
                    _connection.createDataSet().getTable(tableName);
            assertThat(tableAfter.getRowCount()).as("count after").isEqualTo(3);
            Assertion.assertEquals(xmlDataSet.getTable(tableName), tableAfter);
        }
    }

    @Test
    void testExecute_withBlobData_insertsBlobSuccessfully() throws Exception
    {
        // execute this test only if the target database support BLOB
        final DatabaseEnvironment environment =
                DatabaseEnvironment.getInstance();
        if (environment.support(TestFeature.BLOB))
        {
            final String tableName = "BLOB_TABLE";

            final Reader in =
                    Files.newBufferedReader(TestUtils.getFile("xml/blobInsertTest.xml").toPath(), StandardCharsets.UTF_8);
            final IDataSet xmlDataSet = new FlatXmlDataSetBuilder().build(in);

            assertThat(_connection.getRowCount(tableName)).as("count before")
                    .isEqualTo(0);

            DatabaseOperation.INSERT.execute(_connection, xmlDataSet);

            final ITable tableAfter =
                    _connection.createDataSet().getTable(tableName);
            assertThat(tableAfter.getRowCount()).as("count after").isEqualTo(3);
            Assertion.assertEquals(xmlDataSet.getTable(tableName), tableAfter);
        }
    }

    @Test
    void testExecute_withSdoGeometryData_insertsSdoGeometrySuccessfully() throws Exception
    {
        // execute this test only if the target database supports SDO_GEOMETRY
        final DatabaseEnvironment environment =
                DatabaseEnvironment.getInstance();
        if (environment.support(TestFeature.SDO_GEOMETRY))
        {
            final String tableName = "SDO_GEOMETRY_TABLE";

            final Reader in = Files.newBufferedReader(
                    TestUtils.getFile("xml/sdoGeometryInsertTest.xml").toPath(), StandardCharsets.UTF_8);
            final IDataSet xmlDataSet = new FlatXmlDataSetBuilder().build(in);

            assertThat(_connection.getRowCount(tableName)).as("count before")
                    .isEqualTo(0);

            DatabaseOperation.INSERT.execute(_connection, xmlDataSet);

            final ITable tableAfter =
                    _connection.createDataSet().getTable(tableName);
            assertThat(tableAfter.getRowCount()).as("count after").isEqualTo(1);
            Assertion.assertEquals(xmlDataSet.getTable(tableName), tableAfter);
        }
    }

    @Test
    void testExecute_withXmlTypeData_insertsXmlTypeSuccessfully() throws Exception
    {
        // execute this test only if the target database support CLOB
        final DatabaseEnvironment environment =
                DatabaseEnvironment.getInstance();
        if (environment.support(TestFeature.XML_TYPE))
        {
            final String tableName = "XML_TYPE_TABLE";

            final Reader in = Files.newBufferedReader(
                    TestUtils.getFile("xml/xmlTypeInsertTest.xml").toPath(), StandardCharsets.UTF_8);
            final IDataSet xmlDataSet = new FlatXmlDataSetBuilder().build(in);

            assertThat(_connection.getRowCount(tableName)).as("count before")
                    .isEqualTo(0);

            DatabaseOperation.INSERT.execute(_connection, xmlDataSet);

            final ITable tableAfter =
                    _connection.createDataSet().getTable(tableName);
            assertThat(tableAfter.getRowCount()).as("count after").isEqualTo(3);
            Assertion.assertEquals(xmlDataSet.getTable(tableName), tableAfter);
        }
    }

    @Test
    void testExecute_withMissingColumns_nullsUnspecifiedColumns() throws Exception
    {
        final Reader in = TestUtils.getFileReader("xml/missingColumnTest.xml");
        final IDataSet xmlDataSet = new XmlDataSet(in);

        final ITable[] tablesBefore =
                DataSetUtils.getTables(_connection.createDataSet());
        DatabaseOperation.INSERT.execute(_connection, xmlDataSet);
        final ITable[] tablesAfter =
                DataSetUtils.getTables(_connection.createDataSet());

        // verify tables before
        for (int i = 0; i < tablesBefore.length; i++)
        {
            final ITable table = tablesBefore[i];
            final String tableName = table.getTableMetaData().getTableName();
            if (tableName.startsWith("EMPTY"))
            {
                assertThat(table.getRowCount()).as(tableName + " before")
                        .isZero();
            }
        }

        // verify tables after
        for (int i = 0; i < tablesAfter.length; i++)
        {
            final ITable databaseTable = tablesAfter[i];
            final String tableName =
                    databaseTable.getTableMetaData().getTableName();

            if (tableName.startsWith("EMPTY"))
            {
                final Column[] columns =
                        databaseTable.getTableMetaData().getColumns();
                final String firstColumnName = columns[0].getColumnName();
                final String[] sortColumnNames = {firstColumnName};

                // the table has no key, so the database returns its rows in no
                // defined order: sort both tables the same way
                final ITable xmlTable = new SortedTable(
                        xmlDataSet.getTable(tableName), sortColumnNames);
                final ITable sortedDatabaseTable =
                        new SortedTable(databaseTable, sortColumnNames);

                // verify row count
                assertThat(sortedDatabaseTable.getRowCount()).as("row count.")
                        .isEqualTo(xmlTable.getRowCount());

                // for each table row
                for (int j = 0; j < sortedDatabaseTable.getRowCount(); j++)
                {
                    // verify first column values
                    final Object expected =
                            xmlTable.getValue(j, firstColumnName);
                    final Object actual =
                            sortedDatabaseTable.getValue(j, firstColumnName);

                    assertThat(actual)
                            .as(tableName + "." + firstColumnName)
                            .isEqualTo(expected);

                    // all remaining columns should be null except mssql server
                    // timestamp column which is of type binary.
                    for (int k = 1; k < columns.length; k++)
                    {
                        final String columnName = columns[k].getColumnName();
                        assertThat(sortedDatabaseTable.getValue(j, columnName))
                                .as(tableName + "." + columnName).isNull();
                    }
                }
            }
        }

    }

    @Test
    void testExecute_withXmlDataSet_insertsAllRows() throws Exception
    {
        final Reader in =
                TestUtils.getFileReader("xml/insertOperationTest.xml");
        final IDataSet dataSet = new XmlDataSet(in);

        testExecute(dataSet);
    }

    @Test
    void testExecute_withLowerCaseDataSet_insertsAllRows() throws Exception
    {
        final Reader in =
                TestUtils.getFileReader("xml/insertOperationTest.xml");
        final IDataSet dataSet = new XmlDataSet(in);

        testExecute(new LowerCaseDataSet(dataSet));
    }

    @Test
    void testExecute_withForwardOnlyDataSet_insertsAllRows() throws Exception
    {
        final Reader in =
                TestUtils.getFileReader("xml/insertOperationTest.xml");
        final IDataSet dataSet = new XmlDataSet(in);

        testExecute(new ForwardOnlyDataSet(dataSet));
    }

    @Test
    void testExecute_batchedStatements_allRowsInserted() throws Exception
    {
        final Reader in = TestUtils.getFileReader("xml/insertOperationTest.xml");
        final IDataSet dataSet = new XmlDataSet(in);

        _connection.getConfig().setFeature(DatabaseConfig.FEATURE_BATCHED_STATEMENTS, true);

        final ITable[] tablesBefore = DataSetUtils.getTables(_connection.createDataSet());
        DatabaseOperation.INSERT.execute(_connection, dataSet);
        final ITable[] tablesAfter = DataSetUtils.getTables(_connection.createDataSet());

        assertThat(tablesAfter).as("table count.").hasSameSizeAs(tablesBefore);
        for (final ITable table : tablesAfter)
        {
            final String name = table.getTableMetaData().getTableName();
            if (name.startsWith("EMPTY"))
            {
                final SortedTable expectedTable =
                        new SortedTable(dataSet.getTable(name),
                                dataSet.getTable(name).getTableMetaData());
                final SortedTable actualTable = new SortedTable(table);
                Assertion.assertEquals(expectedTable, actualTable);
            }
        }
    }

    @Test
    void testExecute_nullValues_insertedAsNull() throws Exception
    {
        final String tableName = "EMPTY_TABLE";
        final Column[] columns = new Column[]{
                new Column("COLUMN0", DataType.VARCHAR),
                new Column("COLUMN1", DataType.VARCHAR),
                new Column("COLUMN2", DataType.VARCHAR),
                new Column("COLUMN3", DataType.VARCHAR)
        };
        final DefaultTable table = new DefaultTable(tableName, columns);
        table.addRow(new Object[]{"notNull", null, null, null});
        final IDataSet dataSet = new DefaultDataSet(table);

        assertThat(_connection.getRowCount(tableName)).as("count before.").isZero();

        DatabaseOperation.INSERT.execute(_connection, dataSet);

        final ITable actual = _connection.createDataSet().getTable(tableName);
        assertThat(actual.getRowCount()).as("count after.").isEqualTo(1);
        assertThat(actual.getValue(0, "COLUMN0")).as("COLUMN0.").isEqualTo("notNull");
        assertThat(actual.getValue(0, "COLUMN1")).as("COLUMN1.").isNull();
        assertThat(actual.getValue(0, "COLUMN2")).as("COLUMN2.").isNull();
    }

    @Test
    void testExecute_emptyStringWithAllowEmptyFields_insertedAsEmptyString() throws Exception
    {
        final String tableName = "EMPTY_TABLE";
        final Column[] columns = new Column[]{
                new Column("COLUMN0", DataType.VARCHAR),
                new Column("COLUMN1", DataType.VARCHAR),
                new Column("COLUMN2", DataType.VARCHAR),
                new Column("COLUMN3", DataType.VARCHAR)
        };
        final DefaultTable table = new DefaultTable(tableName, columns);
        table.addRow(new Object[]{"hasValue", "", "", ""});
        final IDataSet dataSet = new DefaultDataSet(table);

        _connection.getConfig().setFeature(DatabaseConfig.FEATURE_ALLOW_EMPTY_FIELDS, true);

        assertThat(_connection.getRowCount(tableName)).as("count before.").isZero();

        DatabaseOperation.INSERT.execute(_connection, dataSet);

        final ITable actual = _connection.createDataSet().getTable(tableName);
        assertThat(actual.getRowCount()).as("count after.").isEqualTo(1);
        assertThat(actual.getValue(0, "COLUMN0")).as("COLUMN0.").isEqualTo("hasValue");
    }

    @Test
    void testExecute_withCompositeDataSetFromTwoFlatXmlDataSetsAndOneMissingAnOptionalColumn_insertsSuccessfully()
            throws Exception
    {
        // Reproduces GitHub issue #708: two flat-XML datasets both insert into the
        // same table, but only the first declares the optional column.
        final String tableName = "EMPTY_TABLE";
        final IDataSet dataSetWithOptionalColumn =
                new FlatXmlDataSetBuilder().build(new StringReader("<dataset><"
                        + tableName
                        + " COLUMN0=\"row1\" COLUMN1=\"optionalValue\"/></dataset>"));
        final IDataSet dataSetWithoutOptionalColumn =
                new FlatXmlDataSetBuilder().build(new StringReader(
                        "<dataset><" + tableName + " COLUMN0=\"row2\"/></dataset>"));
        final IDataSet dataSet = new CompositeDataSet(dataSetWithOptionalColumn,
                dataSetWithoutOptionalColumn);

        assertThat(_connection.getRowCount(tableName)).as("count before.")
                .isZero();

        DatabaseOperation.INSERT.execute(_connection, dataSet);

        final ITable actual = _connection.createDataSet().getTable(tableName);
        assertThat(actual.getRowCount()).as("count after.").isEqualTo(2);

        // Read back without an ORDER BY, so match rows by their COLUMN0 identifier
        // instead of assuming a particular physical row order.
        Object column1ForRow1 = null;
        Object column1ForRow2 = null;
        for (int i = 0; i < actual.getRowCount(); i++)
        {
            final Object column0Value = actual.getValue(i, "COLUMN0");
            if ("row1".equals(column0Value))
            {
                column1ForRow1 = actual.getValue(i, "COLUMN1");
            } else if ("row2".equals(column0Value))
            {
                column1ForRow2 = actual.getValue(i, "COLUMN1");
            }
        }

        assertThat(column1ForRow1).as("row1 COLUMN1.").isEqualTo("optionalValue");
        assertThat(column1ForRow2)
                .as("row2 COLUMN1 - the second dataset never declared this"
                        + " column, so it is omitted from the insert and the"
                        + " database's own NULL applies.")
                .isNull();
    }

    @Test
    @EnabledIfSystemProperty(named = "dbunit.profile", matches = "hsqldb")
    void testExecute_withDefaultValueNotNullColumnTurningNull_appliesDefaultOnSecondRow()
            throws Exception
    {
        // DEFAULT_VALUE_TABLE (ID, STATUS NOT NULL DEFAULT 'PENDING') is
        // only defined in the HSQLDB fixture DDL.
        final String tableName = "DEFAULT_VALUE_TABLE";
        final Column[] columns = {new Column("ID", DataType.INTEGER),
                new Column("STATUS", DataType.VARCHAR,
                        DataType.VARCHAR.toString(), Column.NO_NULLS,
                        "'PENDING'")};
        final DefaultTable table = new DefaultTable(tableName, columns);
        table.addRow(new Object[] {"1", "ACTIVE"});
        table.addRow(new Object[] {"2", null});
        final IDataSet dataSet = new DefaultDataSet(table);

        DatabaseOperation.CLEAN_INSERT.execute(_connection, dataSet);

        final ITable actual = _connection.createDataSet().getTable(tableName);
        assertThat(actual.getRowCount()).as("row count.").isEqualTo(2);
        assertThat(actual.getValue(0, "STATUS")).as("row 1 STATUS.")
                .isEqualTo("ACTIVE");
        assertThat(actual.getValue(1, "STATUS"))
                .as("row 2 STATUS - database default must apply since"
                        + " equalsIgnoreMapping now regenerates the"
                        + " statement instead of reusing row 1's, which"
                        + " would otherwise bind NULL into this NOT NULL"
                        + " column.")
                .isEqualTo("PENDING");
    }

    private void testExecute(final IDataSet dataSet)
            throws Exception, SQLException
    {
        final ITable[] tablesBefore =
                DataSetUtils.getTables(_connection.createDataSet());
        DatabaseOperation.INSERT.execute(_connection, dataSet);
        final ITable[] tablesAfter =
                DataSetUtils.getTables(_connection.createDataSet());

        assertThat(tablesAfter).as("table count").hasSameSizeAs(tablesBefore);
        for (int i = 0; i < tablesBefore.length; i++)
        {
            final ITable table = tablesBefore[i];
            final String name = table.getTableMetaData().getTableName();

            if (name.startsWith("EMPTY"))
            {
                assertThat(table.getRowCount()).as(name + "before").isZero();
            }
        }

        for (int i = 0; i < tablesAfter.length; i++)
        {
            final ITable table = tablesAfter[i];
            final String name = table.getTableMetaData().getTableName();

            if (name.startsWith("EMPTY"))
            {
                if (dataSet instanceof ForwardOnlyDataSet)
                {
                    assertThat(table.getRowCount()).as(name).isPositive();
                } else
                {
                    final SortedTable expectedTable =
                            new SortedTable(dataSet.getTable(name),
                                    dataSet.getTable(name).getTableMetaData());
                    final SortedTable actualTable = new SortedTable(table);
                    Assertion.assertEquals(expectedTable, actualTable);
                }
            }
        }
    }
}
