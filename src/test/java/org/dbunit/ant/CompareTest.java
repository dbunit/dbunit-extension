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

import static org.assertj.core.api.Assertions.assertThat;
import static org.dbunit.ant.ExcelFileBuilder.row;

import java.io.File;
import java.nio.file.Path;
import java.sql.Statement;
import java.util.List;

import org.dbunit.database.IDatabaseConnection;
import org.dbunit.database.InMemoryDatabaseConnection;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Unit tests for {@link Compare}.
 *
 * @author Jeff Jensen
 * @since 3.7.0
 */
class CompareTest
{
    @TempDir
    Path directory;

    private IDatabaseConnection connection;

    @BeforeEach
    void createTable() throws Exception
    {
        connection = InMemoryDatabaseConnection.create();
        try (Statement statement = connection.getConnection().createStatement())
        {
            statement.execute("CREATE TABLE ACCOUNT (ID INT PRIMARY KEY, NAME VARCHAR(20),"
                    + " STATUS VARCHAR(20))");
            statement.execute("INSERT INTO ACCOUNT VALUES (1, 'Ann', 'OPEN')");
        }
    }

    @AfterEach
    void closeConnection() throws Exception
    {
        connection.close();
    }

    @Test
    void testExecute_sheetThatTheStepDoesNotCompareHasABlankCellBeforeAColumnName_logsAWarningToAnt()
            throws Exception
    {
        final File expected = new ExcelFileBuilder()
                .addSheet("ACCOUNT", row("ID", "NAME", "STATUS"), row(1, "Ann", "OPEN"))
                .addSheet("NOTES", row("TOPIC", null, "TEXT"), row("Ann", null, "a note"))
                .write(directory.resolve("expected.xls"));
        final Compare compare = makeCompare(expected);
        final List<String> warnings = AntWarningRecorder.record(compare);

        compare.execute(connection);

        assertThat(warnings)
                .as("The build must show what the blank cell hides, with or without a logging"
                        + " library.")
                .containsExactly("dbUnit will not use the columns [TEXT] of the sheet NOTES in the"
                        + " file " + expected.getAbsolutePath() + ", as the cell B1 before them is"
                        + " blank.");
    }

    private static Compare makeCompare(final File expected)
    {
        final Table table = new Table();
        table.setName("ACCOUNT");
        final Compare compare = new Compare();
        compare.setFormat("xls");
        compare.setSrc(expected);
        compare.addTable(table);
        return compare;
    }
}
