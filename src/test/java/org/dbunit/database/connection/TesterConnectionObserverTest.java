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
package org.dbunit.database.connection;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import org.dbunit.database.IDatabaseConnection;
import org.junit.jupiter.api.Test;

class TesterConnectionObserverTest
{
    private final IDatabaseConnection connection = mock(IDatabaseConnection.class);

    @Test
    void testConnectionRetrieved_insideObserve_tellsTheObserver() throws Exception
    {
        final List<IDatabaseConnection> observed = new ArrayList<>();

        TesterConnectionObserver.observe(observed::add,
                () -> TesterConnectionObserver.connectionRetrieved(connection));

        assertThat(observed).as("The observer must be told about a connection retrieved while"
                + " its call runs.").containsExactly(connection);
    }

    @Test
    void testConnectionRetrieved_afterObserveReturned_tellsNoObserver() throws Exception
    {
        final List<IDatabaseConnection> observed = new ArrayList<>();
        TesterConnectionObserver.observe(observed::add, () -> {
        });

        TesterConnectionObserver.connectionRetrieved(connection);

        assertThat(observed).as("The observer must hear only of connections retrieved during"
                + " its own call, not of a later one, such as one a test method retrieves.")
                .isEmpty();
    }

    @Test
    void testObserve_nestedCall_restoresTheOuterObserverAfterIt() throws Exception
    {
        final List<String> observed = new ArrayList<>();

        TesterConnectionObserver.observe(retrieved -> observed.add("outer"), () -> {
            TesterConnectionObserver.observe(retrieved -> observed.add("inner"),
                    () -> TesterConnectionObserver.connectionRetrieved(connection));
            TesterConnectionObserver.connectionRetrieved(connection);
        });

        assertThat(observed).as("A nested call must not end the observation of the call around"
                + " it.").containsExactly("inner", "outer");
    }

    @Test
    void testObserve_callThrows_throwsItAndRestoresNoObserver()
    {
        final List<IDatabaseConnection> observed = new ArrayList<>();
        final Exception failure = new Exception("onSetup() failed");

        assertThatThrownBy(() -> TesterConnectionObserver.observe(observed::add, () -> {
            throw failure;
        })).as("The failure of the call must reach the caller unchanged.").isSameAs(failure);
        TesterConnectionObserver.connectionRetrieved(connection);

        assertThat(observed).as("A failed call must end the observation too.").isEmpty();
    }

    @Test
    void testConnectionRetrieved_observerThrows_throwsNothing() throws Exception
    {
        final List<String> after = new ArrayList<>();

        TesterConnectionObserver.observe(retrieved -> {
            throw new IllegalStateException("broken warning");
        }, () -> {
            TesterConnectionObserver.connectionRetrieved(connection);
            after.add("operation");
        });

        assertThat(after).as("A failing observer must not change what the tester does next.")
                .containsExactly("operation");
    }

    @Test
    void testConnectionRetrieved_anotherThread_tellsNotTheObserverOfThisThread() throws Exception
    {
        final List<IDatabaseConnection> observed = new ArrayList<>();
        final AtomicReference<Throwable> otherThreadFailure = new AtomicReference<>();

        TesterConnectionObserver.observe(observed::add, () -> {
            final Thread other = new Thread(
                    () -> TesterConnectionObserver.connectionRetrieved(connection));
            other.setUncaughtExceptionHandler((thread, failure) -> otherThreadFailure.set(failure));
            other.start();
            other.join();
        });

        assertThat(otherThreadFailure.get()).as("The other thread must run without a failure.")
                .isNull();
        assertThat(observed).as("Tests that run in parallel each observe their own tester's"
                + " connections only.").isEmpty();
    }
}
