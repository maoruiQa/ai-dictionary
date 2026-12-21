package dev.aidict.dict

import dev.aidict.model.SourceRef

enum class PackKind { DICT, SENTENCES }

/** 词库包 meta 表的内容。 */
data class PackMeta(
    val id: String,
    val name: String,
    val kind: PackKind,
    val srcLang: String,
    /** 释义语言；例句包里是逗号分隔的译文语言列表。 */
    val glossLang: String,
    val sourceId: String,
    val sourceName: String,
    val license: String,
    val url: String?,
    val attribution: String,
    val version: String,
    val entryCount: Int,
    val schemaVersion: Int,
) {
    val source: SourceRef get() = SourceRef(id = id, name = name, license = license, url = url)
    val glossLangs: Set<String> get() = glossLang.split(',').filter { it.isNotBlank() }.toSet()

    companion object {
        const val SUPPORTED_SCHEMA = 1

        fun fromMap(m: Map<String, String>): PackMeta = PackMeta(
            id = m.getValue("id"),
            name = m["name"] ?: m.getValue("id"),
            kind = if (m["kind"] == "sentences") PackKind.SENTENCES else PackKind.DICT,
            srcLang = m.getValue("src_lang"),
            glossLang = m["gloss_lang"] ?: "",
            sourceId = m["source_id"] ?: "",
            sourceName = m["source_name"] ?: "",
            license = m["license"] ?: "",
            url = m["url"],
            attribution = m["attribution"] ?: "",
            version = m["version"] ?: "",
            entryCount = m["entry_count"]?.toIntOrNull() ?: 0,
            schemaVersion = m["schema_version"]?.toIntOrNull() ?: 0,
        )
    }
}
