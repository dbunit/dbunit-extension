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

import java.lang.reflect.Method;
import java.sql.Connection;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import javax.sql.DataSource;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Reads what Spring's connection proxies tell about a JDBC connection: whether it belongs to a
 * Spring transaction, and which connection it wraps. Spring's proxies implement
 * {@code org.springframework.jdbc.datasource.ConnectionProxy}, as every connection of Spring's
 * {@code TransactionAwareDataSourceProxy} does, and the one that Spring's
 * {@code SingleConnectionDataSource} hands out when it suppresses close calls.
 *
 * <p>A connection belongs to a Spring transaction, whose transaction manager closes it when the
 * transaction ends, when it is such a proxy and a Spring transaction of the current thread holds
 * the connection it wraps, as
 * {@code org.springframework.jdbc.datasource.DataSourceUtils.isConnectionTransactional()} says
 * for a data source that
 * {@code org.springframework.transaction.support.TransactionSynchronizationManager.getResourceMap()}
 * lists. A {@code TransactionAwareDataSourceProxy}'s connection inside a transaction wraps the
 * transaction's connection; a {@code LazyConnectionDataSourceProxy}'s wraps one of its own, which
 * no transaction manager closes, even inside a transaction. A transaction-aware proxy's
 * {@code isClosed()} reads only its own flag, so it stays {@code false} after the transaction
 * manager has closed the connection behind it.
 *
 * <p>It reads Spring by name, through reflection on the class loader of the proxy's interface,
 * so dbUnit needs no Spring on its class path and links no Spring class. Without Spring, no
 * connection belongs to a Spring transaction, and each connection wraps only itself.
 *
 * <p>It is stateless and thread safe.
 *
 * @since 3.6.0
 */
class SpringConnectionProxies
{
    private static final Logger log = LoggerFactory.getLogger(SpringConnectionProxies.class);

    private static final String CONNECTION_PROXY =
            "org.springframework.jdbc.datasource.ConnectionProxy";
    private static final String TRANSACTION_SYNCHRONIZATION_MANAGER =
            "org.springframework.transaction.support.TransactionSynchronizationManager";
    private static final String DATA_SOURCE_UTILS =
            "org.springframework.jdbc.datasource.DataSourceUtils";

    private final String connectionProxyName;
    private final String transactionSynchronizationManagerName;
    private final String dataSourceUtilsName;

    /**
     * Creates the reader of Spring's own types.
     */
    SpringConnectionProxies()
    {
        this(CONNECTION_PROXY, TRANSACTION_SYNCHRONIZATION_MANAGER, DATA_SOURCE_UTILS);
    }

    /**
     * Creates the reader of the given types, so that a test can use stand-ins for Spring's.
     *
     * @param connectionProxyName The name of the interface that a proxy's connection implements,
     *            and whose {@code getTargetConnection()} method returns the connection it wraps.
     * @param transactionSynchronizationManagerName The name of the class whose static
     *            {@code getResourceMap()} method returns the resources that the transactions of
     *            the current thread hold, by key.
     * @param dataSourceUtilsName The name of the class whose static
     *            {@code isConnectionTransactional(Connection, DataSource)} method tells whether a
     *            transaction of the current thread holds a connection for a data source.
     */
    SpringConnectionProxies(final String connectionProxyName,
            final String transactionSynchronizationManagerName, final String dataSourceUtilsName)
    {
        this.connectionProxyName = connectionProxyName;
        this.transactionSynchronizationManagerName = transactionSynchronizationManagerName;
        this.dataSourceUtilsName = dataSourceUtilsName;
    }

    /**
     * Returns whether the connection is a Spring proxy's and a Spring transaction of the current
     * thread holds the connection it wraps, so that the transaction manager closes that
     * connection when the transaction ends.
     *
     * @param connection The connection that a test just acquired; not {@code null}.
     * @param target The connection that it wraps, as {@link #targetOf(Connection)} returns it;
     *            not {@code null}.
     * @return {@code true} when a Spring transaction of the current thread holds the connection;
     *         {@code false} otherwise, and when reflection cannot reach Spring.
     */
    boolean isTransactionBound(final Connection connection, final Connection target)
    {
        final Class<?> connectionProxy = findConnectionProxy(connection.getClass());
        if (connectionProxy == null)
        {
            return false;
        }
        final ClassLoader classLoader = connectionProxy.getClassLoader();
        final List<Object> resourceKeys = resourceKeysOfTheTransactions(classLoader);
        if (resourceKeys.isEmpty())
        {
            return false;
        }
        final Method isConnectionTransactional = findIsConnectionTransactional(classLoader);
        if (isConnectionTransactional == null)
        {
            return false;
        }
        for (final Object resourceKey : resourceKeys)
        {
            final boolean isDataSource = resourceKey instanceof DataSource;
            if (isDataSource
                    && isHeldFor(isConnectionTransactional, target, (DataSource) resourceKey))
            {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns the connection that a Spring connection proxy wraps, so that the caller can tell
     * that two proxies over one connection are the same connection.
     *
     * @param connection The connection that a test just acquired; not {@code null}.
     * @return The connection the proxy's {@code getTargetConnection()} returns; the connection
     *         itself when it is no Spring proxy, and when reflection cannot call the method or the
     *         proxy returns no connection.
     */
    Connection targetOf(final Connection connection)
    {
        final Class<?> connectionProxy = findConnectionProxy(connection.getClass());
        if (connectionProxy == null)
        {
            return connection;
        }
        try
        {
            final Method getTargetConnection = connectionProxy.getMethod("getTargetConnection");
            final Object target = getTargetConnection.invoke(connection);
            if (target instanceof Connection)
            {
                return (Connection) target;
            }
            return connection;
        } catch (final ReflectiveOperationException | LinkageError | SecurityException e)
        {
            log.debug("SpringConnectionProxies: could not read the target connection of a {}",
                    connectionProxyName, e);
            return connection;
        }
    }

    private Class<?> findConnectionProxy(final Class<?> type)
    {
        if (type == null)
        {
            return null;
        }
        if (type.isInterface() && connectionProxyName.equals(type.getName()))
        {
            return type;
        }
        for (final Class<?> implemented : type.getInterfaces())
        {
            final Class<?> connectionProxy = findConnectionProxy(implemented);
            if (connectionProxy != null)
            {
                return connectionProxy;
            }
        }
        return findConnectionProxy(type.getSuperclass());
    }

    /**
     * Returns the keys of the resources that the transactions of the current thread hold, as a
     * copy, because asking Spring about a key can remove a resource that is no longer used.
     */
    private List<Object> resourceKeysOfTheTransactions(final ClassLoader classLoader)
    {
        try
        {
            final Class<?> manager =
                    Class.forName(transactionSynchronizationManagerName, true, classLoader);
            final Method getResourceMap = manager.getMethod("getResourceMap");
            final Object resources = getResourceMap.invoke(null);
            if (resources instanceof Map)
            {
                return new ArrayList<>(((Map<?, ?>) resources).keySet());
            }
            return Collections.emptyList();
        } catch (final ReflectiveOperationException | LinkageError | SecurityException e)
        {
            log.debug("SpringConnectionProxies: could not read the resources that {} holds",
                    transactionSynchronizationManagerName, e);
            return Collections.emptyList();
        }
    }

    private Method findIsConnectionTransactional(final ClassLoader classLoader)
    {
        try
        {
            final Class<?> dataSourceUtils = Class.forName(dataSourceUtilsName, true, classLoader);
            return dataSourceUtils.getMethod("isConnectionTransactional", Connection.class,
                    DataSource.class);
        } catch (final ReflectiveOperationException | LinkageError | SecurityException e)
        {
            log.debug("SpringConnectionProxies: could not find {}.isConnectionTransactional()",
                    dataSourceUtilsName, e);
            return null;
        }
    }

    /**
     * Asks Spring whether a transaction of the current thread holds the connection for the data
     * source, so that a data source that cannot answer leaves the others to answer.
     */
    private boolean isHeldFor(final Method isConnectionTransactional, final Connection target,
            final DataSource dataSource)
    {
        try
        {
            final Object isHeld = isConnectionTransactional.invoke(null, target, dataSource);
            return Boolean.TRUE.equals(isHeld);
        } catch (final ReflectiveOperationException | LinkageError | SecurityException e)
        {
            log.debug("SpringConnectionProxies: could not ask {} whether a transaction holds a"
                    + " connection of {}", dataSourceUtilsName, dataSource, e);
            return false;
        }
    }
}
