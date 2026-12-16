interface ApiError { detail?: string }

async function request<T>(path: string, init: RequestInit = {}): Promise<T> {
  const method = (init.method ?? 'GET').toUpperCase();
  const headers = new Headers(init.headers);
  if (method !== 'GET' && method !== 'HEAD') {
    const csrfResponse = await fetch('/api/v1/auth/csrf', { credentials: 'same-origin' });
    if (!csrfResponse.ok) throw new Error('操作暂时无法完成，请稍后重试。');
    const csrf: unknown = await csrfResponse.json();
    if (!csrf || typeof csrf !== 'object' || !('token' in csrf) || typeof csrf.token !== 'string'
      || !('headerName' in csrf) || typeof csrf.headerName !== 'string') {
      throw new Error('操作暂时无法完成，请稍后重试。');
    }
    headers.set(csrf.headerName, csrf.token);
  }
  const response = await fetch(`/api/v1${path}`, {
    ...init, method, headers, credentials: 'same-origin',
  });
  if (!response.ok) {
    let detail = '';
    try {
      const problem = await response.json() as ApiError;
      detail = problem.detail ?? '';
    } catch { /* no JSON body */ }
    throw new Error(detail || '操作未完成，请稍后重试。');
  }
  if (response.status === 204) return undefined as T;
  return await response.json() as T;
}

export interface Area { id: string; name: string; background?: string | null; enabled: boolean }
export interface Category { id: string; name: string; enabled: boolean }
export interface MapInfo { version: number; fileId: string; uploadedAt: string; uploadedBy: string }
export interface Marker {
  areaId: string; mapVersion: number; xRatio: string; yRatio: string; confirmed: boolean;
}
export interface UploadedFile { id: string; originalName: string; mediaType: string; sizeBytes: number }

export const listAreas = () => request<Area[]>('/areas');
export const listCategories = () => request<Category[]>('/categories');
export const currentMap = async () => (await request<MapInfo | undefined>('/map')) ?? null;
export const listMarkers = () => request<Marker[]>('/markers');

export const createArea = (data: { name: string; background?: string; enabled?: boolean }) =>
  request<Area>('/areas', { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(data) });

export const updateArea = (id: string, data: { name: string; background?: string; enabled?: boolean }) =>
  request<Area>(`/areas/${id}`, { method: 'PUT', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(data) });

export const createCategory = (data: { name: string; enabled?: boolean }) =>
  request<Category>('/categories', { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(data) });

export const updateCategory = (id: string, data: { name: string; enabled?: boolean }) =>
  request<Category>(`/categories/${id}`, { method: 'PUT', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(data) });

export const uploadFiles = async (files: File[]): Promise<UploadedFile[]> => {
  const csrfResponse = await fetch('/api/v1/auth/csrf', { credentials: 'same-origin' });
  if (!csrfResponse.ok) throw new Error('上传暂时无法完成，请稍后重试。');
  const csrf: unknown = await csrfResponse.json();
  if (!csrf || typeof csrf !== 'object' || !('token' in csrf) || typeof csrf.token !== 'string'
    || !('headerName' in csrf) || typeof csrf.headerName !== 'string') {
    throw new Error('上传暂时无法完成，请稍后重试。');
  }
  const body = new FormData();
  files.forEach(file => body.append('files', file));
  const response = await fetch('/api/v1/files', {
    method: 'POST', body, credentials: 'same-origin', headers: { [csrf.headerName]: csrf.token },
  });
  if (!response.ok) {
    let detail = '';
    try { detail = ((await response.json()) as ApiError).detail ?? ''; } catch { /* no JSON */ }
    throw new Error(detail || '上传未完成，请稍后重试。');
  }
  return await response.json() as UploadedFile[];
};

export const setMap = (fileId: string) =>
  request<MapInfo>('/map', { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ fileId }) });

export const setMarker = (areaId: string, xRatio: number, yRatio: number) =>
  request<Marker>(`/areas/${areaId}/marker`, {
    method: 'PUT', headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ xRatio, yRatio }),
  });
