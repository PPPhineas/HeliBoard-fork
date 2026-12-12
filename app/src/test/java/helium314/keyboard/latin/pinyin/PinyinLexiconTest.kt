// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.pinyin

import java.io.File
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PinyinLexiconTest {
    private val dict = PinyinLexicon { File("src/main/assets/pinyin/$it.tsv").inputStream() }

    @Test fun ranksWordsAndCombinesLongerInput() {
        for ((spelling, expected) in mapOf("nihao" to "你好", "zhongguo" to "中国",
                "woxihuanzhongguo" to "我喜欢中国", "shurufa" to "输入法")) {
            assertEquals(PinyinChoice(expected, spelling.length), dict.candidates(spelling).first())
        }
    }

    @Test fun respectsExplicitBoundariesAndRetainsTheUnselectedSuffix() {
        val choices = dict.candidates("xi'an")
        assertTrue(PinyinChoice("西安", 5) in choices)
        assertFalse(choices.any { it.text == "先" })
        assertTrue(PinyinChoice("你", 2) in dict.candidates("nihao"))
        assertTrue(PinyinChoice("女", 2) in dict.candidates("nv"))
        assertTrue(dict.candidates("n").isNotEmpty())
        assertTrue(dict.candidates("v").isEmpty())
    }
}

