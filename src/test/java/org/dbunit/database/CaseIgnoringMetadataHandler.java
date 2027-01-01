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

package org.dbunit.database;

import java.sql.DatabaseMetaData;
import java.sql.SQLException;
import java.util.Locale;

/**
 * Finds a table that is stored in lower case by its name in any case, as the
 * JDBC metadata of MySQL and MariaDB on Windows does. The names of the foreign
 * keys stay in lower case there.
 */
public class CaseIgnoringMetadataHandler extends DefaultMetadataHandler
{
    @Override
    public boolean tableExists(final DatabaseMetaData metaData, final String schemaName,
            final String tableName) throws SQLException
    {
        final String storedName = tableName.toLowerCase(Locale.ENGLISH);
        return super.tableExists(metaData, schemaName, storedName);
    }
}
