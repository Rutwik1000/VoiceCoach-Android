// Report screen — the main deliverable.

const { useState: useState2 } = React;

function buildShareText(report) {
  const scores = report.scores || {};
  const turnNum = String((report.index ?? 0) + 1).padStart(2, '0');
  const presentDims = DIMENSIONS.filter(d => Number(scores[d.key]) > 0);
  const avg = presentDims.length > 0
    ? Math.round(presentDims.reduce((s, d) => s + Number(scores[d.key]), 0) / presentDims.length)
    : null;
  const fmt = (key) => {
    const n = Number(scores[key]);
    return Number.isFinite(n) && n > 0 ? String(Math.round(n)).padStart(2, '0') : '--';
  };
  const label = (key) => {
    const n = Number(scores[key]);
    if (!Number.isFinite(n) || n <= 0) return '';
    if (n <= 3) return 'Building';
    if (n <= 5) return 'Solid';
    if (n <= 7) return 'Strong';
    return 'Peak';
  };
  const lines = [
    `VoiceCoach · Turn ${turnNum}`,
    '─────────────────────────',
    avg !== null ? `Score: ${String(avg).padStart(2, '0')}/10` : '',
    report.question ? `\n"${report.question}"` : '',
    '',
    'SCORES',
    ...DIMENSIONS.map(d => {
      const score = fmt(d.key);
      const lbl = label(d.key);
      return `  ${d.label.padEnd(14)} ${score}  ${lbl}`;
    }),
  ];
  if (report.synthesis || report.observations) {
    lines.push('', 'COACH SAYS', report.synthesis || report.observations);
  }
  if (report.exercise) {
    lines.push('', "TODAY'S DRILL", report.exercise);
  }
  lines.push('', '─────────────────────────');
  lines.push('Recorded with VoiceCoach');
  return lines.filter(l => l !== undefined).join('\n');
}

function formatReportDate(createdAtMs, durationSec) {
  const d = new Date(createdAtMs || Date.now());
  const now = new Date();
  const isToday = d.toDateString() === now.toDateString();
  const yesterday = new Date(now); yesterday.setDate(now.getDate() - 1);
  const isYesterday = d.toDateString() === yesterday.toDateString();
  const dayLabel = isToday ? 'Today' : isYesterday ? 'Yesterday'
    : d.toLocaleDateString('en-US', { month: 'short', day: 'numeric' });
  const time = d.toLocaleTimeString('en-US', { hour: 'numeric', minute: '2-digit' });
  const dur = Number(durationSec) > 0 ? ` · ${Math.round(Number(durationSec))}s` : '';
  return `${dayLabel}, ${time}${dur}`;
}

Screens.Report = function ReportScreen({
  theme,
  report,
  showReasonAlways,
  onBack,
  onNew,
  bottomActionLabel = 'DONE · RETURN HOME',
  onBottomAction,
}) {
  const [openIdx, setOpenIdx] = useState2(null);
  const [tab, setTab] = useState2('COACHING');
  const bottomAction = onBottomAction || onNew;

  report = report || {};

  // Early return for empty/silent recordings
  const sentencesArr = report.sentences || [];
  const transcriptStr = (report.transcript || '').trim();
  if (sentencesArr.length === 0 && transcriptStr.length === 0) {
    return (
      <div style={{ height: '100%', display: 'flex', flexDirection: 'column', background: theme.canvas }}>
        <div style={{ padding: '12px 20px 18px', borderBottom: `1px solid ${theme.hairline}` }}>
          <button onClick={onBack} style={{ background: 'transparent', border: 'none', cursor: 'pointer', padding: 4, display: 'flex', alignItems: 'center', gap: 6 }}>
            <Icon name="arrow-l" size={16} color={theme.muted}/>
            <span style={{ fontFamily: TYPE.mono, fontSize: 10, letterSpacing: 1.5, color: theme.muted, fontWeight: 500 }}>BACK</span>
          </button>
        </div>
        <div style={{ padding: 20, display: 'flex', flexDirection: 'column', gap: 16 }}>
          <Card theme={theme}>
            <div style={{ ...TYPE_DISPLAY_STYLE, fontSize: 22, color: theme.ink, marginBottom: 8 }}>NO SPEECH DETECTED</div>
            <div style={{ fontFamily: TYPE.sans, fontSize: 14, lineHeight: 1.5, color: theme.inkSoft }}>
              We couldn't find any speech in this recording. Try speaking louder, moving closer to the mic, or recording in a quieter room.
            </div>
          </Card>
          <Button theme={theme} variant="ghost" onClick={bottomAction}>DONE · RETURN HOME</Button>
        </div>
      </div>
    );
  }

  const scores = report.scores || {};
  const scoreReasons = report.scoreReasons || {};
  const scoreConfidences = report.scoreConfidences || {};
  const priorityDim = DIMENSIONS.find(d => d.key === report.priorityDimension) || DIMENSIONS.find(d => hasScore(scores[d.key])) || DIMENSIONS[0];
  const turnTitle = report.question || report.topic || report.title || 'CoachTalk turn';
  const turnNumber = (report.index ?? 0) + 1;
  const measuredScores = DIMENSIONS.map(d => scoreValue(scores[d.key])).filter(n => n > 0);
  const avgNumber = measuredScores.length
    ? measuredScores.reduce((a, b) => a + b, 0) / measuredScores.length
    : 0;

  return (
    <div style={{ height: '100%', display: 'flex', flexDirection: 'column', background: theme.canvas }}>
      {/* Header */}
      <div style={{ padding: '12px 20px 18px', borderBottom: `1px solid ${theme.hairline}`, flexShrink: 0 }}>
        <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', marginBottom: 14, minHeight: 32 }}>
          <button onClick={onBack} style={{ background: 'transparent', border: 'none', cursor: 'pointer', padding: 4, display: 'flex', alignItems: 'center', gap: 6 }}>
            <Icon name="arrow-l" size={16} color={theme.muted}/>
            <span style={{ fontFamily: TYPE.mono, fontSize: 10, letterSpacing: 1.5, color: theme.muted, fontWeight: 500 }}>BACK</span>
          </button>
          <span style={{ fontFamily: TYPE.mono, fontSize: 10, letterSpacing: 1.6, color: theme.muted, fontWeight: 500 }}>
            TURN {String(turnNumber).padStart(2,'0')}
          </span>
          <button onClick={() => window.VoiceCoachAndroid && window.VoiceCoachAndroid.share(buildShareText(report))}
            style={{ background: 'transparent', border: 'none', cursor: 'pointer', padding: 4, display: 'flex', alignItems: 'center', gap: 6 }}>
            <span style={{ fontFamily: TYPE.mono, fontSize: 10, letterSpacing: 1.5, color: theme.muted, fontWeight: 500 }}>SHARE</span>
            <Icon name="share" size={16} color={theme.muted}/>
          </button>
        </div>
        <div style={{ fontFamily: TYPE.sans, fontSize: 17, fontWeight: 500, color: theme.ink, lineHeight: 1.35, textWrap: 'pretty' }}>
          {turnTitle}
        </div>
      </div>

      {/* Underline tabs */}
      <Tabs theme={theme} tabs={['COACHING', 'SCORES', 'TRANSCRIPT']} active={tab} onChange={setTab}/>

      <div style={{ flex: 1, overflow: 'auto' }}>
        {/* ── COACHING tab ── */}
        {tab === 'COACHING' && (
          <div>
            <SectionLabel theme={theme} style={{ padding: '24px 20px 12px' }}>OBSERVATIONS</SectionLabel>
            <div style={{ padding: '0 20px 28px', fontFamily: TYPE.sans, fontSize: 15, lineHeight: 1.55, color: theme.inkSoft, textWrap: 'pretty' }}>
              {normalizeDisplayScoreFractions(report.synthesis || report.observations)}
            </div>

            <SectionLabel theme={theme} style={{ padding: '0 20px 12px' }}>RECOMMENDATION</SectionLabel>
            <div style={{ padding: '0 20px 28px', fontFamily: TYPE.sans, fontSize: 15, lineHeight: 1.55, color: theme.inkSoft, textWrap: 'pretty' }}>
              {normalizeDisplayScoreFractions(report.coachingText || report.recommendation)}
            </div>

            <SectionLabel theme={theme} accent style={{ padding: '0 20px 12px' }}>↳ TODAY'S DRILL</SectionLabel>
            <div style={{ padding: '0 20px 28px' }}>
              <Card theme={theme} accent>
                <div style={{ display: 'flex', alignItems: 'baseline', justifyContent: 'space-between', marginBottom: 14 }}>
                  <span style={{ fontFamily: TYPE.mono, fontSize: 10, letterSpacing: 1.5, color: theme.accent, fontWeight: 600 }}>
                    FOCUS · {priorityDim.label.toUpperCase()}
                  </span>
                  <span style={{ fontFamily: TYPE.mono, fontSize: 10, letterSpacing: 1.2, color: theme.muted }}>{'< 5 MIN'}</span>
                </div>
                <div style={{ fontFamily: TYPE.sans, fontSize: 17, lineHeight: 1.4, color: theme.ink, fontWeight: 500, textWrap: 'pretty' }}>
                  {normalizeDisplayScoreFractions(report.exercise)}
                </div>
              </Card>
            </div>
          </div>
        )}

        {/* ── SCORES tab ── */}
        {tab === 'SCORES' && (
          <div>
            <div style={{ display: 'flex', flexDirection: 'column', alignItems: 'center', padding: '24px 0 20px' }}>
              <HeroRing theme={theme} value={avgNumber} size={208} stroke={8} sublabel="TURN AVERAGE"/>
            </div>
            <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', padding: '0 20px 14px' }}>
              <span style={{ fontFamily: TYPE.mono, fontSize: 10, letterSpacing: 1.8, color: theme.muted, fontWeight: 500 }}>
                6 DIMENSIONS · TAP FOR DETAIL
              </span>
              <span style={{ fontFamily: TYPE.mono, fontSize: 10, letterSpacing: 1.4, color: theme.muted }}>1–10</span>
            </div>
            <div style={{ borderTop: `1px solid ${theme.hairline}` }}>
              {DIMENSIONS.map((dim, i) => (
                <ScoreBar key={dim.key}
                  dimensionName={dim.label.toUpperCase()}
                  score={scores[dim.key]}
                  confidence={scoreConfidences[dim.key]}
                  reason={dim.info.meaning}
                  theme={theme}
                  showReason={openIdx === i}
                  onClick={() => { window.triggerHaptic?.('light'); setOpenIdx(openIdx === i ? null : i); }}
                />
              ))}
            </div>
            <div style={{ padding: '20px', fontFamily: TYPE.mono, fontSize: 9.5, fontWeight: 500, color: theme.muted, letterSpacing: 1, lineHeight: 1.7 }}>
              STATUS COLOR REFLECTS SCORE BUCKET.<br/>
              LOW CONFIDENCE = THE RECORDING WAS TOO SHORT OR NOISY<br/>
              FOR A RELIABLE MEASUREMENT ON THAT DIMENSION.
            </div>
          </div>
        )}

        {/* ── TRANSCRIPT tab ── */}
        {tab === 'TRANSCRIPT' && (
          <TranscriptView report={report} theme={theme}/>
        )}
      </div>

      {/* Footer — pinned to bottom outside scrollable area */}
      <div style={{ padding: '12px 20px 32px', flexShrink: 0, borderTop: `1px solid ${theme.hairline}` }}>
        <Button theme={theme} variant="ghost" onClick={bottomAction}>{bottomActionLabel}</Button>
      </div>
    </div>
  );
};

function numberOrNull(value) {
  const n = Number(value);
  return Number.isFinite(n) ? n : null;
}

function formatCount(value) {
  const n = numberOrNull(value);
  return n === null ? '—' : String(Math.round(n));
}

function formatScore(value) {
  const n = numberOrNull(value);
  return n === null ? '—' : formatDisplayScore(n, 0);
}

function formatWpm(value) {
  const n = numberOrNull(value);
  return n === null || n <= 0 ? '—' : String(Math.round(n));
}

function formatPause(value) {
  const n = numberOrNull(value);
  return n === null || n < 0 ? '—' : `${(n / 1000).toFixed(1)}s`;
}

function Stat({ theme, label, value }) {
  return (
    <div style={{
      display: 'grid', gridTemplateColumns: 'minmax(0, 1fr) auto',
      alignItems: 'baseline', gap: 8, minWidth: 0,
    }}>
      <span style={{
        fontFamily: TYPE.sans, fontSize: 11, color: theme.muted, letterSpacing: 0.4,
        textTransform: 'uppercase', whiteSpace: 'nowrap', overflow: 'hidden', textOverflow: 'ellipsis',
      }}>
        {label}
      </span>
      <span style={{
        fontFamily: TYPE.display, fontSize: 16, color: theme.ink, whiteSpace: 'nowrap',
        overflow: 'hidden', textOverflow: 'ellipsis', maxWidth: 92, textAlign: 'right',
      }}>
        {value}
      </span>
    </div>
  );
}

// ─── Transcript view with sentence-level expand + filler highlighting ────
function escapeRegexForWords(value) {
  return String(value).replace(/[.*+?^${}()|[\]\\]/g, '\\$&').replace(/\s+/g, '\\s+');
}

function formatRelativeTimestamp(ms) {
  const totalSeconds = Math.max(0, Math.floor((Number(ms) || 0) / 1000));
  const minutes = Math.floor(totalSeconds / 60);
  const seconds = totalSeconds % 60;
  return `${minutes}:${String(seconds).padStart(2, '0')}`;
}

const FILLER_FALLBACK_SOURCE = '\\b(um|uh|hmm|you know)\\b';

function TranscriptView({ report, theme }) {
  report = report || {};
  const fillers = report.fillers || {};
  const sentences = Array.isArray(report.sentences) ? report.sentences : [];
  const fillerKeys = Object.keys(fillers).filter(Boolean);
  const fillerPattern = fillerKeys.length > 0
    ? new RegExp(`\\b(${fillerKeys.map(escapeRegexForWords).join('|')})\\b`, 'gi')
    : null;

  let displayFillers = fillers;
  if (fillerKeys.length === 0 && sentences.length > 0) {
    const tally = {};
    const allText = sentences.map(s => s.text || '').join(' ');
    const fb = new RegExp(FILLER_FALLBACK_SOURCE, 'gi');
    let m;
    while ((m = fb.exec(allText)) !== null) {
      const k = m[0].toLowerCase();
      tally[k] = (tally[k] || 0) + 1;
    }
    displayFillers = tally;
  }
  const displayFillerKeys = Object.keys(displayFillers).filter(Boolean);

  const renderText = (text) => {
    text = String(text || '');
    const pattern = fillerPattern || new RegExp(FILLER_FALLBACK_SOURCE, 'gi');
    const parts = [];
    let lastIdx = 0;
    let m;
    pattern.lastIndex = 0;
    while ((m = pattern.exec(text)) !== null) {
      if (!m[0]) { pattern.lastIndex += 1; continue; }
      if (m.index > lastIdx) parts.push({ t: text.slice(lastIdx, m.index), f: false });
      parts.push({ t: m[0], f: true });
      lastIdx = m.index + m[0].length;
    }
    if (lastIdx < text.length) parts.push({ t: text.slice(lastIdx), f: false });
    return parts.map((p, i) => p.f
      ? <span key={i} style={{
          color: theme.warn, textDecoration: 'underline', textDecorationColor: theme.warn,
          textDecorationThickness: 2, textUnderlineOffset: 4, fontWeight: 500,
        }}>{p.t}</span>
      : <span key={i}>{p.t}</span>
    );
  };

  return (
    <div style={{ display: 'flex', flexDirection: 'column', gap: 10 }}>
      {/* Filler chips */}
      {displayFillerKeys.length > 0 && (
        <Card theme={theme} soft padded={false} style={{ padding: '14px 16px' }}>
          <div style={{ fontFamily: TYPE.sans, fontSize: 11, color: theme.muted, letterSpacing: 0.8, textTransform: 'uppercase', marginBottom: 10 }}>
            Fillers · {Object.values(displayFillers).reduce((a,b)=>a + (Number(b) || 0),0)} total
          </div>
          <div style={{ display: 'flex', flexWrap: 'wrap', gap: 6 }}>
            {Object.entries(displayFillers).map(([word, n]) => (
              <Pill key={word} theme={theme} tone="neutral">
                "{word}" <span style={{ color: theme.muted }}>×{n}</span>
              </Pill>
            ))}
          </div>
        </Card>
      )}

      {/* Sentence-by-sentence */}
      <Card theme={theme}>
        {sentences.length === 0 && (
          <div style={{ fontFamily: TYPE.display, fontSize: 16, lineHeight: 1.5, color: theme.ink }}>
            {renderText(report.transcript || 'No transcript was returned for this run.')}
          </div>
        )}
        {sentences.map((s, i) => {
          const startMs = numberOrNull(s.startMs) || 0;
          return (
            <div key={i} style={{
              padding: '12px 0',
              borderBottom: i < sentences.length - 1 ? `1px solid ${theme.hairlineSoft}` : 'none',
            }}>
              <div style={{ display: 'flex', gap: 10, alignItems: 'flex-start' }}>
                <div style={{
                  fontFamily: TYPE.mono, fontSize: 11, color: theme.mutedSoft,
                  width: 36, paddingTop: 4, flexShrink: 0,
                }}>
                  {formatRelativeTimestamp(startMs)}
                </div>
                <div style={{
                  flex: 1, fontFamily: TYPE.display, fontSize: 16, lineHeight: 1.5,
                  color: theme.ink,
                }}>
                  {renderText(s.text)}
                </div>
              </div>
            </div>
          );
        })}
      </Card>
    </div>
  );
}

function MiniStat({ theme, label, value, tone }) {
  const c = tone ? theme[tone] : theme.ink;
  return (
    <div>
      <div style={{ color: theme.muted, letterSpacing: 0.5, textTransform: 'uppercase', fontSize: 9 }}>{label}</div>
      <div style={{ color: c, fontFamily: TYPE.mono, fontSize: 12, marginTop: 2 }}>{value}</div>
    </div>
  );
}

Object.assign(window, { TranscriptView, MiniStat, Stat });
