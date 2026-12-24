package com.sakuraclient.integration.wire;

import java.lang.Character.UnicodeScript;
import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * One line of what a server adds to a player's Discord status ({@link Wire.Status}), as it may be shown: short, plain
 * text and nothing else.
 *
 * <p>Colour codes, control, invisible and direction characters, emoji and logo glyphs are taken out; decorated letters
 * (small caps, full width, script) are read as the plain ones they stand for. What's left is judged: a line with a
 * link, an address or an invite in it, or with letters of one alphabet dressed as another's, is left out whole.
 *
 * <p>The plugin runs it so an owner hears why something isn't shown, and the Sakura client runs it again on whatever
 * arrives, so nothing depends on the server having done so; the client leaves out some more (bad words). Reading a line
 * twice gives the same line.
 *
 * <p>Plain Java 8 with no dependencies. The Sakura client keeps a copy of this file, the same byte for byte apart from
 * the package line.
 */
public final class StatusText {

    /** The most characters a line keeps; a longer one is cut at a word. */
    public static final int MAX = 32;
    /** The most characters read at all. */
    private static final int MAX_READ = 256;

    /** Why a line is left out. */
    public enum Why {
        /** There was nothing in it to show. */
        EMPTY,
        /** A link, an address, an invite or another app's name. */
        LINK,
        /** Letters of one alphabet dressed as another's. */
        LETTERS
    }

    /** What to show, or null and why not. */
    public final String text;
    public final Why why;

    private StatusText(String text, Why why) {
        this.text = text;
        this.why = why;
    }

    /** The line as it may be shown, or null. */
    public static String clean(String raw) {
        return read(raw).text;
    }

    public static StatusText read(String raw) {
        String plain = plain(raw);
        int letters = 0;
        for (int i = 0; i < plain.length(); i++) if (Character.isLetterOrDigit(plain.charAt(i)) || Character.isSurrogate(plain.charAt(i))) letters++;
        if (letters == 0 || plain.codePointCount(0, plain.length()) < 2) return new StatusText(null, Why.EMPTY);
        if (mixed(plain)) return new StatusText(null, Why.LETTERS);
        if (linked(plain)) return new StatusText(null, Why.LINK);
        return new StatusText(cut(plain, raw), null);
    }

    // ── Plain text ───────────────────────────────────────────────────────

    /** Small capitals and other single letters fonts are faked with, and the plain letters they stand for. */
    private static final String FANCY = "ᴀʙᴄᴅᴇꜰɢʜɪᴊᴋʟᴍɴᴏᴘꞯʀꜱᴛᴜᴠᴡʏᴢɑɡǫ";
    private static final String PLAIN = "abcdefghijklmnopqrstuvwyzagq";
    /** Letters nobody sees. */
    private static final String UNSEEN = "\u115F\u1160\u3164\uFFA0";
    /** Punctuation a line may hold; anything else that isn't a letter or a digit is a space. */
    private static final String MARKS = "'’&-–—:+.,/!?()#%×·،؟؛";
    /** What servers draw between two things; Sakura draws a dot there. */
    private static final String BARS = "|•»›▸►→┃│❘❙┋";

    private static String plain(String raw) {
        if (raw == null) return "";
        String s = raw.length() > MAX_READ ? raw.substring(0, MAX_READ) : raw;
        // Colour codes, before anything else is read: § and the letter after it.
        StringBuilder coded = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '§') i++;
            else coded.append(c);
        }
        // 𝓑𝓮𝓭, Ｂｅｄ and ﬁ are read as Bed and fi.
        s = Normalizer.normalize(coded, Normalizer.Form.NFKC);

        StringBuilder b = new StringBuilder(s.length());
        int marks = 0;
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i);
            i += Character.charCount(cp);
            int fancy = cp < 0x10000 ? FANCY.indexOf(cp) : -1;
            if (fancy >= 0) cp = PLAIN.charAt(fancy);
            int type = Character.getType(cp);
            if (cp < 0x10000 && UNSEEN.indexOf(cp) >= 0) continue;
            if (type == Character.NON_SPACING_MARK || type == Character.COMBINING_SPACING_MARK) {
                // The vowel signs some alphabets are written with, never marks piled on another's letters.
                if (marks < 2 && b.length() > 0 && UnicodeScript.of(cp) != UnicodeScript.INHERITED
                        && UnicodeScript.of(b.codePointBefore(b.length())) == UnicodeScript.of(cp)) {
                    b.appendCodePoint(cp);
                    marks++;
                }
                continue;
            }
            marks = 0;
            if (Character.isLetterOrDigit(cp)) {
                b.appendCodePoint(cp);
            } else if (type == Character.FORMAT) {
                // Direction and zero-width characters go; the one Persian joins a word's parts with stays between two of its letters.
                if (cp == 0x200C && b.length() > 0 && arabic(b.charAt(b.length() - 1)) && i < s.length() && arabic(s.charAt(i))) b.append('\u200C');
            } else if (cp < 0x10000 && MARKS.indexOf(cp) >= 0) {
                // A mark says itself once.
                if (b.length() == 0 || b.charAt(b.length() - 1) != cp) b.append((char) cp);
            } else if (cp < 0x10000 && BARS.indexOf(cp) >= 0) {
                b.append(" · ");
            } else if (b.length() > 0 && b.charAt(b.length() - 1) != ' ') {
                b.append(' ');
            }
        }
        String out = EMPTY_BRACKETS.matcher(b).replaceAll(" ");
        out = SPACES.matcher(out).replaceAll(" ");
        out = DOTS.matcher(out).replaceAll(" · ");
        out = EDGE_START.matcher(out).replaceAll("");
        out = EDGE_END.matcher(out).replaceAll("");
        return out;
    }

    private static final Pattern EMPTY_BRACKETS = Pattern.compile("\\([^\\p{L}\\p{N}(]*\\)");
    private static final Pattern SPACES = Pattern.compile("\\s+");
    private static final Pattern DOTS = Pattern.compile("\\s*·(?:\\s*·)*\\s*");
    private static final Pattern EDGE_START = Pattern.compile("^(?:[^\\p{L}\\p{N}(#+-]|[#+-](?!\\d))+");
    private static final Pattern EDGE_END = Pattern.compile("[^\\p{L}\\p{N}\\p{M})!?؟%+]+$");

    private static boolean arabic(char c) {
        return Character.isLetter(c) && UnicodeScript.of(c) == UnicodeScript.ARABIC;
    }

    /** At most {@link #MAX} characters, cut at a word, with an ellipsis; one that was cut before keeps its own. */
    private static String cut(String plain, String raw) {
        String t = raw.trim();
        boolean before = t.endsWith("…");
        int n = plain.codePointCount(0, plain.length());
        if (n + (before ? 1 : 0) <= MAX) return before ? plain + "…" : plain;
        String head = plain.substring(0, plain.offsetByCodePoints(0, MAX - 1));
        int space = head.lastIndexOf(' ');
        boolean whole = plain.charAt(head.length()) == ' ';
        if (!whole && space >= head.length() / 2) head = head.substring(0, space);
        return EDGE_END.matcher(head).replaceAll("") + "…";
    }

    // ── What isn't shown ─────────────────────────────────────────────────

    /** Scripts that are written side by side in one word, Latin ones included (Tシャツ). */
    private static boolean eastern(UnicodeScript s) {
        return s == UnicodeScript.HAN || s == UnicodeScript.HIRAGANA || s == UnicodeScript.KATAKANA
                || s == UnicodeScript.HANGUL || s == UnicodeScript.BOPOMOFO;
    }

    /** True if one word mixes alphabets (a Cyrillic е in Bеd), or is written in phonetic letters. */
    private static boolean mixed(String s) {
        UnicodeScript word = null;
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i);
            i += Character.charCount(cp);
            if (!Character.isLetter(cp)) {
                if (!Character.isDigit(cp) && cp != '\'' && cp != '’') word = null;
                continue;
            }
            if (cp >= 0x250 && cp <= 0x2AF || cp >= 0x1D00 && cp <= 0x1DBF) return true;
            UnicodeScript script = UnicodeScript.of(cp);
            if (script == UnicodeScript.COMMON || script == UnicodeScript.INHERITED || eastern(script)) continue;
            if (word != null && word != script) return true;
            word = script;
        }
        return false;
    }

    /** Cyrillic and Greek letters that read as Latin ones. */
    private static final String ALIKE = "авеёзікмнорстухцѕјԁԛԝһӏԍαβεικνορτυχωϲ";
    private static final String LATIN = "abeezikmhopctyxusjdqwhlgabeikvoptuxwc";

    /**
     * The line as someone skimming it reads it: small letters, look-alikes of Latin letters as those letters, every
     * script's digits as 0 to 9. For judging only, never shown.
     */
    public static String skeleton(String s) {
        String low = s.toLowerCase(Locale.ROOT);
        StringBuilder b = new StringBuilder(low.length());
        for (int i = 0; i < low.length(); i++) {
            char c = low.charAt(i);
            int at = ALIKE.indexOf(c);
            if (at >= 0) b.append(LATIN.charAt(at));
            else if (Character.isDigit(c)) b.append((char) ('0' + Character.digit(c, 10)));
            else b.append(c);
        }
        return b.toString();
    }

    /** {@code play.example.net}, {@code t.me/petals}: a dot with a name on both sides. {@code v1.8.9} and {@code No.1} aren't. */
    private static final Pattern NAME_DOT_NAME = Pattern.compile("[\\p{L}\\p{N}]\\.\\p{L}[\\p{L}\\p{N}]+");
    /** The same with room round the dot, or the dot in words. */
    private static final Pattern SPACED = Pattern.compile("[\\p{L}\\p{N}]\\s*[.,]\\s*\\(?(?:com|net|org|gg|io|ir|xyz|club|tk|ly)\\b");
    private static final Pattern IN_WORDS = Pattern.compile("[\\p{L}\\p{N}][\\s(–—·-]*\\bd[o0]t\\b[\\s)–—·-]*(?:com|net|org|gg|io|ir|xyz|club|tk|ly|me|to|co|fun|pro|us|eu)\\b");
    private static final Pattern NUMBERS = Pattern.compile("\\d{1,3}(?:\\s*\\.\\s*\\d{1,3}){3}");
    private static final Pattern WEB = Pattern.compile("\\b(?:https?|www|gg\\s*/)");
    private static final Pattern NOT_WORDS = Pattern.compile("[^\\p{L}\\p{N}]+");
    private static final String[] ELSEWHERE = {
            "discord", "dscgg", "telegram", "whatsapp", "instagram", "tiktok", "youtube", "twitch", "rubika"};

    private static boolean linked(String s) {
        String k = skeleton(s);
        if (NAME_DOT_NAME.matcher(k).find() || SPACED.matcher(k).find() || IN_WORDS.matcher(k).find()
                || NUMBERS.matcher(k).find() || WEB.matcher(k).find()) return true;
        String squashed = NOT_WORDS.matcher(k).replaceAll("");
        // d1sc0rd too: digits that stand for letters, read as them.
        String worded = squashed.replace('0', 'o').replace('1', 'i').replace('3', 'e').replace('4', 'a').replace('5', 's').replace('7', 't');
        for (String app : ELSEWHERE) if (squashed.contains(app) || worded.contains(app)) return true;
        return false;
    }
}
