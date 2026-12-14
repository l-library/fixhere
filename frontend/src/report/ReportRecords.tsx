import { useEffect, useRef, useState, type FormEvent } from 'react';
import { Button } from 'antd';
import { ArrowLeftOutlined, ArrowRightOutlined, ClockCircleOutlined, EnvironmentOutlined,
  FileTextOutlined, MessageOutlined, RightOutlined, SendOutlined, StarOutlined } from '@ant-design/icons';
import { Link, useLocation, useParams, useSearchParams } from 'react-router-dom';
import { reports } from './api';
import { CategoryIcon, errorMessage, Load, Status, SubmittedAt } from './shared';
import type { Detail, Page, Summary } from './types';
import './records.css';

function EmptyRecords({ mine }: { mine: boolean }) {
  return (
    <div className="records-empty">
      <span aria-hidden="true">{mine ? <FileTextOutlined /> : <StarOutlined />}</span>
      <h2>{mine ? '还没有报修记录' : '还没有关注的工单'}</h2>
      <p>{mine ? '发现公共设施故障？提交报修后，可以在这里跟踪进度。' : '填写报修时，如果发现相似工单，可以直接关注，随时查看进度。'}</p>
      <Link to="/reports">去报修 <ArrowRightOutlined aria-hidden /></Link>
    </div>
  );
}

export function ReportList({ mine }: { mine: boolean }) {
  const [params] = useSearchParams();
  const requested = Number(params.get('page'));
  const page = Number.isSafeInteger(requested) && requested > 0 ? requested : 0;
  const fetchPage = mine ? reports.mine : reports.following;

  return (
    <>
      <div className="page-heading">
        <h1>{mine ? '我的工单' : '我的关注'}</h1>
        <p>{mine ? '查看报修进度，补充现场信息或回复维修人员。' : '查看已关注工单的维修进度。这里只显示区域、类别、提交时间和状态。'}</p>
      </div>
      <Load<Page<Summary>> key={`${mine}-${page}`} load={signal => fetchPage(page, signal)}>
        {data => (
          <section className="report-panel records-panel" aria-label={mine ? '报修记录' : '关注记录'}>
            {data.items.length === 0 ? <EmptyRecords mine={mine} /> : (
              <ul className="records-list">
                {data.items.map(item => {
                  const name = `${item.areaName} · ${item.categoryName}`;
                  const title = mine && 'title' in item && typeof item.title === 'string' && item.title.trim();
                  const row = (
                    <>
                      <span className="record-icon" aria-hidden="true"><CategoryIcon name={item.categoryName} /></span>
                      <div className="record-summary">
                        <h2>{title || name}</h2>
                        {title && <p><EnvironmentOutlined aria-hidden /> {name}</p>}
                      </div>
                      <div className="record-date"><ClockCircleOutlined aria-hidden /><SubmittedAt value={item.createdAt} /></div>
                      <Status value={item.status} />
                    </>
                  );
                  return (
                    <li key={item.id}>
                      {mine ? (
                        <Link className="record-row" to={`/reports/mine/${item.id}?page=${page}`}>
                          {row}<RightOutlined className="record-chevron" aria-hidden />
                        </Link>
                      ) : <div className="record-row">{row}</div>}
                    </li>
                  );
                })}
              </ul>
            )}
            {(data.totalPages > 1 || page > 0) && (
              <nav className="records-pagination" aria-label="工单分页">
                {page > 0 && <Link to={`?page=${page - 1}`}>上一页</Link>}
                <span>第 {data.page + 1} 页 · 共 {data.totalElements} 条</span>
                {data.page + 1 < data.totalPages && <Link to={`?page=${page + 1}`}>下一页</Link>}
              </nav>
            )}
          </section>
        )}
      </Load>
    </>
  );
}

function Conversation({ detail }: { detail: Detail }) {
  const [comments, setComments] = useState(detail.comments);
  const [text, setText] = useState('');
  const [sending, setSending] = useState(false);
  const [error, setError] = useState('');
  const history = useRef<HTMLOListElement>(null);

  useEffect(() => {
    if (history.current) history.current.scrollTop = history.current.scrollHeight;
  }, [comments.length]);

  async function send(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (sending || !text.trim()) return;
    setSending(true);
    setError('');
    try {
      const added = await reports.comment(detail.ticket.id, text.trim());
      setComments(current => [...current, added]);
      setText('');
    } catch (e) {
      setError(errorMessage(e));
    } finally {
      setSending(false);
    }
  }

  return (
    <section className="report-panel record-conversation" aria-labelledby="conversation-title">
      <h2 id="conversation-title"><MessageOutlined aria-hidden /> 工单沟通</h2>
      {comments.length === 0 && <p className="record-no-comments">暂无沟通记录。你可以在下方补充现场情况。</p>}
      <ol ref={history} className="record-history" aria-live="polite" aria-label="沟通记录" tabIndex={comments.length ? 0 : -1}>
        {comments.map(comment => (
          <li key={comment.id} className={comment.mine ? 'is-mine' : undefined}>
            <div><strong>{comment.mine ? '我' : '处理人员'}</strong><SubmittedAt value={comment.createdAt} /></div>
            <p>{comment.text}</p>
          </li>
        ))}
      </ol>
      <form onSubmit={send} className="record-reply">
        <label htmlFor="report-comment">补充说明</label>
        <textarea id="report-comment" rows={3} required maxLength={1000} value={text} disabled={sending}
          placeholder="补充现场情况，或回复维修人员的问题" onChange={e => setText(e.target.value)} />
        {error && <p role="alert">{error}</p>}
        <div>
          <span>{text.length} / 1000</span>
          <Button type="primary" htmlType="submit" icon={<SendOutlined aria-hidden />} loading={sending} disabled={!text.trim()}>
            发送补充
          </Button>
        </div>
      </form>
    </section>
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
        {data => {
          const { ticket } = data;
          return (
            <div className="record-detail">
              <article className="report-panel record-overview">
                <div>
                  <span className="record-icon" aria-hidden="true"><CategoryIcon name={ticket.categoryName} /></span>
                  <h2>{ticket.title || ticket.categoryName}</h2>
                  <Status value={ticket.status} />
                </div>
                <dl>
                  {ticket.title && <><dt>维修类别</dt><dd>{ticket.categoryName}</dd></>}
                  <dt>提交时间</dt><dd><SubmittedAt value={ticket.createdAt} /></dd>
                  <dt>故障地点</dt><dd>{ticket.areaName} · {ticket.locationText}</dd>
                  <dt>故障描述</dt><dd>{ticket.originalDescription}</dd>
                </dl>
              </article>
              <Conversation detail={data} />
            </div>
          );
        }}
      </Load>
    </>
  );
}
