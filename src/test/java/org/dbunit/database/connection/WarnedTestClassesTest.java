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
package org.dbunit.database.connection;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/**
 * Tests {@link WarnedTestClasses}.
 */
class WarnedTestClassesTest
{
    private final WarnedTestClasses warnedTestClasses = new WarnedTestClasses();

    @Test
    void testIsFirstWarningFor_classNotWarnedAbout_isTrue()
    {
        final boolean isFirstWarning = warnedTestClasses.isFirstWarningFor(FirstTest.class);

        assertThat(isFirstWarning).as("No warning has been given for the class yet.").isTrue();
    }

    @Test
    void testIsFirstWarningFor_classWarnedAboutBefore_isFalse()
    {
        warnedTestClasses.isFirstWarningFor(FirstTest.class);

        final boolean isFirstWarning = warnedTestClasses.isFirstWarningFor(FirstTest.class);

        assertThat(isFirstWarning).as("Every test of a class gets a new tester from its"
                + " instance field, and the class is warned about once.").isFalse();
    }

    @Test
    void testIsFirstWarningFor_anotherClassWarnedAboutBefore_isTrue()
    {
        warnedTestClasses.isFirstWarningFor(FirstTest.class);

        final boolean isFirstWarning = warnedTestClasses.isFirstWarningFor(SecondTest.class);

        assertThat(isFirstWarning).as("Each test class is warned about on its own.").isTrue();
    }

    @Test
    void testIsFirstWarningFor_twoRecords_eachWarnsAboutTheClass()
    {
        final WarnedTestClasses otherKindOfWarning = new WarnedTestClasses();
        warnedTestClasses.isFirstWarningFor(FirstTest.class);

        final boolean isFirstWarning = otherKindOfWarning.isFirstWarningFor(FirstTest.class);

        assertThat(isFirstWarning)
                .as("Each kind of warning keeps a record of its own, so one kind does not keep"
                        + " another from warning about the class.")
                .isTrue();
    }

    static class FirstTest
    {
    }

    static class SecondTest
    {
    }
}
