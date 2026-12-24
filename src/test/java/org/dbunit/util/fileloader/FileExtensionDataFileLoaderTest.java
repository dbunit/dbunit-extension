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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.net.URL;
import java.util.HashMap;
import java.util.Map;

import org.dbunit.DatabaseUnitRuntimeException;
import org.dbunit.dataset.Column;
import org.dbunit.dataset.Columns;
import org.dbunit.dataset.DataSetException;
import org.dbunit.dataset.IDataSet;
import org.dbunit.dataset.ITable;
import org.dbunit.dataset.NoSuchTableException;
import org.dbunit.dataset.xml.FlatXmlDataSetBuilder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * @author Jeff Jensen
 * @since 3.7.0
 */
class FileExtensionDataFileLoaderTest
{
    FileExtensionDataFileLoader loader = null;

    @BeforeEach
    protected void setUp() throws Exception
    {
        loader = new FileExtensionDataFileLoader();
    }

    @Test
    void testLoad_xmlExtension_dispatchesToFlatXmlDataFileLoader() throws Exception
    {
        final IDataSet ds =
                loader.load("/org/dbunit/util/fileloader/test.xml");

        assertThat(ds.getTableNames()).as("Unexpected tables in dataset.")
                .containsExactly("TEST_TABLE");
    }

    @Test
    void testLoad_jsonExtension_dispatchesToJsonDataFileLoader() throws Exception
    {
        final IDataSet ds =
                loader.load("/org/dbunit/util/fileloader/test.json");

        assertThat(ds.getTableNames()).as("Unexpected tables in dataset.")
                .containsExactly("TEST_TABLE");
    }

    @Test
    void testLoad_yamlExtension_dispatchesToYamlDataFileLoader() throws Exception
    {
        final IDataSet ds =
                loader.load("/org/dbunit/util/fileloader/test.yaml");

        assertThat(ds.getTableNames()).as("Unexpected tables in dataset.")
                .containsExactly("TEST_TABLE");
    }

    @Test
    void testLoad_ymlExtension_dispatchesToYamlDataFileLoader() throws Exception
    {
        final IDataSet ds =
                loader.load("/org/dbunit/util/fileloader/test.yml");

        assertThat(ds.getTableNames()).as("Unexpected tables in dataset.")
                .containsExactly("TEST_TABLE");
    }

    @ParameterizedTest
    @ValueSource(strings = {"test.json", "test.yaml", "test.yml"})
    void testLoad_jsonAndYamlFiles_lookTablesUpCaseSensitively(final String fileName)
            throws Exception
    {
        final IDataSet ds = loader.load("/org/dbunit/util/fileloader/" + fileName);

        assertThatThrownBy(() -> ds.getTable("test_table"))
                .as("A JSON or YAML dataset looks tables up case-sensitively, also as a loader"
                        + " returns it, so only the name as written finds the table.")
                .isInstanceOf(NoSuchTableException.class);
        assertThat(ds.getTable("TEST_TABLE").getTableMetaData().getTableName())
                .as("The name as written finds the table.").isEqualTo("TEST_TABLE");
    }

    @Test
    void testLoad_flatXmlFile_looksTablesUpIgnoringCase() throws Exception
    {
        final IDataSet ds = loader.load("/org/dbunit/util/fileloader/test.xml");

        assertThat(ds.getTable("test_table").getTableMetaData().getTableName())
                .as("A flat XML dataset finds a table by its name without regard to case.")
                .isEqualTo("TEST_TABLE");
    }

    @Test
    void testLoad_xlsExtension_dispatchesToXlsDataFileLoader() throws Exception
    {
        final IDataSet ds = loader.load("/xml/dataSetTest.xls");

        assertThat(ds.getTableNames()).as("No tables found in dataset.")
                .hasSizeGreaterThan(0);
    }

    @Test
    void testLoad_xlsxExtension_dispatchesToXlsDataFileLoader() throws Exception
    {
        final IDataSet ds =
                loader.load("/excel/XlsDataSetWriterCellStyleCaching.xlsx");

        assertThat(ds.getTableNames()).as("No tables found in dataset.")
                .hasSizeGreaterThan(0);
    }

    @Test
    void testLoad_uppercaseExtension_dispatchesTheSameAsLowercase() throws Exception
    {
        final IDataSet ds =
                loader.load("/org/dbunit/util/fileloader/test-uppercase.XML");

        assertThat(ds.getTableNames())
                .as("The loader must dispatch an uppercase extension the same as its lowercase"
                        + " form, not reject it as unsupported.")
                .containsExactly("TEST_TABLE");
    }

    @Test
    void testLoad_dotInDirectoryNameBeforeExtension_usesTheFileNamesExtension()
            throws Exception
    {
        final IDataSet ds =
                loader.load("/org/dbunit/util/fileloader/v1.2/test.xml");

        assertThat(ds.getTableNames())
                .as("The loader must load a file from a directory whose name has a '.'.")
                .containsExactly("TEST_TABLE");
    }

    @Test
    void testLoad_dotInDirectoryNameAndNoExtension_saysThatTheFileHasNoExtension()
    {
        assertThatThrownBy(() -> loader
                .load("/org/dbunit/util/fileloader/v1.2/testnoextension"))
                        .as("The extension must come from the file name, so the '.2' of the"
                                + " directory must not count.")
                        .hasMessageContaining("v1.2/testnoextension has no extension.");
    }

    @Test
    void testLoad_unsupportedExtension_throwsNamingTheFileAndTheSupportedExtensions()
    {
        assertThatThrownBy(() -> loader
                .load("/org/dbunit/util/fileloader/test.unsupported"))
                        .as("Unsupported extension must throw naming the file and"
                                + " its extension and listing the supported ones.")
                        .isInstanceOf(DatabaseUnitRuntimeException.class)
                        .hasCauseInstanceOf(DataSetException.class)
                        .hasMessageEndingWith("fileloader/test.unsupported has the unsupported"
                                + " extension .unsupported. FileExtensionDataFileLoader loads"
                                + " .xml (flat XML), .json, .yaml, .yml, .xls, and .xlsx files."
                                + " Load a CSV directory with CsvDataFileLoader, its name ending"
                                + " with a slash, and a full XML file with FullXmlDataFileLoader.'");
    }

    @Test
    void testLoadDataSet_unsupportedExtension_throwsDataSetException()
    {
        final URL url = getClass().getResource("/org/dbunit/util/fileloader/test.unsupported");

        assertThatThrownBy(() -> loader.loadDataSet(url))
                .as("loadDataSet() must report an unsupported extension with the exception that"
                        + " its contract names, so that load() can wrap it as it does every other"
                        + " failure.")
                .isInstanceOf(DataSetException.class)
                .hasMessageContaining("has the unsupported extension .unsupported.");
    }

    @Test
    void testLoadDataSet_urlWithAPasswordAndASignature_leavesThemOutOfTheMessage() throws Exception
    {
        final String address = "http://user:secret@localhost:8080/accounts.txt?sig=token#part";
        final URL url = URI.create(address).toURL();

        assertThatThrownBy(() -> loader.loadDataSet(url))
                .as("A message ends up in logs, which must not show a password or a signature.")
                .isInstanceOf(DataSetException.class)
                .hasMessageStartingWith("The file http://localhost:8080/accounts.txt has the"
                        + " unsupported extension .txt.");
    }

    @Test
    void testLoad_malformedFileOfSupportedExtension_surfacesTheParseFailureNotADispatchError()
    {
        assertThatThrownBy(
                () -> loader.load("/org/dbunit/util/fileloader/malformed.xml"))
                        .as("The loader must surface the parse failure of a malformed file and"
                                + " name the file, not report the extension.")
                        .isInstanceOf(DatabaseUnitRuntimeException.class)
                        .hasMessageContaining("malformed.xml")
                        .hasMessageNotContaining("FileExtensionDataFileLoader loads");
    }

    @Test
    void testLoad_noExtensionAtAll_throwsNamingTheFileAndTheSupportedExtensions()
    {
        assertThatThrownBy(() -> loader
                .load("/org/dbunit/util/fileloader/testnoextension"))
                        .as("The loader must reject a file name with no '.' at all the same as an"
                                + " unsupported extension, not throw a different, confusing"
                                + " error.")
                        .isInstanceOf(DatabaseUnitRuntimeException.class)
                        .hasCauseInstanceOf(DataSetException.class)
                        .hasMessageContaining("fileloader/testnoextension has no extension."
                                + " FileExtensionDataFileLoader loads .xml");
    }

    @Test
    void testConstructor_withReplacementObjectsArgument_appliesThemSameAsNoArgConstructor()
            throws Exception
    {
        final Map<String, Object> replacements = new HashMap<>();
        replacements.put("[FIRST]", "[SECOND]");
        replacements.put("[SECOND]", null);
        final FileExtensionDataFileLoader loaderWithReplacements =
                new FileExtensionDataFileLoader(replacements);

        final IDataSet ds = loaderWithReplacements.load(
                "/org/dbunit/util/fileloader/replacement-token-test.xml");

        assertThat(ds.getTable("TOKEN_TABLE").getValue(0, "COL0"))
                .as("The (Map ro) constructor must apply its replacement objects the same way"
                        + " addReplacementObjects() does on a no-arg-constructed instance.")
                .isEqualTo("[SECOND]");
    }

    @Test
    void testConstructor_replacementObjectsAndSubstrings_replacesBoth() throws Exception
    {
        final Map<String, Object> replacementObjects = new HashMap<>();
        replacementObjects.put("row 0", "object");
        final Map<String, String> replacementSubstrings = new HashMap<>();
        replacementSubstrings.put("val", "substring");
        final FileExtensionDataFileLoader loaderWithReplacements =
                new FileExtensionDataFileLoader(replacementObjects, replacementSubstrings);

        final IDataSet ds =
                loaderWithReplacements.load("/org/dbunit/util/fileloader/test.xml");
        final ITable table = ds.getTable("TEST_TABLE");

        assertThat(table.getValue(0, "COL0"))
                .as("The loader must apply the replacement objects of its constructor.")
                .isEqualTo("object");
        assertThat(table.getValue(0, "COL1"))
                .as("The loader must apply the replacement substrings of its constructor.")
                .isEqualTo("substring 0");
    }

    @Test
    void testLoad_replacementTokensConfigured_appliesSubstitutionExactlyOnce()
            throws Exception
    {
        final Map<String, Object> replacements = new HashMap<>();
        replacements.put("[FIRST]", "[SECOND]");
        replacements.put("[SECOND]", null);
        loader.addReplacementObjects(replacements);

        final IDataSet ds = loader.load(
                "/org/dbunit/util/fileloader/replacement-token-test.xml");
        final ITable table = ds.getTable("TOKEN_TABLE");

        assertThat(table.getValue(0, "COL0"))
                .as("A second replacement pass would resolve [SECOND] to null; the loaded"
                        + " value must stay [SECOND], proving substitution ran exactly once.")
                .isEqualTo("[SECOND]");
    }

    @Test
    void testLoad_xmlWithAColumnOnlyALaterRowHas_takesTheColumnsOfTheFirstRow()
            throws Exception
    {
        final IDataSet ds =
                loader.load("/org/dbunit/util/fileloader/column-sensing-test.xml");
        final Column[] columns = ds.getTable("TEST_TABLE").getTableMetaData().getColumns();

        assertThat(Columns.getColumnNames(columns))
                .as("Without a column sensing builder, flat XML takes the columns of a table"
                        + " from its first row.")
                .containsExactly("COL0");
    }

    @Test
    void testLoad_columnSensingBuilder_loadsAColumnOnlyALaterRowHas() throws Exception
    {
        final FlatXmlDataSetBuilder builder =
                new FlatXmlDataSetBuilder().setColumnSensing(true);
        final FileExtensionDataFileLoader columnSensingLoader =
                new FileExtensionDataFileLoader(builder);

        final IDataSet ds = columnSensingLoader
                .load("/org/dbunit/util/fileloader/column-sensing-test.xml");

        assertThat(ds.getTable("TEST_TABLE").getValue(1, "COL1"))
                .as("A flat XML builder with column sensing on must load the column that only"
                        + " the second row has.")
                .isEqualTo("[TOKEN]");
    }

    @Test
    void testLoad_replacementObjectsAndColumnSensingBuilder_appliesBoth() throws Exception
    {
        final Map<String, Object> replacementObjects = new HashMap<>();
        replacementObjects.put("[TOKEN]", "val 1");
        final Map<String, String> replacementSubstrings = new HashMap<>();
        replacementSubstrings.put("row", "line");
        final FlatXmlDataSetBuilder builder =
                new FlatXmlDataSetBuilder().setColumnSensing(true);
        final FileExtensionDataFileLoader columnSensingLoader = new FileExtensionDataFileLoader(
                replacementObjects, replacementSubstrings, builder);

        final IDataSet ds = columnSensingLoader
                .load("/org/dbunit/util/fileloader/column-sensing-test.xml");

        final ITable table = ds.getTable("TEST_TABLE");
        assertThat(table.getValue(1, "COL1"))
                .as("The loader must sense the column of the second row and replace its"
                        + " token.")
                .isEqualTo("val 1");
        assertThat(table.getValue(1, "COL0"))
                .as("The loader must apply the replacement substrings of its constructor.")
                .isEqualTo("line 1");
    }

    @Test
    void testLoad_columnSensingBuilder_stillDispatchesTheOtherFormats() throws Exception
    {
        final FileExtensionDataFileLoader columnSensingLoader = new FileExtensionDataFileLoader(
                new FlatXmlDataSetBuilder().setColumnSensing(true));

        final IDataSet ds = columnSensingLoader.load("/org/dbunit/util/fileloader/test.json");

        assertThat(ds.getTableNames())
                .as("The flat XML builder must not change how the other formats load.")
                .containsExactly("TEST_TABLE");
    }

    @Test
    void testConstructor_nullFlatXmlBuilder_throwsIllegalArgumentException()
    {
        assertThatThrownBy(() -> new FileExtensionDataFileLoader((FlatXmlDataSetBuilder) null))
                .as("The constructor must reject a null flat XML builder, so that the loader does"
                        + " not fail only when it first loads a flat XML file.")
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The flat XML builder is null.");
    }
}
