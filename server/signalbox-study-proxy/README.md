# SignalBox 学习解析代理部署说明（阿里云 `47.114.104.30`）

本服务零第三方依赖（仅 Python 3 标准库），用于安全中转智谱 **`glm-4-flash`**（OpenAI 兼容接口），确保 `GLM_API_KEY` **永远不打包进 APK**。

## 安全保护项
- 强制 `Authorization: Bearer <SIGNALBOX_ACCESS_TOKEN>`（`hmac.compare_digest` 恒定时间比对）
- 锁死模型名（默认 `glm-4-flash`）与辅导 `system` prompt（客户端只能传 `{"question": "..."}`）
- 服务端二次拦截考试特征关键词
- 限制请求体 `<= 8 KB`、单题 `<= 2500` 字、Nginx + 应用层双层限流与每日配额上限
- 仅监听 `127.0.0.1:8787`，只能通过 Nginx 转发访问

> **重要提示**：当前 `http://47.114.104.30` 为明文 HTTP，访问口令与题干在公网存在被抓包风险。后续给服务器绑定域名并启用 HTTPS 后，建议同步切换为 `https://`。

## 部署步骤

1. **上传脚本到服务器**：
   ```powershell
   ssh -i "$env:USERPROFILE\.ssh\qqbot_aliyun.pem" root@47.114.104.30 "mkdir -p /opt/SignalBox/study-proxy"
   scp -i "$env:USERPROFILE\.ssh\qqbot_aliyun.pem" server/signalbox-study-proxy/proxy.py root@47.114.104.30:/opt/SignalBox/study-proxy/proxy.py
   scp -i "$env:USERPROFILE\.ssh\qqbot_aliyun.pem" server/signalbox-study-proxy/signalbox-study-proxy.service root@47.114.104.30:/etc/systemd/system/signalbox-study-proxy.service
   ```

2. **创建环境变量文件 `/etc/signalbox-ai.env`（权限 600，绝不提交到 Git）**：
   ```bash
   cat >/etc/signalbox-ai.env <<'EOF'
   GLM_API_KEY=你的智谱API_KEY
   GLM_MODEL=glm-4-flash
   SIGNALBOX_ACCESS_TOKEN=替换为随机长口令
   DAILY_GLOBAL_LIMIT=300
   PER_IP_MINUTE_LIMIT=10
   PER_IP_DAILY_LIMIT=60
   EOF
   chmod 600 /etc/signalbox-ai.env
   systemctl daemon-reload
   systemctl enable --now signalbox-study-proxy
   ```
   生成一个随机口令可用：`python3 -c "import secrets; print(secrets.token_urlsafe(24))"`

3. **配置 Nginx 转发并验证**：
   - 将 [nginx-signalbox-ai.conf](nginx-signalbox-ai.conf) 里的 `limit_req_zone` 与 `location /signalbox-ai/` 合并到你的 Nginx 配置，然后执行：
     ```bash
     nginx -t && systemctl reload nginx
     curl http://47.114.104.30/signalbox-ai/health
     ```
   - 返回 `{"ok": true, "model": "glm-4-flash", "configured": true}` 即部署成功；把同一个 `SIGNALBOX_ACCESS_TOKEN` 填入手机 App「学习解析助手设置」并开启开关即可使用。
