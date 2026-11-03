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

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.util.TimeZone;

import org.junit.jupiter.api.extension.ExtendWith;

/**
 * Runs each test of the annotated class, or the annotated test method, with the JVM default
 * {@link TimeZone} switched to {@link #value()}, through {@link DefaultTimeZoneExtension}, so a
 * test of time zone arithmetic has the zone its expectations use whatever zone the JVM started
 * in: from Maven, from an IDE, or with another {@code -Dtest.timezone}. An annotation on the
 * method wins over one on the class.
 *
 * <p>
 * It switches the default zone only for the test. State fixed at class load, such as the clock
 * zone of {@code DataType.RELATIVE_DATE_TIME_PARSER}, and a JDBC driver that caches the zone do
 * not follow it, so it suits unit tests, not integration tests.
 *
 * @since 3.6.0
 */
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.TYPE, ElementType.METHOD})
@ExtendWith(DefaultTimeZoneExtension.class)
public @interface DefaultTimeZone
{
    /**
     * The id of the zone to run the test in, such as {@code Europe/Berlin}.
     *
     * @return The zone id.
     */
    String value();
}
