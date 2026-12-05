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
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.lang.ref.WeakReference;
import java.util.Optional;

import org.dbunit.VerifyTableDefinition;
import org.dbunit.annotation.DbUnitColumnComparer;
import org.dbunit.annotation.DbUnitExpected;
import org.dbunit.annotation.DbUnitVerifyTable;
import org.dbunit.assertion.comparer.value.IsActualGreaterThanOrEqualToExpectedValueComparer;
import org.dbunit.assertion.comparer.value.IsActualWithinToleranceOfExpectedTimestampValueComparer;
import org.dbunit.assertion.comparer.value.NeverFailsValueComparer;
import org.dbunit.assertion.comparer.value.ValueComparer;
import org.dbunit.assertion.comparer.value.ValueComparerTemplateBase;
import org.dbunit.dataset.DataSetException;
import org.dbunit.dataset.IDataSet;
import org.dbunit.dataset.datatype.DataType;
import org.dbunit.util.fileloader.DataFileLoader;
import org.junit.jupiter.api.Test;

class VerifyTableDefinitionResolverTest
{
    private final VerifyTableDefinitionResolver resolver = new VerifyTableDefinitionResolver();

    @Test
    void testResolveDeclared_verifyTablesNamesOnly_buildsOneDefaultDefinitionPerName()
    {
        final DbUnitExpected expected =
                WithVerifyTables.class.getAnnotation(DbUnitExpected.class);

        final VerifyTableDefinition[] definitions =
                resolveDeclared(expected, new String[] {"expected.xml"}).get();

        assertThat(definitions).extracting(VerifyTableDefinition::getTableName)
                .containsExactly("ACCOUNT", "LEDGER");
    }

    @Test
    void testResolveDeclared_duplicateVerifyTablesName_throws()
    {
        final DbUnitExpected expected =
                WithDuplicateVerifyTables.class.getAnnotation(DbUnitExpected.class);

        assertThatThrownBy(() -> resolveDeclared(expected,
                new String[] {"expected.xml"}))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("more than one")
                .hasMessageContaining("ACCOUNT");
    }

    @Test
    void testResolveDeclared_verifyTablesDifferingOnlyInCase_throws()
    {
        final DbUnitExpected expected =
                WithDifferentCaseDuplicateVerifyTables.class.getAnnotation(DbUnitExpected.class);

        assertThatThrownBy(() -> resolveDeclared(expected,
                new String[] {"expected.xml"}))
                        .as("'ACCOUNT' and 'account' name the same table, as dbUnit compares"
                                + " table names ignoring case unless told otherwise.")
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessageContaining("more than one")
                        .hasMessageContaining("account");
    }

    @Test
    void testResolveDeclared_inlineVerifyEntriesDifferingOnlyInCase_throws()
    {
        final DbUnitExpected expected =
                WithDifferentCaseInlineVerify.class.getAnnotation(DbUnitExpected.class);

        assertThatThrownBy(() -> resolveDeclared(expected,
                new String[] {"expected.xml"}))
                        .as("Two @DbUnitVerifyTable entries naming one table in different case"
                                + " verify it twice.")
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessageContaining("more than one")
                        .hasMessageContaining("account");
    }

    @Test
    void testResolveDeclared_noVerifySpecWithExpectedDataset_declaresNothingSoTablesAreDerivedLater()
    {
        final DbUnitExpected expected = DatasetOnly.class.getAnnotation(DbUnitExpected.class);

        assertThat(resolveDeclared(expected, new String[] {"expected.xml"}))
                .as("With no verify spec, nothing is declared and no loader is touched yet:"
                        + " the tables are derived later, with the loader that will compare"
                        + " them.")
                .isEmpty();
    }

    @Test
    void testDeriveFromExpectedDatasets_datasetWithTables_buildsOneDefinitionPerTable()
            throws Exception
    {
        final DataFileLoader loader = mock(DataFileLoader.class);
        final IDataSet dataSet = mock(IDataSet.class);
        when(dataSet.getTableNames()).thenReturn(new String[] {"ACCOUNT", "LEDGER"});
        when(loader.load("expected.xml")).thenReturn(dataSet);

        final VerifyTableDefinition[] definitions =
                resolver.deriveFromExpectedDatasets(loader, new String[] {"expected.xml"},
                        new VerifyTableDefinition[0]);

        assertThat(definitions).extracting(VerifyTableDefinition::getTableName)
                .containsExactly("ACCOUNT", "LEDGER");
    }

    @Test
    void testDeriveFromExpectedDatasets_definitionsClassDefinesSomeTables_usesItsDefinitionsAndDefaultsForTheRest()
            throws Exception
    {
        final DataFileLoader loader = loaderOfTables("ACCOUNT", "LEDGER");
        final VerifyTableDefinition ledgerRules = new VerifyTableDefinition("LEDGER",
                new String[] {"UPDATED_AT"});

        final VerifyTableDefinition[] definitions = resolver.deriveFromExpectedDatasets(loader,
                new String[] {"expected.xml"}, new VerifyTableDefinition[] {ledgerRules});

        assertThat(definitions).extracting(VerifyTableDefinition::getTableName)
                .containsExactly("ACCOUNT", "LEDGER");
        assertThat(definitions[1])
                .as("A table the verify table definitions class defines is verified with its"
                        + " own definition.")
                .isSameAs(ledgerRules);
        assertThat(definitions[0].getColumnExclusionFilters())
                .as("A table it does not define is verified with the default rules.").isNull();
    }

    @Test
    void testDeriveFromExpectedDatasets_definitionsClassDefinesATableTheDatasetLacks_doesNotVerifyIt()
            throws Exception
    {
        final DataFileLoader loader = loaderOfTables("ACCOUNT");
        final VerifyTableDefinition audit = new VerifyTableDefinition("AUDIT", (String[]) null);

        final VerifyTableDefinition[] definitions = resolver.deriveFromExpectedDatasets(loader,
                new String[] {"expected.xml"}, new VerifyTableDefinition[] {audit});

        assertThat(definitions).extracting(VerifyTableDefinition::getTableName)
                .as("The expected dataset decides which tables are verified, the verify table"
                        + " definitions class only"
                        + " supplies rules.")
                .containsExactly("ACCOUNT");
    }

    @Test
    void testDeriveFromExpectedDatasets_definitionsClassSpellsTheTableNameInAnotherCase_usesItsDefinition()
            throws Exception
    {
        final DataFileLoader loader = loaderOfTables("account");
        final VerifyTableDefinition upperCase =
                new VerifyTableDefinition("ACCOUNT", (String[]) null);

        final VerifyTableDefinition[] definitions = resolver.deriveFromExpectedDatasets(loader,
                new String[] {"expected.xml"}, new VerifyTableDefinition[] {upperCase});

        assertThat(definitions).as("Tables are matched ignoring case, as dbUnit finds a table in"
                + " a dataset.").containsExactly(upperCase);
    }

    @Test
    void testDeriveFromExpectedDatasets_tableEnumerationFails_throwsNamingThePath()
            throws Exception
    {
        final DataFileLoader loader = mock(DataFileLoader.class);
        final IDataSet dataSet = mock(IDataSet.class);
        when(dataSet.getTableNames()).thenThrow(new DataSetException("corrupt"));
        when(loader.load("expected.xml")).thenReturn(dataSet);

        assertThatThrownBy(() -> resolver.deriveFromExpectedDatasets(loader,
                new String[] {"expected.xml"}, new VerifyTableDefinition[0]))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("expected.xml")
                .hasCauseInstanceOf(DataSetException.class);
    }

    @Test
    void testResolveDeclared_verifyTablesNamedInDifferentCaseThanTheDefinitionsClass_selectsItsDefinition()
    {
        final DbUnitExpected expected =
                WithLowerCaseTable.class.getAnnotation(DbUnitExpected.class);

        final VerifyTableDefinition[] definitions = resolver.resolveDeclared(
                new Class<?>[] {UpperCaseAccountDefinitionsClass.class}, expected,
                new String[] {"expected.xml"}).get();

        assertThat(definitions)
                .as("verifyTables selects from the verify table definitions class ignoring case,"
                        + " the way dbUnit finds a"
                        + " table in a dataset.")
                .containsExactly(UpperCaseAccountDefinitionsClass.ACCOUNT);
    }

    @Test
    void testResolveDeclared_verifyTablesNamesATableTheDefinitionsClassLacks_getsADefaultDefinition()
    {
        final DbUnitExpected expected =
                WithVerifyTables.class.getAnnotation(DbUnitExpected.class);

        final VerifyTableDefinition[] definitions = resolver.resolveDeclared(
                new Class<?>[] {UpperCaseAccountDefinitionsClass.class}, expected,
                new String[] {"expected.xml"}).get();

        assertThat(definitions).extracting(VerifyTableDefinition::getTableName)
                .containsExactly("ACCOUNT", "LEDGER");
        assertThat(definitions[0])
                .as("The table the verify table definitions class defines keeps its definition.")
                .isSameAs(UpperCaseAccountDefinitionsClass.ACCOUNT);
    }

    @Test
    void testResolveDeclared_inlineVerifyAndDefinitionsClass_inlineVerifyWins()
    {
        final DbUnitExpected expected =
                InlineAccount.class.getAnnotation(DbUnitExpected.class);

        final VerifyTableDefinition[] definitions = resolver.resolveDeclared(
                new Class<?>[] {UpperCaseAccountDefinitionsClass.class}, expected,
                new String[] {"expected.xml"}).get();

        assertThat(definitions).hasSize(1);
        assertThat(definitions[0])
                .as("The inline rules are the test's own, not those of the class.")
                .isNotSameAs(UpperCaseAccountDefinitionsClass.ACCOUNT);
    }

    @Test
    void testResolveDeclared_verifyAndVerifyTablesBothSet_throws()
    {
        final DbUnitExpected expected =
                InlineAndVerifyTables.class.getAnnotation(DbUnitExpected.class);

        assertThatThrownBy(() -> resolveDeclared(expected, new String[] {"expected.xml"}))
                .as("verify() declares the rules of its tables, so verifyTables() beside it is"
                        + " ambiguous.")
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("@DbUnitExpected sets both verify() and verifyTables(); set only"
                        + " one. verify() declares the rules of its tables, verifyTables() takes"
                        + " them from the verify table definitions classes.");
    }

    @Test
    void testDefinitionsFromClasses_definitionsClasses_returnsEveryDefinitionTheyHold()
    {
        assertThat(resolver.definitionsFromClasses(
                new Class<?>[] {UpperCaseAccountDefinitionsClass.class}))
                .containsExactly(UpperCaseAccountDefinitionsClass.ACCOUNT);
    }

    @Test
    void testDefinitionsFromClasses_noDefinitionsClass_returnsNone()
    {
        assertThat(resolver.definitionsFromClasses(new Class<?>[0])).isEmpty();
    }

    @Test
    void testResolveDeclared_noExpectedDatasetAndNoVerifySpec_throwsBecauseNothingWouldBeVerified()
    {
        final DbUnitExpected expected = NoDatasetNoSpec.class.getAnnotation(DbUnitExpected.class);

        assertThatThrownBy(() -> resolveDeclared(expected, new String[0]))
                .as("A @DbUnitExpected naming no dataset and no tables has nothing to verify"
                        + " against, which must be rejected rather than silently pass.")
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("names an empty array of expected datasets (value = {})")
                .hasMessageContaining("verify() and verifyTables() only give");
    }

    @Test
    void testResolveDeclared_noExpectedDatasetButVerifyTablesNamed_throwsBecauseTheTablesHaveNothingToBeComparedTo()
    {
        final DbUnitExpected expected =
                VerifyTablesWithoutDataset.class.getAnnotation(DbUnitExpected.class);

        assertThatThrownBy(() -> resolveDeclared(expected, new String[0]))
                .as("Naming tables to verify does not make a missing expected dataset valid:"
                        + " the tables are compared to that dataset, and verifying one that is"
                        + " not in it always fails afterward with an obscure error.")
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("names an empty array of expected datasets");
    }

    @Test
    void testResolveDeclared_noExpectedDatasetButInlineVerify_throwsBecauseTheTablesHaveNothingToBeComparedTo()
    {
        final DbUnitExpected expected =
                InlineVerifyWithoutDataset.class.getAnnotation(DbUnitExpected.class);

        assertThatThrownBy(() -> resolveDeclared(expected, new String[0]))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("names an empty array of expected datasets");
    }

    @Test
    void testValue_expectedDatasetAttribute_hasNoDefaultSoTheCompilerRequiresIt()
            throws Exception
    {
        final Object defaultValue = DbUnitExpected.class.getMethod("value").getDefaultValue();

        assertThat(defaultValue)
                .as("A test always needs its expected dataset, so an annotation that leaves value()"
                        + " out must fail to compile where it is written, not fail every test that"
                        + " carries it when the tests run.")
                .isNull();
    }

    @Test
    void testResolveDeclared_comparerClassFromAnotherClassLoader_doesNotKeepThatLoaderAlive()
            throws Exception
    {
        IsolatedClassLoader loader = new IsolatedClassLoader(DeclaresIsolatedComparer.class,
                IsolatedComparer.class);
        final WeakReference<ClassLoader> loaderRef = new WeakReference<>(loader);
        Class<?> declaring = loader.loadClass(DeclaresIsolatedComparer.class.getName());
        DbUnitExpected expected = declaring.getAnnotation(DbUnitExpected.class);

        resolveDeclared(expected, new String[] {"expected.xml"});
        loader = null;
        declaring = null;
        expected = null;

        assertThat(CollectionProbe.isCollected(loaderRef))
                .as("Resolving a comparer class must not pin the class loader that defined it,"
                        + " as a JVM-lifetime cache keyed by the class would.")
                .isTrue();
    }

    @Test
    void testResolveDeclared_defaultComparerWithoutNoArgConstructor_namesTheDefaultComparerAttribute()
    {
        final DbUnitExpected expected = DeclaresDefaultComparerWithoutNoArgConstructor.class
                .getAnnotation(DbUnitExpected.class);

        assertThatThrownBy(() -> resolveDeclared(expected, new String[] {"expected.xml"}))
                .as("A comparer class that defaultComparer names must be reported under that"
                        + " attribute, with the advice for a configured comparer.")
                .isInstanceOf(IllegalStateException.class)
                .hasMessageStartingWith("DbUnitVerifyTable.defaultComparer names a ValueComparer"
                        + " that dbUnit cannot instantiate. ValueComparer class "
                        + IsActualWithinToleranceOfExpectedTimestampValueComparer.class.getName()
                        + " has no accessible no-arg constructor.")
                .hasMessageContaining("verify table definitions class")
                .hasCauseInstanceOf(NoSuchMethodException.class);
    }

    @Test
    void testResolveDeclared_columnComparerNotSortable_comparesAsTheNamedClassAndIsNotSortable()
            throws Exception
    {
        final DbUnitExpected expected =
                DeclaresUnsortableColumnComparer.class.getAnnotation(DbUnitExpected.class);

        final VerifyTableDefinition definition =
                resolveDeclared(expected, new String[] {"expected.xml"}).get()[0];

        final ValueComparer comparer = definition.getColumnValueComparers().get("ID");
        assertThat(comparer.isSortableByExpectedValue())
                .as("sortable = false sorts the column after the others.").isFalse();
        assertThat(comparer.compare(null, null, 0, "ID", DataType.INTEGER, 1, 5))
                .as("It still compares as the named class does: 5 is at least 1.").isNull();
        assertThat(comparer.compare(null, null, 0, "ID", DataType.INTEGER, 9, 5))
                .as("It still compares as the named class does: 5 is below 9.").isNotNull();
    }

    @Test
    void testResolveDeclared_columnComparerSortableByDefault_usesTheNamedClassAsItIs()
    {
        final DbUnitExpected expected =
                DeclaresSortableColumnComparer.class.getAnnotation(DbUnitExpected.class);

        final VerifyTableDefinition definition =
                resolveDeclared(expected, new String[] {"expected.xml"}).get()[0];

        assertThat(definition.getColumnValueComparers().get("ID"))
                .as("By default the instance of the named class is used, sortable as it says.")
                .isInstanceOf(IsActualGreaterThanOrEqualToExpectedValueComparer.class);
    }

    @Test
    void testResolveDeclared_columnComparerWithoutNoArgConstructor_namesTheColumnComparerAttribute()
    {
        final DbUnitExpected expected = DeclaresColumnComparerWithoutNoArgConstructor.class
                .getAnnotation(DbUnitExpected.class);

        assertThatThrownBy(() -> resolveDeclared(expected, new String[] {"expected.xml"}))
                .as("A comparer class that a @DbUnitColumnComparer names must be reported under"
                        + " that attribute.")
                .isInstanceOf(IllegalStateException.class)
                .hasMessageStartingWith("DbUnitColumnComparer.comparer names a ValueComparer"
                        + " that dbUnit cannot instantiate.");
    }

    @Test
    void testResolveDeclared_abstractComparer_saysItIsAbstractWithoutTheConstructorAdvice()
    {
        final DbUnitExpected expected =
                DeclaresAbstractComparer.class.getAnnotation(DbUnitExpected.class);

        assertThatThrownBy(() -> resolveDeclared(expected, new String[] {"expected.xml"}))
                .as("An abstract comparer class has a no-arg constructor, so the message must"
                        + " say that it is abstract, not that it is a configured instance"
                        + " built with constructor arguments.")
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("DbUnitVerifyTable.defaultComparer names a ValueComparer that dbUnit"
                        + " cannot instantiate. ValueComparer class "
                        + ValueComparerTemplateBase.class.getName() + " is abstract. Name a"
                        + " concrete subclass that has a no-arg constructor.");
    }

    private static DataFileLoader loaderOfTables(final String... tableNames) throws Exception
    {
        final DataFileLoader loader = mock(DataFileLoader.class);
        final IDataSet dataSet = mock(IDataSet.class);
        when(dataSet.getTableNames()).thenReturn(tableNames);
        when(loader.load("expected.xml")).thenReturn(dataSet);
        return loader;
    }

    /**
     * Resolves what the annotations spell out, with no verify table definitions class declared.
     */
    private Optional<VerifyTableDefinition[]> resolveDeclared(final DbUnitExpected expected,
            final String[] expectedDataFiles)
    {
        return resolver.resolveDeclared(new Class<?>[0], expected, expectedDataFiles);
    }

    @DbUnitExpected(value = "expected.xml", verify = @DbUnitVerifyTable(value = "ACCOUNT",
            defaultComparer = IsolatedComparer.class))
    static class DeclaresIsolatedComparer
    {
    }

    /** Public, with a no-arg constructor, so the resolver can instantiate it reflectively. */
    public static class IsolatedComparer extends NeverFailsValueComparer
    {
    }

    @DbUnitExpected(value = {})
    private static class NoDatasetNoSpec
    {
    }

    @DbUnitExpected(value = {}, verifyTables = {"ACCOUNT", "LEDGER"})
    private static class VerifyTablesWithoutDataset
    {
    }

    @DbUnitExpected(value = {}, verify = @DbUnitVerifyTable("ACCOUNT"))
    private static class InlineVerifyWithoutDataset
    {
    }

    @DbUnitExpected(value = "expected.xml", verifyTables = {"ACCOUNT", "LEDGER"})
    private static class WithVerifyTables
    {
    }

    @DbUnitExpected(value = "expected.xml", verifyTables = {"ACCOUNT", "ACCOUNT"})
    private static class WithDuplicateVerifyTables
    {
    }

    @DbUnitExpected(value = "expected.xml", verifyTables = {"ACCOUNT", "account"})
    private static class WithDifferentCaseDuplicateVerifyTables
    {
    }

    @DbUnitExpected(value = "expected.xml",
            verify = {@DbUnitVerifyTable("ACCOUNT"), @DbUnitVerifyTable("account")})
    private static class WithDifferentCaseInlineVerify
    {
    }

    @DbUnitExpected(value = "expected.xml", verifyTables = "account")
    private static class WithLowerCaseTable
    {
    }

    @DbUnitExpected(value = "expected.xml", verify = @DbUnitVerifyTable("ACCOUNT"))
    private static class InlineAccount
    {
    }

    @DbUnitExpected(value = "expected.xml", verify = @DbUnitVerifyTable("ACCOUNT"),
            verifyTables = "ACCOUNT")
    private static class InlineAndVerifyTables
    {
    }

    /** Public, so the resolver can read its constants whatever package the test runs in. */
    public static class UpperCaseAccountDefinitionsClass
    {
        public static final VerifyTableDefinition ACCOUNT =
                new VerifyTableDefinition("ACCOUNT", (String[]) null);
    }

    @DbUnitExpected(value = "expected.xml", verify = @DbUnitVerifyTable(value = "ACCOUNT",
            defaultComparer = IsActualWithinToleranceOfExpectedTimestampValueComparer.class))
    private static class DeclaresDefaultComparerWithoutNoArgConstructor
    {
    }

    @DbUnitExpected(value = "expected.xml", verify = @DbUnitVerifyTable(value = "ACCOUNT",
            columnComparers = @DbUnitColumnComparer(column = "CREATED",
                    comparer = IsActualWithinToleranceOfExpectedTimestampValueComparer.class)))
    private static class DeclaresColumnComparerWithoutNoArgConstructor
    {
    }

    @DbUnitExpected(value = "expected.xml", verify = @DbUnitVerifyTable(value = "ACCOUNT",
            defaultComparer = ValueComparerTemplateBase.class))
    private static class DeclaresAbstractComparer
    {
    }

    @DbUnitExpected(value = "expected.xml", verify = @DbUnitVerifyTable(value = "ACCOUNT",
            columnComparers = @DbUnitColumnComparer(column = "ID",
                    comparer = IsActualGreaterThanOrEqualToExpectedValueComparer.class,
                    sortable = false)))
    private static class DeclaresUnsortableColumnComparer
    {
    }

    @DbUnitExpected(value = "expected.xml", verify = @DbUnitVerifyTable(value = "ACCOUNT",
            columnComparers = @DbUnitColumnComparer(column = "ID",
                    comparer = IsActualGreaterThanOrEqualToExpectedValueComparer.class)))
    private static class DeclaresSortableColumnComparer
    {
    }

    @DbUnitExpected("expected.xml")
    private static class DatasetOnly
    {
    }
}
