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

import java.lang.reflect.Method;

import org.dbunit.DefaultDatabaseTester;
import org.dbunit.DefaultPrepAndExpectedTestCase;
import org.dbunit.VerifyTableDefinition;
import org.dbunit.annotation.DbUnitColumnComparer;
import org.dbunit.annotation.DbUnitConfig;
import org.dbunit.annotation.DbUnitExpected;
import org.dbunit.annotation.DbUnitPrep;
import org.dbunit.annotation.DbUnitProperty;
import org.dbunit.annotation.DbUnitRowCountCheck;
import org.dbunit.annotation.DbUnitSetUpOperation;
import org.dbunit.annotation.DbUnitTearDownOperation;
import org.dbunit.annotation.DbUnitVerifyTable;
import org.dbunit.assertion.DefaultFailureHandler;
import org.dbunit.assertion.DiffCollectingFailureHandler;
import org.dbunit.assertion.comparer.value.IsActualGreaterThanExpectedValueComparer;
import org.dbunit.assertion.comparer.value.IsActualWithinToleranceOfExpectedTimestampValueComparer;
import org.dbunit.assertion.comparer.value.ValueComparer;
import org.dbunit.database.DatabaseConfig;
import org.dbunit.dataset.DefaultDataSet;
import org.dbunit.dataset.ITable;
import org.dbunit.dataset.datatype.DataType;
import org.dbunit.operation.DatabaseOperation;
import org.dbunit.operation.DbUnitOperation;
import org.dbunit.util.fileloader.CachingFileExtensionDataFileLoader;
import org.dbunit.util.fileloader.FileExtensionDataFileLoader;
import org.dbunit.util.fileloader.FlatXmlDataFileLoader;
import org.dbunit.util.fileloader.FullXmlDataFileLoader;
import org.junit.jupiter.api.Test;

import java.util.Properties;

class AnnotatedTestConfigurationTest
{
    // ---- @DbUnitPrep / @DbUnitSetUpOperation ----

    @Test
    void testFrom_classLevelSetupAndMethodLevelPrep_keepsClassLevelOperation() throws Exception
    {
        final DbUnitSetUpOperation setup =
                ClassLevelSetup.class.getAnnotation(DbUnitSetUpOperation.class);
        final DbUnitPrep prep = method(ClassLevelSetup.class, "method")
                .getAnnotation(DbUnitPrep.class);

        final AnnotatedTestConfiguration config = AnnotatedTestConfiguration
                .from(ClassLevelSetup.class, null, prep, setup, null, null, null);

        assertThat(config.getSetUpOperation())
                .as("A class-level operation must survive a method-level @DbUnitPrep.")
                .isEqualTo(DatabaseOperation.REFRESH);
        assertThat(config.getPrepDataFiles())
                .as("The method-level prep file must be resolved.")
                .containsExactly("/org/dbunit/annotation/runtime/method.xml");
    }

    @Test
    void testFrom_setupWithoutPrep_producesNoDataSet()
    {
        final DbUnitSetUpOperation setup =
                SetupOnly.class.getAnnotation(DbUnitSetUpOperation.class);

        final AnnotatedTestConfiguration config = AnnotatedTestConfiguration
                .from(SetupOnly.class, null, null, setup, null, null, null);

        assertThat(config.getPrepDataFiles())
                .as("@DbUnitSetUpOperation with no @DbUnitPrep must produce no dataset.").isEmpty();
    }

    @Test
    void testFrom_dataSetBaseDirConfigured_prefixesPrepPaths()
    {
        final DbUnitConfig config = WithBaseDir.class.getAnnotation(DbUnitConfig.class);
        final DbUnitPrep prep = WithBaseDir.class.getAnnotation(DbUnitPrep.class);

        final AnnotatedTestConfiguration resolved = AnnotatedTestConfiguration
                .from(WithBaseDir.class, config, prep, null, null, null, null);

        assertThat(resolved.getPrepDataFiles())
                .as("dataSetBaseDir must prefix a relative prep path.")
                .containsExactly("/dbunit/accounts/prep.xml");
    }

    // ---- from(AnnotationLookup) ----

    @Test
    void testFrom_lookupSuppliesAnnotations_buildsConfigurationFromThem() throws Exception
    {
        final DbUnitSetUpOperation setup =
                ClassLevelSetup.class.getAnnotation(DbUnitSetUpOperation.class);
        final DbUnitPrep prep = method(ClassLevelSetup.class, "method")
                .getAnnotation(DbUnitPrep.class);
        final AnnotationLookup lookup =
                new FakeAnnotationLookup(ClassLevelSetup.class).finding(setup).finding(prep);

        final AnnotatedTestConfiguration config =
                AnnotatedTestConfiguration.from(lookup);

        assertThat(config.getSetUpOperation())
                .as("The class-level operation the lookup found must be used.")
                .isEqualTo(DatabaseOperation.REFRESH);
        assertThat(config.getPrepDataFiles())
                .as("The method-level prep file the lookup found must be resolved.")
                .containsExactly("/org/dbunit/annotation/runtime/method.xml");
    }

    @Test
    void testFrom_lookup_asksForEachOfTheConfigurationAnnotations()
    {
        final FakeAnnotationLookup lookup = new FakeAnnotationLookup(SetupOnly.class);

        AnnotatedTestConfiguration.from(lookup);

        assertThat(lookup.getAskedFor())
                .as("Every annotation that configures a test must be looked up, so a binding"
                        + " cannot forget one.")
                .containsExactlyInAnyOrder(DbUnitConfig.class, DbUnitPrep.class,
                        DbUnitSetUpOperation.class, DbUnitExpected.class,
                        DbUnitTearDownOperation.class, DbUnitRowCountCheck.class);
    }

    @Test
    void testFrom_lookupFindsSeveralDbUnitConfigs_mergesThemAttributeByAttribute()
    {
        final DbUnitConfig near = SetsOnlyTheHandlerConfig.class.getAnnotation(DbUnitConfig.class);
        final DbUnitConfig far =
                SetsLoaderAndPropertiesConfig.class.getAnnotation(DbUnitConfig.class);
        final AnnotationLookup lookup = new FakeAnnotationLookup(SetsOnlyTheHandlerConfig.class)
                .finding(near).finding(far);

        final AnnotatedTestConfiguration config =
                AnnotatedTestConfiguration.from(lookup);

        assertThat(config.getFailureHandler()).as("The nearer declaration's attribute applies.")
                .isInstanceOf(DiffCollectingFailureHandler.class);
        assertThat(config.getDataFileLoader())
                .as("An attribute the nearer declaration leaves unset comes from the farther one.")
                .isInstanceOf(FlatXmlDataFileLoader.class);
        assertThat(config.isDataFileLoaderDeclared()).as("The loader is declared.").isTrue();
        assertThat(config.getDatabaseConfigProperties())
                .containsEntry(DatabaseConfig.PROPERTY_BATCH_SIZE, "50");
    }

    @Test
    void testFrom_nearerDeclarationSetsTheSameAttribute_nearerWins()
    {
        final DbUnitConfig near = SetsOtherLoaderConfig.class.getAnnotation(DbUnitConfig.class);
        final DbUnitConfig far =
                SetsLoaderAndPropertiesConfig.class.getAnnotation(DbUnitConfig.class);
        final AnnotationLookup lookup =
                new FakeAnnotationLookup(SetsOtherLoaderConfig.class).finding(near).finding(far);

        final AnnotatedTestConfiguration config =
                AnnotatedTestConfiguration.from(lookup);

        assertThat(config.getDataFileLoader()).as("The nearer declaration's loader wins.")
                .isInstanceOf(FullXmlDataFileLoader.class);
    }

    @Test
    void testFrom_noDataFileLoaderDeclared_usesFileExtensionLoaderAndReportsItUndeclared()
    {
        final AnnotatedTestConfiguration config = AnnotatedTestConfiguration
                .from(SetupOnly.class, null, null, null, null, null, null);

        assertThat(config.getDataFileLoader())
                .as("Without a declaration the loader dispatches by file extension.")
                .isInstanceOf(FileExtensionDataFileLoader.class);
        assertThat(config.isDataFileLoaderDeclared()).as("No declaration names it.").isFalse();
    }

    @Test
    void testFrom_sharedLoaderInstances_twoConfigurationsNamingTheSameCachingLoaderClassShareIt()
    {
        final DbUnitConfig config =
                SetsCachingLoaderConfig.class.getAnnotation(DbUnitConfig.class);
        final AnnotationLookup lookup = new FakeAnnotationLookup(SetupOnly.class).finding(config);
        final DataFileLoaderInstances instances = new DataFileLoaderInstances();

        final AnnotatedTestConfiguration first =
                AnnotatedTestConfiguration.from(lookup, instances);
        final AnnotatedTestConfiguration second =
                AnnotatedTestConfiguration.from(lookup, instances);

        assertThat(second.getDataFileLoader())
                .as("The tests of a scope share the one loader of a caching class they name.")
                .isSameAs(first.getDataFileLoader())
                .isExactlyInstanceOf(CachingFileExtensionDataFileLoader.class);
    }

    @Test
    void testFrom_sharedLoaderInstances_twoConfigurationsNamingTheSamePlainLoaderClassEachBuildItsOwn()
    {
        final DbUnitConfig config =
                SetsLoaderAndPropertiesConfig.class.getAnnotation(DbUnitConfig.class);
        final AnnotationLookup lookup = new FakeAnnotationLookup(SetupOnly.class).finding(config);
        final DataFileLoaderInstances instances = new DataFileLoaderInstances();

        final AnnotatedTestConfiguration first =
                AnnotatedTestConfiguration.from(lookup, instances);
        final AnnotatedTestConfiguration second =
                AnnotatedTestConfiguration.from(lookup, instances);

        assertThat(second.getDataFileLoader())
                .as("A loader that does not cache is built for every test, so a test case that"
                        + " changes its replacement objects changes no other test's loader.")
                .isNotSameAs(first.getDataFileLoader())
                .isExactlyInstanceOf(FlatXmlDataFileLoader.class);
    }

    @Test
    void testFrom_sharedLoaderInstances_noLoaderDeclared_eachBuildsTheDefaultFileExtensionLoaderOfItsOwn()
    {
        final AnnotationLookup lookup = new FakeAnnotationLookup(SetupOnly.class);
        final DataFileLoaderInstances instances = new DataFileLoaderInstances();

        final AnnotatedTestConfiguration first =
                AnnotatedTestConfiguration.from(lookup, instances);
        final AnnotatedTestConfiguration second =
                AnnotatedTestConfiguration.from(lookup, instances);

        assertThat(second.getDataFileLoader())
                .as("The default loader does not cache, so every test builds its own.")
                .isNotSameAs(first.getDataFileLoader())
                .isExactlyInstanceOf(FileExtensionDataFileLoader.class);
        assertThat(second.isDataFileLoaderDeclared()).as("No declaration names it.").isFalse();
    }

    @Test
    void testFrom_sharedLoaderInstances_differentLoaderClasses_doNotShareALoader()
    {
        final DbUnitConfig flatXml =
                SetsLoaderAndPropertiesConfig.class.getAnnotation(DbUnitConfig.class);
        final DbUnitConfig fullXml = SetsOtherLoaderConfig.class.getAnnotation(DbUnitConfig.class);
        final DataFileLoaderInstances instances = new DataFileLoaderInstances();

        final AnnotatedTestConfiguration first = AnnotatedTestConfiguration
                .from(new FakeAnnotationLookup(SetupOnly.class).finding(flatXml), instances);
        final AnnotatedTestConfiguration second = AnnotatedTestConfiguration
                .from(new FakeAnnotationLookup(SetupOnly.class).finding(fullXml), instances);

        assertThat(first.getDataFileLoader()).as("Each loader class has a loader of its own.")
                .isExactlyInstanceOf(FlatXmlDataFileLoader.class);
        assertThat(second.getDataFileLoader()).as("Each loader class has a loader of its own.")
                .isExactlyInstanceOf(FullXmlDataFileLoader.class);
    }

    @Test
    void testFrom_withoutLoaderInstances_eachConfigurationBuildsALoaderOfItsOwn()
    {
        final DbUnitConfig config =
                SetsLoaderAndPropertiesConfig.class.getAnnotation(DbUnitConfig.class);
        final AnnotationLookup lookup = new FakeAnnotationLookup(SetupOnly.class).finding(config);

        final AnnotatedTestConfiguration first =
                AnnotatedTestConfiguration.from(lookup);
        final AnnotatedTestConfiguration second =
                AnnotatedTestConfiguration.from(lookup);

        assertThat(second.getDataFileLoader())
                .as("Nothing is shared unless the caller hands in the instances to share.")
                .isNotSameAs(first.getDataFileLoader());
    }

    @Test
    void testFrom_lookupFindsNothing_buildsDefaultConfiguration()
    {
        final AnnotationLookup lookup = new FakeAnnotationLookup(SetupOnly.class);

        final AnnotatedTestConfiguration config =
                AnnotatedTestConfiguration.from(lookup);

        assertThat(config.getSetUpOperation())
                .as("With no annotation found, the setup operation defaults to CLEAN_INSERT.")
                .isEqualTo(DatabaseOperation.CLEAN_INSERT);
        assertThat(config.getExpectedDataFiles())
                .as("With no @DbUnitExpected found, no expected file is named.").isEmpty();
    }

    @Test
    void testFrom_lookupReportsDeclaringClasses_resolvesPrepAndExpectedRelativeToEach()
    {
        final DbUnitPrep prep = DeclaresPrep.class.getAnnotation(DbUnitPrep.class);
        final DbUnitExpected expected = DeclaresExpected.class.getAnnotation(DbUnitExpected.class);
        // Classes of two other packages stand in for the base classes declaring each annotation;
        // the nested fixtures here share this test's own package, so they could not tell the
        // declaring classes from the test class.
        final AnnotationLookup lookup =
                new FakeAnnotationLookup(AnnotatedTestConfigurationTest.class)
                        .finding(prep, DefaultDatabaseTester.class)
                        .finding(expected, DefaultDataSet.class);

        final AnnotatedTestConfiguration config =
                AnnotatedTestConfiguration.from(lookup);

        assertThat(config.getPrepDataFiles())
                .as("The prep path is relative to the class the lookup reports as declaring"
                        + " @DbUnitPrep, not to the test class.")
                .containsExactly("/org/dbunit/prep.xml");
        assertThat(config.getExpectedDataFiles())
                .as("The expected path is relative to the class the lookup reports as declaring"
                        + " @DbUnitExpected, not to the prep's class or the test class.")
                .containsExactly("/org/dbunit/dataset/expected.xml");
    }

    // ---- @DbUnitTearDownOperation ----

    @Test
    void testFrom_tearDownDeclared_reportsDeclaredAndResolvesOperation()
    {
        final DbUnitTearDownOperation tearDown =
                WithTearDown.class.getAnnotation(DbUnitTearDownOperation.class);

        final AnnotatedTestConfiguration config = AnnotatedTestConfiguration
                .from(WithTearDown.class, null, null, null, null, tearDown, null);

        assertThat(config.isTearDownDeclared())
                .as("@DbUnitTearDownOperation presence must be reported.").isTrue();
        assertThat(config.getTearDownOperation())
                .as("The declared teardown operation must resolve to DELETE_ALL.")
                .isEqualTo(DatabaseOperation.DELETE_ALL);
    }

    @Test
    void testFrom_tearDownDeclaredNone_reportsDeclaredSoItReplacesTheTestersOwn()
    {
        final DbUnitTearDownOperation tearDown =
                WithNoneTearDown.class.getAnnotation(DbUnitTearDownOperation.class);

        final AnnotatedTestConfiguration config = AnnotatedTestConfiguration
                .from(WithNoneTearDown.class, null, null, null, null, tearDown, null);

        assertThat(config.isTearDownDeclared())
                .as("An explicit NONE is a declaration, which replaces the tester's own teardown"
                        + " operation and a class-level operation.")
                .isTrue();
        assertThat(config.getTearDownOperation()).as("The declared operation is NONE.")
                .isEqualTo(DatabaseOperation.NONE);
    }

    @Test
    void testFrom_prepDeclaredEmpty_declaresNoFiles()
    {
        final DbUnitPrep prep = WithEmptyPrep.class.getAnnotation(DbUnitPrep.class);

        final AnnotatedTestConfiguration config = AnnotatedTestConfiguration
                .from(WithEmptyPrep.class, null, prep, null, null, null, null);

        assertThat(config.getPrepDataFiles())
                .as("@DbUnitPrep({}) declares no files, as a method-level override of a class's"
                        + " files.")
                .isEmpty();
    }

    @Test
    void testFrom_tearDownAbsent_reportsNotDeclared()
    {
        final AnnotatedTestConfiguration config = AnnotatedTestConfiguration
                .from(AnnotatedTestConfigurationTest.class, null, null, null, null, null, null);

        assertThat(config.isTearDownDeclared())
                .as("No @DbUnitTearDownOperation must be reported as not declared, so a binding"
                        + " leaves the tester's own teardown operation untouched.")
                .isFalse();
    }

    // ---- @DbUnitRowCountCheck ----

    @Test
    void testFrom_rowCountCheckAnnotationAbsent_leavesCheckDisabled()
    {
        final AnnotatedTestConfiguration config = AnnotatedTestConfiguration
                .from(AnnotatedTestConfigurationTest.class, null, null, null, null, null, null);

        assertThat(config.isRowCountCheckDeclared())
                .as("No @DbUnitRowCountCheck must be reported as not declared, so a binding"
                        + " leaves the row count check's own resolution untouched.")
                .isFalse();
    }

    @Test
    void testFrom_bareRowCountCheckAnnotation_enablesCheck()
    {
        final DbUnitRowCountCheck rowCountCheck =
                WithBareRowCountCheck.class.getAnnotation(DbUnitRowCountCheck.class);

        final AnnotatedTestConfiguration config = AnnotatedTestConfiguration.from(
                WithBareRowCountCheck.class, null, null, null, null, null, rowCountCheck);

        assertThat(config.isRowCountCheckDeclared())
                .as("@DbUnitRowCountCheck presence must be reported.").isTrue();
        assertThat(config.isRowCountCheckEnabled())
                .as("A bare @DbUnitRowCountCheck must default to enabled.").isTrue();
        assertThat(config.getRowCountCheckExclude())
                .as("A bare @DbUnitRowCountCheck must exclude no tables.").isEmpty();
    }

    @Test
    void testFrom_rowCountCheckEnabledFalseOnMethod_disablesCheckForThatMethod()
    {
        final DbUnitRowCountCheck rowCountCheck =
                WithRowCountCheckDisabled.class.getAnnotation(DbUnitRowCountCheck.class);

        final AnnotatedTestConfiguration config = AnnotatedTestConfiguration.from(
                WithRowCountCheckDisabled.class, null, null, null, null, null, rowCountCheck);

        assertThat(config.isRowCountCheckDeclared())
                .as("@DbUnitRowCountCheck presence must be reported.").isTrue();
        assertThat(config.isRowCountCheckEnabled())
                .as("enabled = false must resolve to disabled.").isFalse();
    }

    @Test
    void testFrom_methodAndClassLevelExcludes_usesMethodLevelExclusivelyWithoutMerging()
            throws Exception
    {
        // a binding resolves exactly one @DbUnitRowCountCheck instance - method wins over
        // class outright - so the method-level instance's exclude() is all that ever reaches
        // from(); this asserts that value is used as-is, not combined with anything else.
        final DbUnitRowCountCheck methodLevel =
                method(WithClassAndMethodRowCountCheck.class, "method")
                        .getAnnotation(DbUnitRowCountCheck.class);

        final AnnotatedTestConfiguration config = AnnotatedTestConfiguration.from(
                WithClassAndMethodRowCountCheck.class, null, null, null, null, null,
                methodLevel);

        assertThat(config.getRowCountCheckExclude())
                .as("The method-level exclude list must be used exclusively, not merged with"
                        + " the class-level one.")
                .containsExactly("METHOD_TABLE");
    }

    // ---- @DbUnitExpected / verify table resolution ----

    @Test
    void testFrom_verifyTableWithEmptyInclude_mapsToNullIncludeColumns()
    {
        final DbUnitExpected expected =
                WithEmptyInclude.class.getAnnotation(DbUnitExpected.class);

        final AnnotatedTestConfiguration config = AnnotatedTestConfiguration
                .from(WithEmptyInclude.class, null, null, null, expected, null, null);

        assertThat(config.getVerifyTableDefinitions()[0].getColumnInclusionFilters())
                .as("An empty include() must map to null - include every column - since an"
                        + " annotation cannot express null directly.")
                .isNull();
    }

    @Test
    void testFrom_verifyTableWithBothIncludeAndExclude_bothMapThrough()
    {
        final DbUnitExpected expected =
                WithIncludeAndExclude.class.getAnnotation(DbUnitExpected.class);

        final AnnotatedTestConfiguration config = AnnotatedTestConfiguration
                .from(WithIncludeAndExclude.class, null, null, null, expected, null, null);

        final VerifyTableDefinition definition = config.getVerifyTableDefinitions()[0];
        assertThat(definition.getColumnInclusionFilters())
                .as("include() and exclude() together compose (include the set, then exclude"
                        + " some of it) - a combination VerifyTableDefinition/"
                        + "DefaultColumnFilter support - so both must map through, not be"
                        + " rejected.")
                .containsExactly("ID", "BALANCE", "CREATED_TS");
        assertThat(definition.getColumnExclusionFilters()).containsExactly("CREATED_TS");
    }

    @Test
    void testFrom_columnComparers_buildsComparerMapKeyedByColumn()
    {
        final DbUnitExpected expected =
                WithColumnComparer.class.getAnnotation(DbUnitExpected.class);

        final AnnotatedTestConfiguration config = AnnotatedTestConfiguration
                .from(WithColumnComparer.class, null, null, null, expected, null, null);

        assertThat(config.getVerifyTableDefinitions()[0].getColumnValueComparers())
                .as("Column comparers must be keyed by column name.")
                .hasSize(1)
                .hasEntrySatisfying("BALANCE", comparer -> assertThat(comparer)
                        .isInstanceOf(IsActualGreaterThanExpectedValueComparer.class));
    }

    @Test
    void testFrom_verifyTableSortOnFilteredColumnsOnlyTrue_mapsToTrue()
    {
        final DbUnitExpected expected =
                WithSortOnFilteredColumnsOnly.class.getAnnotation(DbUnitExpected.class);

        final AnnotatedTestConfiguration config = AnnotatedTestConfiguration.from(
                WithSortOnFilteredColumnsOnly.class, null, null, null, expected, null, null);

        assertThat(config.getVerifyTableDefinitions()[0].isSortOnFilteredColumnsOnly())
                .as("sortOnFilteredColumnsOnly() = true must map through to"
                        + " VerifyTableDefinition.isSortOnFilteredColumnsOnly().")
                .isTrue();
    }

    @Test
    void testFrom_verifyTableSortOnFilteredColumnsOnlyNotSet_defaultsToFalse()
    {
        final DbUnitExpected expected =
                WithColumnComparer.class.getAnnotation(DbUnitExpected.class);

        final AnnotatedTestConfiguration config = AnnotatedTestConfiguration
                .from(WithColumnComparer.class, null, null, null, expected, null, null);

        assertThat(config.getVerifyTableDefinitions()[0].isSortOnFilteredColumnsOnly())
                .as("sortOnFilteredColumnsOnly() left unset must default to false.")
                .isFalse();
    }

    @Test
    void testFrom_duplicateColumnComparerForSameColumn_throwsIllegalStateException()
    {
        final DbUnitExpected expected =
                WithDuplicateColumnComparer.class.getAnnotation(DbUnitExpected.class);

        assertThatThrownBy(() -> AnnotatedTestConfiguration
                .from(WithDuplicateColumnComparer.class, null, null, null, expected, null, null))
                        .as("Two @DbUnitColumnComparer entries for the same column must be"
                                + " rejected rather than silently letting the later one win.")
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessageContaining("BALANCE");
    }

    @Test
    void testFrom_columnComparersForNamesDifferingOnlyInCase_throwsIllegalStateException()
    {
        final DbUnitExpected expected =
                WithColumnComparersDifferingOnlyInCase.class.getAnnotation(DbUnitExpected.class);

        assertThatThrownBy(() -> AnnotatedTestConfiguration.from(
                WithColumnComparersDifferingOnlyInCase.class, null, null, null, expected, null,
                null))
                        .as("A column name matches its column without regard to case, so two"
                                + " @DbUnitColumnComparer entries for BALANCE and balance name"
                                + " one column and must be rejected.")
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessageContaining("'balance'");
    }

    @Test
    void testFrom_duplicateVerifyTableForSameTable_throwsIllegalStateException()
    {
        final DbUnitExpected expected =
                WithDuplicateVerifyTable.class.getAnnotation(DbUnitExpected.class);

        assertThatThrownBy(() -> AnnotatedTestConfiguration
                .from(WithDuplicateVerifyTable.class, null, null, null, expected, null, null))
                        .as("Two @DbUnitVerifyTable entries for the same table must be rejected"
                                + " rather than silently letting the later one win, matching"
                                + " every other duplicate-configuration check in this class.")
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessageContaining("ACCOUNT");
    }

    @Test
    void testFrom_comparerConstructorThrows_reportsConstructorFailureNotMissingConstructor()
    {
        final DbUnitExpected expected =
                WithThrowingComparer.class.getAnnotation(DbUnitExpected.class);

        assertThatThrownBy(() -> AnnotatedTestConfiguration
                .from(WithThrowingComparer.class, null, null, null, expected, null, null))
                        .as("A ValueComparer whose no-arg constructor throws must report that"
                                + " failure, not be misreported as having no accessible no-arg"
                                + " constructor.")
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessageStartingWith("DbUnitVerifyTable.defaultComparer names a"
                                + " ValueComparer that dbUnit cannot instantiate.")
                        .hasMessageContaining("threw from its no-arg constructor")
                        .hasMessageNotContaining("no accessible no-arg constructor")
                        .hasCauseInstanceOf(RuntimeException.class)
                        .hasRootCauseMessage("boom");
    }

    @Test
    void testFrom_comparerClassWithoutNoArgConstructor_throwsIllegalStateException()
    {
        final DbUnitExpected expected =
                WithBadComparer.class.getAnnotation(DbUnitExpected.class);

        assertThatThrownBy(() -> AnnotatedTestConfiguration
                .from(WithBadComparer.class, null, null, null, expected, null, null))
                        .as("A ValueComparer with no accessible no-arg constructor must be"
                                + " rejected, naming both ways out: a verify table definitions"
                                + " class, and a"
                                + " subclass with a no-arg constructor.")
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessageStartingWith("DbUnitVerifyTable.defaultComparer names a"
                                + " ValueComparer that dbUnit cannot instantiate.")
                        .hasMessageContaining("ValueComparer class "
                                + IsActualWithinToleranceOfExpectedTimestampValueComparer.class
                                        .getName()
                                + " has no accessible no-arg constructor")
                        .hasMessageContaining("verify table definitions class")
                        .hasMessageContaining("subclass with a public no-arg constructor");
    }

    @Test
    void testFrom_toleranceComparerSubclassWithNoArgConstructor_usesItAsTheColumnComparer()
    {
        final DbUnitExpected expected =
                WithToleranceComparerSubclass.class.getAnnotation(DbUnitExpected.class);

        final AnnotatedTestConfiguration config = AnnotatedTestConfiguration.from(
                WithToleranceComparerSubclass.class, null, null, null, expected, null, null);

        assertThat(config.getVerifyTableDefinitions()[0].getColumnValueComparers())
                .as("A subclass of a configured comparer that fixes its constructor arguments"
                        + " must be usable inline, without a verify table definitions class.")
                .hasSize(1)
                .hasEntrySatisfying("POSTED_TS", comparer -> assertThat(comparer)
                        .isInstanceOf(WithinOneMinuteNewer.class));
    }

    @Test
    void testFrom_verifyTablesNamesOnly_buildsDefaultDefinitionPerTable()
    {
        final DbUnitExpected expected =
                WithVerifyTablesOnly.class.getAnnotation(DbUnitExpected.class);

        final AnnotatedTestConfiguration config = AnnotatedTestConfiguration
                .from(WithVerifyTablesOnly.class, null, null, null, expected, null, null);

        assertThat(config.getVerifyTableDefinitions())
                .as("verifyTables alone must build one default definition per named table.")
                .extracting(VerifyTableDefinition::getTableName)
                .containsExactly("ACCOUNT", "CUSTOMER");
    }

    @Test
    void testFrom_duplicateVerifyTablesEntry_throwsIllegalStateException()
    {
        final DbUnitExpected expected =
                WithDuplicateVerifyTablesEntry.class.getAnnotation(DbUnitExpected.class);

        assertThatThrownBy(() -> AnnotatedTestConfiguration
                .from(WithDuplicateVerifyTablesEntry.class, null, null, null, expected, null,
                        null))
                        .as("Two verifyTables() entries for the same table must be rejected"
                                + " rather than silently verifying that table twice, matching"
                                + " every other duplicate-configuration check in this class.")
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessageContaining("ACCOUNT");
    }

    @Test
    void testFrom_noVerifyDeclared_buildsDefaultDefinitionPerExpectedTable()
    {
        final DbUnitExpected expected =
                NoVerifyDeclared.class.getAnnotation(DbUnitExpected.class);

        final AnnotatedTestConfiguration config = AnnotatedTestConfiguration
                .from(NoVerifyDeclared.class, null, null, null, expected, null, null);

        assertThat(config.getVerifyTableDefinitions())
                .as("Declaring nothing must build one default definition per table actually"
                        + " present in the loaded expected dataset.")
                .extracting(VerifyTableDefinition::getTableName)
                .containsExactlyInAnyOrder("ACCOUNT", "CUSTOMER");
    }

    @Test
    void testFrom_verifyAndVerifyTablesBothSet_throwsIllegalStateException()
    {
        final DbUnitExpected expected =
                WithVerifyAndVerifyTables.class.getAnnotation(DbUnitExpected.class);

        assertThatThrownBy(() -> AnnotatedTestConfiguration
                .from(WithVerifyAndVerifyTables.class, null, null, null, expected, null, null))
                        .as("verify() together with verifyTables() must be rejected instead of"
                                + " silently dropping verifyTables(), since verifyTables() only"
                                + " narrows the verify table definitions classes and verify()"
                                + " declares none.")
                        .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void testFrom_classLevelDefinitionsClassMissingATableOfTheExpectedDataset_derivedTableGetsDefaultRules()
            throws Exception
    {
        final DbUnitConfig config =
                AccountOnlyDefinitionsClass.class.getAnnotation(DbUnitConfig.class);
        final DbUnitExpected expected = method(AccountOnlyDefinitionsClass.class, "method")
                .getAnnotation(DbUnitExpected.class);

        final AnnotatedTestConfiguration resolved = AnnotatedTestConfiguration
                .from(AccountOnlyDefinitionsClass.class, config, null, null, expected, null, null);

        final VerifyTableDefinition[] definitions = resolved.getVerifyTableDefinitions();
        assertThat(definitions).extracting(VerifyTableDefinition::getTableName)
                .as("The expected dataset decides which tables are verified.")
                .containsExactlyInAnyOrder("ACCOUNT", "CUSTOMER");
        assertThat(definitions).as("The definition of the verify table definitions class is used"
                + " for the table it defines.").contains(DefinitionsClass.ACCOUNT);
    }

    @Test
    void testFrom_classLevelDefinitionsClassDefinesATableTheExpectedDatasetLacks_doesNotVerifyIt()
            throws Exception
    {
        final DbUnitConfig config = AuditDefinitionsClass.class.getAnnotation(DbUnitConfig.class);
        final DbUnitExpected expected = method(AuditDefinitionsClass.class, "method")
                .getAnnotation(DbUnitExpected.class);

        final AnnotatedTestConfiguration resolved = AnnotatedTestConfiguration
                .from(AuditDefinitionsClass.class, config, null, null, expected, null, null);

        assertThat(resolved.getVerifyTableDefinitions())
                .extracting(VerifyTableDefinition::getTableName)
                .as("A table the verify table definitions class defines that the expected dataset"
                        + " lacks must not fail the test: the class supplies rules, the dataset"
                        + " decides the tables.")
                .containsExactlyInAnyOrder("ACCOUNT", "CUSTOMER");
        assertThat(resolved.derivesVerifyTableDefinitions())
                .as("The tables still come from the expected dataset.").isTrue();
        assertThat(resolved.getDefinitionsFromClasses())
                .as("The definitions of the verify table definitions class are the rules those"
                        + " tables are verified with.")
                .contains(DefinitionsClass.ACCOUNT, DefinitionsClass.CUSTOMER);
    }

    @Test
    void testFrom_classLevelVerifyDefinitions_usedWhenMethodLevelEmpty() throws Exception
    {
        final DbUnitConfig config =
                ClassLevelDefinitionsClass.class.getAnnotation(DbUnitConfig.class);
        final DbUnitExpected expected = method(ClassLevelDefinitionsClass.class, "method")
                .getAnnotation(DbUnitExpected.class);

        final AnnotatedTestConfiguration resolved = AnnotatedTestConfiguration
                .from(ClassLevelDefinitionsClass.class, config, null, null, expected, null, null);

        assertThat(resolved.getVerifyTableDefinitions())
                .as("A class-level verify table definitions class must be used when the method"
                        + " declares none of"
                        + " its own.")
                .containsExactlyInAnyOrder(DefinitionsClass.ACCOUNT, DefinitionsClass.CUSTOMER);
    }

    @Test
    void testFrom_classLevelVerifyDefinitionsNarrowedByMethodLevelVerifyTables_selectsNamedTablesFromTheDefinitionsClass()
            throws Exception
    {
        // The documented flagship pattern (the example of the "Verify Table Definitions
        // Classes" section of annotations.adoc): a class-level verify table definitions class,
        // with each method
        // narrowing it to the tables it cares about via a bare verifyTables() - no method-level
        // verifyDefinitions() or verify() at all.
        final DbUnitConfig config = ClassLevelDefinitionsClassNarrowedByMethodVerifyTables.class
                .getAnnotation(DbUnitConfig.class);
        final DbUnitExpected expected =
                method(ClassLevelDefinitionsClassNarrowedByMethodVerifyTables.class, "method")
                        .getAnnotation(DbUnitExpected.class);

        final AnnotatedTestConfiguration resolved = AnnotatedTestConfiguration.from(
                ClassLevelDefinitionsClassNarrowedByMethodVerifyTables.class, config, null, null,
                expected, null, null);

        assertThat(resolved.getVerifyTableDefinitions())
                .as("A bare method-level verifyTables() must select from and narrow the"
                        + " class-level verify table definitions class - the exact same constant,"
                        + " not a"
                        + " freshly synthesized default VerifyTableDefinition that would"
                        + " silently drop any exclude/comparer configuration a real constant"
                        + " carries.")
                .containsExactly(DefinitionsClass.CUSTOMER);
    }

    @Test
    void testFrom_classLevelDefinitionsClassAndMethodLevelVerify_methodLevelVerifyWinsWithoutThrowing()
            throws Exception
    {
        final DbUnitConfig config = ClassLevelDefinitionsClassWithMethodLevelVerify.class
                .getAnnotation(DbUnitConfig.class);
        final DbUnitExpected expected =
                method(ClassLevelDefinitionsClassWithMethodLevelVerify.class, "method")
                        .getAnnotation(DbUnitExpected.class);

        final AnnotatedTestConfiguration resolved = AnnotatedTestConfiguration.from(
                ClassLevelDefinitionsClassWithMethodLevelVerify.class, config, null, null, expected,
                null, null);

        assertThat(resolved.getVerifyTableDefinitions())
                .as("A method-level verify() must win over a class-level verify table"
                        + " definitions class rather than"
                        + " throwing the ambiguous-conflict exception meant for"
                        + " @DbUnitExpected's own verify()+verifyDefinitions() combination.")
                .extracting(VerifyTableDefinition::getTableName)
                .containsExactly("ACCOUNT");
    }

    // ---- @DbUnitConfig ----

    @Test
    void testFrom_properties_buildsPropertiesWithEveryNameValuePair()
    {
        final DbUnitConfig config = WithProperties.class.getAnnotation(DbUnitConfig.class);

        final AnnotatedTestConfiguration resolved = AnnotatedTestConfiguration
                .from(WithProperties.class, config, null, null, null, null, null);

        final Properties properties = resolved.getDatabaseConfigProperties();
        assertThat(properties)
                .as("Every @DbUnitProperty entry must be collected, under the long name"
                        + " DatabaseConfig knows the property by.")
                .containsEntry(DatabaseConfig.FEATURE_CASE_SENSITIVE_TABLE_NAMES, "true")
                .containsEntry(DatabaseConfig.PROPERTY_BATCH_SIZE, "50");
    }

    @Test
    void testFrom_duplicatePropertyName_throwsIllegalStateException()
    {
        final DbUnitConfig config =
                WithDuplicatePropertyName.class.getAnnotation(DbUnitConfig.class);

        assertThatThrownBy(() -> AnnotatedTestConfiguration
                .from(WithDuplicatePropertyName.class, config, null, null, null, null, null))
                        .as("Two @DbUnitProperty entries with the same name must be rejected"
                                + " rather than silently letting the later one win, matching"
                                + " every other duplicate-configuration check in this class.")
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessageContaining("batchSize");
    }

    @Test
    void testGetDatabaseConfigProperties_mutatingReturnedInstance_doesNotAffectLaterCalls()
    {
        final DbUnitConfig config = WithProperties.class.getAnnotation(DbUnitConfig.class);
        final AnnotatedTestConfiguration resolved = AnnotatedTestConfiguration
                .from(WithProperties.class, config, null, null, null, null, null);

        resolved.getDatabaseConfigProperties().setProperty("mutatedAfterReturn", "true");

        assertThat(resolved.getDatabaseConfigProperties())
                .as("getDatabaseConfigProperties() must return a defensive copy, like every"
                        + " other getter on this immutable configuration class - mutating a"
                        + " previously returned instance must not leak into this class's"
                        + " internal state or a later caller's copy.")
                .doesNotContainKey("mutatedAfterReturn");
    }

    @Test
    void testFrom_unknownPropertyName_throwsIllegalStateExceptionNamingIt()
    {
        final DbUnitConfig config =
                WithUnknownPropertyName.class.getAnnotation(DbUnitConfig.class);

        assertThatThrownBy(() -> AnnotatedTestConfiguration
                .from(WithUnknownPropertyName.class, config, null, null, null, null, null))
                        .as("A @DbUnitProperty name DatabaseConfig does not recognize (here a"
                                + " miscased 'batchsize') must be rejected up front, not"
                                + " silently dropped by setPropertiesByString() at test time.")
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessageContaining("batchsize")
                        .hasMessageContaining("@DbUnitConfig.properties()");
    }

    @Test
    void testFrom_failureHandlerConfigured_instantiatesAndReturnsIt()
    {
        final DbUnitConfig config = WithFailureHandler.class.getAnnotation(DbUnitConfig.class);

        final AnnotatedTestConfiguration result =
                AnnotatedTestConfiguration.from(WithFailureHandler.class, config, null, null,
                        null, null, null);

        assertThat(result.getFailureHandler())
                .as("@DbUnitConfig.failureHandler() must be reflectively instantiated and"
                        + " returned by getFailureHandler().")
                .isInstanceOf(DiffCollectingFailureHandler.class);
    }

    @Test
    void testFrom_failureHandlerWithoutNoArgConstructor_throwsIllegalStateException()
    {
        final DbUnitConfig config = WithBadFailureHandler.class.getAnnotation(DbUnitConfig.class);

        assertThatThrownBy(() -> AnnotatedTestConfiguration
                .from(WithBadFailureHandler.class, config, null, null, null, null, null))
                        .as("A class an attribute names with no accessible no-arg constructor"
                                + " must be rejected, naming the attribute.")
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessageContaining("DbUnitConfig.failureHandler")
                        .hasMessageContaining(NoNoArgFailureHandler.class.getName());
    }

    @Test
    void testFrom_noConfig_usesSensibleDefaults()
    {
        final AnnotatedTestConfiguration config = AnnotatedTestConfiguration
                .from(AnnotatedTestConfigurationTest.class, null, null, null, null, null, null);

        assertThat(config.getDatabaseTesterFactory())
                .as("No @DbUnitConfig must leave the tester factory unset.").isNull();
        assertThat(config.getFailureHandler())
                .as("No @DbUnitConfig must leave the failure handler unset.").isNull();
        assertThat(config.getPrepAndExpectedTestCaseClass())
                .as("The default PrepAndExpectedTestCase implementation must be"
                        + " DefaultPrepAndExpectedTestCase.")
                .isEqualTo(DefaultPrepAndExpectedTestCase.class);
    }

    // ---- test fixtures ----

    private static Method method(final Class<?> testClass, final String name) throws Exception
    {
        return testClass.getDeclaredMethod(name);
    }

    @Test
    void testFrom_prepAndExpectedDeclaredInDifferentClasses_resolveEachRelativeToItsOwnDeclaringClass()
    {
        final DbUnitPrep prep = DeclaresPrep.class.getAnnotation(DbUnitPrep.class);
        final DbUnitExpected expected = DeclaresExpected.class.getAnnotation(DbUnitExpected.class);

        // Classes of three different packages stand in for a base class declaring each
        // annotation; the nested fixtures here share this test's own package, so they could not
        // tell the three apart.
        final AnnotatedTestConfiguration config = AnnotatedTestConfiguration
                .from(DefaultDatabaseTester.class, DefaultDataSet.class, null, prep, null, expected,
                        null, null);

        assertThat(config.getPrepDataFiles())
                .as("The prep path is relative to the class declaring @DbUnitPrep.")
                .containsExactly("/org/dbunit/prep.xml");
        assertThat(config.getExpectedDataFiles())
                .as("The expected path is relative to the class declaring @DbUnitExpected, not"
                        + " to the prep's class or the test class.")
                .containsExactly("/org/dbunit/dataset/expected.xml");
    }

    @DbUnitPrep("prep.xml")
    static class DeclaresPrep
    {
    }

    @DbUnitExpected("expected.xml")
    static class DeclaresExpected
    {
    }

    @DbUnitSetUpOperation(DbUnitOperation.REFRESH)
    static class ClassLevelSetup
    {
        @DbUnitPrep("method.xml")
        void method()
        {
        }
    }

    @DbUnitSetUpOperation(DbUnitOperation.REFRESH)
    static class SetupOnly
    {
    }

    @DbUnitConfig(failureHandler = NoNoArgFailureHandler.class)
    static class WithBadFailureHandler
    {
    }

    static class NoNoArgFailureHandler extends DefaultFailureHandler
    {
        NoNoArgFailureHandler(final String unused)
        {
        }
    }

    @DbUnitConfig(failureHandler = DiffCollectingFailureHandler.class)
    static class SetsOnlyTheHandlerConfig
    {
    }

    @DbUnitConfig(dataFileLoader = FlatXmlDataFileLoader.class,
            properties = @DbUnitProperty(name = "batchSize", value = "50"))
    static class SetsLoaderAndPropertiesConfig
    {
    }

    @DbUnitConfig(dataFileLoader = FullXmlDataFileLoader.class)
    static class SetsOtherLoaderConfig
    {
    }

    @DbUnitConfig(dataFileLoader = CachingFileExtensionDataFileLoader.class)
    static class SetsCachingLoaderConfig
    {
    }

    @DbUnitConfig(failureHandler = DiffCollectingFailureHandler.class)
    static class WithFailureHandler
    {
    }

    @DbUnitConfig(dataSetBaseDir = "/dbunit/accounts/")
    @DbUnitPrep("prep.xml")
    static class WithBaseDir
    {
    }

    @DbUnitTearDownOperation(DbUnitOperation.DELETE_ALL)
    static class WithTearDown
    {
    }

    @DbUnitTearDownOperation(DbUnitOperation.NONE)
    static class WithNoneTearDown
    {
    }

    @DbUnitPrep({})
    static class WithEmptyPrep
    {
    }

    @DbUnitRowCountCheck
    static class WithBareRowCountCheck
    {
    }

    @DbUnitRowCountCheck(enabled = false)
    static class WithRowCountCheckDisabled
    {
    }

    @DbUnitRowCountCheck(exclude = "CLASS_TABLE")
    static class WithClassAndMethodRowCountCheck
    {
        @DbUnitRowCountCheck(exclude = "METHOD_TABLE")
        void method()
        {
        }
    }

    @DbUnitExpected(value = "expected.xml",
            verify = @DbUnitVerifyTable(value = "ACCOUNT", include = {}))
    static class WithEmptyInclude
    {
    }

    @DbUnitExpected(value = "expected.xml",
            verify = @DbUnitVerifyTable(value = "ACCOUNT",
                    include = {"ID", "BALANCE", "CREATED_TS"}, exclude = {"CREATED_TS"}))
    static class WithIncludeAndExclude
    {
    }

    @DbUnitExpected(value = "expected.xml",
            verify = @DbUnitVerifyTable(value = "ACCOUNT",
                    columnComparers = @DbUnitColumnComparer(column = "BALANCE",
                            comparer = IsActualGreaterThanExpectedValueComparer.class)))
    static class WithColumnComparer
    {
    }

    @DbUnitExpected(value = "expected.xml",
            verify = @DbUnitVerifyTable(value = "ACCOUNT", sortOnFilteredColumnsOnly = true))
    static class WithSortOnFilteredColumnsOnly
    {
    }

    @DbUnitExpected(value = "expected.xml",
            verify = @DbUnitVerifyTable(value = "ACCOUNT",
                    columnComparers = @DbUnitColumnComparer(column = "POSTED_TS",
                            comparer = WithinOneMinuteNewer.class)))
    static class WithToleranceComparerSubclass
    {
    }

    public static class WithinOneMinuteNewer
            extends IsActualWithinToleranceOfExpectedTimestampValueComparer
    {
        public WithinOneMinuteNewer()
        {
            super(0, 60_000);
        }
    }

    @DbUnitExpected(value = "expected.xml",
            verify = @DbUnitVerifyTable(value = "ACCOUNT",
                    columnComparers = {
                            @DbUnitColumnComparer(column = "BALANCE",
                                    comparer = IsActualGreaterThanExpectedValueComparer.class),
                            @DbUnitColumnComparer(column = "BALANCE",
                                    comparer = IsActualGreaterThanExpectedValueComparer.class)}))
    static class WithDuplicateColumnComparer
    {
    }

    @DbUnitExpected(value = "expected.xml",
            verify = @DbUnitVerifyTable(value = "ACCOUNT",
                    columnComparers = {
                            @DbUnitColumnComparer(column = "BALANCE",
                                    comparer = IsActualGreaterThanExpectedValueComparer.class),
                            @DbUnitColumnComparer(column = "balance",
                                    comparer = IsActualGreaterThanExpectedValueComparer.class)}))
    static class WithColumnComparersDifferingOnlyInCase
    {
    }

    @DbUnitExpected(value = "expected.xml",
            verify = {@DbUnitVerifyTable("ACCOUNT"), @DbUnitVerifyTable("ACCOUNT")})
    static class WithDuplicateVerifyTable
    {
    }

    @DbUnitExpected(value = "expected.xml",
            verify = @DbUnitVerifyTable(value = "ACCOUNT",
                    defaultComparer = IsActualWithinToleranceOfExpectedTimestampValueComparer.class))
    static class WithBadComparer
    {
    }

    @DbUnitExpected(value = "expected.xml",
            verify = @DbUnitVerifyTable(value = "ACCOUNT",
                    defaultComparer = ThrowingComparer.class))
    static class WithThrowingComparer
    {
    }

    static class ThrowingComparer implements ValueComparer
    {
        ThrowingComparer()
        {
            throw new RuntimeException("boom");
        }

        @Override
        public String compare(final ITable expectedTable, final ITable actualTable,
                final int rowNum, final String columnName, final DataType dataType,
                final Object expectedValue, final Object actualValue)
        {
            return null;
        }
    }

    @DbUnitExpected(value = "expected.xml", verifyTables = {"ACCOUNT", "CUSTOMER"})
    static class WithVerifyTablesOnly
    {
    }

    @DbUnitExpected(value = "expected.xml", verifyTables = {"ACCOUNT", "ACCOUNT"})
    static class WithDuplicateVerifyTablesEntry
    {
    }

    @DbUnitExpected("expected.xml")
    static class NoVerifyDeclared
    {
    }

    @DbUnitExpected(value = "expected.xml",
            verify = @DbUnitVerifyTable("ACCOUNT"), verifyTables = "ACCOUNT")
    static class WithVerifyAndVerifyTables
    {
    }

    @DbUnitConfig(verifyDefinitions = AccountOnly.class)
    static class AccountOnlyDefinitionsClass
    {
        @DbUnitExpected("expected.xml")
        void method()
        {
        }
    }

    static class AccountOnly
    {
        public static final VerifyTableDefinition ACCOUNT = DefinitionsClass.ACCOUNT;
    }

    @DbUnitConfig(verifyDefinitions = {DefinitionsClass.class, AuditOnly.class})
    static class AuditDefinitionsClass
    {
        @DbUnitExpected("expected.xml")
        void method()
        {
        }
    }

    static class AuditOnly
    {
        public static final VerifyTableDefinition AUDIT =
                new VerifyTableDefinition("AUDIT", (String[]) null);
    }

    @DbUnitConfig(verifyDefinitions = DefinitionsClass.class)
    static class ClassLevelDefinitionsClass
    {
        @DbUnitExpected("expected.xml")
        void method()
        {
        }
    }

    static class DefinitionsClass
    {
        public static final VerifyTableDefinition ACCOUNT =
                new VerifyTableDefinition("ACCOUNT", (String[]) null);
        public static final VerifyTableDefinition CUSTOMER =
                new VerifyTableDefinition("CUSTOMER", (String[]) null);
    }

    @DbUnitConfig(verifyDefinitions = DefinitionsClass.class)
    static class ClassLevelDefinitionsClassNarrowedByMethodVerifyTables
    {
        @DbUnitExpected(value = "expected.xml", verifyTables = "CUSTOMER")
        void method()
        {
        }
    }

    @DbUnitConfig(verifyDefinitions = DefinitionsClass.class)
    static class ClassLevelDefinitionsClassWithMethodLevelVerify
    {
        @DbUnitExpected(value = "expected.xml", verify = @DbUnitVerifyTable("ACCOUNT"))
        void method()
        {
        }
    }

    @DbUnitConfig(properties = {
            @DbUnitProperty(name = "caseSensitiveTableNames", value = "true"),
            @DbUnitProperty(name = "batchSize", value = "50")})
    static class WithProperties
    {
    }

    @DbUnitConfig(properties = {
            @DbUnitProperty(name = "batchSize", value = "50"),
            @DbUnitProperty(name = "batchSize", value = "999")})
    static class WithDuplicatePropertyName
    {
    }

    @DbUnitConfig(properties = @DbUnitProperty(name = "batchsize", value = "50"))
    static class WithUnknownPropertyName
    {
    }

}
