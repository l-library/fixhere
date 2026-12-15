import { useEffect, useState } from 'react';
import { Alert, Button, Card, ConfigProvider, Space, Tag, Typography } from 'antd';
import zhCN from 'antd/locale/zh_CN';
import { Link, Navigate, Route, Routes } from 'react-router-dom';
import { getSystemStatus, type SystemStatus } from './api/system';
import { AuthProvider, useAuth } from './features/identity/AuthContext';
import { LoginPage } from './features/identity/LoginPage';
import { AccountAdminPage } from './features/identity/AccountAdminPage';
import { LocationAdminPage } from './features/locations/LocationAdminPage';

function FoundationPage() {
  const { me, logout } = useAuth();
  const [status, setStatus] = useState<SystemStatus>();
  const [error, setError] = useState<string>();
  const [attempt, setAttempt] = useState(0);

  useEffect(() => {
    const controller = new AbortController();
    setStatus(undefined);
    setError(undefined);
    getSystemStatus(controller.signal).then(setStatus).catch((reason: unknown) => {
      if (!controller.signal.aborted) setError(reason instanceof Error ? reason.message : '连接失败，请重试');
    });
    return () => controller.abort();
  }, [attempt]);

  const isAdmin = me?.roles.includes('SYSTEM_ADMIN') ?? false;

  return (
    <main className="page">
      <header className="masthead">
        <span className="wordmark">FixHere<span className="brand-dot">.</span></span>
        <Space wrap>
          {me ? <Tag color="green">{me.displayName}</Tag> : <Tag>未登录</Tag>}
          <Link to="/login">{me ? '切换账号' : '登录'}</Link>
          {me && <Button size="small" onClick={() => void logout()}>退出</Button>}
        </Space>
      </header>
      <section className="intro" aria-labelledby="page-title">
        <span className="eyebrow">校园设施故障定位与协同维修系统</span>
        <Typography.Title id="page-title">让校园里的问题，<br />有处可报，有迹可循。</Typography.Title>
        <Typography.Paragraph className="lead">
          从地图上的一个地点，到一次经过确认的修复。<br />当前页面用于验证工程连接，报修流程由各模块逐步接入。
        </Typography.Paragraph>
      </section>
      <section className="cards" aria-label="工程状态与业务边界">
        <Card title="01 / 工程连接">
          <div role="status" aria-live="polite">
            {status ? <Alert type="success" title="前后端连接正常" description={`${status.name} · ${status.apiVersion} · ${status.stage}`} />
              : error ? <Alert type="error" title="暂时无法连接后端" description={error} />
                : <Alert type="info" title="正在检查后端连接…" />}
          </div>
          <Space className="card-actions" wrap>
            <Button aria-label="重新检查" aria-busy={!status && !error} onClick={() => setAttempt(value => value + 1)} loading={!status && !error}>重新检查</Button>
            <a href="/api/docs" target="_blank" rel="noreferrer">查看 API 文档 ↗</a>
          </Space>
          <p className="muted">此检查仅验证 API 连通，不代表报修功能已经实现。</p>
        </Card>
        <Card title="02 / 配置入口">
          {isAdmin ? (
            <Space direction="vertical">
              <Link to="/admin/accounts">账号与职责配置</Link>
              <Link to="/admin/locations">区域、类别与地图配置</Link>
            </Space>
          ) : (
            <Alert type="info" title="配置入口仅对系统管理员开放"
              description="登录具有系统管理职责的账号后可维护账号、区域、类别与地图。" />
          )}
          <ol className="workflow">
            <li><strong>待领取</strong><span>选择区域，说明现场问题</span></li>
            <li><strong>处理中</strong><span>合资格人员领取，沟通并维修</span></li>
            <li><strong>待验收</strong><span>提交结果，等待人工确认</span></li>
            <li><strong>已关闭</strong><span>验收通过，保留处理记录</span></li>
          </ol>
        </Card>
      </section>
      <Alert className="safety" type="warning" title="仅面向非紧急公共设施故障"
        description="危险或紧急情况请联系学校应急渠道。系统不替代应急处置，不提供全天候维修承诺。" />
      <footer>地图辅助定位 · 范围化协作 · 人工验收 · AI 可降级</footer>
    </main>
  );
}

function AdminRoute({ children }: { children: React.ReactNode }) {
  const { me, loading } = useAuth();
  if (loading) return <main className="page"><Typography.Text>正在检查登录状态…</Typography.Text></main>;
  if (!me) return <Navigate to="/login" replace />;
  if (!me.roles.includes('SYSTEM_ADMIN')) {
    return <main className="page"><Alert type="error" title="无权访问" description="需要系统管理职责。" /></main>;
  }
  return children;
}

function AppRoutes() {
  return (
    <Routes>
      <Route path="/" element={<FoundationPage />} />
      <Route path="/login" element={<LoginPage />} />
      <Route path="/admin/accounts" element={<AdminRoute><AccountAdminPage /></AdminRoute>} />
      <Route path="/admin/locations" element={<AdminRoute><LocationAdminPage /></AdminRoute>} />
      <Route path="*" element={<main className="page"><Typography.Title>页面不存在</Typography.Title><Link to="/">返回首页</Link></main>} />
    </Routes>
  );
}

export function App() {
  return (
    <ConfigProvider locale={zhCN} theme={{ token: { colorPrimary: '#246a56', borderRadius: 12, fontFamily: 'system-ui, sans-serif' } }}>
      <AuthProvider>
        <AppRoutes />
      </AuthProvider>
    </ConfigProvider>
  );
}
