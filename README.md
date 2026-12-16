# Local AI Android

An offline Android chat application powered locally by [`llama.cpp`](https://github.com/ggml-org/llama.cpp), rebuilt for **Android 9.0+ (API 28)** and optimized to run quantized `.gguf` models smoothly on older **4 GB RAM** devices.

---

## Features

- **Zero-Copy `.gguf` Loading & Autoload:** Uses Android's Storage Access Framework (`OpenDocument` + persistable URI permissions) to memory-map models directly via `/proc/self/fd/`. Models stay in your phone's existing storage with zero file duplication and automatically reload on launch.
- **Left Settings Drawer (`☰`) & `+ NEW CHAT`:** Clean dark monochrome interface with a slide-out drawer featuring a live free/total RAM readout, a **`+ NEW CHAT`** button (resets chat history and KV cache without unloading the model), and a **`RELOAD MODEL (APPLY)`** button.
- **Runtime Performance Sliders:** Adjust and save inference settings directly in the app:
  - **Context Window:** `512`–`4096` tokens (default: `1024`)
  - **CPU Threads:** `1`–`8` threads (default: `4`)
  - **Max Reply Length:** `128`–`1024` tokens (default: `256`)
- **Smart RAM & Reload Warnings:** Runs a memory pre-flight check before loading a model and displays a warning banner if available RAM is low or if slider changes require reloading the model.
- **Reasoning Model `Think` Toggle:** Automatically detects reasoning models (`Qwen3`, `DeepSeek`, `R1`, `QwQ`). Unchecking **Think** suppresses and hides `<think>` blocks for faster answers; the toggle disables automatically for standard non-reasoning models.
- **Mid-Stream Stop Control:** The **Send** button turns into **Stop** while generating so you can cancel slow replies at any time.
- **Low-Memory Native Tuning:** Configured with smaller default context (`1024`) and batch sizes (`n_batch = 256`, `n_ubatch = 128`) in `ai_chat.cpp` to prevent Out-of-Memory crashes on 4 GB RAM hardware.

---

## Requirements

- **OS:** Android 9.0 Pie (API 28) or newer
- **Architecture:** 64-bit ARM (`arm64-v8a`)
- **RAM:** 4 GB minimum (6 GB+ recommended for larger models or wider context windows)

---

## Recommended `.gguf` Models

Always use **Instruct / IT** models quantized at **`Q4_K_M`** for the best balance of speed and coherence.

| Device RAM | Recommended Models (`Q4_K_M`) | Approx. File Size | Suggested Context |
| :--- | :--- | :--- | :--- |
| **4 GB RAM** | `Qwen2.5-0.5B-Instruct-Q4_K_M.gguf` | ~400 MB | `1024` |
| **4 GB RAM** | `gemma-3-1b-it-Q4_K_M.gguf` | ~720 MB | `512`–`1024` |
| **4 GB RAM** | `Llama-3.2-1B-Instruct-Q4_K_M.gguf` | ~770 MB | `512`–`1024` |
| **6 GB+ RAM** | `SmolLM2-1.7B-Instruct-Q4_K_M.gguf` / `Qwen3-1.7B-Q4_K_M.gguf` | ~1.1 GB | `1024`–`2048` |

---

## Installation & Quick Start

1. Download the latest `.apk` from the **[Releases](../../releases)** page and install it on your Android device.
   - *Note: If updating from an older debug build, uninstall the previous version first to avoid a signing conflict.*
2. Download a quantized `.gguf` model to your phone (e.g., into your `Downloads` folder).
3. Open **Local AI**, tap **`☰`** in the top-left corner, and tap **`SELECT .GGUF MODEL`**.
4. Wait for the top-right status badge to switch from `LOADING...` to `READY`, then start chatting offline.

---

## Building from Source

The Android project lives in `examples/llama.android/`.

### Requirements
- JDK 21
- Android SDK (API 28+) & NDK
- CMake & Ninja

### Build Debug APK
```bash
cd examples/llama.android
chmod +x gradlew
./gradlew assembleDebug --no-daemon
```

The compiled APK will be output to:
```text
examples/llama.android/app/build/outputs/apk/debug/app-debug.apk
```

Automated builds are also configured via GitHub Actions under the **`Build llama.android APK`** workflow.

---

## License & Acknowledgments

- **App & Inference Engine:** Built on [`ggml-org/llama.cpp`](https://github.com/ggml-org/llama.cpp) and distributed under the **MIT License**. Original copyright belongs to the `ggml` / `llama.cpp` authors (`Copyright (c) 2023-2026 The ggml authors`). See the [`LICENSE`](./LICENSE) file in this repository (or the [upstream `llama.cpp` LICENSE](https://github.com/ggml-org/llama.cpp/blob/master/LICENSE)) for full terms.
- **Models:** This repository does not include or distribute any `.gguf` model weights. Any models you download and load into the app are governed by their respective authors' licenses (e.g., Apache 2.0, Gemma Terms of Use, Llama Community License).
