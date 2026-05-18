// Remaining screens: History, SessionDetail, Settings

Screens.History = function HistoryScreen({ theme, sessions, onOpen, onRecord }) {
  return (
    <div style={{ height: '100%', display: 'flex', flexDirection: 'column', background: theme.bg }}>
      <ScreenHeader theme={theme}
        eyebrow="Sessions"
        title="Your practice"
        trailing={
          <button onClick={onRecord} style={{
            background: theme.ink, color: theme.paper, border: 'none',
            padding: '8px 14px', borderRadius: 999, cursor: 'pointer',
            display: 'flex', alignItems: 'center', gap: 6,
            fontFamily: TYPE.sans, fontSize: 12, fontWeight: 600,
          }}>
            <Icon name="mic" size={14} color={theme.paper}/> New
          </button>
        }
      />

      <div style={{ flex: 1, overflowY: 'auto', padding: '0 20px 24px' }}>
        {/* Trend strip */}
        <Card theme={theme} soft style={{ marginBottom: 18 }}>
          <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'flex-end', marginBottom: 14 }}>
            <div>
              <div style={{ fontFamily: TYPE.sans, fontSize: 11, color: theme.muted, letterSpacing: 0.6, textTransform: 'uppercase' }}>
                Average · last 4
              </div>
              <div style={{ fontFamily: TYPE.display, fontSize: 32, color: theme.ink, lineHeight: 1, marginTop: 4 }}>
                {formatDisplayScore(3.3, 1)}<span style={{ color: theme.muted, fontSize: 16 }}>/10</span>
              </div>
            </div>
            <Pill theme={theme} tone="good">
              <Icon name="arrow-u" size={12}/> +0.6 vs first
            </Pill>
          </div>

          {/* Sparkline */}
          <TrendChart sessions={sessions} theme={theme}/>
        </Card>

        {/* Session list */}
        <div style={{
          fontFamily: TYPE.sans, fontSize: 11, color: theme.muted,
          letterSpacing: 0.8, textTransform: 'uppercase', marginBottom: 8,
          padding: '0 4px',
        }}>All sessions</div>

        <div style={{ display: 'flex', flexDirection: 'column', gap: 10 }}>
          {sessions.map(s => (
            <div key={s.id} onClick={() => onOpen(s)} style={{
              background: theme.paper,
              border: `1px solid ${s.current ? theme.accent : theme.hairline}`,
              borderRadius: 14, padding: '14px 16px', cursor: 'pointer',
              display: 'flex', alignItems: 'center', gap: 14,
              position: 'relative',
            }}>
              <div style={{
                width: 44, height: 44, borderRadius: 12,
                background: theme.chip, display: 'flex',
                alignItems: 'center', justifyContent: 'center',
                fontFamily: TYPE.display, fontSize: 22, color: theme.ink,
              }}>{formatDisplayScore(s.avg, 1)}</div>
              <div style={{ flex: 1, minWidth: 0 }}>
                <div style={{ display: 'flex', alignItems: 'center', gap: 8, marginBottom: 2 }}>
                  <span style={{ fontFamily: TYPE.sans, fontSize: 11, color: theme.muted, letterSpacing: 0.4, textTransform: 'uppercase' }}>
                    {s.date}
                  </span>
                  {s.current && <Pill theme={theme} tone="accent" style={{ padding: '2px 8px', fontSize: 10 }}>Latest</Pill>}
                </div>
                <div style={{
                  fontFamily: TYPE.display, fontSize: 16, color: theme.ink,
                  whiteSpace: 'nowrap', overflow: 'hidden', textOverflow: 'ellipsis',
                }}>{s.topic}</div>
                <div style={{ fontFamily: TYPE.sans, fontSize: 12, color: theme.muted, marginTop: 2 }}>
                  <span style={{ color: theme.good }}>↑ {s.top}</span>
                  <span style={{ margin: '0 6px' }}>·</span>
                  <span style={{ color: theme.warn }}>↓ {s.low}</span>
                </div>
              </div>
              <Icon name="arrow-r" size={16} color={theme.muted}/>
            </div>
          ))}
        </div>
      </div>
    </div>
  );
};

function TrendChart({ sessions, theme }) {
  // Reverse so oldest is first (left)
  const data = [...sessions].reverse();
  const w = 280, h = 64, pad = 6;
  const xStep = (w - pad * 2) / (data.length - 1);
  const max = 7, min = 0;
  const points = data.map((s, i) => ({
    x: pad + i * xStep,
    y: h - pad - ((s.avg - min) / (max - min)) * (h - pad * 2),
    s,
  }));
  const path = points.map((p, i) => `${i === 0 ? 'M' : 'L'}${p.x.toFixed(1)},${p.y.toFixed(1)}`).join(' ');
  return (
    <svg viewBox={`0 0 ${w} ${h}`} style={{ width: '100%', height: 64 }}>
      <line x1={pad} y1={h - pad} x2={w - pad} y2={h - pad} stroke={theme.hairline} strokeWidth={1}/>
      <path d={path} fill="none" stroke={theme.accent} strokeWidth={2} strokeLinecap="round" strokeLinejoin="round"/>
      {points.map((p, i) => (
        <g key={i}>
          <circle cx={p.x} cy={p.y} r={4} fill={theme.paper} stroke={theme.accent} strokeWidth={2}/>
          {i === points.length - 1 && (
            <text x={p.x} y={p.y - 10} textAnchor="middle" fontFamily={TYPE.mono} fontSize={10} fill={theme.ink}>
              {formatDisplayScore(p.s.avg, 1)}
            </text>
          )}
        </g>
      ))}
    </svg>
  );
}

// ─── Settings (minimal) ────────────────────────────────────────────────
Screens.Settings = function SettingsScreen({ theme }) {
  return (
    <div style={{ height: '100%', display: 'flex', flexDirection: 'column', background: theme.bg }}>
      <ScreenHeader theme={theme} eyebrow="Settings" title="Preferences"/>
      <div style={{ flex: 1, overflowY: 'auto', padding: '0 20px 24px' }}>
        <Card theme={theme}>
          <SettingRow theme={theme} label="Recording length" value="60 seconds"/>
          <SettingRow theme={theme} label="On-device model" value="Gemma 4 E2B"/>
          <SettingRow theme={theme} label="Save audio after analysis" value="Off"/>
          <SettingRow theme={theme} label="Haptics" value="On" last/>
        </Card>

        <div style={{ height: 14 }}/>

        <Card theme={theme}>
          <SettingRow theme={theme} label="Coaching tone" value="Encouraging"/>
          <SettingRow theme={theme} label="Show score reasons" value="When ≤ 4" last/>
        </Card>

        <div style={{
          textAlign: 'center', padding: '24px 0 0', fontFamily: TYPE.sans, fontSize: 11, color: theme.muted,
          lineHeight: 1.6,
        }}>
          VoiceCoach v0.1 · Hackathon build<br/>
          Audio never leaves this device.
        </div>
      </div>
    </div>
  );
};

function SettingRow({ theme, label, value, last }) {
  return (
    <div style={{
      display: 'flex', justifyContent: 'space-between', alignItems: 'center',
      padding: '14px 0',
      borderBottom: last ? 'none' : `1px solid ${theme.hairlineSoft}`,
    }}>
      <span style={{ fontFamily: TYPE.sans, fontSize: 14, color: theme.ink }}>{label}</span>
      <span style={{ fontFamily: TYPE.sans, fontSize: 13, color: theme.muted }}>{value}</span>
    </div>
  );
}

Object.assign(window, { TrendChart, SettingRow });
