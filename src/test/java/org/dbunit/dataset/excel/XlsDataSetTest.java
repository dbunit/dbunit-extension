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
package org.dbunit.dataset.excel;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.BufferUnderflowException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;

import org.apache.poi.EmptyFileException;
import org.apache.poi.EncryptedDocumentException;
import org.apache.poi.hssf.record.crypto.Biff8EncryptionKey;
import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Workbook;
import org.dbunit.Assertion;
import org.dbunit.dataset.AbstractDataSetTest;
import org.dbunit.dataset.Column;
import org.dbunit.dataset.Columns;
import org.dbunit.dataset.DataSetException;
import org.dbunit.dataset.DataSetUtils;
import org.dbunit.dataset.IDataSet;
import org.dbunit.dataset.ITable;
import org.dbunit.testutil.TestUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

/**
 * @author Manuel Laflamme
 * @since Feb 22, 2003
 * @version $Revision$
 */
class XlsDataSetTest extends AbstractDataSetTest
{

    @Override
    protected IDataSet createDataSet() throws Exception
    {
        return new XlsDataSet(TestUtils.getFile("xml/dataSetTest.xls"));
    }

    @Override
    protected IDataSet createDuplicateDataSet() throws Exception
    {
        return new XlsDataSet(
                TestUtils.getFile("xml/dataSetDuplicateTest.xls"));
    }

    @Override
    protected IDataSet createMultipleCaseDuplicateDataSet() throws Exception
    {
        throw new UnsupportedOperationException(
                "Excel does not support the same sheet name with different cases in one file");
    }

    @Override
    @Test
    public void testCreateMultipleCaseDuplicateDataSet_withDuplicateCaseVariantNames_throwsAmbiguousTableNameException() throws Exception
    {
        // Not supported
    }

    @Test
    void testWrite_withValidDataSet_writesAndReadsBackEquivalentData() throws Exception
    {
        final IDataSet expectedDataSet = createDataSet();
        final File tempFile = Files.createTempFile("xlsDataSetTest", ".xls").toFile();
        try
        {
            final OutputStream out = Files.newOutputStream(tempFile.toPath());

            // write dataset in temp file
            try
            {
                XlsDataSet.write(expectedDataSet, out);
            } finally
            {
                out.close();
            }

            // load new dataset from temp file
            final InputStream in = Files.newInputStream(tempFile.toPath());
            try
            {
                final IDataSet actualDataSet = new XlsDataSet(in);

                // verify table count
                assertThat(actualDataSet.getTableNames()).as("table count")
                        .hasSameSizeAs(expectedDataSet.getTableNames());

                // verify each table
                final ITable[] expected =
                        DataSetUtils.getTables(expectedDataSet);
                final ITable[] actual = DataSetUtils.getTables(actualDataSet);
                assertThat(actual).as("table count").hasSameSizeAs(expected);
                for (int i = 0; i < expected.length; i++)
                {
                    final String expectedName =
                            expected[i].getTableMetaData().getTableName();
                    final String actualName =
                            actual[i].getTableMetaData().getTableName();
                    assertThat(actualName).as("table name")
                            .isEqualTo(expectedName);

                    assertThat(actual[i]).as("not same instance")
                            .isNotEqualTo(expected[i]);
                    Assertion.assertEquals(expected[i], actual[i]);
                }
            } finally
            {
                in.close();
            }
        } finally
        {
            tempFile.delete();
        }
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void testConstructor_withFile_closesUnderlyingFileStream() throws Exception
    {
        // Windows-only: proving stream closure via deletability relies on Windows' mandatory
        // file locking, where an open FileInputStream blocks File.delete(). On Linux/macOS,
        // unlink() succeeds regardless of open file descriptors, so this same assertion would
        // pass even with the leak still present -- it would not be a meaningful regression guard
        // there.
        final File sourceFile = TestUtils.getFile("xml/dataSetTest.xls");
        final File tempCopy = Files.createTempFile("xlsDataSetTest", ".xls").toFile();
        try
        {
            Files.copy(sourceFile.toPath(), tempCopy.toPath(),
                    StandardCopyOption.REPLACE_EXISTING);

            new XlsDataSet(tempCopy);

            assertThat(tempCopy.delete())
                    .as("the file should be deletable immediately after construction, "
                            + "proving the internal FileInputStream was closed rather than leaked.")
                    .isTrue();
        } finally
        {
            tempCopy.delete();
        }
    }

    @Test
    void testColumnNameWithSpace_withSpaceInColumnName_returnsColumn() throws Exception
    {
        final IDataSet dataSet = new XlsDataSet(
                TestUtils.getFileInputStream("xml/contactor.xls"));
        final ITable customerTable = dataSet.getTable("customer");
        final Column column = Columns.getColumn("name",
                customerTable.getTableMetaData().getColumns());
        assertThat(column).isNotNull();
    }

    @Test
    void testConstructor_emptyStream_throwsDataSetExceptionWithTheCauseOfPoi()
    {
        final InputStream empty = new ByteArrayInputStream(new byte[0]);

        assertThatThrownBy(() -> new XlsDataSet(empty))
                .as("An empty document must fail with the exception that the constructor documents.")
                .isInstanceOf(DataSetException.class)
                .hasMessageStartingWith("Could not read the Excel document: ")
                .hasCauseInstanceOf(EmptyFileException.class);
    }

    @Test
    void testConstructor_cutOffXlsFile_throwsDataSetExceptionWithTheCauseOfPoi() throws Exception
    {
        final byte[] document =
                Files.readAllBytes(TestUtils.getFile("xml/dataSetTest.xls").toPath());
        final InputStream cutOff =
                new ByteArrayInputStream(document, 0, document.length / 2);

        assertThatThrownBy(() -> new XlsDataSet(cutOff))
                .as("A document that was cut off must fail with the exception that the constructor"
                        + " documents.")
                .isInstanceOf(DataSetException.class)
                .hasMessageStartingWith("Could not read the Excel document: ")
                .hasCauseInstanceOf(IndexOutOfBoundsException.class);
    }

    @Test
    void testConstructor_xlsFileWithoutItsLastByte_namesTheExceptionInTheMessage() throws Exception
    {
        final byte[] document =
                Files.readAllBytes(TestUtils.getFile("xml/dataSetTest.xls").toPath());
        final InputStream cutOff = new ByteArrayInputStream(document, 0, document.length - 1);

        assertThatThrownBy(() -> new XlsDataSet(cutOff))
                .as("Apache POI gives this exception no message, so its type must tell what is"
                        + " wrong.")
                .isInstanceOf(DataSetException.class)
                .hasMessage("Could not read the Excel document: java.nio.BufferUnderflowException")
                .hasCauseInstanceOf(BufferUnderflowException.class);
    }

    @Test
    void testConstructor_numberInTheFirstRow_throwsDataSetExceptionNamingTheSheetAndTheCell()
            throws Exception
    {
        final Workbook workbook = new HSSFWorkbook();
        final Row firstRow = workbook.createSheet("ACCOUNT").createRow(0);
        firstRow.createCell(0).setCellValue("ID");
        firstRow.createCell(1).setCellValue(42);
        final InputStream document = toStream(workbook);

        assertThatThrownBy(() -> new XlsDataSet(document))
                .as("A sheet without a header row must fail with an error that says what to"
                        + " correct.")
                .isInstanceOf(DataSetException.class)
                .hasMessage("The cell B1 of the sheet ACCOUNT holds no text. The first row of a"
                        + " sheet must hold the column names, as text.")
                .hasCauseInstanceOf(IllegalStateException.class);
    }

    @Test
    void testConstructor_passwordProtectedFile_throwsIOExceptionWithTheCauseOfPoi()
            throws Exception
    {
        final InputStream document = makePasswordProtectedDocument();

        assertThatThrownBy(() -> new XlsDataSet(document))
                .as("A document that needs a password must fail with the exception that the"
                        + " constructor documents.")
                .isInstanceOf(IOException.class)
                .hasCauseInstanceOf(EncryptedDocumentException.class);
    }

    private static InputStream makePasswordProtectedDocument() throws Exception
    {
        final Workbook workbook = new HSSFWorkbook();
        workbook.createSheet("ACCOUNT").createRow(0).createCell(0).setCellValue("ID");
        // Apache POI takes the password of an .xls file from the current thread
        Biff8EncryptionKey.setCurrentUserPassword("secret");
        try
        {
            return toStream(workbook);
        } finally
        {
            Biff8EncryptionKey.setCurrentUserPassword(null);
        }
    }

    private static InputStream toStream(final Workbook workbook) throws IOException
    {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        workbook.write(out);
        workbook.close();
        return new ByteArrayInputStream(out.toByteArray());
    }
}
