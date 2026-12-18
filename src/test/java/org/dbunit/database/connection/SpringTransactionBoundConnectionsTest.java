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
import java.sql.SQLException;

import org.dbunit.database.IDatabaseConnection;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * Tests {@link SpringTransactionBoundConnections} with stand-ins for Spring's types.
 *
 * @since 3.6.0
 */
class SpringTransactionBoundConnectionsTest
{
    @AfterEach
    void endTransaction()
    {
        StandInSpringTransactions.endTransaction();
    }

    @Test
    void testTest_connectionThatASpringTransactionHolds_isTrue() throws SQLException
    {
        final Connection heldConnection = mock(Connection.class);
        StandInSpringTransactions.beginTransactionHolding(heldConnection);

        final boolean isHeld = new SpringTransactionBoundConnections(
                StandInSpringTransactions.connectionProxies())
                        .test(over(springConnectionProxyOver(heldConnection)));

        assertThat(isHeld)
                .as("A connection of a TransactionAwareDataSourceProxy over the connection that"
                        + " the transaction holds is the transaction's.")
                .isTrue();
    }

    @Test
    void testTest_springConnectionProxyOutsideATransaction_isFalse() throws SQLException
    {
        final boolean isHeld = new SpringTransactionBoundConnections(
                StandInSpringTransactions.connectionProxies())
                        .test(over(springConnectionProxyOver(mock(Connection.class))));

        assertThat(isHeld).as("No transaction holds a connection outside a transaction.")
                .isFalse();
    }

    @Test
    void testTest_connectionOfItsOwnInATransaction_isFalse() throws SQLException
    {
        StandInSpringTransactions.beginTransactionHolding(mock(Connection.class));

        final boolean isHeld = new SpringTransactionBoundConnections(
                StandInSpringTransactions.connectionProxies())
                        .test(over(mock(Connection.class)));

        assertThat(isHeld)
                .as("A connection of the tester's own is not the one the transaction holds.")
                .isFalse();
    }

    @Test
    void testTest_noJdbcConnection_isFalse() throws SQLException
    {
        final boolean isHeld = new SpringTransactionBoundConnections(
                StandInSpringTransactions.connectionProxies()).test(over(null));

        assertThat(isHeld).as("A connection without a JDBC connection is held by nothing.")
                .isFalse();
    }

    @Test
    void testTest_readingTheJdbcConnectionFails_isFalse() throws SQLException
    {
        final IDatabaseConnection failing = mock(IDatabaseConnection.class);
        when(failing.getConnection()).thenThrow(new SQLException("closed"));

        final boolean isHeld = new SpringTransactionBoundConnections(
                StandInSpringTransactions.connectionProxies()).test(failing);

        assertThat(isHeld)
                .as("A connection that cannot be read is not known to be the transaction's,"
                        + " so a warning that depends on it still comes.")
                .isFalse();
    }

    @Test
    void testTest_springNotOnTheClassPath_isFalse() throws SQLException
    {
        final boolean isHeld = SpringTransactionBoundConnections.forDbUnitExtension()
                .test(over(mock(Connection.class)));

        assertThat(isHeld).as("Without Spring no Spring transaction holds a connection.")
                .isFalse();
    }

    private static IDatabaseConnection over(final Connection jdbcConnection) throws SQLException
    {
        final IDatabaseConnection connection = mock(IDatabaseConnection.class);
        when(connection.getConnection()).thenReturn(jdbcConnection);
        return connection;
    }

    /**
     * A connection of Spring's transaction-aware proxy over the target.
     */
    private static Connection springConnectionProxyOver(final Connection target)
    {
        final StandInSpringTransactions.ConnectionProxy proxy =
                mock(StandInSpringTransactions.ConnectionProxy.class);
        when(proxy.getTargetConnection()).thenReturn(target);
        return proxy;
    }
}
