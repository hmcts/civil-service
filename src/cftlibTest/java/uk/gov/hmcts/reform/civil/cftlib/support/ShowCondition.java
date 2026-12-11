package uk.gov.hmcts.reform.civil.cftlib.support;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A CCD show condition, such as {@code addRespondent2="Yes" AND respondent2.type!="COMPANY"}, which says whether ExUI
 * shows a field or page for the answers given so far.
 *
 * <p>It reads the conditions civil's definitions use: {@code =}, {@code !=} and {@code CONTAINS} on a field or a
 * dotted path into one, joined with {@code AND}, {@code OR} and brackets. A condition holding anything else is
 * refused when it is parsed, so that a condition this can't judge fails a test instead of passing it. It doesn't
 * copy ExUI's handling of collections or of hidden values it retains.
 */
public final class ShowCondition {

    private static final Pattern TOKEN = Pattern.compile(
        "\\s*(?:(\\()|(\\))|(!=|=)|\"([^\"]*)\"|([A-Za-z_][A-Za-z0-9_.]*))");

    private final String text;
    private final Node root;

    private ShowCondition(String text, Node root) {
        this.text = text;
        this.root = root;
    }

    /**
     * Parses a condition. A null or blank one always shows.
     */
    public static ShowCondition parse(String text) {
        if (text == null || text.isBlank()) {
            return new ShowCondition("", data -> true);
        }
        var parser = new Parser(text);
        Node root = parser.or();
        if (parser.peek() != null) {
            throw parser.unreadable("expected AND, OR or the end");
        }
        return new ShowCondition(text.trim(), root);
    }

    /**
     * Whether the condition holds for this case data.
     */
    public boolean shows(Map<String, Object> data) {
        return root.holds(data);
    }

    @Override
    public String toString() {
        return text;
    }

    private interface Node {
        boolean holds(Map<String, Object> data);
    }

    private record Token(Kind kind, String text) {
        enum Kind { OPEN, CLOSE, OPERATOR, VALUE, WORD }
    }

    private static final class Parser {
        private final String text;
        private final List<Token> tokens = new ArrayList<>();
        private int next;

        Parser(String text) {
            this.text = text;
            Matcher matcher = TOKEN.matcher(text);
            int end = 0;
            while (end < text.stripTrailing().length()) {
                if (!matcher.find(end) || matcher.start() != end) {
                    throw unreadable("unexpected text at position " + end);
                }
                end = matcher.end();
                if (matcher.group(1) != null) {
                    tokens.add(new Token(Token.Kind.OPEN, "("));
                } else if (matcher.group(2) != null) {
                    tokens.add(new Token(Token.Kind.CLOSE, ")"));
                } else if (matcher.group(3) != null) {
                    tokens.add(new Token(Token.Kind.OPERATOR, matcher.group(3)));
                } else if (matcher.group(4) != null) {
                    tokens.add(new Token(Token.Kind.VALUE, matcher.group(4)));
                } else {
                    tokens.add(new Token(Token.Kind.WORD, matcher.group(5)));
                }
            }
        }

        Token peek() {
            return next < tokens.size() ? tokens.get(next) : null;
        }

        IllegalArgumentException unreadable(String why) {
            return new IllegalArgumentException("Can't read the show condition [" + text + "]: " + why);
        }

        private boolean takeWord(String word) {
            Token token = peek();
            if (token != null && token.kind() == Token.Kind.WORD && token.text().equals(word)) {
                next++;
                return true;
            }
            return false;
        }

        Node or() {
            Node left = and();
            while (takeWord("OR")) {
                Node first = left;
                Node second = and();
                left = data -> first.holds(data) || second.holds(data);
            }
            return left;
        }

        private Node and() {
            Node left = comparison();
            while (takeWord("AND")) {
                Node first = left;
                Node second = comparison();
                left = data -> first.holds(data) && second.holds(data);
            }
            return left;
        }

        private Node comparison() {
            Token token = peek();
            if (token == null) {
                throw unreadable("it ends where a field was expected");
            }
            next++;
            if (token.kind() == Token.Kind.OPEN) {
                Node inner = or();
                Token close = peek();
                if (close == null || close.kind() != Token.Kind.CLOSE) {
                    throw unreadable("a bracket isn't closed");
                }
                next++;
                return inner;
            }
            if (token.kind() != Token.Kind.WORD) {
                throw unreadable("expected a field but found " + token.text());
            }
            String path = token.text();
            Token operator = peek();
            boolean contains = operator != null && operator.kind() == Token.Kind.WORD
                && operator.text().equals("CONTAINS");
            if (operator == null || !contains && operator.kind() != Token.Kind.OPERATOR) {
                throw unreadable("expected =, != or CONTAINS after " + path);
            }
            next++;
            Token value = peek();
            if (value == null || value.kind() != Token.Kind.VALUE) {
                throw unreadable("expected a quoted value after " + path + " " + operator.text());
            }
            next++;
            String expected = value.text();
            if (contains) {
                return data -> containsAll(read(data, path), expected);
            }
            boolean negate = operator.text().equals("!=");
            return data -> matches(read(data, path), expected) != negate;
        }
    }

    /**
     * The value at a dotted path, or null where any step of it is missing. A dynamic list reads as the code chosen.
     */
    private static Object read(Map<String, Object> data, String path) {
        Object value = data;
        for (String step : path.split("\\.")) {
            if (!(value instanceof Map<?, ?> map)) {
                return null;
            }
            value = map.get(step);
        }
        if (value instanceof Map<?, ?> map && map.get("value") instanceof Map<?, ?> chosen
            && chosen.containsKey("code")) {
            return chosen.get("code");
        }
        return value;
    }

    private static boolean isEmpty(Object value) {
        return value == null || value instanceof String string && string.isBlank()
            || value instanceof Collection<?> collection && collection.isEmpty()
            || value instanceof Map<?, ?> map && map.isEmpty();
    }

    // "*" matches any answer, "abc*" one that starts abc, and "" no answer.
    private static boolean matches(Object actual, String expected) {
        if (expected.equals("*")) {
            return !isEmpty(actual);
        }
        if (isEmpty(actual)) {
            return expected.isEmpty();
        }
        if (actual instanceof Collection<?> collection) {
            return collection.size() == 1 && matches(collection.iterator().next(), expected);
        }
        String text = String.valueOf(actual);
        return expected.endsWith("*")
            ? text.startsWith(expected.substring(0, expected.length() - 1))
            : text.equals(expected);
    }

    // Every one of the comma separated values is among the field's, which is a multiple choice list.
    private static boolean containsAll(Object actual, String expected) {
        if (!(actual instanceof Collection<?> collection)) {
            return false;
        }
        List<String> chosen = collection.stream().map(String::valueOf).toList();
        for (String value : expected.split(",")) {
            if (!chosen.contains(value.trim())) {
                return false;
            }
        }
        return true;
    }
}
