import java.io.*;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.sql.*;
import java.util.*;
import org.dbunit.Assertion;
import org.dbunit.database.*;
import org.dbunit.dataset.*;
import org.dbunit.dataset.csv.*;
import org.dbunit.dataset.excel.*;
import org.dbunit.dataset.filter.DefaultColumnFilter;
import org.dbunit.dataset.json.*;
import org.dbunit.dataset.xml.*;
import org.dbunit.dataset.yaml.*;
import org.dbunit.operation.DatabaseOperation;

/**
 * Export every common column type from a real H2 table through each writer, read the file back, then
 * (1) verify the file against the database it came from and (2) CLEAN_INSERT it again and compare the stored values.
 */
public class ExportVerify
{
    interface Fmt
    {
        IDataSet roundTrip(IDataSet ds) throws Exception;
    }


    static Map<Integer, Map<String, String>> snapshot(Connection jdbc) throws Exception
    {
        Map<Integer, Map<String, String>> got = new TreeMap<>();
        try (Statement s = jdbc.createStatement(); ResultSet rs = s.executeQuery("SELECT * FROM T ORDER BY ID"))
        {
            ResultSetMetaData md = rs.getMetaData();
            while (rs.next())
            {
                Map<String, String> row = new LinkedHashMap<>();
                for (int i = 2; i <= md.getColumnCount(); i++)
                {
                    Object v = rs.getObject(i);
                    row.put(md.getColumnName(i), v instanceof byte[] ? "bytes" + Arrays.toString((byte[]) v) : String.valueOf(v));
                }
                got.put(rs.getInt(1), row);
            }
        }
        return got;
    }

    static String describe(Throwable t)
    {
        Throwable r = t;
        while (r.getCause() != null && r.getCause() != r)
            r = r.getCause();
        String m = String.valueOf(t.getMessage()).replace("\n", " ");
        if (m.length() > 170)
            m = m.substring(0, 170);
        return t.getClass().getSimpleName() + ": " + m;
    }

    public static void main(String[] args) throws Exception
    {
        Class.forName("org.h2.Driver");
        Connection jdbc = DriverManager.getConnection("jdbc:h2:mem:ev;DB_CLOSE_DELAY=-1");
        String ddl = "CREATE TABLE T (ID INT PRIMARY KEY, I INT, BI BIGINT, N0 NUMERIC(30,0), N2 NUMERIC(30,2), D DOUBLE PRECISION, R REAL, B BOOLEAN, "
                + "V VARCHAR(100), C CLOB, BIN VARBINARY(100), DT DATE, TM TIME, TS TIMESTAMP(9), TSZ TIMESTAMP(9) WITH TIME ZONE)";
        String[] inserts = {
                "INSERT INTO T VALUES (1, 2147483647, 9223372036854775807, 123456789012345678901234567890, 12345678901234567890.12, 0.1, 1.1, TRUE, 'plain', 'clob text', X'00ff80', DATE '2024-03-01', TIME '10:30:00', TIMESTAMP '2024-01-15 10:00:00.123456789', TIMESTAMP WITH TIME ZONE '2024-01-15 10:00:00.5+01:00')",
                "INSERT INTO T VALUES (2, -2147483648, -9223372036854775808, 0, -0.01, 1.0E-10, -3.4E38, FALSE, 'a b  c', '', X'', DATE '1900-01-01', TIME '00:00:00', TIMESTAMP '1970-01-01 00:00:00', TIMESTAMP WITH TIME ZONE '2024-07-01 12:00:00-05:00')",
                "INSERT INTO T VALUES (3, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL)",
                "INSERT INTO T VALUES (4, 0, 9007199254740993, 9007199254740993, 1.10, 1.7976931348623157E308, 1.4E-45, TRUE, 'ünï 日本 😀', 'multi\nline', X'41', DATE '9999-12-31', TIME '23:59:59', TIMESTAMP '9999-12-31 23:59:59.999999999', TIMESTAMP WITH TIME ZONE '2024-12-31 23:59:59.999999999+14:00')"};
        try (Statement s = jdbc.createStatement())
        {
            s.execute(ddl);
            for (String i : inserts)
                s.execute(i);
        }
        IDatabaseConnection c = new DatabaseConnection(jdbc, "PUBLIC");
        ReImport.original = snapshot(jdbc);
        c.getConfig().setProperty(DatabaseConfig.PROPERTY_DATATYPE_FACTORY, new org.dbunit.ext.h2.H2DataTypeFactory());
        c.getConfig().setFeature(DatabaseConfig.FEATURE_ALLOW_EMPTY_FIELDS, true);

        Map<String, Fmt> fmts = new LinkedHashMap<>();
        fmts.put("flatxml", ds -> {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            new FlatXmlWriter(o).write(ds);
            return new FlatXmlDataSetBuilder().setColumnSensing(true).build(new ByteArrayInputStream(o.toByteArray()));
        });
        fmts.put("xml", ds -> {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            XmlDataSet.write(ds, o);
            return new XmlDataSet(new ByteArrayInputStream(o.toByteArray()));
        });
        fmts.put("csv", ds -> {
            Path dir = Files.createTempDirectory("ev-csv");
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

        String[] columns = {"I", "BI", "N0", "N2", "D", "R", "B", "V", "C", "BIN", "DT", "TM", "TS", "TSZ"};
        for (Map.Entry<String, Fmt> e : fmts.entrySet())
        {
            String name = e.getKey();
            IDataSet back;
            try
            {
                back = e.getValue().roundTrip(c.createDataSet(new String[] {"T"}));
            } catch (Throwable t)
            {
                System.out.println("PROBE " + name + ": EXPORT/READ FAILS " + describe(t));
                continue;
            }
            // per column verification against the live database
            List<String> bad = new ArrayList<>();
            for (String col : columns)
            {
                try
                {
                    ITable expected = new SortedTable(DefaultColumnFilter.includedColumnsTable(back.getTable("T"), new String[] {"ID", col}), new String[] {"ID"});
                    ITable actual = new SortedTable(DefaultColumnFilter.includedColumnsTable(c.createDataSet(new String[] {"T"}).getTable("T"), new String[] {"ID", col}), new String[] {"ID"});
                    Assertion.assertEquals(expected, actual);
                } catch (Throwable t)
                {
                    bad.add(col + " [" + describe(t).replace("value (table=T, ", "(") + "]");
                }
            }
            System.out.println("PROBE " + name + " verify-against-source failures: " + (bad.isEmpty() ? "none" : bad.size()));
            for (String b : bad)
                System.out.println("PROBE      " + b);
            // re-import and compare the stored values with the originals, column by column
            try
            {
                DatabaseOperation.CLEAN_INSERT.execute(c, back);
                List<String> changed = new ArrayList<>();
                try (Statement s = jdbc.createStatement(); ResultSet rs = s.executeQuery("SELECT * FROM T ORDER BY ID"))
                {
                    ResultSetMetaData md = rs.getMetaData();
                    Map<Integer, Map<String, String>> got = new TreeMap<>();
                    while (rs.next())
                    {
                        Map<String, String> row = new LinkedHashMap<>();
                        for (int i = 2; i <= md.getColumnCount(); i++)
                        {
                            Object v = rs.getObject(i);
                            row.put(md.getColumnName(i), v instanceof byte[] ? "bytes" + Arrays.toString((byte[]) v) : String.valueOf(v));
                        }
                        got.put(rs.getInt(1), row);
                    }
                    ReImport.collect(name, got, changed);
                }
                System.out.println("PROBE " + name + " re-import value changes: " + (changed.isEmpty() ? "none" : changed.size()));
                for (String ch : changed)
                    System.out.println("PROBE      " + ch);
            } catch (Throwable t)
            {
                System.out.println("PROBE " + name + " re-import FAILS " + describe(t));
            }
            // restore
            try (Statement s = jdbc.createStatement())
            {
                s.execute("DELETE FROM T");
                for (String i : inserts)
                    s.execute(i);
            }
        }
    }

    static class ReImport
    {
        static Map<Integer, Map<String, String>> original;

        static void collect(String format, Map<Integer, Map<String, String>> got, List<String> changed) throws Exception
        {
            for (Map.Entry<Integer, Map<String, String>> row : got.entrySet())
            {
                Map<String, String> orig = original.get(row.getKey());
                if (orig == null)
                    continue;
                for (Map.Entry<String, String> cell : row.getValue().entrySet())
                {
                    if (!Objects.equals(orig.get(cell.getKey()), cell.getValue()))
                        changed.add("ID=" + row.getKey() + " " + cell.getKey() + ": " + orig.get(cell.getKey()) + " -> " + cell.getValue());
                }
            }
        }
    }
}
