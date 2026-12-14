import { lazy, Suspense, useEffect, useState } from 'react';
import { Button, ConfigProvider } from 'antd';
import { ArrowRightOutlined, CheckCircleFilled, ExclamationCircleFilled, LoadingOutlined, ReloadOutlined, SafetyOutlined } from '@ant-design/icons';
import zhCN from 'antd/locale/zh_CN';
import { Link, Route, Routes } from 'react-router-dom';
import { getSystemStatus, type SystemStatus } from './api/system';
import { ReportHeader } from './report/ReportHeader';
import assistant from './report/assets/campus-assistant.webp';

const ReportPage = lazy(() => import('./report/ReportPage'));

function FoundationPage() {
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

  return (
    <>
      <ReportHeader />
      <main className="report-main foundation">
        <section className="welcome report-panel" aria-labelledby="page-title">
          <div>
            <h1 id="page-title">校园设施报修</h1>
            <p>描述故障、标明地点，在同一张工单里与维修人员沟通。</p>
            <Link className="report-entry" to="/reports">进入报修工作台 <ArrowRightOutlined aria-hidden="true" /></Link>
          </div>
          <img src={assistant} alt="" />
        </section>
        <ol className="workflow report-panel" aria-label="报修流程">
          <li><strong>待领取</strong><span>填写地点和故障描述</span></li>
          <li><strong>处理中</strong><span>维修人员接单并处理</span></li>
          <li><strong>待验收</strong><span>核对维修结果</span></li>
          <li><strong>已关闭</strong><span>验收通过，保留记录</span></li>
        </ol>
        <p className="emergency"><SafetyOutlined aria-hidden="true" />仅受理校园公共区域的非紧急故障。遇到危险，请立即联系学校应急渠道。</p>
        <section className="system-check" aria-label="工程状态">
          <div>
            <span>工程骨架 · 0.1</span>
            <div role="status">
              {status ? <><CheckCircleFilled className="connected" aria-hidden="true" />前后端连接正常</>
                : error ? <><ExclamationCircleFilled className="disconnected" aria-hidden="true" />暂时无法连接后端</>
                  : <><LoadingOutlined aria-hidden="true" />正在检查连接…</>}
            </div>
            <Button size="small" type="text" icon={<ReloadOutlined aria-hidden="true" />} aria-label="重新检查"
              onClick={() => setAttempt(n => n + 1)} loading={!error && !status}>重新检查</Button>
            <a href="/api/docs" target="_blank" rel="noreferrer">API 文档</a>
          </div>
          {error && <p>{error}</p>}
          <p>当前版本等待校园账号和区域配置接入，尚未开放实际报修。</p>
        </section>
      </main>
    </>
  );
}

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
