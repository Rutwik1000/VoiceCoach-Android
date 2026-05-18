// All app screens. Depends on globals from tokens / data / components.

const Screens = {};

// ─── Header (custom, replaces Material app bar) ──────────────────────────
function ScreenHeader({ theme, title, eyebrow, leading, trailing }) {
  return (
    <div style={{
      padding: '14px 20px 12px', display: 'flex', alignItems: 'center',
      gap: 12, background: theme.bg,
    }}>
      {leading}
      <div style={{ flex: 1, minWidth: 0 }}>
        {eyebrow && (
          <div style={{
            fontFamily: TYPE.sans, fontSize: 10, color: theme.muted,
            letterSpacing: 1.5, textTransform: 'uppercase', marginBottom: 2,
          }}>{eyebrow}</div>
        )}
        <div style={{
          ...TYPE_DISPLAY_STYLE, fontSize: 24, color: theme.ink,
          lineHeight: 1.1,
        }}>{title}</div>
      </div>
      {trailing}
    </div>
  );
}

// ─── Brand mark ──────────────────────────────────────────────────────────
function PitchArc({ size = 96, theme, arcColor, dotColor, baseColor, stroke, showBase = true, showDot = true }) {
  const t = theme;
  const arc  = arcColor  || t.accent;
  const dot  = dotColor  || t.ink;
  const base = baseColor || t.hairline;
  const sw = stroke != null ? stroke : (size < 40 ? 12 : 9);
  return (
    <svg width={size} height={size} viewBox="0 0 100 100" aria-label="VoiceCoach">
      {showBase && <rect x="6" y="76" width="88" height="4" fill={base}/>}
      <path d="M 8 76 Q 50 12 92 76" stroke={arc} strokeWidth={sw} fill="none" strokeLinecap="square" strokeLinejoin="miter"/>
      {showDot && <rect x="44" y="22" width="12" height="12" fill={dot}/>}
    </svg>
  );
}

function BrandLockup({ size = 32, theme, style }) {
  const t = theme;
  return (
    <div style={{ display: 'flex', alignItems: 'center', gap: 10, ...style }}>
      <PitchArc size={size} theme={t}/>
      <div style={{ ...TYPE_DISPLAY_STYLE, fontSize: Math.round(size * 0.58), color: t.ink, lineHeight: 1 }}>
        <span>Voice</span><span style={{ color: t.accent }}>Coach</span>
      </div>
    </div>
  );
}

// ═══ HOME ════════════════════════════════════════════════════════════════
Screens.Home = function HomeScreen({
  theme,
  onRecord,
  onPickFile,
  onOpenLast,
  onStartCoachTalk,
  hasHistory,
  lastSession,
  sessionCount,
  showDevActions = false,
}) {
  const t = theme || useTheme('performance', 'terracotta');
  const hasLast = Boolean(hasHistory && lastSession);
  const score = hasLast ? Number(lastSession.avg) : 0;
  const topic = hasLast ? (lastSession.topic || 'CoachTalk session') : 'Start your first CoachTalk.';
  const focus = hasLast ? (lastSession.focus || lastSession.priorityFocusLabel || 'Flow') : 'Flow';
  const turns = hasLast ? (lastSession.turnCount || 3) : 3;
  const trend = hasLast ? (lastSession.trend || 'flat') : 'flat';
  const trendText = trend === 'improving' ? 'Improving'
    : trend === 'declining' ? 'Needs attention'
    : 'Across turns';
  const trendColor = trend === 'improving' ? t.good
    : trend === 'declining' ? t.danger
    : t.muted;
  return (
    <div style={{ display: 'flex', flexDirection: 'column', height: '100%', background: t.canvas }}>
      <div style={{ flex: 1, overflowY: 'auto', paddingBottom: 24 }}>
        <div style={{ padding: '24px 20px 4px' }}>
          <BrandLockup size={28} theme={t} />
        </div>
        <div style={{ padding: '0 20px 48px', fontFamily: TYPE.mono, fontSize: 10, letterSpacing: 1.7, color: t.muted, textTransform: 'uppercase' }}>
          On-device speech trainer
        </div>
        <SectionLabel theme={t} style={{ padding: '0 20px 14px' }}>
          {hasLast ? 'Last session' : 'First session'}
        </SectionLabel>
        <div style={{ padding: '0 20px' }}>
          <button type="button" onClick={hasLast ? onOpenLast : undefined} disabled={!hasLast} style={{
            width: '100%', textAlign: 'left', background: 'transparent', border: 'none',
            padding: 0, cursor: hasLast ? 'pointer' : 'default',
          }}>
            <Card theme={t} style={{ padding: 20 }}>
              <div style={{ display: 'flex', justifyContent: 'space-between', gap: 12, marginBottom: 18 }}>
                <div style={{ fontFamily: TYPE.mono, fontSize: 10, letterSpacing: 1.4, color: t.muted, textTransform: 'uppercase' }}>
                  {hasLast ? (lastSession.date || 'Today') : 'Today'}
                </div>
                <div style={{ fontFamily: TYPE.mono, fontSize: 10, letterSpacing: 1.4, color: trendColor, textTransform: 'uppercase' }}>
                  {trendText}
                </div>
              </div>
              <div style={{ display: 'grid', gridTemplateColumns: '94px minmax(0, 1fr)', gap: 18, alignItems: 'center' }}>
                <HeroRing theme={t} value={score} size={94} stroke={5} ticks={false} sublabel=""/>
                <div style={{ minWidth: 0 }}>
                  <div style={{
                    fontFamily: TYPE.sans, fontSize: 15, fontWeight: 700, lineHeight: 1.35, color: t.ink,
                    display: '-webkit-box', WebkitLineClamp: 2, WebkitBoxOrient: 'vertical', overflow: 'hidden',
                  }}>{topic}</div>
                  <div style={{ fontFamily: TYPE.mono, fontSize: 10, letterSpacing: 1.2, color: t.muted, marginTop: 10, textTransform: 'uppercase' }}>
                    {turns} turns · ~5 min
                  </div>
                </div>
              </div>
              <div style={{ borderTop: `1px solid ${t.hairline}`, marginTop: 20, paddingTop: 14, display: 'flex', justifyContent: 'space-between', gap: 12 }}>
                <span style={{ fontFamily: TYPE.mono, fontSize: 10, letterSpacing: 1.2, color: t.muted, textTransform: 'uppercase' }}>
                  Focus · {focus}
                </span>
                {hasLast && (
                  <span style={{ fontFamily: TYPE.mono, fontSize: 10, letterSpacing: 1.2, color: t.muted, textTransform: 'uppercase' }}>
                    View &gt;
                  </span>
                )}
              </div>
            </Card>
          </button>
        </div>
        <div style={{ padding: '28px 20px 0' }}>
          <Button theme={t} variant="primary" onClick={onStartCoachTalk}>START COACHTALK ▸</Button>
          <div style={{ fontFamily: TYPE.mono, fontSize: 10, color: t.muted, letterSpacing: 1.4, textAlign: 'center', marginTop: 12, textTransform: 'uppercase' }}>
            3 turns · ~5 min · on-device
          </div>
        </div>
        {showDevActions && (
          <div style={{ padding: '16px 20px 0', display: 'grid', gridTemplateColumns: '1fr 1fr', gap: 10 }}>
            <Button theme={t} variant="ghost" onClick={onRecord}>Quick check</Button>
            <Button theme={t} variant="ghost" onClick={onPickFile}>Import audio</Button>
          </div>
        )}
        <SectionLabel theme={t} style={{ padding: '28px 20px 14px' }}>Your drift</SectionLabel>
        <div style={{
          display: 'grid',
          gridTemplateColumns: '1fr 1fr',
          borderTop: `1px solid ${t.hairline}`,
          borderBottom: `1px solid ${t.hairline}`,
        }}>
          <HomeStat theme={t} label="7-day avg" value="--"/>
          <HomeStat theme={t} label="Sessions" value={sessionCount ? String(sessionCount) : '--'} mid/>
        </div>
      </div>
    </div>
  );
};

function HomeStat({ theme, label, value, mid }) {
  return (
    <div style={{ padding: '17px 20px', borderLeft: mid ? `1px solid ${theme.hairline}` : 'none' }}>
      <div style={{ fontFamily: TYPE.mono, fontSize: 10, color: theme.muted, letterSpacing: 1.4, textTransform: 'uppercase' }}>
        {label}
      </div>
      <div style={{ ...TYPE_DISPLAY_STYLE, fontSize: 22, color: theme.ink, marginTop: 8, letterSpacing: -0.5, lineHeight: 1 }}>
        {value}
      </div>
    </div>
  );
}

// ═══ PROCESSING ══════════════════════════════════════════════════════════
Screens.Processing = function ProcessingScreen({ theme, stepIndex, percent, mode = 'skeleton', onCancel, extraMessage }) {
  // Show all step labels, completed/active/pending
  return (
    <div style={{ height: '100%', display: 'flex', flexDirection: 'column', background: theme.bg }}>
      <ScreenHeader theme={theme}
        eyebrow="Working"
        title={mode === 'skeleton' ? 'Reading your run' : 'Sit tight'}
        trailing={
          <button onClick={onCancel} style={{
            background: 'none', border: 'none', cursor: 'pointer', color: theme.muted,
          }}><Icon name="x" size={22}/></button>
        }
      />

      <div style={{ padding: '0 20px 20px', flex: 1, display: 'flex', flexDirection: 'column', gap: 16 }}>
        {/* Progress meter */}
        <div>
          <div style={{
            display: 'flex', justifyContent: 'space-between', alignItems: 'baseline',
            marginBottom: 8,
          }}>
            <span style={{ fontFamily: TYPE.sans, fontSize: 12, color: theme.muted, letterSpacing: 0.4, textTransform: 'uppercase' }}>
              {PROGRESS_STEPS[stepIndex]?.friendly || 'Wrapping up'}
            </span>
            <span style={{ fontFamily: TYPE.mono, fontSize: 12, color: theme.ink }}>
              {percent}%
            </span>
          </div>
          <div style={{ height: 4, background: theme.hairline, borderRadius: 2, overflow: 'hidden' }}>
            <div style={{
              width: `${percent}%`, height: '100%', background: theme.accent,
              transition: 'width 200ms ease-out',
            }}/>
          </div>
        </div>

        {/* Step list */}
        <Card theme={theme}>
          {PROGRESS_STEPS.map((s, i) => {
            const done = i < stepIndex;
            const active = i === stepIndex;
            return (
              <div key={i} style={{
                display: 'flex', alignItems: 'center', gap: 14,
                padding: '10px 0',
                borderBottom: i < PROGRESS_STEPS.length - 1 ? `1px solid ${theme.hairlineSoft}` : 'none',
                opacity: done ? 0.6 : active ? 1 : 0.4,
              }}>
                <div style={{
                  width: 28, height: 28, borderRadius: '50%',
                  border: `1.5px solid ${done ? theme.good : active ? theme.accent : theme.hairline}`,
                  display: 'flex', alignItems: 'center', justifyContent: 'center',
                  background: done ? theme.good : 'transparent', flexShrink: 0,
                }}>
                  {done
                    ? <Icon name="check" size={16} color={theme.paper} stroke={2}/>
                    : active
                      ? <span style={{ width: 8, height: 8, borderRadius: '50%', background: theme.accent, animation: 'vc-pulse 1.2s ease-in-out infinite' }}/>
                      : <Icon name={s.icon} size={14} color={theme.muted}/>
                  }
                </div>
                <div style={{ flex: 1 }}>
                  <div style={{
                    fontFamily: TYPE.sans, fontSize: 14, color: theme.ink,
                    fontWeight: active ? 600 : 400,
                  }}>{s.friendly}</div>
                  <div style={{
                    fontFamily: TYPE.mono, fontSize: 10, color: theme.mutedSoft,
                    marginTop: 1, letterSpacing: 0.2,
                  }}>{s.raw}</div>
                </div>
              </div>
            );
          })}
        </Card>

        {extraMessage && (
          <div style={{
            fontFamily: TYPE.sans, fontSize: 13, color: theme.accent,
            textAlign: 'center', padding: '0 4px', lineHeight: 1.4,
          }}>
            {extraMessage}
          </div>
        )}

        {/* Skeleton report preview */}
        <Card theme={theme} soft>
          <div style={{
            fontFamily: TYPE.sans, fontSize: 11, color: theme.muted,
            letterSpacing: 0.6, textTransform: 'uppercase', marginBottom: 12,
          }}>Report assembling</div>
          {[0.7, 0.4, 0.55, 0.85].map((w, i) => (
            <div key={i} style={{
              height: 10, marginBottom: 10,
              background: `linear-gradient(90deg, ${theme.hairline} 0%, ${theme.hairlineSoft} 50%, ${theme.hairline} 100%)`,
              backgroundSize: '200% 100%',
              borderRadius: 4,
              width: `${w * 100}%`,
              animation: `vc-shimmer 1.6s ease-in-out infinite`,
              animationDelay: `${i * 120}ms`,
            }}/>
          ))}
        </Card>

        <div style={{
          fontFamily: TYPE.sans, fontSize: 12, color: theme.muted, textAlign: 'center',
          padding: '0 20px', lineHeight: 1.5,
        }}>
          Everything stays on this phone. The coach is reading your audio file, not sending it.
        </div>
      </div>
    </div>
  );
};

// ─── ChoiceCard — full-width selectable option button ────────────────────
function ChoiceCard({ theme, active, onClick, label, hint }) {
  return (
    <button onClick={onClick} style={{
      width: '100%', textAlign: 'left',
      background: active ? theme.paper : 'transparent',
      border: `1px solid ${active ? theme.accent : theme.hairline}`,
      borderRadius: 4, padding: '18px 20px',
      cursor: 'pointer', minHeight: 72,
      display: 'flex', flexDirection: 'column', gap: 6,
    }}>
      <span style={{ fontFamily: TYPE.mono, fontSize: 11, color: active ? theme.accent : theme.ink, letterSpacing: 1.4, fontWeight: 600 }}>
        {label}
      </span>
      <span style={{ fontFamily: TYPE.sans, fontSize: 13.5, color: theme.muted, lineHeight: 1.45 }}>{hint}</span>
    </button>
  );
}

// ═══ TOPIC CHOICE ════════════════════════════════════════════════════════
const SAMPLE_BANK = [
  "Tell me about a time you handled a tight deadline.",
  "Describe one small thing that makes your day better.",
  "Tell me about a person you enjoy working or studying with.",
  "Describe something new you learned recently.",
  "If your phone gave one useful tip each morning, what should it say?",
];

Screens.TopicChoice = function TopicChoiceScreen({ theme, onBack, onStartRandom, onStartCustom, disabled = false }) {
  const [mode, setMode] = React.useState(null);
  const [ownTopic, setOwnTopic] = React.useState('');
  const [bankIdx, setBankIdx] = React.useState(0);
  const canStart = !disabled && mode !== null;

  return (
    <div style={{ display: 'flex', flexDirection: 'column', height: '100%', background: theme.canvas }}>
      {/* Top */}
      <div style={{ padding: '12px 20px 0', display: 'flex', justifyContent: 'space-between', alignItems: 'center', minHeight: 32, flexShrink: 0 }}>
        <button onClick={onBack} style={{ background: 'transparent', border: 'none', cursor: 'pointer', padding: 4, display: 'flex', alignItems: 'center', gap: 6 }}>
          <Icon name="arrow-l" size={16} color={theme.muted}/>
          <span style={{ fontFamily: TYPE.mono, fontSize: 10, letterSpacing: 1.5, color: theme.muted, fontWeight: 500 }}>HOME</span>
        </button>
        <span style={{ fontFamily: TYPE.mono, fontSize: 10, letterSpacing: 1.6, color: theme.muted, fontWeight: 500 }}>SETUP · 1 OF 1</span>
        <span style={{ width: 28 }}/>
      </div>

      <div style={{ flex: 1, overflow: 'auto', padding: '32px 20px 0' }}>
        <div style={{ ...TYPE_DISPLAY_STYLE, fontSize: 32, color: theme.ink, letterSpacing: -0.8, lineHeight: 1.05, marginBottom: 8 }}>
          WHAT WILL YOU<br/>TALK ABOUT?
        </div>
        <div style={{ fontFamily: TYPE.sans, fontSize: 14, color: theme.inkSoft, lineHeight: 1.5, marginBottom: 28 }}>
          Pick a topic so the first turn has something to push against. The next two questions will follow from what you say.
        </div>

        {/* Option cards */}
        <div style={{ display: 'flex', flexDirection: 'column', gap: 10, marginBottom: 24 }}>
          <ChoiceCard theme={theme} active={mode === 'own'} onClick={() => setMode('own')}
            label="A · I HAVE MY OWN TOPIC" hint="Type a short prompt — 1 or 2 sentences."/>
          <ChoiceCard theme={theme} active={mode === 'bank'} onClick={() => setMode('bank')}
            label="B · GIVE ME ONE" hint="Pull a random question for me."/>
        </div>

        {/* Reveal */}
        {mode === 'own' && (
          <div>
            <SectionLabel theme={theme} style={{ padding: '4px 0 10px' }}>YOUR TOPIC</SectionLabel>
            <textarea
              value={ownTopic}
              onChange={e => setOwnTopic(e.target.value)}
              placeholder="Optional — describe what you want to talk about, or leave blank"
              style={{
                width: '100%', minHeight: 96, padding: 14, resize: 'vertical',
                background: theme.chip, border: `1px solid ${theme.hairline}`, borderRadius: 4,
                color: theme.ink, fontFamily: TYPE.sans, fontSize: 15, lineHeight: 1.5,
                outline: 'none', boxSizing: 'border-box',
              }}/>
            {ownTopic.trim() && (
              <Card theme={theme} style={{ padding: 18, marginTop: 12 }}>
                <div style={{
                  fontFamily: TYPE.sans, fontSize: 17, fontWeight: 500,
                  color: theme.ink, lineHeight: 1.4, textWrap: 'pretty',
                }}>
                  {ownTopic.trim()}
                </div>
              </Card>
            )}
          </div>
        )}
        {mode === 'bank' && (
          <div>
            <SectionLabel theme={theme} style={{ padding: '4px 0 10px' }}>YOUR QUESTION</SectionLabel>
            <Card theme={theme} style={{ padding: 18 }}>
              <div style={{
                fontFamily: TYPE.sans, fontSize: 17, fontWeight: 500,
                color: theme.ink, lineHeight: 1.4, textWrap: 'pretty', marginBottom: 14,
              }}>
                {SAMPLE_BANK[bankIdx]}
              </div>
              <button
                onClick={() => setBankIdx((bankIdx + 1) % SAMPLE_BANK.length)}
                style={{
                  background: 'transparent', border: `1px solid ${theme.hairline}`,
                  borderRadius: 4, padding: '8px 12px', cursor: 'pointer',
                  fontFamily: TYPE.mono, fontSize: 10, letterSpacing: 1.5,
                  fontWeight: 500, color: theme.muted,
                }}
              >
                ↻ PICK ANOTHER
              </button>
            </Card>
          </div>
        )}
      </div>

      {/* Footer CTA */}
      <div style={{ padding: '16px 20px 24px', borderTop: `1px solid ${theme.hairline}`, background: theme.canvas, flexShrink: 0 }}>
        <Button theme={theme} variant="primary" disabled={!canStart}
          onClick={() => {
            if (!canStart) return;
            if (mode === 'own') onStartCustom && onStartCustom(ownTopic.trim());
            else onStartRandom && onStartRandom();
          }}>
          BEGIN TURN 01 ▸
        </Button>
      </div>
    </div>
  );
};

// ─── RecDot — animated recording indicator ───────────────────────────────
function RecDot({ color }) {
  return (
    <span style={{
      display: 'inline-block', width: 8, height: 8, background: color,
      marginRight: 6, verticalAlign: 'middle',
      animation: 'vc-rec-pulse 1.2s ease-in-out infinite',
    }}/>
  );
}

// ═══ TURN PROMPT ═════════════════════════════════════════════════════════
Screens.TurnPrompt = function TurnPromptScreen({ theme, question, turnIndex = 0, totalTurns = 3, onRecord, onEnd }) {
  return (
    <div style={{ display: 'flex', flexDirection: 'column', height: '100%', background: theme.canvas }}>
      {/* Top */}
      <div style={{ padding: '12px 20px 0', display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
        <span style={{ fontFamily: TYPE.mono, fontSize: 10, letterSpacing: 1.6, color: theme.accent, fontWeight: 600 }}>
          ● COACHTALK
        </span>
        <span style={{ fontFamily: TYPE.mono, fontSize: 10, letterSpacing: 1.6, color: theme.muted, fontWeight: 500 }}>
          TURN {String(turnIndex + 1).padStart(2,'0')} OF {String(totalTurns).padStart(2,'0')}
        </span>
      </div>

      <div style={{ flex: 1, padding: '32px 20px', display: 'flex', flexDirection: 'column' }}>
        <div style={{ fontFamily: TYPE.mono, fontSize: 10, letterSpacing: 1.8, color: theme.muted, fontWeight: 500, marginBottom: 18 }}>
          {turnIndex === 0 ? 'YOUR STARTER PROMPT' : 'FOLLOW-UP QUESTION'}
        </div>
        <div style={{ ...TYPE_DISPLAY_STYLE, fontSize: 30, color: theme.ink, lineHeight: 1.1, letterSpacing: -0.5, textWrap: 'pretty', marginBottom: 32 }}>
          {question || 'Preparing your question…'}
        </div>

        <div style={{ flex: 1 }}/>

        {/* Big record control */}
        <div style={{ display: 'flex', flexDirection: 'column', alignItems: 'center', gap: 18, paddingBottom: 24 }}>
          <div style={{ border: `1px solid ${theme.hairline}`, padding: 8, display: 'inline-flex' }}>
            <button onClick={() => { window.triggerHaptic?.('heavy'); onRecord(); }} disabled={!question} aria-label="Start recording" style={{
              width: 132, height: 132, border: 'none',
              cursor: question ? 'pointer' : 'default',
              background: theme.accent, borderRadius: 4,
              display: 'flex', alignItems: 'center', justifyContent: 'center',
            }}>
              <div style={{ width: 28, height: 28, background: theme.canvas, borderRadius: 2 }}/>
            </button>
          </div>
          <div style={{ fontFamily: TYPE.mono, fontSize: 11, letterSpacing: 2, color: theme.ink, fontWeight: 600, marginTop: 6 }}>
            TAP TO RECORD
          </div>
          <div style={{ fontFamily: TYPE.mono, fontSize: 9.5, letterSpacing: 1.4, color: theme.muted, fontWeight: 500 }}>
            UP TO 60 SECONDS · MIN 10
          </div>
        </div>
      </div>

      {/* Footer */}
      <div style={{ padding: '14px 20px 22px', borderTop: `1px solid ${theme.hairline}` }}>
        <button onClick={onEnd} style={{
          width: '100%', background: 'transparent', border: 'none',
          color: theme.muted, padding: '12px 0', cursor: 'pointer',
          fontFamily: TYPE.mono, fontSize: 10.5, letterSpacing: 1.6, fontWeight: 500,
        }}>
          END CONVERSATION
        </button>
      </div>
    </div>
  );
};

// ═══ TURN RECORDING ══════════════════════════════════════════════════════
Screens.TurnRecording = function TurnRecordingScreen({
  theme, question, turnIndex = 0, totalTurns = 3, secondsLeft = 60, total = 60, minSec = 10, onSubmit, onDiscard,
}) {
  const elapsed = Math.max(0, total - secondsLeft);
  const canSubmit = elapsed >= minSec;
  const [amps, setAmps] = React.useState(Array(32).fill(0.2));

  React.useEffect(() => {
    const startedAt = Date.now();
    const tick = setInterval(() => {
      const sec = (Date.now() - startedAt) / 1000;
      const next = Array.from({ length: 32 }, (_, i) => {
        const phase = sec * 4 + i * 0.4;
        const base = (Math.sin(phase) + Math.sin(phase * 1.7) + 2) / 4;
        return Math.max(0.08, Math.min(1, base * (0.4 + Math.random() * 0.6)));
      });
      setAmps(next);
    }, 80);
    return () => clearInterval(tick);
  }, []);

  const mins = String(Math.floor(Math.max(0, secondsLeft) / 60)).padStart(2,'0');
  const secs = String(Math.floor(Math.max(0, secondsLeft) % 60)).padStart(2,'0');
  const mmss = `${mins}:${secs}`;

  return (
    <div style={{ display: 'flex', flexDirection: 'column', height: '100%', background: theme.canvas }}>
      {/* Top */}
      <div style={{ padding: '12px 20px 0', display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
        <span style={{ fontFamily: TYPE.mono, fontSize: 10, letterSpacing: 1.6, color: theme.danger, fontWeight: 600 }}>
          <RecDot color={theme.danger}/> RECORDING
        </span>
        <span style={{ fontFamily: TYPE.mono, fontSize: 10, letterSpacing: 1.6, color: theme.muted, fontWeight: 500 }}>
          TURN {String(turnIndex + 1).padStart(2,'0')} / {String(totalTurns).padStart(2,'0')}
        </span>
      </div>

      {question && (
        <div style={{
          padding: '12px 20px 0', fontFamily: TYPE.sans, fontSize: 22, color: theme.ink, lineHeight: 1.4,
        }}>
          {question}
        </div>
      )}

      <div style={{ flex: 1, padding: '20px', display: 'flex', flexDirection: 'column', alignItems: 'center', justifyContent: 'center', gap: 32 }}>
        {/* Big timer */}
        <div style={{ textAlign: 'center' }}>
          <div style={{ fontFamily: TYPE.mono, fontSize: 10, letterSpacing: 2, color: theme.muted, fontWeight: 500, marginBottom: 10 }}>
            REMAINING
          </div>
          <div style={{ ...TYPE_DISPLAY_STYLE, fontSize: 112, color: secondsLeft < 10 ? theme.warn : theme.ink, lineHeight: 1, letterSpacing: -4, fontVariantNumeric: 'tabular-nums' }}>
            {mmss}
          </div>
        </div>

        {/* Waveform bars */}
        <div style={{ width: '100%', height: 96, display: 'flex', alignItems: 'center', gap: 4, padding: '0 8px' }}>
          {amps.map((a, i) => (
            <div key={i} style={{ flex: 1, height: `${a * 100}%`, minHeight: 4, background: theme.accent, opacity: 0.85 }}/>
          ))}
        </div>

        <div style={{ fontFamily: TYPE.mono, fontSize: 10, letterSpacing: 1.6, color: canSubmit ? theme.good : theme.muted, fontWeight: 500 }}>
          {canSubmit ? '✓ READY TO SUBMIT' : `MIN ${Math.max(0, Math.ceil(minSec - elapsed))}s MORE BEFORE SUBMIT`}
        </div>
      </div>

      {/* Footer */}
      <div style={{ padding: '14px 20px 22px', borderTop: `1px solid ${theme.hairline}`, display: 'grid', gridTemplateColumns: '1fr 1.4fr', gap: 10 }}>
        <Button theme={theme} variant="ghost" onClick={() => { window.triggerHaptic?.('medium'); onDiscard(); }}>DISCARD</Button>
        <Button theme={theme} variant="primary" onClick={() => { window.triggerHaptic?.('success'); onSubmit(); }} disabled={!canSubmit}>SUBMIT TURN ▸</Button>
      </div>
    </div>
  );
};

// ═══ TURN PROCESSING ═════════════════════════════════════════════════════
const PROCESS_PHASES = [
  { key: 'TRANSCRIBING',        label: 'TRANSCRIBING',        micro: 'Reading what you said'             },
  { key: 'AWAITING_QUESTION',   label: 'AWAITING QUESTION',   micro: 'Thinking of a follow-up'           },
  { key: 'FINISHING',           label: 'FINISHING',           micro: 'Finishing your coaching reports'   },
  { key: 'GENERATING_OVERVIEW', label: 'GENERATING OVERVIEW', micro: 'Writing your session summary'      },
  { key: 'WARMING_UP',          label: 'WARMING UP',          micro: 'Getting ready for the next turn'   },
];

function SplitFlap({ theme, text }) {
  return (
    <div style={{ overflowY: 'hidden', minHeight: 52 }}>
      <div style={{ ...TYPE_DISPLAY_STYLE, fontSize: 'min(44px, 9vw)', color: theme.ink, letterSpacing: -1.5, lineHeight: 1.05, animation: 'vc-flap 380ms cubic-bezier(.2,.8,.2,1) both' }}>
        {text}
      </div>
    </div>
  );
}

Screens.TurnProcessing = function TurnProcessingScreen({ theme, phase, pendingReports = 0 }) {
  const isFinalTurn = phase === 'FINISHING' || phase === 'GENERATING_OVERVIEW';
  const phaseOrder = isFinalTurn
    ? ['TRANSCRIBING', 'FINISHING', 'GENERATING_OVERVIEW']
    : ['TRANSCRIBING', 'AWAITING_QUESTION', 'WARMING_UP'];
  const currentPhase = phaseOrder.includes(phase) ? phase : phaseOrder[0];
  const phaseIndex = phaseOrder.indexOf(currentPhase);
  const meta = PROCESS_PHASES.find(p => p.key === currentPhase) || PROCESS_PHASES[0];

  const [tick, setTick] = React.useState(0);
  React.useEffect(() => {
    const id = setInterval(() => setTick(x => x + 1), 1000);
    return () => clearInterval(id);
  }, []);

  return (
    <div style={{ display: 'flex', flexDirection: 'column', height: '100%', background: theme.canvas }}>
      {/* Top strip */}
      <div style={{ padding: '12px 20px 0', display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
        <span style={{ fontFamily: TYPE.mono, fontSize: 10, letterSpacing: 1.6, color: theme.accent, fontWeight: 600 }}>
          <RecDot color={theme.accent}/> PROCESSING
        </span>
        <span style={{ fontFamily: TYPE.mono, fontSize: 10, letterSpacing: 1.6, color: theme.muted, fontVariantNumeric: 'tabular-nums' }}>
          ELAPSED · 00:{String(tick % 60).padStart(2,'0')}
        </span>
      </div>

      <div style={{ flex: 1, padding: '40px 20px 32px', display: 'flex', flexDirection: 'column' }}>
        <div style={{ fontFamily: TYPE.mono, fontSize: 10, letterSpacing: 1.8, color: theme.muted, fontWeight: 500, marginBottom: 16 }}>
          PHASE {phaseIndex + 1} OF {phaseOrder.length}
        </div>

        <SplitFlap key={meta.key} theme={theme} text={meta.label}/>

        <div style={{ fontFamily: TYPE.sans, fontSize: 17, color: theme.inkSoft, lineHeight: 1.4, marginTop: 16, textWrap: 'pretty' }}>
          {meta.micro}…
        </div>

        {/* FIDS phase board */}
        <div style={{ border: `1px solid ${theme.hairline}`, background: theme.paper, padding: '6px 0', marginTop: 32 }}>
          {phaseOrder.map((pkey, i) => {
            const m = PROCESS_PHASES.find(p => p.key === pkey);
            const isActive = pkey === currentPhase;
            const isDone = i < phaseIndex;
            return (
              <div key={pkey} style={{
                display: 'grid', gridTemplateColumns: '24px 1fr auto',
                padding: '12px 18px', alignItems: 'center', gap: 12,
                borderBottom: i < phaseOrder.length - 1 ? `1px solid ${theme.hairlineSoft || theme.hairline}` : 'none',
              }}>
                <span style={{ fontFamily: TYPE.mono, fontSize: 10, color: theme.muted, fontWeight: 500 }}>
                  {String(i + 1).padStart(2,'0')}
                </span>
                <span style={{
                  fontFamily: TYPE.mono, fontSize: 12, fontWeight: isActive ? 600 : 500,
                  letterSpacing: 1.2, color: isActive ? theme.accent : isDone ? theme.muted : theme.inkSoft,
                  textDecoration: isDone ? 'line-through' : 'none',
                  minWidth: 0, overflow: 'hidden', textOverflow: 'ellipsis', whiteSpace: 'nowrap',
                }}>
                  {m.label}
                </span>
                <span style={{
                  fontFamily: TYPE.mono, fontSize: 9.5, letterSpacing: 1.2, fontWeight: 500,
                  color: isActive ? theme.accent : isDone ? theme.good : theme.muted,
                }}>
                  {isActive ? 'NOW ▸' : isDone ? 'DONE' : 'WAITING'}
                </span>
              </div>
            );
          })}
        </div>

        {pendingReports > 0 && !isFinalTurn && (
          <div style={{ fontFamily: TYPE.mono, fontSize: 10, color: theme.muted, letterSpacing: 1.4, marginTop: 16, fontWeight: 500 }}>
            {pendingReports} REPORT{pendingReports === 1 ? '' : 'S'} GENERATING IN BACKGROUND
          </div>
        )}
      </div>
    </div>
  );
};

// ─── SessionStat — single cell in the 3-col stat grid ───────────────────
function SessionStat({ theme, label, value, mid, accent }) {
  return (
    <div style={{ padding: '16px 20px', borderLeft: mid ? `1px solid ${theme.hairline}` : 'none' }}>
      <div style={{ fontFamily: TYPE.mono, fontSize: 9.5, letterSpacing: 1.4, color: theme.muted, fontWeight: 500 }}>{label}</div>
      <div style={{ ...TYPE_DISPLAY_STYLE, fontSize: 22, color: accent ? theme.accent : theme.ink, marginTop: 8, letterSpacing: -0.5, lineHeight: 1 }}>{value}</div>
    </div>
  );
}

// ─── TurnCard — FIDS-style row in the turn breakdown ─────────────────────
function TurnCard({ theme, turn, report, onClick }) {
  const scoreVals = (scores) => Object.values(scores || {}).map(Number).filter(n => Number.isFinite(n) && n > 0);
  const average = (scores) => { const v = scoreVals(scores); return v.length ? v.reduce((a,b) => a+b,0)/v.length : 0; };
  const avg = report ? average(report.scores) : 0;
  const bucket = scoreBucket(Math.round(avg));
  const color = report ? theme[bucket] : theme.muted;
  const dims = DIMENSIONS || [];
  const sorted = dims.slice().sort((a,b) => ((report?.scores?.[b.key]||0) - (report?.scores?.[a.key]||0)));
  const index = turn.index ?? 0;
  return (
    <div onClick={onClick} style={{
      display: 'grid', gridTemplateColumns: '64px 1fr auto', gap: 16, alignItems: 'center',
      padding: '18px 20px', borderBottom: `1px solid ${theme.hairline}`, cursor: onClick ? 'pointer' : 'default',
    }}>
      <div>
        <div style={{ fontFamily: TYPE.mono, fontSize: 9.5, letterSpacing: 1.4, color: theme.muted, fontWeight: 500 }}>TURN</div>
        <div style={{ ...TYPE_DISPLAY_STYLE, fontSize: 36, lineHeight: 1, color: theme.ink, letterSpacing: -1, marginTop: 4 }}>
          {String(index + 1).padStart(2,'0')}
        </div>
      </div>
      <div style={{ minWidth: 0 }}>
        <div style={{ fontFamily: TYPE.sans, fontSize: 13.5, lineHeight: 1.4, color: theme.inkSoft,
          display: '-webkit-box', WebkitLineClamp: 2, WebkitBoxOrient: 'vertical', overflow: 'hidden' }}>
          {turn.question || 'Conversation turn'}
        </div>
        {report && dims.length > 0 && (
          <div style={{ display: 'flex', gap: 12, marginTop: 8 }}>
            <span style={{ fontFamily: TYPE.mono, fontSize: 9.5, color: theme.muted, letterSpacing: 0.8 }}>↑ {sorted[0]?.label || '—'}</span>
            <span style={{ fontFamily: TYPE.mono, fontSize: 9.5, color: theme.muted, letterSpacing: 0.8 }}>↓ {sorted[sorted.length-1]?.label || '—'}</span>
          </div>
        )}
      </div>
      <div style={{ textAlign: 'right' }}>
        <div style={{ ...TYPE_DISPLAY_STYLE, fontSize: 32, lineHeight: 1, color, letterSpacing: -1 }}>
          {report ? formatScorePadded(avg) : '--'}
        </div>
        <div style={{ fontFamily: TYPE.mono, fontSize: 9, letterSpacing: 1.2, color: theme.muted, marginTop: 4, fontWeight: 500 }}>AVG ▸</div>
      </div>
    </div>
  );
}

// ═══ SESSION COMPLETE ════════════════════════════════════════════════════
Screens.SessionComplete = function SessionCompleteScreen({ theme, conversation, onDone, onViewTurn }) {
  conversation = conversation || {};
  const turns = conversation.turns || [];
  const reports = conversation.turnReports || [];
  const overview = conversation.overviewNarrative || {};
  const reportForTurn = (turn, i) => reports.find(r => Number(r.index) === Number(turn.index ?? i));
  const scoreVals = (scores) => Object.values(scores || {}).map(Number).filter(n => Number.isFinite(n) && n > 0);
  const average = (scores) => { const v = scoreVals(scores); return v.length ? v.reduce((a,b) => a+b,0)/v.length : 0; };

  const allScores = reports.flatMap(r => scoreVals(r.scores));
  const avg = allScores.length ? allScores.reduce((a,b) => a+b,0)/allScores.length : 0;

  const nextStep = overview.next_step || overview.nextStep || 'Review the turn cards and replay the report that needs the most attention.';
  const trendNote = overview.trend_note || overview.trendNote || overview.progress_note || overview.progressNote || '';
  const takeaway = overview.overall_takeaway || overview.overallTakeaway || '';

  const focusKey = overview.priority_dimension || overview.priorityDimension || overview.focus_dimension || overview.focusDimension || '';
  const focusDim = (DIMENSIONS || []).find(d => d.key === focusKey);
  const focusLabel = focusDim ? focusDim.label.toUpperCase() : (focusKey ? String(focusKey).replace(/_/g,' ').toUpperCase() : 'PRIORITY FOCUS');

  // Strongest dimension across all reports
  const dimTotals = {};
  reports.forEach(r => {
    (DIMENSIONS || []).forEach(d => {
      const v = Number(r.scores?.[d.key] || 0);
      if (v > 0) dimTotals[d.key] = (dimTotals[d.key] || 0) + v;
    });
  });
  const strongestKey = Object.keys(dimTotals).sort((a,b) => dimTotals[b]-dimTotals[a])[0];
  const strongestDim = (DIMENSIONS || []).find(d => d.key === strongestKey);
  const strongestLabel = strongestDim ? strongestDim.label.toUpperCase() : '—';

  // Duration placeholder (real duration comes from session data if available)
  const duration = conversation.duration || '—';

  return (
    <div style={{ display: 'flex', flexDirection: 'column', height: '100%', background: theme.canvas }}>
      <div style={{ flex: 1, overflow: 'auto' }}>
        {/* Top */}
        <div style={{ padding: '14px 20px 0', display: 'flex', alignItems: 'center', justifyContent: 'space-between' }}>
          <span style={{ fontFamily: TYPE.mono, fontSize: 10, letterSpacing: 2, color: theme.accent, fontWeight: 600 }}>
            ● SESSION COMPLETE
          </span>
          <span style={{ fontFamily: TYPE.mono, fontSize: 10, letterSpacing: 1.4, color: theme.muted }}>
            {new Date().toLocaleDateString('en-US', { month: 'short', day: 'numeric' }).toUpperCase()}
          </span>
        </div>

        {/* Hero — centered large ring */}
        <div style={{ display: 'flex', flexDirection: 'column', alignItems: 'center', padding: '28px 0 10px' }}>
          <HeroRing theme={theme} value={avg} size={264} stroke={10} sublabel="SESSION AVERAGE"/>
        </div>

        {/* 3-col stat grid */}
        <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr 1fr', borderTop: `1px solid ${theme.hairline}`, borderBottom: `1px solid ${theme.hairline}`, marginTop: 20 }}>
          <SessionStat theme={theme} label="DURATION"  value={duration}/>
          <SessionStat theme={theme} label="TURNS"     value={String(turns.length || 3).padStart(2,'0')} mid/>
          <SessionStat theme={theme} label="STRONGEST" value={strongestLabel} accent/>
        </div>

        {/* Takeaway */}
        {takeaway && (
          <div style={{ padding: '24px 20px 0' }}>
            <span style={{ fontFamily: TYPE.mono, fontSize: 10, letterSpacing: 1.8, color: theme.muted, fontWeight: 500 }}>TAKEAWAY</span>
            <p style={{ fontFamily: TYPE.sans, fontSize: 17, lineHeight: 1.45, color: theme.ink, fontWeight: 400, margin: '10px 0 0', textWrap: 'pretty' }}>
              {takeaway}
            </p>
          </div>
        )}

        {/* Trend */}
        {trendNote && (
          <div style={{ padding: '24px 20px 0' }}>
            <span style={{ fontFamily: TYPE.mono, fontSize: 10, letterSpacing: 1.8, color: theme.muted, fontWeight: 500 }}>TREND</span>
            <p style={{ fontFamily: TYPE.sans, fontSize: 15, lineHeight: 1.5, color: theme.inkSoft, margin: '8px 0 0', textWrap: 'pretty' }}>
              {trendNote}
            </p>
          </div>
        )}

        {/* Priority focus */}
        <SectionLabel theme={theme} accent style={{ padding: '24px 20px 12px' }}>↳ PRIORITY FOCUS · {focusLabel}</SectionLabel>
        <div style={{ padding: '0 20px' }}>
          <Card theme={theme} accent>
            <div style={{ fontFamily: TYPE.sans, fontSize: 16, lineHeight: 1.4, color: theme.ink, fontWeight: 500, textWrap: 'pretty' }}>
              {nextStep}
            </div>
          </Card>
        </div>

        {/* Turn breakdown */}
        <SectionLabel theme={theme} style={{ padding: '24px 20px 12px' }}>TURN BREAKDOWN</SectionLabel>
        <div style={{ borderTop: `1px solid ${theme.hairline}` }}>
          {turns.map((turn, i) => {
            const report = reportForTurn(turn, i);
            const index = turn.index ?? i;
            return (
              <TurnCard key={index} theme={theme} turn={turn} report={report}
                onClick={report ? () => onViewTurn && onViewTurn(index) : null}/>
            );
          })}
          {turns.length === 0 && (
            <div style={{ padding: '24px 20px', fontFamily: TYPE.sans, fontSize: 13, color: theme.muted }}>
              No turn data available.
            </div>
          )}
        </div>

        {/* Footer */}
        <div style={{ padding: '24px 20px 32px' }}>
          <Button theme={theme} variant="ghost" onClick={onDone}>DONE · RETURN HOME</Button>
        </div>
      </div>
    </div>
  );
};

Object.assign(window, { Screens, ScreenHeader, PitchArc, BrandLockup });
