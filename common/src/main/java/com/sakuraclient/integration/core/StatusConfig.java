package com.sakuraclient.integration.core;

import com.sakuraclient.integration.api.DiscordStatus;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A configuration's {@code discord-status}: three texts an owner wrote, with placeholders in them. Filled in for each
 * player every few seconds. A text whose placeholder nothing answered is left out whole, so nobody's status ever says
 * {@code %bedwars_arena%}.
 */
public final class StatusConfig {

    public static final StatusConfig NONE = new StatusConfig("", "", "");

    /** Placeholders nothing answered, for {@code /sakura status}. */
    private static final Set<String> UNANSWERED = ConcurrentHashMap.newKeySet();
    private static final int MAX_UNANSWERED = 32;

    private static final Pattern PLACEHOLDER = Pattern.compile("%[A-Za-z][A-Za-z0-9_:.,-]*%");
    /** The colours an owner writes in a config: {@code &a}, {@code &#ff99cc}. (A § is taken out with everything else.) */
    private static final Pattern COLOURS = Pattern.compile("(?<![\\p{L}\\p{N}])(?:&(?:#[0-9A-Fa-f]{6}|[0-9A-Fa-fK-Ok-oRrXx]))+(?=\\S)");

    public final String game;
    public final String map;
    public final String state;

    private StatusConfig(String game, String map, String state) {
        this.game = game;
        this.map = map;
        this.state = state;
    }

    /** From a config's section: {@code read} gives the text under a key, or null. */
    public static StatusConfig of(Function<String, String> read) {
        StatusConfig c = new StatusConfig(text(read.apply("game")), text(read.apply("map")), text(read.apply("state")));
        return c.isEmpty() ? NONE : c;
    }

    private static String text(String s) {
        return s == null ? "" : COLOURS.matcher(s.trim()).replaceAll("");
    }

    public boolean isEmpty() {
        return game.isEmpty() && map.isEmpty() && state.isEmpty();
    }

    /** These texts for one player, their placeholders answered by {@code fill}. */
    public DiscordStatus status(UnaryOperator<String> fill) {
        if (isEmpty()) return DiscordStatus.empty();
        return DiscordStatus.builder().game(fill(game, fill)).map(fill(map, fill)).state(fill(state, fill)).build();
    }

    private static String fill(String text, UnaryOperator<String> fill) {
        if (text.indexOf('%') < 0) return text;
        String filled = fill.apply(text);
        if (filled == null) return "";
        Matcher left = PLACEHOLDER.matcher(filled);
        if (!left.find()) return text(filled);
        if (UNANSWERED.size() < MAX_UNANSWERED) UNANSWERED.add(left.group());
        return "";
    }

    /** Placeholders nothing has answered since the configuration was read. */
    public static List<String> unanswered() {
        List<String> all = new ArrayList<>(UNANSWERED);
        Collections.sort(all);
        return all;
    }

    /** The configuration was read again: what nothing answered before may be gone. */
    public static void forgetUnanswered() {
        UNANSWERED.clear();
    }

    /** As {@code /sakura status} says it: {@code Bed Wars · %bedwars_arena%}. */
    @Override
    public String toString() {
        return line(game, map, state);
    }

    /** The parts that are there, with a dot between them; {@code nothing} when none is. */
    public static String line(String... parts) {
        StringBuilder b = new StringBuilder();
        for (String p : parts) {
            if (p.isEmpty()) continue;
            if (b.length() > 0) b.append(" · ");
            b.append(p);
        }
        return b.length() == 0 ? "nothing" : b.toString();
    }
}
