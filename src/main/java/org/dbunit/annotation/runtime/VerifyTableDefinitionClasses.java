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
package org.dbunit.annotation.runtime;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.dbunit.VerifyTableDefinition;
import org.dbunit.annotation.DbUnitConfig;
import org.dbunit.annotation.DbUnitExpected;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Reads one or more verify table definitions classes named by
 * {@link DbUnitConfig#verifyDefinitions()} and
 * indexes their {@link VerifyTableDefinition}s by table name, for the tables a test verifies to
 * take their rules from: {@link DbUnitExpected#verifyTables()} selects from them, and a
 * {@link DbUnitExpected} that names only its dataset applies them to the tables of the expected
 * dataset.
 *
 * <p>The {@code public static final VerifyTableDefinition} fields of each verify table
 * definitions class are read directly. This class warns of another {@code static} field of that
 * type, which it leaves out, and of a verify table definitions class with no such field at all.
 * The same table name appearing in two verify table definitions classes is rejected rather than
 * silently resolved by declaration order. Table names are compared ignoring case - see
 * {@link TableNameKey} - both to reject a duplicate and to select a definition, which is
 * returned as its verify table definitions class spells its name.
 *
 * <p>Not intended for direct use by test code; this is machinery consumed by
 * {@link AnnotatedTestConfiguration}.
 *
 * @author Jeff Jensen
 * @since 3.6.0
 */
class VerifyTableDefinitionClasses
{
    private static final Logger log = LoggerFactory.getLogger(VerifyTableDefinitionClasses.class);

    private static final ClassValue<Map<List<Class<?>>, VerifyTableDefinitionClasses>> CACHE =
            new ClassValue<Map<List<Class<?>>, VerifyTableDefinitionClasses>>()
            {
                /**
                 * {@inheritDoc}
                 * <p>
                 * Creates the map that holds the instances of the combinations that start with
                 * {@code firstDefinitionsClass}.
                 */
                @Override
                protected Map<List<Class<?>>, VerifyTableDefinitionClasses> computeValue(
                        final Class<?> firstDefinitionsClass)
                {
                    return new ConcurrentHashMap<>();
                }
            };

    private final Map<String, VerifyTableDefinition> definitionsByTableNameKey =
            new LinkedHashMap<>();
    private final Map<String, Class<?>> definitionsClassByTableNameKey = new LinkedHashMap<>();

    /**
     * Returns the instance for the given classes, reading and merging them only the first time
     * this exact combination is asked for - resolution runs once per test method, and a suite
     * naming the same verify table definitions class(es) from many test methods would otherwise
     * re-reflect them every time, for a result that can never change while the classes are
     * loaded.
     *
     * <p>The cache is held by the combination's first class, through a {@link ClassValue}, so
     * it goes away with that class and its class loader instead of keeping them alive for the
     * rest of the JVM run. An instance is read-only once built, so every thread shares it, and so
     * does every test: its {@link VerifyTableDefinition}s are not copied, so a test that changed
     * one would change it for all the tests after it - see
     * {@link DbUnitConfig#verifyDefinitions()}.
     *
     * <p>The cache key is order-sensitive: {@code forClasses(A, B)} and {@code forClasses(B, A)}
     * are different combinations, each cached (and merged) separately, even though the same
     * table name colliding between {@code A} and {@code B} would reject both the same way
     * regardless of order. Deliberately simple rather than order-insensitive, since normalizing
     * the key would only save reflection work for the unusual case of a suite naming the same
     * verify table definitions classes in more than one order.
     *
     * @param definitionsClasses The verify table definitions classes to read; see
     *            {@link #VerifyTableDefinitionClasses(Class[])}.
     * @return The (possibly cached) instance.
     */
    static VerifyTableDefinitionClasses forClasses(final Class<?>... definitionsClasses)
    {
        if (definitionsClasses.length == 0)
        {
            return new VerifyTableDefinitionClasses();
        }
        final Map<List<Class<?>>, VerifyTableDefinitionClasses> cacheForFirstClass =
                CACHE.get(definitionsClasses[0]);
        final List<Class<?>> combination = Arrays.asList(definitionsClasses.clone());
        return cacheForFirstClass.computeIfAbsent(combination,
                classes -> new VerifyTableDefinitionClasses(classes.toArray(new Class<?>[0])));
    }

    /**
     * Reads and merges the given verify table definitions classes.
     *
     * @param definitionsClasses The verify table definitions classes to read; each exposes
     *            {@code public static final VerifyTableDefinition} fields.
     */
    public VerifyTableDefinitionClasses(final Class<?>... definitionsClasses)
    {
        for (final Class<?> definitionsClass : definitionsClasses)
        {
            for (final VerifyTableDefinition definition : readDefinitions(definitionsClass))
            {
                addDefinition(definitionsClass, definition);
            }
        }
    }

    private void addDefinition(final Class<?> definitionsClass,
            final VerifyTableDefinition definition)
    {
        if (definition == null)
        {
            throw new IllegalStateException("Verify table definitions class "
                    + definitionsClass.getName() + " supplied a null VerifyTableDefinition.");
        }
        final String tableName = definition.getTableName();
        final String tableNameKey = TableNameKey.of(tableName);
        final Class<?> existingDefinitionsClass = definitionsClassByTableNameKey.get(tableNameKey);
        if (existingDefinitionsClass != null)
        {
            final String message = existingDefinitionsClass == definitionsClass
                    ? "Table '" + tableName + "' is defined more than once in "
                            + definitionsClass.getName()
                            + ". Each table name must be defined in exactly one verify table"
                            + " definitions class."
                    : "Table '" + tableName + "' is defined in both "
                            + existingDefinitionsClass.getName() + " and "
                            + definitionsClass.getName()
                            + ". Each table name must be defined in exactly one verify table"
                            + " definitions class.";
            throw new IllegalStateException(message);
        }
        definitionsByTableNameKey.put(tableNameKey, definition);
        definitionsClassByTableNameKey.put(tableNameKey, definitionsClass);
    }

    private VerifyTableDefinition[] readDefinitions(final Class<?> definitionsClass)
    {
        final List<Field> fields = new ArrayList<>();
        final List<Field> leftOutStaticFields = new ArrayList<>();
        // getDeclaredFields(), not getFields(): a verify table definitions class extending some
        // unrelated superclass must not silently pull in that superclass's own public static
        // final VerifyTableDefinition constants, if it happens to declare any, as part of its
        // definitions - only fields this class declares itself are its definitions.
        for (final Field field : definitionsClass.getDeclaredFields())
        {
            final int modifiers = field.getModifiers();
            final boolean definitionType =
                    VerifyTableDefinition.class.isAssignableFrom(field.getType());
            final boolean publicStaticFinal = Modifier.isPublic(modifiers)
                    && Modifier.isStatic(modifiers) && Modifier.isFinal(modifiers);
            if (definitionType && publicStaticFinal)
            {
                fields.add(field);
            } else if (definitionType && Modifier.isStatic(modifiers))
            {
                leftOutStaticFields.add(field);
            }
        }
        warnOfLeftOutFields(definitionsClass, leftOutStaticFields);
        if (fields.isEmpty())
        {
            log.warn("The verify table definitions class {} declares no public static final"
                    + " VerifyTableDefinition field, so it supplies no table definition.",
                    definitionsClass.getName());
        }
        // Class#getDeclaredFields() does not guarantee declaration order either; sort by name
        // so the order of the definitions is deterministic across JVMs rather than incidentally
        // stable on most of them.
        fields.sort(Comparator.comparing(Field::getName));
        final List<VerifyTableDefinition> definitions = new ArrayList<>(fields.size());
        for (final Field field : fields)
        {
            definitions.add(readConstant(definitionsClass, field));
        }
        return definitions.toArray(new VerifyTableDefinition[0]);
    }

    /**
     * Warns of each static field of the verify table definitions class that has the type of a
     * table definition but is not public static final, so that a slip such as a missing
     * {@code final} does not leave a table verified with the default rules without a word. A
     * warning, not a failure, as a verify table definitions class may keep a helper constant on
     * purpose.
     */
    private static void warnOfLeftOutFields(final Class<?> definitionsClass,
            final List<Field> leftOutFields)
    {
        leftOutFields.sort(Comparator.comparing(Field::getName));
        for (final Field field : leftOutFields)
        {
            log.warn("The field '{}' of the verify table definitions class {} is a static"
                    + " VerifyTableDefinition that is not public static final, so dbUnit leaves it"
                    + " out, and a test that verifies its table gets the default rules unless"
                    + " another verify table definitions class defines it. Declare it public"
                    + " static final to include it.",
                    field.getName(), definitionsClass.getName());
        }
    }

    private VerifyTableDefinition readConstant(final Class<?> definitionsClass, final Field field)
    {
        try
        {
            field.setAccessible(true);
            return (VerifyTableDefinition) field.get(null);
        } catch (final IllegalAccessException e)
        {
            throw new IllegalStateException("Field '" + field.getName()
                    + "' on verify table definitions class " + definitionsClass.getName()
                    + " is not accessible.", e);
        }
    }

    /**
     * Selects the named tables' definitions, or every definition of the classes when no names
     * are given. A named table the classes do not define gets a default definition, which
     * verifies every column of it with the default rules.
     *
     * @param tableNames The table names to select, compared ignoring case; empty selects every
     *            definition of the classes.
     * @return The selected definitions, in the order named (or in the order they were read, when
     *         every definition is selected).
     */
    public VerifyTableDefinition[] select(final String... tableNames)
    {
        if (tableNames.length == 0)
        {
            return definitionsByTableNameKey.values()
                    .toArray(new VerifyTableDefinition[0]);
        }
        final VerifyTableDefinition[] selected =
                new VerifyTableDefinition[tableNames.length];
        for (int i = 0; i < tableNames.length; i++)
        {
            selected[i] = select(tableNames[i]);
        }
        return selected;
    }

    private VerifyTableDefinition select(final String tableName)
    {
        final VerifyTableDefinition definition =
                definitionsByTableNameKey.get(TableNameKey.of(tableName));
        if (definition == null)
        {
            return new VerifyTableDefinition(tableName, (String[]) null);
        }
        return definition;
    }
}
