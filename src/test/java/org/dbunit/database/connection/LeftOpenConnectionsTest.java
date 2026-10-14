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
package org.dbunit.database.connection;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.SQLException;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;

class LeftOpenConnectionsTest
{
    private final LeftOpenConnections leftOpenConnections = new LeftOpenConnections();
    private final DataSource dataSource = mock(DataSource.class);

    /** Records a connection that wraps only itself and is left open. */
    private boolean isLeakFoundAt(final DataSource from, final Connection acquired)
    {
        return leftOpenConnections.isLeakFoundAt(from, acquired, acquired);
    }

    private static Connection connectionTo(final String url) throws SQLException
    {
        final DatabaseMetaData metaData = mock(DatabaseMetaData.class);
        when(metaData.getURL()).thenReturn(url);
        final Connection connection = mock(Connection.class);
        when(connection.getMetaData()).thenReturn(metaData);
        return connection;
    }

    @Test
    void testIsLeakFoundAt_secondConnectionWhileTheFirstIsOpen_returnsTrue()
    {
        isLeakFoundAt(dataSource, mock(Connection.class));

        assertThat(isLeakFoundAt(dataSource, mock(Connection.class)))
                .as("Another connection while the one left open is still open shows a leak.")
                .isTrue();
    }

    @Test
    void testIsLeakFoundAt_otherDataSourceOverTheSameDatabase_returnsTrue() throws SQLException
    {
        isLeakFoundAt(dataSource, connectionTo("jdbc:test:one-database"));

        assertThat(isLeakFoundAt(mock(DataSource.class), connectionTo("jdbc:test:one-database")))
                .as("The URL names the database, whichever data source hands out its"
                        + " connections.")
                .isTrue();
    }

    @Test
    void testIsLeakFoundAt_sameDataSourceOverAnotherDatabase_returnsFalse() throws SQLException
    {
        isLeakFoundAt(dataSource, connectionTo("jdbc:test:one-database"));

        assertThat(isLeakFoundAt(dataSource, connectionTo("jdbc:test:another-database")))
                .as("A connection of another database says nothing about this one's.")
                .isFalse();
    }

    @Test
    void testIsLeakFoundAt_driverGivesNoUrlAndOtherDataSource_returnsFalse()
    {
        isLeakFoundAt(dataSource, mock(Connection.class));

        assertThat(isLeakFoundAt(mock(DataSource.class), mock(Connection.class)))
                .as("Without a URL, a connection of another data source says nothing about this"
                        + " one's.")
                .isFalse();
    }

    @Test
    void testIsLeakFoundAt_driverGivesAnEmptyUrlAndOtherDataSource_returnsFalse()
            throws SQLException
    {
        isLeakFoundAt(dataSource, connectionTo(""));

        assertThat(isLeakFoundAt(mock(DataSource.class), connectionTo("")))
                .as("An empty URL names no database.")
                .isFalse();
    }

    @Test
    void testIsLeakFoundAt_twoConnectionsOverTheSameTarget_returnsFalse()
    {
        final Connection target = mock(Connection.class);
        leftOpenConnections.isLeakFoundAt(dataSource, mock(Connection.class), target);

        assertThat(leftOpenConnections.isLeakFoundAt(dataSource, mock(Connection.class), target))
                .as("Two proxies over one connection leak nothing.")
                .isFalse();
    }

    @Test
    void testIsLeakFoundAt_earlierConnectionClosed_returnsFalse() throws SQLException
    {
        final Connection closed = mock(Connection.class);
        when(closed.isClosed()).thenReturn(true);
        isLeakFoundAt(dataSource, closed);

        assertThat(isLeakFoundAt(dataSource, mock(Connection.class)))
                .as("A connection that its owner closed is no leak.")
                .isFalse();
    }

    @Test
    void testIsLeakFoundAt_closedStateOfTheRememberedConnectionUnreadable_returnsFalse()
            throws SQLException
    {
        final Connection unreadable = mock(Connection.class);
        when(unreadable.isClosed()).thenThrow(new SQLException("connection broken"));
        isLeakFoundAt(dataSource, unreadable);

        assertThat(isLeakFoundAt(dataSource, mock(Connection.class)))
                .as("A connection whose state nothing can read counts as closed.")
                .isFalse();
    }

    @Test
    void testIsLeakFoundAt_afterTheLeakIsReported_returnsFalse()
    {
        isLeakFoundAt(dataSource, mock(Connection.class));
        isLeakFoundAt(dataSource, mock(Connection.class));

        final boolean isFoundAtTheThird = isLeakFoundAt(dataSource, mock(Connection.class));
        final boolean isFoundAtTheFourth = isLeakFoundAt(dataSource, mock(Connection.class));

        assertThat(new boolean[] {isFoundAtTheThird, isFoundAtTheFourth})
                .as("A database's leak shows once, however many connections leak after it.")
                .containsExactly(false, false);
    }
}
