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
package org.dbunit.junit.jupiter;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;

import org.dbunit.database.IDatabaseConnection;
import org.dbunit.database.connection.SpringTransactionBoundConnections;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Logs a warning, once for a test class in the JVM, when a test that {@link DbUnitExtension} runs
 * is in a transaction that Spring's test context framework manages, as a {@code @Transactional}
 * test under {@code SpringExtension} is. Spring begins that transaction before the extension calls
 * the tester's {@code onSetup()} and ends it after the extension calls {@code onTearDown()}. A
 * tester on a {@code TransactionAwareDataSourceProxy} gets the transaction's connection, so its
 * setup and teardown run in the transaction and roll back with it. A tester with a connection of
 * its own runs them outside the transaction, so its teardown can wait for the locks that the
 * transaction holds on what the test method changed: the test then fails after the database's lock
 * timeout or, on a database without one, as PostgreSQL by default, waits without end. The warning
 * comes when the setup or teardown retrieves a connection that the transaction does not hold, as
 * {@link SpringTransactionBoundConnections} tells, before the operation runs on it, so it is in the
 * log when a test hangs.
 *
 * <p>It asks Spring by reflection, see {@link SpringTestTransactionCheck}, so it needs no Spring
 * on the class path, and without Spring it never warns.
 *
 * <p>This type is internal to dbUnit's bindings and may change in a minor release.
 *
 * @since 3.6.0
 */
class SpringTestTransactionWarning
{
    private static final Logger log = LoggerFactory.getLogger(SpringTestTransactionWarning.class);

    /**
     * The Spring test transaction check of each test class, built from the class's loader on
     * first use, so the reflective lookup of Spring's {@code TestTransaction}, and without Spring
     * its failure and DEBUG record, happen once for a test class and not for every test. Held
     * with the class, so it keeps no class loader alive.
     */
    private static final ClassValue<BooleanSupplier> CHECKS_BY_TEST_CLASS =
            new ClassValue<BooleanSupplier>()
            {
                @Override
                protected BooleanSupplier computeValue(final Class<?> testClass)
                {
                    return new SpringTestTransactionCheck(testClass.getClassLoader());
                }
            };

    /**
     * Whether the warning has been given for each test class, in the JVM, and not for each
     * extension, as a test class that registers the extension in a non-static
     * {@code @RegisterExtension} field gets a new extension for every test. Held with the class,
     * so it keeps no class loader alive.
     */
    private static final ClassValue<AtomicBoolean> WARNED_IN_THE_JVM =
            new ClassValue<AtomicBoolean>()
            {
                @Override
                protected AtomicBoolean computeValue(final Class<?> testClass)
                {
                    return new AtomicBoolean();
                }
            };

    private final Function<Class<?>, BooleanSupplier> checks;
    private final Function<Class<?>, AtomicBoolean> warnedFlags;
    private final Predicate<IDatabaseConnection> transactionBoundConnections;

    /**
     * Creates the warning, which asks Spring through the class loader of each test class and
     * warns once for a test class in the JVM.
     */
    SpringTestTransactionWarning()
    {
        this(CHECKS_BY_TEST_CLASS::get, WARNED_IN_THE_JVM::get,
                SpringTransactionBoundConnections.forDbUnitExtension());
    }

    /**
     * Creates the warning with the check it asks for each test class, the record of the classes
     * it warned about, and the test of the connections that a Spring transaction holds, so that a
     * test can stand in for Spring and start with no class warned about.
     *
     * @param checks Returns the check that tells whether a test of the class is in a Spring
     *            test-managed transaction.
     * @param warnedFlags Returns the flag that records whether the warning has been given for
     *            the class.
     * @param transactionBoundConnections Tells whether the Spring transaction of the calling
     *            thread holds a connection.
     */
    SpringTestTransactionWarning(final Function<Class<?>, BooleanSupplier> checks,
            final Function<Class<?>, AtomicBoolean> warnedFlags,
            final Predicate<IDatabaseConnection> transactionBoundConnections)
    {
        this.checks = checks;
        this.warnedFlags = warnedFlags;
        this.transactionBoundConnections = transactionBoundConnections;
    }

    /**
     * Returns the warning to offer each connection that the tester's {@code onSetup()} or
     * {@code onTearDown()} retrieves for a test of {@code testClass}, before the operation runs
     * on it.
     *
     * @param testClass The class of the test that the extension runs.
     * @return The warning, which {@link #warnIfOutsideTheTransaction(Class, IDatabaseConnection)}
     *         gives.
     */
    Consumer<IDatabaseConnection> forConnectionsOf(final Class<?> testClass)
    {
        return connection -> warnIfOutsideTheTransaction(testClass, connection);
    }

    /**
     * Logs the warning when a Spring test-managed transaction is active on the calling thread
     * and does not hold {@code connection}, unless it was already given for the test class. A
     * connection that the transaction holds, such as one of a
     * {@code TransactionAwareDataSourceProxy} over the transaction manager's data source, runs
     * the setup and teardown in the transaction, which rolls them back with the test.
     *
     * @param testClass The class of the test that the extension runs.
     * @param connection The connection that the tester's {@code onSetup()} or
     *            {@code onTearDown()} retrieved.
     */
    void warnIfOutsideTheTransaction(final Class<?> testClass,
            final IDatabaseConnection connection)
    {
        final boolean inATransaction = checks.apply(testClass).getAsBoolean();
        if (!inATransaction)
        {
            return;
        }

        final boolean isHeldByTheTransaction = transactionBoundConnections.test(connection);
        if (isHeldByTheTransaction)
        {
            return;
        }

        final AtomicBoolean warned = warnedFlags.apply(testClass);
        final boolean firstTimeForTheClass = warned.compareAndSet(false, true);
        if (!firstTimeForTheClass)
        {
            return;
        }

        log.warn("{} runs in a Spring test-managed transaction, as a @Transactional test does,"
                + " but its tester's onSetup() or onTearDown() took a connection that the"
                + " transaction does not hold, so setup and teardown run outside the"
                + " transaction. The teardown can then wait for the locks that the transaction"
                + " holds on what the test method changed, and the transaction ends only after"
                + " the teardown: the test fails at the database's lock timeout, or, on a"
                + " database without one, such as PostgreSQL by default, waits forever. Build"
                + " the tester on a TransactionAwareDataSourceProxy over the transaction"
                + " manager's DataSource, so setup and teardown join the transaction and roll"
                + " back with it, or remove @Transactional. dbUnit logs this warning once for a"
                + " test class. See"
                + " https://dbunit.github.io/dbunit-extension/testcases/DbUnitExtension.html",
                testClass.getName());
    }
}
