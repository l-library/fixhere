import { useEffect, useState } from 'react';
import { BellOutlined } from '@ant-design/icons';
import { Link } from 'react-router-dom';
import { reports } from './api';

export function ReminderBell() {
  const [count, setCount] = useState(0);

  useEffect(() => {
    let active = true;
    const controller = new AbortController();
    const load = () => {
      reports.reminders(0, 1, controller.signal)
        .then(page => { if (active) setCount(page.totalElements); })
        .catch(() => { /* Signed-out and offline headers stay usable without a reminder badge. */ });
    };
    load();
    const timer = window.setInterval(load, 60_000);
    return () => {
      active = false;
      controller.abort();
      window.clearInterval(timer);
    };
  }, []);

  return <Link className="reminder-link" to="/maintenance/reminders"
    aria-label={count > 0 ? `到期提醒，${count} 条` : '到期提醒'}>
    <BellOutlined aria-hidden="true" />
    <span className="reminder-label">提醒</span>
    {count > 0 && <span className="reminder-count" aria-hidden="true">{count > 99 ? '99+' : count}</span>}
  </Link>;
}
