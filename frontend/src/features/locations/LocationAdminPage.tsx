import { useEffect, useState } from 'react';
import { Alert, Button, Card, Input, Space, Table, Tag, Typography, Upload } from 'antd';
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
  const [markerPosition, setMarkerPosition] = useState<{ x: number; y: number } | null>(null);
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
      if (!markerArea && areaList.length > 0) {
        const firstArea = areaList[0].id;
        const existing = markerList.find(marker => marker.areaId === firstArea);
        setMarkerArea(firstArea);
        setMarkerPosition(existing ? { x: Number(existing.xRatio), y: Number(existing.yRatio) } : null);
      }
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : '加载失败');
    } finally {
      setBusy(false);
    }
  };

  function chooseArea(id: string) {
    setMarkerArea(id);
    const existing = markers.find(marker => marker.areaId === id);
    setMarkerPosition(existing ? { x: Number(existing.xRatio), y: Number(existing.yRatio) } : null);
  }

  function choosePoint(clientX: number, clientY: number, rect: DOMRect) {
    if (!rect.width || !rect.height) return;
    const round = (value: number) => Number(value.toFixed(4));
    setMarkerPosition({
      x: round(Math.min(1, Math.max(0, (clientX - rect.left) / rect.width))),
      y: round(Math.min(1, Math.max(0, (clientY - rect.top) / rect.height))),
    });
  }

  function nudgePoint(key: string, largeStep: boolean) {
    const moves: Record<string, [number, number]> = {
      ArrowLeft: [-1, 0], ArrowRight: [1, 0], ArrowUp: [0, -1], ArrowDown: [0, 1],
    };
    const move = moves[key];
    if (!move) return false;
    const step = largeStep ? 0.05 : 0.01;
    setMarkerPosition(current => {
      const base = current ?? { x: 0.5, y: 0.5 };
      return {
        x: Number(Math.min(1, Math.max(0, base.x + move[0] * step)).toFixed(4)),
        y: Number(Math.min(1, Math.max(0, base.y + move[1] * step)).toFixed(4)),
      };
    });
    return true;
  }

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

  const selectedArea = areas.find(area => area.id === markerArea);

  return (
    <>
      <ReportHeader />
      <main className="page">
      <Typography.Title level={2}>区域、类别与地图配置</Typography.Title>
      {error && <Alert className="form-alert" type="error" title={error} />}
      {areas.length === 0 && (
        <Alert className="form-alert" type="info" title="还没有服务区域"
          description="请先在上方添加区域，报修时才能选择地点。" />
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
              setMarkerPosition(null);
            });
            return false;
          }}>
          <Button loading={busy}>上传并设为当前地图</Button>
        </Upload>
      </Card>

      <Card title="区域地图位置" className="wide-card">
        {map ? <>
          <Typography.Paragraph id="map-picker-help" className="map-help">
            {selectedArea ? `正在为「${selectedArea.name}」选择位置。` : '请先选择区域。'}
            在图上点击即可选位置，也可用方向键微调（按住 Shift 移动更快）。
          </Typography.Paragraph>
          <Space wrap className="inline-form">
            <select aria-label="选择区域" value={markerArea ?? ''} onChange={event => chooseArea(event.target.value)}>
              {areas.map(area => <option key={area.id} value={area.id}>{area.name}</option>)}
            </select>
            <Button type="primary" disabled={!markerArea || !markerPosition} loading={busy}
              onClick={() => void run(() => setMarker(markerArea!, markerPosition!.x, markerPosition!.y))}>保存标记</Button>
            <Typography.Text type="secondary" aria-live="polite">
              {markerPosition
                ? `已选位置：左 ${Math.round(markerPosition.x * 100)}%，上 ${Math.round(markerPosition.y * 100)}%`
                : '尚未选择位置'}
            </Typography.Text>
          </Space>
          <button
            type="button"
            className="map-picker"
            aria-label={`校园平面图${selectedArea ? `（${selectedArea.name}）` : ''}：点击选择位置`}
            aria-describedby="map-picker-help"
            disabled={busy || !markerArea}
            onClick={event => {
              if (event.detail === 0) {
                setMarkerPosition(current => current ?? { x: 0.5, y: 0.5 });
                return;
              }
              choosePoint(event.clientX, event.clientY, event.currentTarget.getBoundingClientRect());
            }}
            onKeyDown={event => {
              if (nudgePoint(event.key, event.shiftKey)) event.preventDefault();
            }}
          >
            <img src={`/api/v1/files/${encodeURIComponent(map.fileId)}`} alt="" draggable={false} />
            {markers.map(marker => (
              <span key={marker.areaId} className="map-marker"
                style={{ left: `${Number(marker.xRatio) * 100}%`, top: `${Number(marker.yRatio) * 100}%` }}
                aria-hidden="true" />
            ))}
            {markerPosition && (
              <span className="map-marker map-marker-draft"
                style={{ left: `${markerPosition.x * 100}%`, top: `${markerPosition.y * 100}%` }}
                aria-hidden="true" />
            )}
          </button>
          <Table dataSource={markers} rowKey="areaId" pagination={false} size="small"
            columns={[
              {
                title: '区域', dataIndex: 'areaId', key: 'areaId',
                render: (id: string) => areas.find(area => area.id === id)?.name ?? '已停用区域',
              },
              {
                title: '图中位置', key: 'position',
                render: (_: unknown, marker: Marker) =>
                  `左 ${Math.round(Number(marker.xRatio) * 100)}%，上 ${Math.round(Number(marker.yRatio) * 100)}%`,
              },
              {
                title: '确认状态', dataIndex: 'confirmed', key: 'confirmed',
                render: (confirmed: boolean) => <Tag color={confirmed ? 'green' : 'orange'}>
                  {confirmed ? `第 ${map.version} 版已确认` : '需重新确认'}
                </Tag>,
              },
            ]} />
        </> : (
          <Alert type="info" showIcon title="还没有校园平面图"
            description="请先在上方上传校园平面图，再给区域选择地图位置。没有地图不影响文字报修。" />
        )}
      </Card>
      </main>
    </>
  );
}
