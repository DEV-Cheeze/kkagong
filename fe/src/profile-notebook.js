import { localizedDate, onLanguageChange, setAttribute, t } from './localization.js';
import { formatClock, seoulClock } from './atmosphere.js';
import { focusDay } from './focus-history.js';
import { statusLabels } from './guest-notebook.js';
import { attachFocusCalendar, attachFocusHeatmap, focusDateLabel, focusLabel, focusMonth } from './profile-focus-calendar.js';
import { paintFocusBadge } from './profile-focus-badge.js';
import { countFocusStreak, paintStreakBadge } from './profile-streak-badge.js';
import { copyProfilePage, curlProfilePage } from './profile-page-turn.js';
import { taskDateFromStamp } from './task-store.js';

const daysPerPage = 7;
const scaleSteps = [1, 2, 5, 10, 15, 30, 60, 120, 300, 600, 900, 1800, 3600, 7200, 10800, 14400, 21600, 28800];
const joinDate = localizedDate({ timeZone: 'Asia/Seoul', month: 'short', day: 'numeric' });

function rangeLabel(day, year = false) {
  const [yearLabel, month, date] = taskDateFromStamp(day).split('-');
  return (year ? yearLabel + '.' : '') + Number(month) + '/' + Number(date);
}

function periodEnd(today, day) {
  return today - Math.floor((today - Math.min(day ?? today, today)) / daysPerPage) * daysPerPage;
}

export function attachProfileNotebook({ getProfile, getFocus, paintAvatar, propPicker, onOpen }) {
  const get = id => document.getElementById(id);
  const toggle = get('self-profile-toggle');
  const dialog = get('self-notebook');
  const sheet = dialog.querySelector('.profile-sheet');
  const pages = dialog.querySelector('.profile-pages');
  const profilePage = dialog.querySelector('.profile-info');
  const motion = window.matchMedia('(prefers-reduced-motion: reduce)');
  const narrow = window.matchMedia('(max-width: 620px)');
  const name = get('self-name');
  const socialBadge = get('self-social-badge');
  const focusBadge = get('self-focus-badge');
  const streakBadge = get('self-streak-badge');
  const portrait = get('self-portrait');
  const activity = get('self-activity');
  const activityLabel = get('self-activity-label');
  const joined = get('self-joined');
  const index = get('self-history-toggle');
  const historyPage = get('self-focus-page');
  const historyHeading = get('self-focus-heading');
  const calendarPage = get('self-calendar-page');
  const propsPage = get('self-props-page');
  const propsToggle = get('self-props-toggle');
  const propsHeading = get('prop-preview-heading');
  const calendarToggle = get('focus-calendar-toggle');
  const previous = get('focus-period-prev');
  const next = get('focus-period-next');
  const selectedDate = get('focus-selected-day');
  const changeLabel = get('focus-selected-change');
  const chart = get('focus-chart');
  const chartModes = historyPage.querySelectorAll('[data-focus-chart]');
  const scale = [...get('focus-chart-scale').children];
  const line = get('focus-chart-line');
  let selectedDay;
  let avatarKey = '';
  let tick;
  let cancelTurn;
  let finishTurn;

  dialog.querySelector('.guest-binding').append(...Array.from({ length: 14 }, () => document.createElement('i')));
  const days = Array.from({ length: daysPerPage }, () => {
    const button = document.createElement('button');
    button.type = 'button';
    button.className = 'profile-day';
    const track = document.createElement('span');
    track.className = 'profile-bar';
    track.setAttribute('aria-hidden', 'true');
    track.append(document.createElement('i'));
    const date = document.createElement('span');
    date.className = 'profile-day-label';
    button.append(track, date);
    button.addEventListener('click', () => selectDay(Number(button.dataset.day)));
    return { button, date };
  });
  get('focus-chart-days').append(...days.map(({ button }) => button));

  function openHeatmapDay(day) {
    selectedDay = day;
    if (dialog.hasAttribute('data-spread')) {
      refresh();
      historyHeading.focus();
    } else {
      turnHistory(true, historyHeading);
    }
  }
  const paintHeatmap = attachFocusHeatmap(get('self-focus-heatmap'), get('self-heatmap-label'), openHeatmapDay);
  const paintPreviousHeatmap = attachFocusHeatmap(get('self-prev-focus-heatmap'), get('self-prev-heatmap-label'), openHeatmapDay);
  const monthTotal = get('self-month-total');
  const monthStreakBadge = get('self-month-streak-badge');
  const calendar = attachFocusCalendar(calendarPage, { getFocus, onSelect: selectDay });

  function selectDay(day) {
    selectedDay = day;
    refresh();
  }

  function showPage(page, visible) {
    page.inert = !visible;
    page.setAttribute('aria-hidden', String(!visible));
  }

  function setPages(state) {
    const dates = state === 'calendar';
    const history = state === 'history' || dates;
    const props = state === 'props';
    dialog.toggleAttribute('data-spread', history || props);
    dialog.toggleAttribute('data-calendar', dates);
    dialog.toggleAttribute('data-props', props);
    showPage(profilePage, !props && !dates && (!history || !narrow.matches));
    showPage(historyPage, history);
    showPage(calendarPage, dates);
    showPage(propsPage, props);
    index.setAttribute('aria-expanded', String(history));
    setAttribute(index, 'aria-label', history ? '집중 기록 접기' : '집중 기록 펼치기');
    calendarToggle.setAttribute('aria-expanded', String(dates));
    setAttribute(calendarToggle, 'aria-label', dates ? '집중 기록 달력 접기' : '집중 기록 달력 열기');
    propsToggle.setAttribute('aria-expanded', String(props));
    if (props) propPicker.open();
    else propPicker.close();
  }

  function animateTurn(animate, moving, opening, then) {
    const kind = moving === calendarPage ? 'calendar' : moving === propsPage ? 'props' : 'history';
    const lockPages = kind !== 'history' || !opening;
    finishTurn = () => {
      cancelTurn = null;
      dialog.removeAttribute('data-turning');
      if (lockPages) pages.inert = false;
      moving.inert = !opening;
      if (dialog.open) then();
    };
    cancelTurn = animate(finishTurn);
    if (cancelTurn) {
      dialog.dataset.turning = kind === 'props' && !opening ? 'props-closing' : kind;
      if (lockPages) pages.inert = true;
      moving.inert = true;
    } else {
      finishTurn();
    }
  }

  function settleTurn() {
    if (!cancelTurn) return;
    cancelTurn();
    finishTurn();
  }

  function closedBookWidth() {
    const width = sheet.style.width;
    sheet.style.width = 'var(--closed-page)';
    const closedWidth = sheet.getBoundingClientRect().width;
    sheet.style.width = width;
    return closedWidth;
  }

  function copyLeftPage() {
    if (dialog.hasAttribute('data-props')) {
      propPicker.redrawPreview();
      return copyProfilePage(propsPage.firstElementChild);
    }
    return copyProfilePage(dialog.hasAttribute('data-calendar') ? historyPage.firstElementChild : profilePage);
  }

  function turnHistory(opening, focusTarget = index) {
    const animate = !motion.matches && !narrow.matches;
    const fromProps = dialog.hasAttribute('data-props');
    const leftPage = dialog.hasAttribute('data-calendar') ? historyPage.firstElementChild : profilePage;
    const previousPage = animate && (!opening || fromProps)
      ? copyProfilePage(fromProps ? propsPage.lastElementChild : leftPage) : null;
    const previousLeft = animate && fromProps ? copyLeftPage() : null;
    const closedWidth = closedBookWidth();
    const changePage = () => {
      setPages(opening ? 'history' : 'profile');
      refresh();
    };
    if (opening || !previousPage) changePage();
    animateTurn(done => animate ? curlProfilePage(sheet, historyPage.getBoundingClientRect().width, closedWidth,
      opening, done, { previousPage, previousLeft, fixedSpread: fromProps }) : null, historyPage, opening, () => {
      if (!opening && previousPage) changePage();
      focusTarget.focus({ preventScroll: true });
    });
  }

  function turnProps(opening) {
    const animate = !motion.matches && !narrow.matches;
    const fixedSpread = opening && dialog.hasAttribute('data-spread');
    const rightPage = dialog.hasAttribute('data-calendar') ? calendarPage : historyPage;
    const previousLeft = animate && fixedSpread ? copyLeftPage() : null;
    const previousPage = animate && !opening ? copyLeftPage()
      : previousLeft && copyProfilePage(rightPage.firstElementChild);
    const closedWidth = closedBookWidth();
    if (opening) setPages('props');
    const width = propsPage.getBoundingClientRect().width / 2;
    animateTurn(done => animate ? curlProfilePage(sheet, width, closedWidth, opening, done, { previousPage, previousLeft, fixedSpread }) : null,
      propsPage, opening, () => {
        if (!opening) setPages('profile');
        (opening ? propsHeading : propsToggle).focus({ preventScroll: true });
      });
  }

  function turnCalendar(opening) {
    if (opening) calendar.openAt(selectedDay ?? focusDay());
    const animate = !motion.matches && !narrow.matches;
    const previousPage = animate ? copyProfilePage(historyPage.firstElementChild) : null;
    const previousLeft = animate ? copyLeftPage() : null;
    setPages(opening ? 'calendar' : 'history');
    refresh();
    const width = calendarPage.getBoundingClientRect().width;
    animateTurn(done => animate ? curlProfilePage(sheet, width, width, opening, done, { previousPage, previousLeft, fixedSpread: true }) : null,
      calendarPage, opening, () => {
        if (opening) calendar.focusDate();
        else calendarToggle.focus();
      });
  }

  function paintHistory(today, now) {
    const end = periodEnd(today, selectedDay);
    const start = end - daysPerPage + 1;
    const { rows: [priorDay, ...rows], oldest } = getFocus(start - 1, daysPerPage + 1, now);
    previous.disabled = oldest >= start;
    next.disabled = end === today;
    const pastYear = taskDateFromStamp(start).slice(0, 4) !== taskDateFromStamp(today).slice(0, 4);
    get('focus-period').textContent = rangeLabel(start, pastYear) + ' – ' + rangeLabel(end);
    selectedDay ??= end;
    const peak = Math.max(...rows.map(row => row.elapsed));
    const step = peak ? scaleSteps.find(value => 3 * value * 1000 >= peak) ?? scaleSteps.at(-1) : 600;
    const ceiling = 3 * step * 1000;
    const useMinutes = step >= 60;
    const scaleStep = useMinutes ? step / 60 : step;
    scale.forEach((tick, i) => {
      tick.textContent = i === scale.length - 1 ? '0' : t(useMinutes ? '{value}분' : '{value}초', { value: (3 - i) * scaleStep });
    });
    const points = [];
    for (const [i, row] of rows.entries()) {
      const { button, date } = days[i];
      const proportion = row.elapsed / ceiling;
      const dateLabel = focusDateLabel(row.day);
      const timeLabel = t('집중 {duration}', { duration: focusLabel(row.elapsed) });
      button.dataset.day = row.day;
      button.toggleAttribute('data-filled', row.elapsed > 0);
      button.setAttribute('aria-label', dateLabel + ' ' + timeLabel);
      button.setAttribute('aria-pressed', String(row.day === selectedDay));
      button.dataset.tooltip = dateLabel + '\n' + timeLabel;
      button.style.setProperty('--focus-bar', proportion * 100 + '%');
      date.textContent = rangeLabel(row.day);
      points.push((i + .5) * 100 + ',' + (120 * (1 - proportion)));
    }
    line.setAttribute('points', points.join(' '));
    const selection = selectedDay - start;
    const selected = rows[selection];
    const elapsed = rows.reduce((sum, row) => sum + row.elapsed, 0);
    selectedDate.dateTime = taskDateFromStamp(selected.day);
    selectedDate.textContent = focusDateLabel(selected.day);
    get('focus-selected-time').textContent = focusLabel(selected.elapsed);
    changeLabel.hidden = chart.dataset.chart !== 'line';
    if (!changeLabel.hidden) {
      const before = rows[selection - 1] ?? priorDay;
      const change = Math.floor(selected.elapsed / 1000) - Math.floor(before.elapsed / 1000);
      changeLabel.dataset.change = Math.sign(change);
      changeLabel.textContent = change ?
        t('전날 대비 {change}', { change: (change > 0 ? '+' : '−') + focusLabel(Math.abs(change) * 1000) }) :
        t('전날과 같아요');
    }
    get('focus-period-total').textContent = focusLabel(elapsed);
    get('focus-period-average').textContent = focusLabel(elapsed / daysPerPage);
    get('focus-empty').hidden = elapsed >= 1000;
  }

  function refresh() {
    if (!dialog.open) return;
    const profile = getProfile();
    const now = Date.now();
    const today = focusDay(now);
    const month = focusMonth(today, getFocus, now);
    const previousMonth = focusMonth(month.first - 1, getFocus, now);
    const todayInHistory = month.rows[today - month.first].elapsed;
    const streak = countFocusStreak(today, day => {
      if (day === today) return Math.max(todayInHistory, profile.todayFocus ?? 0);
      const history = day >= month.first ? month : previousMonth;
      return history.rows[day - history.first]?.elapsed;
    });
    const key = [profile.avatar, profile.activity, profile.drink].join(',');
    name.textContent = profile.nickname;
    socialBadge.hidden = profile.socialVerified !== true;
    paintFocusBadge(focusBadge, month.elapsed);
    paintStreakBadge(streakBadge, streak);
    activity.dataset.activity = profile.activity;
    activityLabel.textContent = t(statusLabels[profile.activity] ?? statusLabels.idle);
    if (avatarKey !== key) {
      avatarKey = key;
      paintAvatar(portrait, profile);
    }
    if (profile.joinedAt) {
      const entry = new Date(profile.joinedAt);
      const clock = seoulClock(entry);
      joined.dateTime = entry.toISOString();
      joined.textContent = (clock.dateStamp === today ? '' : joinDate.format(entry) + ' ') + formatClock(clock.minutes);
    } else {
      joined.removeAttribute('datetime');
      joined.textContent = '–';
    }
    paintHeatmap(month, today);
    paintPreviousHeatmap(previousMonth, today);
    monthTotal.textContent = focusLabel(month.elapsed);
    paintStreakBadge(monthStreakBadge, streak);
    get('self-focus').textContent = focusLabel(profile.todayFocus ?? todayInHistory, { showSeconds: false });
    get('self-focus-note').hidden = !profile.focusIncomplete;
    get('self-coffee').textContent = profile.coffeeName ? t(profile.coffeeName) : '–';
    get('self-current-task').textContent = profile.task || t('선택한 할 일이 없어요.');
    if (dialog.hasAttribute('data-spread') && !dialog.hasAttribute('data-props')) paintHistory(today, now);
    if (dialog.hasAttribute('data-calendar')) calendar.render(today, now, selectedDay);
  }

  function setChartLabel() {
    const label = chart.dataset.chart === 'line' ? '날짜별 집중 시간 선 차트' : '날짜별 집중 시간 막대 차트';
    setAttribute(chart, 'aria-label', label);
  }

  onLanguageChange(refresh);
  for (const button of chartModes) button.addEventListener('click', () => {
    const mode = button.dataset.focusChart;
    chart.dataset.chart = mode;
    setChartLabel();
    for (const option of chartModes) option.setAttribute('aria-pressed', String(option === button));
    refresh();
  });
  toggle.addEventListener('click', () => {
    if (toggle.hidden || dialog.open) return;
    onOpen();
    selectedDay = undefined;
    avatarKey = '';
    setPages('profile');
    pages.scrollTop = 0;
    for (const paper of dialog.querySelectorAll('.guest-paper')) paper.scrollTop = 0;
    dialog.showModal();
    toggle.setAttribute('aria-expanded', 'true');
    refresh();
    name.focus({ preventScroll: true });
    tick = setInterval(refresh, 1000);
  });
  index.addEventListener('click', () => {
    if (!cancelTurn) turnHistory(index.getAttribute('aria-expanded') !== 'true');
  });
  propsToggle.addEventListener('click', () => {
    if (!cancelTurn) turnProps(!dialog.hasAttribute('data-props'));
  });
  calendarToggle.addEventListener('click', () => {
    if (!cancelTurn) turnCalendar(!dialog.hasAttribute('data-calendar'));
  });
  for (const [button, direction] of [[previous, -1], [next, 1]]) {
    button.addEventListener('click', () => {
      const today = focusDay();
      selectDay(Math.min(today, periodEnd(today, selectedDay) + direction * daysPerPage));
    });
  }
  get('self-profile-close').addEventListener('click', () => dialog.close());
  dialog.addEventListener('click', event => {
    if (event.target === dialog) dialog.close();
  });
  dialog.addEventListener('cancel', event => {
    if (!dialog.hasAttribute('data-calendar') || dialog.dataset.turning === 'history') return;
    event.preventDefault();
    settleTurn();
    turnCalendar(false);
  });
  dialog.addEventListener('close', () => {
    clearInterval(tick);
    settleTurn();
    setPages('profile');
    toggle.setAttribute('aria-expanded', 'false');
    toggle.focus({ preventScroll: true });
  });
  window.addEventListener('resize', settleTurn);
  motion.addEventListener('change', settleTurn);
  narrow.addEventListener('change', () => {
    settleTurn();
    if (dialog.open && !dialog.hasAttribute('data-props')) setPages(dialog.hasAttribute('data-calendar') ? 'calendar' : dialog.hasAttribute('data-spread') ? 'history' : 'profile');
  });
}
