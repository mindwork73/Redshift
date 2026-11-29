package ru.redpillcloud.redshift

import ru.redpillcloud.redshift.ui.UiText
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * UiText is the only string dictionary and has no fallback table any more: an unknown key is
 * rendered as the raw key. This test scans the production sources for every key passed to
 * `t("…")`, `UiText.get("…")` or `UiText.format("…")`, plus the keys handed over indirectly
 * (tab labels, onboarding slides), and checks that each one exists and has `en` and `ru`.
 */
class UiTextKeysTest {

    private val sourceRoot = listOf("src/main/java", "app/src/main/java")
        .map(::File)
        .first { it.isDirectory }

    private val sources: List<File> =
        sourceRoot.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()

    private val callRegex = Regex("""\b(?:t|UiText\.get|UiText\.format)\(\s*"([a-z0-9_]+)"""")
    private val indirectKeyRegex = Regex(""""(nav_[a-z]+|onboarding_\d+_(?:title|desc))"""")

    private fun usedKeys(): Set<String> = sources.flatMap { file ->
        val text = file.readText()
        callRegex.findAll(text).map { it.groupValues[1] } +
            indirectKeyRegex.findAll(text).map { it.groupValues[1] }
    }.toSet()

    @Test
    fun everyKeyUsedInCodeExistsInTheDictionary() {
        val used = usedKeys()
        assertTrue("key scan found too few keys — regex or source root broken", used.size > 50)
        val missing = used - UiText.keys
        assertTrue("keys used in code but missing from UiText: $missing", missing.isEmpty())
    }

    @Test
    fun everyEntryHasEnglishAndRussian() {
        val uiText = sources.first { it.name == "UiText.kt" }.readText()
        val entry = Regex("""^\s*"([a-z0-9_]+)" to mapOf\(""", RegexOption.MULTILINE)
        val broken = mutableListOf<String>()
        entry.findAll(uiText).forEach { m ->
            var depth = 1
            var i = m.range.last + 1
            while (depth > 0 && i < uiText.length) {
                when (uiText[i]) { '(' -> depth++; ')' -> depth-- }
                i++
            }
            val body = uiText.substring(m.range.last + 1, i)
            if (!body.contains("\"en\" to") || !body.contains("\"ru\" to")) broken += m.groupValues[1]
        }
        assertTrue("entries without en/ru: $broken", broken.isEmpty())
    }
}
