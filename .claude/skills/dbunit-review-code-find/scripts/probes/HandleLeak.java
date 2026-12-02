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
import org.dbunit.util.fileloader.*;

/** Windows: a file that a load leaves open cannot be deleted. Valid and malformed files, every format and loader. */
public class HandleLeak
{
    interface Load
    {
        Object load(File file) throws Exception;
    }

    static Path dir;
    static int leaks = 0;

    static void check(String label, String fileName, byte[] content, Load load) throws Exception
    {
        File f = dir.resolve(fileName).toFile();
        Files.write(f.toPath(), content);
        String outcome;
        try
        {
            load.load(f);
            outcome = "loaded";
        } catch (Throwable t)
        {
            outcome = "threw " + t.getClass().getSimpleName();
        }
        boolean deleted = f.delete();
        if (!deleted)
            leaks++;
        System.out.println("PROBE " + (deleted ? "ok   " : "LEAK ") + label + " -> " + outcome + ", deleted=" + deleted);
        if (!deleted)
        {
            System.gc();
            Thread.sleep(200);
            System.out.println("PROBE      after gc: deleted=" + f.delete());
        }
    }

    static byte[] b(String s)
    {
        return s.getBytes(StandardCharsets.UTF_8);
    }

    public static void main(String[] args) throws Exception
    {
        dir = Files.createTempDirectory("leak");
        // flat XML
        check("flatxml(File) valid", "a.xml", b("<dataset><T A=\"1\"/></dataset>"), f -> new FlatXmlDataSet(f));
        check("flatxml(File) malformed", "a.xml", b("<dataset><T A=\"1\"></dataset>"), f -> new FlatXmlDataSet(f));
        check("FlatXmlDataSetBuilder.build(File) valid", "a.xml", b("<dataset><T A=\"1\"/></dataset>"), f -> new FlatXmlDataSetBuilder().build(f));
        check("FlatXmlDataSetBuilder.build(File) malformed", "a.xml", b("<dataset><T A=\"1\"></dataset>"), f -> new FlatXmlDataSetBuilder().build(f));
        // full xml via File reader
        String full = "<dataset><table name=\"T\"><column>A</column><row><value>1</value></row></table></dataset>";
        check("XmlDataSet(Reader of File) valid", "b.xml", b(full), f -> { try (Reader r = new FileReader(f)) { return new XmlDataSet(r); } });
        // JSON
        check("JsonDataSet(File) valid", "a.json", b("{\"T\":[{\"A\":1}]}"), f -> new JsonDataSet(f));
        check("JsonDataSet(File) malformed", "a.json", b("{\"T\":[{\"A\":1}"), f -> new JsonDataSet(f));
        check("JsonDataSet(File) not an object", "a.json", b("[1,2]"), f -> new JsonDataSet(f));
        check("JsonDataSet(File) empty", "a.json", b(""), f -> new JsonDataSet(f));
        // YAML
        check("YamlDataSet(File) valid", "a.yml", b("T:\n  - A: 1\n"), f -> new YamlDataSet(f));
        check("YamlDataSet(File) malformed", "a.yml", b("T:\n  - A: [1\n"), f -> new YamlDataSet(f));
        check("YamlDataSet(File) duplicate table", "a.yml", b("T:\n  - A: 1\nT:\n  - A: 2\n"), f -> new YamlDataSet(f));
        check("YamlDataSet(File) empty", "a.yml", b(""), f -> new YamlDataSet(f));
        // XLS
        ByteArrayOutputStream xls = new ByteArrayOutputStream();
        DefaultTable t = new DefaultTable("T", new Column[] {new Column("A", DataType.VARCHAR)});
        t.addRow(new Object[] {"1"});
        XlsDataSet.write(new DefaultDataSet(t), xls);
        check("XlsDataSet(File) valid", "a.xls", xls.toByteArray(), f -> new XlsDataSet(f));
        check("XlsDataSet(File) garbage", "a.xls", b("this is not a workbook"), f -> new XlsDataSet(f));
        // CSV directory
        Path csvDir = dir.resolve("csv");
        Files.createDirectories(csvDir);
        Files.write(csvDir.resolve("table-ordering.txt"), b("T\n"));
        for (String[] c : new String[][] {{"valid", "A\n1\n"}, {"unbalanced quote", "A\n\"1\n"}, {"ragged", "A,B\n1\n"}})
        {
            Files.write(csvDir.resolve("T.csv"), b(c[1]));
            String outcome;
            try
            {
                new CsvDataSet(csvDir.toFile());
                outcome = "loaded";
            } catch (Throwable ex)
            {
                outcome = "threw " + ex.getClass().getSimpleName();
            }
            boolean deleted = csvDir.resolve("T.csv").toFile().delete();
            boolean orderingDeleted = csvDir.resolve("table-ordering.txt").toFile().delete();
            if (!deleted || !orderingDeleted)
                leaks++;
            System.out.println("PROBE " + (deleted && orderingDeleted ? "ok   " : "LEAK ") + "CsvDataSet(dir) " + c[0] + " -> " + outcome + ", csv deleted=" + deleted + ", ordering deleted=" + orderingDeleted);
            Files.write(csvDir.resolve("table-ordering.txt"), b("T\n"));
        }
        // loaders over file URLs
        for (String[] c : new String[][] {{"a.xml", "<dataset><T A=\"1\"/></dataset>", "flat"}, {"a.xml", "<dataset><T A=\"1\"></dataset>", "flat malformed"},
                {"a.json", "{\"T\":[{\"A\":1}]}", "json"}, {"a.json", "{\"T\":[", "json malformed"}, {"a.yml", "T:\n  - A: 1\n", "yaml"}, {"a.yml", "T:\n  - A: [1\n", "yaml malformed"},
                {"b.xml", full, "full xml"}})
        {
            final String name = c[0];
            check("FileExtensionDataFileLoader(URL) " + c[2], name, b(c[1]), f -> new FileExtensionDataFileLoader().loadDataSet(f.toURI().toURL()));
        }
        System.out.println("PROBE total leaks: " + leaks);
    }
}
