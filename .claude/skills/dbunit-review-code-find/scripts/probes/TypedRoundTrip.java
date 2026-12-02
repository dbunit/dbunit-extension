import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import org.dbunit.dataset.*;
import org.dbunit.dataset.csv.*;
import org.dbunit.dataset.datatype.*;
import org.dbunit.dataset.excel.*;
import org.dbunit.dataset.json.*;
import org.dbunit.dataset.xml.*;
import org.dbunit.dataset.yaml.*;

/** Round trip of tricky VARCHAR values through every file format; prints the values that come back different. */
public class TypedRoundTrip
{
    interface Fmt
    {
        IDataSet roundTrip(IDataSet ds) throws Exception;
    }

    static String esc(String s)
    {
        if (s == null)
            return "<null>";
        StringBuilder sb = new StringBuilder("'");
        for (char ch : s.toCharArray())
        {
            if (ch < 0x20 || ch == 0x7f || ch == 0x85 || ch == 0x2028 || ch == 0x2029 || ch == 0xfeff || ch > 0x7e)
                sb.append(String.format("\\u%04x", (int) ch));
            else
                sb.append(ch);
        }
        return sb.append("'").toString();
    }

    static Object[][] CASES() {
        return new Object[][] {
            {"NUMERIC", DataType.NUMERIC, new java.math.BigDecimal("12.50")},
            {"NUMERIC", DataType.NUMERIC, new java.math.BigDecimal("1E+3")},
            {"NUMERIC", DataType.NUMERIC, new java.math.BigDecimal("0.1000000000000000055511151231257827")},
            {"NUMERIC", DataType.NUMERIC, new java.math.BigDecimal("123456789012345678901234567890")},
            {"NUMERIC", DataType.NUMERIC, new java.math.BigDecimal("-0.00")},
            {"NUMERIC", DataType.NUMERIC, new java.math.BigDecimal("0")},
            {"BIGINT", DataType.BIGINT, Long.MAX_VALUE},
            {"BIGINT", DataType.BIGINT, Long.MIN_VALUE},
            {"BIGINT", DataType.BIGINT, 9007199254740993L},
            {"INTEGER", DataType.INTEGER, Integer.MIN_VALUE},
            {"DOUBLE", DataType.DOUBLE, 0.1d},
            {"DOUBLE", DataType.DOUBLE, 1.0E-10d},
            {"DOUBLE", DataType.DOUBLE, Double.MAX_VALUE},
            {"DOUBLE", DataType.DOUBLE, Double.MIN_VALUE},
            {"DOUBLE", DataType.DOUBLE, -0.0d},
            {"DOUBLE", DataType.DOUBLE, Double.NaN},
            {"DOUBLE", DataType.DOUBLE, Double.POSITIVE_INFINITY},
            {"REAL", DataType.REAL, 1.1f},
            {"BOOLEAN", DataType.BOOLEAN, Boolean.TRUE},
            {"BOOLEAN", DataType.BOOLEAN, Boolean.FALSE},
            {"TIMESTAMP", DataType.TIMESTAMP, java.sql.Timestamp.valueOf("2024-01-15 10:00:00.123456789")},
            {"TIMESTAMP", DataType.TIMESTAMP, java.sql.Timestamp.valueOf("2024-01-15 10:00:00")},
            {"TIMESTAMP", DataType.TIMESTAMP, java.sql.Timestamp.valueOf("1970-01-01 00:00:00")},
            {"TIMESTAMP", DataType.TIMESTAMP, java.sql.Timestamp.valueOf("0001-01-01 00:00:00")},
            {"TIMESTAMP", DataType.TIMESTAMP, java.sql.Timestamp.valueOf("9999-12-31 23:59:59.999999999")},
            {"TIMESTAMP", DataType.TIMESTAMP, java.sql.Timestamp.valueOf("2024-03-31 03:30:00")},
            {"TIMESTAMP", DataType.TIMESTAMP, java.sql.Timestamp.valueOf("2024-10-27 02:30:00")},
            {"TIMESTAMP", DataType.TIMESTAMP, java.sql.Timestamp.valueOf("2024-03-10 02:30:00")},
            {"TIMESTAMP", DataType.TIMESTAMP, java.sql.Timestamp.valueOf("2024-11-03 01:30:00")},
            {"DATE", DataType.DATE, java.sql.Date.valueOf("2024-03-01")},
            {"DATE", DataType.DATE, java.sql.Date.valueOf("1900-01-01")},
            {"TIME", DataType.TIME, java.sql.Time.valueOf("10:30:00")},
            {"TIME", DataType.TIME, java.sql.Time.valueOf("00:00:00")},
            {"BINARY", DataType.VARBINARY, new byte[] {0, 1, 2, (byte) 0xff, (byte) 0x80}},
            {"BINARY", DataType.VARBINARY, new byte[] {}},
            {"BINARY", DataType.VARBINARY, "abc".getBytes(java.nio.charset.StandardCharsets.UTF_8)},
        };
    }

    static String show(Object o) {
        if (o == null) return "<null>";
        if (o instanceof byte[]) return "bytes" + Arrays.toString((byte[]) o);
        if (o instanceof java.math.BigDecimal) return "BD(" + ((java.math.BigDecimal) o).toString() + ")";
        if (o instanceof java.sql.Timestamp) return "TS(" + o + " nanos=" + ((java.sql.Timestamp) o).getNanos() + " ms=" + ((java.sql.Timestamp) o).getTime() + ")";
        return o.getClass().getSimpleName() + "(" + o + ")";
    }

    static boolean same(Object a, Object b) {
        if (a instanceof byte[] && b instanceof byte[]) return Arrays.equals((byte[]) a, (byte[]) b);
        if (a instanceof java.math.BigDecimal && b instanceof java.math.BigDecimal) return ((java.math.BigDecimal) a).compareTo((java.math.BigDecimal) b) == 0;
        if (a instanceof Double && b instanceof Double) return ((Double) a).equals(b);
        if (a instanceof java.sql.Timestamp && b instanceof java.sql.Timestamp) return a.equals(b);
        return Objects.equals(a, b);
    }

    public static void main(String[] args) throws Exception
    {
        Map<String, Fmt> fmts = new LinkedHashMap<>();
        fmts.put("flatxml", ds -> {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            new FlatXmlWriter(o).write(ds);
            return new FlatXmlDataSetBuilder().build(new ByteArrayInputStream(o.toByteArray()));
        });
        fmts.put("xml", ds -> {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            XmlDataSet.write(ds, o);
            return new XmlDataSet(new ByteArrayInputStream(o.toByteArray()));
        });
        fmts.put("csv", ds -> {
            Path dir = Files.createTempDirectory("rt-csv");
            CsvDataSetWriter.write(ds, dir.toFile());
            return new CsvDataSet(dir.toFile());
        });
        fmts.put("json", ds -> {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            JsonDataSet.write(ds, o);
            return new JsonDataSet(new ByteArrayInputStream(o.toByteArray()));
        });
        fmts.put("yaml", ds -> {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            YamlDataSet.write(ds, o);
            return new YamlDataSet(new ByteArrayInputStream(o.toByteArray()));
        });
        fmts.put("xls", ds -> {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            XlsDataSet.write(ds, o);
            return new XlsDataSet(new ByteArrayInputStream(o.toByteArray()));
        });


        Map<String, Integer> mism = new LinkedHashMap<>();
        for (Object[] c : CASES())
        {
            String tname = (String) c[0];
            DataType dt = (DataType) c[1];
            Object v = c[2];
            DefaultTable t = new DefaultTable("T", new Column[] {new Column("ID", DataType.VARCHAR), new Column("V", dt), new Column("W", DataType.VARCHAR)});
            t.addRow(new Object[] {"r1", v, "x"});
            IDataSet ds = new DefaultDataSet(t);
            StringBuilder line = new StringBuilder();
            for (Map.Entry<String, Fmt> e : fmts.entrySet())
            {
                String result = null;
                try
                {
                    IDataSet back = e.getValue().roundTrip(ds);
                    ITable bt = back.getTable("T");
                    Object got = bt.getValue(0, "V");
                    Object cast = dt.typeCast(got);
                    if (!same(v, cast)) result = "got " + show(got) + " cast " + show(cast);
                } catch (Throwable ex)
                {
                    Throwable r = ex;
                    while (r.getCause() != null && r.getCause() != r) r = r.getCause();
                    result = "EX " + ex.getClass().getSimpleName() + ": " + String.valueOf(r.getMessage()).replace("\n", " ");
                    if (result.length() > 140) result = result.substring(0, 140);
                }
                if (result != null)
                {
                    line.append("\n      ").append(e.getKey()).append(" -> ").append(result);
                    mism.merge(e.getKey(), 1, Integer::sum);
                }
            }
            if (line.length() > 0) System.out.println("PROBE " + tname + " " + show(v) + line);
        }
        System.out.println("PROBE mismatches per format: " + mism + " of " + CASES().length + " values, tz=" + java.util.TimeZone.getDefault().getID());
    }
}
