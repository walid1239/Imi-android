export function parseStartCallInput(input: unknown, callerUid: string): {
  conversationId: string;
  calleeUid: string;
  kind: "audio" | "video";
};
export function normalizeOpenRelayIceServers(payload: unknown): {
  iceServers: Array<{ urls: string[]; username?: string; credential?: string }>;
  turnAvailable: true;
};

export function methodNotAllowedResponse(allowedMethod: string): Response;
export function isTurnCredentialsMethodAllowed(method: string): boolean;
export function isNotificationsDispatchEnabled(value: string | undefined): boolean;

export function parseCallTransitionInput(input: unknown): {
  callId: string;
  fromState: string;
  toState: string;
  expectedStatus: string;
  targetStatus: string;
};

export function parseCallOfferInput(input: unknown): {
  callId: string;
  sdp: string;
  revision: number;
};
