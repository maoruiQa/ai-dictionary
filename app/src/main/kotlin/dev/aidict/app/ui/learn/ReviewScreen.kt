package dev.aidict.app.ui.learn

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dev.aidict.app.AppContainer
import dev.aidict.app.R
import dev.aidict.app.data.toSrs
import dev.aidict.app.ui.appViewModel
import dev.aidict.app.ui.common.EmptyHint
import dev.aidict.data.WordWithCard
import dev.aidict.dict.TextNormalizer
import dev.aidict.srs.FsrsScheduler
import dev.aidict.srs.Rating
import dev.aidict.srs.SrsCard
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ReviewUi(val queue: List<WordWithCard> = emptyList(), val done: Int = 0, val revealed: Boolean = false, val loading: Boolean = true, val spelling: Boolean = false, val answer: String = "", val checked: Boolean? = null)

class ReviewViewModel(private val c: AppContainer, private val book: String?) : ViewModel() {
    val ui = MutableStateFlow(ReviewUi())
    val scheduler = FsrsScheduler(desiredRetention = c.settings.current.desiredRetention)

    init {
        viewModelScope.launch { ui.update { it.copy(queue = c.user.dueCards(book), loading = false) } }
    }

    fun reveal() = ui.update { it.copy(revealed = true) }
    fun toggleSpelling() = ui.update { it.copy(spelling = !it.spelling, revealed = false, answer = "", checked = null) }
    fun setAnswer(a: String) = ui.update { it.copy(answer = a) }

    fun check() = ui.update { s ->
        val cur = s.queue.firstOrNull() ?: return@update s
        val ok = TextNormalizer.fold(s.answer.trim()) == TextNormalizer.fold(cur.word.headword)
        s.copy(checked = ok, revealed = true)
    }

    fun intervals(item: WordWithCard): Map<Rating, Long> {
        val card = item.card?.toSrs() ?: SrsCard(due = System.currentTimeMillis())
        return scheduler.preview(card, System.currentTimeMillis())
    }

    fun rate(r: Rating) = viewModelScope.launch {
        val cur = ui.value.queue.firstOrNull() ?: return@launch
        val updated = c.user.review(cur, r, scheduler, if (ui.value.spelling) "spell" else "card")
        ui.update { s ->
            // 学习阶段（几分钟后到期）的卡片放回队尾，本次会话里再见一次
            val rest = s.queue.drop(1)
            val again = if (updated.due - System.currentTimeMillis() < 20 * 60_000) rest + cur.copy(card = updated) else rest
            s.copy(queue = again, done = s.done + 1, revealed = false, answer = "", checked = null)
        }
    }

    fun speak(item: WordWithCard) = c.speaker.speak(item.word.headword, item.word.lang)
}

private fun fmt(ms: Long): String {
    val m = ms / 60_000
    return when {
        m < 60 -> "${m.coerceAtLeast(1)}m"
        m < 60 * 24 -> "${m / 60}h"
        m < 60 * 24 * 30 -> "${m / (60 * 24)}d"
        m < 60 * 24 * 365 -> "%.1fmo".format(m / (60.0 * 24 * 30))
        else -> "%.1fy".format(m / (60.0 * 24 * 365))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReviewScreen(book: String?, onBack: () -> Unit) {
    val vm = appViewModel(key = "review:$book") { ReviewViewModel(it, book) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    Scaffold(topBar = {
        TopAppBar(
            title = { Text(stringResource(R.string.review_progress, ui.done, ui.queue.size)) },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) } },
            actions = { FilterChip(ui.spelling, onClick = vm::toggleSpelling, label = { Text(stringResource(R.string.mode_spelling)) }) },
        )
    }) { pad ->
        val cur = ui.queue.firstOrNull()
        Column(Modifier.padding(pad).fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
            if (ui.loading) { LinearProgressIndicator(Modifier.fillMaxWidth()); return@Column }
            if (cur == null) { EmptyHint(stringResource(R.string.review_done, ui.done)); return@Column }
            val w = cur.word
            if (!ui.spelling) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(w.headword, style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.SemiBold)
                    IconButton(onClick = { vm.speak(cur) }) { Icon(Icons.AutoMirrored.Filled.VolumeUp, stringResource(R.string.speak)) }
                }
                if (ui.revealed) {
                    w.phonetic?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    w.pos?.let { Text(it, style = MaterialTheme.typography.labelMedium) }
                    Text(w.gloss, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
                }
            } else {
                Text(w.gloss, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
                w.pos?.let { Text(it, style = MaterialTheme.typography.labelMedium) }
                OutlinedTextField(ui.answer, vm::setAnswer, singleLine = true, label = { Text(stringResource(R.string.type_the_word)) })
                ui.checked?.let { ok ->
                    Text(
                        if (ok) stringResource(R.string.correct) else stringResource(R.string.answer_was, w.headword),
                        color = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                    )
                }
            }
            if (!ui.revealed) {
                if (ui.spelling) Button(onClick = vm::check) { Text(stringResource(R.string.check)) }
                else Button(onClick = vm::reveal) { Text(stringResource(R.string.show_answer)) }
            } else {
                val iv = vm.intervals(cur)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(Rating.AGAIN to R.string.rate_again, Rating.HARD to R.string.rate_hard, Rating.GOOD to R.string.rate_good, Rating.EASY to R.string.rate_easy).forEach { (r, label) ->
                        val colors = if (r == Rating.AGAIN) ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error) else ButtonDefaults.outlinedButtonColors()
                        OutlinedButton(onClick = { vm.rate(r) }, colors = colors, modifier = Modifier.weight(1f)) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(stringResource(label))
                                Text(fmt(iv[r] ?: 0L), style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }
        }
    }
}
