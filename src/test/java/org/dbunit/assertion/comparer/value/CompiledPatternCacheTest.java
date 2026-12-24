package org.dbunit.assertion.comparer.value;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

import org.junit.jupiter.api.Test;

class CompiledPatternCacheTest
{
    @Test
    void testGet_sameRegexTwice_returnsTheSameCompiledPattern()
    {
        final CompiledPatternCache sut = new CompiledPatternCache(4);

        final Pattern first = sut.get("[0-9]+");
        final Pattern second = sut.get("[0-9]+");

        assertThat(second)
                .as("The cache should compile the expression that a column holds in every row once.")
                .isSameAs(first);
    }

    @Test
    void testGet_differentRegexes_returnsAPatternForEach()
    {
        final CompiledPatternCache sut = new CompiledPatternCache(4);

        final Pattern digits = sut.get("[0-9]+");
        final Pattern letters = sut.get("[a-z]+");

        assertThat(digits.pattern()).as("The first expression keeps its own pattern.")
                .isEqualTo("[0-9]+");
        assertThat(letters.pattern()).as("The second expression gets its own pattern.")
                .isEqualTo("[a-z]+");
    }

    @Test
    void testGet_moreRegexesThanTheLimit_forgetsTheLeastRecentlyUsedOne()
    {
        final CompiledPatternCache sut = new CompiledPatternCache(2);
        final Pattern first = sut.get("a");
        final Pattern second = sut.get("b");
        sut.get("a");
        sut.get("c");

        final Pattern firstAgain = sut.get("a");
        final Pattern secondAgain = sut.get("b");

        assertThat(firstAgain)
                .as("The cache should keep the expression that the test used most recently.")
                .isSameAs(first);
        assertThat(secondAgain)
                .as("The cache should drop the expression that went longest unused, and compile it"
                        + " afresh.")
                .isNotSameAs(second);
    }

    @Test
    void testGet_invalidRegex_throwsPatternSyntaxException()
    {
        final CompiledPatternCache sut = new CompiledPatternCache(4);

        assertThatExceptionOfType(PatternSyntaxException.class)
                .as("The cache should not hold an invalid expression, but throw the error of"
                        + " java.util.regex every time.")
                .isThrownBy(() -> sut.get("["));
        assertThatExceptionOfType(PatternSyntaxException.class).isThrownBy(() -> sut.get("["));
    }

    @Test
    void testGet_askedForFromSeveralThreads_everyThreadGetsAWorkingPattern() throws Exception
    {
        final CompiledPatternCache sut = new CompiledPatternCache(2);
        final ExecutorService executor = Executors.newFixedThreadPool(4);
        try
        {
            final List<Future<Boolean>> results = new ArrayList<>();
            for (int i = 0; i < 200; i++)
            {
                final int length = i % 5 + 1;
                final String regex = "[a-z]{" + length + "}";
                final String input = "abcde".substring(0, length);
                final Callable<Boolean> task = () -> sut.get(regex).matcher(input).matches();
                results.add(executor.submit(task));
            }

            for (final Future<Boolean> result : results)
            {
                assertThat(result.get())
                        .as("A pattern the cache hands out must match as the expression says,"
                                + " whichever thread asked for it.")
                        .isTrue();
            }
        } finally
        {
            executor.shutdownNow();
        }
    }
}
