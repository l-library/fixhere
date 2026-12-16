import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { describe, expect, it, vi } from 'vitest';
import { AuthProvider } from './AuthContext';
import { LoginPage } from './LoginPage';
import { identityApi, type Me } from './api';

const student: Me = { id: 'a', username: 'student', displayName: '测试同学', roles: [], repairScopes: [], managedAreaIds: [] };

function renderLogin(state?: unknown) {
  return render(
    <MemoryRouter initialEntries={[state ? { pathname: '/login', state } : '/login']}>
      <AuthProvider>
        <Routes>
          <Route path="/" element={<p>首页</p>} />
          <Route path="/login" element={<LoginPage />} />
          <Route path="/reports" element={<p>报修页</p>} />
        </Routes>
      </AuthProvider>
    </MemoryRouter>,
  );
}

describe('login page', () => {
  it('has an explicit way back and returns to the page that required login', async () => {
    vi.spyOn(identityApi, 'me').mockRejectedValueOnce(new Error('请登录')).mockResolvedValue(student);
    const login = vi.spyOn(identityApi, 'login').mockResolvedValue();
    const user = userEvent.setup();
    renderLogin({ from: '/reports' });
    expect(await screen.findByRole('link', { name: '返回首页' })).toHaveAttribute('href', '/');
    expect(screen.queryByText(/紧急/)).not.toBeInTheDocument();
    await user.type(screen.getByLabelText('用户名'), 'student');
    await user.type(screen.getByLabelText('密码'), 'secret');
    await user.click(screen.getByRole('button', { name: /登\s*录/ }));
    expect(await screen.findByText('报修页')).toBeVisible();
    expect(login).toHaveBeenCalledWith('student', 'secret');
  });

  it('shows the form when an expired session must be renewed', async () => {
    vi.spyOn(identityApi, 'me').mockResolvedValue(student);
    renderLogin({ from: '/reports', force: true });
    expect(await screen.findByRole('form', { name: '登录表单' })).toBeVisible();
  });

  it('does not follow an external return address', async () => {
    vi.spyOn(identityApi, 'me').mockRejectedValueOnce(new Error('请登录')).mockResolvedValue(student);
    vi.spyOn(identityApi, 'login').mockResolvedValue();
    const user = userEvent.setup();
    renderLogin({ from: '//evil.example' });
    await user.type(screen.getByLabelText('用户名'), 'student');
    await user.type(screen.getByLabelText('密码'), 'secret');
    await user.click(screen.getByRole('button', { name: /登\s*录/ }));
    expect(await screen.findByText('首页')).toBeVisible();
  });
});
