package com.sakuraclient.integration.wire;

import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StatusTextTest {

    private static void shows(String raw, String want) {
        StatusText t = StatusText.read(raw);
        assertEquals(want, t.text, "\"" + raw + "\" (" + t.why + ")");
    }

    private static void leavesOut(String raw, StatusText.Why why) {
        StatusText t = StatusText.read(raw);
        assertNull(t.text, "\"" + raw + "\" shows " + t.text);
        assertEquals(why, t.why, "\"" + raw + "\"");
    }

    @Test
    void whatServersSendIsShown() {
        for (String s : new String[] {
                "Bed Wars", "Lighthouse", "Final 4", "3–1", "3 - 1", "12/16", "Round 3 of 5", "Red 2, Blue 1", "In the lobby",
                "Lv. 30", "No.1", "50%", "#3", "+12", "-3", "(Solo)", "Bed & Breakfast", "R&B", "O’Neill’s Farm", "v1.21.11", "1.8.9",
                "2v2v2", "TNT Run", "Final 4 · 12 kills", "Score: 12345", "Polka Dot Park", "Waiting for players", "Go!",
                "بدوارز", "جزیره‌ی مرجانی", "Выживание", "Επιβίωση", "生存", "スカイウォーズ", "PvPサーバー", "침대 전쟁", "ไทย", "हिन्दी", "Schloß", "İstanbul", "Çeşme"}) {
            shows(s, s);
        }
    }

    @Test
    void decorationIsTakenOff() {
        shows("§a§lBED WARS", "BED WARS");
        shows("§x§f§f§0§0§0§0Lighthouse§r", "Lighthouse");
        shows("ʙᴇᴅ ᴡᴀʀꜱ", "bed wars");
        shows("𝓑𝓮𝓭 𝓦𝓪𝓻𝓼", "Bed Wars");
        shows("Ｂｅｄ　Ｗａｒｓ", "Bed Wars");
        shows("★ Lighthouse ★", "Lighthouse");
        shows("\uE001\uE002 Lighthouse", "Lighthouse");
        shows("🔥 Final 4 🔥", "Final 4");
        shows("Solo | Lighthouse", "Solo · Lighthouse");
        shows("» Solo «", "Solo");
        shows("  Final \n\t 4  ", "Final 4");
        shows("Final 4!!!!!", "Final 4!");
        shows("----- Map -----", "Map");
        shows("Z̶̢̛a̴l̷g̸o̵", "Zalgo");
        shows("[Solo]", "Solo");
        shows("Lighthouse ()", "Lighthouse");
        shows("♫ Midnight City", "Midnight City");
    }

    @Test
    void nothingToShow() {
        for (String s : new String[] {null, "", " ", "§a", "§", "...", "-", "★★★", "\uE001", "x", "\u200B\u200B\u200B", "\u3164\u3164\u3164", "\u2800\u2800", "\u202E", "( )", "4"}) {
            leavesOut(s, StatusText.Why.EMPTY);
        }
    }

    @Test
    void directionAndInvisibleCharactersGo() {
        shows("\u202EBed Wars\u202C", "Bed Wars");
        shows("Bed\u200B War\u2060s\uFEFF", "Bed Wars");
        shows("\u2067Lighthouse\u2069", "Lighthouse");
        shows("Bed\u200CWars", "BedWars");
        shows("Bed\u0000 Wars\u0007", "Bed Wars");
        shows("Bed\uDB40\uDC41\uDB40\uDC42 Wars", "Bed Wars");
        // They hide nothing from what's judged.
        leavesOut("disc\u200Bord", StatusText.Why.LINK);
        leavesOut("evil\u2060.\u200Dexample", StatusText.Why.LINK);
    }

    @Test
    void linksAndInvitesAreLeftOut() {
        for (String s : new String[] {
                "play.example.net", "Join play.example.net!", "https://example.net", "http://1.2.3.4", "1.2.3.4", "1 . 2 . 3 . 4:25565", "www example",
                "discord.gg/petals", "discord gg petals", "DISCORD", "D i s c o r d", "d1sc0rd", "dsc.gg/petals", "gg/petals", "t.me/petals", "example . net",
                "example[.]net", "example (dot) net", "example dot gg", "example-dot-com", "ｅｘａｍｐｌｅ．ｎｅｔ", "§aexample§b.§cnet", "ᴇxᴀᴍᴘʟᴇ.ɴᴇᴛ", "example․net",
                "Telegram @petals", "youtube petals", "tw1tch petals", "tiktok: petals", "пример.рф", "ԁіѕсоrԁ", "example.c0m"}) {
            StatusText t = StatusText.read(s);
            assertNull(t.text, "\"" + s + "\" shows " + t.text);
            assertTrue(t.why == StatusText.Why.LINK || t.why == StatusText.Why.LETTERS, "\"" + s + "\" " + t.why);
        }
    }

    @Test
    void lettersInDisguiseAreLeftOut() {
        leavesOut("B\u0435d W\u0430rs", StatusText.Why.LETTERS);          // Cyrillic е and а
        leavesOut("\u0420VP", StatusText.Why.LETTERS);                    // Cyrillic Р
        leavesOut("\u0392edwars", StatusText.Why.LETTERS);                // Greek Β
        leavesOut("Bed W\u0251\u027Es", StatusText.Why.LETTERS);          // phonetic letters
        // A whole word in Cyrillic that reads as another app's name.
        leavesOut("\u0501\u0456\u0455\u0441\u043E\u0440\u0501".replace('\u0440', 'r'), StatusText.Why.LETTERS);
        assertEquals("discopd", StatusText.skeleton("\u0501\u0456\u0455\u0441\u043E\u0440\u0501"));
    }

    @Test
    void longLinesAreCutAtAWord() {
        shows("The Very Long Name Of A Map Nobody Reads", "The Very Long Name Of A Map…");
        shows(new String(new char[60]).replace('\0', 'a'), new String(new char[31]).replace('\0', 'a') + "…");
        String huge = new String(new char[100_000]).replace("\0", "ab ");
        assertTrue(StatusText.clean(huge).length() <= StatusText.MAX);
        String thirtyTwo = "12345678901234567890123456789012";
        shows(thirtyTwo, thirtyTwo);
        shows("Waiting…", "Waiting…");
    }

    /** Whatever comes in, what comes out is short, plain and the same when read again (the plugin reads it, then the client). */
    @Test
    void readingTwiceIsReadingOnce() {
        Random random = new Random(20261224);
        String pool = "aBе§.… ·|-(!4٣کپ\u200C\u200B\u202E\u0301\uD83D\uDD25\uE001ʙ한あ中ก\u0E34:/&'#%\u3164．①ﬁİß";
        for (int n = 0; n < 200_000; n++) {
            StringBuilder b = new StringBuilder();
            int length = random.nextInt(60);
            for (int i = 0; i < length; i++) b.append(random.nextInt(12) == 0 ? (char) random.nextInt(0x10000) : pool.charAt(random.nextInt(pool.length())));
            String once = StatusText.clean(b.toString());
            if (once == null) continue;
            assertTrue(once.codePointCount(0, once.length()) <= StatusText.MAX, once);
            assertTrue(once.codePointCount(0, once.length()) >= 2, once);
            assertEquals(once, StatusText.clean(once), () -> "from " + escape(b.toString()));
            for (int i = 0; i < once.length(); i++) {
                int type = Character.getType(once.charAt(i));
                assertTrue(type != Character.CONTROL && type != Character.PRIVATE_USE && (type != Character.FORMAT || once.charAt(i) == '\u200C'), escape(once));
            }
        }
    }

    private static String escape(String s) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); i++) b.append(s.charAt(i) < 127 && s.charAt(i) > 31 ? String.valueOf(s.charAt(i)) : String.format("\\u%04X", (int) s.charAt(i)));
        return b.toString();
    }
}
