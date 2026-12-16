import { useCallback, useState, type FormEvent } from 'react';
import { Button } from 'antd';
import type { Me } from '../identity/api';
import type { Priority, TicketDetail } from '../reporting/types';
import { errorMessage, Load, priorityLabels } from '../reporting/shared';
import { maintenance, type State } from './api';

export function WorkflowActions({ ticket, me, active, onSaved }: {
  ticket: TicketDetail; me: Me; active: boolean; onSaved: () => void;
}) {
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const [description, setDescription] = useState('');
  const [attachments, setAttachments] = useState<File[]>([]);
  const [uploadedIds, setUploadedIds] = useState<string[] | null>(null);
  const [fileInputKey, setFileInputKey] = useState(0);
  const [assignmentReason, setAssignmentReason] = useState('');
  const [assignee, setAssignee] = useState('');
  const [candidatePage, setCandidatePage] = useState(0);
  const [decision, setDecision] = useState<'ACCEPT' | 'REJECT'>('ACCEPT');
  const [acceptanceReason, setAcceptanceReason] = useState('');
  const [priority, setPriority] = useState<Priority>(ticket.priority);
  const [priorityReason, setPriorityReason] = useState('');
  const manager = me.roles.includes('AREA_ADMIN') && me.managedAreaIds.includes(ticket.areaId);
  const qualified = me.roles.includes('TECHNICIAN') && me.repairScopes.some(scope =>
    scope.areaId === ticket.areaId && scope.categoryId === ticket.categoryId);
  const selfResult = ticket.pendingRepairResult?.submittedById === me.id;
  const accepting = !selfResult && (ticket.reporterId === me.id || manager) && ticket.status === 'PENDING_ACCEPTANCE';
  const reasonRequired = decision === 'REJECT' || ticket.reporterId !== me.id;
  const candidates = useCallback((signal: AbortSignal) => maintenance.candidates(ticket.areaId, ticket.categoryId, candidatePage, signal),
    [ticket.areaId, ticket.categoryId, candidatePage]);

  function attachmentProblem(files: File[]) {
    if (files.length > 5) return '最多选择 5 张图片。';
    if (files.some(file => file.size > 50 * 1024 * 1024)) return '单张图片不能超过 50 MiB。';
    if (files.reduce((total, file) => total + file.size, 0) > 100 * 1024 * 1024) return '图片合计不能超过 100 MiB。';
    return '';
  }

  async function run(event: FormEvent<HTMLFormElement>, operation: () => Promise<State>) {
    event.preventDefault();
    if (busy) return;
    setBusy(true); setError('');
    try { await operation(); onSaved(); }
    catch (reason) { setError(errorMessage(reason)); }
    finally { setBusy(false); }
  }

  return <section className="report-panel work-actions" aria-label="维修操作">
    <h2>维修操作</h2>
    <p>版本 {ticket.version} · 所有操作由服务器重验权限与当前状态。冲突时不自动重试，失败输入保留。</p>
    {!active && <p role="alert">区域或类别已停用，维修流转暂时冻结；历史记录保留。</p>}
    {error && <p role="alert">{error}</p>}
    <fieldset disabled={busy}>
      <legend className="work-sr">工单操作</legend>
      {active && qualified && ticket.status === 'UNCLAIMED' && <form onSubmit={event => run(event, () => maintenance.claim(ticket.id, ticket.version))}>
        <Button type="primary" htmlType="submit" loading={busy}>领取工单</Button>
      </form>}
      {active && manager && ['UNCLAIMED', 'IN_PROGRESS'].includes(ticket.status) && <form aria-label="指派或转派" onSubmit={event =>
        run(event, () => maintenance.assign(ticket.id, ticket.version, assignee, assignmentReason))}>
        <h3>{ticket.status === 'UNCLAIMED' ? '指派' : '转派'}</h3>
        <Load key={candidatePage} load={candidates}>{data => <>
          <label htmlFor="work-assignee">目标维修人员</label>
          <select id="work-assignee" required value={assignee} onChange={event => setAssignee(event.target.value)}>
            <option value="">请选择合资格人员</option>
            {data.items.filter(person => person.id !== ticket.assigneeId).map(person => <option key={person.id} value={person.id}>{person.displayName}</option>)}
          </select>
          {!data.items.filter(person => person.id !== ticket.assigneeId).length && <p>本页没有可选人员。</p>}
          {data.totalPages > 1 && <nav aria-label="候选人员分页">
            <Button disabled={!candidatePage} onClick={() => { setAssignee(''); setCandidatePage(n => n - 1); }}>上一页人员</Button>
            <span>{candidatePage + 1} / {data.totalPages}</span>
            <Button disabled={candidatePage + 1 >= data.totalPages} onClick={() => { setAssignee(''); setCandidatePage(n => n + 1); }}>下一页人员</Button>
          </nav>}
        </>}</Load>
        <label htmlFor="work-assignment-reason">指派/转派原因（必填）</label>
        <textarea id="work-assignment-reason" required maxLength={1000} value={assignmentReason} onChange={event => setAssignmentReason(event.target.value)} />
        <p>候选资格不保证剩余名额，提交时统一检查在办上限。</p>
        <Button htmlType="submit" loading={busy} disabled={!assignee || !assignmentReason.trim()}>确认{ticket.status === 'UNCLAIMED' ? '指派' : '转派'}</Button>
      </form>}
      {active && qualified && ticket.assigneeId === me.id && ticket.status === 'IN_PROGRESS' && <form onSubmit={event => {
        event.preventDefault();
        const problem = attachmentProblem(attachments);
        if (problem) { setError(problem); return; }
        run(event, async () => {
          let ids = uploadedIds;
          if (attachments.length && !ids) {
            ids = (await maintenance.upload(attachments)).map(file => file.id);
            setUploadedIds(ids);
          }
          return ids?.length
            ? maintenance.repair(ticket.id, ticket.version, description, ids)
            : maintenance.repair(ticket.id, ticket.version, description);
        });
      }}>
        <label htmlFor="work-repair">维修说明</label>
        <textarea id="work-repair" required rows={4} maxLength={5000} value={description} onChange={event => setDescription(event.target.value)} />
        <label htmlFor="work-repair-files">维修图片（可选，最多 5 张）</label>
        <input key={fileInputKey} id="work-repair-files" type="file" accept="image/jpeg,image/png,image/webp" multiple
          onChange={event => { setAttachments(Array.from(event.target.files ?? [])); setUploadedIds(null); }} />
        <p>每张不超过 50 MiB，合计不超过 100 MiB。图片可选；上传失败时文字会保留，可清除图片后仅提交文字。</p>
        {attachments.length > 0 && <div>
          <p>已选择：{attachments.map(file => file.name).join('、')}</p>
          <Button onClick={() => { setAttachments([]); setUploadedIds(null); setFileInputKey(key => key + 1); }}>清除图片</Button>
        </div>}
        <p>提交后生成独立结果，等待报修人或本区域管理员验收。</p>
        <Button type="primary" htmlType="submit" loading={busy} disabled={!description.trim()}>提交维修结果</Button>
      </form>}
      {selfResult && <p>不能验收或退回自己提交的维修结果，请由其他有权限的人员处理。</p>}
      {active && accepting && <form aria-label="验收维修结果" onSubmit={event => run(event, () =>
        maintenance.accept(ticket.id, ticket.version, ticket.pendingRepairResultId!, decision, acceptanceReason))}>
        <label htmlFor="work-decision">验收决定</label>
        <select id="work-decision" value={decision} onChange={event => setDecision(event.target.value as 'ACCEPT' | 'REJECT')}>
          <option value="ACCEPT">验收通过</option><option value="REJECT">退回维修</option>
        </select>
        <label htmlFor="work-acceptance-reason">验收依据 / 退回原因{reasonRequired ? '（必填）' : '（可选）'}</label>
        <textarea id="work-acceptance-reason" maxLength={1000} required={reasonRequired} value={acceptanceReason} onChange={event => setAcceptanceReason(event.target.value)} />
        <Button type="primary" htmlType="submit" loading={busy} disabled={reasonRequired && !acceptanceReason.trim()}>{decision === 'ACCEPT' ? '确认验收通过' : '确认退回维修'}</Button>
      </form>}
      {manager && ticket.status !== 'CLOSED' && <form onSubmit={event =>
        run(event, () => maintenance.priority(ticket.id, ticket.version, priority, priorityReason))}>
        <label htmlFor="work-priority">调整优先级</label>
        <select id="work-priority" value={priority} onChange={event => setPriority(event.target.value as Priority)}>
          {Object.entries(priorityLabels).map(([value, label]) => <option key={value} value={value}>{label}</option>)}
        </select>
        <label htmlFor="work-priority-reason">优先级调整原因（可选）</label>
        <textarea id="work-priority-reason" maxLength={1000} value={priorityReason} onChange={event => setPriorityReason(event.target.value)} />
        <Button htmlType="submit" loading={busy}>保存优先级</Button>
      </form>}
      {ticket.status === 'CLOSED' && <p>工单已关闭，可查看完整维修及操作历史。</p>}
    </fieldset>
  </section>;
}
