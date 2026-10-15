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
package org.dbunit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.assertj.core.api.Assertions.tuple;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import org.dbunit.assertion.DbComparisonFailure;
import org.dbunit.database.MockDatabaseConnection;
import org.dbunit.database.rowcount.RowCountDifference;
import org.dbunit.database.rowcount.UnexpectedRowCountException;
import org.dbunit.dataset.IDataSet;
import org.dbunit.util.fileloader.DataFileLoader;
import org.dbunit.util.fileloader.FlatXmlDataFileLoader;
import org.junit.jupiter.api.Test;

/**
 * Tests {@link MultiDataSourcePrepAndExpectedTestCase}, using recording/stub
 * {@link PrepAndExpectedTestCase} delegates instead of real database connections - the
 * orchestration this class adds (wiring, fan-out, ordering, and failure aggregation) does not
 * depend on any one delegate's own database behavior, which is already covered at the
 * {@link DefaultPrepAndExpectedTestCase} level. {@link MultiDataSourcePrepAndExpectedTestCaseIT}
 * covers the same class end to end against real databases.
 *
 * @since 3.6.0
 */
class MultiDataSourcePrepAndExpectedTestCaseTest
{
    // ---- construction / assembly ----

    @Test
    void testBuilder_dataSourcesAdded_wiresThemInCallOrder()
    {
        final RecordingTestCase catalog = new RecordingTestCase("catalog", new ArrayList<>());
        final RecordingTestCase orders = new RecordingTestCase("orders", new ArrayList<>());

        final MultiDataSourcePrepAndExpectedTestCase testCase =
                MultiDataSourcePrepAndExpectedTestCase.builder().add("catalog", catalog)
                        .add("orders", orders).build();

        assertThat(testCase.getDataSourceNames())
                .as("The builder must wire the data sources in the order they were added.")
                .containsExactly("catalog", "orders");
        assertThat(testCase.getTestCase("orders"))
                .as("Each name must map to the delegate added under it.").isSameAs(orders);
    }

    @Test
    void testGetTestCase_unwiredDataSourceName_throwsIllegalArgumentException()
    {
        final MultiDataSourcePrepAndExpectedTestCase testCase =
                MultiDataSourcePrepAndExpectedTestCase.builder()
                        .add("catalog", new RecordingTestCase("catalog", new ArrayList<>()))
                        .build();

        assertThatThrownBy(() -> testCase.getTestCase("orders"))
                .as("Asking for a data source that is not wired must fail with a message that"
                        + " names it, not return null.")
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("This test case has no data source named 'orders'; it has"
                        + " [catalog].");
    }

    @Test
    void testBuilder_addAllWithLinkedHashMap_wiresInMapIterationOrder()
    {
        final Map<String, PrepAndExpectedTestCase> more = new LinkedHashMap<>();
        more.put("inventory", new RecordingTestCase("inventory", new ArrayList<>()));
        more.put("audit", new RecordingTestCase("audit", new ArrayList<>()));

        final MultiDataSourcePrepAndExpectedTestCase testCase =
                MultiDataSourcePrepAndExpectedTestCase.builder()
                        .add("catalog", new RecordingTestCase("catalog", new ArrayList<>()))
                        .addAll(more).build();

        assertThat(testCase.getDataSourceNames())
                .as("addAll must wire the entries after the ones added before it, in the given"
                        + " map's iteration order.")
                .containsExactly("catalog", "inventory", "audit");
    }

    @Test
    void testBuilder_duplicateDataSourceName_throwsIllegalArgumentException()
    {
        final MultiDataSourcePrepAndExpectedTestCase.Builder builder =
                MultiDataSourcePrepAndExpectedTestCase.builder().add("catalog",
                        new RecordingTestCase("catalog", new ArrayList<>()));
        final IDatabaseTester tester = new DefaultDatabaseTester(new MockDatabaseConnection());

        assertThatThrownBy(() -> builder.add("catalog",
                new RecordingTestCase("catalog-2", new ArrayList<>())))
                .as("Adding a second delegate under an already-wired data source name must"
                        + " throw.")
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> builder.add("catalog", tester))
                .as("Adding a tester under an already-wired data source name must throw.")
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("This builder already has a data source named 'catalog'.");
    }

    @Test
    void testBuilder_nullOrBlankNameOrNullDelegateOrNullTester_throwsIllegalArgumentException()
    {
        final MultiDataSourcePrepAndExpectedTestCase.Builder builder =
                MultiDataSourcePrepAndExpectedTestCase.builder();
        final RecordingTestCase delegate = new RecordingTestCase("x", new ArrayList<>());
        final IDatabaseTester tester = new DefaultDatabaseTester(new MockDatabaseConnection());

        assertThatThrownBy(() -> builder.add(null, delegate))
                .as("A null data source name must throw.")
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> builder.add("   ", tester))
                .as("A blank data source name must throw.")
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> builder.add("catalog", (PrepAndExpectedTestCase) null))
                .as("A null delegate must throw.").isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> builder.add("catalog", (IDatabaseTester) null))
                .as("A null tester must throw.").isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> builder.addAll(null))
                .as("A null map must throw.").isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void testBuilder_nothingAdded_throwsIllegalArgumentException()
    {
        final MultiDataSourcePrepAndExpectedTestCase.Builder builder =
                MultiDataSourcePrepAndExpectedTestCase.builder();

        assertThatThrownBy(builder::build)
                .as("An instance without a data source can do nothing, so building one must"
                        + " fail at once rather than at the first preTest.")
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("build() needs at least one data source: call add() or addAll()"
                        + " first.");
    }

    @Test
    void testBuilder_testerAddedWithoutLoaderOrFlag_wrapsItWithTheDefaultLoaderAndClosing()
    {
        final IDatabaseTester tester = new DefaultDatabaseTester(new MockDatabaseConnection());

        final MultiDataSourcePrepAndExpectedTestCase testCase =
                MultiDataSourcePrepAndExpectedTestCase.builder().add("catalog", tester).build();

        final DefaultPrepAndExpectedTestCase wrapped =
                (DefaultPrepAndExpectedTestCase) testCase.getTestCase("catalog");
        assertThat(wrapped.getDatabaseTester()).as("The wrapped test case drives the tester.")
                .isSameAs(tester);
        assertThat(wrapped.getDataFileLoader())
                .as("Without a loader, the test case reads flat XML files.")
                .isExactlyInstanceOf(FlatXmlDataFileLoader.class);
        assertThat(wrapped.isCloseConnectionAfterTest())
                .as("Without a flag, the connection is closed after each test.").isTrue();
    }

    @Test
    void testBuilder_loaderAndFlagSetAfterTesterAdded_theWrappedTestCasesGetThem()
    {
        final IDatabaseTester catalogTester =
                new DefaultDatabaseTester(new MockDatabaseConnection());
        final IDatabaseTester ordersTester =
                new DefaultDatabaseTester(new MockDatabaseConnection());
        final DataFileLoader loader = new FlatXmlDataFileLoader();

        final MultiDataSourcePrepAndExpectedTestCase testCase =
                MultiDataSourcePrepAndExpectedTestCase.builder().add("catalog", catalogTester)
                        .add("orders", ordersTester).dataFileLoader(loader)
                        .closeConnectionAfterTest(false).build();

        for (final String name : testCase.getDataSourceNames())
        {
            final DefaultPrepAndExpectedTestCase wrapped =
                    (DefaultPrepAndExpectedTestCase) testCase.getTestCase(name);
            assertThat(wrapped.getDataFileLoader())
                    .as("The loader set after the tester was added must reach '" + name + "'.")
                    .isSameAs(loader);
            assertThat(wrapped.isCloseConnectionAfterTest())
                    .as("The flag set after the tester was added must reach '" + name + "'.")
                    .isFalse();
        }
    }

    @Test
    void testBuilder_changedAfterBuild_doesNotAffectTheBuiltInstance()
    {
        final MultiDataSourcePrepAndExpectedTestCase.Builder builder =
                MultiDataSourcePrepAndExpectedTestCase.builder().add("catalog",
                        new RecordingTestCase("catalog", new ArrayList<>()));
        final MultiDataSourcePrepAndExpectedTestCase testCase = builder.build();

        builder.add("orders", new RecordingTestCase("orders", new ArrayList<>()));

        assertThat(testCase.getDataSourceNames())
                .as("A built instance is fully wired and fixed: the builder's later additions"
                        + " must not reach it.")
                .containsExactly("catalog");
    }

    @Test
    void testConstructor_linkedHashMap_wiresInMapIterationOrder()
    {
        final Map<String, PrepAndExpectedTestCase> seed = new LinkedHashMap<>();
        seed.put("orders", new RecordingTestCase("orders", new ArrayList<>()));
        seed.put("catalog", new RecordingTestCase("catalog", new ArrayList<>()));

        final MultiDataSourcePrepAndExpectedTestCase testCase =
                new MultiDataSourcePrepAndExpectedTestCase(seed);

        assertThat(testCase.getDataSourceNames())
                .as("The Map constructor must wire data sources in the given map's iteration"
                        + " order.")
                .containsExactly("orders", "catalog");
    }

    @Test
    void testConstructor_mutatingTheSourceMapAfterwards_doesNotAffectTheWrapper()
    {
        final Map<String, PrepAndExpectedTestCase> seed = new LinkedHashMap<>();
        seed.put("catalog", new RecordingTestCase("catalog", new ArrayList<>()));

        final MultiDataSourcePrepAndExpectedTestCase testCase =
                new MultiDataSourcePrepAndExpectedTestCase(seed);
        seed.put("orders", new RecordingTestCase("orders", new ArrayList<>()));

        assertThat(testCase.getDataSourceNames())
                .as("The constructor must defensively copy the source map, so mutating it"
                        + " afterward does not affect this instance.")
                .containsExactly("catalog");
    }

    @Test
    void testConstructor_nullOrEmptyMapOrNullOrBlankKeyOrNullDelegate_throws()
    {
        assertThatThrownBy(() -> new MultiDataSourcePrepAndExpectedTestCase(null))
                .as("A null seed map must throw.").isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(
                () -> new MultiDataSourcePrepAndExpectedTestCase(new LinkedHashMap<>()))
                .as("An empty seed map must throw: an instance without a data source can do"
                        + " nothing.")
                .isInstanceOf(IllegalArgumentException.class);

        final Map<String, PrepAndExpectedTestCase> nullKey = new LinkedHashMap<>();
        nullKey.put(null, new RecordingTestCase("x", new ArrayList<>()));
        assertThatThrownBy(() -> new MultiDataSourcePrepAndExpectedTestCase(nullKey))
                .as("A null data source name in the seed map must throw.")
                .isInstanceOf(IllegalArgumentException.class);

        final Map<String, PrepAndExpectedTestCase> blankKey = new LinkedHashMap<>();
        blankKey.put("   ", new RecordingTestCase("x", new ArrayList<>()));
        assertThatThrownBy(() -> new MultiDataSourcePrepAndExpectedTestCase(blankKey))
                .as("A blank data source name in the seed map must throw.")
                .isInstanceOf(IllegalArgumentException.class);

        final Map<String, PrepAndExpectedTestCase> nullDelegate = new LinkedHashMap<>();
        nullDelegate.put("catalog", null);
        assertThatThrownBy(() -> new MultiDataSourcePrepAndExpectedTestCase(nullDelegate))
                .as("A null delegate in the seed map must throw.")
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void testPreTest_wiredViaMapOf_stillRunsEveryDataSource() throws Exception
    {
        final RecordingTestCase catalog = new RecordingTestCase("catalog", new ArrayList<>());
        final RecordingTestCase orders = new RecordingTestCase("orders", new ArrayList<>());
        // a HashMap's iteration order is unspecified, standing in here for a Java 9+ caller's
        // Map.of(...) - this module's own sources build at Java 8 (pom.xml release=8), so this
        // test cannot literally call Map.of(...) itself
        final Map<String, PrepAndExpectedTestCase> unordered = new HashMap<>();
        unordered.put("catalog", catalog);
        unordered.put("orders", orders);
        final MultiDataSourcePrepAndExpectedTestCase testCase =
                new MultiDataSourcePrepAndExpectedTestCase(unordered);

        testCase.preTest(map("catalog", someData(), "orders", someData()));
        testCase.postTest(true);

        assertThat(catalog.touched)
                .as("Every wired data source must run regardless of the source map's"
                        + " (unspecified) iteration order.")
                .isTrue();
        assertThat(orders.touched)
                .as("Every wired data source must run regardless of the source map's"
                        + " (unspecified) iteration order.")
                .isTrue();
    }

    // ---- lifecycle ----

    @Test
    void testPreTest_mapHasUnknownDataSourceKey_throwsBeforeAnyDelegateTouched()
    {
        final RecordingTestCase catalog = new RecordingTestCase("catalog", new ArrayList<>());
        final MultiDataSourcePrepAndExpectedTestCase testCase =
                MultiDataSourcePrepAndExpectedTestCase.builder().add("catalog", catalog).build();

        assertThatThrownBy(
                () -> testCase.preTest(map("catalog", someData(), "bogus", someData())))
                .as("An unknown data source key must throw, naming where the wrong name is"
                        + " and the names this test case has.")
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("dataByDataSourceName names data sources that this test case does"
                        + " not have: [bogus]. It has [catalog].");
        assertThat(catalog.touched)
                .as("The wired (known) delegate must not be touched when the same call also"
                        + " contains an unknown data source key.")
                .isFalse();
    }

    @Test
    void testPreTest_oneDelegateUnderTwoInvolvedNames_throwsNamingBothBeforeAnyDelegateIsTouched()
    {
        final List<String> callLog = new ArrayList<>();
        final RecordingTestCase shared = new RecordingTestCase("shared", callLog);
        final RecordingTestCase orders = new RecordingTestCase("orders", callLog);
        final MultiDataSourcePrepAndExpectedTestCase testCase =
                MultiDataSourcePrepAndExpectedTestCase.builder().add("orders", orders)
                        .add("a", shared).add("b", shared).build();

        final Throwable thrown = catchThrowable(() -> testCase
                .preTest(map("orders", someData(), "a", someData(), "b", someData())));

        assertThat(thrown).as("A delegate holds one run's data, so two names for it must throw.")
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Data sources \"a\" and \"b\" share one test case, which holds the"
                        + " data of one run, so the data of \"b\" would replace that of \"a\"."
                        + " Give each data source its own test case, or its own tester with"
                        + " add(name, tester).");
        assertThat(callLog)
                .as("No delegate may be touched, not even the one before the shared pair.")
                .isEmpty();
    }

    @Test
    void testPreTest_oneDelegateUnderTwoNamesOnlyOneInvolved_setsItUp() throws Exception
    {
        final List<String> callLog = new ArrayList<>();
        final RecordingTestCase shared = new RecordingTestCase("shared", callLog);
        final MultiDataSourcePrepAndExpectedTestCase testCase =
                MultiDataSourcePrepAndExpectedTestCase.builder().add("a", shared)
                        .add("b", shared).build();

        testCase.preTest(map("b", someData()));
        testCase.postTest(true);

        assertThat(callLog).as("Two names for one delegate are aliases when only one is involved.")
                .containsExactly("shared:preTest", "shared:postTest(true)");
    }

    @Test
    void testPreTest_secondCallRejectedWhileARunIsActive_postTestStillTearsDownTheActiveRun()
            throws Exception
    {
        final List<String> callLog = new ArrayList<>();
        final RecordingTestCase catalog = new RecordingTestCase("catalog", callLog);
        final MultiDataSourcePrepAndExpectedTestCase testCase =
                MultiDataSourcePrepAndExpectedTestCase.builder().add("catalog", catalog).build();
        testCase.preTest(map("catalog", someData()));

        assertThatThrownBy(
                () -> testCase.preTest(map("catalog", someData(), "bogus", someData())))
                .as("An unknown data source key must throw.")
                .isInstanceOf(IllegalArgumentException.class);
        testCase.postTest(false);

        assertThat(callLog)
                .as("The rejected call must not forget the data sources the active run set up,"
                        + " or they are never torn down.")
                .containsExactly("catalog:preTest", "catalog:postTest(false)");
    }

    @Test
    void testPreTest_runActive_throwsIllegalStateExceptionAndKeepsTheActiveRun() throws Exception
    {
        final List<String> callLog = new ArrayList<>();
        final RecordingTestCase catalog = new RecordingTestCase("catalog", callLog);
        final RecordingTestCase orders = new RecordingTestCase("orders", callLog);
        final MultiDataSourcePrepAndExpectedTestCase testCase =
                MultiDataSourcePrepAndExpectedTestCase.builder().add("catalog", catalog)
                        .add("orders", orders).build();
        testCase.preTest(map("catalog", someData(), "orders", someData()));

        final Throwable thrown = catchThrowable(() -> testCase.preTest(map("catalog", someData())));
        testCase.postTest(false);

        assertThat(thrown)
                .as("A second preTest during an active run would set the delegates up again"
                        + " without tearing the first run down, so it must throw, naming the"
                        + " active data sources.")
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("[catalog, orders]")
                .hasMessageContaining("postTest(boolean)");
        assertThat(callLog)
                .as("The rejected call touches no delegate, and postTest still tears down the"
                        + " active run.")
                .containsExactly("catalog:preTest", "orders:preTest", "orders:postTest(false)",
                        "catalog:postTest(false)");
    }

    @Test
    void testPreTest_dataSourceMappedToNull_throwsBeforeAnyDelegateTouched()
    {
        final RecordingTestCase catalog = new RecordingTestCase("catalog", new ArrayList<>());
        final RecordingTestCase orders = new RecordingTestCase("orders", new ArrayList<>());
        final MultiDataSourcePrepAndExpectedTestCase testCase = MultiDataSourcePrepAndExpectedTestCase
                .builder().add("catalog", catalog).add("orders", orders).build();

        assertThatThrownBy(
                () -> testCase.preTest(map("catalog", someData(), "orders", null)))
                .as("A wired data source explicitly mapped to null must throw, not be silently"
                        + " skipped like an absent key or NONE would be.")
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(catalog.touched)
                .as("No delegate may be touched when the data map is rejected.")
                .isFalse();
    }

    @Test
    void testPreTest_dataSourceAbsentFromMap_thatDelegateIsNeverTouched() throws Exception
    {
        final RecordingTestCase catalog = new RecordingTestCase("catalog", new ArrayList<>());
        final RecordingTestCase orders = new RecordingTestCase("orders", new ArrayList<>());
        final MultiDataSourcePrepAndExpectedTestCase testCase = MultiDataSourcePrepAndExpectedTestCase
                .builder().add("catalog", catalog).add("orders", orders).build();

        testCase.preTest(map("catalog", someData()));

        assertThat(catalog.touched).as("A data source present in the data map must be touched.")
                .isTrue();
        assertThat(orders.touched)
                .as("A wired data source absent from the data map must never be touched.")
                .isFalse();
    }

    @Test
    void testPreTest_dataSourceMappedToNONE_thatDelegateIsNeverTouched() throws Exception
    {
        final RecordingTestCase catalog = new RecordingTestCase("catalog", new ArrayList<>());
        final RecordingTestCase orders = new RecordingTestCase("orders", new ArrayList<>());
        final MultiDataSourcePrepAndExpectedTestCase testCase = MultiDataSourcePrepAndExpectedTestCase
                .builder().add("catalog", catalog).add("orders", orders).build();

        testCase.preTest(map("catalog", someData(), "orders", PrepAndExpectedTestData.NONE));

        assertThat(orders.touched)
                .as("A data source mapped to the exact NONE instance must never be touched.")
                .isFalse();
    }

    @Test
    void testPreTest_dataSourceMappedToAnEmptyButDistinctInstance_thatDelegateIsStillTouched()
            throws Exception
    {
        final RecordingTestCase catalog = new RecordingTestCase("catalog", new ArrayList<>());
        final MultiDataSourcePrepAndExpectedTestCase testCase =
                MultiDataSourcePrepAndExpectedTestCase.builder().add("catalog", catalog).build();
        final PrepAndExpectedTestData emptyButDistinct = someData();
        assertThat(emptyButDistinct)
                .as("Sanity check: the empty bundle must be content-equal to NONE for this test"
                        + " to actually prove the == check rather than the equals() contract.")
                .isEqualTo(PrepAndExpectedTestData.NONE);

        testCase.preTest(map("catalog", emptyButDistinct));

        assertThat(catalog.touched)
                .as("A data source mapped to a content-equal-but-distinct empty bundle must"
                        + " still be touched; only the literal NONE instance means skip.")
                .isTrue();
    }

    @Test
    void testPreTest_threeInvolvedDataSources_setsUpEachInDeclaredOrder() throws Exception
    {
        final List<String> callLog = new ArrayList<>();
        final RecordingTestCase catalog = new RecordingTestCase("catalog", callLog);
        final RecordingTestCase orders = new RecordingTestCase("orders", callLog);
        final RecordingTestCase inventory = new RecordingTestCase("inventory", callLog);
        final MultiDataSourcePrepAndExpectedTestCase testCase = MultiDataSourcePrepAndExpectedTestCase
                .builder().add("catalog", catalog).add("orders", orders)
                .add("inventory", inventory).build();

        testCase.preTest(map("catalog", someData(), "orders", someData(), "inventory",
                someData()));

        assertThat(callLog).as("The three involved data sources must be set up in declared"
                + " order.")
                .containsExactly("catalog:preTest", "orders:preTest", "inventory:preTest");
    }

    @Test
    void testPreTest_laterDataSourceSetupThrows_rollsBackEarlierAndFailingDelegateViaPostTestFalse()
    {
        final List<String> callLog = new ArrayList<>();
        final RecordingTestCase catalog = new RecordingTestCase("catalog", callLog);
        final RecordingTestCase orders = new RecordingTestCase("orders", callLog);
        orders.failOnPreTest(new RuntimeException("orders setup failed"));
        final MultiDataSourcePrepAndExpectedTestCase testCase = MultiDataSourcePrepAndExpectedTestCase
                .builder().add("catalog", catalog).add("orders", orders).build();

        assertThatThrownBy(
                () -> testCase.preTest(map("catalog", someData(), "orders", someData())))
                .isInstanceOf(RuntimeException.class);

        assertThat(callLog)
                .as("Every data source set up so far - the earlier one, and the one whose own"
                        + " preTest just failed - must be rolled back via postTest(false), in"
                        + " reverse order, not a bare cleanupData().")
                .containsExactly("catalog:preTest", "orders:preTest", "orders:postTest(false)",
                        "catalog:postTest(false)");
    }

    @Test
    void testPreTest_laterDataSourceSetupThrows_rethrowsTheSetupFailureItselfWithRollbackSuppressed()
    {
        final RecordingTestCase catalog = new RecordingTestCase("catalog", new ArrayList<>());
        final RuntimeException rollbackFailure = new RuntimeException("catalog rollback failed");
        catalog.failOnPostTest(rollbackFailure);
        final RecordingTestCase orders = new RecordingTestCase("orders", new ArrayList<>());
        final RuntimeException setupFailure = new RuntimeException("orders setup failed");
        orders.failOnPreTest(setupFailure);
        final MultiDataSourcePrepAndExpectedTestCase testCase = MultiDataSourcePrepAndExpectedTestCase
                .builder().add("catalog", catalog).add("orders", orders).build();

        final Throwable thrown = catchThrowable(
                () -> testCase.preTest(map("catalog", someData(), "orders", someData())));

        assertThat(thrown).as("preTest(...) must rethrow the real setup failure itself, not a"
                + " wrapper.").isSameAs(setupFailure);
        assertThat(thrown.getSuppressed())
                .as("The setup failure must carry a label naming its data source and the"
                        + " preTest phase, then each rollback failure, labelled with the data"
                        + " source it came from.")
                .extracting(Throwable::getMessage, Throwable::getCause)
                .containsExactly(tuple("Data source orders failed in preTest.", null),
                        tuple("Data source catalog failed in cleanupData.", rollbackFailure));
    }

    @Test
    void testPreTest_laterDataSourceSetupThrows_labelsTheSetupFailureWithItsDataSource()
    {
        final RecordingTestCase catalog = new RecordingTestCase("catalog", new ArrayList<>());
        final RecordingTestCase orders = new RecordingTestCase("orders", new ArrayList<>());
        final RuntimeException setupFailure = new RuntimeException("orders setup failed");
        orders.failOnPreTest(setupFailure);
        final MultiDataSourcePrepAndExpectedTestCase testCase = MultiDataSourcePrepAndExpectedTestCase
                .builder().add("catalog", catalog).add("orders", orders).build();

        final Throwable thrown = catchThrowable(
                () -> testCase.preTest(map("catalog", someData(), "orders", someData())));

        assertThat(thrown).as("preTest(...) must rethrow the real setup failure itself, not a"
                + " wrapper.").isSameAs(setupFailure);
        assertThat(thrown.getSuppressed())
                .as("The setup failure must carry exactly one label, naming the data source that"
                        + " failed and the preTest phase, with no cause.")
                .extracting(Throwable::getMessage, Throwable::getCause)
                .containsExactly(tuple("Data source orders failed in preTest.", null));
    }

    @Test
    void testPreTest_firstDataSourceSetupThrows_labelsTheSetupFailureWithItsDataSource()
    {
        final RecordingTestCase catalog = new RecordingTestCase("catalog", new ArrayList<>());
        final RuntimeException setupFailure = new RuntimeException("catalog setup failed");
        catalog.failOnPreTest(setupFailure);
        final RecordingTestCase orders = new RecordingTestCase("orders", new ArrayList<>());
        final MultiDataSourcePrepAndExpectedTestCase testCase = MultiDataSourcePrepAndExpectedTestCase
                .builder().add("catalog", catalog).add("orders", orders).build();

        final Throwable thrown = catchThrowable(
                () -> testCase.preTest(map("catalog", someData(), "orders", someData())));

        assertThat(thrown).as("preTest(...) must rethrow the real setup failure itself, not a"
                + " wrapper.").isSameAs(setupFailure);
        assertThat(thrown.getSuppressed())
                .as("The first data source's setup failure must be labelled too, with nothing"
                        + " else to roll back.")
                .extracting(Throwable::getMessage, Throwable::getCause)
                .containsExactly(tuple("Data source catalog failed in preTest.", null));
    }

    @Test
    void testPreTest_setupFailureIsAnError_staysTheSameErrorWithTheLabelSuppressed()
    {
        final RecordingTestCase orders = new RecordingTestCase("orders", new ArrayList<>());
        final AssertionError setupFailure = new AssertionError("orders setup failed");
        orders.failOnPreTest(setupFailure);
        final MultiDataSourcePrepAndExpectedTestCase testCase = MultiDataSourcePrepAndExpectedTestCase
                .builder().add("orders", orders).build();

        final Throwable thrown = catchThrowable(
                () -> testCase.preTest(map("orders", someData())));

        assertThat(thrown).as("An Error from a delegate's preTest must stay that same Error.")
                .isSameAs(setupFailure);
        assertThat(thrown.getSuppressed())
                .as("An Error takes the label as a suppressed exception like any failure.")
                .extracting(Throwable::getMessage)
                .containsExactly("Data source orders failed in preTest.");
    }

    @Test
    void testPreTest_rollbackFailureIsTheSameInstanceAsTheSetupFailure_skipsItButStillSuppressesADistinctOne()
    {
        final RecordingTestCase catalog = new RecordingTestCase("catalog", new ArrayList<>());
        final RuntimeException catalogRollbackFailure =
                new RuntimeException("catalog rollback failed");
        catalog.failOnPostTest(catalogRollbackFailure);
        final RecordingTestCase orders = new RecordingTestCase("orders", new ArrayList<>());
        final RuntimeException setupFailure = new RuntimeException("orders setup failed");
        orders.failOnPreTest(setupFailure);
        orders.failOnPostTest(setupFailure);
        final MultiDataSourcePrepAndExpectedTestCase testCase = MultiDataSourcePrepAndExpectedTestCase
                .builder().add("catalog", catalog).add("orders", orders).build();

        final Throwable thrown = catchThrowable(
                () -> testCase.preTest(map("catalog", someData(), "orders", someData())));

        assertThat(thrown).as("preTest(...) must still rethrow the real setup failure itself.")
                .isSameAs(setupFailure);
        assertThat(thrown.getSuppressed())
                .as("orders' own rollback failure is the exact same instance as the setup"
                        + " failure and must be skipped rather than self-suppressed, but"
                        + " catalog's distinct rollback failure must still be attached - proving"
                        + " the self-suppression guard does not stop the rollback loop early.")
                .extracting(Throwable::getCause)
                .containsExactly(null, catalogRollbackFailure);
    }

    @Test
    void testRunTest_threeDataSources_runsTestStepsExactlyOnce() throws Exception
    {
        final RecordingTestCase catalog = new RecordingTestCase("catalog", new ArrayList<>());
        final RecordingTestCase orders = new RecordingTestCase("orders", new ArrayList<>());
        final RecordingTestCase inventory = new RecordingTestCase("inventory", new ArrayList<>());
        final MultiDataSourcePrepAndExpectedTestCase testCase = MultiDataSourcePrepAndExpectedTestCase
                .builder().add("catalog", catalog).add("orders", orders)
                .add("inventory", inventory).build();
        final AtomicInteger stepRunCount = new AtomicInteger();

        testCase.runTest(
                map("catalog", someData(), "orders", someData(), "inventory", someData()),
                () -> stepRunCount.incrementAndGet());

        assertThat(stepRunCount).as("The test steps must run exactly once.").hasValue(1);
    }

    @Test
    void testRunTest_afterPreTest_throwsIllegalStateExceptionBeforeAnyDelegateIsTouched()
            throws Exception
    {
        final List<String> callLog = new ArrayList<>();
        final RecordingTestCase catalog = new RecordingTestCase("catalog", callLog);
        final MultiDataSourcePrepAndExpectedTestCase testCase =
                MultiDataSourcePrepAndExpectedTestCase.builder().add("catalog", catalog).build();
        testCase.preTest(map("catalog", someData()));
        final AtomicInteger stepRunCount = new AtomicInteger();

        final Throwable thrown = catchThrowable(() -> testCase.runTest(map("catalog", someData()),
                () -> stepRunCount.incrementAndGet()));

        assertThat(thrown).as("runTest calls preTest itself, so it must not follow a preTest.")
                .isInstanceOf(IllegalStateException.class);
        assertThat(stepRunCount).as("The test steps must not run.").hasValue(0);
        assertThat(callLog).as("No delegate may be touched again.")
                .containsExactly("catalog:preTest");
    }

    @Test
    void testRunTest_testStepsThrow_rethrowsTheStepExceptionItselfNotAWrapper()
    {
        final RecordingTestCase catalog = new RecordingTestCase("catalog", new ArrayList<>());
        final MultiDataSourcePrepAndExpectedTestCase testCase =
                MultiDataSourcePrepAndExpectedTestCase.builder().add("catalog", catalog).build();
        final RuntimeException stepFailure = new RuntimeException("step failed");

        final Throwable thrown = catchThrowable(() -> testCase.runTest(map("catalog", someData()),
                () -> {
                    throw stepFailure;
                }));

        assertThat(thrown).as("runTest(...) must rethrow the step exception itself, not a"
                + " wrapper.").isSameAs(stepFailure);
    }

    @Test
    void testRunTest_testStepsThrow_tearsDownEveryInvolvedDataSourceWithFailuresSuppressedOnStepException()
    {
        final RecordingTestCase catalog = new RecordingTestCase("catalog", new ArrayList<>());
        final RuntimeException catalogTeardownFailure =
                new RuntimeException("catalog teardown failed");
        catalog.failOnPostTest(catalogTeardownFailure);
        final RecordingTestCase orders = new RecordingTestCase("orders", new ArrayList<>());
        final MultiDataSourcePrepAndExpectedTestCase testCase = MultiDataSourcePrepAndExpectedTestCase
                .builder().add("catalog", catalog).add("orders", orders).build();
        final RuntimeException stepFailure = new RuntimeException("step failed");

        final Throwable thrown = catchThrowable(() -> testCase
                .runTest(map("catalog", someData(), "orders", someData()), () -> {
                    throw stepFailure;
                }));

        assertThat(thrown).isSameAs(stepFailure);
        assertThat(thrown.getSuppressed())
                .as("Every involved data source must be torn down, with each teardown failure"
                        + " suppressed onto the step exception and labelled with the data source"
                        + " it came from.")
                .extracting(Throwable::getMessage, Throwable::getCause)
                .containsExactly(
                        tuple("Data source catalog failed in cleanupData.", catalogTeardownFailure));
        assertThat(orders.lastPostTestVerifyData)
                .as("Teardown after a step failure must call postTest(false) - not verify - on"
                        + " every involved data source.")
                .isFalse();
    }

    @Test
    void testRunTest_stepFailureIsTheSameInstanceAsATeardownFailure_stillRethrowsItWithoutSelfSuppressionError()
    {
        final RuntimeException sharedFailure = new RuntimeException("shared failure instance");
        final RecordingTestCase catalog = new RecordingTestCase("catalog", new ArrayList<>());
        catalog.failOnPostTest(sharedFailure);
        final MultiDataSourcePrepAndExpectedTestCase testCase =
                MultiDataSourcePrepAndExpectedTestCase.builder().add("catalog", catalog).build();

        final Throwable thrown = catchThrowable(() -> testCase.runTest(map("catalog", someData()),
                () -> {
                    throw sharedFailure;
                }));

        assertThat(thrown)
                .as("The original failure must still be rethrown as-is even when a delegate's"
                        + " own teardown failure happens to be the exact same instance -"
                        + " addSuppressed() would otherwise throw for self-suppression and mask"
                        + " it.")
                .isSameAs(sharedFailure);
        assertThat(thrown.getSuppressed())
                .as("A teardown failure that is the primary failure itself must not be added as"
                        + " suppressed onto itself.")
                .isEmpty();
    }

    @Test
    void testPostTest_verifyTrueAndOneDataSourceFails_throwsAssertionErrorWithThatFailureAsCause()
            throws Exception
    {
        final RecordingTestCase catalog = new RecordingTestCase("catalog", new ArrayList<>());
        final DbComparisonFailure verifyFailure =
                new DbComparisonFailure("reason", "expected", "actual");
        catalog.failOnPostTest(verifyFailure);
        final MultiDataSourcePrepAndExpectedTestCase testCase =
                MultiDataSourcePrepAndExpectedTestCase.builder().add("catalog", catalog).build();
        testCase.preTest(map("catalog", someData()));

        final Throwable thrown = catchThrowable(() -> testCase.postTest(true));

        assertThat(thrown).as("A single involved data source's postTest failure must surface as"
                + " a MultiDataSourceAssertionError.")
                .isInstanceOf(MultiDataSourceAssertionError.class);
        assertThat(thrown.getCause())
                .as("That single failure must be this failure's cause, unwrapped, one Caused by"
                        + " hop down.")
                .isSameAs(verifyFailure);
    }

    @Test
    void testPostTest_verifyTrueAndFailureIsNotAnAssertionError_labelsThePhaseGenericallyAsPostTest()
            throws Exception
    {
        final RecordingTestCase catalog = new RecordingTestCase("catalog", new ArrayList<>());
        catalog.failOnPostTest(new Exception("a checked failure that is not an AssertionError"));
        final MultiDataSourcePrepAndExpectedTestCase testCase =
                MultiDataSourcePrepAndExpectedTestCase.builder().add("catalog", catalog).build();
        testCase.preTest(map("catalog", someData()));

        final Throwable aggregate = catchThrowable(() -> testCase.postTest(true));

        assertThat(aggregate.getMessage())
                .as("A postTest(true) failure that is not an AssertionError could equally have"
                        + " come from verifyData() (e.g. a checked DataSetException) or"
                        + " cleanupData(); it must not be confidently mislabelled as"
                        + " cleanupData.")
                .contains("catalog (postTest)");
    }

    @Test
    void testPostTest_verifyTrueAndRowCountCheckFails_labelsThePhaseRowCountCheck()
            throws Exception
    {
        final RecordingTestCase catalog = new RecordingTestCase("catalog", new ArrayList<>());
        catalog.failOnPostTest(new UnexpectedRowCountException(
                Collections.singletonList(new RowCountDifference("ACCOUNT", 0, 1))));
        final MultiDataSourcePrepAndExpectedTestCase testCase =
                MultiDataSourcePrepAndExpectedTestCase.builder().add("catalog", catalog).build();
        testCase.preTest(map("catalog", someData()));

        final Throwable aggregate = catchThrowable(() -> testCase.postTest(true));

        assertThat(aggregate.getMessage())
                .as("A row count failure has a label of its own, as the generic postTest label"
                        + " does not say which step failed.")
                .isEqualTo("1 data source failed: catalog (row count check).");
    }

    @Test
    void testPostTest_verifyTrueAndFailureIsAnAssertionError_labelsThePhaseVerifyData()
            throws Exception
    {
        final RecordingTestCase catalog = new RecordingTestCase("catalog", new ArrayList<>());
        catalog.failOnPostTest(new DbComparisonFailure("reason", "expected", "actual"));
        final MultiDataSourcePrepAndExpectedTestCase testCase =
                MultiDataSourcePrepAndExpectedTestCase.builder().add("catalog", catalog).build();
        testCase.preTest(map("catalog", someData()));

        final Throwable aggregate = catchThrowable(() -> testCase.postTest(true));

        assertThat(aggregate.getMessage())
                .as("A postTest(true) failure that is an AssertionError, such as a"
                        + " DbComparisonFailure, comes from the verification, so its phase is"
                        + " verifyData.")
                .isEqualTo("1 data source failed: catalog (verifyData).");
    }

    @Test
    void testPostTest_verifyFalseAndDelegatesFail_labelsEveryFailureCleanupData()
            throws Exception
    {
        final RecordingTestCase catalog = new RecordingTestCase("catalog", new ArrayList<>());
        final RecordingTestCase orders = new RecordingTestCase("orders", new ArrayList<>());
        catalog.failOnPostTest(new AssertionError("an Error from the catalog teardown"));
        orders.failOnPostTest(new Exception("a checked failure from the orders teardown"));
        final MultiDataSourcePrepAndExpectedTestCase testCase = MultiDataSourcePrepAndExpectedTestCase
                .builder().add("catalog", catalog).add("orders", orders).build();
        testCase.preTest(map("catalog", someData(), "orders", someData()));

        final Throwable aggregate = catchThrowable(() -> testCase.postTest(false));

        assertThat(aggregate.getMessage())
                .as("A postTest(false) call verifies nothing, so every failure it reports must"
                        + " have the phase cleanupData, an AssertionError included.")
                .isEqualTo("2 data sources failed: catalog (cleanupData), orders (cleanupData)."
                        + " The cause holds the first failure, and getSuppressed() holds the"
                        + " others.");
    }

    @Test
    void testPostTest_verifyTrueAndTwoDataSourcesFail_aggregateNamesBothFirstAsCauseRestSuppressed()
            throws Exception
    {
        final RecordingTestCase catalog = new RecordingTestCase("catalog", new ArrayList<>());
        final RecordingTestCase orders = new RecordingTestCase("orders", new ArrayList<>());
        final RecordingTestCase inventory = new RecordingTestCase("inventory", new ArrayList<>());
        final DbComparisonFailure ordersFailure =
                new DbComparisonFailure("reason", "expected", "actual");
        orders.failOnPostTest(ordersFailure);
        final RuntimeException inventoryFailure = new RuntimeException("inventory cleanup failed");
        inventory.failOnPostTest(inventoryFailure);
        final MultiDataSourcePrepAndExpectedTestCase testCase = MultiDataSourcePrepAndExpectedTestCase
                .builder().add("catalog", catalog).add("orders", orders)
                .add("inventory", inventory).build();
        testCase.preTest(map("catalog", someData(), "orders", someData(), "inventory",
                someData()));

        final Throwable aggregate = catchThrowable(() -> testCase.postTest(true));

        assertThat(aggregate)
                .as("Both postTest failures must be aggregated into one"
                        + " MultiDataSourceAssertionError.")
                .isInstanceOf(MultiDataSourceAssertionError.class);
        assertThat(aggregate.getMessage())
                .as("The aggregate message must name both failing data sources.")
                .contains("orders").contains("inventory");
        assertThat(aggregate.getCause())
                .as("The first-declared failing data source's own failure must be the cause,"
                        + " unwrapped, one Caused by hop down.")
                .isSameAs(ordersFailure);
        assertThat(aggregate.getSuppressed())
                .as("The second-declared failing data source's failure must be attached as"
                        + " suppressed.")
                .hasSize(1);
        assertThat(aggregate.getSuppressed()[0].getCause())
                .as("The suppressed entry must carry the real failure as its own cause, so it"
                        + " reads without unwrapping further.")
                .isSameAs(inventoryFailure);
    }

    @Test
    void testPostTest_reverseOrderTeardown_tearsDownLastDeclaredInvolvedDataSourceFirst()
            throws Exception
    {
        final List<String> callLog = new ArrayList<>();
        final RecordingTestCase catalog = new RecordingTestCase("catalog", callLog);
        final RecordingTestCase orders = new RecordingTestCase("orders", callLog);
        final RecordingTestCase inventory = new RecordingTestCase("inventory", callLog);
        final MultiDataSourcePrepAndExpectedTestCase testCase = MultiDataSourcePrepAndExpectedTestCase
                .builder().add("catalog", catalog).add("orders", orders)
                .add("inventory", inventory).build();
        testCase.preTest(map("catalog", someData(), "orders", someData(), "inventory",
                someData()));
        callLog.clear();

        testCase.postTest(true);

        assertThat(callLog)
                .as("Teardown must run in reverse declared order: inventory, then orders, then"
                        + " catalog.")
                .containsExactly("inventory:postTest(true)", "orders:postTest(true)",
                        "catalog:postTest(true)");
    }

    @Test
    void testPostTest_calledAgainAfterACompletedRun_doesNotTearDownThatRunAgain() throws Exception
    {
        final List<String> callLog = new ArrayList<>();
        final RecordingTestCase catalog = new RecordingTestCase("catalog", callLog);
        final MultiDataSourcePrepAndExpectedTestCase testCase =
                MultiDataSourcePrepAndExpectedTestCase.builder().add("catalog", catalog).build();
        testCase.preTest(map("catalog", someData()));
        testCase.postTest(true);
        callLog.clear();

        testCase.postTest(true);

        assertThat(callLog)
                .as("A second postTest() with no preTest() in between must not tear down the"
                        + " completed run's delegates again.")
                .isEmpty();
    }

    @Test
    void testPostTest_aDelegateFailedTheRun_doesNotTearDownThatRunAgain() throws Exception
    {
        final List<String> callLog = new ArrayList<>();
        final RecordingTestCase catalog = new RecordingTestCase("catalog", callLog);
        catalog.failOnPostTest(new AssertionError("catalog mismatch"));
        final MultiDataSourcePrepAndExpectedTestCase testCase =
                MultiDataSourcePrepAndExpectedTestCase.builder().add("catalog", catalog).build();
        testCase.preTest(map("catalog", someData()));
        assertThatThrownBy(() -> testCase.postTest(true))
                .as("The delegate's failure must be reported.")
                .isInstanceOf(MultiDataSourceAssertionError.class);
        callLog.clear();

        testCase.postTest(false);

        assertThat(callLog)
                .as("A run whose teardown failed is still over, so a later postTest() in the"
                        + " caller's finally block must not tear its delegates down again.")
                .isEmpty();
    }

    @Test
    void testPostTest_calledAfterRunTestStepsThrew_doesNotTearDownThatRunAgain() throws Exception
    {
        final List<String> callLog = new ArrayList<>();
        final RecordingTestCase catalog = new RecordingTestCase("catalog", callLog);
        final RecordingTestCase orders = new RecordingTestCase("orders", callLog);
        final MultiDataSourcePrepAndExpectedTestCase testCase = MultiDataSourcePrepAndExpectedTestCase
                .builder().add("catalog", catalog).add("orders", orders).build();
        final RuntimeException stepFailure = new RuntimeException("step failed");
        assertThatThrownBy(
                () -> testCase.runTest(map("catalog", someData(), "orders", someData()), () -> {
                    throw stepFailure;
                })).as("The step failure must be rethrown.").isSameAs(stepFailure);
        callLog.clear();

        testCase.postTest(false);

        assertThat(callLog)
                .as("A run whose steps threw is over once runTest(...) has torn it down, so a"
                        + " postTest(false) in the caller's finally block must not tear its"
                        + " delegates down a second time.")
                .isEmpty();
    }

    @Test
    void testPostTest_secondPreTestRejectedAfterACompletedRun_doesNotTearDownTheFirstRunsDelegates()
            throws Exception
    {
        final List<String> callLog = new ArrayList<>();
        final RecordingTestCase catalog = new RecordingTestCase("catalog", callLog);
        final MultiDataSourcePrepAndExpectedTestCase testCase =
                MultiDataSourcePrepAndExpectedTestCase.builder().add("catalog", catalog).build();
        testCase.preTest(map("catalog", someData()));
        testCase.postTest(true);
        callLog.clear();
        assertThatThrownBy(() -> testCase.preTest(map("bogus", someData())))
                .as("The second run's unknown data source name must be rejected.")
                .isInstanceOf(IllegalArgumentException.class);

        testCase.postTest(false);

        assertThat(callLog)
                .as("When the second run's preTest() is rejected, the caller's finally-block"
                        + " postTest() must have nothing to tear down, not the first run's"
                        + " delegates.")
                .isEmpty();
    }

    @Test
    void testPostTest_verifyFalse_discardsRowCountBaselineOnEachInvolvedDelegate()
            throws Exception
    {
        final RecordingTestCase catalog = new RecordingTestCase("catalog", new ArrayList<>());
        final RecordingTestCase orders = new RecordingTestCase("orders", new ArrayList<>());
        final MultiDataSourcePrepAndExpectedTestCase testCase = MultiDataSourcePrepAndExpectedTestCase
                .builder().add("catalog", catalog).add("orders", orders).build();
        testCase.preTest(map("catalog", someData(), "orders", someData()));

        testCase.postTest(false);

        assertThat(catalog.lastPostTestVerifyData)
                .as("postTest(false) must call postTest(false) on every involved delegate - what"
                        + " makes each delegate discard its own row count baseline instead of"
                        + " verifying.")
                .isFalse();
        assertThat(orders.lastPostTestVerifyData).isFalse();
    }

    @Test
    void testPostTest_oneDelegateCleanupThrows_stillTearsDownTheOthersAndAggregates()
            throws Exception
    {
        final List<String> callLog = new ArrayList<>();
        final RecordingTestCase catalog = new RecordingTestCase("catalog", callLog);
        final RecordingTestCase orders = new RecordingTestCase("orders", callLog);
        orders.failOnPostTest(new RuntimeException("orders cleanup failed"));
        final RecordingTestCase inventory = new RecordingTestCase("inventory", callLog);
        final MultiDataSourcePrepAndExpectedTestCase testCase = MultiDataSourcePrepAndExpectedTestCase
                .builder().add("catalog", catalog).add("orders", orders)
                .add("inventory", inventory).build();
        testCase.preTest(map("catalog", someData(), "orders", someData(), "inventory",
                someData()));
        callLog.clear();

        final Throwable aggregate = catchThrowable(() -> testCase.postTest(true));

        assertThat(aggregate).isInstanceOf(MultiDataSourceAssertionError.class);
        assertThat(callLog)
                .as("catalog and inventory must still be torn down, in reverse declared order,"
                        + " even though orders failed in between.")
                .containsExactly("inventory:postTest(true)", "orders:postTest(true)",
                        "catalog:postTest(true)");
    }

    private static PrepAndExpectedTestData someData()
    {
        return new PrepAndExpectedTestData(new VerifyTableDefinition[0], new String[0],
                new String[0]);
    }

    private static Map<String, PrepAndExpectedTestData> map(final String name,
            final PrepAndExpectedTestData data)
    {
        final Map<String, PrepAndExpectedTestData> result = new LinkedHashMap<>();
        result.put(name, data);
        return result;
    }

    private static Map<String, PrepAndExpectedTestData> map(final String name1,
            final PrepAndExpectedTestData data1, final String name2,
            final PrepAndExpectedTestData data2)
    {
        final Map<String, PrepAndExpectedTestData> result = map(name1, data1);
        result.put(name2, data2);
        return result;
    }

    private static Map<String, PrepAndExpectedTestData> map(final String name1,
            final PrepAndExpectedTestData data1, final String name2,
            final PrepAndExpectedTestData data2, final String name3,
            final PrepAndExpectedTestData data3)
    {
        final Map<String, PrepAndExpectedTestData> result = map(name1, data1, name2, data2);
        result.put(name3, data3);
        return result;
    }

    /**
     * Records the exact {@code preTest}/{@code postTest(boolean)} calls and their order via a
     * shared call log, and can be told to throw on demand from either.
     */
    private static final class RecordingTestCase implements PrepAndExpectedTestCase
    {
        private final String name;

        private final List<String> callLog;

        private boolean touched;

        private Boolean lastPostTestVerifyData;

        private Throwable preTestFailure;

        private Throwable postTestFailure;

        RecordingTestCase(final String name, final List<String> callLog)
        {
            this.name = name;
            this.callLog = callLog;
        }

        void failOnPreTest(final Throwable failure)
        {
            preTestFailure = failure;
        }

        void failOnPostTest(final Throwable failure)
        {
            postTestFailure = failure;
        }

        private static void throwIfSet(final Throwable failure) throws Exception
        {
            if (failure == null)
            {
                return;
            }
            if (failure instanceof RuntimeException)
            {
                throw (RuntimeException) failure;
            }
            if (failure instanceof Error)
            {
                throw (Error) failure;
            }
            throw (Exception) failure;
        }

        @Override
        public void configureTest(final VerifyTableDefinition[] verifyTableDefinitions,
                final String[] prepDataFiles, final String[] expectedDataFiles)
        {
        }

        @Override
        public void preTest()
        {
        }

        @Override
        public void preTest(final VerifyTableDefinition[] verifyTables,
                final String[] prepDataFiles, final String[] expectedDataFiles) throws Exception
        {
            touched = true;
            callLog.add(name + ":preTest");
            throwIfSet(preTestFailure);
        }

        @Override
        public Object runTest(final VerifyTableDefinition[] verifyTables,
                final String[] prepDataFiles, final String[] expectedDataFiles,
                final PrepAndExpectedTestCaseSteps testSteps)
        {
            return null;
        }

        @Override
        public void postTest()
        {
        }

        @Override
        public void postTest(final boolean verifyData) throws Exception
        {
            touched = true;
            lastPostTestVerifyData = verifyData;
            callLog.add(name + ":postTest(" + verifyData + ")");
            throwIfSet(postTestFailure);
        }

        @Override
        public void verifyData()
        {
        }

        @Override
        public void cleanupData()
        {
        }

        @Override
        public IDataSet getPrepDataset()
        {
            return null;
        }

        @Override
        public IDataSet getExpectedDataset()
        {
            return null;
        }
    }
}
