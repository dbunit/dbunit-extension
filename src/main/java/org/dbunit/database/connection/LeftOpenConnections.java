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

import java.lang.ref.Reference;
import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.Map;

import javax.sql.DataSource;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Remembers, for each database, the last connection that a test acquired and left open, so that
 * the next test that leaves a connection of the database open can tell whether that connection
 * leaks: the next test got another connection while the remembered one still reports that it is
 * open, so nothing closed it and nothing hands it out again. A data source that hands back the
 * same connection leaks nothing, nor do two of Spring's connection proxies over one connection,
 * nor a connection that its owner closed.
 *
 * <p>The URL of the connection's metadata names the database, so the testers of a suite that
 * builds a data source for each test, over one database, share what this class remembers. When
 * the driver gives no URL, the data source stands for the database: this class then tells data
 * sources apart by identity, whatever their {@code equals()} says, and forgets one that nothing
 * else references. It never logs a URL, as some drivers put a password in it. Two data sources
 * that each keep their own connection of one database open on purpose look like a leak.
 *
 * <p>It reports a leak once for a database, and then stops remembering the database's
 * connections. It holds the remembered connection strongly, as a connection pool keeps no
 * reference to a connection it handed out, so the garbage collector could otherwise take a
 * leaked connection before the next acquire. It holds at most one connection for each database,
 * and a connection that refers to its data source, as a pooled connection usually refers to its
 * pool, keeps that data source too until this class reports the leak or another connection takes
 * its place.
 *
 * <p>It is thread safe, as the tests that use one database may run in parallel.
 *
 * @since 3.6.0
 */
class LeftOpenConnections
{
    private static final Logger log = LoggerFactory.getLogger(LeftOpenConnections.class);

    private final ReferenceQueue<DataSource> collected = new ReferenceQueue<>();

    /**
     * The last connection left open of each database, under its URL, a {@link String}, or under
     * a {@link DataSourceReference}.
     */
    private final Map<Object, LastLeftOpen> lastLeftOpenByDatabase = new HashMap<>();

    /**
     * Records a connection that a test acquired and leaves open, and tells whether that shows,
     * for the first time for its database, that a connection an earlier test left open leaks.
     *
     * @param dataSource The data source the connection came from, which stands for the database
     *            when the driver gives no URL; not {@code null}.
     * @param acquired The connection that the test just acquired, which nothing closes when the
     *            test ends; not {@code null}.
     * @param acquiredTarget The connection that the acquired one wraps, as a Spring connection
     *            proxy tells, or the acquired connection itself; not {@code null}.
     * @return {@code true} when the connection that this class remembers from an earlier test is
     *         another one, over another connection, and still open, and this class has reported no
     *         leak for the database before.
     */
    boolean isLeakFoundAt(final DataSource dataSource, final Connection acquired,
            final Connection acquiredTarget)
    {
        final Object database = databaseOf(dataSource, acquired);
        return isLeakFoundAt(database, acquired, acquiredTarget);
    }

    private synchronized boolean isLeakFoundAt(final Object database, final Connection acquired,
            final Connection acquiredTarget)
    {
        forgetCollectedDataSources();
        LastLeftOpen lastLeftOpen = lastLeftOpenByDatabase.get(database);
        if (lastLeftOpen == null)
        {
            lastLeftOpen = new LastLeftOpen();
            lastLeftOpenByDatabase.put(database, lastLeftOpen);
        }
        if (lastLeftOpen.isLeakReported)
        {
            return false;
        }

        final Connection remembered = lastLeftOpen.connection;
        final boolean isLeak = remembered != null && remembered != acquired
                && lastLeftOpen.target != acquiredTarget && isOpen(remembered);
        if (isLeak)
        {
            lastLeftOpen.isLeakReported = true;
            lastLeftOpen.connection = null;
            lastLeftOpen.target = null;
            return true;
        }
        lastLeftOpen.connection = acquired;
        lastLeftOpen.target = acquiredTarget;
        return false;
    }

    private Object databaseOf(final DataSource dataSource, final Connection acquired)
    {
        final String url = urlOf(acquired);
        if (url == null || url.isEmpty())
        {
            return new DataSourceReference(dataSource, collected);
        }
        return url;
    }

    private static String urlOf(final Connection connection)
    {
        try
        {
            final DatabaseMetaData metaData = connection.getMetaData();
            if (metaData == null)
            {
                return null;
            }
            return metaData.getURL();
        } catch (final SQLException e)
        {
            log.debug("LeftOpenConnections: could not read the URL of a connection", e);
            return null;
        }
    }

    private static boolean isOpen(final Connection connection)
    {
        try
        {
            return !connection.isClosed();
        } catch (final SQLException e)
        {
            log.debug("LeftOpenConnections: could not read whether a connection is closed", e);
            return false;
        }
    }

    private void forgetCollectedDataSources()
    {
        Reference<? extends DataSource> collectedDataSource = collected.poll();
        while (collectedDataSource != null)
        {
            lastLeftOpenByDatabase.remove(collectedDataSource);
            collectedDataSource = collected.poll();
        }
    }

    /**
     * The last connection left open of one database, the connection it wraps, and whether this
     * class has reported a leak for the database.
     */
    private static class LastLeftOpen
    {
        private Connection connection;
        private Connection target;
        private boolean isLeakReported;
    }

    /**
     * A weak reference to a data source that is equal to another one only when both refer to
     * the very same data source, which a data source's own {@code equals()} and
     * {@code hashCode()} do not decide.
     */
    private static final class DataSourceReference extends WeakReference<DataSource>
    {
        private final int identityHashCode;

        private DataSourceReference(final DataSource dataSource,
                final ReferenceQueue<DataSource> queue)
        {
            super(dataSource, queue);
            this.identityHashCode = System.identityHashCode(dataSource);
        }

        /**
         * {@inheritDoc}
         * <p>
         * Returns the identity hash code that the constructor read from the data source, so the
         * hash code survives the garbage collection of the data source.
         */
        @Override
        public int hashCode()
        {
            return identityHashCode;
        }

        /**
         * {@inheritDoc}
         * <p>
         * Two references are equal only when both refer to the same data source. A reference
         * whose data source the garbage collector has collected equals only itself, which lets
         * the map remove it.
         */
        @Override
        public boolean equals(final Object other)
        {
            if (this == other)
            {
                return true;
            }
            if (!(other instanceof DataSourceReference))
            {
                return false;
            }
            final DataSource dataSource = get();
            final DataSourceReference otherReference = (DataSourceReference) other;
            return dataSource != null && dataSource == otherReference.get();
        }
    }
}
