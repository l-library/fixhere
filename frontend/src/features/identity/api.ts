export type Role = 'TECHNICIAN' | 'AREA_ADMIN' | 'SYSTEM_ADMIN';

export interface ScopeInput { areaId: string; categoryId: string }

export interface Me {
  id: string;
  username: string;
  displayName: string;
  roles: Role[];
  repairScopes: ScopeInput[];
  managedAreaIds: string[];
}

export interface AccountSummary {
  id: string;
  username: string;
  displayName: string;
  enabled: boolean;
  roles: Role[];
  scopes: ScopeInput[];
  managedAreas: string[];
}

interface Csrf { token: string; headerName: string }

async function fetchCsrf(): Promise<Csrf> {
  const response = await fetch('/api/v1/auth/csrf', { credentials: 'same-origin' });
  if (!response.ok) throw new Error(`无法获取安全令牌（HTTP ${response.status}）`);
  const data: unknown = await response.json();
  if (!data || typeof data !== 'object' || !('token' in data) || typeof data.token !== 'string'
    || !('headerName' in data) || typeof data.headerName !== 'string') {
    throw new Error('安全令牌响应格式无效');
  }
  return { token: data.token, headerName: data.headerName };
}

async function request<T>(path: string, init: RequestInit = {}): Promise<T> {
  const method = (init.method ?? 'GET').toUpperCase();
  const headers = new Headers(init.headers);
  if (method !== 'GET' && method !== 'HEAD') {
    const csrf = await fetchCsrf();
    headers.set(csrf.headerName, csrf.token);
  }
  const response = await fetch(`/api/v1${path}`, {
    ...init, method, headers, credentials: 'same-origin',
  });
  if (!response.ok) {
    let detail = '';
    try {
      const problem: unknown = await response.json();
      if (problem && typeof problem === 'object' && 'detail' in problem
        && typeof problem.detail === 'string') detail = problem.detail;
    } catch { /* response had no JSON body */ }
    throw new Error(detail || `请求失败（HTTP ${response.status}）`);
  }
  if (response.status === 204) return undefined as T;
  return await response.json() as T;
}

export const identityApi = {
  async login(username: string, password: string): Promise<void> {
    await request<void>('/auth/login', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ username, password }),
    });
  },
  async logout(): Promise<void> { await request<void>('/auth/logout', { method: 'POST' }); },
  me(): Promise<Me> { return request<Me>('/auth/me'); },
  listAccounts(): Promise<AccountSummary[]> { return request<AccountSummary[]>('/accounts'); },
  createAccount(data: {
    username: string; displayName: string; password: string;
    roles: Role[]; scopes: ScopeInput[]; managedAreas: string[];
  }): Promise<AccountSummary> {
    return request<AccountSummary>('/accounts', {
      method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(data),
    });
  },
  setEnabled(id: string, enabled: boolean): Promise<AccountSummary> {
    return request<AccountSummary>(`/accounts/${id}/enabled`, {
      method: 'PUT', headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ enabled }),
    });
  },
  replaceDuties(id: string, data: { roles: Role[]; scopes: ScopeInput[]; managedAreas: string[] }): Promise<AccountSummary> {
    return request<AccountSummary>(`/accounts/${id}/duties`, {
      method: 'PUT', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(data),
    });
  },
  getPolicy(): Promise<{ activeTicketLimit: number }> {
    return request<{ activeTicketLimit: number }>('/system/repair-policy');
  },
  setPolicy(activeTicketLimit: number): Promise<{ activeTicketLimit: number }> {
    return request<{ activeTicketLimit: number }>('/system/repair-policy', {
      method: 'PUT', headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ activeTicketLimit }),
    });
  },
};
