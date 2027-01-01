import { analysisBuckets, dateKey, dateTimeInput, dateTimeLabel, durationLabel, durationParts, maxAnalysisDays, minuteMs } from './analytics.js';
import { actions, allowed, canAct, caseStates, guestCases, maskIP, menu, operators, restrictionActive,
  roleName, sanctionText } from './data.js';

import { getLanguage, localizedDate, localizedNumber } from '../localization.js';
import { adminText } from './localization.js';

const symbols = {
  chart: '<path d="M4 19h16M6 15v-4m6 4V5m6 10V8"/>',
  users: '<circle cx="10" cy="8" r="3"/><path d="M4 20v-2a5 5 0 0 1 5-5h2a5 5 0 0 1 5 5v2M17 5a3 3 0 0 1 0 6m1 3a4 4 0 0 1 3 4v2"/>',
  message: '<path d="M5 4h14a2 2 0 0 1 2 2v9a2 2 0 0 1-2 2h-7l-5 4v-4H5a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2Z"/><path d="M7 9h10m-10 4h6"/>',
  flag: '<path d="M5 21V4m0 1c5-5 9 2 14-1v10c-5 3-9-4-14 1"/>',
  clock: '<circle cx="12" cy="12" r="8.5"/><path d="M12 7v5l3 2"/>',
  revisit: '<path d="M4 11a8 8 0 1 1 2 7M4 5v6h6"/><path d="M12 8v4l3 2"/>',
  pulse: '<path d="M3 12h4l3-6 4 11 3-5h4"/>',
  search: '<circle cx="10.5" cy="10.5" r="5.5"/><path d="m15 15 5 5"/>',
  back: '<path d="M20 12H5m6-6-6 6 6 6"/>',
  mark: '<path d="m5 12 4 4 10-10"/>',
  file: '<path d="M6 3h8l4 4v14H6zM14 3v5h4m-9 5h6m-6 4h6"/>',
  alert: '<circle cx="12" cy="12" r="8.5"/><path d="M12 7v6m0 3v.1"/>',
  chevron: '<path d="m9 5 7 7-7 7"/>',
  close: '<path d="m6 6 12 12M18 6 6 18"/>',
  shield: '<path d="M12 3 4 6v5c0 4 3 7 8 10 5-3 8-6 8-10V6l-8-3Z"/><path d="m9 11 2 2 4-4"/>'
};
const escapes = { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' };
export const e = value => String(value ?? '').replace(/[&<>"']/g, char => escapes[char]);
export const icon = name => `<svg class="icon" viewBox="0 0 24 24" aria-hidden="true">${symbols[name] ?? ''}</svg>`;
const numbers = localizedNumber({ maximumFractionDigits: 1 });
const months = localizedDate({ timeZone: 'UTC', month: 'short' });
const number = value => numbers.format(Number(value));
const copy = (message, values) => e(adminText(message, values));
const ref = (panel, id) => '#' + panel + (id ? '/' + encodeURIComponent(id) : '');
const clock = (time, suffix = '') => Number.isFinite(time) ? `<time datetime="${new Date(time).toISOString()}">${dateTimeLabel(time)}${suffix}</time>` : '—';
const badge = (label, style = 'neutral', symbol) => `<span class="badge badge-${style}">${symbol ? icon(symbol) : ''}${copy(label)}</span>`;
const states = { open: ['amber', 'clock'], progress: ['blue', 'revisit'], done: ['green', 'mark'] };
const state = (panel, key) => badge(caseStates[panel][key], ...states[key]);
const noticeState = status => status === 'PUBLISHED' ? badge('게시 중', 'green', 'mark') : badge('초안', 'amber');
const connection = online => online == null ? '—' : badge(online ? '접속 중' : '미접속', online ? 'online' : 'neutral');
const sanctionBadge = status => status == null ? '—' : status === '정상' ? badge(status) : badge(status, 'red', 'shield');
const field = (name, value) => `<div><dt>${copy(name)}</dt><dd>${value || '—'}</dd></div>`;
const panel = (title, markup, id = '', tone = '') => `<section class="panel${tone ? ' ' + tone : ''}"${id ? ` id="${id}"` : ''}><h2>${copy(title)}</h2>${markup}</section>`;
const btn = (label, settings = '') => `<button type="button" class="pixel-button" ${settings}>${copy(label)}</button>`;
const primary = label => `<button type="submit" class="pixel-button pixel-primary">${copy(label)}</button>`;
const options = (choices, current) => choices.map(([id, label]) =>
  `<option value="${e(id)}"${id === current ? ' selected' : ''}>${copy(label)}</option>`).join('');
const shortId = id => `<span class="entity-id">${e(id)}</span>`;

export function sidebar(role, current, connected) {
  return Object.entries(menu).filter(([key]) => allowed(role, key, connected)).map(([key, meta]) =>
    `<a href="${ref(key)}" class="pixel-button nav-link" ${key === current ? 'aria-current="page"' : ''}>
      ${icon(meta.icon)}<span>${copy(meta.label)}</span></a>`).join('');
}

export function actor(role, operatorId) {
  const who = operators[role];
  return `<div class="operator-avatar" aria-hidden="true">${operatorId ? '운' : who.initials}</div><div>
    <strong>${operatorId ? e(operatorId) : who.name}</strong><span>${copy(who.role)}</span></div>`;
}

function heading(title, subtitle, trailing = '') {
  return `<div class="page-heading"><div><h1>${e(title)}</h1>${subtitle ? `<p>${e(subtitle)}</p>` : ''}</div>${trailing}</div>`;
}

export function loginPage(message) {
  return heading(adminText('운영자 로그인')) + `<section class="panel">
    <form class="compose-form" data-form="login">
      <label><span>${copy('로그인 ID')}</span><input name="loginId" autocomplete="username" required></label>
      <label><span>${copy('비밀번호')}</span><input type="password" name="password" autocomplete="current-password" required></label>
      <p class="form-error" role="alert"${message ? '' : ' hidden'}>${e(message)}</p>
      <div class="form-actions">${primary('로그인')}</div>
    </form></section>`;
}

export function loading() {
  return `<div class="feedback is-loading" role="status"><span class="loading-wheel"></span><p>${copy('불러오는 중이에요.')}</p></div>`;
}

export function empty(message, reset = '') {
  return `<div class="feedback">${icon('file')}<p>${copy(message)}</p>
    ${reset ? btn('필터 초기화', 'data-action="clear-filters"') : ''}</div>`;
}

export function error(message) {
  return `<div class="feedback error-feedback" role="alert">${icon('alert')}
    <strong>${copy('불러오지 못했어요')}</strong><p>${copy(message)}</p>${btn('다시 시도', 'data-action="retry"')}</div>`;
}

export const analyticsTabs = {
  focus: {
    label: '집중',
    metrics: [
      { key: 'qualified', label: '10분 이상 집중 사용자 수', column: '10분 이상 집중', unit: '명', basis: '일평균' },
      { key: 'average', label: '평균 집중시간', basis: '기록 인원 기준' }
    ]
  },
  rooms: {
    label: '방·동시 접속',
    metrics: [
      { key: 'rooms', label: '최고 유지 방 수', column: '최고 유지 방', unit: '개', basis: '기간 최고', peak: true },
      { key: 'concurrent', label: '최고 동시 접속', qualifier: '10분 이상 집중 사용자', unit: '명', basis: '기간 최고', peak: true }
    ]
  },
  users: {
    label: '사용자',
    metrics: [
      { key: 'returning', label: '재방문 사용자 수', column: '재방문', unit: '명', basis: '일평균' },
      { key: 'issued', label: '신규 사용자 수', column: '신규 사용자', unit: '명', basis: '기간 합계' },
      { key: 'cumulative', label: '누적 사용자 수', column: '누적 사용자', unit: '명', basis: '종료일 기준' }
    ]
  }
};

export const trendIntervals = { day: '일별', week: '주별', month: '월별' };

function analysisDateControls(filters) {
  const types = [['today', '오늘'], ['date', '특정 날짜'], ['range', '기간 선택']];
  const dateModes = types.map(([id, label]) => {
    const dialog = id === 'today' ? '' : ' aria-controls="analysis-calendar" aria-expanded="false" aria-haspopup="dialog"';
    return btn(label, `data-date-mode="${id}" aria-pressed="${filters.mode === id}"${dialog}`);
  }).join('');
  return `<div class="analysis-date-picker" id="analysis-date-picker">
    <div class="date-modes" role="group" aria-label="${copy('이용 현황 날짜 선택')}">${dateModes}</div>
    <div class="analysis-calendar" id="analysis-calendar" role="dialog" aria-labelledby="analysis-calendar-title" hidden>
      <div class="analysis-calendar-header">
        <button type="button" class="pixel-button icon-button calendar-prev" data-calendar-month="-1" aria-label="${copy('이전 달')}">${icon('chevron')}</button>
        <h3 id="analysis-calendar-title" aria-live="polite"></h3>
        <button type="button" class="pixel-button icon-button" data-calendar-month="1" aria-label="${copy('다음 달')}">${icon('chevron')}</button>
      </div>
      <div class="analysis-calendar-week" aria-hidden="true">${(getLanguage() === 'en' ? ['Su', 'Mo', 'Tu', 'We', 'Th', 'Fr', 'Sa'] : [...'일월화수목금토']).map(day => `<span>${day}</span>`).join('')}</div>
      <div class="analysis-calendar-days" role="group" aria-labelledby="analysis-calendar-title"></div>
      <div class="analysis-calendar-footer">
        <div><p class="analysis-calendar-selection" aria-live="polite"></p>
          <small class="analysis-calendar-limit" hidden>${copy('최대 {count}일까지 선택', { count: maxAnalysisDays })}</small></div>
        <button type="button" class="pixel-button pixel-primary" data-calendar-apply>${copy('조회')}</button>
      </div>
    </div>
  </div>`;
}

export function analyticsPage(filters, activeTab = 'focus') {
  const tabs = Object.entries(analyticsTabs).map(([id, { label }]) => {
    const selected = id === activeTab;
    return btn(label, `id="analytics-tab-${id}" role="tab" aria-controls="analytics-panel-${id}"
      aria-selected="${selected}" tabindex="${selected ? 0 : -1}" data-action="analytics-tab" data-tab="${id}"`);
  }).join('');
  const results = `<div id="ops-results" aria-busy="true">
    <section class="panel summary-section" aria-labelledby="summary-title">
      <div class="summary-heading">
        <div>
          <h2 id="summary-title">${copy('이용 현황 요약')}</h2>
          <div class="summary-context" id="analytics-summary-context"></div>
        </div>
        ${analysisDateControls(filters)}
      </div>
      <div id="analytics-summary-cards">${loading()}</div>
      <div id="analytics-trend"></div>
    </section>
    <div id="analytics-daily-records"></div>
  </div>`;
  const panels = Object.keys(analyticsTabs).map(id => `<div id="analytics-panel-${id}" role="tabpanel"
    aria-labelledby="analytics-tab-${id}" tabindex="0"${id === activeTab ? '' : ' hidden'}>
    ${id === activeTab ? results : ''}</div>`).join('');
  return `${heading(adminText('서비스 분석'), adminText('한국 시간 (KST)'))}
    <section class="live-overview" id="live-overview" aria-labelledby="live-overview-title" aria-busy="true">
      ${liveOverview()}
    </section>
    <div class="analytics-notebook">
      <div class="analytics-tabs" role="tablist" aria-label="${copy('분석 지표')}">${tabs}</div>
      <div class="analytics-pages">${panels}</div>
    </div>`;
}

const quantity = (amount, unit) => `<span class="metric-quantity"><span class="metric-number">${amount}</span>${unit ?
  `<span class="metric-unit">${copy(unit)}</span>` : ''}</span>`;
const pulse = '<span class="presence-dot" aria-hidden="true"></span>';

export function liveOverview(snapshot, unavailable = false) {
  const timestamp = snapshot ? `<time datetime="${new Date(snapshot.measuredAt).toISOString()}">${dateTimeLabel(snapshot.measuredAt).slice(-5)} KST</time>` : '';
  const status = snapshot ? copy(unavailable ? '갱신 지연 ·' : '갱신') + ' ' + timestamp
    : copy(unavailable ? '실시간 수치를 불러오지 못했어요.' : '실시간 수치 불러오는 중');
  const requestCount = snapshot?.apiRequestCount;
  const apiNote = requestCount === undefined ? 'HTTP API 기준'
    : requestCount === 0 ? '측정된 요청 없음' : adminText('HTTP 요청 {count}건', { count: number(requestCount) });
  const metrics = [
    ['onlineUsers', '현재 동시 접속자 수', '명', snapshot?.connectedSockets ? '실시간 연결 기준' : '최근 2분간 접속 기준'],
    ['openPublicRooms', '열려 있는 공개 방 수', '개', '공동 카페'],
    ['apiAverageMs', '최근 1시간 API 평균 응답 시간', 'ms', apiNote]
  ];
  return `<div class="live-overview-heading"><h2 id="live-overview-title">${copy('실시간 현황')}</h2><p>${status}</p></div>
    <dl class="live-metrics" data-current="${!unavailable}">${metrics.map(([key, label, unit, note]) => `<div class="live-metric" data-live-metric="${key}">
      <dt>${copy(label)}${pulse}</dt>
      <dd><span class="metric-value">${Number.isFinite(snapshot?.[key])
        ? quantity(number(snapshot[key]), unit) : '<span class="metric-no-data">—</span>'}</span><small>${copy(note)}</small></dd>
    </div>`).join('')}</dl>`;
}

function metricValue(metric, value) {
  if (value == null) return '<span class="metric-no-data">—</span>';
  if (metric.key === 'average') {
    return durationParts(value).map(([amount, unit]) => quantity(number(amount), unit)).join(' ');
  }
  return quantity(number(metric.peak ? value.value : value), metric.unit);
}

function timeColumn(duration) {
  const seconds = Math.floor(duration / 1000);
  if (seconds === 0) return '0';
  return [Math.floor(seconds / 3600), Math.floor(seconds / 60) % 60, seconds % 60]
    .map(part => String(part).padStart(2, '0')).join(':');
}

function factValue(row, metric) {
  if (row.status === 'uncollected') return '';
  const value = metric.peak ? row[metric.key]?.value : row[metric.key];
  if (metric.key === 'average') {
    const average = Object.hasOwn(row, 'average') ? row.average : row.duration / Math.max(1, row.focusCount);
    return average == null ? '—' : timeColumn(average);
  }
  return value == null ? '—' : number(value);
}

function metricChange(metric, value, priorValue, label) {
  if (value == null || priorValue == null) return '';
  const current = metric.peak ? value.value : value;
  const previous = metric.peak ? priorValue.value : priorValue;
  const change = current - previous;
  if (change === 0) return `<span class="metric-comparison">${copy('{label} 변동 없음', { label: adminText(label) })}</span>`;

  const rising = change > 0;
  const sign = rising ? '+' : '−';
  const isDuration = metric.key === 'average';
  const magnitude = Math.abs(change);
  const amount = isDuration ? durationLabel(Math.round(magnitude / 1000) * 1000) : number(magnitude);
  const minimum = isDuration ? adminText('1초') : '0.1' + (getLanguage() === 'en' ? ' ' : '') + adminText(metric.unit);
  const absolute = amount === '0' ? adminText(rising ? '{value} 미만 증가' : '{value} 미만 감소', { value: minimum })
    : sign + amount + (metric.unit ? (getLanguage() === 'en' ? ' ' : '') + adminText(metric.unit) : '');
  const rate = previous ? number(magnitude / previous * 100) : '0';
  const relative = rate === '0' ? '' : sign + rate + '%';
  return `<span class="metric-comparison" data-trend="${rising ? 'up' : 'down'}">
    <strong><span aria-hidden="true">${rising ? '↑' : '↓'}</span> ${e(relative || absolute)}</strong>
    <span>${copy(label)}${relative ? ' ' + e(absolute) : ''}</span>
  </span>`;
}

function summaryMetric(metric, summary, period, previous, comparisonLabel) {
  const value = summary?.[metric.key];
  let detail = '';
  if (metric.peak && value?.at) detail = metric.key === 'rooms' ? dateKey(value.at) : dateTimeLabel(value.at);
  else if (metric.key === 'average' && period) detail = '집중시간 합계 ÷ 일별 기록 인원 합계';
  else if (metric.key === 'cumulative') detail = '만료·삭제된 발급분 포함';
  const dailyBasis = metric.key === 'average' ? metric.basis : metric.peak ? '당일 최고' : '당일 기준';
  return `<div class="metric"><dt>${copy(metric.label)}${metric.qualifier ? `<small>${copy(metric.qualifier)}</small>` : ''}</dt>
    <dd><span class="metric-value">${metricValue(metric, value)}</span>
      ${previous ? metricChange(metric, value, previous[metric.key], comparisonLabel) : ''}
      ${summary ? `<span class="metric-foot">
        <span>${copy(period ? metric.basis : dailyBasis)}</span>${detail ? `<span class="metric-detail">${copy(detail)}</span>` : ''}
      </span>` : ''}
    </dd></div>`;
}

function analysisColumn(metric) {
  const unit = metric.key === 'average' ? '시:분:초' : metric.unit;
  return `<th scope="col" class="numeric">${copy(metric.column ?? metric.label)}
    <small>${metric.qualifier ? copy(metric.qualifier) + ' · ' : ''}${copy(unit)}</small></th>`;
}

const day = date => `<time datetime="${e(date)}">${e(date)}</time>`;
const days = (start, end) => start === end ? day(start) : `${day(start)} <span>~</span> ${day(end)}`;

function trendPlot(buckets, metric, interval, comparison, partial) {
  if (buckets.every(bucket => !bucket.summary)) return `<p class="trend-empty">${copy('선택한 기간에 집계된 데이터가 없어요.')}</p>`;

  const points = buckets.length === 1 && comparison ? [{ ...comparison, reference: true }, ...buckets] : buckets;
  const values = points.map(point => metric.peak ? point.summary?.[metric.key]?.value : point.summary?.[metric.key]);
  const maximum = Math.max(0, ...values.map(value => value ?? 0));
  const timeMetric = metric.key === 'average';
  const scale = timeMetric ? (maximum >= minuteMs ? minuteMs : 1000) : 1;
  const unit = timeMetric ? (scale === minuteMs ? '분' : '초') : metric.unit;
  const minimumStep = Math.max(1, maximum / scale / 3);
  const magnitude = 10 ** Math.floor(Math.log10(minimumStep));
  const step = [1, 2, 5, 10].map(value => value * magnitude).find(value => value >= minimumStep);
  const ticks = [3, 2, 1, 0].map(value => `<span>${number(value * step)}</span>`).join('');
  const offsets = values.map(value => value == null ? null : value / (scale * step * 3) * 100);
  const path = offsets.map((offset, index) => {
    if (offset == null) return '';
    const command = offsets[index - 1] == null ? 'M' : 'L';
    return `${command}${index + .5} ${100 - offset}`;
  }).join(' ');
  const latest = points.length - 1;
  const details = [];
  const markers = points.map((point, i) => {
    const value = values[i];
    const current = i === latest;
    const previous = points[i - 1];
    const label = point.from === point.to ? point.from : `${point.from} ~ ${point.to}`;
    const displayValue = value == null ? adminText('미수집') : timeMetric ? (value < 1000 ? adminText('0초') : durationLabel(value))
      : number(value) + (getLanguage() === 'en' ? ' ' : '') + adminText(unit);
    let changeLabel = '직전 구간 대비';
    if (previous?.reference) changeLabel = point.from !== point.to ? '직전 기간 대비' : partial ? '전날 전체 대비' : '전날 대비';
    details.push(`<div class="trend-reading" data-trend-reading="${i}"${current ? '' : ' hidden'}>
      <span>${point.reference ? adminText('비교') + ' ' : ''}${days(point.from, point.to)}</span>
      <strong>${e(displayValue)}</strong>
      ${point.summary && previous?.summary ? metricChange(metric, point.summary[metric.key], previous.summary[metric.key], changeLabel) : ''}
      ${point.count > 0 && point.count < point.days ? `<small>${copy('집계 {count}/{total}일', { count: point.count, total: point.days })}</small>` : ''}
    </div>`);
    const tick = point.reference ? adminText('비교') : interval === 'month' ? months.format(new Date(point.from + 'T00:00:00Z'))
      : point.from.slice(5).replace('-', '.');
    const showTick = points.length <= 8 || i === 0 || current || (i % 5 === 0 && latest - i > 2);
    return `<button type="button" class="pixel-button trend-point" data-action="trend-point" data-trend-point="${i}"
      aria-label="${e((point.reference ? adminText('비교') + ' ' : '') + label + ' ' + displayValue)}" aria-pressed="${current}"
      tabindex="${current ? 0 : -1}"${point.reference ? ' data-reference' : ''}${value == null ? ' data-uncollected' : ''}>
      <span class="trend-lane" aria-hidden="true">${value == null ? '<span class="trend-missing">–</span>'
        : `<span class="trend-marker" style="--trend-value:${offsets[i]}%"></span>`}</span>
      <span class="trend-tick" aria-hidden="true">${showTick ? tick : ''}</span>
    </button>`;
  }).join('');

  return `<div class="trend-axis-unit">${copy(unit)}</div>
    <div class="trend-scroll">
      <div class="trend-plot" style="--trend-length:${points.length}">
        <div class="trend-axis" aria-hidden="true">${ticks}</div>
        <div class="trend-track" role="group" aria-label="${copy('{label} 그래프', { label: adminText(metric.label) })}">
          <div class="trend-grid" aria-hidden="true"><span></span><span></span><span></span><span></span></div>
          <svg class="trend-series" viewBox="0 0 ${points.length} 100" preserveAspectRatio="none" aria-hidden="true"${points[0].reference ? ' data-reference' : ''}>
            <path d="${path}" vector-effect="non-scaling-stroke"/>
          </svg>
          ${markers}
        </div>
      </div>
    </div>
    <div class="trend-readings" aria-live="polite">${details.join('')}</div>`;
}

function metricsFor(analysis, tab) {
  const { metrics } = analyticsTabs[tab];
  return analysis.server && tab === 'rooms' ? metrics.map(metric => ({ ...metric, qualifier: null })) : metrics;
}

export function analyticsTrend(analysis, filters, activeTab, chart) {
  const metrics = metricsFor(analysis, activeTab);
  const metric = metrics.find(item => item.key === chart.metrics[activeTab]) ?? metrics[0];
  const canGroup = filters.mode === 'range';
  const interval = canGroup ? chart.interval : 'day';
  const buckets = analysis.buckets ?? analysisBuckets(analysis.rows, interval);
  const basis = interval === 'day' ? '' : metric.basis === '종료일 기준' ? '구간 종료일 기준' : metric.basis.replace('기간', '구간');
  return `<section class="analytics-trend" aria-labelledby="analytics-trend-title">
    <div class="trend-heading">
      <div><h3 id="analytics-trend-title">${copy('변화 추이')}</h3>${basis ? `<small>${copy(basis)}</small>` : ''}</div>
      <div class="trend-controls">
        <select class="pixel-button dropdown-button" id="trend-metric" aria-label="${copy('그래프 지표')}">${options(metrics.map(item =>
          [item.key, item.label]), metric.key)}</select>
        ${canGroup ? `<div class="trend-intervals" role="group" aria-label="${copy('그래프 집계 단위')}">${Object.entries(trendIntervals).map(([id, label]) =>
          btn(label, `data-action="trend-interval" data-interval="${id}" aria-pressed="${interval === id}"`)).join('')}</div>` : ''}
      </div>
    </div>
    ${trendPlot(buckets, metric, interval, analysis.comparison, analysis.to === analysis.today)}
  </section>`;
}

export function analyticsResults(analysis, filters, limit, activeTab = 'focus') {
  const { rows, summary, count, from, to, today, comparison } = analysis;
  const metrics = metricsFor(analysis, activeTab);
  const period = filters.mode === 'range';
  const partial = to === today;
  const comparisonLabel = from !== to ? '직전 기간 대비' : partial ? '전날 전체 대비' : '전날 대비';
  const cards = metrics.map(metric =>
    summaryMetric(metric, summary, period, comparison?.summary, comparisonLabel)).join('');
  const collection = { collecting: '집계 중', uncollected: '미수집' };
  const shown = rows.slice(-limit).reverse();
  const records = shown.map(row => `<tr data-collection="${row.status}"><th scope="row">${day(row.date)}
    ${collection[row.status] ? `<small class="collection-status">${copy(collection[row.status])}</small>` : ''}</th>
    ${metrics.map(metric => `<td class="numeric">${factValue(row, metric)}</td>`).join('')}</tr>`).join('');
  return {
    context: `<div class="summary-period"><span class="summary-dates">${days(from, to)}</span>
      ${partial ? `<span class="collecting-label">${pulse}${copy('오늘 집계 중')}</span>` : ''}
      ${!count ? `<span>${copy('미수집')}</span>` : ''}
    </div>
    ${summary ? `<p class="summary-comparison">${comparison
      ? `${copy('비교')} ${days(comparison.from, comparison.to)}${partial ? ' · ' + copy('하루 전체') : ''}`
      : copy('직전 구간 집계 자료 부족')}</p>` : ''}`,
    cards: `<dl class="metric-cards">${cards}</dl>
    ${period && count && rows.length !== count ? `<p class="summary-note">${copy('미수집 날짜를 제외한 {count}일 기준이에요.', { count: number(count) })}</p>` : ''}`,
    records: `<section class="panel table-panel analytics-records" aria-labelledby="analysis-table-title">
      <div class="panel-heading"><h2 id="analysis-table-title">${copy('날짜별 이용 현황')}</h2>
      <span class="muted">${copy('{count}일', { count: number(rows.length) })}</span></div>
      <div class="table-scroll" role="region" aria-labelledby="analysis-table-title" tabindex="0">
        <table class="analytics-table">
          <thead><tr><th scope="col">${copy('날짜')}</th>${metrics.map(analysisColumn).join('')}</tr></thead>
          <tbody>${records}</tbody>
        </table>
      </div>
      ${rows.length > limit ? `<div class="list-footer">${btn('이전 날짜 더 보기', 'data-action="older-dates"')}</div>` : ''}</section>`
  };
}

function listFilter(panelName, filters, server) {
  if (panelName === 'notices') return `<form class="panel notice-filter" id="list-filter">
    <label><span>${copy('게시 상태')}</span><select class="pixel-button dropdown-button" name="status">
      ${options([['all', '전체'], ['DRAFT', '초안'], ['PUBLISHED', '게시 중']], filters.status)}
    </select></label>
  </form>`;
  const guests = panelName === 'guests';
  const queryLabel = guests ? '닉네임 또는 게스트 ID' : panelName === 'inquiries' ? '제목, 작성자 또는 문의 번호' : '유형, 신고 대상 또는 신고 번호';
  const selectors = guests ?
    `${server ? '' : `<label><span>${copy('접속 상태')}</span><select class="pixel-button dropdown-button" name="online">
      ${options([['all', '전체'], ['online', '접속 중'], ['offline', '미접속']], filters.online)}</select></label>`}
    <label><span>${copy('제재 상태')}</span><select class="pixel-button dropdown-button" name="sanction">
      ${options([['all', '전체'], ['normal', '정상'], ['cafe', '공동 카페 제한'], ['service', '전체 제한'],
        ...(server ? [] : [['limited', '모든 제재'], ['ip', 'IP 차단']])], filters.sanction)}</select></label>` :
    '';
  const statusFilter = guests ? '' : `<fieldset class="queue-filters"><legend class="sr-only">${copy('처리 상태')}</legend>
    ${[['all', '전체'], ...Object.entries(caseStates[panelName])].map(([key, label]) => `<label>
      <input type="radio" name="status" value="${key}"${filters.status === key ? ' checked' : ''}>
      <span class="pixel-button">${copy(label)}</span></label>`).join('')}</fieldset>`;
  return `<form class="panel list-filter${guests ? '' : ' case-filter'}" id="list-filter">
      <label class="search-field"><span>${copy('검색')}</span><span class="search-input">${icon('search')}
        <input type="search" name="query" value="${e(filters.query)}" placeholder="${copy(queryLabel)}" aria-label="${copy(queryLabel)}"></span></label>
      ${selectors}<div class="filter-buttons">${primary('검색')}
        ${btn('초기화', 'data-action="clear-filters"')}</div>${statusFilter}
    </form>`;
}

export function listPage(key, filters, server) {
  const actions = {
    guests: `<a class="pixel-button" href="${ref('guests', 'audit')}">${icon('shield')} ${copy('조치 이력')}</a>`,
    notices: `<a class="pixel-button pixel-primary" href="${ref('notices', 'new')}">${copy('새 공지 등록')}</a>`
  };
  return heading(adminText(menu[key].label), '', actions[key]) + listFilter(key, filters, server) +
    `<div id="ops-results" aria-busy="true">${loading()}</div>`;
}

function identity(panelName, id, heading) {
  return `<a class="table-link" href="${ref(panelName, id)}">${e(heading)}</a>
    <span class="table-sub entity-id">${e(id)}</span>`;
}

export function listResults(key, entries, next, db, busy) {
  const heading = { guests: '게스트 목록', inquiries: '문의 목록', reports: '신고 목록', notices: '공지 목록' }[key];
  const headers = {
    guests: ['닉네임 / 게스트 ID', '권한', '접속 상태', '제재 상태', '최초 접속 시각', '마지막 정상 접속 시각'],
    inquiries: ['제목', '작성자', '접수 시각', '담당자', '처리 상태'],
    reports: ['신고 유형', '신고 대상', '접수 시각', '담당자', '처리 상태'],
    notices: ['제목', '게시 상태', '최초 게시 시각', '수정 시각']
  }[key];
  const rows = entries.map(item => {
    if (key === 'notices') return `<tr><th scope="row">${identity(key, item.id, item.title)}</th>
      <td>${noticeState(item.status)}</td><td>${clock(item.publishedAt)}</td><td>${clock(item.modifiedAt)}</td></tr>`;
    if (key === 'guests') {
      const sanction = sanctionText(item, db);
      return `<tr><th scope="row">${identity(key, item.id, item.nickname)}</th>
        <td>${badge(roleName(item.role), item.role === 'manager' ? 'blue' : 'neutral')}</td>
        <td>${connection(item.online)}</td><td>${sanctionBadge(sanction)}</td>
        <td>${clock(item.first, ' KST')}</td><td>${clock(item.last, ' KST')}</td></tr>`;
    }
    const who = key === 'inquiries' ? item.author : item.target;
    return `<tr><th scope="row">${identity(key, item.id, item.title ?? item.category)}</th>
      <td><span class="row-name">${e(who.nickname)}</span><span class="table-sub entity-id">${e(who.id)}</span></td>
      <td>${clock(item.at)}</td><td>${item.assignee ? e(item.assignee) : copy('미배정')}</td><td>${state(key, item.status)}</td></tr>`;
  }).join('');
  return `<section class="panel table-panel" aria-label="${copy(heading)}"><div class="panel-heading"><h2>${copy(heading)}</h2>
    <span class="muted">${copy(key === 'guests' ? '{count}명 표시' : '{count}건 표시', { count: number(entries.length) })}</span></div>
    ${entries.length ? `<div class="table-scroll"><table><thead><tr>
      ${headers.map(header => `<th scope="col">${copy(header)}</th>`).join('')}
      </tr></thead><tbody>${rows}</tbody></table></div>` : empty('조회 조건에 맞는 항목이 없어요.', 'filter')}
    ${next ? `<div class="list-footer">
      ${btn(busy ? '불러오는 중' : '다음 목록', `data-action="next-slice"${busy ? ' disabled' : ''}`)}
    </div>` : ''}</section>`;
}

function backLink(key, label) {
  return `<a class="pixel-button back-link" href="${ref(key)}">${icon('back')}${copy(label)}</a>`;
}

export function noticeEditor(item) {
  const statusControls = item ? `<div class="heading-badges">${noticeState(item.status)}
    ${btn(item.status === 'PUBLISHED' ? '게시 내리기' : '게시하기', 'data-action="change-notice-status"')}</div>` : '';
  const times = item ? `<dl class="detail-grid notice-editor-times">
    ${field('등록 시각', clock(item.createdAt))}${field('수정 시각', clock(item.modifiedAt))}${field('최초 게시 시각', clock(item.publishedAt))}
  </dl>` : '';
  return backLink('notices', '공지 목록') + heading(adminText(item ? '공지 수정' : '새 공지 등록'), '', statusControls) +
    `<section class="panel notice-editor">${times}<form class="compose-form" data-form="notice-editor">
      <label><span>${copy('공지 제목')}</span><input type="text" name="title" value="${e(item?.title)}" required></label>
      <label><span>${copy('공지 내용')}</span><textarea name="body" rows="9" aria-describedby="notice-markdown-help" required>${e(item?.body)}</textarea></label>
      <p class="notice-markdown-help" id="notice-markdown-help">${copy('마크다운으로 제목, 목록, 링크 등을 작성할 수 있어요.')}</p>
      <p class="form-error" role="alert" hidden></p>
      <div class="form-actions">${primary(item ? '변경 저장' : '초안 등록')}</div>
    </form></section>`;
}

function auditTable(entries) {
  return entries.length ? `<div class="table-scroll"><table class="audit-table"><thead><tr>
      <th scope="col">${copy('담당자')}</th><th scope="col">${copy('대상')}</th><th scope="col">${copy('처리 시각')}</th>
      <th scope="col">${copy('조치 종류')}</th><th scope="col">${copy('사유')}</th><th scope="col">${copy('변경 전')}</th>
      <th scope="col">${copy('변경 후')}</th><th scope="col">${copy('관련 문의·신고')}</th>
    </tr></thead><tbody>${entries.map(entry => `<tr>
      <td>${e(entry.actor)}<span class="table-sub">${copy(operators[entry.role].role)}</span></td>
      <td>${e(entry.nickname)}<span class="table-sub entity-id">${e(entry.targetId)}</span></td>
      <td>${clock(entry.at)}</td><td>${copy(actions[entry.type].label)}</td><td>${e(entry.reason)}</td>
      <td>${e(entry.before)}</td><td>${e(entry.after)}</td>
      <td>${entry.source ? `<a class="table-link entity-id" href="${ref(entry.source.panel, entry.source.id)}">${e(entry.source.id)}</a>` : '—'}</td>
    </tr>`).join('')}</tbody></table></div>` : empty('기록된 조치가 없어요.');
}

export function auditPage(db) {
  return backLink('guests', '사용자 목록') + heading(adminText('관리자 조치 이력'), adminText('게스트에 적용한 조치와 변경 내역을 확인하세요.')) +
    `<section class="panel table-panel"><div class="panel-heading"><h2>${copy('조치 기록')}</h2>
    <span class="muted">${copy('{count}건', { count: number(db.audit.length) })}</span></div>
    ${db.auditWarning ? `<p role="status" class="footnote">${copy(db.auditWarning)}</p>` : ''}${auditTable(db.audit)}</section>`;
}

function sanctionEntries(entries) {
  if (!entries.length) return `<p class="muted inline-empty">${copy('제재 이력이 없어요.')}</p>`;
  return `<ol class="record-list">${entries.map(item => `<li>
    <div><strong>${copy(actions[item.type].label)}</strong>
      ${restrictionActive(item) ? badge('적용 중', 'red') : item.liftedAt ? badge('해제') : item.ends ? badge('만료') : ''}
    </div><p>${e(item.reason)}</p><small>${e(item.actor)} · ${clock(item.at)}${item.ends ? ' ' + copy('· 종료') + ' ' + dateTimeLabel(item.ends) + ' KST' : ''}</small>
    ${item.source ? `<a class="small-link entity-id" href="${ref(item.source.panel, item.source.id)}">${e(item.source.id)}</a>` : ''}
  </li>`).join('')}</ol>`;
}

function actionButton(type, extra = '') {
  return btn(actions[type].label, `data-action="review-action" data-type="${type}" ${extra}`);
}

function relatedCases(db, id) {
  return ['inquiries', 'reports'].map(key => {
    const entries = guestCases(db, id, key);
    return `<div class="linked-cases"><h3>${copy(menu[key].label)} <span>${number(entries.length)}</span></h3>
      ${entries.length ? `<ul>${entries.map(item => `<li><a class="plain-link" href="${ref(key, item.id)}">
        ${shortId(item.id)} ${e(item.title ?? item.category)}</a>${state(key, item.status)}</li>`).join('')}</ul>` :
        `<p class="muted inline-empty">${copy('관련 기록이 없어요.')}</p>`}</div>`;
  }).join('');
}

export function guestDetail(db, guest, revealed, opened = new Set(['limits'])) {
  const related = db.audit.filter(entry => entry.targetId === guest.id);
  const sanctions = db.sanctions.filter(entry => entry.targetId === guest.id);
  const restrictions = sanctions.filter(item => restrictionActive(item));
  const archive = db.histories[guest.id] ?? [];
  const rawIP = revealed?.guestId === guest.id ? revealed.value : revealed === guest.id ? guest.ip : null;
  const ip = e(rawIP ?? guest.maskedIp ?? maskIP(guest.ip));
  const status = sanctionText(guest, db);
  const details = `<dl class="detail-grid">
    ${field('게스트 ID', shortId(guest.id))}${field('권한', copy(roleName(guest.role)))}
    ${field('최초 접속 시각', clock(guest.first, ' KST'))}${field('마지막 정상 접속 시각', clock(guest.last, ' KST'))}
    ${field('마지막 접속 IP', `<span class="ip-field"><span class="entity-id">${ip}</span>${rawIP
      ? btn('가리기', 'data-action="mask-ip"')
      : btn('원문 열람', 'data-action="review-action" data-type="revealIP"')}</span>`)}
    ${field('보관 만료일', clock(guest.expires, ' KST'))}</dl>`;
  const session = `<section class="panel session-panel" data-online="${guest.online === true}" aria-labelledby="guest-session-heading">
    <div class="panel-heading"><h2 id="guest-session-heading">${copy('현재 세션')}</h2>
      ${guest.online == null ? badge('확인 불가') : connection(guest.online)}</div>
    <dl class="detail-grid">
      ${field('접속 모드', copy(guest.mode))}${field('방', copy(guest.room))}${field('좌석', copy(guest.seat))}
      ${field('타이머 상태', copy(guest.timer) + (guest.remaining ? ' · ' + copy('{duration} 남음', { duration: durationLabel(guest.remaining) }) : ''))}
    </dl></section>`;
  const history = archive.length ? `<div class="table-scroll"><table><thead><tr>
    <th scope="col">${copy('날짜')}</th><th scope="col" class="numeric">${copy('누적 집중시간')}</th><th scope="col">${copy('저장 상태')}</th>
    </tr></thead><tbody>${archive.map(item => `<tr><th scope="row">${e(item.date)}</th>
      <td class="numeric">${durationLabel(item.duration)}</td>
      <td>${badge(item.status, item.status === '저장 완료' ? 'green' : 'amber')}</td></tr>`).join('')}</tbody></table></div>` :
    `<p class="muted inline-empty">${copy('집중 기록이 없어요.')}</p>`;
  const actionList = [
    ['limits', '경고 및 이용 제한', 'shield', ['warn','kick','cafeTimed','cafePermanent','serviceTimed','servicePermanent']],
    ['account', '닉네임·권한·보관', 'users', ['rename','resetName','extend',guest.role === 'manager' ? 'demote' : 'promote']],
    ['ip', '접속 IP 관리', 'pulse', [db.blockedIPs[db.server ? guest.id : guest.ip] ? 'unblockIP' : 'blockIP']]
  ].map(([key, label, symbol, types]) => `<details class="action-group" data-action-group="${key}"${opened.has(key) ? ' open' : ''}>
    <summary class="pixel-button">${icon(symbol)}<span>${copy(label)}</span>${icon('chevron')}</summary><div class="action-group-body"><div class="action-grid">
    ${types.map(type => actionButton(type, (type === 'extend' && guest.online)
      || (type === 'kick' && (guest.online === false || guest.mode !== '공동')) || (db.server && type === 'blockIP' && !rawIP) ? 'disabled' : '')).join('')}
    ${db.server && key === 'ip' && !rawIP && !db.blockedIPs[guest.id] ? `<p class="footnote">${copy('IP 원문을 열람한 뒤 차단할 수 있어요.')}</p>` : ''}
    </div>${key === 'account' && guest.online ? `<p class="footnote">${copy('보관 만료일은 미접속 게스트만 연장할 수 있어요.')}</p>` : ''}</div></details>`).join('');
  return backLink('guests', '사용자 목록') + heading(guest.nickname, guest.id, `<div class="heading-badges">
    ${connection(guest.online)}${sanctionBadge(status)}</div>`) +
    `<div class="detail-columns"><div class="detail-stack">
      ${panel('게스트 정보', details + '<div class="jump-links">' +
        [['관련 문의·신고','guest-related'], ['적용 중인 제재','guest-sanctions'], ['조치 이력','guest-audit']].map(([label, id]) =>
          btn(label, `data-action="jump" data-section="${id}"`)).join('') + '</div>')}
      ${session}
      ${panel('날짜별 집중 기록', history)}
      ${panel('관련 문의·신고', relatedCases(db, guest.id), 'guest-related')}
    </div><div class="detail-stack">
      ${panel('관리자 조치', `<div class="action-groups">${actionList}</div><div class="danger-zone">${actionButton('delete', 'data-danger="true"')}</div>`, '', 'panel-operations')}
      ${panel('적용 중인 제재', restrictions.length ? sanctionEntries(restrictions) + `<div class="action-grid">
        ${restrictions.map(item => actionButton('lift', `data-sanction="${e(item.id)}" aria-label="${copy('{name} 해제', { name: adminText(actions[item.type].label) })}"`)).join('')}</div>` :
        `<p class="muted inline-empty">${copy('적용 중인 제재가 없어요.')}</p>`, 'guest-sanctions', restrictions.length ? 'panel-warning' : '')}
      ${panel('과거 제재 이력', sanctionEntries(sanctions))}
    </div></div>
    <section id="guest-audit" class="panel table-panel audit-detail"><div class="panel-heading"><h2>${copy('이 게스트의 조치 이력')}</h2></div>${auditTable(related)}</section>`;
}

function attachmentList(files) {
  return files.length ? `<div class="attachments"><h3>${copy('첨부자료')}</h3>${files.map((file, i) =>
    `<button class="pixel-button file-button" type="button" data-action="attachment" data-index="${i}">
      ${icon('file')}<span>${e(file.name)}</span>${icon('chevron')}</button>`).join('')}</div>` :
    `<p class="muted inline-empty">${copy('첨부자료 없음')}</p>`;
}

function caseMeta(item, key, role) {
  const claim = item.status !== 'done' && (!item.assignee || item.mine === undefined);
  const reassign = key === 'inquiries' && role === 'admin' && item.status === 'progress' && item.mine !== undefined;
  return `<dl class="detail-grid">
    ${field('접수 시각', clock(item.at))}${field('담당자', item.assignee ? e(item.assignee) : copy('미배정'))}
    ${field('처리 상태', state(key, item.status))}
    ${claim ? field('배정', btn('담당하기', 'data-action="claim-case"')) : ''}
    ${reassign ? field('배정', btn('담당자 변경', 'data-action="reassign-inquiry"')) : ''}</dl>`;
}

function contextCard(db, who, role, heading, kind = 'sender') {
  const guest = db.guests.find(item => item.id === who.id);
  return `<div class="context-card context-${kind}"><h3>${copy(heading)}</h3>
    <div class="context-name"><strong>${e(guest?.nickname ?? who.nickname)}</strong> ${shortId(who.id)}</div>
    ${guest ? `<div class="context-status">
      ${connection(guest.online)}${sanctionBadge(sanctionText(guest, db))}</div>
      <dl class="detail-grid compact">${field('모드·방', [guest.mode, guest.room, guest.seat].filter(Boolean).map(value => copy(value)).join(' · '))}
      ${field('마지막 정상 접속', clock(guest.last, ' KST'))}</dl>` : `<p class="muted inline-empty">${copy('게스트 자료 없음')}</p>`}
    ${who.id && role === 'admin' ? `<a class="small-link" href="${ref('guests', who.id)}">${copy('게스트 상세 보기')}</a>` : ''}</div>`;
}

export function inquiryDetail(db, item, role, channel = 'reply') {
  const record = db.histories[item.author.id]?.find(entry => entry.date === item.recordDate);
  const recordView = item.recordDate ? panel('문의한 날짜의 집중 기록', `<dl class="detail-grid">
    ${field('기록 날짜', e(item.recordDate))}${field('누적 집중시간', record ? durationLabel(record.duration) : '0')}
    ${field('저장 상태', record ? badge(record.status, record.status === '저장 완료' ? 'green' : 'amber') : badge('저장 기록 없음'))}</dl>`, '', 'panel-info') : '';
  const messages = item.messages.length ? `<ol class="record-list">${item.messages.map(message => `<li>
      <div>${badge(message.kind === 'memo' ? '내부 메모' : '사용자 답변', message.kind === 'memo' ? 'amber' : 'green')}
      <small>${e(message.author)} · ${clock(message.at)}</small></div><p class="preserve">${e(message.body)}</p>
    </li>`).join('')}</ol>` : `<p class="muted inline-empty">${copy('아직 작성한 답변이나 메모가 없어요.')}</p>`;
  const assignedElsewhere = db.server && Boolean(item.assignee) && !item.mine;
  const compose = (type, label, placeholder, button) => `<form class="compose-form" id="compose-${type}" data-form="inquiry-${type}"${channel === type ? '' : ' hidden'}>
    <label><span>${copy(label)}</span><textarea name="body" rows="4" maxlength="1600" placeholder="${copy(placeholder)}" required${assignedElsewhere || (db.server && type === 'reply' && item.status === 'done') ? ' disabled' : ''}>${e(type === 'reply' ? item.answerDraft : item.internalMemo)}</textarea></label>
    <div class="form-actions">${assignedElsewhere || (db.server && type === 'reply' && item.status === 'done') ? '' : primary(button)}</div></form>`;
  const editor = `<div class="inquiry-editor" data-channel="${channel}"><div class="compose-switch" role="group" aria-label="${copy('작성 대상')}">
    ${[['reply', '사용자 답변', 'message'], ['memo', '내부 메모', 'file']].map(([type, label, symbol]) =>
      `<button type="button" class="pixel-button" data-action="compose-channel" data-channel="${type}"
        aria-controls="compose-${type}" aria-pressed="${channel === type}">${icon(symbol)}${copy(label)}</button>`).join('')}
    </div>${compose('reply', '사용자에게 보낼 답변', '작성자에게 안내할 내용을 입력해 주세요.', '답변 등록')}
    ${compose('memo', '운영자 내부 메모', '운영팀이 함께 확인할 메모를 입력해 주세요.', '내부 메모 저장')}</div>`;
  const priorSanctions = db.sanctions.filter(entry => entry.targetId === item.author.id);
  return backLink('inquiries', '문의 목록') + heading(item.title, item.id, state('inquiries', item.status)) +
    `<div class="detail-columns"><div class="detail-stack">
      ${panel('문의 내용', `<p class="case-body preserve">${e(item.body)}</p>` + attachmentList(item.files))}
      ${recordView}
      ${panel('답변 작성', editor, 'inquiry-composer', 'panel-reply')}
      ${panel('답변 및 메모 이력', messages)}
    </div><div class="detail-stack">
      ${panel('처리 정보', caseMeta(item, 'inquiries', role), '', 'panel-info')}
      ${panel('작성자 정보', contextCard(db, item.author, role, '작성자'))}
      ${panel('작성자의 제재 이력', sanctionEntries(priorSanctions))}
    </div></div>`;
}

export function reportDetail(db, item, role) {
  const target = db.guests.find(guest => guest.id === item.target.id);
  const history = db.sanctions.filter(entry => entry.targetId === item.target.id);
  const linked = history.filter(entry => entry.source?.panel === 'reports' && entry.source.id === item.id);
  const current = linked[0];
  const canReview = !db.server || item.mine || !item.assignee;
  const types = ['warn','kick','cafeTimed','cafePermanent','serviceTimed','servicePermanent']
    .filter(type => canAct(role, type) && (role === 'admin' || canReview));
  const moderation = target ? `<div class="action-target"><span>${copy('제재 대상')}</span><strong>${e(target.nickname)}</strong>${shortId(target.id)}</div><div class="action-grid">
    ${types.map(type => actionButton(type, type === 'kick' && (target.online === false || target.mode !== '공동') ? 'disabled' : '')).join('')}
    </div>${current ? `<div class="message-preview notice-target"><strong>${copy('제재 대상 안내')}</strong><p class="preserve">${e(current.notice)}</p></div>` : ''}` :
    `<p class="muted inline-empty">${copy('신고 대상의 게스트 자료가 없어요.')}</p>`;
  const resolution = item.resolution ? `<dl class="detail-grid">
    ${field('조치 여부', badge(item.resolution.outcome === 'action' ? '조치 적용' : '조치 없음', 'green'))}
    ${field('담당자', e(item.resolution.author))}${field('완료 시각', clock(item.resolution.at))}
    ${field('판단 사유', e(item.resolution.reason))}</dl>
    <div class="message-preview notice-sender"><strong>${copy('신고자에게 안내한 결과')}</strong><p class="preserve">${e(item.resolution.reply)}</p></div>
    ${current ? `<div class="message-preview notice-target"><strong>${copy('제재 대상에게 안내한 내용')}</strong><p class="preserve">${e(current.notice)}</p></div>` : ''}` :
    canReview ? `<form class="compose-form" data-form="report-result"><fieldset class="choice-line"><legend>${copy('조치 여부')}</legend>
      <label><input name="outcome" type="radio" value="action" ${current ? 'checked' : ''} required> ${copy('조치 적용')}</label>
      <label><input name="outcome" type="radio" value="dismiss" ${current ? '' : 'checked'}> ${copy('조치 없음')}</label>
    </fieldset><label><span>${copy('판단 사유')}</span><textarea name="reason" rows="2" maxlength="800" required>${e(item.internalReview)}</textarea></label>
    <label><span>${copy('신고자에게 보낼 처리 결과')}</span><textarea name="reply" rows="4" maxlength="1600" required>${e(item.publicResult)}</textarea></label>
    <div class="form-actions">${primary('처리 결과 확인')}</div></form>` : `<p>${copy('담당 운영자가 처리할 수 있어요.')}</p>`;
  return backLink('reports', '신고 목록') + heading(item.category, item.id, state('reports', item.status)) +
    `<div class="detail-columns"><div class="detail-stack">
      ${panel('신고 내용', `<dl class="detail-grid incident-grid">
        ${field('발생 시각', clock(item.incidentAt))}${field('발생한 방', copy(item.room))}
        ${field('신고 당시 닉네임', e(item.incidentName))}${field('당시 대상 ID', shortId(item.target.id))}</dl>
        <p class="case-body preserve">${e(item.body)}</p>` + attachmentList(item.files))}
      ${item.status === 'done' ? '' : panel('제재 조치', moderation, '', 'panel-warning')}
      ${panel(item.status === 'done' ? '처리 결과' : '처리 결과 작성', resolution, '', 'panel-reply')}
    </div><div class="detail-stack">
      ${panel('처리 정보', caseMeta(item, 'reports'), '', 'panel-info')}
      ${panel('관련 게스트', contextCard(db, item.reporter, role, '신고자') + contextCard(db, item.target, role, '신고 대상', 'target'))}
      ${panel('대상의 제재 이력', sanctionEntries(history))}
    </div></div>`;
}

function dialogFrame(title, markup) {
  return `<div class="dialog-head"><h2 id="ops-dialog-title">${e(title)}</h2>
    <button type="button" class="pixel-button icon-button dialog-close" data-action="close-dialog" aria-label="${copy('닫기')}">${icon('close')}</button></div>${markup}`;
}

function dialogActions(label, back = false) {
  return `<div class="dialog-actions">${btn(back ? '뒤로' : '취소',
    back ? 'data-action="edit-action"' : 'data-action="close-dialog"')}${primary(label)}</div>`;
}

export function reassignDialog(candidates) {
  return dialogFrame(adminText('담당자 변경'), `<form class="dialog-form" data-form="reassign-inquiry">
    <label><span>${copy('새 담당자')}</span><select name="assignee" class="pixel-button dropdown-button" required>
      ${options([['', '담당자를 선택해 주세요.'], ...candidates.map(item => [item.operatorId, item.displayName])], '')}</select></label>
    <label><span>${copy('재배정 사유')}</span><textarea name="reason" rows="3" maxlength="800" required></textarea></label>
    ${dialogActions('담당자 변경')}</form>`);
}

export function actionDialog(action, guest, current, values, review, source) {
  const { type, sanctionId } = action;
  const definition = actions[type];
  const title = review ? '조치 적용 확인' : definition.label;
  const target = `<dl class="detail-grid confirm-target">
    ${field('대상', e(guest.nickname) + ' ' + shortId(guest.id))}
    ${field('조치', copy(definition.label))}
    ${source ? field('관련 건', shortId(source.id)) : ''}</dl>`;
  const impact = type === 'delete' ? `<div class="impact"><strong>${copy('영향받는 자료')}</strong>
    <p>${copy('게스트 프로필, 접속 정보와 날짜별 집중 기록을 삭제해요. 문의·신고 처리 기록과 과거 발급 집계는 보관해요.')}</p></div>` : '';
  const permission = ['promote','demote'].includes(type) ?
    `<div class="message-preview"><strong>${copy('권한 변경')}</strong><p>${copy(roleName(guest.role))} → ${copy(type === 'promote' ? '매니저' : '게스트')}</p></div>` : '';
  const lifted = sanctionId ? `<p class="impact">${copy(actions[current.type].label)} · ${e(current.reason)}</p>` : '';
  const blockDuration = action.server && type === 'blockIP' ? `<p class="impact">${copy('IP 차단은 1시간 동안 적용돼요.')}</p>` : '';
  const related = action.related.length ? `<label><span>${copy('관련 문의·신고')}</span><select class="pixel-button dropdown-button" name="related">
    ${options([['', '선택 안 함'], ...action.related.map(item => [item.panel + '/' + item.id, `${adminText(menu[item.panel].label)} ${item.id}`])], values?.related ?? '')}</select></label>` : '';
  const fields = `${related}<label><span>${copy('조치 사유')}</span><textarea name="reason" rows="3" maxlength="800" required>${e(values?.reason)}</textarea></label>
    ${type === 'rename' ? `<label><span>${copy('새 닉네임')}</span><input name="nickname" value="${e(values?.nickname ?? guest.nickname)}" maxlength="16" required></label>` : ''}
    ${definition.term ? `<label><span>${copy(type === 'extend' ? '새 보관 만료일' : '종료 시각')} (KST)</span>
      <input name="ends" type="datetime-local" value="${e(values?.ends ?? dateTimeInput((type === 'extend' ? guest.expires : Date.now()) + 24 * 60 * minuteMs))}" required></label>` : ''}`;
  const reviewFields = `<dl class="detail-grid preview-grid">${field('사유', e(values?.reason))}
    ${action.preview ? field('변경 전', e(action.preview.before)) + field('변경 후', e(action.preview.after)) : ''}
    ${type === 'rename' ? field('새 닉네임', e(values?.nickname)) : ''}
    ${definition.term ? field(type === 'extend' ? '새 보관 만료일' : '종료 시각', e(values?.ends?.replace('T', ' ')) + ' KST') : ''}</dl>
    ${definition.moderation ? `<div class="message-preview"><strong>${copy('제재 대상에게 안내할 내용')}</strong>
      <p class="preserve">${e(values?.reason)}${definition.term ? '\n' + copy('기한') + ' ' + e(values?.ends?.replace('T', ' ')) + ' KST'
        : type.endsWith('Permanent') ? '\n' + copy('기한 무기한') : ''}</p></div>` : ''}`;
  return dialogFrame(adminText(title), `<form class="dialog-form" data-form="${review ? 'confirm-action' : 'prepare-action'}">
    ${target}${impact}${permission}${lifted}${blockDuration}${review ? reviewFields : fields}
    <p class="form-error" role="alert" hidden></p>${dialogActions(review ? '조치 적용' : '내용 확인', review)}</form>`);
}

export function reportResultDialog(item, values, applied) {
  return dialogFrame(adminText('신고 처리 결과 확인'), `<form class="dialog-form" data-form="confirm-result">
    <dl class="detail-grid confirm-target">${field('신고 번호', shortId(item.id))}
    ${field('대상', e(item.target.nickname) + ' ' + shortId(item.target.id))}
    ${field('신고자', e(item.reporter.nickname) + ' ' + shortId(item.reporter.id))}
    ${field('처리 결과', copy(values.outcome === 'action' ? '조치 적용' : '조치 없음'))}${field('판단 사유', e(values.reason))}</dl>
    <div class="message-preview notice-sender"><strong>${copy('신고자에게 보낼 결과')}</strong><p class="preserve">${e(values.reply)}</p></div>
    ${applied ? `<div class="message-preview notice-target"><strong>${copy('제재 대상에게 안내한 사유와 기한')}</strong><p class="preserve">${e(applied.notice)}</p></div>` : ''}
    <p class="form-error" role="alert" hidden></p>${dialogActions('처리 완료')}</form>`);
}

export function attachmentDialog(file) {
  return dialogFrame(file.name, `<div class="dialog-form"><pre class="attachment-preview">${e(file.content)}</pre>
    <div class="dialog-actions">${btn('닫기', 'data-action="close-dialog"')}</div></div>`);
}

export function resetDialog() {
  return dialogFrame(adminText('시연 데이터 초기화'), `<form class="dialog-form" data-form="reset-demo">
    <p>${copy('이 브라우저에 저장한 시연 답변, 메모, 조치 기록을 지우고 초기 예시를 다시 불러와요.')}</p>
    <p class="form-error" role="alert" hidden></p>${dialogActions('초기화')}</form>`);
}
