package app.magen.lock.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class KeywordMatchTest {
    private fun m(k: String, t: String) = KeywordMatch.matches(k, t)

    // ---- the approved examples ----------------------------------------------------------------------
    @Test fun theKeywordIsFoundInsideALongerTitle() {
        assertTrue(m("נקודה חמה", "הגדרות נקודה חמה ניידת"))
        assertTrue(m("hotspot", "Mobile Hotspot settings"))
        assertTrue(m("Hotspot & tethering", "Hotspot & tethering"))
    }
    @Test fun anIdenticalTextStillMatches() {
        assertTrue(m("נקודה חמה", "נקודה חמה"))
        assertTrue(m("Tethering", "tethering"))
    }
    @Test fun wordsThatAreNotTogetherDoNotMatch() {
        assertFalse(m("נקודה חמה", "נקודת גישה חמה"))
        assertFalse(m("נקודה חמה", "נקודה"))
        assertFalse(m("נקודה חמה", "חמה נקודה"))
        assertFalse(m("mobile hotspot", "hotspot mobile"))
    }

    // ---- normalisation: niqqud, dashes, punctuation, spaces -------------------------------------------
    @Test fun niqqudAndCantillationAreIgnored() {
        assertTrue(m("נקודה חמה", "הגדרות נְקוּדָה חַמָּה"))
        assertTrue(m("נְקוּדָה חַמָּה", "הגדרות נקודה חמה"))
    }
    /** Known limit, on purpose: full ("נקודה") and defective ("נקדה") Hebrew spelling are different strings. */
    @Test fun fullAndDefectiveSpellingAreNotTreatedAsTheSameWord() {
        assertFalse(m("נקודה חמה", "נקדה חמה"))
    }
    @Test fun dashesJoinWordsInEveryVariant() {
        assertTrue(m("wifi", "Wi-Fi"))
        assertTrue(m("wifi", "Wi\u2011Fi"))      // non-breaking hyphen
        assertTrue(m("wi-fi", "WiFi settings"))
        assertTrue(m("wi fi", "Wi-Fi"))
        assertTrue(m("סל-קול", "הגדרות סלקול"))
        assertTrue(m("נקודה־חמה", "נקודהחמה ניידת"))   // Hebrew maqaf
    }
    @Test fun punctuationBecomesASpace() {
        assertTrue(m("hotspot tethering", "Hotspot & tethering"))
        assertTrue(m("hotspot", "Network (hotspot), more"))
        assertTrue(m("נקודה חמה", "נקודה, חמה")) // comma between the words
        assertTrue(m("נקודה חמה", "הגדרות: נקודה חמה."))
    }
    @Test fun gereshAndQuotesAreDropped() {
        assertTrue(m("צהל", "צה\"ל"))
        assertTrue(m("צה״ל", "הגדרות צהל"))
        assertTrue(m("ג'ימייל", "גימייל"))
        assertTrue(m("dont", "Don’t"))
    }
    @Test fun spacesCaseAndBidiMarksDoNotMatter() {
        assertTrue(m("  נקודה   חמה ", "הגדרות\u00a0נקודה\u200f חמה"))
        assertTrue(m("HOTSPOT", "hotspot"))
        assertTrue(m("\u200fנקודה חמה\u200e", "נקודה חמה ניידת"))
    }

    // ---- Hebrew prefixes and suffixes, no hard word boundary -----------------------------------------
    @Test fun hebrewPrefixLettersAreAccepted() {
        assertTrue(m("נקודה חמה", "ונקודה חמה"))
        assertTrue(m("נקודה חמה", "בנקודה חמה"))
        assertTrue(m("נקודה חמה", "שבנקודה חמה"))
        assertTrue(m("שיתוף אינטרנט", "והשיתוף אינטרנט"))
    }
    @Test fun aLetterThatIsNotAPrefixIsNotAccepted() {
        assertFalse(m("נקודה חמה", "גנקודה חמה"))
        assertFalse(m("שיתוף", "טשיתוף"))
    }
    @Test fun shortHebrewSuffixesAreAccepted() {
        assertTrue(m("הגדרה", "הגדרות הגדרה"))
        assertTrue(m("רשת", "רשתות"))     // 2-letter ending
        assertTrue(m("רשת", "רשתי"))
    }

    // ---- no match inside long, unrelated words --------------------------------------------------------
    @Test fun aKeywordIsNotFoundInsideALongUnrelatedLatinWord() {
        assertFalse(m("ads", "Downloads"))
        assertFalse(m("dns", "Hands-free"))   // "hands free" -> no "dns" at all, and no inner match either
        assertFalse(m("net", "Internet"))
        assertFalse(m("vpn", "Convpnx"))
        assertTrue(m("vpn", "VPN"))
        assertTrue(m("vpn", "Always-on VPN"))
    }
    @Test fun aKeywordIsNotFoundInsideALongUnrelatedHebrewWord() {
        assertFalse(m("שיר", "שירותי מיקום"))   // 3 extra letters
        assertFalse(m("דאטה", "מדאטהבייס"))
        assertFalse(m("אינטרנט", "אינטרנטיזציה"))
        assertFalse(m("רשת", "מרשתתים"))
    }
    @Test fun digitsAreWholeTokens() {
        assertTrue(m("wifi 6", "Wi-Fi 6 settings"))
        assertFalse(m("wifi 6", "Wi-Fi 66"))
        assertFalse(m("wifi 6", "Wi-Fi 6e extras"))
    }

    // ---- short keywords -------------------------------------------------------------------------------
    @Test fun aShortKeywordMatchesOnlyAnEqualText() {
        assertTrue(KeywordMatch.isShort("tv"))
        assertTrue(KeywordMatch.isShort("אב"))
        assertTrue(KeywordMatch.isShort("  a-b "))   // "ab"
        assertFalse(KeywordMatch.isShort("vpn"))
        assertTrue(m("tv", "TV"))
        assertFalse(m("tv", "TV settings"))
        assertFalse(m("אב", "אב ובן"))
    }
    @Test fun shortnessIsMeasuredAfterNormalising() {
        assertTrue(KeywordMatch.isShort("א׳"))   // geresh dropped, one letter
        assertTrue(KeywordMatch.isShort("a -"))
        assertFalse(KeywordMatch.isShort("שיר"))
    }
    @Test fun emptyAndBlankNeverMatch() {
        assertFalse(m("", "anything"))
        assertFalse(m("   ", "anything"))
        assertFalse(m("אבג", ""))
        assertFalse(KeywordMatch.matchesAny("", listOf("x")))
    }

    @Test fun matchesAnyChecksEveryText() {
        val top = listOf("Settings", "הגדרות נקודה חמה ניידת", "Search")
        assertTrue(KeywordMatch.matchesAny("נקודה חמה", top))
        assertFalse(KeywordMatch.matchesAny("bluetooth", top))
    }

    @Test fun theBuiltInHotspotKeywordsMatchRealisticTitles() {
        val kws = listOf("Hotspot & tethering", "Hotspot", "Tethering", "נקודה חמה", "שיתוף אינטרנט", "נקודת אחיזה ושיתוף אינטרנט")
        for (title in listOf("Hotspot & tethering", "Mobile hotspot", "Wi‑Fi hotspot", "הגדרות נקודה חמה ניידת", "נקודה חמה ושיתוף אינטרנט", "שיתוף אינטרנט")) {
            assertTrue(title, kws.any { m(it, title) })
        }
        for (title in listOf("Wi‑Fi", "Bluetooth", "Connected devices", "רשת ואינטרנט", "Downloads")) {
            assertFalse(title, kws.any { m(it, title) })
        }
    }

    // ---- the existing security checks were NOT widened -------------------------------------------------
    private fun src(rel: String): String {
        var d: File? = File("").absoluteFile
        while (d != null) {
            for (c in listOf(rel, "Magen/$rel", "app/$rel")) File(d, c).takeIf { it.exists() }?.let { return it.readText() }
            d = d.parentFile
        }
        throw AssertionError("missing $rel")
    }
    private fun scanSettingsBody(): String {
        val s = src("app/src/main/java/app/magen/lock/GuardService.kt")
        val a = s.indexOf("private fun scanSettings(root: AccessibilityNodeInfo)")
        val b = s.indexOf("// ---- package installer")
        assertTrue(a > 0 && b > a)
        return s.substring(a, b)
    }

    @Test fun theSecurityChecksInScanSettingsAreUnchanged() {
        val body = scanSettingsBody()
        assertTrue(body.contains("""val accessibilityPage = Catalog.byId["accessibility"]?.keywords?.any { Catalog.norm(it) in top } == true"""))
        assertTrue(body.contains("top.any { t -> Catalog.ownNames.any { t.contains(it) } } || top.any { it in Catalog.adminPages }"))
        assertTrue(body.contains("top.any { it in Catalog.unknownSources }"))
        assertTrue(body.contains("val top = collect(root, true).map { Catalog.norm(it) }"))
    }

    @Test fun keywordMatchIsUsedOnlyForUserBlockedSettingsAndCustomKeywords() {
        val body = scanSettingsBody()
        val uses = body.lines().filter { it.contains("KeywordMatch.") }
        assertEquals(uses.toString(), 2, uses.size)
        assertTrue(uses.any { it.contains("Store.blockedSettings") || it.contains("c.keywords") })
        assertTrue(uses.any { it.contains("Store.customKeywords") })
        // and nowhere else in the service
        val all = src("app/src/main/java/app/magen/lock/GuardService.kt")
        assertEquals(2, Regex("KeywordMatch\\.").findAll(all).count())
    }

    @Test fun theDataStructureAndBackupFormatAreUntouched() {
        val store = src("app/src/main/java/app/magen/lock/Store.kt")
        assertTrue(store.contains("var customKeywords by mutableStateOf<Set<String>>(emptySet())"))
        assertTrue(store.contains("""putStringSet("customKeywords", customKeywords)"""))
    }

    @Test fun bothAddKeywordScreensWarnAboutShortWords() {
        assertTrue(src("app/src/main/java/app/magen/lock/ui/SpecScreens.kt").contains("KeywordMatch.isShort("))
        assertTrue(src("app/src/main/java/app/magen/lock/ui/Guide.kt").contains("KeywordMatch.isShort("))
    }
}
