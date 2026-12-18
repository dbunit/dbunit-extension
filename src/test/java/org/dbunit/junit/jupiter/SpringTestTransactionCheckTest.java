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
package org.dbunit.junit.jupiter;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/**
 * Tests {@link SpringTestTransactionCheck} with stand-ins for Spring's {@code TestTransaction},
 * as the test class path has no Spring.
 */
class SpringTestTransactionCheckTest
{
    @Test
    void testGetAsBoolean_springNotVisibleToTheClassLoader_isFalse()
    {
        final ClassLoader withoutSpring = new ClassLoader(null)
        {
        };
        final SpringTestTransactionCheck check = new SpringTestTransactionCheck(withoutSpring);

        final boolean inATransaction = check.getAsBoolean();

        assertThat(inATransaction)
                .as("Without Spring there is no test-managed transaction, and no class of Spring"
                        + " is needed to say so.")
                .isFalse();
    }

    @Test
    void testGetAsBoolean_testTransactionActive_isTrue()
    {
        final SpringTestTransactionCheck check = checkAsking(ActiveTestTransaction.class);

        final boolean inATransaction = check.getAsBoolean();

        assertThat(inATransaction).as("Spring says a test-managed transaction is active.")
                .isTrue();
    }

    @Test
    void testGetAsBoolean_testTransactionNotActive_isFalse()
    {
        final SpringTestTransactionCheck check = checkAsking(InactiveTestTransaction.class);

        final boolean inATransaction = check.getAsBoolean();

        assertThat(inATransaction).as("Spring says no test-managed transaction is active.")
                .isFalse();
    }

    @Test
    void testGetAsBoolean_isActiveThrows_isFalse()
    {
        final SpringTestTransactionCheck check = checkAsking(FailingTestTransaction.class);

        final boolean inATransaction = check.getAsBoolean();

        assertThat(inATransaction)
                .as("A Spring that fails to answer must not fail the test the check runs for.")
                .isFalse();
    }

    @Test
    void testGetAsBoolean_testTransactionWithoutIsActive_isFalse()
    {
        final SpringTestTransactionCheck check = checkAsking(TestTransactionWithoutIsActive.class);

        final boolean inATransaction = check.getAsBoolean();

        assertThat(inATransaction)
                .as("A Spring version without isActive() has no transaction the check can see.")
                .isFalse();
    }

    private SpringTestTransactionCheck checkAsking(final Class<?> testTransaction)
    {
        return new SpringTestTransactionCheck(getClass().getClassLoader(),
                testTransaction.getName());
    }

    /**
     * Stands in for Spring's {@code TestTransaction} with a transaction active.
     */
    public static class ActiveTestTransaction
    {
        /**
         * Stands in for Spring's method of the same name.
         *
         * @return Always {@code true}.
         */
        public static boolean isActive()
        {
            return true;
        }
    }

    /**
     * Stands in for Spring's {@code TestTransaction} with no transaction active.
     */
    public static class InactiveTestTransaction
    {
        /**
         * Stands in for Spring's method of the same name.
         *
         * @return Always {@code false}.
         */
        public static boolean isActive()
        {
            return false;
        }
    }

    /**
     * Stands in for Spring's {@code TestTransaction} failing to answer.
     */
    public static class FailingTestTransaction
    {
        /**
         * Stands in for Spring's method of the same name.
         *
         * @return Nothing, as it always throws.
         */
        public static boolean isActive()
        {
            throw new IllegalStateException("Spring failed to answer.");
        }
    }

    /**
     * Stands in for a Spring {@code TestTransaction} that has no {@code isActive()}.
     */
    public static class TestTransactionWithoutIsActive
    {
    }
}
