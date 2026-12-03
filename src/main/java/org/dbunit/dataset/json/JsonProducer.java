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

package org.dbunit.dataset.json;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.dbunit.database.AmbiguousTableNameException;
import org.dbunit.dataset.Column;
import org.dbunit.dataset.DataSetException;
import org.dbunit.dataset.DefaultTableMetaData;
import org.dbunit.dataset.ITableMetaData;
import org.dbunit.dataset.RequiredLibrary;
import org.dbunit.dataset.datatype.DataType;
import org.dbunit.dataset.stream.DefaultConsumer;
import org.dbunit.dataset.stream.IDataSetConsumer;
import org.dbunit.dataset.stream.IDataSetProducer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonLocation;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.core.StreamReadConstraints;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Produces a dataset by reading a JSON document.
 *
 * <p>The expected JSON format is a top-level object whose keys are table names and whose values
 * are arrays of row objects. Each row object maps column names to cell values. Missing keys within
 * a row are treated as {@code null} for that column. Column names are matched ignoring case, as
 * in flat XML: a row that spells a column in another case than an earlier row gives its value to
 * the column, which keeps the spelling of its first appearance. Empty tables are represented by empty arrays.
 * A cell that is a JSON object or array reaches the column type as its compact JSON text.
 * The producer rejects a table named twice with an {@link AmbiguousTableNameException}, and a
 * column named twice in one row, whatever the case of its two spellings, with a
 * {@link DataSetException}.
 *
 * <p>The producer reads a string value of any length, such as the Base64 text of a large BLOB
 * that {@link JsonDataSet#write} wrote. It lifts the limit that Jackson 2.15 and later set on
 * the length of a string value, 20,000,000 characters since 2.15.1 and 5,000,000 in 2.15.0, and
 * leaves the other limits of Jackson as they are, such as the 50,000 characters of a property
 * name since 2.16, as a dataset does not reach them.
 *
 * <pre>
 * {
 *   "TABLE_NAME": [
 *     {"COLUMN0": "value", "COLUMN1": "value"},
 *     {"COLUMN0": "value"}
 *   ],
 *   "EMPTY_TABLE": []
 * }
 * </pre>
 *
 * @author Jeff Jensen
 */
public class JsonProducer implements IDataSetProducer
{
    private static final Logger log = LoggerFactory.getLogger(JsonProducer.class);

    private static final IDataSetConsumer EMPTY_CONSUMER = new DefaultConsumer();

    private IDataSetConsumer _consumer = EMPTY_CONSUMER;
    private final InputStream _inputStream;
    private final boolean _autoCloseInputStream;

    /**
     * Creates a producer that reads from the given file, closing the stream it opens on the file
     * once it has produced the dataset, whether or not producing succeeded.
     *
     * @param file The JSON file to read.
     * @throws IOException If the file cannot be opened.
     */
    public JsonProducer(final File file) throws IOException
    {
        this(openAfterCheckingForJackson(file), true);
    }

    /**
     * Creates a producer that reads from the given stream. The stream is left open once reading
     * completes; the caller remains responsible for closing it.
     *
     * @param inputStream The stream containing JSON dataset data.
     */
    public JsonProducer(final InputStream inputStream)
    {
        this(inputStream, false);
    }

    /**
     * Opens {@code file} only once Jackson is known to be present, so a missing library is
     * reported without leaving a file open.
     */
    private static InputStream openAfterCheckingForJackson(final File file) throws IOException
    {
        RequiredLibrary.JACKSON.requireUnchecked(JsonProducer.class);
        return Files.newInputStream(file.toPath());
    }

    /**
     * Creates a producer that reads from the given stream.
     *
     * @param inputStream The stream containing JSON dataset data.
     * @param autoCloseInputStream Whether the producer closes {@code inputStream} once it has
     *            produced the dataset, which it does for a stream it opened itself.
     */
    JsonProducer(final InputStream inputStream, final boolean autoCloseInputStream)
    {
        RequiredLibrary.JACKSON.requireUnchecked(JsonProducer.class);
        this._inputStream = inputStream;
        this._autoCloseInputStream = autoCloseInputStream;
    }

    @Override
    public void setConsumer(final IDataSetConsumer consumer)
    {
        _consumer = consumer;
    }

    /**
     * Reads the document and tells the consumer of each table and row. The producer closes a
     * stream it opened itself, for a {@link File}, afterward, whether or not producing succeeded.
     */
    @Override
    public void produce() throws DataSetException
    {
        try
        {
            _consumer.startDataSet();
            final ObjectMapper mapper = newMapper();
            // a number with a fraction keeps every digit, where a double rounds past about 17
            mapper.enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);
            try (JsonParser parser = mapper.getFactory().createParser(_inputStream))
            {
                parser.configure(JsonParser.Feature.AUTO_CLOSE_SOURCE, _autoCloseInputStream);
                produceFromParser(parser, mapper);
            }
            _consumer.endDataSet();
        }
        catch (final DataSetException e)
        {
            throw e;
        }
        catch (final IOException e)
        {
            throw failureOfReading(e);
        }
        finally
        {
            closeInputStreamIfOwned();
        }
    }

    /**
     * Returns the failure for a document the producer cannot read, which names Jackson's problem
     * and the line and column of the document where it found it, so that the message a data
     * file loader builds from it says what to fix, not only the cause.
     */
    private static DataSetException failureOfReading(final IOException e)
    {
        return new DataSetException("Error reading JSON dataset: " + problemOf(e), e);
    }

    private static String problemOf(final IOException e)
    {
        if (!(e instanceof JsonProcessingException))
        {
            return e.getMessage();
        }
        final JsonProcessingException parsing = (JsonProcessingException) e;
        final String problem = parsing.getOriginalMessage();
        final JsonLocation location = parsing.getLocation();
        if (location == null)
        {
            return problem;
        }
        return problem + " (line " + location.getLineNr() + ", column " + location.getColumnNr()
                + ")";
    }

    /**
     * Closes a stream the producer opened itself. The parser closes it too when producing gets
     * that far, and a second close does nothing.
     */
    private void closeInputStreamIfOwned()
    {
        if (!_autoCloseInputStream)
        {
            return;
        }
        try
        {
            _inputStream.close();
        }
        catch (final IOException e)
        {
            log.debug("Could not close the JSON input stream", e);
        }
    }

    /**
     * Creates the mapper that reads the document, which reads a string value of any length. It
     * lifts the limit that Jackson 2.15 and later set on the length of a string value to protect
     * a service from hostile input, 20,000,000 characters since 2.15.1 and 5,000,000 in 2.15.0. A dataset is a fixture of the test's own
     * project, and a document {@link JsonDataSet#write} wrote must be readable, such as one
     * that holds the Base64 text of a BLOB of about 15 MB. A Jackson older than 2.15 has no
     * such limit and no class to set it.
     */
    private static ObjectMapper newMapper()
    {
        try
        {
            return StringLengthLimit.newMapperWithoutIt();
        }
        catch (final NoClassDefFoundError | NoSuchMethodError e)
        {
            // Jackson before 2.15: there is no limit to lift.
            return new ObjectMapper();
        }
    }

    /**
     * The only code in this producer that uses the classes of Jackson 2.15 and later that limit
     * a string value, kept in a class of its own so that an older Jackson, which has none of
     * them, fails here, where {@link #newMapper()} falls back to the default mapper.
     */
    private static class StringLengthLimit
    {
        private StringLengthLimit()
        {
        }

        static ObjectMapper newMapperWithoutIt()
        {
            final StreamReadConstraints.Builder constraintsBuilder = StreamReadConstraints.builder();
            constraintsBuilder.maxStringLength(Integer.MAX_VALUE);
            final StreamReadConstraints constraints = constraintsBuilder.build();
            final JsonFactory factory = JsonFactory.builder().streamReadConstraints(constraints).build();
            return new ObjectMapper(factory);
        }
    }

    private void produceFromParser(final JsonParser parser, final ObjectMapper mapper)
            throws IOException, DataSetException
    {
        if (parser.nextToken() != JsonToken.START_OBJECT)
        {
            throw new DataSetException("JSON dataset must be a JSON object at the root level");
        }
        final Set<String> seenTables = new LinkedHashSet<>();
        while (parser.nextToken() != JsonToken.END_OBJECT)
        {
            final String tableName = parser.currentName();
            if (!seenTables.add(tableName))
            {
                throw new AmbiguousTableNameException(tableName);
            }
            parser.nextToken();
            final List<Map<String, Object>> rows = parseRows(tableName, parser, mapper);
            final ITableMetaData meta = buildMetaData(tableName, rows);
            _consumer.startTable(meta);
            for (final Map<String, Object> row : rows)
            {
                _consumer.row(buildRow(meta, row));
            }
            _consumer.endTable();
        }
        if (parser.nextToken() != null)
        {
            throw new DataSetException("JSON dataset must not contain content after the root object");
        }
    }

    private List<Map<String, Object>> parseRows(final String tableName, final JsonParser parser,
            final ObjectMapper mapper) throws IOException, DataSetException
    {
        final JsonToken token = parser.currentToken();
        if (token != JsonToken.START_ARRAY)
        {
            throw new DataSetException(
                    "Table '" + tableName + "' must be a JSON array, but was " + token);
        }
        final List<Map<String, Object>> rows = new ArrayList<>();
        int rowIndex = 0;
        while (parser.nextToken() != JsonToken.END_ARRAY)
        {
            final JsonToken rowToken = parser.currentToken();
            if (rowToken == JsonToken.VALUE_NULL)
            {
                rows.add(new LinkedHashMap<String, Object>());
            }
            else if (rowToken == JsonToken.START_OBJECT)
            {
                rows.add(readRow(tableName, rowIndex, parser, mapper));
            }
            else
            {
                throw new DataSetException("Row " + rowIndex + " of table '" + tableName
                        + "' must be a JSON object or null, but was " + rowToken);
            }
            rowIndex++;
        }
        return rows;
    }

    /**
     * Reads the row object the parser is at, its column names mapped to their values. Jackson
     * would keep the last of a column named twice, so this method checks the names as it reads
     * the row.
     */
    private Map<String, Object> readRow(final String tableName, final int rowIndex,
            final JsonParser parser, final ObjectMapper mapper)
            throws IOException, DataSetException
    {
        final Map<String, Object> row = new LinkedHashMap<>();
        final Map<String, String> spellingByColumnKey = new HashMap<>();
        while (parser.nextToken() == JsonToken.FIELD_NAME)
        {
            final String columnName = parser.currentName();
            final String columnKey = columnName.toUpperCase(Locale.ENGLISH);
            final String firstSpelling = spellingByColumnKey.putIfAbsent(columnKey, columnName);
            if (firstSpelling != null)
            {
                final boolean spelledInAnotherCase = !firstSpelling.equals(columnName);
                final String alsoAs;
                if (spelledInAnotherCase)
                {
                    alsoAs = ", also as '" + columnName + "'";
                } else
                {
                    alsoAs = "";
                }
                throw new DataSetException("Row " + rowIndex + " of table '" + tableName
                        + "' names column '" + firstSpelling + "' more than once" + alsoAs
                        + ": a column is named once in a row");
            }
            parser.nextToken();
            row.put(columnName, cellAt(parser, mapper));
        }
        return row;
    }

    /**
     * Returns the value of the cell the parser is at, for the column type. A number with a
     * fraction or an exponent, such as {@code 12.50} or {@code 1.5e3}, is the text of the
     * document, which the column type parses as it does for flat XML and YAML, so a text column
     * gets it as written and a numeric column gets every digit. Any other value is read as
     * {@link #cellOf(Object, ObjectMapper)} says.
     */
    private static Object cellAt(final JsonParser parser, final ObjectMapper mapper)
            throws IOException
    {
        if (parser.currentToken() == JsonToken.VALUE_NUMBER_FLOAT)
        {
            return parser.getText();
        }
        final Object value = mapper.readValue(parser, Object.class);
        return cellOf(value, mapper);
    }

    /**
     * Returns the value a cell hands to the column type. A JSON object or array, which Jackson
     * reads as a {@link Map} or a {@link List}, becomes its compact JSON text, which a
     * {@code json} or {@code jsonb} column or a text column takes as it is, where the
     * {@code toString()} text of the {@link Map} or {@link List} is no JSON. Any other value is
     * the Java value that Jackson read.
     */
    private static Object cellOf(final Object value, final ObjectMapper mapper) throws IOException
    {
        final boolean nested = value instanceof Map || value instanceof List;
        if (nested)
        {
            return mapper.writeValueAsString(value);
        }
        return value;
    }

    private ITableMetaData buildMetaData(final String tableName, final List<Map<String, Object>> rows)
    {
        final Map<String, String> firstSpellingByColumnKey = new LinkedHashMap<>();
        for (final Map<String, Object> row : rows)
        {
            for (final String columnName : row.keySet())
            {
                final String columnKey = columnName.toUpperCase(Locale.ENGLISH);
                firstSpellingByColumnKey.putIfAbsent(columnKey, columnName);
            }
        }
        final List<Column> columns = new ArrayList<>(firstSpellingByColumnKey.size());
        for (final String colName : firstSpellingByColumnKey.values())
        {
            columns.add(new Column(colName, DataType.UNKNOWN));
        }
        return new DefaultTableMetaData(tableName, columns.toArray(new Column[0]));
    }

    private Object[] buildRow(final ITableMetaData meta, final Map<String, Object> row)
            throws DataSetException
    {
        final Object[] result = new Object[meta.getColumns().length];
        for (final Map.Entry<String, Object> cell : row.entrySet())
        {
            final int columnIndex = meta.getColumnIndex(cell.getKey());
            result[columnIndex] = cell.getValue();
        }
        return result;
    }
}
