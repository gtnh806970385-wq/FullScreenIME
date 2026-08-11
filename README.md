# FullScreenIME

Minecraft 1.7.10 GTNH 全屏中文输入法模组。

基于 [IngameIME](https://github.com/IngameIME/IngameIME_Java) 的 Imm32 API + UiLess 模式，实现游戏内候选词渲染和中文文本注入。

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

## 核心架构：纯反射，不依赖 Mixin

GTNH 的 mixin 环境 (GTNHMixins + UniMixins) 不加载本模组的 `mixins.fullscreenime.json`，
因此全部功能使用**纯反射**实现，不依赖 Mixin 注入。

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
- Mixin 未生效（不影响功能，所有逻辑用反射实现）
- 极少数自定义文本控件（如 OpenComputers 终端、BetterQuesting 面板）无法注入，
  英文可直接输入，中文需依赖 lwjgl3ify 事件分发

## 构建
```batch
set JAVA_HOME=D:\Prism\java\java-runtime-epsilon
cd FullScreenIME-1.0.0
gradlew.bat build --no-daemon
```

## 许可证
MIT License