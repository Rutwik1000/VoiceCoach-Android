// Native Android wrapper for the exported VoiceCoach UI.
// The handoff components are imported unchanged; this file only stitches them to CoachActivity.

function triggerHaptic(type = 'light') {
  try { window.VoiceCoachAndroid?.haptic?.(type); } catch (_) {}
}
window.triggerHaptic = triggerHaptic;

const { useEffect, useMemo, useRef, useState } = React;
const NAV_STATE_KEY = 'voicecoach.native.navState.v1';

function readNavState() {
  try {
    const raw = window.localStorage && window.localStorage.getItem(NAV_STATE_KEY);
    return raw ? JSON.parse(raw) : {};
  } catch (_) {
    return {};
  }
}

function writeNavState(state) {
  try {
    if (window.localStorage) window.localStorage.setItem(NAV_STATE_KEY, JSON.stringify(state || {}));
  } catch (_) {}
}

function normalizeNavState(state) {
  const route = state && typeof state.route === 'string' ? state.route : '';
  return {
    route,
    selectedHistoryId: state && state.selectedHistoryId ? String(state.selectedHistoryId) : null,
    conversationId: state && state.conversationId ? String(state.conversationId) : null,
    selectedTurn: Math.max(0, Number(state && state.selectedTurn) || 0),
  };
}

function shouldPersistRoute(route) {
  return [
    'setup',
    'home',
    'history',
    'settings',
    'report',
    'topic_choice',
    'history_detail',
    'history_turn_report',
    'conversation_summary',
    'conversation_turn_report',
  ].includes(route);
}

function shouldHoldForRestore(state) {
  return Boolean(state && state.route && state.route !== 'home' && state.route !== 'setup');
}

function stepForProgress(raw) {
  const msg = raw || '';
  if (msg.includes('Recording')) return 0;
  if (msg.includes('VAD')) return 1;
  if (msg.includes('Transcribing')) return 2;
  if (msg.includes('acoustic')) return 3;
  if (msg.includes('Scoring')) return 4;
  if (msg.includes('Gemma')) return 5;
  return Math.max(0, PROGRESS_STEPS.length - 1);
}

function secondsFromProgress(raw) {
  const msg = String(raw || '');
  const elapsedMatch = msg.match(/(\d+)s\s*\/\s*(\d+)s/);
  if (elapsedMatch) {
    const elapsed = Number(elapsedMatch[1]) || 0;
    const total = Number(elapsedMatch[2]) || 60;
    return Math.max(0, total - elapsed);
  }
  const remainingMatch = msg.match(/(\d+)s remaining/);
  return remainingMatch ? Number(remainingMatch[1]) : 60;
}

function normalizeModelStatus(raw) {
  const gemmaReady = Boolean(raw && raw.gemmaReady);
  const asrReady = Boolean(raw && raw.asrReady);
  return {
    gemmaReady,
    asrReady,
    allReady: gemmaReady && asrReady,
    checked: true,
    showSetup: Boolean(raw && raw.showSetup),
    downloadInProgress: Boolean(raw && raw.downloadInProgress),
  };
}

function formatMb(value) {
  const n = Number(value);
  if (!Number.isFinite(n) || n <= 0) return '0 MB';
  if (n >= 1024) return `${(n / 1024).toFixed(1)} GB`;
  return `${Math.round(n)} MB`;
}

function ModelStatusRow({ theme, label, description, ready }) {
  return (
    <Card theme={theme} style={{ display: 'flex', alignItems: 'center', gap: 14 }}>
      <div style={{
        width: 36, height: 36, borderRadius: 999, flexShrink: 0,
        display: 'flex', alignItems: 'center', justifyContent: 'center',
        background: ready ? `${theme.good}1A` : theme.chip,
        color: ready ? theme.good : theme.muted,
      }}>
        <Icon name={ready ? 'check' : 'arrow-d'} size={18}/>
      </div>
      <div style={{ flex: 1, minWidth: 0 }}>
        <div style={{ fontFamily: TYPE.sans, fontSize: 15, fontWeight: 600, color: theme.ink, lineHeight: 1.2 }}>{label}</div>
        <div style={{ fontFamily: TYPE.sans, fontSize: 13, lineHeight: 1.45, color: theme.muted, marginTop: 3 }}>{description}</div>
      </div>
      <Pill theme={theme} tone={ready ? 'good' : 'neutral'}>{ready ? 'Ready' : 'Needed'}</Pill>
    </Card>
  );
}

function ModelSetup({ theme, status, download, error, onDownload, onContinue }) {
  const checked = Boolean(status && status.checked);
  const allReady = Boolean(status && status.allReady);
  const active = Boolean(download && download.active);
  const blocked = !error && (active || Boolean(status && status.downloadInProgress));
  const percent = Math.max(0, Math.min(100, Number(download && download.percent) || 0));
  const buttonLabel = allReady
    ? 'Continue'
    : active
      ? `Downloading ${download.label || 'models'}…`
      : 'Download models';
  const buttonAction = allReady ? onContinue : onDownload;

  return (
    <div style={{ height: '100%', background: theme.bg, display: 'flex', flexDirection: 'column' }}>
      <div style={{ padding: '24px 20px 4px' }}>
        <BrandLockup size={28} theme={theme}/>
      </div>
      <div style={{ padding: '0 20px 20px', fontFamily: TYPE.mono, fontSize: 10, letterSpacing: 1.7, color: theme.muted, textTransform: 'uppercase' }}>
        One-time setup
      </div>

      <div style={{ flex: 1, overflowY: 'auto', padding: '0 20px', display: 'flex', flexDirection: 'column', gap: 12 }}>
        <div style={{ fontFamily: TYPE.sans, fontSize: 14, lineHeight: 1.6, color: theme.inkSoft }}>
          {checked
            ? 'Download the on-device speech and coaching models once to get started.'
            : 'Checking local models…'}
        </div>

        <ModelStatusRow
          theme={theme}
          label="Gemma 4"
          description="Coaching report — runs entirely on-device."
          ready={Boolean(status && status.gemmaReady)}
        />
        <ModelStatusRow
          theme={theme}
          label="Parakeet ASR"
          description="Speech transcriber for recordings and files."
          ready={Boolean(status && status.asrReady)}
        />

        {(active || blocked) && (
          <Card theme={theme}>
            <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'baseline', gap: 12, marginBottom: 10 }}>
              <div style={{ fontFamily: TYPE.sans, fontSize: 13, fontWeight: 600, color: theme.ink }}>
                {download.label || 'Downloading'}
              </div>
              <div style={{ fontFamily: TYPE.mono, fontSize: 12, color: theme.muted, flexShrink: 0 }}>
                {percent}%
              </div>
            </div>
            <div style={{ height: 6, borderRadius: 999, background: theme.hairline, overflow: 'hidden' }}>
              <div style={{
                height: '100%', width: `${percent}%`, borderRadius: 999,
                background: theme.accent, transition: 'width 200ms ease-out',
              }}/>
            </div>
            <div style={{ fontFamily: TYPE.mono, fontSize: 11, color: theme.muted, marginTop: 8, letterSpacing: 0.3 }}>
              {formatMb(download.downloadedMb)} / {formatMb(download.totalMb)}
            </div>
          </Card>
        )}

        {error && (
          <Card theme={theme} style={{ borderColor: theme.danger }}>
            <div style={{ fontFamily: TYPE.sans, fontSize: 13, lineHeight: 1.5, color: theme.danger }}>
              {error}
            </div>
          </Card>
        )}
      </div>

      <div style={{ padding: '16px 20px 20px' }}>
        <PrimaryButton
          theme={theme}
          label={buttonLabel}
          onClick={buttonAction}
          disabled={!checked || blocked}
        />
      </div>
    </div>
  );
}

function NativeError({ theme, message, onBack }) {
  return (
    <div style={{ height: '100%', background: theme.bg, display: 'flex', flexDirection: 'column' }}>
      <ScreenHeader theme={theme} eyebrow="VoiceCoach" title="Something stopped" />
      <div style={{ padding: '20px', display: 'flex', flexDirection: 'column', gap: 16 }}>
        <Card theme={theme}>
          <div style={{ fontFamily: TYPE.display, fontSize: 24, color: theme.ink, marginBottom: 8 }}>
            We couldn't finish that run.
          </div>
          <div style={{ fontFamily: TYPE.sans, fontSize: 14, lineHeight: 1.5, color: theme.inkSoft }}>
            {message || 'The analysis was interrupted. No audio left this phone.'}
          </div>
        </Card>
        <button onClick={onBack} style={{
          border: 'none', background: theme.accent, color: theme.paper, borderRadius: 999,
          padding: '15px 18px', fontFamily: TYPE.sans, fontSize: 14, fontWeight: 600,
        }}>Back to start</button>
      </div>
    </div>
  );
}

// --- Conversation mode screens (queued 3-turn loop) ---
const CONVERSATION_TURN_SECONDS = 60;

function ConversationScreen({ theme, title, eyebrow, children, footer }) {
  return (
    <div style={{ height: '100%', background: theme.bg, display: 'flex', flexDirection: 'column' }}>
      <div style={{ padding: '20px 20px 8px' }}>
        {eyebrow ? (
          <div style={{ fontFamily: TYPE.sans, fontSize: 12, letterSpacing: 1.5, textTransform: 'uppercase', color: theme.inkSoft }}>
            {eyebrow}
          </div>
        ) : null}
        <div style={{ fontFamily: TYPE.display, fontSize: 28, lineHeight: 1.2, color: theme.ink, marginTop: 4 }}>{title}</div>
      </div>
      <div style={{ padding: 20, flex: 1, overflowY: 'auto' }}>{children}</div>
      {footer ? <div style={{ padding: 20 }}>{footer}</div> : null}
    </div>
  );
}

function PrimaryButton({ theme, label, onClick, disabled }) {
  return (
    <button
      onClick={onClick}
      disabled={disabled}
      style={{
        width: '100%', border: 'none',
        background: disabled ? theme.chip : theme.accent,
        color: theme.paper, borderRadius: 999,
        padding: '15px 18px', fontFamily: TYPE.sans, fontSize: 14, fontWeight: 600,
        opacity: disabled ? 0.6 : 1,
      }}
    >{label}</button>
  );
}

function SecondaryButton({ theme, label, onClick }) {
  return (
    <button
      onClick={onClick}
      style={{
        width: '100%', border: `1px solid ${theme.accent}`,
        background: 'transparent', color: theme.accent, borderRadius: 999,
        padding: '14px 18px', fontFamily: TYPE.sans, fontSize: 14, fontWeight: 600,
        marginTop: 10,
      }}
    >{label}</button>
  );
}

function ConversationIntro({ theme, starter, onRecord, onCancel }) {
  return (
    <ConversationScreen theme={theme} eyebrow="Conversation · Turn 1 of 3" title={starter || 'Loading…'}
      footer={(
        <div>
          <PrimaryButton theme={theme} label="Record answer" onClick={onRecord} disabled={!starter} />
          <SecondaryButton theme={theme} label="Cancel" onClick={onCancel} />
        </div>
      )}>
      <div style={{ fontFamily: TYPE.sans, fontSize: 14, color: theme.inkSoft, lineHeight: 1.5 }}>
        Speak for up to 60 seconds. You can submit early or discard and re-record.
      </div>
    </ConversationScreen>
  );
}

function ConversationRecording({ theme, turnLabel, secondsLeft, onSubmit, onDiscard }) {
  return (
    <ConversationScreen theme={theme} eyebrow={turnLabel} title="Recording…"
      footer={(
        <div>
          <PrimaryButton theme={theme} label="Submit" onClick={onSubmit} />
          <SecondaryButton theme={theme} label="Discard" onClick={onDiscard} />
        </div>
      )}>
      <div style={{ fontFamily: TYPE.display, fontSize: 56, color: theme.ink, textAlign: 'center', marginTop: 24 }}>
        {Math.max(0, secondsLeft)}s
      </div>
      <div style={{ fontFamily: TYPE.sans, fontSize: 13, color: theme.inkSoft, textAlign: 'center', marginTop: 6 }}>
        seconds remaining
      </div>
    </ConversationScreen>
  );
}

function ConversationWaiting({ theme, message, pendingReports }) {
  return (
    <ConversationScreen theme={theme} eyebrow="Conversation" title={message}>
      <div style={{ fontFamily: TYPE.sans, fontSize: 14, color: theme.inkSoft, lineHeight: 1.5 }}>
        {pendingReports > 0 ? `${pendingReports} coaching report${pendingReports > 1 ? 's' : ''} still finishing in the background.` : 'Hang on…'}
      </div>
    </ConversationScreen>
  );
}

function ConversationQuestion({ theme, turnLabel, question, pendingReports, onRecord, onEnd }) {
  return (
    <ConversationScreen theme={theme} eyebrow={turnLabel} title={question || 'Next question…'}
      footer={(
        <div>
          <PrimaryButton theme={theme} label="Record next answer" onClick={onRecord} disabled={!question} />
          <SecondaryButton theme={theme} label="End conversation" onClick={onEnd} />
        </div>
      )}>
      <div style={{ fontFamily: TYPE.sans, fontSize: 14, color: theme.inkSoft, lineHeight: 1.5 }}>
        {pendingReports > 0 ? `${pendingReports} coaching report${pendingReports > 1 ? 's' : ''} finishing in the background — your next answer can start now.` : 'Ready when you are.'}
      </div>
    </ConversationScreen>
  );
}

function ConversationSummary({ theme, conversation, onDone, onViewTurn }) {
  const turns = (conversation && conversation.turns) || [];
  const overview = conversation && conversation.overviewNarrative;
  const turnReports = (conversation && conversation.turnReports) || [];
  return (
    <ConversationScreen theme={theme} eyebrow="Session complete" title="Your overview"
      footer={<PrimaryButton theme={theme} label="Done" onClick={onDone} />}>
      <div style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
        {overview && (
          <div style={{ padding: 16, borderRadius: 14, background: theme.chip }}>
            <div style={{ fontFamily: TYPE.display, fontSize: 17, color: theme.ink, lineHeight: 1.35 }}>
              {overview.overall_takeaway}
            </div>
            <div style={{ marginTop: 10, display: 'flex', gap: 6, flexWrap: 'wrap', alignItems: 'center' }}>
              <span style={{ fontFamily: TYPE.sans, fontSize: 11, fontWeight: 600, color: theme.accent,
                background: theme.accentSoft || theme.chip, borderRadius: 8, padding: '3px 8px',
                textTransform: 'uppercase', letterSpacing: '0.04em' }}>
                {overview.priority_focus}
              </span>
              <span style={{ fontFamily: TYPE.sans, fontSize: 12, color: theme.inkSoft }}>
                {overview.trend_note}
              </span>
            </div>
            <div style={{ marginTop: 10, padding: '10px 12px', borderRadius: 10, background: theme.bg,
              fontFamily: TYPE.sans, fontSize: 13, color: theme.ink, lineHeight: 1.45 }}>
              <span style={{ fontWeight: 600, color: theme.inkSoft, fontSize: 11, textTransform: 'uppercase',
                letterSpacing: '0.04em' }}>Next step · </span>
              {overview.next_step}
            </div>
          </div>
        )}
        <div style={{ fontFamily: TYPE.sans, fontSize: 13, fontWeight: 600, color: theme.inkSoft, paddingLeft: 2 }}>
          Turn-by-turn reports
        </div>
        {turns.map((t) => {
          const hasFullReport = turnReports.some(r => r.index === t.index);
          return (
            <button key={t.index} onClick={() => hasFullReport && onViewTurn(t.index)}
              style={{ all: 'unset', cursor: hasFullReport ? 'pointer' : 'default',
                display: 'block', padding: 14, borderRadius: 12, background: theme.chip,
                textAlign: 'left', width: '100%', boxSizing: 'border-box' }}>
              <div style={{ fontFamily: TYPE.sans, fontSize: 12, color: theme.inkSoft }}>
                Turn {t.index + 1}{formatTurnTime(t.createdAt) ? ` · ${formatTurnTime(t.createdAt)}` : ''}
              </div>
              <div style={{ fontFamily: TYPE.display, fontSize: 15, color: theme.ink, marginTop: 2 }}>{t.question}</div>
              <div style={{ fontFamily: TYPE.sans, fontSize: 12, color: theme.inkSoft, marginTop: 6,
                display: '-webkit-box', WebkitLineClamp: 2, WebkitBoxOrient: 'vertical', overflow: 'hidden' }}>
                {t.transcript}
              </div>
              <div style={{ fontFamily: TYPE.sans, fontSize: 12, color: hasFullReport ? theme.accent : theme.inkSoft, marginTop: 6 }}>
                {hasFullReport
                  ? `${Object.entries(t.scores || {}).map(([k, v]) => `${k} ${v}`).join(' · ')} →`
                  : t.hasReport ? Object.entries(t.scores || {}).map(([k, v]) => `${k} ${v}`).join(' · ')
                  : 'Report still finishing…'}
              </div>
            </button>
          );
        })}
      </div>
    </ConversationScreen>
  );
}

function ConversationGeneratingOverview({ theme }) {
  return (
    <ConversationWaiting theme={theme} message="Wrapping up your session…" pendingReports={0} />
  );
}

function dimensionLabel(key) {
  const dim = (DIMENSIONS || []).find(d => d.key === key);
  return dim ? dim.label : String(key || '').replace(/_/g, ' ');
}

function formatHistoryDate(value) {
  const d = new Date(Number(value) || Date.now());
  const now = new Date();
  const isToday = d.toDateString() === now.toDateString();
  const yesterday = new Date(now); yesterday.setDate(now.getDate() - 1);
  const isYesterday = d.toDateString() === yesterday.toDateString();
  const day = isToday ? 'Today' : isYesterday ? 'Yesterday'
    : d.toLocaleDateString('en-US', { month: 'short', day: 'numeric' });
  const time = d.toLocaleTimeString('en-US', { hour: 'numeric', minute: '2-digit' });
  return `${day}, ${time}`;
}

function formatTurnTime(value) {
  const n = Number(value);
  if (!Number.isFinite(n) || n <= 0) return '';
  return new Date(n).toLocaleTimeString('en-US', { hour: 'numeric', minute: '2-digit' });
}

function scoreValuesFromObject(scores) {
  return Object.values(scores || {}).map(Number).filter(n => Number.isFinite(n) && n > 0);
}

function averageScoreFromObject(scores) {
  const values = scoreValuesFromObject(scores);
  return values.length ? values.reduce((a, b) => a + b, 0) / values.length : 0;
}

function reportForHistoryTurn(turn, reports, fallbackIndex) {
  return (reports || []).find(r => Number(r.index) === Number(turn && (turn.index ?? fallbackIndex)));
}

function turnAverageScore(turn, reports, fallbackIndex) {
  const report = reportForHistoryTurn(turn, reports, fallbackIndex);
  return averageScoreFromObject((report && report.scores) || (turn && turn.scores));
}

function sessionAverageScore(session) {
  if (session && Number.isFinite(Number(session.avgScore)) && Number(session.avgScore) > 0) return Number(session.avgScore);
  const reports = (session && session.turnReports) || [];
  const values = reports.flatMap(r => scoreValuesFromObject(r.scores));
  return values.length ? values.reduce((a, b) => a + b, 0) / values.length : 0;
}

function TrendPill({ theme, trend }) {
  const normalized = trend || 'flat';
  const label = normalized === 'improving' ? 'Improving'
    : normalized === 'declining' ? 'Needs recovery'
    : 'Steady';
  const tone = normalized === 'improving' ? 'good'
    : normalized === 'declining' ? 'warn'
    : 'neutral';
  return <Pill theme={theme} tone={tone} style={{ whiteSpace: 'nowrap', display: 'inline-flex' }}>{label}</Pill>;
}

function EmptyHistory({ theme, onRecord }) {
  return (
    <Card theme={theme} soft style={{ padding: 20, borderRadius: 8 }}>
      <div style={{ display: 'flex', alignItems: 'center', gap: 14 }}>
        <div style={{ width: 52, height: 52, borderRadius: 8, background: theme.chip,
          display: 'flex', alignItems: 'center', justifyContent: 'center', flex: '0 0 auto' }}>
          <Icon name="history" size={24} color={theme.ink}/>
        </div>
        <div style={{ flex: 1, minWidth: 0 }}>
          <div style={{ fontFamily: TYPE.display, fontSize: 22, color: theme.ink, lineHeight: 1.05 }}>
            No saved sessions
          </div>
          <div style={{ fontFamily: TYPE.sans, fontSize: 13, color: theme.inkSoft, lineHeight: 1.45, marginTop: 6 }}>
            Complete a CoachTalk conversation and your turn reports will appear here.
          </div>
        </div>
      </div>
      <div style={{ marginTop: 16 }}>
        <PrimaryButton theme={theme} label="Start CoachTalk" onClick={onRecord} />
      </div>
    </Card>
  );
}

function NativeHistory({ theme, sessions, loading, error, onOpen, onRecord, onRefresh }) {
  const latest = sessions && sessions[0];
  const visibleSessions = sessions || [];
  const latestScore = sessionAverageScore(latest);
  return (
    <div style={{ height: '100%', display: 'flex', flexDirection: 'column', background: theme.bg }}>
      <ScreenHeader theme={theme}
        eyebrow="Sessions"
        title="Your practice"
        trailing={
          <button onClick={() => { triggerHaptic('heavy'); onRecord(); }} style={{
            background: theme.ink, color: theme.paper, border: 'none',
            padding: '8px 12px', borderRadius: 8, cursor: 'pointer',
            display: 'flex', alignItems: 'center', gap: 6,
            fontFamily: TYPE.sans, fontSize: 12, fontWeight: 600,
          }}>
            <Icon name="mic" size={14} color={theme.paper}/> New
          </button>
        }
      />
      <div style={{ flex: 1, overflowY: 'auto', padding: '0 20px 24px' }}>
        {error && (
          <Card theme={theme} style={{ borderColor: theme.danger, marginBottom: 12 }}>
            <div style={{ fontFamily: TYPE.sans, fontSize: 13, color: theme.danger }}>{error}</div>
          </Card>
        )}
        {loading && visibleSessions.length === 0 ? (
          <Card theme={theme} soft>
            <div style={{ fontFamily: TYPE.sans, fontSize: 13, color: theme.muted }}>Loading sessions...</div>
          </Card>
        ) : visibleSessions.length === 0 ? (
          <EmptyHistory theme={theme} onRecord={onRecord} />
        ) : (
          <>
            <button onClick={() => latest && onOpen(latest.id)} style={{
              all: 'unset', cursor: 'pointer', boxSizing: 'border-box', display: 'block',
              width: '100%', marginBottom: 18,
            }}>
              <Card theme={theme} soft style={{ borderRadius: 8, padding: 16 }}>
                <div style={{ display: 'grid', gridTemplateColumns: '118px minmax(0, 1fr)', alignItems: 'center', gap: 16 }}>
                  <HeroRing theme={theme} value={latestScore} size={118} stroke={6} sublabel="Latest"/>
                  <div style={{ minWidth: 0 }}>
                    <div style={{ marginBottom: 8 }}>
                      <div style={{ fontFamily: TYPE.mono, fontSize: 10, letterSpacing: 1.8, color: theme.accent, fontWeight: 600, textTransform: 'uppercase', marginBottom: 6 }}>
                        Latest CoachTalk
                      </div>
                      <TrendPill theme={theme} trend={latest && latest.trend} />
                    </div>
                    <div style={{ ...TYPE_DISPLAY_STYLE, fontSize: 22, lineHeight: 1.1, color: theme.ink, marginTop: 9,
                      display: '-webkit-box', WebkitLineClamp: 2, WebkitBoxOrient: 'vertical', overflow: 'hidden' }}>
                      {(latest && (latest.title || latest.starterPrompt)) || 'CoachTalk session'}
                    </div>
                    <div style={{ fontFamily: TYPE.mono, fontSize: 11, color: theme.muted, marginTop: 8, textTransform: 'uppercase', letterSpacing: 0.8 }}>
                      {latest ? formatHistoryDate(latest.completedAt || latest.startedAt) : 'Session'}
                    </div>
                    <div style={{ fontFamily: TYPE.sans, fontSize: 13, color: theme.inkSoft, lineHeight: 1.45, marginTop: 10 }}>
                      Top {dimensionLabel(latest && latest.strongestDimension)}. Focus {dimensionLabel(latest && latest.weakestDimension)}.
                    </div>
                  </div>
                </div>
              </Card>
            </button>
            <div style={{
              fontFamily: TYPE.sans, fontSize: 11, color: theme.muted,
              letterSpacing: 0.8, textTransform: 'uppercase', marginBottom: 8,
              padding: '0 4px',
            }}>All sessions</div>
            <div style={{ display: 'flex', flexDirection: 'column', gap: 10 }}>
              {visibleSessions.map(s => (
                <button key={s.id} onClick={() => { triggerHaptic('light'); onOpen(s.id); }} style={{
                  all: 'unset', cursor: 'pointer', boxSizing: 'border-box',
                  background: theme.paper,
                  border: `1px solid ${s.latest ? theme.accent : theme.hairline}`,
                  borderRadius: 8, padding: '14px 16px',
                  display: 'flex', alignItems: 'center', gap: 14,
                }}>
                  <div style={{
                    width: 48, height: 48, borderRadius: 8,
                    background: theme.chip, display: 'flex',
                    alignItems: 'center', justifyContent: 'center',
                    fontFamily: TYPE.mono, fontSize: 23, color: theme[scoreBucket(sessionAverageScore(s))],
                    fontWeight: 700,
                    flex: '0 0 auto',
                  }}>{formatScorePadded(sessionAverageScore(s))}</div>
                  <div style={{ flex: 1, minWidth: 0 }}>
                    <div style={{ display: 'flex', alignItems: 'center', gap: 8, marginBottom: 2 }}>
                      <span style={{ fontFamily: TYPE.mono, fontSize: 10, color: theme.muted, letterSpacing: 0.8, textTransform: 'uppercase' }}>
                        {formatHistoryDate(s.completedAt || s.startedAt)}
                      </span>
                      {s.latest && <Pill theme={theme} tone="accent" style={{ padding: '2px 8px', fontSize: 10 }}>Latest</Pill>}
                    </div>
                    <div style={{
                      fontFamily: TYPE.display, fontSize: 16, color: theme.ink,
                      display: '-webkit-box', WebkitLineClamp: 2, WebkitBoxOrient: 'vertical', overflow: 'hidden',
                    }}>{s.title || 'CoachTalk session'}</div>
                    <div style={{ fontFamily: TYPE.sans, fontSize: 12, color: theme.muted, marginTop: 4,
                      display: 'flex', flexWrap: 'wrap', gap: '4px 9px' }}>
                      <span style={{ color: theme.good, whiteSpace: 'nowrap' }}>Top {dimensionLabel(s.strongestDimension)}</span>
                      <span style={{ color: theme.warn, whiteSpace: 'nowrap' }}>Focus {dimensionLabel(s.weakestDimension)}</span>
                      <span style={{ whiteSpace: 'nowrap' }}>{Number(s.turnCount || 0)} turns</span>
                    </div>
                  </div>
                  <Icon name="arrow-r" size={16} color={theme.muted}/>
                </button>
              ))}
            </div>
            <button onClick={onRefresh} style={{
              width: '100%', marginTop: 14, padding: '12px 14px',
              borderRadius: 8, border: `1px solid ${theme.hairline}`,
              background: 'transparent', color: theme.inkSoft,
              fontFamily: TYPE.sans, fontSize: 13, fontWeight: 600,
            }}>Refresh</button>
          </>
        )}
      </div>
    </div>
  );
}

function NativeSessionDetail({ theme, session, loading, error, onBack, onViewTurn, onDelete }) {
  const turns = (session && session.turns) || [];
  const reports = (session && session.turnReports) || [];
  const overview = (session && session.overviewNarrative) || {};
  const avg = sessionAverageScore(session);
  return (
    <div style={{ height: '100%', display: 'flex', flexDirection: 'column', background: theme.bg }}>
      <div style={{
        padding: '12px 16px', display: 'flex', alignItems: 'center', gap: 8,
        borderBottom: `1px solid ${theme.hairlineSoft}`,
      }}>
        <button onClick={onBack} style={{ background: 'none', border: 'none', color: theme.inkSoft, padding: 6 }}>
          <Icon name="arrow-l" size={22}/>
        </button>
        <div style={{ flex: 1, minWidth: 0 }}>
          <div style={{ fontFamily: TYPE.mono, fontSize: 10, color: theme.muted, letterSpacing: 0.8, textTransform: 'uppercase' }}>
            {session ? formatHistoryDate(session.completedAt || session.startedAt) : 'Session'}
          </div>
          <div style={{ fontFamily: TYPE.display, fontSize: 18, color: theme.ink }}>
            {session ? (session.starterPrompt || session.title || 'CoachTalk session') : 'Loading...'}
          </div>
        </div>
      </div>
      <div style={{ flex: 1, overflowY: 'auto', padding: 20 }}>
        {error && <Card theme={theme} style={{ borderColor: theme.danger, marginBottom: 12 }}>
          <div style={{ fontFamily: TYPE.sans, fontSize: 13, color: theme.danger }}>{error}</div>
        </Card>}
        {loading && !session ? (
          <Card theme={theme} soft><div style={{ fontFamily: TYPE.sans, fontSize: 13, color: theme.muted }}>Loading session...</div></Card>
        ) : session ? (
          <div style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
            <Card theme={theme} soft style={{ borderRadius: 8, padding: 16 }}>
              <div style={{ display: 'grid', gridTemplateColumns: '128px minmax(0, 1fr)', alignItems: 'center', gap: 16 }}>
                <HeroRing theme={theme} value={avg} size={128} stroke={6} sublabel="Average"/>
                <div style={{ minWidth: 0 }}>
                  <div style={{ marginBottom: 8 }}>
                    <div style={{ fontFamily: TYPE.mono, fontSize: 10, letterSpacing: 1.8, color: theme.accent, fontWeight: 600, textTransform: 'uppercase', marginBottom: 6 }}>
                      Session Result
                    </div>
                    <TrendPill theme={theme} trend={session.trend} />
                  </div>
                  <div style={{ fontFamily: TYPE.sans, fontSize: 14, lineHeight: 1.5, color: theme.inkSoft, marginTop: 9 }}>
                    {overview.overall_takeaway || overview.overallTakeaway || 'Session complete.'}
                  </div>
                </div>
              </div>
              <div style={{ marginTop: 14, padding: '12px 12px', borderRadius: 8, background: theme.bg,
                fontFamily: TYPE.sans, fontSize: 13, color: theme.ink, lineHeight: 1.45 }}>
                <span style={{ fontWeight: 700, color: theme.inkSoft, fontSize: 11, textTransform: 'uppercase',
                  letterSpacing: '0.04em' }}>Next step: </span>
                {overview.next_step || overview.nextStep || 'Open the turn that needs review and repeat one focused answer.'}
              </div>
            </Card>
            <div style={{ fontFamily: TYPE.sans, fontSize: 11, color: theme.muted, letterSpacing: 0.8, textTransform: 'uppercase', paddingLeft: 4 }}>
              Turns
            </div>
            {turns.map((t, i) => {
              const report = reportForHistoryTurn(t, reports, i);
              const hasReport = Boolean(report || t.hasReport);
              const turnAvg = turnAverageScore(t, reports, i);
              return (
              <button key={t.index ?? i} onClick={() => { if (hasReport) { triggerHaptic('light'); onViewTurn(t.index ?? i); } }}
                style={{ all: 'unset', cursor: hasReport ? 'pointer' : 'default',
                  display: 'grid', gridTemplateColumns: 'minmax(0, 1fr) auto', gap: 12,
                  padding: 14, borderRadius: 8, background: theme.paper,
                  border: `1px solid ${theme.hairline}`, textAlign: 'left', width: '100%',
                  boxSizing: 'border-box' }}>
                <div style={{ minWidth: 0 }}>
                <div style={{ fontFamily: TYPE.sans, fontSize: 12, color: theme.inkSoft }}>
                  Turn {Number(t.index) + 1}{formatTurnTime(t.createdAt || t.reportCreatedAt) ? ` · ${formatTurnTime(t.createdAt || t.reportCreatedAt)}` : ''}
                </div>
                <div style={{ fontFamily: TYPE.display, fontSize: 16, color: theme.ink, marginTop: 2 }}>{t.question}</div>
                <div style={{ fontFamily: TYPE.sans, fontSize: 12, color: theme.inkSoft, marginTop: 6,
                  display: '-webkit-box', WebkitLineClamp: 2, WebkitBoxOrient: 'vertical', overflow: 'hidden' }}>
                  {t.transcript || 'No transcript saved for this turn.'}
                </div>
                <div style={{ fontFamily: TYPE.sans, fontSize: 12, color: hasReport ? theme.accent : theme.muted, marginTop: 6 }}>
                  {hasReport ? 'Open report' : 'Report unavailable'}
                </div>
                </div>
                <div style={{ fontFamily: TYPE.mono, fontSize: 27, lineHeight: 1, color: hasReport ? theme[scoreBucket(turnAvg)] : theme.muted,
                  fontWeight: 700, alignSelf: 'start' }}>
                  {hasReport ? formatScorePadded(turnAvg) : '--'}
                </div>
              </button>
              );
            })}
            <button onClick={onDelete} style={{
              width: '100%', padding: '13px 14px', borderRadius: 8,
              border: `1px solid ${theme.danger}`, background: 'transparent',
              color: theme.danger, fontFamily: TYPE.sans, fontSize: 13, fontWeight: 700,
              marginTop: 8,
            }}>Delete this session</button>
          </div>
        ) : null}
      </div>
    </div>
  );
}

function ToggleRow({ theme, label, description, checked, onChange, last }) {
  return (
    <div style={{
      display: 'flex', alignItems: 'center', justifyContent: 'space-between',
      gap: 14, padding: '14px 0', borderBottom: last ? 'none' : `1px solid ${theme.hairlineSoft}`,
    }}>
      <div style={{ flex: 1, minWidth: 0 }}>
        <div style={{ fontFamily: TYPE.sans, fontSize: 14, color: theme.ink }}>{label}</div>
        {description && <div style={{ fontFamily: TYPE.sans, fontSize: 12, color: theme.muted, lineHeight: 1.4, marginTop: 3 }}>{description}</div>}
      </div>
      <button onClick={() => { triggerHaptic('light'); onChange(!checked); }} style={{
        width: 48, height: 28, borderRadius: 999, border: 'none',
        background: checked ? theme.accent : theme.hairline,
        padding: 3, display: 'flex', justifyContent: checked ? 'flex-end' : 'flex-start',
      }}>
        <span style={{ width: 22, height: 22, borderRadius: 999, background: theme.paper, display: 'block' }}/>
      </button>
    </div>
  );
}

function NativeSettingRow({ theme, label, value, last }) {
  return (
    <div style={{
      display: 'flex', justifyContent: 'space-between', alignItems: 'center',
      gap: 14, padding: '14px 0',
      borderBottom: last ? 'none' : `1px solid ${theme.hairlineSoft}`,
    }}>
      <span style={{ fontFamily: TYPE.sans, fontSize: 14, color: theme.ink }}>{label}</span>
      <span style={{ fontFamily: TYPE.sans, fontSize: 13, color: theme.muted }}>{value}</span>
    </div>
  );
}

function NativeSettings({ theme, settings, error, onToggle, onDownload, onDeleteAll }) {
  const [confirmDelete, setConfirmDelete] = useState(false);
  const model = settings && settings.modelStatus;
  const gemmaReady = Boolean(model && model.gemmaReady);
  const asrReady = Boolean(model && model.asrReady);
  return (
    <div style={{ height: '100%', display: 'flex', flexDirection: 'column', background: theme.bg }}>
      <ScreenHeader theme={theme} eyebrow="Settings" title="Preferences"/>
      <div style={{ flex: 1, overflowY: 'auto', padding: '0 20px 24px' }}>
        {error && <Card theme={theme} style={{ borderColor: theme.danger, marginBottom: 12 }}>
          <div style={{ fontFamily: TYPE.sans, fontSize: 13, color: theme.danger }}>{error}</div>
        </Card>}
        <Card theme={theme}>
          <ToggleRow
            theme={theme}
            label="Show score reasons"
            description="Show measured reasons in report score rows."
            checked={!settings || settings.showScoreReasons !== false}
            onChange={(v) => onToggle('showScoreReasons', v)}
            last
          />
        </Card>
        <div style={{ height: 14 }}/>
        <Card theme={theme}>
          <div style={{ fontFamily: TYPE.sans, fontSize: 11, color: theme.muted, letterSpacing: 0.8, textTransform: 'uppercase', marginBottom: 12 }}>
            Models
          </div>
          <NativeSettingRow theme={theme} label="Gemma 4" value={gemmaReady ? 'Ready' : 'Missing'}/>
          <NativeSettingRow theme={theme} label="Parakeet ASR" value={asrReady ? 'Ready' : 'Missing'} last/>
          {model && !model.allReady && (
            <button onClick={onDownload} style={{
              width: '100%', marginTop: 12, padding: '13px 14px',
              borderRadius: 999, border: 'none', background: theme.accent,
              color: theme.paper, fontFamily: TYPE.sans, fontSize: 13, fontWeight: 700,
            }}>Download missing models</button>
          )}
        </Card>
        <div style={{ height: 14 }}/>
        <Card theme={theme}>
          <div style={{ fontFamily: TYPE.sans, fontSize: 11, color: theme.muted, letterSpacing: 0.8, textTransform: 'uppercase', marginBottom: 12 }}>
            Local data
          </div>
          <div style={{ fontFamily: TYPE.sans, fontSize: 13, lineHeight: 1.5, color: theme.inkSoft, marginBottom: 12 }}>
            CoachTalk history stores prompts, transcripts, measured scores, and coaching text. Raw audio is not saved for replay.
          </div>
          {!confirmDelete ? (
            <button onClick={() => setConfirmDelete(true)} style={{
              width: '100%', padding: '13px 14px', borderRadius: 999,
              border: `1px solid ${theme.danger}`, background: 'transparent',
              color: theme.danger, fontFamily: TYPE.sans, fontSize: 13, fontWeight: 700,
            }}>Delete all session history</button>
          ) : (
            <div style={{ display: 'flex', flexDirection: 'column', gap: 8 }}>
              <div style={{ fontFamily: TYPE.sans, fontSize: 13, color: theme.danger }}>This removes all completed CoachTalk sessions from this phone.</div>
              <button onClick={() => { setConfirmDelete(false); onDeleteAll(); }} style={{
                width: '100%', padding: '13px 14px', borderRadius: 999,
                border: 'none', background: theme.danger,
                color: '#fff', fontFamily: TYPE.sans, fontSize: 13, fontWeight: 700,
              }}>Confirm delete all</button>
              <button onClick={() => setConfirmDelete(false)} style={{
                width: '100%', padding: '11px 14px', borderRadius: 999,
                border: `1px solid ${theme.hairline}`, background: 'transparent',
                color: theme.inkSoft, fontFamily: TYPE.sans, fontSize: 13, fontWeight: 600,
              }}>Cancel</button>
            </div>
          )}
        </Card>
        <div style={{
          textAlign: 'center', padding: '24px 0 0', fontFamily: TYPE.sans, fontSize: 11, color: theme.muted,
          lineHeight: 1.6,
        }}>
          VoiceCoach {settings && settings.appVersion ? `v${settings.appVersion}` : ''}<br/>
          Audio never leaves this device.
        </div>
      </div>
    </div>
  );
}

function NativeApp() {
  const theme = useMemo(() => useTheme('performance', 'terracotta'), []);
  const initialNavState = useMemo(() => normalizeNavState(readNavState()), []);
  const routeRef = useRef('setup');
  const backStackRef = useRef([]);
  const selectedHistoryIdRef = useRef(initialNavState.selectedHistoryId || null);
  const conversationIdRef = useRef(initialNavState.conversationId || null);
  const selectedTurnRef = useRef(Number(initialNavState.selectedTurn) || 0);
  const lastNavStateRef = useRef(initialNavState || {});
  const startupRestoreRef = useRef(shouldHoldForRestore(initialNavState) ? initialNavState : null);
  const lastSeenSeqRef = useRef(-1);
  const [route, setRoute] = useState('setup');
  const [tab, setTab] = useState('home');
  const [conversation, setConversation] = useState(null);
  const [convRecording, setConvRecording] = useState(false);
  const [convSecondsLeft, setConvSecondsLeft] = useState(CONVERSATION_TURN_SECONDS);
  const [selectedTurn, setSelectedTurn] = useState(0);
  const [history, setHistory] = useState([]);
  const [historyLoading, setHistoryLoading] = useState(false);
  const [historyError, setHistoryError] = useState('');
  const [selectedHistorySession, setSelectedHistorySession] = useState(null);
  const [historyDetailLoading, setHistoryDetailLoading] = useState(false);
  const [historyDetailError, setHistoryDetailError] = useState('');
  const [secondsLeft, setSecondsLeft] = useState(60);
  const [stepIndex, setStepIndex] = useState(0);
  const [percent, setPercent] = useState(0);
  const [report, setReport] = useState(null);
  const [error, setError] = useState('');
  const [settings, setSettings] = useState(null);
  const [settingsError, setSettingsError] = useState('');
  const [interruptedNotice, setInterruptedNotice] = useState(false);
  const [modelStatus, setModelStatus] = useState({
    gemmaReady: false,
    asrReady: false,
    allReady: false,
    checked: false,
    showSetup: false,
    downloadInProgress: false,
  });
  const [modelDownload, setModelDownload] = useState({
    active: false,
    model: '',
    label: '',
    downloadedMb: 0,
    totalMb: 0,
    percent: 0,
  });
  const [modelError, setModelError] = useState('');
  const [gemmaStartedAt, setGemmaStartedAt] = useState(0);
  const [gemmaElapsedSec, setGemmaElapsedSec] = useState(0);
  const [rawProgress, setRawProgress] = useState('');

  useEffect(() => {
    if (rawProgress.includes('Generating coaching report') && gemmaStartedAt === 0) {
      setGemmaStartedAt(Date.now());
    } else if (!rawProgress.includes('Generating coaching report') && gemmaStartedAt !== 0) {
      setGemmaStartedAt(0);
      setGemmaElapsedSec(0);
    }
  }, [rawProgress, gemmaStartedAt]);

  useEffect(() => {
    if (gemmaStartedAt === 0) return;
    const id = setInterval(() => {
      setGemmaElapsedSec(Math.floor((Date.now() - gemmaStartedAt) / 1000));
    }, 1000);
    return () => clearInterval(id);
  }, [gemmaStartedAt]);

  function rememberRoute(nextRoute, extras) {
    const state = normalizeNavState({
      ...(lastNavStateRef.current || {}),
      route: nextRoute,
      selectedTurn: selectedTurnRef.current,
      selectedHistoryId: selectedHistoryIdRef.current,
      conversationId: conversationIdRef.current,
      ...(extras || {}),
    });
    lastNavStateRef.current = state;
    writeNavState(state);
    if (shouldPersistRoute(nextRoute) && window.VoiceCoachAndroid && window.VoiceCoachAndroid.rememberUiRoute) {
      window.VoiceCoachAndroid.rememberUiRoute(
        state.route,
        state.selectedHistoryId || '',
        state.conversationId || '',
        Number(state.selectedTurn) || 0,
      );
    }
  }

  function replaceRoute(nextRoute, extras) {
    if (routeRef.current === nextRoute && !extras) return;
    routeRef.current = nextRoute;
    rememberRoute(nextRoute, extras);
    setRoute(nextRoute);
  }

  function navigateRoute(nextRoute, extras) {
    const current = routeRef.current;
    if (current && current !== nextRoute) {
      const stack = backStackRef.current;
      if (stack[stack.length - 1] !== current) stack.push(current);
    }
    replaceRoute(nextRoute, extras);
  }

  function selectTurn(index) {
    const next = Number(index) || 0;
    selectedTurnRef.current = next;
    setSelectedTurn(next);
    rememberRoute(routeRef.current, { selectedTurn: next });
  }

  function resetNavigation(nextRoute) {
    backStackRef.current = [];
    selectedHistoryIdRef.current = null;
    conversationIdRef.current = null;
    selectedTurnRef.current = 0;
    setSelectedTurn(0);
    replaceRoute(nextRoute || 'home', { selectedHistoryId: null, conversationId: null, selectedTurn: 0 });
  }

  useEffect(() => { routeRef.current = route; }, [route]);

  // Local countdown while the user is actively recording a conversation turn.
  useEffect(() => {
    if (!convRecording) {
      setConvSecondsLeft(CONVERSATION_TURN_SECONDS);
      return;
    }
    const startedAt = Date.now();
    const id = setInterval(() => {
      const elapsed = Math.floor((Date.now() - startedAt) / 1000);
      const left = Math.max(0, CONVERSATION_TURN_SECONDS - elapsed);
      setConvSecondsLeft(left);
      if (left <= 0) clearInterval(id);
    }, 250);
    return () => clearInterval(id);
  }, [convRecording]);

  function startConversationRecording() {
    if (window.VoiceCoachAndroid && window.VoiceCoachAndroid.recordCurrentTurn) {
      window.VoiceCoachAndroid.recordCurrentTurn();
    }
    setConvRecording(true);
    navigateRoute('conversation_recording');
  }

  function startRandomConversation() {
    if (window.VoiceCoachAndroid && window.VoiceCoachAndroid.startConversation) {
      window.VoiceCoachAndroid.startConversation();
    }
  }

  function startCustomConversation(starter) {
    if (window.VoiceCoachAndroid && window.VoiceCoachAndroid.startConversationWithCustomTopic) {
      window.VoiceCoachAndroid.startConversationWithCustomTopic(String(starter || ''));
    } else if (window.VoiceCoachAndroid && window.VoiceCoachAndroid.startConversation) {
      window.VoiceCoachAndroid.startConversation();
    }
  }

  function submitConversationTurn() {
    if (window.VoiceCoachAndroid && window.VoiceCoachAndroid.submitTurn) {
      window.VoiceCoachAndroid.submitTurn();
    }
    setConvRecording(false);
  }

  function discardConversationTurn() {
    if (window.VoiceCoachAndroid && window.VoiceCoachAndroid.discardCurrentTurn) {
      window.VoiceCoachAndroid.discardCurrentTurn();
    }
    setConvRecording(false);
    const turnIdx = (conversation && conversation.currentTurnIndex) || 0;
    replaceRoute(turnIdx === 0 ? 'conversation_intro' : 'conversation_question');
  }

  function endConversation() {
    if (window.VoiceCoachAndroid && window.VoiceCoachAndroid.endConversation) {
      window.VoiceCoachAndroid.endConversation();
    }
    setConvRecording(false);
    setConversation(null);
    resetNavigation('home');
    setTab('home');
  }

  function refreshHistory() {
    if (window.VoiceCoachAndroid && window.VoiceCoachAndroid.getConversationHistory) {
      setHistoryLoading(true);
      setHistoryError('');
      window.VoiceCoachAndroid.getConversationHistory();
    }
  }

  function refreshSettings() {
    if (window.VoiceCoachAndroid && window.VoiceCoachAndroid.getSettings) {
      setSettingsError('');
      window.VoiceCoachAndroid.getSettings();
    }
  }

  function openHistorySession(id) {
    if (window.VoiceCoachAndroid && window.VoiceCoachAndroid.getConversationDetail) {
      setHistoryDetailLoading(true);
      setHistoryDetailError('');
      setSelectedHistorySession(null);
      selectedHistoryIdRef.current = String(id);
      conversationIdRef.current = null;
      navigateRoute('history_detail', { selectedHistoryId: String(id), conversationId: null });
      window.VoiceCoachAndroid.getConversationDetail(String(id));
    }
  }

  function deleteHistorySession(id) {
    if (window.VoiceCoachAndroid && window.VoiceCoachAndroid.deleteConversation) {
      window.VoiceCoachAndroid.deleteConversation(String(id));
      setSelectedHistorySession(null);
      selectedHistoryIdRef.current = null;
      conversationIdRef.current = null;
      replaceRoute('history', { selectedHistoryId: null, conversationId: null });
      setTab('history');
    }
  }

  function deleteAllHistory() {
    if (window.VoiceCoachAndroid && window.VoiceCoachAndroid.deleteAllHistory) {
      window.VoiceCoachAndroid.deleteAllHistory();
      setSelectedHistorySession(null);
      selectedHistoryIdRef.current = null;
      conversationIdRef.current = null;
      replaceRoute('history', { selectedHistoryId: null, conversationId: null });
      setTab('history');
    }
  }

  function updateSetting(key, value) {
    if (window.VoiceCoachAndroid && window.VoiceCoachAndroid.setSetting) {
      window.VoiceCoachAndroid.setSetting(key, Boolean(value));
    }
    setSettings(current => ({ ...(current || {}), [key]: Boolean(value) }));
  }

  function goTopTab(nextTab) {
    triggerHaptic('light');
    setTab(nextTab);
    if (nextTab === 'home') navigateRoute('home');
    if (nextTab === 'history') {
      navigateRoute('history');
      refreshHistory();
    }
    if (nextTab === 'settings') {
      navigateRoute('settings');
      refreshSettings();
    }
  }

  useEffect(() => {
    window.VoiceCoachApp = {
      onModelStatus(rawStatus) {
        const nextStatus = normalizeModelStatus(rawStatus);
        setModelStatus(nextStatus);
        setModelError('');
        if (!nextStatus.allReady || nextStatus.showSetup) {
          replaceRoute('setup');
        } else if (routeRef.current === 'setup' && !shouldHoldForRestore(startupRestoreRef.current)) {
          replaceRoute('home');
        }
      },
      onModelDownloadStarted(payload) {
        setModelError('');
        setModelDownload({
          active: true,
          model: payload && payload.model ? payload.model : '',
          label: payload && payload.label ? payload.label : 'models',
          downloadedMb: 0,
          totalMb: 0,
          percent: 0,
        });
        replaceRoute('setup');
      },
      onModelDownloadProgress(payload) {
        setModelDownload({
          active: true,
          model: payload && payload.model ? payload.model : '',
          label: payload && payload.label ? payload.label : 'models',
          downloadedMb: Number(payload && payload.downloadedMb) || 0,
          totalMb: Number(payload && payload.totalMb) || 0,
          percent: Math.max(0, Math.min(100, Number(payload && payload.percent) || 0)),
        });
        replaceRoute('setup');
      },
      onModelDownloadComplete(rawStatus) {
        const nextStatus = normalizeModelStatus(rawStatus);
        setModelStatus(nextStatus);
        setModelError('');
        setModelDownload(current => ({ ...current, active: false, percent: 100 }));
        replaceRoute(nextStatus.allReady ? 'home' : 'setup');
      },
      onModelDownloadError(payload) {
        const nextStatus = normalizeModelStatus(payload);
        setModelStatus(nextStatus);
        setModelError((payload && payload.message) || 'Model download failed. Check the network and try again.');
        setModelDownload(current => ({ ...current, active: false }));
        replaceRoute('setup');
      },
      onSessionStarted(kind) {
        setError('');
        setPercent(0);
        setStepIndex(0);
        setRawProgress('');
        setSecondsLeft(60);
        navigateRoute(kind === 'recording' ? 'recording' : 'processing');
      },
      onProgress(raw, pct) {
        const nextPercent = Math.max(0, Math.min(100, Number(pct) || 0));
        setRawProgress(String(raw || ''));
        setPercent(nextPercent);
        setStepIndex(stepForProgress(raw));
        if (String(raw || '').includes('Recording')) {
          setSecondsLeft(secondsFromProgress(raw));
          replaceRoute('recording');
        } else {
          replaceRoute('processing');
        }
      },
      onReport(nextReport) {
        setReport(nextReport);
        setPercent(100);
        setRawProgress('');
        navigateRoute('report');
      },
      onNoSpeech(payload) {
        setReport({
          createdAtMs: payload && payload.createdAtMs,
          durationSec: payload && payload.durationSec,
          sentences: [],
          transcript: '',
          scores: {},
          noSpeechMessage: payload && payload.message,
        });
        setPercent(0);
        setStepIndex(0);
        setRawProgress('');
        navigateRoute('report');
      },
      onSessionCancelled() {
        setPercent(0);
        setStepIndex(0);
        setRawProgress('');
        setSecondsLeft(60);
        resetNavigation('home');
      },
      onError(message) {
        setError(message || 'The analysis could not finish.');
        setRawProgress('');
        navigateRoute('error');
      },
      onReportRestored(restoredReport) {
        setReport(restoredReport);
        setPercent(100);
        const restoredState = startupRestoreRef.current || normalizeNavState(readNavState());
        if (restoredState && restoredState.route === 'report') {
          replaceRoute('report');
          startupRestoreRef.current = null;
        }
      },
      onUiRouteRestored(rawState) {
        const restoredState = normalizeNavState(rawState);
        if (!restoredState.route) return;
        startupRestoreRef.current = shouldHoldForRestore(restoredState) ? restoredState : null;
        lastNavStateRef.current = restoredState;
        writeNavState(restoredState);
        const restoreDetailId = restoredState.selectedHistoryId || restoredState.conversationId || null;
        selectedHistoryIdRef.current = restoredState.selectedHistoryId || null;
        conversationIdRef.current = restoredState.conversationId || null;
        selectedTurnRef.current = restoredState.selectedTurn || 0;
        setSelectedTurn(selectedTurnRef.current);
        if (restoredState.route === 'history_detail' || restoredState.route === 'history_turn_report' ||
            restoredState.route === 'conversation_summary' || restoredState.route === 'conversation_turn_report') {
          if (restoreDetailId && window.VoiceCoachAndroid && window.VoiceCoachAndroid.getConversationDetail) {
            setHistoryDetailLoading(true);
            setHistoryDetailError('');
            window.VoiceCoachAndroid.getConversationDetail(String(restoreDetailId));
          }
        } else if (restoredState.route === 'history') {
          replaceRoute('history');
          setTab('history');
          refreshHistory();
          startupRestoreRef.current = null;
        } else if (restoredState.route === 'settings') {
          replaceRoute('settings');
          setTab('settings');
          refreshSettings();
          startupRestoreRef.current = null;
        } else if (restoredState.route === 'topic_choice') {
          replaceRoute('topic_choice');
          startupRestoreRef.current = null;
        }
      },
      onConversationHistory(items) {
        setHistory(Array.isArray(items) ? items : []);
        setHistoryLoading(false);
        setHistoryError('');
      },
      onConversationDetail(detail) {
        setSelectedHistorySession(detail || null);
        setHistoryDetailLoading(false);
        setHistoryDetailError('');
        if (detail && detail.conversationId) selectedHistoryIdRef.current = String(detail.conversationId);
        const restoredState = startupRestoreRef.current || normalizeNavState(readNavState());
        const restoreRoute = restoredState && restoredState.route;
        const targetRoute = restoreRoute === 'history_turn_report' || restoreRoute === 'conversation_turn_report'
          ? 'history_turn_report'
          : 'history_detail';
        if (targetRoute === 'history_turn_report') {
          const restoredTurn = Number(restoredState.selectedTurn) || 0;
          selectedTurnRef.current = restoredTurn;
          setSelectedTurn(restoredTurn);
        }
        conversationIdRef.current = null;
        replaceRoute(targetRoute, {
          selectedHistoryId: detail && detail.conversationId ? String(detail.conversationId) : selectedHistoryIdRef.current,
          conversationId: null,
        });
        startupRestoreRef.current = null;
      },
      onConversationHistoryError(message) {
        setHistoryLoading(false);
        setHistoryError(message || 'Could not load session history.');
      },
      onConversationDetailError(message) {
        setHistoryDetailLoading(false);
        setHistoryDetailError(message || 'Could not load that session.');
      },
      onSettings(nextSettings) {
        setSettings(nextSettings || {});
        setSettingsError('');
      },
      onSettingsError(message) {
        setSettingsError(message || 'Could not load settings.');
      },
      onPendingInterruptedNotice() {
        setInterruptedNotice(true);
      },
      onConversationState(state) {
        if (!state) return;
        // Drop replayed or stale emissions (same or lower seq than last seen).
        if (state.emissionSeq != null && state.emissionSeq <= lastSeenSeqRef.current) return;
        if (state.emissionSeq != null) lastSeenSeqRef.current = state.emissionSeq;
        setConversation(state);
        if (state.conversationId) {
          conversationIdRef.current = String(state.conversationId);
        } else if ((state.phase || 'IDLE') === 'IDLE') {
          conversationIdRef.current = null;
        }
        const phase = state.phase || 'IDLE';
        // Clear convRecording unless the phase is one where the mic is open.
        if (phase !== 'READY_TO_RECORD' && phase !== 'RECORDING') setConvRecording(false);
        switch (phase) {
          case 'IDLE':
            lastSeenSeqRef.current = -1;
            if (!['history', 'settings', 'history_detail', 'history_turn_report', 'topic_choice'].includes(routeRef.current)) {
              replaceRoute('home');
              setTab('home');
            }
            break;
          case 'RECORDING':
            replaceRoute('conversation_recording');
            break;
          case 'READY_TO_RECORD':
          case 'READY_FOR_NEXT':
            replaceRoute(state.currentTurnIndex === 0 ? 'conversation_intro' : 'conversation_question');
            break;
          case 'WARMING_UP':
          case 'TRANSCRIBING':
          case 'AWAITING_QUESTION':
          case 'FINISHING':
            replaceRoute('conversation_waiting');
            break;
          case 'GENERATING_OVERVIEW':
            replaceRoute('conversation_generating_overview');
            break;
          case 'COMPLETED':
            {
              const restoredState = startupRestoreRef.current || normalizeNavState(readNavState());
              if (restoredState && restoredState.route === 'conversation_turn_report') {
                const restoredTurn = Number(restoredState.selectedTurn) || 0;
                selectedTurnRef.current = restoredTurn;
                setSelectedTurn(restoredTurn);
                replaceRoute('conversation_turn_report');
                startupRestoreRef.current = null;
              } else {
                replaceRoute('conversation_summary');
              }
            }
            refreshHistory();
            break;
          case 'CANCELLED':
            lastSeenSeqRef.current = -1;
            resetNavigation('home');
            setTab('home');
            setConversation(null);
            break;
          case 'ERROR':
            setError(state.errorMessage || 'Conversation failed.');
            navigateRoute('error');
            break;
          default:
            break;
        }
      },
      onAndroidBack() {
        const cur = routeRef.current;
        if (cur === 'home' || cur === 'setup') return false;
        if (cur === 'recording' || cur === 'processing' || cur === 'conversation_recording' || cur === 'conversation_waiting' || cur === 'conversation_generating_overview') {
          return true;
        }
        if (cur === 'conversation_turn_report') {
          replaceRoute('conversation_summary');
          return true;
        }
        if (cur === 'history_turn_report') {
          replaceRoute('history_detail');
          return true;
        }
        if (cur === 'history_detail') {
          replaceRoute('history');
          setTab('history');
          return true;
        }
        if (cur && cur.startsWith('conversation_')) {
          endConversation();
          return true;
        }
        const previous = backStackRef.current.pop();
        if (previous && previous !== cur) {
          replaceRoute(previous);
          return true;
        }
        replaceRoute('home');
        setTab('home');
        return true;
      },
    };
    if (window.VoiceCoachAndroid && window.VoiceCoachAndroid.ready) window.VoiceCoachAndroid.ready();
    if (window.VoiceCoachAndroid && window.VoiceCoachAndroid.getConversationHistory) window.VoiceCoachAndroid.getConversationHistory();
    if (window.VoiceCoachAndroid && window.VoiceCoachAndroid.getSettings) window.VoiceCoachAndroid.getSettings();
    const restoredState = startupRestoreRef.current || normalizeNavState(readNavState());
    const restoreDetailId = restoredState && (restoredState.selectedHistoryId || restoredState.conversationId);
    if (restoredState && (
        restoredState.route === 'history_detail' ||
        restoredState.route === 'history_turn_report' ||
        restoredState.route === 'conversation_summary' ||
        restoredState.route === 'conversation_turn_report'
      ) && restoreDetailId &&
      window.VoiceCoachAndroid && window.VoiceCoachAndroid.getConversationDetail) {
      selectedHistoryIdRef.current = restoredState.selectedHistoryId ? String(restoredState.selectedHistoryId) : null;
      conversationIdRef.current = restoredState.conversationId ? String(restoredState.conversationId) : null;
      selectedTurnRef.current = Number(restoredState.selectedTurn) || 0;
      setSelectedTurn(selectedTurnRef.current);
      setHistoryDetailLoading(true);
      window.VoiceCoachAndroid.getConversationDetail(String(restoreDetailId));
    }
  }, []);

  const showScoreReasons = !settings || settings.showScoreReasons !== false;
  const latestHistory = history && history.length > 0 ? history[0] : null;
  const latestHomeSession = latestHistory
    ? {
        avg: latestHistory.avgScore,
        topic: latestHistory.title || latestHistory.starterPrompt || 'CoachTalk session',
        date: formatHistoryDate(latestHistory.completedAt || latestHistory.startedAt),
        top: dimensionLabel(latestHistory.strongestDimension),
        focus: dimensionLabel(latestHistory.weakestDimension),
        turnCount: latestHistory.turnCount,
        trend: latestHistory.trend,
      }
    : null;

  let screen;
  if (route === 'setup') {
    screen = <ModelSetup
      theme={theme}
      status={modelStatus}
      download={modelDownload}
      error={modelError}
      onDownload={() => { if (window.VoiceCoachAndroid) window.VoiceCoachAndroid.downloadModels(); }}
      onContinue={() => replaceRoute('home')}
    />;
  } else if (route === 'recording') {
    screen = <Screens.Recording theme={theme} secondsLeft={secondsLeft} total={60} minPartialSeconds={5}
      onAnalyzePartial={() => { if (window.VoiceCoachAndroid) window.VoiceCoachAndroid.stopAndAnalyze(); }}
      onDiscard={() => { if (window.VoiceCoachAndroid) window.VoiceCoachAndroid.discardRecording(); }}
    />;
  } else if (route === 'processing') {
    const longMsg = (rawProgress.includes('Generating coaching report') && gemmaElapsedSec > 12)
      ? `Generating coaching… ${gemmaElapsedSec}s (this can take up to a minute on the first run)`
      : null;
    screen = <Screens.Processing theme={theme} stepIndex={stepIndex} percent={percent}
      extraMessage={longMsg}
      onCancel={() => {
        if (window.VoiceCoachAndroid) window.VoiceCoachAndroid.cancelAnalysis();
        resetNavigation('home');
      }} />;
  } else if (route === 'report' && report) {
    screen = <Screens.Report theme={theme} report={report} viz="mixed" showReasonAlways={showScoreReasons}
      onBack={() => { replaceRoute('home'); setTab('home'); }} onNew={() => {
        if (window.VoiceCoachAndroid) window.VoiceCoachAndroid.record();
      }} />;
  } else if (route === 'topic_choice') {
    screen = <Screens.TopicChoice
      theme={theme}
      disabled={Boolean(conversation && [
        'WARMING_UP','RECORDING','READY_TO_RECORD','READY_FOR_NEXT',
        'TRANSCRIBING','AWAITING_QUESTION','FINISHING','GENERATING_OVERVIEW',
      ].includes(conversation.phase))}
      onBack={() => replaceRoute('home')}
      onStartRandom={startRandomConversation}
      onStartCustom={startCustomConversation}
    />;
  } else if (route === 'conversation_intro') {
    screen = <Screens.TurnPrompt
      theme={theme}
      question={conversation && (conversation.starterPrompt || 'Speak freely about any topic')}
      turnIndex={(conversation && conversation.currentTurnIndex) || 0}
      totalTurns={(conversation && conversation.totalTurns) || 3}
      pendingReports={(conversation && conversation.pendingReports) || 0}
      onRecord={startConversationRecording}
      onEnd={endConversation}
    />;
  } else if (route === 'conversation_recording') {
    const turnIdx = (conversation && conversation.currentTurnIndex) || 0;
    const total = (conversation && conversation.totalTurns) || 3;
    screen = <Screens.TurnRecording
      theme={theme}
      question={(conversation && (conversation.activeQuestion || conversation.starterPrompt)) || ''}
      turnIndex={turnIdx}
      totalTurns={total}
      secondsLeft={convSecondsLeft}
      total={CONVERSATION_TURN_SECONDS}
      minSec={10}
      onSubmit={submitConversationTurn}
      onDiscard={discardConversationTurn}
    />;
  } else if (route === 'conversation_waiting') {
    const phase = (conversation && conversation.phase) || '';
    const message = phase === 'TRANSCRIBING'      ? 'Transcribing your answer…'
      : phase === 'AWAITING_QUESTION' ? 'Preparing next question…'
      : phase === 'WARMING_UP'        ? 'Warming up models…'
      : phase === 'FINISHING'         ? 'Finishing your last report…'
      : 'Processing…';
    screen = <Screens.TurnProcessing
      theme={theme}
      phase={phase}
      message={message}
      pendingReports={(conversation && conversation.pendingReports) || 0}
      onCancel={endConversation}
    />;
  } else if (route === 'conversation_question') {
    const turnIdx = (conversation && conversation.currentTurnIndex) || 0;
    const total = (conversation && conversation.totalTurns) || 3;
    screen = <Screens.TurnPrompt
      theme={theme}
      question={conversation && conversation.activeQuestion}
      turnIndex={turnIdx}
      totalTurns={total}
      pendingReports={(conversation && conversation.pendingReports) || 0}
      onRecord={startConversationRecording}
      onEnd={endConversation}
    />;
  } else if (route === 'conversation_generating_overview') {
    screen = <Screens.TurnProcessing
      theme={theme}
      phase="GENERATING_OVERVIEW"
      message="Building your session overview..."
      pendingReports={0}
      onCancel={endConversation}
    />;
  } else if (route === 'conversation_summary') {
    screen = <Screens.SessionComplete theme={theme} conversation={conversation} onDone={endConversation}
      onViewTurn={(idx) => { selectTurn(idx); navigateRoute('conversation_turn_report'); }} />;
  } else if (route === 'conversation_turn_report') {
    const turnReports = (conversation && conversation.turnReports) || [];
    const turnReport = turnReports.find(r => r.index === selectedTurn);
    const reportPayload = turnReport ? {
      createdAtMs: turnReport.createdAt,
      processingMs: turnReport.processingMs,
      transcript: turnReport.transcript,
      sentences: turnReport.sentences || [],
      scores: turnReport.scores || {},
      scoreReasons: turnReport.scoreReasons || {},
      scoreConfidences: turnReport.scoreConfidences || {},
      synthesis: turnReport.observations,
      coachingText: turnReport.recommendation,
      exercise: turnReport.exercise,
      priorityDimension: turnReport.priorityDimension,
    } : null;
    screen = reportPayload
      ? <Screens.Report theme={theme} report={reportPayload} viz="mixed" showReasonAlways={showScoreReasons}
          onBack={() => replaceRoute('conversation_summary')}
          onNew={() => replaceRoute('conversation_summary')}
          bottomActionLabel="Back to session"
          bottomActionIcon="arrow-l"
          onBottomAction={() => replaceRoute('conversation_summary')} />
      : <Screens.TurnProcessing theme={theme} phase="GENERATING_OVERVIEW" message="Building your report..." onCancel={endConversation} />;
  } else if (route === 'history') {
    screen = <NativeHistory
      theme={theme}
      sessions={history}
      loading={historyLoading}
      error={historyError}
      onOpen={openHistorySession}
      onRecord={() => navigateRoute('topic_choice')}
      onRefresh={refreshHistory}
    />;
  } else if (route === 'history_detail') {
    screen = <NativeSessionDetail
      theme={theme}
      session={selectedHistorySession}
      loading={historyDetailLoading}
      error={historyDetailError}
      onBack={() => { replaceRoute('history'); setTab('history'); refreshHistory(); }}
      onViewTurn={(idx) => { selectTurn(idx); navigateRoute('history_turn_report'); }}
      onDelete={() => selectedHistorySession && deleteHistorySession(selectedHistorySession.conversationId)}
    />;
  } else if (route === 'history_turn_report') {
    const turnReports = (selectedHistorySession && selectedHistorySession.turnReports) || [];
    const turnReport = turnReports.find(r => r.index === selectedTurn);
    const reportPayload = turnReport ? {
      createdAtMs: turnReport.createdAt,
      processingMs: turnReport.processingMs,
      transcript: turnReport.transcript,
      sentences: turnReport.sentences || [],
      scores: turnReport.scores || {},
      scoreReasons: turnReport.scoreReasons || {},
      scoreConfidences: turnReport.scoreConfidences || {},
      synthesis: turnReport.observations,
      coachingText: turnReport.recommendation,
      exercise: turnReport.exercise,
      priorityDimension: turnReport.priorityDimension,
    } : null;
    screen = reportPayload
      ? <Screens.Report theme={theme} report={reportPayload} viz="mixed" showReasonAlways={showScoreReasons}
          onBack={() => replaceRoute('history_detail')}
          onNew={() => replaceRoute('history_detail')}
          bottomActionLabel="Back to session"
          bottomActionIcon="arrow-l"
          onBottomAction={() => replaceRoute('history_detail')} />
      : <NativeSessionDetail theme={theme} session={selectedHistorySession} loading={false} error="That report is unavailable." onBack={() => replaceRoute('history')} onViewTurn={() => {}} onDelete={() => {}} />;
  } else if (route === 'settings') {
    screen = <NativeSettings
      theme={theme}
      settings={settings}
      error={settingsError}
      onToggle={updateSetting}
      onDownload={() => { if (window.VoiceCoachAndroid) window.VoiceCoachAndroid.downloadModels(); }}
      onDeleteAll={deleteAllHistory}
    />;
  } else if (route === 'error') {
    screen = <NativeError theme={theme} message={error} onBack={() => { replaceRoute('home'); setTab('home'); }} />;
  } else {
    screen = (
      <div style={{ height: '100%', minHeight: 0, display: 'flex', flexDirection: 'column', background: theme.bg }}>
        <div style={{ flex: 1, minHeight: 0, overflow: 'hidden' }}>
          <Screens.Home theme={theme}
            onRecord={() => {
              if (window.VoiceCoachAndroid) window.VoiceCoachAndroid.record();
            }}
            onPickFile={() => {
              if (window.VoiceCoachAndroid) window.VoiceCoachAndroid.pickFile();
            }}
            onOpenLast={() => {
              if (latestHistory) openHistorySession(latestHistory.id);
              else if (report) navigateRoute('report');
            }}
            hasHistory={Boolean(latestHomeSession)}
            lastSession={latestHomeSession}
            sessionCount={Array.isArray(history) ? history.length : undefined}
            onStartCoachTalk={() => navigateRoute('topic_choice')}
          />
        </div>
      </div>
    );
  }

  const showTabs = route === 'home' || route === 'history' || route === 'settings';

  return (
    <div style={{ width: '100vw', minHeight: '100vh', background: theme.bg, fontFamily: TYPE.sans }}>
      {interruptedNotice && (
        <div style={{ position: 'fixed', top: 0, left: 0, right: 0, zIndex: 9999, background: '#C97B4B',
          padding: '10px 16px', display: 'flex', alignItems: 'center', justifyContent: 'space-between' }}>
          <span style={{ color: '#fff', fontSize: 13, flex: 1, fontFamily: TYPE.sans }}>
            Your last session was interrupted and could not be recovered.
          </span>
          <button onClick={() => setInterruptedNotice(false)}
            style={{ background: 'none', border: 'none', color: '#fff', fontSize: 18, cursor: 'pointer', padding: '0 0 0 12px', lineHeight: 1 }}>
            ✕
          </button>
        </div>
      )}
      <div style={{ height: '100vh', overflow: 'hidden', background: theme.bg, display: 'flex', flexDirection: 'column' }}>
        <div style={{ flex: 1, minHeight: 0, overflow: 'hidden' }}>{screen}</div>
        {showTabs && <TabBar tab={tab} onTab={goTopTab} theme={theme}/>}
      </div>
    </div>
  );
}

ReactDOM.createRoot(document.getElementById('root')).render(<NativeApp/>);
