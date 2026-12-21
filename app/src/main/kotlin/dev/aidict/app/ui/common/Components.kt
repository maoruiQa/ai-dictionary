package dev.aidict.app.ui.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.heightIn
import dev.aidict.ai.Verification
import dev.aidict.app.R
import dev.aidict.app.ui.theme.Marks
import dev.aidict.model.Languages
import java.util.Locale

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier, trailing: @Composable (() -> Unit)? = null) {
    Row(modifier.fillMaxWidth().padding(top = 16.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f))
        trailing?.invoke()
    }
}

/** 小标签：来源、许可证、词性等。 */
@Composable
fun Tag(text: String, color: Color = MaterialTheme.colorScheme.secondaryContainer, onColor: Color = MaterialTheme.colorScheme.onSecondaryContainer) {
    Surface(color = color, shape = RoundedCornerShape(4.dp)) {
        Text(text, style = MaterialTheme.typography.labelSmall, color = onColor, modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp))
    }
}

@Composable
fun VerificationMark(v: Verification, modifier: Modifier = Modifier) {
    val (icon, color, desc) = when (v) {
        Verification.VERIFIED -> Triple(Icons.Default.Check, Marks.verified, stringResource(R.string.mark_verified))
        Verification.AI_GENERATED -> Triple(Icons.Default.AutoAwesome, Marks.ai, stringResource(R.string.mark_ai))
        Verification.UNVERIFIED -> Triple(Icons.Default.Warning, Marks.warning, stringResource(R.string.mark_unverified))
    }
    Icon(icon, desc, tint = color, modifier = modifier.size(16.dp))
}

/** 语言名：界面是中文时显示中文名，否则显示本地名。 */
fun langName(code: String): String {
    val l = Languages.get(code) ?: return code
    return if (Locale.getDefault().language == "zh") l.chineseName else l.nativeName
}

@Composable
fun LanguagePickerDialog(
    title: String,
    selected: String?,
    options: List<String> = Languages.all.map { it.code },
    allowAuto: Boolean = false,
    onDismiss: () -> Unit,
    onPick: (String?) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            LazyColumn(Modifier.heightIn(max = 420.dp)) {
                if (allowAuto) item {
                    ListItem(
                        headlineContent = { Text(stringResource(R.string.lang_auto)) },
                        leadingContent = { RadioButton(selected == null, onClick = { onPick(null) }) },
                        modifier = Modifier.clickable { onPick(null) },
                    )
                }
                items(options) { code ->
                    ListItem(
                        headlineContent = { Text(langName(code)) },
                        supportingContent = { Text(code) },
                        leadingContent = { RadioButton(selected == code, onClick = { onPick(code) }) },
                        modifier = Modifier.clickable { onPick(code) },
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) } },
    )
}

@Composable
fun EmptyHint(text: String, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null) {
    Column(modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        action?.invoke()
    }
}

fun formatBytes(b: Long): String = when {
    b >= 1L shl 30 -> "%.1f GB".format(b / (1L shl 30).toDouble())
    b >= 1L shl 20 -> "%.0f MB".format(b / (1L shl 20).toDouble())
    b >= 1L shl 10 -> "%.0f KB".format(b / 1024.0)
    else -> "$b B"
}

@Composable
fun Bold(text: String, modifier: Modifier = Modifier) = Text(text, fontWeight = FontWeight.SemiBold, modifier = modifier)

val ScreenPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)

@Composable
fun Centered(content: @Composable () -> Unit) = Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { content() }
