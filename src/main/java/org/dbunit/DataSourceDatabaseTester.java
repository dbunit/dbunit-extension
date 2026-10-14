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
package org.dbunit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.sql.DataSource;

import org.dbunit.database.CachingConnectionProvider;
import org.dbunit.database.DatabaseConfig;
import org.dbunit.database.DatabaseConnection;
import org.dbunit.database.IDatabaseConnection;

/**
 * DatabaseTester that uses a {@link DataSource} to create connections.
 *
 * <p>dbUnit closes the connection it takes from this tester by default. The default
 * {@link IOperationListener} closes it after {@link #onSetup()} and {@link #onTearDown()}, and a
 * test case closes the connection it shares across a test when the test ends.
 * {@link IOperationListener#NO_OP_OPERATION_LISTENER} keeps both open. Another listener that does
 * not close keeps only the connections of {@link #onSetup()} and {@link #onTearDown()} open: with
 * one, also call {@link DefaultPrepAndExpectedTestCase#setCloseConnectionAfterTest(boolean)} with
 * {@code false}. A {@link CachingConnectionProvider} does not change that: it only replaces the
 * cached connection after something closes it. A data source that hands out one shared connection
 * must therefore suppress {@code close()}, or the configuration must keep the connection open.
 *
 * @author Andres Almiray (aalmiray@users.sourceforge.net)
 * @author Felipe Leme (dbunit@felipeal.net)
 * @author Last changed by: $Author$
 * @version $Revision$ $Date$
 * @since 2.2.0
 */
public class DataSourceDatabaseTester extends AbstractDatabaseTester
{

	/**
	 * Logger for this class
	 */
	private static final Logger logger = LoggerFactory.getLogger(DataSourceDatabaseTester.class);

	private final CachingConnectionProvider connectionProvider;
	private final DatabaseConfig databaseConfig;
	private DataSource dataSource;

	/**
	 * Creates a new DataSourceDatabaseTester with the specified DataSource.
	 *
	 * @param dataSource the DataSource to pull connections from
	 */
	public DataSourceDatabaseTester( DataSource dataSource )
	{
		this(dataSource, null, null);
	}

	/**
     * Creates a new DataSourceDatabaseTester with the specified DataSource and schema name.
     * @param dataSource the DataSource to pull connections from
	 * @param schema The schema name to be used for new dbunit connections
	 * @since 2.4.5
	 */
	public DataSourceDatabaseTester(DataSource dataSource, String schema)
	{
        this(dataSource, schema, null);
    }

    /**
     * Creates a new DataSourceDatabaseTester with the specified DataSource and schema name,
     * reusing one {@link IDatabaseConnection} across calls via the given
     * {@link CachingConnectionProvider} instead of creating a new one on every call.<br>
     * Share the same <code>connectionProvider</code> instance across the testers created for
     * each test to get reuse across test methods; pair it with
     * {@link IOperationListener#NO_OP_OPERATION_LISTENER} (or an equivalent non-closing
     * listener) so the cached connection is not closed after every {@link #onSetup()}/
     * {@link #onTearDown()} call.
     *
     * @param dataSource the DataSource to pull connections from
     * @param schema The schema name to be used for new dbunit connections - can be <code>null</code>
     * @param connectionProvider caches and validates the connection across calls - can be
     *            <code>null</code>, in which case a new connection is created on every call as before
     * @since 3.4.0
     */
    public DataSourceDatabaseTester(DataSource dataSource, String schema,
            CachingConnectionProvider connectionProvider)
    {
        this(dataSource, schema, connectionProvider, null);
    }

    /**
     * Creates a new DataSourceDatabaseTester with the specified DataSource, schema name,
     * optional {@link CachingConnectionProvider}, and optional {@link DatabaseConfig} whose
     * property and feature values are applied to every connection this tester creates -
     * for example to set {@link DatabaseConfig#PROPERTY_DATATYPE_FACTORY} for a specific
     * database without needing an {@link IOperationListener}.
     *
     * @param dataSource The DataSource to pull connections from.
     * @param schema The schema name to be used for new dbunit connections - can be <code>null</code>.
     * @param connectionProvider Caches and validates the connection across calls - can be
     *            <code>null</code>, in which case a new connection is created on every call as before.
     * @param databaseConfig The property and feature values to apply to every connection this
     *            tester creates - can be <code>null</code>, in which case each connection keeps its
     *            own default {@link DatabaseConfig}.
     * @since 3.5.0
     */
    public DataSourceDatabaseTester(DataSource dataSource, String schema,
            CachingConnectionProvider connectionProvider, DatabaseConfig databaseConfig)
    {
        super(schema);

        if (dataSource == null) {
            throw new NullPointerException(
                    "The parameter 'dataSource' must not be null");
        }
        this.dataSource = dataSource;
        this.connectionProvider = connectionProvider;
        this.databaseConfig = databaseConfig;
    }

    /**
     * Returns whether {@link #getConnection()} hands out one connection again, which the
     * {@link CachingConnectionProvider} this tester was built with keeps, instead of taking a new
     * connection from the data source on every call that is the caller's to close.
     *
     * @return {@code true} when this tester was built with a {@link CachingConnectionProvider}.
     * @since 3.6.0
     */
    public boolean isReusingConnection()
    {
        return connectionProvider != null;
    }

    /**
     * Returns the data source this tester takes its connections from.
     *
     * @return The data source this tester was built with.
     * @since 3.6.0
     */
    public DataSource getDataSource()
    {
        return dataSource;
    }

    public IDatabaseConnection getConnection() throws Exception
	{
		logger.debug("getConnection() - start");

		assertTrue( "DataSource is not set", dataSource!=null );
		if (connectionProvider != null)
		{
			return connectionProvider.getConnection(this::createConnection);
		}
		return createConnection();
	}

	private IDatabaseConnection createConnection() throws Exception
	{
		IDatabaseConnection connection = new DatabaseConnection( dataSource.getConnection(), getSchema() );
		if (databaseConfig != null)
		{
			databaseConfig.copyPropertiesInto(connection.getConfig());
		}
		return connection;
	}
}
