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
 * @since 3.6.0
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
                .as("An uppercase extension must dispatch the same as its lowercase form,"
                        + " not be rejected as unsupported.")
                .containsExactly("TEST_TABLE");
    }

    @Test
    void testLoad_dotInDirectoryNameBeforeExtension_usesTheFileNamesExtension()
            throws Exception
    {
        final IDataSet ds =
                loader.load("/org/dbunit/util/fileloader/v1.2/test.xml");

        assertThat(ds.getTableNames())
                .as("The extension must come from the file name, not the last '.' anywhere"
                        + " in the path - a directory named 'v1.2' must not be mistaken for"
                        + " a '.2' extension.")
                .containsExactly("TEST_TABLE");
    }

    @Test
    void testLoad_unsupportedExtension_throwsWithSupportedExtensionsHint()
    {
        assertThatThrownBy(() -> loader
                .load("/org/dbunit/util/fileloader/test.unsupported"))
                        .as("Unsupported extension must throw naming the file and"
                                + " its extension and listing the supported ones.")
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessageContaining("fileloader/test.unsupported")
                        .hasMessageContaining("unsupported dataset file extension: .unsupported")
                        .hasMessageContaining("Supported extensions");
    }

    @Test
    void testLoad_malformedFileOfSupportedExtension_surfacesTheParseFailureNotADispatchError()
    {
        assertThatThrownBy(
                () -> loader.load("/org/dbunit/util/fileloader/malformed.xml"))
                        .as("A malformed file of a dispatched extension must surface the"
                                + " delegate loader's parse failure (wrapped, naming the file),"
                                + " not be masked as an unsupported-extension"
                                + " IllegalArgumentException.")
                        .isInstanceOf(DatabaseUnitRuntimeException.class)
                        .hasMessageContaining("malformed.xml")
                        .isNotInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void testLoad_fullXmlFile_throwsIllegalArgumentExceptionNamingTheFileAndTheFullXmlLoader()
    {
        assertThatThrownBy(() -> loader.load("/xml/xmlTableTest.xml"))
                .as("A full XML file would load as tables named table, column, row, value, null"
                        + " and none, so it must be rejected, naming the file and the loader that"
                        + " reads it.")
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("xmlTableTest.xml")
                .hasMessageContaining("looks like a full XML dataset")
                .hasMessageContaining("FullXmlDataFileLoader");
    }

    @Test
    void testLoad_fullXmlFileWithColumnsButNoRows_throwsIllegalArgumentException()
    {
        assertThatThrownBy(
                () -> loader.load("/org/dbunit/util/fileloader/full-xml-columns-only.xml"))
                .as("A full XML file with columns but no rows would load as tables named table"
                        + " and column, so it must be rejected.")
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("looks like a full XML dataset");
    }

    @Test
    void testLoad_fullXmlFileWithDoctypeNamingTheFullXmlDtd_throwsIllegalArgumentExceptionWithTheFlatLoadFailureAsCause()
    {
        assertThatThrownBy(
                () -> loader.load("/org/dbunit/util/fileloader/doctype/full-xml-doctype.xml"))
                .as("A full XML file with the DOCTYPE of the site's sample must be rejected as"
                        + " any full XML file is, not fail with the flat XML load's"
                        + " NoSuchTableException for its first column element.")
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("full-xml-doctype.xml")
                .hasMessageContaining("looks like a full XML dataset")
                .hasMessageContaining("FullXmlDataFileLoader")
                .hasCauseInstanceOf(NoSuchTableException.class);
    }

    @Test
    void testLoad_fullXmlFileWithDoctypeNamingAMissingDtd_throwsIllegalArgumentException()
    {
        assertThatThrownBy(() -> loader
                .load("/org/dbunit/util/fileloader/doctype/full-xml-doctype-missing-dtd.xml"))
                .as("A full XML file whose DTD cannot be read must be rejected as a full XML"
                        + " file, as the DTD plays no part in telling it is one.")
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("looks like a full XML dataset")
                .hasMessageContaining("FullXmlDataFileLoader")
                .hasCauseInstanceOf(DataSetException.class);
    }

    @Test
    void testLoad_flatXmlWithDtdOfItsOwn_stillLoads() throws Exception
    {
        final IDataSet ds =
                loader.load("/org/dbunit/util/fileloader/doctype/flat-xml-doctype.xml");

        assertThat(ds.getTableNames()).as("A flat XML file with a DTD of its own still loads.")
                .containsExactly("A");
    }

    @Test
    void testLoad_flatXmlWhoseDtdLacksOneOfItsTables_stillFailsWithTheFlatLoadFailure()
    {
        assertThatThrownBy(() -> loader
                .load("/org/dbunit/util/fileloader/doctype/flat-xml-doctype-dtd-lacks-table.xml"))
                .as("A flat XML file that its DTD does not describe is no full XML file, so its"
                        + " flat XML load failure is thrown as it was.")
                .isInstanceOf(DatabaseUnitRuntimeException.class)
                .isNotInstanceOf(IllegalArgumentException.class)
                .hasCauseInstanceOf(NoSuchTableException.class);
    }

    @Test
    void testLoad_flatXmlWithTableNamedTableButNoColumnOrRowTable_stillLoads() throws Exception
    {
        final IDataSet ds = loader.load("/org/dbunit/util/fileloader/table-named-table.xml");

        assertThat(ds.getTableNames())
                .as("A flat XML dataset with a table named table that has a name column is no"
                        + " full XML dataset without a table named column or row.")
                .containsExactly("table");
    }

    @Test
    void testLoad_flatXmlWithColumnAndRowTablesButNoTableTable_stillLoads() throws Exception
    {
        final IDataSet ds = loader.load("/org/dbunit/util/fileloader/column-and-row-tables.xml");

        assertThat(ds.getTableNames())
                .as("A flat XML dataset with tables named column and row is no full XML dataset"
                        + " without a table named table.")
                .containsExactly("column", "row");
    }

    @Test
    void testLoad_flatXmlWithTableTableAndAColumnTableThatHasAColumn_stillLoads()
            throws Exception
    {
        final IDataSet ds =
                loader.load("/org/dbunit/util/fileloader/column-table-with-a-column.xml");

        assertThat(ds.getTableNames())
                .as("A full XML column element has no attributes, so a flat XML dataset whose"
                        + " table named column has a column is no full XML dataset.")
                .containsExactly("table", "column");
    }

    @Test
    void testLoad_flatXmlWithTableTableThatHasAColumnBesideName_stillLoads() throws Exception
    {
        final IDataSet ds =
                loader.load("/org/dbunit/util/fileloader/table-table-with-another-column.xml");

        assertThat(ds.getTableNames())
                .as("A full XML table element has only the name attribute, so a flat XML dataset"
                        + " whose table named table has another column is no full XML dataset.")
                .containsExactly("table", "row");
    }

    @Test
    void testLoad_flatXmlWithAnotherTableBesideTheFullXmlTables_stillLoads() throws Exception
    {
        final IDataSet ds =
                loader.load("/org/dbunit/util/fileloader/full-shape-and-another-table.xml");

        assertThat(ds.getTableNames())
                .as("A full XML dataset loads as flat XML only as tables named after its"
                        + " elements, so a flat XML dataset with another table is no full XML"
                        + " dataset.")
                .containsExactly("table", "row", "TEST_TABLE");
    }

    @Test
    void testLoad_flatXmlOfTheFullXmlShapeInUpperCase_stillLoads() throws Exception
    {
        final IDataSet ds = loader.load("/org/dbunit/util/fileloader/upper-case-full-shape.xml");

        assertThat(ds.getTableNames())
                .as("The full XML loader reads lower case element names only, so a flat XML"
                        + " dataset with tables named TABLE and ROW is no full XML dataset.")
                .containsExactly("TABLE", "ROW");
    }

    @Test
    void testLoad_noExtensionAtAll_throwsWithSupportedExtensionsHint()
    {
        assertThatThrownBy(() -> loader
                .load("/org/dbunit/util/fileloader/testnoextension"))
                        .as("A file name with no '.' at all must be rejected the same as an"
                                + " unsupported extension, not throw a different, confusing"
                                + " error.")
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessageContaining("fileloader/testnoextension")
                        .hasMessageContaining("Supported extensions")
                        .as("The no-extension case must read as \"extension: (none)\", not the"
                                + " confusing \"extension: .\" a bare, empty extension would"
                                + " otherwise produce.")
                        .hasMessageContaining("extension: (none)")
                        .hasMessageNotContaining("extension: .");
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
        final FlatXmlDataSetBuilder builder =
                new FlatXmlDataSetBuilder().setColumnSensing(true);
        final FileExtensionDataFileLoader columnSensingLoader =
                new FileExtensionDataFileLoader(replacementObjects, new HashMap<>(), builder);

        final IDataSet ds = columnSensingLoader
                .load("/org/dbunit/util/fileloader/column-sensing-test.xml");

        assertThat(ds.getTable("TEST_TABLE").getValue(1, "COL1"))
                .as("The loader must sense the column of the second row and replace its"
                        + " token.")
                .isEqualTo("val 1");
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
                .as("A null flat XML builder must be rejected when the loader is built, not"
                        + " when it first loads a flat XML file.")
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The flat XML builder is null.");
    }
}
