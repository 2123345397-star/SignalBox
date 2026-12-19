# SignalBox 架构设计说明

## 1. 模块分层

```
D:\SignalBox
├── core-domain/          # 纯 Kotlin/JVM 领域模块（无 Android 依赖，可独立高速单测）
│   └── src/main/kotlin/com/signalbox/domain/
│       ├── model/        # 领域实体、枚举、Diff 与冲突模型
│       ├── parser/       # 中文相对日期解析、文本归一化、通知栏正文提取与截断检测、小Q提示词与批量解析
│       ├── dedup/        # 三级去重合并引擎（指纹 + 相似度 + Diff）
│       ├── service/      # 紧急度排序、分阶段提醒计划、时间冲突检测、规范作业文件名生成
│       └── demo/         # 本地演示数据集
├── app/                  # Android 应用模块（Compose + Room + WorkManager + Service）
│   └── src/main/java/com/signalbox/app/
│       ├── data/local/   # Room Entity / DAO / Database
│       ├── service/      # NotificationListenerService 骨架
│       └── ui/           # Jetpack Compose Material 3 界面与主题
└── docs/                 # 产品与架构文档
```

## 2. 为什么拆分 `:core-domain`？

1. **零环境门槛测试**：核心解析与去重算法是 SignalBox 的“心脏”，放在纯 JVM 模块中可直接通过 `./gradlew :core-domain:test` 秒级跑完，无需启动模拟器或安装 Android SDK。
2. **规则演进清晰**：后续新增 QQ 导出 TXT、截图 OCR 文本或学习通 HTML 片段时，只需把文本送入 `:core-domain` 的统一解析与去重管道，避免在 Activity/Service 中堆叠业务判断。
3. **易于开源协作**：社区贡献者可以只提交文本样例和单元测试 PR，快速覆盖不同高校的群通知句式与时间写法。

## 3. 核心数据流

```
[学习通 WebView] ──┐
[通知栏监听 Service]─┼──▶ [TextExtractor & Parser] ──▶ [DedupEngine (三级去重)] ──▶ [Room 本地库]
[小Q剪贴板/粘贴] ────┤                                                                     │
[手动添加] ─────────┘                                                                     ▼
                                                 [UI 看板 / 桌面小组件 / 分阶段提醒 / 命名复制]
```
