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

import static org.mockito.Mockito.mock;

import java.sql.Connection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

import javax.sql.DataSource;

/**
 * Stand-ins for the three Spring types that {@link SpringConnectionProxies} reads by name, as the
 * test class path has no Spring. A test begins and ends the stand-in transaction on its own
 * thread.
 */
class StandInSpringTransactions
{
    /**
     * What the stand-in transaction of the thread holds, by data source, in the order it was
     * bound: a connection, or another resource.
     */
    private static final ThreadLocal<Map<Object, Object>> HELD_CONNECTIONS =
            ThreadLocal.withInitial(LinkedHashMap::new);

    /**
     * Stands in for {@code org.springframework.jdbc.datasource.ConnectionProxy}, which every
     * connection of Spring's {@code TransactionAwareDataSourceProxy} implements.
     */
    interface ConnectionProxy extends Connection
    {
        /**
         * Stands in for Spring's method of the same name.
         *
         * @return The connection the proxy wraps.
         */
        Connection getTargetConnection();
    }

    /**
     * Stands in for
     * {@code org.springframework.transaction.support.TransactionSynchronizationManager}.
     */
    static class TransactionSynchronizationManager
    {
        /**
         * Returns what the stand-in transaction of this thread holds, as Spring's method of the
         * same name returns the resources bound to the thread.
         *
         * @return The connection the transaction holds, by data source; empty outside a
         *         transaction.
         */
        public static Map<Object, Object> getResourceMap()
        {
            return Collections.unmodifiableMap(HELD_CONNECTIONS.get());
        }
    }

    /**
     * Stands in for {@code org.springframework.jdbc.datasource.DataSourceUtils}.
     */
    static class DataSourceUtils
    {
        /**
         * Returns whether the stand-in transaction of this thread holds the connection for the
         * data source, as Spring's method of the same name does.
         *
         * @param connection The connection to look for.
         * @param dataSource The data source whose connection the transaction may hold.
         * @return {@code true} when the transaction holds that very connection for the data
         *         source.
         * @throws ClassCastException When the data source's resource is no connection, as
         *             Spring's method throws when it is no {@code ConnectionHolder}.
         */
        public static boolean isConnectionTransactional(final Connection connection,
                final DataSource dataSource)
        {
            final Connection heldConnection = (Connection) HELD_CONNECTIONS.get().get(dataSource);
            return heldConnection == connection;
        }
    }

    static SpringConnectionProxies connectionProxies()
    {
        return new SpringConnectionProxies(ConnectionProxy.class.getName(),
                TransactionSynchronizationManager.class.getName(),
                DataSourceUtils.class.getName());
    }

    /**
     * Begins a stand-in transaction on this thread that holds the connection, as Spring's
     * transaction manager holds the connection of its data source.
     *
     * @param heldConnection The connection the transaction holds.
     */
    static void beginTransactionHolding(final Connection heldConnection)
    {
        HELD_CONNECTIONS.get().put(mock(DataSource.class), heldConnection);
    }

    /**
     * Binds a resource that is no connection to a data source in the stand-in transaction of
     * this thread, so that asking about the data source fails.
     */
    static void bindAResourceThatIsNoConnection()
    {
        HELD_CONNECTIONS.get().put(mock(DataSource.class), new Object());
    }

    static void endTransaction()
    {
        HELD_CONNECTIONS.remove();
    }
}
