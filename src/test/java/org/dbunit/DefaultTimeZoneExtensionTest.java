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

package org.dbunit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.platform.engine.discovery.DiscoverySelectors.selectClass;

import java.util.TimeZone;

import org.junit.jupiter.api.Test;
import org.junit.platform.testkit.engine.EngineTestKit;

class DefaultTimeZoneExtensionTest
{
    @Test
    void testBeforeEach_classAnnotated_runsTheTestInTheAnnotatedZoneAndRestoresIt()
    {
        final TimeZone before = TimeZone.getDefault();
        ClassZoneSample.zoneSeen = null;

        EngineTestKit.engine("junit-jupiter").selectors(selectClass(ClassZoneSample.class))
                .execute().testEvents().assertStatistics(stats -> stats.succeeded(1));

        assertThat(ClassZoneSample.zoneSeen).as("The test ran in the zone of its class.")
                .isEqualTo("America/Chicago");
        assertThat(TimeZone.getDefault()).as("The zone in force before the test is back.")
                .isEqualTo(before);
    }

    @Test
    void testBeforeEach_methodAndClassAnnotated_runsTheTestInTheMethodsZone()
    {
        MethodZoneSample.zoneSeen = null;

        EngineTestKit.engine("junit-jupiter").selectors(selectClass(MethodZoneSample.class))
                .execute().testEvents().assertStatistics(stats -> stats.succeeded(1));

        assertThat(MethodZoneSample.zoneSeen).as("The method's annotation wins over the class's.")
                .isEqualTo("Asia/Kolkata");
    }

    @Test
    void testAfterEach_testFails_restoresTheZone()
    {
        final TimeZone before = TimeZone.getDefault();

        EngineTestKit.engine("junit-jupiter").selectors(selectClass(FailingSample.class))
                .execute().testEvents().assertStatistics(stats -> stats.failed(1));

        assertThat(TimeZone.getDefault()).as("A failed test also gets the zone back.")
                .isEqualTo(before);
    }

    @Test
    void testBeforeEach_mistypedZoneId_failsTheTest()
    {
        EngineTestKit.engine("junit-jupiter").selectors(selectClass(MistypedZoneSample.class))
                .execute().testEvents().assertStatistics(stats -> stats.failed(1));
    }

    @DefaultTimeZone("America/Chicago")
    static class ClassZoneSample
    {
        static String zoneSeen;

        @Test
        void test()
        {
            zoneSeen = TimeZone.getDefault().getID();
        }
    }

    @DefaultTimeZone("America/Chicago")
    static class MethodZoneSample
    {
        static String zoneSeen;

        @Test
        @DefaultTimeZone("Asia/Kolkata")
        void test()
        {
            zoneSeen = TimeZone.getDefault().getID();
        }
    }

    @DefaultTimeZone("Pacific/Kiritimati")
    static class FailingSample
    {
        @Test
        void test()
        {
            throw new AssertionError("Fails on purpose.");
        }
    }

    @DefaultTimeZone("Europe/Berln")
    static class MistypedZoneSample
    {
        @Test
        void test()
        {
        }
    }
}
