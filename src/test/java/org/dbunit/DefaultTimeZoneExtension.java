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

import java.time.ZoneId;
import java.util.Optional;
import java.util.TimeZone;

import org.junit.jupiter.api.extension.AfterEachCallback;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.platform.commons.support.AnnotationSupport;

/**
 * Switches the JVM default {@link TimeZone} to the zone of the nearest {@link DefaultTimeZone}, the
 * test method's or else its class's, before each test, and restores the zone in force before it
 * afterward, whatever the test's outcome.
 *
 * <p>
 * The zone id is checked with {@link ZoneId#of(String)}, so a mistyped id fails the test instead
 * of silently becoming {@code GMT}, as {@link TimeZone#getTimeZone(String)} would make it.
 *
 * @since 3.5.4
 */
public class DefaultTimeZoneExtension implements BeforeEachCallback, AfterEachCallback
{
    private static final String ORIGINAL_ZONE_KEY = "originalTimeZone";

    @Override
    public void beforeEach(final ExtensionContext context)
    {
        final String zoneId = zoneIdOf(context);
        final TimeZone zone = TimeZone.getTimeZone(ZoneId.of(zoneId));
        getStore(context).put(ORIGINAL_ZONE_KEY, TimeZone.getDefault());
        TimeZone.setDefault(zone);
    }

    @Override
    public void afterEach(final ExtensionContext context)
    {
        final TimeZone original = getStore(context).get(ORIGINAL_ZONE_KEY, TimeZone.class);
        if (original != null)
        {
            TimeZone.setDefault(original);
        }
    }

    private String zoneIdOf(final ExtensionContext context)
    {
        final Optional<DefaultTimeZone> onMethod =
                AnnotationSupport.findAnnotation(context.getElement(), DefaultTimeZone.class);
        if (onMethod.isPresent())
        {
            return onMethod.get().value();
        }
        final Optional<DefaultTimeZone> onClass = AnnotationSupport
                .findAnnotation(context.getRequiredTestClass(), DefaultTimeZone.class);
        if (onClass.isPresent())
        {
            return onClass.get().value();
        }
        throw new IllegalStateException("DefaultTimeZoneExtension runs for "
                + context.getDisplayName() + " without a @DefaultTimeZone on the test method"
                + " or its class.");
    }

    private ExtensionContext.Store getStore(final ExtensionContext context)
    {
        return context.getStore(ExtensionContext.Namespace
                .create(DefaultTimeZoneExtension.class, context.getRequiredTestMethod()));
    }
}
