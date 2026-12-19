import { addDays, dailyFacts, dateKey, dayMs, dayStart, dateTimeLabel, kstDateTime, minuteMs } from './analytics.js';

export const operators = {
  admin: { name: '박서윤', role: '관리자', initials: '서' },
  manager: { name: '김지민', role: '매니저', initials: '지' }
};

export const menu = {
  analytics: { label: '서비스 분석', icon: 'chart', roles: ['admin'] },
  guests: { label: '사용자 관리', icon: 'users', roles: ['admin'] },
  inquiries: { label: '문의사항', icon: 'message', roles: ['admin', 'manager'] },
  reports: { label: '신고 처리', icon: 'flag', roles: ['admin', 'manager'] },
  notices: { label: '공지사항', icon: 'file', roles: ['admin'], requiresServer: true }
};

export const caseStates = {
  inquiries: { open: '접수', progress: '처리 중', done: '답변 완료' },
  reports: { open: '접수', progress: '검토 중', done: '처리 완료' }
};

export const actions = {
  warn: { label: '경고', manager: true, moderation: true },
  kick: { label: '공동 카페 강제 퇴장', manager: true, moderation: true },
  cafeTimed: { label: '기간제 공동 카페 이용 제한', manager: true, moderation: true, term: true },
  cafePermanent: { label: '무기한 공동 카페 이용 제한', moderation: true },
  serviceTimed: { label: '기간제 전체 서비스 이용 제한', moderation: true, term: true },
  servicePermanent: { label: '무기한 전체 서비스 이용 제한', moderation: true },
  lift: { label: '이용 제한 해제', target: '제재' },
  blockIP: { label: 'IP 차단' },
  unblockIP: { label: 'IP 차단 해제' },
  revealIP: { label: 'IP 원문 열람' },
  rename: { label: '닉네임 변경' },
  resetName: { label: '닉네임 초기화' },
  extend: { label: '보관 만료일 연장', term: true },
  promote: { label: '매니저 승급' },
  demote: { label: '매니저 강등' },
  delete: { label: '게스트 삭제' }
};

const restrictionKinds = ['cafeTimed', 'cafePermanent', 'serviceTimed', 'servicePermanent'];
const storeKey = 'kkagong-ops-demo-v1';
const sampleNames = [
  '모닝페이퍼', '책갈피', '유자차', '밤산책', '초록노트', '은하수', '새벽토끼', '마일로', '노란연필',
  '소소한집중', '바닐라빈', '민트페이지', '초코스콘', '고요한책상', '포근한달', '레몬티', '단청', '플랫화이트',
  '갈피', '토스트', '은빛나무', '해질녘', '한쪽책장', '크림소다', '여름연필', '참새', '우유거품',
  '노을빛', '마지막페이지', '밀크티', '한강고양이', '도서관창가', '종이별', '라임', '별송이', '감자칩',
  '구름한잔', '빗소리', '꼬마책상', '다람쥐', '마당', '잎새', '잔잔한물결', '주말카페', '컴포트',
  '오후라떼', '새벽토끼', '연두잎', '코코아', '따뜻한담요', '차가운라떼', '어느봄', '작은모카', '느린편지'
];

export function allowed(role, panel, connected = true) {
  return Object.hasOwn(menu, panel) && menu[panel].roles.includes(role) && (connected || !menu[panel].requiresServer);
}

export function canAct(role, type) {
  return Object.hasOwn(actions, type) && (role === 'admin' || role === 'manager' && actions[type].manager === true);
}

export function roleName(value) {
  return value === 'manager' ? '매니저' : '게스트';
}

export function maskIP(ip) {
  return ip ? ip.split('.').slice(0, 3).join('.') + '.•••' : '—';
}

export function restrictionActive(item, now = Date.now()) {
  return restrictionKinds.includes(item.type) && !item.liftedAt && (item.ends === null || item.ends > now);
}

export function sanctionText(guest, db, now = Date.now()) {
  if (db.server && db.blockedIPs[guest.id]) return 'IP 차단';
  if (db.blockedIPs[guest.ip]) return 'IP 차단';
  const current = db.sanctions.filter(item => item.targetId === guest.id && restrictionActive(item, now));
  if (current.some(item => item.type.startsWith('service'))) return '전체 제한';
  return current.length ? '공동 카페 제한' : db.server ? guest.scope : '정상';
}

function seeded(seed) {
  return () => {
    seed = Math.imul(seed, 1664525) + 1013904223 | 0;
    return (seed >>> 0) / 4294967296;
  };
}

function dayActivity(date, ledger, quiet) {
  const start = dayStart(date);
  const random = seeded(Math.floor(start / dayMs) * 37);
  const time = minutes => start + minutes * minuteMs;
  if (quiet) return { focus: [], visits: [], rooms: [] };
  const focus = [];
  const visits = [];
  for (const [index, guest] of ledger.entries()) {
    if (guest.first >= start + dayMs || index < 4 || random() < .33 && guest.first < start) continue;
    const entered = Math.max(guest.first, time(440 + Math.floor(random() * 870)));
    const left = Math.min(start + dayMs, entered + (45 + Math.floor(random() * 205)) * minuteMs);
    if (entered >= left) continue;
    visits.push({ id: guest.id, start: entered, end: left });
    let from = entered + (2 + Math.floor(random() * 14)) * minuteMs;
    for (let block = 0; block < 3 && from < left; block++) {
      const span = (block === 0 && index % 7 === 0 ? 6 : 12 + Math.floor(random() * 50)) * minuteMs;
      const end = Math.min(left, from + span);
      focus.push({ id: guest.id, start: from, end });
      if (index % 7 === 0 || random() < .25) break;
      from = end + (6 + Math.floor(random() * 22)) * minuteMs;
    }
  }
  const rooms = Array.from({ length: 7 + Math.floor(random() * 11) }, (_, index) => {
    const begin = 432 + Math.floor(random() * 670);
    return { id: 'ROOM-' + index, start: time(begin), end: time(Math.min(1440, begin + 116 + Math.floor(random() * 350))) };
  });
  return { focus, visits, rooms };
}

function snapshot(db, id) {
  const guest = db.guests.find(guest => guest.id === id);
  return { id, nickname: guest?.nickname ?? '게스트' };
}

export function seedDatabase(now = Date.now()) {
  const today = dateKey(now);
  const collectedSince = addDays(today, -24);
  const started = dayStart(today);
  const ledger = sampleNames.map((_, index) => {
    const age = Math.round((sampleNames.length - 1 - index) ** 1.22 * .45);
    const id = 'G-' + (1001 + index);
    const localMinute = (420 + index * 19 % 470) * minuteMs;
    const issued = started - age * dayMs + (age === 0 ? Math.min(localMinute, now - started) : localMinute);
    return { id, issued, first: issued + (index % 13 === 0 ? dayMs : 0) };
  });
  const guests = ledger.slice(4).map(({ id, issued, first }, i) => {
    const index = i + 4;
    const online = index % 4 === 0 || index === 45 || index === 46;
    const last = Math.max(first, now - (online ? (index % 22 + 3) * minuteMs : (1 + index % 8) * dayMs + index * 23 * minuteMs));
    const mode = online ? index !== 45 && index % 3 === 0 ? '개인' : '공동' : null;
    const subnet = ['192.0.2', '198.51.100', '203.0.113'][index % 3];
    return {
      id, nickname: sampleNames[index], role: index === 26 || index === 41 ? 'manager' : 'guest',
      first: Math.min(first, now), last: Math.min(last, now), issued, online, mode,
      room: mode === '공동' ? '공동 카페 ' + String(index % 5 + 1).padStart(2, '0') : mode ? '마이룸' : null,
      seat: mode ? ['창가 ' + (index % 4 + 1) + '번', '중앙 테이블', '책상'][index % 3] : null,
      timer: online ? ['집중 중', '휴식 중', '대기 중'][index % 3] : '종료',
      remaining: online && index % 3 !== 2 ? (11 + index % 17) * minuteMs : null,
      ip: subnet + '.' + (index * 17 % 209 + 12),
      expires: Math.min(last, now) + 30 * dayMs
    };
  });
  const facts = {};
  const histories = Object.fromEntries(guests.map(guest => [guest.id, []]));
  for (let date = collectedSince; date <= today; date = addDays(date, 1)) {
    const { row, focusByGuest } = dailyFacts(date, ledger, dayActivity(date, ledger, date === addDays(today, -9)), now);
    facts[date] = row;
    for (const [id, duration] of Object.entries(focusByGuest)) {
      histories[id]?.unshift({ date, duration, status: date === today ? '집계 중' : '저장 완료' });
    }
  }
  const db = { version: 1, collectedSince, ledger, guests, histories, facts, inquiries: [], reports: [], sanctions: [], audit: [], blockedIPs: {} };
  const guest = id => snapshot(db, 'G-' + id);
  const since = hours => now - hours * 60 * minuteMs;
  const document = (name, content) => ({ name, content });
  const focusDate = histories['G-1038']?.find(record => record.date < today)?.date ?? addDays(today, -1);
  const inquiryExamples = [
    ['집중 시간이 기록에 보이지 않아요', 1038, 1, 'open',
      '어제 창가 자리에서 집중 타이머를 사용했는데 내 공책에 기록이 일부 보이지 않아요. 해당 날짜의 저장 상태를 확인해 주세요.',
      [document('타이머 기록 메모.txt', '집중 타이머가 종료된 뒤 내 공책을 열었습니다. 두 번째 세션의 저장 상태를 확인해 주세요.')], focusDate],
    ['마이룸 설정이 저장되지 않아요', 1047, 3, 'progress',
      '브라우저를 다시 열면 마이룸 조명 설정이 초기값으로 돌아옵니다.', [document('재현 환경.txt', '데스크톱 브라우저에서 마이룸 조명 밝기를 변경한 다음 다시 접속했습니다.')]],
    ['닉네임 변경 방법이 궁금해요', 1030, 6, 'open', '처음 설정한 닉네임을 어디에서 바꿀 수 있나요?'],
    ['공동 카페 이용 제한 확인', 1044, 8, 'progress', '다시 공동 카페에 들어갈 수 있는 시각을 확인하고 싶어요.'],
    ['노트북에서 소리가 들리지 않아요', 1045, 10, 'open', '커피를 주문하고 자리로 이동했는데 타이머 완료 소리가 들리지 않아요.'],
    ['집중 기록 저장 여부 문의', 1025, 19, 'done', '브라우저를 닫기 전에 종료한 세션이 저장됐을까요?', [], addDays(today, -2)],
    ['창가 자리 선택이 풀렸어요', 1046, 22, 'done', '접속을 다시 하면 선택했던 자리가 비어 있더라도 다른 자리에서 시작해요.'],
    ['공지 알림은 어디서 보나요', 1020, 30, 'done', '새 공지가 올라왔다는 표시가 뜬 후 공지를 찾지 못했어요.']
  ];
  db.inquiries = inquiryExamples.map(([title, id, hours, status, body, files = [], recordDate], i) => ({
    id: 'INQ-' + (241 - i), title, author: guest(id), at: since(hours), assignee: status === 'open' ? null : i % 2 ? '김지민' : '박서윤',
    status, body, files, recordDate, messages: status === 'done' ?
      [{ kind: 'reply', author: i % 2 ? '김지민' : '박서윤', at: since(hours - 1), body: '접수하신 내용을 확인했어요. 추가로 확인이 필요하면 문의를 남겨 주세요.' }] : []
  }));
  const reportExamples = [
    ['채팅 비매너', 1049, 1046, .8, 'open', '공동 카페에서 다른 사람을 비하하는 표현을 반복해서 사용했습니다.', '공동 카페 02',
      [document('신고 당시 채팅 발췌.txt', '21:08  대화 도중 특정 이용자를 대상으로 부적절한 표현이 반복되었습니다.\n시연용 발췌 내용입니다.')]],
    ['부적절한 닉네임', 1036, 1040, 2, 'progress', '다른 이용자를 공격하는 닉네임을 사용하고 있습니다.', '공동 카페 01', [], '초록별01'],
    ['반복 스팸', 1033, 1044, 5, 'open', '같은 문장을 연속해서 게시해 이용에 방해가 되었습니다.', '공동 카페 03'],
    ['공동 카페 이용 방해', 1045, 1047, 9, 'open', '공동 카페에 들어왔다 나가기를 반복하면서 다른 사용자를 방해했습니다.', '공동 카페 02'],
    ['채팅 비매너', 1041, 1046, 28, 'done', '다른 이용자에게 공격적인 메시지를 보냈습니다.', '공동 카페 02'],
    ['반복 스팸', 1018, 1034, 30, 'done', '공동 카페에 같은 내용을 여러 번 입력했습니다.', '공동 카페 04']
  ];
  db.reports = reportExamples.map(([category, reporter, target, hours, status, body, room, files = [], incidentName], i) => ({
    id: 'RPT-' + (92 - i), category, reporter: guest(reporter), target: guest(target), room, incidentName: incidentName ?? guest(target).nickname,
    incidentAt: since(hours + .18), at: since(hours), assignee: status === 'open' ? null : '김지민', status, body, files,
    resolution: status === 'done' ? { outcome: i === 4 ? 'action' : 'dismiss', reason: i === 4 ? '당시 채팅에서 반복된 비하 표현을 확인했습니다.' : '첨부 내용과 운영 기록에서 제재할 근거를 확인하기 어려웠습니다.',
      reply: i === 4 ? '신고하신 내용을 확인하고 대상에게 경고를 안내했습니다.' : '내용을 검토했으며 이번 건은 조치 없이 마무리했습니다.', at: since(hours - .5), author: '김지민' } : null
  }));
  const firstWarning = { id: 'ACT-0001', type: 'warn', source: { panel: 'reports', id: 'RPT-88' },
    actor: '김지민', role: 'manager', targetId: 'G-1046', nickname: guest(1046).nickname, at: since(27.5),
    reason: '공동 카페 채팅 규칙 위반', before: '경고 없음', after: '경고 안내', ends: null,
    notice: '공동 카페 채팅 규칙 위반으로 경고가 적용되었습니다.' };
  const limited = { id: 'ACT-0002', type: 'cafeTimed', source: null, actor: '박서윤', role: 'admin', targetId: 'G-1044',
    nickname: guest(1044).nickname, at: since(7), reason: '반복 메시지로 다른 이용자 방해', before: '정상', after: '기간제 공동 카페 제한',
    ends: since(-13), notice: '반복 메시지로 다른 이용자 방해. 종료 ' + dateTimeLabel(since(-13)) };
  db.audit = [limited, firstWarning];
  db.sanctions = [limited, firstWarning];
  return db;
}

export function openDemo(storage = globalThis.localStorage) {
  let stored;
  try { stored = JSON.parse(storage.getItem(storeKey)); } catch {}
  let db = stored?.version === 1 ? stored : seedDatabase();
  return {
    get current() { return db; },
    change(mutate) {
      const next = structuredClone(db);
      const result = mutate(next);
      storage.setItem(storeKey, JSON.stringify(next));
      db = next;
      return result;
    },
    reset() {
      const next = seedDatabase();
      storage.setItem(storeKey, JSON.stringify(next));
      db = next;
    }
  };
}

export function slice(items, cursor, size = 9) {
  const start = cursor ? items.findIndex(item => item.id === cursor) + 1 : 0;
  const page = items.slice(start, start + size);
  return { items: page, next: start + page.length < items.length ? page.at(-1).id : null };
}

export function filterGuests(db, filters, now) {
  const search = filters.query.trim().toLocaleLowerCase('ko');
  const categories = { normal: '정상', cafe: '공동 카페 제한', service: '전체 제한', ip: 'IP 차단' };
  return db.guests.filter(guest => {
    const matched = !search || [guest.nickname, guest.id].some(value => value.toLocaleLowerCase('ko').includes(search));
    const connected = filters.online === 'all' || guest.online === (filters.online === 'online');
    const sanction = sanctionText(guest, db, now);
    const restriction = filters.sanction === 'all' || sanction === categories[filters.sanction] ||
      (filters.sanction === 'limited' && sanction !== '정상');
    return matched && connected && restriction;
  }).sort((a, b) => b.issued - a.issued || b.id.localeCompare(a.id));
}

export function guestCases(db, id, panel) {
  return db[panel].filter(item => panel === 'inquiries' ? item.author.id === id : item.target.id === id || item.reporter.id === id);
}

export function filterCases(db, panel, filters) {
  const search = filters.query.trim().toLocaleLowerCase('ko');
  return db[panel].filter(item => {
    const identity = panel === 'inquiries' ? [item.title, item.author.id, item.author.nickname] : [item.category, item.target.id, item.target.nickname];
    const matched = [item.id, ...identity].some(value => value.toLocaleLowerCase('ko').includes(search));
    return matched && (filters.status === 'all' || filters.status === item.status);
  });
}

function required(text, error) {
  const value = String(text ?? '').trim();
  if (!value) throw new Error(error);
  return value;
}

function relatedCase(db, source) {
  if (!source || !['inquiries', 'reports'].includes(source.panel)) return null;
  return db[source.panel].find(item => item.id === source.id) ?? null;
}

function leaveCafe(guest) {
  if (guest.mode !== '공동') return;
  Object.assign(guest, { mode: null, room: null, seat: null, timer: '종료', remaining: null });
}

export function applyAction(db, role, type, id, values, source, now = Date.now()) {
  if (!canAct(role, type)) throw new Error('현재 권한에서 이 조치를 적용할 수 없어요.');
  const guest = db.guests.find(item => item.id === id);
  if (!guest) throw new Error('게스트 정보를 찾을 수 없어요.');
  const action = actions[type];
  const related = relatedCase(db, source);
  if (source && !related) throw new Error('관련 문의나 신고를 찾을 수 없어요.');
  if (role === 'manager' && (source?.panel !== 'reports' || related?.target.id !== id || related.status === 'done')) {
    throw new Error('매니저 조치는 검토 중인 신고의 대상에게 적용할 수 있어요.');
  }
  if (source?.panel === 'reports' && related.target.id !== id) throw new Error('신고 대상이 일치하지 않아요.');
  if (source?.panel === 'inquiries' && related.author.id !== id) throw new Error('문의 작성자가 일치하지 않아요.');
  const reason = required(values.reason, '조치 사유를 입력해 주세요.');
  const ends = action.term ? kstDateTime(String(values.ends)) : null;
  if (action.term && (!Number.isFinite(ends) || ends <= now)) throw new Error('종료 시각을 현재보다 늦게 설정해 주세요.');
  let before = sanctionText(guest, db, now);
  let after = action.label;
  let notice = null;
  switch (type) {
    case 'warn':
      before = '경고 전';
      notice = reason;
      break;
    case 'kick':
      if (!guest.online || guest.mode !== '공동') throw new Error('공동 카페에 접속 중인 게스트만 퇴장시킬 수 있어요.');
      before = guest.room;
      leaveCafe(guest);
      notice = reason;
      break;
    case 'lift': {
      const restriction = db.sanctions.find(item => item.id === values.sanctionId && item.targetId === id);
      if (!restriction || !restrictionActive(restriction, now)) throw new Error('적용 중인 제재를 선택해 주세요.');
      before = actions[restriction.type].label;
      restriction.liftedAt = now;
      after = sanctionText(guest, db, now);
      break;
    }
    case 'blockIP':
      if (db.blockedIPs[guest.ip]) throw new Error('이미 차단한 IP예요.');
      before = '허용';
      db.blockedIPs[guest.ip] = { at: now, reason };
      for (const affected of db.guests.filter(item => item.ip === guest.ip)) {
        Object.assign(affected, { online: false, mode: null, room: null, seat: null, timer: '종료', remaining: null });
      }
      after = '차단';
      break;
    case 'unblockIP':
      if (!db.blockedIPs[guest.ip]) throw new Error('차단 중인 IP가 없어요.');
      before = '차단';
      delete db.blockedIPs[guest.ip];
      after = '허용';
      break;
    case 'revealIP':
      before = '마스킹';
      after = '운영자가 원문 열람';
      break;
    case 'rename':
    case 'resetName': {
      before = guest.nickname;
      const nickname = type === 'rename' ? required(values.nickname, '새 닉네임을 입력해 주세요.') : '게스트 ' + id.slice(2);
      if (nickname.length > 16) throw new Error('닉네임은 16자까지 입력할 수 있어요.');
      guest.nickname = nickname;
      after = nickname;
      break;
    }
    case 'extend':
      if (guest.online) throw new Error('미접속 게스트의 보관 만료일만 연장할 수 있어요.');
      if (ends <= guest.expires) throw new Error('현재 만료일보다 늦은 시각을 선택해 주세요.');
      before = dateTimeLabel(guest.expires);
      guest.expires = ends;
      after = dateTimeLabel(ends);
      break;
    case 'promote':
    case 'demote': {
      const next = type === 'promote' ? 'manager' : 'guest';
      if (guest.role === next) throw new Error('이미 같은 권한이 적용되어 있어요.');
      before = roleName(guest.role);
      guest.role = next;
      after = roleName(next);
      break;
    }
    case 'delete':
      before = '프로필 및 집중 기록 보관 중';
      db.guests = db.guests.filter(item => item.id !== id);
      delete db.histories[id];
      after = '프로필·개인 집중 기록·접속 정보 삭제';
      break;
    default:
      leaveCafe(guest);
      if (type.startsWith('service')) Object.assign(guest, { online: false, mode: null, room: null, seat: null, timer: '종료', remaining: null });
      notice = reason + '\n기한 ' + (ends ? dateTimeLabel(ends) + ' KST' : '무기한');
      break;
  }
  const entry = {
    id: 'ACT-' + String(db.audit.length + 1).padStart(4, '0'), type, source: source ?? null,
    targetId: id, nickname: guest.nickname, actor: operators[role].name, role, at: now, reason,
    before, after, ends, notice
  };
  db.audit.unshift(entry);
  if (action.moderation) db.sanctions.unshift(entry);
  if (related && action.moderation && related.status === 'open') {
    related.status = 'progress';
    related.assignee ||= operators[role].name;
  }
  return entry;
}

export function updateCase(db, role, panel, id, operation, values = {}, now = Date.now()) {
  if (!['inquiries', 'reports'].includes(panel) || !allowed(role, panel)) throw new Error('현재 권한에서 처리할 수 없어요.');
  const item = db[panel].find(entry => entry.id === id);
  if (!item) throw new Error('처리할 건을 찾을 수 없어요.');
  const author = operators[role].name;
  if (operation === 'claim') {
    if (item.status === 'done') throw new Error('이미 처리가 완료됐어요.');
    item.assignee = author;
    item.status = 'progress';
  } else if (panel === 'inquiries' && ['reply', 'memo'].includes(operation)) {
    const body = required(values.body, operation === 'reply' ? '사용자에게 보낼 답변을 입력해 주세요.' : '내부 메모를 입력해 주세요.');
    item.messages.push({ kind: operation, author, at: now, body });
    item.assignee ||= author;
    if (operation === 'reply') item.status = 'done';
    else if (item.status === 'open') item.status = 'progress';
  } else if (panel === 'reports' && operation === 'resolve') {
    if (item.status === 'done') throw new Error('이미 처리가 완료됐어요.');
    const reason = required(values.reason, '판단 사유를 입력해 주세요.');
    const reply = required(values.reply, '신고자에게 보낼 처리 결과를 입력해 주세요.');
    const outcome = String(values.outcome);
    const hasAction = db.sanctions.some(entry => entry.source?.panel === panel && entry.source.id === id);
    if (outcome !== 'action' && outcome !== 'dismiss') throw new Error('조치 결과를 선택해 주세요.');
    if (outcome === 'action' && !hasAction) throw new Error('제재 조치를 먼저 적용해 주세요.');
    if (outcome === 'dismiss' && hasAction) throw new Error('이 신고에 적용한 조치가 있어요. 조치 적용을 선택해 주세요.');
    item.resolution = { outcome, reason, reply, at: now, author };
    item.assignee ||= author;
    item.status = 'done';
  } else {
    throw new Error('지원하지 않는 처리 방식이에요.');
  }
  return item;
}
