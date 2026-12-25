/*
 *
 * The DbUnit Database Testing Framework
 * Copyright (C)2002-2008, DbUnit.org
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

import java.io.IOException;
import java.io.OutputStream;
import java.net.URL;
import java.net.URLConnection;
import java.net.URLStreamHandler;
import java.nio.file.Files;
import java.nio.file.Path;

import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Workbook;
import org.dbunit.DatabaseUnitRuntimeException;
import org.dbunit.dataset.DataSetException;
import org.dbunit.dataset.IDataSet;
import org.dbunit.dataset.excel.XlsDataSet;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * @author Jeff Jensen jeffjensen AT users.sourceforge.net
 * @author Last changed by: $Author$
 * @version $Revision$ $Date$
 * @since 2.4.8
 */
class XlsDataFileLoaderTest
{
    XlsDataFileLoader loader = null;

    /**
     * {@inheritDoc}
     */
    @BeforeEach
    protected void setUp() throws Exception
    {
        loader = new XlsDataFileLoader();
    }

    /**
     * Test can load the specified file.
     */
    @Test
    void testLoad_withValidXlsFile_returnsNonEmptyDataSet() throws DataSetException
    {
        final String filename = "/xml/dataSetTest.xls";
        final IDataSet ds = loader.load(filename);
        assertThat(ds.getTableNames()).as("No tables found in dataset.")
                .hasSizeGreaterThan(0);
        // DataSet loading tests verify data accuracy
    }

    @Test
    void testLoad_emptyFile_failsNamingTheFile()
    {
        final String filename = "/org/dbunit/util/fileloader/empty.xls";

        assertThatThrownBy(() -> loader.load(filename))
                .as("An empty Excel file must fail naming the file, as every other broken file"
                        + " does.")
                .isInstanceOf(DatabaseUnitRuntimeException.class)
                .hasMessageContaining(filename);
    }

    @Test
    void testLoad_numberInTheFirstRow_failsNamingTheFileTheSheetAndTheCell()
    {
        final String filename = "/org/dbunit/util/fileloader/no-column-names.xls";

        assertThatThrownBy(() -> loader.load(filename))
                .as("A sheet without a header row must fail naming the place to correct.")
                .isInstanceOf(DatabaseUnitRuntimeException.class)
                .hasMessageContaining(filename)
                .hasMessageContaining("The cell A1 of the sheet ACCOUNT holds no text.");
    }

    @Test
    void testLoadDataSet_blankCellBeforeAColumnName_warnsNamingTheFile(
            @TempDir final Path directory) throws Exception
    {
        final Path file = directory.resolve("accounts.xls");
        writeWorkbookWithABlankCellBeforeAColumnName(file);
        final URL url = file.toUri().toURL();

        final XlsDataSet dataSet = (XlsDataSet) loader.loadDataSet(url);

        assertThat(dataSet.getWarnings()).as("The warning must name the workbook to correct.")
                .containsEntry("ACCOUNT", "dbUnit will not use the columns [STATUS] of the sheet"
                        + " ACCOUNT in the file " + url + ", as the cell B1 before them is"
                        + " blank.");
    }

    @Test
    void testLoadDataSet_urlWithAPasswordAndASignature_leavesThemOutOfTheWarning(
            @TempDir final Path directory) throws Exception
    {
        final Path file = directory.resolve("accounts.xls");
        writeWorkbookWithABlankCellBeforeAColumnName(file);
        final URL url = new URL(null, "http://user:secret@localhost/accounts.xls?sig=token",
                new URLStreamHandler()
                {
                    @Override
                    protected URLConnection openConnection(final URL requestedUrl)
                            throws IOException
                    {
                        return file.toUri().toURL().openConnection();
                    }
                });

        final XlsDataSet dataSet = (XlsDataSet) loader.loadDataSet(url);

        assertThat(dataSet.getWarnings())
                .as("dbUnit logs the warning, and a log must not show a password or a signature.")
                .containsEntry("ACCOUNT", "dbUnit will not use the columns [STATUS] of the sheet"
                        + " ACCOUNT in the file http://localhost/accounts.xls, as the cell B1"
                        + " before them is blank.");
    }

    private static void writeWorkbookWithABlankCellBeforeAColumnName(final Path file)
            throws IOException
    {
        try (Workbook workbook = new HSSFWorkbook(); OutputStream out = Files.newOutputStream(file))
        {
            final Row firstRow = workbook.createSheet("ACCOUNT").createRow(0);
            firstRow.createCell(0).setCellValue("ID");
            firstRow.createCell(2).setCellValue("STATUS");
            workbook.write(out);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"/xml/dataSetTest.xls", "/xml/dataSetTest.xlsx"})
    void testLoadDataSet_validWorkbook_closesTheStreamItOpened(final String resource)
            throws Exception
    {
        final StreamCloseRecordingUrl recordingUrl = new StreamCloseRecordingUrl(resource);

        final IDataSet ds = loader.loadDataSet(recordingUrl.getUrl());

        assertThat(ds.getTableNames()).as("The workbook must still load.")
                .hasSizeGreaterThan(0);
        assertThat(recordingUrl.isStreamClosed())
                .as("The loader opened the stream, so it must close it once the workbook is read.")
                .isTrue();
    }

    @Test
    void testLoadDataSet_contentIsNotAWorkbook_closesTheStreamItOpenedAndFails()
            throws Exception
    {
        // not a workbook at all, so reading it fails before any sheet is loaded
        final StreamCloseRecordingUrl recordingUrl =
                new StreamCloseRecordingUrl("/xml/flatXmlDataSetTest.xml");

        assertThatThrownBy(() -> loader.loadDataSet(recordingUrl.getUrl()))
                .as("Content that is not a workbook must fail to load.")
                .isInstanceOf(IOException.class);

        assertThat(recordingUrl.isStreamClosed())
                .as("The stream must be closed even when reading the workbook fails.")
                .isTrue();
    }
}
