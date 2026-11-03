# whisper.cpp in Mnemo

Vendored from https://github.com/ggml-org/whisper.cpp tag **v1.9.5** (MIT, see `LICENSE`),
trimmed to what an Android CPU build needs:

- kept: `CMakeLists.txt`, `cmake/`, `include/`, `src/` (without `coreml/`, `openvino/`,
  `vitisai/`), and `ggml/` with only its core and `ggml-cpu` backend;
- removed: examples, tests, bindings, models and every GPU/NPU backend.

Nothing in here is edited. To update, copy the same paths from a newer tag, delete the same
directories, and run the Android unit tests plus `WhisperOnDeviceTest` on an emulator.
