/*
 *
 * The DbUnit Database Testing Framework
 * Copyright (C)2002-2004, DbUnit.org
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
package org.dbunit.dataset.stream;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.concurrent.CountDownLatch;

import org.dbunit.dataset.Column;
import org.dbunit.dataset.DataSetException;
import org.dbunit.dataset.DefaultTableMetaData;
import org.dbunit.dataset.ITable;
import org.dbunit.dataset.ITableMetaData;
import org.dbunit.dataset.datatype.DataType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/**
 * @since 3.4.0
 */
class StreamingIteratorTest
{
    private static final ITableMetaData TABLE_META_DATA =
            new DefaultTableMetaData("TABLE",
                    new Column[] {new Column("COLUMN", DataType.VARCHAR)});

    private static final long BUSY_MILLIS = 200;

    @Test
    @Timeout(10)
    void testGetValue_producerThrowsAfterStartTable_reportsProducerExceptionAsCause()
    {
        final DataSetException producerException =
                new DataSetException("Producer failed after starting the table.");
        final IDataSetProducer producer = new FailingProducer(0, consumer -> {
            throw producerException;
        });

        assertThatThrownBy(() -> {
            final StreamingIterator iterator = new StreamingIterator(producer);
            iterator.next();
            final ITable table = iterator.getTable();
            table.getValue(0, "COLUMN");
        }).as("The consumer must surface the producer's real failure.")
                .isInstanceOf(DataSetException.class)
                .hasMessage("Producer failed after starting the table.")
                .cause().isSameAs(producerException);
    }

    @Test
    @Timeout(10)
    void testNext_producerFailsWhileTheCallerIsBusy_failsWithTheErrorOfTheProducer()
            throws Exception
    {
        final CountDownLatch rowIsRead = new CountDownLatch(1);
        final DataSetException producerException = new DataSetException("Line 6: Broken row.");
        final StreamingIterator iterator = readFirstRow(consumer -> {
            await(rowIsRead);
            throw producerException;
        });

        rowIsRead.countDown();
        runStatementThatTakesAnInterruptAway();

        assertThatThrownBy(iterator::next)
                .as("A driver can take an interrupt away, so the error must come with the rows.")
                .isInstanceOf(DataSetException.class)
                .hasMessage("Line 6: Broken row.")
                .cause().isSameAs(producerException);
    }

    @Test
    @Timeout(10)
    void testNext_producerFails_doesNotInterruptTheCaller() throws Exception
    {
        final CountDownLatch rowIsRead = new CountDownLatch(1);
        final StreamingIterator iterator = readFirstRow(consumer -> {
            await(rowIsRead);
            throw new DataSetException("Line 6: Broken row.");
        });

        rowIsRead.countDown();

        assertThatCode(() -> Thread.sleep(BUSY_MILLIS))
                .as("An interrupt would end a call that has nothing to do with the dataset.")
                .doesNotThrowAnyException();
        assertThatThrownBy(iterator::next)
                .as("The producer failed while the caller was busy.")
                .hasMessage("Line 6: Broken row.");
    }

    @Test
    @Timeout(10)
    void testNext_afterTheProducerFailed_failsAgain() throws Exception
    {
        final StreamingIterator iterator = readFirstRow(consumer -> {
            throw new DataSetException("Line 6: Broken row.");
        });
        assertThatThrownBy(iterator::next).as("The first read after the failure.")
                .hasMessage("Line 6: Broken row.");

        assertThatThrownBy(iterator::next)
                .as("The producer has ended, so a caller that reads on must not wait for it.")
                .isInstanceOf(DataSetException.class)
                .hasMessage("Line 6: Broken row.");
    }

    @Test
    @Timeout(10)
    void testNext_producerFailsAfterTheEndOfTheDataSet_failsInPlaceOfEndingQuietly()
            throws Exception
    {
        final StreamingIterator iterator = readFirstRow(consumer -> {
            consumer.endTable();
            consumer.endDataSet();
            throw new DataSetException("Line 9: Text after the end tag.");
        });

        assertThatThrownBy(iterator::next)
                .as("An XML parser reads on after the end tag of the dataset, and can fail there.")
                .isInstanceOf(DataSetException.class)
                .hasMessage("Line 9: Text after the end tag.");
    }

    @Test
    @Timeout(10)
    void testNext_producerEndsWithAnError_failsInPlaceOfWaitingForever() throws Exception
    {
        final StreamingIterator iterator = readFirstRow(consumer -> {
            throw new NoClassDefFoundError("some/optional/Library");
        });

        assertThatThrownBy(iterator::next)
                .as("The message of such an error does not say what happened, so its class must.")
                .isInstanceOf(DataSetException.class)
                .hasMessage("java.lang.NoClassDefFoundError: some/optional/Library")
                .hasCauseInstanceOf(NoClassDefFoundError.class);
    }

    @Test
    @Timeout(10)
    void testNext_producerFailsWithItsThreadInterrupted_failsInPlaceOfWaitingForever()
            throws Exception
    {
        final StreamingIterator iterator = readFirstRow(consumer -> {
            Thread.currentThread().interrupt();
            throw new DataSetException("Line 6: Broken row.");
        });

        assertThatThrownBy(iterator::next)
                .as("The channel refuses an interrupted thread, but the caller waits for the end.")
                .isInstanceOf(DataSetException.class)
                .hasMessage("Line 6: Broken row.");
    }

    @Test
    @Timeout(10)
    void testNext_otherCodeInterruptsTheCaller_failsNamingTheInterrupt() throws Exception
    {
        final CountDownLatch never = new CountDownLatch(1);
        final StreamingIterator iterator = readFirstRow(consumer -> await(never));

        Thread.currentThread().interrupt();

        assertThatThrownBy(iterator::next)
                .as("Without a failure of the producer, the interrupt is the reason.")
                .isInstanceOf(DataSetException.class)
                .hasMessageStartingWith("Current thread was interrupted (Thread=")
                .hasCauseInstanceOf(InterruptedException.class);
    }

    private static StreamingIterator readFirstRow(final Failure failure) throws DataSetException
    {
        final StreamingIterator iterator =
                new StreamingIterator(new FailingProducer(1, failure));
        iterator.next();
        iterator.getTable().getValue(0, "COLUMN");
        return iterator;
    }

    /** HSQLDB clears the interrupt of a thread that runs a statement. */
    private static void runStatementThatTakesAnInterruptAway()
    {
        try
        {
            Thread.sleep(BUSY_MILLIS);
        } catch (final InterruptedException e)
        {
            // As the driver does, continue without setting the interrupt again
        }
    }

    private static void await(final CountDownLatch latch) throws DataSetException
    {
        try
        {
            latch.await();
        } catch (final InterruptedException e)
        {
            throw new DataSetException(e);
        }
    }

    private interface Failure
    {
        void fail(IDataSetConsumer consumer) throws DataSetException;
    }

    /** Produces a table with the given number of rows, and then fails. */
    private static final class FailingProducer implements IDataSetProducer
    {
        private final int rowCount;
        private final Failure failure;
        private IDataSetConsumer consumer;

        FailingProducer(final int rowCount, final Failure failure)
        {
            this.rowCount = rowCount;
            this.failure = failure;
        }

        @Override
        public void setConsumer(final IDataSetConsumer consumer)
        {
            this.consumer = consumer;
        }

        @Override
        public void produce() throws DataSetException
        {
            consumer.startDataSet();
            consumer.startTable(TABLE_META_DATA);
            for (int i = 0; i < rowCount; i++)
            {
                consumer.row(new Object[] {"value " + i});
            }
            failure.fail(consumer);
        }
    }
}
