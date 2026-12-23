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
 * Foundation, Inc., 51 Franklin Street, Fifth Floor, Boston, MA  02110-1301  USA
 *
 */
package org.dbunit.ant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.apache.tools.ant.BuildException;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for {@link DbUnitTask} that need no database.
 *
 * @since 3.6.0
 */
class DbUnitTaskTest
{
    private final DbUnitTask task = new DbUnitTask();

    @Test
    void testAddDbConfig_firstElement_usesIt()
    {
        final DbConfig dbConfig = new DbConfig();

        task.addDbConfig(dbConfig);

        assertThat(task.getDbConfig()).as("dbconfig.").isSameAs(dbConfig);
    }

    @Test
    void testAddDbConfig_secondElement_throwsAndSaysWhatToDo()
    {
        task.addDbConfig(new DbConfig());

        assertThatThrownBy(() -> task.addDbConfig(new DbConfig()))
                .as("The second element must not replace the first without a word.")
                .isInstanceOf(BuildException.class)
                .hasMessage("The dbunit task has more than one dbconfig element;"
                        + " put their properties and features into one.");
    }
}
