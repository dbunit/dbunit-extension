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
package org.dbunit.dataset;

import java.util.ArrayList;
import java.util.List;

/**
 * A forward-only table that records the values that dbUnit reads, so that a test can tell whether
 * dbUnit copies the table.
 *
 * @author Jeff Jensen
 * @since 3.7.0
 */
public class ReadRecordingTable extends ForwardOnlyTable
{
    private final List<String> reads = new ArrayList<>();

    /**
     * Creates a table with the rows of the given table.
     *
     * @param table The table that has the rows.
     */
    public ReadRecordingTable(final ITable table)
    {
        super(table);
    }

    @Override
    public Object getValue(final int row, final String column) throws DataSetException
    {
        final Object value = super.getValue(row, column);
        reads.add(column + " " + row);
        return value;
    }

    /**
     * Returns the values that dbUnit read, in their order.
     *
     * @return The column name and the row number of each value, such as "ID 0".
     */
    public List<String> getReads()
    {
        return reads;
    }
}
