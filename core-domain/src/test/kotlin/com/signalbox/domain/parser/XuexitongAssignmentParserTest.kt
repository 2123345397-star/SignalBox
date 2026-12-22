package com.signalbox.domain.parser

import com.signalbox.domain.dedup.DedupEngine
import com.signalbox.domain.model.DedupDecision
import com.signalbox.domain.model.SignalSource
import com.signalbox.domain.model.SignalType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDateTime

class XuexitongAssignmentParserTest {

    private val parser = XuexitongAssignmentParser()
    private val dedupEngine = DedupEngine()
    private val ref = LocalDateTime.of(2026, 12, 19, 10, 0)

    @Test
    fun `parses courses from chaoxing backclazzdata JSON and skips folders or ended courses`() {
        val json = """
            {
              "result": 1,
              "channelList": [
                {
                  "cataName": "2026秋季文件夹",
                  "key": 1001
                },
                {
                  "cpi": 112233,
                  "key": 998877,
                  "content": {
                    "id": 998877,
                    "state": 0,
                    "enc": "enc_ds_01",
                    "course": {
                      "data": [
                        {
                          "id": 23456789,
                          "name": "数据结构 &amp; 算法"
                        }
                      ]
                    }
                  }
                },
                {
                  "cpi": 112233,
                  "key": 776655,
                  "content": {
                    "id": 776655,
                    "state": 1,
                    "course": {
                      "data": [
                        {
                          "id": 999999,
                          "name": "已结课历史课程"
                        }
                      ]
                    }
                  }
                },
                {
                  "cpi": "112233",
                  "clazzId": "665544",
                  "courseId": "34567890",
                  "courseName": "\u64cd\u4f5c\u7cfb\u7edf",
                  "enc": "enc_os_02"
                }
              ]
            }
        """.trimIndent()

        val courses = parser.parseCoursesFromJson(json)
        assertEquals(2, courses.size)
        assertEquals("23456789", courses[0].courseId)
        assertEquals("998877", courses[0].clazzId)
        assertEquals("112233", courses[0].cpi)
        assertEquals("数据结构 & 算法", courses[0].courseName)
        assertEquals("enc_ds_01", courses[0].enc)

        assertEquals("34567890", courses[1].courseId)
        assertEquals("665544", courses[1].clazzId)
        assertEquals("操作系统", courses[1].courseName)
        assertEquals("enc_os_02", courses[1].enc)
    }

    @Test
    fun `parses courses from HTML course cards and fallback links`() {
        val html = """
            <ul class="course-list">
              <li class="course clearfix" courseId="10001" clazzId="20001" personId="30001">
                <a href="https://mooc1.chaoxing.com/mycourse/studentcourse?courseId=10001&amp;clazzid=20001&amp;cpi=30001&amp;enc=abc123">
                  <span class="course-name overHidden2" title="计算机网络">计算机网络</span>
                </a>
              </li>
              <li class="course clearfix">
                <input type="hidden" class="courseId" value="10002" />
                <input type="hidden" class="clazzId" value="20002" />
                <a href="/visit/stucoursemiddle?courseid=10002&amp;clazzid=20002&amp;cpi=30002&amp;enc=def456" title="软件工程">软件工程</a>
              </li>
            </ul>
        """.trimIndent()

        val courses = parser.parseCoursesFromHtml(html)
        assertEquals(2, courses.size)

        assertEquals("10001", courses[0].courseId)
        assertEquals("20001", courses[0].clazzId)
        assertEquals("30001", courses[0].cpi)
        assertEquals("计算机网络", courses[0].courseName)
        assertEquals("abc123", courses[0].enc)

        assertEquals("10002", courses[1].courseId)
        assertEquals("20002", courses[1].clazzId)
        assertEquals("30002", courses[1].cpi)
        assertEquals("软件工程", courses[1].courseName)
        assertEquals("def456", courses[1].enc)
    }

    @Test
    fun `parses mooc2 and classic assignment HTML with relative URLs, HTML entities, and relative or absolute deadlines`() {
        val html = """
            <ul class="work-list">
              <li onclick="goTask(this)" data="/mooc2/work/dowork?courseId=10001&amp;workId=501&amp;enc=xyz">
                <div class="right-content">
                  <p class="overHidden2 fl">实验三：二叉树&amp;线索化&nbsp;报告</p>
                  <p class="status fl">未交</p>
                  <div class="time notOver"><span>剩余 2天5小时</span></div>
                </div>
              </li>
              <li>
                <div class="titTxt">
                  <p><a href="http://mooc1.chaoxing.com/work/doHomeWorkNew?courseId=10001&amp;workId=502" title="期末综合测验&#39;A&#39;">去做作业</a></p>
                  <span class="pt5"><span>开始时间：</span>2026-12-10 08:00</span>
                  <span class="pt5"><span>截止时间：</span>2026-12-25 23:59</span>
                  <span class="pt5"><span>作业状态：</span><strong>待做</strong></span>
                </div>
              </li>
              <li data="/mooc2/work/dowork?courseId=10001&amp;workId=503">
                <p class="overHidden2">第4章课后作业</p>
                <p class="status">未提交</p>
                <div class="time">剩余 3小时20分钟</div>
              </li>
              <li data="/mooc2/work/dowork?courseId=10001&amp;workId=504">
                <p class="overHidden2">随堂快测</p>
                <p class="status">未交</p>
                <div class="time">剩余 45分钟</div>
              </li>
              <li data="/mooc2/work/dowork?courseId=10001&amp;workId=505">
                <p class="overHidden2">第1章预习作业</p>
                <p class="status">已提交</p>
                <div class="time">12-25 23:59</div>
              </li>
              <li data="/mooc2/work/dowork?courseId=10001&amp;workId=506">
                <p class="overHidden2">第2章作业</p>
                <p class="status">待批阅</p>
              </li>
              <li data="/mooc2/work/dowork?courseId=10001&amp;workId=507">
                <p class="overHidden2">实验一</p>
                <p class="status">已完成</p>
              </li>
              <li data="/mooc2/work/dowork?courseId=10001&amp;workId=508">
                <p class="overHidden2">实验二</p>
                <p class="status">已批阅</p>
              </li>
              <li data="/mooc2/work/dowork?courseId=10001&amp;workId=509">
                <p class="overHidden2">期中复习题</p>
                <p class="status">已交</p>
              </li>
            </ul>
        """.trimIndent()

        val rawAssignments = parser.parseAssignmentsFromHtml(
            html = html,
            courseName = "数据结构",
            referenceTime = ref
        )
        assertEquals(9, rawAssignments.size)

        // 相对链接补全为绝对 HTTPS 链接 + HTML 实体解码
        assertEquals("实验三：二叉树&线索化 报告", rawAssignments[0].title)
        assertEquals("https://mooc1.chaoxing.com/mooc2/work/dowork?courseId=10001&workId=501&enc=xyz", rawAssignments[0].workUrl)
        assertEquals(LocalDateTime.of(2026, 12, 21, 15, 0), rawAssignments[0].deadline)

        // classic 样式：不误取开始时间，正确取截止时间与 title 属性，http://*.chaoxing.com 规范化为 https://
        assertEquals("期末综合测验'A'", rawAssignments[1].title)
        assertEquals("https://mooc1.chaoxing.com/work/doHomeWorkNew?courseId=10001&workId=502", rawAssignments[1].workUrl)
        assertEquals(LocalDateTime.of(2026, 12, 25, 23, 59), rawAssignments[1].deadline)

        assertEquals(LocalDateTime.of(2026, 12, 19, 13, 20), rawAssignments[2].deadline)
        assertEquals(LocalDateTime.of(2026, 12, 19, 10, 45), rawAssignments[3].deadline)
        assertEquals(LocalDateTime.of(2026, 12, 25, 23, 59), rawAssignments[4].deadline)

        // 严格过滤已提交/待批阅/已完成/已批阅/已交
        val unsubmitted = parser.toUnsubmittedSignalItems(rawAssignments, ref)
        assertEquals(4, unsubmitted.size)
        assertEquals(
            listOf("实验三：二叉树&线索化 报告", "期末综合测验'A'", "第4章课后作业", "随堂快测"),
            unsubmitted.map { it.title }
        )

        // 类型推导与字段规范化
        assertEquals(SignalType.LAB, unsubmitted[0].type)
        assertEquals(SignalType.EXAM, unsubmitted[1].type)
        assertEquals(SignalType.ASSIGNMENT, unsubmitted[2].type)
        assertEquals(SignalSource.XUEXITONG, unsubmitted[0].primarySource)
        assertEquals(setOf(SignalSource.XUEXITONG), unsubmitted[0].sources)
        assertEquals("超星学习通", unsubmitted[0].submissionInfo.method)
        assertEquals(
            "https://mooc1.chaoxing.com/mooc2/work/dowork?courseId=10001&workId=501&enc=xyz",
            unsubmitted[0].submissionInfo.target
        )
        assertEquals(
            TextNormalizer.buildFingerprint(
                unsubmitted[0].normalizedTitle,
                unsubmitted[0].normalizedCourse,
                unsubmitted[0].deadline
            ),
            unsubmitted[0].fingerprint
        )
    }

    @Test
    fun `detects session expired responses accurately without false positives`() {
        assertTrue(
            parser.isSessionExpiredResponse(
                body = "<html><body>ok</body></html>",
                finalUrl = "https://passport2.chaoxing.com/login?refer=https%3A%2F%2Fi.chaoxing.com"
            )
        )
        assertTrue(
            parser.isSessionExpiredResponse(
                body = "<html><head><title>用户登录</title></head><body><form><input name=\"uname\"><input id=\"pwd\"></form></body></html>"
            )
        )
        assertTrue(
            parser.isSessionExpiredResponse(
                body = """{"result":0,"msg":"用户未登录，请重新登录"}"""
            )
        )
        assertFalse(
            parser.isSessionExpiredResponse(
                body = """{"result":1,"channelList":[]}""",
                finalUrl = "https://mooc1-api.chaoxing.com/mycourse/backclazzdata?view=json&rss=1"
            )
        )
        assertFalse(
            parser.isSessionExpiredResponse(
                body = "<html><head><title>作业列表</title></head><body><a href=\"/logout\">退出登录</a><ul><li>实验三</li></ul></body></html>",
                finalUrl = "https://mooc1.chaoxing.com/mooc2/work/list"
            )
        )
    }

    @Test
    fun `integrates parsed Xuexitong signals with DedupEngine for AUTO_MERGE and SUSPECTED_UPDATE`() {
        val xiaoQParser = XiaoQBatchParser()
        val existingFromXiaoQ = xiaoQParser.parse(
            clipboardText = """
                事项｜截止时间｜提交方式｜命名格式
                数据结构实验三｜2026-12-21 23:00｜学习通作业区｜学号-姓名-实验三
            """.trimIndent(),
            referenceTime = ref,
            courseOrGroupHint = "2026秋数据结构通知群"
        ).single()

        // 1. 截止时间差 <= 2h：AUTO_MERGE 双来源合并（QQ小Q + 学习通）
        val htmlMatching = """
            <ul>
              <li data="/mooc2/work/dowork?courseId=10001&amp;workId=701">
                <p class="overHidden2">实验三</p>
                <p class="status">未交</p>
                <div class="time">截止时间：2026-12-21 23:59</div>
              </li>
            </ul>
        """.trimIndent()
        val xxtSameWindow = parser.toUnsubmittedSignalItems(
            parser.parseAssignmentsFromHtml(htmlMatching, "数据结构", ref),
            ref
        ).single()

        val mergeResult = dedupEngine.evaluate(xxtSameWindow, listOf(existingFromXiaoQ))
        assertEquals(DedupDecision.AUTO_MERGE, mergeResult.decision)
        assertNotNull(mergeResult.mergedItem)
        assertEquals(
            setOf(SignalSource.QQ_XIAOQ, SignalSource.XUEXITONG),
            mergeResult.mergedItem!!.sources
        )
        assertEquals(
            "https://mooc1.chaoxing.com/mooc2/work/dowork?courseId=10001&workId=701",
            mergeResult.mergedItem!!.submissionInfo.target
        )
        assertEquals("学号-姓名-实验三", mergeResult.mergedItem!!.submissionInfo.namingTemplate)

        // 2. 截止时间延期 > 2h：SUSPECTED_UPDATE 并产出截止时间字段 Diff
        val htmlExtended = """
            <ul>
              <li data="/mooc2/work/dowork?courseId=10001&amp;workId=701">
                <p class="overHidden2">实验三</p>
                <p class="status">未交</p>
                <div class="time">截止时间：2026-12-23 23:59</div>
              </li>
            </ul>
        """.trimIndent()
        val xxtExtended = parser.toUnsubmittedSignalItems(
            parser.parseAssignmentsFromHtml(htmlExtended, "数据结构", ref),
            ref
        ).single()

        val updateResult = dedupEngine.evaluate(xxtExtended, listOf(existingFromXiaoQ))
        assertEquals(DedupDecision.SUSPECTED_UPDATE, updateResult.decision)
        assertTrue(updateResult.diffs.any { it.fieldName == "截止时间" })
        assertEquals(LocalDateTime.of(2026, 12, 23, 23, 59), updateResult.mergedItem!!.deadline)
    }

    @Test
    fun `parses classic same-line start and deadline times without swallowing deadline`() {
        val html = """
            <ul>
              <li>
                <a href="/work/doHomeWorkNew?courseId=10001&amp;workId=801" title="期末综合测验A">去做作业</a>
                <span>开始时间：2026-12-10 08:00 截止时间：2026-12-25 23:59 作业状态：待做</span>
              </li>
              <li>
                <a href="/work/doHomeWorkNew?courseId=10001&amp;workId=802" title="实验四报告">去做作业</a>
                <span>发布时间: 2026/12/11 09:30:00 截止时间: 2026/12/26 18:00 作业状态: 未交</span>
              </li>
            </ul>
        """.trimIndent()

        val raw = parser.parseAssignmentsFromHtml(html, "操作系统", ref)
        assertEquals(2, raw.size)
        assertEquals("期末综合测验A", raw[0].title)
        assertEquals(LocalDateTime.of(2026, 12, 25, 23, 59), raw[0].deadline)
        assertEquals("实验四报告", raw[1].title)
        assertEquals(LocalDateTime.of(2026, 12, 26, 18, 0), raw[1].deadline)
    }

    @Test
    fun `ignores navigation and pagination list items without false unsubmitted assignments`() {
        val html = """
            <ul class="nav-tabs">
              <li><a href="/mycourse/studentcourse?courseId=10001">首页</a></li>
              <li><a href="/mooc2/work/list?courseId=10001">作业</a></li>
              <li><a href="/mooc2/work/list?courseId=10001&amp;tab=all">全部</a></li>
              <li><a href="/mooc2/work/list?courseId=10001&amp;status=0">未完成</a></li>
              <li><a href="/mooc2/work/list?courseId=10001&amp;status=1">已完成</a></li>
              <li><a href="/mooc2/work/list?courseId=10001&amp;custom=1">课程作业入口</a></li>
            </ul>
            <ul class="pagination">
              <li><a href="/mooc2/work/list?page=1">上一页</a></li>
              <li><a href="/mooc2/work/list?page=2">下一页</a></li>
            </ul>
        """.trimIndent()

        val raw = parser.parseAssignmentsFromHtml(html, "计算机网络", ref)
        assertTrue(raw.isEmpty())
        assertTrue(parser.toUnsubmittedSignalItems(raw, ref).isEmpty())
    }

    @Test
    fun `extracts table row assignments even when page also contains navigation list items`() {
        val html = """
            <ul class="top-nav">
              <li><a href="/mooc2/work/list?courseId=10001">作业</a></li>
              <li><a href="/mooc2/work/list?page=2">下一页</a></li>
            </ul>
            <table class="work-table">
              <tr><th>作业名称</th><th>状态</th><th>截止时间</th></tr>
              <tr>
                <td><a href="/work/doHomeWorkNew?courseId=10001&amp;workId=901">第5章课后习题</a></td>
                <td>未交</td>
                <td>开始时间：2026-12-12 08:00 截止时间：2026-12-27 23:59</td>
              </tr>
              <tr>
                <td><a href="/mooc2/work/dowork?courseId=10001&amp;workId=902">课程实验五</a></td>
                <td>已提交</td>
                <td>截止时间：2026-12-20 23:59</td>
              </tr>
              <tr>
                <td><a href="/mooc2/work/dowork?courseId=10001&amp;workId=903">无时间待做任务</a></td>
                <td></td>
                <td></td>
              </tr>
            </table>
        """.trimIndent()

        val raw = parser.parseAssignmentsFromHtml(html, "软件工程", ref)
        assertEquals(3, raw.size)
        assertEquals("第5章课后习题", raw[0].title)
        assertEquals(LocalDateTime.of(2026, 12, 27, 23, 59), raw[0].deadline)
        assertEquals("https://mooc1.chaoxing.com/work/doHomeWorkNew?courseId=10001&workId=901", raw[0].workUrl)

        val unsubmitted = parser.toUnsubmittedSignalItems(raw, ref)
        assertEquals(2, unsubmitted.size)
        assertEquals(listOf("第5章课后习题", "无时间待做任务"), unsubmitted.map { it.title })
    }

    @Test
    fun `parses nested div course cards without premature truncation`() {
        val html = """
            <div class="course-list">
              <div class="course-card" courseId="20001" clazzId="30001">
                <div class="course-cover"><div class="badge">必修</div></div>
                <div class="course-info">
                  <a href="/mycourse/studentcourse?courseId=20001&amp;clazzid=30001&amp;cpi=40001&amp;enc=enc_nested_1">
                    <span class="course-name">编译原理</span>
                  </a>
                </div>
              </div>
              <div class="course-card">
                <div class="course-cover"><span>选修</span></div>
                <input type="hidden" name="courseId" value="20002" />
                <input type="hidden" name="clazzId" value="30002" />
                <div class="course-info">
                  <span class="course-name" title="数据库系统">数据库系统</span>
                  <a href="/visit/stucoursemiddle?courseid=20002&amp;clazzid=30002&amp;cpi=40002&amp;enc=enc_nested_2">进入</a>
                </div>
              </div>
            </div>
        """.trimIndent()

        val courses = parser.parseCoursesFromHtml(html)
        assertEquals(2, courses.size)
        assertEquals("20001", courses[0].courseId)
        assertEquals("30001", courses[0].clazzId)
        assertEquals("编译原理", courses[0].courseName)
        assertEquals("enc_nested_1", courses[0].enc)

        assertEquals("20002", courses[1].courseId)
        assertEquals("30002", courses[1].clazzId)
        assertEquals("数据库系统", courses[1].courseName)
        assertEquals("enc_nested_2", courses[1].enc)
    }

    @Test
    fun `extracts nested li assignment and does not misfilter unsubmitted tasks mentioning submitted keywords`() {
        val html = """
            <ul class="work-list">
              <li data="/mooc2/work/dowork?courseId=10001&amp;workId=951">
                <p class="overHidden2">已完成章节复盘总结</p>
                <div class="time"><div class="inner">截止时间：2026-12-26 23:59</div></div>
              </li>
              <li data="/mooc2/work/dowork?courseId=10001&amp;workId=952">
                <p class="overHidden2">实验六：分布式缓存</p>
                <ul><li>提示：已交纸质版仍需线上补交</li><li>当前：打回重做</li></ul>
                <div class="time">截止时间：2026-12-27 20:00</div>
              </li>
              <li data="/mooc2/work/dowork?courseId=10001&amp;workId=953">
                <p class="overHidden2">实验七：综合报告</p>
                <p>说明：已完成的同学无需重复，未提交请抓紧</p>
                <div class="time">截止时间：2026-12-28 23:59</div>
              </li>
            </ul>
        """.trimIndent()

        val raw = parser.parseAssignmentsFromHtml(html, "分布式系统", ref)
        assertEquals(3, raw.size)
        assertEquals("", raw[0].statusText)
        assertEquals(LocalDateTime.of(2026, 12, 26, 23, 59), raw[0].deadline)
        assertTrue(parser.isUnsubmittedStatus(raw[1].statusText))
        assertEquals(LocalDateTime.of(2026, 12, 27, 20, 0), raw[1].deadline)
        assertEquals("未提交", raw[2].statusText)

        val unsubmitted = parser.toUnsubmittedSignalItems(raw, ref)
        assertEquals(3, unsubmitted.size)
        assertEquals(
            listOf("已完成章节复盘总结", "实验六：分布式缓存", "实验七：综合报告"),
            unsubmitted.map { it.title }
        )
    }
}
