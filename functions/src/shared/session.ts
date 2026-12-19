// Authorization is based on the signed session, never on a field sent by the client.
export function isPasswordSession(token?: { firebase?: { sign_in_provider?: string }; email?: string }): boolean {
  return token?.firebase?.sign_in_provider === 'password' && Boolean(token.email?.trim());
}
