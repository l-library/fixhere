import { useEffect, useRef, useState } from 'react';
import { MinusOutlined, PlusOutlined, ReloadOutlined } from '@ant-design/icons';
import { Button } from 'antd';
import { currentMap, listMarkers, type MapInfo, type Marker } from '../locations/api';
import type { Option } from './types';

export function ReportMap({ areas, selected, disabled, onSelect }: {
  areas: Option[]; selected: string; disabled: boolean; onSelect: (id: string) => void;
}) {
  const [data, setData] = useState<{ map: MapInfo; markers: Marker[] } | null>();
  const [failed, setFailed] = useState(false);
  const [revision, retry] = useState(0);
  const [zoom, setZoom] = useState(1);
  const viewport = useRef<HTMLDivElement>(null);
  useEffect(() => {
    let active = true;
    setFailed(false);
    setData(undefined);
    setZoom(1);
    Promise.all([currentMap(), listMarkers()]).then(([map, markers]) => {
      if (active) setData(map ? { map, markers } : null);
    }).catch(() => { if (active) setFailed(true); });
    return () => { active = false; };
  }, [revision]);

  if (failed) return <div className="report-map-state" role="status">
    地图暂时无法显示，可继续选择下方区域。
    <Button size="small" onClick={() => retry(n => n + 1)}>重新加载地图</Button>
  </div>;
  if (data === undefined) return <p role="status">正在加载校园地图…</p>;
  if (!data) return null;
  return <section className="report-map" aria-label="校园地图选区域">
    <div className="report-map-heading">
      <h2>在地图上选择区域</h2>
      <div className="report-map-controls" role="group" aria-label="地图缩放">
        <Button aria-label="缩小地图" icon={<MinusOutlined aria-hidden="true" />} disabled={zoom <= 1}
          onClick={() => setZoom(value => Math.max(1, value - 0.5))} />
        <output aria-live="polite" aria-label="地图缩放比例">{zoom * 100}%</output>
        <Button aria-label="放大地图" icon={<PlusOutlined aria-hidden="true" />} disabled={zoom >= 4}
          onClick={() => setZoom(value => Math.min(4, value + 0.5))} />
        <Button icon={<ReloadOutlined aria-hidden="true" />} onClick={() => {
          setZoom(1);
          if (viewport.current) { viewport.current.scrollLeft = 0; viewport.current.scrollTop = 0; }
        }}>还原</Button>
      </div>
    </div>
    <div className="report-map-viewport" ref={viewport} role="region" aria-label="可滚动校园地图" tabIndex={0}>
      <div className="report-map-image" style={{ width: `${zoom * 100}%` }}>
        <img src={`/api/v1/files/${encodeURIComponent(data.map.fileId)}`} alt="校园平面图"
          draggable={false} onError={() => setFailed(true)} />
        {data.markers.filter(marker => marker.confirmed && marker.mapVersion === data.map.version
          && [marker.xRatio, marker.yRatio].every(value => Number.isFinite(Number(value)) && Number(value) >= 0 && Number(value) <= 1))
          .map(marker => {
            const area = areas.find(area => area.id === marker.areaId);
            return area && <button key={area.id} type="button" disabled={disabled}
              aria-label={`选择区域：${area.name}`} aria-pressed={selected === area.id}
              style={{ left: `${Number(marker.xRatio) * 100}%`, top: `${Number(marker.yRatio) * 100}%` }}
              onClick={() => onSelect(area.id)} />;
          })}
      </div>
    </div>
  </section>;
}
