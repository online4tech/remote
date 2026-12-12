package com.online4tech.remote

import android.content.Context
import android.net.ConnectivityManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import java.net.URLEncoder
import android.util.Base64
import java.net.HttpURLConnection

data class Channel(val name: String, val ref: String)
data class Bouquet(val name: String, val channels: List<Channel>)

object Net {

    /** Finds hosts with port 23 open on the phone's /24 Wi-Fi subnet. */
    suspend fun scanTelnet(context: Context): List<String> = withContext(Dispatchers.IO) {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val lp = cm.getLinkProperties(cm.activeNetwork) ?: return@withContext emptyList()
        val me = lp.linkAddresses.map { it.address }.filterIsInstance<Inet4Address>()
            .firstOrNull { !it.isLoopbackAddress } ?: return@withContext emptyList()
        val parts = me.hostAddress!!.split(".")
        val base = parts.take(3).joinToString(".")
        coroutineScope {
            (1..254).map { i ->
                async(Dispatchers.IO) {
                    val ip = "$base.$i"
                    if (ip == me.hostAddress) null else try {
                        Socket().use { it.connect(InetSocketAddress(ip, 23), 400) }
                        ip
                    } catch (_: Exception) { null }
                }
            }.awaitAll().filterNotNull()
        }
    }

    private fun open(url: String, r: Receiver?, timeout: Int = 8000): HttpURLConnection {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = timeout
        c.readTimeout = timeout
        if (r != null && r.password.isNotEmpty()) {
            val token = Base64.encodeToString("${r.user}:${r.password}".toByteArray(), Base64.NO_WRAP)
            c.setRequestProperty("Authorization", "Basic $token")
        }
        return c
    }

    /** OpenWebIf screenshot (port 80). */
    suspend fun screenshot(r: Receiver): ByteArray = withContext(Dispatchers.IO) {
        val c = open("http://${r.host}/grab?format=jpg&r=1280&v=", r, 15000)
        try { c.inputStream.readBytes() } finally { c.disconnect() }
    }

    /** OpenWebIf bouquets + channels. */
    suspend fun channels(r: Receiver): List<Bouquet> = withContext(Dispatchers.IO) {
        val c = open("http://${r.host}/api/getallservices", r, 15000)
        val text = try { c.inputStream.bufferedReader().readText() } finally { c.disconnect() }
        val arr = JSONObject(text).getJSONArray("services")
        (0 until arr.length()).map { i ->
            val b = arr.getJSONObject(i)
            val subs = b.optJSONArray("subservices")
            Bouquet(
                b.optString("servicename"),
                if (subs == null) emptyList() else (0 until subs.length()).mapNotNull { j ->
                    val s = subs.getJSONObject(j)
                    val ref = s.optString("servicereference")
                    if (ref.isEmpty() || s.optString("servicename").isEmpty()) null
                    else Channel(s.optString("servicename"), ref)
                }
            )
        }.filter { it.channels.isNotEmpty() }
    }

    suspend fun zap(r: Receiver, ref: String) = withContext(Dispatchers.IO) {
        val c = open("http://${r.host}/api/zap?sRef=" + URLEncoder.encode(ref, "UTF-8"), r)
        try { c.inputStream.readBytes() } finally { c.disconnect() }
    }

    /** Fetches a short-lived Tailscale auth key from the technician's own endpoint. */
    suspend fun fetchKey(endpoint: String): String = withContext(Dispatchers.IO) {
        require(endpoint.startsWith("https://")) { "endpoint لازم يبدأ بـ https://" }
        val c = open(endpoint, null, 10000)
        val text = try { c.inputStream.bufferedReader().readText() } finally { c.disconnect() }
        JSONObject(text).getString("authkey")
    }

    /** Current service reference from OpenWebIf. */
    suspend fun currentRef(r: Receiver): String = withContext(Dispatchers.IO) {
        val c = open("http://${r.host}/api/getcurrent", r)
        val text = try { c.inputStream.bufferedReader().readText() } finally { c.disconnect() }
        JSONObject(text).getJSONObject("info").getString("ref")
    }

    /** Opens the receiver's live TS stream (port 8001) for the given service. */
    fun stream(r: Receiver, ref: String): HttpURLConnection = open("http://${r.host}:8001/$ref", r, 15000)

    /** OpenWebIf frame grab. mode: "osd" (menus only) or "all" (video + menus). */
    suspend fun grab(r: Receiver, mode: String): ByteArray = withContext(Dispatchers.IO) {
        val c = open("http://${r.host}/grab?format=jpg&mode=$mode&r=1280&v=", r, 10000)
        try { c.inputStream.readBytes() } finally { c.disconnect() }
    }
}
