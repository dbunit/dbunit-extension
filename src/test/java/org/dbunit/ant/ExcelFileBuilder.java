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

package org.dbunit.ant;

import java.io.File;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;

import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;

/**
 * Builds an Excel file as the source of a step of the Ant task.
 *
 * @author Jeff Jensen
 * @since 3.7.0
 */
class ExcelFileBuilder
{
    private final Workbook workbook = new HSSFWorkbook();

    /**
     * Adds a sheet with the rows, the first of which holds the column names.
     *
     * @param sheetName
     *            The name of the sheet, and of its table.
     * @param rows
     *            The texts and numbers of each row, with a null for a missing cell.
     * @return This builder.
     */
    ExcelFileBuilder addSheet(final String sheetName, final Object[]... rows)
    {
        final Sheet sheet = workbook.createSheet(sheetName);
        for (int i = 0; i < rows.length; i++)
        {
            fillRow(sheet.createRow(i), rows[i]);
        }
        return this;
    }

    private static void fillRow(final Row row, final Object... values)
    {
        for (int i = 0; i < values.length; i++)
        {
            if (values[i] instanceof Number)
            {
                row.createCell(i).setCellValue(((Number) values[i]).doubleValue());
            } else if (values[i] != null)
            {
                row.createCell(i).setCellValue((String) values[i]);
            }
        }
    }

    /**
     * Writes the file.
     *
     * @param path
     *            The path of the file.
     * @return The file.
     */
    File write(final Path path) throws Exception
    {
        try (OutputStream out = Files.newOutputStream(path))
        {
            workbook.write(out);
        }
        return path.toFile();
    }

    /** Returns the values as one row, which reads better in a test than an array. */
    static Object[] row(final Object... values)
    {
        return values;
    }
}
