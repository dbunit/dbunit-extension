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

package org.dbunit;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.dbunit.dataset.Column;
import org.dbunit.dataset.DefaultDataSet;
import org.dbunit.dataset.DefaultTable;
import org.dbunit.dataset.IDataSet;
import org.dbunit.dataset.datatype.DataType;
import org.junit.jupiter.api.Test;

/**
 * @author Jeff Jensen
 * @since 3.7.0
 */
class UnusedFileColumnsWarningTest
{
    private final UnusedFileColumnsWarning warning = new UnusedFileColumnsWarning(false);
    private final List<String> messages = new ArrayList<>();

    @Test
    void testCheck_laterFileHasColumnsTheFirstLacks_warnsNamingTheTableTheColumnsAndBothFiles()
            throws Exception
    {
        messages.addAll(warning.check("/base.xml", makeDataSet("ACCOUNT", "ID", "NAME")));
        messages.addAll(warning.check("/more.json",
                makeDataSet("ACCOUNT", "ID", "STATUS", "NAME", "CITY")));

        assertThat(messages).as("A dropped column must not go unnoticed.")
                .containsExactly("dbUnit will not use the columns [STATUS, CITY] of the table"
                        + " ACCOUNT in the file /more.json, as it takes the columns of a table"
                        + " from the first file that has any, /base.xml. Give every file all the"
                        + " columns of the table.");
    }

    @Test
    void testCheck_twoLaterFilesHaveAColumnTheFirstLacks_warnsForEachAgainstTheFirst()
            throws Exception
    {
        messages.addAll(warning.check("/base.xml", makeDataSet("ACCOUNT", "ID")));
        messages.addAll(warning.check("/second.xml", makeDataSet("ACCOUNT", "ID", "STATUS")));
        messages.addAll(warning.check("/third.xml", makeDataSet("ACCOUNT", "ID", "STATUS")));

        assertThat(messages)
                .as("The second file does not add its column for the third, so both need a warning.")
                .hasSize(2).allMatch(message -> message.contains("that has any, /base.xml."));
    }

    @Test
    void testCheck_laterFileHasFewerColumns_doesNotWarn() throws Exception
    {
        messages.addAll(warning.check("/base.xml", makeDataSet("ACCOUNT", "ID", "NAME")));
        messages.addAll(warning.check("/more.xml", makeDataSet("ACCOUNT", "ID")));

        assertThat(messages).as("dbUnit uses every column of the later file.").isEmpty();
    }

    @Test
    void testCheck_columnsDifferOnlyInCase_doesNotWarn() throws Exception
    {
        messages.addAll(warning.check("/base.xml", makeDataSet("ACCOUNT", "ID", "NAME")));
        messages.addAll(warning.check("/more.xml", makeDataSet("ACCOUNT", "id", "name")));

        assertThat(messages).as("dbUnit matches column names without regard to case.")
                .isEmpty();
    }

    @Test
    void testCheck_firstFileHasTheTableWithoutColumns_comparesWithTheNextFile() throws Exception
    {
        messages.addAll(warning.check("/clear.xml", makeDataSet("ACCOUNT")));
        messages.addAll(warning.check("/base.xml", makeDataSet("ACCOUNT", "ID")));
        messages.addAll(warning.check("/more.xml", makeDataSet("ACCOUNT", "ID", "STATUS")));

        assertThat(messages)
                .as("dbUnit takes the columns from the first file that has any, so only the third"
                        + " file has a column that it does not use.")
                .hasSize(1).allMatch(message -> message.contains("/more.xml")
                        && message.contains("/base.xml") && message.contains("[STATUS]"));
    }

    @Test
    void testCheck_tableNamesDifferInCaseAndCaseSensitivityIsOff_warns() throws Exception
    {
        messages.addAll(warning.check("/base.xml", makeDataSet("ACCOUNT", "ID")));
        messages.addAll(warning.check("/more.xml", makeDataSet("account", "ID", "STATUS")));

        assertThat(messages).as("dbUnit combines both tables into one.").hasSize(1);
    }

    @Test
    void testCheck_tableNamesDifferInCaseAndCaseSensitivityIsOn_doesNotWarn() throws Exception
    {
        final UnusedFileColumnsWarning caseSensitiveWarning = new UnusedFileColumnsWarning(true);

        messages.addAll(caseSensitiveWarning.check("/base.xml", makeDataSet("ACCOUNT", "ID")));
        messages.addAll(caseSensitiveWarning.check("/more.xml",
                makeDataSet("account", "ID", "STATUS")));

        assertThat(messages).as("dbUnit keeps the two tables apart.").isEmpty();
    }

    @Test
    void testCheck_laterFileHasNoRowOfTheTable_doesNotWarn() throws Exception
    {
        messages.addAll(warning.check("/base.xml", makeDataSet("ACCOUNT", "ID")));
        messages.addAll(warning.check("/more.xml",
                makeDataSetWithoutRows("ACCOUNT", "ID", "STATUS")));

        assertThat(messages)
                .as("A file without a row of the table has no value that dbUnit could drop.")
                .isEmpty();
    }

    @Test
    void testCheck_firstFileHasColumnsButNoRow_comparesTheLaterFileWithIt() throws Exception
    {
        messages.addAll(warning.check("/clear.xml", makeDataSetWithoutRows("ACCOUNT", "ID")));
        messages.addAll(warning.check("/more.xml", makeDataSet("ACCOUNT", "ID", "STATUS")));

        assertThat(messages)
                .as("dbUnit takes the columns from the first file that has any, with or without"
                        + " rows.")
                .hasSize(1).allMatch(message -> message.contains("that has any, /clear.xml."));
    }

    @Test
    void testCheck_messageOfTheCaller_fillsInTheColumnsTheTableAndBothSources() throws Exception
    {
        final UnusedFileColumnsWarning ownWarning = new UnusedFileColumnsWarning(false,
                "columns %1$s, table %2$s, later source %3$s, first source %4$s", true);

        messages.addAll(ownWarning.check("one", makeDataSet("ACCOUNT", "ID")));
        messages.addAll(ownWarning.check("two", makeDataSet("ACCOUNT", "ID", "STATUS")));

        assertThat(messages).as("A caller whose sources are no files needs its own words.")
                .containsExactly(
                        "columns [STATUS], table ACCOUNT, later source two, first source one");
    }

    @Test
    void testCheck_callerUsesOnlyTheColumns_warnsAboutATableWithoutRows() throws Exception
    {
        final UnusedFileColumnsWarning columnsWarning =
                new UnusedFileColumnsWarning(false, "columns %1$s", false);

        messages.addAll(columnsWarning.check("one", makeDataSetWithoutRows("ACCOUNT", "ID")));
        messages.addAll(columnsWarning.check("two",
                makeDataSetWithoutRows("ACCOUNT", "ID", "STATUS")));

        assertThat(messages).as("Such a caller loses the column with or without a row.")
                .containsExactly("columns [STATUS]");
    }

    private static IDataSet makeDataSet(final String tableName, final String... columnNames)
            throws Exception
    {
        final DefaultTable table = makeTable(tableName, columnNames);
        table.addRow();
        return new DefaultDataSet(table);
    }

    private static IDataSet makeDataSetWithoutRows(final String tableName,
            final String... columnNames) throws Exception
    {
        return new DefaultDataSet(makeTable(tableName, columnNames));
    }

    private static DefaultTable makeTable(final String tableName, final String... columnNames)
    {
        final Column[] columns = Arrays.stream(columnNames)
                .map(name -> new Column(name, DataType.VARCHAR)).toArray(Column[]::new);
        return new DefaultTable(tableName, columns);
    }
}
