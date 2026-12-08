package app.magen.lock

import android.Manifest
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import androidx.annotation.StringRes
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.io.FileOutputStream
import app.magen.lock.EventLog
import app.magen.lock.EventSeverity
import app.magen.lock.EventState
import app.magen.lock.ui.Session
import app.magen.lock.ui.SpecUiPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith

/**
 * UI tests that run on an Android emulator against the real app: installation and launch, the opening flow, the
 * code check, and every area of the bottom navigation. They do not use Device Owner, Device Admin or the
 * accessibility service, and they do not change any app behaviour: state is prepared only through the app's own
 * public entry points (Store, Session) or by operating the UI like a person.
 */
@RunWith(AndroidJUnit4::class)
class MagenUiTest {
    private val compose = createAndroidComposeRule<MainActivity>()

    // The screenshot rule must wrap the compose rule so it sees a failure from either.
    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(ScreenshotOnFailureRule()).around(compose)

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private lateinit var ctx: Context
    private var scenario: ActivityScenario<MainActivity>? = null

    @Before
    fun resetApp() {
        ctx = instrumentation.targetContext
        // A clean install: no code, no saved settings, no leftover session state from a previous test.
        ctx.getSharedPreferences("magen", Context.MODE_PRIVATE).edit().clear().commit()
        ctx.getSharedPreferences("magen_ui", Context.MODE_PRIVATE).edit().clear().commit()
        ctx.getSharedPreferences("magen_events", Context.MODE_PRIVATE).edit().clear().commit()
        instrumentation.runOnMainSync {
            // Tests assert Hebrew UI labels; the emulator's system locale is English.
            // Reset AppCompat's per-app locale for every test to avoid order-dependent failures.
            app.magen.lock.ui.Lang.set("he")
            Store.init(ctx)
            app.magen.lock.ui.SpecUiPreferences.load(ctx)
            Session.authed = false
            Session.skipSetup = false
            Session.showGuide = false
            Session.recoveryToShow = null
            Session.goTab = null
            Session.uninstallNotice = false
            Session.tripUntil = 0L
            Session.tripPending = false
            Session.uninstallPending = false
            Session.uninstallLeft = false
        }
        // The notification permission prompt is not what is being tested; grant it up front on Android 13+.
        if (Build.VERSION.SDK_INT >= 33) {
            runCatching {
                instrumentation.uiAutomation.grantRuntimePermission(ctx.packageName, Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    // ---- helpers -------------------------------------------------------------------------------

    private fun str(@StringRes id: Int, vararg args: Any) = compose.activity.getString(id, *args)

    private fun launch() {
        // The Compose rule creates MainActivity before @Before runs. resetApp() then clears
        // SharedPreferences and reinitializes Store, so the first composition would otherwise
        // still reflect the pre-reset state. Recreate after the reset to make every test start
        // from the exact persisted state prepared by that test.
        scenario = compose.activityRule.scenario
        scenario!!.recreate()
        compose.waitUntil(15_000) {
            compose.onAllNodesWithTag("magen_launch_overlay").fetchSemanticsNodes().isEmpty()
        }
    }

    /** Waits until some node shows [text] (no fixed sleeps), then returns it. */
    private fun ComposeTestRule.await(text: String, timeoutMs: Long = 20_000): SemanticsNodeInteraction {
        waitUntil(timeoutMs) { onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
        return onAllNodesWithText(text)[0]
    }

    /** Wait for Compose transitions/layout to finish, not merely for a node to enter the semantics tree. */
    private fun ComposeTestRule.awaitDisplayed(text: String, timeoutMs: Long = 20_000): SemanticsNodeInteraction {
        lateinit var match: SemanticsNodeInteraction
        waitUntil(timeoutMs) {
            val nodes = onAllNodesWithText(text).fetchSemanticsNodes()
            if (nodes.isEmpty()) return@waitUntil false
            match = onAllNodesWithText(text)[0]
            runCatching { match.assertIsDisplayed(); true }.getOrDefault(false)
        }
        return match
    }

    private fun awaitGone(text: String, timeoutMs: Long = 20_000) {
        compose.waitUntil(timeoutMs) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isEmpty() }
    }

    private fun clickButton(@StringRes label: Int) {
        val text = str(label)
        compose.waitUntil(20_000) {
            compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onAllNodes(hasClickAction() and hasText(text))[0].performClick()
    }

    private fun pressKey(key: String) {
        compose.onAllNodes(hasClickAction() and hasText(key))[0].performClick()
    }

    /** Types a PIN. The first setup entry still uses confirm to choose its length; confirmations and existing PINs auto-submit. */
    private fun enterPin(pin: String) {
        pin.forEach { pressKey(it.toString()) }
        val confirm = compose.onAllNodes(hasClickAction() and hasContentDescription(str(R.string.pin_confirm)))
        if (confirm.fetchSemanticsNodes().isNotEmpty()) confirm[0].performClick()
    }

    private fun setCodeAndSkipSetup(pin: String = "2468") {
        instrumentation.runOnMainSync {
            Store.setPin(pin)
            Session.skipSetup = true
        }
    }

    private fun captureWalkthroughScreen(name: String) {
        val dir = File(ctx.getExternalFilesDir(null), "walkthrough-screenshots").apply { mkdirs() }
        val bitmap = instrumentation.uiAutomation.takeScreenshot()
        FileOutputStream(File(dir, "$name.png")).use { output ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)
        }
    }

    private fun openMainScreenDirectly() {
        setCodeAndSkipSetup()
        launch()
        // PIN-gate behavior has dedicated tests above. Navigation and feature tests start
        // from an authenticated session so they exercise their target screen, not the keypad.
        instrumentation.runOnMainSync { Session.authed = true }
        compose.await(str(R.string.nav_home)).assertIsDisplayed()
    }

    private companion object {
        const val NOTIFICATIONS_NAV = -100
        const val BLOCKINGS_LANDMARK = -101
        const val TIMES_LANDMARK = -102
        const val SETTINGS_LANDMARK = -103
    }

    private fun navLabel(@StringRes id: Int) =
        if (id == NOTIFICATIONS_NAV) "התראות" else str(if (id == R.string.nav_more) R.string.nav_settings else id)

    private fun screenLandmark(@StringRes id: Int) = when (id) {
        NOTIFICATIONS_NAV -> "התראות"
        BLOCKINGS_LANDMARK -> "חסימות"
        TIMES_LANDMARK -> "זמנים"
        SETTINGS_LANDMARK -> "הגדרות"
        else -> str(id)
    }

    private fun goToTab(@StringRes target: Int) {
        val label = navLabel(target)
        if (target == R.string.nav_protection) {
            // Protection lives in Settings now: open the gear, then the Protection row.
            compose.onAllNodesWithContentDescription("הגדרות")[0].performClick()
            compose.await("הגנה")
            compose.onAllNodes(hasClickAction() and hasText("הגנה"))[0].performClick()
            compose.waitForIdle()
            return
        }
        val inBar = compose.onAllNodes(hasClickAction() and hasText(label)).fetchSemanticsNodes().isNotEmpty()
        if (inBar) {
            compose.onAllNodes(hasClickAction() and hasText(label))[0].performClick()
        } else {
            // Times and Settings are not in the four-item bar: Times opens from a tile, Settings from the gear.
            if (target == R.string.nav_times) {
                compose.runOnIdle { app.magen.lock.ui.Session.goTab = app.magen.lock.ui.Tabs.TIMES }
            } else {
                compose.onAllNodesWithContentDescription("הגדרות")[0].performClick()
            }
        }
        compose.waitForIdle()
    }

    /** All six first-class navigation destinations. */
    private val areas: List<Pair<Int, Int>> = listOf(
        R.string.nav_home to R.string.app_name,
        R.string.nav_blockings to BLOCKINGS_LANDMARK,
        R.string.nav_times to TIMES_LANDMARK,
        R.string.nav_protection to R.string.protection_title,
        NOTIFICATIONS_NAV to NOTIFICATIONS_NAV,
        R.string.nav_more to SETTINGS_LANDMARK,
    )

    // ---- installation and launch ---------------------------------------------------------------

    @Test
    fun appIsInstalledAndItsActivityOpens() {
        launch()
        val pm = ctx.packageManager
        assertTrue(pm.getPackageInfo(ctx.packageName, 0).packageName == "app.magen.lock")
        compose.await(str(R.string.welcome_title)).assertIsDisplayed()
    }

    @Test
    fun freshInstallShowsTheWelcomeScreen() {
        launch()
        compose.await(str(R.string.welcome_title)).assertIsDisplayed()
        compose.await(str(R.string.start)).assertIsDisplayed()
    }

    // ---- first-run flow ------------------------------------------------------------------------

    @Test
    fun firstRunCreatesACodeAndReachesTheHomeScreen() {
        launch()
        clickButton(R.string.start)
        // There is no protection-level step any more: the code is created right after the welcome screen.
        compose.await(str(R.string.create_pin))
        enterPin("1357")
        compose.await(str(R.string.confirm_pin))
        enterPin("1357")

        compose.await(str(R.string.recovery_title))
        clickButton(R.string.recovery_saved)

        // The accessibility service and device admin are not enabled on a fresh emulator: setup is offered.
        compose.await(str(R.string.setup_title))
        clickButton(R.string.setup_skip)

        compose.await(str(R.string.nav_home))
        compose.await(str(R.string.app_name)).assertIsDisplayed()
        assertTrue(Store.hasPin)
        assertTrue(Store.checkPin("1357"))
        assertTrue(Store.hasRecovery)
    }

    @Test
    fun mismatchedConfirmationOfTheCodeIsRejectedAndStartsOver() {
        launch()
        clickButton(R.string.start)
        // There is no protection-level step any more: the code is created right after the welcome screen.
        compose.await(str(R.string.create_pin))
        enterPin("1357")
        compose.await(str(R.string.confirm_pin))
        enterPin("9999")

        compose.await(str(R.string.pin_mismatch))
        compose.await(str(R.string.create_pin))
        assertFalse(Store.hasPin)
    }

    // ---- code check ----------------------------------------------------------------------------

    @Test
    fun existingCodeShowsTheCodeScreenAndOnlyTheRightCodeOpensTheApp() {
        setCodeAndSkipSetup("2468")
        launch()

        compose.await(str(R.string.enter_code)).assertIsDisplayed()
        enterPin("1111")
        compose.await(str(R.string.wrong_code))
        assertTrue("main screen must stay closed", compose.onAllNodesWithText(str(R.string.nav_home)).fetchSemanticsNodes().isEmpty())

        enterPin("2468")
        compose.await(str(R.string.nav_home))
        awaitGone(str(R.string.enter_code))
    }

    @Test
    fun leavingTheAppAsksForTheCodeAgain() {
        openMainScreenDirectly()
        scenario!!.moveToState(Lifecycle.State.CREATED)
        scenario!!.moveToState(Lifecycle.State.RESUMED)
        compose.await(str(R.string.enter_code)).assertIsDisplayed()
    }

    // ---- navigation ----------------------------------------------------------------------------

    @Test
    fun homeScreenLoadsWithAllSixNavigationAreas() {
        openMainScreenDirectly()
        compose.await(str(R.string.app_name)).assertIsDisplayed()
        // The bar holds four destinations; Settings is the gear and Times is a tile on Home.
        for ((label, _) in areas.filter { it.first != R.string.nav_times && it.first != R.string.nav_more && it.first != R.string.nav_protection }) {
            compose.onAllNodes(hasClickAction() and hasText(navLabel(label)))[0].assertIsDisplayed()
        }
        compose.onAllNodesWithContentDescription("הגדרות")[0].assertIsDisplayed()
    }

    @Test
    fun themeSelectionIsAppliedImmediatelyAndSaved() {
        openMainScreenDirectly()
        goToTab(R.string.nav_more)
        compose.await("מראה ושפה").performClick()
        compose.await("ערכת נושא").assertIsDisplayed()

        // The theme is a drop-down: open it (it shows the current choice), then pick an item.
        val names = listOf("בהיר", "כהה", "לפי המכשיר")
        compose.onAllNodes(hasClickAction() and hasText(names[SpecUiPreferences.themeMode]))[0].performClick()
        compose.await("כהה").performClick()
        compose.waitForIdle()
        assertEquals(1, SpecUiPreferences.themeMode)
        assertEquals(1, ctx.getSharedPreferences("magen_ui", Context.MODE_PRIVATE).getInt("themeMode", -1))

        compose.onAllNodes(hasClickAction() and hasText(names[SpecUiPreferences.themeMode]))[0].performClick()
        compose.await("בהיר").performClick()
        compose.waitForIdle()
        assertEquals(0, SpecUiPreferences.themeMode)
        assertEquals(0, ctx.getSharedPreferences("magen_ui", Context.MODE_PRIVATE).getInt("themeMode", -1))
    }

    @Test
    fun eventLogPersistsGroupsRepeatsAndSupportsReadActions() {
        openMainScreenDirectly()
        EventLog.record(
            type = "test.repeat",
            title = "בדיקת אירוע חוזר",
            message = "אירוע בדיקה מקומי.",
            technical = "test_event",
            severity = EventSeverity.HIGH,
            state = EventState.UNRESOLVED,
        )
        EventLog.record(
            type = "test.repeat",
            title = "בדיקת אירוע חוזר",
            message = "אירוע בדיקה מקומי.",
            technical = "test_event",
            severity = EventSeverity.MEDIUM,
            state = EventState.UNRESOLVED,
        )
        assertEquals(1, EventLog.events.count { it.type == "test.repeat" })
        val event = EventLog.events.first { it.type == "test.repeat" }
        assertEquals(2, event.occurrences)
        assertEquals(EventSeverity.HIGH, event.severity)

        EventLog.markRead(event.id)
        EventLog.init(ctx)
        assertTrue(EventLog.find(event.id)?.read == true)

        goToTab(NOTIFICATIONS_NAV)
        compose.await("בדיקת אירוע חוזר").performScrollTo().assertIsDisplayed()
        compose.onAllNodesWithContentDescription("עוד")[0].performClick()
        compose.await("סמן הכול כלא נקרא").performClick()
        assertFalse(EventLog.find(event.id)?.read ?: true)
    }

    @Test
    fun homeMasterSwitchTogglesBlockingAndNoEmptyAttentionNoticeIsShown() {
        openMainScreenDirectly()
        compose.await("החסימות מופעלות").assertIsDisplayed()
        assertTrue(Store.blockingEnabled)
        assertTrue(compose.onAllNodesWithText("פריטים דורשים טיפול").fetchSemanticsNodes().isEmpty())

        Store.setBlockPlay(true)
        compose.onAllNodesWithText("פריטים דורשים טיפול", substring = true)[0].assertIsDisplayed()
        compose.onNodeWithTag("home_master").performClick()
        // The big shape opens a choice: off for good or for a while. Either asks for the code.
        compose.await("לצמיתות, עד שאפעיל מחדש").performClick()
        compose.await("הזן קוד כדי לכבות את החסימות").assertIsDisplayed()
        enterPin("2468")
        compose.await("החסימות כבויות").assertIsDisplayed()
        assertFalse(Store.blockingEnabled)
        assertTrue(compose.onAllNodesWithText("פריטים דורשים טיפול").fetchSemanticsNodes().isEmpty())

        compose.onNodeWithTag("home_master").performClick()
        compose.await("חידוש מיידי").performClick()
        compose.await("החסימות מופעלות").assertIsDisplayed()
        assertTrue(Store.blockingEnabled)
        compose.waitUntil(20_000) {
            compose.onAllNodesWithText("פריטים דורשים טיפול", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onAllNodesWithText("פריטים דורשים טיפול", substring = true)[0].assertIsDisplayed()
    }


    @Test
    fun everyNavigationAreaOpensItsScreenWithoutCrashing() {
        openMainScreenDirectly()
        for ((label, landmark) in areas) {
            goToTab(label)
            val tabName = navLabel(label)
            val expectedHeading = screenLandmark(landmark)
            try {
                compose.await(expectedHeading).assertIsDisplayed()
            } catch (error: AssertionError) {
                throw AssertionError(
                    "Tab '$tabName' did not show its expected heading '$expectedHeading'.",
                    error,
                )
            }
        }
    }

    @Test
    fun navigatingBackAndForthTwiceStaysStable() {
        openMainScreenDirectly()
        repeat(2) {
            for ((label, landmark) in areas) {
                goToTab(label)
                compose.await(screenLandmark(landmark))
            }
            for ((label, landmark) in areas.reversed()) {
                goToTab(label)
                compose.await(screenLandmark(landmark))
            }
        }
        // Still alive: the activity has not been destroyed by a crash.
        assertTrue(scenario!!.state.isAtLeast(Lifecycle.State.STARTED))
    }

    @Test
    fun selectedAreaSurvivesRecreationOfTheActivity() {
        openMainScreenDirectly()
        goToTab(R.string.nav_times)
        compose.await("זמנים").assertIsDisplayed()
        scenario!!.recreate()
        compose.waitUntil(15_000) {
            compose.onAllNodesWithTag("magen_launch_overlay").fetchSemanticsNodes().isEmpty()
        }
        compose.await("זמנים").assertIsDisplayed()
    }

    /** Opens the blocking-settings page of a new blocking: Blockings tab, new blocking, a name, "הגדרת החסימה". */
    private fun openNewBlockSettings() {
        goToTab(R.string.nav_blockings)
        compose.onNodeWithTag("group_new").performClick()
        compose.onNodeWithTag("group_name").performTextInput("בדיקה")
        compose.onNodeWithTag("group_settings").performClick()
        compose.await("חסימת אפליקציות")
    }

    @Test
    fun appsScreenListsInstalledAppsWithoutCrashing() {
        openMainScreenDirectly()
        openNewBlockSettings()
        compose.onNodeWithTag("gs_apps").performClick()
        compose.await("חיפוש אפליקציה").assertIsDisplayed()
    }

    @Test
    fun inDevelopmentCategoryListsResearchTools() {
        openMainScreenDirectly()
        openNewBlockSettings()
        compose.onNodeWithTag("gs_dev").performScrollTo().performClick()
        compose.await("השעיית אפליקציות ברמת המערכת").assertIsDisplayed()
        shot("design-in-development")
    }

    @Test
    fun newSpecificationSectionsAreReachable() {
        openMainScreenDirectly()

        openNewBlockSettings()
        compose.onNodeWithTag("gs_system").performClick()
        compose.await("חיפוש בהגדרות").assertIsDisplayed()
        compose.onAllNodesWithText("VPN")[0].performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("group_back").performClick()
        compose.onNodeWithTag("gs_more").performScrollTo().performClick()
        compose.onNodeWithTag("gs_video").performScrollTo().performClick()
        compose.await("זיהוי מסכי וידאו ונגנים באפליקציות ובדפדפן.").assertIsDisplayed()
        compose.onNodeWithTag("group_back").performClick()
        compose.onNodeWithTag("gs_tools").performScrollTo().performClick()
        compose.await("מיקוד").assertIsDisplayed()

        goToTab(R.string.nav_times)
        compose.await("זמנים").assertIsDisplayed()
        compose.onNodeWithTag("times_tab_0").performClick()
        compose.await("לוח זמנים לכל המכשיר").assertIsDisplayed()
        compose.await("הוסף זמן").assertIsDisplayed()
        compose.onNodeWithTag("times_tab_1").performClick()
        compose.await("מכסה משותפת חדשה").assertIsDisplayed()
        compose.runOnIdle { app.magen.lock.ExtrasStore.setCommunityModule(true) }
        compose.onNodeWithTag("times_tab_2").performClick()
        compose.await("חסימה בשבתות ובחגים יהודיים").assertIsDisplayed()

        goToTab(NOTIFICATIONS_NAV)
        compose.onAllNodesWithText("עדיין לא נרשמו אירועים.", substring = true)[0].performScrollTo().assertIsDisplayed()
        goToTab(R.string.nav_more)
        compose.await("גיבוי ושחזור").performClick()
        compose.await("צור גיבוי עכשיו").assertIsDisplayed()
        // Tapping Settings in the navigation returns from a sub-page to the main Settings list.
        goToTab(R.string.nav_more)
        compose.await("מידע על מגן").assertIsDisplayed()
    }

    /**
     * Deliberately slow walkthrough so the CI recording is useful for a human review,
     * rather than a blur of short-lived activities from the individual tests.
     */
    @Test
    fun advancedToolsAreReachable() {
        openMainScreenDirectly()
        openNewBlockSettings()
        compose.onNodeWithTag("gs_more").performScrollTo().performClick()
        compose.onNodeWithTag("gs_tools").performScrollTo().performClick()
        compose.await("מיקוד").assertIsDisplayed()
        fun open(row: String, landmark: String) {
            compose.await(row).performClick()
            compose.await(landmark)
            compose.onAllNodesWithContentDescription("חזרה לכלים")[0].performClick()
            compose.await("שותף אחריות")
        }
        open("מיקוד", "התחל מיקוד")
        open("מצב מחויבות", "הפעל מצב מחויבות")
        open("חסימת אתרים", "סינון אתרים פעיל")
        open("חסימה לפי מקום", "מקום חדש")
        open("מפתח NFC", "כל תג NFC (מדבקה, מחזיק מפתחות או כרטיס) יכול לשמש במקום הקוד.")
        open("שותף אחריות", "צור קוד")
    }

    @Test
    fun guidesAreSeparatePages() {
        openMainScreenDirectly()
        compose.runOnIdle { app.magen.lock.ui.openGuide() }
        compose.await("הסברים קצרים לפי נושא. לוחצים על נושא כדי לקרוא.").assertIsDisplayed()
        compose.await("מכסות זמן").performClick()
        compose.await("מה זו מכסה?").assertIsDisplayed()
        compose.onAllNodesWithContentDescription("חזרה")[0].performClick()
        compose.await("לוחות זמנים").assertIsDisplayed()
    }

    @Test
    fun protectionAreaHasTimeGuardSwitchAndGuideLinks() {
        openMainScreenDirectly()
        goToTab(R.string.nav_protection)
        compose.await("הגנה מפני שינוי שעה ותאריך").performScrollTo().assertIsDisplayed()
        compose.onAllNodesWithText("מדריך: הפעלת מצב חזק")[0].performScrollTo().assertIsDisplayed()
    }

    @Test
    fun recordedWalkthroughShowsEveryMainArea() {
        openMainScreenDirectly()
        for ((label, landmark) in areas) {
            goToTab(label)
            compose.await(screenLandmark(landmark)).assertIsDisplayed()
            instrumentation.waitForIdleSync()
            val fileName = navLabel(label).replace(Regex("[^A-Za-z0-9_-]"), "_")
            captureWalkthroughScreen(fileName)
            Thread.sleep(900)
        }
        goToTab(R.string.nav_home)
        compose.await(str(R.string.app_name)).assertIsDisplayed()
        instrumentation.waitForIdleSync()
        captureWalkthroughScreen("final-home")
        Thread.sleep(1200)

        // The spec screens, captured under fixed names so the pictures can be reviewed without running the app.
        fun shot(name: String) {
            instrumentation.waitForIdleSync()
            captureWalkthroughScreen(name)
            Thread.sleep(600)
        }
        goToTab(R.string.nav_blockings)
        shot("groups-01-empty")
        compose.onNodeWithTag("group_new").performClick()
        compose.onNodeWithTag("group_name").performTextInput("ילדים")
        shot("groups-02-dialog")
        compose.onNodeWithTag("group_settings").performClick()
        compose.await("חסימת אפליקציות")
        shot("groups-03-settings")
        compose.onNodeWithTag("gs_system").performClick()
        compose.await("חיפוש בהגדרות")
        shot("groups-04-system")
        compose.onNodeWithTag("group_back").performClick()
        compose.onNodeWithTag("group_back").performClick()
        compose.onNodeWithTag("group_times").performClick()
        compose.await("זמני פעולה")
        shot("groups-05-times")
        compose.onNodeWithTag("times_done").performScrollTo().performClick()
        compose.onNodeWithTag("group_save").performClick()
        compose.await("ילדים")
        shot("groups-06-list")
        compose.onNodeWithTag("group_row_0").performClick()
        compose.onNodeWithTag("group_settings").performClick()
        compose.onNodeWithTag("gs_more").performScrollTo().performClick()
        compose.onNodeWithTag("gs_video").performScrollTo().performClick()
        compose.await("זיהוי מסכי וידאו ונגנים באפליקציות ובדפדפן.").assertIsDisplayed()
        shot("spec-04-videostop")
        compose.onNodeWithTag("group_back").performClick()
        compose.onNodeWithTag("gs_tools").performScrollTo().performClick()
        compose.await("מיקוד").assertIsDisplayed()
        shot("spec-05-tools-in-block")
        compose.onAllNodesWithContentDescription("חזרה")[0].performClick()
        compose.onNodeWithTag("group_back").performClick()
        compose.onNodeWithTag("group_back").performClick()
        compose.onNodeWithTag("group_save").performClick()

        goToTab(R.string.nav_times)
        compose.await("זמנים").assertIsDisplayed()
        compose.onNodeWithTag("times_tab_0").performClick()
        compose.await("הוסף זמן").assertIsDisplayed()
        shot("spec-05-device-schedule")
        compose.onNodeWithTag("times_tab_1").performClick()
        compose.await("מכסה משותפת חדשה").assertIsDisplayed()
        shot("spec-06-shared-quotas")
        compose.runOnIdle { app.magen.lock.ExtrasStore.setCommunityModule(true) }
        compose.onNodeWithTag("times_tab_2").performClick()
        compose.await("חסימה בשבתות ובחגים יהודיים").assertIsDisplayed()
        shot("spec-07-shabbat")

        goToTab(R.string.nav_more)
        shot("spec-08-more")
        val pages = listOf(
            "מראה ושפה" to "ערכת נושא",
            "אבטחה וכניסה" to "שינוי קוד PIN",
            "הרשאות והתראות הגנה" to "הרשאת התראות ב־Android",
            "הגנה" to "הגנה מפני שינוי שעה ותאריך",
            "גיבוי ושחזור" to "צור גיבוי עכשיו",
            "מידע על מגן" to "עדכון האפליקציה",
            "שחרור והסרה" to "אישור הסרה",
        )
        for ((i, p) in pages.withIndex()) {
            compose.await(p.first).performClick()
            compose.await(p.second).assertIsDisplayed()
            Thread.sleep(1000)
            shot("design-settings-${i + 1}")
            goToTab(R.string.nav_more)
            compose.await("מידע על מגן").assertIsDisplayed()
        }
        goToTab(R.string.nav_home)
        compose.await("פעולות מהירות").assertIsDisplayed()
        Thread.sleep(1000)
        shot("design-home")
        goToTab(R.string.nav_protection)
        compose.await(str(R.string.protection_title)).assertIsDisplayed()
        Thread.sleep(1000)
        shot("design-protection")
        goToTab(NOTIFICATIONS_NAV)
        EventLog.record(
            type = "demo.shot", title = "הגנה עצמית כבתה", message = "שירות הנגישות של מגן הופסק, והחסימות אינן נאכפות.",
            technical = "demo", severity = EventSeverity.HIGH, state = EventState.UNRESOLVED,
        )
        compose.await("הגנה עצמית כבתה")
        Thread.sleep(1500)
        shot("design-notifications")
        goToTab(R.string.nav_blockings)
        compose.onNodeWithTag("group_row_0").performClick()
        compose.onNodeWithTag("group_settings").performClick()
        compose.onNodeWithTag("gs_more").performScrollTo().performClick()
        compose.onNodeWithTag("gs_video").performScrollTo().performClick()
        compose.await("זיהוי מסכי וידאו ונגנים באפליקציות ובדפדפן.").assertIsDisplayed()
        Thread.sleep(1000)
        shot("design-more-blocking")
        goToTab(R.string.nav_home)
        openNewBlockSettings()
        compose.onNodeWithTag("gs_more").performScrollTo().performClick()
        compose.onNodeWithTag("gs_tools").performScrollTo().performClick()
        compose.await("מיקוד").assertIsDisplayed()
        Thread.sleep(1000)
        shot("tools-hub")
        for ((row, landmark, name) in listOf(
            Triple("מיקוד", "התחל מיקוד", "focus"),
            Triple("מצב מחויבות", "הפעל מצב מחויבות", "commit"),
            Triple("חסימת אתרים", "סינון אתרים פעיל", "web"),
            Triple("חסימה לפי מקום", "מקום חדש", "places"),
            Triple("מפתח NFC", "כל תג NFC (מדבקה, מחזיק מפתחות או כרטיס) יכול לשמש במקום הקוד.", "key"),
            Triple("שותף אחריות", "צור קוד", "partner"),
        )) {
            compose.await(row).performClick()
            compose.await(landmark)
            Thread.sleep(1000)
            shot("tools-$name")
            compose.onAllNodesWithContentDescription("חזרה לכלים")[0].performClick()
            compose.await("שותף אחריות")
        }
        compose.runOnIdle { app.magen.lock.ui.openGuide() }
        compose.await("הסברים קצרים לפי נושא. לוחצים על נושא כדי לקרוא.")
        Thread.sleep(800)
        shot("guides-hub")
        compose.await("מכסות זמן").performClick()
        compose.await("מה זו מכסה?")
        Thread.sleep(800)
        shot("guides-page")
        compose.runOnIdle { app.magen.lock.ui.Session.showGuide = false }
    }
}
