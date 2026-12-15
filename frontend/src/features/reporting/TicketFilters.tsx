import { useState, type FormEvent } from 'react';
import { Button } from 'antd';
import { FilterOutlined, SortAscendingOutlined } from '@ant-design/icons';
import { useSearchParams } from 'react-router-dom';
import { reports } from './api';
import { Load, priorityLabels, statusLabels } from './shared';
import type { Options } from './types';

const sorts = [
  ['priority,desc', '优先级从高到低'], ['priority,asc', '优先级从低到高'],
  ['createdAt,desc', '最新提交'], ['createdAt,asc', '最早提交'],
  ['updatedAt,desc', '最近更新'], ['updatedAt,asc', '最早更新'],
];

const groups = (options: Options) => [
  { field: 'status', name: '状态', items: Object.entries(statusLabels) },
  { field: 'priority', name: '优先级', items: Object.entries(priorityLabels) },
  { field: 'areaId', name: '区域', items: options.areas.map(item => [item.id, item.name]) },
  { field: 'categoryId', name: '类别', items: options.categories.map(item => [item.id, item.name]) },
];

function localTime(value: string | null) {
  if (!value) return '';
  const date = new Date(value);
  if (!Number.isFinite(date.getTime())) return '';
  return new Date(date.getTime() - date.getTimezoneOffset() * 60000).toISOString().slice(0, 16);
}

export function TicketFilters() {
  const [params, setParams] = useSearchParams();
  const [open, setOpen] = useState(false);
  const [error, setError] = useState('');
  const active = ['priority', 'status', 'areaId', 'categoryId', 'createdFrom', 'createdTo'].some(key => params.has(key));

  function apply(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const values = new FormData(event.currentTarget);
    const next = new URLSearchParams();
    for (const key of ['priority', 'status', 'areaId', 'categoryId']) {
      const list = values.getAll(key);
      if (list.length) next.set(key, list.join(','));
    }
    for (const key of ['createdFrom', 'createdTo']) {
      const value = values.get(key);
      if (value) next.set(key, new Date(String(value)).toISOString());
    }
    if (next.has('createdFrom') && next.has('createdTo') && next.get('createdFrom')! >= next.get('createdTo')!) {
      setError('结束时间必须晚于开始时间。');
      return;
    }
    if (params.has('sort')) next.append('sort', params.get('sort')!);
    const second = String(values.get('second') || '');
    if (second) next.append('sort', second);
    setParams(next);
    setError('');
    setOpen(false);
  }

  return (
    <div className="record-filters">
      <div className="filter-toolbar">
        <Button icon={<FilterOutlined aria-hidden />} aria-expanded={open}
          onClick={() => { setOpen(!open); setError(''); }}>{active ? '已筛选' : '筛选'}</Button>
        {active && <Button type="link" onClick={() => { setParams({}); setOpen(false); }}>清空筛选</Button>}
        <label>
          <SortAscendingOutlined aria-hidden />
          <select aria-label="工单排序" value={params.get('sort') || ''} onChange={event => {
            const next = new URLSearchParams(params);
            next.delete('page');
            next.delete('sort');
            if (event.target.value) next.set('sort', event.target.value);
            setParams(next);
          }}>
            <option value="">默认排序</option>
            {sorts.map(([value, label]) => <option key={value} value={value}>{label}</option>)}
          </select>
        </label>
      </div>
      {open && <Load load={reports.options}>{options => (
        <form onSubmit={apply}>
          {groups(options).map(({ field, name, items }) => (
            <fieldset key={field}>
              <legend>{name}</legend>
              {items.map(([value, label]) => (
                <label key={value}>
                  <input type="checkbox" name={field} value={value} defaultChecked={params.get(field)?.split(',').includes(value)} />
                  {label}
                </label>
              ))}
            </fieldset>
          ))}
          <div className="filter-dates">
            <label>提交时间从<input name="createdFrom" type="datetime-local" defaultValue={localTime(params.get('createdFrom'))} /></label>
            <label>截至（不含）<input name="createdTo" type="datetime-local" defaultValue={localTime(params.get('createdTo'))} /></label>
            {params.has('sort') && (
              <label>同值时按
                <select key={params.get('sort')} name="second" defaultValue={params.getAll('sort')[1] || ''}>
                  <option value="">默认顺序</option>
                  {sorts.filter(([value]) => value.split(',')[0] !== params.get('sort')!.split(',')[0])
                    .map(([value, label]) => <option key={value} value={value}>{label}</option>)}
                </select>
              </label>
            )}
          </div>
          {error && <p role="alert">{error}</p>}
          <Button type="primary" htmlType="submit">应用筛选</Button>
        </form>
      )}</Load>}
    </div>
  );
}
