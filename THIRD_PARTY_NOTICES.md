# 第三方来源说明

## IngameIME-Minecraft

FullScreenIME 基于 [Windmill-City/IngameIME-Minecraft](https://github.com/Windmill-City/IngameIME-Minecraft) 的 Minecraft 1.7.10 代码。复核所用上游快照为 `mixed` 分支提交 [`e4594b05c6ff7d4f85d95d0d158f40054acab2c7`](https://github.com/Windmill-City/IngameIME-Minecraft/tree/e4594b05c6ff7d4f85d95d0d158f40054acab2c7)。上游许可证为 LGPL 2.1，全文见本仓库 [LICENSE](LICENSE)。

`src/main/java/com/fullscreenime/` 中包含基于上游输入法实现改写的代码；`FullScreenIME-Native/src/main/java/ingameime/` 中包含 SWIG 生成的 Java 绑定，和上游对应文件一致。`FullScreenIME-Native/src/main/resources/IngameIME_Java-*.dll` 与上游对应 DLL 的 SHA-256 一致：

| 文件 | SHA-256 |
|---|---|
| `IngameIME_Java-arm64.dll` | `502456980dcf589142d37d767bb388f678bbf188d1519d8dc2219ff79153b61c` |
| `IngameIME_Java-x64.dll` | `a1a3af264e739aca9ace50e2c23742b3ea7749370c6ab10ca1c65b02813c27b1` |
| `IngameIME_Java-x86.dll` | `3589d36d9ab85c5429c74b41232664ca0a956360277447b3c8d1233adde53439` |

这些派生代码和原生库按 LGPL 2.1 发布。上游 C++/SWIG 接口及构建资料可在上述固定提交的 `IngameIME-Native/` 目录中获取。
