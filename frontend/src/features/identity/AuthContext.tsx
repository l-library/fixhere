import { createContext, useCallback, useContext, useEffect, useMemo, useState, type ReactNode } from 'react';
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
    await refresh();
  }, [refresh]);

  const logout = useCallback(async () => {
    setError(undefined);
    await identityApi.logout();
    setMe(null);
  }, []);

  const value = useMemo<AuthValue>(() => ({ me, loading, error, refresh, login, logout }),
    [me, loading, error, refresh, login, logout]);

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}

export function useAuth(): AuthValue {
  const context = useContext(AuthContext);
  if (!context) throw new Error('useAuth must be used inside AuthProvider');
  return context;
}
