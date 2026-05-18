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

Screens.Report = function ReportScreen({ theme, report, viz, showReasonAlways, onBack, onNew }) {
  const [openIdx, setOpenIdx] = useState2(null);
  const [tab, setTab] = useState2('coach'); // coach | data | transcript

  report = report || {};

  // Early return for empty/silent recordings
  const sentencesArr = report.sentences || [];
  const transcriptStr = (report.transcript || '').trim();
  if (sentencesArr.length === 0 && transcriptStr.length === 0) {
    return (
      <div style={{ height: '100%', display: 'flex', flexDirection: 'column', background: theme.bg }}>
        <div style={{
          padding: '12px 16px', display: 'flex', alignItems: 'center', gap: 8,
          borderBottom: `1px solid ${theme.hairlineSoft}`,
        }}>
          <button onClick={onBack} style={{
            background: 'none', border: 'none', cursor: 'pointer',
            color: theme.inkSoft, padding: 12,
          }}><Icon name="arrow-l" size={20}/></button>
          <div style={{ flex: 1, fontFamily: TYPE.sans, fontSize: 13, color: theme.muted }}>
            {formatReportDate(report.createdAtMs, report.durationSec)}
          </div>
        </div>
        <div style={{ padding: 20, display: 'flex', flexDirection: 'column', gap: 16 }}>
          <Card theme={theme}>
            <div style={{ fontFamily: TYPE.display, fontSize: 22, color: theme.ink, marginBottom: 8 }}>
              No speech detected
            </div>
            <div style={{ fontFamily: TYPE.sans, fontSize: 14, lineHeight: 1.5, color: theme.inkSoft }}>
              We couldn't find any speech in this recording. Try speaking louder, moving closer to the mic,
              or recording in a quieter room.
            </div>
          </Card>
          <button onClick={onNew} style={{
            width: '100%', padding: '14px', borderRadius: 999,
            background: theme.ink, color: theme.paper, border: 'none',
            cursor: 'pointer', fontFamily: TYPE.sans, fontSize: 14, fontWeight: 600,
            display: 'flex', alignItems: 'center', justifyContent: 'center', gap: 8,
          }}>
            <Icon name="mic" size={16} color={theme.paper}/> Try again
          </button>
        </div>
      </div>
    );
  }

  const scores = report.scores || {};
  const scoreReasons = report.scoreReasons || {};
  const priorityDim = DIMENSIONS.find(d => d.key === report.priorityDimension) || DIMENSIONS.find(d => hasScore(scores[d.key])) || DIMENSIONS[0];
  const priorityScore = scores[priorityDim.key];
  const measuredScores = DIMENSIONS.map(d => scoreValue(scores[d.key])).filter(n => n > 0);
  const avgNumber = measuredScores.length
    ? measuredScores.reduce((a, b) => a + b, 0) / measuredScores.length
    : 0;
  const avg = avgNumber > 0 ? formatDisplayScore(avgNumber, 1) : '—';

  // Headline phrase from average
  const headline =
    avgNumber >= 7.5 ? 'Strong run.' :
    avgNumber >= 6.0 ? 'Solid run.' :
    avgNumber >= 4.5 ? 'A real foundation.' :
    avgNumber >= 3.0 ? 'A working draft.' :
                 'Brave first pass.';

  return (
    <div style={{ height: '100%', display: 'flex', flexDirection: 'column', background: theme.bg }}>
      {/* Top bar */}
      <div style={{
        padding: '12px 16px', display: 'flex', alignItems: 'center', gap: 8,
        borderBottom: `1px solid ${theme.hairlineSoft}`,
      }}>
        <button onClick={onBack} style={{
          background: 'none', border: 'none', cursor: 'pointer',
          color: theme.inkSoft, padding: 6,
        }}><Icon name="arrow-l" size={22}/></button>
        <div style={{ flex: 1, fontFamily: TYPE.sans, fontSize: 13, color: theme.muted }}>
          {formatReportDate(report.createdAtMs, report.durationSec)}
        </div>
        <button onClick={() => {
          if (window.VoiceCoachAndroid) window.VoiceCoachAndroid.share(buildShareText(report));
        }} style={{
          background: 'none', border: 'none', cursor: 'pointer',
          color: theme.inkSoft, padding: 6,
        }}><Icon name="share" size={20}/></button>
      </div>

      <div style={{ flex: 1, overflowY: 'auto' }}>
        {/* HERO */}
        <div style={{ padding: '24px 20px 8px' }}>
          <div style={{
            fontFamily: TYPE.sans, fontSize: 11, color: theme.muted,
            letterSpacing: 1.5, textTransform: 'uppercase', marginBottom: 8,
          }}>Career change pitch</div>
          <div style={{
            fontFamily: TYPE.display, fontSize: 36, color: theme.ink,
            lineHeight: 1.05, letterSpacing: -0.6, marginBottom: 16,
          }}>
            {headline}<br/>
            <span style={{ color: theme.muted }}>One thing to land on.</span>
          </div>

          {/* Radar + summary stats */}
          {(viz === 'radar' || viz === 'mixed') && (
            <div style={{
              display: 'flex', alignItems: 'center', gap: 12,
              background: theme.paper, border: `1px solid ${theme.hairline}`,
              borderRadius: 16, padding: '14px 16px', marginBottom: 16,
            }}>
              <ScoreRadar scores={scores} theme={theme} size={156} showLabels={false}/>
              <div style={{ flex: 1, display: 'flex', flexDirection: 'column', gap: 10 }}>
                <div>
                  <div style={{ fontFamily: TYPE.display, fontSize: 32, color: theme.ink, lineHeight: 1 }}>
                    {avg}<span style={{ color: theme.muted, fontSize: 16 }}>/10</span>
                  </div>
                  <div style={{ fontFamily: TYPE.sans, fontSize: 11, color: theme.muted, letterSpacing: 0.6, textTransform: 'uppercase' }}>
                    Overall
                  </div>
                </div>
                <div style={{ display: 'flex', flexDirection: 'column', gap: 4 }}>
                  <Stat theme={theme} label="WPM" value={formatWpm(report.overallWpm)}/>
                  <Stat theme={theme} label="Pauses" value={formatPause(report.avgPauseMs)}/>
                  <Stat theme={theme} label="Segments" value={formatCount(report.speechSegments)}/>
                </div>
              </div>
            </div>
          )}
        </div>

        {/* Priority callout */}
        <div style={{ padding: '0 20px 18px' }}>
          <div style={{
            background: theme.accent, borderRadius: 16,
            padding: '18px 18px 20px', color: theme.paper,
          }}>
            <div style={{
              display: 'flex', alignItems: 'center', gap: 6, marginBottom: 10,
              fontFamily: TYPE.sans, fontSize: 11, letterSpacing: 1.2, textTransform: 'uppercase', opacity: 0.8,
            }}>
              <Icon name="compass" size={14} stroke={1.8}/> One thing
            </div>
            <div style={{
              fontFamily: TYPE.display, fontSize: 26, lineHeight: 1.15, marginBottom: 8,
            }}>
              Land your sentences.
            </div>
            <div style={{ fontFamily: TYPE.sans, fontSize: 13, lineHeight: 1.5, opacity: 0.92 }}>
              {priorityDim.label} scored <strong>{formatScore(priorityScore)}/10</strong> — your second halves drop off. The other five are working for you.
            </div>
          </div>
        </div>

        {/* Tab pills */}
        <div style={{
          padding: '0 20px 12px', display: 'flex', gap: 6,
        }}>
          {[
            { id: 'coach', label: 'Coaching' },
            { id: 'data', label: 'Scores' },
            { id: 'transcript', label: 'Transcript' },
          ].map(t => (
            <button key={t.id} onClick={() => setTab(t.id)} style={{
              flex: 1, padding: '10px 0', borderRadius: 10,
              border: `1px solid ${tab === t.id ? theme.ink : theme.hairline}`,
              background: tab === t.id ? theme.ink : 'transparent',
              color: tab === t.id ? theme.paper : theme.inkSoft,
              fontFamily: TYPE.sans, fontSize: 13, fontWeight: 500,
              cursor: 'pointer',
            }}>{t.label}</button>
          ))}
        </div>

        {/* TAB CONTENT */}
        <div style={{ padding: '4px 20px 28px' }}>
          {tab === 'coach' && (
            <div style={{ display: 'flex', flexDirection: 'column', gap: 14 }}>
              {/* Synthesis */}
              <Card theme={theme} soft>
                <div style={{ fontFamily: TYPE.sans, fontSize: 11, color: theme.muted, letterSpacing: 0.8, textTransform: 'uppercase', marginBottom: 10 }}>
                  What I noticed
                </div>
                <div style={{ fontFamily: TYPE.display, fontSize: 17, color: theme.ink, lineHeight: 1.5 }}>
                  {normalizeDisplayScoreFractions(report.synthesis)}
                </div>
              </Card>

              {/* Coaching */}
              <Card theme={theme}>
                <div style={{ fontFamily: TYPE.sans, fontSize: 11, color: theme.muted, letterSpacing: 0.8, textTransform: 'uppercase', marginBottom: 10 }}>
                  How to work it
                </div>
                <div style={{ fontFamily: TYPE.sans, fontSize: 14, color: theme.inkSoft, lineHeight: 1.6 }}>
                  {normalizeDisplayScoreFractions(report.coachingText)}
                </div>
              </Card>

              {/* Exercise */}
              <Card theme={theme} style={{
                borderColor: theme.accent,
                borderWidth: 1,
                borderStyle: 'solid',
                background: 'transparent',
              }}>
                <div style={{ display: 'flex', alignItems: 'center', gap: 8, marginBottom: 8 }}>
                  <Icon name="flame" size={16} color={theme.accent}/>
                  <div style={{ fontFamily: TYPE.sans, fontSize: 11, color: theme.accent, letterSpacing: 0.8, textTransform: 'uppercase', fontWeight: 600 }}>
                    Today's drill
                  </div>
                </div>
                <div style={{ fontFamily: TYPE.display, fontSize: 19, color: theme.ink, lineHeight: 1.4 }}>
                  {normalizeDisplayScoreFractions(report.exercise)}
                </div>
                {/* Reintroduce a guided drill flow only when there is real behavior behind it. */}
              </Card>
            </div>
          )}

          {tab === 'data' && (
            <Card theme={theme}>
              {DIMENSIONS.map((dim, i) => (
                <ScoreRow key={dim.key}
                  dim={dim}
                  score={scores[dim.key]}
                  reason={scoreReasons[dim.key]}
                  theme={theme}
                  viz={viz === 'rings' ? 'ring' : 'bar'}
                  expanded={openIdx === i}
                  showReasonAlways={showReasonAlways}
                  onToggle={() => setOpenIdx(openIdx === i ? null : i)}
                />
              ))}
              <div style={{
                marginTop: 12, paddingTop: 12,
                borderTop: `1px solid ${theme.hairlineSoft}`,
                display: 'flex', justifyContent: 'space-between',
                fontFamily: TYPE.sans, fontSize: 11, color: theme.muted, letterSpacing: 0.5,
              }}>
                <span>1–3 needs work · 4–5 building · 6–7 solid · 8–10 strong</span>
              </div>
            </Card>
          )}

          {tab === 'transcript' && (
            <TranscriptView report={report} theme={theme}/>
          )}
        </div>

        {/* Bottom action */}
        <div style={{ padding: '0 20px 80px' }}>
          <button onClick={onNew} style={{
            width: '100%', padding: '14px', borderRadius: 999,
            background: theme.ink, color: theme.paper, border: 'none',
            cursor: 'pointer', fontFamily: TYPE.sans, fontSize: 14, fontWeight: 600,
            display: 'flex', alignItems: 'center', justifyContent: 'center', gap: 8,
          }}>
            <Icon name="mic" size={16} color={theme.paper}/> Record another
          </button>
        </div>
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

function TranscriptView({ report, theme }) {
  const [openSentence, setOpenSentence] = useState2(null);
  report = report || {};
  const fillers = report.fillers || {};
  const sentences = Array.isArray(report.sentences) ? report.sentences : [];
  const fillerKeys = Object.keys(fillers).filter(Boolean);
  const fillerPattern = fillerKeys.length > 0
    ? new RegExp(`\\b(${fillerKeys.map(escapeRegexForWords).join('|')})\\b`, 'gi')
    : null;

  const renderText = (text) => {
    text = String(text || '');
    if (!fillerPattern) return text;
    const parts = [];
    let lastIdx = 0;
    let m;
    fillerPattern.lastIndex = 0;
    while ((m = fillerPattern.exec(text)) !== null) {
      if (!m[0]) {
        fillerPattern.lastIndex += 1;
        continue;
      }
      if (m.index > lastIdx) parts.push({ t: text.slice(lastIdx, m.index), f: false });
      parts.push({ t: m[0], f: true });
      lastIdx = m.index + m[0].length;
    }
    if (lastIdx < text.length) parts.push({ t: text.slice(lastIdx), f: false });
    return parts.map((p, i) => p.f
      ? <span key={i} style={{
          background: theme.accent + '22', color: theme.accent, fontWeight: 500,
          padding: '0 3px', borderRadius: 3,
        }}>{p.t}</span>
      : <span key={i}>{p.t}</span>
    );
  };

  return (
    <div style={{ display: 'flex', flexDirection: 'column', gap: 10 }}>
      {/* Filler chips */}
      {fillerKeys.length > 0 && (
        <Card theme={theme} soft padded={false} style={{ padding: '14px 16px' }}>
          <div style={{ fontFamily: TYPE.sans, fontSize: 11, color: theme.muted, letterSpacing: 0.8, textTransform: 'uppercase', marginBottom: 10 }}>
            Fillers · {Object.values(fillers).reduce((a,b)=>a + (Number(b) || 0),0)} total
          </div>
          <div style={{ display: 'flex', flexWrap: 'wrap', gap: 6 }}>
            {Object.entries(fillers).map(([word, n]) => (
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
          const open = openSentence === i;
          const startMs = numberOrNull(s.startMs) || 0;
          const wpm = numberOrNull(s.wpm);
          const pitchMean = numberOrNull(s.pitchMean);
          const energyFade = numberOrNull(s.energyFade);
          const pauseBeforeMs = numberOrNull(s.pauseBeforeMs);
          return (
            <div key={i} style={{
              padding: '12px 0',
              borderBottom: i < sentences.length - 1 ? `1px solid ${theme.hairlineSoft}` : 'none',
            }}>
              <div onClick={() => setOpenSentence(open ? null : i)} style={{
                display: 'flex', gap: 10, alignItems: 'flex-start', cursor: 'pointer',
              }}>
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
              {open && (
                <div style={{
                  marginTop: 10, marginLeft: 46,
                  display: 'flex', flexWrap: 'wrap', gap: 14,
                  fontFamily: TYPE.sans, fontSize: 11,
                }}>
                  <MiniStat theme={theme} label="WPM" value={wpm === null ? '—' : Math.round(wpm)}/>
                  <MiniStat theme={theme} label="Pitch" value={pitchMean === null ? '—' : `${Math.round(pitchMean)}Hz`}/>
                  <MiniStat theme={theme} label="Energy fade" value={energyFade === null ? '—' : `${Math.round(energyFade*100)}%`}
                            tone={energyFade !== null && energyFade > 0.7 ? 'warn' : 'good'}/>
                  <MiniStat theme={theme} label="Pause before" value={pauseBeforeMs === null ? '—' : `${(pauseBeforeMs/1000).toFixed(1)}s`}/>
                </div>
              )}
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
