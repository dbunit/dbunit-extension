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
import static org.mockito.Mockito.mock;

import javax.sql.DataSource;

import org.dbunit.database.CachingConnectionProvider;
import org.junit.jupiter.api.Test;

class DataSourceDatabaseTesterTest
{
    private final DataSource dataSource = mock(DataSource.class);

    @Test
    void testIsReusingConnection_withProvider_returnsTrue()
    {
        final DataSourceDatabaseTester tester =
                new DataSourceDatabaseTester(dataSource, null, new CachingConnectionProvider());

        assertThat(tester.isReusingConnection())
                .as("With a CachingConnectionProvider calls reuse the cached connection.")
                .isTrue();
    }

    @Test
    void testIsReusingConnection_withoutProvider_returnsFalse()
    {
        final DataSourceDatabaseTester tester = new DataSourceDatabaseTester(dataSource);

        assertThat(tester.isReusingConnection())
                .as("Without a CachingConnectionProvider every call takes a new connection.")
                .isFalse();
    }

    @Test
    void testGetDataSource_afterConstruction_returnsItsDataSource()
    {
        final DataSourceDatabaseTester tester = new DataSourceDatabaseTester(dataSource);

        assertThat(tester.getDataSource())
                .as("The tester takes its connections from the data source it was built with.")
                .isSameAs(dataSource);
    }
}
