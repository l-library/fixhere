export interface LoginRedirectState {
  from?: string;
  force?: boolean;
}

export function loginState(from: string, force = false): LoginRedirectState {
  return force ? { from, force } : { from };
}

export function returnPath(state: unknown): string {
  const from = state && typeof state === 'object' && 'from' in state ? state.from : undefined;
  return typeof from === 'string' && from.startsWith('/') && !from.startsWith('//') && !from.startsWith('/login')
    ? from
    : '/';
}

export function forceLogin(state: unknown): boolean {
  return Boolean(state && typeof state === 'object' && 'force' in state && state.force);
}
