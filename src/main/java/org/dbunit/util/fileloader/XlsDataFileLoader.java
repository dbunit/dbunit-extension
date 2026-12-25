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

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.util.Map;

import org.dbunit.dataset.DataSetException;
import org.dbunit.dataset.IDataSet;
import org.dbunit.dataset.RequiredLibrary;
import org.dbunit.dataset.excel.XlsDataSet;

/**
 * {@link DataFileLoader} that loads Excel dataset files - both the legacy {@code .xls}
 * (BIFF/OLE2) and the newer {@code .xlsx} (OOXML) format, which
 * {@link org.apache.poi.ss.usermodel.WorkbookFactory} auto-detects from the stream.
 * {@link FileExtensionDataFileLoader} dispatches both extensions here.
 *
 * @author Jeff Jensen jeffjensen AT users.sourceforge.net
 * @author Last changed by: $Author$
 * @version $Revision$ $Date$
 * @since 2.4.8
 *
 */
public class XlsDataFileLoader extends AbstractDataFileLoader {
    /** Create new instance. */
    public XlsDataFileLoader() {
    }

    /**
     * Create new instance with replacement objects.
     *
     * @param ro
     *            The replacement objects for use with
     *            {@link org.dbunit.dataset.ReplacementDataSet}.
     */
    public XlsDataFileLoader(Map ro) {
        super(ro);
    }

    /**
     * Create new instance with replacement objects and replacement substrings.
     * 
     * @param ro
     *            The replacement objects for use with
     *            {@link org.dbunit.dataset.ReplacementDataSet}.
     * @param rs
     *            The replacement substrings for use with
     *            {@link org.dbunit.dataset.ReplacementDataSet}.
     */
    public XlsDataFileLoader(Map ro, Map rs) {
        super(ro, rs);
    }

    /**
     * {@inheritDoc}
     *
     * @throws DataSetException
     *             If the document cannot be parsed, or Apache POI is not on the classpath.
     */
    public IDataSet loadDataSet(URL url) throws DataSetException,
            IOException {
        RequiredLibrary.POI.require(XlsDataFileLoader.class);
        try (InputStream in = url.openStream())
        {
            return new XlsDataSet(in, makeSourceName(url));
        }
    }
}
