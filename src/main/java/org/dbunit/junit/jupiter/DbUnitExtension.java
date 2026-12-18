/*
 *
 * The DbUnit Database Testing Framework
 * Copyright (C)2002-2025, DbUnit.org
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
package org.dbunit.junit.jupiter;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.function.Consumer;

import org.dbunit.IDatabaseTester;
import org.dbunit.database.IDatabaseConnection;
import org.dbunit.database.connection.AutoCommitOffWarning;
import org.dbunit.database.connection.LeftOpenConnectionWarning;
import org.dbunit.database.connection.TesterConnectionObserver;
import org.dbunit.database.connection.TesterConnectionObserver.TesterCall;
import org.dbunit.database.rowcount.RowCountCheckNotRunWarning;
import org.junit.jupiter.api.extension.AfterTestExecutionCallback;
import org.junit.jupiter.api.extension.BeforeTestExecutionCallback;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * JUnit 5/6 extension for DbUnit that manages the {@link IDatabaseTester} lifecycle
 * around each test method.
 *
 * <p>Calls {@link IDatabaseTester#onSetup()} immediately before the test method
 * (after all {@code @BeforeEach} callbacks) and {@link IDatabaseTester#onTearDown()}
 * immediately after the test method (before any {@code @AfterEach} callbacks).
 *
 * <p>The extension discovers the {@link IDatabaseTester} by scanning the test
 * instance's fields, including inherited fields, for a non-static field assignable
 * to {@link IDatabaseTester}: the nearest declaring class (test class before
 * superclass) wins, but that class must declare exactly one such field—two or
 * more at the same level is rejected as ambiguous. Configure the tester—including
 * its dataset—in a {@code @BeforeEach} method; those run before this extension's
 * setup callback:
 *
 * <pre>{@code
 * @ExtendWith(DbUnitExtension.class)
 * class MyDatabaseTest {
 *     IDatabaseTester databaseTester = new JdbcDatabaseTester("driver", "url", "user", "pass");
 *
 *     @BeforeEach
 *     void loadDataset() throws Exception {
 *         databaseTester.setDataSet(new FlatXmlDataSetBuilder().build(...));
 *     }
 *
 *     @Test
 *     void testSomething() { ... }
 * }
 * }</pre>
 *
 * <p>A test class that registers the extension more than once, such as with
 * {@code @ExtendWith} and with a {@code @RegisterExtension} field, still gets one
 * {@link IDatabaseTester#onSetup()} and one {@link IDatabaseTester#onTearDown()}
 * per test: JUnit calls every registered instance, and the instances share the
 * tester the first one stored for the test.
 *
 * <p>The extension warns about the connections that the tester's {@code onSetup()} and
 * {@code onTearDown()} retrieve, as a {@link TesterConnectionObserver} sees them; the warnings
 * change no result. With the row count check on for such a connection, it logs once in the JVM
 * that the check does not run for the test, see {@link RowCountCheckNotRunWarning}. Under the
 * tester's no-op operation listener, which leaves the connections open, it warns when nothing
 * closes them because the tester creates a new connection on every call, once for a test class,
 * see {@link LeftOpenConnectionWarning}. It warns, once for a test class, when such a connection
 * has autocommit disabled and no Spring transaction holds it, as dbUnit then commits none of the
 * setup's and teardown's writes, see {@link AutoCommitOffWarning}. A tester that does not extend
 * {@link org.dbunit.AbstractDatabaseTester} tells it of no connection, so the extension gives no
 * such warning for it.
 *
 * <p>When a test runs in a transaction that Spring's test context framework manages, as a
 * {@code @Transactional} test does, the extension logs a warning, once for a test class, when the
 * setup or teardown retrieves a connection that the transaction does not hold, as the teardown
 * can then wait for the locks of that transaction. It asks Spring by reflection, so it needs no
 * Spring.
 *
 * <p><strong>Note:</strong> {@code @Nested} test classes are not supported. Field
 * discovery only scans the innermost test instance and its superclasses—not
 * enclosing class instances—since a Java nested class does not extend its
 * enclosing class.
 *
 * @author dbunit
 * @since 3.5.0
 */
public class DbUnitExtension implements BeforeTestExecutionCallback, AfterTestExecutionCallback {
    private static final Logger log = LoggerFactory.getLogger(DbUnitExtension.class);

    private static final ExtensionContext.Namespace NAMESPACE =
            ExtensionContext.Namespace.create(DbUnitExtension.class);

    private static final String TESTER_KEY = "databaseTester";
    private static final String TEARDOWN_STARTED_KEY = "teardownStarted";

    private final RowCountCheckNotRunWarning rowCountCheckNotRunWarning;
    private final SpringTestTransactionWarning springTestTransactionWarning;

    /**
     * Creates the extension, which warns, once in the JVM, when the row count check is on for a
     * test it runs, and, once for a test class, when a test's setup or teardown retrieves a
     * connection that the Spring test-managed transaction it runs in does not hold.
     */
    public DbUnitExtension() {
        this(RowCountCheckNotRunWarning.FOR_DBUNIT_EXTENSION_IN_THE_JVM,
                new SpringTestTransactionWarning());
    }

    /**
     * Creates the extension with the warnings it gives, so that a test of the extension can use
     * warnings that have not warned yet and stand in for Spring.
     *
     * @param rowCountCheckNotRunWarning The warning to give when the row count check is on for a
     *            test it runs.
     * @param springTestTransactionWarning The warning to give when a test's setup or teardown
     *            retrieves a connection that the Spring test-managed transaction it runs in does
     *            not hold.
     */
    DbUnitExtension(final RowCountCheckNotRunWarning rowCountCheckNotRunWarning,
            final SpringTestTransactionWarning springTestTransactionWarning) {
        this.rowCountCheckNotRunWarning = rowCountCheckNotRunWarning;
        this.springTestTransactionWarning = springTestTransactionWarning;
    }

    /**
     * Runs database setup before the test method executes, unless another
     * registered instance of this extension already ran it for this test.
     *
     * @param context The extension context for the test method.
     * @throws Exception If resolving the {@link IDatabaseTester} field or its onSetup() call fails.
     */
    @Override
    public void beforeTestExecution(final ExtensionContext context) throws Exception {
        final IDatabaseTester tester = resolveTester(context);
        final ExtensionContext.Store store = context.getStore(NAMESPACE);
        if (store.get(TESTER_KEY) != null) {
            log.debug("beforeTestExecution: DbUnitExtension is registered more than once"
                    + " for {}; the setup already ran", context.getUniqueId());
            return;
        }

        store.put(TESTER_KEY, tester);
        runWarningAboutConnections(context, tester, tester::onSetup);
    }

    /**
     * Runs database teardown after the test method executes, once per test
     * however many times the test class registers this extension.
     *
     * @param context The extension context for the test method.
     * @throws Exception If the stored {@link IDatabaseTester}'s onTearDown() call fails.
     */
    @Override
    public void afterTestExecution(final ExtensionContext context) throws Exception {
        final ExtensionContext.Store store = context.getStore(NAMESPACE);
        final IDatabaseTester tester = store.get(TESTER_KEY, IDatabaseTester.class);
        if (tester == null || store.get(TEARDOWN_STARTED_KEY) != null) {
            return;
        }

        // Keep the tester in the store: JUnit closes a stored value that can be closed.
        store.put(TEARDOWN_STARTED_KEY, Boolean.TRUE);
        runWarningAboutConnections(context, tester, tester::onTearDown);
    }

    /**
     * Runs a call to the tester, warning about each connection that it retrieves.
     */
    private void runWarningAboutConnections(final ExtensionContext context,
            final IDatabaseTester tester, final TesterCall call) throws Exception {
        final Class<?> testClass = context.getRequiredTestClass();
        final Consumer<IDatabaseConnection> rowCountCheckWarning = connection ->
                rowCountCheckNotRunWarning.warnIfEnabled(testClass, connection.getConfig());
        final LeftOpenConnectionWarning leftOpenConnectionWarning =
                LeftOpenConnectionWarning.forDbUnitExtension(testClass, tester);
        final AutoCommitOffWarning autoCommitOffWarning =
                AutoCommitOffWarning.forDbUnitExtension(testClass, tester);
        final Consumer<IDatabaseConnection> springTestTransactionWarningForTheClass =
                springTestTransactionWarning.forConnectionsOf(testClass);
        final Consumer<IDatabaseConnection> warnings = rowCountCheckWarning
                .andThen(leftOpenConnectionWarning).andThen(autoCommitOffWarning)
                .andThen(springTestTransactionWarningForTheClass);
        TesterConnectionObserver.observe(warnings, call);
    }

    private IDatabaseTester resolveTester(final ExtensionContext context) throws Exception {
        final Object testInstance = context.getTestInstance()
                .orElseThrow(() -> new IllegalStateException(
                        "No test instance available in ExtensionContext."));

        Class<?> clazz = testInstance.getClass();
        while (clazz != null && clazz != Object.class) {
            final Field field = findTesterField(clazz, testInstance);
            if (field != null) {
                field.setAccessible(true);
                final IDatabaseTester tester = (IDatabaseTester) field.get(testInstance);
                if (tester == null) {
                    throw new IllegalStateException("IDatabaseTester field '"
                            + field.getName() + "' in "
                            + testInstance.getClass().getName() + " is null.");
                }
                log.debug("Resolved IDatabaseTester '{}' in {}",
                        field.getName(), testInstance.getClass().getName());
                return tester;
            }
            clazz = clazz.getSuperclass();
        }

        throw new IllegalStateException("No IDatabaseTester field found in "
                + testInstance.getClass().getName()
                + " or its superclasses. Declare a non-static field whose type implements IDatabaseTester"
                + " to use DbUnitExtension.");
    }

    private Field findTesterField(final Class<?> clazz, final Object testInstance) {
        Field match = null;
        for (final Field field : clazz.getDeclaredFields()) {
            if (!Modifier.isStatic(field.getModifiers())
                    && IDatabaseTester.class.isAssignableFrom(field.getType())) {
                if (match != null) {
                    throw new IllegalStateException("Multiple IDatabaseTester fields found in "
                            + clazz.getName() + ": '" + match.getName() + "' and '"
                            + field.getName() + "'. Declare exactly one non-static field"
                            + " whose type implements IDatabaseTester in "
                            + testInstance.getClass().getName() + ".");
                }
                match = field;
            }
        }
        return match;
    }
}
