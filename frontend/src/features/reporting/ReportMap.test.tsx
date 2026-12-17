import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { beforeEach, expect, it, vi } from 'vitest';
import * as locations from '../locations/api';
import { ReportMap } from './ReportMap';

const areas = [{ id: 'a', name: '教学楼' }, { id: 'b', name: '图书馆' }];
const marker = { areaId: 'a', mapVersion: 2, xRatio: '0.2', yRatio: '0.3', confirmed: true };
beforeEach(() => {
  vi.spyOn(locations, 'currentMap').mockResolvedValue({ version: 2, fileId: 'map', uploadedAt: '', uploadedBy: '' });
  vi.spyOn(locations, 'listMarkers').mockResolvedValue([marker]);
});

it('selects only confirmed current markers from available areas with keyboard-accessible buttons', async () => {
  vi.mocked(locations.listMarkers).mockResolvedValue([
    marker, { ...marker, areaId: 'b', confirmed: false }, { ...marker, areaId: 'removed' },
    { ...marker, areaId: 'old', mapVersion: 1 }, { ...marker, areaId: 'invalid', xRatio: 'NaN' },
  ]);
  const select = vi.fn();
  const { rerender } = render(<ReportMap areas={areas} selected="" disabled={false} onSelect={select} />);
  const button = await screen.findByRole('button', { name: '选择区域：教学楼' });
  expect(screen.getByAltText('校园平面图')).toHaveAttribute('src', '/api/v1/files/map');
  expect(screen.getAllByRole('button', { name: /^选择区域/ })).toHaveLength(1);
  expect(button).toBeEmptyDOMElement();
  fireEvent.click(button);
  expect(select).toHaveBeenCalledWith('a');
  rerender(<ReportMap areas={areas} selected="a" disabled onSelect={select} />);
  expect(button).toHaveAttribute('aria-pressed', 'true');
  expect(button).toBeDisabled();
});

it('does not invent a map and permits retry after API or image failure', async () => {
  vi.mocked(locations.currentMap).mockRejectedValueOnce(new Error('offline')).mockResolvedValueOnce(null);
  render(<ReportMap areas={areas} selected="" disabled={false} onSelect={vi.fn()} />);
  fireEvent.click(await screen.findByRole('button', { name: '重新加载地图' }));
  await waitFor(() => expect(screen.queryByRole('status')).not.toBeInTheDocument());
  expect(screen.queryByAltText('校园平面图')).not.toBeInTheDocument();
});

it('falls back to the area selector if the map image cannot load', async () => {
  render(<ReportMap areas={areas} selected="" disabled={false} onSelect={vi.fn()} />);
  fireEvent.error(await screen.findByAltText('校园平面图'));
  expect(screen.getByRole('status')).toHaveTextContent('可继续选择下方区域');
});

it('zooms within bounds, keeps markers on the map and resets scale and scroll', async () => {
  const select = vi.fn();
  render(<ReportMap areas={areas} selected="a" disabled={false} onSelect={select} />);
  const button = await screen.findByRole('button', { name: '选择区域：教学楼' });
  const image = screen.getByAltText('校园平面图').parentElement!;
  const viewport = screen.getByRole('region', { name: '可滚动校园地图' });
  const enlarge = screen.getByRole('button', { name: '放大地图' });
  const reduce = screen.getByRole('button', { name: '缩小地图' });
  expect(reduce).toBeDisabled();
  fireEvent.click(enlarge);
  expect(image).toHaveStyle({ width: '150%' });
  expect(button).toHaveStyle({ left: '20%', top: '30%' });
  expect(screen.getByLabelText('地图缩放比例')).toHaveTextContent('150%');
  fireEvent.click(button);
  expect(select).toHaveBeenCalledWith('a');
  for (let i = 0; i < 10; i++) fireEvent.click(enlarge);
  expect(enlarge).toBeDisabled();
  expect(image).toHaveStyle({ width: '400%' });
  fireEvent.click(reduce);
  expect(image).toHaveStyle({ width: '350%' });
  viewport.scrollLeft = 200; viewport.scrollTop = 100;
  fireEvent.click(screen.getByRole('button', { name: '还原' }));
  expect(image).toHaveStyle({ width: '100%' });
  expect(viewport.scrollLeft).toBe(0);
  expect(viewport.scrollTop).toBe(0);
  expect(reduce).toBeDisabled();
  expect(button).toHaveAttribute('aria-pressed', 'true');
});
