import { render, screen } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import { AttachmentLinks } from './AttachmentLinks';

describe('维修图片附件', () => {
  it('renders nothing without attachments', () => {
    const { container } = render(<AttachmentLinks ticketId="ticket" fileIds={[]} />);
    expect(container).toBeEmptyDOMElement();
  });

  it('links attachments through the ticket-scoped download path', () => {
    render(<AttachmentLinks ticketId="ticket/1" fileIds={['file-1', 'file 2']} />);
    expect(screen.getByRole('link', { name: '图片 1' })).toHaveAttribute('href', '/api/v1/tickets/ticket%2F1/attachments/file-1');
    expect(screen.getByRole('link', { name: '图片 2' })).toHaveAttribute('href', '/api/v1/tickets/ticket%2F1/attachments/file%202');
  });
});
