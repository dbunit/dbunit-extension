/*
 *
 * The DbUnit Database Testing Framework
 * Copyright (C)2002-2008, DbUnit.org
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

import java.net.URI;
import java.net.URL;

import org.dbunit.dataset.DataSetException;
import org.dbunit.dataset.IDataSet;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * @author Jeff Jensen jeffjensen AT users.sourceforge.net
 * @author Last changed by: $Author$
 * @version $Revision$ $Date$
 * @since 2.4.8
 */
public class AbstractDataFileLoaderTest
{
    // just using this one so can run tests.
    FlatXmlDataFileLoader loader = null;

    /**
     * Initialize the loader instance used by each test.
     */
    @BeforeEach
    protected void setUp() throws Exception
    {
        loader = new FlatXmlDataFileLoader();
    }

    @Test
    void testLoadDefaultDataSetEmpty_withNullFilename_returnsEmptyDataSet() throws DataSetException
    {
        final IDataSet ds = loader.load(null);
        assertThat(ds.getTableNames()).as("Default dataset had tables in it.")
                .isEmpty();
    }

    @ParameterizedTest
    @CsvSource({
            "http://user:secret@localhost:8080/a/accounts.xls?sig=token#part,"
                    + " http://localhost:8080/a/accounts.xls",
            "http://user:p@ss@localhost/accounts.xls, http://localhost/accounts.xls",
            "http://user:secret@[::1]:8080/accounts.xls, http://[::1]:8080/accounts.xls",
            "http://localhost/accounts.xls?user=a@b, http://localhost/accounts.xls",
            "http://localhost/accounts.xls#token, http://localhost/accounts.xls",
            "jar:https://user:secret@localhost/tests.jar!/accounts.xls,"
                    + " jar:https://localhost/tests.jar!/accounts.xls",
            "jar:https://localhost/tests.jar?sig=token?part!/accounts.xls,"
                    + " jar:https://localhost/tests.jar"})
    void testMakeSourceName_urlWithSecrets_leavesThemOut(final String address, final String name)
            throws Exception
    {
        final URL url = URI.create(address).toURL();

        assertThat(AbstractDataFileLoader.makeSourceName(url))
                .as("A log must not show a password or a signature.").isEqualTo(name);
    }

    @ParameterizedTest
    @ValueSource(strings = {"file:/C:/data/a@b/accounts%231.xls", "file://server/data/accounts.xls",
            "file:/C:/data//a@b/accounts.xls", "jar:file:/C:/data/tests.jar!/accounts.xls"})
    void testMakeSourceName_urlOfALocalFile_isTheWholeUrl(final String address) throws Exception
    {
        final URL url = URI.create(address).toURL();

        assertThat(AbstractDataFileLoader.makeSourceName(url))
                .as("The name must lead to the file.").isEqualTo(address);
    }
}
