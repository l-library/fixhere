import { useEffect, useState } from 'react';
import { Alert, Button, Card, Form, Input, Select, Table, Tag, Typography } from 'antd';
import { identityApi, type AccountSummary, type Role, type ScopeInput } from './api';
import { listAreas, listCategories } from '../locations/api';

const ROLE_OPTIONS: { label: string; value: Role }[] = [
  { label: '维修职责', value: 'TECHNICIAN' },
  { label: '区域管理职责', value: 'AREA_ADMIN' },
  { label: '系统管理职责', value: 'SYSTEM_ADMIN' },
];

interface LocationOption { id: string; name: string }

export function AccountAdminPage() {
  const [accounts, setAccounts] = useState<AccountSummary[]>([]);
  const [areas, setAreas] = useState<LocationOption[]>([]);
  const [categories, setCategories] = useState<LocationOption[]>([]);
  const [error, setError] = useState<string>();
  const [busy, setBusy] = useState(false);
  const [form] = Form.useForm<{
    username: string; displayName: string; password: string;
    roles: Role[]; scopes: ScopeInput[]; managedAreas: string[];
  }>();

  const load = async () => {
    setBusy(true);
    setError(undefined);
    try {
      const [accountList, areaList, categoryList] = await Promise.all([
        identityApi.listAccounts(), listAreas(), listCategories(),
      ]);
      setAccounts(accountList);
      setAreas(areaList);
      setCategories(categoryList);
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : '加载失败');
    } finally {
      setBusy(false);
    }
  };

  useEffect(() => { void load(); }, []);

  async function create(values: {
    username: string; displayName: string; password: string;
    roles: Role[]; scopes?: ScopeInput[]; managedAreas?: string[];
  }) {
    setBusy(true);
    setError(undefined);
    try {
      await identityApi.createAccount({
        username: values.username, displayName: values.displayName, password: values.password,
        roles: values.roles ?? [], scopes: values.scopes ?? [], managedAreas: values.managedAreas ?? [],
      });
      form.resetFields();
      await load();
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : '创建失败');
    } finally {
      setBusy(false);
    }
  }

  async function toggle(account: AccountSummary) {
    setBusy(true);
    setError(undefined);
    try {
      await identityApi.setEnabled(account.id, !account.enabled);
      await load();
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : '操作失败');
    } finally {
      setBusy(false);
    }
  }

  return (
    <main className="page">
      <Typography.Title level={2}>账号与职责配置</Typography.Title>
      {error && <Alert className="form-alert" type="error" title={error} />}
      <Card title="创建账号" className="wide-card">
        <Form form={form} layout="vertical" onFinish={create} requiredMark={false}>
          <div className="form-grid">
            <Form.Item name="username" label="用户名" rules={[{ required: true, message: '请输入用户名' }]}>
              <Input autoComplete="off" />
            </Form.Item>
            <Form.Item name="displayName" label="显示名称" rules={[{ required: true, message: '请输入显示名称' }]}>
              <Input />
            </Form.Item>
            <Form.Item name="password" label="初始密码" rules={[{ required: true, message: '请输入初始密码' }]}>
              <Input.Password autoComplete="new-password" />
            </Form.Item>
            <Form.Item name="roles" label="职责">
              <Select mode="multiple" options={ROLE_OPTIONS} placeholder="可多选；普通报修账号无需选择" />
            </Form.Item>
            <Form.Item name="scopes" label="维修范围（区域 × 类别）">
              <Select mode="multiple" placeholder="选择区域:类别组合"
                options={areas.flatMap(area => categories.map(category => ({
                  label: `${area.name} · ${category.name}`,
                  value: { areaId: area.id, categoryId: category.id } as ScopeInput,
                })))} />
            </Form.Item>
            <Form.Item name="managedAreas" label="管理区域">
              <Select mode="multiple" placeholder="选择可管理的区域"
                options={areas.map(area => ({ label: area.name, value: area.id }))} />
            </Form.Item>
          </div>
          <Button type="primary" htmlType="submit" loading={busy}>创建账号</Button>
        </Form>
      </Card>
      <Card title="已有账号" className="wide-card">
        <Table dataSource={accounts} rowKey="id" loading={busy} pagination={{ pageSize: 10 }}
          columns={[
            { title: '用户名', dataIndex: 'username' },
            { title: '显示名称', dataIndex: 'displayName' },
            {
              title: '职责', dataIndex: 'roles', key: 'roles',
              render: (roles: Role[]) => roles.map(role => <Tag key={role}>{role}</Tag>),
            },
            { title: '维修范围', dataIndex: 'scopes', key: 'scopes',
              render: (scopes: ScopeInput[]) => `${scopes.length} 项` },
            {
              title: '状态', dataIndex: 'enabled', key: 'enabled',
              render: (enabled: boolean) => <Tag color={enabled ? 'green' : 'red'}>{enabled ? '有效' : '已停用'}</Tag>,
            },
            {
              title: '操作', key: 'action',
              render: (_: unknown, account: AccountSummary) => (
                <Button size="small" danger={account.enabled} onClick={() => void toggle(account)}>
                  {account.enabled ? '停用' : '启用'}
                </Button>
              ),
            },
          ]} />
      </Card>
    </main>
  );
}
