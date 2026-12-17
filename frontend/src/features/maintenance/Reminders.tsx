import '../reporting/records.css';
import './maintenance.css';
import { useCallback, useState } from 'react';
import { Button } from 'antd';
import { Link } from 'react-router-dom';
import { reports } from '../reporting/api';
import { Load, ReminderRuleGuide, Status, SubmittedAt, reminderRule, statusLabels } from '../reporting/shared';
import type { Page, Reminder } from '../reporting/types';

function repeatLabel(minutes: number) {
  if (minutes === 60) return '每小时';
  if (minutes === 1440) return '每天';
  return `每 ${minutes / 60} 小时`;
}

export function Reminders() {
  const [page, setPage] = useState(0);
  const load = useCallback((signal: AbortSignal) => reports.reminders(page, 20, signal), [page]);
  return <>
    <div className="page-heading">
      <h1>到期提醒</h1>
      <p>仅列出已达到当前阶段提醒时间的工单；提醒不改变工单状态。</p>
    </div>
    <ReminderRuleGuide />
    <Load<Page<Reminder>> key={page} load={load}>{data => data.items.length ? <>
      <ul className="reminder-list">{data.items.map(item => <li key={item.ticketId}>
        <div className="reminder-heading">
          <Link to={`/maintenance/tickets/${item.ticketId}`}>{item.title}</Link>
          <Status value={item.status} />
        </div>
        <p>{item.areaName} · {item.categoryName}</p>
        <p>进入{statusLabels[item.status]}阶段：<SubmittedAt value={item.stageStartedAt} /></p>
        <p>首次提醒：<SubmittedAt value={item.firstReminderAt} /> · {repeatLabel(item.repeatMinutes)}提醒</p>
        <p>提醒对象：{reminderRule(item.status)?.recipients ?? '—'}</p>
        <Link className="reminder-action" to={`/maintenance/tickets/${item.ticketId}`}>查看并处理工单</Link>
      </li>)}</ul>
      {data.totalPages > 1 && <nav className="records-pagination" aria-label="提醒分页">
        <Button disabled={!page} onClick={() => setPage(n => n - 1)}>上一页提醒</Button>
        <span>{page + 1} / {data.totalPages}</span>
        <Button disabled={page + 1 >= data.totalPages} onClick={() => setPage(n => n + 1)}>下一页提醒</Button>
      </nav>}
    </> : <section className="report-panel reminder-empty">
      <h2>目前没有到期提醒</h2>
      <p>达到提醒时间的工单才会显示在这里；未到时间或不再符合条件的工单不会出现。</p>
    </section>}</Load>
  </>;
}
