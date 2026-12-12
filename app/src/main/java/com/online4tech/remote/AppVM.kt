package com.online4tech.remote

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import android.os.Environment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

enum class Conn { Offline, Connecting, Connected }
enum class RecMode { Both, Menus, Video }

sealed class SupState {
    object Idle : SupState()
    data class Working(val msg: String) : SupState()
    data class Active(val ip: String) : SupState()
    data class Error(val msg: String) : SupState()
}

class AppVM(app: Application) : AndroidViewModel(app) {
    private val store = Store(app)

    var receivers by mutableStateOf(store.loadReceivers()); private set
    var selectedId by mutableStateOf(store.selectedId()); private set
    var commands by mutableStateOf(store.loadCommands()); private set
    var settings by mutableStateOf(store.loadSettings()); private set
    var terminal by mutableStateOf(""); private set
    var conn by mutableStateOf(Conn.Offline); private set
    var sup by mutableStateOf<SupState>(SupState.Idle); private set
    var tabKeys by mutableStateOf(false)

    var recording by mutableStateOf(false); private set
    var recSize by mutableLongStateOf(0L); private set
    var recMsg by mutableStateOf(""); private set
    var recMode by mutableStateOf(RecMode.Both); private set
    @Volatile private var stopFlag = false
    private var recJob: Job? = null
    private var recConn: HttpURLConnection? = null

    private var session: TelnetSession? = null
    private val sinceMark = StringBuilder()
    private var activeKey = ""

    val selected: Receiver? get() = receivers.firstOrNull { it.id == selectedId } ?: receivers.firstOrNull()

    // ---------- terminal ----------
    private fun append(raw: String) {
        var t = raw
        if (activeKey.isNotEmpty()) t = t.replace(activeKey, "tskey-••••")
        t = Support.keyMask.replace(t, "tskey-••••")
        sinceMark.append(t)
        if (sinceMark.length > 20000) sinceMark.delete(0, sinceMark.length - 20000)
        val all = terminal + t
        terminal = if (all.length > 60000) all.takeLast(50000) else all
    }

    private fun note(msg: String) = append("\n[O4T] $msg\n")
    fun clearTerminal() { terminal = "" }

    // ---------- receivers ----------
    fun select(id: String) {
        if (id != selectedId) { disconnect(); selectedId = id; store.saveSelected(id) }
    }

    fun saveReceiver(r: Receiver) {
        receivers = if (receivers.any { it.id == r.id }) receivers.map { if (it.id == r.id) r else it } else receivers + r
        store.saveReceivers(receivers)
        if (selectedId == null || receivers.size == 1) { selectedId = r.id; store.saveSelected(r.id) }
    }

    fun deleteReceiver(id: String) {
        if (id == selected?.id) disconnect()
        receivers = receivers.filter { it.id != id }
        store.saveReceivers(receivers)
        selectedId = receivers.firstOrNull()?.id
        store.saveSelected(selectedId)
    }

    // ---------- connection ----------
    fun toggleConnection() { if (conn == Conn.Offline) connect() else disconnect() }

    fun connect() {
        val r = selected ?: run { note("ضيف جهاز الأول (زر +)"); return }
        if (conn != Conn.Offline) return
        conn = Conn.Connecting
        val s = TelnetSession(
            viewModelScope,
            onText = { t -> viewModelScope.launch(Dispatchers.Main.immediate) { append(t) } },
            onClosed = {
                viewModelScope.launch(Dispatchers.Main.immediate) {
                    if (session != null) { conn = Conn.Offline; session = null; note("اتقفل الاتصال") }
                }
            }
        )
        session = s
        viewModelScope.launch {
            val res = s.connect(r)
            if (res.isSuccess) { conn = Conn.Connected; note("اتصلت بـ ${r.host}:${r.port}") }
            else { session = null; conn = Conn.Offline; note("فشل الاتصال: ${res.exceptionOrNull()?.message}") }
        }
    }

    fun disconnect() {
        val s = session
        session = null
        conn = Conn.Offline
        s?.close()
    }

    private fun live(): TelnetSession? {
        val s = session
        return if (s != null && s.connected && conn == Conn.Connected) s else null
    }

    fun send(cmd: String) {
        val s = live()
        if (s == null) { append("الأمر لم يُرسل لأنه مفيش اتصال Telnet!\n"); return }
        s.send(cmd)
    }

    fun sendKey(seq: String) {
        val s = live()
        if (s == null) { append("الأمر لم يُرسل لأنه مفيش اتصال Telnet!\n"); return }
        s.sendKey(seq)
    }

    // ---------- commands ----------
    fun saveCommand(c: SavedCommand) {
        commands = if (commands.any { it.id == c.id }) commands.map { if (it.id == c.id) c else it } else commands + c
        store.saveCommands(commands)
    }
    fun deleteCommand(id: String) { commands = commands.filter { it.id != id }; store.saveCommands(commands) }

    fun saveSettings(s: AppSettings) { settings = s; store.saveSettings(s) }

    fun deviceInfo() = send("uname -a; cat /etc/image-version 2>/dev/null | head -n 6; uptime")

    fun deviceCheck() = send(
        "echo '--- memory'; free -m; echo '--- disk'; df -h / /tmp 2>/dev/null; " +
            "echo '--- enigma2'; (pidof enigma2 >/dev/null && echo running || echo NOT running); " +
            "echo '--- internet'; (ping -c 1 -W 3 8.8.8.8 >/dev/null 2>&1 && echo online || echo OFFLINE)"
    )

    fun pluginsList() = send("opkg update; opkg list-upgradable")
    fun pluginsUpgrade() = send("opkg update && opkg upgrade")

    // ---------- support session (Tailscale) ----------
    private suspend fun awaitMatch(re: Regex, timeoutMs: Long): MatchResult? {
        var waited = 0L
        while (waited < timeoutMs) {
            re.find(sinceMark)?.let { return it }
            delay(300); waited += 300
        }
        return null
    }

    fun startSupport() {
        val s = live()
        val r = selected
        if (s == null || r == null) { sup = SupState.Error("اتصل بالجهاز الأول من زر الاتصال"); return }
        if (sup is SupState.Working) return
        viewModelScope.launch {
            try {
                sup = SupState.Working("بحدد نوع الجهاز…")
                sinceMark.clear()
                s.send("echo O4T_ARCH=\$(uname -m)")
                val m = awaitMatch(Regex("O4T_ARCH=([A-Za-z0-9_]+)"), 10_000)
                val arch = m?.groupValues?.get(1)?.let { Support.archFor(it) }
                    ?: run { sup = SupState.Error("نوع المعالج مش مدعوم أو الجهاز ماردش"); return@launch }

                sup = SupState.Working("بجهز مفتاح الجلسة…")
                val cfg = settings
                val key = if (cfg.keyEndpoint.isNotBlank()) Net.fetchKey(cfg.keyEndpoint.trim()) else cfg.authKey.trim()
                if (key.isEmpty()) { sup = SupState.Error("مفيش Auth Key — ضيفه من الإعدادات"); return@launch }
                activeKey = key

                sup = SupState.Working("بنزّل Tailscale ونوصّل الجهاز بالشبكة… (ممكن ياخد دقيقة)")
                sinceMark.clear()
                s.send(Support.startCommand(arch, cfg, key, Support.hostname(cfg.hostPrefix, r.name)))
                val res = awaitMatch(Regex("O4T_IP=(100\\.[0-9.]+)|O4T_FAIL"), 240_000)
                activeKey = ""
                sup = when {
                    res == null -> SupState.Error("الجلسة أخدت وقت طويل — راجع التيرمنال")
                    res.value == "O4T_FAIL" -> SupState.Error("فشل الاتصال بالشبكة — راجع التيرمنال")
                    else -> SupState.Active(res.groupValues[1])
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                activeKey = ""
                sup = SupState.Error(e.message ?: "خطأ غير متوقع")
            }
        }
    }

    fun endSupport() {
        val s = live()
        if (s == null) { sup = SupState.Idle; return }
        viewModelScope.launch {
            sup = SupState.Working("بنهي الجلسة…")
            sinceMark.clear()
            s.send(Support.stopCommand)
            awaitMatch(Regex("O4T_STOPPED"), 20_000)
            sup = SupState.Idle
            note("الجلسة اتقفلت واتمسح كل أثر ليها من الجهاز")
        }
    }

    // ---------- VideoRec ----------
    fun startRec() {
        val r = selected ?: run { recMsg = "مفيش جهاز"; return }
        if (recording) return
        recording = true; recSize = 0; recMsg = "بجهز التسجيل…"; stopFlag = false
        val mode = recMode
        recJob = viewModelScope.launch(Dispatchers.IO) {
            val dir = getApplication<Application>().getExternalFilesDir(Environment.DIRECTORY_MOVIES)!!
            val stamp = System.currentTimeMillis()
            var file: File? = null
            try {
                if (mode == RecMode.Video) {
                    val ref = Net.currentRef(r)
                    val f = File(dir, "O4T_$stamp.ts"); file = f
                    val c = Net.stream(r, ref)
                    recConn = c
                    withContext(Dispatchers.Main) { recMsg = "بيسجّل الفيديو…" }
                    c.inputStream.use { input ->
                        f.outputStream().use { out ->
                            val buf = ByteArray(64 * 1024)
                            var total = 0L
                            var last = 0L
                            while (true) {
                                val n = input.read(buf)
                                if (n < 0) break
                                out.write(buf, 0, n)
                                total += n
                                if (total - last > 512 * 1024) { last = total; withContext(Dispatchers.Main) { recSize = total } }
                            }
                        }
                    }
                } else {
                    val f = File(dir, "O4T_$stamp.mp4"); file = f
                    val enc = FrameMp4(f)
                    withContext(Dispatchers.Main) {
                        recMsg = if (mode == RecMode.Menus) "بيسجّل القوايم…" else "بيسجّل الفيديو + القوايم…"
                    }
                    try {
                        val gm = if (mode == RecMode.Menus) "osd" else "all"
                        while (!stopFlag) {
                            val bytes = Net.grab(r, gm)
                            val bmp = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                            if (bmp != null) { enc.add(bmp); bmp.recycle() }
                            val size = f.length()
                            withContext(Dispatchers.Main) { recSize = size }
                        }
                    } finally {
                        enc.finish()
                    }
                }
                withContext(Dispatchers.Main) { recMsg = "اتحفظ: ${file?.absolutePath}" }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    recMsg = if ((file?.length() ?: 0L) > 0L) "اتحفظ: ${file?.absolutePath}"
                    else "فشل التسجيل (OpenWebIf لازم يكون شغال): ${e.message}"
                }
            } finally {
                withContext(Dispatchers.Main) { recording = false }
            }
        }
    }

    fun stopRec() { stopFlag = true; runCatching { recConn?.disconnect() } }

    fun chooseRecMode(m: RecMode) { if (!recording) recMode = m }

    override fun onCleared() { session?.close(); super.onCleared() }
}
