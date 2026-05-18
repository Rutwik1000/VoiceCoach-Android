// Reusable primitives + score visualisations
// Depends on globals from app/tokens.jsx and app/data.jsx

const { useState, useEffect, useRef, useMemo } = React;

// ─── Icons (inline, monochromatic, 1.5px stroke) ──────────────────────────
function Icon({ name, size = 20, color = 'currentColor', stroke = 1.5 }) {
  const p = { width: size, height: size, viewBox: '0 0 24 24', fill: 'none', stroke: color, strokeWidth: stroke, strokeLinecap: 'round', strokeLinejoin: 'round' };
  switch (name) {
    case 'mic':       return <svg {...p}><rect x="9" y="3" width="6" height="12" rx="3"/><path d="M5 11a7 7 0 0014 0M12 18v3"/></svg>;
    case 'square':    return <svg {...p}><rect x="6" y="6" width="12" height="12" rx="1"/></svg>;
    case 'play':      return <svg {...p}><path d="M7 5l12 7-12 7V5z" fill={color}/></svg>;
    case 'pause':     return <svg {...p}><rect x="7" y="5" width="3.5" height="14"/><rect x="13.5" y="5" width="3.5" height="14"/></svg>;
    case 'file':      return <svg {...p}><path d="M14 3H7a2 2 0 00-2 2v14a2 2 0 002 2h10a2 2 0 002-2V8l-5-5z"/><path d="M14 3v5h5"/></svg>;
    case 'clock':     return <svg {...p}><circle cx="12" cy="12" r="9"/><path d="M12 7v5l3 2"/></svg>;
    case 'arrow-r':   return <svg {...p}><path d="M5 12h14M13 6l6 6-6 6"/></svg>;
    case 'arrow-l':   return <svg {...p}><path d="M19 12H5M11 6l-6 6 6 6"/></svg>;
    case 'arrow-u':   return <svg {...p}><path d="M12 19V5M6 11l6-6 6 6"/></svg>;
    case 'arrow-d':   return <svg {...p}><path d="M12 5v14M18 13l-6 6-6-6"/></svg>;
    case 'check':     return <svg {...p}><path d="M5 12l5 5 9-11"/></svg>;
    case 'x':         return <svg {...p}><path d="M6 6l12 12M6 18L18 6"/></svg>;
    case 'sparkle':   return <svg {...p}><path d="M12 4v6m0 4v6M4 12h6m4 0h6"/><path d="M7 7l3 3M14 14l3 3M17 7l-3 3M10 14l-3 3" opacity="0.5"/></svg>;
    case 'flame':     return <svg {...p}><path d="M12 3c2 4 5 6 5 10a5 5 0 11-10 0c0-2 1-3 1-5 1 2 2 3 4 1z"/></svg>;
    case 'wave':      return <svg {...p}><path d="M3 12h2l2-7 3 14 3-10 3 7 2-4h3"/></svg>;
    case 'radar':     return <svg {...p}><circle cx="12" cy="12" r="9"/><circle cx="12" cy="12" r="5"/><circle cx="12" cy="12" r="1.5" fill={color}/></svg>;
    case 'history':   return <svg {...p}><path d="M3 12a9 9 0 109-9 9 9 0 00-7 3.3M3 4v4h4M12 7v5l3 2"/></svg>;
    case 'home':      return <svg {...p}><path d="M3 11l9-8 9 8M5 10v10h5v-6h4v6h5V10"/></svg>;
    case 'gear':      return <svg {...p}><circle cx="12" cy="12" r="3"/><path d="M19 12a7 7 0 00-.1-1.2l2-1.6-2-3.4-2.4.9a7 7 0 00-2-1.2L14 3h-4l-.5 2.5a7 7 0 00-2 1.2l-2.4-.9-2 3.4 2 1.6A7 7 0 005 12a7 7 0 00.1 1.2l-2 1.6 2 3.4 2.4-.9a7 7 0 002 1.2L10 21h4l.5-2.5a7 7 0 002-1.2l2.4.9 2-3.4-2-1.6c.06-.4.1-.8.1-1.2z"/></svg>;
    case 'share':     return <svg {...p}><path d="M4 12v7a2 2 0 002 2h12a2 2 0 002-2v-7M16 6l-4-4-4 4M12 2v14"/></svg>;
    case 'expand':    return <svg {...p}><path d="M9 3H3v6M21 9V3h-6M3 15v6h6M15 21h6v-6"/></svg>;
    case 'ear':       return <svg {...p}><path d="M8 21a5 5 0 01-5-5V9a7 7 0 1114 0c0 4-3 5-3 8a3 3 0 01-6 0v-2"/></svg>;
    case 'pen':       return <svg {...p}><path d="M16 3l5 5-12 12-6 1 1-6L16 3z"/></svg>;
    case 'compass':   return <svg {...p}><circle cx="12" cy="12" r="9"/><path d="M16 8l-2 6-6 2 2-6 6-2z" fill={color} stroke="none"/></svg>;
    case 'quill':     return <svg {...p}><path d="M20 4S14 4 9 9s-5 11-5 11 6 0 11-5 5-11 5-11zM4 20l8-8"/></svg>;
    case 'spark':     return <svg {...p}><path d="M12 2l2.5 7.5L22 12l-7.5 2.5L12 22l-2.5-7.5L2 12l7.5-2.5L12 2z"/></svg>;
    case 'dot':       return <svg {...p}><circle cx="12" cy="12" r="4" fill={color}/></svg>;
    case 'replay':    return <svg {...p}><path d="M3 12a9 9 0 109-9M3 4v4h4"/><path d="M9 14l3-2-3-2"/></svg>;
    default:          return null;
  }
}

// ─── Card ────────────────────────────────────────────────────────────────
function Card({ children, theme, style = {}, padded = true, soft = false }) {
  return (
    <div style={{
      background: soft ? theme.paperAlt : theme.paper,
      border: `1px solid ${theme.hairline}`,
      borderRadius: 16,
      padding: padded ? 18 : 0,
      ...style,
    }}>{children}</div>
  );
}

// ─── Pill / Chip ─────────────────────────────────────────────────────────
function Pill({ children, theme, tone = 'neutral', style = {} }) {
  const map = {
    neutral: { bg: theme.chip, fg: theme.inkSoft, bd: theme.hairline },
    accent:  { bg: theme.accent, fg: theme.paper, bd: theme.accent },
    good:    { bg: 'transparent', fg: theme.good, bd: theme.good },
    warn:    { bg: 'transparent', fg: theme.warn, bd: theme.warn },
    danger:  { bg: 'transparent', fg: theme.danger, bd: theme.danger },
  };
  const c = map[tone];
  return (
    <span style={{
      display: 'inline-flex', alignItems: 'center', gap: 6,
      padding: '4px 10px', borderRadius: 999,
      fontFamily: TYPE.sans, fontSize: 12, fontWeight: 500,
      letterSpacing: 0.2,
      background: c.bg, color: c.fg, border: `1px solid ${c.bd}`,
      ...style,
    }}>{children}</span>
  );
}

// ─── Bar score viz ───────────────────────────────────────────────────────
function ScoreBar({ score, theme, big = false }) {
  const bucket = scoreBucket(score);
  const value = scoreValue(score);
  const color = hasScore(score) ? theme[bucket] : theme.mutedSoft;
  const segs = 10;
  return (
    <div style={{ display: 'flex', gap: big ? 4 : 3, alignItems: 'center' }}>
      {Array.from({ length: segs }, (_, i) => (
        <div key={i} style={{
          width: big ? 14 : 8, height: big ? 18 : 10,
          borderRadius: 2,
          background: i < Math.round(value) ? color : theme.hairline,
        }}/>
      ))}
    </div>
  );
}

// ─── Ring score viz ──────────────────────────────────────────────────────
function ScoreRing({ score, theme, size = 56 }) {
  const r = size / 2 - 4;
  const c = 2 * Math.PI * r;
  const value = scoreValue(score);
  const filled = (value / 10) * c;
  const color = hasScore(score) ? theme[scoreBucket(score)] : theme.mutedSoft;
  return (
    <svg width={size} height={size}>
      <circle cx={size/2} cy={size/2} r={r} fill="none" stroke={theme.hairline} strokeWidth={3} />
      <circle cx={size/2} cy={size/2} r={r} fill="none" stroke={color} strokeWidth={3}
              strokeDasharray={`${filled} ${c}`} strokeLinecap="round"
              transform={`rotate(-90 ${size/2} ${size/2})`} />
      <text x="50%" y="50%" textAnchor="middle" dy="0.35em"
            fontFamily={TYPE.sans} fontSize={size * 0.35} fontWeight={600} fill={theme.ink}>
        {formatDisplayScore(score, 0)}
      </text>
    </svg>
  );
}

// ─── Radar / hexagon viz ─────────────────────────────────────────────────
function ScoreRadar({ scores, theme, size = 220, showLabels = true }) {
  scores = scores || {};
  const cx = size / 2, cy = size / 2;
  const radius = size * 0.36;
  const dims = DIMENSIONS;
  const points = dims.map((d, i) => {
    const angle = (i / dims.length) * Math.PI * 2 - Math.PI / 2;
    const v = scoreValue(scores[d.key]) / 10;
    return {
      x: cx + Math.cos(angle) * radius * v,
      y: cy + Math.sin(angle) * radius * v,
      lx: cx + Math.cos(angle) * (radius + 18),
      ly: cy + Math.sin(angle) * (radius + 18),
      label: d.label,
      angle,
    };
  });
  const pathD = points.map((p, i) => `${i === 0 ? 'M' : 'L'}${p.x.toFixed(1)},${p.y.toFixed(1)}`).join(' ') + ' Z';
  const gridLevels = [3/10, 5/10, 7/10, 1];
  return (
    <svg width={size} height={size} style={{ overflow: 'visible' }}>
      {/* concentric grid */}
      {gridLevels.map((lv, gi) => {
        const gp = dims.map((_, i) => {
          const a = (i / dims.length) * Math.PI * 2 - Math.PI / 2;
          return `${cx + Math.cos(a) * radius * lv},${cy + Math.sin(a) * radius * lv}`;
        }).join(' ');
        return <polygon key={gi} points={gp} fill="none" stroke={theme.hairline} strokeWidth={gi === gridLevels.length - 1 ? 1 : 0.5}/>;
      })}
      {/* axes */}
      {dims.map((_, i) => {
        const a = (i / dims.length) * Math.PI * 2 - Math.PI / 2;
        return <line key={i} x1={cx} y1={cy}
          x2={cx + Math.cos(a) * radius} y2={cy + Math.sin(a) * radius}
          stroke={theme.hairlineSoft} strokeWidth={0.5}/>;
      })}
      {/* polygon */}
      <path d={pathD} fill={theme.accent} fillOpacity={0.18} stroke={theme.accent} strokeWidth={1.5} strokeLinejoin="round"/>
      {/* vertices */}
      {points.map((p, i) => (
        <circle key={i} cx={p.x} cy={p.y} r={3} fill={theme.accent}/>
      ))}
      {/* labels */}
      {showLabels && points.map((p, i) => {
        const align = Math.cos(p.angle);
        const anchor = Math.abs(align) < 0.3 ? 'middle' : (align > 0 ? 'start' : 'end');
        const score = scores[dims[i].key];
        return (
          <g key={i}>
            <text x={p.lx} y={p.ly} textAnchor={anchor} dy="0.35em"
                  fontFamily={TYPE.sans} fontSize={11} fontWeight={500} fill={theme.muted} style={{letterSpacing: 0.3}}>
              {dims[i].label.toUpperCase()}
            </text>
            <text x={p.lx} y={p.ly + 12} textAnchor={anchor} dy="0.35em"
                  fontFamily={TYPE.display} fontSize={14} fill={theme.ink}>
              {formatDisplayScore(score, 0)}
            </text>
          </g>
        );
      })}
    </svg>
  );
}

// ─── ScoreRow — vertical list row ────────────────────────────────────────
function ScoreRow({ dim, score, reason, theme, viz = 'bar', expanded, onToggle, showReasonAlways }) {
  const [showInfo, setShowInfo] = useState(false);
  const bucket = scoreBucket(score);
  const value = scoreValue(score);
  const showReason = showReasonAlways || expanded || (hasScore(score) && value <= 4);
  const scoreDisplay = formatDisplayScore(score, 0);
  const explanation = dim.blurb || 'This score summarizes one part of your delivery.';
  const info = dim.info;
  const infoRows = info ? [
    ['Meaning', info.meaning],
    ['Measures', info.measures],
    ['Not', info.misses],
    ['Try', info.improve],
  ] : [];
  return (
    <div style={{
      padding: '14px 0',
      borderBottom: `1px solid ${theme.hairlineSoft}`,
      cursor: onToggle ? 'pointer' : 'default',
      position: 'relative',
    }} onClick={onToggle}>
      <div style={{ display: 'flex', alignItems: 'center', gap: 12 }}>
        <div style={{ flex: 1, minWidth: 0 }}>
          <div style={{
            display: 'flex', alignItems: 'center', gap: 6,
            fontFamily: TYPE.display, fontSize: 20, color: theme.ink, lineHeight: 1.1,
          }}>
            <span>{dim.label}</span>
            <button
              type="button"
              aria-label={`What ${dim.label} means`}
              onClick={(e) => { e.stopPropagation(); setShowInfo(v => !v); }}
              style={{
                width: 18, height: 18, borderRadius: 999,
                border: `1px solid ${theme.hairline}`,
                background: showInfo ? theme.ink : theme.chip,
                color: showInfo ? theme.paper : theme.muted,
                display: 'inline-flex', alignItems: 'center', justifyContent: 'center',
                padding: 0, cursor: 'pointer', fontFamily: TYPE.sans,
                fontSize: 11, fontWeight: 700, lineHeight: 1,
              }}
            >i</button>
          </div>
          <div style={{
            fontFamily: TYPE.sans, fontSize: 11, color: theme.muted, letterSpacing: 0.4,
            textTransform: 'uppercase', marginTop: 3,
          }}>{scoreLabel(score)}</div>
        </div>
        {viz === 'ring'
          ? <ScoreRing score={score} theme={theme} size={48}/>
          : <>
              <ScoreBar score={score} theme={theme} big/>
              <div style={{
                fontFamily: TYPE.display, fontSize: 22, color: theme.ink,
                width: 36, textAlign: 'right',
              }}>{scoreDisplay}<span style={{ color: theme.muted, fontSize: 14 }}>/10</span></div>
            </>
        }
      </div>
      {showInfo && (
        <div
          onClick={(e) => e.stopPropagation()}
          style={{
            position: 'absolute', left: 0, right: 0, top: 48, zIndex: 5,
            background: theme.ink, color: theme.paper,
            borderRadius: 12, padding: '12px 14px',
            boxShadow: '0 12px 28px rgba(0,0,0,0.18)',
            fontFamily: TYPE.sans, fontSize: 13, lineHeight: 1.45,
          }}
        >
          <div style={{ fontWeight: 700, marginBottom: 4 }}>{dim.label}</div>
          {info ? (
            <>
              <div style={{ opacity: 0.92, marginBottom: 8 }}>{info.question}</div>
              {infoRows.map(([label, text]) => (
                <div key={label} style={{ opacity: 0.86, marginTop: 4 }}>
                  <span style={{ fontWeight: 700 }}>{label}: </span>{text}
                </div>
              ))}
            </>
          ) : (
            <div style={{ opacity: 0.88 }}>{explanation}</div>
          )}
        </div>
      )}
      {showReason && reason && (
        <div style={{
          marginTop: 10, paddingLeft: 0,
          fontFamily: TYPE.sans, fontSize: 13, color: theme.inkSoft, lineHeight: 1.5,
          borderLeft: `2px solid ${theme[bucket]}`, paddingLeft: 12,
        }}>{normalizeDisplayScoreFractions(reason)}</div>
      )}
    </div>
  );
}

// ─── Big circular timer ──────────────────────────────────────────────────
function CircularTimer({ progress, label, sublabel, theme, size = 240, accentRing }) {
  const r = size / 2 - 14;
  const c = 2 * Math.PI * r;
  const filled = progress * c;
  return (
    <div style={{ position: 'relative', width: size, height: size }}>
      <svg width={size} height={size} style={{ position: 'absolute', inset: 0 }}>
        <circle cx={size/2} cy={size/2} r={r} fill="none" stroke={theme.hairline} strokeWidth={2}/>
        <circle cx={size/2} cy={size/2} r={r} fill="none"
                stroke={accentRing || theme.accent} strokeWidth={3} strokeLinecap="round"
                strokeDasharray={`${filled} ${c}`}
                transform={`rotate(-90 ${size/2} ${size/2})`}/>
      </svg>
      <div style={{
        position: 'absolute', inset: 0, display: 'flex', flexDirection: 'column',
        alignItems: 'center', justifyContent: 'center', gap: 4,
      }}>
        <div style={{
          fontFamily: TYPE.display, fontSize: 64, color: theme.ink, fontWeight: 300,
          lineHeight: 1, letterSpacing: -1,
        }}>{label}</div>
        {sublabel && (
          <div style={{
            fontFamily: TYPE.sans, fontSize: 12, color: theme.muted,
            letterSpacing: 1, textTransform: 'uppercase',
          }}>{sublabel}</div>
        )}
      </div>
    </div>
  );
}

// ─── Live waveform (animated SVG bars) ───────────────────────────────────
function LiveWaveform({ theme, active, bars = 28, color }) {
  const [tick, setTick] = useState(0);
  useEffect(() => {
    if (!active) return;
    const id = setInterval(() => setTick(t => t + 1), 80);
    return () => clearInterval(id);
  }, [active]);
  // Pseudo-random but stable per-bar amplitude
  const amps = useMemo(() => {
    const rng = (i, t) => {
      const x = Math.sin(i * 12.9898 + t * 0.13) * 43758.5453;
      return Math.abs(x - Math.floor(x));
    };
    return Array.from({ length: bars }, (_, i) => {
      // mix two sines for a more vocal pattern
      const a = Math.sin((i + tick) * 0.4) * 0.5 + 0.5;
      const b = rng(i, tick) * 0.6;
      return active ? Math.max(0.08, Math.min(1, a * 0.6 + b * 0.7)) : 0.08;
    });
  }, [tick, active, bars]);
  return (
    <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'center', gap: 4, height: 64 }}>
      {amps.map((a, i) => (
        <div key={i} style={{
          width: 3, height: `${Math.max(8, a * 100)}%`,
          background: color || theme.accent,
          borderRadius: 2,
          transition: 'height 80ms ease-out',
        }}/>
      ))}
    </div>
  );
}

// ─── Bottom tab bar ──────────────────────────────────────────────────────
function TabBar({ tab, onTab, theme }) {
  const tabs = [
    { id: 'home',    icon: 'home',    label: 'Coach'    },
    { id: 'history', icon: 'history', label: 'Sessions' },
    { id: 'settings',icon: 'gear',    label: 'Settings' },
  ];
  return (
    <div style={{
      display: 'flex', borderTop: `1px solid ${theme.hairline}`,
      background: theme.bg, paddingTop: 6, paddingBottom: 4,
    }}>
      {tabs.map(t => {
        const active = tab === t.id;
        return (
          <button key={t.id} onClick={() => onTab(t.id)} style={{
            flex: 1, background: 'none', border: 'none', cursor: 'pointer',
            padding: '6px 0', display: 'flex', flexDirection: 'column',
            alignItems: 'center', gap: 4,
            color: active ? theme.ink : theme.muted,
          }}>
            <Icon name={t.icon} size={22} stroke={active ? 1.8 : 1.4}/>
            <span style={{
              fontFamily: TYPE.sans, fontSize: 10, fontWeight: active ? 600 : 400,
              letterSpacing: 0.3,
            }}>{t.label}</span>
          </button>
        );
      })}
    </div>
  );
}

Object.assign(window, {
  Icon, Card, Pill, ScoreBar, ScoreRing, ScoreRadar, ScoreRow,
  CircularTimer, LiveWaveform, TabBar,
});
