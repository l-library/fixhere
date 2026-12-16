import { useEffect, useRef, useState, type FormEvent } from 'react';
import { CheckCircleFilled, CheckCircleOutlined, DownOutlined, EnvironmentOutlined, InfoCircleOutlined,
  SafetyOutlined, SendOutlined, WarningOutlined } from '@ant-design/icons';
import assistant from './assets/campus-assistant.webp';
import sparkles from './assets/icons/sparkles.svg';
import { Button } from 'antd';
import { useNavigate } from 'react-router-dom';
import { reports } from './api';
import { PhotoPicker, useReportPhotos } from './ReportPhotos';
import { CategoryIcon, errorMessage, FollowButton, Status, SubmittedAt } from './shared';
import type { Options, ReportInput, Suggestion } from './types';

const emptyForm: Omit<ReportInput, 'description' | 'attachmentIds'> = { areaId: '', categoryId: '', originalDescription: '', locationText: '', title: '' };

function Match({ match }: { match: Suggestion['matches'][number] }) {
  const { ticket, reason } = match;
  return (
    <div className="report-match">
      <div className="match-line">
        <strong>{ticket.areaName} · {ticket.categoryName}</strong>
        <Status value={ticket.status} />
      </div>
      <SubmittedAt value={ticket.createdAt} />
      {ticket.safeSummary?.trim() && <p>{ticket.safeSummary}</p>}
      <p>{reason}</p>
      <FollowButton ticket={ticket} match />
    </div>
  );
}

export default function ReportForm({ options }: { options: Options }) {
  const navigate = useNavigate();
  const [form, setForm] = useState(emptyForm);
  const [editedDescription, setEditedDescription] = useState<string | null>(null);
  const description = editedDescription ?? form.originalDescription;
  const [submitting, setSubmitting] = useState(false);
  const photos = useReportPhotos();
  const [error, setError] = useState('');
  const [advice, setAdvice] = useState<Suggestion | 'pending' | 'offline' | 'applied'>();
  const areaField = useRef<HTMLSelectElement>(null);
  const descriptionField = useRef<HTMLTextAreaElement>(null);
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
    if (!form.areaId || !form.originalDescription.trim()) {
      const first = !form.areaId ? areaField.current : descriptionField.current;
      first?.focus();
      first?.reportValidity();
      return;
    }
    request.current?.abort();
    const controller = new AbortController();
    request.current = controller;
    setAdvice('pending');
    const { areaId, originalDescription, locationText } = form;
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
    if (!form.title.trim() || !description.trim() || !form.originalDescription.trim() || !form.locationText.trim()) {
      setError('标题、描述和具体位置均不能为空或只包含空格。');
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
      const ticket = await reports.create({ ...form, description, ...(attachmentIds.length ? { attachmentIds } : {}) });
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
      title: draft.title?.trim() || form.title,
      categoryId: category?.id ?? form.categoryId,
      locationText: draft.locationText?.trim() || form.locationText,
    });
    setAdvice('applied');
    locationField.current?.focus();
  }

  const completed = [form.areaId, form.locationText, form.categoryId, form.title, description.trim() && form.originalDescription]
    .filter(value => value.trim()).length;

  return (
    <form className="report-workspace" onSubmit={submit}>
      <div className="report-panel report-editor">
        <div className="report-location">
          <label>
            <span className="input-label required">所在区域</span>
            <span className="report-select with-pin">
              <EnvironmentOutlined aria-hidden="true" />
              <select required ref={areaField} disabled={submitting} value={form.areaId} onChange={e => edit({ areaId: e.target.value })}>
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
          <div className="description-heading">
            <label className="input-label required" htmlFor="report-description">故障描述</label>
            <button type="button" disabled={submitting} aria-expanded={editedDescription !== null}
              onClick={() => {
                edit({});
                setEditedDescription(editedDescription === null ? form.originalDescription : null);
              }}>
              {editedDescription === null ? '单独编辑正式描述' : '恢复使用原文'}
            </button>
          </div>
          <div className="report-description">
            <textarea id="report-description" ref={descriptionField} disabled={submitting} required
              maxLength={5000} rows={3} value={form.originalDescription}
              placeholder="请描述故障现象。比如，靠窗的两盏灯从昨天开始一直闪烁。"
              onChange={e => edit({ originalDescription: e.target.value })} />
            <span aria-hidden="true">{form.originalDescription.length} / 5000</span>
          </div>
        </div>

        {editedDescription !== null && (
          <div>
            <label className="input-label required" htmlFor="final-description">正式描述</label>
            <div className="report-description">
              <textarea id="final-description" required rows={3} maxLength={5000} disabled={submitting}
                value={editedDescription} onChange={e => {
                  edit({});
                  setEditedDescription(e.target.value);
                }} />
              <span aria-hidden="true">{editedDescription.length} / 5000</span>
            </div>
          </div>
        )}

        <label className="report-title-field">
          <span className="input-label required">工单标题</span>
          <input required maxLength={100} disabled={submitting} value={form.title} placeholder="用一句话概括故障，或使用 AI 生成"
            onChange={e => edit({ title: e.target.value })} />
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
          {!result && <img className="assistant-image" src={assistant} alt="" width="1881" height="836" />}
          <div className="assistant-body">
            <h2 id="ai-heading"><img alt="" src={sparkles} width="21" height="21" />AI 报修助手</h2>
            {!result && <p>选择区域并填写故障描述，即可生成草稿、核对地点并查找相似工单。</p>}
            <div role="status" className="assistant-feedback">
              {advice === 'applied' && <p>草稿已填入，请核对后提交。</p>}
              {advice === 'pending' && <p>正在检查，你可以直接提交报修。</p>}
              {advice === 'offline' && <p>AI 暂不可用，已保留输入，可继续手动提交。</p>}
            </div>
            {result ? (
              <>
                {draft && (draft.title?.trim() || category || draft.locationText?.trim()) && (
                  <section className="assistant-draft">
                    <h3>建议草稿</h3>
                    <dl>
                      {draft.title?.trim() && <><dt>标题</dt><dd>{draft.title}</dd></>}
                      {category && <><dt>类别</dt><dd>{category.name}</dd></>}
                      {draft.locationText?.trim() && <><dt>位置</dt><dd>{draft.locationText}</dd></>}
                    </dl>
                    <Button type="primary" block onClick={applyDraft}>采用草稿</Button>
                  </section>
                )}
                {result.locationHint && <p className="location-warning"><InfoCircleOutlined aria-hidden="true" />{result.locationHint}</p>}
                {result.matchingAvailable === false ? (
                  <p role="status">{draft ? '查重暂不可用，仍可采用草稿或手动提交。' : '查重暂不可用，仍可手动提交。'}</p>
                ) : result.matches.length > 0 ? (
                  <section>
                    <h3>可能是同一处故障</h3>
                    <p>可以关注已有进度，也可以继续提交。</p>
                    {result.matches.map(match => <Match key={match.ticket.id} match={match} />)}
                  </section>
                ) : <p>暂无可显示的相似工单。</p>}
                {result.matchingAvailable !== false && <small>仅比对同区域内最多 20 张未关闭工单。</small>}
                <Button type="link" block onClick={dismiss}>忽略建议</Button>
              </>
            ) : (
              <>
                <Button className="assist-trigger" block onClick={assist} disabled={submitting} loading={advice === 'pending'}>
                  {advice === 'offline' ? '重新检查' : '生成草稿并查重'}
                </Button>
                <small className="ai-privacy"><SafetyOutlined aria-hidden="true" />点击后会向外部 AI 发送脱敏内容，请勿填写个人信息。</small>
              </>
            )}
          </div>
        </aside>

        <aside className="report-panel report-tips" aria-labelledby="report-tips-title">
          <h2 id="report-tips-title"><InfoCircleOutlined aria-hidden="true" />报修须知</h2>
          <ul>
            <li><CheckCircleOutlined aria-hidden="true" />仅受理校园公共区域的非紧急设施故障。</li>
            <li><CheckCircleOutlined aria-hidden="true" />在“我的工单”查看进度或补充说明。</li>
            <li><WarningOutlined aria-hidden="true" />遇到危险，请立即联系学校应急渠道。</li>
          </ul>
        </aside>
      </div>
    </form>
  );
}
