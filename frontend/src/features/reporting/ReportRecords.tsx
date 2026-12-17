import { useState } from 'react';
import { ArrowLeftOutlined, ArrowRightOutlined, ClockCircleOutlined, EnvironmentOutlined,
  FileTextOutlined, RightOutlined, StarOutlined } from '@ant-design/icons';
import { Link, Navigate, useLocation, useParams, useSearchParams } from 'react-router-dom';
import { reports } from './api';
import { CategoryIcon, FollowButton, Load, PriorityLabel, ReminderHint, Status, SubmittedAt } from './shared';
import { TicketFilters } from './TicketFilters';
import { Conversation } from './Conversation';
import { ReportPhotoLinks } from './ReportPhotos';
import type { Page, TicketListItem, TicketSummary } from './types';
import './records.css';

const views = {
  mine: ['我的工单', '查看报修进度，补充现场信息或回复维修人员。'],
  following: ['我的关注', '跟踪你关注的设施故障，了解最新处理进度。'],
  summaries: ['浏览工单', '按区域和类别查找相似故障，查看处理进度。'],
};

const emptyCopy = {
  mine: { icon: <FileTextOutlined />, title: '还没有报修记录', text: '发现公共设施故障，可以提交报修。', link: '/reports', action: '去报修' },
  following: { icon: <StarOutlined />, title: '还没有关注工单', text: '浏览工单时可以关注故障，方便持续查看进度。', link: '/reports/summaries', action: '去浏览工单' },
  summaries: { icon: <FileTextOutlined />, title: '还没有可查看的工单', text: '已提交的公共设施报修会显示在这里。', link: '/reports', action: '去报修' },
};

function EmptyRecords({ view, filtered }: { view: keyof typeof views; filtered: boolean }) {
  const content = emptyCopy[view];
  return (
    <div className="records-empty">
      <span aria-hidden="true">{content.icon}</span>
      <h2>{filtered ? '没有符合条件的工单' : content.title}</h2>
      <p>{filtered ? '可以调整或清空筛选条件。' : content.text}</p>
      {!filtered && <Link to={content.link}>{content.action} <ArrowRightOutlined aria-hidden /></Link>}
    </div>
  );
}

function RecordRow({ item, label }: { item: TicketListItem | TicketSummary; label?: string | null }) {
  const name = `${item.areaName} · ${item.categoryName}`;
  return (
    <>
      <span className="record-icon" aria-hidden="true"><CategoryIcon name={item.categoryName} /></span>
      <div className="record-summary">
        <h2>{label || name}</h2>
        {label && <p><EnvironmentOutlined aria-hidden /> {name}</p>}
        {'firstReminderAt' in item && <ReminderHint ticket={item} />}
      </div>
      <div className="record-date"><ClockCircleOutlined aria-hidden /><SubmittedAt value={item.createdAt} /></div>
      <PriorityLabel value={item.priority} />
      <Status value={item.status} />
      <RightOutlined className="record-chevron" aria-hidden />
    </>
  );
}

export function ReportList({ view }: { view: keyof typeof views }) {
  const [params, setParams] = useSearchParams();
  const [revision, refresh] = useState(0);
  const requested = Number(params.get('page'));
  const page = Number.isSafeInteger(requested) && requested > 0 ? requested : 0;
  const mine = view === 'mine';
  const following = view === 'following';
  const filtered = ['priority', 'status', 'areaId', 'categoryId', 'createdFrom', 'createdTo'].some(key => params.has(key));
  const query = (n: number) => {
    const next = new URLSearchParams(params);
    next.set('page', String(n));
    return next;
  };

  return (
    <>
      <div className="page-heading">
        <h1>{views[view][0]}</h1>
        <p>{views[view][1]}</p>
      </div>
      <section className="report-panel records-panel" aria-label={views[view][0]}>
        <TicketFilters key={view} />
        <Load<Page<TicketListItem | TicketSummary>> key={`${view}-${params}-${revision}`} load={signal =>
          mine ? reports.mine(query(page), signal) : reports.summaries(query(page), following, signal)}>
          {data => page > 0 && page >= data.totalPages && !data.items.length ? (
            <Navigate replace to={`?${query(Math.max(0, data.totalPages - 1))}`} />
          ) : (
            <>
              {!data.items.length ? <EmptyRecords view={view} filtered={filtered} /> : (
                <ul className="records-list">
                  {data.items.map(item => (
                    <li key={item.id}>
                      {mine && 'title' in item ? (
                        <Link className="record-row" to={`/reports/mine/${item.id}?${query(page)}`}>
                          <RecordRow item={item} label={item.title} />
                        </Link>
                      ) : !mine && 'following' in item && (
                        <div className="summary-row">
                          <Link className="record-row" state={{ following }} to={`/reports/summaries/${item.id}?${query(page)}`}>
                            <RecordRow item={item} label={item.title} />
                          </Link>
                          <p className="public-fault-location"><EnvironmentOutlined aria-hidden />{item.locationText}</p>
                          <p className="public-fault-description">{item.description}</p>
                          <FollowButton ticket={item} onUnfollow={() => {
                            if (!following) return;
                            if (data.items.length === 1 && page > 0) setParams(query(page - 1), { replace: true });
                            else refresh(n => n + 1);
                          }} />
                        </div>
                      )}
                    </li>
                  ))}
                </ul>
              )}
              {(data.totalPages > 1 || page > 0) && (
                <nav className="records-pagination" aria-label="工单分页">
                  {page > 0 && <Link to={`?${query(page - 1)}`}>上一页</Link>}
                  <span>第 {data.page + 1} 页 · 共 {data.totalElements} 条</span>
                  {data.page + 1 < data.totalPages && <Link to={`?${query(page + 1)}`}>下一页</Link>}
                </nav>
              )}
            </>
          )}
        </Load>
      </section>
    </>
  );
}

export function SummaryDetail() {
  const { id } = useParams();
  const { state, search } = useLocation();
  return (
    <>
      <div className="page-heading record-heading">
        <h1>故障详情</h1>
        <Link to={`/reports/${state?.following ? 'following' : 'summaries'}${search}`}><ArrowLeftOutlined aria-hidden /> 返回列表</Link>
      </div>
      <Load key={id} load={signal => reports.summary(id!, signal)}>
        {item => (
          <article className="report-panel record-overview summary-overview">
            <div>
              <span className="record-icon" aria-hidden="true"><CategoryIcon name={item.categoryName} /></span>
              <h2>{item.title}</h2>
              <Status value={item.status} />
            </div>
            <dl>
              <dt>维修类别</dt><dd>{item.categoryName}</dd>
              <dt>故障地点</dt><dd>{item.areaName} · {item.locationText}</dd>
              <dt>故障描述</dt><dd>{item.description}</dd>
              <dt>处理顺序</dt><dd><PriorityLabel value={item.priority} /></dd>
              <dt>提交时间</dt><dd><SubmittedAt value={item.createdAt} /></dd>
              <dt>最近更新</dt><dd><SubmittedAt value={item.updatedAt} /></dd>
            </dl>
            <FollowButton ticket={item} />
          </article>
        )}
      </Load>
    </>
  );
}

export function MyReport() {
  const { id } = useParams();
  const { state, search } = useLocation();
  return (
    <>
      <div className="page-heading record-heading">
        <h1>工单详情</h1>
        <Link to={`/reports/mine${search}`}><ArrowLeftOutlined aria-hidden /> 返回我的工单</Link>
        {state?.submitted && <p role="status">报修已提交，可在这里跟踪维修进度。</p>}
      </div>
      <Load key={id} load={signal => reports.detail(id!, signal)}>
        {ticket => (
          <div className="record-detail">
            <article className="report-panel record-overview">
              <div>
                <span className="record-icon" aria-hidden="true"><CategoryIcon name={ticket.categoryName} /></span>
                <h2>{ticket.title}</h2>
                <Status value={ticket.status} />
                <Link to={`/maintenance/tickets/${ticket.id}`}>维修进度与验收</Link>
              </div>
              <dl>
                <dt>维修类别</dt><dd>{ticket.categoryName}</dd>
                <dt>处理顺序</dt><dd><PriorityLabel value={ticket.priority} /></dd>
                <dt>提交时间</dt><dd><SubmittedAt value={ticket.createdAt} /></dd>
                <dt>最近更新</dt><dd><SubmittedAt value={ticket.updatedAt} /></dd>
                <dt>到期提醒</dt><dd><ReminderHint ticket={ticket} /></dd>
                <dt>故障地点</dt><dd>{ticket.areaName} · {ticket.locationText}</dd>
                <dt>故障描述</dt><dd>{ticket.description}</dd>
                {ticket.attachmentIds.length > 0 && <>
                  <dt>现场图片</dt>
                  <dd><ReportPhotoLinks ticketId={ticket.id} fileIds={ticket.attachmentIds} label="报修图片附件" /></dd>
                </>}
                {ticket.description !== ticket.originalDescription && <><dt>原始描述</dt><dd>{ticket.originalDescription}</dd></>}
                {ticket.pendingRepairResult && <>
                  <dt>维修结果</dt>
                  <dd>{ticket.pendingRepairResult.description}
                    <ReportPhotoLinks ticketId={ticket.id} fileIds={ticket.pendingRepairResult.attachmentIds} label="维修结果图片附件" />
                  </dd>
                </>}
              </dl>
            </article>
            <Conversation ticket={ticket} />
          </div>
        )}
      </Load>
    </>
  );
}
