# AGENTS.md — SignalBox (信标箱)

本文件为所有协作者与 AI 编程助手（Gemini / Antigravity / Codex）提供项目底线原则、目录规范、多 AI 单棒协作纪律与验证命令。

## 1. 项目定位与硬性底线

- **目标用户**：中国大学生（聚焦从学习通、QQ、微信群刷屏噪音中只留下真正要紧的 DDL 与重要待办）。
- **平台范围**：纯 Android 开源应用（Kotlin + Jetpack Compose + Room + WorkManager / AlarmManager）。鸿蒙端不在此仓库内处理。
- **零封号 & 默认纯本地底线**：
  - 核心 DDL / 通知抓取 / 去重提醒链路全程纯本地处理；**严禁**在 APK 中硬编码任何大模型 API Key。
  - **可选例外（默认关闭）**：仅允许内置「学习通非考试页单题学习解析助手」，用户显式填入访问口令并开启开关后，手动提取单道课程练习题经自托管阿里云代理调用 `glm-4-flash` 生成知识点与分步解析；**检测到考试页面必须自动隐藏并禁用**，严禁自动答题/提交或跨页批量抓题，严禁移植 OCS 等刷课/绕过检测脚本。
  - **严禁**任何外挂、Hook、Xposed、无障碍自动抢点、逆向聊天协议、破解本地聊天数据库。
  - 仅使用 Android 官方合规能力：WebView + 本地 Cookie 同步、标准 `NotificationListenerService`、系统剪贴板/分享/本地文件导入、本地规则解析与去重。
- **分发方式**：前期不上官方应用商店，直接构建签名 APK（GitHub Releases / 班级群 / 酷安）。

## 2. 模块架构

- `core-domain/`：纯 Kotlin/JVM 领域模块（无 Android Framework 依赖）。
  - 包含：MVP 数据模型、中文相对日期与自然文本解析器、通知栏正文提取与截断检测、小Q固定提示词与批量解析器、三级去重合并引擎、紧急度/冲突计算器、作业命名格式化器、本地演示数据集。
  - 所有核心业务规则必须先在 `core-domain` 落盘并通过 JUnit 单元测试。
- `app/`：Android 应用模块（Kotlin + Jetpack Compose + Material 3 + Room + WorkManager）。
  - 仅负责 UI 交互、Room 持久化、WebView 同步、通知栏监听服务、系统提醒与桌面小组件，核心解析与去重逻辑全部委托给 `core-domain`。
- `docs/`：产品与架构规范文档（`MVP_SPEC.md`、`ARCHITECTURE.md`）。

## 3. 多 AI 单棒协作规范（Gemini 中控）

本项目复刻“五格 App”已验证的 **Gemini 中控单棒接力** 流程，**严禁脚本自动循环互踢**：

- **角色与模型配置**：
  - **Gemini（总控/终验）**：拆解需求、核验实锤问题、裁剪 `git diff` 范围、写精准单棒施工单、把控止损与最终验收合入 `main`。
  - **Codex CLI（`D:\codex\codex.cmd`，只读审计与复审）**：通过 Magpie 接入 **DeepSeek 思考模型**，锁定 **最高思考档位（`xhigh`）**，仅在 `--sandbox read-only` 下工作，严禁修改任何代码文件。
  - **Antigravity CLI（`D:\antigravity\bin\agy.exe`，编码与修复）**：使用本机已登录账号，指定 **Neon 模型高思考强度（`gemini-4-neon-high`）**，严格按施工单在指定分支做最小改动。
- **固定四步单棒闭环**：
  1. **Codex 只读审计（`codex_only`）**：仅报告定位到具体文件与行号的实锤缺陷，按 `BLOCKER` / `SUGGESTION` 分级；无问题输出 `PASS`。
  2. **Gemini 复核 → 派单 Antigravity（`agy_only`）**：Gemini 核对源码排除误报后，给出带精确文件/行号、根因、最小改动边界和禁止项的施工单。
  3. **Codex 定向复审（`codex_only`）**：Gemini 查看实际 `git diff` 后，限定范围派 Codex 复审；同一任务最多打回 **2 轮**，防止过度工程。
  4. **Gemini 终验与合入**：核验构建/单测与红线，向用户汇报并合并回 `main`。
- **分支与改动纪律**：
  - 严禁直接在 `main` 上由 AI 批量改码，功能开发与修复一律在 `feat/*` 或 `fix/*` 分支进行。
  - 严禁触碰无关文件、严禁提交 `.local-runner/`、`.agents/` 或任何密钥/签名文件。
  - 若设备通道中途断连，立刻止损汇报，不盲目重派或空耗额度。

## 4. 核心业务规则约束

1. **通知栏正文读取优先级**：严格按 `EXTRA_BIG_TEXT` → `EXTRA_MESSAGES` → `EXTRA_TEXT` 读取，防止横幅折叠漏字。
2. **截断兜底策略**：若检测到末尾 `...` / `…` 或含 `@全体成员` / `@所有人` 却缺失截止时间等疑似截断情况，必须标记 `isTruncatedSuspected = true`，提示用户回 QQ/微信复制全文补全，绝不静默丢弃。
3. **三级去重合并策略**：
   - 指纹基础：`规范化标题` + `规范化课程/群名` + `截止日期（±1天窗口）`。
   - **高匹配且无冲突** (`AUTO_MERGE`)：自动合并，保留更完整的正文并合并双来源标签。
   - **高匹配但时间/要求有变** (`SUSPECTED_UPDATE`)：标记为“疑似更新”，给出明确字段差异，供用户一键覆盖原卡片并重算提醒。
   - **中等相似度** (`PENDING_CONFIRM`)：进入“待合并提示”人工确认，**绝不误删真实待办**。
   - **低相似度** (`KEEP_SEPARATE`)：独立建卡。

## 5. 常用验证命令

```powershell
# 运行纯 Kotlin 领域层单元测试（不依赖 Android SDK）
.\gradlew.bat :core-domain:test

# 编译 Android Debug APK（需要已配置 Android SDK / local.properties）
.\gradlew.bat :app:assembleDebug
```

## 6. MVP 迭代推进顺序

1. **Phase 0（已完成）**：工程骨架、文档、`:core-domain` 模型/解析/小Q/三级去重/演示数据 + 单元测试套件。
2. **Phase 1**：粘贴 / 小Q 剪贴板导入建卡 UI + 主列表（来源标签、紧急度排序、待合并/疑似更新弹窗）。
3. **Phase 2**：超星学习通 WebView 登录 + 本地 Cookie 同步作业与 DDL。
4. **Phase 3**：`NotificationListenerService` 实时抓取 + 截断提醒 + 首次授权引导页（消息详情 + 国产 ROM 自启动/省电白名单）。
5. **Phase 4**：分阶段截止提醒（AlarmManager / WorkManager）+ 同日/近时段冲突标红。
6. **Phase 5**：桌面小组件（本周 DDL 一眼看）+ 一键生成规范作业文件名（`学号-姓名-作业名`）。
