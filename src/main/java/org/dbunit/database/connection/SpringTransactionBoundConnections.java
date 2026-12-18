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

import java.sql.Connection;
import java.sql.SQLException;
import java.util.function.Predicate;

import org.dbunit.database.IDatabaseConnection;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Tells whether a Spring transaction of the calling thread holds the JDBC connection of a dbUnit
 * connection, as the transaction of a {@code @Transactional} test holds the connection that a
 * {@code TransactionAwareDataSourceProxy} over the transaction manager's data source hands out.
 * {@link SpringConnectionProxies} tells which, by reflection, so it needs no Spring on the class
 * path; without Spring, no transaction holds a connection. A connection that cannot be read is
 * not known to be held, so a warning that depends on the answer still comes.
 * <p>The JUnit Jupiter {@code DbUnitExtension} asks it about each connection that the tester's
 * own {@code onSetup()} and {@code onTearDown()} retrieve in a Spring test-managed transaction.
 * <p>This type is internal to dbUnit; it is public only for use across dbUnit's packages and
 * may change in a minor release.
 *
 * @since 3.6.0
 */
public class SpringTransactionBoundConnections implements Predicate<IDatabaseConnection>
{
    private static final Logger log =
            LoggerFactory.getLogger(SpringTransactionBoundConnections.class);

    private final SpringConnectionProxies springConnectionProxies;

    /**
     * Creates the test that the JUnit Jupiter {@code DbUnitExtension} asks about each connection
     * that the tester's own {@code onSetup()} and {@code onTearDown()} retrieve in a Spring
     * test-managed transaction, which reads Spring's own types.
     *
     * @return A new test of the connections that a Spring transaction holds.
     */
    public static SpringTransactionBoundConnections forDbUnitExtension()
    {
        return new SpringTransactionBoundConnections(new SpringConnectionProxies());
    }

    /**
     * Creates the test with the given reader of Spring's connection proxies, so that a test can
     * use stand-ins for Spring's types.
     *
     * @param springConnectionProxies Tells whether a Spring transaction holds a connection.
     */
    SpringTransactionBoundConnections(final SpringConnectionProxies springConnectionProxies)
    {
        this.springConnectionProxies = springConnectionProxies;
    }

    /**
     * Returns whether a Spring transaction of the calling thread holds the JDBC connection of
     * {@code connection}.
     *
     * @param connection The connection that a tester retrieved.
     * @return {@code true} when a Spring transaction holds it; {@code false} when none does, when
     *         the connection has no JDBC connection, or when reading it fails.
     */
    @Override
    public boolean test(final IDatabaseConnection connection)
    {
        try
        {
            final Connection jdbcConnection = connection.getConnection();
            if (jdbcConnection == null)
            {
                return false;
            }
            final Connection target = springConnectionProxies.targetOf(jdbcConnection);
            return springConnectionProxies.isTransactionBound(jdbcConnection, target);
        } catch (final SQLException e)
        {
            log.debug("SpringTransactionBoundConnections: could not read the JDBC connection, so"
                    + " no Spring transaction is assumed to hold it", e);
            return false;
        }
    }
}
