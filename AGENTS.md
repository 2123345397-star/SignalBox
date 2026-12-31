# SignalBox 信标箱

- 禁止加载或调用 Superpowers 的任何技能。
- `core-domain/` 用纯 Kotlin/JVM 实现业务规则并补充单测。`app/` 负责 Android 界面、存储和系统集成。
- 通知、待办解析、去重和提醒均在本地处理。只用官方接口，禁止 Hook、逆向聊天协议、破解聊天库、无障碍抢点、刷课或绕过检测。
- 唯一联网解析例外是学习通单题助手，默认关闭。用户填口令并启用后，才可手动通过自托管代理调用 `glm-4-flash` 解析一道练习题。考试页隐藏并禁用，禁止批量抓题、自动答题或提交。
- 通知正文优先级为 `EXTRA_BIG_TEXT` → `EXTRA_MESSAGES` → `EXTRA_TEXT`。若末尾为 `...` / `…`，或 @全体成员、@所有人却无截止时间等，设 `isTruncatedSuspected = true`，提示回原应用复制全文，不丢弃。
- 去重比较规范化标题、课程或群名、截止时间（±1 天内时间项满分，超出仍可能是延期）。仅高匹配且无冲突时自动合并，保留更完整的正文和双方来源。疑似更新展示差异，待用户确认后覆盖并重算提醒。中等匹配需确认，低匹配分开。
- 开发用 `feat/*`，修复用 `fix/*`；验证通过并推送/提 PR 后自动合并回 `main` 并删已合并分支。只改相关文件，勿提交 `.agents/`、`.local-runner/`、密钥或签名文件，勿在 APK 中硬编码密钥。

验证用 `sh gradlew :core-domain:test :app:assembleDebug`，Windows 将 `sh gradlew` 换为 `.\gradlew.bat`。
