import { useCallback, useState } from 'react';
import { Button } from 'antd';
import { Link } from 'react-router-dom';
import { reports } from '../reporting/api';
import { Load, Status, SubmittedAt, statusLabels } from '../reporting/shared';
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
      <p>待领取超过 1 小时、处理中超过 4 小时、待验收超过 24 小时会提醒当前责任人；系统不会因报修人沉默自动关闭工单。</p>
    </div>
    <Load<Page<Reminder>> key={page} load={load}>{data => data.items.length ? <>
      <ul className="reminder-list">{data.items.map(item => <li key={item.ticketId}>
        <div className="reminder-heading">
          <Link to={`/maintenance/tickets/${item.ticketId}`}>{item.title}</Link>
          <Status value={item.status} />
        </div>
        <p>{item.areaName} · {item.categoryName}</p>
        <p>进入「{statusLabels[item.status]}」阶段：<SubmittedAt value={item.stageStartedAt} /></p>
        <p>首次应提醒：<SubmittedAt value={item.firstReminderAt} /> · {repeatLabel(item.repeatMinutes)}持续提醒</p>
        <Link className="reminder-action" to={`/maintenance/tickets/${item.ticketId}`}>查看并处理工单</Link>
      </li>)}</ul>
      {data.totalPages > 1 && <nav className="records-pagination" aria-label="提醒分页">
        <Button disabled={!page} onClick={() => setPage(n => n - 1)}>上一页提醒</Button>
        <span>{page + 1} / {data.totalPages}</span>
        <Button disabled={page + 1 >= data.totalPages} onClick={() => setPage(n => n + 1)}>下一页提醒</Button>
      </nav>}
    </> : <section className="report-panel reminder-empty">
      <h2>目前没有到期提醒</h2>
      <p>工单仍在时限内，或已进入下一阶段。到期提醒会持续显示，直到责任人处理或工单关闭。</p>
    </section>}</Load>
  </>;
}
