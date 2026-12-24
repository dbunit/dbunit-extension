package org.dbunit.assertion.comparer.value;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * Holds the compiled regular expressions of a {@link RegularExpressionValueComparer}, so that
 * the comparer compiles the expression of a column once rather than for every cell that it
 * compares. This cache has a limit. Past it, the cache drops the expression that the comparer
 * used least recently, and compiles it again when the comparer asks for it later.
 *
 * <p>
 * Threads can share a cache, as tests that run in parallel share the comparer
 * {@link ValueComparers#regularExpressionValueComparer}. When two threads ask at the same time
 * for an expression that the cache does not hold, both compile it. That is harmless, because a
 * {@link Pattern} is immutable.
 *
 * @author Jeff Jensen
 * @since 3.7.0
 */
class CompiledPatternCache
{
    private final Map<String, Pattern> patternsByRegex;

    /**
     * Creates an empty cache.
     *
     * @param maxSize
     *            Limits how many expressions the cache holds at once.
     */
    CompiledPatternCache(final int maxSize)
    {
        patternsByRegex = Collections.synchronizedMap(
                new LinkedHashMap<String, Pattern>(16, 0.75f, true)
                {
                    private static final long serialVersionUID = 1L;

                    /**
                     * {@inheritDoc}
                     * <p>
                     * Evicts the least recently used expression once the cache holds more
                     * than its maximum size.
                     */
                    @Override
                    protected boolean removeEldestEntry(
                            final Map.Entry<String, Pattern> eldest)
                    {
                        return size() > maxSize;
                    }
                });
    }

    /**
     * Returns the compiled form of the regular expression, compiling it first if this cache
     * does not hold it. This cache does not hold an invalid expression.
     *
     * @param regex
     *            Gives the regular expression to look up.
     * @return Returns the compiled expression.
     * @throws PatternSyntaxException
     *             Signals that the expression is not valid.
     */
    Pattern get(final String regex)
    {
        final Pattern held = patternsByRegex.get(regex);
        if (held != null)
        {
            return held;
        }

        final Pattern compiled = Pattern.compile(regex);
        patternsByRegex.put(regex, compiled);
        return compiled;
    }
}
