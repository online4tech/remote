package com.online4tech.remote

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

@Composable
fun Ltr(content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr, content = content)

@Composable
fun Glass(
    modifier: Modifier = Modifier,
    border: Color = O4T.Border.copy(alpha = 0.55f),
    bg: Color = O4T.Surface.copy(alpha = 0.75f),
    corner: Dp = 18.dp,
    onClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit
) {
    val shape = RoundedCornerShape(corner)
    Box(
        modifier
            .clip(shape)
            .background(bg)
            .border(1.dp, border, shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        content = content
    )
}

@Composable
fun O4TDialog(
    title: String?,
    onDismiss: () -> Unit,
    scroll: Boolean = true,
    content: @Composable ColumnScope.() -> Unit
) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            Surface(
                modifier = Modifier.padding(16.dp).fillMaxWidth(),
                shape = RoundedCornerShape(24.dp),
                color = O4T.Surface,
                border = BorderStroke(1.dp, O4T.Border.copy(alpha = 0.5f))
            ) {
                Column(Modifier.padding(20.dp)) {
                    if (title != null) {
                        Text(title, color = O4T.Text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(14.dp))
                    }
                    val m = if (scroll) Modifier.verticalScroll(rememberScrollState()) else Modifier
                    Column(m, content = content)
                }
            }
        }
    }
}

@Composable
fun fieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = O4T.Text,
    unfocusedTextColor = O4T.Text,
    cursorColor = O4T.Cyan,
    focusedBorderColor = O4T.Cyan,
    unfocusedBorderColor = O4T.Border.copy(alpha = 0.5f),
    focusedLabelColor = O4T.Cyan,
    unfocusedLabelColor = O4T.Muted,
    focusedPlaceholderColor = O4T.Muted,
    unfocusedPlaceholderColor = O4T.Muted,
    focusedContainerColor = O4T.Bg.copy(alpha = 0.5f),
    unfocusedContainerColor = O4T.Bg.copy(alpha = 0.5f)
)

@Composable
fun Field(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    number: Boolean = false,
    secret: Boolean = false
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        modifier = modifier.fillMaxWidth().padding(bottom = 10.dp),
        shape = RoundedCornerShape(14.dp),
        colors = fieldColors(),
        visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(keyboardType = if (number) KeyboardType.Number else if (secret) KeyboardType.Password else KeyboardType.Text)
    )
}

@Composable
fun SolidBtn(text: String, color: Color, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        colors = ButtonDefaults.buttonColors(containerColor = color, contentColor = Color.White)
    ) { Text(text, fontWeight = FontWeight.Bold) }
}

@Composable
fun GhostBtn(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, O4T.Border.copy(alpha = 0.6f)),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = O4T.Text)
    ) { Text(text) }
}

@Composable
fun IconTile(icon: ImageVector, size: Dp = 46.dp, tint: Color = O4T.Cyan, onClick: () -> Unit) {
    Glass(Modifier.size(size), corner = 14.dp, onClick = onClick) {
        Icon(icon, null, tint = tint, modifier = Modifier.align(Alignment.Center))
    }
}

@Composable
fun PillBtn(text: String, icon: ImageVector, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Glass(modifier, corner = 22.dp, onClick = onClick) {
        Row(
            Modifier.padding(horizontal = 10.dp, vertical = 10.dp).align(Alignment.Center),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, null, tint = O4T.Amber, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(text, color = O4T.Text, fontSize = 13.sp, maxLines = 1, textAlign = TextAlign.Center)
        }
    }
}

@Composable
fun BigAction(text: String, icon: ImageVector, color: Color, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Glass(modifier, border = color.copy(alpha = 0.7f), bg = color.copy(alpha = 0.10f), corner = 18.dp, onClick = onClick) {
        Column(
            Modifier.fillMaxWidth().padding(vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(icon, null, tint = color, modifier = Modifier.size(28.dp))
            Spacer(Modifier.height(4.dp))
            Text(text, color = color, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        }
    }
}
