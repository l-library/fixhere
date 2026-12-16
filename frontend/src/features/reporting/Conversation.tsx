import { useCallback, useEffect, useRef, useState, type FormEvent } from 'react';
import { Button } from 'antd';
import { MessageOutlined, SendOutlined } from '@ant-design/icons';
import { reports } from './api';
import { PhotoPicker, ReportPhotoLinks, useReportPhotos } from './ReportPhotos';
import { errorMessage, Load, SubmittedAt } from './shared';
import type { Comment, Page, TicketDetail } from './types';

function Messages({ data }: { data: Page<Comment> }) {
  const history = useRef<HTMLOListElement>(null);
  useEffect(() => {
    if (history.current) history.current.scrollTop = history.current.scrollHeight;
  }, [data]);
  if (!data.items.length) return <p className="record-no-comments">暂无沟通记录。</p>;
  return (
    <ol ref={history} className="record-history" aria-live="polite" aria-label="沟通记录" tabIndex={0}>
      {data.items.map(comment => (
        <li key={comment.id} className={comment.mine ? 'is-mine' : undefined}>
          <div><strong>{comment.mine ? '我' : comment.authorName}</strong><SubmittedAt value={comment.createdAt} /></div>
          <p>{comment.content}</p>
          <ReportPhotoLinks ticketId={comment.ticketId} fileIds={comment.attachmentIds} label="补充图片附件" />
        </li>
      ))}
    </ol>
  );
}

export function Conversation({ ticket }: { ticket: TicketDetail }) {
  const [text, setText] = useState('');
  const [sending, setSending] = useState(false);
  const photos = useReportPhotos();
  const [error, setError] = useState('');
  const [target, setTarget] = useState<{ page: number; postedId?: string }>({ page: 0 });
  const load = useCallback(async (signal: AbortSignal) => {
    const data = await reports.comments(ticket.id, target.page, signal);
    // Another author may have filled the estimated page before our comment was saved.
    if (target.postedId && data.page + 1 < data.totalPages && !signal.aborted
        && !data.items.some(item => item.id === target.postedId)) {
      return reports.comments(ticket.id, data.totalPages - 1, signal);
    }
    return data;
  }, [ticket.id, target]);

  async function send(event: FormEvent<HTMLFormElement>, data: Page<Comment>) {
    event.preventDefault();
    if (sending || !text.trim()) return;
    const form = event.currentTarget;
    setSending(true);
    setError('');
    try {
      const attachmentIds = await photos.upload();
      if (!attachmentIds || !form.isConnected) return;
      const posted = await reports.comment(ticket.id, text.trim(), attachmentIds.length ? attachmentIds : undefined);
      setText('');
      photos.remove();
      setTarget({ page: Math.floor(data.totalElements / data.size), postedId: posted.id });
    } catch (e) {
      setError(errorMessage(e));
    } finally {
      setSending(false);
    }
  }

  return (
    <section className="report-panel record-conversation" aria-labelledby="conversation-title">
      <h2 id="conversation-title"><MessageOutlined aria-hidden /> 工单沟通</h2>
      <Load key={target.postedId ?? target.page} load={load}>
        {data => (
          <>
            <Messages data={data} />
            {data.totalPages > 1 && (
              <nav className="records-pagination" aria-label="沟通记录分页">
                <Button disabled={sending || data.page === 0} onClick={() => setTarget({ page: data.page - 1 })}>上一页</Button>
                <span>{data.page + 1} / {data.totalPages}</span>
                <Button disabled={sending || data.page + 1 >= data.totalPages} onClick={() => setTarget({ page: data.page + 1 })}>下一页</Button>
              </nav>
            )}
            {!ticket.canComment ? <p>你只能查看这张工单的沟通记录。</p> : (
              <form onSubmit={event => send(event, data)} className="record-reply">
                <label htmlFor="report-comment">补充说明</label>
                <textarea id="report-comment" rows={3} required maxLength={5000} value={text} disabled={sending}
                  placeholder="补充现场情况，或回复维修人员的问题" onChange={e => setText(e.target.value)} />
                <PhotoPicker selection={photos} disabled={sending} />
                {error && <p role="alert">{error}</p>}
                <div>
                  <span>{text.length} / 5000</span>
                  <Button type="primary" htmlType="submit" icon={<SendOutlined aria-hidden />} loading={sending} disabled={!text.trim()}>
                    发送补充
                  </Button>
                </div>
              </form>
            )}
          </>
        )}
      </Load>
    </section>
  );
}
