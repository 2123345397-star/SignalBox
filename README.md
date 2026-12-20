# SignalBox（信标箱）

> 从学习通、QQ、微信群的刷屏噪音里，只留下真正要紧的“信号”（DDL 与重要待办），统一排期、防漏防撞。

**SignalBox（信标箱）** 是一款面向中国大学生的纯 Android 开源待办与 DDL 聚合应用。坚持**全程纯本地处理、零封号风险、不接付费大模型 API、不做外挂/Hook/逆向协议**。

## 核心能力（MVP）

1. **四路合规录入**
   - **超星学习通同步**：WebView 登录 + 本地 Cookie 同步，自动识别新作业与截止时间。
   - **状态栏通知实时抓取**（`NotificationListenerService`）：重点抓免打扰群也能穿透弹窗的 `@全体成员` / `@我` 与 DDL 关键词；按 `EXTRA_BIG_TEXT → EXTRA_MESSAGES → EXTRA_TEXT` 优先级防折行漏字；疑似平台截断时轻提醒引导回群复制全文补全。
   - **借力 QQ「小Q」批量补漏**：内置「一键复制小Q总结指令」，按 `事项｜截止时间｜提交方式｜命名格式` 结构化输出，复制回 App 自动识别剪贴板批量建卡；同时保留长按粘贴、QQ 导出 TXT 与分享截图 OCR 兜底。
   - **手动极速添加**：支持自建个人待办，统一打来源标签（学习通 / QQ / 微信 / 自建），按紧急度与截止时间排序。
2. **三级去重合并引擎**
   - 基于 `规范化标题 + 课程/群名 + 截止日期（±1天窗口）` 生成指纹与相似度评分：
     - **高匹配无冲突**：自动合并，保留更全正文与双来源标签。
     - **高匹配但时间/要求变化**（如延期、补充命名格式）：弹“疑似更新”，一键覆盖原卡片并重算提醒。
     - **中等相似度**：进入“待合并提示”人工确认，绝不误删真待办。
3. **防漏与交作业工具**
   - 分阶段截止提醒（AlarmManager / WorkManager）
   - 同日 / 近时段 DDL 时间冲突标红
   - 桌面小组件（一眼看本周 DDL）
   - 一键生成并复制规范作业文件名（如 `20240101-张三-数据结构实验三.docx`）

## 技术栈与模块结构

- **语言与 UI**：Kotlin + Jetpack Compose + Material 3
- **本地存储与调度**：Room + WorkManager / AlarmManager
- **模块划分**：
  - `core-domain/`：纯 Kotlin/JVM 领域层（数据模型、相对日期/文本解析、小Q批量解析、通知截断检测、三级去重引擎、冲突与命名工具、本地演示数据与单元测试）。
  - `app/`：Android 应用模块（Compose UI、Room 数据库、WebView 同步、通知监听服务、提醒与小组件）。
  - `docs/`：[MVP 需求与规则规范](docs/MVP_SPEC.md) | [架构设计说明](docs/ARCHITECTURE.md)

## 快速开始

### 1. 运行核心领域层单元测试（无需 Android SDK）

```powershell
.\gradlew.bat :core-domain:test
```

### 2. 构建 Android Debug APK（需要 Android Studio / Android SDK）

```powershell
.\gradlew.bat :app:assembleDebug
```

## 开发路线图

- [x] **M0**：独立 Android 工程骨架 + 文档规范 + `:core-domain` 核心模型/解析/小Q/三级去重/演示数据 + 单元测试
- [x] **M1**：粘贴 / 小Q 剪贴板导入建卡 UI + 主看板与待合并/疑似更新交互
- [x] **M2**：超星学习通 WebView 登录与本地 Cookie 作业同步
- [x] **M3**：`NotificationListenerService` 实时抓取 + 截断提醒 + 首次授权引导页
- [x] **M4**：分阶段递进截止提醒（温和通知 / 锁屏强提醒）与时间冲突标红
- [x] **M5（核心）**：一键规范作业文件名工具 + QQ 导出 TXT 批量解析 + 截图本地离线中文 OCR + 系统分享接入 + 应用图标与 Debug APK 打包
- [ ] **M5（延后）**：桌面小组件（本周 DDL 一眼看）
