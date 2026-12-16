import { lazy, Suspense, useState, type ReactNode } from 'react';
import { FileTextOutlined, FormOutlined, SearchOutlined, QuestionCircleOutlined, StarOutlined } from '@ant-design/icons';
import { Link, NavLink, useNavigate } from 'react-router-dom';
import { useOptionalAuth } from '../identity/AuthContext';
import { ReminderBell } from './ReminderBell';
import logo from './assets/icons/map-pin-check-inside.svg';

const ReportGuide = lazy(() => import('./ReportGuide'));

export function ReportHeader({ extra }: { extra?: ReactNode }) {
  const [guide, setGuide] = useState<boolean>();
  const [signOut, setSignOut] = useState<'pending' | 'failed'>();
  const auth = useOptionalAuth();
  const navigate = useNavigate();

  async function logout() {
    if (!auth?.me || signOut === 'pending') return;
    setSignOut('pending');
    try {
      await auth.logout();
      navigate('/login', { replace: true });
    } catch {
      setSignOut('failed');
    }
  }

  return (
    <header className="site-header">
      <div className="site-bar">
        <Link className="brand" to="/" aria-label="FixHere 首页">
          <img src={logo} alt="" width="36" height="36" />
          <span>Fix<span>Here</span></span>
        </Link>
        <nav aria-label="报修服务">
          <NavLink to="/reports" end><FormOutlined aria-hidden="true" />新建报修</NavLink>
          <NavLink to="/reports/mine"><FileTextOutlined aria-hidden="true" />我的工单</NavLink>
          <NavLink to="/reports/summaries"><SearchOutlined aria-hidden="true" />浏览工单</NavLink>
          <NavLink to="/reports/following"><StarOutlined aria-hidden="true" />我的关注</NavLink>
          <NavLink to="/maintenance/pool">维修工作台</NavLink>
        </nav>
        <div className="header-tools">
          {auth?.me && <ReminderBell key={auth.me.id} />}
          <button type="button" className="help-trigger" onClick={() => setGuide(true)} aria-label="报修指南">
            <QuestionCircleOutlined aria-hidden="true" /><span>报修指南</span>
          </button>
          {extra}
          {import.meta.env.DEV && import.meta.env.MODE === 'local-demo'
            ? <a className="account-action" href="/logout">退出演示</a>
            : auth && !auth.loading && (auth.me ? (
              <div className="header-account">
                <span title={auth.me.displayName}>{auth.me.displayName}</span>
                <button type="button" className="account-action" title={auth.me.displayName} disabled={signOut === 'pending'} onClick={logout}>
                  {signOut === 'pending' ? '退出中…' : '退出登录'}
                </button>
              </div>
            ) : <Link className="account-action" to="/login">登录</Link>)}
        </div>
      </div>
      {auth?.me?.roles.includes('SYSTEM_ADMIN') && (
        <nav className="admin-nav" aria-label="系统管理">
          <NavLink to="/admin/accounts">账号与职责</NavLink>
          <NavLink to="/admin/locations">区域与地图</NavLink>
        </nav>
      )}
      {signOut === 'failed' && <p className="signout-error" role="alert">退出失败，请重试或<a href="/login">重新检查登录状态</a>。</p>}
      {guide !== undefined && (
        <Suspense fallback={<span role="status">正在打开报修指南…</span>}>
          <ReportGuide open={guide} onClose={() => setGuide(false)} />
        </Suspense>
      )}
    </header>
  );
}
