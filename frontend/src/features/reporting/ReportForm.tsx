import { useEffect, useRef, useState, type FormEvent } from 'react';
import { CheckCircleFilled, DownOutlined, EnvironmentOutlined, InfoCircleOutlined,
  SendOutlined } from '@ant-design/icons';
import sparkles from './assets/icons/sparkles.svg';
import { Button } from 'antd';
import { Link, useNavigate } from 'react-router-dom';
import { reports } from './api';
import { PhotoPicker, useReportPhotos } from './ReportPhotos';
import { ReportMap } from './ReportMap';
import { CategoryIcon, errorMessage, FollowButton, priorityLabels, Status, SubmittedAt } from './shared';
import type { Options, ReportInput, Suggestion } from './types';

const emptyForm: Omit<ReportInput, 'originalDescription' | 'attachmentIds'> = { areaId: '', categoryId: '', description: '', locationText: '', title: '', priority: 'NORMAL' };

type Advice = 'pending' | 'slow' | 'timeout' | 'offline' | 'relocated' | (Suggestion & { applied?: boolean });
const slowAfterMs = 8_000;
// Leave room for CSRF and transport even at the server's maximum 60-second model timeout.
const stopWaitingAfterMs = 65_000;

function hasText(value: unknown): value is string {
  return typeof value === 'string' && value.trim().length > 0;
}

// Reject the entire list on an invalid follow target. A usable draft is independent of this check.
function checkedMatches(result: Suggestion | null, areaId: string) {
  if (result?.matchingAvailable !== true || !Array.isArray(result.matches) || result.matches.length > 20) return null;
  const ids = new Set<string>();
  for (const match of result.matches) {
    const ticket = match?.ticket;
    if (!ticket || !hasText(ticket.id) || ticket.id !== ticket.id.trim() || ids.has(ticket.id)
        || ticket.areaId !== areaId || !['UNCLAIMED', 'IN_PROGRESS', 'PENDING_ACCEPTANCE'].includes(ticket.status)
        || !hasText(ticket.areaName) || !hasText(ticket.categoryName) || !hasText(match.reason)
        || !hasText(ticket.createdAt) || Number.isNaN(Date.parse(ticket.createdAt))
        || !hasText(ticket.updatedAt) || Number.isNaN(Date.parse(ticket.updatedAt))
        || !hasText(ticket.categoryId) || !['LOW', 'NORMAL', 'HIGH'].includes(ticket.priority)
        || typeof ticket.following !== 'boolean'
        || !hasText(ticket.title) || !hasText(ticket.description) || !hasText(ticket.locationText)) return null;
    ids.add(ticket.id);
  }
  return result.matches;
}

function checkedDraft(draft: Suggestion['draft'] | undefined) {
  if (!draft || !hasText(draft.title) || draft.title.length > 100 || draft.title.includes('[已隐去]')
      || !hasText(draft.description) || draft.description.length > 5000 || draft.description.includes('[已隐去]')
      || typeof draft.locationText !== 'string' || draft.locationText.length > 300
      || (draft.categoryId != null && !hasText(draft.categoryId))) return null;
  return draft;
}

function Match({ match }: { match: Suggestion['matches'][number] }) {
  const { ticket, reason } = match;
  return (
    <div className="report-match">
      <div className="match-line">
        <strong>{ticket.areaName} · {ticket.categoryName}</strong>
        <Status value={ticket.status} />
      </div>
      <SubmittedAt value={ticket.createdAt} />
      <h4>{ticket.title}</h4><p>{ticket.locationText}</p><p>{ticket.description}</p>
      <p>{reason}</p>
      <FollowButton ticket={ticket} match />
    </div>
  );
}

export default function ReportForm({ options }: { options: Options }) {
  const navigate = useNavigate();
  const [form, setForm] = useState(emptyForm);
  const [adoptedOriginal, setAdoptedOriginal] = useState<string>();
  const [submitting, setSubmitting] = useState(false);
  const photos = useReportPhotos();
  const [error, setError] = useState('');
  const [advice, setAdvice] = useState<Advice>();
  const [assistantOpen, setAssistantOpen] = useState(false);
  const [assistantInput, setAssistantInput] = useState({ areaId: '', originalDescription: '' });
  const [assistantError, setAssistantError] = useState('');
  const areaField = useRef<HTMLSelectElement>(null);
  const descriptionField = useRef<HTMLTextAreaElement>(null);
  // An independent request never borrows the manual form's location before a draft is adopted.
  const comparisonLocation = adoptedOriginal === assistantInput.originalDescription && form.areaId === assistantInput.areaId
    ? form.locationText : '';
  const locationField = useRef<HTMLInputElement>(null);
  const request = useRef<AbortController | null>(null);
  useEffect(() => () => request.current?.abort(), []);

  function dismiss() {
    request.current?.abort();
    setAdvice(undefined);
    setAssistantError('');
  }

  function edit(fields: Partial<typeof emptyForm>) {
    const changed = 'areaId' in fields || 'description' in fields || 'locationText' in fields;
    if (changed || typeof advice !== 'object' || !advice.applied) dismiss();
    setError('');
    setForm(previous => ({ ...previous, ...fields }));
  }

  async function assist() {
    if (submitting || request.current) return;
    if (!assistantInput.areaId || !assistantInput.originalDescription.trim()) {
      setAssistantError(assistantInput.areaId ? '请描述遇到的问题，不能只输入空格。' : '请选择故障所在区域。');
      (assistantInput.areaId ? descriptionField : areaField).current?.focus();
      return;
    }
    setAssistantError('');
    const controller = new AbortController();
    request.current = controller;
    setAdvice('pending');
    const slow = window.setTimeout(() => setAdvice('slow'), slowAfterMs);
    const limit = window.setTimeout(() => {
      controller.abort();
      setAdvice('timeout');
    }, stopWaitingAfterMs);
    function finish() {
      window.clearTimeout(slow);
      window.clearTimeout(limit);
      if (request.current === controller) request.current = null;
    }
    // Release the active check on abort even if the transport never settles.
    controller.signal.addEventListener('abort', finish, { once: true });
    try {
      const result = await reports.assist({ ...assistantInput, locationText: comparisonLocation }, controller.signal);
      if (!controller.signal.aborted) setAdvice(result.available === true ? result : 'offline');
    } catch {
      if (!controller.signal.aborted) setAdvice('offline');
    } finally {
      finish();
    }
  }

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (submitting) return;
    if (!form.title.trim() || !form.description.trim() || !form.locationText.trim()) {
      setError('标题、故障描述和具体位置都需要填写。');
      return;
    }
    const submittedForm = event.currentTarget;
    dismiss();
    setSubmitting(true);
    setError('');
    try {
      const attachmentIds = await photos.upload();
      if (!submittedForm.isConnected) return;
      if (!attachmentIds) {
        setSubmitting(false);
        return;
      }
      const ticket = await reports.create({ ...form, originalDescription: adoptedOriginal ?? form.description, ...(attachmentIds.length ? { attachmentIds } : {}) });
      // A newer page or form owns navigation once this one has been unmounted.
      if (!submittedForm.isConnected) return;
      navigate(`/reports/mine/${ticket.id}`, { state: { submitted: true } });
    } catch (e) {
      if (!submittedForm.isConnected) return;
      setError(errorMessage(e));
      setSubmitting(false);
    }
  }

  if (!options.areas.length || !options.categories.length) {
    return <p className="report-panel report-state" role="status">暂未配置可用的{!options.areas.length ? '服务区域' : '维修类别'}，请联系学校管理员。</p>;
  }

  const result = typeof advice === 'object' ? advice : null;
  const matches = checkedMatches(result, assistantInput.areaId);
  const draft = checkedDraft(result?.draft);
  const category = options.categories.find(item => item.id === draft?.categoryId);
  function applyDraft() {
    if (!result || !draft) return;
    const locationText = draft.locationText.trim() || form.locationText;
    edit({
      areaId: assistantInput.areaId,
      description: draft.description.trim(),
      title: draft.title.trim(),
      categoryId: category?.id ?? form.categoryId,
      locationText,
    });
    setAdoptedOriginal(assistantInput.originalDescription);
    setAdvice(locationText === comparisonLocation ? { ...result, draft: null, applied: true } : 'relocated');
    locationField.current?.focus();
  }

  const completed = [form.areaId, form.locationText, form.categoryId, form.title, form.description]
    .filter(value => value.trim()).length;

  return (
    <form className="report-workspace" onSubmit={submit}>
      <div className="report-panel report-editor">
        <ReportMap areas={options.areas} selected={form.areaId} disabled={submitting} onSelect={id => edit({ areaId: id })} />
        <div className="report-location">
          <label>
            <span className="input-label required">所在区域</span>
            <span className="report-select with-pin">
              <EnvironmentOutlined aria-hidden="true" />
              <select required disabled={submitting} value={form.areaId} onChange={e => edit({ areaId: e.target.value })}>
                <option value="">请选择区域</option>
                {options.areas.map(item => <option key={item.id} value={item.id}>{item.name}</option>)}
              </select>
              <DownOutlined aria-hidden="true" />
            </span>
          </label>
          <label>
            <span className="input-label required">具体位置</span>
            <input ref={locationField} disabled={submitting} required maxLength={300} value={form.locationText}
              placeholder="如 3 楼 305 教室门口左侧" onChange={e => edit({ locationText: e.target.value })} />
          </label>
        </div>

        {options.categories.length <= 6 ? (
          <fieldset className="category-field" disabled={submitting}>
            <legend className="input-label required">维修类别</legend>
            <div className="category-choices">
              {options.categories.map(item => (
                <label className="category-choice" key={item.id}>
                  <input type="radio" name="category" value={item.id} required checked={form.categoryId === item.id}
                    onChange={() => edit({ categoryId: item.id })} />
                  <CategoryIcon name={item.name} />
                  <span>{item.name}</span>
                  {form.categoryId === item.id && <CheckCircleFilled className="selected-check" aria-hidden="true" />}
                </label>
              ))}
            </div>
          </fieldset>
        ) : (
          <label>
            <span className="input-label required">维修类别</span>
            <span className="report-select">
              <select required disabled={submitting} value={form.categoryId} onChange={e => edit({ categoryId: e.target.value })}>
                <option value="">请选择类别</option>
                {options.categories.map(item => <option key={item.id} value={item.id}>{item.name}</option>)}
              </select>
              <DownOutlined aria-hidden="true" />
            </span>
          </label>
        )}

        <div>
          <label className="input-label required" htmlFor="report-description">故障描述</label>
          <div className="report-description">
            <textarea id="report-description" disabled={submitting} required
              maxLength={5000} rows={3} value={form.description}
              placeholder="请描述故障现象。比如，靠窗的两盏灯从昨天开始一直闪烁。"
              onChange={e => edit({ description: e.target.value })} />
            <span aria-hidden="true">{form.description.length} / 5000</span>
          </div>
        </div>

        <label className="report-title-field">
          <span className="input-label required">工单标题</span>
          <input required maxLength={100} disabled={submitting} value={form.title} placeholder="用一句话概括故障，或使用 AI 生成"
            onChange={e => edit({ title: e.target.value })} />
        </label>

        <label className="report-priority-field">
          <span className="input-label">优先级</span>
          <span className="report-select"><select aria-label="优先级" disabled={submitting} value={form.priority}
            onChange={e => edit({ priority: e.target.value as ReportInput['priority'] })}>
            {Object.entries(priorityLabels).map(([value, label]) => <option key={value} value={value}>{label}</option>)}
          </select><DownOutlined aria-hidden="true" /></span>
        </label>

        <PhotoPicker selection={photos} disabled={submitting} />

        <div className="form-end">
          {error && <p className="form-error" role="alert">{error}</p>}
          <div className="report-submit">
            <div className="report-progress">
              <div aria-hidden="true">{[1, 2, 3, 4, 5].map(step => <span key={step} data-filled={step <= completed} />)}</div>
              <span>必填项 {completed} / 5</span>
            </div>
            <Button type="primary" htmlType="submit" loading={submitting} size="large" icon={<SendOutlined aria-hidden="true" />}>
              提交报修
            </Button>
          </div>
        </div>
      </div>

      <div className="report-side">
        <aside className="report-assistant" aria-labelledby="ai-heading">
          <div className="assistant-body">
            <h2 id="ai-heading"><img alt="" src={sparkles} width="21" height="21" />AI 帮我整理</h2>
            {!assistantOpen ? <Button block onClick={() => {
              setAssistantOpen(true);
              setAssistantInput(input => ({ ...input, areaId: input.areaId || form.areaId }));
            }}>开始描述</Button> : <>
              <label className="input-label" htmlFor="assistant-area">故障所在区域</label>
              <select ref={areaField} id="assistant-area" disabled={submitting} value={assistantInput.areaId} onChange={e => {
                dismiss(); setAssistantInput(input => ({ ...input, areaId: e.target.value }));
              }}>
                <option value="">请选择区域</option>
                {options.areas.map(area => <option key={area.id} value={area.id}>{area.name}</option>)}
              </select>
              <label className="input-label" htmlFor="assistant-description">告诉 AI 你遇到的问题</label>
              <textarea ref={descriptionField} id="assistant-description" rows={5} maxLength={5000} disabled={submitting}
                placeholder="例如：图书馆二楼靠窗的两盏灯一直闪烁"
                value={assistantInput.originalDescription} onChange={e => {
                  dismiss(); setAssistantInput(input => ({ ...input, originalDescription: e.target.value }));
                }} />
              {comparisonLocation.trim() && <small>查重位置为{comparisonLocation}。</small>}
              {assistantError && <p role="alert">{assistantError}</p>}
            </>}
            <div role="status" className="assistant-feedback">
              {result?.applied && <p>草稿已填入，请核对后提交。</p>}
              {advice === 'relocated' && <p>草稿已填入，具体位置已更新。你可以重新查重或直接提交。</p>}
              {advice === 'slow' && <p>AI 响应较慢，你可以直接提交报修。</p>}
              {advice === 'timeout' && <p>等待超时，已保留输入，可继续手动提交。</p>}
              {advice === 'pending' && <p>正在检查，你可以直接提交报修。</p>}
              {advice === 'offline' && <p>AI 暂不可用，已保留输入，可继续手动提交。</p>}
            </div>
            {result ? (
              <>
                {draft && (
                  <section className="assistant-draft">
                    <h3>建议草稿</h3>
                    <dl>
                      <dt>标题</dt><dd>{draft.title}</dd>
                      <dt>描述</dt><dd>{draft.description}</dd>
                      {category && <><dt>类别</dt><dd>{category.name}</dd></>}
                      {draft.locationText.trim() && <><dt>位置</dt><dd>{draft.locationText}</dd></>}
                    </dl>
                    <Button type="primary" block onClick={applyDraft}>采用草稿</Button>
                  </section>
                )}
                {hasText(result.locationHint) && <p className="location-warning"><InfoCircleOutlined aria-hidden="true" />{result.locationHint}</p>}
                {matches === null ? (
                  <p role="status">{draft ? '暂时查询不到相似报修，仍可采用草稿或手动提交。' : '暂时查询不到相似报修，仍可手动提交。'}</p>
                ) : matches.length > 0 ? (
                  <section>
                    <h3>可能是同一处故障</h3>
                    <p>可以关注已有进度，也可以继续提交。</p>
                    {matches.map(match => <Match key={match.ticket.id} match={match} />)}
                  </section>
                ) : <p>AI 暂未推荐相似工单。</p>}
                <Button type="link" block onClick={dismiss}>忽略建议</Button>
              </>
            ) : advice === 'slow' ? (
              <Button className="assist-trigger" block htmlType="button" onClick={dismiss}>停止等待</Button>
            ) : assistantOpen && (
              <Button className="assist-trigger" block onClick={assist} disabled={submitting} loading={advice === 'pending'}>
                {advice === 'offline' || advice === 'timeout' ? '再试一次' : '整理并查找相似报修'}
              </Button>
            )}
            {assistantInput.areaId && ((result && !matches?.length) || advice === 'offline' || advice === 'timeout') && (
              <Link target="_blank" rel="noopener noreferrer"
                to={`/reports/summaries?areaId=${encodeURIComponent(assistantInput.areaId)}&status=UNCLAIMED,IN_PROGRESS,PENDING_ACCEPTANCE`}>
                查看本区域未关闭工单（新窗口）
              </Link>
            )}
            {assistantOpen && <Button block onClick={() => { dismiss(); setAssistantOpen(false); }}>关闭助手</Button>}
          </div>
        </aside>
      </div>
    </form>
  );
}
