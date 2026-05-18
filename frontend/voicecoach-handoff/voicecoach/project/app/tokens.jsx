// Design tokens for VoiceCoach
// Two themes: warm (default — paper/cream, editorial) and performance (dark, sport energy).
// Accent options layered on top.

const ACCENTS = {
  terracotta: { warm: '#b85b3c', performance: '#FF5B2E' },
  sage:       { warm: '#5a7a5e', performance: '#7EE787' },
  ink:        { warm: '#2a3a4a', performance: '#F4F5F7' },
};

const THEMES = {
  warm: {
    canvas:   '#e8dcc4',
    bg:       '#f3ece0',
    paper:    '#fbf6ec',
    paperAlt: '#f6efe1',
    ink:      '#1f1b16',
    inkSoft:  '#3a342c',
    muted:    '#847766',
    mutedSoft:'#a89e8c',
    hairline: '#e3d9c8',
    hairlineSoft: '#ede4d2',
    chip:     '#efe6d4',
    good:     '#5a7a5e',
    okay:     '#a8945c',
    warn:     '#c4854a',
    danger:   '#b85b3c',
    statusBarDark: false,
  },
  performance: {
    canvas:   '#08090B',
    bg:       '#0E1013',
    paper:    '#13161B',
    paperAlt: '#191C22',
    ink:      '#F4F5F7',
    inkSoft:  '#C8CBD2',
    muted:    '#7A7F8A',
    mutedSoft:'#4A4E57',
    hairline: '#23262D',
    hairlineSoft: '#1A1D23',
    chip:     '#1C1F26',
    good:     '#7EE787',
    okay:     '#E5C46B',
    warn:     '#FFA552',
    danger:   '#FF6363',
    statusBarDark: true,
  },
};

// Score (1–10) → semantic bucket → token name
function scoreValue(s) {
  const n = Number(s);
  if (!Number.isFinite(n)) return 0;
  return Math.max(0, Math.min(10, n));
}

function hasScore(s) {
  const n = Number(s);
  return Number.isFinite(n) && n > 0;
}

function displayScoreValue(s) {
  return scoreValue(s);  // Native 1-10 scale, no conversion needed
}

function formatDisplayScore(s, decimals = 0) {
  if (!hasScore(s)) return '—';
  return displayScoreValue(s).toFixed(decimals);
}

function formatScorePadded(s) {
  if (!hasScore(s)) return '--';
  return String(Math.round(scoreValue(s))).padStart(2, '0');
}

function normalizeDisplayScoreFractions(text) {
  if (text === null || text === undefined) return '';
  return String(text).replace(/\b(\d+(?:\.\d+)?)\s*\/\s*7\b/g, (_, rawScore) => {
    const n = Number(rawScore);
    if (!Number.isFinite(n)) return `${rawScore}/7`;
    return `${formatDisplayScore(n, 0)}/10`;
  });
}

function scoreBucket(s) {
  if (!hasScore(s)) return 'muted';
  if (s <= 3) return 'danger';
  if (s <= 5) return 'warn';
  if (s <= 7) return 'okay';
  return 'good';
}

function scoreLabel(s) {
  if (!hasScore(s)) return 'No score';
  if (s <= 3) return 'Worth working on';
  if (s <= 5) return 'Building';
  if (s <= 7) return 'Solid';
  return 'Strong';
}

// Get a fully-resolved theme + accent color object
function useTheme(themeName, accentName) {
  const t = THEMES[themeName] || THEMES.warm;
  const accent = (ACCENTS[accentName] || ACCENTS.terracotta)[themeName] || ACCENTS.terracotta.warm;
  return { ...t, accent };
}

// Type ramp: product display, UI text, and tabular data.
const TYPE = {
  display: '"Archivo", "Helvetica Neue", system-ui, sans-serif',
  sans:    '"IBM Plex Sans", system-ui, -apple-system, sans-serif',
  mono:    '"IBM Plex Mono", ui-monospace, "Cascadia Code", monospace',
};

const TYPE_DISPLAY_STYLE = {
  fontFamily: TYPE.display,
  fontWeight: 900,
  letterSpacing: '-0.02em',
};

Object.assign(window, {
  THEMES, ACCENTS, TYPE, TYPE_DISPLAY_STYLE, useTheme,
  scoreValue, hasScore, displayScoreValue, formatDisplayScore, formatScorePadded,
  normalizeDisplayScoreFractions, scoreBucket, scoreLabel,
});
