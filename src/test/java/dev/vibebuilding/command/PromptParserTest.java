package dev.vibebuilding.command;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.*;

class PromptParserTest {
    @Test void keepsContentExactly() throws Exception { assertEquals("20 machines,  5 belts; 3 rooms!", PromptParser.parse("\"20 machines,  5 belts; 3 rooms!\"")); }
    @Test void unescapesQuotesOnly() throws Exception { assertEquals("say \"Hi\" C:\\n", PromptParser.parse("\"say \\\"Hi\\\" C:\\n\"")); }
    @Test void acceptsSmartQuotes() throws Exception { assertEquals("a house", PromptParser.parse("\u201Ca house\u201D")); }
    @Test void acceptsLongPrompts() throws Exception { assertEquals(15_000, PromptParser.parse("\"" + "x".repeat(15_000) + "\"").length()); }
    @ParameterizedTest @ValueSource(strings = {"", "build a house", "\"unclosed", "\"\"", "\"  \"", "\"a\" b", "\"ends escaped\\\""})
    void rejects(String s) { assertThrows(PromptParser.PromptException.class, () -> PromptParser.parse(s)); }
}
