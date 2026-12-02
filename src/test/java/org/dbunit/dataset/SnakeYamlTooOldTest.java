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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Paths;

import org.dbunit.DatabaseUnitRuntimeException;
import org.junit.jupiter.api.Test;

/**
 * Proves that reading or writing a YAML dataset with a SnakeYAML that is older than the minimum
 * fails with an error that names the minimum, rather than a bare {@link NoSuchMethodError} or
 * {@link NoClassDefFoundError}. The class loaders take from the SnakeYAML of the build what the
 * older version lacks.
 */
class SnakeYamlTooOldTest
{
    private static final String YAML_PACKAGE = "org.dbunit.dataset.yaml.";
    private static final String SNAKEYAML_PACKAGE = "org.yaml.snakeyaml.";
    private static final String NOTHING_HIDDEN = "no.such.prefix.";

    @Test
    void testYamlDataSetFromStream_snakeYamlWithoutLoaderOptionsConstructor_failsNamingTheMinimum()
            throws Exception
    {
        final Class<?> dataSetClass = new SnakeYamlBefore126ClassLoader()
                .loadClass(YAML_PACKAGE + "YamlDataSet");

        final Throwable thrown = failureOfReading(dataSetClass);

        assertNamesTheMinimum(thrown);
    }

    @Test
    void testYamlProducerFromFile_snakeYamlWithoutLoaderOptionsConstructor_failsBeforeOpeningTheFile()
            throws Exception
    {
        final Class<?> producerClass = new SnakeYamlBefore126ClassLoader()
                .loadClass(YAML_PACKAGE + "YamlProducer");
        final File missingFile = Paths.get("does-not-exist.yml").toFile();

        final Throwable thrown = causeOf(catchThrowable(
                () -> producerClass.getConstructor(File.class).newInstance(missingFile)));

        assertNamesTheMinimum(thrown);
    }

    @Test
    void testYamlDataSetFromStream_snakeYamlWithoutDuplicateKeyException_failsNamingTheMinimum()
            throws Exception
    {
        final ClassLoader loader = new LibraryHidingClassLoader(
                SNAKEYAML_PACKAGE + "constructor.DuplicateKeyException", YAML_PACKAGE,
                SNAKEYAML_PACKAGE);
        final Class<?> dataSetClass = loader.loadClass(YAML_PACKAGE + "YamlDataSet");

        final Throwable thrown = failureOfReading(dataSetClass);

        assertNamesTheMinimum(thrown);
    }

    @Test
    void testYamlDataSetWrite_snakeYamlWithoutNonPrintableStyle_failsNamingTheMinimum()
            throws Exception
    {
        final ClassLoader loader = new LibraryHidingClassLoader(
                SNAKEYAML_PACKAGE + "DumperOptions$NonPrintableStyle", YAML_PACKAGE,
                SNAKEYAML_PACKAGE);
        final Class<?> dataSetClass = loader.loadClass(YAML_PACKAGE + "YamlDataSet");
        final Method write =
                dataSetClass.getMethod("write", IDataSet.class, OutputStream.class);

        final Throwable thrown = causeOf(catchThrowable(() -> write.invoke(null,
                new DefaultDataSet(), new ByteArrayOutputStream())));

        assertNamesTheMinimum(thrown);
    }

    @Test
    void testYamlDataSetFromStream_snakeYamlOfTheBuild_buildsTheDataSetAsUsual() throws Exception
    {
        final ClassLoader loader = new LibraryHidingClassLoader(NOTHING_HIDDEN, YAML_PACKAGE,
                SNAKEYAML_PACKAGE);
        final Class<?> dataSetClass = loader.loadClass(YAML_PACKAGE + "YamlDataSet");

        final Throwable thrown = failureOfReading(dataSetClass);

        assertThat(thrown)
                .as("With a SnakeYAML that is new enough, the dataset is built as usual.")
                .isNull();
    }

    private static Throwable failureOfReading(final Class<?> dataSetClass)
    {
        final InputStream yaml =
                new ByteArrayInputStream("T: []".getBytes(StandardCharsets.UTF_8));
        return causeOf(catchThrowable(
                () -> dataSetClass.getConstructor(InputStream.class).newInstance(yaml)));
    }

    private static Throwable causeOf(final Throwable thrown)
    {
        return thrown instanceof InvocationTargetException ? thrown.getCause() : thrown;
    }

    private static void assertNamesTheMinimum(final Throwable thrown)
    {
        assertThat(thrown)
                .as("A SnakeYAML that is too old must fail with the version to use, not with the"
                        + " name of the class or the method that it lacks.")
                .isInstanceOf(DatabaseUnitRuntimeException.class)
                .hasMessageContaining("needs SnakeYAML 1.26 or later")
                .hasMessageContaining("org.yaml:snakeyaml")
                .hasCauseInstanceOf(LinkageError.class);
    }

    /**
     * A class loader whose SnakeYAML has no {@code SafeConstructor(LoaderOptions)}, as the
     * versions before 1.26 do not. It edits the class file of the SnakeYAML that the build uses.
     * The edit suits 2.7; a {@link VerifyError} from a test that uses this class loader means that
     * the class file of another version needs another edit, not that dbUnit fails with it.
     */
    private static class SnakeYamlBefore126ClassLoader extends LibraryHidingClassLoader
    {
        SnakeYamlBefore126ClassLoader()
        {
            super(NOTHING_HIDDEN, YAML_PACKAGE, SNAKEYAML_PACKAGE);
        }

        @Override
        byte[] readClassFile(final String name) throws ClassNotFoundException, IOException
        {
            final byte[] classFile = super.readClassFile(name);
            if (!name.equals(SNAKEYAML_PACKAGE + "constructor.SafeConstructor"))
            {
                return classFile;
            }
            // Both names have the same length, so the edited class file stays valid.
            final String content = new String(classFile, StandardCharsets.ISO_8859_1);
            final String edited = content.replace("(Lorg/yaml/snakeyaml/LoaderOptions;)V",
                    "(Lorg/yaml/snakeyaml/DumperOptions;)V");
            return edited.getBytes(StandardCharsets.ISO_8859_1);
        }
    }
}
