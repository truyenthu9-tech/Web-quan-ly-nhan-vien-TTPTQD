import React, { createContext, useContext, useEffect, useRef, useState } from 'react';
import { Icon } from './icons.jsx';

export const WALLPAPERS = [
  { id: 'sapphire', name: 'Sapphire', desc: 'Xanh hoàng gia', defaultAccent: 'cobalt', preview: 'radial-gradient(circle at 22% 24%, #8fb0ff 0%, transparent 52%), radial-gradient(circle at 80% 75%, #6fd3ff 0%, transparent 50%), linear-gradient(155deg, #060d2e, #142a78)' },
  { id: 'ember', name: 'Ember', desc: 'Than hồng rực', defaultAccent: 'ember', preview: 'radial-gradient(circle at 25% 22%, #ff5a1f 0%, transparent 55%), radial-gradient(circle at 80% 78%, #ffae42 0%, transparent 50%), linear-gradient(155deg, #140806, #2e120c)' },
  { id: 'cobalt', name: 'Cobalt', desc: 'Xanh điện quang', defaultAccent: 'cobalt', preview: 'radial-gradient(circle at 25% 25%, #2f62f0 0%, transparent 55%), radial-gradient(circle at 80% 70%, #ff6a2b 0%, transparent 52%), linear-gradient(155deg, #040824, #0c1d63)' },
  { id: 'blush', name: 'Blush', desc: 'Đào & tử đinh hương', defaultAccent: 'rose', preview: 'radial-gradient(circle at 25% 24%, #ffad8f 0%, transparent 55%), radial-gradient(circle at 80% 78%, #c3a3ff 0%, transparent 52%), linear-gradient(155deg, #f0cfc6, #fbece6)' },
  { id: 'citrus', name: 'Citrus', desc: 'Chanh vàng & lá', defaultAccent: 'saffron', preview: 'radial-gradient(circle at 25% 24%, #ffcc4d 0%, transparent 55%), radial-gradient(circle at 80% 78%, #b5d870 0%, transparent 52%), linear-gradient(155deg, #efe0b8, #fbf5e2)' },
];

export const ACCENTS = [
  { id: 'cobalt', name: 'Xanh Cobalt', color: '#2d63f0' },
  { id: 'ember', name: 'Cam Ember', color: '#e8531b' },
  { id: 'rose', name: 'Hồng Rose', color: '#d6335c' },
  { id: 'saffron', name: 'Vàng Saffron', color: '#e39a0e' },
];

const STORAGE_KEY = 'ptqd_ember_theme_v1';
const DEFAULTS = { bg: 'sapphire', theme: 'light', accent: 'cobalt', motion: 'on', density: 'comfortable' };

function loadSavedTheme() {
  try {
    const raw = localStorage.getItem(STORAGE_KEY);
    if (!raw) return DEFAULTS;
    const parsed = JSON.parse(raw);
    return {
      bg: WALLPAPERS.some(w => w.id === parsed.bg) ? parsed.bg : DEFAULTS.bg,
      theme: parsed.theme === 'dark' ? 'dark' : 'light',
      accent: ACCENTS.some(a => a.id === parsed.accent) ? parsed.accent : DEFAULTS.accent,
      motion: parsed.motion === 'off' ? 'off' : 'on',
      density: parsed.density === 'compact' ? 'compact' : 'comfortable',
    };
  } catch {
    return DEFAULTS;
  }
}

const ThemeContext = createContext(null);

export function ThemeProvider({ children }) {
  const [prefs, setPrefs] = useState(loadSavedTheme);

  useEffect(() => {
    const root = document.documentElement;
    root.dataset.bg = prefs.bg;
    root.dataset.theme = prefs.theme;
    root.dataset.accent = prefs.accent;
    root.dataset.motion = prefs.motion;
    root.dataset.density = prefs.density;
    try { localStorage.setItem(STORAGE_KEY, JSON.stringify(prefs)); } catch {}
  }, [prefs]);

  const setWallpaper = bg => {
    const found = WALLPAPERS.find(w => w.id === bg);
    setPrefs(prev => ({ ...prev, bg, accent: found ? found.defaultAccent : prev.accent }));
  };
  const setGlass = theme => setPrefs(prev => ({ ...prev, theme }));
  const toggleGlass = () => setPrefs(prev => ({ ...prev, theme: prev.theme === 'light' ? 'dark' : 'light' }));
  const setAccent = accent => setPrefs(prev => ({ ...prev, accent }));
  const toggleMotion = () => setPrefs(prev => ({ ...prev, motion: prev.motion === 'on' ? 'off' : 'on' }));
  const setDensity = density => setPrefs(prev => ({ ...prev, density }));

  return <ThemeContext.Provider value={{ prefs, setWallpaper, setGlass, toggleGlass, setAccent, toggleMotion, setDensity }}>
    {children}
  </ThemeContext.Provider>;
}

export function useTheme() {
  return useContext(ThemeContext);
}

export function WallpaperBackdrop() {
  return <div className="wall" aria-hidden="true">
    <div className="wall-orb wall-orb--1" />
    <div className="wall-orb wall-orb--2" />
    <div className="wall-orb wall-orb--3" />
    <div className="wall-orb wall-orb--4" />
  </div>;
}

export function ThemeCustomizer() {
  const { prefs, setWallpaper, setGlass, toggleGlass, setAccent, toggleMotion, setDensity } = useTheme();
  const [open, setOpen] = useState(false);
  const wrapRef = useRef(null);

  useEffect(() => {
    if (!open) return undefined;
    const onPointer = e => {
      if (wrapRef.current && !wrapRef.current.contains(e.target)) setOpen(false);
    };
    const onKey = e => {
      if (e.key === 'Escape') setOpen(false);
    };
    document.addEventListener('pointerdown', onPointer);
    document.addEventListener('keydown', onKey);
    return () => {
      document.removeEventListener('pointerdown', onPointer);
      document.removeEventListener('keydown', onKey);
    };
  }, [open]);

  return <div className="theme-tools" ref={wrapRef}>
    <button type="button" className={'tool' + (open ? ' is-active' : '')} aria-label="Tùy chỉnh hình nền và kính" aria-expanded={open}
      title="Hình nền & giao diện kính" onClick={() => setOpen(v => !v)}>
      <Icon name="palette" size={19} />
    </button>
    <button type="button" className="tool" aria-label={prefs.theme === 'light' ? 'Chuyển sang kính tối (Smoke)' : 'Chuyển sang kính sáng (Frost)'}
      title={prefs.theme === 'light' ? 'Chế độ Smoke (Kính tối)' : 'Chế độ Frost (Kính sáng)'} onClick={toggleGlass}>
      <Icon name={prefs.theme === 'light' ? 'sun' : 'moon'} size={19} />
    </button>
    <button type="button" className={'tool' + (prefs.motion === 'on' ? ' is-lit' : '')}
      aria-label={prefs.motion === 'on' ? 'Tắt hiệu ứng chuyển động' : 'Bật hiệu ứng chuyển động'}
      aria-pressed={prefs.motion === 'on'}
      title={prefs.motion === 'on' ? 'Hiệu ứng đang bật' : 'Hiệu ứng đang tắt'} onClick={toggleMotion}>
      <Icon name="sparkles" size={18} />
    </button>

    {open && <div className="glass-popover" role="dialog" aria-label="Tùy chỉnh giao diện Liquid Glass">
      <div className="popover-section">
        <span className="popover-label">HÌNH NỀN (WALLPAPER)</span>
        <div className="wallpaper-grid">
          {WALLPAPERS.map(w => <button key={w.id} type="button"
            className={'wallpaper-option' + (prefs.bg === w.id ? ' is-selected' : '')}
            aria-pressed={prefs.bg === w.id}
            onClick={() => setWallpaper(w.id)}>
            <span className="wallpaper-thumb" style={{ background: w.preview }} aria-hidden="true" />
            <span className="wallpaper-name">{w.name}</span>
          </button>)}
        </div>
      </div>

      <div className="popover-section">
        <span className="popover-label">CHẤT LIỆU KÍNH (GLASS)</span>
        <div className="glass-mode-grid">
          <button type="button" className={'glass-mode-card' + (prefs.theme === 'light' ? ' is-selected' : '')}
            aria-pressed={prefs.theme === 'light'} onClick={() => setGlass('light')}>
            <span className="glass-mode-head"><Icon name="sun" size={16} /><strong>Frost</strong></span>
            <small>Kính sáng, chữ tối</small>
          </button>
          <button type="button" className={'glass-mode-card glass-mode-card--dark' + (prefs.theme === 'dark' ? ' is-selected' : '')}
            aria-pressed={prefs.theme === 'dark'} onClick={() => setGlass('dark')}>
            <span className="glass-mode-head"><Icon name="moon" size={16} /><strong>Smoke</strong></span>
            <small>Kính tối, chữ sáng</small>
          </button>
        </div>
      </div>

      <div className="popover-row">
        <div className="popover-section">
          <span className="popover-label">MÀU NHẤN (ACCENT)</span>
          <div className="accent-swatches">
            {ACCENTS.map(a => <button key={a.id} type="button"
              className={'accent-swatch' + (prefs.accent === a.id ? ' is-selected' : '')}
              style={{ '--swatch': a.color }}
              aria-label={a.name} title={a.name} aria-pressed={prefs.accent === a.id}
              onClick={() => setAccent(a.id)} />)}
          </div>
        </div>
        <div className="popover-section popover-section--right">
          <span className="popover-label">MẬT ĐỘ</span>
          <div className="density-pills">
            <button type="button" className={prefs.density === 'comfortable' ? 'is-selected' : ''}
              aria-pressed={prefs.density === 'comfortable'} onClick={() => setDensity('comfortable')}>Thoáng</button>
            <button type="button" className={prefs.density === 'compact' ? 'is-selected' : ''}
              aria-pressed={prefs.density === 'compact'} onClick={() => setDensity('compact')}>Gọn</button>
          </div>
        </div>
      </div>
    </div>}
  </div>;
}

