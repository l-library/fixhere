import { useState, type ReactNode } from 'react';
import { EnvironmentOutlined, FileTextOutlined, FormOutlined, SearchOutlined, StarOutlined, TeamOutlined, ToolOutlined } from '@ant-design/icons';
import { Link, NavLink, useLocation, useNavigate } from 'react-router-dom';
import { useOptionalAuth } from '../identity/AuthContext';
import { ReminderBell } from './ReminderBell';
import { loginState } from '../identity/loginRedirect';
import logo from './assets/fixhere-mark.png';

export function ReportHeader({ extra }: { extra?: ReactNode }) {
  const [signOut, setSignOut] = useState<'pending' | 'failed'>();
  const auth = useOptionalAuth();
  const navigate = useNavigate();
  const location = useLocation();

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
        <nav aria-label="主导航">
          {auth?.me && (auth.me.roles.includes('TECHNICIAN') || auth.me.roles.includes('AREA_ADMIN')) && (
            <div className="navigation-group navigation-work" role="group" aria-label="维修工作">
              <span className="navigation-label">维修工作</span>
              <NavLink to={auth.me.roles.includes('TECHNICIAN') ? '/maintenance/pool' : '/maintenance/managed'}
                className={location.pathname.startsWith('/maintenance/') ? 'work-entry is-current' : 'work-entry'}>
                <ToolOutlined aria-hidden="true" />维修工作台
              </NavLink>
            </div>
          )}
          <div className="navigation-group" role="group" aria-label="报修服务">
            <span className="navigation-label">报修服务</span>
            <NavLink to="/reports" end><FormOutlined aria-hidden="true" />新建报修</NavLink>
            <NavLink to="/reports/mine"><FileTextOutlined aria-hidden="true" />我的工单</NavLink>
            <NavLink to="/reports/summaries"><SearchOutlined aria-hidden="true" />浏览工单</NavLink>
            <NavLink to="/reports/following"><StarOutlined aria-hidden="true" />我的关注</NavLink>
          </div>
          {auth?.me?.roles.includes('SYSTEM_ADMIN') && <div className="navigation-group navigation-admin" role="group" aria-label="系统管理">
            <span className="navigation-label">系统管理</span>
            <NavLink to="/admin/accounts"><TeamOutlined aria-hidden="true" />账号与职责</NavLink>
            <NavLink to="/admin/locations"><EnvironmentOutlined aria-hidden="true" />区域与地图</NavLink>
          </div>}
        </nav>
        <div className="header-tools">
          {auth?.me && <ReminderBell key={auth.me.id} />}
          {extra}
          {import.meta.env.DEV && import.meta.env.MODE === 'local-demo'
            ? <a className="account-action" href="/logout">退出演示</a>
            : auth && !auth.loading && (auth.me ? (
              <div className="header-account">
                <span className="account-avatar" aria-hidden="true">{auth.me.displayName.trim().slice(0, 1) || auth.me.username.slice(0, 1)}</span>
                <span className="account-name" title={auth.me.displayName}>{auth.me.displayName}</span>
                <Link className="account-action" to="/account/password">修改密码</Link>
                <button type="button" className="account-action" title={auth.me.displayName} disabled={signOut === 'pending'} onClick={logout}>
                  {signOut === 'pending' ? '退出中…' : '退出登录'}
                </button>
              </div>
            ) : <Link className="account-action" to="/login" state={loginState(location.pathname + location.search)}>登录</Link>)}
        </div>
      </div>
      {signOut === 'failed' && <p className="signout-error" role="alert">退出失败，请重试或<a href="/login">重新检查登录状态</a>。</p>}
    </header>
  );
}
