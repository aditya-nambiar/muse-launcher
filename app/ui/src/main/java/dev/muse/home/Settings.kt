package dev.muse.home

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

private fun JSONArray.strings() = List(length()) { getString(it) }.distinct()
private fun <T> JSONArray.items(read: (JSONObject) -> T) = List(length()) { read(getJSONObject(it)) }

class Settings(ctx: Context) {
    private val prefs = ctx.getSharedPreferences("muse_home_v1", Context.MODE_PRIVATE)
    var dock = listOf<String>()
    var groups = listOf<Group>()
    var spaces = listOf<Space>()
    var showIcons = true
    var demo = true
    var pending = true
    var museId = ""
    var voiceShortcut = ""
    var loaded = false

    fun load(apps: List<AppEntry>) {
        if (loaded) return
        fun find(vararg names: String) = names.mapNotNull { label ->
            apps.firstOrNull { it.personal && it.title.equals(label,true) }?.id
        }.distinct()
        dock = find("Phone","WhatsApp","Messages","Tesla")
        groups = listOf(
            Group("Health","HeartPulse",find("Hevy","Fitbit","Oura","MyFitnessPal","Samsung Health","Strava")),
            Group("AI","Orbit",find("ChatGPT","Claude","Gemini","Perplexity","Copilot","Grok")),
            Group("Mind","BookOpen",find("Kindle","Audible","Headspace","Readwise","Calm","Pocket Casts")),
            Group("Life","LayoutGrid",find("Maps","Calendar","Gmail","Camera","Chrome","Tesla"))
        )
        prefs.getString("config", null)?.let { json ->
            runCatching {
                val o = JSONObject(json)
                dock = o.getJSONArray("dock").strings().take(MAX_PINS)
                groups = o.getJSONArray("groups").items {
                    Group(it.getString("name"),it.getString("icon"),it.getJSONArray("ids").strings())
                }
                spaces = o.getJSONArray("spaces").items {
                    Space(it.getString("name"),it.getString("icon"),it.getString("url"))
                }.filter { validSpace(it.url) }.take(MAX_PINS)
                showIcons = o.optBoolean("icons",true)
                demo = o.optBoolean("demo",true)
                pending = o.optBoolean("pending",true)
                museId = o.optString("muse","")
                voiceShortcut = o.optString("voice","")
            }
        }
        loaded = true
    }

    fun save() {
        check(loaded)
        val obj = JSONObject()
            .put("dock",JSONArray(dock))
            .put("groups",JSONArray(groups.map {
                JSONObject().put("name",it.name).put("icon",it.icon).put("ids",JSONArray(it.ids))
            }))
            .put("spaces",JSONArray(spaces.map {
                JSONObject().put("name",it.name).put("icon",it.icon).put("url",it.url)
            }))
            .put("icons",showIcons).put("demo",demo).put("pending",pending)
            .put("muse",museId).put("voice",voiceShortcut)
        prefs.edit().putString("config",obj.toString()).apply()
    }
}
