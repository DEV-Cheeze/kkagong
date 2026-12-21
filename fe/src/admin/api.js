import { api } from '../api.js';
import { dateKey, datesFor, kstDateTime } from './analytics.js';
import { adminText } from './localization.js';

const states = { RECEIVED: 'open', IN_PROGRESS: 'progress', UNDER_REVIEW: 'progress', ANSWERED: 'done', RESOLVED: 'done' };
const reportTypes = {
  OFFENSIVE_BEHAVIOR: '타인에게 불쾌감을 줌', INAPPROPRIATE_NICKNAME: '부적절한 닉네임',
  INAPPROPRIATE_TASK_TITLE: '부적절한 할 일 제목', BUG_ABUSE: '버그 악용',
  UNAUTHORIZED_SOFTWARE: '비인가 프로그램 또는 봇 사용', OTHER: '기타'
};
const scopes = { normal: 'FULL_ACCESS', cafe: 'PRIVATE_STUDY', service: 'RESTRICTED' };
const scopeLabels = { FULL_ACCESS: '정상', PRIVATE_STUDY: '공동 카페 제한', RESTRICTED: '전체 제한' };
const sanctionTypes = {
  warn: 'WARNING', kick: 'ROOM_KICK', cafeTimed: 'SHARED_ROOM_RESTRICTION', cafePermanent: 'SHARED_ROOM_RESTRICTION',
  serviceTimed: 'FULL_SERVICE_RESTRICTION', servicePermanent: 'FULL_SERVICE_RESTRICTION'
};
const timerStates = { READY: '대기', RUNNING: '진행 중', PAUSED: '일시 정지' };
const read = (path, options) => api('/admin' + path, options);
const id = value => value == null ? '' : String(value);
const time = value => value ? Date.parse(value) : null;
const seoulTime = value => value
  ? Date.parse(/(?:Z|[+-]\d{2}:\d{2})$/i.test(value) ? value : value + '+09:00')
  : null;
const who = value => ({ id: id(value?.guestId), nickname: value?.nickname ?? '' });
const savedFocus = item => ({ date: item.focusDate, duration: item.totalFocusMs,
  status: item.saveStatus === 'SAVED' ? '저장 완료' : item.saveStatus === 'RETRY_PENDING' ? '재시도 대기' : '저장 대기' });

export const adminSession = () => read('/auth/me');

async function write(path, method, body) {
  const { headerName, token } = await read('/auth/csrf');
  return read(path, { method, body, headers: { [headerName]: token } });
}

export async function adminLogin(credentials) {
  await write('/auth/login', 'POST', credentials);
  return adminSession();
}

export const adminLogout = () => write('/auth/logout', 'POST');

function guestRow(data, scope) {
  const seat = data.membership?.assignment;
  return {
    ...who({ guestId: data.guestId, nickname: data.profile?.nickname ?? data.nickname }),
    role: data.role === 'MANAGER' ? 'manager' : 'guest', online: data.online ?? null,
    first: seoulTime(data.createdAt), last: seoulTime(data.lastSeenAt), expires: seoulTime(data.expiresAt),
    maskedIp: data.lastAccessIp?.maskedIp, mode: data.membership ? (seat ? '공동' : '개인') : '',
    room: id(seat?.roomId), seat: seat ? String(seat.seatIndex + 1) : '',
    timer: timerStates[data.timer?.status], remaining: data.timer?.remainingMs ?? null,
    scope: scopeLabels[data.sanctionStatus ?? scope] ?? null
  };
}

function inquiry(data, operatorId) {
  const assignee = data.assignee?.displayName || id(data.assignee?.operatorId);
  return {
    id: id(data.inquiryId), title: data.title ?? '—', body: data.body, at: time(data.createdAt),
    author: who(data.author), status: states[data.status], assignee,
    mine: data.assignee?.operatorId === operatorId, answerDraft: data.answerDraft, internalMemo: data.internalMemo,
    files: (data.attachments ?? []).map(file => ({ id: file.attachmentId, name: file.originalFilename })),
    recordDate: data.dailyFocus?.focusDate,
    messages: [
      ...(data.publicAnswer ? [{ kind: 'reply', author: assignee, at: time(data.answeredAt), body: data.publicAnswer }] : []),
      ...(data.internalMemo ? [{ kind: 'memo', author: assignee, at: null, body: data.internalMemo }] : [])
    ]
  };
}

function report(data, operatorId) {
  const assignee = id(data.assigneeOperatorId);
  return {
    id: id(data.reportId), category: reportTypes[data.type] ?? data.type, body: data.description,
    at: time(data.createdAt), status: states[data.status], assignee, mine: data.assigneeOperatorId === operatorId,
    target: who(data.currentTarget ?? data.target), reporter: who(null), files: [],
    incidentAt: time(data.incident?.occurredAt), room: id(data.incident?.roomId), incidentName: data.incident?.targetNickname,
    internalReview: data.internalReview, publicResult: data.publicResult,
    resolution: data.resultType ? { outcome: data.resultType === 'ACTION_APPLIED' ? 'action' : 'dismiss',
      reply: data.publicResult, reason: data.internalReview, at: time(data.resolvedAt), author: assignee } : null
  };
}

function notice(data) {
  return {
    id: id(data.noticeId), title: data.title, body: data.body, status: data.status,
    publishedAt: time(data.firstPublishedAt), createdAt: seoulTime(data.createdAt), modifiedAt: seoulTime(data.lastModifiedAt)
  };
}

function auditRow(data, nickname) {
  const ends = time(data.expiresAt);
  const sanction = Object.keys(sanctionTypes).find(type => sanctionTypes[type] === data.type
    && (!type.endsWith('Timed') || ends) && (!type.endsWith('Permanent') || !ends));
  return {
    id: id(data.auditId), sanctionId: id(data.sanctionId), type: data.action === 'RELEASE' ? 'lift' : sanction,
    source: data.reportId == null ? null : { panel: 'reports', id: id(data.reportId) }, targetId: id(data.guestId),
    nickname, actor: id(data.actorOperatorId), role: data.actorRole === 'MANAGER' ? 'manager' : 'admin',
    at: time(data.createdAt), reason: data.reason, before: '', after: '', ends
  };
}

async function readAll(path, field, query, signal) {
  const rows = [];
  let page = 0;
  let response;
  do {
    response = await read(path, { query: { ...query, page, size: 100 }, signal });
    rows.push(...response[field]);
    page++;
  } while (page < response.totalPages);
  return rows;
}

export const emptyAdminData = () => ({ server: true, guests: [], inquiries: [], reports: [], notices: [], sanctions: [],
  audit: [], histories: {}, blockedIPs: {} });

export function createAdminApi(operator) {
  const knownBlocks = new Map();
  const recentSanctions = new Map();
  function mapRow(panel, item, scope) {
    if (panel === 'guests') return guestRow(item, scope);
    if (panel === 'notices') return notice(item);
    return (panel === 'inquiries' ? inquiry : report)(item, operator.operatorId);
  }

  async function list(panel, filters, cursor, limit, signal) {
    const query = {};
    const search = panel === 'notices' ? '' : filters.query.trim().toLowerCase();
    if (panel === 'guests') query.sanctionStatus = scopes[filters.sanction];
    if (panel === 'reports') query.status = { open: 'RECEIVED', progress: 'UNDER_REVIEW', done: 'RESOLVED' }[filters.status];
    if (panel === 'notices' && ['DRAFT', 'PUBLISHED'].includes(filters.status)) query.status = filters.status;
    const { size = 40 } = cursor ?? {};
    let page = cursor ? cursor.page : 0;
    let buffered = cursor?.buffered ?? [];
    while (buffered.length < limit && page !== null) {
      const result = await read('/' + panel, { query: { ...query, page, size }, signal });
      const rows = result[panel].map(row => mapRow(panel, row, query.sanctionStatus)).filter(row => {
        if (panel === 'inquiries' && filters.status !== 'all' && filters.status !== row.status) return false;
        if (!search) return true;
        const terms = panel === 'guests' ? [row.nickname] : panel === 'inquiries'
          ? [row.title, row.author.nickname] : [row.category, adminText(row.category), row.target.nickname];
        return [...terms, row.id].some(term => term.toLowerCase().includes(search));
      });
      buffered = buffered.concat(rows);
      page = result.page + 1 < result.totalPages ? result.page + 1 : null;
    }
    const items = buffered.slice(0, limit);
    buffered = buffered.slice(limit);
    return { items, next: page !== null || buffered.length ? { page, buffered, size } : null };
  }

  const audit = (query, signal) => readAll('/sanctions/history', 'audits', query, signal);

  function applyAudit(db, data, guest) {
    const entries = data.map(row => auditRow(row, guest?.nickname));
    const lifted = new Map(entries.filter(row => row.type === 'lift').map(row => [row.sanctionId, row.at]));
    db.audit = entries.filter(row => row.type);
    db.sanctions = db.audit.filter(row => row.type !== 'lift').map(row => ({ ...row, id: row.sanctionId, liftedAt: lifted.get(row.sanctionId) }));
  }

  async function detail(panel, key, signal, reportTarget) {
    const db = emptyAdminData();
    if (panel === 'guests' && key === 'audit') {
      const [sanctions, blocks] = await Promise.all([
        audit({}, signal), readAll('/ip-blocks/history', 'audits', {}, signal).catch(error => {
          if (error.status === 401 || signal?.aborted) throw error;
          db.auditWarning = 'IP 차단 이력을 불러오지 못했어요.';
          return [];
        })
      ]);
      applyAudit(db, sanctions);
      db.audit.push(...blocks.map(row => ({
        type: row.newBlocked ? 'blockIP' : 'unblockIP', actor: id(row.actorOperatorId), role: 'admin',
        targetId: id(row.blockId), reason: row.reason, at: time(row.createdAt),
        before: row.previousBlocked ? '차단' : '허용', after: row.newBlocked ? '차단' : '허용'
      })));
      db.audit.sort((a, b) => b.at - a.at);
      return db;
    }
    if (!/^\d+$/.test(key)) return db;
    const data = await read(`/${panel}/${key}`, { signal });
    if (panel === 'notices') db.notices = [notice(data)];
    else if (panel === 'guests') {
      const guest = guestRow(data);
      db.guests = [guest];
      db.histories[key] = (data.dailyFocus ?? []).map(savedFocus);
      const [inquiries, reports, sanctions] = await Promise.all([
        readAll('/inquiries', 'inquiries', { guestId: key }, signal),
        readAll('/reports', 'reports', { targetGuestId: key }, signal),
        audit({ guestId: key }, signal)
      ]);
      db.inquiries = inquiries.map(item => mapRow('inquiries', item));
      db.reports = reports.map(item => mapRow('reports', item));
      applyAudit(db, sanctions, guest);
    } else if (panel === 'inquiries') {
      const item = inquiry(data, operator.operatorId);
      db.inquiries = [item];
      if (data.dailyFocus && item.author.id) db.histories[item.author.id] = [savedFocus(data.dailyFocus)];
      if (item.author.id && operator.role === 'ADMIN') {
        const guest = await read(`/guests/${item.author.id}`, { signal }).then(guestRow).catch(ignoreUnavailable);
        if (guest) db.guests = [guest];
        applyAudit(db, await audit({ guestId: item.author.id }, signal), guest);
      }
    } else {
      const item = report(data, operator.operatorId);
      if (!item.target.id && reportTarget) item.target = reportTarget;
      db.reports = [item];
      if (data.currentTarget) db.guests = [{ ...item.target, online: null, mode: data.currentTarget.roomId == null ? '개인' : '공동', room: id(data.currentTarget.roomId) }];
      if (item.target.id && operator.role === 'ADMIN') {
        const [guest, sanctions] = await Promise.all([
          read(`/guests/${item.target.id}`, { signal }).then(guestRow).catch(ignoreUnavailable),
          audit({ guestId: item.target.id }, signal)
        ]);
        if (guest) db.guests = [guest];
        applyAudit(db, sanctions, guest);
      } else if (recentSanctions.has(key)) db.sanctions = recentSanctions.get(key);
    }
    const guest = db.guests[0];
    const rule = guest && knownBlocks.get(guest.id);
    if (rule && time(rule.expiresAt) > Date.now()) db.blockedIPs[guest.id] = rule;
    return db;
  }

  return {
    list, detail,
    createNotice(body) { return write('/notices', 'POST', body).then(notice); },
    updateNotice(key, body) { return write(`/notices/${key}`, 'PATCH', body).then(notice); },
    changeNoticeStatus(key, status) { return write(`/notices/${key}/status`, 'PATCH', { status }).then(notice); },
    async realtime() {
      const data = await read('/statistics/realtime');
      return { measuredAt: time(data.measuredAt), onlineUsers: data.activeGuestCount,
        openPublicRooms: data.openRoomCount, apiAverageMs: data.averageHttpResponseMs, connectedSockets: true };
    },
    async analysis(filters, interval, signal) {
      const today = dateKey();
      const dates = datesFor(filters, today);
      const unit = filters.mode === 'range' ? interval.toUpperCase() : 'DAY';
      const { current, previous } = await read('/statistics/period', { query: { ...dates, unit }, signal });
      const analysis = period(current);
      const comparison = period(previous);
      return { ...analysis, today, comparison: comparison.count ? comparison : null, server: true };
    },
    attachment(key, file) { return read(`/inquiries/${key}/attachments/${file.id}`, { binary: true }); },
    claim(panel, key) { return write(`/${panel}/${key}/assignee`, 'PUT'); },
    assignees() { return read('/inquiries/assignee-candidates'); },
    reassign(key, to, reason) {
      return write(`/inquiries/${key}/assignee`, 'PATCH', { assigneeOperatorId: Number(to), reason: reason.trim() });
    },
    async answer(key, operation, body) {
      if (operation === 'memo') return write(`/inquiries/${key}/internal-memo`, 'PATCH', { internalMemo: body });
      await write(`/inquiries/${key}/answer-draft`, 'PATCH', { answerDraft: body });
      return write(`/inquiries/${key}/answer/confirm`, 'POST');
    },
    async resolve(key, { reason, reply, outcome }) {
      await write(`/reports/${key}/review`, 'PATCH', { internalReview: reason, publicResult: reply });
      return write(`/reports/${key}/resolve`, 'POST', { resultType: outcome === 'action' ? 'ACTION_APPLIED' : 'NO_ACTION' });
    },
    async action(pending, guest, revealedIP) {
      const { type, sanctionId, values, selectedSource } = pending;
      const reason = values.reason.trim();
      const base = `/guests/${guest.id}`;
      const reportId = selectedSource?.panel === 'reports' ? Number(selectedSource.id) : undefined;
      if (sanctionTypes[type]) {
        const expiresAt = values.ends ? new Date(kstDateTime(values.ends)).toISOString() : null;
        const result = await write(base + '/sanctions', 'POST', { type: sanctionTypes[type], reason, expiresAt, reportId });
        if (reportId !== undefined) {
          const key = id(reportId);
          const sanctions = recentSanctions.get(key) ?? [];
          sanctions.unshift({ id: id(result.sanctionId), type, targetId: guest.id, source: selectedSource,
            reason, at: time(result.appliedAt), ends: time(result.expiresAt), notice: reason, actor: id(operator.operatorId) });
          recentSanctions.set(key, sanctions);
        }
        return result;
      }
      switch (type) {
        case 'lift': return write(`${base}/sanctions/${sanctionId}/release`, 'POST', { reason });
        case 'revealIP': return write(base + '/last-access-ip/reveal', 'POST', { reason });
        case 'rename': return write(base + '/nickname', 'PATCH', { reason, nickname: values.nickname.trim() });
        case 'resetName': return write(base + '/nickname/reset', 'POST', { reason });
        case 'extend': return write(base + '/retention', 'PATCH', { reason, expiresAt: values.ends });
        case 'promote': case 'demote':
          return write(base + '/role', 'PATCH', { reason, role: type === 'promote' ? 'MANAGER' : 'GUEST' });
        case 'delete': return write(base, 'DELETE', { reason });
        case 'blockIP': {
          const ipAddress = revealedIP?.guestId === guest.id ? revealedIP.value : null;
          if (!ipAddress) throw new Error('IP 원문을 열람한 뒤 차단할 수 있어요.');
          const result = await write('/ip-blocks', 'POST', { ipAddress, reason });
          knownBlocks.set(guest.id, result);
          return result;
        }
        case 'unblockIP': {
          const block = knownBlocks.get(guest.id);
          if (!block) throw new Error('차단 ID를 확인하지 못했어요.');
          const result = await write(`/ip-blocks/${block.blockId}/release`, 'POST', { reason });
          knownBlocks.delete(guest.id);
          return result;
        }
        default: throw new Error('지원하지 않는 조치예요.');
      }
    }
  };
}

function ignoreUnavailable(error) {
  if (error.status === 403 || error.status === 404) return null;
  throw error;
}

function peak(data, count, at) {
  return data?.[count] == null ? null : { value: data[count], at: time(data[at]) };
}

function period(range) {
  let cumulative = range.cumulativeIssuedCount;
  const rows = [...range.days].reverse().map(day => {
    const { date, issuedCount: issued, revisitCount: returning, activityPeak: activity, focus } = day;
    const rooms = peak(activity, 'openRoomCount', 'openRoomAt');
    const concurrent = peak(activity, 'connectedGuestCount', 'connectedGuestAt');
    const status = focus.status === 'IN_PROGRESS' ? 'collecting'
      : issued == null && returning == null && !rooms && !concurrent && focus.qualifiedGuestCount == null ? 'uncollected' : 'collected';
    const row = { date, status, rooms, concurrent, returning, issued, cumulative, qualified: focus.qualifiedGuestCount,
      average: focus.averageFocusMs, duration: focus.totalFocusMs };
    if (cumulative != null && issued != null) cumulative -= issued;
    else cumulative = null;
    return row;
  }).reverse();
  const values = key => rows.map(row => row[key]).filter(value => value != null);
  const sum = array => array.reduce((total, value) => total + value, 0);
  const mean = array => array.length ? sum(array) / array.length : null;
  const maximum = array => array.reduce((best, point) => !best || point.value > best.value ? point : best, null);
  const qualified = values('qualified');
  const count = rows.filter(row => row.status !== 'uncollected').length;
  const summary = count ? {
    qualified: mean(qualified), average: sum(qualified) ? sum(values('duration')) / sum(qualified) : null,
    rooms: maximum(values('rooms')), concurrent: maximum(values('concurrent')), returning: mean(values('returning')),
    issued: values('issued').length ? sum(values('issued')) : null, cumulative: range.cumulativeIssuedCount
  } : null;
  const buckets = range.buckets.length ? range.buckets.map(bucket => ({
    from: bucket.from, to: bucket.to, days: bucket.dayCount,
    count: rows.filter(row => row.date >= bucket.from && row.date <= bucket.to && row.status !== 'uncollected').length,
    summary: bucket.status === 'NO_DATA' ? null : {
      rooms: peak(bucket.activityPeak, 'openRoomCount', 'openRoomAt'),
      concurrent: peak(bucket.activityPeak, 'connectedGuestCount', 'connectedGuestAt'),
      returning: bucket.averageDailyRevisitCount, issued: bucket.issuedCount,
      qualified: bucket.focus.averageDailyQualifiedGuestCount, average: bucket.focus.averageFocusMs,
      cumulative: rows.find(row => row.date === bucket.to)?.cumulative
    }
  })) : rows.map(row => ({ from: row.date, to: row.date, days: 1, count: Number(row.status !== 'uncollected'),
    summary: row.status === 'uncollected' ? null : row }));
  return { rows, buckets, summary, count, from: range.from, to: range.to };
}
