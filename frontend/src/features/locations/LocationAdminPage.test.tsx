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
