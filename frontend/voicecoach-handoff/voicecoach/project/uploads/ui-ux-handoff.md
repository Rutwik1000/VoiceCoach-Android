# VoiceCoach — UI/UX Handoff

**Date:** 2026-05-08  
**Deadline:** May 18, 2026 (hackathon submission)  
**Platform:** Android (native, minSdk 24 = Android 7.0+)  
**Test device:** OnePlus Nord CE 5, Snapdragon 695, 8GB RAM, 6.43" 1080×2400

---

## What the app does

VoiceCoach is an on-device speech coaching app for the Toastmasters delivery rubric.
The user records 60 seconds of speech (or imports an audio file), the app processes it entirely on-device — no cloud — and returns a coaching report in under a minute.

Target user: someone who wants to improve their public speaking delivery, particularly people who stammer.

---

## Current state of the UI

The entire app is a single screen (`CoachActivity`). There is no navigation, no onboarding, no settings.
The layout is a plain vertical `LinearLayout` with no visual design applied.

### What exists right now

```
┌──────────────────────────────────────┐
│ VoiceCoach                           │  ← bold, 28sp
│ Toastmasters Delivery Analysis       │  ← grey subtitle, 13sp
│                                      │
│ [status text line]                   │  ← tvStatus, single line, 14sp
│ [════════════ progress bar ══════]   │  ← horizontal, hidden until processing
│                                      │
│ [  Record 60s  ] [  Analyze File  ] │  ← two equal-width buttons, 56dp tall
│                                      │
│ ┌────────────────────────────────┐   │
│ │ Processing: 44s | Segments: 9  │   │
│ │ Avg pause: 620ms | Long: 1     │   │
│ │                                │   │
│ │ ━━━ SCORES (1–7) ━━━          │   │
│ │   volume         ████░░░  4/7  │   │
│ │     ↳ Noise-adjusted RMS: ...  │   │  ← shown only if score ≤ 4
│ │   pitch          █████░░  5/7  │   │
│ │   voice_quality  ██░░░░░  2/7  │   │
│ │     ↳ Avg energy fade: 0.71    │   │
│ │   fluency        ███░░░░  3/7  │   │
│ │     ↳ 7 fillers, 0.8/segment   │   │
│ │   rate           ████░░░  4/7  │   │
│ │     ↳ 98 WPM (optimal 120-165) │   │
│ │   vocal_variety  █████░░  5/7  │   │
│ │                                │   │
│ │ Priority: FLUENCY              │   │
│ │                                │   │
│ │ ━━━ SYNTHESIS ━━━             │   │
│ │ [2-3 sentence paragraph]       │   │
│ │                                │   │
│ │ ━━━ COACHING ━━━              │   │
│ │ [3-4 sentence paragraph]       │   │
│ │                                │   │
│ │ ━━━ EXERCISE ━━━              │   │
│ │ [one drill sentence]           │   │
│ │                                │   │
│ │ ━━━ FILLERS ━━━               │   │
│ │   "um" × 4                     │   │
│ │   "like" × 2                   │   │
│ │   "you know" × 1               │   │
│ │                                │   │
│ │ ━━━ TRANSCRIPT ━━━            │   │
│ │ [full speech text]             │   │
│ └────────────────────────────────┘   │
└──────────────────────────────────────┘
```

The report area is a single monospace `TextView` inside a `ScrollView`. Everything — scores, coaching, transcript — is one concatenated string rendered as plain text.

### Theme

- Material Components DayNight (supports light/dark)
- Primary color: purple (`#6200EE`)
- Secondary: teal (`#03DAC5`)
- No custom icons, no illustrations, no brand identity beyond the hardcoded title string

### What triggers state changes

| User action | What happens |
|---|---|
| Tap "Record 60s" | Both buttons disabled; progress bar appears; status line updates every few seconds with processing step name and 0–100% |
| Recording finishes (auto at 60s) | Pipeline runs; status shows step names like "Running VAD…", "Transcribing segment 3/9…", "Asking Gemma…" |
| Tap "Analyze File" | System file picker opens (audio/*); user picks file; same pipeline runs |
| Analysis done | Progress bar hides; status shows "✓ Report ready"; report renders in the text area |
| Error | Status shows "ERROR: [message]"; stack trace appears in report area |

---

## The data the pipeline produces

Every session produces a `CoachingReport` with these fields. This is the complete set of data available to the UI — the pipeline produces nothing else.

### Scalar session stats

| Field | Type | Example | What it means |
|---|---|---|---|
| `overallWpm` | Float | `112.0` | Words per minute across the whole session |
| `speechSegments` | Int | `9` | Number of VAD-detected speech segments |
| `avgPauseMs` | Long | `620` | Average pause between segments in ms |
| `longPauseCount` | Int | `1` | Pauses longer than 1 second |
| `processingMs` | Long | `44000` | Wall-clock time the pipeline took |

### Six dimension scores

`scores: Map<String, Int>` — each value is 1–7.

| Dimension key | What it measures | How it's computed |
|---|---|---|
| `volume` | Projection and loudness | Noise-floor-subtracted RMS of speech segments |
| `pitch` | Fundamental frequency richness | Median F0 via YIN algorithm; 0 if no voiced frames |
| `voice_quality` | Sentence-end energy drop | Ratio of first-half to second-half RMS within each segment |
| `fluency` | Speech flow, filler rate | Filler word count divided by segment count |
| `rate` | Words per minute | Distance from optimal 120–165 WPM range |
| `vocal_variety` | Pitch variation | Variance of per-frame F0 across voiced frames |

Scale: 1–3 = needs work · 4–5 = acceptable · 6–7 = strong

### Per-score "why" strings

`scoreReasons: Map<String, String>` — one string per dimension, always present.
Shown in the current UI only when score ≤ 4. Example values:

```
volume       → "Noise-adjusted RMS: 0.031 (threshold for good: 0.09)"
pitch        → "Median F0: 142Hz, variation: 38"
pitch        → "No voiced frames detected"   ← if monotone/consonant-heavy
voice_quality → "Avg energy fade: 0.71 (0=stable, 1=full drop-off)"
fluency      → "7 fillers, 0.8/segment"
rate         → "98 WPM (optimal: 120-165)"
vocal_variety → "Pitch variance: 22 (low=monotone, high=expressive)"
```

### Gemma coaching output

| Field | Type | Typical length |
|---|---|---|
| `priorityDimension` | String | One of the 6 dimension keys |
| `synthesis` | String | 2–3 sentences observing patterns |
| `coachingText` | String | 3–4 sentences of specific advice referencing the scores |
| `exercise` | String | One named drill from a fixed palette |

The coaching text always references the measured scores by number (e.g. "Your fluency scored 3/7"). The exercise is always one of six named Toastmasters drills (one per dimension).

### Fillers

`fillers: Map<String, Int>` — word or phrase → occurrence count.
Detected words: "um", "uh", "like", "you know", "so", "basically", "actually", "right", "okay", "hmm".
Can be empty if none detected.

### Per-sentence breakdown

`sentences: List<SentenceResult>` — one entry per VAD segment, in order.

| Field | Type | What it is |
|---|---|---|
| `index` | Int | 1-based sentence number |
| `text` | String | Transcribed words for this segment |
| `startMs` | Long | Start time in ms from start of audio |
| `endMs` | Long | End time in ms |
| `pauseBeforeMs` | Long | Silence gap before this segment (0 for first) |
| `pitchMean` | Float | Median F0 in Hz (0 if no voiced frames) |
| `pitchVar` | Float | F0 variance across voiced frames |
| `rms` | Float | Raw RMS amplitude (not noise-corrected) |
| `energyFade` | Float | 0–1; higher = more energy drop at sentence end |
| `wpm` | Float | Words per minute for this segment only |

`transcript: String` — the full concatenated text across all segments, plain string.

---

## Processing steps and timing

The pipeline runs sequentially on a background thread. Progress callbacks fire with a label string and a 0–100 percentage. The current UI shows the label in `tvStatus` and the percentage in a horizontal progress bar.

Approximate timing on Snapdragon 695 (mid-range 2022 chip):

| Step | Time |
|---|---|
| Recording | 60s (fixed) |
| VAD (Silero) | ~1s |
| Whisper ASR (per merged chunk, ~4–6 chunks for 60s speech) | ~4–6s per chunk |
| Pitch + RMS extraction | ~1s total |
| Gemma coaching call | ~8–15s (GPU) / ~25–40s (CPU fallback) |
| **Total end-to-end** | ~45–90s |

Progress label strings currently emitted (these are the raw strings from the pipeline):

```
"Loading models…"
"Recording… Xs remaining"
"Running VAD…"
"Transcribing segment N/M…"
"Extracting acoustic features…"
"Scoring delivery…"
"Asking Gemma for coaching…"
"Done"
```

---

## What the UI does NOT have (that UX may want to address)

These are factual gaps, listed without recommending a solution:

- **No recording state feedback** — the user has no visual indication that the mic is active during the 60s recording window (no waveform, no countdown, no pulsing indicator)
- **No score history** — each session is independent; there is no persistence, no previous session to compare against
- **No onboarding** — first launch drops the user directly onto the record screen with no explanation of what the dimensions mean or what 1–7 means in practice
- **No empty state for fillers** — if no fillers are detected, the FILLERS section simply does not appear; there is no positive feedback
- **No sharing** — the report cannot be exported, copied as formatted text, or shared
- **No way to replay audio** — the recorded audio is not saved; there is no playback
- **Dimension names are technical** — `voice_quality`, `vocal_variety`, `fluency` are pipeline keys, not user-facing labels. `voice_quality` in particular measures energy fade specifically, not a holistic voice quality
- **Score reasons always present but conditionally shown** — the "why" string exists for every dimension but is currently hidden when score > 4; whether to always show them is an open question
- **Transcript is unformatted** — it is one continuous block of text with no sentence breaks highlighted, no filler words called out inline
- **Error states show stack traces** — raw exception messages and stack traces are rendered directly in the report area

---

## Constraints the UI must respect

- **All processing is on-device** — no API calls, no loading spinners that resolve in milliseconds. The wait is real and unavoidable.
- **Gemma is the bottleneck** — the 8–40s Gemma call cannot be parallelised with anything else; it is the last step. There is no partial result to show before it completes.
- **Single-activity architecture** — the app currently has one `Activity` (`CoachActivity`). Navigation library and fragment backstack are not wired up.
- **No ViewModel / state management layer** — state is held directly in the Activity. A ViewModel refactor would be required before implementing e.g. screen rotation safety or multi-screen navigation.
- **Models are large** — Gemma 4 E2B is ~2GB on-device. The app checks three possible file paths for the model on startup. If not found, the Gemma call fails gracefully (scores still shown, coaching sections empty).
- **Android 7.0+ (minSdk 24)** — no modern Compose-only APIs. Views or Compose both work; Compose is available via the dependency if added.
- **Font: monospace** — the report `TextView` uses `android:fontFamily="monospace"`. This is intentional for the score bar alignment (`█░` characters). Any redesign of the score display needs to handle this.

---

## File locations

| File | What's in it |
|---|---|
| `app/src/main/java/com/voicecoach/ui/CoachActivity.kt` | The only Activity; contains `formatReport()` which builds the current monospace report string |
| `app/src/main/res/layout/activity_coach.xml` | The only production layout file |
| `app/src/main/res/values/themes.xml` | Material DayNight theme, purple/teal palette |
| `app/src/main/res/values/colors.xml` | Color definitions |
| `app/src/main/java/com/voicecoach/pipeline/VoiceAnalyzer.kt` | Pipeline; defines `CoachingReport` and `SentenceResult` data classes |

---

## Questions the handoff does not answer (decisions for UX to make)

- Should the 6 dimensions be shown as bars, rings, a radar chart, or a summary card?
- Should score reasons be visible at all times or only on demand (e.g. tap to expand)?
- Is the per-sentence breakdown (start/end time, WPM per sentence, pause before) worth surfacing, or is the aggregate report enough?
- Should fillers be highlighted inline in the transcript text, or kept as a separate count list?
- What does a good empty state look like for a first-time user?
- What should happen during the Gemma wait — is a skeleton screen appropriate, or does the user need a live sense of progress?
- Should the exercise be shown differently from the coaching text (card, button to "start drill", etc.)?
- Is the priority dimension (the one Gemma flags as most important) prominent enough, or should it anchor the whole report layout?
