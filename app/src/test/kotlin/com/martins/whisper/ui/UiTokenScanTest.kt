package com.martins.whisper.ui

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The design rule made executable: outside ui/theme, screens use theme tokens only. No literal
 * colours, no literal dp/sp values, no tween animations (springs come from the motion scheme).
 */
class UiTokenScanTest {

    private val root = listOf("src/main/kotlin/com/martins/whisper", "app/src/main/kotlin/com/martins/whisper")
        .map(::File).first { it.isDirectory }

    private fun screens(): List<File> =
        listOf("ui", "onboarding").map { File(root, it) }
            .flatMap { it.walkTopDown().filter { f -> f.extension == "kt" }.toList() }
            .filterNot { it.invariantSeparatorsPath.contains("/ui/theme/") }
            .plus(File(root, "MainActivity.kt"))

    private fun offenders(pattern: Regex): List<String> = screens().flatMap { file ->
        file.readLines().mapIndexedNotNull { i, line ->
            val code = line.substringBefore("//")
            if (pattern.containsMatchIn(code)) "${file.name}:${i + 1}: ${line.trim()}" else null
        }
    }

    @Test
    fun `scan finds the screen sources`() {
        assertTrue(screens().size > 8)
    }

    @Test
    fun `no literal colours outside the theme`() {
        val found = offenders(Regex("""Color\(0x|Color\.(Red|Green|Blue|White|Black|Gray|Yellow)|Color\.parseColor"""))
        assertTrue("literal colours: $found", found.isEmpty())
    }

    @Test
    fun `no literal dp or sp outside the theme`() {
        val found = offenders(Regex("""\d\.(dp|sp)\b|\d+\s*\.dp"""))
        assertTrue("literal sizes: $found", found.isEmpty())
    }

    @Test
    fun `no tween animations`() {
        val found = offenders(Regex("""\btween\s*\("""))
        assertTrue("tweens: $found", found.isEmpty())
    }
}
