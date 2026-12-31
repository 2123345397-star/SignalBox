<div align="center">
  <img src="docs/images/cover.png" width="100%" alt="SignalBox 信标箱">
  <h1>下一份作业，什么时候交？</h1>
  <p>信标箱把学习通作业、QQ 和微信群通知收进一张 Android 待办清单。<br>同一份作业保留多个来源，截止时间有变时交给你确认。</p>
  <p><a href="#试一条通知">试一条通知</a>　·　<a href="#安装与构建">安装与构建</a>　·　<a href="#数据与权限">数据与权限</a>　·　<a href="https://github.com/2123345397-star/SignalBox/issues">反馈问题</a></p>
</div>

<p align="center">
  <a href="docs/images/home.webp"><img src="docs/images/home.webp" width="32%" alt="待办清单，按来源筛选并查看截止提醒"></a>
  <a href="docs/images/import.webp"><img src="docs/images/import.webp" width="32%" alt="导入小Q汇总，核对解析结果"></a>
  <a href="docs/images/naming.webp"><img src="docs/images/naming.webp" width="32%" alt="按老师的模板生成文件名"></a>
  <br>
  <sub>清单、导入与命名工具 · 使用示例数据渲染　<a href="docs/images/motion.webp">清单动图</a>　·　<a href="docs/images/commands.webp">命令菜单动图</a></sub>
</p>

## 试一条通知

打开 **导入**，粘贴下面两行，核对预览后确认。无需登录学习通或开启通知访问。

```text
事项｜截止时间｜提交方式｜命名格式
数据结构实验三｜本周五23:59｜学习通作业区｜学号-姓名-实验三
```

- **又收到一遍？** 同一份作业从不同渠道发来，匹配度高且要求一致时会自动合并，保留来源和更完整的正文。拿不准的放进「待合并」。
- **老师说延期？** 识别出时间或要求有变化时，先看「疑似更新」里的差异。确认后，提醒随新时间调整。
- **几门课挤在同一天？** 清单会标出冲突。可以逐项调整提醒时间和强度，交作业前用「命名」复制规范文件名。

## 搜索常用操作

点首页右上角的 **⌘**，或按 **Ctrl + K** 打开命令菜单。搜「QQ」可直接导入通知，搜「模板」可打开作业命名。用 ↑ ↓ 选择，回车执行，Esc 清空搜索或退出。

在菜单上方点 **⌘** 或向外拖动玻璃按钮收起列表，向内拖动展开。点 **＋** 可直接新建待办。Android 13 及以上支持实时折射，旧版系统使用相同的融合轮廓。

## 把消息收进来

| 手头有什么 | 在信标箱里怎么做 |
| --- | --- |
| 学习通里的未交作业 | 在「学习通」登录并同步，带链接的作业可从卡片打开。 |
| QQ、微信群通知 | 按需开启通知访问。系统只给出半条消息时，可回群复制全文补齐。 |
| 小Q 汇总、聊天记录或截图 | 在「导入」里粘贴文本、选取 QQ TXT 或离线识别截图。也可从其他应用分享文字和图片。 |
| 自己的安排 | 点「新建」，写下标题和时间，例如「明天晚上 8 点」。没有时间也能先记下。 |

## 安装与构建

支持 **Android 8.0+**。从源码构建需要 JDK 17 或 21、Android SDK Platform 36 和 Build Tools 36。项目自带 Gradle Wrapper。

```sh
git clone https://github.com/2123345397-star/SignalBox.git
cd SignalBox
sh gradlew :core-domain:test :app:assembleDebug
```

Windows PowerShell 使用 `.\gradlew.bat :core-domain:test :app:assembleDebug`。将生成的调试包 `app/build/outputs/apk/debug/app-debug.apk` 传到手机安装。只跑领域测试可单独执行 `sh gradlew :core-domain:test`，无需 Android SDK。

## 数据与权限

- **本地处理**　通知筛选、常规文本解析、截图 OCR、去重和提醒在设备端完成。通知访问只能读取系统实际发出的通知，无法补读群聊历史。
- **按需授权**　通知访问用于接收消息，通知发送和精确闹钟用于提醒。系统后台限制可能影响送达。跳过授权仍可手动录入。
- **联网功能**　学习通登录和同步会访问超星服务，应用会联网检查更新。主动使用 AI 整理或单题讲解时，相关文本会发往自托管代理。当前代理使用明文 HTTP，请勿提交敏感信息。考试页禁用单题助手。

## 参与开发

[Android 界面与系统集成](app/) · [Kotlin 解析和去重规则](core-domain/) · [服务端](server/) · [架构](docs/ARCHITECTURE.md) · [早期需求](docs/MVP_SPEC.md)

反馈解析问题时，请提供**脱敏后的原文、预期截止时间和实际结果**。请勿附带学号、登录凭据或完整聊天记录。
