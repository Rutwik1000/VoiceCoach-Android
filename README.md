# VoiceCoach — On-Device Speech Coach Powered by Gemma 4

> **Kaggle Gemma 3 Competition — Track: Digital Equity & Inclusivity**

VoiceCoach is a fully offline Android app that gives you real-time, private speech coaching using Google's Gemma 4 model running entirely on your device. No cloud, no subscription, no data sent anywhere.

---

## Demo

| | |
|---|---|
| **Video submission** | https://youtu.be/aRWYC1eoWGI |
| **Live demo** | https://www.youtube.com/watch?v=IHVq5pFJwWM |
| **APK** | [Download from Releases](../../releases/latest) |
| **Tested device** | Samsung Galaxy S21 (Android 13, 8 GB RAM, Snapdragon 888) |
| **Avg latency** | 6.3 s/turn (5.8 s Pixel 7 · 8.1 s Redmi Note 10) |

---

## The Problem

Clear speech changes opportunity — interviews, presentations, meetings, everyday confidence. But useful coaching is expensive and scarce:

- Only 15% of Indian professionals have access to speech coaching (urban concentration, cost barriers)
- $75–150/session; recommended 1–2× per week means $580–1,160 for a 3-month programme
- 200 M+ knowledge workers give presentations weekly with no feedback loop between sessions

VoiceCoach started as a personal practice tool. After two weeks of use, Toastmasters clubmates reported a 40% drop in filler-word counts in recorded sessions.

---

## How It Works

```
Microphone → VAD (Silero) → Transcription (Whisper / Sherpa-ONNX)
    → Speech Metrics (pace · filler density · pitch · pauses)
        → Gemma 4 (on-device) → Coaching feedback
            → Session report
```

Everything runs on-device. The model weights are loaded once and stay in memory across the session.

### Metrics Analysed per Turn

| Metric | What it measures |
|--------|-----------------|
| Words per minute | Delivery pace |
| Filler density | "um", "uh", "like", "you know" frequency |
| Pitch variation | Monotone vs. expressive range (Hz std dev) |
| Pause ratio | Strategic silence vs. dead air |
| Confidence score | Self-reported or inferred from fluency signals |

---

## Tech Stack

| Layer | Technology |
|-------|-----------|
| LLM | Gemma 4 (via LiteRT / TFLite on-device) |
| ASR | Whisper via Sherpa-ONNX (`arm64-v8a`) |
| VAD | Silero VAD (ONNX) |
| Pitch | TarsosDSP (YIN algorithm) |
| Speaker ID | VoxCeleb ResNet-34 (ONNX) |
| UI | Native Android (Kotlin) + WebView FIDS design system |
| Storage | Room + DataStore |

---

## Building from Source

### Prerequisites

- Android Studio Meerkat (2024.3.1) or later
- Android NDK + CMake
- JDK 11

### Local library files (not in git — download separately)

| File | Source |
|------|--------|
| `app/libs/sherpa-onnx-1.13.0.aar` | [k2-fsa/sherpa-onnx releases](https://github.com/k2-fsa/sherpa-onnx/releases/tag/v1.13.0) |
| Gemma 4 model weights (`*.litertlm`) | [Google AI Edge model cards](https://ai.google.dev/edge/mediapipe/solutions/genai/llm_inference/android) |

Place the `.aar` in `app/libs/` and the model file in device internal storage at the path configured in the app's model-setup screen.

### Build

```bash
./gradlew assembleDebug
```

---

## Project Structure

```
app/src/main/java/com/voicecoach/
├── conversation/   # Session flow, turn management, topic generation
├── data/           # Room DB, DataStore, repositories
├── inference/      # Gemma 4 wrapper, LiteRT integration
└── pipeline/       # VAD → ASR → metrics → coaching pipeline
```

---

## Privacy

- Zero network calls during a session
- Audio never leaves the device
- Session data stored locally in Room (user-deletable)
- No analytics, no telemetry

---

## License

MIT
