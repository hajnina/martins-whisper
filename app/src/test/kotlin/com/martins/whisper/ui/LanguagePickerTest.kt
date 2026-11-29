package com.martins.whisper.ui

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.martins.whisper.ui.components.LanguagePickerContent
import com.martins.whisper.ui.theme.MartinsWhisperTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class LanguagePickerTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `search narrows the list and the choice is reported`() {
        var chosen: String? = null
        compose.setContent {
            MartinsWhisperTheme { LanguagePickerContent(selected = "en", onSelect = { chosen = it }) }
        }

        compose.onNode(hasSetTextAction()).performTextInput("Czech")
        compose.waitForIdle()
        compose.onAllNodesWithText("(cs)", substring = true).assertCountEquals(1)
        compose.onAllNodesWithText("(en)", substring = true).assertCountEquals(0)
        compose.onNodeWithText("(cs)", substring = true).performClick()

        assertEquals("cs", chosen)
    }

    @Test
    fun `auto detect is offered`() {
        var chosen: String? = null
        compose.setContent {
            MartinsWhisperTheme { LanguagePickerContent(selected = "en", onSelect = { chosen = it }) }
        }
        compose.onNodeWithText("Auto detect").performClick()
        assertEquals("auto", chosen)
    }
}
