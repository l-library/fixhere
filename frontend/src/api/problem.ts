const messages: Record<number, string> = {
  400: '请检查填写内容及所选区域、类别。',
  401: '登录已失效，请重新登录。',
  403: '没有权限执行此操作，请确认账号职责。',
  404: '内容不存在或无法查看。',
  409: '内容已变化，请刷新后重试。',
  413: '图片过大，请压缩后重试。',
  500: '服务暂时出现问题，请稍后重试。',
  503: '服务暂时不可用，请稍后重试。',
};

export async function problemMessage(response: Response, login = false): Promise<string> {
  if (login && response.status === 401) return '用户名或密码错误。';
  const problem: unknown = await response.json().catch(() => null);
  if (problem && typeof problem === 'object' && 'detail' in problem && typeof problem.detail === 'string'
      && /[\u3400-\u9fff]/.test(problem.detail)) return problem.detail;
  return messages[response.status] ?? '操作未完成，请稍后重试。';
}
