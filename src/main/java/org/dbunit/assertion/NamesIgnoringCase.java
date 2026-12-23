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

package org.dbunit.assertion;

import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Copies a map keyed by the names of columns or tables into one whose keys match a name without
 * regard to case, as dbUnit matches the names of columns and tables elsewhere.
 *
 * @since 3.6.0
 */
class NamesIgnoringCase
{
    private NamesIgnoringCase()
    {
    }

    /**
     * Copies the map. For a name that no key matches, the copy holds what the map itself returns,
     * so that a map whose {@code get()} supplies a default keeps supplying it. A null key names
     * nothing, so the copy leaves it out.
     *
     * @param <V> The type of the values.
     * @param valuesByName The map to copy, or null for none.
     * @param names The names that the caller looks up in the copy.
     * @param mapName The name of the map, for the message of a failure.
     * @param kind What a key names, a column or a table, for the message of a failure.
     * @return The copy, which is empty when the map is null.
     * @throws IllegalArgumentException If two keys differ only in case, as they name the same
     *             column or table.
     */
    static <V> Map<String, V> copyOf(final Map<String, V> valuesByName,
            final Iterable<String> names, final String mapName, final String kind)
    {
        rejectSameNames(valuesByName, mapName, kind);

        final Map<String, V> ignoringCase = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        if (valuesByName != null)
        {
            for (final Map.Entry<String, V> entry : valuesByName.entrySet())
            {
                if (entry.getKey() != null)
                {
                    ignoringCase.put(entry.getKey(), entry.getValue());
                }
            }
            addDefaults(ignoringCase, valuesByName, names);
        }
        return ignoringCase;
    }

    /**
     * Rejects a map with two keys that differ only in case.
     *
     * @param valuesByName The map to check, or null for none.
     * @param mapName The name of the map, for the message of a failure.
     * @param kind What a key names, a column or a table, for the message of a failure.
     * @throws IllegalArgumentException If two keys differ only in case, as they name the same
     *             column or table.
     */
    static void rejectSameNames(final Map<String, ?> valuesByName, final String mapName,
            final String kind)
    {
        if (valuesByName == null)
        {
            return;
        }

        final TreeSet<String> names = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for (final String key : valuesByName.keySet())
        {
            final boolean isSecond = key != null && !names.add(key);
            if (isSecond)
            {
                final String existingKey = names.floor(key);
                throw new IllegalArgumentException(mapName + " has the keys '" + existingKey
                        + "' and '" + key + "', which name the same " + kind
                        + ", as a key matches its " + kind
                        + " without regard to case; keep one of them.");
            }
        }
    }

    private static <V> void addDefaults(final Map<String, V> ignoringCase,
            final Map<String, V> valuesByName, final Iterable<String> names)
    {
        for (final String name : names)
        {
            final boolean isNamed = ignoringCase.containsKey(name);
            if (!isNamed)
            {
                final V defaultValue = valuesByName.get(name);
                if (defaultValue != null)
                {
                    ignoringCase.put(name, defaultValue);
                }
            }
        }
    }
}
