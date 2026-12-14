# Maya v5.2.71 Original Voice Recovery Bundle

This bundle was extracted from the user's original `maya-v5.2.71-decompiled-source.zip`.
It contains real files copied byte-for-byte from the archive; no placeholders or generated model files were added.

## Recovered
- PocketTTS JNI library and ONNX Runtime library for arm64-v8a.
- Hunter STT, Maya AEC3, turn detector and memory embedding native libraries where present in the source archive.
- TensorFlow Lite native runtime for the ABIs where present.
- All 13 `maya_*.ogg` preview clips (these are preview audio assets, NOT the PocketTTS synthesis model).
- Wake-word, Silero VAD, DTLN AEC and Hasi model assets.
- PocketTTS/Indus/Kyutai/ONNX Runtime license notices.
- Relevant decompiled Java and smali bridge/orchestrator files.

## Important: not recovered because they are NOT in the original archive
The archive contains no `.onnx` PocketTTS inference graph files, no tokenizer model, and no PocketTTS voice-state/model weight files. The JNI bridge exposes graph/tokenizer/voice file loading APIs and the orchestration code explicitly checks for these files. Therefore the recovered `.so` + `.ogg` previews alone cannot run PocketTTS speech synthesis.

## Voice identity
The original default PocketTTS voice ID/name is not conclusively established by the extracted Java bridge alone. The preview filenames identify preview profiles, not proof of the selected runtime voice. Do not assume `Kore`, `Aoede`, or another preview name is the PocketTTS default.

## Integration caution
- Preserve the directory structure when copying files into an Android project.
- Check each library's ABI and package only matching ABI folders.
- Do not claim Hindi offline TTS works until the missing graph/tokenizer/voice-state files are obtained and actual device inference succeeds.
- Review the included license/notice files before redistribution.

## File integrity
`SHA256SUMS.txt` lists SHA-256 for every extracted file in this bundle.
