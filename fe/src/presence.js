import { api } from './api.js';
import { guestProfile } from './guest-api.js';

const reportTypes = {
  harassment: 'OFFENSIVE_BEHAVIOR', nickname: 'INAPPROPRIATE_NICKNAME',
  'bug-abuse': 'BUG_ABUSE', 'unauthorized-program': 'UNAUTHORIZED_SOFTWARE', other: 'OTHER'
};
const rooms = '/rooms';

function visitor(participant, seats) {
  const profile = guestProfile(participant.profile);
  const { timer } = participant;
  return {
    id: participant.participationId, seat: seats[participant.seatIndex],
    nickname: profile.nickname, avatar: profile.avatar, drink: profile.order,
    activity: timer?.status !== 'RUNNING' ? 'idle' : timer.phase === 'FOCUS' ? 'focus' : 'break',
    joinedAt: Date.parse(participant.visitStartedAt), focusMs: participant.visitFocusMs ?? 0
  };
}

function taskList(tasks, count) {
  return { items: tasks.map(task => task.title), more: Math.max(0, count - tasks.length) };
}

export function attachCafePresence({ stomp, isGuest, isInCafe, getSeats, onMembers,
  onSeatResult, onSeatLost, onGuest, onGuestPending, onNotice, onError }) {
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
  let status;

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
    room?.unsubscribe();
    room = null;
    onMembers([], null);
  }

  function emitMembers(current) {
    const seats = getSeats();
    const members = Array.from(current.members.values())
      .filter(member => member.participationId !== assignment?.participationId)
      .map(member => visitor(member, seats));
    onMembers(members, current.members.size);
    report('connected');
  }

  function applyRoomEvent(current, event) {
    const data = event.data;
    const id = data.participationId;
    if (event.type === 'ROOM_MEMBER_JOINED') return current.members.has(id);
    if (event.type === 'ROOM_MEMBER_LEFT') {
      current.members.delete(id);
      if (id === watched?.id) {
        clearGuest();
        onGuest(id, null);
      }
      return true;
    }
    if (event.type === 'ROOM_MEMBER_UPDATED') {
      const member = current.members.get(id);
      if (!member) return false;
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
  }

  async function loadRoom(current) {
    if (current.loading) return;
    current.loading = true;
    try {
      const snapshot = await api(`${rooms}/${current.id}/state`);
      if (room !== current) return;
      current.members = new Map(snapshot.participants.map(member => [member.participationId, member]));
      current.revision = snapshot.revision;
      if (watched) {
        clearGuest();
        if (current.members.has(watched.id)) {
          onGuestPending();
          fetchGuest();
        } else onGuest(watched.id, null);
      }
    } catch {
      if (room === current) {
        report('disconnected');
        clearTimeout(roomRetry);
        roomRetry = setTimeout(() => { if (room === current) loadRoom(current); }, 2500);
      }
      return;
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
      const current = { id: assignment.roomId, buffer: [], members: new Map() };
      room = current;
      current.unsubscribe = stomp.subscribe(`/topic/rooms/${current.id}`, event => {
        if (room !== current || event.roomId !== current.id || !event.data) return;
        current.buffer.push(event);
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
    if (!seatNumber || seatNumber > 20) return finishSeat(false, '카페 좌석 정보를 확인해 주세요.');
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
  return {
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
      fetchGuest();
    }
  };
}
