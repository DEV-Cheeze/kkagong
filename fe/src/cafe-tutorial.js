import { onLanguageChange, setText } from './localization.js';

const storageKey = 'sweetsants-cafe-tutorial-v1';
const steps = [
  {
    targets: ['view-toggle'], title: '시점 전환',
    message: '시점 버튼이나 단축키 1(3인칭), 2(1인칭)로 시점을 바꿀 수 있어요.'
  },
  {
    targets: ['dock-start'], title: '포모도로 타이머',
    message: '재생 버튼을 눌러 포모도로 타이머를 시작해 보세요.'
  },
  {
    targets: ['open-timer'], title: '타이머 설정',
    message: '공책을 펼치면 집중·휴식 시간과 타이머 소리를 설정할 수 있어요.'
  },
  {
    targets: ['task-toggle'], title: '오늘 할 일',
    message: '오늘의 할 일을 정하고 차근차근 실천할 계획을 세워보세요.'
  },
  {
    targets: ['outside-toggle', 'room-audio-toggle'], title: '시간·날씨와 음악',
    message: '날씨와 음악 버튼에서 원하는 환경을 설정해 더 집중할 수 있는 분위기로 바꿔보세요.'
  },
  {
    targets: [], title: '커피 다시 주문하기',
    message: '카운터 메뉴판을 누르면 커피를 다시 주문할 수 있어요. 집중을 시작하면 커피를 자동으로 마셔요.'
  }
];
const margin = 12;
const gap = 14;

export function attachCafeTutorial({ inMyRoom, trackMenuBoard }) {
  const get = id => document.getElementById(id);
  const dialog = get('cafe-tutorial');
  const card = dialog.querySelector('.tutorial-card');
  const highlight = dialog.querySelector('.tutorial-highlight');
  const title = get('tutorial-title');
  const message = get('tutorial-message');
  const progress = get('tutorial-step');
  const previous = get('tutorial-previous');
  const next = get('tutorial-next');
  const layoutObserver = new ResizeObserver(place);
  let index = 0;
  let complete = false;
  let board;

  const lastStep = () => index === steps.length - 1;
  const useCafeLink = () => lastStep() && inMyRoom();

  function writeStep() {
    const step = steps[index];
    setText(title, step.title);
    setText(message, useCafeLink()
      ? '카페로 이동하면 카운터 메뉴판에서 커피를 다시 주문할 수 있어요. 집중을 시작하면 커피를 자동으로 마셔요.'
      : step.message);
    progress.textContent = `${index + 1} / ${steps.length}`;
    setText(next, lastStep() ? '완료' : '다음');
    if (index === 0 && previous === document.activeElement) next.focus({ preventScroll: true });
    previous.disabled = index === 0;
  }

  function targetBounds(width, height) {
    const ids = useCafeLink() ? ['space-previous'] : steps[index].targets;
    const rects = board ? [board] : ids.map(id => get(id).getBoundingClientRect());
    const visible = rects.filter(rect => rect.width > 0 && rect.height > 0);
    if (!visible.length) return null;
    const padding = 5;
    return {
      left: Math.max(3, Math.min(...visible.map(rect => rect.left)) - padding),
      top: Math.max(3, Math.min(...visible.map(rect => rect.top)) - padding),
      right: Math.min(width - 3, Math.max(...visible.map(rect => rect.right)) + padding),
      bottom: Math.min(height - 3, Math.max(...visible.map(rect => rect.bottom)) + padding)
    };
  }

  function place() {
    if (!dialog.open) return;
    const { clientWidth: width, clientHeight: height } = dialog;
    const { offsetWidth: cardWidth, offsetHeight: cardHeight } = card;
    const maxLeft = Math.max(margin, width - cardWidth - margin);
    const maxTop = Math.max(margin, height - cardHeight - margin);
    const bounds = targetBounds(width, height);
    let x = (width - cardWidth) / 2;
    let y = (height - cardHeight) / 2;
    highlight.hidden = !bounds;
    if (bounds) {
      const { left, top, right, bottom } = bounds;
      highlight.style.left = `${left}px`;
      highlight.style.top = `${top}px`;
      highlight.style.width = `${right - left}px`;
      highlight.style.height = `${bottom - top}px`;

      const alignedX = Math.max(margin, Math.min(maxLeft, (left + right - cardWidth) / 2));
      const alignedY = Math.max(margin, Math.min(maxTop, (top + bottom - cardHeight) / 2));
      const choices = [
        [alignedX, bottom + gap], [alignedX, top - gap - cardHeight],
        [right + gap, alignedY], [left - gap - cardWidth, alignedY]
      ];
      [x, y] = choices.find(([x, y]) => x >= margin && x <= maxLeft && y >= margin && y <= maxTop)
        ?? [alignedX, top + bottom < height ? maxTop : margin];
    }
    card.style.left = `${Math.max(margin, Math.round(x))}px`;
    card.style.top = `${Math.max(margin, Math.round(y))}px`;
  }

  function showStep(step) {
    index = step;
    board = null;
    writeStep();
    trackMenuBoard(lastStep() && !useCafeLink() ? rect => {
      if (board && board.x === rect.x && board.y === rect.y && board.width === rect.width && board.height === rect.height) return;
      board = rect;
      place();
    } : null);
    place();
  }

  function finish() {
    complete = true;
    try { localStorage.setItem(storageKey, 'done'); }
    catch { /* Keep this visit dismissed if storage is unavailable. */ }
    dialog.close();
  }

  get('tutorial-skip').addEventListener('click', finish);
  previous.addEventListener('click', () => showStep(index - 1));
  next.addEventListener('click', () => {
    if (lastStep()) finish();
    else showStep(index + 1);
  });
  dialog.addEventListener('cancel', event => {
    event.preventDefault();
    finish();
  });
  dialog.addEventListener('close', () => {
    if (dialog.open) return;
    layoutObserver.disconnect();
    trackMenuBoard(null);
  });
  onLanguageChange(() => {
    if (!dialog.open) return;
    writeStep();
    place();
  });

  return {
    start() {
      if (complete || document.querySelector('dialog[open]')) return false;
      try { complete = localStorage.getItem(storageKey) === 'done'; }
      catch { /* Show the tour when storage is unavailable. */ }
      if (complete) return false;
      showStep(0);
      dialog.showModal();
      place();
      layoutObserver.observe(dialog);
      layoutObserver.observe(card);
      return true;
    },
    pause() { if (dialog.open) dialog.close(); }
  };
}
