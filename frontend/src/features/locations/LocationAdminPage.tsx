import { useEffect, useState } from 'react';
import { Alert, Button, Card, Input, InputNumber, Space, Table, Tag, Typography, Upload } from 'antd';
import {
  createArea, createCategory, currentMap, listAreas, listCategories, listMarkers,
  setMap, setMarker, updateArea, updateCategory, uploadFiles,
  type Area, type Category, type MapInfo, type Marker,
} from './api';
import { ReportHeader } from '../reporting/ReportHeader';

export function LocationAdminPage() {
  const [areas, setAreas] = useState<Area[]>([]);
  const [categories, setCategories] = useState<Category[]>([]);
  const [map, setCurrent] = useState<MapInfo | null>(null);
  const [markers, setMarkers] = useState<Marker[]>([]);
  const [areaName, setAreaName] = useState('');
  const [areaBackground, setAreaBackground] = useState('');
  const [editingArea, setEditingArea] = useState<Area>();
  const [categoryName, setCategoryName] = useState('');
  const [markerArea, setMarkerArea] = useState<string>();
  const [xRatio, setXRatio] = useState<number | null>(0.5);
  const [yRatio, setYRatio] = useState<number | null>(0.5);
  const [error, setError] = useState<string>();
  const [busy, setBusy] = useState(false);

  const load = async () => {
    setBusy(true);
    setError(undefined);
    try {
      const [areaList, categoryList, mapInfo, markerList] = await Promise.all([
        listAreas(), listCategories(), currentMap(), listMarkers(),
      ]);
      setAreas(areaList);
      setCategories(categoryList);
      setCurrent(mapInfo);
      setMarkers(markerList);
      if (!markerArea && areaList.length > 0) setMarkerArea(areaList[0].id);
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : '加载失败');
    } finally {
      setBusy(false);
    }
  };

  useEffect(() => { void load(); }, []);

  async function run(action: () => Promise<unknown>) {
    setBusy(true);
    setError(undefined);
    try {
      await action();
      await load();
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : '操作失败');
    } finally {
      setBusy(false);
    }
  }

  return (
    <>
      <ReportHeader />
      <main className="page">
      <Typography.Title level={2}>区域、类别与地图配置</Typography.Title>
      {error && <Alert className="form-alert" type="error" title={error} />}
      {areas.length === 0 && (
        <Alert className="form-alert" type="info" title="尚未配置服务区域"
          description="普通用户会看到配置说明。请先由系统管理员添加区域。" />
      )}

      <Card title="服务区域" className="wide-card">
        <Space wrap className="inline-form">
          <Input aria-label="区域名称" placeholder="区域名称" value={areaName} maxLength={200} disabled={busy}
            onChange={event => setAreaName(event.target.value)} />
          <Input.TextArea aria-label="区域背景说明" placeholder="区域背景说明（可选，最多 2000 字）"
            value={areaBackground} maxLength={2000} disabled={busy}
            onChange={event => setAreaBackground(event.target.value)} />
          <Button type="primary" disabled={!areaName.trim()} loading={busy}
            onClick={() => void run(async () => {
              const data = { name: areaName.trim(), background: areaBackground };
              if (editingArea) await updateArea(editingArea.id, { ...data, enabled: editingArea.enabled });
              else await createArea(data);
              setEditingArea(undefined);
              setAreaName('');
              setAreaBackground('');
            })}>{editingArea ? '保存区域' : '添加区域'}</Button>
          {editingArea && <Button disabled={busy} onClick={() => {
            setEditingArea(undefined); setAreaName(''); setAreaBackground('');
          }}>取消编辑区域</Button>}
          {editingArea && <Typography.Text>正在编辑：{editingArea.name}</Typography.Text>}
        </Space>
        <Table dataSource={areas} rowKey="id" pagination={false} size="small" scroll={{ x: 650 }}
          columns={[
            { title: '名称', dataIndex: 'name' },
            {
              title: '背景说明', dataIndex: 'background', key: 'background',
              render: (value?: string | null) => value || <Typography.Text type="secondary">未填写</Typography.Text>,
            },
            {
              title: '状态', dataIndex: 'enabled', key: 'enabled',
              render: (enabled: boolean) => <Tag color={enabled ? 'green' : 'red'}>{enabled ? '有效' : '停用'}</Tag>,
            },
            {
              title: '操作', key: 'action',
              render: (_: unknown, area: Area) => (
                <Space>
                  <Button size="small" disabled={busy} aria-label={`编辑区域 ${area.name}`} onClick={() => {
                    setEditingArea(area); setAreaName(area.name); setAreaBackground(area.background ?? '');
                    setError(undefined);
                  }}>编辑区域</Button>
                  <Button size="small" disabled={busy || !!editingArea} onClick={() => void run(() => updateArea(area.id, {
                    name: area.name, background: area.background ?? undefined, enabled: !area.enabled,
                  }))}>{area.enabled ? '停用' : '启用'}</Button>
                </Space>
              ),
            },
          ]} />
      </Card>

      <Card title="维修类别" className="wide-card">
        <Space wrap className="inline-form">
          <Input aria-label="新类别名称" placeholder="新类别名称" value={categoryName}
            onChange={event => setCategoryName(event.target.value)} />
          <Button type="primary" disabled={!categoryName.trim()} loading={busy}
            onClick={() => void run(async () => {
              await createCategory({ name: categoryName.trim() });
              setCategoryName('');
            })}>添加类别</Button>
        </Space>
        <Table dataSource={categories} rowKey="id" pagination={false} size="small"
          columns={[
            { title: '名称', dataIndex: 'name' },
            {
              title: '状态', dataIndex: 'enabled', key: 'enabled',
              render: (enabled: boolean) => <Tag color={enabled ? 'green' : 'red'}>{enabled ? '有效' : '停用'}</Tag>,
            },
            {
              title: '操作', key: 'action',
              render: (_: unknown, category: Category) => (
                <Button size="small" onClick={() => void run(() => updateCategory(category.id, {
                  name: category.name, enabled: !category.enabled,
                }))}>{category.enabled ? '停用' : '启用'}</Button>
              ),
            },
          ]} />
      </Card>

      <Card title="校园地图" className="wide-card">
        <Typography.Paragraph type="secondary">
          {map ? `当前底图为第 ${map.version} 版。更换底图后，所有旧标记需重新确认。` : '尚未上传校园平面图；区域文字描述仍可用于报修。'}
        </Typography.Paragraph>
        <Upload accept="image/jpeg,image/png,image/webp" maxCount={1} showUploadList={false}
          beforeUpload={(file) => {
            void run(async () => {
              const uploaded = await uploadFiles([file as unknown as File]);
              await setMap(uploaded[0].id);
            });
            return false;
          }}>
          <Button loading={busy}>上传并设为当前地图</Button>
        </Upload>
      </Card>

      <Card title="区域标记" className="wide-card">
        <Typography.Paragraph type="secondary">
          坐标为底图上的相对比例，范围 0–1。地图缺失或标记未确认不影响文字报修。
        </Typography.Paragraph>
        <Space wrap className="inline-form">
          <select aria-label="选择区域" value={markerArea} onChange={event => setMarkerArea(event.target.value)}>
            {areas.map(area => <option key={area.id} value={area.id}>{area.name}</option>)}
          </select>
          <InputNumber aria-label="横坐标比例" min={0} max={1} step={0.01} value={xRatio}
            onChange={value => setXRatio(value)} />
          <InputNumber aria-label="纵坐标比例" min={0} max={1} step={0.01} value={yRatio}
            onChange={value => setYRatio(value)} />
          <Button type="primary" disabled={!markerArea || xRatio === null || yRatio === null || !map}
            loading={busy}
            onClick={() => void run(() => setMarker(markerArea!, xRatio!, yRatio!))}>保存标记</Button>
        </Space>
        <Table dataSource={markers} rowKey="areaId" pagination={false} size="small"
          columns={[
            {
              title: '区域', dataIndex: 'areaId', key: 'areaId',
              render: (id: string) => areas.find(area => area.id === id)?.name ?? id,
            },
            { title: '横坐标', dataIndex: 'xRatio', key: 'xRatio' },
            { title: '纵坐标', dataIndex: 'yRatio', key: 'yRatio' },
            {
              title: '确认状态', dataIndex: 'confirmed', key: 'confirmed',
              render: (confirmed: boolean) => <Tag color={confirmed ? 'green' : 'orange'}>
                {confirmed ? `第 ${map?.version ?? ''} 版已确认` : '需重新确认'}
              </Tag>,
            },
          ]} />
      </Card>
      </main>
    </>
  );
}
