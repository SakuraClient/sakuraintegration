package com.sakuraclient.integration.core;

import com.sakuraclient.integration.api.DiscordStatus;
import com.sakuraclient.integration.api.SakuraIntegration;
import com.sakuraclient.integration.api.SakuraPlayer;
import com.sakuraclient.integration.wire.StatusText;
import com.sakuraclient.integration.wire.Wire;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The Sakura players one platform knows, and the mods it holds off for each:
 * the plugin's API, shared by Paper and Velocity.
 *
 * <p>The platform says what its configuration turns off for a player and
 * carries the bytes; this decides who is a Sakura player (their
 * {@link Wire.ClientHello} of our scope came in) and sends each one their
 * set whenever it changes, never the same set twice.
 *
 * <p>It also sends what this server adds to each one's Discord status ({@link Wire.Status}): the platform's
 * configuration under what another plugin set for them, read every few seconds ({@link #tick}) and sent when it
 * changed, at most every {@link #STATUS_GAP_MS}, and again every {@link #STATUS_AGAIN_MS} so the game knows the
 * server still means it.
 */
public final class Players implements SakuraIntegration {

    /** What a platform does for {@link Players}. */
    public interface Platform {
        /** The mods the configuration turns off for this player right now. */
        Set<String> configuredMods(UUID player);

        /** What the configuration adds to this player's Discord status right now; never null. */
        DiscordStatus configuredStatus(UUID player);

        /** Sends one message to the player on {@link Wire#CHANNEL}, if they're still online. */
        void send(UUID player, byte[] message);
    }

    /** How often a player's status is read again (placeholders have no event of their own). */
    static final long STATUS_READ_MS = 5_000;
    /** The least time between two statuses sent to one player. */
    static final long STATUS_GAP_MS = 2_000;
    /** How often a status that hasn't changed is said again; the game forgets one it hasn't heard for two and a half of these. */
    static final long STATUS_AGAIN_MS = 60_000;

    private final Platform platform;
    private final int scope;
    private final String platformName;
    private final String version;
    private final Map<UUID, Member> members = new ConcurrentHashMap<>();
    /** Every mod id the clients that answered say they know (for warnings about typos). */
    private final Set<String> knownMods = ConcurrentHashMap.newKeySet();

    public Players(Platform platform, int scope, String platformName, String version) {
        this.platform = platform;
        this.scope = scope;
        this.platformName = platformName;
        this.version = version;
    }

    /** The hello this platform sends a player who registered the channel. */
    public byte[] hello() {
        return Wire.encode(new Wire.Hello(Wire.PROTOCOL, scope, platformName, version));
    }

    /**
     * A client answered our hello. Returns the player when this is the first
     * answer on this connection (fire the join event), null otherwise.
     */
    public SakuraPlayer answered(UUID player, Wire.ClientHello hello) {
        knownMods.addAll(Mods.clean(hello.mods));
        Member fresh = new Member(player, hello.client, Mods.clean(hello.mods), hello.features.contains(Wire.FEATURE_STATUS));
        Member old = members.putIfAbsent(player, fresh);
        if (old != null) {
            // A second answer on one connection (a client that saw the hello twice): keep the player's own set.
            old.clientVersion = hello.client;
            old.availableMods = fresh.availableMods;
            synchronized (old) {
                old.sent = null;
                old.takesStatus = fresh.takesStatus;
                old.statusSent = DiscordStatus.empty();
                old.statusReadAt = 0;
            }
            refresh(player);
            return null;
        }
        refresh(player);
        return fresh;
    }

    public void left(UUID player) {
        members.remove(player);
    }

    /** Sends this player their set, if it changed since the last one sent. */
    public void refresh(UUID player) {
        Member m = members.get(player);
        if (m == null) return;
        Set<String> now = m.disabledMods();
        synchronized (m) {
            if (now.equals(m.sent)) return;
            m.sent = now;
        }
        platform.send(player, Wire.encode(new Wire.DisableMods(scope, now)));
    }

    public void refreshAll() {
        for (UUID player : members.keySet()) refresh(player);
    }

    // ── The Discord status ───────────────────────────────────────────────

    /** Sends every player whose status changed (or is due to be said again) theirs. Once a second, on the platform's thread. */
    public void tick(long now) {
        for (Member m : members.values()) {
            if (!m.takesStatus) continue;
            byte[] message = m.statusDue(now);
            if (message != null) platform.send(m.id, message);
        }
    }

    /** Reads everyone's status again at the next tick (the configuration changed). */
    public void statusChanged() {
        for (Member m : members.values()) m.readStatusSoon();
    }

    /** This player's again (they changed world). */
    public void statusChanged(UUID player) {
        Member m = members.get(player);
        if (m != null) m.readStatusSoon();
    }

    /** The player reached another server behind this proxy, where their game starts from nothing: say it again. */
    public void statusForgotten(UUID player) {
        Member m = members.get(player);
        if (m == null) return;
        synchronized (m) {
            m.statusSent = DiscordStatus.empty();
            m.statusReadAt = 0;
        }
    }

    /** Takes every status back: the plugin is stopping. */
    public void withdrawStatuses() {
        for (Member m : members.values()) {
            boolean had;
            synchronized (m) {
                had = !m.statusSent.isEmpty();
                m.statusSent = DiscordStatus.empty();
            }
            if (had) platform.send(m.id, Wire.encode(new Wire.Status(scope, "", "", "", Wire.Status.NO_CLOCK)));
        }
    }

    /** The parts of this player's status that are set but can't be shown, each with why ({@code map} → LINK). */
    public Map<String, StatusText.Why> leftOut(UUID player) {
        Map<String, StatusText.Why> out = new LinkedHashMap<>();
        Member m = members.get(player);
        if (m == null) return out;
        DiscordStatus s = m.wantedStatus();
        String[] names = {"game", "map", "state"};
        String[] texts = {s.game(), s.map(), s.state()};
        for (int i = 0; i < names.length; i++) {
            StatusText.Why why = texts[i].trim().isEmpty() ? null : StatusText.read(texts[i]).why;
            if (why != null) out.put(names[i], why);
        }
        return out;
    }

    /** True if this player's Sakura can take a status. */
    public boolean takesStatus(UUID player) {
        Member m = members.get(player);
        return m != null && m.takesStatus;
    }

    /** The parts that can be shown, as they're sent. */
    static DiscordStatus sendable(DiscordStatus s, long now) {
        // A match that hasn't started has no clock yet: it's read again, and starts counting when it does.
        return DiscordStatus.builder().game(StatusText.clean(s.game())).map(StatusText.clean(s.map()))
                .state(StatusText.clean(s.state())).startedAt(s.startedAt() > now ? 0 : s.startedAt()).build();
    }

    /** Configured ids that no client has said it knows: probably typos. */
    public Set<String> unknown(Collection<String> configured) {
        Set<String> out = new TreeSet<>();
        if (knownMods.isEmpty()) return out;
        for (String id : Mods.clean(configured)) {
            if (!knownMods.contains(id)) out.add(id);
        }
        return out;
    }

    // ── SakuraIntegration ────────────────────────────────────────────────

    @Override
    public boolean isSakura(UUID player) {
        return player != null && members.containsKey(player);
    }

    @Override
    public Optional<SakuraPlayer> player(UUID player) {
        return player == null ? Optional.empty() : Optional.ofNullable(members.get(player));
    }

    @Override
    public Collection<SakuraPlayer> players() {
        return Collections.unmodifiableList(new ArrayList<SakuraPlayer>(members.values()));
    }

    private final class Member implements SakuraPlayer {
        private final UUID id;
        private volatile String clientVersion;
        private volatile Set<String> availableMods;
        /** Mods another plugin turned off for just this player. */
        private final Set<String> own = new TreeSet<>();
        /** The set last sent (guarded by this). */
        private Set<String> sent;

        private volatile boolean takesStatus;
        /** What another plugin adds to this player's status (this and the four below guarded by this). */
        private DiscordStatus ownStatus = DiscordStatus.empty();
        /** The status as last read, and when (0: read it at the next tick). */
        private DiscordStatus status = DiscordStatus.empty();
        private long statusReadAt;
        /** The status last sent, and when. */
        private DiscordStatus statusSent = DiscordStatus.empty();
        private long statusSentAt;

        Member(UUID id, String clientVersion, Set<String> availableMods, boolean takesStatus) {
            this.takesStatus = takesStatus;
            this.id = id;
            this.clientVersion = clientVersion;
            this.availableMods = Collections.unmodifiableSet(availableMods);
        }

        @Override public UUID uniqueId() { return id; }

        @Override public String clientVersion() { return clientVersion; }

        @Override public Set<String> availableMods() { return availableMods; }

        @Override
        public Set<String> disabledMods() {
            Set<String> all = new TreeSet<>(Mods.clean(platform.configuredMods(id)));
            synchronized (this) {
                all.addAll(own);
            }
            return Collections.unmodifiableSet(all);
        }

        @Override
        public void disableMods(Collection<String> ids) {
            synchronized (this) {
                own.addAll(Mods.clean(ids));
            }
            refresh(id);
        }

        @Override
        public void enableMods(Collection<String> ids) {
            synchronized (this) {
                own.removeAll(Mods.clean(ids));
            }
            refresh(id);
        }

        @Override
        public void clearMods() {
            synchronized (this) {
                own.clear();
            }
            refresh(id);
        }

        // ── The Discord status ───────────────────────────────────────────

        /** Ours over the configuration's, part by part, as they were written. */
        DiscordStatus wantedStatus() {
            DiscordStatus config = platform.configuredStatus(id);
            DiscordStatus own;
            synchronized (this) {
                own = ownStatus;
            }
            return DiscordStatus.builder()
                    .game(own.game().isEmpty() ? config.game() : own.game())
                    .map(own.map().isEmpty() ? config.map() : own.map())
                    .state(own.state().isEmpty() ? config.state() : own.state())
                    .startedAt(own.startedAt() == 0 ? config.startedAt() : own.startedAt())
                    .build();
        }

        void readStatusSoon() {
            synchronized (this) {
                statusReadAt = 0;
            }
        }

        /** The message to send now, or null. */
        byte[] statusDue(long now) {
            boolean read;
            synchronized (this) {
                read = statusReadAt == 0 || now - statusReadAt >= STATUS_READ_MS || now < statusReadAt;
                if (read) statusReadAt = now;
            }
            // Outside the lock: a placeholder is another plugin's code.
            DiscordStatus fresh = read ? sendable(wantedStatus(), now) : null;
            synchronized (this) {
                if (fresh != null) status = fresh;
                long since = now < statusSentAt ? Long.MAX_VALUE : now - statusSentAt;
                boolean changed = !status.equals(statusSent) && since >= STATUS_GAP_MS;
                boolean again = !status.isEmpty() && since >= STATUS_AGAIN_MS;
                if (!changed && !again) return null;
                statusSent = status;
                statusSentAt = now;
                long running = status.startedAt() == 0 ? Wire.Status.NO_CLOCK : Math.max(0, now - status.startedAt());
                return Wire.encode(new Wire.Status(scope, status.game(), status.map(), status.state(), running));
            }
        }

        @Override
        public void setDiscordStatus(DiscordStatus status) {
            synchronized (this) {
                ownStatus = status == null ? DiscordStatus.empty() : status;
                statusReadAt = 0;
            }
        }

        @Override
        public void clearDiscordStatus() {
            setDiscordStatus(DiscordStatus.empty());
        }

        @Override
        public DiscordStatus discordStatus() {
            return takesStatus ? sendable(wantedStatus(), System.currentTimeMillis()) : DiscordStatus.empty();
        }
    }
}
