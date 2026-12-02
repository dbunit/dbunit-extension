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

package org.dbunit.dataset.yaml;

import org.dbunit.dataset.Column;
import org.dbunit.dataset.DataSetException;
import org.dbunit.dataset.IDataSet;
import org.dbunit.dataset.RequiredLibrary;
import org.dbunit.dataset.ITable;
import org.dbunit.dataset.ITableIterator;
import org.dbunit.dataset.ITableMetaData;
import org.dbunit.dataset.RowOutOfBoundsException;
import org.dbunit.dataset.JdbcEscapeText;
import org.yaml.snakeyaml.DumperOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.nodes.Node;
import org.yaml.snakeyaml.nodes.Tag;
import org.yaml.snakeyaml.representer.Represent;
import org.yaml.snakeyaml.representer.Representer;

import java.io.Writer;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Writes an {@link IDataSet} to a {@link Writer} in YAML format.
 *
 * <p>The writer leaves a null cell, or a cell with no value, out of the mapping of a row,
 * except in the first row that has the column, for each table name. That row carries the
 * column with {@code null} for such a cell, so a column that is null in every row still
 * appears in the output and survives a read-back, also when the table name occurs more
 * than once in the dataset.
 *
 * <p>The writer writes a date, a time or a timestamp as the JDBC escape text that the column
 * types parse, see {@link JdbcEscapeText}, where SnakeYAML would write an instant in UTC, so
 * that a date reads back as the same day, and a timestamp as the same date and time, in any
 * time zone. It writes a value of any type other than a string, a number, a boolean, an array, a
 * collection or a map, such as a {@link java.util.UUID}, as its {@code toString()} text.
 *
 * <p>The writer writes a {@link java.math.BigDecimal} without a fraction, the value of a
 * {@code NUMERIC(p,0)}, {@code DECIMAL(p,0)} or Oracle {@code NUMBER(p)} column, as an integer.
 * SnakeYAML would write it with the tag {@code !!float}, which the reader keeps, so that the cell
 * would read back as a {@code double} and a value of more than about 15 digits would change.
 *
 * <p>The writer writes text that holds a control character, such as a form feed, a NUL or an
 * escape character, as a double-quoted value with YAML escapes, so that it reads back as the
 * same text. SnakeYAML's default would write such text as a {@code !!binary} value, which the
 * reader returns as bytes, and a text column would store the Base64 text of the value. A byte
 * array, a BLOB value, is not text, and the writer still writes it as {@code !!binary}.
 * The writer also writes text with a NEL (U+0085), a control character that YAML 1.1 reads as a
 * line break, as a double-quoted value, where SnakeYAML would write it as a block value, which
 * reads the NEL back as a line feed. The writer rejects text with an unpaired high surrogate
 * before another character with a {@link DataSetException}, as SnakeYAML would write the two as
 * one other character.
 *
 * @author Björn Beskow
 * @version $Revision$ $Date$
 */
class YamlWriter
{

    private Yaml _yaml;
    private Writer _out;
    private boolean _useFlowStyle;

    /**
     * Creates a writer that writes block style YAML to {@code out}.
     *
     * @param out The writer to write the dataset to.
     */
    public YamlWriter(Writer out)
    {
        this(out, false);
    }

    /**
     * Creates a writer that writes YAML to {@code out} in the given style.
     *
     * @param out The writer to write the dataset to.
     * @param useFlowStyle Whether to write flow style YAML instead of block style.
     */
    public YamlWriter(Writer out, boolean useFlowStyle)
    {
        RequiredLibrary.SNAKEYAML.requireUnchecked(YamlWriter.class);
        this._out = out;
        this._useFlowStyle = useFlowStyle;
    }

    /**
     * Sets the style of the YAML that {@link #write(IDataSet)} writes.
     *
     * @param useFlowStyle Whether to write flow style YAML instead of block style.
     */
    public void setUseFlowStyle(boolean useFlowStyle)
    {
        this._useFlowStyle = useFlowStyle;
    }

    /**
     * Writes every table of {@code dataSet} as a YAML mapping from table name to rows, with each
     * value written as the class Javadoc describes: a date or time as JDBC escape text, so the
     * file reads back as the same day and time in any time zone.
     *
     * @param dataSet The dataset to write.
     * @throws DataSetException If reading the dataset fails.
     */
    public void write(IDataSet dataSet) throws DataSetException
    {
        LinkedHashMap<String, List<LinkedHashMap<String, Object>>> dataSetAsMap = dataSetAsMap(dataSet);
        DumperOptions options = newDumperOptions();
        if (_useFlowStyle)
        {
            options.setDefaultFlowStyle(DumperOptions.FlowStyle.FLOW);
            options.setPrettyFlow(true);
        } else
        {
            options.setDefaultFlowStyle(DumperOptions.FlowStyle.BLOCK);
            options.setIndent(4);
            options.setIndicatorIndent(2);
        }
        _yaml = NextLineQuotingRepresenter.newYaml(options);
        _yaml.dump(dataSetAsMap, _out);
    }

    private static DumperOptions newDumperOptions()
    {
        try
        {
            DumperOptions options = new DumperOptions();
            // Text must stay text on read-back: the default style writes a string with a control
            // character as !!binary, which the reader returns as bytes.
            options.setNonPrintableStyle(DumperOptions.NonPrintableStyle.ESCAPE);
            return options;
        } catch (NoSuchMethodError | NoClassDefFoundError e)
        {
            throw YamlProducer.snakeYamlTooOld(e);
        }
    }

    /**
     * Represents a string that holds a NEL (U+0085) as a double-quoted value, which escapes the
     * NEL, and leaves every other string to SnakeYAML. SnakeYAML writes a string with a NEL as a
     * block value, as it does a string with a line feed, and YAML 1.1 reads a NEL in a block
     * value as a line break, which it returns as a line feed. It also builds the {@link Yaml}, so
     * that loading {@link YamlWriter} does not itself need SnakeYAML and its constructor can say
     * what is missing.
     */
    private static class NextLineQuotingRepresenter extends Representer
    {
        private static final char NEXT_LINE = '\u0085';

        /**
         * Returns a {@link Yaml} that writes with {@code options} and this representer.
         */
        static Yaml newYaml(DumperOptions options)
        {
            return new Yaml(new NextLineQuotingRepresenter(options), options);
        }

        NextLineQuotingRepresenter(DumperOptions options)
        {
            super(options);
            final Represent defaultStringRepresent = this.representers.get(String.class);
            this.representers.put(String.class,
                    data -> representString(data, defaultStringRepresent));
        }

        private Node representString(Object data, Represent defaultStringRepresent)
        {
            final String text = data.toString();
            final boolean holdsANextLine = text.indexOf(NEXT_LINE) >= 0;
            if (holdsANextLine)
            {
                return representScalar(Tag.STR, text, DumperOptions.ScalarStyle.DOUBLE_QUOTED);
            }
            return defaultStringRepresent.representData(data);
        }
    }

    private LinkedHashMap<String, List<LinkedHashMap<String, Object>>> dataSetAsMap(IDataSet dataSet) throws DataSetException
    {
        LinkedHashMap<String, List<LinkedHashMap<String, Object>>> result = new LinkedHashMap<>();
        Map<String, Set<String>> writtenColumnsByTable = new HashMap<>();
        ITableIterator iterator = dataSet.iterator();
        while (iterator.next())
        {
            ITableMetaData tableMetaData = iterator.getTableMetaData();
            List<LinkedHashMap<String, Object>> tableRows =
                    result.computeIfAbsent(tableMetaData.getTableName(), name -> new ArrayList<>());
            Set<String> writtenColumns = writtenColumnsByTable
                    .computeIfAbsent(tableMetaData.getTableName(), name -> new HashSet<>());
            ITable table = iterator.getTable();
            Column[] columns = tableMetaData.getColumns();
            if (columns.length == 0)
            {
                addEmptyRows(tableRows, table);
                continue;
            }
            int rowCount = rowCountOf(table);
            try
            {
                for (int row = 0; row < rowCount; row++)
                {
                    LinkedHashMap<String, Object> rowMap = new LinkedHashMap<>();
                    for (Column column : columns)
                    {
                        String columnName = column.getColumnName();
                        Object value = table.getValue(row, columnName);
                        boolean noValue = value == null || value == ITable.NO_VALUE;
                        String columnKey = columnName.toUpperCase(Locale.ENGLISH);
                        boolean firstWriteOfColumn = writtenColumns.add(columnKey);
                        if (noValue)
                        {
                            // The first row that has the column carries it, so that a column that
                            // is null in every row still appears in the document and survives a
                            // read-back.
                            if (firstWriteOfColumn)
                            {
                                rowMap.put(columnName, null);
                            }
                        } else
                        {
                            Object yamlValue = yamlValueOf(value);
                            if (hasSurrogateThatSnakeYamlChanges(yamlValue))
                            {
                                throw new DataSetException("Column '" + columnName + "' of row "
                                        + row + " of table '" + tableMetaData.getTableName()
                                        + "' holds text with an unpaired surrogate, half of a"
                                        + " character such as an emoji, which YAML cannot hold:"
                                        + " it would read back as another character.");
                            }
                            rowMap.put(columnName, yamlValue);
                        }
                    }
                    tableRows.add(rowMap);
                }
            } catch (RowOutOfBoundsException e)
            {
                // The rows of the table are exhausted, as a streaming table reports it.
            }
        }
        return result;
    }

    /**
     * Adds an empty row for each row of a table with no columns, so the row count survives a
     * read-back. A table that cannot tell its row count, such as a streaming table, gets no row,
     * as its rows cannot be counted without a column to read.
     */
    private static void addEmptyRows(List<LinkedHashMap<String, Object>> rows, ITable table)
    {
        int rowCount = rowCountOf(table);
        boolean countKnown = rowCount != Integer.MAX_VALUE;
        if (countKnown)
        {
            for (int row = 0; row < rowCount; row++)
            {
                rows.add(new LinkedHashMap<>());
            }
        }
    }

    /**
     * Returns the value as SnakeYAML writes it as a plain value: a string, a number, a boolean, a
     * byte array as they are, a {@link BigDecimal} without a fraction as an integer, and any other
     * value, such as a {@link java.util.UUID}, as its {@code toString()} text. SnakeYAML writes
     * the other value with a global tag, which the reader refuses, or as an empty mapping, which
     * loses the value. It writes a {@code BigDecimal} without a fraction, such as {@code 5}, with
     * the tag {@code !!float} and its digits in quotes, as the digits alone read as an integer,
     * and the reader keeps the type that an explicit tag names, so the cell would arrive as a
     * {@code double}, which holds about 15 to 17 significant digits. A {@code BigDecimal} with a
     * fraction or an exponent, such as {@code 12.50} or {@code 1E+3}, needs no tag, and the reader
     * keeps its text. An array, a collection or a map stays as it is, as YAML has a sequence and
     * a mapping for it, which the reader rejects in a cell with a message that names the table,
     * the row and the column, where the text of the array object would read back without a word.
     */
    private static Object yamlValueOf(Object value)
    {
        Object escaped = JdbcEscapeText.of(value);
        if (escaped instanceof BigDecimal)
        {
            final BigDecimal decimal = (BigDecimal) escaped;
            final boolean hasNoFraction = decimal.scale() == 0;
            if (hasNoFraction)
            {
                return decimal.toBigIntegerExact();
            }
        }
        if (escaped instanceof String || escaped instanceof Number || escaped instanceof Boolean
                || escaped instanceof Collection || escaped instanceof Map
                || escaped.getClass().isArray())
        {
            return escaped;
        }
        return escaped.toString();
    }

    /**
     * Returns whether the value is text that SnakeYAML would write as other text: its escapes join
     * a high surrogate with the character behind it, even when that is not a low surrogate. It
     * keeps a high surrogate at the end of the text and a low surrogate alone.
     */
    private static boolean hasSurrogateThatSnakeYamlChanges(Object value)
    {
        if (!(value instanceof String))
        {
            return false;
        }
        String text = (String) value;
        for (int i = 0; i < text.length() - 1; i++)
        {
            boolean isHigh = Character.isHighSurrogate(text.charAt(i));
            boolean isPaired = Character.isLowSurrogate(text.charAt(i + 1));
            if (isHigh && !isPaired)
            {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns the row count of the table, or an unbounded count for a table that cannot tell it,
     * such as a streaming table, whose rows end with a {@link RowOutOfBoundsException}.
     */
    private static int rowCountOf(ITable table)
    {
        try
        {
            return table.getRowCount();
        } catch (UnsupportedOperationException e)
        {
            return Integer.MAX_VALUE;
        }
    }
}
