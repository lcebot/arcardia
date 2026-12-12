# Arcardia

[English](https://github.com/lcebot/arcardia/blob/main/README.md)

## 功能

Arcardia 能够保存并模拟 Amusement IC（AIC）卡。可以通过 NFC 扫描添加实体 AIC 卡，或新建 Mobile FeliCa 卡，也可以手动填写卡片信息。

## 安装

需要 Android 16 及以上版本、64 位 ARM 处理器，以及支持 FeliCa 卡模拟的 NFC。

## LSPosed 模块

Android 本身只允许应用模拟以 02FE 开头的 IDm 和 4000 至 4FFF 的 System Code，PMm 也必须预先固定，导致卡片模拟难以生效。LSPosed 模块在 NFC 服务中去掉这些限制，让卡片以真实的值模拟。模块需要 root，以及支持 Xposed API 102 的 LSPosed。

1. 在 LSPosed 中启用 Arcardia，并在作用域中勾选所有 NFC 相关项。
2. 重启手机。
3. 打开 Arcardia，点击顶栏的状态确认模块已生效。

Pixel 手机的 NFC 芯片始终发送手机自身的 IDm，因此读卡器依靠 IDm 识别的卡片无法在 Pixel 上使用；PMm 和 System Code 可以正常模拟。

## 许可证

[GPL-3.0](https://github.com/lcebot/arcardia/blob/main/LICENSE)。Arcardia 是对 AICEmu 及其分支 AICEmu Reborn 的全新实现。感谢 Neveark、hax0kartik、wlt233 和 tgsm。
