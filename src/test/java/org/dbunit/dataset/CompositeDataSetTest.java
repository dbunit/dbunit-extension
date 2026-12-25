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

package org.dbunit.dataset;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;

import org.dbunit.dataset.datatype.DataType;
import org.dbunit.dataset.xml.FlatXmlDataSetBuilder;
import org.dbunit.dataset.xml.XmlDataSet;
import org.dbunit.testutil.TestUtils;
import org.junit.jupiter.api.Test;

/**
 * @author Manuel Laflamme
 * @author Last changed by: $Author$
 * @version $Revision$ $Date$
 * @since 1.0 (Feb 22, 2002)
 */
class CompositeDataSetTest extends AbstractDataSetTest
{

    @Override
    protected IDataSet createDataSet() throws Exception
    {
        final IDataSet dataSet1 = new XmlDataSet(
                TestUtils.getFileReader("xml/compositeDataSetTest1.xml"));
        assertThat(dataSet1.getTableNames()).as("count before combine (1)")
                .hasSizeLessThan(getExpectedNames().length);

        final IDataSet dataSet2 = new XmlDataSet(
                TestUtils.getFileReader("xml/compositeDataSetTest2.xml"));
        assertThat(dataSet2.getTableNames()).as("count before combine (2)")
                .hasSizeLessThan(getExpectedNames().length);

        return new CompositeDataSet(dataSet1, dataSet2);
    }

    @Override
    protected IDataSet createDuplicateDataSet() throws Exception
    {
        return createCompositeDataSet(false, false);
    }

    @Override
    protected IDataSet createMultipleCaseDuplicateDataSet() throws Exception
    {
        return createCompositeDataSet(false, true);
    }

    @Test
    void testCombineTables_whenCombineEnabled_mergesDuplicateTables() throws Exception
    {
        final CompositeDataSet combinedDataSet =
                createCompositeDataSet(true, false);
        final String[] tableNames = combinedDataSet.getTableNames();
        assertThat(tableNames).as("table count combined").hasSize(2);
        assertThat(tableNames[0]).isEqualTo("DUPLICATE_TABLE");
        assertThat(tableNames[1]).isEqualTo("EMPTY_TABLE");
    }

    @Test
    void testConstructor_threePartsSameTable_valuesReadableAcrossAllParts() throws Exception
    {
        final Column[] columns = new Column[] {new Column("ID", DataType.NUMERIC)};

        final DefaultTable part1 = new DefaultTable("T", columns);
        part1.addRow(new Object[] {Integer.valueOf(1)});
        part1.addRow(new Object[] {Integer.valueOf(2)});

        final DefaultTable part2 = new DefaultTable("T", columns);
        part2.addRow(new Object[] {Integer.valueOf(3)});

        final DefaultTable part3 = new DefaultTable("T", columns);
        part3.addRow(new Object[] {Integer.valueOf(4)});
        part3.addRow(new Object[] {Integer.valueOf(5)});

        final CompositeDataSet dataSet =
                new CompositeDataSet(new ITable[] {part1, part2, part3});
        final ITable combined = dataSet.getTable("T");

        assertThat(combined.getRowCount())
                .as("row count should equal the sum of all three parts.")
                .isEqualTo(5);

        final Object[] expected = {Integer.valueOf(1), Integer.valueOf(2),
                Integer.valueOf(3), Integer.valueOf(4), Integer.valueOf(5)};
        for (int i = 0; i < expected.length; i++)
        {
            assertThat(combined.getValue(i, "ID"))
                    .as("value at row " + i + " should be readable across all three parts.")
                    .isEqualTo(expected[i]);
        }

        assertThat(combined.getTableMetaData())
                .as("metadata should be taken from the first part.")
                .isSameAs(part1.getTableMetaData());
    }

    @Test
    void testConstructor_firstPartHasNoColumns_keepsTheRowsOfTheLaterParts() throws Exception
    {
        final Column[] columns = new Column[] {new Column("ID", DataType.NUMERIC)};
        final DefaultTable partWithoutColumns = new DefaultTable("ACCOUNT");
        final DefaultTable part2 = new DefaultTable("ACCOUNT", columns);
        part2.addRow(new Object[] {Integer.valueOf(1)});
        final DefaultTable part3 = new DefaultTable("ACCOUNT", columns);
        part3.addRow(new Object[] {Integer.valueOf(2)});

        final CompositeDataSet dataSet = new CompositeDataSet(
                new ITable[] {partWithoutColumns, part2, part3});
        final ITable combined = dataSet.getTable("ACCOUNT");

        assertThat(combined.getTableMetaData())
                .as("The combined table must take its columns from the first part that has any, as"
                        + " an operation skips a table without columns and so all its rows.")
                .isSameAs(part2.getTableMetaData());
        assertThat(combined.getValue(0, "ID"))
                .as("The combined table must have the row of the second part.").isEqualTo(1);
        assertThat(combined.getValue(1, "ID"))
                .as("The combined table must have the row of the third part.").isEqualTo(2);
    }

    @Test
    void testConstructor_noPartHasColumns_takesTheMetaDataOfTheFirstPart() throws Exception
    {
        final DefaultTable part1 = new DefaultTable("ACCOUNT");
        final DefaultTable part2 = new DefaultTable("ACCOUNT");

        final CompositeDataSet dataSet = new CompositeDataSet(new ITable[] {part1, part2});

        assertThat(dataSet.getTable("ACCOUNT").getTableMetaData())
                .as("Empty elements alone must still combine into a table without columns, so that"
                        + " an operation can clear it.")
                .isSameAs(part1.getTableMetaData());
    }

    private CompositeDataSet createCompositeDataSet(final boolean combined,
            final boolean multipleCase)
            throws DataSetException, IOException
    {
        final IDataSet dataSet1 = new FlatXmlDataSetBuilder().build(TestUtils
                .getFileReader("xml/compositeDataSetDuplicateTest1.xml"));
        assertThat(dataSet1.getTableNames()).as("count before combine (1)")
                .hasSizeLessThan(getExpectedDuplicateNames().length);

        IDataSet dataSet2 = new FlatXmlDataSetBuilder().build(TestUtils
                .getFileReader("xml/compositeDataSetDuplicateTest2.xml"));
        assertThat(dataSet2.getTableNames()).as("count before combine (2)")
                .hasSizeLessThan(getExpectedDuplicateNames().length);

        if (multipleCase)
        {
            dataSet2 = new LowerCaseDataSet(dataSet2);
        }

        final CompositeDataSet dataSet =
                new CompositeDataSet(dataSet1, dataSet2, combined);
        return dataSet;
    }

}
