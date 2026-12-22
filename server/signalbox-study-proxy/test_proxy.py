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

        def fake_upstream(cfg: ProxyConfig, q: str) -> str:
            self.called_questions.append((cfg.glm_model, q))
            return "【知识点】二叉树性质\n【解题思路】逐层翻倍\n【分步解析】第k层最多 2^(k-1) 个结点。"

        self.server = ThreadingHTTPServer(
            ("127.0.0.1", 0),
            make_handler(self.config, self.limiter, upstream_fn=fake_upstream),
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
        self.assertEqual(parsed["model"], "glm-4-flash")

    def test_rejects_unauthorized_and_exam_markers(self) -> None:
        status, _ = self._post({"question": "二叉树第k层最多几个结点？"}, token="wrong")
        self.assertEqual(status, 401)
        status, _ = self._post({"question": "距离考试结束还有 30 分钟，请问这题怎么做"})
        self.assertEqual(status, 403)
        self.assertEqual(len(self.called_questions), 0)

    def test_allows_study_question_and_enforces_minute_rate_limit(self) -> None:
        status, res = self._post({"question": "二叉树第k层最多有多少个结点？", "model": "evil-override"})
        self.assertEqual(status, 200)
        self.assertEqual(res["model"], "glm-4-flash")
        self.assertEqual(self.called_questions[0][0], "glm-4-flash")
        self.assertIn("【知识点】", res["explanation"])

        status2, _ = self._post({"question": "什么是栈的先进后出？"})
        self.assertEqual(status2, 200)

        status3, _ = self._post({"question": "什么是队列的先进先出？"})
        self.assertEqual(status3, 429)


if __name__ == "__main__":
    unittest.main()
