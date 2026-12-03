package com.example.sightbuddy.core.language

import com.example.sightbuddy.core.LanguageStore
import com.example.sightbuddy.core.OpenAiTransport
import com.example.sightbuddy.features.vision.COCO_OBJECTS
import com.example.sightbuddy.features.vision.CocoNames
import com.example.sightbuddy.features.vision.ObjectCommandResolver
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

/**
 * What a language needs before it ships (2.5.0): run
 * for every pack in [Languages.ALL], so a new language is checked the moment
 * it is added there. A failure names the language and what is missing.
 */
class EveryLanguageIsCompleteTest {

    private val savedLocale: Locale = Locale.getDefault()

    @After
    fun restoreLocale() = Locale.setDefault(savedLocale)

    /** `app/src/main/res`: Gradle runs unit tests in the module's folder. */
    private val res: File = listOf(File("src/main/res"), File("app/src/main/res")).first { it.isDirectory }

    private fun valuesDir(tag: String) = if (tag == "en") "values" else "values-$tag"

    /** The language's text resources, every values file in its folder. */
    private class Texts(
        /** "string/name" and "string-array/name#0" -> the placeholders it carries. */
        val texts: Map<String, List<String>>,
        /** Plural name -> quantity ("one", "few") -> the placeholders it carries. */
        val plurals: Map<String, Map<String, List<String>>>,
    )

    private fun texts(tag: String): Texts {
        val dir = File(res, valuesDir(tag))
        assertTrue("$tag: no ${dir.path}/strings.xml", File(dir, "strings.xml").isFile)
        val texts = mutableMapOf<String, List<String>>()
        val plurals = mutableMapOf<String, Map<String, List<String>>>()
        for (file in dir.listFiles { f -> f.name.endsWith(".xml") }.orEmpty()) {
            val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
            fun elements(parent: org.w3c.dom.Node, name: String): List<Element> {
                val nodes = (parent as? Element)?.getElementsByTagName(name)
                    ?: (parent as org.w3c.dom.Document).getElementsByTagName(name)
                return (0 until nodes.length).map { nodes.item(it) as Element }
                    .filter { it.getAttribute("translatable") != "false" }
            }
            elements(doc, "string").forEach { texts["string/${it.getAttribute("name")}"] = placeholders(it.textContent) }
            elements(doc, "string-array").forEach { array ->
                elements(array, "item").forEachIndexed { i, item ->
                    texts["string-array/${array.getAttribute("name")}#$i"] = placeholders(item.textContent)
                }
            }
            elements(doc, "plurals").forEach { plural ->
                plurals[plural.getAttribute("name")] = elements(plural, "item")
                    .associate { it.getAttribute("quantity") to placeholders(it.textContent) }
            }
        }
        return Texts(texts, plurals)
    }

    /**
     * The placeholders in [text]: numbered ones ("%1\$s") once each, as a
     * translation may use one twice; unnumbered ones ("%s") each time, in order.
     */
    private fun placeholders(text: String): List<String> {
        val all = PLACEHOLDER.findAll(text).map { it.value }.toList()
        return all.filter { '$' in it }.distinct().sorted() + all.filter { '$' !in it }
    }

    @Test
    fun `every language has every string, with the same placeholders`() {
        val base = texts("en").texts
        for (language in Languages.ALL) {
            if (language.tag == "en") continue
            val own = texts(language.tag).texts
            assertEquals("${language.tag}: strings missing", emptySet<String>(), base.keys - own.keys)
            assertEquals("${language.tag}: strings English does not have", emptySet<String>(), own.keys - base.keys)
            val wrong = base.filter { (name, placeholders) -> own[name] != placeholders }.keys
            assertEquals("${language.tag}: placeholders (%1\$s, %2\$d) differ from English", emptySet<String>(), wrong)
        }
    }

    @Test
    fun `every plural has the forms its language needs, with the same placeholders`() {
        val base = texts("en").plurals
        for (language in Languages.ALL) {
            val needed = PLURAL_FORMS[language.tag]
            assertTrue(
                "${language.tag}: add its plural forms to PLURAL_FORMS (Unicode CLDR plural rules, " +
                    "the forms Android picks from: zero, one, two, few, many, other)",
                needed != null,
            )
            val own = texts(language.tag).plurals
            assertEquals("${language.tag}: plurals missing or extra", base.keys, own.keys)
            for ((name, forms) in own) {
                assertEquals("${language.tag}: $name's forms", needed, forms.keys)
                val expected = base.getValue(name).getValue("other")
                forms.forEach { (form, placeholders) ->
                    assertEquals("${language.tag}: $name ($form) placeholders", expected, placeholders)
                }
            }
        }
    }

    @Test
    fun `the packs are one list, with one tag each`() {
        val tags = Languages.ALL.map { it.tag }
        assertEquals("tags repeat", tags.distinct(), tags)
        assertEquals(tags, LanguageStore.SUPPORTED)
        assertEquals("English names repeat", tags.size, Languages.ALL.map { it.englishName }.distinct().size)
        for (language in Languages.ALL) {
            assertTrue("${language.tag}: no English name", language.englishName.isNotBlank())
            assertTrue("${language.tag}: no \"read original\"", language.readOriginal.all { it.isNotBlank() } && language.readOriginal.isNotEmpty())
            assertTrue("${language.tag}: legal links", language.privacyPolicyUrl.startsWith("https://") && language.termsOfUseUrl.startsWith("https://"))
        }
    }

    @Test
    fun `every language's resources go into the app`() {
        // localeFilters in app/build.gradle.kts keeps only the listed
        // languages' resources: a language missing there shows English.
        val gradle = File(res, "../../../build.gradle.kts").readText()
        val filters = Regex("localeFilters \\+= listOf\\(([^)]*)\\)").find(gradle)
            ?.groupValues?.get(1)?.split(',')?.map { it.trim().trim('"') }?.toSet()
        assertEquals(Languages.ALL.map { it.tag }.toSet(), filters)
    }

    @Test
    fun `every object has a name in every language, and that name finds it`() = runBlocking {
        val resolver = ObjectCommandResolver(transport = OpenAiTransport(apiKeyProvider = { "" }))
        for (language in Languages.ALL) {
            Locale.setDefault(Locale.forLanguageTag(language.tag))
            val unnamed = COCO_OBJECTS.filter { CocoNames.displayName(it).isBlank() }
            assertEquals("${language.tag}: objects with no name", emptyList<String>(), unnamed)
            if (language.tag != "en") {
                // A name missing from the table shows the English label: only
                // the names listed as spelled the same ("pizza") may.
                val english = COCO_OBJECTS.filter { CocoNames.displayName(it) == it }.toSet()
                assertEquals(
                    "${language.tag}: objects still in English (a name missing, or add it to sameAsEnglish)",
                    language.objects.sameAsEnglish, english,
                )
            }
            val lost = COCO_OBJECTS.filter { label ->
                val result = resolver.resolve(CocoNames.displayName(label), llmEnabled = false)
                result !is ObjectCommandResolver.ResolveResult.Activate || result.item != label
            }
            assertEquals("${language.tag}: names that do not find their object", emptyList<String>(), lost)
        }
    }

    private companion object {
        val PLACEHOLDER = Regex("%(\\d+\\$)?[a-zA-Z]")

        /**
         * The plural forms each language's grammar uses (Unicode CLDR plural
         * rules): a new language adds its row here, and each of its plurals
         * must have exactly these.
         */
        val PLURAL_FORMS = mapOf(
            "en" to setOf("one", "other"),
            "fi" to setOf("one", "other"),
            "pl" to setOf("one", "few", "many", "other"),
        )
    }
}
