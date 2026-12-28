package dev.vibebuilding.command;

/** Extracts the prompt from the raw text after {@code /claude }. */
public final class PromptParser {
    public static final int MAX_LENGTH = 16_000;

    private PromptParser() {}

    /** Thrown with a message that can be shown to the player as is. */
    public static final class PromptException extends Exception {
        public PromptException(String message) { super(message); }
    }

    /**
     * Requires surrounding double quotes. Inside them, {@code \"} is a quote and {@code \\} a backslash;
     * any other backslash is kept literally, so nothing the player typed is lost.
     */
    public static String parse(String raw) throws PromptException {
        String text = raw.strip();
        if (text.isEmpty()) throw new PromptException("Write your request in quotes: /claude \"Build a small stone house\"");
        char open = text.charAt(0);
        if (!isQuote(open)) throw new PromptException("Put your request in double quotes: /claude \"" + shorten(text) + "\"");

        StringBuilder out = new StringBuilder(text.length());
        int i = 1;
        boolean closed = false;
        while (i < text.length()) {
            char c = text.charAt(i);
            if (c == '\\' && i + 1 < text.length() && (text.charAt(i + 1) == '"' || text.charAt(i + 1) == '\\')) {
                out.append(text.charAt(i + 1));
                i += 2;
            } else if (isClosing(open, c)) {
                closed = true;
                i++;
                break;
            } else {
                out.append(c);
                i++;
            }
        }
        if (!closed) throw new PromptException("The closing quotation mark is missing.");
        if (!text.substring(i).isBlank())
            throw new PromptException("There is text after the closing quote. Write quotes inside your request as \\\"");
        if (out.toString().isBlank()) throw new PromptException("The request is empty.");
        if (out.length() > MAX_LENGTH) throw new PromptException("The request is longer than " + MAX_LENGTH + " characters.");
        return out.toString();
    }

    // macOS "smart punctuation" can replace straight quotes in pasted text.
    private static boolean isQuote(char c) { return c == '"' || c == '\u201C' || c == '\u201D'; }

    private static boolean isClosing(char open, char c) { return open == '"' ? c == '"' : c == '\u201D' || c == '"'; }

    private static String shorten(String s) { return s.length() <= 40 ? s : s.substring(0, 40) + "..."; }
}
