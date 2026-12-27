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
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.File;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.stream.Stream;

import org.dbunit.dataset.CachedDataSet;
import org.dbunit.dataset.Column;
import org.dbunit.dataset.DataSetException;
import org.dbunit.dataset.ITable;
import org.dbunit.dataset.datatype.DataType;
import org.dbunit.dataset.stream.AbstractProducerTest;
import org.dbunit.dataset.stream.IDataSetProducer;
import org.dbunit.dataset.stream.MockDataSetConsumer;
import org.dbunit.testutil.TestUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.xml.sax.InputSource;
import org.xml.sax.SAXParseException;
import org.xml.sax.helpers.AttributesImpl;

/**
 * @author Manuel Laflamme
 * @since Apr 30, 2003
 * @version $Revision$
 */
public class XmlProducerTest extends AbstractProducerTest
{
    private static final File DATASET_FILE =
            TestUtils.getFile("xml/xmlProducerTest.xml");

    @Override
    protected IDataSetProducer createProducer() throws Exception
    {
        final String uri = DATASET_FILE.getAbsoluteFile().toURL().toString();
        final InputSource source = new InputSource(uri);

        final XmlProducer producer = new XmlProducer(source);
        producer.setValidating(true);
        return producer;
    }

    @Override
    protected Column[] createExpectedColumns(final Column.Nullable nullable)
            throws Exception
    {
        return super.createExpectedColumns(Column.NULLABLE_UNKNOWN);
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
        final IDataSetProducer producer = new XmlProducer(source);
        producer.setConsumer(consumer);

        // Produce and verify consumer
        producer.produce();
        consumer.verify();
    }

    @Test
    void testProduceNullValue_withNullAndEmptyValuesInXml_producesCorrectNullAndEmptyValues() throws Exception
    {
        final String tableName = "TEST_TABLE";
        final Column[] expectedColumns =
                new Column[] {new Column("c1", DataType.UNKNOWN),
                        new Column("c2", DataType.UNKNOWN),
                        new Column("c3", DataType.UNKNOWN),};
        final Object[] expectedValues = new Object[] {null, "", "value"};

        // Setup consumer
        final MockDataSetConsumer consumer = new MockDataSetConsumer();
        consumer.addExpectedStartDataSet();
        consumer.addExpectedStartTable(tableName, expectedColumns);
        consumer.addExpectedRow(tableName, expectedValues);
        consumer.addExpectedEndTable(tableName);
        consumer.addExpectedEndDataSet();

        // Setup producer
        final String content = "<?xml version=\"1.0\"?>" + "<dataset>"
                + "   <table name='TEST_TABLE'>" + "       <column>c1</column>"
                + "       <column>c2</column>" + "       <column>c3</column>"
                + "       <row>" + "           <null/>"
                + "           <value></value>"
                + "           <value>value</value>" + "       </row>"
                + "   </table>" + "</dataset>";
        final InputSource source = new InputSource(new StringReader(content));
        final IDataSetProducer producer = new XmlProducer(source);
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
        final IDataSetProducer producer = new XmlProducer(source);
        producer.setConsumer(consumer);

        // Produce and verify consumer
        assertThrows(DataSetException.class, () -> producer.produce(),
                "Should not be here!");

        consumer.verify();
    }

    @Test
    void testProduceInvalidXml_withInvalidRootElementAndValidatingEnabled_throwsDataSetException() throws Exception
    {
        // Setup consumer
        final MockDataSetConsumer consumer = new MockDataSetConsumer();

        // Setup producer
        final String content = "<?xml version=\"1.0\"?>"
                + "<!DOCTYPE dataset SYSTEM \"dataset.dtd\" >" + "<invalid/>";
        final InputSource source = new InputSource(new StringReader(content));
        source.setSystemId("http:/nowhere.to.go");
        final XmlProducer producer = new XmlProducer(source);
        producer.setValidating(true);
        producer.setConsumer(consumer);

        // Produce and verify consumer
        assertThrows(DataSetException.class, () -> producer.produce(),
                "Should not be here!");

        consumer.verify();
    }

    @Test
    void testProduceNoneValue_withValidatingEnabled_producesNoValueSentinel() throws Exception
    {
        final String tableName = "TEST_TABLE";
        final Column[] expectedColumns = new Column[] {
                new Column("c1", DataType.UNKNOWN),
                new Column("c2", DataType.UNKNOWN),};
        final Object[] expectedValues =
                new Object[] {"value", ITable.NO_VALUE};

        // Setup consumer
        final MockDataSetConsumer consumer = new MockDataSetConsumer();
        consumer.addExpectedStartDataSet();
        consumer.addExpectedStartTable(tableName, expectedColumns);
        consumer.addExpectedRow(tableName, expectedValues);
        consumer.addExpectedEndTable(tableName);
        consumer.addExpectedEndDataSet();

        // Setup producer
        final String content = "<?xml version=\"1.0\"?>"
                + "<!DOCTYPE dataset SYSTEM \"dataset.dtd\" >" + "<dataset>"
                + "   <table name='TEST_TABLE'>" + "       <column>c1</column>"
                + "       <column>c2</column>" + "       <row>"
                + "           <value>value</value>" + "           <none/>"
                + "       </row>" + "   </table>" + "</dataset>";
        final InputSource source = new InputSource(new StringReader(content));
        final XmlProducer producer = new XmlProducer(source);
        producer.setValidating(true);
        producer.setConsumer(consumer);

        // Produce and verify consumer
        producer.produce();
        consumer.verify();
    }

    @ParameterizedTest
    @ValueSource(strings = {"<value>WRONG</value>", "<null/>", "<none/>"})
    void testProduce_rowWithMoreValuesThanColumns_failsNamingTheLineTheTableAndTheColumns(
            final String extraValue)
    {
        final XmlProducer producer = makeProducer("<dataset>",
                "<table name='ACCOUNT'>",
                "<column>ID</column>",
                "<row>",
                "<value>1</value>",
                extraValue,
                "</row>",
                "</table>",
                "</dataset>");

        assertThatThrownBy(producer::produce)
                .as("A value without a column must not get lost without a word.")
                .isInstanceOf(DataSetException.class)
                .hasMessage("Line 6: The row has more values than the table ACCOUNT has columns:"
                        + " [ID].");
    }

    @Test
    void testProduce_rowWithFewerValuesThanColumns_fillsTheRowWithNoValue() throws Exception
    {
        final XmlProducer producer = makeProducer("<dataset>",
                "<table name='ACCOUNT'><column>ID</column><column>NAME</column>",
                "<row><value>1</value></row>",
                "</table>",
                "</dataset>");

        final ITable table = new CachedDataSet(producer).getTable("ACCOUNT");

        assertThat(table.getValue(0, "NAME"))
                .as("A row may leave out the values of the last columns.")
                .isSameAs(ITable.NO_VALUE);
    }

    @Test
    void testProduce_columnAfterRow_failsNamingTheLineAndTheTable()
    {
        final XmlProducer producer = makeProducer("<dataset>",
                "<table name='ACCOUNT'>",
                "<column>ID</column>",
                "<row><value>1</value></row>",
                "<column>NAME</column>",
                "</table>",
                "</dataset>");

        assertThatThrownBy(producer::produce).as("The rows before the column lack its value.")
                .isInstanceOf(DataSetException.class)
                .hasMessage("Line 5: The <column> comes after a row of the table ACCOUNT. Every"
                        + " <column> must come before the first <row>.");
    }

    @Test
    void testProduce_columnsAndRowsInEachOfTwoTables_readsBothTables() throws Exception
    {
        final XmlProducer producer = makeProducer("<dataset>",
                "<table name='ACCOUNT'><column>ID</column><row><value>1</value></row></table>",
                "<table name='ORDERS'><column>ID</column><row><value>2</value></row></table>",
                "</dataset>");

        final String[] tableNames = new CachedDataSet(producer).getTableNames();

        assertThat(tableNames).as("The columns of a table may follow the rows of another table.")
                .containsExactly("ACCOUNT", "ORDERS");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "<colum>NAME</colum><row><value>1</value></row> | <colum> in the table ACCOUNT",
            "<row><value>1</value><valu>Ann</valu></row>    | <valu> in the table ACCOUNT",
            "<rwo><value>1</value></rwo>                    | <rwo> in the table ACCOUNT",
            "<row><value><b>1</b></value></row>             | <b> in the table ACCOUNT",
            "<ROW><value>1</value></ROW>                    | <ROW> in the table ACCOUNT",
            "</table><tabel name='ORDERS'/><table name='B'> | <tabel>",
            "</table><note id='1'/><table name='B'>         | <note>"})
    void testProduce_unknownElement_failsNamingTheLineAndTheElements(final String content,
            final String unknownElement)
    {
        final XmlProducer producer = makeProducer("<dataset>",
                "<table name='ACCOUNT'><column>ID</column>",
                content,
                "</table>",
                "</dataset>");

        assertThatThrownBy(producer::produce)
                .as("What the element holds must not get lost without a word.")
                .isInstanceOf(DataSetException.class)
                .hasMessage("Line 3: " + unknownElement + " is not an element of full XML. Its"
                        + " elements are <dataset>, <table>, <column>, <row>, <value>, <null>,"
                        + " and <none>.");
    }

    @ParameterizedTest
    @ValueSource(strings = {"<ACCOUNT ID='1' NAME='Ann'/>", "<ACCOUNT NAME='Ann'/>",
            "<ACCOUNT id='1' name='Ann'/>"})
    void testProduce_flatXml_failsSayingThatTheFileSeemsToBeFlatXml(final String flatRow)
    {
        final XmlProducer producer = makeProducer("<dataset>", flatRow, "</dataset>");

        assertThatThrownBy(producer::produce)
                .as("Flat XML must not read as a dataset without tables.")
                .isInstanceOf(DataSetException.class)
                .hasMessage("Line 2: <ACCOUNT> is not an element of full XML. The file seems to be"
                        + " flat XML: read it with the format flat, FlatXmlDataSetBuilder, or"
                        + " FlatXmlDataFileLoader.");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "<ACCOUNT/><ORDERS ID='1'/>                                             | <ACCOUNT>",
            "<note>text</note><table name='ACCOUNT'><column>ID</column></table>     | <note>",
            "<group><table name='ACCOUNT'><column>ID</column></table></group>       | <group>",
            "<tabel name='ACCOUNT'><column>ID</column></tabel>                      | <tabel>",
            "<role name='admin'/>                                                   | <role>"})
    void testProduce_firstElementUnknownWithNoAttributeOrOnlyName_leavesOpenWhichFormatTheFileHas(
            final String content, final String unknownElement)
    {
        final XmlProducer producer = makeProducer("<dataset>", content, "</dataset>");

        assertThatThrownBy(producer::produce)
                .as("The element can be flat XML, a misspelled <table>, or a custom element.")
                .isInstanceOf(DataSetException.class)
                .hasMessage("Line 2: " + unknownElement + " is not an element of full XML. Its"
                        + " elements are <dataset>, <table>, <column>, <row>, <value>, <null>,"
                        + " and <none>. If the file is flat XML, read it with the format flat,"
                        + " FlatXmlDataSetBuilder, or FlatXmlDataFileLoader.");
    }

    @ParameterizedTest
    @ValueSource(strings = {"data", "Dataset", "table"})
    void testProduce_anotherRootElement_failsNamingTheElement(final String root)
    {
        final XmlProducer producer = makeProducer("<" + root + " name='ACCOUNT'>",
                "</" + root + ">");

        assertThatThrownBy(producer::produce).as("Both XML formats need the same root element.")
                .isInstanceOf(DataSetException.class)
                .hasMessage("Line 1: The root element of a full XML dataset must be <dataset>, but"
                        + " is <" + root + ">.");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "<value>1</value>                | <value> in the table ACCOUNT | <row>     | <table>",
            "<null/>                         | <null> in the table ACCOUNT  | <row>     | <table>",
            "<none/>                         | <none> in the table ACCOUNT  | <row>     | <table>",
            "<row><row/></row>               | <row> in the table ACCOUNT   | <table>   | <row>",
            "<row><column>B</column></row>   | <column> in the table ACCOUNT| <table>   | <row>",
            "<row><value><null/></value></row>| <null> in the table ACCOUNT | <row>     | <value>",
            "<table name='B'/>               | <table> in the table ACCOUNT | <dataset> | <table>",
            "</table><row/><table name='B'>  | <row>                        | <table>   | <dataset>"})
    void testProduce_elementInAWrongPlace_failsNamingBothPlaces(final String content,
            final String element, final String rightPlace, final String wrongPlace)
    {
        final XmlProducer producer = makeProducer("<dataset>",
                "<table name='ACCOUNT'><column>ID</column>",
                content,
                "</table>",
                "</dataset>");

        assertThatThrownBy(producer::produce)
                .as("The message must tell what to correct in the file.")
                .isInstanceOf(DataSetException.class)
                .hasMessage("Line 3: " + element + " must be in a " + rightPlace + ", but is in a "
                        + wrongPlace + ".");
    }

    @ParameterizedTest
    @ValueSource(strings = {"<row ID='1' NAME='Ann'/>",
            "<row ID='1'><value>1</value></row>"})
    void testProduce_rowWithAttributes_failsNamingTheFirstAttribute(final String row)
    {
        final XmlProducer producer = makeProducer("<dataset>",
                "<table name='ACCOUNT'><column>ID</column><column>NAME</column>",
                row,
                "</table>",
                "</dataset>");

        assertThatThrownBy(producer::produce)
                .as("A value in an attribute, as in flat XML, must not get lost without a word.")
                .isInstanceOf(DataSetException.class)
                .hasMessage("Line 3: The <row> in the table ACCOUNT has the attribute ID. Each"
                        + " value of a row must be in a <value>.");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "<row>1, Ann</row>                      | <row> in the table ACCOUNT   | 1, Ann",
            "<row><value>1</value>Ann</row>         | <row> in the table ACCOUNT   | Ann",
            "<row><![CDATA[1]]></row>               | <row> in the table ACCOUNT   | 1",
            "<row><null>1</null></row>              | <null> in the table ACCOUNT  | 1",
            "NAME<row><value>1</value></row>        | <table> in the table ACCOUNT | NAME",
            "</table>a note<table name='ORDERS'>    | <dataset>                    | a note"})
    void testProduce_textOutsideColumnAndValue_failsNamingTheElement(final String content,
            final String element, final String text)
    {
        final XmlProducer producer = makeProducer("<dataset>",
                "<table name='ACCOUNT'><column>ID</column><column>NAME</column>",
                content,
                "</table>",
                "</dataset>");

        assertThatThrownBy(producer::produce)
                .as("The text can be a value, which must not get lost without a word.")
                .isInstanceOf(DataSetException.class)
                .hasMessage("Line 3: The " + element + " has the text \"" + text
                        + "\". Only a <column> and a <value> can have text.");
    }

    private static Stream<Arguments> textsBeforeALineBreak()
    {
        final String fortyLetters = String.join("", Collections.nCopies(40, "x"));
        final String fortyEmojis = String.join("", Collections.nCopies(40, "\uD83D\uDE00"));
        return Stream.of(Arguments.of("=======\n\n\n", "======="),
                Arguments.of("1, Ann\n2, Bob\n", "1, Ann"),
                Arguments.of("<![CDATA[1\n\n]]>", "1"),
                Arguments.of("\uFEFF\n", "\\uFEFF"),
                Arguments.of("\u200B\n", "\\u200B"),
                Arguments.of("a\u00A0b\tc\n", "a\\u00A0b\\u0009c"),
                Arguments.of("Zo\u00EB\u0085\n", "Zo\u00EB\\u0085"),
                Arguments.of(fortyLetters + "\n", fortyLetters),
                Arguments.of(fortyLetters + "x\n", fortyLetters + "..."),
                Arguments.of("<![CDATA[" + fortyEmojis + "\n]]>", fortyEmojis),
                Arguments.of("<![CDATA[" + fortyEmojis + "x\n]]>", fortyEmojis + "..."));
    }

    @ParameterizedTest
    @MethodSource("textsBeforeALineBreak")
    void testProduce_lineBreaksAfterTextOutsideColumnAndValue_failsNamingTheLineAndTheText(
            final String text, final String quotedText)
    {
        final XmlProducer producer = makeProducer("<dataset>",
                "<table name='ACCOUNT'><column>ID</column>",
                "<row><value>1</value></row>",
                "",
                text + "</table>",
                "</dataset>");

        assertThatThrownBy(producer::produce)
                .as("The line of the next tag does not show the text.")
                .isInstanceOf(DataSetException.class)
                .hasMessage("Line 5: The <table> in the table ACCOUNT has the text \"" + quotedText
                        + "\". Only a <column> and a <value> can have text.");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "<table name='ACCOUNT'><column>NAME</column><row><value>Ren&eacute;e</value></row></table>"
                    + " | &eacute; in the table ACCOUNT",
            "<table name='ACCOUNT'><column>STRA&szlig;E</column></table>"
                    + " | &szlig; in the table ACCOUNT",
            "<table name='ACCOUNT'>&nbsp;<column>ID</column></table>"
                    + " | &nbsp; in the table ACCOUNT",
            "&nbsp;<table name='ACCOUNT'><column>ID</column></table> | &nbsp;"})
    void testProduce_undeclaredEntityWithADoctype_failsNamingTheLineAndTheEntity(
            final String content, final String entity)
    {
        final XmlProducer producer = makeProducer("<!DOCTYPE dataset SYSTEM 'dataset.dtd'>",
                "<dataset>", content, "</dataset>");

        assertThatThrownBy(producer::produce)
                .as("The parser leaves the entity out of the text without an error.")
                .isInstanceOf(DataSetException.class)
                .hasMessage("Line 3: The document itself does not declare the entity " + entity
                        + ", and dbUnit reads its own DTD in place of an external one. Write the"
                        + " character itself, or its number, such as &#233;.");
    }

    @Test
    void testProduce_externalDtdDeclaresTheEntity_failsSayingThatDbUnitReadsItsOwnDtd(
            @TempDir final Path directory) throws Exception
    {
        final Path dtd = directory.resolve("accounts.dtd");
        Files.write(dtd, "<!ENTITY bank 'First Bank'>".getBytes(StandardCharsets.UTF_8));
        final XmlProducer producer = makeProducer("<!DOCTYPE dataset SYSTEM '" + dtd.toUri() + "'>",
                "<dataset><table name='ACCOUNT'><column>NAME</column>",
                "<row><value>&bank;</value></row></table></dataset>");

        assertThatThrownBy(producer::produce)
                .as("The DTD of the document declares the entity, but dbUnit does not read it.")
                .isInstanceOf(DataSetException.class)
                .hasMessage("Line 3: The document itself does not declare the entity &bank; in the"
                        + " table ACCOUNT, and dbUnit reads its own DTD in place of an external"
                        + " one. Write the character itself, or its number, such as &#233;.");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {"Ren&eacute;e | Ren\u00e9e", "Ren&#233;e | Ren\u00e9e",
            "Ann &amp; Bob | Ann & Bob"})
    void testProduce_declaredEntityWithADoctype_readsItsText(final String xmlText,
            final String text) throws Exception
    {
        final XmlProducer producer = makeProducer(
                "<!DOCTYPE dataset SYSTEM 'dataset.dtd' [<!ENTITY eacute '&#233;'>]>",
                "<dataset><table name='ACCOUNT'><column>NAME</column>",
                "<row><value>" + xmlText + "</value></row></table></dataset>");

        final ITable table = new CachedDataSet(producer).getTable("ACCOUNT");

        assertThat(table.getValue(0, "NAME"))
                .as("Only an entity without a declaration has no text.").isEqualTo(text);
    }

    @ParameterizedTest
    @ValueSource(strings = {"[dtd]", "%names"})
    void testSkippedEntity_externalDtdOrParameterEntity_doesNotFail(final String name)
    {
        final XmlProducer producer = makeProducer("<dataset/>");

        assertThatCode(() -> producer.skippedEntity(name))
                .as("What a parser skips of the DTD is no text of the document.")
                .doesNotThrowAnyException();
    }

    @Test
    void testProduce_blanksCommentsAndOtherAttributes_readsTheRow() throws Exception
    {
        final String nonBreakingSpace = "\u00a0";
        final XmlProducer producer = makeProducer(
                "<dataset xmlns:xsi='http://www.w3.org/2001/XMLSchema-instance'>",
                nonBreakingSpace + "\t<table name='ACCOUNT' id='a1'> <!-- a note -->",
                "  <column type='INT'>ID</column>",
                "  <row> <!-- Ann -->",
                "    <value name='ID'>1</value> <?note Ann?>",
                "  </row>",
                "</table>",
                "</dataset>");

        final ITable table = new CachedDataSet(producer).getTable("ACCOUNT");

        assertThat(table.getValue(0, "ID")).as("Nothing of the file gets lost.").isEqualTo("1");
    }

    @Test
    void testProduce_datasetInDataset_failsInPlaceOfLosingTheTablesBeforeIt()
    {
        final XmlProducer producer = makeProducer("<dataset>",
                "<table name='ACCOUNT'><column>ID</column></table>",
                "<dataset><table name='ORDERS'><column>ID</column></table></dataset>",
                "</dataset>");

        assertThatThrownBy(producer::produce)
                .as("A second start of the dataset drops the tables that dbUnit read before it.")
                .isInstanceOf(DataSetException.class)
                .hasMessage("Line 3: <dataset> must be the root element, but is in a <dataset>.");
    }

    @Test
    void testProduce_datasetInTable_failsNamingTheTable()
    {
        final XmlProducer producer = makeProducer("<dataset>",
                "<table name='ACCOUNT'><column>ID</column>",
                "<dataset/></table>",
                "</dataset>");

        assertThatThrownBy(producer::produce)
                .as("The message must name the table, as for any other element in a wrong place.")
                .isInstanceOf(DataSetException.class)
                .hasMessage("Line 3: <dataset> in the table ACCOUNT must be the root element,"
                        + " but is in a <table>.");
    }

    @Test
    void testProduce_tableWithoutName_failsNamingTheLine()
    {
        final XmlProducer producer = makeProducer("<dataset>",
                "<table Name='ACCOUNT'><column>ID</column></table>",
                "</dataset>");

        assertThatThrownBy(producer::produce).as("dbUnit needs the name to find the table.")
                .isInstanceOf(DataSetException.class)
                .hasMessage("Line 2: The <table> lacks the attribute name.");
    }

    @Test
    void testProduce_againAfterAFaultyDocument_readsTheNextDocument() throws Exception
    {
        final InputSource source = makeSource("<dataset>",
                "<table name='ACCOUNT'><colum>ID</colum></table>",
                "</dataset>");
        final XmlProducer producer = new XmlProducer(source);
        assertThatThrownBy(producer::produce).as("The first document is faulty.")
                .isInstanceOf(DataSetException.class);
        source.setCharacterStream(makeSource("<dataset>",
                "<table name='ORDERS'><column>ID</column></table>",
                "</dataset>").getCharacterStream());

        final String[] tableNames = new CachedDataSet(producer).getTableNames();

        assertThat(tableNames).as("The producer must forget where the first document broke off.")
                .containsExactly("ORDERS");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "<column>ID</column><row><value>1<b/></value></row> | text<table name='ORDERS'/>"
                    + " | The <dataset> has the text \"text\". Only a <column> and a <value> can"
                    + " have text.",
            "<column>ID<b/></column> | text<table name='ORDERS'/>"
                    + " | The <dataset> has the text \"text\". Only a <column> and a <value> can"
                    + " have text.",
            "<colum>ID</colum> | <ORDERS ID='1'/>"
                    + " | <ORDERS> is not an element of full XML. The file seems to be flat XML:"
                    + " read it with the format flat, FlatXmlDataSetBuilder, or"
                    + " FlatXmlDataFileLoader."})
    void testProduce_againAfterAFaultyDocument_checksTheNextDocumentAsANewProducerDoes(
            final String faultyContent, final String nextContent, final String message)
    {
        final InputSource source = makeSource("<dataset>",
                "<table name='ACCOUNT'>" + faultyContent + "</table>",
                "</dataset>");
        final XmlProducer producer = new XmlProducer(source);
        assertThatThrownBy(producer::produce).as("The first document is faulty.")
                .isInstanceOf(DataSetException.class);
        source.setCharacterStream(
                makeSource("<dataset>", nextContent, "</dataset>").getCharacterStream());

        assertThatThrownBy(producer::produce)
                .as("The producer must forget where the first document broke off.")
                .isInstanceOf(DataSetException.class)
                .hasMessage("Line 2: " + message);
    }

    @Test
    void testCharacters_textWithoutALocator_failsWithoutALine() throws Exception
    {
        final XmlProducer producer = makeProducer("<dataset/>");
        producer.startDocument();
        producer.startElement("", "dataset", "dataset", new AttributesImpl());
        final char[] text = "a note".toCharArray();

        assertThatThrownBy(() -> producer.characters(text, 0, text.length))
                .as("SAX does not oblige a parser to give a locator.")
                .isInstanceOf(SAXParseException.class)
                .hasMessage("The <dataset> has the text \"a note\". Only a <column> and a <value>"
                        + " can have text.");
    }

    private static XmlProducer makeProducer(final String... lines)
    {
        return new XmlProducer(makeSource(lines));
    }

    private static InputSource makeSource(final String... lines)
    {
        final String content = String.join("\n", lines);
        return new InputSource(new StringReader(content));
    }
}
