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

import java.util.Arrays;

import org.dbunit.database.DatabaseConfig;
import org.dbunit.dataset.filter.ExcludeTableFilter;
import org.dbunit.util.CommaSeparatedValues;

/**
 * Resolves whether the row count check is enabled, its excluded table patterns, and the
 * {@link RowCounter} to use, from a {@link DatabaseConfig} and the {@code dbunit.*} system
 * property overrides.
 * <p>
 * Precedence for the enabled flag, highest first:
 * <ol>
 * <li>The {@link #DBUNIT_ROW_COUNT_CHECK} system property when it is {@code false}, so the check
 * can be force-disabled locally without editing code.</li>
 * <li>The {@link #DBUNIT_ROW_COUNT_CHECK} system property when it is {@code true} or present with
 * no value, so the check can be force-enabled across a CI run.</li>
 * <li>The {@link DatabaseConfig#FEATURE_ROW_COUNT_CHECK} feature.</li>
 * <li>{@code false}.</li>
 * </ol>
 * <p>
 * The exclude patterns are the {@link DatabaseConfig} ones plus those of the
 * {@link #DBUNIT_ROW_COUNT_CHECK_EXCLUDE_TABLES} system property, which adds to them and never
 * replaces them, so a suite-wide list does not silently re-enable the check for the tables a test
 * excluded.
 * <p>
 * The {@link RowCounter} has no system property override: swapping the counting implementation
 * is a code-level decision made once for a suite, not something flipped per run.
 * <p>
 * The {@link #RowCountCheckConfiguration(DatabaseConfig)} constructor reads the three values a
 * {@link DatabaseConfig} carries.
 *
 * @author dbunit
 * @since 3.6.0
 */
public class RowCountCheckConfiguration
{
    /**
     * System property overriding the enabled flag when present. {@code false} force-disables the
     * check, whatever the {@link DatabaseConfig#FEATURE_ROW_COUNT_CHECK} feature or a test
     * declares. {@code true}, or a bare {@code -Ddbunit.rowCountCheck}, which Java reads as an
     * empty value, force-enables it over the feature, but not for a test that declares it
     * disabled. The case of {@code true} and {@code false} and the whitespace around them do not
     * matter. Any other value, such as {@code yes}, {@code on} or {@code 1}, makes resolving a
     * configuration throw an {@link IllegalArgumentException}, also for a test that declares the
     * check disabled, instead of counting as {@code false}: a value meant to turn the check on
     * would otherwise turn it off, and a run that the check would have failed would pass. The
     * property decides only whether the check is on for a test that the check covers: it does not
     * add the check to a {@link org.dbunit.DatabaseTestCase} or {@link org.dbunit.DBTestCase}
     * subclass driven through its {@code setUp()} and {@code tearDown()}, which includes a
     * {@code DefaultPrepAndExpectedTestCase} subclass driven that way, or to a test that calls a
     * tester's {@code onSetup()} and {@code onTearDown()} itself.
     */
    public static final String DBUNIT_ROW_COUNT_CHECK = "dbunit.rowCountCheck";

    /**
     * System property adding comma separated table name patterns, when present, to the ones
     * {@link DatabaseConfig#PROPERTY_ROW_COUNT_CHECK_EXCLUDE_TABLES} or a test declares.
     */
    public static final String DBUNIT_ROW_COUNT_CHECK_EXCLUDE_TABLES =
            "dbunit.rowCountCheckExcludeTables";

    private final boolean enabled;
    private final ExcludeTableFilter excludeTableFilter;
    private final RowCounter rowCounter;

    /**
     * Resolves the configuration from the three values a {@link DatabaseConfig} carries. The
     * {@link #DBUNIT_ROW_COUNT_CHECK} system property, when present, wins over the
     * {@link DatabaseConfig#FEATURE_ROW_COUNT_CHECK} feature in either direction.
     *
     * @param databaseConfig The database config to read {@link DatabaseConfig#FEATURE_ROW_COUNT_CHECK},
     *            {@link DatabaseConfig#PROPERTY_ROW_COUNT_CHECK_EXCLUDE_TABLES}, and
     *            {@link DatabaseConfig#PROPERTY_ROW_COUNTER} from.
     * @throws IllegalArgumentException If the {@link #DBUNIT_ROW_COUNT_CHECK} system property
     *             holds a value that is neither {@code true} nor {@code false}, nor empty.
     */
    public RowCountCheckConfiguration(final DatabaseConfig databaseConfig)
    {
        final boolean feature = databaseConfig.getFeature(DatabaseConfig.FEATURE_ROW_COUNT_CHECK);
        this.enabled = resolveEnabledOverFeature(feature);
        final String[] configuredPatterns = (String[]) databaseConfig
                .getProperty(DatabaseConfig.PROPERTY_ROW_COUNT_CHECK_EXCLUDE_TABLES);
        final String[] patterns = withSystemPropertyPatterns(configuredPatterns);
        this.excludeTableFilter = new ExcludeTableFilter(patterns);
        final RowCounter configuredRowCounter =
                (RowCounter) databaseConfig.getProperty(DatabaseConfig.PROPERTY_ROW_COUNTER);
        this.rowCounter = rowCounterOrDefault(configuredRowCounter);
    }

    /**
     * Returns what the {@value #DBUNIT_ROW_COUNT_CHECK} system property says, which wins over
     * every connection's configuration, and so is known without a connection.
     *
     * @return {@code true} or {@code false} when the property is set, and {@code null} when it
     *         is not, which leaves the decision to the connection's configuration.
     * @throws IllegalArgumentException If the property is neither true nor false.
     */
    public static Boolean getSystemPropertyEnabled()
    {
        final String systemProperty = System.getProperty(DBUNIT_ROW_COUNT_CHECK);
        if (systemProperty == null)
        {
            return null;
        }
        return isSystemPropertyTrue(systemProperty);
    }

    private static boolean resolveEnabledOverFeature(final boolean featureValue)
    {
        final Boolean systemPropertyEnabled = getSystemPropertyEnabled();
        if (systemPropertyEnabled == null)
        {
            return featureValue;
        }
        return systemPropertyEnabled;
    }

    /**
     * Returns whether the system property turns the check on: {@code true} for {@code true}
     * in any case or no value, {@code false} for {@code false} in any case, the whitespace
     * around either ignored. Any other value would count as {@code false} and turn the check off
     * for the whole run, whatever the test or the {@link DatabaseConfig} says, so it is rejected.
     */
    private static boolean isSystemPropertyTrue(final String systemProperty)
    {
        final String value = systemProperty.trim();
        if (value.isEmpty() || "true".equalsIgnoreCase(value))
        {
            return true;
        }
        if ("false".equalsIgnoreCase(value))
        {
            return false;
        }
        throw new IllegalArgumentException("The " + DBUNIT_ROW_COUNT_CHECK
                + " system property is '" + systemProperty + "', which is neither true nor"
                + " false. Set it to true, or give it no value, to turn the row count check on,"
                + " or to false to turn it off.");
    }

    private static String[] withSystemPropertyPatterns(final String[] ownPatterns)
    {
        final String[] patterns = ownPatterns == null ? new String[0] : ownPatterns;
        final String systemProperty =
                System.getProperty(DBUNIT_ROW_COUNT_CHECK_EXCLUDE_TABLES);
        if (systemProperty == null)
        {
            return patterns;
        }
        final String[] added = CommaSeparatedValues.split(systemProperty);
        final String[] combined = Arrays.copyOf(patterns, patterns.length + added.length);
        System.arraycopy(added, 0, combined, patterns.length, added.length);
        return combined;
    }

    private static RowCounter rowCounterOrDefault(final RowCounter configuredRowCounter)
    {
        if (configuredRowCounter == null)
        {
            return new QueryPerTableRowCounter();
        }
        return configuredRowCounter;
    }

    /**
     * Returns whether the row count check is enabled.
     *
     * @return {@code true} when enabled.
     */
    public boolean isEnabled()
    {
        return enabled;
    }

    /**
     * Returns the filter built from the resolved exclude table patterns.
     *
     * @return The exclude table filter.
     */
    public ExcludeTableFilter getExcludeTableFilter()
    {
        return excludeTableFilter;
    }

    /**
     * Returns the {@link RowCounter} to use.
     *
     * @return The configured row counter.
     */
    public RowCounter getRowCounter()
    {
        return rowCounter;
    }
}
