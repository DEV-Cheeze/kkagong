import { onLanguageChange, seatLabel, setText, t } from './localization.js';
const feedbackByStatus = {
  sent: '신고가 접수됐어요.',
  pending: '신고를 보내는 중이에요.',
  'guest-left': '이 손님이 카페에서 나갔어요. 다른 손님을 선택해 주세요.',
  invalid: '신고 대상, 사유와 내용을 확인해 주세요.',
  offline: '카페에 다시 연결되면 신고할 수 있어요.',
  unavailable: '신고 접수를 확인하지 못했어요. 잠시 후 다시 보내 주세요.'
};

export function attachReports({ seatName, submit, onOpen, onPickingChange, onClose }) {
  const get = id => document.getElementById(id);
  const toggle = get('report-toggle');
  const picker = get('report-picker');
  const pickerMessage = get('report-picker-message');
  const dialog = get('report-dialog');
  const form = get('report-form');
  const targetName = get('report-target-name');
  const targetSeat = get('report-target-seat');
  const changeTarget = get('report-change-target');
  const reason = get('report-reason');
  const description = get('report-description');
  const feedback = get('report-feedback');
  const count = get('report-count');
  const send = get('report-send');
  const done = get('report-done');
  const closeButton = get('report-close');
  const isPicking = () => !picker.hidden;
  let members = new Map();
  let connected = false;
  let mapFlow = false;
  let recipient;
  let sending = false;
  let submitted = false;
  let opener = toggle;

  function showFeedback(result) {
    setText(feedback, result ? feedbackByStatus[result] ?? feedbackByStatus.unavailable : '');
    feedback.dataset.result = result;
  }

  function recipientStatus() {
    if (!connected) return 'offline';
    return members.has(recipient?.id) ? '' : 'guest-left';
  }

  function renderControls() {
    const locked = sending || submitted;
    reason.disabled = description.disabled = locked;
    const text = description.value;
    send.disabled = locked || Boolean(recipientStatus()) || !reason.value || !text.trim() || text.length > description.maxLength;
    send.hidden = submitted;
    done.hidden = !submitted;
    closeButton.disabled = changeTarget.disabled = sending;
    changeTarget.hidden = !mapFlow || submitted;
    count.textContent = text.length + ' / ' + description.maxLength;
    form.setAttribute('aria-busy', String(sending));
  }

  function renderRecipient() {
    recipient = members.get(recipient?.id) ?? recipient;
    if (recipient) targetName.textContent = recipient.nickname;
    else setText(targetName, '선택한 손님을 확인할 수 없어요');
    const seat = recipient ? seatName(recipient.seat) : '';
    targetSeat.textContent = seatLabel(seat);
    targetSeat.hidden = !seat;
  }

  onLanguageChange(() => { if (dialog.open) renderRecipient(); });

  function refreshPicker() {
    if (!isPicking()) return;
    const message = !connected ? '카페 연결을 확인하고 있어요.'
      : members.size ? '카페 지도에서 다른 손님을 선택하세요.' : '지금 선택할 수 있는 손님이 없어요.';
    if (pickerMessage.textContent !== t(message)) setText(pickerMessage, message);
  }

  function setMembers(guests, online) {
    const previousStatus = recipientStatus();
    members = new Map(guests.map(guest => [guest.id, guest]));
    connected = online;
    refreshPicker();
    if (!dialog.open || sending || submitted) return;
    renderRecipient();
    const status = recipientStatus();
    if (previousStatus !== status) showFeedback(status);
    renderControls();
  }

  function setPicking(active) {
    if (active === isPicking()) return;
    picker.hidden = !active;
    refreshPicker();
    onPickingChange(active);
  }

  function reset() {
    form.reset();
    recipient = undefined;
    submitted = false;
    showFeedback('');
  }

  function beginPicking() {
    if (sending) return;
    if (!mapFlow) {
      onOpen();
      opener = toggle;
      reset();
      mapFlow = true;
      toggle.setAttribute('aria-expanded', 'true');
    }
    setPicking(true);
    if (dialog.open) dialog.close();
    get('report-picker-heading').focus({ preventScroll: true });
  }

  function showForm(guest) {
    recipient = guest;
    renderRecipient();
    showFeedback(recipientStatus());
    renderControls();
    dialog.showModal();
    get('report-heading').focus();
  }

  function select(guestId) {
    const guest = members.get(guestId);
    if (!isPicking() || !guest || !connected || dialog.open) return;
    setPicking(false);
    showForm(guest);
  }

  function open(guestId, trigger = toggle) {
    if (dialog.open || isPicking()) return;
    onOpen();
    opener = trigger;
    reset();
    showForm(members.get(guestId));
  }

  function finish(restoreFocus = true) {
    mapFlow = false;
    toggle.setAttribute('aria-expanded', 'false');
    onClose();
    if (!restoreFocus) return;
    const fallback = opener.closest('dialog[open]')?.querySelector('button:not(:disabled)') ?? toggle;
    (opener.isConnected && !opener.disabled ? opener : fallback).focus({ preventScroll: true });
  }

  function cancelPicking(restoreFocus = true) {
    if (!isPicking()) return false;
    setPicking(false);
    finish(restoreFocus);
    return true;
  }

  toggle.addEventListener('click', () => {
    if (!cancelPicking() && !dialog.open) beginPicking();
  });
  get('report-cancel-pick').addEventListener('click', () => cancelPicking());
  changeTarget.addEventListener('click', beginPicking);
  closeButton.addEventListener('click', () => dialog.close());
  done.addEventListener('click', () => dialog.close());
  dialog.addEventListener('cancel', event => {
    if (sending) event.preventDefault();
  });
  dialog.addEventListener('close', () => {
    if (!isPicking() && !dialog.open) finish();
  });

  const edit = () => {
    showFeedback(recipientStatus());
    renderControls();
  };
  reason.addEventListener('change', edit);
  description.addEventListener('input', edit);
  form.addEventListener('submit', async event => {
    event.preventDefault();
    if (send.disabled) return;
    const target = recipient.id;
    const report = { target, reason: reason.value, description: description.value.trim() };
    sending = true;
    showFeedback('pending');
    renderControls();
    let result;
    try {
      result = await submit(report);
    } catch {
      result = 'unavailable';
    }
    sending = false;
    submitted = result === 'sent';
    if (result === 'guest-left') members.delete(target);
    showFeedback(result);
    renderControls();
    if (submitted) done.focus();
  });

  return { setMembers, open, isPicking, select, cancelPicking };
}
