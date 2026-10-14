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

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class SpringConnectionProxiesTest
{
    private final SpringConnectionProxies proxies = StandInSpringTransactions.connectionProxies();

    @AfterEach
    void endTransaction()
    {
        StandInSpringTransactions.endTransaction();
    }

    @Test
    void testIsTransactionBound_proxyWhoseTargetTheTransactionHolds_returnsTrue()
    {
        final Connection target = mock(Connection.class);
        final Connection connection = proxyOver(target);
        StandInSpringTransactions.beginTransactionHolding(target);

        assertThat(proxies.isTransactionBound(connection, target))
                .as("Inside a Spring transaction the transaction manager owns the connection it"
                        + " holds, which a transaction-aware proxy wraps.")
                .isTrue();
    }

    @Test
    void testIsTransactionBound_proxyWhoseTargetTheTransactionDoesNotHold_returnsFalse()
    {
        final Connection target = mock(Connection.class);
        final Connection connection = proxyOver(target);
        StandInSpringTransactions.beginTransactionHolding(mock(Connection.class));

        assertThat(proxies.isTransactionBound(connection, target))
                .as("A proxy that wraps a connection of its own, as a"
                        + " LazyConnectionDataSourceProxy's does, is not the transaction's, so no"
                        + " transaction manager closes it.")
                .isFalse();
    }

    @Test
    void testIsTransactionBound_dataSourceThatCannotBeAskedBoundBeforeTheOneThatHoldsTheTarget_returnsTrue()
    {
        final Connection target = mock(Connection.class);
        StandInSpringTransactions.bindAResourceThatIsNoConnection();
        StandInSpringTransactions.beginTransactionHolding(target);

        assertThat(proxies.isTransactionBound(proxyOver(target), target))
                .as("A data source that Spring cannot be asked about leaves the others to"
                        + " answer.")
                .isTrue();
    }

    @Test
    void testIsTransactionBound_proxyOutsideASpringTransaction_returnsFalse()
    {
        final Connection target = mock(Connection.class);

        assertThat(proxies.isTransactionBound(proxyOver(target), target))
                .as("Outside a transaction no transaction manager closes the proxy's connection.")
                .isFalse();
    }

    @Test
    void testIsTransactionBound_proxyInterfaceInheritedThroughAnotherInterface_returnsTrue()
    {
        final Connection connection = mock(InheritingConnectionProxy.class);
        StandInSpringTransactions.beginTransactionHolding(connection);

        assertThat(proxies.isTransactionBound(connection, connection))
                .as("A connection that implements the proxy interface through another interface"
                        + " is a proxy too.")
                .isTrue();
    }

    @Test
    void testIsTransactionBound_connectionThatIsNoProxyInsideASpringTransaction_returnsFalse()
    {
        final Connection connection = mock(Connection.class);
        StandInSpringTransactions.beginTransactionHolding(connection);

        assertThat(proxies.isTransactionBound(connection, connection))
                .as("Only a transaction-aware proxy hands its connection to the transaction"
                        + " manager.")
                .isFalse();
    }

    @Test
    void testIsTransactionBound_withoutSpring_returnsFalse()
    {
        final SpringConnectionProxies proxiesWithoutSpring = new SpringConnectionProxies(
                StandInSpringTransactions.ConnectionProxy.class.getName(),
                "org.dbunit.database.connection.NoSuchTransactionSynchronizationManager",
                StandInSpringTransactions.DataSourceUtils.class.getName());
        final Connection target = mock(Connection.class);
        StandInSpringTransactions.beginTransactionHolding(target);

        assertThat(proxiesWithoutSpring.isTransactionBound(proxyOver(target), target))
                .as("Without Spring, no connection is bound to a Spring transaction.")
                .isFalse();
    }

    @Test
    void testIsTransactionBound_withoutDataSourceUtils_returnsFalse()
    {
        final SpringConnectionProxies proxiesWithoutDataSourceUtils = new SpringConnectionProxies(
                StandInSpringTransactions.ConnectionProxy.class.getName(),
                StandInSpringTransactions.TransactionSynchronizationManager.class.getName(),
                "org.dbunit.database.connection.NoSuchDataSourceUtils");
        final Connection target = mock(Connection.class);
        StandInSpringTransactions.beginTransactionHolding(target);

        assertThat(proxiesWithoutDataSourceUtils.isTransactionBound(proxyOver(target), target))
                .as("Without Spring's DataSourceUtils, no connection is known to be held by a"
                        + " Spring transaction.")
                .isFalse();
    }

    private static Connection proxyOver(final Connection target)
    {
        final StandInSpringTransactions.ConnectionProxy proxy =
                mock(StandInSpringTransactions.ConnectionProxy.class);
        when(proxy.getTargetConnection()).thenReturn(target);
        return proxy;
    }

    @Test
    void testTargetOf_proxy_returnsTheConnectionItWraps()
    {
        final Connection target = mock(Connection.class);
        final StandInSpringTransactions.ConnectionProxy proxy =
                mock(StandInSpringTransactions.ConnectionProxy.class);
        when(proxy.getTargetConnection()).thenReturn(target);

        assertThat(proxies.targetOf(proxy))
                .as("A proxy's target is the connection it wraps.")
                .isSameAs(target);
    }

    @Test
    void testTargetOf_connectionThatIsNoProxy_returnsTheConnection()
    {
        final Connection connection = mock(Connection.class);

        assertThat(proxies.targetOf(connection))
                .as("A connection that is no proxy wraps only itself.")
                .isSameAs(connection);
    }

    @Test
    void testTargetOf_proxyThatReturnsNoTarget_returnsTheProxy()
    {
        final StandInSpringTransactions.ConnectionProxy proxy =
                mock(StandInSpringTransactions.ConnectionProxy.class);

        assertThat(proxies.targetOf(proxy))
                .as("A proxy that names no connection stands for itself.")
                .isSameAs(proxy);
    }

    @Test
    void testTargetOf_proxyThatFailsToNameItsTarget_returnsTheProxy()
    {
        final StandInSpringTransactions.ConnectionProxy proxy =
                mock(StandInSpringTransactions.ConnectionProxy.class);
        when(proxy.getTargetConnection())
                .thenThrow(new IllegalStateException("Connection handle already closed"));

        assertThat(proxies.targetOf(proxy))
                .as("A proxy that cannot name its connection stands for itself.")
                .isSameAs(proxy);
    }

    interface InheritingConnectionProxy extends StandInSpringTransactions.ConnectionProxy
    {
    }
}
