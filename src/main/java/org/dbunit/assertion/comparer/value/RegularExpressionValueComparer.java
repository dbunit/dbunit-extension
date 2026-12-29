package org.dbunit.assertion.comparer.value;

import java.math.BigDecimal;
import java.sql.Blob;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

import org.dbunit.DatabaseUnitException;
import org.dbunit.dataset.ITable;
import org.dbunit.dataset.datatype.DataType;
import org.dbunit.dataset.datatype.TypeCastException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Verifies that the actual value matches the regular expression that the
 * expected value holds.
 *
 * <p>
 * This {@link ValueComparer} converts both values to a {@link String}. It reads
 * the text of the expected value as a {@link java.util.regex.Pattern regular
 * expression}, and tests the text of the actual value against it. This mirrors
 * how {@link IsActualContainingExpectedStringValueComparer} treats the expected
 * value as the substring to look for.
 *
 * <p>
 * This comparer matches the text that dbUnit makes of the value that the table
 * holds. For a column of another type than text, that is the text of the Java
 * value, not the text that the database shows for it. A {@link java.sql.Timestamp}
 * ends in its fraction, so <code>2026-01-02 10:00:00</code> is
 * <code>2026-01-02 10:00:00.0</code>; a {@link BigDecimal} has no exponent and
 * keeps the scale that the driver gives it, so <code>12.5</code> in a
 * <code>DECIMAL(10,2)</code> column is <code>12.50</code> on H2, which pads it,
 * and <code>12.5</code> on Oracle, which does not; a binary value is its Base64
 * text, without line breaks. A pattern that ignores this does not match.
 *
 * <p>
 * The comparison succeeds only when the pattern matches the <em>entire</em>
 * actual value, using {@link Matcher#matches()}, consistent with
 * {@link String#matches(String)}. To match only part of the actual value, make
 * the pattern permissive at both ends, for example <code>.*[0-9]{4}.*</code>.
 * A <code>.</code> does not match a line terminator unless the
 * {@link Pattern#DOTALL DOTALL} flag is set, so prefix such a pattern with
 * <code>(?s)</code> when the actual value may contain a newline, for example
 * <code>(?s).*[0-9]{4}.*</code>.
 *
 * <p>
 * This comparer does not limit the time of a match. An expression that repeats a
 * group that itself holds a repetition, such as
 * <code>([A-Z-]*)*[0-9]</code>, can run practically without end on a value that
 * it does not match, above all on Java 8. Write <code>[A-Z-]*[0-9]</code>
 * instead.
 *
 * <p>
 * This comparer is useful for columns whose exact content a test does not
 * control but whose format it does, such as database-generated identifiers,
 * UUIDs in a column that dbUnit reads as text, or timestamps in a text column.
 *
 * <p>
 * Two null values match. A null value does not match a value that is not null. A
 * cell without a value, such as {@code <none/>} in an XML dataset, counts as
 * null.
 *
 * <p>
 * This comparer compiles a regular expression once and reuses it for every cell
 * that holds it, so it does not compile the expression of a column again for
 * each row. Threads can share an instance.
 *
 * <p>
 * This comparer needs no library beyond {@code java.util.regex}, so
 * {@link ValueComparers#regularExpressionValueComparer} offers an instance too.
 *
 * @author Jeff Jensen
 * @since 3.7.0
 */
public class RegularExpressionValueComparer extends ValueComparerTemplateBase
{
    private final Logger log = LoggerFactory.getLogger(getClass());

    /**
     * Limits how many compiled expressions a comparer holds at once. A comparison normally has
     * one for each column that it compares this way.
     */
    private static final int MAX_CACHED_PATTERNS = 64;

    private final CompiledPatternCache patterns;

    /**
     * Creates a comparer that compiles a regular expression once, not for every cell that it
     * compares.
     */
    public RegularExpressionValueComparer()
    {
        this(new CompiledPatternCache(MAX_CACHED_PATTERNS));
    }

    RegularExpressionValueComparer(final CompiledPatternCache patterns)
    {
        this.patterns = patterns;
    }

    /**
     * {@inheritDoc}
     * <p>
     * Compares the texts of the two values, so that a fail message shows the text that the
     * regular expression did not match.
     */
    @Override
    protected String doCompare(final ITable expectedTable, final ITable actualTable,
            final int rowNum, final String columnName, final DataType dataType,
            final Object expectedValue, final Object actualValue) throws DatabaseUnitException
    {
        final Object regex = textOrNoValueOf(expectedValue);
        final Object actualText = textOrNoValueOf(actualValue);

        return super.doCompare(expectedTable, actualTable, rowNum, columnName, dataType, regex,
                actualText);
    }

    /**
     * {@inheritDoc}
     * <p>
     * Two {@code null} values match and a single {@code null} value does not; a cell without a
     * value counts as {@code null}. Otherwise the regular expression that the expected value
     * holds must match the whole actual value.
     */
    @Override
    protected boolean isExpected(final ITable expectedTable,
            final ITable actualTable, final int rowNum, final String columnName,
            final DataType dataType, final Object expectedValue,
            final Object actualValue) throws DatabaseUnitException
    {
        final boolean isExpected;
        final String regex = textOf(expectedValue);
        final String actualText = textOf(actualValue);

        // handle nulls: prevent NPE and isExpected=true when both null
        if (regex == null && actualText == null)
        {
            // both are null, so match
            isExpected = true;
        } else if (regex == null || actualText == null)
        {
            // both aren't null, one is null, so no match
            isExpected = false;
        } else
        {
            // neither are null, so compare
            isExpected = isMatching(rowNum, columnName, regex, actualText);
        }

        return isExpected;
    }

    /** Keeps a cell without a value, so that a fail message says that it has none. */
    private static Object textOrNoValueOf(final Object value) throws TypeCastException
    {
        return value == ITable.NO_VALUE ? value : textOf(value);
    }

    /**
     * Returns the text that this comparer reads a value as, or <code>null</code> for a null
     * and for a cell without a value.
     */
    private static String textOf(final Object value) throws TypeCastException
    {
        final String text;

        if (value instanceof BigDecimal)
        {
            // its toString() writes a small value, and a zero with a large scale, with an exponent
            text = ((BigDecimal) value).toPlainString();
        } else if (value instanceof byte[] || value instanceof Blob)
        {
            final String base64 = DataType.asString(value);
            text = base64.replace("\n", "");
        } else
        {
            text = DataType.asString(value);
        }

        return text;
    }

    /**
     * Returns whether the regular expression matches the whole text of the
     * actual value.
     *
     * @param rowNum
     *            Gives the number of the row, which only the error of an invalid
     *            expression uses.
     * @param columnName
     *            Gives the name of the column, which only the error of an
     *            invalid expression uses.
     * @param regex
     *            Holds the text of the expected value, which is the regular
     *            expression.
     * @param actualText
     *            Holds the text of the actual value, which the regular
     *            expression must match.
     * @return Returns <code>true</code> if the regular expression matches the
     *         whole text.
     * @throws DatabaseUnitException
     *             Signals that the expected value is not a valid regular
     *             expression, or that it needs more stack than there is for a
     *             text of this length.
     */
    protected boolean isMatching(final int rowNum, final String columnName,
            final String regex, final String actualText)
            throws DatabaseUnitException
    {
        final Pattern pattern = compilePattern(rowNum, columnName, regex);
        final Matcher matcher = pattern.matcher(actualText);
        final boolean isMatching;
        try
        {
            isMatching = matcher.matches();
        } catch (final StackOverflowError e)
        {
            final String message = "Could not match an actual value of " + actualText.length()
                    + " characters, because the regular expression repeats a group for each of"
                    + " them and overflows the stack. Write (?s).* or a character class such as"
                    + " [A-Z0-9]* instead of a repeated group of alternatives: " + regex;
            throw new DatabaseUnitException(message, e);
        }
        log.debug("isMatching: regex={}, actualText={}, isMatching={}",
                regex, actualText, isMatching);

        return isMatching;
    }

    /**
     * Compiles the expected value into a {@link Pattern}, reusing the one already
     * compiled for the same expression, and turning an invalid expression into a
     * {@link DatabaseUnitException} identifying the row and column, consistent
     * with how {@link IsActualEqualToExpectedJsonValueComparer} reports an
     * unparseable expected value.
     */
    private Pattern compilePattern(final int rowNum, final String columnName,
            final String regex) throws DatabaseUnitException
    {
        try
        {
            return patterns.get(regex);
        } catch (final PatternSyntaxException e)
        {
            final String message = String.format(Locale.ENGLISH,
                    "Unable to compile expected value as a regular expression"
                            + " for column '%s', row %d: %s: %s",
                    columnName, rowNum, reasonOf(e), regex);
            throw new DatabaseUnitException(message, e);
        }
    }

    /**
     * Returns what is wrong with an expression and, when the exception says it, where. The
     * message of the exception has both too, but spans several lines.
     */
    private static String reasonOf(final PatternSyntaxException e)
    {
        final String reason;

        if (e.getIndex() < 0)
        {
            reason = e.getDescription();
        } else
        {
            reason = e.getDescription() + " near index " + e.getIndex();
        }

        return reason;
    }

    /**
     * {@inheritDoc}
     * <p>
     * Returns {@code "not matching the regular expression of"}.
     */
    @Override
    protected String getFailPhrase()
    {
        return "not matching the regular expression of";
    }
}
