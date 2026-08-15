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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import java.util.Collections;

import org.dbunit.DatabaseUnitException;
import org.dbunit.database.DatabaseConfig;
import org.dbunit.database.IDatabaseConnection;
import org.dbunit.dataset.IDataSet;
import org.junit.jupiter.api.Test;

@ClearRowCountCheckSystemProperties
class RowCountBaselineTrackerTest
{
    @Test
    void testGetRowCountCheck_beforeAnyUse_returnsNull()
    {
        final RowCountBaselineTracker tracker = new RowCountBaselineTracker();

        assertThat(tracker.getRowCountCheck())
                .as("The tracker must resolve no RowCountCheck before captureUnlessHeld() or"
                        + " verify() ever run.")
                .isNull();
    }

    @Test
    void testCaptureUnlessHeld_rowCountCheckSetExplicitly_reusedAcrossTwoTestsWithoutRebuilding()
            throws Exception
    {
        // setRowCountCheck() is a manual pin - it must survive
        // reuse across tests exactly like databaseTester/dataFileLoader fields do, until
        // changed by another setRowCountCheck() call.
        final RowCountBaselineTracker tracker = new RowCountBaselineTracker();
        final RowCountCheck mockRowCountCheck = mock(RowCountCheck.class);
        tracker.setRowCountCheck(mockRowCountCheck);
        final IDatabaseConnection connection1 = mock(IDatabaseConnection.class);
        final RowCountSnapshot snapshot1 = new RowCountSnapshot(Collections.emptyMap());
        when(mockRowCountCheck.capture(connection1)).thenReturn(snapshot1);

        tracker.captureUnlessHeld(connection1);
        tracker.verify(connection1);
        final IDatabaseConnection connection2 = mock(IDatabaseConnection.class);
        final RowCountSnapshot snapshot2 = new RowCountSnapshot(Collections.emptyMap());
        when(mockRowCountCheck.capture(connection2)).thenReturn(snapshot2);

        tracker.captureUnlessHeld(connection2);

        assertThat(tracker.getRowCountCheck())
                .as("A RowCountCheck supplied via setRowCountCheck() must still be used as-is"
                        + " for a second test, never rebuilt.")
                .isSameAs(mockRowCountCheck);
    }

    @Test
    void testSetRowCountCheck_null_resolvesFromConfigurationAgainForTheNextTest()
            throws Exception
    {
        final RowCountBaselineTracker tracker = new RowCountBaselineTracker();
        tracker.setRowCountCheck(null);
        final IDatabaseConnection connection1 = mock(IDatabaseConnection.class);
        when(connection1.getConfig()).thenReturn(new DatabaseConfig());
        tracker.captureUnlessHeld(connection1);
        final DatabaseConfig enabledConfig = new DatabaseConfig();
        enabledConfig.setProperty(DatabaseConfig.FEATURE_ROW_COUNT_CHECK, true);
        final IDatabaseConnection connection2 = mock(IDatabaseConnection.class);
        when(connection2.getConfig()).thenReturn(enabledConfig);
        final IDataSet dataSet2 = mock(IDataSet.class);
        when(dataSet2.getTableNames()).thenReturn(new String[] {"ACCOUNT"});
        when(connection2.createDataSet()).thenReturn(dataSet2);
        when(connection2.getRowCount("ACCOUNT")).thenReturn(5);

        tracker.captureUnlessHeld(connection2);

        assertThat(tracker.hasBaseline())
                .as("A null check must not pin the first capture's disabled check.")
                .isTrue();
    }

    @Test
    void testCaptureUnlessHeld_noRowCountCheckSet_lazilyResolvesOneFromConnectionConfig()
            throws Exception
    {
        final RowCountBaselineTracker tracker = new RowCountBaselineTracker();
        final IDatabaseConnection connection = mock(IDatabaseConnection.class);
        when(connection.getConfig()).thenReturn(new DatabaseConfig());

        tracker.captureUnlessHeld(connection);

        assertThat(tracker.getRowCountCheck())
                .as("captureUnlessHeld() must lazily build a RowCountCheck from the"
                        + " connection's DatabaseConfig when none was set.")
                .isNotNull();
    }

    @Test
    void testCaptureUnlessHeld_rowCountCheckAlreadySet_reusesItWithoutQueryingConnectionConfig()
            throws Exception
    {
        final RowCountBaselineTracker tracker = new RowCountBaselineTracker();
        final RowCountCheck mockRowCountCheck = mock(RowCountCheck.class);
        tracker.setRowCountCheck(mockRowCountCheck);
        final IDatabaseConnection connection = mock(IDatabaseConnection.class);
        final RowCountSnapshot snapshot = new RowCountSnapshot(Collections.emptyMap());
        when(mockRowCountCheck.capture(connection)).thenReturn(snapshot);

        tracker.captureUnlessHeld(connection);

        verify(connection, never()).getConfig();
        assertThat(tracker.getRowCountCheck())
                .as("A RowCountCheck supplied via setRowCountCheck() must be used as-is,"
                        + " never rebuilt.")
                .isSameAs(mockRowCountCheck);
    }

    @Test
    void testVerify_noBaselineCaptured_doesNotQueryTheConnection() throws Exception
    {
        final RowCountBaselineTracker tracker = new RowCountBaselineTracker();
        final IDatabaseConnection connection = mock(IDatabaseConnection.class);

        assertThatCode(() -> tracker.verify(connection))
                .as("No captured baseline means nothing to compare; verify() must skip"
                        + " silently rather than fail.")
                .doesNotThrowAnyException();
        verifyNoInteractions(connection);
    }

    @Test
    void testVerify_baselineCaptured_delegatesToTheResolvedRowCountCheck() throws Exception
    {
        final RowCountBaselineTracker tracker = new RowCountBaselineTracker();
        final RowCountCheck mockRowCountCheck = mock(RowCountCheck.class);
        tracker.setRowCountCheck(mockRowCountCheck);
        final IDatabaseConnection connection = mock(IDatabaseConnection.class);
        final RowCountSnapshot snapshot =
                new RowCountSnapshot(Collections.singletonMap("ACCOUNT", 5));
        when(mockRowCountCheck.capture(connection)).thenReturn(snapshot);
        tracker.captureUnlessHeld(connection);

        tracker.verify(connection);

        verify(mockRowCountCheck).verify(snapshot, connection);
    }

    @Test
    void testVerify_rowCountCheckThrows_propagates() throws Exception
    {
        final RowCountBaselineTracker tracker = new RowCountBaselineTracker();
        final RowCountCheck mockRowCountCheck = mock(RowCountCheck.class);
        tracker.setRowCountCheck(mockRowCountCheck);
        final IDatabaseConnection connection = mock(IDatabaseConnection.class);
        final RowCountSnapshot snapshot =
                new RowCountSnapshot(Collections.singletonMap("ACCOUNT", 5));
        when(mockRowCountCheck.capture(connection)).thenReturn(snapshot);
        tracker.captureUnlessHeld(connection);
        final UnexpectedRowCountException failure = new UnexpectedRowCountException(
                Collections.singletonList(new RowCountDifference("ACCOUNT", 5, 8)));
        doThrow(failure).when(mockRowCountCheck).verify(snapshot, connection);

        assertThatThrownBy(() -> tracker.verify(connection))
                .as("A row count difference detected during verify() must propagate as-is.")
                .isSameAs(failure);
    }

    @Test
    void testVerify_baselineCapturedAndVerifyPasses_discardsTheSpentBaseline() throws Exception
    {
        final RowCountBaselineTracker tracker = new RowCountBaselineTracker();
        final RowCountCheck mockRowCountCheck = mock(RowCountCheck.class);
        tracker.setRowCountCheck(mockRowCountCheck);
        final IDatabaseConnection connection = mock(IDatabaseConnection.class);
        final RowCountSnapshot snapshot =
                new RowCountSnapshot(Collections.singletonMap("ACCOUNT", 5));
        when(mockRowCountCheck.capture(connection)).thenReturn(snapshot);
        tracker.captureUnlessHeld(connection);

        tracker.verify(connection);
        tracker.verify(connection);

        assertThat(tracker.hasBaseline())
                .as("A verified baseline is spent: a later lifecycle that never captures one of"
                        + " its own must not verify against it.")
                .isFalse();
        verify(mockRowCountCheck, times(1)).verify(snapshot, connection);
    }

    @Test
    void testVerify_baselineCapturedAndRowCountCheckThrows_discardsTheSpentBaseline()
            throws Exception
    {
        final RowCountBaselineTracker tracker = new RowCountBaselineTracker();
        final RowCountCheck mockRowCountCheck = mock(RowCountCheck.class);
        tracker.setRowCountCheck(mockRowCountCheck);
        final IDatabaseConnection connection = mock(IDatabaseConnection.class);
        final RowCountSnapshot snapshot =
                new RowCountSnapshot(Collections.singletonMap("ACCOUNT", 5));
        when(mockRowCountCheck.capture(connection)).thenReturn(snapshot);
        tracker.captureUnlessHeld(connection);
        final UnexpectedRowCountException failure = new UnexpectedRowCountException(
                Collections.singletonList(new RowCountDifference("ACCOUNT", 5, 8)));
        doThrow(failure).when(mockRowCountCheck).verify(snapshot, connection);

        assertThatThrownBy(() -> tracker.verify(connection))
                .as("The difference verify() found is still reported.")
                .isSameAs(failure);

        assertThat(tracker.hasBaseline())
                .as("A baseline that failed its verify is spent too: reporting the difference"
                        + " once is enough, and a later lifecycle must not report it again.")
                .isFalse();
    }

    @Test
    void testDiscardBaseline_afterCapture_verifyBecomesNoOp() throws Exception
    {
        final RowCountBaselineTracker tracker = new RowCountBaselineTracker();
        final RowCountCheck mockRowCountCheck = mock(RowCountCheck.class);
        tracker.setRowCountCheck(mockRowCountCheck);
        final IDatabaseConnection connection = mock(IDatabaseConnection.class);
        final RowCountSnapshot snapshot =
                new RowCountSnapshot(Collections.singletonMap("ACCOUNT", 5));
        when(mockRowCountCheck.capture(connection)).thenReturn(snapshot);
        tracker.captureUnlessHeld(connection);

        tracker.discardBaseline();
        tracker.verify(connection);

        verify(mockRowCountCheck, never()).verify(any(), any());
    }

    @Test
    void testCaptureThenVerify_enabledConfigOnConnection_bothReuseTheSameResolvedRowCountCheck() throws Exception
    {
        final RowCountBaselineTracker tracker = new RowCountBaselineTracker();
        final DatabaseConfig config = new DatabaseConfig();
        config.setFeature(DatabaseConfig.FEATURE_ROW_COUNT_CHECK, true);
        final IDataSet dataSet = mock(IDataSet.class);
        when(dataSet.getTableNames()).thenReturn(new String[0]);
        final IDatabaseConnection connection = mock(IDatabaseConnection.class);
        when(connection.getConfig()).thenReturn(config);
        when(connection.createDataSet()).thenReturn(dataSet);

        tracker.captureUnlessHeld(connection);
        final RowCountCheck resolvedDuringCapture = tracker.getRowCountCheck();
        tracker.verify(connection);

        verify(connection, times(1)).getConfig();
        assertThat(tracker.getRowCountCheck())
                .as("verify() must reuse the same RowCountCheck that captureUnlessHeld()"
                        + " resolved, not build a second one.")
                .isSameAs(resolvedDuringCapture);
    }

    @Test
    void testHasBaseline_beforeAnyUse_returnsFalse()
    {
        final RowCountBaselineTracker tracker = new RowCountBaselineTracker();

        assertThat(tracker.hasBaseline())
                .as("No baseline has been captured yet.").isFalse();
    }

    @Test
    void testHasBaseline_afterCapture_returnsTrue() throws Exception
    {
        final RowCountBaselineTracker tracker = new RowCountBaselineTracker();
        final RowCountCheck mockRowCountCheck = mock(RowCountCheck.class);
        tracker.setRowCountCheck(mockRowCountCheck);
        final IDatabaseConnection connection = mock(IDatabaseConnection.class);
        final RowCountSnapshot snapshot =
                new RowCountSnapshot(Collections.singletonMap("ACCOUNT", 5));
        when(mockRowCountCheck.capture(connection)).thenReturn(snapshot);

        tracker.captureUnlessHeld(connection);

        assertThat(tracker.hasBaseline())
                .as("A caller must be able to tell a baseline was captured without needing a"
                        + " connection just to ask.")
                .isTrue();
    }

    @Test
    void testHasBaseline_captureResolvesDisabled_returnsFalse() throws Exception
    {
        final RowCountBaselineTracker tracker = new RowCountBaselineTracker();
        final IDatabaseConnection connection = mock(IDatabaseConnection.class);
        when(connection.getConfig()).thenReturn(new DatabaseConfig());

        tracker.captureUnlessHeld(connection);

        assertThat(tracker.hasBaseline())
                .as("A disabled check captures no baseline, so a caller can skip acquiring a"
                        + " connection for verify() entirely.")
                .isFalse();
    }

    @Test
    void testHasBaseline_afterDiscardBaseline_returnsFalse() throws Exception
    {
        final RowCountBaselineTracker tracker = new RowCountBaselineTracker();
        final RowCountCheck mockRowCountCheck = mock(RowCountCheck.class);
        tracker.setRowCountCheck(mockRowCountCheck);
        final IDatabaseConnection connection = mock(IDatabaseConnection.class);
        final RowCountSnapshot snapshot =
                new RowCountSnapshot(Collections.singletonMap("ACCOUNT", 5));
        when(mockRowCountCheck.capture(connection)).thenReturn(snapshot);
        tracker.captureUnlessHeld(connection);

        tracker.discardBaseline();

        assertThat(tracker.hasBaseline())
                .as("A discarded baseline must no longer be reported as held.").isFalse();
    }

    @Test
    void testCaptureUnlessHeld_noBaseline_checksTheTablesInUseAndCapturesInOneCall()
            throws Exception
    {
        final RowCountBaselineTracker tracker = new RowCountBaselineTracker();
        final RowCountCheck mockRowCountCheck = mock(RowCountCheck.class);
        tracker.setRowCountCheck(mockRowCountCheck);
        final IDatabaseConnection connection = mock(IDatabaseConnection.class);
        final IDataSet prepDataSet = mock(IDataSet.class);
        final IDataSet expectedDataSet = mock(IDataSet.class);
        when(mockRowCountCheck.capture(connection, prepDataSet,
                expectedDataSet)).thenReturn(new RowCountSnapshot(Collections.emptyMap()));

        tracker.captureUnlessHeld(connection, prepDataSet, expectedDataSet);

        verify(mockRowCountCheck).capture(connection, prepDataSet,
                expectedDataSet);
        verifyNoMoreInteractions(mockRowCountCheck);
        assertThat(tracker.hasBaseline())
                .as("captureUnlessHeld() without a held baseline must capture one.").isTrue();
    }

    @Test
    void testCaptureUnlessHeld_baselineHeld_checksTheTablesInUseWithoutCapturingAgain()
            throws Exception
    {
        final RowCountBaselineTracker tracker = new RowCountBaselineTracker();
        final RowCountCheck mockRowCountCheck = mock(RowCountCheck.class);
        tracker.setRowCountCheck(mockRowCountCheck);
        final IDatabaseConnection connection = mock(IDatabaseConnection.class);
        final IDataSet firstDataSet = mock(IDataSet.class);
        when(mockRowCountCheck.capture(connection, firstDataSet))
                .thenReturn(new RowCountSnapshot(Collections.emptyMap()));
        tracker.captureUnlessHeld(connection, firstDataSet);
        final IDataSet laterDataSet = mock(IDataSet.class);

        tracker.captureUnlessHeld(connection, laterDataSet);

        verify(mockRowCountCheck).checkTablesInUse(connection, laterDataSet);
        verify(mockRowCountCheck, times(1)).capture(any(), any(IDataSet[].class));
    }

    @Test
    void testCaptureUnlessHeld_checkOfTheTablesInUseFails_capturesNoBaseline() throws Exception
    {
        final RowCountBaselineTracker tracker = new RowCountBaselineTracker();
        final RowCountCheck mockRowCountCheck = mock(RowCountCheck.class);
        tracker.setRowCountCheck(mockRowCountCheck);
        final IDatabaseConnection connection = mock(IDatabaseConnection.class);
        final IDataSet dataSet = mock(IDataSet.class);
        final DatabaseUnitException failure =
                new DatabaseUnitException("Another schema holds a table.");
        doThrow(failure).when(mockRowCountCheck).capture(connection, dataSet);

        assertThatThrownBy(() -> tracker.captureUnlessHeld(connection, dataSet))
                .as("A failed check of the tables in use must propagate as it is.")
                .isSameAs(failure);
        assertThat(tracker.hasBaseline())
                .as("A failed check of the tables in use must leave no baseline.").isFalse();
    }

    @Test
    void testCaptureUnlessHeld_checkOfTheTablesInUseFailsOnAHeldBaseline_discardsIt()
            throws Exception
    {
        final RowCountBaselineTracker tracker = new RowCountBaselineTracker();
        final RowCountCheck mockRowCountCheck = mock(RowCountCheck.class);
        tracker.setRowCountCheck(mockRowCountCheck);
        final IDatabaseConnection connection = mock(IDatabaseConnection.class);
        final IDataSet firstDataSet = mock(IDataSet.class);
        when(mockRowCountCheck.capture(connection, firstDataSet))
                .thenReturn(new RowCountSnapshot(Collections.emptyMap()));
        tracker.captureUnlessHeld(connection, firstDataSet);
        final IDataSet laterDataSet = mock(IDataSet.class);
        doThrow(new DatabaseUnitException("Another schema holds a table."))
                .when(mockRowCountCheck).checkTablesInUse(connection, laterDataSet);

        assertThatThrownBy(() -> tracker.captureUnlessHeld(connection, laterDataSet))
                .as("A failed check of the tables in use must propagate.")
                .isInstanceOf(DatabaseUnitException.class);
        assertThat(tracker.hasBaseline())
                .as("A failed check of the tables in use must discard the baseline that an"
                        + " earlier run left held, so a later verification does not report"
                        + " that run's rows on top of the failure.")
                .isFalse();
    }

    @Test
    void testCaptureUnlessHeld_supplierFailsOnAHeldBaseline_discardsIt() throws Exception
    {
        final RowCountBaselineTracker tracker = new RowCountBaselineTracker();
        final RowCountCheck mockRowCountCheck = mock(RowCountCheck.class);
        when(mockRowCountCheck.isEnabled()).thenReturn(true);
        tracker.setRowCountCheck(mockRowCountCheck);
        final IDatabaseConnection connection = mock(IDatabaseConnection.class);
        when(mockRowCountCheck.capture(connection))
                .thenReturn(new RowCountSnapshot(Collections.emptyMap()));
        tracker.captureUnlessHeld(connection);
        final DatabaseUnitException failure = new DatabaseUnitException("No dataset.");

        assertThatThrownBy(() -> tracker.captureUnlessHeld(connection, () -> {
            throw failure;
        })).as("A failure to supply the datasets must propagate as it is.").isSameAs(failure);
        assertThat(tracker.hasBaseline())
                .as("A failure to supply the datasets must discard the baseline that an earlier"
                        + " run left held.")
                .isFalse();
    }

    @Test
    void testCaptureUnlessHeld_noRowCountCheckSet_resolvesOneFromTheConnectionAgain()
            throws Exception
    {
        final RowCountBaselineTracker tracker = new RowCountBaselineTracker();
        final IDatabaseConnection connection1 = mock(IDatabaseConnection.class);
        when(connection1.getConfig()).thenReturn(new DatabaseConfig());
        tracker.captureUnlessHeld(connection1);
        final RowCountCheck firstCheck = tracker.getRowCountCheck();
        final IDatabaseConnection connection2 = mock(IDatabaseConnection.class);
        when(connection2.getConfig()).thenReturn(new DatabaseConfig());

        tracker.captureUnlessHeld(connection2);

        assertThat(tracker.getRowCountCheck())
                .as("Without a held baseline, captureUnlessHeld() must resolve the check from"
                        + " the configuration of the connection that the caller passes, so a"
                        + " tracker reused across tests reads the configuration of each test.")
                .isNotSameAs(firstCheck);
    }
}
