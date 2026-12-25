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
package org.dbunit.dataset.xml;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.File;
import java.io.IOException;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.List;

import org.dbunit.TurkishDefaultLocale;
import org.dbunit.dataset.Column;
import org.dbunit.dataset.DataSetException;
import org.dbunit.dataset.DefaultDataSet;
import org.dbunit.dataset.DefaultTable;
import org.dbunit.dataset.ITableMetaData;
import org.dbunit.dataset.datatype.DataType;
import org.dbunit.dataset.stream.AbstractProducerTest;
import org.dbunit.dataset.stream.DefaultConsumer;
import org.dbunit.dataset.stream.IDataSetProducer;
import org.dbunit.dataset.stream.MockDataSetConsumer;
import org.dbunit.testutil.TestUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.xml.sax.EntityResolver;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;

/**
 * @author Manuel Laflamme
 * @since Apr 28, 2003
 * @version $Revision$
 */
class FlatXmlProducerTest extends AbstractProducerTest
{
    private static final File DATASET_FILE =
            TestUtils.getFile("xml/flatXmlProducerTest.xml");

    @Override
    protected IDataSetProducer createProducer() throws Exception
    {
        final String uri = DATASET_FILE.getAbsoluteFile().toURL().toString();
        final InputSource source = new InputSource(uri);

        return new FlatXmlProducer(source);
    }

    @Test
    void testProduceEmptyDataSet_withEmptyDatasetXml_producesStartAndEndDataSetOnly() throws Exception
    {
        // Setup consumer
        final MockDataSetConsumer consumer = new MockDataSetConsumer();
        consumer.addExpectedStartDataSet();
        consumer.addExpectedEndDataSet();

        // Setup producer
        final String content = "<?xml version=\"1.0\"?>" + "<dataset/>";
        final InputSource source = new InputSource(new StringReader(content));
        final IDataSetProducer producer = new FlatXmlProducer(source);
        producer.setConsumer(consumer);

        // Produce and verify consumer
        producer.produce();
        consumer.verify();
    }

    @ParameterizedTest
    @ValueSource(strings = {"data", "Dataset"})
    void testProduce_rootElementIsNotDataset_failsNamingTheElement(final String rootElement)
    {
        final String content =
                "<" + rootElement + "><ACCOUNT ID='1'/></" + rootElement + ">";
        final InputSource source = new InputSource(new StringReader(content));
        final IDataSetProducer producer = new FlatXmlProducer(source);

        assertThatThrownBy(producer::produce)
                .as("The error must say what is wrong with the file.")
                .isInstanceOf(DataSetException.class)
                .hasMessage("The root element of a flat XML dataset must be <dataset>, but is <"
                        + rootElement + ">.");
    }

    @Test
    void testProduceNoDtd_withXmlHavingNoColumnsInDtd_producesEmptyTableWithNoColumns() throws Exception
    {
        // Setup consumer
        final String tableName = "EMPTY_TABLE";
        final MockDataSetConsumer consumer = new MockDataSetConsumer();
        consumer.addExpectedStartDataSet();
        final Column[] expectedColumns = new Column[0];
        consumer.addExpectedEmptyTable(tableName, expectedColumns);
        consumer.addExpectedEndDataSet();

        // Setup producer
        final String content = "<?xml version=\"1.0\"?>" + "<dataset>"
                + "<EMPTY_TABLE/>" + "</dataset>";
        final InputSource source = new InputSource(new StringReader(content));
        final IDataSetProducer producer = new FlatXmlProducer(source);
        producer.setConsumer(consumer);

        // Produce and verify consumer
        producer.produce();
        consumer.verify();
    }

    @Test
    void testProduceIgnoreDtd_withDtdInXmlButIgnoreDtdFalse_producesEmptyTableWithNoColumns() throws Exception
    {
        // Setup consumer
        final String tableName = "EMPTY_TABLE";
        final MockDataSetConsumer consumer = new MockDataSetConsumer();
        consumer.addExpectedStartDataSet();
        final Column[] expectedColumns = new Column[0];
        consumer.addExpectedEmptyTable(tableName, expectedColumns);
        consumer.addExpectedEndDataSet();

        // Setup producer
        final String content = "<?xml version=\"1.0\"?>"
                + "<!DOCTYPE dataset SYSTEM \"uri:/dummy.dtd\">" + "<dataset>"
                + "<EMPTY_TABLE/>" + "</dataset>";
        final InputSource source = new InputSource(new StringReader(content));
        final IDataSetProducer producer = new FlatXmlProducer(source, false);
        producer.setConsumer(consumer);

        // Produce and verify consumer
        producer.produce();
        consumer.verify();
    }

    @Test
    void testProduceMetaDataSet_withMetaDataSetProvided_usesMetaDataSetColumnsForEmptyTable() throws Exception
    {
        // Setup consumer
        final String tableName = "EMPTY_TABLE";
        final MockDataSetConsumer consumer = new MockDataSetConsumer();
        consumer.addExpectedStartDataSet();
        final Column[] expectedColumns = createExpectedColumns(Column.NULLABLE);
        consumer.addExpectedEmptyTable(tableName, expectedColumns);
        consumer.addExpectedEndDataSet();

        // Setup producer
        final String content = "<?xml version=\"1.0\"?>"
                + "<!DOCTYPE dataset SYSTEM \"urn:/dummy.dtd\">" + "<dataset>"
                + "<EMPTY_TABLE/>" + "</dataset>";
        final InputSource source = new InputSource(new StringReader(content));
        final DefaultDataSet metaDataSet = new DefaultDataSet();
        metaDataSet.addTable(new DefaultTable(tableName, expectedColumns));
        final IDataSetProducer producer =
                new FlatXmlProducer(source, metaDataSet);
        producer.setConsumer(consumer);

        // Produce and verify consumer
        producer.produce();
        consumer.verify();
    }

    @Test
    void testProduceMetaDataSet_withNonDtdMetaDataSetAndTableAbsentFromXmlBody_doesNotAddMissingTable()
            throws Exception
    {
        // Setup consumer
        final String presentTable = "PRESENT_TABLE";
        final String missingTable = "MISSING_TABLE";
        // Deliberately different shapes (name and column count) per table, so a producer
        // bug that mixed up which table's metadata to use would make this test fail
        // instead of passing by coincidence.
        final Column[] presentColumns = new Column[] {
                new Column("PRESENT_COL", DataType.UNKNOWN, Column.NULLABLE)};
        final Column[] missingColumns = new Column[] {
                new Column("MISSING_COL0", DataType.UNKNOWN, Column.NULLABLE),
                new Column("MISSING_COL1", DataType.UNKNOWN, Column.NULLABLE)};
        final MockDataSetConsumer consumer = new MockDataSetConsumer();
        consumer.addExpectedStartDataSet();
        consumer.addExpectedEmptyTable(presentTable, presentColumns);
        // MISSING_TABLE is declared in the supplied metaDataSet but never appears as a row
        // element in the XML body. Unlike DTD-derived metadata, an arbitrary metaDataSet
        // (e.g. a live database's full IDataSet, supplied only to resolve column info) is
        // not an enumeration of the fixture's tables, so it must NOT be added: doing so
        // previously made DELETE_ALL/CLEAN_INSERT touch every table in that broader source,
        // not just the ones the XML body actually mentions (issue #951 regression from #496).
        consumer.addExpectedEndDataSet();

        // Setup producer
        final String content = "<?xml version=\"1.0\"?>"
                + "<!DOCTYPE dataset SYSTEM \"urn:/dummy.dtd\">" + "<dataset>"
                + "<PRESENT_TABLE/>" + "</dataset>";
        final InputSource source = new InputSource(new StringReader(content));
        final DefaultDataSet metaDataSet = new DefaultDataSet();
        metaDataSet.addTable(new DefaultTable(presentTable, presentColumns));
        metaDataSet.addTable(new DefaultTable(missingTable, missingColumns));
        final IDataSetProducer producer =
                new FlatXmlProducer(source, metaDataSet);
        producer.setConsumer(consumer);

        // Produce and verify consumer
        producer.produce();
        consumer.verify();
    }

    @Test
    void testProduceMetaDataSet_withFlatDtdDataSetAndTableAbsentFromXmlBody_addsEmptyTableFromMetaDataSet()
            throws Exception
    {
        // Setup consumer
        final String presentTable = "PRESENT_TABLE";
        final String missingTable = "MISSING_TABLE";
        // Deliberately different shapes (name and column count) per table, so a producer
        // bug that mixed up which table's metadata to use would make this test fail
        // instead of passing by coincidence.
        final Column[] presentColumns = new Column[] {
                new Column("PRESENT_COL", DataType.UNKNOWN, Column.NULLABLE)};
        final Column[] missingColumns = new Column[] {
                new Column("MISSING_COL0", DataType.UNKNOWN, Column.NULLABLE),
                new Column("MISSING_COL1", DataType.UNKNOWN, Column.NULLABLE)};
        final MockDataSetConsumer consumer = new MockDataSetConsumer();
        consumer.addExpectedStartDataSet();
        consumer.addExpectedEmptyTable(presentTable, presentColumns);
        // MISSING_TABLE is declared in the DTD-derived metaDataSet but never appears as a
        // row element in the XML body; it must still be reported, with zero rows and its
        // own column metadata, or a CLEAN_INSERT/DELETE_ALL relying on the produced
        // dataset's table list would silently skip it (issue #496). This mirrors what
        // FlatXmlDataSetBuilder#setMetaDataSetFromDtd builds internally, so that path must
        // keep the #496 backfill even though it is not the inline-parsed-DTD case.
        consumer.addExpectedEmptyTable(missingTable, missingColumns);
        consumer.addExpectedEndDataSet();

        // Setup producer
        final String content = "<?xml version=\"1.0\"?>"
                + "<!DOCTYPE dataset SYSTEM \"urn:/dummy.dtd\">" + "<dataset>"
                + "<PRESENT_TABLE/>" + "</dataset>";
        final InputSource source = new InputSource(new StringReader(content));
        final String dtdContent = "<!ELEMENT dataset (PRESENT_TABLE*,MISSING_TABLE*)>"
                + "<!ATTLIST PRESENT_TABLE PRESENT_COL CDATA #IMPLIED>"
                + "<!ATTLIST MISSING_TABLE MISSING_COL0 CDATA #IMPLIED MISSING_COL1 CDATA #IMPLIED>";
        final FlatDtdDataSet metaDataSet =
                new FlatDtdDataSet(new StringReader(dtdContent));
        final IDataSetProducer producer =
                new FlatXmlProducer(source, metaDataSet);
        producer.setConsumer(consumer);

        // Produce and verify consumer
        producer.produce();
        consumer.verify();
    }

    @Test
    void testProduceCustomEntityResolver_withCustomEntityResolver_usesResolverToLoadDtd() throws Exception
    {
        // Setup consumer
        final String tableName = "EMPTY_TABLE";
        final MockDataSetConsumer consumer = new MockDataSetConsumer();
        consumer.addExpectedStartDataSet();
        final Column[] expectedColumns = createExpectedColumns(Column.NULLABLE);
        consumer.addExpectedEmptyTable(tableName, expectedColumns);
        consumer.addExpectedEndDataSet();

        // Setup producer
        final String dtdContent = "<!ELEMENT dataset (EMPTY_TABLE)>"
                + "<!ATTLIST EMPTY_TABLE " + "COLUMN0 CDATA #IMPLIED "
                + "COLUMN1 CDATA #IMPLIED " + "COLUMN2 CDATA #IMPLIED "
                + "COLUMN3 CDATA #IMPLIED>" + "<!ELEMENT TEST_TABLE EMPTY>";
        final InputSource dtdSource =
                new InputSource(new StringReader(dtdContent));

        final String xmlContent = "<?xml version=\"1.0\"?>"
                + "<!DOCTYPE dataset SYSTEM \"urn:/dummy.dtd\">" + "<dataset>"
                + "<EMPTY_TABLE/>" + "</dataset>";
        final InputSource xmlSource =
                new InputSource(new StringReader(xmlContent));
        final IDataSetProducer producer =
                new FlatXmlProducer(xmlSource, new EntityResolver()
                {
                    @Override
                    public InputSource resolveEntity(final String s,
                            final String s1) throws SAXException, IOException
                    {
                        return dtdSource;
                    }
                });
        producer.setConsumer(consumer);

        // Produce and verify consumer
        producer.produce();
        consumer.verify();
    }

    @Test
    void testProduce_withDtdTablesAbsentFromXmlBody_addsEmptyTablesInDtdOrder() throws Exception
    {
        // Setup consumer
        final String presentTable = "PRESENT_TABLE";
        final String missingTableA = "MISSING_TABLE_A";
        final String missingTableB = "MISSING_TABLE_B";
        // Deliberately different shapes (name and column count) per table, so a producer
        // bug that mixed up which table's metadata to use would make this test fail
        // instead of passing by coincidence.
        final Column[] presentColumns = new Column[] {
                new Column("PRESENT_COL", DataType.UNKNOWN, Column.NULLABLE)};
        final Column[] missingAColumns = new Column[] {
                new Column("MISSING_A_COL", DataType.UNKNOWN, Column.NULLABLE)};
        final Column[] missingBColumns = new Column[] {
                new Column("MISSING_B_COL0", DataType.UNKNOWN, Column.NULLABLE),
                new Column("MISSING_B_COL1", DataType.UNKNOWN, Column.NULLABLE)};
        final MockDataSetConsumer consumer = new MockDataSetConsumer();
        consumer.addExpectedStartDataSet();
        consumer.addExpectedStartTable(presentTable, presentColumns);
        consumer.addExpectedRow(presentTable, new Object[] {"value0"});
        consumer.addExpectedEndTable(presentTable);
        // MISSING_TABLE_A/B are declared in the DTD but never appear as row elements;
        // they must still be reported, with zero rows and their own DTD-sourced column
        // metadata, in DTD declaration order, or a CLEAN_INSERT/DELETE_ALL relying on the
        // produced dataset's table list would silently skip them (issue #496).
        consumer.addExpectedEmptyTable(missingTableA, missingAColumns);
        consumer.addExpectedEmptyTable(missingTableB, missingBColumns);
        consumer.addExpectedEndDataSet();

        // Setup producer
        final String dtdContent =
                "<!ELEMENT dataset (PRESENT_TABLE*,MISSING_TABLE_A*,MISSING_TABLE_B*)>"
                        + "<!ATTLIST PRESENT_TABLE PRESENT_COL CDATA #IMPLIED>"
                        + "<!ATTLIST MISSING_TABLE_A MISSING_A_COL CDATA #IMPLIED>"
                        + "<!ATTLIST MISSING_TABLE_B MISSING_B_COL0 CDATA #IMPLIED MISSING_B_COL1 CDATA #IMPLIED>";
        final InputSource dtdSource =
                new InputSource(new StringReader(dtdContent));

        final String xmlContent = "<?xml version=\"1.0\"?>"
                + "<!DOCTYPE dataset SYSTEM \"urn:/dummy.dtd\">" + "<dataset>"
                + "<PRESENT_TABLE PRESENT_COL=\"value0\"/>" + "</dataset>";
        final InputSource xmlSource =
                new InputSource(new StringReader(xmlContent));
        final IDataSetProducer producer =
                new FlatXmlProducer(xmlSource, new EntityResolver()
                {
                    @Override
                    public InputSource resolveEntity(final String s,
                            final String s1) throws SAXException, IOException
                    {
                        return dtdSource;
                    }
                });
        producer.setConsumer(consumer);

        // Produce and verify consumer
        producer.produce();
        consumer.verify();
    }

    @Test
    void testProduceNotWellFormedXml_withUnclosedDatasetTag_throwsDataSetException() throws Exception
    {
        // Setup consumer
        final MockDataSetConsumer consumer = new MockDataSetConsumer();
        consumer.addExpectedStartDataSet();

        // Setup producer
        final String content = "<?xml version=\"1.0\"?>" + "<dataset>";
        final InputSource source = new InputSource(new StringReader(content));
        final IDataSetProducer producer = new FlatXmlProducer(source);
        producer.setConsumer(consumer);

        // Produce and verify consumer
        assertThrows(DataSetException.class, () -> producer.produce(),
                "Should not be here!");

        consumer.verify();
    }

    @Test
    void testProduce_newColumnAppearsMidTable_columnSensed() throws Exception
    {
        final String tableName = "TABLE_NAME";
        final MockDataSetConsumer consumer = new MockDataSetConsumer();
        consumer.addExpectedStartDataSet();
        // Column sensing runs through a BufferedConsumer, which replays startTable/row
        // once with the final, fully-merged metadata rather than forwarding the
        // intermediate per-row startTable calls FlatXmlProducer issues internally.
        consumer.addExpectedStartTable(tableName,
                new Column[] {new Column("COL0", DataType.UNKNOWN),
                        new Column("COL1", DataType.UNKNOWN)});
        consumer.addExpectedRow(tableName, new Object[] {"value0", null});
        consumer.addExpectedRow(tableName,
                new Object[] {"value0b", "value1b"});
        consumer.addExpectedEndTable(tableName);
        consumer.addExpectedEndDataSet();

        // No DTD, column sensing enabled: COL1 first appears on the second row.
        final String content = "<?xml version=\"1.0\"?>" + "<dataset>"
                + "<TABLE_NAME COL0=\"value0\"/>"
                + "<TABLE_NAME COL0=\"value0b\" COL1=\"value1b\"/>"
                + "</dataset>";
        final InputSource source = new InputSource(new StringReader(content));
        final IDataSetProducer producer =
                new FlatXmlProducer(source, false, true);
        producer.setConsumer(consumer);

        producer.produce();
        consumer.verify();
    }

    @Test
    void testProduce_columnSensingDisabled_missingColumnIgnored() throws Exception
    {
        final String tableName = "TABLE_NAME";
        final MockDataSetConsumer consumer = new MockDataSetConsumer();
        consumer.addExpectedStartDataSet();
        consumer.addExpectedStartTable(tableName,
                new Column[] {new Column("COL0", DataType.UNKNOWN)});
        consumer.addExpectedRow(tableName, new Object[] {"value0"});
        // COL1 on the second row is not part of the metadata and column sensing is
        // disabled, so it must be ignored rather than merged or thrown.
        consumer.addExpectedRow(tableName, new Object[] {"value0b"});
        consumer.addExpectedEndTable(tableName);
        consumer.addExpectedEndDataSet();

        final String content = "<?xml version=\"1.0\"?>" + "<dataset>"
                + "<TABLE_NAME COL0=\"value0\"/>"
                + "<TABLE_NAME COL0=\"value0b\" COL1=\"value1b\"/>"
                + "</dataset>";
        final InputSource source = new InputSource(new StringReader(content));
        final IDataSetProducer producer =
                new FlatXmlProducer(source, false, false);
        producer.setConsumer(consumer);

        producer.produce();
        consumer.verify();
    }

    @Test
    @TurkishDefaultLocale
    void testProduce_turkishLocaleAndCaseVariantColumnName_recognizesSameColumn() throws Exception
    {
        final String tableName = "TABLE_NAME";
        final MockDataSetConsumer consumer = new MockDataSetConsumer();
        consumer.addExpectedStartDataSet();
        consumer.addExpectedStartTable(tableName,
                new Column[] {new Column("id", DataType.UNKNOWN)});
        consumer.addExpectedRow(tableName, new Object[] {"1"});
        consumer.addExpectedRow(tableName, new Object[] {"2"});
        consumer.addExpectedEndTable(tableName);
        consumer.addExpectedEndDataSet();

        // Row 2's "ID" is the same logical column as row 1's "id", just differently
        // cased. Under the Turkish default locale, "id".toUpperCase() produces a
        // dotted capital I ("İD") that does not equal "ID".toUpperCase() ("ID"),
        // so a locale-sensitive comparison would wrongly treat row 2's ID as a new,
        // unrelated column instead of recognizing it as "id".
        final String content = "<?xml version=\"1.0\"?>" + "<dataset>"
                + "<TABLE_NAME id=\"1\"/>" + "<TABLE_NAME ID=\"2\"/>"
                + "</dataset>";
        final InputSource source = new InputSource(new StringReader(content));
        final IDataSetProducer producer =
                new FlatXmlProducer(source, false, true);
        producer.setConsumer(consumer);

        producer.produce();
        consumer.verify();
    }

    @Test
    void testProduce_sameColumnNameAcrossTables_reusesColumnNameStringInstance() throws Exception
    {
        // Two distinct tables sharing a column name, and no DTD/metaDataSet, so both
        // tables' metadata is built straight from SAX attribute names.
        final String content = "<?xml version=\"1.0\"?>" + "<dataset>"
                + "<TABLE_A COL0=\"a0\"/>" + "<TABLE_B COL0=\"b0\"/>"
                + "</dataset>";
        final InputSource source = new InputSource(new StringReader(content));
        final IDataSetProducer producer = new FlatXmlProducer(source);

        final List<ITableMetaData> capturedMetaData = new ArrayList<>();
        producer.setConsumer(new DefaultConsumer()
        {
            @Override
            public void startTable(final ITableMetaData metaData) throws DataSetException
            {
                capturedMetaData.add(metaData);
            }
        });

        producer.produce();

        final String tableAColumnName =
                capturedMetaData.get(0).getColumns()[0].getColumnName();
        final String tableBColumnName =
                capturedMetaData.get(1).getColumns()[0].getColumnName();

        assertThat(tableBColumnName)
                .as("FlatXmlProducer should reuse one column-name String instance "
                        + "across tables sharing a column name instead of allocating "
                        + "a duplicate copy per table.")
                .isSameAs(tableAColumnName);
    }

    @Test
    void testProduce_columnSensedNameMatchesLaterTable_reusesColumnNameStringInstance() throws Exception
    {
        // TABLE_A senses COL_SHARED via handleMissingColumns, introduced only on its
        // second row; TABLE_B declares COL_SHARED directly in its first row, so its
        // metadata comes from createTableMetaData instead. Column sensing must be
        // enabled, or TABLE_A's second row would just log a warning and drop COL_SHARED.
        final String content = "<?xml version=\"1.0\"?>" + "<dataset>"
                + "<TABLE_A COL0=\"a0\"/>"
                + "<TABLE_A COL0=\"a0b\" COL_SHARED=\"a1\"/>"
                + "<TABLE_B COL_SHARED=\"b0\"/>" + "</dataset>";
        final InputSource source = new InputSource(new StringReader(content));
        final IDataSetProducer producer =
                new FlatXmlProducer(source, false, true);

        final List<ITableMetaData> capturedMetaData = new ArrayList<>();
        producer.setConsumer(new DefaultConsumer()
        {
            @Override
            public void startTable(final ITableMetaData metaData) throws DataSetException
            {
                capturedMetaData.add(metaData);
            }
        });

        producer.produce();

        final ITableMetaData tableAMetaData =
                findTableMetaData(capturedMetaData, "TABLE_A");
        final ITableMetaData tableBMetaData =
                findTableMetaData(capturedMetaData, "TABLE_B");

        final int sensedColumnIndex = tableAMetaData.getColumnIndex("COL_SHARED");
        final int declaredColumnIndex = tableBMetaData.getColumnIndex("COL_SHARED");
        final String sensedColumnName =
                tableAMetaData.getColumns()[sensedColumnIndex].getColumnName();
        final String declaredColumnName =
                tableBMetaData.getColumns()[declaredColumnIndex].getColumnName();

        assertThat(sensedColumnName)
                .as("FlatXmlProducer should reuse the same column-name String "
                        + "instance whether a column's metadata comes from column "
                        + "sensing or from a later table's first row.")
                .isSameAs(declaredColumnName);
    }

    private static ITableMetaData findTableMetaData(
            final List<ITableMetaData> capturedMetaData, final String tableName)
    {
        for (final ITableMetaData metaData : capturedMetaData)
        {
            if (metaData.getTableName().equals(tableName))
            {
                return metaData;
            }
        }
        throw new AssertionError("No captured metadata for table " + tableName + ".");
    }

}
