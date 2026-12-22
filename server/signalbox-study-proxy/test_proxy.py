#!/usr/bin/env python3
import json
import threading
import unittest
import urllib.error
import urllib.request
from http.server import ThreadingHTTPServer
from typing import Optional

from proxy import ProxyConfig, RateLimiter, make_handler


class StudyProxyTest(unittest.TestCase):
    def setUp(self) -> None:
        self.config = ProxyConfig(
            host="127.0.0.1",
            port=0,
            glm_api_key="test-upstream-key",
            glm_model="glm-4-flash",
            access_token="secret-token-123",
            daily_global_limit=5,
            per_ip_minute_limit=2,
            per_ip_daily_limit=3,
        )
        self.now = 1_700_000_000.0
        self.limiter = RateLimiter(
            daily_global_limit=self.config.daily_global_limit,
            per_ip_minute_limit=self.config.per_ip_minute_limit,
            per_ip_daily_limit=self.config.per_ip_daily_limit,
            clock=lambda: self.now,
        )
        self.called_questions = []

        def fake_upstream(cfg: ProxyConfig, q: str, mode: str = "detail") -> str:
            self.called_questions.append((cfg.glm_model, q, mode))
            if mode == "fast":
                return "第7题｜B\n第8题｜A"
            return "【知识点】二叉树性质\n【解题思路】逐层翻倍\n【分步解析】第k层最多 2^(k-1) 个结点。"

        def fake_parse_todos(cfg: ProxyConfig, text: str, course_hint: str = "", ref_time: str = "") -> list:
            return [
                {
                    "title": "实验三报告",
                    "course": course_hint or "数据结构",
                    "type": "LAB",
                    "deadline": "2026-12-25 23:59",
                    "deadlineText": "本周五23:59",
                    "method": "学习通",
                    "target": "",
                    "naming": "学号-姓名-实验三",
                    "summary": "提交实验三报告",
                }
            ]

        self.server = ThreadingHTTPServer(
            ("127.0.0.1", 0),
            make_handler(self.config, self.limiter, upstream_fn=fake_upstream, parse_todos_fn=fake_parse_todos),
        )
        self.port = self.server.server_address[1]
        self.thread = threading.Thread(target=self.server.serve_forever, daemon=True)
        self.thread.start()

    def tearDown(self) -> None:
        self.server.shutdown()
        self.server.server_close()

    def _post(self, body: dict, token: Optional[str] = "secret-token-123"):
        data = json.dumps(body, ensure_ascii=False).encode("utf-8")
        headers = {"Content-Type": "application/json", "X-Real-IP": "10.0.0.8"}
        if token is not None:
            headers["Authorization"] = f"Bearer {token}"
        req = urllib.request.Request(
            f"http://127.0.0.1:{self.port}/explain",
            data=data,
            headers=headers,
            method="POST",
        )
        try:
            with urllib.request.urlopen(req, timeout=5) as resp:
                return resp.status, json.loads(resp.read().decode("utf-8"))
        except urllib.error.HTTPError as err:
            return err.code, json.loads(err.read().decode("utf-8"))

    def test_health_never_exposes_secrets(self) -> None:
        with urllib.request.urlopen(f"http://127.0.0.1:{self.port}/health", timeout=5) as resp:
            body = resp.read().decode("utf-8")
        self.assertNotIn("test-upstream-key", body)
        self.assertNotIn("secret-token-123", body)
        parsed = json.loads(body)
        self.assertTrue(parsed["ok"])
        self.assertTrue(parsed["configured"])
        self.assertEqual(parsed["model"], "Signal 思考模型")

    def test_rejects_unauthorized_and_exam_markers(self) -> None:
        status, _ = self._post({"question": "二叉树第k层最多几个结点？"}, token="wrong")
        self.assertEqual(status, 401)
        status, _ = self._post({"question": "距离考试结束还有 30 分钟，请问这题怎么做"})
        self.assertEqual(status, 403)
        self.assertEqual(len(self.called_questions), 0)

    def test_allows_study_question_and_enforces_minute_rate_limit(self) -> None:
        status, res = self._post({"question": "二叉树第k层最多有多少个结点？", "model": "evil-override"})
        self.assertEqual(status, 200)
        self.assertEqual(res["model"], "Signal 思考模型")
        self.assertNotIn("remainingToday", res)
        self.assertEqual(self.called_questions[0][0], "glm-4-flash")
        self.assertIn("【知识点】", res["explanation"])

        status2, _ = self._post({"question": "什么是栈的先进后出？"})
        self.assertEqual(status2, 200)

        status3, _ = self._post({"question": "什么是队列的先进先出？"})
        self.assertEqual(status3, 429)

    def test_fast_mode_passes_through_and_keeps_original_numbers(self) -> None:
        status, res = self._post({"question": "7. 栈特点？\n8. 队列特点？", "mode": "fast"})
        self.assertEqual(status, 200)
        self.assertEqual(self.called_questions[0][2], "fast")
        self.assertIn("第7题｜B", res["explanation"])
        self.assertIn("第8题｜A", res["explanation"])

    def test_parse_todos_returns_structured_items(self) -> None:
        data = json.dumps({"text": "张三：周五前交实验三报告到学习通", "courseHint": "数据结构"}, ensure_ascii=False).encode("utf-8")
        req = urllib.request.Request(
            f"http://127.0.0.1:{self.port}/parse-todos",
            data=data,
            headers={"Content-Type": "application/json", "Authorization": "Bearer secret-token-123", "X-Real-IP": "10.0.0.7"},
            method="POST",
        )
        with urllib.request.urlopen(req, timeout=5) as resp:
            status = resp.status
            body = json.loads(resp.read().decode("utf-8"))
        self.assertEqual(status, 200)
        self.assertEqual(len(body["items"]), 1)
        self.assertEqual(body["items"][0]["title"], "实验三报告")
        self.assertEqual(body["items"][0]["course"], "数据结构")

    def test_tokenless_mode_still_enforces_exam_block_and_limits(self) -> None:
        open_cfg = ProxyConfig(
            host="127.0.0.1",
            port=0,
            glm_api_key="test-upstream-key",
            glm_model="glm-4-flash",
            require_access_token=False,
            daily_global_limit=5,
            per_ip_minute_limit=1,
            per_ip_daily_limit=3,
        )
        open_limiter = RateLimiter(5, 1, 3, clock=lambda: self.now)
        srv = ThreadingHTTPServer(
            ("127.0.0.1", 0),
            make_handler(open_cfg, open_limiter, upstream_fn=lambda c, q, m="detail": "【参考答案】8\n【分步解析】2^3=8"),
        )
        th = threading.Thread(target=srv.serve_forever, daemon=True)
        th.start()
        try:
            port = srv.server_address[1]
            with urllib.request.urlopen(f"http://127.0.0.1:{port}/health", timeout=5) as resp:
                health = json.loads(resp.read().decode("utf-8"))
            self.assertTrue(health["configured"])
            self.assertFalse(health["authRequired"])

            req = urllib.request.Request(
                f"http://127.0.0.1:{port}/explain",
                data=json.dumps({"question": "2的3次方等于多少？"}).encode("utf-8"),
                headers={"Content-Type": "application/json", "X-Real-IP": "10.0.0.9"},
                method="POST",
            )
            with urllib.request.urlopen(req, timeout=5) as resp:
                self.assertEqual(resp.status, 200)
                self.assertIn("【参考答案】", json.loads(resp.read().decode("utf-8"))["explanation"])

            req2 = urllib.request.Request(
                f"http://127.0.0.1:{port}/explain",
                data=json.dumps({"question": "2的4次方等于多少？"}).encode("utf-8"),
                headers={"Content-Type": "application/json", "X-Real-IP": "10.0.0.9"},
                method="POST",
            )
            with self.assertRaises(urllib.error.HTTPError) as ctx:
                urllib.request.urlopen(req2, timeout=5)
            self.assertEqual(ctx.exception.code, 429)
            ctx.exception.close()
        finally:
            srv.shutdown()
            srv.server_close()


if __name__ == "__main__":
    unittest.main()
