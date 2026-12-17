import { useEffect, useRef, useState, type FormEvent } from 'react';
import { CheckCircleFilled, DownOutlined, EnvironmentOutlined, InfoCircleOutlined,
  SendOutlined } from '@ant-design/icons';
import sparkles from './assets/icons/sparkles.svg';
import { Button } from 'antd';
import { useNavigate } from 'react-router-dom';
import { reports } from './api';
import { PhotoPicker, useReportPhotos } from './ReportPhotos';
import { ReportMap } from './ReportMap';
import { CategoryIcon, errorMessage, FollowButton, priorityLabels, Status, SubmittedAt } from './shared';
import type { Options, ReportInput, Suggestion } from './types';

const emptyForm: Omit<ReportInput, 'originalDescription' | 'attachmentIds'> = { areaId: '', categoryId: '', description: '', locationText: '', title: '', priority: 'NORMAL' };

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
  const [advice, setAdvice] = useState<Suggestion | 'pending' | 'offline' | 'applied'>();
  const [assistantOpen, setAssistantOpen] = useState(false);
  const [assistantInput, setAssistantInput] = useState({ areaId: '', originalDescription: '', locationText: '' });
  const [assistantError, setAssistantError] = useState('');
  const locationField = useRef<HTMLInputElement>(null);
  const request = useRef<AbortController | null>(null);
  useEffect(() => () => request.current?.abort(), []);

  function dismiss() {
    request.current?.abort();
    setAdvice(undefined);
  }

  function edit(fields: Partial<typeof emptyForm>) {
    dismiss();
    setError('');
    setForm(previous => ({ ...previous, ...fields }));
  }

  async function assist() {
    if (!assistantInput.areaId || !assistantInput.originalDescription.trim()) {
      setAssistantError('请选择区域并描述遇到的问题。');
      return;
    }
    setAssistantError('');
    request.current?.abort();
    const controller = new AbortController();
    request.current = controller;
    setAdvice('pending');
    const { areaId, originalDescription, locationText } = assistantInput;
    try {
      const result = await reports.assist({ areaId, originalDescription, locationText }, controller.signal);
      if (!controller.signal.aborted) setAdvice(result.available && Array.isArray(result.matches) ? result : 'offline');
    } catch {
      if (!controller.signal.aborted) setAdvice('offline');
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
  const draft = result?.draft;
  const category = options.categories.find(item => item.id === draft?.categoryId);
  function applyDraft() {
    if (!draft) return;
    edit({
      areaId: assistantInput.areaId,
      description: draft.description?.trim() || assistantInput.originalDescription,
      title: draft.title?.trim() || form.title,
      categoryId: category?.id ?? form.categoryId,
      locationText: draft.locationText?.trim() || form.locationText,
    });
    setAdoptedOriginal(assistantInput.originalDescription);
    setAdvice('applied');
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
              <select id="assistant-area" disabled={submitting} value={assistantInput.areaId} onChange={e => {
                dismiss(); setAssistantInput(input => ({ ...input, areaId: e.target.value }));
              }}>
                <option value="">请选择区域</option>
                {options.areas.map(area => <option key={area.id} value={area.id}>{area.name}</option>)}
              </select>
              <label className="input-label" htmlFor="assistant-description">告诉 AI 你遇到的问题</label>
              <textarea id="assistant-description" rows={5} maxLength={5000} disabled={submitting}
                placeholder="例如：图书馆二楼靠窗的两盏灯一直闪烁"
                value={assistantInput.originalDescription} onChange={e => {
                  dismiss(); setAssistantInput(input => ({ ...input, originalDescription: e.target.value }));
                }} />
              {assistantError && <p role="alert">{assistantError}</p>}
            </>}
            <div role="status" className="assistant-feedback">
              {advice === 'applied' && <p>草稿已填入，请核对后提交。</p>}
              {advice === 'pending' && <p>正在检查，你可以直接提交报修。</p>}
              {advice === 'offline' && <p>AI 暂不可用，已保留输入，可继续手动提交。</p>}
            </div>
            {result ? (
              <>
                {draft && (draft.title?.trim() || draft.description?.trim() || category || draft.locationText?.trim()) && (
                  <section className="assistant-draft">
                    <h3>建议草稿</h3>
                    <dl>
                      {draft.title?.trim() && <><dt>标题</dt><dd>{draft.title}</dd></>}
                      {draft.description?.trim() && <><dt>描述</dt><dd>{draft.description}</dd></>}
                      {category && <><dt>类别</dt><dd>{category.name}</dd></>}
                      {draft.locationText?.trim() && <><dt>位置</dt><dd>{draft.locationText}</dd></>}
                    </dl>
                    <Button type="primary" block onClick={applyDraft}>采用草稿</Button>
                  </section>
                )}
                {result.locationHint && <p className="location-warning"><InfoCircleOutlined aria-hidden="true" />{result.locationHint}</p>}
                {result.matchingAvailable === false ? (
                  <p role="status">{draft ? '暂时查询不到相似报修，仍可采用草稿或手动提交。' : '暂时查询不到相似报修，仍可手动提交。'}</p>
                ) : result.matches.length > 0 ? (
                  <section>
                    <h3>可能是同一处故障</h3>
                    <p>可以关注已有进度，也可以继续提交。</p>
                    {result.matches.map(match => <Match key={match.ticket.id} match={match} />)}
                  </section>
                ) : <p>没有找到相似工单。</p>}
                <Button type="link" block onClick={dismiss}>忽略建议</Button>
              </>
            ) : assistantOpen && (
              <Button className="assist-trigger" block onClick={assist} disabled={submitting} loading={advice === 'pending'}>
                {advice === 'offline' ? '再试一次' : '整理并查找相似报修'}
              </Button>
            )}
            {assistantOpen && <Button block onClick={() => { dismiss(); setAssistantOpen(false); }}>关闭助手</Button>}
          </div>
        </aside>
      </div>
    </form>
  );
}
