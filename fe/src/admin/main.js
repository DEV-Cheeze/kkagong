import { addDays, analysisDayCount, analysisFor, dateKey, kstDateTime, maxAnalysisDays } from './analytics.js';
import { attachAnalysisDatePicker } from './date-picker.js';
import { actions, allowed, applyAction, canAct, filterCases, filterGuests, menu, openDemo, operators, slice, updateCase } from './data.js';
import { actionDialog, actor, analyticsPage, analyticsResults, analyticsTabs, analyticsTrend, attachmentDialog, auditPage, e, error,
  guestDetail, icon, inquiryDetail, listPage, listResults, liveOverview, loading, reportDetail, reportResultDialog,
  loginPage, noticeEditor, reassignDialog, resetDialog, sidebar, trendIntervals } from './views.js';

import { initializeLanguage, onLanguageChange, t } from '../localization.js';
import { adminText } from './localization.js';
import { isApiMissing } from '../api.js';
import { adminLogin, adminLogout, adminSession, createAdminApi, emptyAdminData } from './api.js';

const copy = (message, values) => e(adminText(message, values));

initializeLanguage();
const main = document.getElementById('ops-content');
const navigation = document.getElementById('ops-nav');
const breadcrumb = document.getElementById('ops-breadcrumb');
const profile = document.getElementById('ops-actor');
const roleSelect = document.getElementById('ops-role');
const dialog = document.getElementById('ops-dialog');
const toast = document.getElementById('ops-toast');
const demoOptions = document.getElementById('demo-options');
const demoRole = document.getElementById('ops-demo-role');
const logout = document.getElementById('ops-logout');
const stateKey = 'kkagong-ops-view-v1';
const pageSize = 9;
const defaults = {
  guests: { query: '', online: 'all', sanction: 'all' },
  inquiries: { query: '', status: 'all' },
  reports: { query: '', status: 'all' },
  notices: { status: 'all' }
};

function readViewState() {
  try { return JSON.parse(sessionStorage.getItem(stateKey)) ?? {}; } catch { return {}; }
}

const initial = readViewState();
const today = dateKey();
const dates = { mode: 'range', from: addDays(today, -6), to: today, date: today, ...initial.dates };
if (analysisDayCount(dates.from, dates.to) > maxAnalysisDays) dates.from = addDays(dates.to, 1 - maxAnalysisDays);
const state = {
  role: initial.role === 'manager' ? 'manager' : 'admin',
  filters: Object.fromEntries(Object.entries(defaults).map(([page, values]) => [page, { ...values, ...initial.filters?.[page] }])),
  dates,
  analyticsTab: Object.hasOwn(analyticsTabs, initial.analyticsTab) ? initial.analyticsTab : 'focus',
  chart: {
    interval: Object.hasOwn(trendIntervals, initial.chart?.interval) ? initial.chart.interval : 'day',
    metrics: { ...initial.chart?.metrics }
  },
  limit: { guests: pageSize, inquiries: pageSize, reports: pageSize, notices: pageSize, ...initial.limit },
  dateLimit: 14
};
let demo;
let operator;
let server;
let loginError;
let detailData = emptyAdminData();
const database = () => demo?.current ?? detailData;
const drafts = new Map();
const inquiryChannels = new Map();
const guestSections = new Map();
let route;
let requestId = 0;
let pendingSearch = 0;
let toastTimeout;
let failNext = false;
let listView = { entries: [], next: null, busy: false };
let analysis = null;
let detachDatePicker = null;
let liveSnapshot = null;
let liveUnavailable = false;
let livePending = false;
let liveTimer = 0;
let pendingAction = null;
let pendingResult = null;
let revealedIP = null;
let readRequest;
let writing = false;

function startOperator(session) {
  operator = session;
  server = createAdminApi(session);
  state.role = session.role === 'ADMIN' ? 'admin' : 'manager';
  state.filters.guests.online = 'all';
  if (['limited', 'ip'].includes(state.filters.guests.sanction)) state.filters.guests.sanction = 'all';
  loginError = null;
}

try { startOperator(await adminSession()); }
catch (err) {
  if (isApiMissing(err)) demo = openDemo();
  else if (err.status !== 401) loginError = err.message;
}
demoOptions.hidden = demoRole.hidden = !demo;
liveUnavailable = Boolean(demo);

function endOperator(message) {
  operator = server = null;
  loginError = message;
  detailData = emptyAdminData();
  drafts.clear();
  listView = { entries: [], next: null, busy: false };
  liveSnapshot = null;
  revealedIP = null;
  closeDialog();
  renderRoute(false);
}

function sessionLost(err) {
  if (!server || err.status !== 401) return false;
  endOperator('운영 세션이 만료됐어요. 다시 로그인해 주세요.');
  return true;
}

function persistView() {
  try {
    sessionStorage.setItem(stateKey, JSON.stringify({
      role: state.role, filters: state.filters, dates: state.dates, limit: state.limit,
      analyticsTab: state.analyticsTab, chart: state.chart
    }));
  } catch {}
}

function locationRoute() {
  const [page, encodedId] = location.hash.slice(1).split('/');
  if (!allowed(state.role, page, Boolean(server))) return { page: state.role === 'admin' ? 'analytics' : 'inquiries', id: null };
  let id = null;
  try { id = encodedId ? decodeURIComponent(encodedId) : null; } catch {}
  return { page, id };
}

function hashFor(page, id) {
  return '#' + page + (id ? '/' + encodeURIComponent(id) : '');
}

function go(page, id = null) {
  const hash = hashFor(page, id);
  if (location.hash !== hash) location.hash = hash;
  else renderRoute(false);
}

function notify(message, failed = false) {
  clearTimeout(toastTimeout);
  toast.innerHTML = icon(failed ? 'alert' : 'mark') + '<span>' + copy(message) + '</span>';
  toast.dataset.kind = failed ? 'error' : 'ok';
  toast.hidden = false;
  toastTimeout = setTimeout(() => { toast.hidden = true; }, 4200);
}

function formError(form, message) {
  let note = form.querySelector('.form-error');
  if (!note) {
    note = document.createElement('p');
    note.className = 'form-error';
    note.setAttribute('role', 'alert');
    form.prepend(note);
  }
  note.textContent = adminText(message);
  note.hidden = false;
}

function currentCase() {
  const { page, id } = route;
  return ['inquiries', 'reports'].includes(page) ? database()[page].find(item => item.id === id) : null;
}

function currentGuest() {
  const id = route.page === 'guests' ? route.id : currentCase()?.target?.id;
  return database().guests.find(item => item.id === id);
}

function currentNotice() {
  return detailData.notices.find(item => item.id === route.id);
}

function source() {
  return currentCase() ? { panel: route.page, id: route.id } : null;
}

const draftKey = form => hashFor(route.page, route.id) + '/' + form.dataset.form;
function restoreDrafts() {
  for (const form of main.querySelectorAll('form[data-form]')) {
    const values = drafts.get(draftKey(form));
    if (!values) continue;
    for (const input of form.elements) {
      if (!Object.hasOwn(values, input.name)) continue;
      if (input.type === 'radio') input.checked = input.value === values[input.name];
      else input.value = values[input.name];
    }
  }
}

function showShell() {
  roleSelect.value = state.role;
  navigation.innerHTML = sidebar(state.role, route.page, Boolean(server));
  profile.innerHTML = actor(state.role, operator?.operatorId);
  logout.hidden = !operator;
  logout.textContent = adminText('로그아웃');
  breadcrumb.innerHTML = `<span>${copy('운영 콘솔')}</span><span aria-hidden="true">/</span><strong>` + copy(menu[route.page].label) + '</strong>';
  document.title = t('까공') + ' | ' + adminText(menu[route.page].label);
}

function showUnavailable() {
  main.innerHTML = `<section class="panel feedback" role="status">${icon('alert')}
    <h1>${copy('기록을 찾을 수 없어요')}</h1><p>${copy('삭제되었거나 연결된 기록이 없어요.')}</p>
    <a class="pixel-button" href="${hashFor(route.page)}">${copy('목록으로')}</a></section>`;
}

function renderLiveOverview() {
  const overview = document.getElementById('live-overview');
  if (!overview) return;
  overview.innerHTML = liveOverview(liveSnapshot, liveUnavailable);
  overview.setAttribute('aria-busy', String(!liveSnapshot && !liveUnavailable));
}

async function refreshLiveOverview() {
  if (route?.page !== 'analytics' || document.hidden || livePending || !server) return;
  const source = server;
  livePending = true;
  try {
    const snapshot = await source.realtime();
    if (source !== server) return;
    liveSnapshot = snapshot;
    liveUnavailable = false;
  } catch (err) {
    if (source === server && !sessionLost(err)) liveUnavailable = true;
  } finally {
    livePending = false;
    renderLiveOverview();
  }
}

function renderRoute(scroll = true) {
  clearTimeout(pendingSearch);
  detachDatePicker?.();
  detachDatePicker = null;
  requestId++;
  readRequest?.abort();
  if (!operator && !demo) {
    clearInterval(liveTimer);
    liveTimer = 0;
    route = null;
    navigation.replaceChildren();
    profile.replaceChildren();
    breadcrumb.textContent = adminText('운영 콘솔');
    logout.hidden = true;
    main.innerHTML = loginPage(loginError);
    return;
  }
  const next = locationRoute();
  if (!route || next.page !== route.page || next.id !== route.id) revealedIP = null;
  route = next;
  const hash = hashFor(route.page, route.id);
  if (location.hash !== hash) history.replaceState(null, '', hash);
  if (scroll) window.scrollTo(0, 0);
  showShell();
  if (route.page === 'analytics') {
    main.innerHTML = analyticsPage(state.dates, state.analyticsTab);
    detachDatePicker = attachAnalysisDatePicker(document.getElementById('analysis-date-picker'), state.dates, applyAnalysisDates);
    renderLiveOverview();
    if (server && !liveTimer) {
      liveTimer = window.setInterval(refreshLiveOverview, 15_000);
      refreshLiveOverview();
    }
    loadResults();
    return;
  }
  window.clearInterval(liveTimer);
  liveTimer = 0;
  if (!route.id) {
    main.innerHTML = listPage(route.page, state.filters[route.page], Boolean(server));
    loadResults();
    return;
  }
  if (route.page === 'notices' && route.id === 'new') {
    main.innerHTML = noticeEditor();
    restoreDrafts();
    return;
  }
  if (server) {
    loadDetail(route);
    return;
  }
  showDetail();
}

function showDetail() {
  const db = database();
  if (route.page === 'notices') {
    const notice = currentNotice();
    if (!notice) showUnavailable();
    else {
      main.innerHTML = noticeEditor(notice);
      restoreDrafts();
    }
  } else if (route.page === 'guests' && route.id === 'audit') main.innerHTML = auditPage(db);
  else if (route.page === 'guests') {
    const guest = currentGuest();
    if (guest) main.innerHTML = guestDetail(db, guest, revealedIP, guestSections.get(guest.id));
    else showUnavailable();
  } else {
    const found = currentCase();
    if (!found) showUnavailable();
    else if (route.page === 'inquiries') main.innerHTML = inquiryDetail(db, found, state.role, inquiryChannels.get(found.id));
    else main.innerHTML = reportDetail(db, found, state.role);
    restoreDrafts();
  }
}

async function loadDetail(current) {
  const request = new AbortController();
  readRequest = request;
  const id = requestId;
  const { page, id: key } = current;
  const target = listView.entries.find(entry => entry.id === key)?.target;
  main.innerHTML = loading();
  detailData = emptyAdminData();
  try {
    const data = await server.detail(page, key, request.signal, target);
    if (id !== requestId) return;
    detailData = data;
    showDetail();
  } catch (err) {
    if (id !== requestId || sessionLost(err)) return;
    if (err.status === 404) showUnavailable();
    else if (err.status === 403 && state.role === 'manager' && ['inquiries', 'reports'].includes(page)) {
      main.innerHTML = `<section class="panel feedback"><p>${copy(err.message)}</p>
        <button type="button" class="pixel-button" data-action="claim-case">${copy('담당하기')}</button>
        <a class="pixel-button" href="${hashFor(page)}">${copy('목록으로')}</a></section>`;
    } else main.innerHTML = error(err.message);
  }
}

function renderTrend() {
  const target = document.getElementById('analytics-trend');
  if (!target) return null;
  target.innerHTML = analysis ? analyticsTrend(analysis, state.dates, state.analyticsTab, state.chart) : '';
  return target;
}

function highlightTrendPoint(point) {
  const chart = point.closest('.analytics-trend');
  const previous = chart.querySelector('[data-trend-point][aria-pressed="true"]');
  if (previous === point) return;
  previous.setAttribute('aria-pressed', 'false');
  previous.tabIndex = -1;
  point.setAttribute('aria-pressed', 'true');
  point.tabIndex = 0;
  for (const reading of chart.querySelectorAll('[data-trend-reading]')) {
    reading.hidden = reading.dataset.trendReading !== point.dataset.trendPoint;
  }
}

function renderAnalysis(results, { context = '', cards, records = '' }) {
  results.querySelector('#analytics-summary-context').innerHTML = context;
  results.querySelector('#analytics-summary-cards').innerHTML = cards;
  results.querySelector('#analytics-daily-records').innerHTML = records;
  renderTrend();
}

function applyAnalysisDates(dates) {
  Object.assign(state.dates, dates);
  state.dateLimit = 14;
  persistView();
  loadResults();
}

async function loadResults(append = false) {
  const results = document.getElementById('ops-results');
  if (!results || append && (listView.busy || !listView.next)) return;
  const id = ++requestId;
  readRequest?.abort();
  const request = new AbortController();
  readRequest = request;
  const page = route.page;
  const prior = append ? listView : { entries: [], next: null };
  const filters = { ...(page === 'analytics' ? state.dates : state.filters[page]) };
  listView = { ...prior, busy: true };
  results.setAttribute('aria-busy', 'true');
  if (page === 'analytics') {
    analysis = null;
    renderAnalysis(results, { cards: loading() });
  }
  else results.innerHTML = append ? listResults(page, prior.entries, prior.next, database(), true) : loading();
  try {
    if (failNext) {
      failNext = false;
      throw new Error('시연용 조회 오류가 발생했어요.');
    }
    const db = database();
    if (page === 'analytics') {
      const data = server ? await server.analysis(filters, state.chart.interval, request.signal) : analysisFor(db, filters, Date.now());
      if (id !== requestId) return;
      analysis = data;
      renderAnalysis(results, analyticsResults(analysis, filters, state.dateLimit, state.analyticsTab));
    } else {
      const limit = append ? pageSize : state.limit[page];
      const chunk = server ? await server.list(page, filters, prior.next, limit, request.signal)
        : slice(page === 'guests' ? filterGuests(db, filters, Date.now()) : filterCases(db, page, filters), prior.next, limit);
      if (id !== requestId) return;
      listView = { entries: [...prior.entries, ...chunk.items], next: chunk.next, busy: false };
      if (append) {
        state.limit[page] = Math.max(pageSize, listView.entries.length);
        persistView();
      }
      results.innerHTML = listResults(page, listView.entries, listView.next, db, false);
      if (append) {
        results.querySelector('[data-action="next-slice"]')?.focus({ preventScroll: true });
        notify(adminText(page === 'guests' ? '다음 {count}명을 불러왔어요.' : '다음 {count}건을 불러왔어요.', { count: chunk.items.length }));
      }
    }
  } catch (err) {
    if (id !== requestId || sessionLost(err)) return;
    listView = { entries: [], next: null, busy: false };
    analysis = null;
    const feedback = error(err.message || '잠시 후 다시 시도해 주세요.');
    if (page === 'analytics') renderAnalysis(results, { cards: feedback });
    else results.innerHTML = feedback;
  } finally {
    if (id === requestId) results.setAttribute('aria-busy', 'false');
  }
}

function showDialog(html) {
  dialog.innerHTML = html;
  if (!dialog.open) dialog.showModal();
  else dialog.querySelector('textarea, input, form button, .dialog-close')?.focus();
}

function closeDialog() {
  if (dialog.open) dialog.close();
  pendingAction = null;
  pendingResult = null;
}

function openAction(type, sanctionId) {
  const guest = currentGuest();
  const caseSource = source();
  if (!guest || !canAct(state.role, type) || state.role === 'manager' && caseSource?.panel !== 'reports') {
    throw new Error('이 조치를 적용할 수 있는 대상을 선택해 주세요.');
  }
  const db = database();
  const sanction = sanctionId ? db.sanctions.find(item => item.id === sanctionId && item.targetId === guest.id) : null;
  if (type === 'lift' && !sanction) throw new Error('해제할 제재를 찾을 수 없어요.');
  const related = caseSource ? [] : [
    ...db.inquiries.filter(item => item.author.id === guest.id).map(item => ({ panel: 'inquiries', id: item.id })),
    ...db.reports.filter(item => item.target.id === guest.id).map(item => ({ panel: 'reports', id: item.id }))
  ];
  const sources = server ? related.filter(item => actions[type].moderation && item.panel === 'reports') : related;
  pendingAction = { type, sanctionId, id: guest.id, source: caseSource, related: sources, sanction, values: null, server: Boolean(server) };
  showDialog(actionDialog(pendingAction, guest, sanction, null, false, caseSource));
}

function prepareAction(values) {
  const pending = pendingAction;
  if (!pending) throw new Error('조치를 다시 선택해 주세요.');
  values.sanctionId = pending.sanctionId;
  const selected = pending.source ?? pending.related.find(item => item.panel + '/' + item.id === values.related) ?? null;
  if (server) {
    if (!values.reason.trim()) throw new Error('조치 사유를 입력해 주세요.');
    if (actions[pending.type].term && !(kstDateTime(values.ends) > Date.now())) {
      throw new Error('종료 시각을 현재보다 늦게 설정해 주세요.');
    }
    if (pending.type === 'rename' && !values.nickname.trim()) throw new Error('새 닉네임을 입력해 주세요.');
  }
  const entry = demo && applyAction(structuredClone(demo.current), state.role, pending.type, pending.id, values, selected);
  pending.values = values;
  pending.preview = entry;
  pending.selectedSource = selected;
  showDialog(actionDialog(pending, currentGuest(), pending.sanction, values, true, selected));
}

async function finishAction() {
  const pending = pendingAction;
  if (!pending?.values) throw new Error('조치 내용을 먼저 확인해 주세요.');
  const origin = route;
  const client = server;
  const guest = currentGuest();
  const ip = revealedIP;
  if (client && guest?.id !== pending.id) throw new Error('조치 대상을 다시 확인해 주세요.');
  if (client && origin.page === 'reports' && actions[pending.type].moderation && currentCase()?.status === 'open') {
    await client.claim('reports', origin.id);
  }
  const entry = client ? await client.action(pending, guest, ip)
    : demo.change(db => applyAction(db, state.role, pending.type, pending.id, pending.values, pending.selectedSource));
  if (route !== origin) return;
  closeDialog();
  if (pending.type === 'delete') go('guests');
  else {
    if (pending.type === 'revealIP') revealedIP = client ? { guestId: pending.id, value: entry.ipAddress } : entry.targetId;
    renderRoute(false);
  }
  notify(pending.type === 'revealIP' ? '마지막 접속 IP 원문을 표시했어요.' : actions[pending.type].label + ' 조치를 기록했어요.');
}

function prepareResult(values) {
  const caseItem = currentCase();
  if (!caseItem) throw new Error('신고를 다시 선택해 주세요.');
  if (demo) updateCase(structuredClone(demo.current), state.role, 'reports', caseItem.id, 'resolve', values);
  else if (!values.reason.trim() || !values.reply.trim() || !['action', 'dismiss'].includes(values.outcome)) {
    throw new Error('처리 결과와 판단 사유를 입력해 주세요.');
  }
  pendingResult = { id: caseItem.id, values };
  const applied = database().sanctions.find(entry => entry.source?.panel === 'reports' && entry.source.id === caseItem.id);
  showDialog(reportResultDialog(caseItem, values, applied));
}

async function finishResult() {
  const pending = pendingResult;
  if (!pending) throw new Error('처리 결과를 먼저 확인해 주세요.');
  const origin = route;
  const client = server;
  if (client) {
    if (currentCase()?.status === 'open') await client.claim('reports', origin.id);
    await client.resolve(pending.id, pending.values);
  } else demo.change(db => updateCase(db, state.role, 'reports', pending.id, 'resolve', pending.values));
  if (route !== origin) return;
  drafts.delete(hashFor(route.page, route.id) + '/report-result');
  closeDialog();
  renderRoute(false);
  notify('신고 처리 결과를 기록했어요.');
}

function applyListInput(form) {
  clearTimeout(pendingSearch);
  state.filters[route.page] = Object.fromEntries(new FormData(form));
  state.limit[route.page] = pageSize;
  persistView();
  loadResults();
}

function refreshNoticeEditor(saved, origin, client) {
  if (client !== server || route?.page !== origin.page) return false;
  if (route.id !== origin.id) {
    if (!route.id) loadResults();
    return false;
  }
  if (origin.id === 'new') go('notices', saved.id);
  else {
    requestId++;
    readRequest?.abort();
    detailData.notices = [saved];
    showDetail();
  }
  return true;
}

async function saveNotice(form, values) {
  if (!server || route?.page !== 'notices') return;
  const origin = route;
  const client = server;
  const existing = currentNotice();
  const title = values.title.trim();
  const body = values.body.trim();
  if (!title) throw new Error('공지 제목을 입력해 주세요.');
  if (!body) throw new Error('공지 내용을 입력해 주세요.');
  const changes = {};
  if (title !== existing?.title) changes.title = title;
  if (body !== existing?.body) changes.body = body;
  if (!Object.keys(changes).length) {
    notify('변경된 내용이 없어요.');
    return;
  }

  const key = draftKey(form);
  const fields = [form.elements.namedItem('title'), form.elements.namedItem('body')];
  for (const field of fields) field.readOnly = true;
  try {
    const saved = existing ? await client.updateNotice(existing.id, changes) : await client.createNotice({ title, body });
    drafts.delete(key);
    if (refreshNoticeEditor(saved, origin, client)) notify(existing ? '공지 변경 내용을 저장했어요.' : '공지 초안을 등록했어요.');
  } finally {
    for (const field of fields) field.readOnly = false;
  }
}

async function submit(event) {
  const form = event.target;
  if (form.id !== 'list-filter' && !form.dataset.form) return;
  event.preventDefault();
  if (writing) return;
  const note = form.querySelector('.form-error');
  if (note) note.hidden = true;
  const values = Object.fromEntries(new FormData(form));
  const submitter = event.submitter;
  writing = true;
  if (submitter) submitter.disabled = true;
  try {
    if (form.dataset.form === 'login') {
      startOperator(await adminLogin(values));
      renderRoute(false);
    } else if (form.dataset.form === 'notice-editor') await saveNotice(form, values);
    else if (form.id === 'list-filter') applyListInput(form);
    else if (form.dataset.form === 'prepare-action') prepareAction(values);
    else if (form.dataset.form === 'confirm-action') await finishAction();
    else if (form.dataset.form === 'report-result') prepareResult(values);
    else if (form.dataset.form === 'confirm-result') await finishResult();
    else if (form.dataset.form === 'reassign-inquiry' && server && route.page === 'inquiries') {
      const origin = route;
      if (!values.reason.trim()) throw new Error('재배정 사유를 입력해 주세요.');
      await server.reassign(origin.id, values.assignee, values.reason);
      if (origin === route) {
        closeDialog();
        renderRoute(false);
        notify('담당자를 변경했어요.');
      }
    }
    else if (form.dataset.form === 'reset-demo' && demo) {
      demo.reset();
      drafts.clear();
      inquiryChannels.clear();
      guestSections.clear();
      revealedIP = null;
      closeDialog();
      go(state.role === 'manager' ? 'inquiries' : 'analytics');
      notify('초기 시연 데이터를 다시 불러왔어요.');
    } else if (form.dataset.form === 'inquiry-reply' || form.dataset.form === 'inquiry-memo') {
      const operation = form.dataset.form === 'inquiry-reply' ? 'reply' : 'memo';
      const origin = route;
      if (server) {
        if (!values.body.trim()) throw new Error('내용을 입력해 주세요.');
        if (currentCase()?.status === 'open') await server.claim('inquiries', origin.id);
        await server.answer(origin.id, operation, values.body.trim());
      } else demo.change(db => updateCase(db, state.role, 'inquiries', route.id, operation, values));
      if (origin !== route) return;
      drafts.delete(draftKey(form));
      renderRoute(false);
      notify(operation === 'reply' ? '사용자 답변을 기록했어요.' : '내부 메모를 저장했어요.');
    }
  } catch (err) {
    if (sessionLost(err)) return;
    const message = err.message || '처리 중 오류가 발생했어요.';
    if (form.isConnected) formError(form, message);
    else notify(message, true);
  } finally {
    writing = false;
    if (submitter) submitter.disabled = false;
  }
}

const clickActions = {
  'analytics-tab'(button) {
    const tabId = button.dataset.tab;
    if (route.page !== 'analytics' || tabId === state.analyticsTab || !Object.hasOwn(analyticsTabs, tabId)) return;

    const results = document.getElementById('ops-results');
    const activePanel = document.getElementById(button.getAttribute('aria-controls'));
    state.analyticsTab = tabId;
    persistView();
    for (const tab of button.parentElement.querySelectorAll('[role="tab"]')) {
      const selected = tab === button;
      tab.setAttribute('aria-selected', String(selected));
      tab.tabIndex = selected ? 0 : -1;
      document.getElementById(tab.getAttribute('aria-controls')).hidden = !selected;
    }
    activePanel.append(results);
    if (analysis && results.getAttribute('aria-busy') === 'false') {
      renderAnalysis(results, analyticsResults(analysis, state.dates, state.dateLimit, state.analyticsTab));
    }
    button.focus({ preventScroll: true });
  },
  'trend-interval'(button) {
    const interval = button.dataset.interval;
    if (!analysis || interval === state.chart.interval || !Object.hasOwn(trendIntervals, interval)) return;
    state.chart.interval = interval;
    persistView();
    if (server) loadResults();
    else renderTrend().querySelector('[data-interval="' + interval + '"]').focus({ preventScroll: true });
  },
  'trend-point'(button) { highlightTrendPoint(button); },
  'compose-channel'(button) {
    const editor = button.closest('.inquiry-editor');
    const channel = button.dataset.channel;
    if (!editor || route.page !== 'inquiries' || !route.id) return;
    inquiryChannels.set(route.id, channel);
    editor.dataset.channel = channel;
    for (const choice of editor.querySelectorAll('[data-action="compose-channel"]')) {
      choice.setAttribute('aria-pressed', String(choice === button));
      document.getElementById(choice.getAttribute('aria-controls')).hidden = choice !== button;
    }
  },
  'older-dates'() {
    const results = document.getElementById('ops-results');
    if (!analysis || !results) return;
    state.dateLimit += 14;
    const { records } = analyticsResults(analysis, state.dates, state.dateLimit, state.analyticsTab);
    results.querySelector('#analytics-daily-records').innerHTML = records;
    results.querySelector('[data-action="older-dates"]')?.focus({ preventScroll: true });
  },
  'next-slice'() { loadResults(true); },
  async 'change-notice-status'(button) {
    if (!server || route?.page !== 'notices') return;
    const origin = route;
    const client = server;
    const notice = currentNotice();
    if (!notice) return;
    const status = notice.status === 'PUBLISHED' ? 'DRAFT' : 'PUBLISHED';
    button.disabled = true;
    try {
      const saved = await client.changeNoticeStatus(notice.id, status);
      if (!refreshNoticeEditor(saved, origin, client)) return;
      main.querySelector('[data-action="change-notice-status"]')?.focus({ preventScroll: true });
      notify(saved.status === 'PUBLISHED' ? '공지를 게시했어요.' : '공지를 초안으로 돌렸어요.');
    } finally {
      button.disabled = false;
    }
  },
  'clear-filters'() {
    state.filters[route.page] = { ...defaults[route.page] };
    state.limit[route.page] = pageSize;
    persistView();
    renderRoute(false);
    main.querySelector('input[type="search"]')?.focus();
  },
  retry() { if (route.id) renderRoute(false); else loadResults(); },
  'simulate-error'() {
    failNext = true;
    demoOptions.open = false;
    if (route.id) go(route.page);
    else loadResults();
  },
  'reset-demo'() { demoOptions.open = false; showDialog(resetDialog()); },
  async 'claim-case'() {
    const origin = route;
    if (server) await server.claim(origin.page, origin.id);
    else demo.change(db => updateCase(db, state.role, route.page, route.id, 'claim'));
    if (origin !== route) return;
    renderRoute(false);
    notify('담당자로 배정되었어요.');
  },
  async 'reassign-inquiry'() {
    if (!server || state.role !== 'admin' || route.page !== 'inquiries') return;
    const origin = route;
    const candidates = await server.assignees();
    if (origin === route) showDialog(reassignDialog(candidates));
  },
  'review-action'(button) { openAction(button.dataset.type, button.dataset.sanction || null); },
  'edit-action'() {
    const pending = pendingAction;
    if (pending) showDialog(actionDialog(pending, currentGuest(), pending.sanction, pending.values, false, pending.source));
  },
  'close-dialog'() { closeDialog(); },
  'mask-ip'() { revealedIP = null; renderRoute(false); },
  async attachment(button) {
    const file = currentCase()?.files[Number(button.dataset.index)];
    if (!file) return;
    if (!server) { showDialog(attachmentDialog(file)); return; }
    const blob = await server.attachment(route.id, file);
    const url = URL.createObjectURL(blob);
    const link = document.createElement('a');
    link.href = url;
    link.download = file.name;
    link.click();
    setTimeout(() => URL.revokeObjectURL(url), 1000);
  },
  async logout() { await adminLogout(); endOperator(); },
  jump(button) { document.getElementById(button.dataset.section)?.scrollIntoView({ block: 'start' }); }
};

document.addEventListener('submit', submit);
document.addEventListener('click', async event => {
  const skip = event.target.closest('.skip-link');
  if (skip) {
    event.preventDefault();
    main.focus();
    return;
  }
  const button = event.target.closest('[data-action]');
  if (!button || writing) return;
  const action = clickActions[button.dataset.action];
  try {
    const pending = action?.(button);
    if (pending instanceof Promise) {
      writing = true;
      try { await pending; } finally { writing = false; }
    }
  } catch (err) { if (!sessionLost(err)) notify(err.message || '처리할 수 없어요.', true); }
});
main.addEventListener('keydown', event => {
  const current = event.target.closest('[data-action="analytics-tab"], [data-trend-point]');
  if (!current || event.altKey || event.ctrlKey || event.metaKey) return;
  const isPoint = current.hasAttribute('data-trend-point');
  const tabs = [...current.parentElement.querySelectorAll(isPoint ? '[data-trend-point]' : '[role="tab"]')];
  const index = tabs.indexOf(current);
  const next = {
    ArrowLeft: (index - 1 + tabs.length) % tabs.length,
    ArrowRight: (index + 1) % tabs.length,
    Home: 0,
    End: tabs.length - 1
  }[event.key];
  if (next === undefined) return;
  event.preventDefault();
  if (isPoint) tabs[next].focus();
  else tabs[next].click();
});
for (const eventName of ['pointerover', 'focusin']) {
  main.addEventListener(eventName, event => {
    const point = event.target.closest('[data-trend-point]');
    if (point) highlightTrendPoint(point);
  });
}
main.addEventListener('input', event => {
  const form = event.target.form;
  if (!form) return;
  if (route && form.dataset.form && form.dataset.form !== 'login') drafts.set(draftKey(form), Object.fromEntries(new FormData(form)));
  if (form.id === 'list-filter' && event.target.name === 'query') {
    clearTimeout(pendingSearch);
    state.filters[route.page].query = event.target.value;
    state.limit[route.page] = pageSize;
    persistView();
    pendingSearch = setTimeout(() => {
      if (form.isConnected) applyListInput(form);
    }, 220);
  }
});
main.addEventListener('change', event => {
  if (event.target.id === 'trend-metric') {
    state.chart.metrics[state.analyticsTab] = event.target.value;
    persistView();
    renderTrend().querySelector('#trend-metric').focus({ preventScroll: true });
    return;
  }
  const form = event.target.form;
  if (form?.id === 'list-filter' && (event.target.tagName === 'SELECT' || event.target.name === 'status')) applyListInput(form);
});
main.addEventListener('toggle', event => {
  const group = event.target;
  if (!group.matches?.('[data-action-group]') || !group.isConnected || route.page !== 'guests') return;
  const keys = [...main.querySelectorAll('[data-action-group][open]')].map(item => item.dataset.actionGroup);
  guestSections.set(route.id, new Set(keys));
}, true);
roleSelect.addEventListener('change', () => {
  if (!demo || !Object.hasOwn(operators, roleSelect.value)) return;
  state.role = roleSelect.value;
  revealedIP = null;
  closeDialog();
  persistView();
  renderRoute(true);
});
dialog.addEventListener('cancel', event => {
  if (writing) { event.preventDefault(); return; }
  pendingAction = null;
  pendingResult = null;
});
window.addEventListener('hashchange', () => { closeDialog(); renderRoute(); });
document.addEventListener('visibilitychange', refreshLiveOverview);
onLanguageChange(() => renderRoute(false));

renderRoute(false);
