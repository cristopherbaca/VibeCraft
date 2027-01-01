package dev.vibecraft.agent;

import java.util.ArrayDeque;
import java.util.List;

/** The last exchanges with the player. Requests are separate AI runs, so follow-ups such as "make it taller" need them. */
final class Conversation {
    private static final int MAX_EXCHANGES = 8, MAX_TEXT = 1500;

    private record Exchange(String text, boolean isPrivate) {}

    private final ArrayDeque<Exchange> exchanges = new ArrayDeque<>();

    synchronized void add(String prompt, String answer, boolean isPrivate) {
        exchanges.add(new Exchange("Player: " + clip(prompt) + "\nYou: " + clip(answer), isPrivate));
        if (exchanges.size() > MAX_EXCHANGES) exchanges.removeFirst();
    }

    /** @param local whether the prompt stays on this computer or home network; private exchanges go nowhere else */
    synchronized String before(String prompt, boolean local) {
        List<String> earlier = exchanges.stream().filter(e -> local || !e.isPrivate).map(Exchange::text).toList();
        return earlier.isEmpty() ? prompt : "Earlier in this conversation:\n" + String.join("\n", earlier) + "\n\nThe player now says:\n" + prompt;
    }

    private static String clip(String s) { return s.length() > MAX_TEXT ? s.substring(0, MAX_TEXT) + "..." : s; }
}
