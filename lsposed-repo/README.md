# Arcardia

[中文说明](https://github.com/lcebot/arcardia/blob/main/README_zh.md)

## Features

Arcardia stores and emulates Amusement IC (AIC) cards. Physical AIC cards can be added by scanning them over NFC; Mobile FeliCa cards can be created, and card details can also be entered by hand.

## Install

Requires Android 16 or later, a 64-bit ARM processor and NFC with FeliCa card emulation.

## LSPosed module

On its own, Android only lets apps emulate IDm values starting with 02FE and System Codes from 4000 to 4FFF, and the PMm has to be fixed in advance, which keeps card emulation from working. The LSPosed module removes these limits in the NFC service, so cards are emulated with their real values. The module requires root and an LSPosed version with Xposed API 102.

1. In LSPosed, enable Arcardia and tick every NFC entry in its scope.
2. Restart the phone.
3. Open Arcardia and tap the status in the top bar to confirm the module is active.

On Pixel phones, the NFC chip always sends the phone's own IDm, so cards that readers identify by IDm cannot be used there. PMm and System Code are emulated normally.

## License

[GPL-3.0](https://github.com/lcebot/arcardia/blob/main/LICENSE). Arcardia is a new implementation of AICEmu and its AICEmu Reborn fork. Thanks to Neveark, hax0kartik, wlt233 and tgsm.
