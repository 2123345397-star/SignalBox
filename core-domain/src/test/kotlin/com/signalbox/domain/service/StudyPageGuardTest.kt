package com.signalbox.domain.service

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class StudyPageGuardTest {

    @Test
    fun `allows regular chaoxing homework and review pages`() {
        assertTrue(
            StudyPageGuard.isStudyAssistantAllowed(
                url = "https://mooc1.chaoxing.com/mooc2/work/list?courseId=123&classId=456",
                title = "作业列表",
                bodySnippet = "数据结构第三次作业 未提交"
            )
        )
        assertTrue(
            StudyPageGuard.isStudyAssistantAllowed(
                url = "https://i.chaoxing.com/base",
                title = "个人空间"
            )
        )
        assertTrue(
            StudyPageGuard.isStudyAssistantAllowed(
                url = "https://mooc1.chaoxing.com/mooc-ans/work/doHomeWorkNew?courseId=1&workId=2",
                title = "实验练习三",
                bodySnippet = "1. 单选题 二叉树第k层最多有多少个结点？"
            )
        )
    }

    @Test
    fun `blocks exam pages by url, query, title, and countdown snippet`() {
        assertFalse(
            StudyPageGuard.isStudyAssistantAllowed(
                url = "https://mooc1.chaoxing.com/exam-ans/exam/test/reVersionTestStartNew?courseId=1",
                title = "作答"
            )
        )
        assertFalse(
            StudyPageGuard.isStudyAssistantAllowed(
                url = "https://mooc2-ans.chaoxing.com/mooc2-ans/exam/list",
                title = "课程列表"
            )
        )
        assertFalse(
            StudyPageGuard.isStudyAssistantAllowed(
                url = "https://mooc1.chaoxing.com/work/view?examRelationId=9981",
                title = "查看"
            )
        )
        assertFalse(
            StudyPageGuard.isStudyAssistantAllowed(
                url = "https://mooc1.chaoxing.com/mooc-ans/work/doHomeWorkNew",
                title = "2026秋操作系统期末考试"
            )
        )
        assertFalse(
            StudyPageGuard.isStudyAssistantAllowed(
                url = "https://mooc1.chaoxing.com/mooc-ans/work/doHomeWorkNew",
                title = "第5周测验",
                bodySnippet = "距离考试结束还有 00:45:12 请点击整卷预览"
            )
        )
    }

    @Test
    fun `blocks login pages and non-chaoxing or http urls`() {
        assertFalse(
            StudyPageGuard.isStudyAssistantAllowed(
                url = "https://passport2.chaoxing.com/login?refer=https://i.chaoxing.com",
                title = "用户登录"
            )
        )
        assertFalse(
            StudyPageGuard.isStudyAssistantAllowed(
                url = "http://mooc1.chaoxing.com/mooc2/work/list",
                title = "作业列表"
            )
        )
        assertFalse(
            StudyPageGuard.isStudyAssistantAllowed(
                url = "https://example.com/mooc2/work/list",
                title = "作业列表"
            )
        )
        assertFalse(StudyPageGuard.isStudyAssistantAllowed(url = ""))
    }

    @Test
    fun `sanitizes and truncates question text safely`() {
        val raw = "  1.   什么是死锁？ \r\n\r\n   A. 互斥\t\tB. 请求与保持  "
        assertEquals("1. 什么是死锁？\nA. 互斥 B. 请求与保持", StudyPageGuard.sanitizeQuestionText(raw))

        val huge = "题".repeat(3000)
        assertEquals(2500, StudyPageGuard.sanitizeQuestionText(huge).length)
    }

    @Test
    fun `validates proxy endpoint host whitelist`() {
        assertNotNull(
            StudyPageGuard.validateProxyEndpoint(
                "http://47.114.104.30/signalbox-ai/explain",
                "47.114.104.30"
            )
        )
        assertNull(
            StudyPageGuard.validateProxyEndpoint(
                "http://evil.example.com/signalbox-ai/explain",
                "47.114.104.30"
            )
        )
        assertNull(
            StudyPageGuard.validateProxyEndpoint(
                "file:///etc/passwd",
                "47.114.104.30"
            )
        )
    }
}
