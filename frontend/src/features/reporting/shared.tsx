import { useEffect, useState, type ReactNode } from 'react';
import { Button, Spin } from 'antd';
import { LockOutlined, StarOutlined, WarningOutlined } from '@ant-design/icons';
import { ReportError, reports } from './api';
import { Link, useLocation } from 'react-router-dom';
import type { Priority, Status as TicketStatus, TicketSummary } from './types';
import bulb from './assets/icons/lightbulb.svg';
import water from './assets/icons/droplets.svg';
import door from './assets/icons/door-open.svg';
import chair from './assets/icons/armchair.svg';
import air from './assets/icons/air-vent.svg';
import repair from './assets/icons/wrench.svg';

export const statusLabels = {
  UNCLAIMED: '待领取', IN_PROGRESS: '处理中', PENDING_ACCEPTANCE: '待验收', CLOSED: '已关闭',
};

// Icons are presentation only. Valid names and IDs always come from the directory.
const symbols: [RegExp, string][] = [
  [/照明|灯具|灯光/, bulb], [/给排水|水管|供水|卫浴/, water], [/门|窗/, door],
  [/桌|椅|家具/, chair], [/空调|通风/, air],
];

export function CategoryIcon({ name }: { name: string }) {
  const src = symbols.find(([pattern]) => pattern.test(name))?.[1] ?? repair;
  return <img className="category-icon" src={src} width="26" height="26" alt="" />;
}

export function Status({ value }: { value: TicketStatus }) {
  return <span className="report-status" data-status={value}>{statusLabels[value]}</span>;
}

export const priorityLabels = { HIGH: '高', NORMAL: '普通', LOW: '低' };

export function PriorityLabel({ value }: { value: Priority }) {
  return <span className="report-priority" data-priority={value}>优先级 · {priorityLabels[value]}</span>;
}

export function FollowButton({ ticket, match, onUnfollow }: {
  ticket: TicketSummary; match?: boolean; onUnfollow?: () => void;
}) {
  const [pending, setPending] = useState(false);
  const [following, setFollowing] = useState(ticket.following);
  const [error, setError] = useState('');

  async function toggle() {
    setPending(true);
    setError('');
    try {
      await reports.follow(ticket.id, !following);
      setFollowing(!following);
      if (following) onUnfollow?.();
    } catch (e) {
      setError(errorMessage(e));
    } finally {
      setPending(false);
    }
  }

  return (
    <div className="follow-action">
      {match && following && <Link to="/reports/following">已关注，查看进度</Link>}
      <Button htmlType="button" icon={<StarOutlined aria-hidden />} loading={pending} onClick={toggle}>
        {following ? '取消关注' : match ? '关注这张工单' : '关注工单'}
      </Button>
      {error && <p role="alert">{error}</p>}
    </div>
  );
}

export function SubmittedAt({ value }: { value: string }) {
  return <time className="report-time" dateTime={value}>{new Date(value).toLocaleString('zh-CN', {
    month: 'long', day: 'numeric', year: 'numeric', hour: '2-digit', minute: '2-digit',
  })}</time>;
}

export function errorMessage(reason: unknown) {
  return reason instanceof ReportError ? reason.message : '暂时无法连接，请稍后重试。';
}

export function Load<T>({ load, children }: {
  load: (signal: AbortSignal) => Promise<T>;
  children: (value: T) => ReactNode;
}) {
  const location = useLocation();
  const currentPath = location.pathname + location.search;
  const [value, setValue] = useState<T>();
  const [failure, setFailure] = useState<{ login: boolean; message: string }>();
  const [retry, setRetry] = useState(0);

  useEffect(() => {
    const controller = new AbortController();
    setFailure(undefined);
    load(controller.signal).then(data => {
      if (!controller.signal.aborted) setValue(data);
    }).catch((e: unknown) => {
      if (!controller.signal.aborted) setFailure({
        login: e instanceof ReportError && e.status === 401, message: errorMessage(e),
      });
    });
    return () => controller.abort();
  }, [load, retry]);

  if (failure) return (
    <section className="report-panel report-state" role="alert">
      {failure.login ? <LockOutlined aria-hidden="true" /> : <WarningOutlined aria-hidden="true" />}
      <h2>{failure.login ? '登录后使用报修服务' : '暂时无法加载'}</h2>
      <p>{failure.message}</p>
      {failure.login && (
        <Link className="report-entry" to="/login" state={{ from: currentPath, force: true }}>
          {import.meta.env.DEV && import.meta.env.MODE === 'local-demo' ? '登录本地演示' : '前往登录'}
        </Link>
      )}
      <Button type={failure.login ? 'link' : 'primary'} onClick={() => setRetry(n => n + 1)}>重新加载</Button>
    </section>
  );
  return value === undefined
    ? <div className="report-panel report-state" role="status"><Spin /><p>正在加载…</p></div>
    : children(value);
}
