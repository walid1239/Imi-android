export interface CountryDialCodeEntry {
  regionCode: string;
  dialCode: string;
  nameAr: string;
  flag: string;
}

export interface WebSessionEvaluation {
  status: 'valid' | 'signed_out' | 'anonymous_rejected' | 'email_verification_required';
  uid: string;
  providerIds: string[];
}

export declare const COUNTRIES_DIAL_CODES: CountryDialCodeEntry[];

export declare function evaluateWebSessionUser(user: {
  uid?: string | null;
  isAnonymous?: boolean;
  email?: string | null;
  emailVerified?: boolean;
  providerId?: string | null;
  providerData?: ReadonlyArray<{ providerId?: string | null }>;
} | null | undefined): WebSessionEvaluation;

export declare function normalizeDigitsPreservingPlus(raw: string): string;
export declare function combinePhoneWithDialCode(rawInput: string, defaultDialCode?: string): string;
export declare function buildPhoneCandidatesE164(rawInput: string, defaultDialCode?: string): string[];
export declare function sha256Hex(value: string): Promise<string>;
