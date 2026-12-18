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

import java.util.concurrent.atomic.AtomicBoolean;

import org.dbunit.database.DatabaseConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Logs one warning when the row count check is on for a test that it does not run for: a test
 * that the {@code setUp()} and {@code tearDown()} of {@link org.dbunit.DatabaseTestCase} drive,
 * such as a {@link org.dbunit.DBTestCase} subclass, or a test that the JUnit Jupiter
 * {@code DbUnitExtension} runs. Such a test passes whether or not it leaves rows behind, so a
 * build that turns the check on, as with {@code -Ddbunit.rowCountCheck=true}, would otherwise
 * count it as checked. The check is on for a test when the {@link DatabaseConfig} of the
 * connection its tester retrieves resolves it on, as {@link RowCountCheckConfiguration} does.
 *
 * <p>{@link #IN_THE_JVM} warns about the tests of {@code DatabaseTestCase}, and
 * {@link #FOR_DBUNIT_EXTENSION_IN_THE_JVM} about those of {@code DbUnitExtension}, each once for
 * the whole JVM, as the check skips every such test alike, and each names the first test class it
 * is offered. A value of {@code -Ddbunit.rowCountCheck} that
 * the check rejects logs no warning and throws nothing here, so it does not fail a test that the
 * check never runs for.
 *
 * <p>This type is internal to dbUnit; it is public only for use across dbUnit's packages and
 * may change in a minor release.
 *
 * @author Jeff Jensen
 * @since 3.6.0
 */
public class RowCountCheckNotRunWarning
{
    private static final Logger log = LoggerFactory.getLogger(RowCountCheckNotRunWarning.class);

    private static final String DATABASE_TEST_CASE_TESTS = "test that the setUp() and tearDown()"
            + " of DatabaseTestCase drive, such as a DBTestCase subclass";

    private static final String DBUNIT_EXTENSION_TESTS = "test that DbUnitExtension runs";

    /**
     * The warning that {@link org.dbunit.DatabaseTestCase} gives, once for the whole JVM.
     */
    public static final RowCountCheckNotRunWarning IN_THE_JVM = new RowCountCheckNotRunWarning();

    /**
     * The warning that the JUnit Jupiter {@code DbUnitExtension} gives, once for the whole JVM.
     */
    public static final RowCountCheckNotRunWarning FOR_DBUNIT_EXTENSION_IN_THE_JVM =
            forDbUnitExtension();

    private final AtomicBoolean warned = new AtomicBoolean();

    private final String testsNotChecked;

    /**
     * Creates the warning about the tests that the {@code setUp()} and {@code tearDown()} of
     * {@link org.dbunit.DatabaseTestCase} drive.
     */
    public RowCountCheckNotRunWarning()
    {
        this(DATABASE_TEST_CASE_TESTS);
    }

    private RowCountCheckNotRunWarning(final String testsNotChecked)
    {
        this.testsNotChecked = testsNotChecked;
    }

    /**
     * Creates a warning about the tests that the JUnit Jupiter {@code DbUnitExtension} runs.
     *
     * @return A new warning, which has not warned yet.
     */
    public static RowCountCheckNotRunWarning forDbUnitExtension()
    {
        return new RowCountCheckNotRunWarning(DBUNIT_EXTENSION_TESTS);
    }

    /**
     * Warns when {@code config} turns the row count check on, unless this instance has already
     * warned.
     *
     * @param testClass The class of the test that the check does not run for, which the warning
     *            names.
     * @param config The configuration of the connection that the test's tester retrieved.
     */
    public void warnIfEnabled(final Class<?> testClass, final DatabaseConfig config)
    {
        if (warned.get() || !isEnabled(config))
        {
            return;
        }
        if (warned.compareAndSet(false, true))
        {
            log.warn("The row count check is on, but it runs only for tests of a"
                    + " DefaultPrepAndExpectedTestCase, so it does not check {} or any other {}:"
                    + " these pass whether or not they leave rows behind. To check them, run them"
                    + " through a DefaultPrepAndExpectedTestCase. dbUnit logs this warning once"
                    + " in the JVM.", testClass.getName(), testsNotChecked);
        }
    }

    private static boolean isEnabled(final DatabaseConfig config)
    {
        try
        {
            return new RowCountCheckConfiguration(config).isEnabled();
        } catch (final IllegalArgumentException e)
        {
            log.debug("Not warning that the row count check does not run: its configuration"
                    + " is invalid", e);
            return false;
        }
    }
}
