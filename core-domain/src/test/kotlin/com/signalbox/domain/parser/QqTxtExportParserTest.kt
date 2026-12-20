package com.signalbox.domain.parser

import com.signalbox.domain.model.SignalSource
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDateTime

class QqTxtExportParserTest {

    private val parser = QqTxtExportParser()

    @Test
    fun `detects standard QQ exported TXT and rejects single normal notice`() {
        val qqExport = """
            消息记录（此消息记录为文本格式，不支持重新导入）
            ================================================================
            消息分组:我的群聊
            ================================================================
            消息对象:2026秋操作系统通知群
            ================================================================

            2026-12-18 19:20:05 助教(10086)
            @全体成员 实验三报告请于明天晚上23:59前提交至学习通

            2026-12-18 19:21:10 小明(20001)
            收到谢谢助教
        """.trimIndent()

        assertTrue(parser.isLikelyQqExport(qqExport))
        assertFalse(parser.isLikelyQqExport("@全体成员 明天23:59前提交实验三报告"))
    }

    @Test
    fun `parses relevant messages anchored to each message timestamp and skips casual chat`() {
        val qqExport = """
            消息对象:2026秋数据结构通知群
            ================================================================

            2026-12-10 10:00:00 班长(11111)
            大家中午吃啥

            2026-12-10 14:30:00 张老师(22222)
            @全体成员 请于明天22:00前将数据结构实验四报告发到邮箱 ds_ta@uni.edu.cn，命名：学号-姓名-实验四

            2026-12-11 09:15:00 小王(33333)
            好的老师

            2026-12-12 20:00:00 助教<ta@uni.edu.cn>
            下周一晚8点前在学习通完成第三次测验，别忘了！
        """.trimIndent()

        val items = parser.parse(qqExport)
        assertEquals(2, items.size)

        val first = items[0]
        assertEquals(SignalSource.QQ, first.primarySource)
        assertEquals("2026秋数据结构通知群", first.courseOrGroup)
        assertEquals(LocalDateTime.of(2026, 12, 11, 22, 0), first.deadline)
        assertEquals("ds_ta@uni.edu.cn", first.submissionInfo.target)
        assertEquals("学号-姓名-实验四", first.submissionInfo.namingTemplate)

        val second = items[1]
        assertEquals(LocalDateTime.of(2026, 12, 14, 20, 0), second.deadline)
        assertEquals("学习通", second.submissionInfo.method)
    }
}
