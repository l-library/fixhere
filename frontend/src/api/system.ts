export interface SystemStatus {
  name: string;
  apiVersion: string;
  stage: 'SKELETON';
}

export async function getSystemStatus(signal?: AbortSignal): Promise<SystemStatus> {
  const response = await fetch('/api/v1/system/status', { signal, credentials: 'same-origin' });
  if (!response.ok) throw new Error(`后端请求失败（HTTP ${response.status}）`);
  const data: unknown = await response.json();
  if (!data || typeof data !== 'object' || !('name' in data) || data.name !== 'FixHere'
    || !('apiVersion' in data) || data.apiVersion !== 'v1'
    || !('stage' in data) || data.stage !== 'SKELETON') {
    throw new Error('后端响应格式不符合当前接口约定');
  }
  return { name: data.name, apiVersion: data.apiVersion, stage: data.stage };
}
