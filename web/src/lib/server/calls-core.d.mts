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
