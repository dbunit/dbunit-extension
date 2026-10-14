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

import java.util.Properties;
import java.util.concurrent.atomic.AtomicInteger;

import org.dbunit.database.CachingConnectionProvider;
import org.dbunit.database.InMemoryJndiContextFactory;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class JndiDatabaseTesterTest
{
    private static final AtomicInteger DB_COUNTER = new AtomicInteger();

    private final JdbcDataSource dataSource = newDataSource();
    private final String lookupName = InMemoryJndiContextFactory.bind(dataSource);
    private final Properties environment = InMemoryJndiContextFactory.environment();

    @AfterEach
    void unbindDataSource()
    {
        InMemoryJndiContextFactory.unbind(lookupName);
    }

    @Test
    void testIsReusingConnection_withProvider_returnsTrue()
    {
        final JndiDatabaseTester tester = new JndiDatabaseTester(environment, lookupName, null,
                new CachingConnectionProvider());

        assertThat(tester.isReusingConnection())
                .as("With a CachingConnectionProvider calls reuse the cached connection.")
                .isTrue();
    }

    @Test
    void testIsReusingConnection_withoutProvider_returnsFalse()
    {
        final JndiDatabaseTester tester = new JndiDatabaseTester(environment, lookupName);

        assertThat(tester.isReusingConnection())
                .as("Without a CachingConnectionProvider every call takes a new connection.")
                .isFalse();
    }

    @Test
    void testGetDataSource_beforeFirstConnection_returnsNull()
    {
        final JndiDatabaseTester tester = new JndiDatabaseTester(environment, lookupName);

        assertThat(tester.getDataSource())
                .as("The tester looks up its data source at its first connection, not before.")
                .isNull();
    }

    @Test
    void testGetDataSource_afterFirstConnection_returnsTheDataSourceFoundInJndi() throws Exception
    {
        final JndiDatabaseTester tester = new JndiDatabaseTester(environment, lookupName);
        tester.getConnection().close();

        assertThat(tester.getDataSource())
                .as("The tester takes its connections from the data source found in JNDI.")
                .isSameAs(dataSource);
    }

    private static JdbcDataSource newDataSource()
    {
        final JdbcDataSource dataSource = new JdbcDataSource();
        dataSource.setUrl("jdbc:h2:mem:jnditester_unit_" + DB_COUNTER.incrementAndGet());
        return dataSource;
    }
}
