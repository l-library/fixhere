import { useEffect, useState } from 'react';
import { BellOutlined } from '@ant-design/icons';
import { Link } from 'react-router-dom';
import { ReportError, reports } from './api';

export function ReminderBell() {
  const [count, setCount] = useState(0);

  useEffect(() => {
    let timer: number | undefined;
    const controller = new AbortController();
    const { signal } = controller;
    const load = async () => {
      try {
        const page = await reports.reminders(0, 1, signal);
        if (signal.aborted) return;
        setCount(page.totalElements);
      } catch (error) {
        if (signal.aborted) return;
        setCount(0);
        if (error instanceof ReportError && (error.status === 401 || error.status === 403)) return;
      }
      timer = window.setTimeout(load, 60_000);
    };
    void load();
    return () => {
      controller.abort();
      window.clearTimeout(timer);
    };
  }, []);

  return <Link className="reminder-link" to="/maintenance/reminders"
    aria-label={count > 0 ? `到期提醒，${count} 条` : '到期提醒'}>
    <BellOutlined aria-hidden="true" />
    <span className="reminder-label">提醒</span>
    {count > 0 && <span className="reminder-count" aria-hidden="true">{count > 99 ? '99+' : count}</span>}
  </Link>;
}
