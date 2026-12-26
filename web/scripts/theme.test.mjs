import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import vm from 'node:vm';
import { fileURLToPath } from 'node:url';

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const themeTs = fs.readFileSync(path.resolve(__dirname, '../src/lib/theme.ts'), 'utf8');
const jsSource = themeTs
  .replace(/export type ImiThemeMode = [^;]+;/g, '')
  .replace(/: ImiThemeMode/g, '')
  .replace(/: boolean/g, '')
  .replace(/: string \| null \| undefined/g, '')
  .replace(/: 'light' \| 'dark'/g, '')
  .replace(/export const /g, 'const ')
  .replace(/export function /g, 'function ')
  + '\nmodule.exports = { THEME_STORAGE_KEY, normalizeThemeMode, resolveEffectiveTheme };';

const mod = { exports: {} };
vm.runInNewContext(jsSource, { module: mod, window: undefined });
const { normalizeThemeMode, resolveEffectiveTheme } = mod.exports;

test('theme defaults to white/light across unset or unknown values', () => {
  assert.equal(normalizeThemeMode(null), 'light');
  assert.equal(normalizeThemeMode(undefined), 'light');
  assert.equal(normalizeThemeMode('unexpected'), 'light');
  assert.equal(normalizeThemeMode('dark'), 'dark');
  assert.equal(normalizeThemeMode('system'), 'system');
});

test('resolveEffectiveTheme handles light, dark, and system preferences', () => {
  assert.equal(resolveEffectiveTheme('light', true), 'light');
  assert.equal(resolveEffectiveTheme('dark', false), 'dark');
  assert.equal(resolveEffectiveTheme('system', true), 'dark');
  assert.equal(resolveEffectiveTheme('system', false), 'light');
});
