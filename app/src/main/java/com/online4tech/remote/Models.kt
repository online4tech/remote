package com.online4tech.remote

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class Receiver(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val host: String,
    val port: Int = 23,
    val user: String = "root",
    val password: String = ""
)

data class SavedCommand(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val command: String,
    val pinned: Boolean = false
)

data class AppSettings(
    /** Tailscale auth key (use an ephemeral, tagged key). Ignored when [keyEndpoint] is set. */
    val authKey: String = "",
    /** Optional HTTPS endpoint (e.g. a Cloudflare Worker) that returns {"authkey":"tskey-..."} */
    val keyEndpoint: String = "",
    val tsVersion: String = "1.82.0",
    val hostPrefix: String = "o4t",
    /** Use tailscaled --tun=userspace-networking (for boxes without /dev/net/tun). */
    val userspace: Boolean = false,
    val fontSize: Int = 13
)

class Store(context: Context) {
    private val p = context.getSharedPreferences("o4t_store", Context.MODE_PRIVATE)

    fun loadReceivers(): List<Receiver> = runCatching {
        val a = JSONArray(p.getString("receivers", "[]"))
        (0 until a.length()).map {
            val o = a.getJSONObject(it)
            Receiver(
                o.getString("id"), o.getString("name"), o.getString("host"),
                o.optInt("port", 23), o.optString("user", "root"), o.optString("password", "")
            )
        }
    }.getOrDefault(emptyList())

    fun saveReceivers(list: List<Receiver>) {
        val a = JSONArray()
        list.forEach {
            a.put(JSONObject().put("id", it.id).put("name", it.name).put("host", it.host)
                .put("port", it.port).put("user", it.user).put("password", it.password))
        }
        p.edit().putString("receivers", a.toString()).apply()
    }

    fun selectedId(): String? = p.getString("selected", null)
    fun saveSelected(id: String?) { p.edit().putString("selected", id).apply() }

    fun loadCommands(): List<SavedCommand> {
        val raw = p.getString("commands", null)
        if (raw == null) return listOf(
            SavedCommand(title = "reboot", command = "reboot", pinned = true),
            SavedCommand(title = "killall -9 enigma2", command = "killall -9 enigma2", pinned = true),
            SavedCommand(title = "Free space", command = "df -h"),
            SavedCommand(title = "Process list", command = "ps | head -n 30")
        )
        return runCatching {
            val a = JSONArray(raw)
            (0 until a.length()).map {
                val o = a.getJSONObject(it)
                SavedCommand(o.getString("id"), o.getString("title"), o.getString("command"), o.optBoolean("pinned"))
            }
        }.getOrDefault(emptyList())
    }

    fun saveCommands(list: List<SavedCommand>) {
        val a = JSONArray()
        list.forEach {
            a.put(JSONObject().put("id", it.id).put("title", it.title)
                .put("command", it.command).put("pinned", it.pinned))
        }
        p.edit().putString("commands", a.toString()).apply()
    }

    fun loadSettings(): AppSettings = AppSettings(
        authKey = p.getString("authKey", "") ?: "",
        keyEndpoint = p.getString("keyEndpoint", "") ?: "",
        tsVersion = p.getString("tsVersion", "1.82.0") ?: "1.82.0",
        hostPrefix = p.getString("hostPrefix", "o4t") ?: "o4t",
        userspace = p.getBoolean("userspace", false),
        fontSize = p.getInt("fontSize", 13)
    )

    fun saveSettings(s: AppSettings) {
        p.edit().putString("authKey", s.authKey).putString("keyEndpoint", s.keyEndpoint)
            .putString("tsVersion", s.tsVersion).putString("hostPrefix", s.hostPrefix)
            .putBoolean("userspace", s.userspace).putInt("fontSize", s.fontSize).apply()
    }
}
