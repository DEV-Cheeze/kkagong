import { setText, t } from './localization.js';
import { api } from './api.js';

const maxFileBytes = 5 * 1024 * 1024;

function textError(value, max, emptyMessage, tooLongMessage) {
  if (!value) return emptyMessage;
  return Array.from(value).length > max ? tooLongMessage : '';
}

function attachmentError(files) {
  if (files.length > 3) return '이미지는 최대 3개까지 첨부할 수 있어요.';
  if (files.some(file => file.size === 0 || !/\.(png|jpe?g)$/i.test(file.name))) {
    return 'PNG, JPG, JPEG 이미지를 첨부해 주세요.';
  }
  return files.some(file => file.size > maxFileBytes) ? '첨부 파일은 각각 5 MiB 이하여야 해요.' : '';
}

function validate(input, error) {
  input.setCustomValidity(t(error));
  return input.reportValidity();
}

export function attachInquiry({ onOpen, onClose }) {
  const get = id => document.getElementById(id);
  const dialog = get('inquiry-dialog');
  const form = get('inquiry-form');
  const fields = get('inquiry-fields');
  const title = get('inquiry-title');
  const message = get('inquiry-message');
  const attachments = get('inquiry-attachments');
  const feedback = get('inquiry-feedback');
  const submit = get('inquiry-send');
  const close = get('inquiry-close');

  function showFeedback(text) {
    setText(feedback, text);
    feedback.hidden = !text;
  }

  get('open-inquiry').addEventListener('click', () => {
    if (document.querySelector('dialog[open]')) return;
    showFeedback('');
    fields.hidden = submit.hidden = false;
    setText(close, '취소');
    onOpen();
    dialog.showModal();
    title.focus();
  });
  dialog.addEventListener('close', onClose);
  dialog.addEventListener('cancel', event => {
    if (submit.disabled) event.preventDefault();
  });
  close.addEventListener('click', () => dialog.close());
  for (const input of [title, message]) input.addEventListener('input', () => input.setCustomValidity(''));
  attachments.addEventListener('change', () => validate(attachments, attachmentError([...attachments.files])));

  form.addEventListener('submit', async event => {
    event.preventDefault();
    if (submit.disabled || submit.hidden) return;
    const subject = title.value.trim();
    const content = message.value.trim();
    const files = [...attachments.files];
    if (!validate(title, textError(subject, 80, '문의 제목을 입력해 주세요.', '문의 제목은 80자 이하여야 해요.'))
      || !validate(message, textError(content, 3000, '문의 내용을 입력해 주세요.', '문의 내용은 3,000자 이하여야 해요.'))
      || !validate(attachments, attachmentError(files))) return;

    submit.disabled = close.disabled = attachments.disabled = title.readOnly = message.readOnly = true;
    showFeedback('문의를 보내는 중이에요.');
    try {
      const body = new FormData();
      body.set('title', subject);
      body.set('body', content);
      for (const file of files) body.append('attachments', file);
      await api('/inquiries', { method: 'POST', body, timeoutMs: 120_000 });
      form.reset();
      fields.hidden = submit.hidden = true;
      setText(close, '닫기');
      showFeedback('문의가 접수됐어요.');
    } catch (error) {
      showFeedback(error.status === 401 ? '로그인한 뒤 문의를 보내 주세요.'
        : error.message || '문의가 전송되지 않았어요. 다시 시도해 주세요.');
    } finally {
      submit.disabled = close.disabled = attachments.disabled = title.readOnly = message.readOnly = false;
      if (submit.hidden) close.focus();
    }
  });
}
