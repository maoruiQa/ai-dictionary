package dev.aidict.app.capture

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.aidict.app.MainActivity
import dev.aidict.app.R
import dev.aidict.app.container
import dev.aidict.app.ui.common.langName
import dev.aidict.app.ui.theme.AiDictTheme
import dev.aidict.model.LookupResult
import kotlinx.coroutines.launch

/**
 * 系统文本选择菜单（PROCESS_TEXT）和分享入口：在当前应用上弹出半屏释义卡片，不打断阅读。
 */
class QuickLookupActivity : ComponentActivity() {
    @OptIn(ExperimentalLayoutApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val raw = intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT) ?: intent.getCharSequenceExtra(Intent.EXTRA_TEXT) ?: ""
        val text = raw.toString().trim().take(200)
        if (text.isEmpty()) { finish(); return }
        val c = container
        setContent {
            val s by c.settings.flow.collectAsStateWithLifecycle()
            var result by remember { mutableStateOf<LookupResult?>(null) }
            var saved by remember { mutableStateOf(false) }
            val scope = rememberCoroutineScope()
            LaunchedEffect(text) {
                result = c.lookup.lookup(text, null, s.targetLang)
                result?.hits?.firstOrNull()?.let { h -> c.user.recordLookup(h.entry.headword, h.entry.lang, s.targetLang) }
            }
            AiDictTheme(s.theme, s.fontScale) {
                Box(
                    Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.32f))
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { finish() },
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    Surface(
                        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
                        modifier = Modifier.fillMaxWidth().heightIn(max = 520.dp)
                            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { },
                    ) {
                        Column(Modifier.navigationBarsPadding().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            val r = result
                            val first = r?.hits?.firstOrNull()?.entry
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(first?.headword ?: text, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                                if (first != null) IconButton(onClick = { c.speaker.speak(first.headword, first.lang) }) { Icon(Icons.AutoMirrored.Filled.VolumeUp, stringResource(R.string.speak)) }
                            }
                            when {
                                r == null -> CircularProgressIndicator()
                                r.isEmpty -> Text(stringResource(R.string.no_offline_result))
                                else -> {
                                    first?.pronunciations?.firstOrNull { it.ipa != null }?.let { Text(it.ipa!!, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                                    val cands = r.candidates.filter { it.lang == s.targetLang }.take(8)
                                    if (cands.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        cands.forEach { AssistChip(onClick = {}, label = { Text(it.term) }) }
                                    }
                                    r.hits.take(3).forEach { h ->
                                        Text(listOfNotNull(h.entry.pos, h.entry.source.name).joinToString(" · ") + " → " + langName(h.entry.glossLang), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                                        h.entry.senses.take(3).forEachIndexed { i, sense -> Text("${i + 1}. " + sense.glosses.joinToString("; ")) }
                                    }
                                }
                            }
                            Row {
                                TextButton(onClick = {
                                    startActivity(Intent(this@QuickLookupActivity, MainActivity::class.java).putExtra(MainActivity.EXTRA_LOOKUP, text).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
                                    finish()
                                }) { Text(stringResource(R.string.open_in_app)) }
                                if (first != null) Button(onClick = {
                                    scope.launch {
                                        val book = s.defaultWordbook.ifBlank { c.user.ensureDefaultWordbook(getString(R.string.default_wordbook)).id }
                                        val gloss = r?.candidates?.filter { it.lang == s.targetLang }?.take(4)?.joinToString("；") { it.term }?.ifBlank { null }
                                            ?: first.senses.take(3).joinToString("; ") { it.glosses.first() }
                                        c.user.addWord(book, first.headword, first.lang, s.targetLang, gloss, first.pos, first.pronunciations.firstOrNull { it.ipa != null }?.ipa)
                                        saved = true
                                    }
                                }, enabled = !saved) { Text(stringResource(if (saved) R.string.added else R.string.add_to_wordbook)) }
                            }
                        }
                    }
                }
            }
        }
    }
}
