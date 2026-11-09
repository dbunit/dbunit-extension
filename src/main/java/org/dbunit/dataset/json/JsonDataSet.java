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
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;

import org.dbunit.dataset.CachedDataSet;
import org.dbunit.dataset.DataSetException;
import org.dbunit.dataset.IDataSet;
import org.dbunit.dataset.RequiredLibrary;

/**
 * Reads and writes flat JSON-based dataset documents.
 *
 * <p>Contrary to the flat XML layout, columns are calculated by parsing the entire dataset, not
 * just the first row. Each table is a top-level key in the JSON object, and its value is an array
 * of row objects. The writer leaves a column with a {@code null} value, or with no value, out
 * of a row, except in the first row that has the column, for each table name, which carries
 * the column, so a column that is null in every row survives a read-back.
 *
 * <p>A cell that is a JSON object or array reaches the column type as its compact JSON text,
 * such as {@code {"type":"click"}}, which a text column or a {@code json} or {@code jsonb}
 * column takes as it is. To give a column type its own text form, write the value as a JSON
 * string.
 *
 * <p>The writer writes a date, a time or a timestamp as the JDBC escape text that the column
 * types parse, such as {@code 2024-03-01}, so that a dataset reads back the same day and
 * time in any time zone. A dataset written before 3.5.4, with the number of milliseconds
 * since the epoch, still reads for any date after January 1970.
 *
 * <p>The writer writes a value of any other type than a string, a number, a boolean, an array, a
 * collection or a map, such as the driver's object for a column type that dbUnit does not
 * recognize in a query table, as its {@code toString()} text. Jackson would write it as a JSON
 * object of its properties.
 *
 * <p>The reader reads a string value of any length, such as the Base64 text of a large BLOB that
 * the writer wrote. It lifts the limit that Jackson 2.15 and later set on the length of a string
 * value, 20,000,000 characters since 2.15.1 and 5,000,000 in 2.15.0.
 *
 * <p>Example:
 *
 * <pre>
 * {
 *   "TEST_TABLE": [
 *     {"COL0": "row 0 col 0", "COL1": "row 0 col 1"},
 *     {"COL0": "row 1 col 0"}
 *   ],
 *   "EMPTY_TABLE": []
 * }
 * </pre>
 *
 * @author Jeff Jensen
 */
public class JsonDataSet extends CachedDataSet
{
    /**
     * Creates a JSON dataset from the given file.
     *
     * @param file The JSON file to read.
     * @throws IOException If the file cannot be opened.
     * @throws DataSetException If the JSON content cannot be parsed as a dataset, or Jackson is
     *             not on the classpath.
     */
    public JsonDataSet(final File file) throws IOException, DataSetException
    {
        super(newProducer(file), true);
    }

    /**
     * Creates a JSON dataset from the given input stream. The stream is left open once reading
     * completes; the caller remains responsible for closing it.
     *
     * @param inputStream The stream containing JSON dataset data.
     * @throws DataSetException If the JSON content cannot be parsed as a dataset, or Jackson is
     *             not on the classpath.
     */
    public JsonDataSet(final InputStream inputStream) throws DataSetException
    {
        super(newProducer(inputStream), true);
    }

    /**
     * Writes the specified dataset to the given output stream as JSON, encoded in UTF-8, matching
     * what {@link JsonProducer} decodes.
     *
     * @param dataSet The dataset to write.
     * @param out The stream to write to.
     * @throws DataSetException If the dataset cannot be serialized.
     */
    public static void write(final IDataSet dataSet, final OutputStream out) throws DataSetException
    {
        write(dataSet, new OutputStreamWriter(out, StandardCharsets.UTF_8));
    }

    /**
     * Writes the specified dataset to the given writer as JSON.
     *
     * @param dataSet The dataset to write.
     * @param out The writer to write to.
     * @throws DataSetException If the dataset cannot be serialized, or Jackson is not on the
     *             classpath.
     */
    public static void write(final IDataSet dataSet, final Writer out) throws DataSetException
    {
        requireJackson();
        new JsonWriter(out).write(dataSet);
    }

    private static JsonProducer newProducer(final File file) throws IOException, DataSetException
    {
        requireJackson();
        return new JsonProducer(file);
    }

    private static JsonProducer newProducer(final InputStream inputStream) throws DataSetException
    {
        requireJackson();
        return new JsonProducer(inputStream);
    }

    private static void requireJackson() throws DataSetException
    {
        RequiredLibrary.JACKSON.require(JsonDataSet.class);
    }
}
