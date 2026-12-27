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

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedList;
import java.util.List;

import javax.xml.parsers.ParserConfigurationException;
import javax.xml.parsers.SAXParserFactory;

import org.dbunit.dataset.Column;
import org.dbunit.dataset.Columns;
import org.dbunit.dataset.DataSetException;
import org.dbunit.dataset.DefaultTableMetaData;
import org.dbunit.dataset.ITable;
import org.dbunit.dataset.ITableMetaData;
import org.dbunit.dataset.datatype.DataType;
import org.dbunit.dataset.stream.DefaultConsumer;
import org.dbunit.dataset.stream.IDataSetConsumer;
import org.dbunit.dataset.stream.IDataSetProducer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.xml.sax.Attributes;
import org.xml.sax.ContentHandler;
import org.xml.sax.ErrorHandler;
import org.xml.sax.InputSource;
import org.xml.sax.Locator;
import org.xml.sax.SAXException;
import org.xml.sax.SAXParseException;
import org.xml.sax.XMLReader;
import org.xml.sax.helpers.DefaultHandler;

/**
 * Parses an XML and produces a dataset from it.
 * <p>
 * The XML must have the structure that {@link XmlDataSet} describes, also when the parser does not
 * validate it. {@link #produce()} fails with a {@link DataSetException} that names the line when the
 * XML has another element, an element in a wrong place, a table without a name, a column after a row
 * of its table, a row with more values than its table has columns, a row with an attribute, text
 * outside a column and a value, or an entity in its text that it does not declare itself.
 *
 * @author Manuel Laflamme
 * @author Last changed by: $Author$
 * @version $Revision$ $Date$
 * @since Apr 30, 2003
 */
public class XmlProducer extends DefaultHandler
        implements IDataSetProducer, ContentHandler, ErrorHandler
{

    /**
     * Logger for this class
     */
    private static final Logger logger = LoggerFactory.getLogger(XmlProducer.class);

    private static final IDataSetConsumer EMPTY_CONSUMER = new DefaultConsumer();

    private static final int MAX_QUOTED_CHARACTERS = 40;

    private static final String DATASET = "dataset";
    private static final String TABLE = "table";
    private static final String NAME = "name";
    private static final String COLUMN = "column";
    private static final String ROW = "row";
    private static final String VALUE = "value";
    private static final String NULL = "null";
    private static final String NONE = "none";

    private final InputSource _inputSource;
    private boolean _validating = false;

    private IDataSetConsumer _consumer = EMPTY_CONSUMER;


    private String _activeTableName;
    private ITableMetaData _activeMetaData;

    private List _activeColumnNames;
    private StringBuilder _activeCharacters;
    private List _activeRowValues;

    private final Deque<String> _openElements = new ArrayDeque<>();
    private boolean _tableFound;
    private Locator _locator;

    /**
     * Creates a producer reading XML from the given source.
     *
     * @param inputSource the source to read XML from.
     */
    public XmlProducer(InputSource inputSource)
    {
        _inputSource = inputSource;
    }

    private ITableMetaData createMetaData(String tableName, List columnNames)
    {
        logger.debug("createMetaData(tableName={}, _columnNames={}) - start", tableName, columnNames);

        Column[] columns = new Column[columnNames.size()];
        for (int i = 0; i < columns.length; i++)
        {
            String columnName = (String)columnNames.get(i);
            columns[i] = new Column(columnName, DataType.UNKNOWN);
        }
        DefaultTableMetaData metaData = new DefaultTableMetaData(tableName, columns);
        return metaData;
    }

    /**
     * Sets whether the XML parser validates the document against its DTD.
     *
     * @param validating <code>true</code> to validate the document against its DTD.
     */
    public void setValidating(boolean validating)
    {
        _validating = validating;
    }

    ////////////////////////////////////////////////////////////////////////////
    // IDataSetProducer interface

    public void setConsumer(IDataSetConsumer consumer) throws DataSetException
    {
        logger.debug("setConsumer(consumer={}) - start", consumer);
        _consumer = consumer;
    }

    public void produce() throws DataSetException
    {
        logger.debug("produce() - start");

        try
        {
            SAXParserFactory saxParserFactory = SAXParserFactory.newInstance();
            saxParserFactory.setValidating(_validating);
            XMLReader xmlReader = saxParserFactory.newSAXParser().getXMLReader();

            xmlReader.setContentHandler(this);
            xmlReader.setEntityResolver(this);
            xmlReader.setErrorHandler(this);
            xmlReader.parse(_inputSource);
        }
        catch (ParserConfigurationException e)
        {
            throw new DataSetException(e);
        }
        catch (SAXException e)
        {
            DataSetException exceptionToRethrow = XmlProducer.buildException(e);
            throw exceptionToRethrow;
        }
        catch (IOException e)
        {
            throw new DataSetException(e);
        }
    }

    /**
     * Wraps a {@link SAXException} into a {@link DataSetException}
     * @param cause The cause to be wrapped into a {@link DataSetException}
     * @return A {@link DataSetException} that wraps the given {@link SAXException}
     */
    protected final static DataSetException buildException(SAXException cause) 
    {
        int lineNumber = -1;
        if (cause instanceof SAXParseException)
        {
            lineNumber = ((SAXParseException)cause).getLineNumber();
        }
        Exception exception = cause.getException() == null ? cause : cause.getException();
        String message;
        
        if (lineNumber >= 0)
        {
            message = "Line " + lineNumber + ": " + exception.getMessage();
        }
        else {
            message = exception.getMessage();
        }

        if(exception instanceof DataSetException) {
            return (DataSetException) exception;
        }
        else {
            return new DataSetException(message, exception);
        }
    }

    ////////////////////////////////////////////////////////////////////////////
    // EntityResolver interface

    public InputSource resolveEntity(String publicId, String systemId)
            throws SAXException
    {
        logger.debug("resolveEntity(publicId={}, systemId={}) - start", publicId, systemId);

        InputStream in = getClass().getClassLoader().getResourceAsStream(
                "org/dbunit/dataset/xml/dataset.dtd");
        return (new InputSource(in));
    }

    ////////////////////////////////////////////////////////////////////////
    // ContentHandler interface

    /**
     * Keeps the locator of the parser, which gives the line for the message of an error.
     *
     * @param locator The locator of the parser.
     * @since 3.7.0
     */
    @Override
    public void setDocumentLocator(Locator locator)
    {
        _locator = locator;
    }

    /**
     * Clears the state of the previous parse, which a faulty document can end within any element.
     *
     * @throws SAXException This method does not throw it, but a subclass can.
     * @since 3.7.0
     */
    @Override
    public void startDocument() throws SAXException
    {
        _openElements.clear();
        _activeTableName = null;
        _activeCharacters = null;
        _tableFound = false;
    }

    public void startElement(String uri, String localName, String qName, Attributes attributes) throws SAXException
    {
    	logger.debug("startElement(uri={}, localName={}, qName={}, attributes={}) - start",
    		uri, localName, qName, attributes);

        checkElement(qName, attributes);
        _openElements.push(qName);

        try
        {
            // dataset
            if (qName.equals(DATASET))
            {
                _consumer.startDataSet();
                return;
            }

            // table
            if (qName.equals(TABLE))
            {
                _activeTableName = attributes.getValue(NAME);
                _activeColumnNames = new LinkedList();
                _tableFound = true;
                return;
            }

            // column
            if (qName.equals(COLUMN))
            {
                _activeCharacters = new StringBuilder();
                return;
            }

            // row
            if (qName.equals(ROW))
            {
                // End of metadata at first row
                if (_activeColumnNames != null)
                {
                    _activeMetaData = createMetaData(_activeTableName,_activeColumnNames);
                    _consumer.startTable(_activeMetaData);
                    _activeColumnNames = null;

                }

                _activeRowValues = new LinkedList();
                return;
            }

            // value
            if (qName.equals(VALUE))
            {
                checkColumnForNextValue();
                _activeCharacters = new StringBuilder();
                return;
            }

            // null
            if (qName.equals(NULL))
            {
                checkColumnForNextValue();
                _activeRowValues.add(null);
                return;
            }

            // none
            if (qName.equals(NONE))
            {
                checkColumnForNextValue();
                _activeRowValues.add(ITable.NO_VALUE);
                return;
            }
        }
        catch (DataSetException e)
        {
            throw new SAXException(e);
        }
    }

    private void checkElement(String element, Attributes attributes) throws SAXException
    {
        String parent = _openElements.peek();
        if (parent == null)
        {
            checkRootElement(element);
            return;
        }

        if (element.equals(DATASET))
        {
            throw createException("<dataset>" + describeActiveTable()
                    + " must be the root element, but is in a <" + parent + ">.");
        }

        String expectedParent = getExpectedParent(element);
        if (expectedParent == null)
        {
            throw createUnknownElementException(element, parent, attributes);
        }
        if (!parent.equals(expectedParent))
        {
            throw createException("<" + element + ">" + describeActiveTable() + " must be in a <"
                    + expectedParent + ">, but is in a <" + parent + ">.");
        }

        if (element.equals(TABLE) && attributes.getValue(NAME) == null)
        {
            throw createException("The <table> lacks the attribute name.");
        }

        // The first row ends the metadata
        if (element.equals(COLUMN) && _activeColumnNames == null)
        {
            throw createException("The <column> comes after a row of the table " + _activeTableName
                    + ". Every <column> must come before the first <row>.");
        }

        if (element.equals(ROW) && attributes.getLength() > 0)
        {
            throw createException("The <row>" + describeActiveTable() + " has the attribute "
                    + attributes.getQName(0) + ". Each value of a row must be in a <value>.");
        }
    }

    private void checkRootElement(String element) throws SAXException
    {
        if (!element.equals(DATASET))
        {
            throw createException("The root element of a full XML dataset must be <" + DATASET
                    + ">, but is <" + element + ">.");
        }
    }

    /**
     * Returns the element that must hold the given one, or null when full XML does not have the
     * given element, or has it only as the root element.
     */
    private static String getExpectedParent(String element)
    {
        switch (element)
        {
            case TABLE:
                return DATASET;
            case COLUMN:
            case ROW:
                return TABLE;
            case VALUE:
            case NULL:
            case NONE:
                return ROW;
            default:
                return null;
        }
    }

    private SAXException createUnknownElementException(String element, String parent,
            Attributes attributes)
    {
        String problem = "<" + element + ">" + describeActiveTable()
                + " is not an element of full XML. ";
        String elements = "Its elements are <dataset>, <table>, <column>, <row>, <value>, <null>,"
                + " and <none>.";
        String readFlatXml = "read it with the format flat, FlatXmlDataSetBuilder, or"
                + " FlatXmlDataFileLoader.";

        boolean canBeFlatXml = parent.equals(DATASET) && !_tableFound;
        if (!canBeFlatXml)
        {
            return createException(problem + elements);
        }

        // With only the attribute name, it is a row of flat XML, or a misspelled table element.
        // Without attributes, it is an empty table of flat XML, or a custom element.
        boolean hasOnlyName = attributes.getLength() == 1 && attributes.getValue(NAME) != null;
        if (attributes.getLength() == 0 || hasOnlyName)
        {
            return createException(problem + elements + " If the file is flat XML, " + readFlatXml);
        }
        return createException(problem + "The file seems to be flat XML: " + readFlatXml);
    }

    private void checkColumnForNextValue() throws DataSetException, SAXException
    {
        Column[] columns = _activeMetaData.getColumns();
        if (_activeRowValues.size() >= columns.length)
        {
            throw createException("The row has more values than the table " + _activeTableName
                    + " has columns: " + Columns.getColumnNamesAsString(columns) + ".");
        }
    }

    private String describeActiveTable()
    {
        return _activeTableName == null ? "" : " in the table " + _activeTableName;
    }

    /**
     * Creates an exception that has the line of the current element, which
     * {@link #buildException(SAXException)} puts before the message.
     */
    private SAXException createException(String message)
    {
        return new SAXParseException(message, _locator);
    }

    public void endElement(String uri, String localName, String qName) throws SAXException
    {
    	logger.debug("endElement(uri={}, localName={}, qName={}) - start", uri, localName, qName);

        _openElements.pop();

        try
        {
            // dataset
            if (qName.equals(DATASET))
            {
                _consumer.endDataSet();
                return;
            }

            // table
            if (qName.equals(TABLE))
            {
                // End of metadata
                if (_activeColumnNames != null)
                {
                    _activeMetaData = createMetaData(_activeTableName, _activeColumnNames);
                    _consumer.startTable(_activeMetaData);
                    _activeColumnNames = null;
                }

                _consumer.endTable();
                _activeTableName = null;
                _activeMetaData = null;
                return;
            }

            // column
            if (qName.equals(COLUMN))
            {
                _activeColumnNames.add(_activeCharacters.toString());
                _activeCharacters = null;
                return;
            }

            // row
            if (qName.equals(ROW))
            {
                Object[] values = new Object[_activeMetaData.getColumns().length];
                for (int i = 0; i < values.length; i++)
                {
                    values[i] = (i >= _activeRowValues.size()) ? ITable.NO_VALUE : _activeRowValues.get(i);
                }
                _consumer.row(values);
                _activeRowValues = null;
                return;
            }

            // value
            if (qName.equals(VALUE))
            {
                _activeRowValues.add(_activeCharacters.toString());
                _activeCharacters = null;
                return;
            }

            // null
            if (qName.equals(NULL))
            {
                // Nothing to do, already processed in startElement()
                return;
            }

            // none
            if (qName.equals(NONE))
            {
                // Nothing to do, already processed in startElement()
                return;
            }
        }
        catch (DataSetException e)
        {
            throw new SAXException(e);
        }
    }

    public void characters(char ch[], int start, int length)
            throws SAXException
    {
        if (_activeCharacters == null)
        {
            checkBlank(ch, start, length);
        }
        else
        {
            _activeCharacters.append(ch, start, length);
        }
    }

    private void checkBlank(char[] characters, int start, int length) throws SAXException
    {
        int end = start + length;
        for (int i = start; i < end; i++)
        {
            if (!isBlank(characters[i]))
            {
                String text = new String(characters, i, end - i);
                throw createTextException(text);
            }
        }
    }

    private static boolean isBlank(int character)
    {
        // A non-breaking space is only a space character
        return Character.isWhitespace(character) || Character.isSpaceChar(character);
    }

    /**
     * Creates an exception for a text outside a column and a value, which has the line of the text.
     * The parser hands over a text together with the line breaks after it, so its locator already
     * stands at the end of them.
     */
    private SAXException createTextException(String text)
    {
        String message = "The <" + _openElements.peek() + ">" + describeActiveTable()
                + " has the text \"" + quoteFirstLine(text)
                + "\". Only a <column> and a <value> can have text.";
        if (_locator == null)
        {
            return createException(message);
        }

        int lineBreaks = (int) text.chars().filter(character -> character == '\n').count();
        int lineNumber = _locator.getLineNumber() - lineBreaks;
        return new SAXParseException(message, _locator.getPublicId(), _locator.getSystemId(),
                lineNumber, -1);
    }

    /**
     * Shortens the first line of a text, and writes the code of each character that an editor does
     * not show, such as a byte order mark.
     */
    private static String quoteFirstLine(String text)
    {
        int lineBreak = text.indexOf('\n');
        String line = lineBreak == -1 ? text : text.substring(0, lineBreak);

        StringBuilder quote = new StringBuilder();
        line.codePoints().limit(MAX_QUOTED_CHARACTERS).forEach(character -> {
            if (isHidden(character))
            {
                quote.append(String.format("\\u%04X", character));
            }
            else
            {
                quote.appendCodePoint(character);
            }
        });

        boolean isShortened = line.codePointCount(0, line.length()) > MAX_QUOTED_CHARACTERS;
        if (isShortened)
        {
            quote.append("...");
        }
        return quote.toString();
    }

    private static boolean isHidden(int character)
    {
        boolean isBlankButNoSpace = isBlank(character) && character != ' ';
        return isBlankButNoSpace || Character.isISOControl(character)
                || Character.getType(character) == Character.FORMAT;
    }

    /**
     * Fails for an entity that the document itself does not declare, such as
     * <code>&amp;eacute;</code>.
     * <p>
     * Without a document type declaration, the parser itself fails. With one, a parser that does not
     * validate leaves the entity out of the text, and only calls this method. It also does so when
     * the external DTD of the document declares the entity, as
     * {@link #resolveEntity(String, String)} gives the parser the DTD of dbUnit in place of it.
     *
     * @param name the name of the entity, or <code>[dtd]</code> for the external DTD.
     * @throws SAXException if the document uses the entity in its content.
     * @since 3.7.0
     */
    @Override
    public void skippedEntity(String name) throws SAXException
    {
        // The external DTD, and a parameter entity in a DTD, have no text of the document
        boolean isOfDtd = name.equals("[dtd]") || name.startsWith("%");
        if (!isOfDtd)
        {
            throw createException("The document itself does not declare the entity &" + name + ";"
                    + describeActiveTable()
                    + ", and dbUnit reads its own DTD in place of an external one."
                    + " Write the character itself, or its number, such as &#233;.");
        }
    }

    ////////////////////////////////////////////////////////////////////////////
    // ErrorHandler interface

//    public void warning(SAXParseException e)
//            throws SAXException
//    {
//        throw e;
//    }

    public void error(SAXParseException e)
            throws SAXException
    {
        throw e;
    }

//    public void fatalError(SAXParseException e)
//            throws SAXException
//    {
//        throw e;
//    }


}
