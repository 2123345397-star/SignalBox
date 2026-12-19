package com.signalbox.domain.parser

/**
 * 内置 QQ「小Q」固定总结指令模板，供一键复制与剪贴板识别协议对齐。
 */
object XiaoQPromptTemplates {

    const val PROTOCOL_HEADER = "事项｜截止时间｜提交方式｜命名格式"

    val DEFAULT_3_DAY_PROMPT: String = """
        请帮我总结本群近 3 天内所有与【作业、考试、实验、报名、改时间/调课】相关的重要通知，过滤闲聊和重复水群消息。
        请严格按以下格式逐行输出（每行一条，不要合并，缺失项填“无”）：
        事项｜截止时间｜提交方式｜命名格式
        示例：
        数据结构实验三｜本周五23:59｜学习通作业区｜学号-姓名-实验三
    """.trimIndent()

    val WEEKLY_7_DAY_PROMPT: String = """
        请帮我总结本群近 7 天内所有尚未截止的【作业、考试、实验、报名、改时间/调课】通知，只保留关键待办。
        请严格按以下格式逐行输出（每行一条，缺失项填“无”）：
        事项｜截止时间｜提交方式｜命名格式
    """.trimIndent()

    val EXAM_WEEK_PROMPT: String = """
        请帮我汇总本群近期所有【期末考试时间/地点、大作业/实验报告提交、论文答辩、成绩复核】通知。
        请严格按以下格式逐行输出（每行一条，缺失项填“无”）：
        事项｜截止时间｜提交方式｜命名格式
    """.trimIndent()
}
