# Offline transcription test build

The CI workflow builds an ARM64 debug APK with Whisper.cpp v1.7.6 and runs unit tests. Download the `debug-apk` artifact from a successful Actions run. Import compatible GGML model weights through the voice note Transcript menu. The debug application installs separately from the published app.
