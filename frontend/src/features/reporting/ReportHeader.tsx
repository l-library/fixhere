import { lazy, Suspense, useState, type ReactNode } from 'react';
import { FileTextOutlined, FormOutlined, SearchOutlined, QuestionCircleOutlined, StarOutlined } from '@ant-design/icons';
import { Link, NavLink } from 'react-router-dom';
import { ReminderBell } from './ReminderBell';
import logo from './assets/icons/map-pin-check-inside.svg';

const ReportGuide = lazy(() => import('./ReportGuide'));

export function ReportHeader({ extra }: { extra?: ReactNode }) {
  const [guide, setGuide] = useState<boolean>();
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
          <ReminderBell />
          <button type="button" className="help-trigger" onClick={() => setGuide(true)} aria-label="报修指南">
            <QuestionCircleOutlined aria-hidden="true" /><span>报修指南</span>
          </button>
          {extra}
          {import.meta.env.DEV && import.meta.env.MODE === 'local-demo' &&
            <a className="demo-exit" href="/logout">退出演示</a>}
        </div>
      </div>
      {guide !== undefined && (
        <Suspense fallback={<span role="status">正在打开报修指南…</span>}>
          <ReportGuide open={guide} onClose={() => setGuide(false)} />
        </Suspense>
      )}
    </header>
  );
}
