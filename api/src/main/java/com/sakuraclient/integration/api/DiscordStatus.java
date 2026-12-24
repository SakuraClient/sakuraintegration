package com.sakuraclient.integration.api;

/**
 * What your server adds to a Sakura player's Discord status, beside what Sakura already says there:
 *
 * <pre>
 *   Bed Wars · play.example.com     game, then your server's address (always Sakura's own word)
 *   Lighthouse · Final 4            map, state
 *   12:04 elapsed                   startedAt
 * </pre>
 *
 * <pre>{@code
 * player.setDiscordStatus(DiscordStatus.builder()
 *         .game("Bed Wars").map("Lighthouse").state("Final 4").startedAt(matchStart).build());
 * }</pre>
 *
 * <p>Every part is optional. Each text is one short plain line, at most 32 characters: colour codes and symbols are
 * taken out, and a line with a link, an address, an invite or a bad word is left out. There is no picture, button or
 * link to set. Friends in Sakura see the game too.
 *
 * <p>Whether it shows is the player's choice (their Discord settings, streamer mode, a hidden server), and nothing
 * tells you which they made.
 */
public final class DiscordStatus {

    private static final DiscordStatus EMPTY = new Builder().build();

    private final String game;
    private final String map;
    private final String state;
    private final long startedAt;

    private DiscordStatus(Builder b) {
        this.game = b.game;
        this.map = b.map;
        this.state = b.state;
        this.startedAt = b.startedAt;
    }

    /** Nothing at all. */
    public static DiscordStatus empty() {
        return EMPTY;
    }

    public static Builder builder() {
        return new Builder();
    }

    /** What's being played ({@code Bed Wars}), or an empty string. */
    public String game() {
        return game;
    }

    /** Where ({@code Lighthouse}), or an empty string. */
    public String map() {
        return map;
    }

    /** How it stands ({@code Final 4}, {@code 3-1}, {@code In the lobby}), or an empty string. */
    public String state() {
        return state;
    }

    /** When the match started, in epoch milliseconds on this server's clock; 0 when it isn't said. */
    public long startedAt() {
        return startedAt;
    }

    public boolean isEmpty() {
        return game.isEmpty() && map.isEmpty() && state.isEmpty() && startedAt == 0;
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof DiscordStatus)) return false;
        DiscordStatus s = (DiscordStatus) o;
        return game.equals(s.game) && map.equals(s.map) && state.equals(s.state) && startedAt == s.startedAt;
    }

    @Override
    public int hashCode() {
        return ((game.hashCode() * 31 + map.hashCode()) * 31 + state.hashCode()) * 31 + Long.hashCode(startedAt);
    }

    @Override
    public String toString() {
        return "DiscordStatus{game='" + game + "', map='" + map + "', state='" + state + "', startedAt=" + startedAt + "}";
    }

    public static final class Builder {
        private String game = "";
        private String map = "";
        private String state = "";
        private long startedAt;

        private Builder() {}

        public Builder game(String game) {
            this.game = game == null ? "" : game;
            return this;
        }

        public Builder map(String map) {
            this.map = map == null ? "" : map;
            return this;
        }

        public Builder state(String state) {
            this.state = state == null ? "" : state;
            return this;
        }

        /**
         * When the match started ({@code System.currentTimeMillis()} then): the status counts up from it. Without one
         * it counts from when the player got to this game. One in the future, or over a day old, isn't shown.
         */
        public Builder startedAt(long epochMillis) {
            this.startedAt = Math.max(0, epochMillis);
            return this;
        }

        public DiscordStatus build() {
            return new DiscordStatus(this);
        }
    }
}
