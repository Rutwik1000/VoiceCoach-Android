// VoiceCoach — root component, navigation state machine, tweaks integration

const { useState: useS, useEffect: useE, useRef: useR } = React;

const TWEAK_DEFAULTS = /*EDITMODE-BEGIN*/{
  "theme": "warm",
  "accent": "terracotta",
  "scoreViz": "mixed",
  "showReasonAlways": false,
  "demoSpeed": "fast"
}/*EDITMODE-END*/;

function App() {
  const [tweaks, setTweak] = useTweaks(TWEAK_DEFAULTS);
  const theme = useTheme(tweaks.theme, tweaks.accent);

  // Nav state — single Activity, route by string
  const [route, setRoute] = useS('home'); // home | recording | processing | report | history | session-detail | settings
  const [tab, setTab] = useS('home');     // bottom-tab nav for top-level screens

  // Recording / processing state
  const [secondsLeft, setSecondsLeft] = useS(60);
  const [stepIndex, setStepIndex] = useS(0);
  const [percent, setPercent] = useS(0);

  // Demo speed (for the prototype)
  const speedFactor = tweaks.demoSpeed === 'real' ? 1 : tweaks.demoSpeed === 'slow' ? 0.2 : 0.05;

  // Recording timer
  useE(() => {
    if (route !== 'recording') return;
    setSecondsLeft(60);
    const tick = 1000 * speedFactor;
    const start = Date.now();
    const id = setInterval(() => {
      const elapsed = (Date.now() - start) / tick;
      const left = Math.max(0, 60 - elapsed);
      setSecondsLeft(Math.ceil(left));
      if (left <= 0) {
        clearInterval(id);
        setRoute('processing');
      }
    }, 100);
    return () => clearInterval(id);
  }, [route, speedFactor]);

  // Processing timer
  useE(() => {
    if (route !== 'processing') return;
    setStepIndex(0);
    setPercent(0);
    const totalMs = 8000 * speedFactor / 0.05; // 8s base, scales with speed
    const start = Date.now();
    const id = setInterval(() => {
      const e = (Date.now() - start) / totalMs;
      const pct = Math.min(100, Math.round(e * 100));
      setPercent(pct);
      const step = Math.min(PROGRESS_STEPS.length - 1, Math.floor(e * PROGRESS_STEPS.length));
      setStepIndex(step);
      if (e >= 1) {
        clearInterval(id);
        setTimeout(() => setRoute('report'), 200);
      }
    }, 80);
    return () => clearInterval(id);
  }, [route, speedFactor]);

  // Tab switch
  const goTab = (t) => {
    setTab(t);
    if (t === 'home') setRoute('home');
    else if (t === 'history') setRoute('history');
    else if (t === 'settings') setRoute('settings');
  };

  // Show tab bar only on top-level screens
  const showTabs = route === 'home' || route === 'history' || route === 'settings';

  let screen;
  switch (route) {
    case 'home':
      screen = <Screens.Home theme={theme}
        onRecord={() => setRoute('recording')}
        onPickFile={() => setRoute('processing')}
        onOpenLast={() => setRoute('report')}
        hasHistory={true}
        lastSession={MOCK_HISTORY[1]}
      />;
      break;
    case 'recording':
      screen = <Screens.Recording theme={theme}
        secondsLeft={secondsLeft} total={60}
        onStop={() => setRoute('processing')}
      />;
      break;
    case 'processing':
      screen = <Screens.Processing theme={theme}
        stepIndex={stepIndex} percent={percent}
        onCancel={() => setRoute('home')}
      />;
      break;
    case 'report':
      screen = <Screens.Report theme={theme}
        report={MOCK_REPORT}
        viz={tweaks.scoreViz}
        showReasonAlways={tweaks.showReasonAlways}
        onBack={() => { setTab('home'); setRoute('home'); }}
        onNew={() => setRoute('recording')}
      />;
      break;
    case 'history':
      screen = <Screens.History theme={theme}
        sessions={MOCK_HISTORY}
        onOpen={() => setRoute('report')}
        onRecord={() => setRoute('recording')}
      />;
      break;
    case 'settings':
      screen = <Screens.Settings theme={theme}/>;
      break;
    default:
      screen = null;
  }

  // Status bar uses dark icons on warm theme, light on performance
  const statusBarDark = theme.statusBarDark;

  return (
    <div style={{
      width: '100vw', minHeight: '100vh',
      background: theme.canvas,
      display: 'flex', alignItems: 'center', justifyContent: 'center',
      padding: '32px 16px',
      fontFamily: TYPE.sans,
      transition: 'background 200ms ease',
    }}>
      <div style={{
        width: 412, height: 892, borderRadius: 44, padding: 8,
        background: theme.statusBarDark ? '#0a0c10' : '#cfc4ad',
        boxShadow: '0 40px 100px -20px rgba(0,0,0,0.35), 0 0 0 1px rgba(0,0,0,0.05)',
        position: 'relative',
      }}>
        <div style={{
          width: '100%', height: '100%', borderRadius: 36, overflow: 'hidden',
          background: theme.bg, position: 'relative',
          display: 'flex', flexDirection: 'column',
        }}>
          {/* Status bar */}
          <CustomStatusBar theme={theme} dark={statusBarDark}/>
          {/* Screen body */}
          <div style={{ flex: 1, minHeight: 0, position: 'relative', overflow: 'hidden' }}>
            {screen}
          </div>
          {/* Tab bar (only top-level) */}
          {showTabs && <TabBar tab={tab} onTab={goTab} theme={theme}/>}
          {/* Gesture nav */}
          <div style={{
            height: 22, background: theme.bg,
            display: 'flex', alignItems: 'center', justifyContent: 'center',
          }}>
            <div style={{
              width: 116, height: 4, borderRadius: 2,
              background: statusBarDark ? '#fff' : '#000', opacity: 0.45,
            }}/>
          </div>
        </div>
      </div>

      {/* Tweaks panel — host-driven */}
      <TweaksPanel title="Tweaks">
        <TweakSection label="Theme"/>
        <TweakRadio
          label="Mood"
          value={tweaks.theme}
          options={[{ value: 'warm', label: 'Warm' }, { value: 'performance', label: 'Perform' }]}
          onChange={v => setTweak('theme', v)}
        />
        <TweakRadio
          label="Accent"
          value={tweaks.accent}
          options={[
            { value: 'terracotta', label: 'Clay' },
            { value: 'sage',       label: 'Sage' },
            { value: 'ink',        label: 'Ink'  },
          ]}
          onChange={v => setTweak('accent', v)}
        />

        <TweakSection label="Report"/>
        <TweakSelect
          label="Score viz"
          value={tweaks.scoreViz}
          options={[
            { value: 'mixed', label: 'Radar + bars' },
            { value: 'bars',  label: 'Bars only' },
            { value: 'rings', label: 'Rings' },
          ]}
          onChange={v => setTweak('scoreViz', v)}
        />
        <TweakToggle
          label="Always show reasons"
          value={tweaks.showReasonAlways}
          onChange={v => setTweak('showReasonAlways', v)}
        />

        <TweakSection label="Demo"/>
        <TweakRadio
          label="Speed"
          value={tweaks.demoSpeed}
          options={[
            { value: 'fast', label: 'Fast' },
            { value: 'slow', label: 'Slow' },
            { value: 'real', label: 'Real' },
          ]}
          onChange={v => setTweak('demoSpeed', v)}
        />
        <TweakButton label="Go to recording" onClick={() => setRoute('recording')}/>
        <TweakButton label="Go to processing" onClick={() => setRoute('processing')}/>
        <TweakButton label="Go to report" onClick={() => setRoute('report')}/>
      </TweaksPanel>
    </div>
  );
}

// Custom status bar — replaces the Material starter's
function CustomStatusBar({ theme, dark }) {
  const c = dark ? '#fff' : theme.ink;
  return (
    <div style={{
      height: 36, background: theme.bg, position: 'relative',
      display: 'flex', alignItems: 'center', justifyContent: 'space-between',
      padding: '0 22px',
    }}>
      <span style={{ fontFamily: TYPE.sans, fontSize: 13, fontWeight: 500, color: c }}>9:24</span>
      <div style={{
        position: 'absolute', left: '50%', top: 8, transform: 'translateX(-50%)',
        width: 22, height: 22, borderRadius: '50%', background: '#000',
      }}/>
      <div style={{ display: 'flex', alignItems: 'center', gap: 6, color: c }}>
        <Icon name="wave" size={14} color={c} stroke={2}/>
        <svg width="18" height="12" viewBox="0 0 18 12" fill="none">
          <rect x="0.5" y="0.5" width="14" height="11" rx="2" stroke={c}/>
          <rect x="2" y="2" width="9" height="8" fill={c}/>
          <rect x="15" y="4" width="2" height="4" rx="0.5" fill={c}/>
        </svg>
      </div>
    </div>
  );
}

ReactDOM.createRoot(document.getElementById('root')).render(<App/>);
