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

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import java.sql.SQLException;

import org.dbunit.database.IDatabaseConnection;
import org.dbunit.database.InMemoryDatabaseConnection;
import org.dbunit.dataset.DefaultDataSet;
import org.dbunit.operation.DatabaseOperation;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for how {@link AbstractDatabaseTester} drives its {@link IOperationListener},
 * run against a real H2 in-memory connection (via {@link InMemoryDatabaseConnection}).
 *
 * @since 3.5.4
 */
class AbstractDatabaseTesterTest
{
    private IDatabaseConnection connection;
    private DefaultDatabaseTester tester;
    private IOperationListener listener;

    @BeforeEach
    void setUp() throws Exception
    {
        connection = InMemoryDatabaseConnection.create();
        tester = new DefaultDatabaseTester(connection);
        tester.setDataSet(new DefaultDataSet());
        listener = mock(IOperationListener.class);
        tester.setOperationListener(listener);
    }

    @AfterEach
    void closeConnection() throws Exception
    {
        connection.close();
    }

    @Test
    void testOnSetup_connectionRetrievedThrows_stillNotifiesOperationSetUpFinished()
            throws Exception
    {
        final IllegalStateException failure = new IllegalStateException("connectionRetrieved");
        doThrow(failure).when(listener).connectionRetrieved(connection);

        assertThatThrownBy(() -> tester.onSetup())
                .as("The listener's own failure must propagate unchanged.")
                .isSameAs(failure);

        verify(listener).operationSetUpFinished(connection);
    }

    @Test
    void testOnTearDown_connectionRetrievedThrows_stillNotifiesOperationTearDownFinished()
            throws Exception
    {
        tester.setTearDownOperation(DatabaseOperation.DELETE_ALL);
        final IllegalStateException failure = new IllegalStateException("connectionRetrieved");
        doThrow(failure).when(listener).connectionRetrieved(connection);

        assertThatThrownBy(() -> tester.onTearDown())
                .as("The listener's own failure must propagate unchanged.")
                .isSameAs(failure);

        verify(listener).operationTearDownFinished(connection);
    }

    @Test
    void testOnSetup_connectionRetrievedAndSetUpFinishedThrow_throwsTheFirstWithTheSecondSuppressed()
            throws Exception
    {
        final IllegalStateException failure = new IllegalStateException("connectionRetrieved");
        final IllegalStateException finishedFailure = new IllegalStateException("setUpFinished");
        doThrow(failure).when(listener).connectionRetrieved(connection);
        doThrow(finishedFailure).when(listener).operationSetUpFinished(connection);

        assertThatThrownBy(() -> tester.onSetup())
                .as("The finished notification's failure must not replace the first one.")
                .isSameAs(failure).hasSuppressedException(finishedFailure);
    }

    @Test
    void testOnTearDown_connectionRetrievedAndTearDownFinishedThrow_throwsTheFirstWithTheSecondSuppressed()
            throws Exception
    {
        tester.setTearDownOperation(DatabaseOperation.DELETE_ALL);
        final IllegalStateException failure = new IllegalStateException("connectionRetrieved");
        final IllegalStateException finishedFailure = new IllegalStateException("tearDownFinished");
        doThrow(failure).when(listener).connectionRetrieved(connection);
        doThrow(finishedFailure).when(listener).operationTearDownFinished(connection);

        assertThatThrownBy(() -> tester.onTearDown())
                .as("The finished notification's failure must not replace the first one.")
                .isSameAs(failure).hasSuppressedException(finishedFailure);
    }

    @Test
    void testOnSetup_connectionRetrievedAndSetUpFinishedThrowTheSameInstance_throwsItUnchanged()
            throws Exception
    {
        final IllegalStateException failure = new IllegalStateException("The stored failure.");
        doThrow(failure).when(listener).connectionRetrieved(connection);
        doThrow(failure).when(listener).operationSetUpFinished(connection);

        assertThatThrownBy(() -> tester.onSetup())
                .as("A throwable cannot suppress itself, so it must be thrown unchanged.")
                .isSameAs(failure).hasNoSuppressedExceptions();
    }

    @Test
    void testOnSetup_operationAndSetUpFinishedThrow_throwsTheFirstWithTheSecondSuppressed()
            throws Exception
    {
        final SQLException failure = new SQLException("The set up operation failed.");
        final IllegalStateException finishedFailure = new IllegalStateException("setUpFinished");
        final DatabaseOperation operation = mock(DatabaseOperation.class);
        doThrow(failure).when(operation).execute(any(), any());
        doThrow(finishedFailure).when(listener).operationSetUpFinished(connection);
        tester.setSetUpOperation(operation);

        assertThatThrownBy(() -> tester.onSetup())
                .as("The finished notification's failure must not hide why the set up failed.")
                .isSameAs(failure).hasSuppressedException(finishedFailure);
    }

    @Test
    void testOnTearDown_operationAndTearDownFinishedThrow_throwsTheFirstWithTheSecondSuppressed()
            throws Exception
    {
        final SQLException failure = new SQLException("The tear down operation failed.");
        final IllegalStateException finishedFailure = new IllegalStateException("tearDownFinished");
        final DatabaseOperation operation = mock(DatabaseOperation.class);
        doThrow(failure).when(operation).execute(any(), any());
        doThrow(finishedFailure).when(listener).operationTearDownFinished(connection);
        tester.setTearDownOperation(operation);

        assertThatThrownBy(() -> tester.onTearDown())
                .as("The finished notification's failure must not hide why the tear down failed.")
                .isSameAs(failure).hasSuppressedException(finishedFailure);
    }

    @Test
    void testOnSetup_onlySetUpFinishedThrows_throwsItAfterNotifyingOnce() throws Exception
    {
        final IllegalStateException finishedFailure = new IllegalStateException("setUpFinished");
        doThrow(finishedFailure).when(listener).operationSetUpFinished(connection);

        assertThatThrownBy(() -> tester.onSetup())
                .as("With no failure before it, the finished notification's failure must propagate.")
                .isSameAs(finishedFailure).hasNoSuppressedExceptions();

        verify(listener).operationSetUpFinished(connection);
    }
}
