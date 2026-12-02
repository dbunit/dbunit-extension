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
public class RoundTrip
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

    public static void main(String[] args) throws Exception
    {
        String[] raw = {"plain", "", " ", "  lead", "trail  ", " both ", "multi\nline", "cr\r\nlf", "tab\there", "\t", "yes", "no", "true", "false", "on", "off",
                "null", "NULL", "Null", "~", "[NULL]", "[null]", "<none/>", "0x1F", "0b101", "1e3", "1E+3", "01234", "+49123", "-0", "1_000", "12.50", "12.", ".5", ".inf", "-.inf", ".nan", "NaN", "Infinity",
                "2024-01-15", "2024-01-15 10:00:00", "2024-01-15T10:00:00Z", "10:30:00", "12:30", "16:9", "1:30.5", "<tag>", "a&b", "&amp;", "\"quoted\"", "'single'",
                "#hash", "- dash", "key: value", "{brace}", "[bracket]", "*star", "&anchor", "!tag", "!!str x", "%pct", "@at", "`tick", "|pipe", ">gt", "?q", ",comma", "a,b", "a;b",
                "é", "日本語", "😀", "\u0085", " ", "﻿", "a\u0000b", "\u0001", "\u007f", "x\u001by", "---", "...", "= eq", "'", "\"", "\\", "\\n", "{{x}}", "${x}", "[now]", "[now-1d]", "<![CDATA[x]]>", "]]>", "<!-- c -->", "9007199254740993", "123456789012345678901234567890", "0.1000000000000000055511151231257827"};
        List<String> vals = new ArrayList<>(Arrays.asList(raw));
        vals.add(null);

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

        Column[] cols = {new Column("ID", DataType.VARCHAR), new Column("V", DataType.VARCHAR)};
        Map<String, Integer> mismatchCounts = new LinkedHashMap<>();
        for (String v : vals)
        {
            DefaultTable t = new DefaultTable("T", cols);
            t.addRow(new Object[] {"r1", v});
            IDataSet ds = new DefaultDataSet(t);
            StringBuilder line = new StringBuilder();
            for (Map.Entry<String, Fmt> e : fmts.entrySet())
            {
                String result;
                try
                {
                    IDataSet back = e.getValue().roundTrip(ds);
                    ITable bt = back.getTable("T");
                    if (bt.getRowCount() == 1)
                    {
                        Object got = bt.getValue(0, "V");
                        String gotS;
                        if (got == null)
                            gotS = null;
                        else if (got == ITable.NO_VALUE)
                            gotS = "<NO_VALUE>";
                        else
                            gotS = DataType.VARCHAR.typeCast(got).toString() + (got instanceof String ? "" : "{" + got.getClass().getSimpleName() + "}");
                        result = Objects.equals(v, gotS) ? null : esc(gotS);
                    } else
                    {
                        result = "rows=" + bt.getRowCount();
                    }
                } catch (Throwable ex)
                {
                    Throwable r = ex;
                    while (r.getCause() != null && r.getCause() != r)
                        r = r.getCause();
                    result = "EX " + ex.getClass().getSimpleName() + ": " + String.valueOf(r.getMessage()).replace("\n", " ");
                    if (result.length() > 110)
                        result = result.substring(0, 110);
                }
                if (result != null)
                {
                    line.append("\n      ").append(e.getKey()).append(" -> ").append(result);
                    mismatchCounts.merge(e.getKey(), 1, Integer::sum);
                }
            }
            if (line.length() > 0)
                System.out.println("PROBE " + esc(v) + line);
        }
        System.out.println("PROBE mismatches per format: " + mismatchCounts + " of " + vals.size() + " values");
    }
}
