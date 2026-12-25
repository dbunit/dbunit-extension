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

package org.dbunit.ant;

import java.util.ArrayList;
import java.util.List;

import org.apache.tools.ant.BuildEvent;
import org.apache.tools.ant.DefaultLogger;
import org.apache.tools.ant.Project;
import org.apache.tools.ant.ProjectComponent;

/**
 * Records the warnings that a step of the Ant task logs to the output of the build.
 *
 * @author Jeff Jensen
 * @since 3.7.0
 */
class AntWarningRecorder extends DefaultLogger
{
    private final List<String> warnings = new ArrayList<>();

    /**
     * Gives the step a project that records its warnings.
     *
     * @param step
     *            The step to record.
     * @return The warnings, which grow as the step logs them.
     */
    static List<String> record(final ProjectComponent step)
    {
        final AntWarningRecorder recorder = new AntWarningRecorder();
        final Project project = new Project();
        project.addBuildListener(recorder);
        step.setProject(project);
        return recorder.warnings;
    }

    @Override
    public void messageLogged(final BuildEvent event)
    {
        if (event.getPriority() == Project.MSG_WARN)
        {
            warnings.add(event.getMessage());
        }
    }
}
