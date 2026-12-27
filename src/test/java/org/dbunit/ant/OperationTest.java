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
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.dbunit.ant.ExcelFileBuilder.row;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

import org.dbunit.DatabaseUnitException;
import org.dbunit.database.AmbiguousTableNameException;
import org.dbunit.database.IDatabaseConnection;
import org.dbunit.database.InMemoryDatabaseConnection;
import org.dbunit.dataset.DataSetException;
import org.dbunit.dataset.IDataSet;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Unit tests for {@link Operation}.
 *
 * @author Jeff Jensen
 * @since 3.7.0
 */
class OperationTest
{
    @TempDir
    Path directory;

    private IDatabaseConnection connection;

    @BeforeEach
    void createTables() throws Exception
    {
        connection = InMemoryDatabaseConnection.create();
        executeSql("CREATE TABLE ACCOUNT (ID INT PRIMARY KEY, NAME VARCHAR(20))");
        executeSql("CREATE TABLE CUSTOMER (ID INT PRIMARY KEY, NAME VARCHAR(20))");
    }

    @AfterEach
    void closeConnection() throws Exception
    {
        connection.close();
    }

    @ParameterizedTest
    @ValueSource(strings = {"INSERT", "REFRESH", "CLEAN_INSERT"})
    void testExecute_severalSources_writesTheRowsOfEach(final String type) throws Exception
    {
        final File accounts = writeFlatXml("accounts.xml", "<ACCOUNT ID='1' NAME='Ann'/>");
        final File customers = writeFlatXml("customers.xml", "<CUSTOMER ID='2' NAME='Bob'/>");
        final Operation operation = makeOperation(type, accounts, customers);

        operation.execute(connection);

        assertThat(selectNames("ACCOUNT")).as("The operation must write the first source.")
                .containsExactly("Ann");
        assertThat(selectNames("CUSTOMER")).as("The operation must write the second source.")
                .containsExactly("Bob");
    }

    @Test
    void testExecute_updateWithSeveralSources_updatesTheRowsOfEach() throws Exception
    {
        executeSql("INSERT INTO ACCOUNT VALUES (1, 'old')");
        executeSql("INSERT INTO CUSTOMER VALUES (2, 'old')");
        final File accounts = writeFlatXml("accounts.xml", "<ACCOUNT ID='1' NAME='Ann'/>");
        final File customers = writeFlatXml("customers.xml", "<CUSTOMER ID='2' NAME='Bob'/>");
        final Operation operation = makeOperation("UPDATE", accounts, customers);

        operation.execute(connection);

        assertThat(selectNames("ACCOUNT")).as("The operation must update from the first source.")
                .containsExactly("Ann");
        assertThat(selectNames("CUSTOMER"))
                .as("The operation must update from the second source.").containsExactly("Bob");
    }

    @Test
    void testExecute_severalSourcesHaveTheSameTableAndCombineIsOn_writesTheRowsOfEach()
            throws Exception
    {
        final File first = writeFlatXml("first.xml", "<ACCOUNT ID='1' NAME='Ann'/>");
        final File second = writeFlatXml("second.xml", "<ACCOUNT ID='2' NAME='Bob'/>");
        final Operation operation = makeOperation("INSERT", first, second);
        operation.setCombine(true);

        operation.execute(connection);

        assertThat(selectNames("ACCOUNT"))
                .as("The operation must write the rows of the combined table.")
                .containsExactly("Ann", "Bob");
    }

    @Test
    void testExecute_firstSourceHasAnEmptyElementAndCombineIsOn_writesTheRowsOfTheSecond()
            throws Exception
    {
        final File first = writeFlatXml("first.xml", "<ACCOUNT/>");
        final File second = writeFlatXml("second.xml", "<ACCOUNT ID='2' NAME='Bob'/>");
        final Operation operation = makeOperation("INSERT", first, second);
        operation.setCombine(true);

        operation.execute(connection);

        assertThat(selectNames("ACCOUNT"))
                .as("An empty element must not make the operation skip the rows of another source.")
                .containsExactly("Bob");
    }

    @Test
    void testExecute_laterSourceHasAColumnTheFirstLacksAndCombineIsOn_logsAWarning()
            throws Exception
    {
        final File first = writeFlatXml("first.xml", "<ACCOUNT ID='1'/>");
        final File later = writeFlatXml("later.xml", "<ACCOUNT ID='2' NAME='Bob'/>");
        final Operation operation = makeOperation("INSERT", first, later);
        operation.setCombine(true);
        final List<String> warnings = AntWarningRecorder.record(operation);

        operation.execute(connection);

        assertThat(warnings).as("The operation must warn about the column that it drops.")
                .containsExactly("dbUnit will not use the columns [NAME] of the table ACCOUNT in"
                        + " the file " + later.getAbsolutePath() + ", as it takes the columns of a"
                        + " table from the first file that has any, " + first.getAbsolutePath()
                        + ". Give every file all the columns of the table.");
    }

    @Test
    void testExecute_laterSourceHasAColumnTheFirstLacksAndCombineIsOff_failsWithoutAWarning()
            throws Exception
    {
        final File first = writeFlatXml("first.xml", "<ACCOUNT ID='1'/>");
        final File later = writeFlatXml("later.xml", "<ACCOUNT ID='2' NAME='Bob'/>");
        final Operation operation = makeOperation("INSERT", first, later);
        final List<String> warnings = AntWarningRecorder.record(operation);

        assertThatThrownBy(() -> operation.execute(connection))
                .as("The operation combines the tables of two sources only when combine is on.")
                .isInstanceOf(AmbiguousTableNameException.class);
        assertThat(warnings).as("The operation drops no column, as it does not run.").isEmpty();
    }

    @Test
    void testExecute_laterSourceHasTheTableInAnotherCaseAndCombineIsOn_logsAWarning()
            throws Exception
    {
        final File first = writeFlatXml("first.xml", "<ACCOUNT ID='1'/>");
        final File later = writeFlatXml("later.xml", "<account ID='2' NAME='Bob'/>");
        final Operation operation = makeOperation("INSERT", first, later);
        operation.setCombine(true);
        final List<String> warnings = AntWarningRecorder.record(operation);

        operation.execute(connection);

        assertThat(warnings)
                .as("The operation combines the two tables, so it must check them as one.")
                .hasSize(1).allMatch(warning -> warning
                        .startsWith("dbUnit will not use the columns [NAME] of the table account "));
    }

    @Test
    void testExecute_laterSourceHasAColumnTheFirstLacksAndTypeIsDeleteAll_doesNotWarn()
            throws Exception
    {
        executeSql("INSERT INTO ACCOUNT VALUES (3, 'Eve')");
        final File first = writeFlatXml("first.xml", "<ACCOUNT ID='1'/>");
        final File later = writeFlatXml("later.xml", "<ACCOUNT ID='2' NAME='Bob'/>");
        final Operation operation = makeOperation("DELETE_ALL", first, later);
        operation.setCombine(true);
        final List<String> warnings = AntWarningRecorder.record(operation);

        operation.execute(connection);

        assertThat(selectNames("ACCOUNT")).as("The operation must empty the table.").isEmpty();
        assertThat(warnings).as("DELETE_ALL uses no column, so it loses none.").isEmpty();
    }

    @Test
    void testExecute_excelSourceHasABlankCellBeforeAColumnName_logsAWarningToAnt()
            throws Exception
    {
        final File source = new ExcelFileBuilder()
                .addSheet("ACCOUNT", row("ID", null, "NAME"), row(1, null, "Ann"))
                .write(directory.resolve("accounts.xls"));
        final Operation operation = makeOperation("INSERT", source);
        operation.setFormat("xls");
        final List<String> warnings = AntWarningRecorder.record(operation);

        operation.execute(connection);

        assertThat(warnings)
                .as("The build must show what the blank cell hides, with or without a logging"
                        + " library.")
                .containsExactly("dbUnit will not use the columns [NAME] of the sheet ACCOUNT in"
                        + " the file " + source.getAbsolutePath() + ", as the cell B1 before them"
                        + " is blank.");
    }

    @Test
    void testExecute_oneOfSeveralSourcesIsBroken_failsNamingTheSource() throws Exception
    {
        final File accounts = writeFlatXml("accounts.xml", "<ACCOUNT ID='1' NAME='Ann'/>");
        final File customers = writeFlatXml("customers.xml", "<CUSTOMER ID='2' NAME='Bob'>");
        final Operation operation = makeOperation("INSERT", accounts, customers);

        assertThatThrownBy(() -> operation.execute(connection))
                .as("The error must name the source file that dbUnit could not read.")
                .isInstanceOf(DataSetException.class)
                .hasMessageStartingWith("Could not read the source file "
                        + customers.getAbsolutePath() + ": Line 1: ")
                .hasCauseInstanceOf(DataSetException.class);
    }

    @Test
    void testExecute_oneOfSeveralSourcesHasAnotherRootElement_failsNamingTheSource()
            throws Exception
    {
        final File accounts = writeFlatXml("accounts.xml", "<ACCOUNT ID='1' NAME='Ann'/>");
        final Path customers = directory.resolve("customers.xml");
        Files.write(customers, "<data><CUSTOMER ID='2' NAME='Bob'/></data>"
                .getBytes(StandardCharsets.UTF_8));
        final Operation operation = makeOperation("INSERT", accounts, customers.toFile());

        assertThatThrownBy(() -> operation.execute(connection))
                .as("The error must name the source file and what is wrong with it.")
                .isInstanceOf(DataSetException.class)
                .hasMessage("Could not read the source file " + customers.toAbsolutePath()
                        + ": The root element of a flat XML dataset must be <dataset>, but is"
                        + " <data>.");
    }

    @Test
    void testExecute_oneSource_readsItForwardOnly() throws Exception
    {
        final List<Boolean> forwardOnlyReads = new ArrayList<>();
        final Operation operation = new Operation()
        {
            @Override
            protected IDataSet getSrcDataSet(final File src, final String format,
                    final boolean forwardonly) throws DatabaseUnitException
            {
                forwardOnlyReads.add(forwardonly);
                return super.getSrcDataSet(src, format, forwardonly);
            }
        };
        operation.setType("INSERT");
        operation.setSrc(writeFlatXml("accounts.xml", "<ACCOUNT ID='1' NAME='Ann'/>"));

        operation.execute(connection);

        assertThat(forwardOnlyReads)
                .as("The operation must not read a single, possibly large, source into memory.")
                .containsExactly(true);
        assertThat(selectNames("ACCOUNT")).as("The operation must write the source.")
                .containsExactly("Ann");
    }

    @Test
    @Timeout(10)
    void testExecute_oneFullXmlSourceWithAnotherRootElement_failsInPlaceOfWaitingForever()
            throws Exception
    {
        final Path file = directory.resolve("accounts.xml");
        final String xml = "<data><table name='ACCOUNT'><column>ID</column></table></data>";
        Files.write(file, xml.getBytes(StandardCharsets.UTF_8));
        final Operation operation = makeOperation("INSERT", file.toFile());
        operation.setFormat("xml");

        assertThatThrownBy(() -> operation.execute(connection))
                .as("The operation reads the source in a thread that must report its end.")
                .isInstanceOf(DataSetException.class)
                .hasMessage("Line 1: The root element of a full XML dataset must be <dataset>,"
                        + " but is <data>.");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "xml | <table name='ACCOUNT'><column>ID</column><row><value>5</value></row></table>",
            "flat | <ACCOUNT ID='5'/>"})
    @Timeout(10)
    void testExecute_oneXmlSourceHasTextAfterItsEndTag_failsNamingTheLine(final String format,
            final String table) throws Exception
    {
        final Path file = directory.resolve("accounts.xml");
        final String xml = "<dataset>" + table + "</dataset>\n>>>>>>> main";
        Files.write(file, xml.getBytes(StandardCharsets.UTF_8));
        final Operation operation = makeOperation("INSERT", file.toFile());
        operation.setFormat(format);

        assertThatThrownBy(() -> operation.execute(connection))
                .as("The rows after a leftover merge marker are missing, so the step must fail.")
                .isInstanceOf(DataSetException.class).hasMessageStartingWith("Line 2: ");
    }

    private static Operation makeOperation(final String type, final File... sources)
    {
        final Operation operation = new Operation();
        operation.setType(type);
        operation.setSrc(sources);
        return operation;
    }

    private File writeFlatXml(final String fileName, final String rows) throws Exception
    {
        final String xml = "<dataset>" + rows + "</dataset>";
        final Path file = directory.resolve(fileName);
        Files.write(file, xml.getBytes(StandardCharsets.UTF_8));
        return file.toFile();
    }

    private void executeSql(final String sql) throws SQLException
    {
        try (Statement statement = connection.getConnection().createStatement())
        {
            statement.execute(sql);
        }
    }

    private List<String> selectNames(final String tableName) throws SQLException
    {
        final String sql = "SELECT NAME FROM " + tableName + " ORDER BY ID";
        final List<String> names = new ArrayList<>();
        try (Statement statement = connection.getConnection().createStatement();
                ResultSet resultSet = statement.executeQuery(sql))
        {
            while (resultSet.next())
            {
                names.add(resultSet.getString(1));
            }
        }
        return names;
    }
}
