import { useEffect, useState } from 'react';
import { Button } from 'antd';
import { ArrowRightOutlined, CheckCircleFilled, ExclamationCircleFilled, LoadingOutlined, ReloadOutlined, SafetyOutlined } from '@ant-design/icons';
import { Link } from 'react-router-dom';
import { getSystemStatus, type SystemStatus } from './api/system';
import { ReportHeader } from './features/reporting/ReportHeader';
import assistant from './features/reporting/assets/campus-assistant.webp';

export function FoundationPage() {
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
            <span>服务状态</span>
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
          <p>使用管理员分配的校内账号登录后，即可提交报修、补充说明和跟踪工单进度。</p>
        </section>
      </main>
    </>
  );
}
