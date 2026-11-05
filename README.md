# FullScreenIME

Minecraft 1.7.10 GTNH 全屏中文输入法模组。

本项目是 [IngameIME-Minecraft](https://github.com/Windmill-City/IngameIME-Minecraft) 的 GTNH 分支，使用 Imm32 API + UiLess 模式实现游戏内候选词渲染和中文文本注入。上游许可与复用文件见 [第三方来源说明](THIRD_PARTY_NOTICES.md)。

## 功能
- ✅ **默认开启**（DefaultOn=true，无需按 F6）输入法；F6 仍可手动开关
- ✅ **默认英文模式**（强制 AlphaNumeric；切到中文用输入法自带热键，如 Shift）
- ✅ **候选词游戏内渲染**（光标右侧显示，右超出回退下方）
- ✅ **中文输入**支持：聊天、创造搜索、NEI 搜索、AE2 终端、书与笔(记事本)、
  铁砧重命名、告示牌、命令方块、modularui2 文本输入框等
- ✅ **NEI 光标修复**：提交后光标恢复到插入文本之后，退格从右侧正确删除
- ✅ **书与笔分页写入**：当前页写满自动新建下一页，不再丢字
- ✅ **全屏切换**自动重建 InputContext
- ✅ 屏幕切换时自动强制英文（ForceEnglishOnOpen=true，可配置）

## 技术栈
- Java 25 → source/target 1.8
- IngameIME_Java-x64.dll v6.1.5 (SWIG)
- Imm32 API + UiLess=true
- RetroFuturaGradle 2.0.2
- UniMixins 0.3.1

## 兼容实现

文本控件兼容逻辑使用反射，并包含 MCP/SRG 字段名回退。本项目也在 JAR manifest 中声明 `mixins.fullscreenime.json`，部分钩子依赖 GTNH 的 UniMixins 环境；不同整合包版本的 mixin 加载情况可能不同。

### 提交文本注入 — 三层递进
1. 直接反射写入聚焦的 `GuiTextField`（聊天/创造/AE2/铁砧/告示牌…）及
   **NEI 搜索框**（`setText` 后恢复光标位置，修复退格从最左删除的问题）
2. 书与笔（`GuiScreenBook`）分页写入（页满自动翻页）
3. 广播 lwjgl3ify `InputEvents.injectTextEvent` → modularui2 等键盘监听 GUI
4. 兜底：lwjgl3ify `TextFieldHandler.textBuffer` 缓冲路径

### 光标跟踪 — 三层递进
1. screen 的 `GuiTextField` → `xPosition`/`yPosition` (MCP/SRG fallback)
2. wrapper 对象 → `xPos()`/`yPos()` 或 `x`/`y` 字段
3. NEI `LayoutManager.searchField` → wrapper.x/y → GuiTextField

### 默认英文模式
用 Panama FFM 调用 `ImmGetContext` + `ImmSetConversionStatus` 把转换模式
设为 `IME_CMODE_ALPHANUMERIC`（英文），在启动时和每次屏幕切换时执行。

## 已知限制
- 仅支持 Windows (Imm32 API)
- 运行时行为取决于本机输入法、GTNH 版本和 mixin 加载配置
- 极少数自定义文本控件（如 OpenComputers 终端、BetterQuesting 面板）无法注入，
  英文可直接输入，中文需依赖 lwjgl3ify 事件分发

## 安装

从 [GitHub Releases](https://github.com/gtnh806970385-wq/FullScreenIME/releases/latest) 下载稳定包 `FullScreenIME.jar`，放入客户端实例的 `mods` 目录。不要同时安装 `FullScreenIME-dev.jar` 或 `FullScreenIME-Native.jar`。

## 构建

需要 JDK 25，以及本地 GTNH 实例的 `mods` 目录（其中应有 UniMixins 和 NEI）。Gradle Wrapper 可从环境变量 `GTNH_MODS_DIR` 或参数 `-PgtnhModsDir` 读取该目录。

Linux/macOS shell：

```bash
GTNH_MODS_DIR=/path/to/GTNH/.minecraft/mods ./gradlew build --no-daemon
```

Windows PowerShell：

```batch
$env:GTNH_MODS_DIR = 'C:\path\to\GTNH\.minecraft\mods'
.\gradlew.bat build --no-daemon
```

也可以直接传 `-PgtnhModsDir=<mods目录>`。构建产物位于 `build/libs/`。

## 许可证

本项目基于 LGPL-2.1 的 IngameIME-Minecraft，并包含其原生绑定与 DLL；本仓库当前源码按 [LGPL-2.1](LICENSE) 发布。来源与对应文件见 [第三方来源说明](THIRD_PARTY_NOTICES.md)。
