package uk.gov.hmcts.reform.civil.cftlib;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The organisational roles bin/shared/add-org-roles-to-users.sh gives civil's test users in AAT and preview, read so
 * the local stack gives them the same ones. Each role is built as organisational-role-assignment.sh requests it.
 *
 * <p>The script is read as bash splits it into words: quoted or not, continued over lines with a backslash, followed
 * by a comment or another command, and with the arguments the assignment script defaults left out. A command that
 * names the assignment script anywhere but as the program it runs, such as one inside a one-line loop, is reported as
 * unreadable rather than skipped.
 */
final class OrganisationalRoles {

    private static final String SCRIPT = "organisational-role-assignment.sh";
    private static final Set<String> RUNNERS = Set.of("bash", "sh", "source", ".");
    // What ends a command, alone or doubled.
    private static final String SEPARATORS = ";&|";

    // organisational-role-assignment.sh's arguments, and the defaults it gives those left out:
    // email password classification role 'attributes' category ['authorisations']
    private static final int EMAIL = 0;
    private static final int CLASSIFICATION = 2;
    private static final int ROLE = 3;
    private static final int ATTRIBUTES = 4;
    private static final int CATEGORY = 5;
    private static final int AUTHORISATIONS = 6;
    private static final String[] DEFAULTS = {
        null, null, "PUBLIC", "tribunal-caseworker", "{\"jurisdiction\":\"CIVIL\"}", "LEGAL_OPERATIONS", "[]"
    };

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private OrganisationalRoles() {
    }

    /**
     * Each user's role assignments, by email, in the order the script gives them, and the calls that couldn't be
     * read.
     */
    record Assignments(Map<String, List<Map<String, Object>>> byUser, List<String> unreadable) {
    }

    static Assignments fromScript(Path script) {
        try {
            return parse(Files.readAllLines(script));
        } catch (IOException e) {
            throw new UncheckedIOException("Could not read " + script, e);
        }
    }

    static Assignments parse(List<String> lines) {
        Map<String, List<Map<String, Object>>> byUser = new LinkedHashMap<>();
        List<String> unreadable = new ArrayList<>();
        for (String line : joinContinuations(lines)) {
            for (List<Word> command : commands(line)) {
                List<Word> arguments = assignmentArguments(command);
                if (arguments == null) {
                    if (command.stream().anyMatch(word -> namesScript(word.text()))) {
                        unreadable.add("Names " + SCRIPT + " but doesn't start with it: " + line.trim());
                    }
                    continue;
                }
                try {
                    Map<String, Object> assignment = assignment(arguments);
                    byUser.computeIfAbsent((String) assignment.remove("email"), email -> new ArrayList<>())
                        .add(assignment);
                } catch (IllegalArgumentException e) {
                    unreadable.add(e.getMessage() + ": " + line.trim());
                }
            }
        }
        return new Assignments(byUser, unreadable);
    }

    private static Map<String, Object> assignment(List<Word> arguments) {
        String email = argument(arguments, EMAIL);
        if (email == null) {
            throw new IllegalArgumentException("No email");
        }
        String roleName = argument(arguments, ROLE);
        Map<String, Object> assignment = new LinkedHashMap<>();
        assignment.put("email", email);
        assignment.put("roleType", "ORGANISATION");
        assignment.put("roleName", roleName);
        assignment.put("classification", argument(arguments, CLASSIFICATION));
        // As the assignment script: the role assignment service only accepts hmcts-* roles as BASIC grants.
        assignment.put("grantType", roleName.startsWith("hmcts-") ? "BASIC" : "STANDARD");
        assignment.put("roleCategory", argument(arguments, CATEGORY));
        assignment.put("readOnly", false);
        assignment.put("attributes", json(argument(arguments, ATTRIBUTES), new TypeReference<Map<String, Object>>() {
        }));
        assignment.put("authorisations", json(argument(arguments, AUTHORISATIONS), new TypeReference<List<String>>() {
        }));
        return assignment;
    }

    private static String argument(List<Word> arguments, int index) {
        if (index >= arguments.size()) {
            return DEFAULTS[index];
        }
        Word word = arguments.get(index);
        if (word.expands()) {
            throw new IllegalArgumentException("Argument " + (index + 1) + " is a variable, " + word.text());
        }
        return word.text();
    }

    // The arguments of a call to the assignment script, or null if the command is something else.
    private static List<Word> assignmentArguments(List<Word> command) {
        int start = 0;
        while (start < command.size() && command.get(start).text().matches("[A-Za-z_][A-Za-z0-9_]*=.*")) {
            start++;
        }
        if (start < command.size() && RUNNERS.contains(command.get(start).text())) {
            start++;
        }
        if (start >= command.size()) {
            return null;
        }
        if (!namesScript(command.get(start).text())) {
            return null;
        }
        return command.subList(start + 1, command.size());
    }

    private static boolean namesScript(String word) {
        return word.equals(SCRIPT) || word.endsWith("/" + SCRIPT);
    }

    private static List<String> joinContinuations(List<String> lines) {
        List<String> joined = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        for (String line : lines) {
            if (line.endsWith("\\")) {
                current.append(line, 0, line.length() - 1).append(' ');
            } else {
                joined.add(current.append(line).toString());
                current.setLength(0);
            }
        }
        if (!current.isEmpty()) {
            joined.add(current.toString());
        }
        return joined;
    }

    /**
     * A word as bash would pass it, and whether bash would expand a variable in it first.
     */
    private record Word(String text, boolean expands) {
    }

    // The commands on a line, split at ;, &, | and their doubles, up to a comment.
    private static List<List<Word>> commands(String line) {
        List<List<Word>> commands = new ArrayList<>();
        List<Word> command = new ArrayList<>();
        Reader reader = new Reader(line);
        while (reader.more()) {
            char c = reader.peek();
            if (Character.isWhitespace(c)) {
                reader.next();
            } else if (c == '#') {
                break;
            } else if (SEPARATORS.indexOf(c) >= 0) {
                reader.next();
                commands.add(command);
                command = new ArrayList<>();
            } else {
                command.add(reader.word());
            }
        }
        commands.add(command);
        return commands;
    }

    /**
     * Reads one line's words as bash quotes them.
     */
    private static final class Reader {

        private final String line;
        private int position;
        private final StringBuilder text = new StringBuilder();
        private boolean expands;

        Reader(String line) {
            this.line = line;
        }

        boolean more() {
            return position < line.length();
        }

        char peek() {
            return line.charAt(position);
        }

        char next() {
            return line.charAt(position++);
        }

        Word word() {
            text.setLength(0);
            expands = false;
            while (more() && !Character.isWhitespace(peek()) && SEPARATORS.indexOf(peek()) < 0) {
                char c = next();
                switch (c) {
                    case '\\' -> text.append(more() ? next() : c);
                    case '\'' -> singleQuoted();
                    case '"' -> doubleQuoted();
                    default -> literal(c);
                }
            }
            return new Word(text.toString(), expands);
        }

        // Everything up to the closing quote, as it is.
        private void singleQuoted() {
            while (more() && peek() != '\'') {
                text.append(next());
            }
            position++;
        }

        // Up to the closing quote, where a backslash escapes only ", \, $ and `, and variables expand.
        private void doubleQuoted() {
            while (more() && peek() != '"') {
                char c = next();
                if (c == '\\' && more() && "\"\\$`".indexOf(peek()) >= 0) {
                    text.append(next());
                } else {
                    literal(c);
                }
            }
            position++;
        }

        private void literal(char c) {
            expands |= c == '$' || c == '`';
            text.append(c);
        }
    }

    private static <T> T json(String value, TypeReference<T> type) {
        try {
            return MAPPER.readValue(value, type);
        } catch (IOException e) {
            throw new IllegalArgumentException("Could not read " + value);
        }
    }
}
