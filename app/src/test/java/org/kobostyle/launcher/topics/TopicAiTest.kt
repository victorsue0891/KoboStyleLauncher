package org.kobostyle.launcher.topics

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.kobostyle.launcher.data.db.Book
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

fun topicFixture() = Book("fixture", "content://private/never-upload", "secret-source", "secret-path", "合成書", "合成作者", "application/epub+zip", 1, 100,
    displayName = "[小說]-看不出主題的書-合成作者.epub")
fun webFixture(): JSONObject {
    val citation = JSONObject().put("type", "url_citation").put("title", "合成來源").put("url", "https://example.org/book").put("start_index", 0).put("end_index", 2)
    val text = JSONObject().put("type", "output_text").put("text", "來源描述為太空冒險，可能與科幻相關；仍需核對作者與版本。")
        .put("annotations", JSONArray().put(citation))
    val message = JSONObject().put("type", "message").put("role", "assistant").put("content", JSONArray().put(text))
    return JSONObject().put("status", "completed").put("output", JSONArray()
        .put(JSONObject().put("type", "web_search_call").put("status", "completed")).put(message))
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30])
class TopicAiTest {
    @Test fun structuredResearchHasStrictIdentityAndPlacementAndLegacyDoesNotPromote() {
        fun response(identity: String, section: String) = webFixture().apply {
            getJSONArray("output").getJSONObject(1).getJSONArray("content").getJSONObject(0).put("text",
                JSONObject().put("identity", identity).put("section", section).put("reason", "來源支持這是科幻評論，仍需核對版本。").toString())
        }.toString()
        val answer = TopicWeb.parse(response("match", "context"))
        assertEquals("match" to "context", TopicWeb.assessment(answer.assessment))
        assertEquals(1, answer.sources.size)
        assertEquals("", TopicWeb.parse(webFixture().toString()).assessment)
        assertThrows(Exception::class.java) { TopicWeb.parse(response("invented", "works")) }
        assertThrows(Exception::class.java) { TopicWeb.parse(response("match", "execute")) }
    }
    @Test fun compactCitationsKeepMappingAndDoNotHideUnverifiedLinks() {
        val sources = listOf(TopicSource("書目", "https://example.org/wiki/Book_(novel)?utm_source=openai"),
            TopicSource("作者", "https://example.org/author"))
        val original = "科幻 ([書目](${sources[0].url}))；[作者](${sources[1].url})；[重引](${sources[0].url})。" +
            "[未知](https://other.example/book) [錯誤](javascript:alert(1))"
        assertEquals("科幻 ([來源 1])；[來源 2]；[來源 1]。[未知](https://other.example/book) [錯誤](javascript:alert(1))",
            TopicWeb.displayText(original, sources))
        assertEquals(original, TopicWeb.displayText(original, emptyList()))
        assertTrue(original.contains(sources[0].url))
    }
    private fun terms(payload: String): String = JSONObject().put("status", "completed").put("output", JSONArray().put(
        JSONObject().put("type", "message").put("role", "assistant").put("content", JSONArray().put(
            JSONObject().put("type", "output_text").put("text", payload))))).toString()
    @Test fun expansionIsBoundedVocabularyAndNoToolsOrCatalog() {
        val request = JSONObject(TopicAi.request("價值投資", "test"))
        assertFalse(request.has("tools")); assertFalse(request.getBoolean("store")); assertEquals(300, request.getInt("max_output_tokens"))
        assertEquals(listOf("價值投資", "value investing"), TopicAi.parse(terms("""{"terms":["價值投資","value investing","VALUE INVESTING"]}""")))
        for (bad in listOf("""{"terms":["https://example.org"]}""", """{"terms":[1]}""", """{"terms":[],"books":["invented"]}""",
            "{\"terms\":[\"${"長".repeat(33)}\"]}")) assertThrows(Exception::class.java) { TopicAi.parse(terms(bad)) }
    }
    @Test fun webRequestOnlyDisclosesSelectedBookAndTopicWithOneSearchLimit() {
        val request = JSONObject(TopicWeb.request("科幻小說", topicFixture()))
        assertEquals(1, request.getInt("max_tool_calls")); assertEquals("required", request.getString("tool_choice"))
        assertEquals("web_search", request.getJSONArray("tools").getJSONObject(0).getString("type"))
        assertEquals(900, request.getInt("max_output_tokens")); assertFalse(request.getBoolean("store"))
        val data = JSONObject(request.getString("input"))
        assertEquals(setOf("title", "author", "topic"), data.keys().asSequence().toSet())
        assertEquals("看不出主題的書", data.getString("title"))
        assertFalse(request.toString().contains("secret")); assertFalse(request.toString().contains("content://"))
    }
    @Test fun researchRequiresActualSearchAndCitationsAndRejectsUnsafeLinks() {
        val result = TopicWeb.parse(webFixture().toString())
        assertEquals(1, result.sources.size); assertEquals(result.sources, TopicWeb.sources(TopicWeb.encode(result.sources)))
        val noSearch = webFixture().apply { getJSONArray("output").remove(0) }
        val extraSearch = webFixture().apply { getJSONArray("output").put(JSONObject().put("type", "web_search_call").put("status", "completed")) }
        for (bad in listOf(noSearch, extraSearch, webFixture().put("status", "incomplete"))) assertThrows(Exception::class.java) { TopicWeb.parse(bad.toString()) }
        for (url in listOf("javascript:alert(1)", "file:///data/private", "content://private/book", "http://example.org", "https://127.0.0.1", "https://secret@example.org", "https://device.local", "https://[::1]")) assertFalse(url, TopicWeb.safeUrl(url))
        assertTrue(TopicWeb.safeUrl("https://publisher.example/book?id=123"))
    }
    @Test fun missingOrUnsafeCitationsDiscardUnsupportedClaimsAndKeepUncertain() {
        for (annotations in listOf(JSONArray(), JSONArray().put(JSONObject().put("type", "url_citation").put("url", "http://untrusted.example/book")))) {
            for (payload in listOf("Unsupported private claim", """{"identity":"match","section":"works","reason":"Unsupported private claim"}""")) {
                val response = webFixture().apply {
                    getJSONArray("output").getJSONObject(1).getJSONArray("content").getJSONObject(0)
                        .put("text", payload).put("annotations", annotations)
                }
                val answer = TopicWeb.parse(response.toString())
                assertTrue(answer.sources.isEmpty())
                assertEquals("uncertain" to "uncertain", TopicWeb.assessment(answer.assessment))
                assertFalse(answer.text.contains("Unsupported"))
                assertTrue(answer.text.contains("沒有取得可核對"))
            }
        }
    }
    @Test fun exactFencedJsonIsAcceptedButMalformedAssessmentStillFailsWithoutCitations() {
        fun response(payload: String) = webFixture().apply {
            getJSONArray("output").getJSONObject(1).getJSONArray("content").getJSONObject(0).put("text", payload)
        }
        val json = """{"identity":"match","section":"context","reason":"合成評論"}"""
        assertEquals("match" to "context", TopicWeb.assessment(TopicWeb.parse(response("```json\n$json\n```").toString()).assessment))
        for (payload in listOf("```json\n$json\n``` trailing", "{\"identity\":12}", json.replace("合成評論", "").replace("context", "invalid"))) {
            val wire = response(payload).apply { getJSONArray("output").getJSONObject(1).getJSONArray("content").getJSONObject(0).remove("annotations") }
            assertEquals("web_assessment", assertThrows(TopicWebFailure::class.java) { TopicWeb.parse(wire.toString()) }.code)
        }
    }
    @Test fun fixedFailureCodesDistinguishProviderProblemsWithoutLeakingPayload() {
        val cases = listOf(
            "web_format" to "private malformed response",
            "web_incomplete" to webFixture().put("status", "incomplete").toString(),
            "web_search" to webFixture().apply { getJSONArray("output").remove(0) }.toString(),
            "web_refusal" to webFixture().apply {
                getJSONArray("output").getJSONObject(1).getJSONArray("content").getJSONObject(0)
                    .put("type", "refusal").put("refusal", "private refusal")
            }.toString())
        for ((code, body) in cases) {
            val error = assertThrows(TopicWebFailure::class.java) { TopicWeb.parse(body) }
            assertEquals(code, error.code); assertEquals(code, error.message); assertNull(error.cause)
        }
    }
}
