import { useState } from 'react';
import { Alert, Button, Card, Form, Input, Typography } from 'antd';
import { useNavigate } from 'react-router-dom';
import { identityApi } from './api';
import { loginState } from './loginRedirect';
import { ReportHeader } from '../reporting/ReportHeader';

interface PasswordForm {
  currentPassword: string;
  newPassword: string;
  confirmPassword: string;
}

/** Self-service password change. A successful change invalidates every session,
 * so we log out locally and send the user back to login with the new password. */
export function ChangePasswordPage() {
  const [error, setError] = useState<string>();
  const [busy, setBusy] = useState(false);
  const [form] = Form.useForm<PasswordForm>();
  const navigate = useNavigate();

  async function save(values: PasswordForm) {
    setBusy(true);
    setError(undefined);
    try {
      await identityApi.changePassword(values.currentPassword, values.newPassword);
      form.resetFields();
      // Session is invalidated server-side; force the login screen even if the SPA still holds a stale identity.
      navigate('/login', { replace: true, state: loginState('/', true) });
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : '修改失败，请重试');
    } finally {
      setBusy(false);
    }
  }

  return (
    <>
      <ReportHeader />
      <main className="page">
        <Typography.Title level={2}>修改密码</Typography.Title>
        <Card className="wide-card">
          {error && <Alert className="form-alert" type="error" title={error} />}
          <Typography.Paragraph type="secondary">
            密码长度 8–64 位，且不能与原密码相同。修改后当前及其他设备的登录都会失效，需要重新登录。
          </Typography.Paragraph>
          <Form form={form} layout="vertical" onFinish={save} requiredMark={false} disabled={busy}
            aria-label="修改密码">
            <Form.Item name="currentPassword" label="当前密码" rules={[{ required: true, message: '请输入当前密码' }]}>
              <Input.Password autoComplete="current-password" />
            </Form.Item>
            <Form.Item name="newPassword" label="新密码" rules={[
              { required: true, message: '请输入新密码' },
              { min: 8, max: 64, message: '密码须为 8–64 位' },
            ]}>
              <Input.Password autoComplete="new-password" />
            </Form.Item>
            <Form.Item name="confirmPassword" label="确认新密码" dependencies={['newPassword']} rules={[
              { required: true, message: '请再次输入新密码' },
              ({ getFieldValue }) => ({
                validator: (_, value) => value === getFieldValue('newPassword')
                  ? Promise.resolve() : Promise.reject(new Error('两次输入的密码不一致')),
              }),
            ]}>
              <Input.Password autoComplete="new-password" />
            </Form.Item>
            <Button type="primary" htmlType="submit" loading={busy}>确认修改</Button>
          </Form>
        </Card>
      </main>
    </>
  );
}
