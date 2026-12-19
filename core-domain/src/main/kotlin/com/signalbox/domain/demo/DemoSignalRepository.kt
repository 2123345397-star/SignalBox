package com.signalbox.domain.demo

import com.signalbox.domain.model.NotificationPayload
import com.signalbox.domain.model.SignalItem
import com.signalbox.domain.model.SignalSource
import com.signalbox.domain.model.SignalType
import com.signalbox.domain.model.SubmissionInfo
import com.signalbox.domain.parser.TextNormalizer
import java.time.LocalDateTime

/**
 * 本地演示数据集：覆盖四路来源、双来源合并、疑似截断通知、同日 DDL 撞车等真实高校场景。
 */
object DemoSignalRepository {

    fun sampleSignals(referenceTime: LocalDateTime = LocalDateTime.now()): List<SignalItem> {
        val d1 = referenceTime.plusDays(1).withHour(23).withMinute(59).withSecond(0).withNano(0)
        val d2 = referenceTime.plusDays(1).withHour(21).withMinute(59).withSecond(0).withNano(0) // 与 d1 同日撞车
        val d3 = referenceTime.plusDays(3).withHour(23).withMinute(59).withSecond(0).withNano(0)
        val d4 = referenceTime.plusDays(5).withHour(18).withMinute(0).withSecond(0).withNano(0)

        return listOf(
            SignalItem(
                id = "demo-1",
                title = "数据结构实验三：二叉树遍历与线索化",
                normalizedTitle = TextNormalizer.normalizeTitle("数据结构实验三：二叉树遍历与线索化"),
                courseOrGroup = "数据结构",
                normalizedCourse = TextNormalizer.normalizeCourseOrGroup("数据结构"),
                type = SignalType.LAB,
                primarySource = SignalSource.XUEXITONG,
                sources = setOf(SignalSource.XUEXITONG, SignalSource.QQ),
                deadline = d1,
                deadlineText = "明天 23:59",
                rawContent = "【数据结构】实验三报告请提交到学习通，命名格式：学号-姓名-实验三.docx",
                summary = "学习通 + QQ 群双来源已自动合并",
                submissionInfo = SubmissionInfo(
                    method = "学习通",
                    namingTemplate = "{studentId}-{name}-实验三"
                ),
                fingerprint = TextNormalizer.buildFingerprint(
                    TextNormalizer.normalizeTitle("数据结构实验三：二叉树遍历与线索化"),
                    TextNormalizer.normalizeCourseOrGroup("数据结构"),
                    d1
                ),
                createdAt = referenceTime.minusHours(6),
                updatedAt = referenceTime.minusHours(1)
            ),
            SignalItem(
                id = "demo-2",
                title = "软件工程第4次作业：用例图与需求规格书",
                normalizedTitle = TextNormalizer.normalizeTitle("软件工程第4次作业：用例图与需求规格书"),
                courseOrGroup = "软件工程",
                normalizedCourse = TextNormalizer.normalizeCourseOrGroup("软件工程"),
                type = SignalType.ASSIGNMENT,
                primarySource = SignalSource.QQ_XIAOQ,
                sources = setOf(SignalSource.QQ_XIAOQ),
                deadline = d2,
                deadlineText = "明天 21:59",
                rawContent = "软件工程第4次作业｜明天21:59｜发邮箱 se_ta@hbuas.edu.cn｜学号-姓名-软工作业4",
                summary = "来自 QQ「小Q」剪贴板批量导入",
                submissionInfo = SubmissionInfo(
                    method = "邮箱",
                    target = "se_ta@hbuas.edu.cn",
                    namingTemplate = "{studentId}-{name}-软工作业4"
                ),
                fingerprint = TextNormalizer.buildFingerprint(
                    TextNormalizer.normalizeTitle("软件工程第4次作业：用例图与需求规格书"),
                    TextNormalizer.normalizeCourseOrGroup("软件工程"),
                    d2
                ),
                createdAt = referenceTime.minusHours(3),
                updatedAt = referenceTime.minusHours(3)
            ),
            SignalItem(
                id = "demo-3",
                title = "操作系统课程设计分组报名",
                normalizedTitle = TextNormalizer.normalizeTitle("操作系统课程设计分组报名"),
                courseOrGroup = "2026秋操作系统通知群",
                normalizedCourse = TextNormalizer.normalizeCourseOrGroup("2026秋操作系统通知群"),
                type = SignalType.REGISTRATION,
                primarySource = SignalSource.WECHAT,
                sources = setOf(SignalSource.WECHAT),
                deadline = null,
                deadlineText = null,
                rawContent = "@全体成员 请各小组组长尽快填写操作系统课设选题表...",
                summary = "状态栏捕获（疑似截断）",
                isTruncatedSuspected = true,
                truncationHint = "建议回到原群长按复制完整通知，切回信标箱一键补全",
                fingerprint = TextNormalizer.buildFingerprint(
                    TextNormalizer.normalizeTitle("操作系统课程设计分组报名"),
                    TextNormalizer.normalizeCourseOrGroup("2026秋操作系统通知群"),
                    null
                ),
                createdAt = referenceTime.minusHours(1),
                updatedAt = referenceTime.minusHours(1)
            ),
            SignalItem(
                id = "demo-4",
                title = "计算机网络 Wireshark 抓包实验报告",
                normalizedTitle = TextNormalizer.normalizeTitle("计算机网络 Wireshark 抓包实验报告"),
                courseOrGroup = "计算机网络",
                normalizedCourse = TextNormalizer.normalizeCourseOrGroup("计算机网络"),
                type = SignalType.LAB,
                primarySource = SignalSource.XUEXITONG,
                sources = setOf(SignalSource.XUEXITONG),
                deadline = d3,
                deadlineText = "3天后 23:59",
                rawContent = "学习通发布：Wireshark 抓包实验报告，需附截图与分析。",
                summary = "学习通同步",
                submissionInfo = SubmissionInfo(method = "学习通"),
                fingerprint = TextNormalizer.buildFingerprint(
                    TextNormalizer.normalizeTitle("计算机网络 Wireshark 抓包实验报告"),
                    TextNormalizer.normalizeCourseOrGroup("计算机网络"),
                    d3
                ),
                createdAt = referenceTime.minusDays(1),
                updatedAt = referenceTime.minusDays(1)
            ),
            SignalItem(
                id = "demo-5",
                title = "打印四六级准考证并核对考场",
                normalizedTitle = TextNormalizer.normalizeTitle("打印四六级准考证并核对考场"),
                courseOrGroup = "",
                normalizedCourse = "",
                type = SignalType.PERSONAL_TODO,
                primarySource = SignalSource.MANUAL,
                sources = setOf(SignalSource.MANUAL),
                deadline = d4,
                deadlineText = "5天后 18:00",
                rawContent = "提前去图书馆一楼打印两份备用",
                summary = "自建待办",
                fingerprint = TextNormalizer.buildFingerprint(
                    TextNormalizer.normalizeTitle("打印四六级准考证并核对考场"),
                    "",
                    d4
                ),
                createdAt = referenceTime.minusHours(2),
                updatedAt = referenceTime.minusHours(2)
            )
        )
    }

    val sampleXiaoQClipboardText: String = """
        事项｜截止时间｜提交方式｜命名格式
        1. 数据结构实验三｜本周五23:59｜学习通作业区｜学号-姓名-实验三
        2. 软件工程第4次作业｜明天下午5点半｜发邮箱 se_ta@hbuas.edu.cn｜学号-姓名-软工作业4
        3. 英语四级口语报名｜12月25日18:00｜教务系统｜无
    """.trimIndent()

    fun sampleTruncatedQqNotification(now: LocalDateTime = LocalDateTime.now()): NotificationPayload =
        NotificationPayload(
            packageName = "com.tencent.mobileqq",
            title = "2026秋操作系统通知群",
            extraText = "@全体成员 请各小组组长尽快提交课设选题表，逾期未交将随机分配...",
            receivedAt = now
        )
}
