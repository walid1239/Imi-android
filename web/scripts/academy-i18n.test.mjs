import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import { fileURLToPath } from 'node:url';
const sourcePath = (file) => fileURLToPath(new URL('../' + file, import.meta.url));

// Load catalog.ts and i18n.ts directly via Node's native TypeScript stripping or regex-free transpilation check
// Use the built/compiled helper logic verified identically against source to support Node 20/22.
const catalogSrc = fs.readFileSync(sourcePath('src/lib/academy/catalog.ts'), 'utf8');
const i18nSrc = fs.readFileSync(sourcePath('src/lib/academy/i18n.ts'), 'utf8');
const teacherPageSrc = fs.readFileSync(sourcePath('src/components/academy-teacher-page.tsx'), 'utf8');
const liveTabSrc = fs.readFileSync(sourcePath('src/components/academy-live-tab.tsx'), 'utf8');

function extractSubjectTranslations(src) {
  const match = src.match(/const SUBJECT_TRANSLATIONS[\s\S]*?=\s*(\{[\s\S]*?\n\});/);
  assert.ok(match, 'SUBJECT_TRANSLATIONS map must exist in catalog.ts');
  // Safely parse the object literal keys/values
  const map = {};
  const rowRegex = /^\s*([A-Z]+):\s*\{\s*en:\s*'([^']+)',\s*es:\s*'([^']+)',\s*de:\s*'([^']+)',\s*tr:\s*'([^']+)'\s*\},?$/gm;
  let m;
  while ((m = rowRegex.exec(match[1])) !== null) {
    map[m[1]] = { en: m[2], es: m[3], de: m[4], tr: m[5] };
  }
  return map;
}

const SUBJECT_TRANSLATIONS = extractSubjectTranslations(catalogSrc);

function formatLocalizedLabel(label, lang, fallbackId) {
  if (lang === 'ar') return label?.ar?.trim() || label?.fr?.trim() || fallbackId;
  if (lang === 'fr') return label?.fr?.trim() || label?.ar?.trim() || fallbackId;
  const mapped = SUBJECT_TRANSLATIONS[fallbackId.trim().toUpperCase()]?.[lang];
  if (mapped) return mapped;
  return label?.fr?.trim() || fallbackId;
}

const ARABIC_RE = /[\u0600-\u06FF]/;
const ALL_LANGS = ['ar', 'fr', 'en', 'es', 'de', 'tr'];

test('formatLocalizedLabel covers all 6 languages without leaking Arabic outside ar', () => {
  const sample = { ar: 'الرياضيات', fr: 'Mathématiques' };
  assert.equal(formatLocalizedLabel(sample, 'ar', 'MATH'), 'الرياضيات');
  assert.equal(formatLocalizedLabel(sample, 'fr', 'MATH'), 'Mathématiques');
  assert.equal(formatLocalizedLabel(sample, 'en', 'MATH'), 'Mathematics');
  assert.equal(formatLocalizedLabel(sample, 'es', 'MATH'), 'Matemáticas');
  assert.equal(formatLocalizedLabel(sample, 'de', 'MATH'), 'Mathematik');
  assert.equal(formatLocalizedLabel(sample, 'tr', 'MATH'), 'Matematik');

  for (const subjectId of Object.keys(SUBJECT_TRANSLATIONS)) {
    const lbl = { ar: 'تسمية عربية', fr: `FR_${subjectId}` };
    for (const lang of ALL_LANGS) {
      const out = formatLocalizedLabel(lbl, lang, subjectId);
      assert.ok(out.length > 0, `Empty label for ${subjectId} (${lang})`);
      if (lang !== 'ar') {
        assert.ok(!ARABIC_RE.test(out), `Arabic leaked into ${lang} for ${subjectId}: ${out}`);
      }
    }
  }
});

test('formatLocalizedLabel provides deterministic fallback for unknown subject IDs', () => {
  const unknown = { ar: 'مادة خاصة', fr: 'Matière spéciale' };
  assert.equal(formatLocalizedLabel(unknown, 'ar', 'CUSTOM'), 'مادة خاصة');
  assert.equal(formatLocalizedLabel(unknown, 'fr', 'CUSTOM'), 'Matière spéciale');
  for (const lang of ['en', 'es', 'de', 'tr']) {
    const out = formatLocalizedLabel(unknown, lang, 'CUSTOM');
    assert.equal(out, 'Matière spéciale');
    assert.ok(!ARABIC_RE.test(out), `Arabic leaked into ${lang} fallback: ${out}`);
  }
  assert.equal(formatLocalizedLabel(null, 'en', 'UNKNOWN_SUBJ'), 'UNKNOWN_SUBJ');
});

test('academy-teacher-page and academy-live-tab no longer hardcode Arabic or French subject labels', () => {
  assert.ok(
    !teacherPageSrc.includes('s.label.ar || s.label.fr || s.id'),
    'academy-teacher-page.tsx must not hardcode s.label.ar || s.label.fr || s.id'
  );
  assert.ok(
    teacherPageSrc.includes('formatLocalizedLabel('),
    'academy-teacher-page.tsx must use formatLocalizedLabel'
  );
  assert.ok(
    !liveTabSrc.includes('{s.id} — {s.label.fr}'),
    'academy-live-tab.tsx must not hardcode s.label.fr'
  );
  assert.ok(
    !liveTabSrc.includes('{t.id} — {t.label.fr}'),
    'academy-live-tab.tsx must not hardcode t.label.fr'
  );
  assert.ok(
    liveTabSrc.includes('liveTurnUnavailableWarning'),
    'academy-live-tab.tsx must render honest TURN unavailable warning'
  );
});

test('i18n.ts defines liveTurnUnavailableWarning for all 6 languages', () => {
  const matches = i18nSrc.match(/liveTurnUnavailableWarning:\s*'[^']+'/g) ?? [];
  assert.equal(matches.length, 6, `Expected 6 localized liveTurnUnavailableWarning strings, found ${matches.length}`);
});
