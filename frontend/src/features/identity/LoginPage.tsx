import { useState, type FormEvent } from 'react';
import { Alert, Button, Card, Input, Typography } from 'antd';
import { Navigate, useNavigate } from 'react-router-dom';
import { useAuth } from './AuthContext';

export function LoginPage() {
  const { me, login } = useAuth();
  const navigate = useNavigate();
  const [username, setUsername] = useState('');
  const [password, setPassword] = useState('');
  const [error, setError] = useState<string>();
  const [busy, setBusy] = useState(false);

  if (me) return <Navigate to="/" replace />;

  async function submit(event: FormEvent) {
    event.preventDefault();
    setBusy(true);
    setError(undefined);
    try {
      await login(username, password);
      navigate('/', { replace: true });
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : '登录失败，请重试');
    } finally {
      setBusy(false);
    }
  }

  return (
    <main className="page">
      <Card title="账号登录" className="narrow-card">
        <Typography.Paragraph type="secondary">
          使用由系统管理员创建的校内账号登录。系统不提供自助注册或匿名报修。
        </Typography.Paragraph>
        <form onSubmit={submit} aria-label="登录表单">
          <label className="field-label" htmlFor="login-username">用户名</label>
          <Input id="login-username" autoComplete="username" value={username}
            onChange={event => setUsername(event.target.value)} required />
          <label className="field-label" htmlFor="login-password">密码</label>
          <Input.Password id="login-password" autoComplete="current-password" value={password}
            onChange={event => setPassword(event.target.value)} required />
          {error && <Alert className="form-alert" type="error" title={error} />}
          <Button className="form-submit" type="primary" htmlType="submit" loading={busy} block>
            登录
          </Button>
        </form>
        <Alert className="form-alert" type="warning" title="紧急情况"
          description="危险或紧急情况请联系学校应急渠道，不要通过普通报修流程处置。" />
      </Card>
    </main>
  );
}
