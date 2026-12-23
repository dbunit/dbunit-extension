/*
 *
 * The DbUnit Database Testing Framework
 * Copyright (C)2002-2008, DbUnit.org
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

import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.Properties;
import java.util.Set;

import org.apache.tools.ant.ProjectComponent;
import org.apache.tools.ant.taskdefs.Property;
import org.dbunit.DatabaseUnitException;
import org.dbunit.database.DatabaseConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The database configuration for the ant task.
 * 
 * @author gommma (gommma AT users.sourceforge.net)
 * @author Last changed by: $Author$
 * @version $Revision$ $Date$
 * @since 2.4.0
 */
public class DbConfig extends ProjectComponent
{
    /**
     * Logger for this class
     */
    private static final Logger logger = LoggerFactory.getLogger(AbstractStep.class);

    private Set properties = new LinkedHashSet();
    private Set features = new LinkedHashSet();

    /**
     * Default constructor.
     */
    public DbConfig()
    {
    }

    /**
     * Adds a property to be copied into the {@link DatabaseConfig} by {@link #copyTo(DatabaseConfig)}.
     *
     * @param property the property to add.
     */
    public void addProperty(Property property)
    {
        logger.trace("addProperty(property={}) - start)", property);

        this.properties.add(property);
    }

    /**
     * Adds a feature flag to be copied into the {@link DatabaseConfig} by {@link #copyTo(DatabaseConfig)}.
     *
     * @param feature the feature flag to add.
     */
    public void addFeature(Feature feature)
    {
        logger.trace("addFeature(feature={}) - start)", feature);

        this.features.add(feature);
    }

    /**
     * Copies the parameters set in this configuration via ant into the given
     * {@link DatabaseConfig} that is used by the dbunit connection.
     * @param config The configuration object to be initialized/updated
     * @throws DatabaseUnitException if two elements have the same name, if a name is not that of a
     *             property or feature, or if a property value cannot be converted to its required
     *             type.
     */
    public void copyTo(DatabaseConfig config) throws DatabaseUnitException 
    {
        Properties javaProps = new Properties();
        
        for (Iterator iterator = this.features.iterator(); iterator.hasNext();) {
            Feature feature = (Feature)iterator.next();
            
            String propName = feature.getName();
            String propValue = String.valueOf(feature.isValue());
            
            logger.debug("Setting property {}", feature);
            setOnce(javaProps, propName, propValue);
        }
        
        // Copy the properties into java.util.Properties
        for (Iterator iterator = this.properties.iterator(); iterator.hasNext();) {
            Property prop = (Property) iterator.next();
            
            String propName = prop.getName();
            String propValue = prop.getValue();

            if(propName==null)
                throw new NullPointerException("The propName must not be null");
            
            if(propValue==null)
                throw new NullPointerException("The propValue must not be null");

            logger.debug("Setting property {}", prop);
            setOnce(javaProps, propName, propValue);
        }
        
        config.setPropertiesByString(javaProps);
    }

    private static void setOnce(Properties javaProps, String name, String value)
            throws DatabaseUnitException
    {
        Object earlierValue = javaProps.setProperty(name, value);
        if (earlierValue != null)
        {
            throw new DatabaseUnitException("The dbconfig element sets '" + name + "' twice, to '"
                    + earlierValue + "' and to '" + value + "'; keep one of them.");
        }
    }

    /**
     * A named boolean feature flag, as configured in the Ant &lt;dbconfig&gt;
     * task's &lt;feature&gt; element.
     *
     * @author gommma (gommma AT users.sourceforge.net)
     * @author Last changed by: $Author$
     * @version $Revision$ $Date$
     * @since 2.4.0
     */
    public static class Feature
    {
        private String name;
        private boolean value;

        /**
         * Returns the feature name.
         * @return the feature name.
         */
        public String getName() {
            return name;
        }
        /**
         * Sets the feature name.
         * @param name the feature name.
         */
        public void setName(String name) {
            this.name = name;
        }
        /**
         * Returns the feature value.
         * @return the feature value.
         */
        public boolean isValue() {
            return value;
        }
        /**
         * Sets the feature value.
         * @param value the feature value.
         */
        public void setValue(boolean value) {
            this.value = value;
        }
    }
}
