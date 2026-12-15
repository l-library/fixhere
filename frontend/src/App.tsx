import { lazy, Suspense } from 'react';
import { ConfigProvider } from 'antd';
import zhCN from 'antd/locale/zh_CN';
import { Link, Route, Routes } from 'react-router-dom';
import { FoundationPage } from './FoundationPage';

const ReportPage = lazy(() => import('./features/reporting/ReportPage'));

export function App() {
  return (
    <ConfigProvider locale={zhCN} theme={{ token: { colorPrimary: '#335ef5', borderRadius: 9, fontFamily: 'inherit' } }}>
      <Routes>
        <Route path="/" element={<FoundationPage />} />
        <Route path="/reports/*" element={<Suspense fallback={<main className="report-main" role="status">正在打开报修工作台…</main>}><ReportPage /></Suspense>} />
        <Route path="*" element={<main className="report-main"><h1>页面不存在</h1><Link to="/">返回首页</Link></main>} />
      </Routes>
    </ConfigProvider>
  );
}
