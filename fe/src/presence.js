import { readSharedTableProp } from './personal-style.js';
import { api } from './api.js';
import { remainingCoffee } from './coffee-state.js';
import { guestProfile, roomDrinkId, roomDrinkType } from './guest-api.js';

const reportTypes = {
  harassment: 'OFFENSIVE_BEHAVIOR', nickname: 'INAPPROPRIATE_NICKNAME',
  'bug-abuse': 'BUG_ABUSE', 'unauthorized-program': 'UNAUTHORIZED_SOFTWARE', other: 'OTHER'
};
const rooms = '/rooms';
const publicTaskRefreshMs = 20_000;
const coffeeOrderNoticeMs = 5000;

function elapsedPublicFocus(timer, until) {
  if (timer?.phase !== 'FOCUS' || timer.status !== 'RUNNING') return 0;
  const end = Math.min(Date.parse(timer.endsAt), until);
  const start = Date.parse(timer.serverNow);
  return Number.isFinite(end - start) ? Math.max(0, end - start) : 0;
}

function visitor(participant, seats) {
  const profile = guestProfile(participant.profile);
  const { timer, coffee, coffeeReceivedAt } = participant;
  return {
    id: participant.participationId, seat: seats[participant.seatIndex],
    nickname: profile.nickname, avatar: profile.avatar, drink: profile.order,
    ...readSharedTableProp(participant.tableProp),
    drinkMs: coffee?.remainingMs, drinkAt: coffeeReceivedAt,
    drinkUntil: coffee ? coffeeReceivedAt + coffee.drainingMs : 0,
    focused: timer?.phase === 'FOCUS' && (timer.status === 'RUNNING' || timer.status === 'PAUSED'),
    activity: timer?.status !== 'RUNNING' ? 'idle' : timer.phase === 'FOCUS' ? 'focus' : 'break',
    joinedAt: Date.parse(participant.visitStartedAt), focusMs: participant.visitFocusMs ?? 0,
    focusAt: participant.focusReceivedAt ?? 0,
    focusUntil: (participant.focusReceivedAt ?? 0) + elapsedPublicFocus(timer, Infinity),
    taskTitle: participant.shareCurrentTask === false || typeof participant.currentTaskTitle !== 'string'
      ? '' : participant.currentTaskTitle
  };
}

function taskList(tasks, count) {
  return { items: tasks.map(task => task.title), more: Math.max(0, count - tasks.length) };
}

export function attachCafePresence({
  stomp, isGuest, isInCafe, getSeats, getCoffee,
  getTableProp = () => undefined,
  onCoffeeOrder = () => {},
  onCheerNote, onMembers,
  onSeatResult, onSeatLost, onGuest, onGuestPending, onNotice, onError,
  onBarista = () => {}
}) {
  let assignment;
  let room;
  let membershipVersion = 0;
  let enabled = false;
  let checking;
  let leaving;
  let joinTimeout;
  let roomRetry;
  let seatTimeout;
  let confirmed = false;
  let pendingSeat;
  let updatingSeat = false;
  let watched;
  let nameplatesVisible = false;
  let nameplateRefreshTimer;
  let status;
  let pendingOrder;

  function report(next) {
    if (status === next) return;
    status = next;
    onNotice(next);
  }

  function finishSeat(accepted, error) {
    if (!pendingSeat) return;
    const seat = pendingSeat.seat;
    clearTimeout(seatTimeout);
    pendingSeat = null;
    if (accepted) confirmed = true;
    onSeatResult({ seat, accepted, seated: confirmed && Boolean(assignment), error });
  }

  function clearGuest() {
    if (!watched) return;
    watched.request?.controller.abort();
    watched.request = null;
    watched.details = null;
  }

  function clearRoom() {
    clearTimeout(roomRetry);
    clearGuest();
    clearTimeout(room?.coffeeRetry);
    clearTimeout(room?.propRetry);
    room?.unsubscribe();
    room = null;
    onMembers([], null);
  }

  function emitBaristaMembership(current, visitors) {
    const previous = current.baristaVisitors;
    current.baristaVisitors = visitors;
    const event = current.baristaMembershipEvent;
    if (!event || event.revision > current.revision) return;
    current.baristaMembershipEvent = null;
    // A snapshot alone does not indicate a new arrival or departure.
    if (!previous) return;
    const joining = event.type === 'ROOM_MEMBER_JOINED';
    for (const [guestKey, { nickname, participationId }] of joining ? visitors : previous) {
      if (participationId !== event.data.participationId || (joining ? previous : visitors).has(guestKey)) continue;
      onBarista({
        type: joining ? 'welcome' : 'farewell', nickname, guestKey, receivedAt: event.receivedAt,
        isCurrent: () => room === current && (joining
          ? current.baristaVisitors.get(guestKey)?.participationId === participationId
          : !current.baristaVisitors.has(guestKey))
      });
      break;
    }
  }

  function emitBaristaOrder(current, member, order) {
    const { guestId, participationId } = member;
    onBarista({ ...order, guestKey: guestId ?? participationId,
      isCurrent: () => room === current && current.members.has(participationId) });
  }

  function emitMembers(current) {
    const seats = getSeats();
    const members = [];
    const visitors = new Map();
    for (const member of current.members.values()) {
      const { participationId, guestId } = member;
      if (participationId === assignment?.participationId) continue;
      const guest = visitor(member, seats);
      members.push(guest);
      if (guest.nickname) visitors.set(guestId ?? participationId, { nickname: guest.nickname, participationId });
    }
    emitBaristaMembership(current, visitors);
    for (const [id, order] of current.baristaOrders) {
      const member = current.members.get(id);
      if (!member) continue;
      current.baristaOrders.delete(id);
      emitBaristaOrder(current, member, order);
    }
    const self = current.members.get(assignment?.participationId);
    onMembers(members, current.members.size, undefined, self ? visitor(self, seats) : null);
    report('connected');
    syncCoffee(current);
    syncTableProp(current);
    flushCoffeeOrders();
  }

  async function syncTableProp(current = room) {
    if (!current || current !== room || !confirmed || !assignment || !stomp.connected
      || current.loading) return;
    const { participationId, seatIndex } = assignment;
    const member = current.members.get(participationId);
    if (!member || member.seatIndex !== seatIndex || !Object.hasOwn(member, 'tableProp')) return;
    const tableProp = getTableProp(getSeats()[seatIndex]);
    if (!tableProp) return;
    const previous = current.propIntent;
    if (previous?.participationId !== participationId || previous.seatIndex !== seatIndex
      || previous.tableProp !== tableProp) {
      current.propIntent = { participationId, seatIndex, tableProp, resolved: false };
      clearTimeout(current.propRetry);
      current.propRetry = null;
    }
    const intent = current.propIntent;
    // An update made in another tab should not be overwritten by replaying a completed choice.
    if (intent.resolved || current.propRequest || current.propRetry) return;
    if (tableProp === member.tableProp) {
      intent.resolved = true;
      return;
    }

    current.propRequest = true;
    let reload = false;
    let saved = false;
    try {
      await api(rooms + '/me/table-prop', {
        method: 'PATCH', body: { participationId, tableProp, expectedRevision: current.revision }
      });
      intent.resolved = true;
      current.propSyncFailed = false;
      saved = true;
      reload = current.members.get(participationId)?.tableProp !== tableProp;
    } catch (error) {
      if (room !== current) return;
      if (error.status === 409) {
        // A room update may have changed the revision or the seat assignment.
        await readMembership().catch(() => {});
        reload = true;
      } else {
        if (!current.propSyncFailed) onError('다른 이용자에게 소품을 공유하지 못했어요.');
        current.propSyncFailed = true;
        if (!error.status || error.status >= 500) {
          current.propRetry = setTimeout(() => {
            current.propRetry = null;
            syncTableProp(current);
          }, 2500);
        }
      }
    } finally {
      current.propRequest = false;
    }
    if (room !== current) return;
    if (reload) loadRoom(current);
    else if (saved) syncTableProp(current);
  }

  async function syncCoffee(current = room) {
    if (!current || current !== room || !confirmed || !assignment || !stomp.connected
      || current.loading || current.coffeePending || current.coffeeRetry) return;
    const { participationId } = assignment;
    const member = current.members.get(participationId);
    if (!member || !Object.hasOwn(member, 'coffee')) return;
    const coffee = getCoffee();
    if (!coffee) return;

    const now = Date.now();
    const ms = remainingCoffee(coffee, now);
    const drainingMs = Math.min(ms, Math.max(0, coffee.until - now));
    const until = drainingMs ? now + drainingMs : 0;
    const previous = current.coffeeSample;
    // Other clients can animate from one sample until the amount or draining period changes.
    if (previous?.participationId === participationId
      && Math.abs(remainingCoffee(previous, now) - ms) < 250
      && Math.abs((previous.until > now ? previous.until : 0) - until) < 250) return;

    const sent = { ms, since: now, until, participationId };
    current.coffeePending = true;
    try {
      await api(rooms + '/me/coffee', {
        method: 'PATCH', body: { participationId, remainingMs: ms, drainingMs }
      });
      current.coffeeSample = sent;
    } catch (error) {
      if (room !== current) return;
      if (error.code === 'ROOM_PARTICIPATION_CHANGED') await readMembership().catch(() => {});
      else if (error.status && error.status < 500) {
        current.coffeeSample = sent;
        onError('커피 잔량을 다른 이용자에게 공유하지 못했어요.');
        return;
      }
      if (room === current) current.coffeeRetry = setTimeout(() => {
        current.coffeeRetry = null;
        syncCoffee(current);
      }, 2500);
      return;
    } finally {
      current.coffeePending = false;
    }
    syncCoffee(current);
  }

  function flushCoffeeOrders() {
    if (!assignment || !confirmed || !stomp.connected || !pendingOrder) return;
    const { participationId } = assignment;
    const { drinkType, until } = pendingOrder;
    pendingOrder = null;
    if (until <= Date.now()) return;
    api(rooms + '/me/coffee-orders', { method: 'POST', query: { participationId, drinkType } })
      .catch(error => onError(error.message));
  }

  function applyRoomEvent(current, event) {
    const data = event.data;
    const id = data.participationId;
    if (event.type === 'ROOM_MEMBER_JOINED') return current.members.has(id);
    if (event.type === 'ROOM_MEMBER_LEFT') {
      current.members.delete(id);
      current.baristaOrders.delete(id);
      if (id === watched?.id) {
        clearGuest();
        onGuest(id, null);
      }
      return true;
    }
    if (event.type === 'ROOM_MEMBER_UPDATED') {
      const member = current.members.get(id);
      if (!member) return false;
      if (Object.hasOwn(data, 'coffee')) member.coffeeReceivedAt = event.receivedAt;
      if (data.timer) {
        if (!Object.hasOwn(data, 'visitFocusMs')) {
          member.visitFocusMs = (member.visitFocusMs ?? 0) + elapsedPublicFocus(member.timer, Date.parse(data.timer.serverNow));
        }
        member.focusReceivedAt = event.receivedAt;
      }
      if (data.shareCurrentTask === true && member.shareCurrentTask !== true
        && !Object.hasOwn(data, 'currentTaskTitle')) current.refreshPublicTasks = true;
      Object.assign(member, data);
      if (id === watched?.id) updateGuest(member, data);
    }
    return true;
  }

  function drain(current) {
    if (current.revision === undefined || current.loading) return;
    current.buffer.sort((a, b) => a.revision - b.revision);
    while (current.buffer.length) {
      const event = current.buffer[0];
      if (event.revision <= current.revision) { current.buffer.shift(); continue; }
      if (event.revision !== current.revision + 1 || !applyRoomEvent(current, event)) {
        loadRoom(current);
        break;
      }
      current.revision = event.revision;
      current.buffer.shift();
    }
    emitMembers(current);
    if (current.refreshPublicTasks) {
      current.refreshPublicTasks = false;
      refreshNameplates();
    }
  }

  function refreshNameplates() {
    if (nameplatesVisible && !document.hidden && !watched && room?.revision !== undefined && isInCafe()) {
      // A room snapshot includes only titles the server currently considers public.
      loadRoom(room, true);
    }
  }

  async function loadRoom(current, refresh = false) {
    if (current.loading) return;
    current.loading = true;
    try {
      const snapshot = await api(`${rooms}/${current.id}/state`);
      if (room !== current) return;
      const coffeeReceivedAt = Date.now();
      current.members = new Map(snapshot.participants.map(member => [member.participationId,
        { ...member, coffeeReceivedAt, focusReceivedAt: coffeeReceivedAt }]));
      current.revision = snapshot.revision;
      if (watched) {
        clearGuest();
        if (current.members.has(watched.id)) {
          onGuestPending();
          fetchGuest();
        } else onGuest(watched.id, null);
      }
    } catch {
      if (room !== current) return;
      if (!refresh) {
        report('disconnected');
        clearTimeout(roomRetry);
        roomRetry = setTimeout(() => { if (room === current) loadRoom(current); }, 2500);
        return;
      }
    } finally {
      current.loading = false;
    }
    drain(current);
  }

  function setMembership(membership) {
    membershipVersion++;
    if (!enabled) return;
    const previous = assignment;
    assignment = membership?.assignment ?? null;
    if (!assignment) {
      clearRoom();
      if (previous && confirmed) onSeatLost();
      confirmed = false;
      return;
    }
    clearTimeout(joinTimeout);
    if (room?.id !== assignment.roomId && stomp.connected) {
      clearRoom();
      const current = { id: assignment.roomId, buffer: [], members: new Map(), baristaOrders: new Map() };
      room = current;
      current.unsubscribe = stomp.subscribe(`/topic/rooms/${current.id}`, (event, receivedAt = Date.now()) => {
        if (room !== current || event.roomId !== current.id || !event.data) return;
        if (event.type === 'CAFE_COFFEE_ORDERED') {
          const { participationId, nickname, drinkType } = event.data;
          const drink = roomDrinkId(drinkType);
          if (typeof participationId === 'string' && participationId !== assignment?.participationId
            && typeof nickname === 'string' && drink) {
            if (Date.now() - receivedAt >= coffeeOrderNoticeMs) return;
            if (!document.hidden) onCoffeeOrder({ nickname, drink });
            const order = { type: 'order', nickname, drink, receivedAt };
            const member = current.members.get(participationId);
            if (member) emitBaristaOrder(current, member, order);
            else if (current.loading) current.baristaOrders.set(participationId, order);
          }
          return;
        }
        const received = { ...event, receivedAt };
        if ((event.type === 'ROOM_MEMBER_JOINED' || event.type === 'ROOM_MEMBER_LEFT')
          && event.revision > (current.revision ?? -1)
          && event.revision > (current.baristaMembershipEvent?.revision ?? -1)) current.baristaMembershipEvent = received;
        current.buffer.push(received);
        drain(current);
      });
      loadRoom(current);
    }
    if (pendingSeat) updateSeat();
    else if (!confirmed || assignment.seatIndex !== previous?.seatIndex) {
      const seat = getSeats()[assignment.seatIndex];
      if (!seat) { onError('카페 좌석 정보를 확인해 주세요.'); return; }
      confirmed = true;
      onSeatResult({ seat, accepted: true, seated: true });
    }
  }

  async function readMembership() {
    const version = membershipVersion;
    const latest = await api(rooms + '/me');
    if (version === membershipVersion) setMembership(latest);
  }

  async function ensureRoom() {
    if (!enabled || !stomp.connected || checking) return;
    const check = {};
    checking = check;
    try {
      await leaving;
      if (checking !== check || !stomp.connected) return;
      await readMembership();
      if (checking !== check || !stomp.connected || assignment) return;
      stomp.publish('/app/rooms/join');
      clearTimeout(joinTimeout);
      joinTimeout = setTimeout(async () => {
        try {
          await readMembership();
          if (enabled && !assignment) {
            const error = '좌석을 확인하지 못했어요. 다시 시도해 주세요.';
            if (pendingSeat) finishSeat(false, error);
            else onError(error);
          }
        } catch (error) { if (enabled) onError(error.message); }
      }, 4000);
    } catch (error) {
      if (checking !== check) return;
      finishSeat(false, error.message);
      onError(error.message);
    } finally {
      if (checking === check) checking = null;
    }
  }

  async function updateSeat() {
    if (updatingSeat || !assignment || !pendingSeat) return;
    const seatNumber = getSeats().indexOf(pendingSeat.seat) + 1;
    if (!seatNumber) return finishSeat(false, '카페 좌석 정보를 확인해 주세요.');
    if (assignment.seatIndex === seatNumber - 1) return finishSeat(true);
    updatingSeat = true;
    const requested = pendingSeat;
    const version = membershipVersion;
    try {
      const latest = await api(rooms + '/me/seat', {
        method: 'PATCH', body: { participationId: assignment.participationId, seatNumber }
      });
      if (enabled && pendingSeat === requested) {
        if (version === membershipVersion) setMembership(latest);
        finishSeat(assignment?.seatIndex === seatNumber - 1);
      }
    } catch (error) {
      if (pendingSeat === requested) await readMembership().catch(() => {});
      if (enabled && pendingSeat === requested) finishSeat(assignment?.seatIndex === seatNumber - 1, error.message);
    } finally {
      updatingSeat = false;
      if (enabled && pendingSeat && pendingSeat !== requested) updateSeat();
    }
  }

  function renderGuest(member) {
    const details = watched.details;
    if (!details.shareCurrentTask) delete details.currentTaskTitle;
    if (!details.shareTodayTasks) delete details.todayTasks;
    const lists = details.todayTasks;
    onGuest(watched.id, {
      ...visitor({ ...member, ...details }, getSeats()),
      socialVerified: details.socialVerified === true,
      dailyFocus: details.dailyFocus,
      tasks: {
        current: details.currentTaskTitle ?? '',
        lists: lists ? {
          date: lists.date,
          pending: taskList(lists.incomplete, lists.incompleteCount),
          completed: taskList(lists.completed, lists.completedCount)
        } : null
      }
    });
  }

  function updateGuest(member, changes) {
    const previous = watched.details ?? watched.request?.changes;
    const openedTitle = changes.shareCurrentTask === true && !previous?.shareCurrentTask
      && !Object.hasOwn(changes, 'currentTaskTitle');
    const openedList = changes.shareTodayTasks === true && !previous?.shareTodayTasks
      && !Object.hasOwn(changes, 'todayTasks');
    if (watched.request) Object.assign(watched.request.changes, changes);
    if (watched.details) {
      Object.assign(watched.details, changes);
      renderGuest(member);
    }
    // When sharing is enabled, the event may only contain the new visibility setting.
    if (openedTitle || openedList) fetchGuest();
  }

  async function fetchGuest() {
    const watch = watched;
    const current = room;
    if (!watch || !current?.members.has(watch.id)) return;
    watch.request?.controller.abort();
    const request = { controller: new AbortController(), changes: {} };
    watch.request = request;
    try {
      const data = await api(`${rooms}/${current.id}/participants/${watch.id}/profile`, { signal: request.controller.signal });
      if (watch.request !== request) return;
      // Preserve WebSocket updates that arrived while the profile was loading.
      watch.details = { ...data, ...request.changes };
      renderGuest(current.members.get(watch.id));
    } catch (error) {
      if (watch.request !== request) return;
      if (error.status === 404) {
        watch.details = null;
        onGuest(watch.id, null);
      } else if (!watch.details) onGuestPending();
    } finally {
      if (watch.request === request) watch.request = null;
    }
  }

  stomp.subscribe('/user/queue/room-membership', event => {
    if (event.type === 'ROOM_MEMBERSHIP_CHANGED') setMembership(event.data);
  });
  stomp.subscribe('/user/queue/room-assigned', event => {
    if (!enabled) return;
    clearTimeout(joinTimeout);
    if (event.data) readMembership().catch(error => onError(error.message));
    else {
      finishSeat(false, event.message);
      onError(event.message);
    }
  });
  stomp.subscribe('/user/queue/cheer-notes', event => {
    if (event.type === 'CAFE_CHEER_NOTE' && event.data && event.data.recipientId === assignment?.participationId) {
      onCheerNote?.(event.data);
    }
  });
  stomp.onConnection((connected, event) => {
    if (!enabled) return;
    if (connected) ensureRoom();
    else {
      checking = null;
      membershipVersion++;
      clearRoom();
      clearTimeout(joinTimeout);
      report([1011, 1012, 1013].includes(event.code) ? 'outage' : 'disconnected');
    }
  });
  document.addEventListener('visibilitychange', refreshNameplates);
  return {
    setNameplatesVisible(visible) {
      if (nameplatesVisible === visible) return;
      nameplatesVisible = visible;
      clearInterval(nameplateRefreshTimer);
      if (!visible) return;
      refreshNameplates();
      nameplateRefreshTimer = setInterval(refreshNameplates, publicTaskRefreshMs);
    },
    updateCoffee() { syncCoffee(); flushCoffeeOrders(); },
    updateTableProp() { syncTableProp(); },
    shareCoffeeOrder(drink) {
      const drinkType = roomDrinkType(drink);
      if (!isGuest() || !isInCafe() || !drinkType) return;
      pendingOrder = { drinkType, until: Date.now() + coffeeOrderNoticeMs };
      flushCoffeeOrders();
    },
    refresh() {
      if (enabled || !isGuest() || !isInCafe()) return;
      enabled = true;
      ensureRoom();
    },
    leave() {
      enabled = false;
      checking = null;
      membershipVersion++;
      clearTimeout(joinTimeout);
      clearTimeout(seatTimeout);
      pendingSeat = assignment = null;
      confirmed = false;
      status = null;
      pendingOrder = null;
      clearRoom();
      watched = null;
      if (isGuest()) leaving = api(rooms + '/me', { method: 'DELETE' }).catch(error => onError(error.message));
    },
    requestSeat(seat) {
      if (!isGuest()) { onError('카페에 연결되면 좌석을 선택할 수 있어요.'); return false; }
      if (pendingSeat) return false;
      // Defer completion so the caller can show its pending state first.
      pendingSeat = { seat };
      queueMicrotask(() => {
        if (assignment && stomp.connected) updateSeat();
        else ensureRoom();
      });
      clearTimeout(seatTimeout);
      seatTimeout = setTimeout(() => finishSeat(false, '좌석을 확인하지 못했어요. 다시 시도해 주세요.'), 12_000);
      return true;
    },
    async sendCheerNote(recipientId, messageId, paperId) {
      if (!enabled || !stomp.connected || !assignment || !isInCafe()) {
        throw new Error('카페에 연결된 뒤에 쪽지를 보낼 수 있어요.');
      }
      if (!room?.members.has(recipientId)) throw new Error('이 손님은 카페에서 나갔어요.');
      try {
        await api(rooms + '/me/cheer-notes', {
          method: 'POST', body: { participationId: assignment.participationId, recipientId, messageId, paperId }
        });
      } catch (error) {
        if (error.status === 409) throw new Error('손님의 접속 상태가 바뀌었어요.');
        throw error;
      }
    },
    async submitReport({ target, reason, description }) {
      if (!room) return 'offline';
      if (!room.members.has(target)) return 'guest-left';
      if (!Object.hasOwn(reportTypes, reason)) return 'invalid';
      try {
        await api('/reports', { method: 'POST', body: { targetParticipationId: target, type: reportTypes[reason], description } });
        return 'sent';
      } catch (error) {
        if (error.status === 400) return 'invalid';
        if (error.status === 401) return 'offline';
        if (error.status === 404 || error.status === 409 || error.status === 403) {
          if (room) loadRoom(room);
          return 'guest-left';
        }
        return 'unavailable';
      }
    },
    watchGuest(id) {
      clearGuest();
      watched = id ? { id, details: null, request: null } : null;
      if (watched) fetchGuest();
      else refreshNameplates();
    }
  };
}
