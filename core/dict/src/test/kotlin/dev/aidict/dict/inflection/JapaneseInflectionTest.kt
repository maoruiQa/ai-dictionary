package dev.aidict.dict.inflection

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class JapaneseInflectionTest {
    private fun verb(hw: String, forms: List<Pair<String, List<String>>> = emptyList(), tags: List<String> = emptyList()) =
        assertNotNull(Inflections.build(entry(hw, "ja", "verb", forms, tags = tags)), hw)

    private fun adj(hw: String, forms: List<Pair<String, List<String>>> = emptyList(), tags: List<String> = emptyList()) =
        assertNotNull(Inflections.build(entry(hw, "ja", "adj", forms, tags = tags)), hw)

    private fun InflectionView.v(row: String): FormCell =
        tables.first { it.title == "ja.verb" }.groups.flatMap { it.rows }.first { it.label == row }.cells[0]

    private fun InflectionView.a(row: String): FormCell =
        tables.first { it.title == "ja.adj" }.groups.flatMap { it.rows }.first { it.label == row }.cells[0]

    @Test
    fun ichidanFromRealData() {
        val v = assertNotNull(Inflections.build(fixture("ja-taberu-verb")))
        assertEquals(listOf("ja.ichidan"), v.badges)
        assertEquals("食べる（たべる）", v.v("ja.dict").text)
        assertEquals("食べます（たべます）", v.v("ja.masu").text)
        assertEquals("食べません（たべません）", v.v("ja.masen").text)
        assertEquals("食べました（たべました）", v.v("ja.mashita").text)
        assertEquals("食べませんでした（たべませんでした）", v.v("ja.masendeshita").text)
        assertEquals("食べましょう（たべましょう）", v.v("ja.mashou").text)
        assertEquals("食べない（たべない）", v.v("ja.nai").text)
        assertEquals("食べなかった（たべなかった）", v.v("ja.nakatta").text)
        assertEquals("食べた（たべた）", v.v("ja.ta").text)
        assertEquals("食べて（たべて）", v.v("ja.te").text)
        assertEquals("食べれば（たべれば）", v.v("ja.ba").text)
        assertEquals("食べたら（たべたら）", v.v("ja.tara").text)
        assertEquals("食べられる（たべられる）", v.v("ja.potential").text)
        assertEquals("食べられる（たべられる）", v.v("ja.passive").text)
        assertEquals("食べさせる（たべさせる）", v.v("ja.causative").text)
        assertEquals("食べさせられる（たべさせられる）", v.v("ja.causpass").text)
        assertEquals("食べよう（たべよう）", v.v("ja.volitional").text)
        assertEquals("食べろ（たべろ）", v.v("ja.imperative").text)
        assertEquals("食べるな（たべるな）", v.v("ja.prohibitive").text)
        assertEquals("食べたい（たべたい）", v.v("ja.tai").text)
        assertEquals("食べ（たべ）", v.v("ja.renyou").text)
        assertTrue(v.tables.flatMap { it.groups }.flatMap { it.rows }.flatMap { it.cells }.none { it.irregular })
        assertEquals("食べます（たべます）", v.summary("sum.masu").value)
    }

    @Test
    fun ikuHasIrregularTeAndTa() {
        val v = assertNotNull(Inflections.build(fixture("ja-iku-verb")))
        assertEquals(listOf("ja.godan"), v.badges)
        assertEquals(FormCell("行って（いって）", irregular = true), v.v("ja.te"))
        assertEquals(FormCell("行った（いった）", irregular = true), v.v("ja.ta"))
        assertTrue(v.v("ja.tara").irregular)
        assertEquals("行きます（いきます）", v.v("ja.masu").text)
        assertFalse(v.v("ja.masu").irregular)
        assertEquals("行かない（いかない）", v.v("ja.nai").text)
        assertEquals("行ける（いける）", v.v("ja.potential").text)
        assertEquals("行かれる（いかれる）", v.v("ja.passive").text)
        assertEquals("行こう（いこう）", v.v("ja.volitional").text)
        assertEquals("行け（いけ）", v.v("ja.imperative").text)
        assertTrue(v.summary("sum.te").irregular)
    }

    @Test
    fun iAdjectiveFromRealData() {
        val v = assertNotNull(Inflections.build(fixture("ja-takai-adj")))
        assertEquals(listOf("ja.adj-i"), v.badges)
        assertEquals("高い（たかい）", v.a("ja.dict").text)
        assertEquals("高くない（たかくない）", v.a("ja.nai").text)
        assertEquals("高かった（たかかった）", v.a("ja.ta").text)
        assertEquals("高くなかった（たかくなかった）", v.a("ja.nakatta").text)
        assertEquals("高くて（たかくて）", v.a("ja.te").text)
        assertEquals("高ければ（たかければ）", v.a("ja.ba").text)
        assertEquals("高かったら（たかかったら）", v.a("ja.tara").text)
        assertEquals("高く（たかく）", v.a("ja.adverbial").text)
        assertEquals("高さ（たかさ）", v.a("ja.noun").text)
        assertEquals("高そう（たかそう）", v.a("ja.sou").text)
        assertEquals("高いです（たかいです）", v.a("ja.desu").text)
        assertEquals("高くないです（たかくないです）", v.a("ja.desu.nai").text)
        assertEquals("高かったです（たかかったです）", v.a("ja.desu.ta").text)
        assertEquals("高くなかったです（たかくなかったです）", v.a("ja.desu.nakatta").text)
        assertTrue(v.tables.flatMap { it.groups }.flatMap { it.rows }.flatMap { it.cells }.none { it.irregular })
    }

    @Test
    fun godanEndings() {
        data class T(val hw: String, val nai: String, val masu: String, val te: String, val ta: String, val ba: String,
                     val pot: String, val pas: String, val cau: String, val vol: String, val imp: String)
        val cases = listOf(
            T("書く", "書かない", "書きます", "書いて", "書いた", "書けば", "書ける", "書かれる", "書かせる", "書こう", "書け"),
            T("泳ぐ", "泳がない", "泳ぎます", "泳いで", "泳いだ", "泳げば", "泳げる", "泳がれる", "泳がせる", "泳ごう", "泳げ"),
            T("話す", "話さない", "話します", "話して", "話した", "話せば", "話せる", "話される", "話させる", "話そう", "話せ"),
            T("待つ", "待たない", "待ちます", "待って", "待った", "待てば", "待てる", "待たれる", "待たせる", "待とう", "待て"),
            T("死ぬ", "死なない", "死にます", "死んで", "死んだ", "死ねば", "死ねる", "死なれる", "死なせる", "死のう", "死ね"),
            T("遊ぶ", "遊ばない", "遊びます", "遊んで", "遊んだ", "遊べば", "遊べる", "遊ばれる", "遊ばせる", "遊ぼう", "遊べ"),
            T("読む", "読まない", "読みます", "読んで", "読んだ", "読めば", "読める", "読まれる", "読ませる", "読もう", "読め"),
            T("買う", "買わない", "買います", "買って", "買った", "買えば", "買える", "買われる", "買わせる", "買おう", "買え"),
            T("取る", "取らない", "取ります", "取って", "取った", "取れば", "取れる", "取られる", "取らせる", "取ろう", "取れ"),
            T("帰る", "帰らない", "帰ります", "帰って", "帰った", "帰れば", "帰れる", "帰られる", "帰らせる", "帰ろう", "帰れ"),
        )
        for (c in cases) {
            val v = verb(c.hw)
            assertEquals(listOf("ja.godan"), v.badges, c.hw)
            assertEquals(c.hw, v.v("ja.dict").text)
            assertEquals(c.nai, v.v("ja.nai").text, c.hw)
            assertEquals(c.masu, v.v("ja.masu").text, c.hw)
            assertEquals(c.te, v.v("ja.te").text, c.hw)
            assertEquals(c.ta, v.v("ja.ta").text, c.hw)
            assertEquals(c.ba, v.v("ja.ba").text, c.hw)
            assertEquals(c.pot, v.v("ja.potential").text, c.hw)
            assertEquals(c.pas, v.v("ja.passive").text, c.hw)
            assertEquals(c.cau, v.v("ja.causative").text, c.hw)
            assertEquals(c.vol, v.v("ja.volitional").text, c.hw)
            assertEquals(c.imp, v.v("ja.imperative").text, c.hw)
            assertEquals(c.hw + "な", v.v("ja.prohibitive").text)
            assertFalse(v.v("ja.te").irregular, c.hw)
        }
        assertEquals("書かせられる / 書かされる", verb("書く").v("ja.causpass").text)
        assertEquals("話させられる", verb("話す").v("ja.causpass").text)
        assertEquals("書きたい", verb("書く").v("ja.tai").text)
        assertEquals("書き", verb("書く").v("ja.renyou").text)
    }

    @Test
    fun ichidanVsGodanInference() {
        // 帰る 等 -eru/-iru 形的五段例外
        for (hw in listOf("帰る", "入る", "走る", "知る", "要る", "切る", "減る", "喋る", "滑る", "蹴る", "握る", "限る", "参る", "混じる", "照る")) {
            assertEquals(listOf("ja.godan"), verb(hw).badges, hw)
        }
        for (hw in listOf("食べる", "見る", "起きる", "寝る", "考える", "借りる")) {
            assertEquals(listOf("ja.ichidan"), verb(hw).badges, hw)
        }
        assertEquals("見られる", verb("見る").v("ja.passive").text)
        assertEquals("借りて", verb("借りる").v("ja.te").text)
        // 词库的否定形决定：假名写的 かえる 既可能是 帰る 也可能是 変える
        val godan = verb("かえる", listOf("かえらない" to listOf("negative")))
        assertEquals(listOf("ja.godan"), godan.badges)
        assertEquals("かえって", godan.v("ja.te").text)
        val ichidan = verb("かえる", listOf("かえない" to listOf("negative")))
        assertEquals(listOf("ja.ichidan"), ichidan.badges)
        // JMdict 的类别标签优先
        assertEquals(listOf("ja.ichidan"), verb("着る", tags = listOf("jaclass:v1")).badges)
        assertEquals(listOf("ja.godan"), verb("切る", tags = listOf("jaclass:v5r")).badges)
        // 片假名
        assertEquals("サボって", verb("サボる").v("ja.te").text)
        // 自/他
        assertTrue("ja.transitive" in verb("食べる", tags = listOf("vt")).badges)
        assertTrue("ja.intransitive" in verb("開く", tags = listOf("vi")).badges)
    }

    @Test
    fun kuru() {
        val v = verb("来る")
        assertEquals(listOf("ja.kuru"), v.badges)
        assertEquals("来ます", v.v("ja.masu").text)
        assertEquals("来ない", v.v("ja.nai").text)
        assertEquals("来た", v.v("ja.ta").text)
        assertEquals("来て", v.v("ja.te").text)
        assertEquals("来れば", v.v("ja.ba").text)
        assertEquals("来られる", v.v("ja.potential").text)
        assertEquals("来させる", v.v("ja.causative").text)
        assertEquals("来よう", v.v("ja.volitional").text)
        assertEquals("来い", v.v("ja.imperative").text)
        assertTrue(v.v("ja.masu").irregular && v.v("ja.nai").irregular && v.v("ja.te").irregular)
        assertFalse(v.v("ja.dict").irregular)
        // 有读音：汉字写法 + 假名
        val r = verb("来る", listOf("くる" to listOf("kana")))
        assertEquals("来ます（きます）", r.v("ja.masu").text)
        assertEquals("来ない（こない）", r.v("ja.nai").text)
        assertEquals("来れば（くれば）", r.v("ja.ba").text)
        assertEquals("来い（こい）", r.v("ja.imperative").text)
        // 假名写的 くる / 持って来る
        assertEquals("きます", verb("くる").v("ja.masu").text)
        assertEquals("持って来ます", verb("持って来る").v("ja.masu").text)
        assertEquals(listOf("ja.ichidan"), verb("出来る").badges)
    }

    @Test
    fun suru() {
        val v = verb("勉強する", listOf("べんきょうする" to listOf("hiragana")))
        assertEquals(listOf("ja.suru"), v.badges)
        assertEquals("勉強します（べんきょうします）", v.v("ja.masu").text)
        assertEquals("勉強しない（べんきょうしない）", v.v("ja.nai").text)
        assertEquals("勉強して（べんきょうして）", v.v("ja.te").text)
        assertEquals("勉強した（べんきょうした）", v.v("ja.ta").text)
        assertEquals("勉強すれば（べんきょうすれば）", v.v("ja.ba").text)
        assertEquals("勉強できる（べんきょうできる）", v.v("ja.potential").text)
        assertEquals("勉強される（べんきょうされる）", v.v("ja.passive").text)
        assertEquals("勉強させる（べんきょうさせる）", v.v("ja.causative").text)
        assertEquals("勉強しよう（べんきょうしよう）", v.v("ja.volitional").text)
        assertEquals("勉強しろ（べんきょうしろ）", v.v("ja.imperative").text)
        assertTrue(v.v("ja.masu").irregular)
        val bare = verb("する")
        assertEquals("します", bare.v("ja.masu").text)
        assertEquals("しない", bare.v("ja.nai").text)
        // JMdict 的 vs：名词 + する
        val noun = assertNotNull(Inflections.build(entry("散歩", "ja", "noun", emptyList(), tags = listOf("jaclass:vs"))))
        assertEquals("散歩します", noun.v("ja.masu").text)
        assertEquals("散歩する", noun.v("ja.dict").text)
        assertEquals(listOf("ja.suru"), noun.badges)
    }

    @Test
    fun specialGodanClasses() {
        val aru = verb("ある")
        assertEquals(FormCell("ない", irregular = true), aru.v("ja.nai"))
        assertEquals(FormCell("なかった", irregular = true), aru.v("ja.nakatta"))
        assertEquals("あります", aru.v("ja.masu").text)
        assertEquals("あった", aru.v("ja.ta").text)
        assertFalse(aru.v("ja.masu").irregular)
        val nasaru = verb("なさる")
        assertEquals(listOf("ja.godan"), nasaru.badges)
        assertEquals(FormCell("なさい", irregular = true), nasaru.v("ja.imperative"))
        assertEquals(FormCell("なさいます", irregular = true), nasaru.v("ja.masu"))
        assertEquals("なさって", nasaru.v("ja.te").text)
        assertEquals("なさらない", nasaru.v("ja.nai").text)
        for (hw in listOf("くださる", "いらっしゃる", "おっしゃる", "ござる")) {
            assertEquals(hw.dropLast(1) + "います", verb(hw).v("ja.masu").text, hw)
            assertEquals(hw.dropLast(1) + "い", verb(hw).v("ja.imperative").text, hw)
        }
        val tou = verb("問う", tags = listOf("jaclass:v5u-s"))
        assertEquals(FormCell("問うて", irregular = true), tou.v("ja.te"))
        assertEquals("問うた", tou.v("ja.ta").text)
        assertEquals("問わない", tou.v("ja.nai").text)
        val iku = verb("行く")
        assertEquals("行って", iku.v("ja.te").text)
        assertTrue(iku.v("ja.te").irregular)
        assertEquals("持って行った", verb("持って行く").v("ja.ta").text)
        assertEquals("行きます", iku.v("ja.masu").text)
    }

    @Test
    fun naAdjective() {
        val v = adj("静か", listOf("しずか" to listOf("hiragana")))
        assertEquals(listOf("ja.adj-na"), v.badges)
        assertEquals("静かだ（しずかだ）", v.a("ja.da").text)
        assertEquals("静かです（しずかです）", v.a("ja.desu").text)
        assertEquals("静かではない（しずかではない）", v.a("ja.dewanai").text)
        assertEquals("静かじゃない（しずかじゃない）", v.a("ja.janai").text)
        assertEquals("静かだった（しずかだった）", v.a("ja.datta").text)
        assertEquals("静かではなかった（しずかではなかった）", v.a("ja.dewanakatta").text)
        assertEquals("静かで（しずかで）", v.a("ja.de").text)
        assertEquals("静かなら（しずかなら）", v.a("ja.nara").text)
        assertEquals("静かな（しずかな）", v.a("ja.attributive").text)
        assertEquals("静かに（しずかに）", v.a("ja.adverbial").text)
        assertEquals("きれいだ", adj("きれい").a("ja.da").text)
        assertEquals(listOf("ja.adj-na"), adj("きれい").badges)
        assertEquals(listOf("ja.adj-na"), adj("有名").badges)
        assertEquals(listOf("ja.adj-na"), adj("元気", tags = listOf("jaclass:adj-na")).badges)
    }

    @Test
    fun iiIsIrregular() {
        val v = adj("いい")
        assertEquals(listOf("ja.adj-i"), v.badges)
        assertEquals(FormCell("いい"), v.a("ja.dict"))
        assertEquals(FormCell("よくない", irregular = true), v.a("ja.nai"))
        assertEquals(FormCell("よかった", irregular = true), v.a("ja.ta"))
        assertEquals(FormCell("よくなかった", irregular = true), v.a("ja.nakatta"))
        assertEquals(FormCell("よくて", irregular = true), v.a("ja.te"))
        assertEquals(FormCell("よければ", irregular = true), v.a("ja.ba"))
        assertEquals(FormCell("よく", irregular = true), v.a("ja.adverbial"))
        assertEquals(FormCell("いいです"), v.a("ja.desu"))
        assertEquals("かっこよくない", adj("かっこいい").a("ja.nai").text)
        // 良い 写法按 jaclass 判断
        assertEquals("良くない", adj("良い", tags = listOf("jaclass:adj-ix")).a("ja.nai").text)
        assertTrue(adj("良い", tags = listOf("jaclass:adj-ix")).a("ja.nai").irregular)
        // 普通的 い形容词（よい 本身规则）
        assertFalse(adj("よい").a("ja.nai").irregular)
        assertEquals("美味しくない", adj("美味しい").a("ja.nai").text)
    }

    @Test
    fun unsupportedReturnsNull() {
        assertNull(JapaneseInflection.build(entry("犬", "ja", "noun", emptyList())))
        assertNull(JapaneseInflection.build(entry("ご飯", "ja", "verb", emptyList())))
    }
}
