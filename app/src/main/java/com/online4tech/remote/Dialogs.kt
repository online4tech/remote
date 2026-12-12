package com.online4tech.remote

import android.content.ContentValues
import android.content.Context
import android.graphics.BitmapFactory
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

// ---------------- options menu ----------------
@Composable
fun MenuDialog(tiles: List<Tile>, onClose: () -> Unit) {
    O4TDialog("الخيارات", onClose) {
        tiles.chunked(3).forEach { row ->
            Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { t ->
                    Glass(Modifier.weight(1f).height(86.dp), border = t.tint.copy(alpha = 0.5f), corner = 16.dp,
                        onClick = { onClose(); t.action() }) {
                        Column(Modifier.align(Alignment.Center).padding(4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(t.icon, null, tint = t.tint, modifier = Modifier.size(26.dp))
                            Spacer(Modifier.height(6.dp))
                            Text(t.label, color = O4T.Text, fontSize = 12.sp, textAlign = TextAlign.Center, maxLines = 2)
                        }
                    }
                }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

// ---------------- receivers ----------------
@Composable
fun ReceiversDialog(vm: AppVM, onClose: () -> Unit, onAdd: () -> Unit, onEdit: (Receiver) -> Unit, onScan: () -> Unit) {
    O4TDialog("الأجهزة", onClose) {
        if (vm.receivers.isEmpty()) Text("مفيش أجهزة متسجلة لسه.", color = O4T.Muted)
        vm.receivers.forEach { r ->
            val sel = r.id == vm.selected?.id
            Glass(Modifier.fillMaxWidth().padding(bottom = 8.dp),
                border = if (sel) O4T.Cyan else O4T.Border.copy(alpha = 0.4f),
                onClick = { vm.select(r.id); onClose() }) {
                Row(Modifier.padding(start = 14.dp, top = 6.dp, bottom = 6.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(r.name, color = O4T.Text, fontWeight = FontWeight.Bold)
                        Text("${r.host}:${r.port}", color = O4T.Cyan, fontSize = 12.sp)
                    }
                    IconButton(onClick = { onEdit(r) }) { Icon(Icons.Filled.Edit, null, tint = O4T.Muted) }
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SolidBtn("إضافة جهاز", O4T.Blue, Modifier.weight(1f), onAdd)
            GhostBtn("بحث في الشبكة", Modifier.weight(1f), onScan)
        }
    }
}

@Composable
fun EditReceiverDialog(vm: AppVM, r: Receiver?, onClose: () -> Unit) {
    var name by remember { mutableStateOf(r?.name ?: "") }
    var host by remember { mutableStateOf(r?.host ?: "") }
    var port by remember { mutableStateOf((r?.port ?: 23).toString()) }
    var user by remember { mutableStateOf(r?.user ?: "root") }
    var pass by remember { mutableStateOf(r?.password ?: "") }
    O4TDialog(if (r == null) "إضافة جهاز" else "تعديل الجهاز", onClose) {
        Field("الاسم", name, { name = it })
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Field("عنوان IP", host, { host = it }, Modifier.weight(2f))
            Field("المنفذ", port, { port = it.filter(Char::isDigit) }, Modifier.weight(1f), number = true)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Field("المستخدم", user, { user = it }, Modifier.weight(1f))
            Field("كلمة السر", pass, { pass = it }, Modifier.weight(1f), secret = true)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SolidBtn("حفظ", O4T.Blue, Modifier.weight(1f)) {
                if (host.isNotBlank()) {
                    vm.saveReceiver(
                        Receiver(r?.id ?: java.util.UUID.randomUUID().toString(),
                            name.ifBlank { host.trim() }, host.trim(), port.toIntOrNull() ?: 23, user.trim(), pass)
                    )
                    onClose()
                }
            }
            if (r != null) SolidBtn("حذف", O4T.Red, Modifier.weight(1f)) { vm.deleteReceiver(r.id); onClose() }
            GhostBtn("إلغاء", Modifier.weight(1f), onClose)
        }
    }
}

@Composable
fun ScanDialog(vm: AppVM, onClose: () -> Unit) {
    val ctx = LocalContext.current
    var found by remember { mutableStateOf<List<String>?>(null) }
    LaunchedEffect(Unit) { found = runCatching { Net.scanTelnet(ctx) }.getOrDefault(emptyList()) }
    O4TDialog("البحث عن ريسيفرات", onClose) {
        val list = found
        if (list == null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(22.dp), color = O4T.Cyan, strokeWidth = 2.dp)
                Spacer(Modifier.width(10.dp))
                Text("بدوّر على الشبكة…", color = O4T.Text)
            }
        } else {
            val fresh = list.filter { ip -> vm.receivers.none { it.host == ip } }
            if (fresh.isEmpty()) Text("مفيش أجهزة جديدة (Telnet / منفذ 23) على الشبكة دي.", color = O4T.Muted)
            fresh.forEach { ip ->
                Glass(Modifier.fillMaxWidth().padding(bottom = 8.dp), corner = 14.dp) {
                    Row(Modifier.padding(start = 14.dp, end = 8.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(ip, color = O4T.Text, fontFamily = FontFamily.Monospace, modifier = Modifier.weight(1f))
                        TextButton(onClick = { vm.saveReceiver(Receiver(name = "Receiver $ip", host = ip)); onClose() }) { Text("إضافة") }
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        GhostBtn("إغلاق", Modifier.fillMaxWidth(), onClose)
    }
}

// ---------------- saved commands ----------------
@Composable
fun CommandsDialog(vm: AppVM, onClose: () -> Unit, onEdit: (SavedCommand?) -> Unit) {
    O4TDialog("الأوامر المحفوظة", onClose) {
        if (vm.commands.isEmpty()) Text("مفيش أوامر محفوظة. اضغط إضافة.", color = O4T.Muted)
        vm.commands.forEach { c ->
            Glass(Modifier.fillMaxWidth().padding(bottom = 8.dp), corner = 14.dp,
                onClick = { vm.send(c.command); onClose() }) {
                Row(Modifier.padding(start = 14.dp, top = 2.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(c.title, color = O4T.Text, fontWeight = FontWeight.Bold)
                        Text(c.command, color = O4T.Muted, fontFamily = FontFamily.Monospace, fontSize = 11.sp, maxLines = 1)
                    }
                    IconButton(onClick = { vm.saveCommand(c.copy(pinned = !c.pinned)) }) {
                        Icon(if (c.pinned) Icons.Filled.Bookmark else Icons.Filled.BookmarkBorder, null, tint = O4T.Amber)
                    }
                    IconButton(onClick = { onEdit(c) }) { Icon(Icons.Filled.Edit, null, tint = O4T.Muted) }
                    IconButton(onClick = { vm.deleteCommand(c.id) }) { Icon(Icons.Filled.Delete, null, tint = O4T.Red) }
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SolidBtn("إضافة أمر", O4T.Blue, Modifier.weight(1f)) { onEdit(null) }
            GhostBtn("إغلاق", Modifier.weight(1f), onClose)
        }
    }
}

@Composable
fun EditCommandDialog(vm: AppVM, c: SavedCommand?, onDone: () -> Unit) {
    var title by remember { mutableStateOf(c?.title ?: "") }
    var cmd by remember { mutableStateOf(c?.command ?: "") }
    O4TDialog(if (c == null) "أمر جديد" else "تعديل الأمر", onDone) {
        Field("الاسم", title, { title = it })
        Field("الأمر", cmd, { cmd = it })
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SolidBtn("حفظ", O4T.Blue, Modifier.weight(1f)) {
                if (cmd.isNotBlank()) {
                    vm.saveCommand((c ?: SavedCommand(title = "", command = "")).copy(title = title.ifBlank { cmd }, command = cmd))
                    onDone()
                }
            }
            GhostBtn("إلغاء", Modifier.weight(1f), onDone)
        }
    }
}

// ---------------- support session ----------------
@Composable
fun SupportDialog(vm: AppVM, onClose: () -> Unit, onSettings: () -> Unit) {
    val clip = LocalClipboardManager.current
    O4TDialog("جلسة الدعم", onClose) {
        when (val s = vm.sup) {
            is SupState.Working -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(22.dp), color = O4T.Amber, strokeWidth = 2.dp)
                    Spacer(Modifier.width(10.dp))
                    Text(s.msg, color = O4T.Text)
                }
                Spacer(Modifier.height(12.dp))
                GhostBtn("إخفاء", Modifier.fillMaxWidth(), onClose)
            }
            is SupState.Active -> {
                Text("الجلسة شغالة ✅", color = O4T.Green, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                Spacer(Modifier.height(8.dp))
                Text("الريسيفر دلوقتي على شبكة Online4Tech الخاصة. عنوانه:", color = O4T.Text)
                Text(s.ip, color = O4T.Cyan, fontFamily = FontFamily.Monospace, fontSize = 22.sp, modifier = Modifier.padding(vertical = 8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SolidBtn("نسخ العنوان", O4T.Blue, Modifier.weight(1f)) { clip.setText(AnnotatedString(s.ip)) }
                    SolidBtn("إنهاء الجلسة", O4T.Red, Modifier.weight(1f)) { vm.endSupport() }
                }
            }
            else -> {
                Text(
                    "الجلسة دي هتوصّل الريسيفر بشبكة Online4Tech الخاصة (Tailscale) عشان فريق الدعم يقدر يدخل على الجهاز ويصلّحه عن بعد.\n\n" +
                        "• لازم الجهاز يكون متصل بالإنترنت وبالتطبيق (Telnet).\n" +
                        "• Tailscale بيتنزّل على ذاكرة الجهاز المؤقتة فقط.\n" +
                        "• تقدر تنهي الجلسة في أي وقت، وبيتمسح كل أثر ليها من الجهاز.",
                    color = O4T.Text, lineHeight = 22.sp
                )
                if (s is SupState.Error) {
                    Spacer(Modifier.height(8.dp))
                    Text(s.msg, color = O4T.Red, fontWeight = FontWeight.Bold)
                }
                if (vm.settings.authKey.isBlank() && vm.settings.keyEndpoint.isBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text("لسه مفيش Auth Key — ضيفه من الإعدادات الأول.", color = O4T.Amber)
                    Spacer(Modifier.height(8.dp))
                    SolidBtn("فتح الإعدادات", O4T.Blue, Modifier.fillMaxWidth(), onSettings)
                } else {
                    Spacer(Modifier.height(14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SolidBtn("أوافق وابدأ الجلسة", O4T.Green, Modifier.weight(2f)) { vm.startSupport() }
                        GhostBtn("إلغاء", Modifier.weight(1f), onClose)
                    }
                }
            }
        }
    }
}

// ---------------- settings / about ----------------
@Composable
fun SettingsDialog(vm: AppVM, onClose: () -> Unit) {
    val cur = vm.settings
    var key by remember { mutableStateOf(cur.authKey) }
    var endpoint by remember { mutableStateOf(cur.keyEndpoint) }
    var ver by remember { mutableStateOf(cur.tsVersion) }
    var prefix by remember { mutableStateOf(cur.hostPrefix) }
    var userspace by remember { mutableStateOf(cur.userspace) }
    var font by remember { mutableStateOf(cur.fontSize.toFloat()) }
    O4TDialog("الإعدادات", onClose) {
        Text("جلسة الدعم (Tailscale)", color = O4T.Cyan, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Field("Auth Key (يفضل Ephemeral + Tag)", key, { key = it }, secret = true)
        Field("رابط جلب المفتاح (اختياري، https)", endpoint, { endpoint = it })
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Field("إصدار Tailscale", ver, { ver = it }, Modifier.weight(1f))
            Field("بادئة الاسم", prefix, { prefix = it }, Modifier.weight(1f))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("وضع userspace (للأجهزة اللي مفيهاش tun)", color = O4T.Text, modifier = Modifier.weight(1f), fontSize = 13.sp)
            Switch(checked = userspace, onCheckedChange = { userspace = it })
        }
        Spacer(Modifier.height(10.dp))
        Text("حجم خط التيرمنال: ${font.toInt()}", color = O4T.Text)
        Slider(value = font, onValueChange = { font = it }, valueRange = 10f..20f, steps = 9)
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SolidBtn("حفظ", O4T.Blue, Modifier.weight(1f)) {
                vm.saveSettings(AppSettings(key.trim(), endpoint.trim(), ver.trim().ifEmpty { "1.82.0" },
                    prefix.trim().ifEmpty { "o4t" }, userspace, font.toInt()))
                onClose()
            }
            GhostBtn("إلغاء", Modifier.weight(1f), onClose)
        }
    }
}

@Composable
fun AboutDialog(onClose: () -> Unit) {
    O4TDialog(null, onClose) {
        Image(painterResource(R.drawable.o4t_wordmark), null, Modifier.fillMaxWidth().height(80.dp), contentScale = ContentScale.Fit)
        Spacer(Modifier.height(10.dp))
        Text("Online4Tech Remote 1.0", color = O4T.Text, fontWeight = FontWeight.Bold, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
        Text("إدارة ريسيفرات Enigma2 عن طريق Telnet، مع جلسة دعم عن بعد.", color = O4T.Muted, modifier = Modifier.fillMaxWidth().padding(top = 6.dp), textAlign = TextAlign.Center)
        Spacer(Modifier.height(14.dp))
        SolidBtn("تمام", O4T.Blue, Modifier.fillMaxWidth(), onClose)
    }
}

@Composable
fun PluginsDialog(vm: AppVM, onClose: () -> Unit) {
    O4TDialog("تحديث البلجنات", onClose) {
        Text("هيتم تحديث قوائم الحزم (opkg update). تقدر تعرض التحديثات المتاحة بس، أو تحدّث كل الحزم.", color = O4T.Text, lineHeight = 22.sp)
        Spacer(Modifier.height(14.dp))
        SolidBtn("عرض التحديثات المتاحة", O4T.Blue, Modifier.fillMaxWidth()) { vm.pluginsList(); onClose() }
        Spacer(Modifier.height(8.dp))
        SolidBtn("تحديث كل الحزم", O4T.Amber, Modifier.fillMaxWidth()) { vm.pluginsUpgrade(); onClose() }
        Spacer(Modifier.height(8.dp))
        GhostBtn("إلغاء", Modifier.fillMaxWidth(), onClose)
    }
}

// ---------------- screenshot / channels (OpenWebIf) ----------------
private fun saveJpeg(ctx: Context, bytes: ByteArray): Boolean = runCatching {
    val name = "O4T_${System.currentTimeMillis()}.jpg"
    if (Build.VERSION.SDK_INT >= 29) {
        val cv = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Online4Tech")
        }
        val uri = ctx.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv)!!
        ctx.contentResolver.openOutputStream(uri)!!.use { it.write(bytes) }
    } else {
        val dir = ctx.getExternalFilesDir(Environment.DIRECTORY_PICTURES)!!
        java.io.File(dir, name).writeBytes(bytes)
    }
    true
}.getOrDefault(false)

@Composable
fun ShotDialog(vm: AppVM, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val r = vm.selected
    var bytes by remember { mutableStateOf<ByteArray?>(null) }
    var err by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        if (r == null) { err = "مفيش جهاز"; return@LaunchedEffect }
        runCatching { Net.screenshot(r) }.onSuccess { bytes = it }.onFailure { err = "مقدرتش أجيب اللقطة (OpenWebIf لازم يكون شغال): ${it.message}" }
    }
    O4TDialog("لقطة شاشة", onClose) {
        val b = bytes
        val bmp = remember(b) { b?.let { BitmapFactory.decodeByteArray(it, 0, it.size) } }
        when {
            bmp != null -> {
                Image(bmp.asImageBitmap(), null, Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)), contentScale = ContentScale.FillWidth)
                Spacer(Modifier.height(10.dp))
                SolidBtn("حفظ في المعرض", O4T.Blue, Modifier.fillMaxWidth()) {
                    val ok = saveJpeg(ctx, b!!)
                    Toast.makeText(ctx, if (ok) "اتحفظت" else "فشل الحفظ", Toast.LENGTH_SHORT).show()
                }
            }
            err != null -> Text(err!!, color = O4T.Red)
            else -> Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(22.dp), color = O4T.Cyan, strokeWidth = 2.dp)
                Spacer(Modifier.width(10.dp)); Text("بجيب اللقطة…", color = O4T.Text)
            }
        }
        Spacer(Modifier.height(8.dp))
        GhostBtn("إغلاق", Modifier.fillMaxWidth(), onClose)
    }
}

@Composable
fun ChannelsDialog(vm: AppVM, onClose: () -> Unit) {
    val r = vm.selected
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    var data by remember { mutableStateOf<List<Bouquet>?>(null) }
    var err by remember { mutableStateOf<String?>(null) }
    var q by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        if (r == null) { err = "مفيش جهاز"; return@LaunchedEffect }
        runCatching { Net.channels(r) }.onSuccess { data = it }.onFailure { err = "مقدرتش أجيب القنوات (OpenWebIf لازم يكون شغال): ${it.message}" }
    }
    O4TDialog("قائمة القنوات", onClose, scroll = false) {
        val list = data
        when {
            err != null -> Text(err!!, color = O4T.Red)
            list == null -> Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(22.dp), color = O4T.Cyan, strokeWidth = 2.dp)
                Spacer(Modifier.width(10.dp)); Text("بحمّل القنوات…", color = O4T.Text)
            }
            else -> {
                Field("بحث", q, { q = it })
                val rows = remember(list, q) {
                    list.flatMap { b ->
                        val ch = if (q.isBlank()) b.channels else b.channels.filter { it.name.contains(q, ignoreCase = true) }
                        if (ch.isEmpty()) emptyList<Any>() else listOf<Any>(b.name) + ch
                    }
                }
                LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    items(rows) { row ->
                        if (row is String) {
                            Text(row, color = O4T.Cyan, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 10.dp, bottom = 4.dp))
                        } else if (row is Channel) {
                            Text(row.name, color = O4T.Text, modifier = Modifier.fillMaxWidth()
                                .clickable {
                                    scope.launch {
                                        val ok = runCatching { Net.zap(r!!, row.ref) }.isSuccess
                                        Toast.makeText(ctx, if (ok) "غيّرت القناة: ${row.name}" else "فشل تغيير القناة", Toast.LENGTH_SHORT).show()
                                    }
                                }.padding(vertical = 10.dp))
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        GhostBtn("إغلاق", Modifier.fillMaxWidth(), onClose)
    }
}

@Composable
fun RecDialog(vm: AppVM, onClose: () -> Unit) {
    val ctx = LocalContext.current
    O4TDialog("VideoRec", onClose) {
        SolidBtn("مشغّل + تسجيل بالصوت والقوايم (جودة عالية)", O4T.Green, Modifier.fillMaxWidth()) {
            vm.selected?.let { PlayerActivity.launch(ctx, it); onClose() }
        }
        Spacer(Modifier.height(6.dp))
        Text("للشروحات: شغّل البث والقوايم جوه التطبيق وسجّل الشاشة بالصوت (والمايك لو عاوز تشرح).", color = O4T.Muted, fontSize = 12.sp)
        Spacer(Modifier.height(14.dp))
        Text("أو تسجيل خفيف:", color = O4T.Text, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(RecMode.Both to "فيديو + قوائم", RecMode.Menus to "قوائم فقط", RecMode.Video to "فيديو فقط").forEach { (m, label) ->
                val on = vm.recMode == m
                Glass(Modifier.weight(1f), border = if (on) O4T.Amber else O4T.Border.copy(alpha = 0.4f),
                    bg = if (on) O4T.Amber.copy(alpha = 0.18f) else O4T.Surface, corner = 14.dp, onClick = { vm.chooseRecMode(m) }) {
                    Text(label, color = if (on) O4T.Amber else O4T.Text, fontSize = 13.sp, textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp))
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            when (vm.recMode) {
                RecMode.Both -> "بيسجّل الشاشة كاملة بالقوايم (MP4) من لقطات OpenWebIf — حوالي 3–5 إطار/ثانية وبدون صوت."
                RecMode.Menus -> "بيسجّل القوايم (OSD) بس كملف MP4 — بدون صوت."
                RecMode.Video -> "بيسجّل البث الحي للقناة كملف .ts بالصوت وبجودة كاملة، من غير القوايم."
            }, color = O4T.Muted, fontSize = 12.sp, lineHeight = 18.sp
        )
        Spacer(Modifier.height(12.dp))
        Text(
            if (vm.recording) "● REC  %.1f MB".format(vm.recSize / 1048576.0) else "جاهز",
            color = if (vm.recording) O4T.Red else O4T.Green, fontWeight = FontWeight.Bold, fontSize = 20.sp
        )
        if (vm.recMsg.isNotEmpty()) Text(vm.recMsg, color = O4T.Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
        Spacer(Modifier.height(14.dp))
        if (vm.recording) SolidBtn("إيقاف التسجيل", O4T.Red, Modifier.fillMaxWidth()) { vm.stopRec() }
        else SolidBtn("ابدأ التسجيل", O4T.Green, Modifier.fillMaxWidth()) { vm.startRec() }
        Spacer(Modifier.height(8.dp))
        GhostBtn("إغلاق", Modifier.fillMaxWidth(), onClose)
    }
}
