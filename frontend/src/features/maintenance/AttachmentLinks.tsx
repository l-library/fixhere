export function AttachmentLinks({ ticketId, fileIds }: { ticketId: string; fileIds: string[] }) {
  if (!fileIds.length) return null;
  return <ul className="attachment-links" aria-label="维修图片附件">
    {fileIds.map((fileId, index) => <li key={fileId}>
      <a href={`/api/v1/tickets/${encodeURIComponent(ticketId)}/attachments/${encodeURIComponent(fileId)}`}>图片 {index + 1}</a>
    </li>)}
  </ul>;
}
