package com.online4tech.remote

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

sealed class Dlg {
    object None : Dlg()
    object Menu : Dlg()
    object Receivers : Dlg()
    data class EditReceiver(val r: Receiver?) : Dlg()
    object Commands : Dlg()
    data class EditCommand(val c: SavedCommand?) : Dlg()
    object SupportInfo : Dlg()
    object About : Dlg()
    object Settings : Dlg()
    object Channels : Dlg()
    object Shot : Dlg()
    object Scan : Dlg()
    object Plugins : Dlg()
    object Rec : Dlg()
}

class Tile(val label: String, val icon: androidx.compose.ui.graphics.vector.ImageVector, val tint: Color, val action: () -> Unit)

@Composable
fun MainScreen(vm: AppVM) {
    var dlg by remember { mutableStateOf<Dlg>(Dlg.None) }
    val ctx = LocalContext.current
    val close = { dlg = Dlg.None }

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        Column(
            Modifier.fillMaxSize().background(O4T.screen).systemBarsPadding().imePadding().padding(12.dp)
        ) {
            Header(onAdd = { dlg = Dlg.EditReceiver(null) }, onMenu = { dlg = Dlg.Menu })
            Spacer(Modifier.height(10.dp))
            DeviceCard(vm) { dlg = Dlg.Receivers }
            Spacer(Modifier.height(8.dp))
            StatusRow(vm, onScan = { dlg = Dlg.Scan })
            SupportBanner(vm)
            Spacer(Modifier.height(8.dp))
            TerminalView(vm, Modifier.weight(1f).fillMaxWidth())
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PillBtn("مسح الشاشة", Icons.Filled.DeleteSweep, Modifier.weight(1f)) { vm.clearTerminal() }
                PillBtn("الأوامر المحفوظة", Icons.Filled.Description, Modifier.weight(1f)) { dlg = Dlg.Commands }
                PillBtn("Tab والأسهم", Icons.Filled.Keyboard, Modifier.weight(1f)) { vm.tabKeys = !vm.tabKeys }
            }
            Spacer(Modifier.height(6.dp))
            QuickChips(vm)
            if (vm.tabKeys) KeysRow(vm)
            CommandInput(vm)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BigAction("فحص الجهاز", Icons.Filled.SignalCellularAlt, O4T.Cyan, Modifier.weight(1f)) { vm.deviceCheck() }
                BigAction("تحديث البلجنات", Icons.Filled.Refresh, O4T.Blue, Modifier.weight(1f)) { dlg = Dlg.Plugins }
                BigAction("بدء جلسة الدعم", Icons.Filled.HeadsetMic, O4T.Green, Modifier.weight(1f)) { dlg = Dlg.SupportInfo }
                BigAction("إنهاء الجلسة", Icons.Filled.Stop, O4T.Red, Modifier.weight(1f)) { vm.endSupport() }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "Online4Tech  |  خليك دايما اونلاين",
                color = O4T.Muted, fontSize = 12.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()
            )
        }

        when (val d = dlg) {
            Dlg.None -> {}
            Dlg.Menu -> MenuDialog(
                onClose = close,
                tiles = listOf(
                    Tile(if (vm.conn == Conn.Offline) "اتصال" else "قطع الاتصال", Icons.Filled.PowerSettingsNew, O4T.Cyan) { vm.toggleConnection() },
                    Tile("الأوامر المحفوظة", Icons.Filled.Description, O4T.Cyan) { dlg = Dlg.Commands },
                    Tile("لقطة شاشة", Icons.Filled.CameraAlt, O4T.Cyan) { dlg = Dlg.Shot },
                    Tile("Ctrl+C", Icons.Filled.Terminal, O4T.Amber) { vm.sendKey("\u0003") },
                    Tile("Ctrl+D", Icons.Filled.Terminal, O4T.Amber) { vm.sendKey("\u0004") },
                    Tile("Ctrl+^", Icons.Filled.Terminal, O4T.Amber) { vm.sendKey("\u001E") },
                    Tile("Tab والأسهم", Icons.Filled.Keyboard, O4T.Cyan) { vm.tabKeys = !vm.tabKeys },
                    Tile("مشغّل + تسجيل", Icons.Filled.PlayCircle, O4T.Green) { vm.selected?.let { PlayerActivity.launch(ctx, it) } },
                    Tile("VideoRec", Icons.Filled.Videocam, O4T.Red) { dlg = Dlg.Rec },
                    Tile("قائمة القنوات", Icons.Filled.Tv, O4T.Cyan) { dlg = Dlg.Channels },
                    Tile("إضافة جهاز", Icons.Filled.Add, O4T.Cyan) { dlg = Dlg.EditReceiver(null) },
                    Tile("الإعدادات", Icons.Filled.Settings, O4T.Cyan) { dlg = Dlg.Settings },
                    Tile("بدء جلسة الدعم", Icons.Filled.HeadsetMic, O4T.Green) { dlg = Dlg.SupportInfo },
                    Tile("إنهاء الجلسة", Icons.Filled.Stop, O4T.Red) { vm.endSupport() },
                    Tile("عن التطبيق", Icons.Filled.Info, O4T.Muted) { dlg = Dlg.About }
                )
            )
            Dlg.Receivers -> ReceiversDialog(vm, onClose = close,
                onAdd = { dlg = Dlg.EditReceiver(null) }, onEdit = { dlg = Dlg.EditReceiver(it) }, onScan = { dlg = Dlg.Scan })
            is Dlg.EditReceiver -> EditReceiverDialog(vm, d.r, close)
            Dlg.Commands -> CommandsDialog(vm, close) { dlg = Dlg.EditCommand(it) }
            is Dlg.EditCommand -> EditCommandDialog(vm, d.c) { dlg = Dlg.Commands }
            Dlg.SupportInfo -> SupportDialog(vm, close) { dlg = Dlg.Settings }
            Dlg.About -> AboutDialog(close)
            Dlg.Settings -> SettingsDialog(vm, close)
            Dlg.Channels -> ChannelsDialog(vm, close)
            Dlg.Shot -> ShotDialog(vm, close)
            Dlg.Scan -> ScanDialog(vm, close)
            Dlg.Plugins -> PluginsDialog(vm, close)
            Dlg.Rec -> RecDialog(vm, close)
        }
    }
}

@Composable
private fun Header(onAdd: () -> Unit, onMenu: () -> Unit) {
    Ltr {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Image(painterResource(R.drawable.o4t_logo), null, Modifier.height(56.dp), contentScale = ContentScale.Fit)
            Spacer(Modifier.width(8.dp))
            Image(painterResource(R.drawable.o4t_wordmark), null, Modifier.weight(1f).height(52.dp), contentScale = ContentScale.Fit)
            Spacer(Modifier.width(8.dp))
            IconTile(Icons.Filled.Add, onClick = onAdd)
            Spacer(Modifier.width(8.dp))
            IconTile(Icons.Filled.Settings, onClick = onMenu)
        }
    }
}

@Composable
private fun DeviceCard(vm: AppVM, onClick: () -> Unit) {
    val r = vm.selected
    Glass(Modifier.fillMaxWidth(), onClick = onClick) {
        Ltr {
            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(width = 76.dp, height = 40.dp).clip(RoundedCornerShape(6.dp))
                        .background(Brush.verticalGradient(listOf(Color(0xFF2A3446), Color(0xFF0B0F18)))),
                    contentAlignment = Alignment.CenterStart
                ) { Box(Modifier.padding(start = 46.dp).width(20.dp).height(2.dp).background(O4T.Cyan)) }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(r?.name ?: "مفيش جهاز — اضغط +", color = O4T.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    if (r != null) Text("${r.host} • ${r.port}", color = O4T.Cyan, fontSize = 13.sp)
                }
                StatusPill(vm.conn)
            }
        }
    }
}

@Composable
private fun StatusPill(c: Conn) {
    val (color, label) = when (c) {
        Conn.Connected -> O4T.Green to "متصل"
        Conn.Connecting -> O4T.Amber to "بيتصل…"
        Conn.Offline -> O4T.Red to "غير متصل"
    }
    Row(
        Modifier.clip(RoundedCornerShape(14.dp)).background(color.copy(alpha = 0.12f)).padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(9.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(6.dp))
        Text(label, color = color, fontWeight = FontWeight.Bold, fontSize = 14.sp)
    }
}

@Composable
private fun RowScope.StatusCell(text: String, icon: androidx.compose.ui.graphics.vector.ImageVector, tint: Color, onClick: () -> Unit) {
    Row(
        Modifier.weight(1f).clickable(onClick = onClick).padding(vertical = 12.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(6.dp))
        Text(text, color = tint, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun StatusRow(vm: AppVM, onScan: () -> Unit) {
    Glass(Modifier.fillMaxWidth(), corner = 16.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            when (vm.conn) {
                Conn.Offline -> StatusCell("جاهز للاتصال", Icons.Filled.CheckCircle, O4T.Green) { vm.connect() }
                Conn.Connecting -> StatusCell("جاري الاتصال…", Icons.Filled.Refresh, O4T.Amber) { }
                Conn.Connected -> StatusCell("قطع الاتصال", Icons.Filled.PowerSettingsNew, O4T.Red) { vm.disconnect() }
            }
            Box(Modifier.width(1.dp).height(22.dp).background(O4T.Border.copy(alpha = 0.4f)))
            StatusCell("إعادة البحث", Icons.Filled.Refresh, O4T.Cyan, onScan)
            Box(Modifier.width(1.dp).height(22.dp).background(O4T.Border.copy(alpha = 0.4f)))
            StatusCell("معلومات الجهاز", Icons.Filled.Info, O4T.Blue) { vm.deviceInfo() }
        }
    }
}

@Composable
private fun SupportBanner(vm: AppVM) {
    val clip = LocalClipboardManager.current
    when (val s = vm.sup) {
        SupState.Idle -> {}
        is SupState.Working -> Banner(O4T.Amber) {
            CircularProgressIndicator(Modifier.size(18.dp), color = O4T.Amber, strokeWidth = 2.dp)
            Spacer(Modifier.width(10.dp))
            Text(s.msg, color = O4T.Amber, fontSize = 13.sp, modifier = Modifier.weight(1f))
        }
        is SupState.Active -> Banner(O4T.Green) {
            Icon(Icons.Filled.HeadsetMic, null, tint = O4T.Green, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text("جلسة الدعم شغالة", color = O4T.Green, fontWeight = FontWeight.Bold, fontSize = 13.sp, modifier = Modifier.weight(1f))
            Ltr { Text(s.ip, color = O4T.Text, fontFamily = FontFamily.Monospace, fontSize = 14.sp) }
            IconButton(onClick = { clip.setText(AnnotatedString(s.ip)) }) {
                Icon(Icons.Filled.ContentCopy, null, tint = O4T.Green)
            }
        }
        is SupState.Error -> Banner(O4T.Red) {
            Text(s.msg, color = O4T.Red, fontSize = 13.sp, modifier = Modifier.weight(1f))
        }
    }
}

@Composable
private fun Banner(color: Color, content: @Composable RowScope.() -> Unit) {
    Row(
        Modifier.padding(top = 8.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp))
            .background(color.copy(alpha = 0.10f)).border(1.dp, color.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, content = content
    )
}

@Composable
private fun TerminalView(vm: AppVM, modifier: Modifier) {
    val scroll = rememberScrollState()
    LaunchedEffect(vm.terminal.length) { delay(30); scroll.scrollTo(scroll.maxValue) }
    Glass(modifier, border = O4T.Border, bg = Color.Black, corner = 18.dp) {
        if (vm.terminal.isEmpty()) {
            Image(
                painterResource(R.drawable.o4t_logo), null,
                Modifier.align(Alignment.Center).fillMaxWidth(0.55f), contentScale = ContentScale.Fit, alpha = 0.16f
            )
        }
        Ltr {
            SelectionContainer {
                Column(Modifier.fillMaxWidth().verticalScroll(scroll).padding(12.dp)) {
                    if (vm.terminal.isEmpty()) {
                        Text("root@${vm.selected?.name?.lowercase()?.replace(" ", "") ?: "o4t"}:~# █",
                            color = O4T.Green, fontFamily = FontFamily.Monospace, fontSize = vm.settings.fontSize.sp)
                    } else {
                        Text(vm.terminal, color = Color(0xFFCFE0FF), fontFamily = FontFamily.Monospace,
                            fontSize = vm.settings.fontSize.sp, lineHeight = (vm.settings.fontSize + 4).sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickChips(vm: AppVM) {
    val pinned = vm.commands.filter { it.pinned }
    if (pinned.isEmpty()) return
    Ltr {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 6.dp)) {
            items(pinned, key = { it.id }) { c ->
                Glass(corner = 14.dp, onClick = { vm.send(c.command) }) {
                    Text(c.title, color = O4T.Text, fontFamily = FontFamily.Monospace, fontSize = 12.sp,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
                }
            }
        }
    }
}

@Composable
private fun KeysRow(vm: AppVM) {
    Ltr {
        Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("Tab" to "\t", "↑" to "\u001B[A", "↓" to "\u001B[B", "←" to "\u001B[D", "→" to "\u001B[C", "^C" to "\u0003")
                .forEach { (label, seq) ->
                    Glass(Modifier.weight(1f), corner = 12.dp, onClick = { vm.sendKey(seq) }) {
                        Text(label, color = O4T.Text, modifier = Modifier.align(Alignment.Center).padding(vertical = 9.dp),
                            fontFamily = FontFamily.Monospace)
                    }
                }
        }
    }
}

@Composable
private fun CommandInput(vm: AppVM) {
    var text by remember { mutableStateOf("") }
    val go = { vm.send(text); text = "" }
    Ltr {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = text, onValueChange = { text = it },
                modifier = Modifier.weight(1f),
                placeholder = { Text("اكتب أمر Telnet هنا…") },
                singleLine = true,
                textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 15.sp),
                shape = RoundedCornerShape(16.dp),
                colors = fieldColors(),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { go() })
            )
            Spacer(Modifier.width(8.dp))
            Box(
                Modifier.size(56.dp).clip(RoundedCornerShape(16.dp)).background(O4T.Blue).clickable { go() },
                contentAlignment = Alignment.Center
            ) { Icon(Icons.Filled.Send, null, tint = Color.White) }
        }
    }
}
