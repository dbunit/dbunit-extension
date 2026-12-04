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
package org.dbunit.annotation;

import java.lang.annotation.Documented;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import org.dbunit.assertion.comparer.value.ValueComparer;
import org.dbunit.database.DatabaseConfig;

/**
 * Binds one column to the {@link ValueComparer} used to compare its values, nested inside
 * {@link DbUnitVerifyTable#columnComparers()}.
 *
 * <p>{@link #comparer()} is reflectively instantiated with its no-arg constructor. This
 * reaches any custom {@link ValueComparer}, and the stateless {@code ValueComparers}
 * constants - those whose implementation class has a no-arg constructor. It does not reach a
 * {@code ValueComparers} constant that is a configured instance built with constructor
 * arguments - the timestamp-tolerance comparers, for example
 * {@code isActualWithinOneMinuteNewerOfExpectedTimestamp}; naming one of those here fails
 * fast with an {@link IllegalStateException} naming the two ways to use it: as a
 * {@code VerifyTableDefinition} constant written in Java in a verify table definitions class,
 * or through a subclass whose public no-arg constructor passes the arguments on, which works
 * inline:
 * <pre>{@code
 * public class WithinOneMinuteNewer
 *         extends IsActualWithinToleranceOfExpectedTimestampValueComparer {
 *     public WithinOneMinuteNewer() {
 *         super(0, 60_000);
 *     }
 * }
 * }</pre>
 *
 * <p>The instantiated comparer is cached for as long as its class stays loaded, keyed by
 * class, and reused by every later {@code @DbUnitColumnComparer}/{@link DbUnitVerifyTable#defaultComparer()}
 * naming the same class, rather than reflectively constructed anew for every test method - the
 * same once-and-reused-forever caching a verify table definitions class gets.
 * One instance therefore serves every test naming the class, in whatever order
 * they run, so a custom {@link ValueComparer} named here must be stateless: a pure function that
 * keeps nothing between calls and has no dependency on mutable external state that could
 * legitimately differ between the tests reusing it.
 *
 * @author Jeff Jensen
 * @since 3.6.0
 * @see DbUnitVerifyTable
 */
@Target({})
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface DbUnitColumnComparer
{
    /**
     * The name of the column this comparer applies to. It matches the column without regard to
     * case, as the column names of {@link DbUnitVerifyTable#exclude()} and
     * {@link DbUnitVerifyTable#include()} do, so two {@code @DbUnitColumnComparer}s of one
     * {@link DbUnitVerifyTable} whose names differ only in case fail fast with an
     * {@link IllegalStateException}, as two for the same column do. A name that matches no
     * column of the table fails the verification, as the comparer would not be used, and so does
     * a name of a column that the {@link DbUnitVerifyTable#include()} or
     * {@link DbUnitVerifyTable#exclude()} names leave out of the comparison.
     * Setting {@link DatabaseConfig#FEATURE_FAIL_ON_UNKNOWN_VERIFY_COLUMN_NAME} to false logs a warning
     * instead.
     *
     * @return The column name.
     */
    String column();

    /**
     * The {@link ValueComparer} implementation to use for this column, instantiated with its
     * no-arg constructor.
     *
     * @return The comparer class.
     */
    Class<? extends ValueComparer> comparer();

    /**
     * Whether the expected values of this column may order the rows when the expected and the
     * actual rows are lined up. {@code false} sorts the column after the other columns, as
     * {@link org.dbunit.assertion.comparer.value.ValueComparers#unsortable(ValueComparer)} does
     * for a programmatic map: use it for a comparer that compares by order, such as
     * {@code IsActualGreaterThanOrEqualToExpectedValueComparer}, when every expected row holds
     * the same bound. The default, {@code true}, leaves it to
     * {@link ValueComparer#isSortableByExpectedValue()} of the comparer.
     *
     * @return False to sort the column after the others.
     */
    boolean sortable() default true;
}
