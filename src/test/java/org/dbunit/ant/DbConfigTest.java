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
 * Foundation, Inc., 51 Franklin Street, Fifth Floor, Boston, MA  02110-1301  USA
 *
 */
package org.dbunit.ant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.apache.tools.ant.taskdefs.Property;
import org.dbunit.DatabaseUnitException;
import org.dbunit.database.DatabaseConfig;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for {@link DbConfig}.
 *
 * @since 3.6.0
 */
class DbConfigTest
{
    private static final Object DEFAULT_BATCH_SIZE =
            new DatabaseConfig().getProperty(DatabaseConfig.PROPERTY_BATCH_SIZE);

    private final DbConfig dbConfig = new DbConfig();
    private final DatabaseConfig config = new DatabaseConfig();

    @Test
    void testCopyTo_differentNames_setsEachOne() throws DatabaseUnitException
    {
        dbConfig.addProperty(property("batchSize", "7"));
        dbConfig.addProperty(property("fetchSize", "9"));
        dbConfig.addFeature(feature("batchedStatements", true));

        dbConfig.copyTo(config);

        assertThat(config.getProperty(DatabaseConfig.PROPERTY_BATCH_SIZE)).as("batchSize.")
                .isEqualTo(7);
        assertThat(config.getProperty(DatabaseConfig.PROPERTY_FETCH_SIZE)).as("fetchSize.")
                .isEqualTo(9);
        assertThat(config.getProperty(DatabaseConfig.FEATURE_BATCHED_STATEMENTS))
                .as("batchedStatements.").isEqualTo(true);
    }

    @Test
    void testCopyTo_samePropertyTwice_throwsNamingItAndBothValues()
    {
        dbConfig.addProperty(property("batchSize", "7"));
        dbConfig.addProperty(property("batchSize", "9"));

        assertThatThrownBy(() -> dbConfig.copyTo(config))
                .as("Nothing says which of the two values the build means.")
                .isInstanceOf(DatabaseUnitException.class)
                .hasMessage("The dbconfig element sets 'batchSize' twice, to '7' and to '9';"
                        + " keep one of them.");
        assertThat(config.getProperty(DatabaseConfig.PROPERTY_BATCH_SIZE))
                .as("A rejected dbconfig element must set nothing.").isEqualTo(DEFAULT_BATCH_SIZE);
    }

    @Test
    void testCopyTo_sameFeatureTwice_throwsNamingItAndBothValues()
    {
        dbConfig.addFeature(feature("batchedStatements", true));
        dbConfig.addFeature(feature("batchedStatements", false));

        assertThatThrownBy(() -> dbConfig.copyTo(config))
                .as("Nothing says which of the two values the build means.")
                .isInstanceOf(DatabaseUnitException.class)
                .hasMessage("The dbconfig element sets 'batchedStatements' twice, to 'true' and to"
                        + " 'false'; keep one of them.");
    }

    @Test
    void testCopyTo_sameNameAsFeatureAndAsProperty_throwsNamingItAndBothValues()
    {
        dbConfig.addProperty(property("batchedStatements", "false"));
        dbConfig.addFeature(feature("batchedStatements", true));

        assertThatThrownBy(() -> dbConfig.copyTo(config))
                .as("A feature element and a property element set the same configuration.")
                .isInstanceOf(DatabaseUnitException.class)
                .hasMessage("The dbconfig element sets 'batchedStatements' twice, to 'true' and to"
                        + " 'false'; keep one of them.");
    }

    private static Property property(final String name, final String value)
    {
        final Property property = new Property();
        property.setName(name);
        property.setValue(value);
        return property;
    }

    private static DbConfig.Feature feature(final String name, final boolean value)
    {
        final DbConfig.Feature feature = new DbConfig.Feature();
        feature.setName(name);
        feature.setValue(value);
        return feature;
    }
}
