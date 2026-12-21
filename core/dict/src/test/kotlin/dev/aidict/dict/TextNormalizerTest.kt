package dev.aidict.dict

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

class TextNormalizerTest {
    /** 与 Python 端共用同一份向量，保证词库包的索引键和 App 查询键一致。 */
    @Test
    fun sharedVectorsMatchPython() {
        val file = generateSequence(File("").absoluteFile) { it.parentFile }
            .map { File(it, "tools/packbuilder/testdata/normalize_vectors.json") }
            .first { it.exists() }
        val vectors = Json.parseToJsonElement(file.readText()).jsonArray
        for (v in vectors) {
            val o = v.jsonObject
            val input = o.getValue("in").jsonPrimitive.content
            assertEquals(o.getValue("norm").jsonPrimitive.content, TextNormalizer.norm(input), "norm($input)")
            assertEquals(o.getValue("fold").jsonPrimitive.content, TextNormalizer.fold(input), "fold($input)")
        }
    }

    @Test
    fun editDistanceHandlesTransposition() {
        assertEquals(1, editDistance("hause", "haus"))
        assertEquals(1, editDistance("hasu", "haus"))
        assertEquals(0, editDistance("x", "x"))
    }
}
