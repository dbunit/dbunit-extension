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
package org.dbunit.annotation;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Inherited;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import org.dbunit.DatabaseTesterFactory;
import org.dbunit.DefaultPrepAndExpectedTestCase;
import org.dbunit.VerifyTableDefinition;
import org.dbunit.assertion.FailureHandler;
import org.dbunit.database.DatabaseConfig;
import org.dbunit.util.fileloader.DataFileLoader;
import org.dbunit.util.fileloader.FileExtensionDataFileLoader;

/**
 * Class-level wiring for annotation-driven dbUnit test configuration: which
 * {@link DataFileLoader} loads dataset files, how to obtain a tester via
 * {@link DatabaseTesterFactory} when no field supplies one, which
 * {@link DefaultPrepAndExpectedTestCase} subclass runs the test,
 * {@link DatabaseConfig} properties, and the verify table definitions classes.
 *
 * <p>This annotation takes effect only on a test class that registers
 * {@link org.dbunit.junit.jupiter.DbUnitExtension}, with {@code @DbUnitTest} or
 * {@code @ExtendWith(DbUnitExtension.class)}, or that runs under
 * {@link org.dbunit.spring.DbUnitTestExecutionListener}. A class that registers neither runs its
 * tests as if the annotation were absent, with no prep, verification or teardown, and they pass.
 *
 * <p>For configuration shared across many test classes, compose one custom annotation
 * carrying {@code @DbUnitTest}, this annotation, and the lifecycle annotations, rather than
 * repeating them on every class:
 * <pre>{@code
 * @Retention(RetentionPolicy.RUNTIME)
 * @Target(ElementType.TYPE)
 * @Inherited
 * @DbUnitTest
 * @DbUnitConfig(dataFileLoader = FlatXmlDataFileLoader.class)
 * @DbUnitSetUpOperation(DbUnitOperation.REFRESH)
 * public @interface AppDatabaseTest {}
 * }</pre>
 *
 * <p>Several declarations can be in scope of one test: on its class, its superclasses, the
 * annotations composed into them, and the enclosing classes of a nested test class. They merge
 * attribute by attribute. For each attribute the nearest declaration that sets it wins, so a
 * subclass declaring only {@link #failureHandler()} keeps the {@link #dataFileLoader()} and the
 * {@link #properties()} of its base class. An attribute counts as set when it differs from its
 * default. A nearer declaration therefore overrides an inherited value by naming the one it
 * wants, but cannot clear it. The {@link #prepAndExpectedTestCase()} defaults to
 * {@link DefaultPrepAndExpectedTestCase} itself, so naming that class does not replace a subclass
 * that a farther declaration names; to run the plain test case under such a declaration, name a
 * subclass of it that only passes the constructor arguments on. The nearest declaration that sets
 * {@link #verifyDefinitions()} supplies the whole array, never combined with a farther one's. The
 * {@link #properties()} merge by property name instead: a nearer declaration overrides a property
 * of a farther one by naming it, in its long or its short form, and keeps the others.
 *
 * @author Jeff Jensen
 * @since 3.6.0
 * @see DbUnitProperty
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Documented
@Inherited
public @interface DbUnitConfig
{
    /**
     * The {@link DataFileLoader} implementation used to load every {@link DbUnitPrep} and
     * {@link DbUnitExpected} dataset file, reflectively instantiated with its no-arg
     * constructor.
     *
     * <p>A freshly-constructed {@link #prepAndExpectedTestCase()} always receives this value
     * through its constructor. A {@link DbUnitTestCase} field injecting an already-built test
     * case is used as it was built, with its own loader: naming a non-default loader here next
     * to one fails fast with {@link IllegalStateException}.
     *
     * <p>A loader class that is made to be shared, a
     * {@link org.dbunit.util.fileloader.CachingDataFileLoader} or a subclass of it, such as
     * {@link org.dbunit.util.fileloader.CachingFileExtensionDataFileLoader}, which holds the
     * datasets it loaded, is built once and shared by the tests of its scope: all the tests of
     * the run under JUnit Jupiter, those of one test class under Spring. So each file is loaded
     * once for the scope instead of once per test, a value the constructor computes, such as a
     * replacement of the current time, is computed once for the scope, and the loader must be
     * safe for tests that run in parallel. A loader of any other class, the default included, is
     * built for each test, so a test case that changes the loader it is given, such as by adding
     * replacement objects, changes no other test's.
     *
     * @return The loader class; the interface itself (the default) means "not set", and
     *         {@link FileExtensionDataFileLoader} is used.
     */
    Class<? extends DataFileLoader> dataFileLoader() default DataFileLoader.class;

    /**
     * A {@link DatabaseTesterFactory} implementation to reflectively instantiate (with its
     * no-arg constructor) and ask to create the {@code IDatabaseTester} to use, when neither a
     * {@link DbUnitTestCase} nor a {@link DbUnitTester} field is declared. Naming one next to a
     * {@link DbUnitTestCase} field fails fast with {@link IllegalStateException}, as the injected
     * instance carries its own tester.
     *
     * <p>The factory class is instantiated once per test JVM (the whole run under a single
     * fork), and the one instance is asked for a tester for each test that names it, so the
     * factory must be thread-safe for tests that run in parallel. A factory that must build something once, such as a pooled
     * {@code DataSource}, builds it in its constructor or on first use and keeps it in a field.
     * A constructor that throws leaves no instance behind, so the next test that names the
     * class tries again. dbUnit never closes the factory or the testers it returns.
     *
     * @return The factory class; the interface itself (the default) means "not set", falling
     *         through to the plain field auto-scan.
     */
    Class<? extends DatabaseTesterFactory> databaseTesterFactory() default DatabaseTesterFactory.class;

    /**
     * The {@link DefaultPrepAndExpectedTestCase} subclass to reflectively instantiate to run the
     * test when no {@link DbUnitTestCase} field supplies one already, via a
     * constructor accepting {@code (DataFileLoader, IDatabaseTester)} - the same shape
     * {@link DefaultPrepAndExpectedTestCase} itself has - for example one overriding a
     * hook such as {@code setUpDatabaseConfig()}. Naming one next to a {@link DbUnitTestCase}
     * field, which supplies the test case, fails fast with {@link IllegalStateException}.
     *
     * @return The test case class; defaults to {@link DefaultPrepAndExpectedTestCase}.
     */
    Class<? extends DefaultPrepAndExpectedTestCase> prepAndExpectedTestCase() default DefaultPrepAndExpectedTestCase.class;

    /**
     * Inline {@link DatabaseConfig} property name/value pairs to apply.
     *
     * <p>Applied by the {@link DefaultPrepAndExpectedTestCase} that runs the test to its
     * connection, the one it sets up, verifies and cleans up on. A connection the test method
     * retrieves from the tester itself does not get them. A {@link DbUnitTestCase} field
     * injecting an already-built test case is used as it was built, so declaring these next to
     * one fails fast with {@link IllegalStateException}: set them where it is built, with
     * {@link DefaultPrepAndExpectedTestCase#setDatabaseConfigProperties(java.util.Properties)}.
     *
     * <p><strong>A {@link DefaultPrepAndExpectedTestCase} subclass
     * that overrides {@code setUpDatabaseConfig(DatabaseConfig)} must call
     * {@code super.setUpDatabaseConfig(config)}</strong> - the pre-3.6.0 way to configure a
     * {@link DatabaseConfig} - or these values are silently dropped: they are applied through
     * that same {@code setUpDatabaseConfig()} hook. The extension logs a warning when it sees
     * such an override together with {@code properties()}, since it cannot tell from
     * reflection alone whether the {@code super} call is present.
     *
     * <p>The values last for the test: when it ends, each is put back to the value it replaced,
     * so a connection that outlives the test - a fixed connection, one cached by a
     * {@code CachingConnectionProvider}, or one the tester's listener leaves open - carries
     * none of them into whatever uses it next.
     *
     * <p>Declarations in scope merge by property name: a nearer declaration overrides a property
     * of a farther one by naming it, in its long or its short form, and the other properties of
     * the farther one still apply. A declaration that names one property twice fails the test.
     *
     * @return The properties; empty (the default) applies none.
     */
    DbUnitProperty[] properties() default {};

    /**
     * One or more verify table definitions classes to read shared {@link VerifyTableDefinition}
     * constants from: plain classes exposing {@code public static final VerifyTableDefinition}
     * fields. Their definitions supply the rules of the tables a test verifies, which are the
     * tables of its expected dataset: a table they do not define is verified with default rules,
     * and a table they define that the expected dataset lacks is not verified. See
     * {@link DbUnitExpected} for the forms. dbUnit warns of a static field of that type that is
     * not public and final, which it leaves out, and of a verify table definitions class with no
     * such field at all.
     *
     * <p>A verify table definitions class is read once and shared by every test naming it in the
     * test JVM (the whole run under a single fork), its {@link VerifyTableDefinition} objects
     * included. A test must never change them, through
     * their setters such as {@code setSortOnFilteredColumnsOnly()} or
     * {@code setVerifyTableDefinitionVerifier()} included, and a
     * {@link org.dbunit.assertion.comparer.value.ValueComparer} or verifier inside one must be
     * stateless; otherwise the result of a later test depends on the order the tests ran in.
     *
     * @return The verify table definitions classes; empty (the default) means "not set".
     */
    Class<?>[] verifyDefinitions() default {};

    /**
     * A classpath directory prefix applied to every {@link DbUnitPrep} and
     * {@link DbUnitExpected} path that does not start with {@code /}, ahead of the default of
     * the package of the class declaring the annotation.
     *
     * @return The base directory; empty (the default) means "not set".
     */
    String dataSetBaseDir() default "";

    /**
     * The {@link FailureHandler} to hand verification failures to, in place of dbUnit's own
     * default.
     *
     * <p>Applied by the {@link DefaultPrepAndExpectedTestCase} dbUnit constructs. A
     * {@link DbUnitTestCase} field injecting an already-built test case is used as it was
     * built, so declaring this next to one fails fast with {@link IllegalStateException},
     * naming the implementation and this attribute: set the handler where the instance is
     * built.
     *
     * <p>The handler brings its own row information: dbUnit does not give it the
     * {@code additionalColumnInfo} that it gives its own default handler, so a failure of a
     * handler created here does not name the key columns of the row.
     *
     * <p>A handler that does not throw on a value that differs, such as
     * {@link org.dbunit.assertion.DiffCollectingFailureHandler}, does not make the verification
     * pass silently: after the test method has returned and the verification and the teardown
     * have run, dbUnit fails the test with the collected differences, all of them in one
     * message. With the default failure factory the failure is a
     * {@link org.dbunit.assertion.DbComparisonFailure} for one difference and for several. A
     * difference in the number of rows still fails at once.
     *
     * @return The failure handler class, reflectively instantiated with its no-arg
     *         constructor; the interface itself (the default) means "not set".
     */
    Class<? extends FailureHandler> failureHandler() default FailureHandler.class;
}
