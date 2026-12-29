package net.yukh.twinbox

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import net.yukh.twinbox.ui.home.PhoneShelfCard
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class PhoneShelfTest {
    @get:Rule val compose = createComposeRule()

    @Test fun allShelvesReserveTheSameTextHeight() {
        compose.setContent {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                PhoneShelfCard("HD", "", Modifier.testTag("favorite"), {}) {}
                PhoneShelfCard("Первый канал\nВторая строка", "Кино\nПрограмма передач на сегодня",
                    Modifier.testTag("recent"), {}) {}
                PhoneShelfCard("Сериалы", "SMB · 服务器", Modifier.testTag("folder"), {}) {}
            }
        }
        val heights = listOf("favorite", "recent", "folder").map {
            compose.onNodeWithTag(it).fetchSemanticsNode().size.height
        }
        check(heights.first() > 0)
        assertEquals(heights.toString(), 1, heights.distinct().size)
    }
}
