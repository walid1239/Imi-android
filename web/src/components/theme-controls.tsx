'use client';

import { useEffect, useState } from 'react';
import {
  applyThemeMode,
  ImiThemeMode,
  readStoredThemeMode,
  resolveEffectiveTheme,
  THEME_CHANGE_EVENT,
  THEME_STORAGE_KEY,
} from '@/lib/theme';

function useImiTheme() {
  const [mode, setMode] = useState<ImiThemeMode>('light');
  const [resolved, setResolved] = useState<'light' | 'dark'>('light');

  useEffect(() => {
    const sync = () => {
      const current = readStoredThemeMode();
      const prefersDark = typeof window.matchMedia === 'function'
        && window.matchMedia('(prefers-color-scheme: dark)').matches;
      const effective = resolveEffectiveTheme(current, prefersDark);
      document.documentElement.dataset.theme = effective;
      setMode(current);
      setResolved(effective);
    };

    sync();

    const media = typeof window.matchMedia === 'function'
      ? window.matchMedia('(prefers-color-scheme: dark)')
      : null;
    const onThemeEvent = () => sync();
    const onStorage = (event: StorageEvent) => {
      if (!event.key || event.key === THEME_STORAGE_KEY) sync();
    };

    window.addEventListener(THEME_CHANGE_EVENT, onThemeEvent);
    window.addEventListener('storage', onStorage);
    media?.addEventListener?.('change', onThemeEvent);

    return () => {
      window.removeEventListener(THEME_CHANGE_EVENT, onThemeEvent);
      window.removeEventListener('storage', onStorage);
      media?.removeEventListener?.('change', onThemeEvent);
    };
  }, []);

  const updateMode = (next: ImiThemeMode) => {
    const effective = applyThemeMode(next);
    setMode(next);
    setResolved(effective);
  };

  return { mode, resolved, updateMode };
}

export function ThemeSync() {
  useImiTheme();
  return null;
}

export function ThemeQuickToggle() {
  const { resolved, updateMode } = useImiTheme();
  const isDark = resolved === 'dark';

  return (
    <button
      type="button"
      onClick={() => updateMode(isDark ? 'light' : 'dark')}
      aria-label={isDark ? 'التبديل إلى اللون الأبيض' : 'التبديل إلى اللون الأسود'}
      data-testid="theme-quick-toggle"
      className="rounded-xl border border-white/15 px-3 py-2 text-xs font-semibold hover:bg-white/10"
    >
      {isDark ? '☀ أبيض' : '☾ داكن'}
    </button>
  );
}

export function ThemeSettingsSection() {
  const { mode, updateMode } = useImiTheme();

  const options: { id: ImiThemeMode; label: string }[] = [
    { id: 'light', label: 'أبيض (فاتح)' },
    { id: 'dark', label: 'أسود (داكن)' },
    { id: 'system', label: 'حسب النظام' },
  ];

  return (
    <section
      data-testid="theme-settings-section"
      className="space-y-3 rounded-2xl border border-white/10 bg-slate-950/60 p-5"
    >
      <div>
        <h3 className="font-bold">المظهر ولون التطبيق</h3>
        <p className="mt-1 text-xs text-slate-400">
          الوضع الافتراضي هو الأبيض الفاتح، ويمكنك تغييره في أي وقت.
        </p>
      </div>
      <div className="grid grid-cols-3 gap-2">
        {options.map(option => {
          const active = mode === option.id;
          return (
            <button
              key={option.id}
              type="button"
              onClick={() => updateMode(option.id)}
              aria-pressed={active}
              data-testid={`theme-option-${option.id}`}
              className={`rounded-xl border px-3 py-2.5 text-xs font-semibold transition ${
                active
                  ? 'border-blue-500 bg-blue-600 text-white'
                  : 'border-white/15 bg-slate-900 text-slate-300 hover:bg-white/5'
              }`}
            >
              {option.label}
            </button>
          );
        })}
      </div>
    </section>
  );
}
