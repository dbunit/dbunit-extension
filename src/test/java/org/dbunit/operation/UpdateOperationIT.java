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
import static org.junit.jupiter.api.Assertions.fail;

import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.stream.Collectors;

import org.assertj.core.api.InstanceOfAssertFactories;
import org.dbunit.AbstractDatabaseIT;
import org.dbunit.Assertion;
import org.dbunit.DatabaseEnvironment;
import org.dbunit.TestFeature;
import org.dbunit.database.DatabaseConfig;
import org.dbunit.dataset.Column;
import org.dbunit.dataset.CompositeDataSet;
import org.dbunit.dataset.DefaultDataSet;
import org.dbunit.dataset.DefaultTable;
import org.dbunit.dataset.ForwardOnlyDataSet;
import org.dbunit.dataset.IDataSet;
import org.dbunit.dataset.ITable;
import org.dbunit.dataset.LowerCaseDataSet;
import org.dbunit.dataset.NoPrimaryKeyException;
import org.dbunit.dataset.datatype.DataType;
import org.dbunit.dataset.xml.FlatXmlDataSetBuilder;
import org.dbunit.dataset.xml.XmlDataSet;
import org.dbunit.testutil.TestUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

/**
 * @author Manuel Laflamme
 * @version $Revision$
 * @since Feb 19, 2002
 */
class UpdateOperationIT extends AbstractDatabaseIT
{

    ////////////////////////////////////////////////////////////////////////////
    //

    @Override
    protected IDataSet getDataSet() throws Exception
    {
        IDataSet dataSet = super.getDataSet();

        final DatabaseEnvironment environment =
                DatabaseEnvironment.getInstance();
        if (environment.support(TestFeature.BLOB))
        {
            dataSet = new CompositeDataSet(
                    new FlatXmlDataSetBuilder()
                            .build(TestUtils.getFile("xml/blobInsertTest.xml")),
                    dataSet);
        }

        if (environment.support(TestFeature.CLOB))
        {
            dataSet = new CompositeDataSet(
                    new FlatXmlDataSetBuilder()
                            .build(TestUtils.getFile("xml/clobInsertTest.xml")),
                    dataSet);
        }

        if (environment.support(TestFeature.SDO_GEOMETRY))
        {
            dataSet = new CompositeDataSet(
                    new FlatXmlDataSetBuilder().build(
                            TestUtils.getFile("xml/sdoGeometryInsertTest.xml")),
                    dataSet);
        }

        if (environment.support(TestFeature.XML_TYPE))
        {
            dataSet = new CompositeDataSet(
                    new FlatXmlDataSetBuilder().build(
                            TestUtils.getFile("xml/xmlTypeInsertTest.xml")),
                    dataSet);
        }

        return dataSet;
    }

    ////////////////////////////////////////////////////////////////////////////
    //

    @Test
    void testExecute_withClobData_updatesClobSuccessfully() throws Exception
    {
        // execute this test only if the target database support CLOB
        final DatabaseEnvironment environment =
                DatabaseEnvironment.getInstance();
        if (environment.support(TestFeature.CLOB))
        {
            final String tableName = "CLOB_TABLE";

            {
                final IDataSet beforeDataSet = new FlatXmlDataSetBuilder()
                        .build(TestUtils.getFile("xml/clobInsertTest.xml"));

                final ITable tableBefore =
                        _connection.createDataSet().getTable(tableName);
                assertThat(_connection.getRowCount(tableName))
                        .as("count before").isEqualTo(3);
                Assertion.assertEquals(beforeDataSet.getTable(tableName),
                        tableBefore);
            }

            final IDataSet afterDataSet = new FlatXmlDataSetBuilder()
                    .build(TestUtils.getFile("xml/clobUpdateTest.xml"));
            DatabaseOperation.REFRESH.execute(_connection, afterDataSet);

            {
                final ITable tableAfter =
                        _connection.createDataSet().getTable(tableName);
                assertThat(tableAfter.getRowCount()).as("count after")
                        .isEqualTo(4);
                Assertion.assertEquals(afterDataSet.getTable(tableName),
                        tableAfter);
            }
        }
    }

    @Test
    void testExecute_withBlobData_updatesBlobSuccessfully() throws Exception
    {
        // execute this test only if the target database support BLOB
        final DatabaseEnvironment environment =
                DatabaseEnvironment.getInstance();
        if (environment.support(TestFeature.BLOB))
        {
            final String tableName = "BLOB_TABLE";

            {
                final IDataSet beforeDataSet = new FlatXmlDataSetBuilder()
                        .build(TestUtils.getFile("xml/blobInsertTest.xml"));

                final ITable tableBefore =
                        _connection.createDataSet().getTable(tableName);
                assertThat(_connection.getRowCount(tableName))
                        .as("count before").isEqualTo(3);
                Assertion.assertEquals(beforeDataSet.getTable(tableName),
                        tableBefore);

                // System.out.println("****** BEFORE *******");
                // FlatXmlDataSet.write(_connection.createDataSet(),
                // System.out);
            }

            final IDataSet afterDataSet = new FlatXmlDataSetBuilder()
                    .build(TestUtils.getFile("xml/blobUpdateTest.xml"));
            DatabaseOperation.REFRESH.execute(_connection, afterDataSet);

            {
                final ITable tableAfter =
                        _connection.createDataSet().getTable(tableName);
                assertThat(tableAfter.getRowCount()).as("count after")
                        .isEqualTo(4);
                Assertion.assertEquals(afterDataSet.getTable(tableName),
                        tableAfter);

                // System.out.println("****** AFTER *******");
                // FlatXmlDataSet.write(_connection.createDataSet(),
                // System.out);
            }
        }
    }

    @Test
    void testExecute_withSdoGeometryData_updatesSdoGeometrySuccessfully() throws Exception
    {
        // execute this test only if the target database supports SDO_GEOMETRY
        final DatabaseEnvironment environment =
                DatabaseEnvironment.getInstance();
        if (environment.support(TestFeature.SDO_GEOMETRY))
        {
            final String tableName = "SDO_GEOMETRY_TABLE";

            {
                final IDataSet beforeDataSet =
                        new FlatXmlDataSetBuilder().build(TestUtils
                                .getFile("xml/sdoGeometryInsertTest.xml"));

                final ITable tableBefore =
                        _connection.createDataSet().getTable(tableName);
                assertThat(_connection.getRowCount(tableName))
                        .as("count before").isEqualTo(1);
                Assertion.assertEquals(beforeDataSet.getTable(tableName),
                        tableBefore);
            }

            final IDataSet afterDataSet = new FlatXmlDataSetBuilder()
                    .build(TestUtils.getFile("xml/sdoGeometryUpdateTest.xml"));
            DatabaseOperation.REFRESH.execute(_connection, afterDataSet);

            {
                final ITable tableAfter =
                        _connection.createDataSet().getTable(tableName);
                assertThat(tableAfter.getRowCount()).as("count after")
                        .isEqualTo(8);
                Assertion.assertEquals(afterDataSet.getTable(tableName),
                        tableAfter);
            }
        }
    }

    @Test
    void testExecute_withXmlTypeData_updatesXmlTypeSuccessfully() throws Exception
    {
        // execute this test only if the target database support XML_TYPE
        final DatabaseEnvironment environment =
                DatabaseEnvironment.getInstance();
        if (environment.support(TestFeature.XML_TYPE))
        {
            final String tableName = "XML_TYPE_TABLE";

            {
                final IDataSet beforeDataSet = new FlatXmlDataSetBuilder()
                        .build(TestUtils.getFile("xml/xmlTypeInsertTest.xml"));

                final ITable tableBefore =
                        _connection.createDataSet().getTable(tableName);
                assertThat(_connection.getRowCount(tableName))
                        .as("count before").isEqualTo(3);
                Assertion.assertEquals(beforeDataSet.getTable(tableName),
                        tableBefore);
            }

            final IDataSet afterDataSet = new FlatXmlDataSetBuilder()
                    .build(TestUtils.getFile("xml/xmlTypeUpdateTest.xml"));
            DatabaseOperation.REFRESH.execute(_connection, afterDataSet);

            {
                final ITable tableAfter =
                        _connection.createDataSet().getTable(tableName);
                assertThat(tableAfter.getRowCount()).as("count after")
                        .isEqualTo(4);
                Assertion.assertEquals(afterDataSet.getTable(tableName),
                        tableAfter);
            }
        }
    }

    @Test
    void testExecute_withXmlDataSet_updatesMatchingRow() throws Exception
    {
        final IDataSet dataSet;
        try (Reader in = Files.newBufferedReader(
                TestUtils.getFile("xml/updateOperationTest.xml").toPath(), StandardCharsets.UTF_8))
        {
            dataSet = new XmlDataSet(in);
        }

        testExecute(dataSet);

    }

    @Test
    void testExecute_withLowerCaseDataSet_updatesMatchingRow() throws Exception
    {
        final IDataSet dataSet;
        try (Reader in = Files.newBufferedReader(
                TestUtils.getFile("xml/updateOperationTest.xml").toPath(), StandardCharsets.UTF_8))
        {
            dataSet = new XmlDataSet(in);
        }

        testExecute(new LowerCaseDataSet(dataSet));
    }

    @Test
    void testExecute_withForwardOnlyDataSet_updatesMatchingRow() throws Exception
    {
        final IDataSet dataSet;
        try (Reader in = Files.newBufferedReader(
                TestUtils.getFile("xml/updateOperationTest.xml").toPath(), StandardCharsets.UTF_8))
        {
            dataSet = new XmlDataSet(in);
        }

        testExecute(new ForwardOnlyDataSet(dataSet));
    }

    @Test
    void testExecute_withTableHavingNoPrimaryKey_throwsNoPrimaryKeyException() throws Exception
    {
        final String tableName = "TEST_TABLE";

        final Reader reader =
                TestUtils.getFileReader("xml/updateOperationNoPKTest.xml");
        final IDataSet dataSet = new FlatXmlDataSetBuilder().build(reader);

        // verify table before
        assertThat(_connection.getRowCount(tableName)).as("row count before")
                .isEqualTo(6);

        try
        {
            DatabaseOperation.REFRESH.execute(_connection, dataSet);
            fail("Should not be here!");
        } catch (final NoPrimaryKeyException e)
        {

        }

        // verify table after
        assertThat(_connection.getRowCount(tableName)).as("row count before")
                .isEqualTo(6);
    }

    @Test
    void testExecute_batchedStatements_allRowsUpdated() throws Exception
    {
        final String tableName = "PK_TABLE";
        final IDataSet dataSet;
        try (Reader in = Files.newBufferedReader(
                TestUtils.getFile("xml/updateOperationTest.xml").toPath(), StandardCharsets.UTF_8))
        {
            dataSet = new XmlDataSet(in);
        }

        _connection.getConfig().setFeature(DatabaseConfig.FEATURE_BATCHED_STATEMENTS, true);

        final ITable tableBefore = createOrderedTable(tableName, "PK0");
        assertThat(tableBefore.getRowCount()).as("row count before.").isEqualTo(3);

        DatabaseOperation.UPDATE.execute(_connection, dataSet);

        final ITable tableAfter = createOrderedTable(tableName, "PK0");
        assertThat(tableAfter.getRowCount()).as("row count after.").isEqualTo(3);
        assertThat(tableAfter.getValue(1, "NORMAL0")).as("NORMAL0.").hasToString("toto");
        assertThat(tableAfter.getValue(1, "NORMAL1")).as("NORMAL1.").hasToString("qwerty");
    }

    @Test
    void testExecute_databaseDoesNotHaveTheRow_changesTheOtherRowsAndLogsAWarning() throws Exception
    {
        final DefaultTable table = makePkTable();
        table.addRow(new Object[] {0, 0, 0, "changed", "value"});
        table.addRow(new Object[] {99, 99, 99, "missing", "value"});

        final List<String> warnings = updateAndGetWarnings(new DefaultDataSet(table));

        final ITable actual = createOrderedTable("PK_TABLE", "PK0");
        assertThat(actual.getRowCount()).as("The operation inserts no row.").isEqualTo(3);
        assertThat(actual.getValue(0, "NORMAL0")).as("The row that the database has.")
                .hasToString("changed");
        assertThat(warnings).as("The warning about the row that the database does not have.")
                .singleElement(InstanceOfAssertFactories.STRING)
                .contains("(table=PK_TABLE, rows in the dataset=2, changed rows=1)");
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void testExecute_databaseHasEachRow_logsNoWarning(final boolean isBatched) throws Exception
    {
        final DefaultTable table = makePkTable();
        table.addRow(new Object[] {0, 0, 0, "changed", "value"});
        table.addRow(new Object[] {1, 1, 1, "changed", "value"});
        _connection.getConfig().setFeature(DatabaseConfig.FEATURE_BATCHED_STATEMENTS, isBatched);

        final List<String> warnings = updateAndGetWarnings(new DefaultDataSet(table));

        assertThat(warnings).as("The warnings for rows that the database has.").isEmpty();
    }

    private static DefaultTable makePkTable()
    {
        final Column[] columns = {new Column("PK0", DataType.NUMERIC),
                new Column("PK1", DataType.NUMERIC), new Column("PK2", DataType.NUMERIC),
                new Column("NORMAL0", DataType.VARCHAR), new Column("NORMAL1", DataType.VARCHAR)};
        return new DefaultTable("PK_TABLE", columns);
    }

    private List<String> updateAndGetWarnings(final IDataSet dataSet) throws Exception
    {
        final Logger operationLogger = (Logger) LoggerFactory.getLogger(UpdateOperation.class);
        final ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        operationLogger.addAppender(appender);
        try
        {
            DatabaseOperation.UPDATE.execute(_connection, dataSet);
        } finally
        {
            operationLogger.detachAppender(appender);
        }
        return appender.list.stream().filter(event -> event.getLevel() == Level.WARN)
                .map(ILoggingEvent::getFormattedMessage).collect(Collectors.toList());
    }

    @Test
    void testExecute_nullValues_updatedAsNull() throws Exception
    {
        final String tableName = "PK_TABLE";
        final Column[] columns = new Column[]{
                new Column("PK0", DataType.NUMERIC),
                new Column("PK1", DataType.NUMERIC),
                new Column("PK2", DataType.NUMERIC),
                new Column("NORMAL0", DataType.VARCHAR),
                new Column("NORMAL1", DataType.VARCHAR)
        };
        final DefaultTable table = new DefaultTable(tableName, columns);
        table.addRow(new Object[]{0, 0, 0, "updatedValue", null});
        final IDataSet dataSet = new DefaultDataSet(table);

        DatabaseOperation.UPDATE.execute(_connection, dataSet);

        final ITable actual = createOrderedTable(tableName, "PK0");
        assertThat(actual.getValue(0, "NORMAL0")).as("NORMAL0.").hasToString("updatedValue");
        assertThat(actual.getValue(0, "NORMAL1")).as("NORMAL1.").isNull();
    }

    @Test
    void testExecute_emptyStringWithAllowEmptyFields_updatedAsEmptyString() throws Exception
    {
        final String tableName = "PK_TABLE";
        final Column[] columns = new Column[]{
                new Column("PK0", DataType.NUMERIC),
                new Column("PK1", DataType.NUMERIC),
                new Column("PK2", DataType.NUMERIC),
                new Column("NORMAL0", DataType.VARCHAR),
                new Column("NORMAL1", DataType.VARCHAR)
        };
        final DefaultTable table = new DefaultTable(tableName, columns);
        table.addRow(new Object[]{0, 0, 0, "", "keepValue"});
        final IDataSet dataSet = new DefaultDataSet(table);

        _connection.getConfig().setFeature(DatabaseConfig.FEATURE_ALLOW_EMPTY_FIELDS, true);

        DatabaseOperation.UPDATE.execute(_connection, dataSet);

        final ITable actual = createOrderedTable(tableName, "PK0");
        assertThat(actual.getRowCount()).as("row count.").isEqualTo(3);
        assertThat(actual.getValue(0, "NORMAL1")).as("NORMAL1.").hasToString("keepValue");
    }

    private void testExecute(final IDataSet dataSet) throws Exception
    {
        final String tableName = "PK_TABLE";
        final String[] columnNames =
                {"PK0", "PK1", "PK2", "NORMAL0", "NORMAL1"};
        final int modifiedRow = 1;

        // verify table before
        final ITable tableBefore =
                createOrderedTable(tableName, columnNames[0]);
        assertThat(tableBefore.getRowCount()).as("row count before")
                .isEqualTo(3);

        DatabaseOperation.UPDATE.execute(_connection, dataSet);

        final ITable tableAfter = createOrderedTable(tableName, columnNames[0]);
        assertThat(tableAfter.getRowCount()).as("row count after").isEqualTo(3);
        for (int i = 0; i < tableAfter.getRowCount(); i++)
        {
            // verify modified row
            if (i == modifiedRow)
            {
                assertThat(tableAfter.getValue(i, "PK0")).as("PK0")
                        .hasToString("1");
                assertThat(tableAfter.getValue(i, "PK1")).as("PK1")
                        .hasToString("1");
                assertThat(tableAfter.getValue(i, "PK2")).as("PK2")
                        .hasToString("1");
                assertThat(tableAfter.getValue(i, "NORMAL0")).as("NORMAL0")
                        .hasToString("toto");
                assertThat(tableAfter.getValue(i, "NORMAL1")).as("NORMAL1")
                        .hasToString("qwerty");
            }
            // all other row must be equals than before update
            else
            {
                for (int j = 0; j < columnNames.length; j++)
                {
                    final String name = columnNames[j];
                    final Object valueAfter = tableAfter.getValue(i, name);
                    final Object valueBefore = tableBefore.getValue(i, name);
                    assertThat(valueAfter).as("c=" + name + ",r=" + j)
                            .isEqualTo(valueBefore);
                }
            }
        }
    }

}
