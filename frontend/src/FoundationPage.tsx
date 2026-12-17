import { ArrowRightOutlined, FileTextOutlined, FormOutlined } from '@ant-design/icons';
import { Link } from 'react-router-dom';
import { useOptionalAuth } from './features/identity/AuthContext';
import { ReportHeader } from './features/reporting/ReportHeader';

export function FoundationPage() {
  const auth = useOptionalAuth();
  const me = auth?.me;

  return (
    <>
      <ReportHeader />
      <main className="report-main">
        <section className="home-panel report-panel" aria-labelledby="page-title">
          <div className="home-intro">
            <h1 id="page-title">校园设施报修</h1>
            <p>{me ? '需要修哪里？' : '登录后即可提交报修并查看维修进度。'}</p>
          </div>
          <div className="home-actions">
            {auth?.loading ? <span role="status">正在加载…</span> : me ? (
              <>
                <Link className="home-action home-action-primary" to="/reports">
                  <FormOutlined aria-hidden="true" />
                  <span><strong>我要报修</strong><small>填写故障位置和情况</small></span>
                  <ArrowRightOutlined aria-hidden="true" />
                </Link>
                <Link className="home-action" to="/reports/mine">
                  <FileTextOutlined aria-hidden="true" />
                  <span><strong>我的工单</strong><small>查看进度、补充说明、验收</small></span>
                  <ArrowRightOutlined aria-hidden="true" />
                </Link>
              </>
            ) : (
              <Link className="home-action home-action-primary" to="/login">
                <FormOutlined aria-hidden="true" />
                <span><strong>登录</strong><small>登录后提交报修或查看工单</small></span>
                <ArrowRightOutlined aria-hidden="true" />
              </Link>
            )}
          </div>
        </section>
      </main>
    </>
  );
}
