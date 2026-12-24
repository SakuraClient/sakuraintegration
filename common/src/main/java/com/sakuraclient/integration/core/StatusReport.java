package com.sakuraclient.integration.core;

import com.sakuraclient.integration.api.DiscordStatus;
import com.sakuraclient.integration.wire.StatusText;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** What the command says about one player's Discord status: what's sent for them, and what's left out and why. */
public final class StatusReport {

    private StatusReport() {}

    public static List<String> lines(Players players, UUID player, String name) {
        List<String> out = new ArrayList<>();
        if (!players.isSakura(player)) {
            out.add(name + " isn't playing on Sakura.");
            return out;
        }
        if (!players.takesStatus(player)) {
            out.add(name + "'s Sakura is too old for a Discord status from a server.");
            return out;
        }
        players.player(player).ifPresent(p -> {
            DiscordStatus s = p.discordStatus();
            out.add("Added to " + name + "'s Discord status: " + StatusConfig.line(s.game(), s.map(), s.state())
                    + (s.startedAt() > 0 ? ", with the match's clock" : ""));
        });
        for (Map.Entry<String, StatusText.Why> e : players.leftOut(player).entrySet()) {
            out.add("Left out: " + e.getKey() + " (" + why(e.getValue()) + ")");
        }
        out.add("Whether it shows is theirs to choose, and Sakura doesn't tell you.");
        return out;
    }

    private static String why(StatusText.Why why) {
        switch (why) {
            case LINK:
                return "a link, an address or an invite";
            case LETTERS:
                return "letters of two alphabets in one word";
            default:
                return "nothing in it to show";
        }
    }
}
