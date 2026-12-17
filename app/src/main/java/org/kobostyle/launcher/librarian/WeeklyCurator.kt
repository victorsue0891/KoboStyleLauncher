package org.kobostyle.launcher.librarian

import android.content.SharedPreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import org.json.JSONArray
import org.json.JSONObject
import org.kobostyle.launcher.topics.TopicAi
import org.kobostyle.launcher.topics.TopicRules
import org.kobostyle.launcher.spirits.*

data class Exhibition(val title: String, val themes: List<String>)

/** Only the application's public vocabulary and aggregate counts cross the network. */
class WeeklyCurator(private val cache: SharedPreferences, private val settings: SpiritSettings,
    private val gateway: OpenAiGateway, private val config: () -> AiConfig,
    private val vault: KeyVault, private val connected: () -> Boolean) {
    private fun ready() = settings.enabled && settings.weeklyCuration && !settings.stopped &&
        config().enabled && connected() && vault.exists()
    fun connected() = connected.invoke()
    suspend fun find(query: String, allowNetwork: Boolean = true): List<String>? {
        val model = config().model
        val key = "terms_" + digest(model + "|" + TopicRules.normalize(query))
        cache.getString(key, null)?.let { return it.lines().filter(String::isNotBlank) }
        fun allowed() = settings.enabled && settings.autoFind && !settings.stopped && config().enabled &&
            connected() && config().model == model && vault.exists()
        if (!allowNetwork || !allowed()) return null
        val response = try {
            gateway.send("find", TopicAi.request(query, model), {
                if (!allowed()) throw GateFailure("settings_changed")
                vault.read()
            }, { allowed() }, "find-" + java.time.LocalDate.now() + "-" + key)
        } catch (e: TimeoutCancellationException) { throw GateFailure("timeout") }
        catch (e: GateFailure) { if (e.reason == "duplicate") return null else throw e }
        if (response.code !in 200..299) throw GateFailure("http")
        val terms = TopicAi.parse(response.body)
        val edit = cache.edit()
        cache.all.keys.filter { it.startsWith("terms_") }.drop(39).forEach { edit.remove(it) }
        edit.putString(key, terms.joinToString("\n")).apply()
        return terms
    }
    fun saved(week: Long, groups: List<ShelfGroup>): Exhibition? {
        if (cache.getLong("edition", Long.MIN_VALUE) != week) return null
        return runCatching {
            validate(StrictJson.obj(cache.getString("plan", "")!!), groups.map { it.title }.toSet())
        }.getOrNull()
    }
    suspend fun curate(week: Long, groups: List<ShelfGroup>): Exhibition? {
        saved(week, groups)?.let { return it }
        val choices = groups.filter { it.title in Discovery.vocabulary }.associate { it.title to it.books.size }
        if (choices.size < 2 || !ready()) return null
        val model = config().model
        // A deterministic ledger ID prevents billing twice across process death or cancellation.
        val response = try {
            gateway.send("curate", request(model, choices), {
                if (!ready() || config().model != model) throw GateFailure("settings_changed")
                vault.read()
            }, { ready() }, "curation-week-" + week)
        } catch (e: TimeoutCancellationException) { throw GateFailure("timeout") }
        catch (e: CancellationException) { throw e }
        catch (e: GateFailure) { if (e.reason == "duplicate") return null else throw e }
        if (response.code !in 200..299) throw GateFailure("http")
        val envelope = StrictJson.obj(response.body)
        require(envelope.getString("status") == "completed" && envelope.isNull("error"))
        val output = envelope.getJSONArray("output")
        val m = (0 until output.length()).map { output.getJSONObject(it) }.filter { it.optString("type") != "reasoning" }.single()
        require(m.getString("type") == "message" && m.getString("role") == "assistant")
        val content = m.getJSONArray("content")
        require(content.length() == 1 && content.getJSONObject(0).getString("type") == "output_text")
        val payload = StrictJson.obj(content.getJSONObject(0).getString("text"))
        val result = validate(payload, choices.keys)
        check(cache.edit().putLong("edition", week).putString("plan", payload.toString()).commit())
        return result
    }
    companion object {
        fun validate(payload: JSONObject, choices: Set<String>): Exhibition {
            require(payload.keys().asSequence().toSet() == setOf("title","themes"))
            val title = payload.get("title") as String
            require(title.matches(Regex("[\\p{IsHan}A-Za-z0-9 ，、？「」與·]{2,20}")) && title.isNotBlank())
            val themes = payload.getJSONArray("themes")
            require(themes.length() == 2)
            val labels = List(2) { themes.get(it) as String }
            require(labels.distinct().size == 2 && labels.all { it in choices && it in Discovery.vocabulary })
            return Exhibition(title, labels)
        }
        fun request(model: String, choices: Map<String,Int>): String {
            require(choices.size >= 2 && choices.all { it.key in Discovery.vocabulary && it.value >= 2 })
            val names = JSONObject().put("type","array").put("minItems",2).put("maxItems",2)
                .put("items",JSONObject().put("type","string").put("enum",JSONArray(choices.keys.toList())))
            val properties = JSONObject().put("title",JSONObject().put("type","string").put("maxLength",20)).put("themes",names)
            val schema = JSONObject().put("type","object").put("properties",properties).put("additionalProperties",false)
                .put("required",JSONArray(listOf("title","themes")))
            val format = JSONObject().put("type","json_schema").put("name","weekly_exhibition").put("strict",true).put("schema",schema)
            return JSONObject().put("model",model).put("max_output_tokens",240).put("store",false).put("stream",false)
                .put("instructions","你是圖書館策展人。從這份主題與本數中選出兩個不同且有巧妙關聯的主題，原樣放入 themes。取一個 2 到 20 字的繁體中文書展名稱，只用中文字，不寫本數、書名或作者。")
                .put("input",JSONObject(choices).toString()).put("text",JSONObject().put("format",format)).toString()
        }
    }
}
