import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { LocationAdminPage } from './LocationAdminPage';
import * as api from './api';

vi.mock('../reporting/ReportHeader', () => ({ ReportHeader: () => null }));
const area: api.Area = { id: 'area', name: '教学楼', background: '旧背景说明', enabled: false };

beforeEach(() => {
  vi.spyOn(api, 'listAreas').mockResolvedValue([area]);
  vi.spyOn(api, 'listCategories').mockResolvedValue([]);
  vi.spyOn(api, 'currentMap').mockResolvedValue(null);
  vi.spyOn(api, 'listMarkers').mockResolvedValue([]);
});

describe('区域背景说明维护', () => {
  it('creates an area with a background', async () => {
    const create = vi.spyOn(api, 'createArea').mockResolvedValue(area);
    render(<LocationAdminPage />);
    await screen.findByText('旧背景说明');
    fireEvent.change(screen.getByLabelText('区域名称'), { target: { value: '图书馆' } });
    fireEvent.change(screen.getByLabelText('区域背景说明'), { target: { value: '东侧入口通往阅览区' } });
    fireEvent.click(screen.getByRole('button', { name: /添加区域/ }));
    await waitFor(() => expect(create).toHaveBeenCalledExactlyOnceWith({ name: '图书馆', background: '东侧入口通往阅览区' }));
    await waitFor(() => expect(screen.getByLabelText('区域背景说明')).toHaveValue(''));
  });

  it('prefills and edits an existing background without re-enabling the area, preserving input on failure', async () => {
    const update = vi.spyOn(api, 'updateArea')
      .mockRejectedValueOnce(new Error('更新失败')).mockResolvedValue(area);
    render(<LocationAdminPage />);
    fireEvent.click(await screen.findByRole('button', { name: '编辑区域 教学楼' }));
    const background = screen.getByLabelText('区域背景说明');
    expect(background).toHaveValue('旧背景说明');
    fireEvent.change(background, { target: { value: '修改后的背景' } });
    fireEvent.click(screen.getByRole('button', { name: /保存区域/ }));
    expect(await screen.findByText('更新失败')).toBeVisible();
    expect(background).toHaveValue('修改后的背景');
    fireEvent.click(screen.getByRole('button', { name: /保存区域/ }));
    await waitFor(() => expect(update).toHaveBeenCalledTimes(2));
    expect(update).toHaveBeenLastCalledWith('area', { name: '教学楼', background: '修改后的背景', enabled: false });
    await screen.findByRole('button', { name: /添加区域/ });
  });

  it('can clear a background and cancel editing without a write', async () => {
    const update = vi.spyOn(api, 'updateArea').mockResolvedValue(area);
    render(<LocationAdminPage />);
    fireEvent.click(await screen.findByRole('button', { name: '编辑区域 教学楼' }));
    fireEvent.click(screen.getByRole('button', { name: '取消编辑区域' }));
    expect(update).not.toHaveBeenCalled();
    expect(screen.getByLabelText('区域背景说明')).toHaveValue('');
    fireEvent.click(screen.getByRole('button', { name: '编辑区域 教学楼' }));
    fireEvent.change(screen.getByLabelText('区域背景说明'), { target: { value: '' } });
    fireEvent.click(screen.getByRole('button', { name: /保存区域/ }));
    await waitFor(() => expect(update).toHaveBeenCalledExactlyOnceWith('area', { name: '教学楼', background: '', enabled: false }));
  });
});

describe('地图位置选择', () => {
  const map: api.MapInfo = { version: 2, fileId: 'map-file', uploadedAt: '2026-12-16T08:00:00Z', uploadedBy: 'admin' };

  function showMap(markers: api.Marker[] = []) {
    vi.spyOn(api, 'currentMap').mockResolvedValue(map);
    vi.spyOn(api, 'listMarkers').mockResolvedValue(markers);
    render(<LocationAdminPage />);
  }

  it('lets the user click the campus map and saves the normalized position', async () => {
    const save = vi.spyOn(api, 'setMarker').mockResolvedValue({
      areaId: 'area', mapVersion: 2, xRatio: '0.25', yRatio: '0.25', confirmed: true,
    });
    showMap();
    const mapButton = await screen.findByRole('button', { name: '校园平面图（教学楼）：点击选择位置' });
    await waitFor(() => expect(mapButton).toBeEnabled());
    vi.spyOn(mapButton, 'getBoundingClientRect').mockReturnValue({
      left: 0, top: 0, right: 200, bottom: 100, width: 200, height: 100, x: 0, y: 0, toJSON: () => ({}),
    });
    fireEvent.click(mapButton, { clientX: 50, clientY: 25, detail: 1 });
    const saveButton = screen.getByRole('button', { name: '保存标记' });
    expect(saveButton).toBeEnabled();
    expect(screen.getByText('已选位置：左 25%，上 25%')).toBeVisible();
    fireEvent.click(saveButton);
    await waitFor(() => expect(save).toHaveBeenCalledExactlyOnceWith('area', 0.25, 0.25));
  });

  it('moves the position with arrow keys, including a larger Shift step', async () => {
    const save = vi.spyOn(api, 'setMarker').mockResolvedValue({
      areaId: 'area', mapVersion: 2, xRatio: '0.51', yRatio: '0.55', confirmed: true,
    });
    showMap();
    const mapButton = await screen.findByRole('button', { name: '校园平面图（教学楼）：点击选择位置' });
    await waitFor(() => expect(mapButton).toBeEnabled());
    fireEvent.keyDown(mapButton, { key: 'ArrowRight' });
    fireEvent.keyDown(mapButton, { key: 'ArrowDown', shiftKey: true });
    expect(screen.getByText('已选位置：左 51%，上 55%')).toBeVisible();
    fireEvent.click(screen.getByRole('button', { name: '保存标记' }));
    await waitFor(() => expect(save).toHaveBeenCalledExactlyOnceWith('area', 0.51, 0.55));
  });

  it('shows an existing marker in human-readable percentages and allows moving it', async () => {
    showMap([{ areaId: 'area', mapVersion: 2, xRatio: '0.25', yRatio: '0.4', confirmed: true }]);
    expect(await screen.findByText('左 25%，上 40%')).toBeVisible();
    await waitFor(() => expect(screen.getByRole('button', { name: '保存标记' })).toBeEnabled());
    expect(screen.getByText('已选位置：左 25%，上 40%')).toBeVisible();
  });

  it('asks for a map first instead of showing coordinate inputs or a broken marker control', async () => {
    render(<LocationAdminPage />);
    expect(await screen.findByText('还没有校园平面图')).toBeVisible();
    expect(screen.getByText('请先在上方上传校园平面图，再给区域选择地图位置。没有地图不影响文字报修。')).toBeVisible();
    expect(screen.queryByRole('combobox', { name: '选择区域' })).not.toBeInTheDocument();
    expect(screen.queryByLabelText('横坐标比例')).not.toBeInTheDocument();
    expect(screen.queryByLabelText('纵坐标比例')).not.toBeInTheDocument();
  });
});
