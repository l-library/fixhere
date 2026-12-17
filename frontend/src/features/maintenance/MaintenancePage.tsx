import { useCallback, useState } from 'react';
import { Button } from 'antd';
import { InboxOutlined, SolutionOutlined, TeamOutlined } from '@ant-design/icons';
import { Link, Navigate, NavLink, Route, Routes, useLocation, useParams, useSearchParams } from 'react-router-dom';
import { useAuth } from '../identity/AuthContext';
import type { Me } from '../identity/api';
import { reports, request } from '../reporting/api';
import { Conversation } from '../reporting/Conversation';
import { ReportPhotoLinks } from '../reporting/ReportPhotos';
import { ReportHeader } from '../reporting/ReportHeader';
import { TicketFilters } from '../reporting/TicketFilters';
import { Load, PriorityLabel, ReminderHint, Status, statusLabels, SubmittedAt } from '../reporting/shared';
import type { Page } from '../reporting/types';
import { maintenance, type Event, type Result, type WorkView } from './api';
import { AttachmentLinks } from './AttachmentLinks';
import { WorkflowActions } from './WorkflowActions';
import '../reporting/report.css';
import '../reporting/records.css';
import './maintenance.css';

const viewIcons = { pool: <InboxOutlined aria-hidden />, assigned: <SolutionOutlined aria-hidden />, managed: <TeamOutlined aria-hidden /> };
const views: Record<WorkView, string> = { pool: '待领取工单', assigned: '我处理的工单', managed: '区域管理' };
const eventNames: Record<string, string> = {
  SUBMITTED: '提交报修', CLAIMED: '领取', ASSIGNED: '指派', REASSIGNED: '转派',
  REPAIR_RESULT_SUBMITTED: '提交维修结果', ACCEPTED: '验收通过', REJECTED: '退回维修', PRIORITY_CHANGED: '调整优先级',
};

function WorkList({ view }: { view: WorkView }) {
  const [params] = useSearchParams();
  const query = params.toString();
  const load = useCallback((signal: AbortSignal) => maintenance.list(view, new URLSearchParams(query), signal), [view, query]);
  function next(page: number) { const result = new URLSearchParams(query); result.set('page', String(page)); return `?${result}`; }
  return <>
    <h1>{views[view]}</h1>
    <section className="report-panel work-list">
      <TicketFilters />
      <Load key={`${view}-${query}`} load={load}>{data => <>
        {!data.items.length && <p>没有符合条件的工单。</p>}
        <ul>{data.items.map(ticket => <li key={ticket.id}>
          <Link to={`/maintenance/tickets/${ticket.id}`}>{ticket.title}</Link>
          <span>{ticket.areaName} · {ticket.categoryName}</span><Status value={ticket.status} /><PriorityLabel value={ticket.priority} />
          <ReminderHint ticket={ticket} />
        </li>)}</ul>
        <nav aria-label="维修工单分页">
          {data.page > 0 && <Link to={next(data.page - 1)}>上一页</Link>}
          <span>第 {data.page + 1} 页 · 共 {data.totalElements} 条</span>
          {data.page + 1 < data.totalPages && <Link to={next(data.page + 1)}>下一页</Link>}
        </nav>
      </>}</Load>
    </section>
  </>;
}

function History({ id, kind }: { id: string; kind: 'results' | 'events' }) {
  const [page, setPage] = useState(0);
  const load = useCallback((signal: AbortSignal) => kind === 'results'
    ? maintenance.results(id, page, signal) : maintenance.events(id, page, signal), [id, kind, page]);
  return <section className="report-panel work-history" aria-label={kind === 'results' ? '维修结果历史' : '操作历史'}>
    <h2>{kind === 'results' ? '维修结果历史' : '操作历史'}</h2>
    <Load<Page<Result | Event>> key={page} load={load}>{data => <>
      {!data.items.length && <p>暂无记录。</p>}
      <ol>{data.items.map(item => <li key={item.id}>{'description' in item ? <>
        <SubmittedAt value={item.createdAt} /><p>{item.description}</p><small>提交人：{item.submittedByName}</small>
        <AttachmentLinks ticketId={id} fileIds={item.attachmentIds} />
      </> : <>
        <strong>{eventNames[item.type] ?? item.type}</strong> · <SubmittedAt value={item.occurredAt} />
        <p>{item.fromStatus && `${statusLabels[item.fromStatus]} → `}{statusLabels[item.toStatus]}</p>
        {item.assigneeName && <p>处理人：{item.assigneeName}</p>}
        {item.previousAssigneeName && item.previousAssigneeId !== item.assigneeId && <p>原处理人：{item.previousAssigneeName}</p>}
        {item.priority && <p>{item.previousPriority && <><PriorityLabel value={item.previousPriority} /> → </>}<PriorityLabel value={item.priority} /></p>}
        {item.reason && <p>{item.reason}</p>}<small>操作者：{item.actorName}</small>
      </>}</li>)}</ol>
      {data.totalPages > 1 && <nav aria-label={kind === 'results' ? '维修结果分页' : '操作历史分页'}>
        <Button disabled={!page} onClick={() => setPage(n => n - 1)}>上一页记录</Button>
        <span>{page + 1} / {data.totalPages}</span>
        <Button disabled={page + 1 >= data.totalPages} onClick={() => setPage(n => n + 1)}>下一页记录</Button>
      </nav>}
    </>}</Load>
  </section>;
}

function WorkDetail() {
  const { id } = useParams();
  const [revision, refresh] = useState(0);
  const load = useCallback(async (signal: AbortSignal) => {
    const [ticket, me, options] = await Promise.all([reports.detail(id!, signal), request<Me>('/auth/me', { signal }), reports.options(signal)]);
    return { ticket, me, active: options.areas.some(area => area.id === ticket.areaId)
      && options.categories.some(category => category.id === ticket.categoryId) };
  }, [id]);
  return <>
    <h1>工单维修详情</h1>
    <p><Link className="back-link" to="/reports/mine">我的工单</Link></p>
    <Button onClick={() => refresh(n => n + 1)}>刷新工单</Button>
    <Load key={`${id}-${revision}`} load={load}>{({ ticket, me, active }) => <div className="work-detail">
      <article className="report-panel work-overview">
        <h2>{ticket.title}</h2><Status value={ticket.status} /> <PriorityLabel value={ticket.priority} />
        <dl>
          <dt>故障地点</dt><dd>{ticket.areaName} · {ticket.locationText}</dd>
          <dt>维修类别</dt><dd>{ticket.categoryName}</dd>
          <dt>故障描述</dt><dd>{ticket.description}
            <ReportPhotoLinks ticketId={ticket.id} fileIds={ticket.attachmentIds} label="报修图片附件" />
          </dd>
          {ticket.originalDescription !== ticket.description && <><dt>原始描述</dt><dd>{ticket.originalDescription}</dd></>}
          <dt>报修人</dt><dd>{ticket.reporterName}</dd>
          <dt>当前处理人</dt><dd>{ticket.assigneeName ?? '尚未分配'}</dd>
          <dt>最近更新</dt><dd><SubmittedAt value={ticket.updatedAt} /></dd>
          <dt>到期提醒</dt><dd><ReminderHint ticket={ticket} /></dd>
          {ticket.pendingRepairResult && <><dt>当前待验收结果</dt><dd>
            {ticket.pendingRepairResult.description}
            <AttachmentLinks ticketId={ticket.id} fileIds={ticket.pendingRepairResult.attachmentIds} />
          </dd></>}
        </dl>
      </article>
      <WorkflowActions ticket={ticket} me={me} active={active} onSaved={() => refresh(n => n + 1)} />
      <History id={ticket.id} kind="results" /><History id={ticket.id} kind="events" />
      <Conversation ticket={ticket} />
    </div>}</Load>
  </>;
}

export default function MaintenancePage() {
  const { me, loading } = useAuth();
  const location = useLocation();
  const technician = me?.roles.includes('TECHNICIAN');
  const manager = me?.roles.includes('AREA_ADMIN');
  const allowed = (view: WorkView) => view === 'managed' ? manager : technician;
  const denied = <section className="report-panel work-overview"><h1>无权访问</h1><p>当前账号没有这项工作职责。</p><Link to="/">返回首页</Link></section>;
  return <div className="report-site">
    <ReportHeader />
    <main className="report-main maintenance-main">
      {(technician || manager) && <nav className="work-nav" aria-label="维修工作台">
        {(Object.keys(views) as WorkView[]).filter(allowed).map(view =>
          <NavLink key={view} to={`/maintenance/${view}`}>{viewIcons[view]}{views[view]}</NavLink>)}
      </nav>}
      {loading ? <p role="status">正在加载…</p> : !me ? <p>请<Link to="/login" state={{ from: location.pathname + location.search }}>登录</Link>后进入维修工作台。</p> : <Routes>
        <Route index element={technician || manager ? <Navigate to={technician ? 'pool' : 'managed'} replace /> : denied} />
        <Route path="pool" element={allowed('pool') ? <WorkList view="pool" /> : denied} />
        <Route path="assigned" element={allowed('assigned') ? <WorkList view="assigned" /> : denied} />
        <Route path="managed" element={allowed('managed') ? <WorkList view="managed" /> : denied} />
        <Route path="tickets/:id" element={<WorkDetail />} />
        <Route path="*" element={<p>页面不存在。</p>} />
      </Routes>}
    </main>
  </div>;
}
