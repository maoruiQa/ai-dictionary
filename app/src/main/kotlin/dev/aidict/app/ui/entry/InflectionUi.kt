package dev.aidict.app.ui.entry

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import android.content.ClipData
import android.content.ClipboardManager
import android.widget.Toast
import dev.aidict.app.R
import dev.aidict.app.ui.common.Tag
import dev.aidict.dict.inflection.FormCell
import dev.aidict.dict.inflection.FormGroup
import dev.aidict.dict.inflection.InflectionLabels
import dev.aidict.dict.inflection.InflectionView
import dev.aidict.dict.inflection.Inflections
import dev.aidict.model.DictionaryHit
import dev.aidict.model.Entry

/**
 * 每个（语言, 词头, 词性）只生成一次变位表：选词形最全的那条词条生成，挂在该组第一张卡片上。
 * 返回 (packId, entryId) → (生成所用的词条, 表格)。
 */
fun inflectionsFor(hits: List<DictionaryHit>): Map<Pair<String, Long>, Pair<Entry, InflectionView>> {
    val out = mutableMapOf<Pair<String, Long>, Pair<Entry, InflectionView>>()
    hits.groupBy { Triple(it.entry.lang, it.entry.headword, it.entry.pos) }.values.forEach { group ->
        val src = Inflections.bestSource(group.map { it.entry }) ?: return@forEach
        val view = Inflections.build(src) ?: return@forEach
        val first = group.first()
        out[first.packId to first.entryId] = src to view
    }
    return out
}

@Composable
private fun uiLang(): String = LocalConfiguration.current.locales[0].language

@Composable
private fun label(key: String): String = InflectionLabels.text(key, uiLang())

/** 词条卡片上的变位摘要：标记 + 主要形式（不规则的标红）+ 打开完整表格的按钮。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun InflectionSummary(view: InflectionView, onOpen: () -> Unit) {
    val irregular = MaterialTheme.colorScheme.error
    Column(Modifier.padding(top = 6.dp)) {
        if (view.badges.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                view.badges.forEach { Tag(label(it), MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer) }
            }
        }
        if (view.summary.isNotEmpty()) {
            val lang = uiLang()
            Text(
                buildAnnotatedString {
                    view.summary.forEachIndexed { i, s ->
                        if (i > 0) append("   ")
                        withStyle(SpanStyle(color = MaterialTheme.colorScheme.onSurfaceVariant)) { append(InflectionLabels.text(s.label, lang) + " ") }
                        withStyle(SpanStyle(fontWeight = FontWeight.Medium, color = if (s.irregular) irregular else MaterialTheme.colorScheme.onSurface)) { append(s.value) }
                    }
                },
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        if (view.tables.isNotEmpty()) TextButton(onClick = onOpen) { Text(stringResource(R.string.inflection_open)) }
    }
}

/** 完整变位/变格表：按表分页（直陈式、虚拟式…），每组一张卡片。点按朗读，长按复制。 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun InflectionSheet(headword: String, view: InflectionView, onDismiss: () -> Unit, speak: (String) -> Unit) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var tab by remember { mutableIntStateOf(0) }
    val context = LocalContext.current
    val copied = stringResource(R.string.inflection_copied)
    val copy: (String) -> Unit = { t ->
        context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText(headword, t))
        Toast.makeText(context, copied, Toast.LENGTH_SHORT).show()
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet) {
        Column(Modifier.fillMaxHeight(0.92f)) {
            Text(headword, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 16.dp))
            if (view.badges.isNotEmpty()) FlowRow(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                view.badges.forEach { Tag(label(it), MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer) }
            }
            Text(stringResource(R.string.inflection_legend), style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.outline, modifier = Modifier.padding(horizontal = 16.dp))
            if (view.tables.size > 1) {
                PrimaryScrollableTabRow(selectedTabIndex = tab, edgePadding = 8.dp) {
                    view.tables.forEachIndexed { i, t -> Tab(selected = tab == i, onClick = { tab = i }, text = { Text(label(t.title)) }) }
                }
            }
            val table = view.tables.getOrNull(tab) ?: return@Column
            LazyColumn(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
                items(table.groups, key = { table.title + it.title }) { g -> GroupCard(g, speak, copy) }
            }
        }
    }
}

/**
 * 一组表格。两列以内（人称变位、单复数变格）按屏宽均分，不需要横向滚动；
 * 列多的（德语形容词 阳/阴/中/复）用固定列宽并允许横向滚动。
 */
@Composable
private fun GroupCard(g: FormGroup, speak: (String) -> Unit, copy: (String) -> Unit) {
    val wide = g.columns.size > 2
    val labelWidth = if (g.columns.isEmpty()) 116.dp else 84.dp
    Card(Modifier.fillMaxWidth().padding(vertical = 6.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.padding(12.dp).then(if (wide) Modifier.horizontalScroll(rememberScrollState()) else Modifier)) {
            Text(label(g.title), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
            if (g.columns.isNotEmpty()) {
                Row(Modifier.padding(top = 4.dp)) {
                    Spacer(Modifier.width(labelWidth))
                    g.columns.forEach { c ->
                        Text(label(c), if (wide) Modifier.width(WIDE_CELL) else Modifier.weight(1f),
                            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                HorizontalDivider()
            }
            g.rows.forEach { r ->
                Row(Modifier.padding(vertical = 3.dp)) {
                    Text(label(r.label), Modifier.width(labelWidth), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    r.cells.forEach { c -> Cell(c, if (wide) Modifier.width(WIDE_CELL) else Modifier.weight(1f), speak, copy) }
                }
            }
        }
    }
}

private val WIDE_CELL = 124.dp

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Cell(c: FormCell, modifier: Modifier, speak: (String) -> Unit, copy: (String) -> Unit) {
    val clickable = c != FormCell.EMPTY
    Text(
        c.text,
        modifier = if (clickable) modifier.combinedClickable(
            onClick = { speak(c.text.substringBefore(" / ")) },
            onLongClick = { copy(c.text) },
        ) else modifier,
        style = MaterialTheme.typography.bodyMedium,
        fontWeight = FontWeight.Medium,
        color = if (c.irregular) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
    )
}
