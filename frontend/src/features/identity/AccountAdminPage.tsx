import { useEffect, useState } from 'react';
import { Alert, Button, Card, Form, Input, InputNumber, Modal, Select, Space, Table, Tag, Typography } from 'antd';
import { identityApi, type AccountSummary, type Role } from './api';
import { useAuth } from './AuthContext';
import { listAreas, listCategories } from '../locations/api';
import { ReportHeader } from '../reporting/ReportHeader';

const ROLE_LABELS: Record<Role, string> = {
  TECHNICIAN: '维修人员',
  AREA_ADMIN: '区域管理员',
  SYSTEM_ADMIN: '系统管理员',
};
const ROLE_OPTIONS = (Object.keys(ROLE_LABELS) as Role[]).map(value => ({ label: ROLE_LABELS[value], value }));

interface LocationOption { id: string; name: string }
interface AccountForm {
  username: string; displayName: string; password: string;
  roles?: Role[]; scopes?: string[]; managedAreas?: string[];
}

export function AccountAdminPage() {
  const { me } = useAuth();
  const [accounts, setAccounts] = useState<AccountSummary[]>([]);
  const [areas, setAreas] = useState<LocationOption[]>([]);
  const [categories, setCategories] = useState<LocationOption[]>([]);
  const [editing, setEditing] = useState<AccountSummary>();
  const [resetting, setResetting] = useState<AccountSummary>();
  const [resetForm] = Form.useForm<{ newPassword: string }>();
  const [error, setError] = useState<string>();
  const [notice, setNotice] = useState<string>();
  const [busy, setBusy] = useState(false);
  const [form] = Form.useForm<AccountForm>();
  const roles = Form.useWatch('roles', form) ?? [];
  const [policyForm] = Form.useForm<{ activeTicketLimit: number }>();

  const load = async () => {
    setBusy(true);
    setError(undefined);
    try {
      const [accountList, areaList, categoryList, policy] = await Promise.all([
        identityApi.listAccounts(), listAreas(), listCategories(), identityApi.getPolicy(),
      ]);
      setAccounts(accountList);
      setAreas(areaList);
      setCategories(categoryList);
      policyForm.setFieldsValue(policy);
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : '加载失败');
    } finally {
      setBusy(false);
    }
  };

  useEffect(() => { void load(); }, []);

  async function save(values: AccountForm) {
    setBusy(true);
    setError(undefined);
    setNotice(undefined);
    const duties = {
      roles: values.roles ?? [],
      scopes: (values.roles?.includes('TECHNICIAN') ? values.scopes ?? [] : []).map(value => {
        const [areaId, categoryId] = value.split(':');
        return { areaId, categoryId };
      }),
      managedAreas: values.roles?.includes('AREA_ADMIN') ? values.managedAreas ?? [] : [],
    };
    try {
      if (editing) {
        await identityApi.replaceDuties(editing.id, duties);
      } else {
        await identityApi.createAccount({
          username: values.username, displayName: values.displayName, password: values.password, ...duties,
        });
      }
      setNotice(editing ? '账号职责与范围已保存' : '账号已创建');
      setEditing(undefined);
      form.resetFields();
      await load();
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : '保存失败');
    } finally {
      setBusy(false);
    }
  }

  function edit(account: AccountSummary) {
    setEditing(account);
    setError(undefined);
    setNotice(undefined);
    form.resetFields();
    form.setFieldsValue({
      roles: account.roles,
      scopes: account.scopes.map(scope => `${scope.areaId}:${scope.categoryId}`),
      managedAreas: account.managedAreas,
    });
  }

  async function toggle(account: AccountSummary) {
    setBusy(true);
    setError(undefined);
    setNotice(undefined);
    try {
      await identityApi.setEnabled(account.id, !account.enabled);
      await load();
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : '操作失败');
    } finally {
      setBusy(false);
    }
  }

  async function resetAccount({ newPassword }: { newPassword: string }) {
    if (!resetting) return;
    setBusy(true);
    setError(undefined);
    setNotice(undefined);
    try {
      await identityApi.resetPassword(resetting.id, newPassword);
      setNotice(`账号 ${resetting.username} 的密码已重置，该账号所有登录已失效`);
      setResetting(undefined);
      resetForm.resetFields();
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : '重置失败');
    } finally {
      setBusy(false);
    }
  }

  async function savePolicy({ activeTicketLimit }: { activeTicketLimit: number }) {
    setBusy(true);
    setError(undefined);
    setNotice(undefined);
    try {
      policyForm.setFieldsValue(await identityApi.setPolicy(activeTicketLimit));
      setNotice('同时处理工单上限已保存');
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : '保存失败');
    } finally {
      setBusy(false);
    }
  }

  return (
    <>
      <ReportHeader />
      <main className="page">
        <Typography.Title level={2}>账号与职责配置</Typography.Title>
        {error && <Alert className="form-alert" type="error" title={error} />}
        {notice && <Alert className="form-alert" type="success" title={notice} role="status" />}
        <Card title={editing ? `编辑职责与范围：${editing.username}` : '创建账号'} className="wide-card">
          <Form form={form} layout="vertical" onFinish={save} requiredMark={false} disabled={busy}
            aria-label={editing ? '编辑账号职责与范围' : '创建账号'}>
            <div className="form-grid">
              {!editing && <>
                <Form.Item name="username" label="用户名" rules={[{ required: true, message: '请输入用户名' }]}>
                  <Input autoComplete="off" maxLength={64} />
                </Form.Item>
                <Form.Item name="displayName" label="显示名称" rules={[{ required: true, message: '请输入显示名称' }]}>
                  <Input maxLength={100} />
                </Form.Item>
                <Form.Item name="password" label="初始密码" rules={[
                  { required: true, message: '请输入初始密码' }, { min: 8, message: '密码至少 8 位' },
                ]}>
                  <Input.Password autoComplete="new-password" />
                </Form.Item>
              </>}
              <Form.Item name="roles" label="职责">
                <Select mode="multiple" optionFilterProp="label" options={ROLE_OPTIONS} placeholder="可多选；普通报修账号无需选择" />
              </Form.Item>
              {roles.includes('TECHNICIAN') && <Form.Item name="scopes" preserve={false} label="维修范围（区域 × 类别）">
                <Select mode="multiple" optionFilterProp="label" placeholder="选择区域:类别组合"
                  options={areas.flatMap(area => categories.map(category => ({
                    label: `${area.name} · ${category.name}`,
                    value: `${area.id}:${category.id}`,
                  })))} />
              </Form.Item>}
              {roles.includes('AREA_ADMIN') && <Form.Item preserve={false} name="managedAreas" label="管理区域">
                <Select mode="multiple" optionFilterProp="label" placeholder="选择可管理的区域"
                  options={areas.map(area => ({ label: area.name, value: area.id }))} />
              </Form.Item>}
            </div>
            <Space>
              <Button type="primary" htmlType="submit" loading={busy}>{editing ? '保存职责与范围' : '创建账号'}</Button>
              {editing && <Button onClick={() => { setEditing(undefined); form.resetFields(); }}>取消编辑</Button>}
            </Space>
          </Form>
        </Card>
        <Card title="已有账号" className="wide-card">
          <Table dataSource={accounts} rowKey="id" loading={busy} pagination={{ pageSize: 10 }} scroll={{ x: 700 }}
            columns={[
              { title: '用户名', dataIndex: 'username' },
              { title: '显示名称', dataIndex: 'displayName' },
              {
                title: '职责', dataIndex: 'roles', key: 'roles',
                render: (roles: Role[]) => roles.length
                  ? roles.map(role => <Tag key={role}>{ROLE_LABELS[role]}</Tag>)
                  : <Typography.Text type="secondary">普通报修用户</Typography.Text>,
              },
              { title: '维修范围', dataIndex: 'scopes', key: 'scopes',
                render: (scopes: AccountSummary['scopes']) => scopes.length
                  ? scopes.map(scope => `${areas.find(area => area.id === scope.areaId)?.name ?? '已停用区域'} · ${
                    categories.find(category => category.id === scope.categoryId)?.name ?? '已停用类别'}`).join('；')
                  : <Typography.Text type="secondary">无</Typography.Text> },
              { title: '管理区域', dataIndex: 'managedAreas', key: 'managedAreas',
                render: (ids: string[]) => ids.length
                  ? ids.map(id => areas.find(area => area.id === id)?.name ?? '已停用区域').join('、')
                  : <Typography.Text type="secondary">无</Typography.Text> },
              {
                title: '状态', dataIndex: 'enabled', key: 'enabled',
                render: (enabled: boolean) => <Tag color={enabled ? 'green' : 'red'}>{enabled ? '有效' : '已停用'}</Tag>,
              },
              {
                title: '操作', key: 'action',
                render: (_: unknown, account: AccountSummary) => (
                  <Space>
                    <Button size="small" disabled={busy} onClick={() => edit(account)}
                      aria-label={`编辑 ${account.username} 的职责与范围`}>编辑职责与范围</Button>
                    {me && account.id !== me.id && <Button size="small" disabled={busy} onClick={() => {
                      setResetting(account);
                      resetForm.resetFields();
                    }}>重置密码</Button>}
                    <Button size="small" disabled={busy} danger={account.enabled} onClick={() => void toggle(account)}>
                      {account.enabled ? '停用' : '启用'}
                    </Button>
                  </Space>
                ),
              },
            ]} />
        </Card>
        <Modal open={Boolean(resetting)} title={resetting ? `重置密码：${resetting.username}` : '重置密码'}
          onCancel={() => { setResetting(undefined); resetForm.resetFields(); }} footer={null} destroyOnHidden>
          <Form form={resetForm} layout="vertical" onFinish={resetAccount} aria-label="重置账号密码">
            <Typography.Paragraph type="secondary">重置后该账号所有设备的登录都会失效，需使用新密码重新登录。</Typography.Paragraph>
            <Form.Item name="newPassword" label="新密码" rules={[
              { required: true, message: '请输入新密码' }, { min: 8, max: 64, message: '密码须为 8–64 位' },
            ]}>
              <Input.Password autoComplete="new-password" />
            </Form.Item>
            <Button type="primary" htmlType="submit" loading={busy}>确认重置</Button>
          </Form>
        </Modal>
        <Card title="维修策略" className="wide-card">
          <Form form={policyForm} layout="vertical" onFinish={savePolicy} disabled={busy} aria-label="维修策略">
            <Form.Item name="activeTicketLimit" label="同时处理工单上限" rules={[
              { required: true, message: '请输入同时处理工单上限' },
              { type: 'integer', min: 1, message: '上限必须为正整数' },
            ]}>
              <InputNumber />
            </Form.Item>
            <Button type="primary" htmlType="submit" loading={busy}>保存上限</Button>
          </Form>
        </Card>
      </main>
    </>
  );
}
