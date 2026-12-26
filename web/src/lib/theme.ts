export type ImiThemeMode = 'light' | 'dark' | 'system';

export const THEME_STORAGE_KEY = 'imi-theme';
export const THEME_CHANGE_EVENT = 'imi-theme-change';

export function normalizeThemeMode(value: string | null | undefined): ImiThemeMode {
  if (value === 'dark' || value === 'system' || value === 'light') {
    return value;
  }
  return 'light';
}

export function resolveEffectiveTheme(mode: ImiThemeMode, prefersDark: boolean): 'light' | 'dark' {
  if (mode === 'dark') return 'dark';
  if (mode === 'system') return prefersDark ? 'dark' : 'light';
  return 'light';
}

export function readStoredThemeMode(): ImiThemeMode {
  if (typeof window === 'undefined') return 'light';
  try {
    return normalizeThemeMode(window.localStorage.getItem(THEME_STORAGE_KEY));
  } catch {
    return 'light';
  }
}

export function applyThemeMode(mode: ImiThemeMode): 'light' | 'dark' {
  const normalized = normalizeThemeMode(mode);
  if (typeof window === 'undefined') return 'light';
  try {
    window.localStorage.setItem(THEME_STORAGE_KEY, normalized);
  } catch {
    // Storage may be restricted in private browsing contexts.
  }
  const prefersDark = typeof window.matchMedia === 'function'
    && window.matchMedia('(prefers-color-scheme: dark)').matches;
  const resolved = resolveEffectiveTheme(normalized, prefersDark);
  document.documentElement.dataset.theme = resolved;
  window.dispatchEvent(new CustomEvent(THEME_CHANGE_EVENT, { detail: { mode: normalized, resolved } }));
  return resolved;
}
