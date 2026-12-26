package net.yukh.twinbox

import android.content.res.Configuration
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.test.platform.app.InstrumentationRegistry
import net.yukh.twinbox.ui.common.SectionCard
import net.yukh.twinbox.ui.common.SectionGrid
import net.yukh.twinbox.ui.home.HomeScreen
import net.yukh.twinbox.ui.settings.SettingsScreen
import net.yukh.twinbox.ui.smb.ServerListScreen
import net.yukh.twinbox.ui.smb.friendlySmbError
import org.junit.Rule
import org.junit.Test
import java.util.Locale

@OptIn(ExperimentalTestApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
class SectionGridTest {
    @get:Rule val compose = createComposeRule()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun remoteBoundariesAndClampedColumn() {
        val count = mutableIntStateOf(6)
        compose.setContent {
            val input = LocalInputModeManager.current
            LaunchedEffect(input) { input.requestInputMode(androidx.compose.ui.input.InputMode.Keyboard) }
            BoxWithConstraints(Modifier.fillMaxSize()) {
                CompositionLocalProvider(LocalDensity provides Density(constraints.maxWidth / 720f)) {
                    Column(Modifier.fillMaxWidth().height(180.dp).verticalScroll(rememberScrollState())) {
                        SectionGrid(List(count.intValue) { n ->
                            SectionCard("$n", Icons.Filled.Settings, "Card $n", "Some text") {}
                        })
                    }
                }
            }
        }
        fun card(n: Int) = compose.onNodeWithTag("section-$n")
        fun step(n: Int, key: Key, next: Int) {
            card(n).assertIsFocused().performKeyInput { pressKey(key) }
            compose.waitForIdle()
            card(next).assertIsFocused().assertIsDisplayed()
        }
        card(0).performSemanticsAction(SemanticsActions.RequestFocus)
        step(0, Key.DirectionLeft, 0)
        step(0, Key.DirectionUp, 0)
        for (i in 0..2) step(i, Key.DirectionRight, i + 1)
        step(3, Key.DirectionRight, 3)
        step(3, Key.DirectionDown, 5)
        step(5, Key.DirectionDown, 5)
        step(5, Key.DirectionRight, 5)
        step(5, Key.DirectionUp, 3)
        step(3, Key.DirectionDown, 5)
        step(5, Key.DirectionLeft, 4)
        step(4, Key.DirectionLeft, 4)
        step(4, Key.DirectionUp, 0)
        step(0, Key.DirectionDown, 4)
        step(4, Key.DirectionRight, 5)
        card(5).performClick()
        compose.runOnIdle { count.intValue = 5 }
        compose.waitForIdle()
        card(4).assertIsFocused().assertIsDisplayed()
    }

    @Test fun homeRestoresCardAndScrollAcrossNavigation() {
        val repo = (context.applicationContext as TwinboxApp).repo
        lateinit var nav: NavHostController
        compose.setContent {
            val input = LocalInputModeManager.current
            LaunchedEffect(input) { input.requestInputMode(androidx.compose.ui.input.InputMode.Keyboard) }
            nav = rememberNavController()
            Box(Modifier.width(280.dp).height(300.dp)) {
                NavHost(nav, startDestination = "home") {
                    composable("home") {
                        HomeScreen(repo, {}, {}, {}, {}, {}, { nav.navigate("child") }, {}, {},
                            onLinkConsumed = {}, onImported = {}, onResumeFile = { _, _ -> })
                    }
                    composable("child") { androidx.compose.material3.Text("child") }
                }
            }
        }
        val card = compose.onNodeWithTag("section-settings")
        card.performScrollTo().performSemanticsAction(SemanticsActions.RequestFocus)
        compose.waitForIdle()
        val before = card.assertIsDisplayed().assertIsFocused().fetchSemanticsNode().positionInRoot
        card.performKeyInput { pressKey(Key.DirectionCenter) }
        compose.onNodeWithText("child").assertIsDisplayed()
        compose.runOnIdle { check(nav.popBackStack()) }
        compose.waitForIdle()
        val after = card.assertIsDisplayed().assertIsFocused().fetchSemanticsNode().positionInRoot
        check(before == after) { "Card moved from $before to $after on return" }
    }

    @Test fun networkFolderLabelsAndErrors() {
        val original = appResources
        val repo = (context.applicationContext as TwinboxApp).repo
        val server = repo.addServer("folders.invalid", "", "", "")
        try {
            appResources = context.createConfigurationContext(Configuration().apply {
                setLocale(Locale.forLanguageTag("ru"))
            }).resources
            repo.rememberShare(server, "Family")
            compose.setContent { ServerListScreen(repo) {} }
            compose.onNodeWithText("Сеть и файлы").assertExists()
            compose.onNodeWithText("smb://folders.invalid · гость · Сетевых папок: 1").assertExists()
            check(friendlySmbError(Exception("NT_STATUS_BAD_NETWORK_NAME")) == "На сервере нет такой сетевой папки")
            check(appText(R.string.share_not_found) == "Сетевая папка не найдена")
            check(appText(R.string.file_not_found_on_the_share) == "Файл не найден в сетевой папке")
            check(appText(R.string.shares_found, 2) == "Подключено. Найдено сетевых папок: 2")
        } finally {
            repo.removeServer(server.id)
            appResources = original
        }
    }

    @Test fun localizedRowsUseFullTextAndMatchingColumns() {
        val original = appResources
        val repo = (context.applicationContext as TwinboxApp).repo
        val settings = mutableStateOf(false)
        val width = mutableIntStateOf(320)
        val locale = mutableStateOf("en")
        val section = SemanticsMatcher("section card") {
            it.config.getOrNull(SemanticsProperties.TestTag)?.startsWith("section-") == true
        }
        try {
            compose.setContent {
                val localized = remember(locale.value) {
                    context.createConfigurationContext(Configuration(context.resources.configuration).apply {
                        setLocale(Locale.forLanguageTag(locale.value))
                    })
                }
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    CompositionLocalProvider(LocalDensity provides Density(constraints.maxWidth / width.intValue.toFloat()),
                        LocalContext provides localized, LocalConfiguration provides localized.resources.configuration) {
                        key(locale.value, width.intValue, settings.value) {
                            if (settings.value) SettingsScreen(rememberNavController())
                            else HomeScreen(repo, {}, {}, {}, {}, {}, {}, {}, {},
                                onLinkConsumed = {}, onImported = {}, onResumeFile = { _, _ -> })
                        }
                    }
                }
            }
            for (lang in listOf("ru", "en", "zh-Hans")) {
                compose.runOnIdle {
                    appResources = context.createConfigurationContext(Configuration().apply {
                        setLocale(Locale.forLanguageTag(lang))
                    }).resources
                    locale.value = lang
                }
                for (dp in listOf(280, 320, 360, 480, 720, 1152)) {
                    var columns = 0
                    for (detail in listOf(false, true)) {
                        compose.runOnIdle { width.intValue = dp; settings.value = detail }
                        compose.waitForIdle()
                        val cards = compose.onAllNodes(section, useUnmergedTree = true).fetchSemanticsNodes()
                        compose.runOnIdle {
                            val debug = "$lang $dp settings=$detail"
                            check(cards.size == if (detail) 6 else 8) { "$debug cards=${cards.size}" }
                            val rows = cards.groupBy { it.positionInRoot.y }
                            if (!detail) columns = rows.values.first().size
                            check(rows.values.first().size == columns) { debug }
                            val origin = cards.first()
                            for (row in rows.values) {
                                check(row.first().positionInRoot.x == origin.positionInRoot.x) { debug }
                                var alignment: List<Float>? = null
                                for (card in row) {
                                    check(card.size.height == row.first().size.height) { debug }
                                    check(kotlin.math.abs(card.size.width - origin.size.width) <= 1) { debug }
                                    val texts = card.children.filter { it.config.contains(SemanticsActions.GetTextLayoutResult) }
                                    check(texts.size == 2) { "$debug ${card.config} ${texts.size}" }
                                    val tops = texts.map { it.positionInRoot.y }
                                    check(alignment == null || tops == alignment) { "$debug $tops $alignment" }
                                    alignment = tops
                                    texts.forEach { node ->
                                        val result = mutableListOf<TextLayoutResult>()
                                        node.config[SemanticsActions.GetTextLayoutResult].action!!(result)
                                        val layout = result.single()
                                        check(!layout.hasVisualOverflow && layout.lineCount <= 2) {
                                            "$debug ${layout.layoutInput.text} lines=${layout.lineCount} size=${layout.size} content=${layout.multiParagraph.width}×${layout.multiParagraph.height} exceeded=${layout.multiParagraph.didExceedMaxLines} constraints=${layout.layoutInput.constraints}"
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } finally {
            appResources = original
        }
    }
}
