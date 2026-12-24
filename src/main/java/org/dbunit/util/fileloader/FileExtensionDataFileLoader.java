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

package org.dbunit.util.fileloader;

import java.io.IOException;
import java.net.URL;
import java.util.Locale;
import java.util.Map;

import org.dbunit.dataset.DataSetException;
import org.dbunit.dataset.IDataSet;
import org.dbunit.dataset.xml.FlatXmlDataSetBuilder;

/**
 * {@link DataFileLoader} that chooses the format of each file by its extension: {@code .xml} is
 * flat XML, {@code .json} is JSON, {@code .yaml} and {@code .yml} are YAML, and {@code .xls} and
 * {@code .xlsx} are Excel.
 *
 * <p>
 * It loads no CSV dataset, as that is a directory, and no full XML dataset, as the {@code .xml}
 * extension means flat XML here. Use {@link CsvDataFileLoader} and {@link FullXmlDataFileLoader}
 * for them.
 *
 * <p>
 * Flat XML takes the columns of a table from its first row and ignores, with a warning, a column
 * that only a later row has. To load such a column, give this loader a
 * {@link FlatXmlDataSetBuilder} with column sensing on.
 *
 * @author Jeff Jensen
 * @since 3.7.0
 */
public class FileExtensionDataFileLoader extends AbstractDataFileLoader
{
    private static final DataFileLoader FLAT_XML_DATA_FILE_LOADER = new FlatXmlDataFileLoader();
    private static final DataFileLoader JSON_DATA_FILE_LOADER = new JsonDataFileLoader();
    private static final DataFileLoader YAML_DATA_FILE_LOADER = new YamlDataFileLoader();
    private static final DataFileLoader XLS_DATA_FILE_LOADER = new XlsDataFileLoader();

    private final DataFileLoader flatXmlDataFileLoader;

    /** Create new instance. */
    public FileExtensionDataFileLoader()
    {
        flatXmlDataFileLoader = FLAT_XML_DATA_FILE_LOADER;
    }

    /**
     * Create new instance with replacement objects.
     *
     * @param ro
     *            The replacement objects for use with
     *            {@link org.dbunit.dataset.ReplacementDataSet}.
     */
    public FileExtensionDataFileLoader(final Map<?, ?> ro)
    {
        super(ro);
        flatXmlDataFileLoader = FLAT_XML_DATA_FILE_LOADER;
    }

    /**
     * Create new instance with replacement objects and replacement substrings.
     *
     * @param ro
     *            The replacement objects for use with
     *            {@link org.dbunit.dataset.ReplacementDataSet}.
     * @param rs
     *            The replacement substrings for use with
     *            {@link org.dbunit.dataset.ReplacementDataSet}.
     */
    public FileExtensionDataFileLoader(final Map<?, ?> ro, final Map<?, ?> rs)
    {
        super(ro, rs);
        flatXmlDataFileLoader = FLAT_XML_DATA_FILE_LOADER;
    }

    /**
     * Create new instance that loads the flat XML files with the given builder, for example one
     * with column sensing on.
     *
     * @param flatXmlBuilder
     *            The builder that loads the {@code .xml} files.
     * @throws IllegalArgumentException
     *             If the builder is {@code null}.
     */
    public FileExtensionDataFileLoader(final FlatXmlDataSetBuilder flatXmlBuilder)
    {
        flatXmlDataFileLoader = makeFlatXmlDataFileLoader(flatXmlBuilder);
    }

    /**
     * Create new instance with replacement objects and replacement substrings that loads the
     * flat XML files with the given builder, for example one with column sensing on.
     *
     * @param ro
     *            The replacement objects for use with
     *            {@link org.dbunit.dataset.ReplacementDataSet}.
     * @param rs
     *            The replacement substrings for use with
     *            {@link org.dbunit.dataset.ReplacementDataSet}.
     * @param flatXmlBuilder
     *            The builder that loads the {@code .xml} files.
     * @throws IllegalArgumentException
     *             If the builder is {@code null}.
     */
    public FileExtensionDataFileLoader(final Map<?, ?> ro, final Map<?, ?> rs,
            final FlatXmlDataSetBuilder flatXmlBuilder)
    {
        super(ro, rs);
        flatXmlDataFileLoader = makeFlatXmlDataFileLoader(flatXmlBuilder);
    }

    /**
     * {@inheritDoc}
     *
     * @throws DataSetException
     *             If the loader does not support the extension of the file, or on data errors.
     */
    @Override
    public IDataSet loadDataSet(final URL url) throws DataSetException, IOException
    {
        final String extension = extensionOf(url);
        switch (extension)
        {
            case "xml":
                return flatXmlDataFileLoader.loadDataSet(url);
            case "json":
                return JSON_DATA_FILE_LOADER.loadDataSet(url);
            case "yaml":
            case "yml":
                return YAML_DATA_FILE_LOADER.loadDataSet(url);
            case "xls":
            case "xlsx":
                return XLS_DATA_FILE_LOADER.loadDataSet(url);
            default:
                throw new DataSetException(makeUnsupportedExtensionMessage(url, extension));
        }
    }

    private static String makeUnsupportedExtensionMessage(final URL url, final String extension)
    {
        final String extensionDescription =
                extension.isEmpty() ? "no extension" : "the unsupported extension ." + extension;
        return "The file " + makeSourceName(url) + " has " + extensionDescription
                + ". FileExtensionDataFileLoader loads .xml (flat XML), .json, .yaml, .yml, .xls,"
                + " and .xlsx files. Load a CSV directory with CsvDataFileLoader, its name ending"
                + " with a slash, and a full XML file with FullXmlDataFileLoader.";
    }

    private static DataFileLoader makeFlatXmlDataFileLoader(
            final FlatXmlDataSetBuilder flatXmlBuilder)
    {
        if (flatXmlBuilder == null)
        {
            throw new IllegalArgumentException("The flat XML builder is null.");
        }
        return new FlatXmlDataFileLoader(flatXmlBuilder);
    }

    private static String extensionOf(final URL url)
    {
        final String path = url.getPath();
        final String fileName = path.substring(path.lastIndexOf('/') + 1);
        final int dot = fileName.lastIndexOf('.');
        return dot >= 0 ? fileName.substring(dot + 1).toLowerCase(Locale.ENGLISH) : "";
    }
}
