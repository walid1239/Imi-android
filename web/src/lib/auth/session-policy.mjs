/**
 * Pure Web authentication session policy, global dial-code registry, and
 * E.164 phone normalization / SHA-256 hashing aligned with Android SessionGuard
 * and PhoneDirectoryPreferences.
 */

export const COUNTRIES_DIAL_CODES = [
  { regionCode: 'MA', dialCode: '+212', nameAr: 'المغرب', flag: '🇲🇦' },
  { regionCode: 'DZ', dialCode: '+213', nameAr: 'الجزائر', flag: '🇩🇿' },
  { regionCode: 'TN', dialCode: '+216', nameAr: 'تونس', flag: '🇹🇳' },
  { regionCode: 'EG', dialCode: '+20', nameAr: 'مصر', flag: '🇪🇬' },
  { regionCode: 'SA', dialCode: '+966', nameAr: 'السعودية', flag: '🇸🇦' },
  { regionCode: 'AE', dialCode: '+971', nameAr: 'الإمارات', flag: '🇦🇪' },
  { regionCode: 'QA', dialCode: '+974', nameAr: 'قطر', flag: '🇶🇦' },
  { regionCode: 'KW', dialCode: '+965', nameAr: 'الكويت', flag: '🇰🇼' },
  { regionCode: 'BH', dialCode: '+973', nameAr: 'البحرين', flag: '🇧🇭' },
  { regionCode: 'OM', dialCode: '+968', nameAr: 'عُمان', flag: '🇴🇲' },
  { regionCode: 'JO', dialCode: '+962', nameAr: 'الأردن', flag: '🇯🇴' },
  { regionCode: 'LB', dialCode: '+961', nameAr: 'لبنان', flag: '🇱🇧' },
  { regionCode: 'IQ', dialCode: '+964', nameAr: 'العراق', flag: '🇮🇶' },
  { regionCode: 'LY', dialCode: '+218', nameAr: 'ليبيا', flag: '🇱🇾' },
  { regionCode: 'MR', dialCode: '+222', nameAr: 'موريتانيا', flag: '🇲🇷' },
  { regionCode: 'SD', dialCode: '+249', nameAr: 'السودان', flag: '🇸🇩' },
  { regionCode: 'FR', dialCode: '+33', nameAr: 'فرنسا', flag: '🇫🇷' },
  { regionCode: 'ES', dialCode: '+34', nameAr: 'إسبانيا', flag: '🇪🇸' },
  { regionCode: 'BE', dialCode: '+32', nameAr: 'بلجيكا', flag: '🇧🇪' },
  { regionCode: 'DE', dialCode: '+49', nameAr: 'ألمانيا', flag: '🇩🇪' },
  { regionCode: 'IT', dialCode: '+39', nameAr: 'إيطاليا', flag: '🇮🇹' },
  { regionCode: 'NL', dialCode: '+31', nameAr: 'هولندا', flag: '🇳🇱' },
  { regionCode: 'CH', dialCode: '+41', nameAr: 'سويسرا', flag: '🇨🇭' },
  { regionCode: 'PT', dialCode: '+351', nameAr: 'البرتغال', flag: '🇵🇹' },
  { regionCode: 'GB', dialCode: '+44', nameAr: 'المملكة المتحدة', flag: '🇬🇧' },
  { regionCode: 'TR', dialCode: '+90', nameAr: 'تركيا', flag: '🇹🇷' },
  { regionCode: 'US', dialCode: '+1', nameAr: 'الولايات المتحدة / كندا', flag: '🇺🇸' },
  { regionCode: 'SY', dialCode: '+963', nameAr: 'سوريا', flag: '🇸🇾' },
  { regionCode: 'PS', dialCode: '+970', nameAr: 'فلسطين', flag: '🇵🇸' },
  { regionCode: 'YE', dialCode: '+967', nameAr: 'اليمن', flag: '🇾🇪' },
  { regionCode: 'SO', dialCode: '+252', nameAr: 'الصومال', flag: '🇸🇴' },
  { regionCode: 'DJ', dialCode: '+253', nameAr: 'جيبوتي', flag: '🇩🇯' },
  { regionCode: 'KM', dialCode: '+269', nameAr: 'جزر القمر', flag: '🇰🇲' },
  { regionCode: 'SN', dialCode: '+221', nameAr: 'السنغال', flag: '🇸🇳' },
  { regionCode: 'CI', dialCode: '+225', nameAr: 'ساحل العاج', flag: '🇨🇮' },
  { regionCode: 'NG', dialCode: '+234', nameAr: 'نيجيريا', flag: '🇳🇬' },
  { regionCode: 'ZA', dialCode: '+27', nameAr: 'جنوب أفريقيا', flag: '🇿🇦' },
  { regionCode: 'SE', dialCode: '+46', nameAr: 'السويد', flag: '🇸🇪' },
  { regionCode: 'NO', dialCode: '+47', nameAr: 'النرويج', flag: '🇳🇴' },
  { regionCode: 'PL', dialCode: '+48', nameAr: 'بولندا', flag: '🇵🇱' },
  { regionCode: 'JP', dialCode: '+81', nameAr: 'اليابان', flag: '🇯🇵' },
  { regionCode: 'MY', dialCode: '+60', nameAr: 'ماليزيا', flag: '🇲🇾' },
  { regionCode: 'ID', dialCode: '+62', nameAr: 'إندونيسيا', flag: '🇮🇩' },
];

const E164_REGEX = /^\+[1-9]\d{6,14}$/;

/**
 * Evaluates Firebase Web User session cleanly, permitting:
 * - Google (`google.com`)
 * - Facebook (`facebook.com`)
 * - Verified Email & Password (`password` with non-empty verified email)
 * Rejects anonymous or unverified password-only sessions.
 */
export function evaluateWebSessionUser(user) {
  if (!user || typeof user.uid !== 'string' || !user.uid.trim()) {
    return { status: 'signed_out', uid: '', providerIds: [] };
  }
  if (user.isAnonymous === true) {
    return { status: 'anonymous_rejected', uid: '', providerIds: [] };
  }

  const providerIds = [];
  if (typeof user.providerId === 'string' && user.providerId.trim()) {
    providerIds.push(user.providerId.trim());
  }
  if (Array.isArray(user.providerData)) {
    for (const p of user.providerData) {
      if (p && typeof p.providerId === 'string' && p.providerId.trim()) {
        if (!providerIds.includes(p.providerId.trim())) {
          providerIds.push(p.providerId.trim());
        }
      }
    }
  }

  const hasOAuth = providerIds.includes('google.com') || providerIds.includes('facebook.com');
  if (hasOAuth) {
    return { status: 'valid', uid: user.uid, providerIds };
  }

  const cleanEmail = typeof user.email === 'string' ? user.email.trim() : '';
  const hasVerifiedPassword =
    providerIds.includes('password') &&
    cleanEmail.includes('@') &&
    cleanEmail.length >= 5 &&
    user.emailVerified === true;

  if (hasVerifiedPassword) {
    return { status: 'valid', uid: user.uid, providerIds };
  }

  return { status: 'email_verification_required', uid: user.uid, providerIds };
}

export function normalizeDigitsPreservingPlus(raw) {
  if (typeof raw !== 'string') return '';
  let out = '';
  for (const ch of raw.trim()) {
    const code = ch.charCodeAt(0);
    if (ch >= '0' && ch <= '9') {
      out += ch;
    } else if (code >= 0x0660 && code <= 0x0669) {
      out += String(code - 0x0660);
    } else if (code >= 0x06F0 && code <= 0x06F9) {
      out += String(code - 0x06F0);
    } else if (ch === '+' && out.length === 0) {
      out += '+';
    }
  }
  return out;
}

function cleanMoroccanNumber(value) {
  // Strip one domestic trunk zero only after the Moroccan prefix.
  return value.replace(/^\+2120([0-9]{9})$/, '+212$1');
}

export function combinePhoneWithDialCode(rawInput, defaultDialCode = '+212') {
  const ascii = normalizeDigitsPreservingPlus(rawInput);
  if (!ascii) return '';
  const cleanCode = normalizeDigitsPreservingPlus(defaultDialCode);
  const dial = cleanCode.startsWith('+') ? cleanCode : `+${cleanCode.replace(/^\+/, '') || '212'}`;
  const dialDigits = dial.slice(1);

  if (ascii.startsWith('+')) {
    return E164_REGEX.test(ascii) ? cleanMoroccanNumber(ascii) : '';
  }
  if (ascii.startsWith('00')) {
    const cand = `+${ascii.slice(2)}`;
    return E164_REGEX.test(cand) ? cleanMoroccanNumber(cand) : '';
  }
  if (ascii.startsWith(dialDigits) && ascii.length >= dialDigits.length + 7) {
    const cand = `+${ascii}`;
    if (E164_REGEX.test(cand)) return cleanMoroccanNumber(cand);
  }
  const national = ascii.replace(/^0+/, '');
  if (!national) return '';
  const cand = `${dial}${national}`;
  return E164_REGEX.test(cand) ? cleanMoroccanNumber(cand) : '';
}

export function buildPhoneCandidatesE164(rawInput, defaultDialCode = '+212') {
  const ascii = normalizeDigitsPreservingPlus(rawInput);
  if (!ascii) return [];
  const cleanCode = normalizeDigitsPreservingPlus(defaultDialCode);
  const dial = cleanCode.startsWith('+') ? cleanCode : `+${cleanCode.replace(/^\+/, '') || '212'}`;
  const dialDigits = dial.slice(1);
  const out = new Set();

  const combined = combinePhoneWithDialCode(ascii, dial);
  if (combined) out.add(combined);
  if (combined.startsWith('+212') || ascii.startsWith('00')) return [...out];

  if (ascii.startsWith('00')) {
    const c = `+${ascii.slice(2)}`;
    if (E164_REGEX.test(c)) out.add(c);
  } else if (ascii.startsWith('0')) {
    const c = `${dial}${ascii.replace(/^0+/, '')}`;
    if (E164_REGEX.test(c)) out.add(c);
  } else if (!ascii.startsWith('+')) {
    const direct = `${dial}${ascii}`;
    if (E164_REGEX.test(direct)) out.add(direct);
    if (dialDigits && ascii.startsWith(dialDigits)) {
      const withPlus = `+${ascii}`;
      if (E164_REGEX.test(withPlus)) out.add(withPlus);
    }
  }
  return [...out];
}

export async function sha256Hex(value) {
  const text = typeof value === 'string' ? value.trim() : '';
  if (!text) return '';
  const data = new TextEncoder().encode(text);
  const digest = await globalThis.crypto.subtle.digest('SHA-256', data);
  return Array.from(new Uint8Array(digest), b => b.toString(16).padStart(2, '0')).join('');
}
