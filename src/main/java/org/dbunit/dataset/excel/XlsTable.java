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
package org.dbunit.dataset.excel;

import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.DateUtil;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.util.CellAddress;
import org.dbunit.dataset.AbstractTable;
import org.dbunit.dataset.Column;
import org.dbunit.dataset.DataSetException;
import org.dbunit.dataset.DefaultTableMetaData;
import org.dbunit.dataset.ITableMetaData;
import org.dbunit.dataset.datatype.DataType;
import org.dbunit.dataset.datatype.DataTypeException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * @author Manuel Laflamme
 * @author Last changed by: $Author$
 * @version $Revision$ $Date$
 * @since Feb 21, 2003
 */
class XlsTable extends AbstractTable
{

    /**
     * Logger for this class
     */
    private static final Logger logger = LoggerFactory.getLogger(XlsTable.class);

    private final ITableMetaData _metaData;
    private final Sheet _sheet;
    private final Optional<String> _unusedCellsWarning;

    /**
     * The symbols of {@link Locale#ROOT}, so that a formatted number has the ASCII digits, minus
     * sign, and decimal point that {@link BigDecimal} parses, whatever the default locale.
     */
    private final DecimalFormatSymbols symbols = DecimalFormatSymbols.getInstance(Locale.ROOT);

    /**
     * Cache of {@link DecimalFormat} instances keyed by format string, avoiding
     * reconstructing one on every numeric cell read. A format that {@code DecimalFormat} rejects
     * has an empty entry.
     * Tests that run in parallel can share one table, so the cache is concurrent, and a
     * format is used under its own lock, as {@code DecimalFormat} is not thread-safe.
     */
    private final Map<String, Optional<DecimalFormat>> decimalFormatCache =
            new ConcurrentHashMap<>();


    public XlsTable(String sheetName, Sheet sheet) throws DataSetException
    {
        this(sheetName, sheet, "sheet " + sheetName);
    }

    /**
     * Creates the table of a sheet.
     *
     * @param sheetName The name of the sheet, and of the table.
     * @param sheet The sheet.
     * @param sheetDescription What the warning about unused cells calls the sheet, such as "sheet
     *            ACCOUNT in the file accounts.xls".
     * @throws DataSetException If a cell of the first row holds a value that is not text.
     */
    XlsTable(String sheetName, Sheet sheet, String sheetDescription) throws DataSetException
    {
        int rowCount = sheet.getLastRowNum();
        if (rowCount >= 0 && sheet.getRow(0) != null)
        {
            _metaData = createMetaData(sheetName, sheet.getRow(0));
        }
        else
        {
            _metaData = new DefaultTableMetaData(sheetName, new Column[0]);
        }

        _sheet = sheet;
        _unusedCellsWarning = findUnusedCells(sheetDescription);
    }

    /**
     * Returns the warning about the rows, columns, or values of the sheet that dbUnit does not use,
     * as it reads the column names of the first row only up to the first blank cell.
     *
     * @return The warning, or an empty result when dbUnit uses every value of the table.
     */
    Optional<String> getUnusedCellsWarning()
    {
        return _unusedCellsWarning;
    }

    private Optional<String> findUnusedCells(String sheetDescription) throws DataSetException
    {
        int blankColumn = _metaData.getColumns().length;
        if (blankColumn == 0 && hasValueBelowTheFirstRow())
        {
            return Optional.of("dbUnit will not use the rows of the " + sheetDescription
                    + ", as its cell A1 holds no column name.");
        }

        CellAddress blankCell = new CellAddress(0, blankColumn);
        List<String> unusedNames = findColumnNamesAfter(blankColumn);
        if (!unusedNames.isEmpty())
        {
            return Optional.of("dbUnit will not use the columns " + unusedNames + " of the "
                    + sheetDescription + ", as the cell " + blankCell + " before them is blank.");
        }

        // only the column next to the table: an empty column sets notes beside a table apart
        if (hasValueBelowTheFirstRowIn(blankColumn))
        {
            return Optional.of("dbUnit will not use the values below the cell " + blankCell
                    + " of the " + sheetDescription + ", as that cell holds no column name.");
        }
        return Optional.empty();
    }

    private boolean hasValueBelowTheFirstRowIn(int column)
    {
        for (Row row : _sheet)
        {
            Cell cell = row.getCell(column);
            if (row.getRowNum() > 0 && cell != null && cell.getCellType() != CellType.BLANK)
            {
                return true;
            }
        }
        return false;
    }

    private boolean hasValueBelowTheFirstRow()
    {
        for (Row row : _sheet)
        {
            for (Cell cell : row)
            {
                if (row.getRowNum() > 0 && cell.getCellType() != CellType.BLANK)
                {
                    return true;
                }
            }
        }
        return false;
    }

    private List<String> findColumnNamesAfter(int blankColumn)
    {
        List<String> names = new ArrayList<>();
        Row firstRow = _sheet.getRow(0);
        if (firstRow != null)
        {
            for (Cell cell : firstRow)
            {
                // a number beside the table, such as a total, is no column name
                if (cell.getColumnIndex() > blankColumn && isText(cell))
                {
                    names.add(cell.getRichStringCellValue().getString().trim());
                }
            }
        }
        names.removeIf(String::isEmpty);
        return names;
    }

    private static boolean isText(Cell cell)
    {
        CellType type = cell.getCellType();
        if (type == CellType.FORMULA)
        {
            type = cell.getCachedFormulaResultType();
        }
        return type == CellType.STRING;
    }

    static ITableMetaData createMetaData(String tableName, Row sampleRow) throws DataSetException
    {
        logger.debug("createMetaData(tableName={}, sampleRow={}) - start", tableName, sampleRow);

        List columnList = new ArrayList();
        for (int i = 0; ; i++)
        {
            Cell cell = sampleRow.getCell(i);
            if (cell == null)
            {
                break;
            }

            String columnName = readColumnName(tableName, cell);
            if (columnName != null)
            {
            	columnName = columnName.trim();
            }
            
            // Bugfix for issue ID 2818981 - if a cell has a formatting but no name also ignore it
            if(columnName.length()<=0)
            {
                logger.debug("The column name of column # {} is empty - will skip here assuming the last column was reached", i);
                break;
            }
            
            Column column = new Column(columnName, DataType.UNKNOWN);
            columnList.add(column);
        }
        Column[] columns = (Column[])columnList.toArray(new Column[0]);
        return new DefaultTableMetaData(tableName, columns);
    }

    private static String readColumnName(String tableName, Cell cell) throws DataSetException
    {
        try
        {
            return cell.getRichStringCellValue().getString();
        } catch (IllegalStateException e)
        {
            throw new DataSetException("The cell " + cell.getAddress() + " of the sheet "
                    + tableName + " holds no text. The first row of a sheet must hold the column"
                    + " names, as text.", e);
        }
    }

    ////////////////////////////////////////////////////////////////////////////
    // ITable interface

    public int getRowCount()
    {
        logger.debug("getRowCount() - start");

        return Math.max(_sheet.getLastRowNum(), 0);
    }

    public ITableMetaData getTableMetaData()
    {
        logger.debug("getTableMetaData() - start");

        return _metaData;
    }

    public Object getValue(int row, String column) throws DataSetException
    {
        logger.debug("getValue(row={}, columnName={}) - start", row, column);

        assertValidRowIndex(row);

        int columnIndex = getColumnIndex(column);
        Row sheetRow = _sheet.getRow(row + 1);
        if (sheetRow == null)
        {
            return null;
        }

        Cell cell = sheetRow.getCell(columnIndex);
        if (cell == null)
        {
            return null;
        }

        CellType type = cell.getCellType();
        switch (type)
        {
            case NUMERIC:
                CellStyle style = cell.getCellStyle();
                if (DateUtil.isCellDateFormatted(cell))
                {
                    return getDateValue(cell);
                }
                else if(XlsDataSetWriter.DATE_FORMAT_AS_NUMBER_DBUNIT.equals(style.getDataFormatString()))
                {
                    // The special dbunit date format
                    return getDateValueFromJavaNumber(cell);
                }
                else 
                {
                    return getNumericValue(cell);
                }

            case STRING:
                return cell.getRichStringCellValue().getString();

            case FORMULA:
                throw new DataTypeException("Formula not supported at row=" +
                        row + ", column=" + column);

            case BLANK:
                return null;

            case BOOLEAN:
                return cell.getBooleanCellValue() ? Boolean.TRUE : Boolean.FALSE;

            case ERROR:
                throw new DataTypeException("Error at row=" + row +
                        ", column=" + column);

            default:
                throw new DataTypeException("Unsupported type at row=" + row +
                        ", column=" + column);
        }
    }
    
    protected Object getDateValueFromJavaNumber(Cell cell) 
    {
        logger.debug("getDateValueFromJavaNumber(cell={}) - start", cell);
        
        double numericValue = cell.getNumericCellValue();
        BigDecimal numericValueBd = new BigDecimal(String.valueOf(numericValue));
        numericValueBd = stripTrailingZeros(numericValueBd);
        return numericValueBd.longValue();
    }
    
    protected Object getDateValue(Cell cell) 
    {
        logger.debug("getDateValue(cell={}) - start", cell);
        
        double numericValue = cell.getNumericCellValue();
        Date date = DateUtil.getJavaDate(numericValue);
        return date.getTime();
        
        //TODO use a calendar for XLS Date objects when it is supported better by POI
//        HSSFCellStyle style = cell.getCellStyle();
//        HSSFDataFormatter formatter = new HSSFDataFormatter();
//        Format f = formatter.createFormat(cell);
//      String formatted = fomatter.formatCellValue(cell);
//System.out.println("###"+formatted);
//        Date dateValue = cell.getDateCellValue();
    }

    /**
     * Removes all trailing zeros from the end of the given BigDecimal value
     * up to the decimal point.
     * @param value The value to be stripped
     * @return The value without trailing zeros
     */
    private BigDecimal stripTrailingZeros(BigDecimal value)
    {
        if(value.scale()<=0){
            return value;
        }
        
        String valueAsString = String.valueOf(value);
        int idx = valueAsString.indexOf(".");
        if(idx==-1){
            return value;
        }
        
        for(int i=valueAsString.length()-1; i>idx; i--){
            if(valueAsString.charAt(i)=='0'){
                valueAsString = valueAsString.substring(0, i);
            }
            else if(valueAsString.charAt(i)=='.'){
                valueAsString = valueAsString.substring(0, i);
                // Stop when decimal point is reached
                break;
            }
            else{
                break;
            }
        }
        BigDecimal result = new BigDecimal(valueAsString);
        return result;
    }
    
    protected BigDecimal getNumericValue(Cell cell)
    {
        logger.debug("getNumericValue(cell={}) - start", cell);

        String formatString = cell.getCellStyle().getDataFormatString();
        String resultString = null;
        double cellValue = cell.getNumericCellValue();

        if((formatString != null))
        {
            if(!formatString.equals("General") && !formatString.equals("@")) {
                logger.debug("formatString={}", formatString);
                Optional<DecimalFormat> decimalFormat = decimalFormatCache
                        .computeIfAbsent(formatString, this::createDecimalFormat);
                if (decimalFormat.isPresent()) {
                    DecimalFormat nf = decimalFormat.get();
                    synchronized (nf) {
                        resultString = nf.format(cellValue);
                    }
                }
            }
        }
        
        BigDecimal result;
        if(resultString != null) {
            try {
                result = new BigDecimal(resultString);
            }
            catch(NumberFormatException e) {
                logger.debug("Exception occurred while trying create a BigDecimal. value={}", resultString);
                // Probably was not a BigDecimal format retrieved from the excel. Some
                // date formats are not yet recognized by HSSF as DateFormats so that
                // we could get here.
                result = toBigDecimal(cellValue);
            }
        }
        else {
            result = toBigDecimal(cellValue);
        }
        return result;
    }

    /**
     * Creates the {@link DecimalFormat} of an Excel format, or returns an empty result for a
     * format that {@code DecimalFormat} rejects, such as an accounting or a scientific one.
     */
    private Optional<DecimalFormat> createDecimalFormat(String formatString)
    {
        try {
            DecimalFormat decimalFormat = new DecimalFormat(formatString, symbols);
            return Optional.of(decimalFormat);
        }
        catch(IllegalArgumentException e) {
            logger.debug("DecimalFormat rejects the format '{}'; using the values of its cells.",
                    formatString, e);
            return Optional.empty();
        }
    }

    /**
     * @param cellValue
     * @return
     * @since 2.4.6
     */
    private BigDecimal toBigDecimal(double cellValue) 
    {
        String resultString = String.valueOf(cellValue);
        // To ensure that intergral numbers do not have decimal point and trailing zero
        // (to restore backward compatibility and provide a string representation consistent with Excel)
        if (resultString.endsWith(".0")) {
            resultString=resultString.substring(0,resultString.length()-2);
        }
        BigDecimal result = new BigDecimal(resultString);
        return result;
        
    }

    public String toString()
    {
        StringBuilder sb = new StringBuilder();
        sb.append(getClass().getName()).append("[");
        sb.append("_metaData=").append(
                this._metaData == null ? "null" : this._metaData.toString());
        sb.append(", _sheet=").append(
                this._sheet == null ? "null" : "" + this._sheet);
        sb.append(", symbols=").append(
                this.symbols == null ? "null" : "" + this.symbols);
        sb.append("]");
        return sb.toString();
    }
}

