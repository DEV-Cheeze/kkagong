import { localizedDate, onLanguageChange, setAttribute, setText, t } from './localization.js';
import { seoulClock } from './atmosphere.js';
import { attachFocusTasks } from './focus-tasks.js';
import { attachTaskDrag } from './task-drag.js';
import { attachTaskHistory, completionTime } from './task-history.js';
import { peelTaskPage } from './task-page-turn.js';
import { createTaskRow } from './task-row.js';
import { applyTaskOrder, createTaskStore, mergeTaskOrder, offsetTaskDate, taskDateFromStamp, taskNotebookKey } from './task-store.js';
import { createTodoApi } from './todo-api.js';
import { readGuest } from './guest-api.js';
import { createUuid } from './uuid.js';

const dateLabel = localizedDate({ timeZone: 'UTC', month: 'long', day: 'numeric', weekday: 'long' });
const longDateLabel = localizedDate({ timeZone: 'UTC', year: 'numeric', month: 'long', day: 'numeric', weekday: 'long' });
const shortDate = localizedDate({ timeZone: 'UTC', month: 'long', day: 'numeric' });
const motion = window.matchMedia('(prefers-reduced-motion: reduce)');

function labelDate(value, format = dateLabel) {
  return format.format(new Date(value + 'T00:00:00Z'));
}

function describeTime({ start, end }) {
  if (start && end) return start + '–' + end;
  if (start) return t('시작 {time}', { time: start });
  return end ? t('종료 {time}', { time: end }) : '';
}

export function attachTasks({ onOpen, announce, isGuest, onError }) {
  const get = id => document.getElementById(id);
  const anchor = get('task-anchor');
  const toggle = get('task-toggle');
  const flyout = get('task-flyout');
  const tabs = [...anchor.querySelectorAll('[data-page]')];
  const datePicker = get('task-date-picker');
  const pageWindow = get('task-page-window');
  const paper = get('task-paper');
  const sheet = get('task-sheet');
  const items = get('task-items');
  const currentCard = get('task-current-card');
  const currentItems = get('task-current-items');
  const currentEmpty = get('task-current-empty');
  const focusScreen = get('timer-focus-screen');
  const focusTask = get('focus-screen-task');
  const focusTaskTitle = get('focus-screen-task-title');
  const focusTaskFeedback = get('focus-screen-task-feedback');
  const focusTaskFeedbackText = get('focus-screen-task-feedback-text');
  const focusOrderError = get('focus-task-order-error');
  const add = get('task-add');
  const quickAdd = get('task-quick-add');
  const quickTitle = get('task-quick-title');
  const visibility = get('task-visibility');
  const shareLists = get('task-share-lists');
  const todayButton = get('task-today');
  const editor = get('task-editor');
  const form = get('task-form');
  const fields = {
    title: get('task-title-input'), date: get('task-planned-date'),
    start: get('task-start-time'), end: get('task-end-time')
  };
  const rowTemplate = get('task-row-template');
  const storage = createTaskStore();
  const remote = createTodoApi();
  let today = taskDateFromStamp(seoulClock().dateStamp);
  let date = today;
  let page = 'open';
  let state = storage.read(today);
  let pinned = false;
  let editId = '';
  let cancelPageTurn;
  let editorReturn;
  let selectedDate = false;
  let changing = false;
  let editorDate;
  let focusTaskFeedbackTimer;
  const historyRoot = get('task-history');
  const history = attachTaskHistory({
    root: historyRoot, today,
    makeRow: (task, historyDay) => makeRow(task, { historyDay }),
    load: day => isGuest() ? Promise.all([remote.completionMonth(day.slice(0, 7)), remote.completions(day)]) : null,
    onError
  });
  const canDrag = () => !changing;
  const taskDrag = attachTaskDrag(items, { moveTask, canStart: canDrag, scroller: sheet, currentCard, chooseTask });
  const renderFocusTasks = attachFocusTasks({
    async addTask(title) {
      refreshToday();
      if (!await change(() => saveTask({ title, date: today, start: '', end: '' }))) return false;
      render();
      announce('할 일을 추가했어요.');
      return true;
    },
    moveTask, canDrag,
    finishTask,
    chooseTask: (id, release) => chooseTask(id, release, { focusNotebook: false }),
    removeTask: id => removeTask(id, { focusNotebook: false })
  });

  function readLatest() {
    const local = storage.read(today);
    if (!isGuest()) { state = local; return; }
    const dates = [today, date];
    const activeId = remote.current?.id ?? local.activeId;
    state = {
      tasks: mergeTaskOrder([...local.tasks, ...remote.tasks(dates)], dates, activeId),
      activeId,
      isPublic: Boolean(remote.current && remote.sharing.shareCurrentTask),
      shareLists: remote.sharing.shareTodayTasks
    };
  }

  function writeLocal() {
    const local = storage.read(today);
    local.tasks = state.tasks.filter(task => !task.server);
    local.activeId = local.tasks.some(task => task.id === state.activeId) ? state.activeId : '';
    local.isPublic = Boolean(local.activeId && state.isPublic);
    local.shareLists = state.shareLists;
    storage.write();
  }

  async function loadServer({ paint = true, settings = false, dates = [today, date] } = {}) {
    if (!isGuest()) return;
    try {
      await remote.load(dates);
      if (settings && !changing) {
        const { guestSettings } = await readGuest();
        if (!changing) remote.setSharing(guestSettings);
      }
    } catch (error) { onError(error.message); }
    readLatest();
    if (paint) render();
    if (page === 'record') history.refresh();
  }

  async function change(operation, failed) {
    if (changing) return false;
    changing = true;
    readLatest();
    try {
      await operation();
      return true;
    } catch (error) {
      if (isGuest()) await loadServer();
      if (!failed) onError(error.message);
      failed?.(error);
      return false;
    } finally {
      changing = false;
    }
  }

  function activeTask() {
    return state.tasks.find(task => task.id === state.activeId && !task.done);
  }

  function setActive(id) {
    state.activeId = id;
    state.isPublic = false;
  }

  function clearFocusTaskFeedback() {
    clearTimeout(focusTaskFeedbackTimer);
    focusTaskFeedbackTimer = undefined;
    delete focusTaskFeedback.dataset.leaving;
    focusTaskFeedbackText.textContent = '';
  }

  function showFocusTaskFeedback() {
    clearFocusTaskFeedback();
    setText(focusTaskFeedbackText, '할 일을 완료했어요.');
    const timer = setTimeout(async () => {
      focusTaskFeedback.dataset.leaving = '';
      await Promise.allSettled(focusTaskFeedback.getAnimations().map(animation => animation.finished));
      if (focusTaskFeedbackTimer === timer) clearFocusTaskFeedback();
    }, 2000);
    focusTaskFeedbackTimer = timer;
  }

  function updateCurrentStrip() {
    const active = activeTask();
    const title = active?.title ?? '';
    const scope = state.isPublic ? '공개' : '비공개';
    get('current-task').hidden = !active;
    get('current-task-text').textContent = title;
    focusTask.hidden = !active;
    focusTaskTitle.textContent = title;
    if (active && focusTaskFeedbackTimer !== undefined) clearFocusTaskFeedback();
    setAttribute(get('current-task-scope'), 'aria-label', scope);
    get('current-task-scope-icon').setAttribute('href', state.isPublic ? '#unlock-glyph' : '#lock-glyph');
    shareLists.setAttribute('aria-pressed', String(state.shareLists));
    setText(get('task-share-status'), state.shareLists ? '공개' : '비공개');
    get('task-share-icon').setAttribute('href', state.shareLists ? '#unlock-glyph' : '#lock-glyph');
  }

  function saveLocalTaskOrder(ordered, plannedDate) {
    if (ordered.every(task => task.server)) return;
    readLatest();
    const local = new Map(state.tasks.filter(task => !task.server && task.date === plannedDate && !task.done
      && task.id !== state.activeId).map(task => [task.id, task]));
    const updated = [];
    let serverTasksBefore = 0;
    for (const task of ordered) {
      if (task.server) serverTasksBefore++;
      else if (local.has(task.id)) updated.push({ ...local.get(task.id), serverTasksBefore });
    }
    state.tasks = applyTaskOrder(state.tasks, updated);
    writeLocal();
  }

  async function moveTask(id, targetId, after) {
    let moved = false;
    if (changing) return;
    focusOrderError.hidden = true;
    const saved = await change(async () => {
      const task = state.tasks.find(item => item.id === id && !item.done && item.id !== state.activeId);
      if (!task) return;
      const plannedDate = task.date;
      const pending = state.tasks.filter(item => item.date === plannedDate && !item.done && item.id !== state.activeId);
      const ordered = pending.filter(item => item.id !== id);
      const target = ordered.findIndex(item => item.id === targetId);
      if (target < 0) return;
      ordered.splice(target + Number(after), 0, task);
      if (ordered.every((item, index) => item.id === pending[index].id)) return;

      const previousIds = pending.filter(item => item.server).map(item => item.id);
      const serverIds = ordered.filter(item => item.server).map(item => item.id);
      const serverChanged = serverIds.some((item, index) => item !== previousIds[index]);
      if (serverChanged) await remote.reorder(plannedDate, serverIds);
      saveLocalTaskOrder(ordered, plannedDate);
      if (serverChanged) await loadServer({ paint: false, dates: [today, date, plannedDate] });
      else readLatest();
      moved = true;
    }, error => {
      if (focusScreen.open) {
        setText(focusOrderError, error.message || '할 일 순서를 바꾸지 못했어요.');
        focusOrderError.hidden = false;
      } else onError(error.message);
    });
    if (!saved || !moved) return;
    render();
    announce('할 일 순서를 바꿨어요.');
  }

  focusScreen.addEventListener('close', () => { focusOrderError.hidden = true; });

  async function chooseTask(id, release = false, { focusNotebook = true } = {}) {
    readLatest();
    const task = state.tasks.find(item => item.id === id && !item.done);
    if (!task) return;
    if (release ? id === state.activeId : id !== state.activeId) {
      if (!await change(async () => {
        if (task.server || remote.current) await remote.select(task.server && !release ? task : null);
        setActive(release || task.server ? '' : id);
        writeLocal();
        if (isGuest()) await loadServer({ paint: false });
      })) return;
      announce(release ? '지금 할 일 표시를 해제했어요.' : '지금 할 일로 등록했어요.');
    }
    render();
    if (focusNotebook) sheet.querySelector('[data-task-id="' + CSS.escape(id) + '"] .task-pick')?.focus({ preventScroll: true });
  }

  async function finishTask(id, done, row) {
    readLatest();
    const task = state.tasks.find(item => item.id === id) ?? history.find(id);
    if (!task || task.done === done) {
      render();
      return;
    }
    const completedCurrent = done && state.activeId === id;
    if (!await change(async () => {
      if (task.server) {
        await remote.complete(task, done);
        await loadServer({ paint: false });
      } else {
        const saved = state.tasks.find(item => item.id === id);
        saved.done = done;
        saved.completedAt = done ? Date.now() : null;
        if (completedCurrent) setActive('');
        writeLocal();
      }
    })) { render(); return; }
    updateCurrentStrip();
    if (completedCurrent && focusScreen.open) showFocusTaskFeedback();
    const focused = row?.contains(document.activeElement);
    const refresh = () => {
      render();
      if (!focused) return;
      if (page === 'record') history.focusSelected();
      else {
        const control = sheet.querySelector('[data-task-id="' + CSS.escape(id) + '"] input');
        (control ?? add).focus({ preventScroll: true });
      }
    };
    if (!row || !done || motion.matches) {
      refresh();
    } else {
      row.classList.add('task-completing');
      row.inert = true;
      row.querySelector('.task-stamp').addEventListener('animationend', () => {
        if (row.isConnected) refresh();
      }, { once: true });
    }
    announce(done ? '할 일을 완료했어요.' : '미완료 할 일로 돌렸어요.');
  }

  focusTask.addEventListener('click', async () => {
    const task = activeTask();
    if (!task) return;
    const focused = document.activeElement === focusTask;
    await finishTask(task.id, true);
    if (focused && focusTask.hidden) get('focus-tasks-toggle').focus({ preventScroll: true });
  });

  async function removeTask(id, { focusNotebook = true } = {}) {
    readLatest();
    const task = state.tasks.find(item => item.id === id);
    if (!task || !await change(async () => {
      if (task.server) {
        await remote.remove(task);
        await loadServer({ paint: false });
      } else {
        state.tasks = state.tasks.filter(item => item.id !== id);
        if (state.activeId === id) setActive('');
        writeLocal();
      }
    })) return;
    render();
    if (focusNotebook) (page === 'open' ? add : sheet).focus({ preventScroll: true });
    announce('할 일을 삭제했어요.');
  }

  function makeRow(task, { selected = false, historyDay } = {}) {
    const row = createTaskRow(rowTemplate, task);
    const checkbox = row.querySelector('input');
    const time = row.querySelector('.task-times');
    const pick = row.querySelector('.task-pick');
    const edit = row.querySelector('.task-edit');
    const trash = row.querySelector('.task-trash');

    row.dataset.taskId = task.id;
    setAttribute(checkbox, 'aria-label', task.done ? '{task} 완료 취소' : '{task} 완료', { task: task.title });
    checkbox.addEventListener('change', () => finishTask(task.id, checkbox.checked, row));

    if (historyDay !== undefined) {
      row.classList.add('task-history-row');
      row.querySelector('.task-row-actions').hidden = true;
      if (task.date && task.date !== historyDay) {
        time.textContent = t('계획 {date}', { date: labelDate(task.date, task.date.slice(0, 4) === today.slice(0, 4) ? shortDate : longDateLabel) });
        time.hidden = false;
      }
      if (task.completedAt) {
        const clock = row.querySelector('.task-completed-time');
        clock.dateTime = new Date(task.completedAt).toISOString();
        clock.textContent = completionTime(task.completedAt);
        setAttribute(clock, 'aria-label', '완료 시각 {time}', { time: clock.textContent });
        clock.hidden = false;
      }
      return row;
    }
    const timeText = describeTime(task);
    time.textContent = selected && task.date && task.date !== date ? [labelDate(task.date, shortDate), timeText].filter(Boolean).join(' · ') : timeText;
    time.hidden = !time.textContent;

    if (!task.done && !selected) {
      taskDrag.bind(row, row.querySelector('.task-summary'));
    }
    pick.hidden = task.done;
    setText(pick, selected ? '해제' : '지금 하기');
    setAttribute(pick, 'aria-label', selected ? '{task} 지금 할 일 해제' : '{task} 지금 하기', { task: task.title });
    pick.addEventListener('click', () => chooseTask(task.id, selected));
    setAttribute(edit, 'aria-label', '{task} 수정', { task: task.title });
    setAttribute(edit, 'data-tooltip', '수정');
    edit.addEventListener('click', () => openEditor(task.id, edit));
    setAttribute(trash, 'aria-label', '{task} 삭제', { task: task.title });
    setAttribute(trash, 'data-tooltip', '삭제');
    trash.addEventListener('click', () => removeTask(task.id));
    return row;
  }

  function render() {
    taskDrag.cancel();
    const recording = page === 'record';
    const selectedTab = tabs.find(tab => tab.dataset.page === page);
    for (const tab of tabs) {
      tab.setAttribute('aria-selected', String(tab === selectedTab));
      tab.tabIndex = tab === selectedTab ? 0 : -1;
    }
    sheet.setAttribute('aria-labelledby', selectedTab.id);
    sheet.dataset.page = page;
    get('task-date-bar').hidden = recording;
    get('task-plans').hidden = recording;
    quickAdd.hidden = recording;
    historyRoot.hidden = !recording;
    if (recording) history.show(state.tasks, today);
    else renderPlans();
    const todayTasks = state.tasks.filter(task => task.date === today || task.id === state.activeId);
    renderFocusTasks(todayTasks, state.activeId);
    updateCurrentStrip();
  }

  function renderPlans() {
    const active = activeTask();
    const dated = state.tasks.filter(task => task.date === date);
    const pending = dated.filter(task => !task.done);
    const rows = pending.filter(task => task.id !== active?.id);
    const completed = dated.filter(task => task.done)
      .sort((a, b) => (b.completedAt ?? 0) - (a.completedAt ?? 0));
    const caption = get('task-date');
    caption.dateTime = date;
    const dateText = labelDate(date, date.slice(0, 4) === today.slice(0, 4) ? dateLabel : longDateLabel);
    caption.textContent = date === today ? t('오늘 · {date}', { date: dateText }) : dateText;
    datePicker.value = date;
    todayButton.dataset.tooltip = t('오늘 {date}', { date: labelDate(today, shortDate) });
    todayButton.hidden = date === today;
    get('task-prev-date').disabled = !offsetTaskDate(date, -1);
    get('task-next-date').disabled = !offsetTaskDate(date, 1);

    currentEmpty.hidden = Boolean(active);
    currentItems.hidden = !active;
    currentItems.replaceChildren(...(active ? [makeRow(active, { selected: true })] : []));
    visibility.hidden = !active;
    visibility.setAttribute('aria-pressed', String(state.isPublic));
    setText(get('task-visibility-text'), state.isPublic ? '공개' : '비공개');
    get('task-visibility-icon').setAttribute('href', state.isPublic ? '#unlock-glyph' : '#lock-glyph');
    setText(get('task-count'), '{count}개', { count: pending.length });
    get('task-list-summary').hidden = pending.length === 0;
    items.replaceChildren(...rows.map(task => makeRow(task)));
    const empty = get('task-empty');
    empty.hidden = rows.length > 0;
    setText(empty, date === today && !active && !completed.length
      ? '할 일을 적어 보세요.' : '이 날짜에 남은 할 일이 없어요.');
    get('task-completed').hidden = completed.length === 0;
    setText(get('task-completed-count'), '{count}개', { count: completed.length });
    get('task-completed-items').replaceChildren(...completed.map(task => makeRow(task)));
  }

  function turnPage(nextDate, nextPage) {
    if (!nextDate || (date === nextDate && page === nextPage)) return;
    cancelPageTurn?.();
    const switchPaper = () => {
      date = nextDate;
      page = nextPage;
      readLatest();
      render();
      loadServer();
      sheet.scrollTop = 0;
    };
    if (motion.matches || flyout.inert) {
      cancelPageTurn = null;
      switchPaper();
    } else {
      cancelPageTurn = peelTaskPage(pageWindow, paper, switchPaper);
    }
  }

  function refreshToday() {
    const next = taskDateFromStamp(seoulClock().dateStamp);
    if (next === today) return;
    if (!selectedDate && date === today && !state.tasks.some(task => task.date === today && !task.done)) date = next;
    today = next;
    readLatest();
    render();
    loadServer();
  }

  function openEditor(id, returnTo) {
    readLatest();
    const task = state.tasks.find(item => item.id === id);
    if (id && !task) return;
    editorReturn = returnTo;
    editId = task?.id ?? '';
    pinned = true;
    setText(get('task-editor-heading'), task ? '할 일 수정' : '할 일 추가');
    fields.title.value = task?.title ?? quickTitle.value;
    fields.title.setCustomValidity('');
    editorDate = task?.date || date;
    fields.date.value = editorDate;
    fields.start.value = task?.start ?? '';
    fields.end.value = task?.end ?? '';
    editor.showModal();
    fields.title.focus();
  }

  async function saveTask(changes, task) {
    const representable = changes.date >= today && changes.title.length <= 60 && (!changes.end || changes.start);
    if (task?.server || (!task && isGuest() && representable)) {
      await remote.save(changes, task);
      await loadServer({ paint: false });
      return;
    }
    if (task) Object.assign(state.tasks.find(item => item.id === task.id), changes);
    else state.tasks.push({ id: createUuid(), ...changes, done: false });
    writeLocal();
  }

  form.addEventListener('submit', async event => {
    event.preventDefault();
    const title = fields.title.value.trim();
    if (!title) {
      fields.title.setCustomValidity(t('제목을 입력해 주세요.'));
      fields.title.reportValidity();
      return;
    }
    const planned = offsetTaskDate(fields.date.value, 0);
    if (!planned) return;
    readLatest();
    const task = state.tasks.find(item => item.id === editId);
    if (editId && !task) {
      editor.close();
      render();
      announce('다른 창에서 삭제된 할 일이에요.');
      return;
    }
    const next = task?.server && !task.date && planned === editorDate ? '' : planned;
    const accepted = await change(() => saveTask({ title, date: next, start: fields.start.value, end: fields.end.value }, task), error => {
      fields.title.setCustomValidity(error.message || '할 일을 저장하지 못했어요.');
      fields.title.reportValidity();
    });
    if (!accepted) return;
    if (!task) quickTitle.value = '';
    editor.close();
    if (date === planned) render();
    else turnPage(planned, 'open');
    announce(task ? '할 일을 수정했어요.' : '할 일을 추가했어요.');
  });
  form.addEventListener('input', () => fields.title.setCustomValidity(''));
  for (const button of editor.querySelectorAll('[data-close-editor]')) button.addEventListener('click', () => editor.close());
  editor.addEventListener('close', () => {
    (editorReturn?.isConnected && !editorReturn.closest('[hidden]') ? editorReturn : quickAdd.hidden ? sheet : add).focus({ preventScroll: true });
  });

  for (const [index, tab] of tabs.entries()) {
    tab.addEventListener('click', () => turnPage(date, tab.dataset.page));
    tab.addEventListener('keydown', event => {
      const directions = { ArrowUp: index - 1, ArrowDown: index + 1, Home: 0, End: tabs.length - 1 };
      if (!Object.hasOwn(directions, event.key)) return;
      event.preventDefault();
      const selected = tabs[(directions[event.key] + tabs.length) % tabs.length];
      turnPage(date, selected.dataset.page);
      selected.focus();
    });
  }
  const moveDate = days => {
    selectedDate = true;
    turnPage(offsetTaskDate(date, days), page);
  };
  get('task-prev-date').addEventListener('click', () => moveDate(-1));
  get('task-next-date').addEventListener('click', () => moveDate(1));
  todayButton.addEventListener('click', () => {
    selectedDate = false;
    turnPage(today, page);
    datePicker.focus({ preventScroll: true });
  });
  datePicker.addEventListener('change', () => {
    selectedDate = true;
    turnPage(offsetTaskDate(datePicker.value, 0), page);
  });
  datePicker.addEventListener('click', event => {
    if (!datePicker.showPicker) return;
    try {
      datePicker.showPicker();
      event.preventDefault();
    } catch {
      // The native date field can still handle the click.
    }
  });
  quickAdd.addEventListener('submit', event => {
    event.preventDefault();
    openEditor('', add);
  });
  visibility.addEventListener('click', async () => {
    readLatest();
    const task = activeTask();
    if (!task) return;
    if (isGuest() && !task.server) {
      onError('이 브라우저에 저장한 할 일은 손님 공책에 표시할 수 없어요.');
      return;
    }
    if (!await change(async () => {
      if (task.server) {
        await remote.share({ shareCurrentTask: !state.isPublic });
        readLatest();
      } else {
        state.isPublic = !state.isPublic;
        writeLocal();
      }
    })) return;
    render();
    announce(state.isPublic ? '공개로 표시했어요.' : '비공개로 표시했어요.');
  });
  shareLists.addEventListener('click', async () => {
    if (!await change(async () => {
      if (isGuest()) {
        await remote.share({ shareTodayTasks: !state.shareLists });
        readLatest();
      } else {
        state.shareLists = !state.shareLists;
        writeLocal();
      }
    })) return;
    updateCurrentStrip();
    announce(state.shareLists ? '손님 공책에 오늘의 할 일 목록을 공개했어요.' : '오늘의 할 일 목록을 비공개로 바꿨어요.');
  });

  function open() {
    refreshToday();
    if (!flyout.inert) return;
    onOpen();
    flyout.inert = false;
    anchor.dataset.open = '';
    toggle.setAttribute('aria-expanded', 'true');
    if (!changing) loadServer();
  }

  function close(returnFocus = false) {
    if (flyout.inert) return;
    taskDrag.cancel();
    cancelPageTurn?.();
    cancelPageTurn = null;
    pinned = false;
    flyout.inert = true;
    delete anchor.dataset.open;
    toggle.setAttribute('aria-expanded', 'false');
    if (returnFocus) toggle.focus();
  }

  toggle.addEventListener('click', event => {
    if (pinned) {
      close();
      return;
    }
    pinned = true;
    open();
    if (event.detail === 0) tabs.find(tab => tab.dataset.page === page).focus();
  });
  anchor.addEventListener('pointerenter', event => {
    if (event.pointerType === 'mouse') open();
  });
  anchor.addEventListener('pointerleave', () => {
    if (!taskDrag.active && !pinned && !flyout.contains(document.activeElement)) close();
  });
  anchor.addEventListener('focusout', event => {
    if (!taskDrag.active && !pinned && !anchor.contains(event.relatedTarget) && !anchor.matches(':hover')) close();
  });
  document.addEventListener('pointerdown', event => {
    if (editor.open) return;
    if (!anchor.contains(event.target)) close();
  });
  window.addEventListener('storage', event => {
    if (event.key !== taskNotebookKey) return;
    readLatest();
    render();
  });
  document.addEventListener('visibilitychange', () => {
    if (document.hidden) return;
    refreshToday();
    if (!changing) loadServer({ settings: true });
  });
  onLanguageChange(render);
  setInterval(refreshToday, 30_000);
  render();
  return {
    close, isOpen: () => !flyout.inert, currentTitle: () => activeTask()?.title ?? '',
    publicTitle: () => state.isPublic ? activeTask()?.title ?? '' : '',
    connect(settings) { remote.setSharing(settings); loadServer(); }
  };
}
