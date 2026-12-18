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

import java.util.function.Consumer;

import org.dbunit.database.IDatabaseConnection;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Tells an observer about each connection that an {@link org.dbunit.AbstractDatabaseTester}
 * retrieves for its setup or teardown operation on the calling thread while
 * {@link #observe(Consumer, TesterCall)} runs a call, such as the tester's {@code onSetup()}. The
 * observer sees the connection after the tester's operation listener has seen it, and so after the
 * listener has configured it, and before the operation runs. The JUnit Jupiter
 * {@code DbUnitExtension}, which holds no connection of its own, warns this way about the
 * connections of the tester's {@code onSetup()} and {@code onTearDown()}.
 *
 * <p>Outside such a call, and for a tester that does not extend
 * {@link org.dbunit.AbstractDatabaseTester}, no observer hears of a connection. An observer only
 * watches: when it throws, the tester logs the failure at DEBUG and goes on as if no observer were
 * set. Each thread has its own observer, so tests that run in parallel observe their own testers.
 *
 * <p>This type is internal to dbUnit; it is public only for use across dbUnit's packages and
 * may change in a minor release.
 *
 * @author Jeff Jensen
 * @since 3.6.0
 */
public class TesterConnectionObserver
{
    private static final Logger log = LoggerFactory.getLogger(TesterConnectionObserver.class);

    private static final ThreadLocal<Consumer<IDatabaseConnection>> OBSERVER = new ThreadLocal<>();

    /**
     * A call to a tester, such as its {@code onSetup()}, during which the connections it retrieves
     * are observed.
     */
    @FunctionalInterface
    public interface TesterCall
    {
        /**
         * Runs the call.
         *
         * @throws Exception If the call fails.
         */
        void run() throws Exception;
    }

    private TesterConnectionObserver()
    {
    }

    /**
     * Runs a call with an observer of the connections that a tester retrieves on this thread
     * during it. Afterwards, also when the call fails, the observer that the call replaced, if
     * any, observes again.
     *
     * @param observer The observer to tell about each retrieved connection.
     * @param call The call to run, such as a tester's {@code onSetup()}.
     * @throws Exception The failure of the call, unchanged.
     */
    public static void observe(final Consumer<IDatabaseConnection> observer, final TesterCall call)
            throws Exception
    {
        final Consumer<IDatabaseConnection> replaced = OBSERVER.get();
        OBSERVER.set(observer);
        try
        {
            call.run();
        } finally
        {
            if (replaced == null)
            {
                OBSERVER.remove();
            } else
            {
                OBSERVER.set(replaced);
            }
        }
    }

    /**
     * Tells this thread's observer, if any, about a connection that a tester retrieved for its
     * operation. A failure of the observer is logged at DEBUG and not thrown.
     *
     * @param connection The connection the tester retrieved.
     */
    public static void connectionRetrieved(final IDatabaseConnection connection)
    {
        final Consumer<IDatabaseConnection> observer = OBSERVER.get();
        if (observer == null)
        {
            return;
        }

        try
        {
            observer.accept(connection);
        } catch (final RuntimeException e)
        {
            log.debug("An observer of the tester's connections failed; the tester goes on", e);
        }
    }
}
