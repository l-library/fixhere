import { useEffect, useState, type ReactNode } from 'react';
import { Button, Spin } from 'antd';
import { LockOutlined, StarOutlined, WarningOutlined } from '@ant-design/icons';
import { ReportError, reports } from './api';
import { Link, useLocation } from 'react-router-dom';
import type { Priority, Status as TicketStatus, TicketListItem, TicketSummary } from './types';
import bulb from './assets/icons/lightbulb.svg';
import water from './assets/icons/droplets.svg';
import door from './assets/icons/door-open.svg';
import chair from './assets/icons/armchair.svg';
import air from './assets/icons/air-vent.svg';
import repair from './assets/icons/wrench.svg';

export const statusLabels = {
  UNCLAIMED: '待领取', IN_PROGRESS: '处理中', PENDING_ACCEPTANCE: '待验收', CLOSED: '已关闭',
};

type ReminderStatus = Exclude<TicketStatus, 'CLOSED'>;
const reminderRules: Record<ReminderStatus, { brief: string; repeat: string; recipients: string }> = {
  UNCLAIMED: {
    brief: '提交满 1 小时起，每 1 小时提醒区域管理员。', repeat: '每 1 小时', recipients: '区域管理员',
  },
  IN_PROGRESS: {
    brief: '进入当前处理阶段满 4 小时起，每 2 小时提醒当前处理人和区域管理员。',
    repeat: '每 2 小时', recipients: '当前处理人和区域管理员',
  },
  PENDING_ACCEPTANCE: {
    brief: '当前维修结果提交满 24 小时起，每 24 小时提醒报修人和区域管理员。',
    repeat: '每 24 小时', recipients: '报修人和区域管理员',
  },
};

export function reminderRule(status: TicketStatus) {
  return status === 'CLOSED' ? undefined : reminderRules[status];
}

export function ReminderRuleGuide() {
  return <section className="report-panel reminder-guide" aria-labelledby="reminder-rule-heading">
    <h2 id="reminder-rule-heading">提醒规则</h2>
    <p>提醒只作站内提示，不改变工单状态；进入下一阶段后重新计时，已关闭、区域或类别停用或不再有对应职责时不发送提醒。</p>
    <ul>
      {(Object.keys(reminderRules) as ReminderStatus[]).map(status => <li key={status}>
        <Status value={status} /><span>{reminderRules[status].brief}</span>
      </li>)}
    </ul>
  </section>;
}

export function ReminderHint({ ticket }: { ticket: Pick<TicketListItem, 'status' | 'firstReminderAt'> }) {
  const rule = reminderRule(ticket.status);
  if (!rule) return <span className="reminder-hint">已关闭，不再发送到期提醒。</span>;
  if (!ticket.firstReminderAt) {
    return <span className="reminder-hint">当前不会发送到期提醒（区域或类别可能已停用）。</span>;
  }
  return <span className="reminder-hint">首次提醒：<SubmittedAt value={ticket.firstReminderAt} />；之后{rule.repeat}提醒{rule.recipients}。</span>;
}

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
