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
package org.dbunit.ant;

import java.io.File;
import java.io.IOException;
import java.net.MalformedURLException;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.apache.tools.ant.Project;
import org.apache.tools.ant.ProjectComponent;
import org.dbunit.DatabaseUnitException;
import org.dbunit.UnusedFileColumnsWarning;
import org.dbunit.database.DatabaseConfig;
import org.dbunit.database.IDatabaseConnection;
import org.dbunit.database.QueryDataSet;
import org.dbunit.dataset.CachedDataSet;
import org.dbunit.dataset.CompositeDataSet;
import org.dbunit.dataset.DataSetException;
import org.dbunit.dataset.DefaultDataSet;
import org.dbunit.dataset.DefaultTable;
import org.dbunit.dataset.ForwardOnlyDataSet;
import org.dbunit.dataset.IDataSet;
import org.dbunit.dataset.ITableIterator;
import org.dbunit.dataset.ITableMetaData;
import org.dbunit.dataset.OrderedTableNameMap;
import org.dbunit.dataset.csv.CsvProducer;
import org.dbunit.dataset.excel.XlsDataSet;
import org.dbunit.dataset.json.JsonProducer;
import org.dbunit.dataset.stream.IDataSetProducer;
import org.dbunit.dataset.stream.StreamingDataSet;
import org.dbunit.dataset.xml.FlatDtdProducer;
import org.dbunit.dataset.xml.FlatXmlProducer;
import org.dbunit.dataset.xml.XmlProducer;
import org.dbunit.dataset.yaml.YamlProducer;
import org.dbunit.util.FileHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.xml.sax.InputSource;

/**
 * Abstract base implementation of a {@link DbUnitTaskStep} executed by the DbUnit Ant task.
 *
 * @author Manuel Laflamme
 * @author Last changed by: $Author$
 * @version $Revision$ $Date$
 * @since 2.1 (Apr 3, 2004)
 */
public abstract class AbstractStep extends ProjectComponent implements DbUnitTaskStep
{

    /**
     * Logger for this class
     */
    private static final Logger logger = LoggerFactory.getLogger(AbstractStep.class);

    /** Flat XML data format identifier. */
    public static final String FORMAT_FLAT = "flat";
    /** XML data format identifier. */
    public static final String FORMAT_XML = "xml";
    /** DTD (metadata-only) format identifier. */
    public static final String FORMAT_DTD = "dtd";
    /** CSV data format identifier. */
    public static final String FORMAT_CSV = "csv";
    /** Excel data format identifier. */
    public static final String FORMAT_XLS = "xls";
    /** YAML data format identifier. */
    public static final String FORMAT_YML = "yml";
    /** JSON data format identifier. */
    public static final String FORMAT_JSON = "json";

    private static final String QUERY_SET_MESSAGE = "dbUnit will not export the columns %1$s of the"
            + " table %2$s from %3$s, as it takes the columns of a table from the first queryset"
            + " that has it. Select the same columns in every queryset of the table.";

    private boolean ordered = false;
    private Map<String, String> sourceWarnings = Collections.emptyMap();

    /**
     * Builds a dataset from the given connection, restricted to the given tables and queries.
     *
     * @param connection the database connection.
     * @param tables the list of {@link Table}, {@link Query}, and {@link QuerySet} elements
     *            configuring which tables/queries to include; the whole database is used if empty.
     * @return the assembled dataset.
     * @throws DatabaseUnitException if building the dataset fails.
     */
    protected IDataSet getDatabaseDataSet(IDatabaseConnection connection,
            List tables) throws DatabaseUnitException
    {
    	if (logger.isDebugEnabled())
    	{
            logger.debug("getDatabaseDataSet(connection={}, tables={}) - start",
            	 connection, tables);
    	}

        try
        {
            DatabaseConfig config = connection.getConfig();

            // Retrieve the complete database if no tables or queries specified.
            if (tables.size() == 0)
            {
            	logger.debug("Retrieving the whole database because tables/queries have not been specified");
                return connection.createDataSet();
            }

            Map<QueryDataSet, String> sourceNames = createQueryDataSets(tables, connection);
            List<QueryDataSet> queryDataSets = new ArrayList<>(sourceNames.keySet());

            IDataSet[] dataSetsArray = null;
            if (hasRepeatedTable(queryDataSets)) {
                // a table that several datasets have needs the row count of its parts, which a
                // forward only table does not know, and the check would run each query once more
                if (isReadingRows()) {
                    dataSetsArray = createCachedDataSetArray(queryDataSets);
                } else {
                    dataSetsArray = createColumnsDataSetArray(queryDataSets);
                }
                logUnusedColumns(sourceNames.values(), dataSetsArray);
            } else if (config.getProperty(DatabaseConfig.PROPERTY_RESULTSET_TABLE_FACTORY)
                    .getClass().getName().equals("org.dbunit.database.ForwardOnlyResultSetTableFactory")) {
                dataSetsArray = createForwardOnlyDataSetArray(queryDataSets);
            } else {
                dataSetsArray = queryDataSets.toArray(new IDataSet[0]);
            }
            return new CompositeDataSet(dataSetsArray);
        }
        catch (SQLException e)
        {
            throw new DatabaseUnitException(e);
        }
    }

    /**
     * Tells whether this step uses the rows of the database, and not only the columns.
     *
     * @return False when {@link #getDatabaseDataSet} may leave out the rows, which can be too large
     *         for the memory.
     */
    boolean isReadingRows()
    {
        return true;
    }

    private boolean hasRepeatedTable(List<QueryDataSet> dataSets) throws DataSetException
    {
        OrderedTableNameMap tableNames = new OrderedTableNameMap(false);
        for (QueryDataSet dataSet : dataSets)
        {
            for (String tableName : dataSet.getTableNames())
            {
                if (tableNames.containsTable(tableName))
                {
                    return true;
                }
                tableNames.add(tableName, tableName);
            }
        }
        return false;
    }

    private IDataSet[] createCachedDataSetArray(List<QueryDataSet> dataSets) throws DataSetException
    {
        IDataSet[] cachedDataSets = new IDataSet[dataSets.size()];
        for (int i = 0; i < cachedDataSets.length; i++)
        {
            cachedDataSets[i] = new CachedDataSet(dataSets.get(i));
        }
        return cachedDataSets;
    }

    /** Returns datasets that have the tables and their columns, but no row. */
    private IDataSet[] createColumnsDataSetArray(List<QueryDataSet> dataSets) throws DataSetException
    {
        IDataSet[] columnsDataSets = new IDataSet[dataSets.size()];
        for (int i = 0; i < columnsDataSets.length; i++)
        {
            columnsDataSets[i] = createColumnsDataSet(dataSets.get(i));
        }
        return columnsDataSets;
    }

    private IDataSet createColumnsDataSet(QueryDataSet dataSet) throws DataSetException
    {
        DefaultDataSet columnsDataSet = new DefaultDataSet(dataSet.isCaseSensitiveTableNames());
        ITableIterator tables = dataSet.iterator();
        while (tables.next())
        {
            ITableMetaData metaData = tables.getTableMetaData();
            columnsDataSet.addTable(new DefaultTable(metaData));
        }
        return columnsDataSet;
    }

    private void logUnusedColumns(Collection<String> sourceNames, IDataSet[] dataSets) throws DataSetException
    {
        UnusedFileColumnsWarning unusedColumnsWarning =
                new UnusedFileColumnsWarning(false, QUERY_SET_MESSAGE, isReadingRows());
        Iterator<String> names = sourceNames.iterator();
        for (IDataSet dataSet : dataSets)
        {
            logWarnings(unusedColumnsWarning.check(names.next(), dataSet));
        }
    }

    private ForwardOnlyDataSet[] createForwardOnlyDataSetArray(List<QueryDataSet> dataSets) throws DataSetException, SQLException {
        ForwardOnlyDataSet[] forwardOnlyDataSets = new ForwardOnlyDataSet[dataSets.size()];

        for (int i = 0; i < dataSets.size(); i++) {
            forwardOnlyDataSets[i] = new ForwardOnlyDataSet(dataSets.get(i));
        }

        return forwardOnlyDataSets;
    }
   
	/** Returns the datasets of the elements, in their order, each with the name of its source for a message. */
	private Map<QueryDataSet, String> createQueryDataSets(List tables, IDatabaseConnection connection) 
	throws DataSetException, SQLException 
	{
		logger.debug("createQueryDataSets(tables={}, connection={})", tables, connection);
		
		Map<QueryDataSet, String> queryDataSets = new LinkedHashMap<>();
		String otherElements = "a <table> or <query> element";
		int querySetCount = 0;
		
        QueryDataSet queryDataSet = new QueryDataSet(connection);
        
        for (Iterator it = tables.iterator(); it.hasNext();)
        {
            Object item = it.next();
            
            if(item instanceof QuerySet) {
				if(queryDataSet.getTableNames().length > 0) 
            		queryDataSets.put(queryDataSet, otherElements);
				
				QueryDataSet newQueryDataSet = (((QuerySet)item).getQueryDataSet(connection));
				querySetCount++;
				queryDataSets.put(newQueryDataSet, "queryset " + querySetCount);
				queryDataSet = new QueryDataSet(connection);
            }
            else if (item instanceof Query)
            {
                Query queryItem = (Query)item;
                queryDataSet.addTable(queryItem.getName(), queryItem.getSql());
            }
            else if (item instanceof Table)
            {
                Table tableItem = (Table)item;
                queryDataSet.addTable(tableItem.getName());
            }
            else
            {
            	throw new IllegalArgumentException("Unsupported element type " + item.getClass().getName() + ".");
            }
        }
        
        if(queryDataSet.getTableNames().length > 0) 
        	queryDataSets.put(queryDataSet, otherElements);
        
        return queryDataSets;
	}

	/**
	 * Loads a dataset from the given source file in the given format.
	 *
	 * @param src the source file.
	 * @param format the data format, one of the <code>FORMAT_*</code> constants.
	 * @param forwardonly <code>true</code> to stream the dataset forward-only instead of caching it.
	 * @return the loaded dataset.
	 * @throws DatabaseUnitException if loading the dataset fails.
	 */
	protected IDataSet getSrcDataSet(File src, String format,
            boolean forwardonly) throws DatabaseUnitException
    {
		if (logger.isDebugEnabled())
		{
			logger.debug("getSrcDataSet(src={}, format={}, forwardonly={}) - start",
					 src, format, forwardonly);
		}

        sourceWarnings = Collections.emptyMap();
        try
        {
            IDataSetProducer producer = null;
            if (format.equalsIgnoreCase(FORMAT_XML))
            {
                producer = new XmlProducer(getInputSource(src));
            }
            else if (format.equalsIgnoreCase(FORMAT_CSV))
            {
                producer = new CsvProducer(src);
            }
            else if (format.equalsIgnoreCase(FORMAT_FLAT))
            {
                producer = new FlatXmlProducer(getInputSource(src), true, true);
            }
            else if (format.equalsIgnoreCase(FORMAT_DTD))
            {
                producer = new FlatDtdProducer(getInputSource(src));
            }
            else if (format.equalsIgnoreCase(FORMAT_XLS))
            {
                XlsDataSet xlsDataSet = new XlsDataSet(src);
                sourceWarnings = xlsDataSet.getWarnings();
                logWarnings(sourceWarnings.values());
                return new CachedDataSet(xlsDataSet);
            }
            else if (format.equalsIgnoreCase(FORMAT_YML))
            {
                return new CachedDataSet(new YamlProducer(src), true);
            }
            else if (format.equalsIgnoreCase(FORMAT_JSON))
            {
                final IDataSetProducer jsonProducer = new JsonProducer(src);
                if (forwardonly)
                {
                    return new StreamingDataSet(jsonProducer);
                }
                return new CachedDataSet(jsonProducer, true);
            }
            else
            {
                throw new IllegalArgumentException("Type must be either 'flat'(default), 'xml', 'csv', 'xls', 'yml', 'json' or 'dtd' but was: " + format);
            }

            if (forwardonly)
            {
                return new StreamingDataSet(producer);
            }
            return new CachedDataSet(producer);
        }
        catch (IOException e)
        {
            throw new DatabaseUnitException(e);
        }
    }

    /**
     * Returns the warnings about the source file that {@link #getSrcDataSet} read last.
     *
     * @return The warning of each table of which dbUnit does not use every value, by the name of the
     *         table as the file has it.
     */
    Map<String, String> getSourceWarnings()
    {
        return sourceWarnings;
    }

    /**
     * Logs warnings to Ant, as a build often has no logging library that would show a message of
     * dbUnit.
     *
     * @param warnings The warnings to log.
     */
    void logWarnings(Collection<String> warnings)
    {
        for (String warning : warnings)
        {
            log(warning, Project.MSG_WARN);
        }
    }
    
    /**
	 * Checks if the given format is a format which contains tabular data.
	 * @param format The format to check
	 * @return <code>true</code> if the given format is a data format. A data
	 * format is a format which holds tabular data that can be loaded via dbunit.
	 * An example for a data format is "xml" or "flat". A non-data format is "dtd" which
	 * holds only metadata information.
	 * @since 2.4
	 */
	public boolean isDataFormat(String format)
	{
        logger.debug("isDataFormat(format={}) - start", format);

        return format.equalsIgnoreCase(FORMAT_FLAT)
                || format.equalsIgnoreCase(FORMAT_XML)
                || format.equalsIgnoreCase(FORMAT_CSV)
                || format.equalsIgnoreCase(FORMAT_XLS)
                || format.equalsIgnoreCase(FORMAT_YML)
                || format.equalsIgnoreCase(FORMAT_JSON);
    }

    /**
     * Checks if the given data format is a valid one according to
     * the method {@link #isDataFormat(String)}. If it is not an
     * {@link IllegalArgumentException} is thrown.
     * @param format The format to check
     * @throws IllegalArgumentException If the given format is not
     * a valid data format
     * @since 2.4
     */
    protected void checkDataFormat(String format) 
    {
        logger.debug("checkDataFormat(format={}) - start", format);

        if (!isDataFormat(format))
        {
            throw new IllegalArgumentException("format must be either 'flat'(default), 'xml', 'csv', 'xls', 'yml' or 'json' but was: " + format);
        }
    }

	/**
	 * Creates and returns an {@link InputSource}
	 * @param file The file for which an {@link InputSource} should be created
	 * @return The input source for the given file
	 * @throws MalformedURLException if the file's path cannot be converted to a URL.
	 */
	public static InputSource getInputSource(File file) throws MalformedURLException
	{
        InputSource source = FileHelper.createInputSource(file);
        return source;
	}
	
    /**
     * Returns whether the resulting dataset's tables must be ordered.
     *
     * @return <code>true</code> if the resulting dataset's tables must be ordered.
     */
    public boolean isOrdered()
    {
        return ordered;
    }

    /**
     * Sets whether the resulting dataset's tables must be ordered.
     *
     * @param ordered <code>true</code> if the resulting dataset's tables must be ordered.
     */
    public void setOrdered(boolean ordered)
    {
        this.ordered = ordered;
    }
    
    public String toString()
    {
        final StringBuilder result = new StringBuilder();
        result.append("AbstractStep: ");
        result.append("ordered=").append(this.ordered);
        return result.toString();
    }

}
