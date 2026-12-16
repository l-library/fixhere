import { useEffect, useRef, useState } from 'react';
import { CloseOutlined, DownloadOutlined, PictureOutlined } from '@ant-design/icons';
import { Button, Modal } from 'antd';
import { uploadFiles } from '../locations/api';
import './photos.css';

const formats = ['image/jpeg', 'image/png', 'image/webp'];
const MiB = 1024 * 1024;
const maxPhotos = 5;
type Photo = { key: number; file: File; id?: string };

function validationError(files: File[]) {
  if (files.length > maxPhotos) return '每次最多添加 5 张图片。';
  if (files.some(file => !formats.includes(file.type))) return '仅支持 JPEG、PNG 和 WebP 图片。';
  if (files.some(file => !file.size)) return '图片内容为空，请重新选择。';
  if (files.some(file => file.size > 50 * MiB)) return '单张图片不能超过 50 MiB。';
  if (files.reduce((size, file) => size + file.size, 0) > 100 * MiB) return '图片合计不能超过 100 MiB。';
  return '';
}

export function useReportPhotos() {
  const [photos, setPhotos] = useState<Photo[]>([]);
  const [error, setError] = useState('');
  const nextKey = useRef(0);

  function add(files: File[]) {
    const message = validationError([...photos.map(photo => photo.file), ...files]);
    setError(message);
    if (!message) setPhotos([...photos, ...files.map(file => ({ file, key: nextKey.current++ }))]);
  }

  function remove(key?: number) {
    setPhotos(key === undefined ? [] : photos.filter(photo => photo.key !== key));
    setError('');
  }

  // Upload only on submit. A rejected ticket or comment leaves its file IDs unbound and reusable.
  async function upload() {
    setError('');
    if (!photos.length) return [];
    const pending = photos.filter(photo => !photo.id);
    if (!pending.length) return photos.map(photo => photo.id!);
    try {
      const uploaded = await uploadFiles(pending.map(photo => photo.file));
      if (uploaded.length !== pending.length || uploaded.some(file => !file.id?.trim())) throw new Error();
      let index = 0;
      const ready = photos.map(photo => ({ ...photo, id: photo.id ?? uploaded[index++].id }));
      setPhotos(ready);
      return ready.map(photo => photo.id);
    } catch {
      setError('图片上传失败，请检查网络和图片内容。仅支持不超过 4000 万像素的图片。可重试或移除图片后提交文字。');
      return null;
    }
  }

  return { photos, error, add, remove, upload };
}

function Preview({ file }: { file: File }) {
  const image = useRef<HTMLImageElement>(null);
  useEffect(() => {
    const url = URL.createObjectURL(file);
    image.current!.src = url;
    return () => URL.revokeObjectURL(url);
  }, [file]);
  return <img ref={image} alt={file.name} width="72" height="72" />;
}

export function PhotoPicker({ selection, disabled }: {
  selection: ReturnType<typeof useReportPhotos>; disabled: boolean;
}) {
  const input = useRef<HTMLInputElement>(null);
  const { photos, error, add, remove } = selection;
  return (
    <fieldset className="report-photos" disabled={disabled} aria-label="现场图片（选填）">
      <input ref={input} type="file" multiple hidden accept={formats.join(',')} aria-label="选择现场图片"
        onChange={event => {
          add(Array.from(event.target.files ?? []));
          event.target.value = '';
        }} />
      <div>
        <Button htmlType="button" icon={<PictureOutlined aria-hidden />} disabled={disabled || photos.length >= maxPhotos}
          onClick={() => input.current?.click()}>添加图片{photos.length ? `（${photos.length}/5）` : ''}</Button>
        <small>选填 · JPEG、PNG、WebP，最多 5 张，单张 50 MiB，合计 100 MiB</small>
      </div>
      {photos.length > 0 && <ul aria-label="已选图片">
        {photos.map(({ file, key }) => (
          <li key={key}>
            <Preview file={file} />
            <button type="button" aria-label={`移除 ${file.name}`} onClick={() => remove(key)}><CloseOutlined aria-hidden /></button>
          </li>
        ))}
      </ul>}
      {error && <p className="form-error" role="alert">{error}</p>}
    </fieldset>
  );
}

// Load the original only after a user asks to see it. A single photo can be 50 MiB.
function PhotoDialog({ url, title, close }: { url: string; title: string; close: () => void }) {
  const [state, setState] = useState<'loading' | 'ready' | 'failed'>('loading');
  return (
    <Modal title={title} open centered footer={null} onCancel={close} width={780}>
      {state === 'loading' && <p role="status">正在加载图片…</p>}
      {state === 'failed'
        ? <p role="alert">无法查看这张图片，请确认登录状态或稍后重试。</p>
        : <img className="report-photo-full" hidden={state !== 'ready'} src={url} alt={title}
            onLoad={() => setState('ready')} onError={() => setState('failed')} />}
    </Modal>
  );
}

export function ReportPhotoLinks({ ticketId, fileIds, label }: { ticketId: string; fileIds: string[]; label: string }) {
  const [preview, setPreview] = useState<string>();
  if (!fileIds.length) return null;
  const url = (id: string) => `/api/v1/tickets/${encodeURIComponent(ticketId)}/attachments/${encodeURIComponent(id)}`;
  return (
    <>
      <ul className="report-photo-links" aria-label={label}>
        {fileIds.map((fileId, index) => (
          <li key={fileId}>
            <button type="button" onClick={() => setPreview(fileId)} aria-label={`预览图片 ${index + 1}`}>
              <PictureOutlined aria-hidden /> 图片 {index + 1}
            </button>
            <a href={url(fileId)} aria-label={`下载图片 ${index + 1}`} title="下载图片"><DownloadOutlined aria-hidden /></a>
          </li>
        ))}
      </ul>
      {preview && fileIds.includes(preview) && (
        <PhotoDialog url={url(preview)} title={`${label} · 图片 ${fileIds.indexOf(preview) + 1}`} close={() => setPreview(undefined)} />
      )}
    </>
  );
}
