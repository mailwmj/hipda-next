package net.jejer.hipda.feature.threaddetail.interact

import org.junit.Assert.assertEquals
import org.junit.Test

class PollMetadataTest {
    @Test
    fun onlyTheLeadingSiteSeparatorChanges() {
        val url = "https://example.org:8080/a?type=A:B"
        assertEquals("单选投票：$url", formatPollTitle("单选投票 :  $url"))
        assertEquals("多选投票：A:B", formatPollTitle("多选投票  ：  A:B"))
        assertEquals("单选投票：: A:B", formatPollTitle("单选投票:: A:B"))
        assertEquals("距结束还有：12:30 UTC+08:00", formatPollTimer("距结束还有 \t: 12:30 UTC+08:00"))
        for (text in listOf("Note: 单选投票: A:B", "说明: 距结束还有: 10", "a".repeat(50_000) + ": $url", "")) {
            assertEquals(text, formatPollTitle(text))
            assertEquals(text, formatPollTimer(text))
        }
    }

    @Test
    fun removeRedundantChoiceLimitAndDanglingSeparatorsOnlyInTitles() {
        assertEquals("多选投票", formatPollTitle("多选投票: ( 最多可选 2 项 )"))
        assertEquals("多选投票：共有 15 人", formatPollTitle("多选投票：（最多可选 3 项）， 共有 15 人"))
        assertEquals("单选投票，共有 11 人", formatPollTitle("单选投票 , 共有 11 人"))
        assertEquals("单选投票", formatPollTitle("单选投票: "))
        assertEquals("距结束还有：", formatPollTimer("距结束还有:"))
    }
}
