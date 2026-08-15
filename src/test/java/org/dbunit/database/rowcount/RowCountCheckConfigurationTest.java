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
package org.dbunit.database.rowcount;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

import java.util.Properties;

import org.dbunit.database.DatabaseConfig;
import org.dbunit.dataset.DataSetException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * CAUTION: mutates the {@code dbunit.rowCountCheck} and
 * {@code dbunit.rowCountCheckExcludeTables} system properties; {@link ClearRowCountCheckSystemProperties}
 * clears them before each case and restores whatever they were afterward, to stay independent
 * of test execution order and any ambient value already set for the whole JVM.
 */
@ClearRowCountCheckSystemProperties
class RowCountCheckConfigurationTest
{
    @Test
    void testIsEnabled_noSystemPropertyAndNoFeature_returnsFalse()
    {
        final RowCountCheckConfiguration configuration =
                new RowCountCheckConfiguration(new DatabaseConfig());

        assertThat(configuration.isEnabled())
                .as("With neither the system property nor the feature set, the check must"
                        + " default to disabled.")
                .isFalse();
    }

    @Test
    void testIsEnabled_featureTrueAndNoSystemProperty_returnsTrue()
    {
        final DatabaseConfig databaseConfig = new DatabaseConfig();
        databaseConfig.setFeature(DatabaseConfig.FEATURE_ROW_COUNT_CHECK, true);

        final RowCountCheckConfiguration configuration =
                new RowCountCheckConfiguration(databaseConfig);

        assertThat(configuration.isEnabled())
                .as("With no system property override, the DatabaseConfig feature must be used.")
                .isTrue();
    }

    @Test
    void testIsEnabled_systemPropertyFalseAndFeatureTrue_returnsFalse()
    {
        final DatabaseConfig databaseConfig = new DatabaseConfig();
        databaseConfig.setFeature(DatabaseConfig.FEATURE_ROW_COUNT_CHECK, true);
        System.setProperty(RowCountCheckConfiguration.DBUNIT_ROW_COUNT_CHECK, "false");

        final RowCountCheckConfiguration configuration =
                new RowCountCheckConfiguration(databaseConfig);

        assertThat(configuration.isEnabled())
                .as("The system property must win over the DatabaseConfig feature, so it can"
                        + " force-disable locally even when the feature is on.")
                .isFalse();
    }

    @Test
    void testIsEnabled_systemPropertyTrueAndFeatureFalse_returnsTrue()
    {
        final DatabaseConfig databaseConfig = new DatabaseConfig();
        System.setProperty(RowCountCheckConfiguration.DBUNIT_ROW_COUNT_CHECK, "true");

        final RowCountCheckConfiguration configuration =
                new RowCountCheckConfiguration(databaseConfig);

        assertThat(configuration.isEnabled())
                .as("The system property must win over the DatabaseConfig feature, so it can"
                        + " force-enable in CI even when the feature is off.")
                .isTrue();
    }

    @Test
    void testIsEnabled_systemPropertyPresentWithNoValueAndFeatureFalse_returnsTrue()
    {
        final DatabaseConfig databaseConfig = new DatabaseConfig();
        System.setProperty(RowCountCheckConfiguration.DBUNIT_ROW_COUNT_CHECK, "");

        final RowCountCheckConfiguration configuration =
                new RowCountCheckConfiguration(databaseConfig);

        assertThat(configuration.isEnabled())
                .as("A bare -Ddbunit.rowCountCheck, which Java reads as the empty string, is the"
                        + " conventional way to turn a flag on, so it must enable the check"
                        + " rather than parse as false.")
                .isTrue();
    }

    @Test
    void testIsEnabled_systemPropertyWithWhitespaceOnlyValue_returnsTrue()
    {
        System.setProperty(RowCountCheckConfiguration.DBUNIT_ROW_COUNT_CHECK, "  ");

        final RowCountCheckConfiguration configuration =
                new RowCountCheckConfiguration(new DatabaseConfig());

        assertThat(configuration.isEnabled())
                .as("A whitespace-only value carries no choice, so it is treated like a bare flag.")
                .isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"yes", "on", "1", "nope", "ture", "y", "enabled"})
    void testIsEnabled_systemPropertyWithUnrecognizedValue_throwsNamingThePropertyAndTheValue(
            final String value)
    {
        final DatabaseConfig databaseConfig = new DatabaseConfig();
        databaseConfig.setFeature(DatabaseConfig.FEATURE_ROW_COUNT_CHECK, true);
        System.setProperty(RowCountCheckConfiguration.DBUNIT_ROW_COUNT_CHECK, value);

        assertThatThrownBy(() -> new RowCountCheckConfiguration(databaseConfig))
                .as("A value that is neither true nor false would turn the check off for the whole"
                        + " run, also over a feature that enables it, so it is rejected.")
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The dbunit.rowCountCheck system property is '" + value
                        + "', which is neither true nor false. Set it to true, or give it no value,"
                        + " to turn the row count check on, or to false to turn it off.");
    }

    @ParameterizedTest
    @ValueSource(strings = {"true", "TRUE", " true ", "false", "False", " false ", "", "  "})
    void testIsEnabled_systemPropertyTrueFalseOrNoValue_isAccepted(final String value)
    {
        System.setProperty(RowCountCheckConfiguration.DBUNIT_ROW_COUNT_CHECK, value);

        assertThatCode(() -> new RowCountCheckConfiguration(new DatabaseConfig()))
                .as("'%s' is true, false or no value, whatever its case and the whitespace around"
                        + " it, so it is accepted.", value)
                .doesNotThrowAnyException();
    }

    @Test
    void testIsEnabled_systemPropertyTrueWithSurroundingWhitespace_returnsTrue()
    {
        System.setProperty(RowCountCheckConfiguration.DBUNIT_ROW_COUNT_CHECK, " true ");

        final RowCountCheckConfiguration configuration =
                new RowCountCheckConfiguration(new DatabaseConfig());

        assertThat(configuration.isEnabled())
                .as("Whitespace around true, as a properties file or a CI variable can leave,"
                        + " must not turn the check off.")
                .isTrue();
    }

    @Test
    void testExcludeTables_systemPropertyAndConfiguredPatterns_excludesBoth()
            throws DataSetException
    {
        final DatabaseConfig databaseConfig = new DatabaseConfig();
        databaseConfig.setProperty(DatabaseConfig.PROPERTY_ROW_COUNT_CHECK_EXCLUDE_TABLES,
                new String[] {"CONFIGURED_TABLE"});
        System.setProperty(RowCountCheckConfiguration.DBUNIT_ROW_COUNT_CHECK_EXCLUDE_TABLES,
                "SYSTEM_PROPERTY_TABLE");

        final RowCountCheckConfiguration configuration =
                new RowCountCheckConfiguration(databaseConfig);

        assertThat(configuration.getExcludeTableFilter().isValidName("CONFIGURED_TABLE"))
                .as("The system property must add to, not replace, the configured patterns, so"
                        + " a pattern configured on DatabaseConfig still excludes.")
                .isFalse();
        assertThat(configuration.getExcludeTableFilter().isValidName("SYSTEM_PROPERTY_TABLE"))
                .as("The system property's own pattern must be applied.").isFalse();
    }

    @Test
    void testExcludeTables_commaSeparatedSystemProperty_splitsAndTrimsEveryPattern()
            throws DataSetException
    {
        System.setProperty(RowCountCheckConfiguration.DBUNIT_ROW_COUNT_CHECK_EXCLUDE_TABLES,
                "AUDIT_* , HIBERNATE_SEQUENCES");

        final RowCountCheckConfiguration configuration =
                new RowCountCheckConfiguration(new DatabaseConfig());

        assertThat(configuration.getExcludeTableFilter().isValidName("AUDIT_LOG"))
                .as("Whitespace around a comma-separated pattern must be trimmed before"
                        + " matching, and wildcards must still work.")
                .isFalse();
        assertThat(configuration.getExcludeTableFilter().isValidName("HIBERNATE_SEQUENCES"))
                .as("Every comma-separated pattern must be applied, not only the first.")
                .isFalse();
        assertThat(configuration.getExcludeTableFilter().isValidName("ACCOUNT"))
                .as("A table matching no configured pattern must not be excluded.").isTrue();
    }

    @Test
    void testExcludeTables_sameListAsSystemPropertyAndAsStringConfiguredDatabaseConfig_excludeTheSameTables()
            throws Exception
    {
        final String list = " AUDIT_* ,HIBERNATE_SEQUENCES,  TEMP_? ,";
        final DatabaseConfig stringConfigured = new DatabaseConfig();
        final Properties properties = new Properties();
        properties.setProperty(DatabaseConfig.PROPERTY_ROW_COUNT_CHECK_EXCLUDE_TABLES, list);
        stringConfigured.setPropertiesByString(properties);
        final RowCountCheckConfiguration fromDatabaseConfig =
                new RowCountCheckConfiguration(stringConfigured);
        System.setProperty(RowCountCheckConfiguration.DBUNIT_ROW_COUNT_CHECK_EXCLUDE_TABLES,
                list);
        final RowCountCheckConfiguration fromSystemProperty =
                new RowCountCheckConfiguration(new DatabaseConfig());

        for (final String tableName : new String[] {"AUDIT_LOG", "HIBERNATE_SEQUENCES",
                "TEMP_1", "ACCOUNT", " AUDIT_LOG"})
        {
            assertThat(fromSystemProperty.getExcludeTableFilter().isValidName(tableName))
                    .as("The same list given as the system property and as a string value of"
                            + " the DatabaseConfig property excludes the same tables: '%s'.",
                            tableName)
                    .isEqualTo(fromDatabaseConfig.getExcludeTableFilter().isValidName(tableName));
        }
    }

    @Test
    void testGetRowCounter_defaultConfiguration_returnsQueryPerTableRowCounter()
    {
        final RowCountCheckConfiguration configuration =
                new RowCountCheckConfiguration(new DatabaseConfig());

        assertThat(configuration.getRowCounter())
                .as("With no configured PROPERTY_ROW_COUNTER, DatabaseConfig's own default"
                        + " (QueryPerTableRowCounter) must be used.")
                .isInstanceOf(QueryPerTableRowCounter.class);
    }

    @Test
    void testGetRowCounter_customRowCounterConfigured_returnsIt()
    {
        final RowCounter customRowCounter = mock(RowCounter.class);
        final DatabaseConfig databaseConfig = new DatabaseConfig();
        databaseConfig.setProperty(DatabaseConfig.PROPERTY_ROW_COUNTER, customRowCounter);

        final RowCountCheckConfiguration configuration =
                new RowCountCheckConfiguration(databaseConfig);

        assertThat(configuration.getRowCounter())
                .as("A RowCounter configured on DatabaseConfig must be used as-is; there is no"
                        + " system property override for it.")
                .isSameAs(customRowCounter);
    }

    @Test
    void testExcludeTables_configWithNoExcludePatternsValue_resolvesToNoExclusions()
            throws DataSetException
    {
        // a DatabaseConfig that never went through its own default initialization, so
        // getProperty(PROPERTY_ROW_COUNT_CHECK_EXCLUDE_TABLES) is null rather than String[0]
        final DatabaseConfig databaseConfig = mock(DatabaseConfig.class);

        final RowCountCheckConfiguration configuration =
                new RowCountCheckConfiguration(databaseConfig);

        assertThat(configuration.getExcludeTableFilter().isValidName("ANY_TABLE"))
                .as("A missing exclude-patterns value must resolve to excluding nothing, not"
                        + " a null array that fails building the ExcludeTableFilter.")
                .isTrue();
    }

    @Test
    void testGetRowCounter_configWithNoRowCounterValue_returnsAQueryPerTableRowCounter()
    {
        final DatabaseConfig databaseConfig = mock(DatabaseConfig.class);

        final RowCountCheckConfiguration configuration =
                new RowCountCheckConfiguration(databaseConfig);

        assertThat(configuration.getRowCounter())
                .as("A missing PROPERTY_ROW_COUNTER value must fall back to a"
                        + " QueryPerTableRowCounter, not leave a null counter RowCountCheck"
                        + " would then NPE on.")
                .isInstanceOf(QueryPerTableRowCounter.class);
    }

}
