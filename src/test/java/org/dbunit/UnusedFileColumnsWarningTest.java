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

import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

import org.dbunit.dataset.Column;
import org.dbunit.dataset.DefaultDataSet;
import org.dbunit.dataset.DefaultTable;
import org.dbunit.dataset.IDataSet;
import org.dbunit.dataset.datatype.DataType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

/**
 * @author Jeff Jensen
 * @since 3.7.0
 */
class UnusedFileColumnsWarningTest
{
    private final Logger logger =
            (Logger) LoggerFactory.getLogger(UnusedFileColumnsWarning.class);
    private final ListAppender<ILoggingEvent> appender = new ListAppender<>();

    private final UnusedFileColumnsWarning warning = new UnusedFileColumnsWarning(false);

    @BeforeEach
    void startCapturingTheLog()
    {
        appender.start();
        logger.addAppender(appender);
    }

    @AfterEach
    void stopCapturingTheLog()
    {
        logger.detachAppender(appender);
        appender.stop();
    }

    @Test
    void testCheck_laterFileHasColumnsTheFirstLacks_warnsNamingTheTableTheColumnsAndBothFiles()
            throws Exception
    {
        warning.check("/base.xml", makeDataSet("ACCOUNT", "ID", "NAME"));
        warning.check("/more.json", makeDataSet("ACCOUNT", "ID", "STATUS", "NAME", "CITY"));

        assertThat(warnMessages()).as("A dropped column must not go unnoticed.")
                .containsExactly("dbUnit will not use the columns [STATUS, CITY] of the table"
                        + " ACCOUNT in the file /more.json, as it takes the columns of a table"
                        + " from the first file that has any, /base.xml. Give every file all the"
                        + " columns of the table.");
    }

    @Test
    void testCheck_twoLaterFilesHaveAColumnTheFirstLacks_warnsForEachAgainstTheFirst()
            throws Exception
    {
        warning.check("/base.xml", makeDataSet("ACCOUNT", "ID"));
        warning.check("/second.xml", makeDataSet("ACCOUNT", "ID", "STATUS"));
        warning.check("/third.xml", makeDataSet("ACCOUNT", "ID", "STATUS"));

        assertThat(warnMessages())
                .as("The second file does not add its column for the third, so both need a warning.")
                .hasSize(2).allMatch(message -> message.contains("that has any, /base.xml."));
    }

    @Test
    void testCheck_laterFileHasFewerColumns_doesNotWarn() throws Exception
    {
        warning.check("/base.xml", makeDataSet("ACCOUNT", "ID", "NAME"));
        warning.check("/more.xml", makeDataSet("ACCOUNT", "ID"));

        assertThat(warnMessages()).as("dbUnit uses every column of the later file.").isEmpty();
    }

    @Test
    void testCheck_columnsDifferOnlyInCase_doesNotWarn() throws Exception
    {
        warning.check("/base.xml", makeDataSet("ACCOUNT", "ID", "NAME"));
        warning.check("/more.xml", makeDataSet("ACCOUNT", "id", "name"));

        assertThat(warnMessages()).as("dbUnit matches column names without regard to case.")
                .isEmpty();
    }

    @Test
    void testCheck_firstFileHasTheTableWithoutColumns_comparesWithTheNextFile() throws Exception
    {
        warning.check("/clear.xml", makeDataSet("ACCOUNT"));
        warning.check("/base.xml", makeDataSet("ACCOUNT", "ID"));
        warning.check("/more.xml", makeDataSet("ACCOUNT", "ID", "STATUS"));

        assertThat(warnMessages())
                .as("dbUnit takes the columns from the first file that has any, so only the third"
                        + " file has a column that it does not use.")
                .hasSize(1).allMatch(message -> message.contains("/more.xml")
                        && message.contains("/base.xml") && message.contains("[STATUS]"));
    }

    @Test
    void testCheck_tableNamesDifferInCaseAndCaseSensitivityIsOff_warns() throws Exception
    {
        warning.check("/base.xml", makeDataSet("ACCOUNT", "ID"));
        warning.check("/more.xml", makeDataSet("account", "ID", "STATUS"));

        assertThat(warnMessages()).as("dbUnit combines both tables into one.").hasSize(1);
    }

    @Test
    void testCheck_tableNamesDifferInCaseAndCaseSensitivityIsOn_doesNotWarn() throws Exception
    {
        final UnusedFileColumnsWarning caseSensitiveWarning = new UnusedFileColumnsWarning(true);

        caseSensitiveWarning.check("/base.xml", makeDataSet("ACCOUNT", "ID"));
        caseSensitiveWarning.check("/more.xml", makeDataSet("account", "ID", "STATUS"));

        assertThat(warnMessages()).as("dbUnit keeps the two tables apart.").isEmpty();
    }

    @Test
    void testCheck_laterFileHasNoRowOfTheTable_doesNotWarn() throws Exception
    {
        warning.check("/base.xml", makeDataSet("ACCOUNT", "ID"));
        warning.check("/more.xml", makeDataSetWithoutRows("ACCOUNT", "ID", "STATUS"));

        assertThat(warnMessages())
                .as("A file without a row of the table has no value that dbUnit could drop.")
                .isEmpty();
    }

    @Test
    void testCheck_firstFileHasColumnsButNoRow_comparesTheLaterFileWithIt() throws Exception
    {
        warning.check("/clear.xml", makeDataSetWithoutRows("ACCOUNT", "ID"));
        warning.check("/more.xml", makeDataSet("ACCOUNT", "ID", "STATUS"));

        assertThat(warnMessages())
                .as("dbUnit takes the columns from the first file that has any, with or without"
                        + " rows.")
                .hasSize(1).allMatch(message -> message.contains("that has any, /clear.xml."));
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

    private List<String> warnMessages()
    {
        return appender.list.stream().filter(event -> event.getLevel() == Level.WARN)
                .map(ILoggingEvent::getFormattedMessage).collect(Collectors.toList());
    }
}
