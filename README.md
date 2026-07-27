# FullScreenIME

Minecraft 1.7.10 GTNH 全屏中文输入法模组。

基于 [IngameIME](https://github.com/IngameIME/IngameIME_Java) 的 Imm32 API + UiLess 模式，实现游戏内候选词渲染和中文文本注入。

## 功能
- ✅ **F6 开关**输入法（聊天栏绿色提示）
- ✅ **候选词游戏内渲染**（光标右侧显示，右超出回退下方）
- ✅ **中文输入**支持：聊天、创造搜索、NEI 搜索、AE2 终端搜索
- ✅ **全屏切换**自动重建 InputContext

## 技术栈
- Java 25 → source/target 1.8
- IngameIME_Java-x64.dll v6.1.5 (SWIG)
- Imm32 API + UiLess=true
- RetroFuturaGradle 2.0.2
- UniMixins 0.3.1

## 核心架构：纯反射，不依赖 Mixin

GTNH 的 mixin 环境 (GTNHMixins + UniMixins) 不加载本模组的 `mixins.fullscreenime.json`，因此全部功能使用**纯反射**实现，不依赖 Mixin 注入。

### 文本注入 — 三层递进
1. screen 类继承链 → `GuiTextField` → `writeText` + `postWriteTrigger`
2. screen 类继承链 → wrapper (`isFocused`+`isVisible`) → `setText`+`onTextChange`
3. NEI `LayoutManager.searchField` → `setText`+`onTextChange`

### 光标跟踪 — 三层递进
1. screen 的 `GuiTextField` → `xPosition`/`yPosition` (MCP/SRG fallback)
2. wrapper 对象 → `xPos()`/`yPos()` 或 `x`/`y` 字段
3. NEI `LayoutManager.searchField` → wrapper.x/y → GuiTextField

### 搜索触发
- 创造模式：反射调用 `updateCreativeSearch`/`func_147053_i`
- AE2：`setText` + `onTextChange`
- NEI：`setText` + `onTextChange`

## 已知限制
- 仅支持 Windows (Imm32 API)
- Mixin 未生效（不影响功能，所有逻辑用反射实现）

## 构建
```batch
set JAVA_HOME=D:\Prism\java\java-runtime-epsilon
cd FullScreenIME-1.0.0
gradlew.bat build --no-daemon
```

## 许可证
MIT License