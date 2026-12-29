package org.dbunit.assertion.comparer.value;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeFalse;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.util.Arrays;
import java.util.Locale;
import java.util.regex.PatternSyntaxException;

import org.dbunit.DatabaseUnitException;
import org.dbunit.dataset.ITable;
import org.dbunit.dataset.datatype.DataType;
import org.junit.jupiter.api.Test;

class RegularExpressionValueComparerTest
{
    private final RegularExpressionValueComparer sut =
            new RegularExpressionValueComparer();

    private final ITable expectedTable = null;
    private final ITable actualTable = null;
    private final int rowNum = 5;
    private final String columnName = "MY_COLUMN";
    private final DataType dataType = DataType.VARCHAR;

    private boolean isExpected(final Object expectedValue,
            final Object actualValue) throws DatabaseUnitException
    {
        return sut.isExpected(expectedTable, actualTable, rowNum, columnName,
                dataType, expectedValue, actualValue);
    }

    @Test
    void testIsExpected_AllNull_True() throws DatabaseUnitException
    {
        final boolean actual = isExpected(null, null);

        assertThat(actual).as("Both values null should have matched.").isTrue();
    }

    @Test
    void testIsExpected_ActualNullExpectedNotNull_False()
            throws DatabaseUnitException
    {
        final boolean actual = isExpected("\\d+", null);

        assertThat(actual)
                .as("Null actual value should not match a non-null pattern.")
                .isFalse();
    }

    @Test
    void testIsExpected_ActualNotNullExpectedNull_False()
            throws DatabaseUnitException
    {
        final boolean actual = isExpected(null, "123");

        assertThat(actual)
                .as("Non-null actual value should not match a null pattern.")
                .isFalse();
    }

    @Test
    void testIsExpected_ExpectedHasNoValueActualNotNull_False() throws DatabaseUnitException
    {
        final boolean actual = isExpected(ITable.NO_VALUE, "ABC");

        assertThat(actual).as("A cell without a value should compare as a null, as it does with the"
                + " equality comparer.").isFalse();
    }

    @Test
    void testIsExpected_ExpectedHasNoValueActualNull_True() throws DatabaseUnitException
    {
        final boolean actual = isExpected(ITable.NO_VALUE, null);

        assertThat(actual).as("A cell without a value should compare as a null, as it does with the"
                + " equality comparer.").isTrue();
    }

    @Test
    void testIsExpected_ActualHasNoValue_False() throws DatabaseUnitException
    {
        final boolean actual = isExpected(".*", ITable.NO_VALUE);

        assertThat(actual).as("A cell without a value should compare as a null, as it does with the"
                + " equality comparer.").isFalse();
    }

    @Test
    void testIsExpected_LiteralPatternEqualsWholeActualValue_True()
            throws DatabaseUnitException
    {
        final boolean actual = isExpected("abc", "abc");

        assertThat(actual)
                .as("Literal pattern equal to the whole actual value should have matched.")
                .isTrue();
    }

    @Test
    void testIsExpected_DigitPatternMatchesAllDigitActualValue_True()
            throws DatabaseUnitException
    {
        final boolean actual = isExpected("\\d+", "12345");

        assertThat(actual)
                .as("Digit pattern should have matched an all-digit actual value.")
                .isTrue();
    }

    @Test
    void testIsExpected_DigitPatternWithNonDigitInActualValue_False()
            throws DatabaseUnitException
    {
        final boolean actual = isExpected("\\d+", "12a45");

        assertThat(actual).as(
                "Digit pattern should not have matched an actual value containing a letter.")
                .isFalse();
    }

    @Test
    void testIsExpected_DigitPatternMatchesOnlyLeadingDigitsOfActualValue_False()
            throws DatabaseUnitException
    {
        final boolean actual = isExpected("\\d+", "123abc");

        assertThat(actual).as(
                "The expression must match the whole value, so leading digits alone should not match.")
                .isFalse();
    }

    @Test
    void testIsExpected_DigitPatternMatchesOnlyMiddleOfActualValue_False()
            throws DatabaseUnitException
    {
        final boolean actual = isExpected("\\d+", "abc123def");

        assertThat(actual).as(
                "The expression must match the whole value, so a part of it alone should not match.")
                .isFalse();
    }

    @Test
    void testIsExpected_WildcardWrappedPatternMatchesSubstringWithinWholeValue_True()
            throws DatabaseUnitException
    {
        final boolean actual = isExpected(".*\\d{4}.*", "order-2026-xyz");

        assertThat(actual).as(
                "Wrapping the pattern in .* should let it match a substring within the whole value.")
                .isTrue();
    }

    @Test
    void testIsExpected_CharacterClassAndQuantifierFormatPattern_True()
            throws DatabaseUnitException
    {
        final boolean actual = isExpected("[A-Z]{3}-\\d{4}", "ABC-1234");

        assertThat(actual)
                .as("Format pattern should have matched a correctly shaped actual value.")
                .isTrue();
    }

    @Test
    void testIsExpected_FormatPatternWithWrongShapeActualValue_False()
            throws DatabaseUnitException
    {
        final boolean actual = isExpected("[A-Z]{3}-\\d{4}", "AB-1234");

        assertThat(actual)
                .as("Format pattern should not have matched a wrongly shaped actual value.")
                .isFalse();
    }

    @Test
    void testIsExpected_UuidPatternMatchesUuidActualValue_True()
            throws DatabaseUnitException
    {
        final String uuidPattern =
                "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}";

        final boolean actual =
                isExpected(uuidPattern, "3f2504e0-4f89-41d3-9a0c-0305e82c3301");

        assertThat(actual)
                .as("UUID pattern should have matched a UUID-shaped actual value.")
                .isTrue();
    }

    @Test
    void testIsExpected_AlternationPatternMatchesOneAlternative_True()
            throws DatabaseUnitException
    {
        final boolean actual = isExpected("cat|dog", "dog");

        assertThat(actual)
                .as("Alternation pattern should have matched one of its alternatives.")
                .isTrue();
    }

    @Test
    void testIsExpected_AlternationPatternMatchesNoAlternative_False()
            throws DatabaseUnitException
    {
        final boolean actual = isExpected("cat|dog", "bird");

        assertThat(actual).as(
                "Alternation pattern should not have matched a value that is none of its alternatives.")
                .isFalse();
    }

    @Test
    void testIsExpected_PatternIsCaseSensitiveByDefault_False()
            throws DatabaseUnitException
    {
        final boolean actual = isExpected("abc", "ABC");

        assertThat(actual)
                .as("Matching should be case-sensitive unless the pattern opts out.")
                .isFalse();
    }

    @Test
    void testIsExpected_PatternWithInlineCaseInsensitiveFlag_True()
            throws DatabaseUnitException
    {
        final boolean actual = isExpected("(?i)abc", "ABC");

        assertThat(actual)
                .as("The inline (?i) flag should make matching case-insensitive.")
                .isTrue();
    }

    @Test
    void testIsExpected_PatternWithInlineDotallFlagMatchesNewline_True()
            throws DatabaseUnitException
    {
        final boolean actual = isExpected("(?s)a.b", "a\nb");

        assertThat(actual)
                .as("The inline (?s) flag should let a dot match a newline.")
                .isTrue();
    }

    @Test
    void testIsExpected_DotWithoutDotallFlagDoesNotMatchNewline_False()
            throws DatabaseUnitException
    {
        final boolean actual = isExpected("a.b", "a\nb");

        assertThat(actual)
                .as("Without the (?s) flag a dot should not match a newline.")
                .isFalse();
    }

    @Test
    void testIsExpected_WildcardWrappedPatternDoesNotCrossNewlineInActualValue_False()
            throws DatabaseUnitException
    {
        final boolean actual = isExpected(".*4071.*", "top-line\n4071");

        assertThat(actual).as(
                "The documented .* wrapping should not reach across a newline without the (?s) flag.")
                .isFalse();
    }

    @Test
    void testIsExpected_DotallWildcardWrappedPatternCrossesNewlineInActualValue_True()
            throws DatabaseUnitException
    {
        final boolean actual = isExpected("(?s).*4071.*", "top-line\n4071");

        assertThat(actual).as(
                "Prefixing the .* wrapping with (?s) should reach across a newline, as documented.")
                .isTrue();
    }

    @Test
    void testIsExpected_EscapedDotMatchesLiteralDot_True()
            throws DatabaseUnitException
    {
        final boolean actual = isExpected("a\\.b", "a.b");

        assertThat(actual)
                .as("An escaped dot in the pattern should match a literal dot.")
                .isTrue();
    }

    @Test
    void testIsExpected_EscapedDotDoesNotMatchOtherCharacter_False()
            throws DatabaseUnitException
    {
        final boolean actual = isExpected("a\\.b", "axb");

        assertThat(actual).as(
                "An escaped dot in the pattern should not match a non-dot character.")
                .isFalse();
    }

    @Test
    void testIsExpected_ExplicitlyAnchoredPattern_True()
            throws DatabaseUnitException
    {
        final boolean actual = isExpected("^\\d+$", "123");

        assertThat(actual).as(
                "Redundant explicit anchors should not prevent a whole-value match.")
                .isTrue();
    }

    @Test
    void testIsExpected_EmptyPatternMatchesEmptyActualValue_True()
            throws DatabaseUnitException
    {
        final boolean actual = isExpected("", "");

        assertThat(actual)
                .as("An empty pattern should match an empty actual value.")
                .isTrue();
    }

    @Test
    void testIsExpected_EmptyPatternWithNonEmptyActualValue_False()
            throws DatabaseUnitException
    {
        final boolean actual = isExpected("", "x");

        assertThat(actual)
                .as("An empty pattern should not match a non-empty actual value.")
                .isFalse();
    }

    @Test
    void testIsExpected_StarQuantifierPatternMatchesEmptyActualValue_True()
            throws DatabaseUnitException
    {
        final boolean actual = isExpected("a*", "");

        assertThat(actual).as(
                "A pattern that can match zero characters should match an empty actual value.")
                .isTrue();
    }

    @Test
    void testIsExpected_NumericActualValueMatchesDigitPattern_True()
            throws DatabaseUnitException
    {
        final boolean actual = isExpected("\\d+", Integer.valueOf(123));

        assertThat(actual).as(
                "The comparer should convert an actual value that is no string to one.")
                .isTrue();
    }

    @Test
    void testIsExpected_NumericActualValueDoesNotMatchLetterPattern_False()
            throws DatabaseUnitException
    {
        final boolean actual = isExpected("[A-Za-z]+", Integer.valueOf(123));

        assertThat(actual).as(
                "A numeric actual value converted to a string should not match a letters-only pattern.")
                .isFalse();
    }

    @Test
    void testIsExpected_TimestampActualValueAndPatternWithFraction_True()
            throws DatabaseUnitException
    {
        final Timestamp actualValue = Timestamp.valueOf("2026-01-02 10:00:00");

        final boolean actual = isExpected("2026-01-02 10:00:00\\.0", actualValue);

        assertThat(actual)
                .as("The comparer should match the Java text of a timestamp, which ends in the fraction.")
                .isTrue();
    }

    @Test
    void testIsExpected_TimestampActualValueAndPatternWithoutFraction_False()
            throws DatabaseUnitException
    {
        final Timestamp actualValue = Timestamp.valueOf("2026-01-02 10:00:00");

        final boolean actual = isExpected("2026-01-02 10:00:00", actualValue);

        assertThat(actual)
                .as("A pattern written as the database shows the timestamp does not match its"
                        + " Java text.")
                .isFalse();
    }

    @Test
    void testIsExpected_DecimalActualValueKeepsItsScale_MatchesOnlyThePatternWithTheScale()
            throws DatabaseUnitException
    {
        final BigDecimal actualValue = new BigDecimal("12.50");

        final boolean withScale = isExpected("12\\.50", actualValue);
        final boolean withoutScale = isExpected("12\\.5", actualValue);

        assertThat(withScale && !withoutScale)
                .as("The comparer should match a decimal with the scale of its column.").isTrue();
    }

    @Test
    void testIsExpected_SmallDecimalActualValue_MatchesItsPlainText() throws DatabaseUnitException
    {
        final boolean small = isExpected("0\\.[0-9]{8}", new BigDecimal("0.00000012"));
        final boolean zero = isExpected("0\\.0{8}", new BigDecimal("0").setScale(8));

        assertThat(small && zero)
                .as("The comparer should match the digits of a decimal, without an exponent.").isTrue();
    }

    @Test
    void testIsExpected_BinaryActualValue_MatchesItsBase64Text() throws DatabaseUnitException
    {
        final byte[] actualValue = "ABC".getBytes(java.nio.charset.StandardCharsets.UTF_8);

        final boolean actual = isExpected("QUJD", actualValue);

        assertThat(actual).as("The comparer should match the Base64 text of a binary value.").isTrue();
    }

    @Test
    void testIsExpected_LongBinaryActualValue_MatchesBase64TextWithoutLineBreaks()
            throws DatabaseUnitException
    {
        final boolean actual = isExpected("[A-Za-z0-9+/=]{136}", new byte[100]);

        assertThat(actual).as("The Base64 text of a long binary value should have no line breaks.")
                .isTrue();
    }

    @Test
    void testIsExpected_SameRegexForTwoRows_BothMatch() throws DatabaseUnitException
    {
        final boolean firstRow = isExpected("[0-9]{4}", "2026");
        final boolean secondRow = isExpected("[0-9]{4}", "1999");

        assertThat(firstRow && secondRow)
                .as("The expression a column holds in every row must match in each of them.")
                .isTrue();
    }

    @Test
    void testIsExpected_SameRegexForTwoRows_AsksTheCacheForItEachTime()
            throws DatabaseUnitException
    {
        final CompiledPatternCache cache = spy(new CompiledPatternCache(4));
        final RegularExpressionValueComparer withCache = new RegularExpressionValueComparer(cache);

        withCache.isExpected(expectedTable, actualTable, rowNum, columnName, dataType, "[0-9]+",
                "12");
        withCache.isExpected(expectedTable, actualTable, rowNum + 1, columnName, dataType,
                "[0-9]+", "34");

        verify(cache, times(2)).get("[0-9]+");
    }

    @Test
    void testIsExpected_ExpectedRegexInvalid_ThrowsDatabaseUnitExceptionWithRowAndColumn()
    {
        assertThatExceptionOfType(DatabaseUnitException.class)
                .as("An invalid regular expression should have thrown DatabaseUnitException.")
                .isThrownBy(() -> isExpected("[", "abc"))
                .withMessageContaining(columnName)
                .withMessageContaining(String.valueOf(rowNum));
    }

    @Test
    void testIsExpected_RepeatedAlternativeOnALongText_ThrowsSayingWhatToWrite()
    {
        final char[] text = new char[100000];
        Arrays.fill(text, 'x');

        assertThatThrownBy(() -> isExpected("(.|\\n)*", new String(text)))
                .as("The error should name an expression that works.")
                .isInstanceOf(DatabaseUnitException.class)
                .hasMessage("Could not match an actual value of 100000 characters, because the"
                        + " regular expression repeats a group for each of them and overflows the"
                        + " stack. Write (?s).* or a character class such as [A-Z0-9]* instead of a"
                        + " repeated group of alternatives: (.|\\n)*")
                .hasCauseInstanceOf(StackOverflowError.class);
    }

    @Test
    void testIsExpected_ExpectedRegexInvalid_MessageHasTheReasonAndTheExpression()
    {
        assertThatThrownBy(() -> isExpected("[A-Z", "ABC"))
                .as("The error should say what is wrong with which expression.")
                .hasMessage("Unable to compile expected value as a regular expression for column"
                        + " 'MY_COLUMN', row 5: Unclosed character class near index 3: [A-Z");
    }

    @Test
    void testIsExpected_ExpectedRegexInvalidWithoutAnIndex_MessageLeavesTheIndexOut()
    {
        assertThatThrownBy(() -> isExpected(")", "ABC"))
                .as("The error should not name an index that java.util.regex does not know.")
                .hasMessage("Unable to compile expected value as a regular expression for column"
                        + " 'MY_COLUMN', row 5: Unmatched closing ')': )");
    }

    @Test
    void testIsExpected_ExpectedRegexInvalidInLocaleWithOwnDigits_MessageHasAsciiRowNumber()
    {
        final Locale digitsOfItsOwn = Locale.forLanguageTag("ar-EG");
        assumeFalse(String.format(digitsOfItsOwn, "%d", rowNum).equals(String.valueOf(rowNum)),
                "This JVM must write a row number with digits of the locale's own.");
        final Locale original = Locale.getDefault(Locale.Category.FORMAT);
        Locale.setDefault(Locale.Category.FORMAT, digitsOfItsOwn);
        try
        {
            assertThatExceptionOfType(DatabaseUnitException.class)
                    .as("The row number of the failure message should not depend on the default"
                            + " locale.")
                    .isThrownBy(() -> isExpected("[", "abc"))
                    .withMessageContaining("row " + rowNum + ":");
        } finally
        {
            Locale.setDefault(Locale.Category.FORMAT, original);
        }
    }

    @Test
    void testIsExpected_ExpectedRegexInvalid_ExceptionCauseIsPatternSyntaxException()
    {
        assertThatExceptionOfType(DatabaseUnitException.class)
                .as("The thrown exception should wrap the underlying PatternSyntaxException.")
                .isThrownBy(() -> isExpected("a(", "abc"))
                .withCauseInstanceOf(PatternSyntaxException.class);
    }

    @Test
    void testCompare_ActualValueMatchesPattern_ReturnsNull()
            throws DatabaseUnitException
    {
        final String actual = sut.compare(expectedTable, actualTable, rowNum,
                columnName, dataType, "\\d+", "42");

        assertThat(actual).as("A matching value should produce no fail message.")
                .isNull();
    }

    @Test
    void testCompare_ActualValueDoesNotMatchPattern_ReturnsFailMessageWithBothValues()
            throws DatabaseUnitException
    {
        final String actual = sut.compare(expectedTable, actualTable, rowNum,
                columnName, dataType, "\\d+", "x");

        assertThat(actual)
                .as("The fail message should show the actual value and the regular expression.")
                .isEqualTo("Actual value='x' is not matching the regular expression of expected value='\\d+'");
    }

    @Test
    void testCompare_ExpectedHasNoValue_ReturnsFailMessageWithNoValue() throws DatabaseUnitException
    {
        final String actual = sut.compare(expectedTable, actualTable, rowNum, columnName, dataType,
                ITable.NO_VALUE, "ABC");

        assertThat(actual).as("The fail message should say that the cell has no value.")
                .isEqualTo("Actual value='ABC' is not matching the regular expression of expected"
                        + " value='no value'");
    }

    @Test
    void testCompare_ActualHasNoValue_ReturnsFailMessageWithNoValue() throws DatabaseUnitException
    {
        final String actual = sut.compare(expectedTable, actualTable, rowNum, columnName, dataType,
                "[A-Z]+", ITable.NO_VALUE);

        assertThat(actual).as("The fail message should say that the cell has no value.")
                .isEqualTo("Actual value='no value' is not matching the regular expression of"
                        + " expected value='[A-Z]+'");
    }

    @Test
    void testCompare_BinaryActualValueDoesNotMatch_ReturnsFailMessageWithItsBase64Text()
            throws DatabaseUnitException
    {
        final byte[] actualValue = "ABC".getBytes(java.nio.charset.StandardCharsets.UTF_8);

        final String actual = sut.compare(expectedTable, actualTable, rowNum, columnName, dataType,
                "[0-9]+", actualValue);

        assertThat(actual)
                .as("The fail message should show the text that the expression did not match.")
                .isEqualTo("Actual value='QUJD' is not matching the regular expression of expected"
                        + " value='[0-9]+'");
    }

    @Test
    void testCompare_BothNull_ReturnsNull() throws DatabaseUnitException
    {
        final String actual = sut.compare(expectedTable, actualTable, rowNum,
                columnName, dataType, null, null);

        assertThat(actual).as("Both values null should produce no fail message.")
                .isNull();
    }

    @Test
    void testGetFailPhrase_NoArguments_ReturnsNonNullPhrase()
    {
        final String actual = sut.getFailPhrase();

        assertThat(actual).as("Should have a fail phrase.").isNotNull();
    }
}
