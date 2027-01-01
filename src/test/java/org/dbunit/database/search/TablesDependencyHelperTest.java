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

package org.dbunit.database.search;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import java.lang.reflect.Method;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.DriverManager;
import java.sql.Statement;

import org.dbunit.TurkishDefaultLocale;
import org.dbunit.database.CaseIgnoringMetadataHandler;
import org.dbunit.database.DatabaseConfig;
import org.dbunit.database.DatabaseConnection;
import org.dbunit.database.IDatabaseConnection;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * Unit tests for how {@link TablesDependencyHelper} changes the case of table
 * names. The tests with mocks invoke its private
 * {@code normalizeToStoredCase(IDatabaseConnection, String[])} via
 * reflection since driving it through a public entry point would require
 * mocking the whole {@link DepthFirstSearch}/callback machinery for no
 * benefit - the method's own contract is narrow and self-contained. The tests
 * that look up tables use an in-memory database and the public methods.
 *
 * @since 3.4.0
 */
@ExtendWith(MockitoExtension.class)
class TablesDependencyHelperTest
{
    @Mock
    private IDatabaseConnection connection;

    @Mock
    private Connection jdbcConnection;

    @Mock
    private DatabaseMetaData databaseMetaData;

    @Test
    @TurkishDefaultLocale
    void testNormalizeToStoredCase_withTurkishDefaultLocaleAndLowerCaseIdentifierDatabase_normalizesAsciiCorrectly()
            throws Exception
    {
        when(connection.getConnection()).thenReturn(jdbcConnection);
        when(jdbcConnection.getMetaData()).thenReturn(databaseMetaData);
        when(databaseMetaData.storesLowerCaseIdentifiers())
                .thenReturn(true);

        final String[] actual = invokeNormalizeToStoredCase(connection,
                new String[] {"TABLE_ID"});

        assertThat(actual)
                .as("normalizeToStoredCase() must use Locale.ENGLISH so a"
                        + " Turkish default locale does not turn 'I' into"
                        + " a dotless 'ı', which would desync the"
                        + " normalized name from the lower-case FK"
                        + " metadata names returned by the driver.")
                .containsExactly("table_id");
    }

    @Test
    void testNormalizeToStoredCase_withUpperCaseIdentifierDatabase_returnsOriginalArray()
            throws Exception
    {
        when(connection.getConnection()).thenReturn(jdbcConnection);
        when(jdbcConnection.getMetaData()).thenReturn(databaseMetaData);
        when(databaseMetaData.storesLowerCaseIdentifiers()).thenReturn(false);
        final String[] tableNames = {"TABLE_ID"};

        final String[] actual =
                invokeNormalizeToStoredCase(connection, tableNames);

        assertThat(actual)
                .as("A database that does not store lower-case identifiers"
                        + " must not have its names normalized at all.")
                .isSameAs(tableNames);
    }

    @Test
    void testGetDependentTables_quotedMixedCaseNamesAndLowerCaseIdentifierDatabase_returnsStoredNames()
            throws Exception
    {
        try (Connection realConnection = DriverManager.getConnection(
                "jdbc:h2:mem:dbunit_helper_mixedcase;DATABASE_TO_LOWER=TRUE");
                Statement statement = realConnection.createStatement())
        {
            statement.execute("CREATE TABLE CUSTOMER (ID INT PRIMARY KEY)");
            statement.execute("CREATE TABLE \"AccountEntry\" "
                    + "(ID INT PRIMARY KEY, CUSTOMER_ID INT REFERENCES CUSTOMER(ID))");

            final String[] actual = TablesDependencyHelper.getDependentTables(
                    new DatabaseConnection(realConnection), "AccountEntry");

            assertThat(actual)
                    .as("The search must find a table with a quoted name by exactly that name.")
                    .containsExactly("customer", "AccountEntry");
        }
    }

    @Test
    void testGetDependentTables_databaseIgnoresCaseOfNames_returnsStoredNames() throws Exception
    {
        // The driver then reports that quoted names ignore the case, as on MySQL on Windows
        try (Connection realConnection = DriverManager.getConnection(
                "jdbc:h2:mem:dbunit_helper_ignorecase;DATABASE_TO_LOWER=TRUE;"
                        + "CASE_INSENSITIVE_IDENTIFIERS=TRUE");
                Statement statement = realConnection.createStatement())
        {
            statement.execute("CREATE TABLE PARENT (ID INT PRIMARY KEY)");
            statement.execute("CREATE TABLE CHILD "
                    + "(ID INT PRIMARY KEY, PARENT_ID INT REFERENCES PARENT(ID))");

            final IDatabaseConnection caseIgnoringConnection =
                    new DatabaseConnection(realConnection);
            caseIgnoringConnection.getConfig().setProperty(
                    DatabaseConfig.PROPERTY_METADATA_HANDLER, new CaseIgnoringMetadataHandler());

            final String[] actual = TablesDependencyHelper.getDependentTables(
                    caseIgnoringConnection, "CHILD");

            assertThat(actual)
                    .as("The search must start from the stored name 'child', although the "
                            + "database finds the table by the name of the caller, too.")
                    .containsExactly("parent", "child");
        }
    }

    private static String[] invokeNormalizeToStoredCase(
            final IDatabaseConnection connection, final String[] tableNames)
            throws Exception
    {
        final Method method = TablesDependencyHelper.class.getDeclaredMethod(
                "normalizeToStoredCase", IDatabaseConnection.class,
                String[].class);
        method.setAccessible(true);
        return (String[]) method.invoke(null, connection, tableNames);
    }
}
