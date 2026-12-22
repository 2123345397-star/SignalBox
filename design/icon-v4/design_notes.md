# SignalBox（信标箱）App Icon v4 设计说明

## 1. 设计主张

**一盒留白，一颗信号。**

开口盒代表 SignalBox 对 QQ、微信和学习通消息的本地筛选；盒口只留一颗朱橙圆点，代表从噪音中被保留下来的真正 DDL。暖纸白、深墨蓝与朱橙形成克制的三色关系：纸白带来安静与可信，深墨蓝承接现有界面的 Ink/Primary 色，朱橙只用于唯一的“重要信号”。

主图标只保留两种几何：一条圆角开口盒轮廓与一颗圆点。无文字、渐变、阴影、3D、纹理或装饰性电波，让小尺寸、单色主题和不同桌面遮罩下都保持同一识别轮廓。

## 2. 外部检索与取舍

- **Claude**：暖象牙底色、近黑文字与单一陶土橙重点色，加上一个强轮廓符号，形成高留白、偏人文的安静气质。本项目采用同样的色彩层级，但不使用 Claude 的星芒轮廓或原品牌配色。
- **Gemini**：Google Design 的官方说明强调圆润几何、负空间，以及用少量色彩表达“能量传递”。本项目只继承圆角语言和单点能量感，避开四角星芒与 Google 四色。
- **Dribbble / Behance / 小红书**：收件箱与通知类图标中，能在 24–48 px 保持辨识度的方案都依赖一个粗轮廓和一个焦点；多圆点、细线、拟物高光和微状态点会在小尺寸下糊成噪点。
- **Android 官方规范**：自适应图标按 `108×108dp` 绘制，主体应落在中心 `66×66dp` 安全区；同时提供独立 monochrome 层供 Material You 系统重新着色，并为分发渠道准备无预裁圆角的 `512×512px` PNG。

主要参考：

- [Android Adaptive Icons](https://developer.android.com/develop/ui/compose/system/icon_design_adaptive)
- [Google Play icon design specifications](https://developer.android.com/distribute/google-play/resources/icon-design-specifications)
- [Material 3 icon design](https://m3.material.io/styles/icons/designing-icons)
- [Google Design: Gemini AI visual design](https://design.google/library/gemini-ai-visual-design)
- [Anthropic / Claude branding analysis](https://www.brandstar.com.cn/articles/anthropic-branding/)
- [Dribbble: Inbox icon](https://dribbble.com/shots/6972641-Inbox-icon)
- [Behance: Negative yet Positive](https://www.behance.net/gallery/207826867/Negative-yet-Positive-7)
- [小红书：应用图标趋势检索](https://www.xiaohongshu.com/discovery/item/685771b10000000015023c1b)

## 3. 色彩与几何

| Token | 色值 | 用途 |
|---|---|---|
| Warm Paper | `#F5F0E6` | 满出血暖纸白背景 |
| Deep Ink | `#22304F` | 开口盒轮廓，承接现有界面深墨文字与钴蓝主色 |
| Signal Orange | `#E7673F` | 唯一信标点，只占很小面积 |

- 盒体描边：`68 px`，圆头端点与圆角连接。
- 信标点：直径 `124 px`，与盒口保持独立负空间。
- 主体统一缩放 `0.9`，居中于 `1024×1024` 画布。
- 实测 `Alpha ≥ 128` 边界：`x=290..733`、`y=303..711`；距画布中心最大半径 `260.82 px`。
- `66/108` 安全圆半径：`312.89 px`；最外沿余量 `52.07 px`（约 `5.5dp`）。
- 前景与单色层均为 2 个独立连通域（开口盒与信标点）；切换为 Material You 单色后仍不会粘连。

## 4. 产出清单

| 路径 | 说明 |
|---|---|
| `design/icon-v4/signalbox_icon.svg` | 1024×1024 可编辑主图标矢量母版 |
| `design/icon-v4/signalbox_icon_1024.png` | 1024×1024 满出血主图，零文字、无预裁圆角 |
| `design/icon-v4/signalbox_store_512.png` | 512×512 分发用 PNG，sRGB、无预裁圆角 |
| `design/icon-v4/ic_launcher_background.svg` | 自适应背景矢量层 |
| `design/icon-v4/ic_launcher_foreground.svg` | 自适应透明前景矢量层 |
| `design/icon-v4/ic_launcher_monochrome.svg` | Android 13+ 单色矢量层 |
| `design/icon-v4/icon_review_sheet.png` | 安全区、浅/深壁纸、圆角/正圆、小尺寸与单色实测拼图 |
| `design/icon-v4/exploration.svg` | 三个方向的矢量概念比较稿 |
| `design/icon-v4/exploration.png` | 三个方向的概念比较记录（最终采用 A） |
| `app/src/main/res/drawable/ic_launcher_monochrome.xml` | 与矢量母版一致的 Material You 单色资源 |
| `app/src/main/res/mipmap-*/ic_launcher*.png` | mdpi–xxxhdpi 自适应分层与兼容图标 |
| `app/src/main/res/mipmap-anydpi-v26/ic_launcher*.xml` | 背景、前景、monochrome 三层接线 |

## 5. 验证

已检查：

- 1024 主图、512 分发图与五档 launcher 资源尺寸齐全。
- 1024 前景/单色与 `xxxhdpi` 432 px 前景均为 2 个独立连通域。
- `fg` 四角 Alpha 为 0，主体位于 `66/108` 安全圆内并保留约 `5.5dp` 安全余量。
- `60 / 48 / 32 / 24 px` 浅色与深色壁纸对照；24 px 单色下盒口与圆点仍清晰分离。
- `aapt2 compile` 与 `aapt2 link` 均通过，Adaptive Icon XML、五档 PNG 与 monochrome VectorDrawable 可正常编译链接。
- `.\gradlew.bat :core-domain:test :app:assembleDebug --console=plain` 通过；Debug APK 已生成到 `app/build/outputs/apk/debug/app-debug.apk`。
