import { useState, type FormEvent } from 'react';
import { Alert, Button, Card, Input } from 'antd';
import { ArrowLeftOutlined } from '@ant-design/icons';
import { Link, Navigate, useLocation, useNavigate } from 'react-router-dom';
import { useAuth } from './AuthContext';
import { forceLogin, returnPath } from './loginRedirect';

export function LoginPage() {
  const { me, login } = useAuth();
  const navigate = useNavigate();
  const location = useLocation();
  const from = returnPath(location.state);
  const [username, setUsername] = useState('');
  const [password, setPassword] = useState('');
  const [error, setError] = useState<string>();
  const [busy, setBusy] = useState(false);

  if (me && !forceLogin(location.state)) return <Navigate to={from} replace />;

  async function submit(event: FormEvent) {
    event.preventDefault();
    setBusy(true);
    setError(undefined);
    try {
      await login(username, password);
      navigate(from, { replace: true });
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : '登录失败，请重试');
    } finally {
      setBusy(false);
    }
  }

  return (
    <main className="page login-page">
      <div className="login-shell">
        <Link className="back-link" to="/"><ArrowLeftOutlined aria-hidden="true" />返回首页</Link>
        <Card title="登录" className="narrow-card">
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
        </Card>
      </div>
    </main>
  );
}
