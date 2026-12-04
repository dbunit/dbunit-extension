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
package org.dbunit.annotation.runtime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.ref.WeakReference;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

import org.dbunit.VerifyTableDefinition;
import org.dbunit.assertion.comparer.value.ValueComparers;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

class VerifyTableDefinitionClassesTest
{
    @Test
    void testRead_constantsOnlyClass_indexesEveryPublicStaticFinalDefinitionByTableName()
    {
        final VerifyTableDefinitionClasses definitionClasses =
                new VerifyTableDefinitionClasses(ConstantsOnlyDefinitionsClass.class);

        assertThat(definitionClasses.select())
                .as("Every public static final constant must be indexed.")
                .containsExactlyInAnyOrder(ConstantsOnlyDefinitionsClass.ACCOUNT,
                        ConstantsOnlyDefinitionsClass.CUSTOMER);
    }

    @Test
    void testForClasses_calledTwiceWithSameClasses_returnsTheSameCachedInstance()
    {
        final VerifyTableDefinitionClasses first =
                VerifyTableDefinitionClasses.forClasses(ConstantsOnlyDefinitionsClass.class);
        final VerifyTableDefinitionClasses second =
                VerifyTableDefinitionClasses.forClasses(ConstantsOnlyDefinitionsClass.class);

        assertThat(second)
                .as("The same combination of classes must return the cached instance, not"
                        + " re-reflect it every call.")
                .isSameAs(first);
    }

    @Test
    void testForClasses_differentClassCombination_returnsADifferentInstance()
    {
        final VerifyTableDefinitionClasses constantsOnly =
                VerifyTableDefinitionClasses.forClasses(ConstantsOnlyDefinitionsClass.class);
        final VerifyTableDefinitionClasses outOfOrder =
                VerifyTableDefinitionClasses.forClasses(OutOfOrderDefinitionsClass.class);

        assertThat(outOfOrder)
                .as("A different combination of classes must not hit another"
                        + " combination's cache entry.")
                .isNotSameAs(constantsOnly);
    }

    @Test
    void testForClasses_sameClassesDifferentOrder_treatedAsADifferentCombination()
    {
        final VerifyTableDefinitionClasses abOrder =
                VerifyTableDefinitionClasses.forClasses(DefinitionsClassA.class,
                        DefinitionsClassB.class);
        final VerifyTableDefinitionClasses baOrder =
                VerifyTableDefinitionClasses.forClasses(DefinitionsClassB.class,
                        DefinitionsClassA.class);

        assertThat(baOrder)
                .as("forClasses() caches by the exact ordered combination; the same classes in"
                        + " a different order must not hit the other order's cache entry.")
                .isNotSameAs(abOrder);
        assertThat(baOrder.select())
                .as("Regardless of which order got cached first, each ordering must still"
                        + " resolve its own correct, complete definitions rather than reusing"
                        + " whatever the other order's cache entry happened to contain.")
                .containsExactlyInAnyOrder(DefinitionsClassA.ACCOUNT, DefinitionsClassB.CUSTOMER);
    }

    @Test
    void testRead_constantsDeclaredOutOfAlphabeticalOrder_returnsThemSortedByFieldName()
    {
        final VerifyTableDefinitionClasses definitionClasses =
                new VerifyTableDefinitionClasses(OutOfOrderDefinitionsClass.class);

        assertThat(definitionClasses.select())
                .as("Class#getFields() does not guarantee declaration order, so constants"
                        + " must be sorted by field name for a deterministic definition order"
                        + " across JVMs.")
                .extracting(VerifyTableDefinition::getTableName)
                .containsExactly("APPLE", "MANGO", "ZEBRA");
    }

    @Test
    void testRead_nonPublicOrNonStaticFieldsOrWrongType_areIgnored()
    {
        final VerifyTableDefinitionClasses definitionClasses =
                new VerifyTableDefinitionClasses(MixedAccessDefinitionsClass.class);

        assertThat(definitionClasses.select())
                .as("Only the public static final VerifyTableDefinition-typed constant must be"
                        + " indexed; a public static final field of any other type must be"
                        + " ignored the same as a non-public or non-static one.")
                .containsExactly(MixedAccessDefinitionsClass.ACCOUNT);
    }

    @Test
    void testRead_nonFinalPublicStaticDefinition_warnsNamingTheField()
    {
        final List<ILoggingEvent> warnings = warningsLoggedBy(
                () -> new VerifyTableDefinitionClasses(NonFinalConstantDefinitionsClass.class));

        assertThat(warnings)
                .as("A static VerifyTableDefinition field that is not public static final is left"
                        + " out of the definitions, so it gets one warning.")
                .hasSize(1);
        assertThat(warnings.get(0).getFormattedMessage())
                .as("The warning names the field, the verify table definitions class and what"
                        + " the field must be.")
                .contains("'CUSTOMER'").contains(NonFinalConstantDefinitionsClass.class.getName())
                .contains("public static final");
    }

    @Test
    void testRead_staticDefinitionsNotPublicOrNotFinal_warnsForEachFieldAndForNoOther()
    {
        final List<ILoggingEvent> warnings = warningsLoggedBy(
                () -> new VerifyTableDefinitionClasses(MixedAccessDefinitionsClass.class));

        assertThat(warnings).extracting(ILoggingEvent::getFormattedMessage)
                .as("The package-private and the non-final static fields each get a warning; the"
                        + " instance field and the field of another type are no definitions, so"
                        + " they get none.")
                .hasSize(2)
                .anyMatch(message -> message.contains("'PACKAGE_PRIVATE'"))
                .anyMatch(message -> message.contains("'publicStaticNonFinal'"));
    }

    @Test
    void testRead_definitionsClassWithoutDefinitions_warns()
    {
        final List<ILoggingEvent> warnings = warningsLoggedBy(
                () -> new VerifyTableDefinitionClasses(SubDefinitionsClassDeclaringNothing.class));

        assertThat(warnings)
                .as("A verify table definitions class with no definition of its own is probably"
                        + " a mistake, such as"
                        + " a field that is not public static final, so it gets a warning.")
                .hasSize(1);
        assertThat(warnings.get(0).getFormattedMessage())
                .contains(SubDefinitionsClassDeclaringNothing.class.getName())
                .contains("declares no public static final VerifyTableDefinition field");
    }

    @Test
    void testRead_publicStaticFinalDefinitions_logsNoWarning()
    {
        final List<ILoggingEvent> warnings = warningsLoggedBy(
                () -> new VerifyTableDefinitionClasses(ConstantsOnlyDefinitionsClass.class));

        assertThat(warnings)
                .as("A verify table definitions class whose definitions are all public static"
                        + " final is fine.")
                .isEmpty();
    }

    @Test
    void testForClasses_calledTwiceForADefinitionsClassWithALeftOutField_warnsOnce()
    {
        final List<ILoggingEvent> warnings = warningsLoggedBy(() ->
        {
            VerifyTableDefinitionClasses.forClasses(CachedNonFinalConstantDefinitionsClass.class);
            VerifyTableDefinitionClasses.forClasses(CachedNonFinalConstantDefinitionsClass.class);
        });

        assertThat(warnings)
                .as("A verify table definitions class is read once for the run, so a suite that"
                        + " names it from many test"
                        + " methods gets its warning once.")
                .hasSize(1);
    }

    @Test
    void testRead_definitionsClassExtendsAnotherDeclaringConstants_inheritedConstantsAreNotIncluded()
    {
        final VerifyTableDefinitionClasses definitionClasses =
                new VerifyTableDefinitionClasses(SubDefinitionsClassDeclaringNothing.class);

        assertThat(definitionClasses.select())
                .as("Only the constants a verify table definitions class declares itself are its"
                        + " definitions; an"
                        + " inherited public static final VerifyTableDefinition constant from"
                        + " an unrelated superclass must not be silently pulled in too.")
                .isEmpty();
    }

    @Test
    void testRead_declaringClassNotPublicAndInAnotherPackage_stillReadsThePublicStaticFinalField()
            throws Exception
    {
        // package-private and in another package, so - unlike a nested fixture in this
        // package - genuinely requires setAccessible(true) to read; looked up by name
        // since a package-private type in another package cannot be named directly here.
        final Class<?> crossPackageDefinitionsClass =
                Class.forName("org.dbunit.annotation.CrossPackageVerifyTableDefinitionsClass");

        final VerifyTableDefinitionClasses definitionClasses =
                new VerifyTableDefinitionClasses(crossPackageDefinitionsClass);

        assertThat(definitionClasses.select())
                .as("A public static final field must be readable even when its declaring"
                        + " class is package-private and in a different package - the field,"
                        + " not the class, is what getFields() and the contract of this class"
                        + " require to be public.")
                .extracting(VerifyTableDefinition::getTableName)
                .containsExactly("ACCOUNT");
    }

    @Test
    void testRead_nullValuedConstant_throwsIllegalStateException()
    {
        assertThatThrownBy(
                () -> new VerifyTableDefinitionClasses(NullConstantDefinitionsClass.class))
                .as("A null-valued VerifyTableDefinition constant must be rejected with a clear"
                        + " message, not a raw NullPointerException.")
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(NullConstantDefinitionsClass.class.getName());
    }

    @Test
    void testRead_definitionCarryingColumnValueComparers_preservesThemUnchanged()
    {
        final VerifyTableDefinitionClasses definitionClasses =
                new VerifyTableDefinitionClasses(ComparerDefinitionsClass.class);

        final VerifyTableDefinition[] selected = definitionClasses.select("WITH_COMPARER");

        assertThat(selected).as("The constant must be returned unchanged.")
                .containsExactly(ComparerDefinitionsClass.WITH_COMPARER);
        assertThat(selected[0].getColumnValueComparers())
                .as("Column value comparers must be preserved.")
                .isSameAs(ComparerDefinitionsClass.WITH_COMPARER.getColumnValueComparers());
    }

    @Test
    void testRead_severalDefinitionsClasses_mergesDefinitionsFromAll()
    {
        final VerifyTableDefinitionClasses definitionClasses =
                new VerifyTableDefinitionClasses(DefinitionsClassA.class, DefinitionsClassB.class);

        assertThat(definitionClasses.select())
                .as("Definitions from every verify table definitions class must be merged.")
                .containsExactlyInAnyOrder(DefinitionsClassA.ACCOUNT, DefinitionsClassB.CUSTOMER);
    }

    @Test
    void testRead_sameTableNameInTwoDefinitionsClasses_throwsNamingBothDefinitionsClasses()
    {
        assertThatThrownBy(
                () -> new VerifyTableDefinitionClasses(DefinitionsClassA.class,
                        DefinitionsClassADuplicate.class))
                        .as("The same table name in two verify table definitions classes must be"
                                + " rejected, naming both classes.")
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessageContaining(DefinitionsClassA.class.getName())
                        .hasMessageContaining(DefinitionsClassADuplicate.class.getName())
                        .hasMessageContaining("ACCOUNT");
    }

    @Test
    void testRead_sameTableNameTwiceInOneDefinitionsClass_throwsMessageNamingThatDefinitionsClassOnce()
    {
        assertThatThrownBy(
                () -> new VerifyTableDefinitionClasses(SameClassDuplicateDefinitionsClass.class))
                .as("Two fields naming the same table within one verify table definitions class"
                        + " must be"
                        + " rejected with a message naming that one class once, not the"
                        + " confusing 'defined in both X and X'.")
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("defined more than once in")
                .hasMessageContaining(SameClassDuplicateDefinitionsClass.class.getName())
                .hasMessageContaining("ACCOUNT");
    }

    @Test
    void testRead_sameTableNameInDifferentCaseInTwoDefinitionsClasses_throwsNamingBothDefinitionsClasses()
    {
        assertThatThrownBy(() -> new VerifyTableDefinitionClasses(DefinitionsClassA.class,
                DefinitionsClassLowerCaseAccount.class))
                        .as("dbUnit compares table names ignoring case unless told otherwise, so"
                                + " 'ACCOUNT' and 'account' are the same table, which must be"
                                + " rejected rather than resolved by declaration order.")
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessageContaining(DefinitionsClassA.class.getName())
                        .hasMessageContaining(DefinitionsClassLowerCaseAccount.class.getName())
                        .hasMessageContaining("account");
    }

    @Test
    void testRead_sameTableNameInDifferentCaseTwiceInOneDefinitionsClass_throwsMessageNamingThatDefinitionsClassOnce()
    {
        assertThatThrownBy(
                () -> new VerifyTableDefinitionClasses(
                        DifferentCaseDuplicateDefinitionsClass.class))
                        .as("Two fields naming the same table in different case within one"
                                + " verify table definitions class must be rejected.")
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessageContaining("defined more than once in")
                        .hasMessageContaining(
                                DifferentCaseDuplicateDefinitionsClass.class.getName());
    }

    @Test
    void testSelect_nameInDifferentCaseThanTheDefinition_returnsTheDefinition()
    {
        final VerifyTableDefinitionClasses definitionClasses =
                new VerifyTableDefinitionClasses(DefinitionsClassA.class, DefinitionsClassB.class);

        assertThat(definitionClasses.select("account", "Customer"))
                .as("A table is selected by its name ignoring case, as dbUnit finds a table in a"
                        + " dataset, and the definition of its class is returned.")
                .containsExactly(DefinitionsClassA.ACCOUNT, DefinitionsClassB.CUSTOMER);
    }

    @Test
    void testSelect_nameAbsentFromDefinitionsClass_returnsADefaultDefinitionForIt()
    {
        final VerifyTableDefinitionClasses definitionClasses = new VerifyTableDefinitionClasses(
                ConstantsOnlyDefinitionsClass.class);

        final VerifyTableDefinition[] selected = definitionClasses.select("NOT_DEFINED");

        assertThat(selected).as("A table the classes do not define is verified with default"
                + " rules, as without them.").hasSize(1);
        assertThat(selected[0].getTableName()).isEqualTo("NOT_DEFINED");
        assertThat(selected[0].getColumnExclusionFilters())
                .as("A default definition excludes nothing.").isNull();
    }

    @Test
    void testSelect_namedTablesPresentInDefinitionsClass_returnsThoseDefinitions()
    {
        final VerifyTableDefinitionClasses definitionClasses =
                new VerifyTableDefinitionClasses(DefinitionsClassA.class, DefinitionsClassB.class);

        assertThat(definitionClasses.select("CUSTOMER"))
                .as("Only the named table's definition must be returned.")
                .containsExactly(DefinitionsClassB.CUSTOMER);
    }

    @Test
    void testSelect_noNamesGiven_returnsEveryDefinitionInDefinitionsClass()
    {
        final VerifyTableDefinitionClasses definitionClasses =
                new VerifyTableDefinitionClasses(DefinitionsClassA.class, DefinitionsClassB.class);

        assertThat(definitionClasses.select())
                .as("No names given must return every definition of the classes.")
                .containsExactlyInAnyOrder(DefinitionsClassA.ACCOUNT, DefinitionsClassB.CUSTOMER);
    }

    @Test
    void testForClasses_definitionsClassFromAnotherClassLoader_doesNotKeepThatLoaderAlive()
            throws Exception
    {
        IsolatedClassLoader loader =
                new IsolatedClassLoader(IsolatedConstantsDefinitionsClass.class);
        final WeakReference<ClassLoader> loaderRef = new WeakReference<>(loader);
        Class<?> isolated = loader.loadClass(IsolatedConstantsDefinitionsClass.class.getName());

        VerifyTableDefinitionClasses.forClasses(isolated);
        loader = null;
        isolated = null;

        assertThat(CollectionProbe.isCollected(loaderRef))
                .as("Caching the definitions must not pin the class loader that defined their"
                        + " class, as"
                        + " a JVM-lifetime cache keyed by the class would.")
                .isTrue();
    }

    @Test
    void testForClasses_sameCombinationAskedForFromAnotherThread_returnsTheSameInstance()
            throws Exception
    {
        final VerifyTableDefinitionClasses[] seen = new VerifyTableDefinitionClasses[2];
        final Thread other = new Thread(() ->
        {
            seen[1] = VerifyTableDefinitionClasses.forClasses(ConstantsOnlyDefinitionsClass.class);
        });

        seen[0] = VerifyTableDefinitionClasses.forClasses(ConstantsOnlyDefinitionsClass.class);
        other.start();
        other.join();

        assertThat(seen[1])
                .as("A combination already read is reused by every thread, as before.")
                .isSameAs(seen[0]);
    }

    /**
     * Returns the warnings {@link VerifyTableDefinitionClasses} logs while {@code action} runs.
     */
    private static List<ILoggingEvent> warningsLoggedBy(final Runnable action)
    {
        final Logger definitionClassesLogger =
                (Logger) LoggerFactory.getLogger(VerifyTableDefinitionClasses.class);
        final ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        definitionClassesLogger.addAppender(appender);
        try
        {
            action.run();
        } finally
        {
            definitionClassesLogger.detachAppender(appender);
        }
        return appender.list.stream().filter(event -> event.getLevel() == Level.WARN)
                .collect(Collectors.toList());
    }

    /** Public, so a class loader other than the test's can read its constants. */
    public static class IsolatedConstantsDefinitionsClass
    {
        public static final VerifyTableDefinition ACCOUNT =
                new VerifyTableDefinition("ACCOUNT", (String[]) null);
    }

    static class ConstantsOnlyDefinitionsClass
    {
        public static final VerifyTableDefinition ACCOUNT =
                new VerifyTableDefinition("ACCOUNT", (String[]) null);
        public static final VerifyTableDefinition CUSTOMER =
                new VerifyTableDefinition("CUSTOMER", (String[]) null);
    }

    static class OutOfOrderDefinitionsClass
    {
        public static final VerifyTableDefinition ZEBRA =
                new VerifyTableDefinition("ZEBRA", (String[]) null);
        public static final VerifyTableDefinition APPLE =
                new VerifyTableDefinition("APPLE", (String[]) null);
        public static final VerifyTableDefinition MANGO =
                new VerifyTableDefinition("MANGO", (String[]) null);
    }

    static class MixedAccessDefinitionsClass
    {
        public static final VerifyTableDefinition ACCOUNT =
                new VerifyTableDefinition("ACCOUNT", (String[]) null);
        @SuppressWarnings("unused")
        static final VerifyTableDefinition PACKAGE_PRIVATE =
                new VerifyTableDefinition("PACKAGE_PRIVATE", (String[]) null);
        @SuppressWarnings("unused")
        public final VerifyTableDefinition nonStatic =
                new VerifyTableDefinition("NON_STATIC", (String[]) null);
        @SuppressWarnings("unused")
        public static VerifyTableDefinition publicStaticNonFinal =
                new VerifyTableDefinition("PUBLIC_STATIC_NON_FINAL", (String[]) null);
        @SuppressWarnings("unused")
        public static final String WRONG_TYPE = "not a VerifyTableDefinition";
    }

    static class NullConstantDefinitionsClass
    {
        public static final VerifyTableDefinition ACCOUNT = null;
    }

    static class ComparerDefinitionsClass
    {
        public static final VerifyTableDefinition WITH_COMPARER = new VerifyTableDefinition(
                "WITH_COMPARER", ValueComparers.isActualEqualToExpected,
                Collections.singletonMap("COL", ValueComparers.isActualGreaterThanExpected));
    }

    static class DefinitionsClassA
    {
        public static final VerifyTableDefinition ACCOUNT =
                new VerifyTableDefinition("ACCOUNT", (String[]) null);
    }

    static class DefinitionsClassADuplicate
    {
        public static final VerifyTableDefinition ACCOUNT =
                new VerifyTableDefinition("ACCOUNT", (String[]) null);
    }

    static class DefinitionsClassB
    {
        public static final VerifyTableDefinition CUSTOMER =
                new VerifyTableDefinition("CUSTOMER", (String[]) null);
    }

    static class DefinitionsClassLowerCaseAccount
    {
        public static final VerifyTableDefinition ACCOUNT =
                new VerifyTableDefinition("account", (String[]) null);
    }

    static class DifferentCaseDuplicateDefinitionsClass
    {
        public static final VerifyTableDefinition ACCOUNT_1 =
                new VerifyTableDefinition("ACCOUNT", (String[]) null);
        public static final VerifyTableDefinition ACCOUNT_2 =
                new VerifyTableDefinition("account", (String[]) null);
    }

    static class SameClassDuplicateDefinitionsClass
    {
        public static final VerifyTableDefinition ACCOUNT_1 =
                new VerifyTableDefinition("ACCOUNT", (String[]) null);
        public static final VerifyTableDefinition ACCOUNT_2 =
                new VerifyTableDefinition("ACCOUNT", (String[]) null);
    }

    static class BaseDefinitionsClassWithConstant
    {
        @SuppressWarnings("unused")
        public static final VerifyTableDefinition INHERITED =
                new VerifyTableDefinition("INHERITED", (String[]) null);
    }

    static class SubDefinitionsClassDeclaringNothing extends BaseDefinitionsClassWithConstant
    {
    }

    static class NonFinalConstantDefinitionsClass
    {
        public static final VerifyTableDefinition ACCOUNT =
                new VerifyTableDefinition("ACCOUNT", (String[]) null);
        @SuppressWarnings("unused")
        public static VerifyTableDefinition CUSTOMER =
                new VerifyTableDefinition("CUSTOMER", (String[]) null);
    }

    static class CachedNonFinalConstantDefinitionsClass
    {
        public static final VerifyTableDefinition ACCOUNT =
                new VerifyTableDefinition("ACCOUNT", (String[]) null);
        @SuppressWarnings("unused")
        public static VerifyTableDefinition CUSTOMER =
                new VerifyTableDefinition("CUSTOMER", (String[]) null);
    }
}
