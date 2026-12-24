package com.sakuraclient.integration.core;

import com.sakuraclient.integration.api.DiscordStatus;
import com.sakuraclient.integration.api.SakuraPlayer;
import com.sakuraclient.integration.wire.StatusText;
import com.sakuraclient.integration.wire.Wire;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlayersTest {

    private static final UUID ARI = UUID.randomUUID();

    private final Set<String> configured = new TreeSet<>();
    private final List<Wire.DisableMods> sent = new ArrayList<>();
    private DiscordStatus configuredStatus = DiscordStatus.empty();
    private int statusReads;
    private final List<Wire.Status> statuses = new ArrayList<>();
    private final Players players = new Players(new Players.Platform() {
        @Override public Set<String> configuredMods(UUID player) { return configured; }

        @Override public DiscordStatus configuredStatus(UUID player) {
            statusReads++;
            return configuredStatus;
        }

        @Override public void send(UUID player, byte[] message) {
            try {
                Wire.Message m = Wire.decode(message);
                if (m instanceof Wire.Status) statuses.add((Wire.Status) m);
                else sent.add((Wire.DisableMods) m);
            } catch (Wire.WireException e) {
                throw new AssertionError(e);
            }
        }
    }, Wire.SCOPE_SERVER, "paper", "test");

    private static Wire.ClientHello hello() {
        return new Wire.ClientHello(1, Wire.SCOPE_SERVER, "2026.1102", Arrays.asList("freelook", "minimap", "fps"));
    }

    @Test
    void answerMakesASakuraPlayerAndSendsTheSet() {
        configured.add("freelook");
        assertFalse(players.isSakura(ARI));
        SakuraPlayer p = players.answered(ARI, hello());
        assertNotNull(p);
        assertTrue(players.isSakura(ARI));
        assertEquals(1, sent.size());
        assertEquals(Collections.singletonList("freelook"), sent.get(0).ids);
        assertEquals(Wire.SCOPE_SERVER, sent.get(0).scope);
    }

    @Test
    void aSecondAnswerIsNotASecondJoin() {
        assertNotNull(players.answered(ARI, hello()));
        assertNull(players.answered(ARI, hello()));
        assertEquals(1, players.players().size());
    }

    @Test
    void theSameSetIsNeverSentTwice() {
        players.answered(ARI, hello());
        players.refresh(ARI);
        players.refreshAll();
        assertEquals(1, sent.size());
        configured.add("minimap");
        players.refreshAll();
        assertEquals(2, sent.size());
        assertEquals(Collections.singletonList("minimap"), sent.get(1).ids);
    }

    @Test
    void ownSetAddsToTheConfiguration() {
        configured.add("freelook");
        SakuraPlayer p = players.answered(ARI, hello());
        p.disableMods(Arrays.asList("Minimap", "streamer-mode", "not valid"));
        assertEquals(new TreeSet<>(Arrays.asList("freelook", "minimap")), p.disabledMods());
        p.enableMods(Collections.singletonList("freelook"));
        assertTrue(p.disabledMods().contains("freelook"), "the configuration's stays off");
        p.clearMods();
        assertEquals(Collections.singleton("freelook"), p.disabledMods());
        assertEquals(Arrays.asList("freelook", "minimap"), sent.get(1).ids);
        assertEquals(Collections.singletonList("freelook"), sent.get(2).ids);
    }

    @Test
    void neverListIsDropped() {
        configured.addAll(Arrays.asList("wellbeing", "subtitles", "streamer-mode", "fps"));
        players.answered(ARI, hello());
        assertEquals(Collections.singletonList("fps"), sent.get(0).ids);
    }

    @Test
    void unknownIdsAreTypos() {
        players.answered(ARI, hello());
        assertEquals(Collections.singleton("freelok"), players.unknown(Arrays.asList("freelook", "freelok")));
    }

    @Test
    void leavingForgets() {
        players.answered(ARI, hello());
        players.left(ARI);
        assertFalse(players.isSakura(ARI));
        players.refresh(ARI);
        assertEquals(1, sent.size());
    }

    // ── The Discord status ───────────────────────────────────────────────

    private static final long T = 1_800_000_000_000L;

    private static Wire.ClientHello takesStatus() {
        return new Wire.ClientHello(1, Wire.SCOPE_SERVER, "2026.1224", Arrays.asList("fps"), Arrays.asList(Wire.FEATURE_RECORDINGS, Wire.FEATURE_STATUS));
    }

    private static DiscordStatus status(String game, String map, String state) {
        return DiscordStatus.builder().game(game).map(map).state(state).build();
    }

    /** Ticks once a second from {@code from}, {@code seconds} times. */
    private void ticks(long from, int seconds) {
        for (int i = 0; i < seconds; i++) players.tick(from + i * 1000L);
    }

    private static String said(Wire.Status s) {
        return s.game + "/" + s.map + "/" + s.state;
    }

    @Test
    void aGameFromBeforeStatusesIsSentNone() {
        configuredStatus = status("Bed Wars", "", "");
        players.answered(ARI, hello()).setDiscordStatus(status("", "Lighthouse", ""));
        ticks(T, 100);
        assertTrue(statuses.isEmpty());
        assertTrue(players.player(ARI).get().discordStatus().isEmpty());
        assertFalse(players.takesStatus(ARI));
    }

    @Test
    void nothingToAddSendsNothing() {
        players.answered(ARI, takesStatus());
        ticks(T, 200);
        assertTrue(statuses.isEmpty());
    }

    @Test
    void anotherPluginsPartsGoOverTheConfigurations() {
        configuredStatus = status("Bed Wars", "Lobby", "");
        SakuraPlayer p = players.answered(ARI, takesStatus());
        ticks(T, 1);
        assertEquals("Bed Wars/Lobby/", said(statuses.get(0)));
        p.setDiscordStatus(status("", "§aLighthouse", "Final 4"));
        ticks(T + 5000, 1);
        assertEquals("Bed Wars/Lighthouse/Final 4", said(statuses.get(1)));
        assertEquals(status("Bed Wars", "Lighthouse", "Final 4"), p.discordStatus());
        p.clearDiscordStatus();
        ticks(T + 10_000, 1);
        assertEquals("Bed Wars/Lobby/", said(statuses.get(2)));
    }

    @Test
    void aStatusThatChangesEveryTickIsSentEveryTwoSecondsAndEndsOnTheLast() {
        SakuraPlayer p = players.answered(ARI, takesStatus());
        for (int i = 0; i < 30; i++) {
            p.setDiscordStatus(status("Bed Wars", "", "Kills " + i));
            players.tick(T + i * 1000L);
        }
        assertEquals(15, statuses.size());
        ticks(T + 30_000, 5);
        assertEquals("Bed Wars//Kills 29", said(statuses.get(statuses.size() - 1)));
        assertEquals(16, statuses.size());
    }

    @Test
    void anUnchangedStatusIsSaidAgainEachMinuteAndReadEveryFiveSeconds() {
        configuredStatus = status("Survival", "", "");
        players.answered(ARI, takesStatus());
        ticks(T, 181);
        assertEquals(4, statuses.size());
        assertEquals(37, statusReads);
    }

    @Test
    void clearingIsSentOnce() {
        SakuraPlayer p = players.answered(ARI, takesStatus());
        p.setDiscordStatus(status("Bed Wars", "", ""));
        ticks(T, 3);
        p.clearDiscordStatus();
        ticks(T + 3000, 200);
        assertEquals(2, statuses.size());
        assertTrue(statuses.get(1).isEmpty());
    }

    @Test
    void theClockIsHowLongItHasRun() {
        SakuraPlayer p = players.answered(ARI, takesStatus());
        p.setDiscordStatus(DiscordStatus.builder().game("Bed Wars").startedAt(T - 90_000).build());
        ticks(T, 1);
        assertEquals(90_000, statuses.get(0).runningMs);
        // Said again a minute later, a minute more has run.
        ticks(T + 60_000, 1);
        assertEquals(150_000, statuses.get(1).runningMs);
        // A match that starts in ten seconds has no clock until it does.
        p.setDiscordStatus(DiscordStatus.builder().game("Bed Wars").startedAt(T + 130_000).build());
        ticks(T + 120_000, 9);
        assertEquals(Wire.Status.NO_CLOCK, statuses.get(statuses.size() - 1).runningMs);
        ticks(T + 129_000, 8);
        assertTrue(statuses.get(statuses.size() - 1).runningMs >= 0 && statuses.get(statuses.size() - 1).runningMs <= 5000);
    }

    @Test
    void whatCantBeShownIsLeftOutAndSaidWhy() {
        SakuraPlayer p = players.answered(ARI, takesStatus());
        p.setDiscordStatus(status("play.example.net", "Lighthouse", "★"));
        ticks(T, 1);
        assertEquals("/Lighthouse/", said(statuses.get(0)));
        assertEquals("{game=LINK, state=EMPTY}", players.leftOut(ARI).toString());
        List<String> lines = StatusReport.lines(players, ARI, "Ari");
        assertEquals("Added to Ari's Discord status: Lighthouse", lines.get(0));
        assertEquals("Left out: game (a link, an address or an invite)", lines.get(1));
    }

    @Test
    void anotherServerBehindTheProxyIsToldAgain() {
        configuredStatus = status("Bed Wars", "", "");
        players.answered(ARI, takesStatus());
        ticks(T, 10);
        assertEquals(1, statuses.size());
        players.statusForgotten(ARI);
        ticks(T + 10_000, 1);
        assertEquals(2, statuses.size());
    }

    @Test
    void stoppingTakesItBack() {
        configuredStatus = status("Bed Wars", "", "");
        players.answered(ARI, takesStatus());
        ticks(T, 1);
        players.withdrawStatuses();
        assertTrue(statuses.get(1).isEmpty());
        players.withdrawStatuses();
        assertEquals(2, statuses.size());
    }

    @Test
    void aConfigurationsPlaceholders() {
        StatusConfig c = StatusConfig.of(key -> "game".equals(key) ? "&#ff99cc&lBed Wars" : "map".equals(key) ? "%bedwars_arena%" : "R&B 50%");
        assertEquals(status("Bed Wars", "Lighthouse", "R&B 50%"), c.status(t -> t.replace("%bedwars_arena%", "Lighthouse")));
        // Nothing answers: the line is left out, and the command can say which.
        StatusConfig.forgetUnanswered();
        assertEquals(status("Bed Wars", "", "R&B 50%"), c.status(t -> t));
        assertEquals(Collections.singletonList("%bedwars_arena%"), StatusConfig.unanswered());
        assertEquals("Bed Wars · %bedwars_arena% · R&B 50%", c.toString());
        assertEquals("Q&Answers", StatusConfig.of(key -> "Q&Answers").game);
        assertEquals("Bed Wars", StatusConfig.of(key -> "&c&lBed Wars").game);
        assertTrue(StatusConfig.of(key -> null).isEmpty());
        assertEquals(StatusText.Why.EMPTY, StatusText.read("").why);
    }
}
