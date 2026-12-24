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

package org.dbunit.util.fileloader;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.HashMap;
import java.util.Map;

import org.dbunit.dataset.DataSetException;
import org.dbunit.dataset.IDataSet;
import org.dbunit.dataset.ITable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * @author Jeff Jensen
 * @since 3.7.0
 */
class JsonDataFileLoaderTest
{
    JsonDataFileLoader loader = null;

    @BeforeEach
    protected void setUp() throws Exception
    {
        loader = new JsonDataFileLoader();
    }

    @Test
    void testLoad_withValidJsonFile_returnsDataSetWithExpectedTablesAndRows()
            throws DataSetException
    {
        final String filename = "/json/dataSetTest.json";
        final IDataSet ds = loader.load(filename);

        assertThat(ds.getTableNames()).as("Unexpected tables in dataset.")
                .containsExactlyInAnyOrder("TEST_TABLE", "SECOND_TABLE",
                        "EMPTY_TABLE", "PK_TABLE", "ONLY_PK_TABLE",
                        "EMPTY_MULTITYPE_TABLE");
        assertThat(ds.getTable("TEST_TABLE").getRowCount())
                .as("TEST_TABLE must have 6 rows.").isEqualTo(6);
    }

    @Test
    void testConstructor_replacementObjects_replacesTheValue() throws DataSetException
    {
        final Map<String, Object> replacementObjects = new HashMap<>();
        replacementObjects.put("row 0", "object");
        final DataFileLoader replacingLoader = new JsonDataFileLoader(replacementObjects);

        final IDataSet ds = replacingLoader.load("/org/dbunit/util/fileloader/test.json");

        assertThat(ds.getTable("TEST_TABLE").getValue(0, "COL0"))
                .as("The loader must apply the replacement objects of its constructor.")
                .isEqualTo("object");
    }

    @Test
    void testConstructor_replacementObjectsAndSubstrings_replacesBoth() throws DataSetException
    {
        final Map<String, Object> replacementObjects = new HashMap<>();
        replacementObjects.put("row 0", "object");
        final Map<String, String> replacementSubstrings = new HashMap<>();
        replacementSubstrings.put("val", "substring");
        final DataFileLoader replacingLoader =
                new JsonDataFileLoader(replacementObjects, replacementSubstrings);

        final IDataSet ds = replacingLoader.load("/org/dbunit/util/fileloader/test.json");
        final ITable table = ds.getTable("TEST_TABLE");

        assertThat(table.getValue(0, "COL0"))
                .as("The loader must apply the replacement objects of its constructor.")
                .isEqualTo("object");
        assertThat(table.getValue(0, "COL1"))
                .as("The loader must apply the replacement substrings of its constructor.")
                .isEqualTo("substring 0");
    }

    @Test
    void testLoadDataSet_validFile_closesTheStreamItOpened() throws Exception
    {
        final StreamCloseRecordingUrl recordingUrl =
                new StreamCloseRecordingUrl("/org/dbunit/util/fileloader/test.json");

        final IDataSet ds = loader.loadDataSet(recordingUrl.getUrl());

        assertThat(ds.getTableNames()).as("The file must still load.")
                .containsExactly("TEST_TABLE");
        assertThat(recordingUrl.isStreamClosed())
                .as("The loader opened the stream, so it must close it once it has read the file.")
                .isTrue();
    }

    @Test
    void testLoadDataSet_malformedFile_closesTheStreamItOpenedAndFails() throws Exception
    {
        // not JSON at all, so reading it fails
        final StreamCloseRecordingUrl recordingUrl =
                new StreamCloseRecordingUrl("/org/dbunit/util/fileloader/malformed.xml");

        assertThatThrownBy(() -> loader.loadDataSet(recordingUrl.getUrl()))
                .as("A malformed file must fail to load.")
                .isInstanceOf(DataSetException.class);

        assertThat(recordingUrl.isStreamClosed())
                .as("The loader must close the stream it opened, also when it cannot read the file.")
                .isTrue();
    }
}
