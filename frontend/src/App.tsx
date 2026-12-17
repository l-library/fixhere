import { lazy, Suspense } from 'react';
import { Alert, ConfigProvider, Typography } from 'antd';
import zhCN from 'antd/locale/zh_CN';
import { Link, Navigate, Route, Routes, useLocation } from 'react-router-dom';
import { AuthProvider, useAuth } from './features/identity/AuthContext';
import { LoginPage } from './features/identity/LoginPage';
import { ChangePasswordPage } from './features/identity/ChangePasswordPage';
import { ReportHeader } from './features/reporting/ReportHeader';
import { AccountAdminPage } from './features/identity/AccountAdminPage';
import { LocationAdminPage } from './features/locations/LocationAdminPage';
import { FoundationPage } from './FoundationPage';
import { loginState } from './features/identity/loginRedirect';

const Reminders = lazy(() => import('./features/maintenance/Reminders').then(module => ({ default: module.Reminders })));
const ReportPage = lazy(() => import('./features/reporting/ReportPage'));
const MaintenancePage = lazy(() => import('./features/maintenance/MaintenancePage'));

function AdminRoute({ children }: { children: React.ReactNode }) {
  const { me, loading } = useAuth();
  const location = useLocation();
  if (loading) return <main className="page"><Typography.Text>正在检查登录状态…</Typography.Text></main>;
  if (!me) return <Navigate to="/login" replace state={loginState(location.pathname + location.search)} />;
  if (!me.roles.includes('SYSTEM_ADMIN')) {
    return <>
      <ReportHeader />
      <main className="page">
        <Typography.Title level={2}>无权访问</Typography.Title>
        <Alert type="error" showIcon title="这个页面仅对系统管理员开放。" />
        <p><Link to="/">返回首页</Link> · <Link to="/reports/mine">查看我的工单</Link></p>
      </main>
    </>;
  }
  return children;
}

function SignedInRoute({ children }: { children: React.ReactNode }) {
  const { me, loading } = useAuth();
  const location = useLocation();
  if (loading) return <main className="page"><Typography.Text>正在检查登录状态…</Typography.Text></main>;
  if (!me) return <Navigate to="/login" replace state={loginState(location.pathname + location.search)} />;
  return children;
}

function AppRoutes() {
  return (
    <Routes>
      <Route path="/" element={<FoundationPage />} />
      <Route path="/login" element={<LoginPage />} />
      <Route path="/account/password" element={<SignedInRoute><ChangePasswordPage /></SignedInRoute>} />
      <Route path="/admin/accounts" element={<AdminRoute><AccountAdminPage /></AdminRoute>} />
      <Route path="/admin/locations" element={<AdminRoute><LocationAdminPage /></AdminRoute>} />
      <Route path="/reminders" element={<><ReportHeader /><main className="report-main"><Suspense fallback={<p role="status">正在加载提醒…</p>}><Reminders /></Suspense></main></>} />
      <Route path="/maintenance/reminders" element={<Navigate to="/reminders" replace />} />
      <Route path="/maintenance/*" element={<Suspense fallback={<main role="status">正在打开维修工作台…</main>}><MaintenancePage /></Suspense>} />
      <Route path="/reports/*" element={<Suspense fallback={<main className="report-main" role="status">正在打开报修工作台…</main>}><ReportPage /></Suspense>} />
      <Route path="*" element={<main className="page"><Typography.Title>页面不存在</Typography.Title><Link to="/">返回首页</Link></main>} />
    </Routes>
  );
}

export function App() {
  return (
    <ConfigProvider locale={zhCN} theme={{ token: { colorPrimary: '#335ef5', borderRadius: 9, fontFamily: 'inherit' } }}>
      <AuthProvider>
        <AppRoutes />
      </AuthProvider>
    </ConfigProvider>
  );
}
