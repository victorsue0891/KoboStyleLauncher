package org.kobostyle.launcher.topics

import org.kobostyle.launcher.data.db.Book
import org.kobostyle.launcher.librarian.AiPreferences
import org.kobostyle.launcher.librarian.KeyVault
import org.kobostyle.launcher.spirits.*

class TopicAiService(private val prefs: AiPreferences, private val vault: KeyVault,
    private val settings: SpiritSettings, private val gateway: OpenAiGateway,
    private val connected: () -> Boolean, private val confirm: suspend (CostPreview) -> Boolean) {
    private fun check(web: Boolean) {
        if (!prefs.config().enabled || !settings.enabled || !(if (web) settings.paidTopicWeb else settings.paidTopics)) throw GateFailure("disabled")
        if (!vault.exists()) throw GateFailure("no_key")
        if (!connected()) throw GateFailure("offline")
        if (web && prefs.config().model != TopicWeb.MODEL) throw GateFailure("web_model")
    }
    suspend fun expand(query: String): List<String> {
        check(false)
        val response = gateway.send("topic", TopicAi.request(query, prefs.config().model), { vault.read() }, confirm)
        if (response.code !in 200..299) throw GateFailure(if (response.code == 401) "authentication" else "http")
        return TopicAi.parse(response.body)
    }
    fun autoReady(): Boolean = settings.autoTopicWeb && !settings.stopped && runCatching { check(true) }.isSuccess
    suspend fun automaticResearch(query: String, book: Book): TopicWebAnswer {
        if (!autoReady()) throw GateFailure("disabled")
        return researchInternal(query, book, true)
    }
    suspend fun research(query: String, book: Book): TopicWebAnswer = researchInternal(query, book, false)
    private suspend fun researchInternal(query: String, book: Book, automatic: Boolean): TopicWebAnswer {
        check(true)
        val consent: suspend (CostPreview) -> Boolean = if (automatic) { _ -> autoReady() } else confirm
        val response = gateway.send("topic_web", TopicWeb.request(query, book), {
            if (automatic && !autoReady()) throw GateFailure("settings_changed")
            vault.read()
        }, consent)
        if (response.code !in 200..299) throw GateFailure(if (response.code == 401) "authentication" else "http")
        return try { TopicWeb.parse(response.body) } catch (e: TopicWebFailure) { throw GateFailure(e.code) }
    }
}
