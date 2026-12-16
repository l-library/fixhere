import { createContext, useCallback, useContext, useEffect, useMemo, useRef, useState, type ReactNode } from 'react';
import { identityApi, type Me } from './api';

interface AuthValue {
  me: Me | null;
  loading: boolean;
  error?: string;
  refresh: () => Promise<void>;
  login: (username: string, password: string) => Promise<void>;
  logout: () => Promise<void>;
}

const AuthContext = createContext<AuthValue | undefined>(undefined);

export function AuthProvider({ children }: { children: ReactNode }) {
  // Session cookies are shared by tabs. Discard the previous account's pages and
  // drafts before loading the new identity. No user data crosses the channel.
  const [revision, setRevision] = useState(0);
  const channel = useRef<BroadcastChannel | null>(null);
  useEffect(() => {
    if (typeof BroadcastChannel === 'undefined') return;
    const changes = new BroadcastChannel('fixhere-session');
    changes.onmessage = ({ data }) => {
      if (data === 'changed') setRevision(value => value + 1);
    };
    channel.current = changes;
    return () => {
      channel.current = null;
      changes.close();
    };
  }, []);
  const announce = useCallback(() => channel.current?.postMessage('changed'), []);
  return <Session key={revision} announce={announce}>{children}</Session>;
}

function Session({ children, announce }: { children: ReactNode; announce: () => void }) {
  const [me, setMe] = useState<Me | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string>();

  const refresh = useCallback(async () => {
    setLoading(true);
    setError(undefined);
    try {
      setMe(await identityApi.me());
    } catch (reason) {
      setMe(null);
      setError(reason instanceof Error ? reason.message : '无法读取当前账号');
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => { void refresh(); }, [refresh]);

  const login = useCallback(async (username: string, password: string) => {
    setError(undefined);
    await identityApi.login(username, password);
    announce();
    await refresh();
  }, [announce, refresh]);

  const logout = useCallback(async () => {
    setError(undefined);
    await identityApi.logout();
    setMe(null);
    announce();
  }, [announce]);

  const value = useMemo<AuthValue>(() => ({ me, loading, error, refresh, login, logout }),
    [me, loading, error, refresh, login, logout]);

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}

export function useOptionalAuth() {
  return useContext(AuthContext);
}

export function useAuth(): AuthValue {
  const context = useOptionalAuth();
  if (!context) throw new Error('useAuth must be used inside AuthProvider');
  return context;
}
