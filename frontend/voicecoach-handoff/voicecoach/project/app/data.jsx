// Mock CoachingReport — mirrors the pipeline output shape exactly.
// One coherent narrative: 60s career-change pitch, low voice quality, some fillers.

const MOCK_REPORT = {
  overallWpm: 112,
  speechSegments: 8,
  avgPauseMs: 620,
  longPauseCount: 1,
  processingMs: 44000,

  scores: {
    projection:    4,
    continuity:    5,
    voice_quality: 2,
    fluency:       3,
    rate:          4,
    vocal_variety: 5,
  },

  scoreReasons: {
    projection:    'Alpha ratio -14.2 dB — below the -9 dB threshold for confident vocal projection.',
    continuity:    'Speech stayed continuous through most of the session, with only one long pause.',
    voice_quality: 'Energy fades to 71% by sentence end on average. Listeners lose your last words.',
    fluency:       '7 fillers across 8 segments — roughly one per sentence.',
    rate:          '112 WPM, just under the 120–165 conversational range.',
    vocal_variety: 'Pitch IQR 38 Hz across voiced frames - expressive without sounding theatrical.',
  },

  priorityDimension: 'voice_quality',
  synthesis: 'Your delivery has a steady core — pitch and variety are working for you. The pattern that keeps showing up is energy: every sentence starts strong, then loses 30% of its volume by the time you reach the period.',
  coachingText: 'Work on landing your sentences. Your voice quality scored 3/10 because the second half of each phrase drops sharply. Pick three sentences from your transcript and read them aloud, deliberately pushing more breath into the last word than the first. Your flow (4/10) will follow once voice quality improves - fillers tend to fill the spaces where energy gives up.',
  exercise: 'Toastmasters drill: The Last Word. Read any paragraph aloud three times, ending each sentence at louder volume than you started. Record one attempt and listen back.',

  fillers: {
    'um':       4,
    'like':     2,
    'you know': 1,
  },

  sentences: [
    { index: 1, text: "Hi everyone, um, I want to tell you about why I'm switching careers.",
      startMs: 0, endMs: 7200, pauseBeforeMs: 0, pitchMean: 148, pitchVar: 42, rms: 0.084, energyFade: 0.62, wpm: 108 },
    { index: 2, text: "For ten years I worked in finance, and, like, it paid the bills, you know.",
      startMs: 8100, endMs: 16400, pauseBeforeMs: 900, pitchMean: 151, pitchVar: 38, rms: 0.078, energyFade: 0.74, wpm: 116 },
    { index: 3, text: "But lately something has been pulling me toward design.",
      startMs: 17200, endMs: 22100, pauseBeforeMs: 800, pitchMean: 138, pitchVar: 31, rms: 0.071, energyFade: 0.81, wpm: 98 },
    { index: 4, text: "I started taking a course on weekends, just to see if it would stick.",
      startMs: 23000, endMs: 32400, pauseBeforeMs: 900, pitchMean: 144, pitchVar: 40, rms: 0.066, energyFade: 0.69, wpm: 104 },
    { index: 5, text: "And, um, it has — really stuck.",
      startMs: 33800, endMs: 40200, pauseBeforeMs: 1400, pitchMean: 156, pitchVar: 52, rms: 0.069, energyFade: 0.58, wpm: 88 },
    { index: 6, text: "Last month I shipped my first portfolio piece, and people responded.",
      startMs: 41100, endMs: 49000, pauseBeforeMs: 900, pitchMean: 147, pitchVar: 44, rms: 0.072, energyFade: 0.76, wpm: 122 },
    { index: 7, text: "So I'm doing it. I'm going full time on this.",
      startMs: 49900, endMs: 56200, pauseBeforeMs: 900, pitchMean: 152, pitchVar: 47, rms: 0.075, energyFade: 0.65, wpm: 124 },
    { index: 8, text: "Wish me luck.",
      startMs: 57000, endMs: 60000, pauseBeforeMs: 800, pitchMean: 134, pitchVar: 28, rms: 0.058, energyFade: 0.85, wpm: 80 },
  ],

  transcript: "Hi everyone, um, I want to tell you about why I'm switching careers. For ten years I worked in finance, and, like, it paid the bills, you know. But lately something has been pulling me toward design. I started taking a course on weekends, just to see if it would stick. And, um, it has — really stuck. Last month I shipped my first portfolio piece, and people responded. So I'm doing it. I'm going full time on this. Wish me luck.",
};

// Friendlier user-facing labels and compact info-button copy for the 6 pipeline dimensions.
const DIMENSIONS = [
  {
    key: 'projection',
    label: 'Projection',
    blurb: 'Does your voice carry with clarity?',
    info: {
      question: 'Does your voice carry with clarity?',
      meaning: 'Checks if your voice projects with formant energy, not just loudness.',
      measures: 'Spectral balance between low and high frequency energy.',
      misses: 'It does not measure absolute loudness or distance from mic.',
      improve: 'Use steady breath support and open your mouth more.',
    },
  },
  {
    key: 'continuity',
    label: 'Continuity',
    blurb: 'Do you balance speech with natural pauses?',
    info: {
      question: 'Do you balance speech with natural pauses?',
      meaning: 'Checks if you maintain a good rhythm of speaking and breathing pauses.',
      measures: 'Speech-to-silence ratio — best at 78-88% speech.',
      misses: 'It does not distinguish deliberate pauses from hesitation.',
      improve: 'Finish one thought before taking a long pause.',
    },
  },
  {
    key: 'voice_quality',
    label: 'Voice Quality',
    blurb: 'Does your voice sound steady and supported?',
    info: {
      question: 'Does your voice sound steady and supported?',
      meaning: 'Checks if your voice fades or weakens at the end.',
      measures: 'Vocal steadiness through sentences.',
      misses: 'It does not judge accent or pronunciation.',
      improve: 'Keep breath support through the full sentence.',
    },
  },
  {
    key: 'fluency',
    label: 'Flow',
    blurb: 'Do your words come out smoothly?',
    info: {
      question: 'Do your words come out smoothly?',
      meaning: 'Checks fillers and stop-start moments.',
      measures: 'Fillers, long gaps, and hesitation.',
      misses: 'It does not mean your ideas are bad.',
      improve: 'Pause silently instead of saying um or uh.',
    },
  },
  {
    key: 'rate',
    label: 'Speaking Rate',
    blurb: 'Can people understand each word, or are the words too fast?',
    info: {
      question: 'Can people understand each word, or are the words too fast?',
      meaning: 'Checks if your words are coming too fast or too slow.',
      measures: 'Word speed while you are actively speaking.',
      misses: 'It does not include long pauses. Flow and Continuity cover those.',
      improve: 'Slow down slightly and make key words clear.',
    },
  },
  {
    key: 'vocal_variety',
    label: 'Vocal Variety',
    blurb: 'Does your voice sound alive, or too flat?',
    info: {
      question: 'Does your voice sound alive, or too flat?',
      meaning: 'Checks if your pitch changes naturally.',
      measures: 'Up-and-down movement in your voice.',
      misses: 'You do not need to sound dramatic.',
      improve: 'Stress important words and vary sentence endings.',
    },
  },
];

// Past sessions (history)
const MOCK_HISTORY = [
  { id: 's4', date: 'Today, 9:24', topic: 'Practice answer',  duration: '60s', avg: 3.8, top: 'Vocal Variety', low: 'Voice Quality', current: true },
  { id: 's3', date: 'Yesterday',   topic: 'Daily standup rehearse', duration: '60s', avg: 3.5, top: 'Speaking Rate', low: 'Flow' },
  { id: 's2', date: 'Mon, 6 May',  topic: 'Toastmasters Table Topics', duration: '58s', avg: 3.2, top: 'Vocal Variety', low: 'Voice Quality' },
  { id: 's1', date: 'Sun, 5 May',  topic: 'First session',        duration: '60s', avg: 2.7, top: 'Vocal Variety', low: 'Voice Quality' },
];

// Pipeline progress steps — translated from raw labels into user-friendly copy
const PROGRESS_STEPS = [
  { raw: 'Loading models…',                 friendly: 'Waking up the coach',     icon: 'spark' },
  { raw: 'Running VAD…',                    friendly: 'Listening back',           icon: 'ear'   },
  { raw: 'Transcribing segment…',           friendly: 'Reading what you said',    icon: 'pen'   },
  { raw: 'Extracting acoustic features…',   friendly: 'Measuring speaking rate and pitch', icon: 'wave'  },
  { raw: 'Scoring delivery…',               friendly: 'Scoring the six',          icon: 'compass' },
  { raw: 'Asking Gemma for coaching…',      friendly: 'Writing your notes',       icon: 'quill' },
];

Object.assign(window, { MOCK_REPORT, DIMENSIONS, MOCK_HISTORY, PROGRESS_STEPS });
