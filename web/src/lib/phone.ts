import {parsePhoneNumberFromString, isSupportedCountry} from 'libphonenumber-js/max';

export function asciiDigits(text: string) {
  return text.replace(/[٠-٩۰-۹]/g, d => String(d.charCodeAt(0) & 15));
}

export function internationalNumber(input: unknown, country: unknown) {
  if (typeof input !== 'string' || typeof country !== 'string' || !isSupportedCountry(country) || input.length > 36) return '';
  const raw = asciiDigits(input.trim()).replace(/^00/, '+');
  if (!/^\+?[0-9 ()-]+$/.test(raw)) return '';
  const parsed = parsePhoneNumberFromString(raw, {defaultCountry: country, extract: false});
  return parsed?.country === country && parsed.isValid() ? parsed.number : '';
}
