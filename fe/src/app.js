import { createSpeechTyper } from './speech-text.js';
import { attachCheerNotes } from './cheer-notes.js';
import { attachGuestActions } from './guest-actions.js';
import { attachTimer } from './timer.js';
import { attachFocusTimer } from './focus-timer.js';
import { fullCupMs } from './coffee-state.js';
import { formatClock, isRainWeather, normalizeCloudAmount, seoulClock, validWeather } from './atmosphere.js';
import { readCafeLampSettings, readLampSettings, restoreLampSettings } from './cafe-lighting.js';
import { attachCafeLightMap } from './cafe-light-map.js';
import { attachOutdoorClock } from './outdoor-clock.js';
import { readPersonalStyle, sharedTableProp } from './personal-style.js';
import { attachPropPicker } from './prop-picker.js';
import { attachTasks } from './task-list.js';
import { attachWeatherMenu } from './weather-menu.js';
import { attachRoomAudio } from './room-audio.js';
import { attachCafePresence } from './presence.js';
import { attachRoomNotices } from './room-notices.js';
import { attachAnnouncementBoard } from './announcement-board.js';
import { attachReports } from './reports.js';
import { attachSponsorCarousel } from './sponsor-carousel.js';
import { attachGuestNotebook } from './guest-notebook.js';
import { createAvatarLabel } from './avatar-label.js';
import { attachProfileNotebook } from './profile-notebook.js';
import { attachButtonTooltips } from './button-tooltips.js';
import { attachCafeTutorial } from './cafe-tutorial.js';
import { attachSpaceSwitcher } from './space-switcher.js';
import { attachInquiry } from './inquiry.js';
import { coffeeMenu, validCoffee } from './coffee-menu.js';
import { attachCoffeePreparation } from './coffee-preparation.js';
import { attachVisit, readNickname } from './visit.js';
import { initializeLanguage, onLanguageChange, seatLabel, setAttribute, setText, t } from './localization.js';
import { isApiMissing } from './api.js';
import { guestProfile, profileRequest, readGuest, submitGuestProfile } from './guest-api.js';
import { canLinkSocialAccount, clearSocialFlow, readSocialResult, rememberSocialAccount,
  requireSocialLink, signupWithSocialAccount, startSocialAuth } from './social-auth.js';
import { createStompClient } from './stomp.js';
import { createFocusStats } from './focus-api.js';
import { focusDay } from './focus-history.js';
import { taskDateFromStamp } from './task-store.js';
import { entryLoading } from './entry-loading.js';

initializeLanguage();
const socialResult = readSocialResult();
const sceneModule = import('./scene.js');
sceneModule.catch(() => {}); // A guest connection error can end entry before the module is used.
let guest;
let preview = false;
let guestError;
try { guest = await readGuest(); }
catch (error) {
  preview = isApiMissing(error);
  if (!preview && error.status !== 401) guestError = error;
}
let socialSignup = !guest && socialResult?.status === 'SIGNUP_REQUIRED' ? socialResult.provider : null;
if (guest && socialResult?.status === 'LOGGED_IN') rememberSocialAccount(guest.userId);
if (socialResult && !socialSignup && !guestError) clearSocialFlow();
const isGuest = () => Boolean(guest);
const stomp = createStompClient();

const get = id => document.getElementById(id);
const stage = document.querySelector('.stage');
const stageStatus = get('stage-status');
const canvas = get('cafe-canvas');
const viewport = get('scene-viewport');
const pin = get('seat-pin');
const selfNameplate = createAvatarLabel(pin);
const menuBoardButton = get('menu-board-order');
const presenceLabels = get('presence-labels');
const baristaBubble = get('barista-speech');
const baristaAnnouncement = get('barista-announcement');
const baristaTyper = createSpeechTyper(get('barista-speech-text'), get('barista-speech-remainder'));
const coffeePreparation = attachCoffeePreparation();
const localBaristaGuest = Symbol('local barista guest');
let baristaMessage;
let baristaUiArrival;
let cafeWelcome = 'waiting';
let tutorialOnReturn = false;
let baristaFarewellTimer;
const visitorPins = new Map();
const guests = new Map();
const occupiedSeats = new Set();
const timerStack = get('timer-stack');
const notebook = get('timer-notebook');
const dock = get('timer-dock');
const roomStatus = get('room-status');
const announcement = get('announcement');
const roomClock = get('room-clock');
const roomOnline = get('room-online');
const roomOnlineGroup = get('room-online-group');
const seatChoice = get('seat-choice');
const seatChoiceName = get('seat-choice-name');
const confirmSeat = get('confirm-seat');
const seatHover = get('seat-hover');
const note = get('session-note');
const settingsPanel = get('settings-panel');
const settingsToggle = get('settings-toggle');
const nameplatesToggle = get('toggle-nameplates');
const socialLinkButton = get('open-social-link');
const socialLinkStatus = get('settings-social-link-status');
const socialLinkValue = get('settings-social-link-value');
const socialProviderNames = { GOOGLE: '구글', KAKAO: '카카오' };
const socialLinkDialog = get('social-link-dialog');
const socialLinkForm = get('social-link-form');
const socialLinkError = get('social-link-error');
const socialLinkProviders = [...socialLinkForm.querySelectorAll('button')];
const closeSocialLink = get('close-social-link');
const profileToggle = get('self-profile-toggle');
const settingsTabs = [...settingsPanel.querySelectorAll('[data-settings-tab]')];
const fullscreenToggles = [...document.querySelectorAll('[data-fullscreen-toggle]')];
const cameraControls = get('camera-controls');
const viewToggle = get('view-toggle');
const viewIcon = get('view-toggle-icon');
const zoom = { value: get('zoom-value'), in: get('zoom-in'), out: get('zoom-out'), group: get('zoom-controls') };
const cameraHeight = { input: get('camera-height'), value: get('camera-height-value') };
const outsideToggle = get('outside-toggle');
const outsidePanel = get('outside-panel');
const blindToggle = get('blind-toggle');
const lighting = {
  white: get('lamp-white'), whiteValue: get('lamp-white-value'),
  intensity: get('lamp-intensity'), intensityValue: get('lamp-intensity-value')
};
const arrowKeys = new Set(['ArrowUp', 'ArrowDown', 'ArrowRight', 'ArrowLeft']);
const panKeys = new Set(['KeyW', 'KeyA', 'KeyS', 'KeyD']);
const PREFERENCES = 'sweetsants-room-v1';
const NOTE = 'sweetsants-notebook-v1';
const seatLayoutVersion = 1;
const cafeLightingVersion = 1;
const previousBenchSeats = new Map([
  ['wall-b', 'lower-bench-1'], ['lower-bench-2', 'lower-bench-1'],
  ['left-bench-1', 'lower-bench-1'], ['left-bench-2', 'lower-bench-1'],
  ['left-bench-3', 'window-bench-2'], ['left-bench-4', 'window-bench-3'], ['left-bench-5', 'window-bench-3'],
  ['window-bench-1', 'window-bench-2'], ['window-bench-2', 'window-bench-3'],
  ['right-front-bench-1', 'right-front-bench-2']
]);
let scene;
let presence;
let refreshFocusAudio;
let activity = 'idle';
let activityEnd = 0;
let selfPresence;
let nameplateTimer;
let focusSessionActive = false;
let joinedAt = 0;
let connectionToastPending = false;
let checkingSeat = false;
let view = 'iso';
let viewBeforeReport;
let viewBeforeTutorial;
let preferences;
try {
  preferences = JSON.parse(localStorage.getItem(PREFERENCES));
} catch {
  preferences = null;
}
try {
  note.value = localStorage.getItem(NOTE) ?? '';
} catch {
  // The notebook can still be used when storage is unavailable.
}

let profileOverrides = guest && preferences?.profileOverrides?.userId === guest.userId
  ? preferences.profileOverrides : null;
const fromServer = guest && guestProfile(guest.guestProfile);
const nickname = readNickname(fromServer
  ? (profileOverrides?.nickname?.server === fromServer.nickname ? profileOverrides.nickname.value : fromServer.nickname)
  : preferences?.nickname);
const order = validCoffee(fromServer
  ? (profileOverrides?.order?.server === fromServer.order ? profileOverrides.order.value : fromServer.order)
  : preferences?.order);
let coffeeOrder = order && preferences?.coffeePending && preferences.order === order
  ? { id: Symbol(), drink: order, receiptRecorded: preferences.coffeePendingReceiptRecorded !== false } : null;
const savedSeat = typeof preferences?.seat === 'string' ? preferences.seat : 'window-a';
if (Number.isFinite(preferences?.cameraHeight)) cameraHeight.input.valueAsNumber = preferences.cameraHeight;
const session = {
  space: nickname && preferences?.space === 'my-room' ? 'my-room' : 'cafe',
  // The old and new layouts both use window-bench-2 for different seats.
  seat: preferences?.seatLayoutVersion === seatLayoutVersion
    ? savedSeat : (previousBenchSeats.get(savedSeat) ?? savedSeat),
  seated: Boolean(preferences?.seated && nickname && order),
  nickname,
  showNames: preferences?.showNames !== false,
  order,
  orderPlacedAt: order && !coffeeOrder ? (preferences?.order === order && Number.isSafeInteger(preferences?.orderPlacedAt) && preferences.orderPlacedAt > 0
    && preferences.orderPlacedAt <= Date.now() ? preferences.orderPlacedAt : Date.now()) : 0,
  avatar: fromServer?.avatar ?? (preferences?.avatar === 'man' ? 'man' : 'woman'),
  weather: validWeather(preferences?.weather),
  cloudAmount: normalizeCloudAmount(preferences?.cloudAmount),
  lighting: restoreLampSettings(preferences?.lighting),
  cameraHeight: cameraHeight.input.valueAsNumber
};
const upgradeCafeLighting = preferences?.cafeLightingVersion !== cafeLightingVersion;
const cafeLightingFallback = upgradeCafeLighting && preferences?.lighting?.intensity === 80
  ? { white: session.lighting.white } : session.lighting;
session.cafeLighting = readCafeLampSettings(preferences?.cafeLighting, cafeLightingFallback);
const cafeLights = Object.values(session.cafeLighting);
if (upgradeCafeLighting && cafeLights.every(light => light.intensity === 80)) {
  // Update the old uniform default while retaining individually set dimmers.
  const { intensity } = readLampSettings();
  for (const light of cafeLights) light.intensity = intensity;
}
const tableStyle = readPersonalStyle(preferences?.style);
const propPlacementBlocked = '테이블 위 물건과 겹쳐 소품을 놓을 수 없어요.';
const propPlacementWarningDelay = 500;
let propPlacementWarningTimer;
let dismissPropPlacementWarning;
if (order && session.orderPlacedAt !== preferences?.orderPlacedAt) persist();

attachButtonTooltips();
const spaceSwitcher = attachSpaceSwitcher({ onSwitch: moveSpace, canvas });
spaceSwitcher.setSpace(session.space);
const tutorial = attachCafeTutorial({
  inMyRoom,
  trackMenuBoard(listener) {
    if (listener) {
      viewBeforeTutorial ??= view;
      selectView('iso');
      scene.restoreView();
    } else if (viewBeforeTutorial) {
      const previous = viewBeforeTutorial;
      viewBeforeTutorial = undefined;
      selectView(previous);
    }
    scene?.trackMenuBoard(listener);
  }
});

function inMyRoom() {
  return session.space === 'my-room';
}

function hasSeat() {
  return inMyRoom() || session.seated;
}

function startTutorialWhenReady() {
  if (get('bulletin-dialog').open) return;
  if (scene && !stage.inert && session.nickname && hasSeat()
    && (inMyRoom() || cafeWelcome === 'finished')) {
    if (document.hidden) tutorialOnReturn = true;
    else if (tutorial.start()) scene.clearKeys();
  }
}

const outdoorClock = attachOutdoorClock({
  getWeather: () => session.weather,
  isCafe: () => !inMyRoom(),
  onLook: look => scene?.setConditions(look)
});
const weatherMenu = attachWeatherMenu({
  initialWeather: session.weather,
  initialCloudAmount: session.cloudAmount,
  onWeatherChange(weather) {
    session.weather = validWeather(weather);
    if (scene?.previewedSeat && !canSelectSeat(scene.previewedSeat)) clearSeatChoice();
    outdoorClock.refresh();
    persist();
  },
  onCloudAmountChange(amount) {
    session.cloudAmount = amount;
    scene?.setCloudAmount(amount);
    persist();
  }
});
const roomAudio = attachRoomAudio({
  getDistance: () => scene?.speakerDistance(),
  onPlaybackChange: () => refreshFocusAudio?.(),
  onOpen() {
    closeSettingsPanels();
    tasks.close();
    notices.close();
    bulletin.close();
    scene?.clearKeys();
  }
});
const notices = attachRoomNotices({
  isGuest,
  onOpen() {
    closeSettingsPanels();
    tasks.close();
    bulletin.close();
    scene?.clearKeys();
  }
});
const bulletin = attachAnnouncementBoard({
  stomp,
  viewer: () => guest?.userId ?? null,
  onEntryClose: startTutorialWhenReady,
  onPublication: () => notices.refresh({ followUp: true }),
  onOpen() {
    closeSettingsPanels();
    tasks.close();
    notices.close();
    scene?.clearKeys();
  }
});
const sponsorCarousel = attachSponsorCarousel();
const tasks = attachTasks({
  isGuest,
  onError: reportError,
  onOpen() {
    closeSettingsPanels();
    notices.close();
    bulletin.close();
  },
  announce
});
const reports = attachReports({
  seatName: id => scene?.seats.find(seat => seat.id === id)?.name ?? '',
  submit: report => presence.submitReport(report),
  onOpen() {
    closeSettingsPanels();
    tasks.close();
    notices.close();
    bulletin.close();
    scene?.clearKeys();
  },
  onPickingChange(picking) {
    if (picking) {
      guestActions.close();
      clearSeatChoice();
      viewBeforeReport ??= view;
      selectView('iso');
    }
    stage.classList.toggle('report-picking', picking);
    viewToggle.disabled = picking;
    scene?.setReportPicking(picking);
    updateCanvasLabel();
  },
  onClose() {
    const previous = viewBeforeReport;
    viewBeforeReport = undefined;
    if (previous) selectView(previous);
  }
});
function paintNotebookAvatar(target, member) {
  scene?.paintAvatarPreview(target, member.activity, member.avatar, 1);
}
const cheerNoteHint = get('cheer-note-hint');
const cheerNotes = attachCheerNotes({
  accountId: () => guest?.userId ?? null,
  nickname: () => session.nickname,
  onStack: unread => scene?.setCheerNote(unread),
  onSend: (...args) => presence.sendCheerNote(...args),
  onCooldownChange: () => guestActions.updateCooldown(),
  announce,
  beforeRead() {
    closeSettingsPanels();
    guestActions.close();
    scene?.clearKeys();
  },
  fallbackFocus: canvas
});
const guestActions = attachGuestActions({
  viewport,
  fallbackFocus: canvas,
  showsTask: id => session.showNames && Boolean(guests.get(id)?.taskTitle),
  onSelection: id => scene?.setSelectedGuest(id),
  onProfile: openGuest,
  onCheer: cheerNotes.send,
  getCooldownUntil: cheerNotes.cooldownUntil
});
const guestNotebook = attachGuestNotebook({
  paintAvatar: paintNotebookAvatar,
  onReport: reports.open,
  onClose() { presence.watchGuest(null); },
  fallbackFocus: canvas
});
const focusStats = createFocusStats(isGuest, reportError);
const propPicker = attachPropPicker({
  current: () => ({ ...tableStyle, placed: scene?.seated && !scene.tablePropBlocked && tableStyle.prop !== 'none' }),
  onPreview(prop, color, signal) {
    return scene?.prepareTableProp(prop, color, signal);
  },
  async onApply(prop, color = tableStyle.propColor, signal) {
    if (signal.aborted) return;
    if (prop !== 'none' && !hasSeat()) return '자리에 앉은 뒤 소품을 놓을 수 있어요.';
    if (prop === 'laptop' && scene?.focusSessionActive) {
      await scene.prepareTableProp(prop, color, signal).catch(failure => console.warn(failure));
      if (signal.aborted) return;
    }
    if (!scene?.setTableProp(prop, color)) return propPlacementBlocked;
    tableStyle.prop = prop;
    tableStyle.propColor = color;
    persist();
    announce(prop === 'none' ? '테이블의 소품을 치웠어요.' : '선택한 소품을 테이블에 놓았어요.');
  }
});
attachProfileNotebook({
  propPicker,
  getProfile() {
    const summary = focusStats.summary();
    const today = focusDay();
    return {
      nickname: session.nickname, avatar: session.avatar, activity, drink: session.order,
      socialVerified: Array.isArray(guest?.linkedProviders) && guest.linkedProviders.length > 0,
      joinedAt: Date.parse(summary?.visitStartedAt) || joinedAt, focusIncomplete: summary?.todayFocusMayBeIncomplete,
      todayFocus: summary?.focusDate === taskDateFromStamp(today)
        ? summary.todayFocusMs + timer.serverFocusSince(summary.receivedAt) + timer.focusDays(today, 1).rows[0].elapsed : undefined,
      coffeeName: session.order ? (coffeeMenu[session.order] ?? guest?.coffeeName) : '', task: tasks.currentTitle()
    };
  },
  getFocus: (first, count, now) => focusStats.history(first, count, timer.focusDays(first, count, now)),
  paintAvatar: paintNotebookAvatar,
  onOpen() {
    closeSettingsPanels();
    tasks.close();
    notices.close();
    bulletin.close();
    clearSeatChoice();
    scene?.clearKeys();
  }
});
presence = attachCafePresence({
  stomp, isGuest,
  isInCafe: () => Boolean(scene && !inMyRoom() && session.nickname && session.order),
  getSeats: () => scene?.map.seats.map(seat => seat.id) ?? [],
  getCoffee: () => session.seated && session.order && !coffeeOrder ? coffeeSample() : null,
  getTableProp(seatId) {
    if (inMyRoom() || !session.seated || !scene?.seated || scene.selection.id !== seatId) return null;
    return scene.tablePropBlocked ? 'NONE' : sharedTableProp(scene.tableProp, scene.tablePropColor);
  },
  onCheerNote: cheerNotes.receive,
  onCoffeeOrder({ nickname, drink }) {
    announce(nickname + ': ' + t('{drink} 주문이 완료됐어요.', { drink: t(coffeeMenu[drink]) }));
  },
  onBarista: interaction => scene?.requestBarista(interaction),
  onMembers(members, online, serverTime, self = null) {
    selfPresence = self;
    guests.clear();
    occupiedSeats.clear();
    for (const member of members) {
      guests.set(member.id, member);
      if (member.seat) occupiedSeats.add(member.seat);
    }
    if (guestActions.selected && (online === null || !guests.has(guestActions.selected))) guestActions.close(true);
    const choice = scene?.previewedSeat;
    if (choice && !canSelectSeat(choice)) {
      clearSeatChoice(true);
      announce(t('{name}에는 이미 다른 손님이 앉아 있어요.', { name: seatLabel(choice.name) }));
    }
    scene?.setVisitors(members, serverTime);
    reports.setMembers(members, online !== null);
    if (online === null) guestNotebook.reconnecting();
    if (online !== null) setText(roomOnline, '{count}명 참여 중', { count: online });
    else if (roomOnlineGroup.hasAttribute('data-online')) setText(roomOnline, '연결 확인 중');
    roomOnlineGroup.toggleAttribute('data-online', online !== null && online > 0);
  },
  onSeatResult: handleSeatResult,
  onSeatLost() {
    checkingSeat = false;
    selectView('iso');
    session.seated = false;
    scene.setSeated(false);
    persist();
    updateRoomControls();
  },
  onGuest: guestNotebook.update,
  onGuestPending: guestNotebook.reconnecting,
  onError: reportError,
  onNotice(type, details) {
    if (type === 'connected') {
      joinedAt ||= Date.now();
      connectionToastPending = stage.inert;
      if (connectionToastPending) return;
    } else if (type === 'disconnected' || type === 'outage') {
      connectionToastPending = false;
      setText(roomOnline, type === 'disconnected' ? '연결 끊김' : '서버 장애');
    }
    notices.receive(type, details);
  }
});
applyNameplateSetting();
lighting.white.value = session.lighting.white;
lighting.intensity.value = session.lighting.intensity;
const cafeLightMap = attachCafeLightMap({
  current: () => session.cafeLighting,
  onChange(settings) {
    session.cafeLighting = settings;
    scene?.setCafeLampSettings(session.cafeLighting);
    persist();
  },
  onOpen() {
    showSettings(false);
    scene?.clearKeys();
  },
  onClose: () => settingsToggle.focus({ preventScroll: true })
});
updateSpaceLightingControls();
updateLightingLabels();
updateCameraHeightLabel();
showRoomClock();
setInterval(() => {
  if (!document.hidden) showRoomClock();
}, 5000);

function showRoomClock() {
  const time = formatClock(seoulClock().minutes);
  if (roomClock.textContent === time) return;
  roomClock.dateTime = time;
  roomClock.textContent = time;
  setAttribute(roomClock, 'aria-label', '서울 현재 시각 {time}', { time });
}

function persist() {
  try {
    localStorage.setItem(PREFERENCES, JSON.stringify({ ...preferences, ...session, profileOverrides, seatLayoutVersion, cafeLightingVersion,
      coffeePending: Boolean(coffeeOrder),
      coffeePendingReceiptRecorded: coffeeOrder ? Boolean(coffeeOrder.receiptRecorded) : undefined,
      style: { ...preferences?.style, prop: tableStyle.prop, propColor: tableStyle.propColor }
    }));
  } catch {
    // Room controls remain available with in-memory preferences.
  }
}

function announce(message) {
  if (announcement.textContent !== t(message)) setText(announcement, message);
}

function reportError(message) {
  const text = message || '요청을 처리하지 못했어요. 다시 시도해 주세요.';
  notices.warn(text);
}

function updateRoomControls() {
  const solo = inMyRoom();
  get('settings-nameplates').hidden = solo;
  const seated = Boolean(scene && hasSeat());
  const ordered = Boolean(scene && session.nickname && session.order);
  get('room-settings').hidden = !solo && !ordered;
  settingsToggle.hidden = !seated;
  profileToggle.hidden = !seated;
  get('task-anchor').hidden = !seated;
  cameraControls.hidden = !seated;
  if (!seated) {
    cafeLightMap.close();
    tutorial.pause();
    showOutdoorSettings(false);
    roomAudio.close();
  }
  timerStack.hidden = !seated;
  roomStatus.hidden = !scene;
  updateSponsorVisibility();
  setAttribute(roomStatus, 'aria-label', solo ? '마이룸 현황' : '카페 현황');
  roomOnlineGroup.hidden = solo || !ordered;
  get('report-toggle').hidden = solo;
  get('settings-order-line').hidden = !session.order;
  setText(get('space-shortcut'), solo ? '카페로 돌아가기' : '혼자 집중');
  updateCanvasLabel();
  dock.hidden = !notebook.hidden;
  waitForBaristaUi(entryLoading.showNewControls(stage));
}

function updateSponsorVisibility() {
  sponsorCarousel.setVisible({
    room: Boolean(scene && !inMyRoom() && hasSeat() && activity !== 'focus'),
    bulletin: true
  });
}

function updateCanvasLabel() {
  const label = inMyRoom() ? '마이룸 지도. 드래그로 둘러보고, 책상 의자나 베란다 좌석을 고르세요.'
    : reports.isPicking() ? '카페 지도. 드래그로 둘러보고, 신고할 손님을 선택하세요.'
    : session.seated ? '카페 지도. 드래그로 둘러보고, 빈 의자나 벤치를 눌러 자리를 고르세요.'
    : '카페 지도. 드래그로 둘러볼 수 있어요.';
  setAttribute(canvas, 'aria-label', label);
}

function coffeeSample(now = Date.now()) {
  const elapsed = session.orderPlacedAt ? timer.focusSince(session.orderPlacedAt, now) : 0;
  return { ms: Math.max(0, fullCupMs - elapsed), since: now, until: activity === 'focus' ? activityEnd : 0 };
}

function refreshProfile() {
  get('settings-nickname').textContent = session.nickname;
  get('settings-user-id').textContent = guest?.userId ?? '–';
  updateSocialLinkStatus();
  setText(get('settings-order'), coffeeMenu[session.order] ?? '');
  scene?.setAvatar(session.avatar, coffeeOrder ? null : session.order || 'mug');
  if (scene) scene.setCoffeeAmount(coffeeSample());
  presence.refresh();
  presence.updateCoffee();
}

function prepareOrderedCoffee() {
  const pending = coffeeOrder;
  if (!scene || !pending) return;
  coffeePreparation.show(pending.drink);
  scene.requestBarista({
    type: 'order', orderId: pending.id, drink: pending.drink, nickname: session.nickname, guestKey: localBaristaGuest,
    onProgress(progress, ice, phase) { if (coffeeOrder === pending) coffeePreparation.update(progress, ice, phase); }
  });
}

function activateGuest() {
  if (!guest) return;
  cheerNotes.refresh();
  timer.connect(guest.guestSettings);
  tasks.connect(guest.guestSettings);
  roomAudio.connect(guest.guestSettings);
  notices.refresh();
  focusStats.summary();
  stomp.start();
}

async function saveProfile(changes) {
  if (preview) return Object.assign(session, changes);
  const starting = !guest;
  const request = profileRequest(starting ? { order: session.order, ...changes } : changes);
  let submitted = request;
  if (starting && socialSignup) {
    try { await signupWithSocialAccount(socialSignup, request); }
    catch (error) {
      if (error.data?.status === 'LINK_REQUIRED') {
        requireSocialLink(socialResult);
        location.reload();
      }
      throw error;
    }
    guest = await readGuest();
    rememberSocialAccount(guest.userId);
    clearSocialFlow();
    socialSignup = null;
  } else {
    let existing = guest;
    if (starting) {
      // Re-check the cookie before issuing another signup after a lost response.
      try { existing = await readGuest(); } catch (error) { if (error.status !== 401) throw error; }
    }
    const result = await submitGuestProfile(request, { signup: !existing });
    submitted = result.submitted;
    if (starting) guest = existing ?? await readGuest();
    if (existing && result.profile) existing.guestProfile = result.profile;
  }
  const server = guestProfile(guest.guestProfile);
  profileOverrides ??= { userId: guest.userId };
  for (const [field, apiKey] of [['nickname', 'nickname'], ['order', 'drinkType']]) {
    if (Object.hasOwn(changes, field)) {
      profileOverrides[field] = submitted[apiKey] === undefined ? { value: changes[field], server: server[field] } : undefined;
      session[field] = profileOverrides[field]?.value ?? server[field];
    }
  }
  if (starting && session.order !== server.order && !Object.hasOwn(changes, 'order')) {
    profileOverrides.order = { value: session.order, server: server.order };
  }
  session.avatar = server.avatar;
  if (starting) activateGuest();
}

function showSettings(open) {
  settingsPanel.inert = !open;
  settingsToggle.setAttribute('aria-expanded', String(open));
  if (!open) return;
  cafeLightMap.close();
  showOutdoorSettings(false);
  roomAudio.close();
  tasks.close();
  notices.close();
  bulletin.close();
  scene?.clearKeys();
}

function showOutdoorSettings(open) {
  outsidePanel.inert = !open;
  outsideToggle.setAttribute('aria-expanded', String(open));
  if (!open) {
    weatherMenu.close();
    return;
  }
  cafeLightMap.close();
  showSettings(false);
  roomAudio.close();
  tasks.close();
  notices.close();
  bulletin.close();
  scene?.clearKeys();
  outdoorClock.refresh();
}

function closeSettingsPanels() {
  cafeLightMap.close();
  showSettings(false);
  showOutdoorSettings(false);
  roomAudio.close();
}

function showSettingsTab(selected) {
  for (const tab of settingsTabs) {
    const active = tab === selected;
    tab.setAttribute('aria-selected', String(active));
    tab.tabIndex = active ? 0 : -1;
    get(tab.getAttribute('aria-controls')).hidden = !active;
  }
}

function updateSocialLinkStatus() {
  const canLink = canLinkSocialAccount(guest);
  const linked = guest?.userId != null && !canLink;
  socialLinkButton.hidden = !canLink;
  socialLinkStatus.hidden = !linked;
  if (!linked) return;

  const providers = Array.isArray(guest.linkedProviders)
    ? guest.linkedProviders.map(provider => t(socialProviderNames[provider] ?? provider)).join(' · ')
    : '';
  if (providers) setText(socialLinkValue, '{providers} 연동 완료', { providers });
  else setText(socialLinkValue, '연동 완료');
}

function openSocialLink(provider) {
  if (!canLinkSocialAccount(guest) || socialLinkDialog.open) return false;
  socialLinkError.hidden = true;
  socialLinkDialog.showModal();
  const button = socialLinkProviders.find(item => item.value === provider) ?? socialLinkProviders[0];
  button.focus({ preventScroll: true });
  return true;
}

socialLinkButton.addEventListener('click', () => openSocialLink());
window.addEventListener('pageshow', updateSocialLinkStatus);
window.addEventListener('storage', updateSocialLinkStatus);
onLanguageChange(updateSocialLinkStatus);
closeSocialLink.addEventListener('click', () => socialLinkDialog.close());
socialLinkDialog.addEventListener('close', () => scene?.invalidate());
socialLinkDialog.addEventListener('cancel', event => {
  if (closeSocialLink.disabled) event.preventDefault();
});
socialLinkForm.addEventListener('submit', async event => {
  event.preventDefault();
  if (closeSocialLink.disabled || !event.submitter) return;
  socialLinkError.hidden = true;
  const buttons = [closeSocialLink, ...socialLinkProviders];
  for (const button of buttons) button.disabled = true;
  try {
    await startSocialAuth(event.submitter.value, guest.userId);
  } catch (error) {
    setText(socialLinkError, error.message || '소셜 인증을 시작하지 못했어요. 다시 시도해 주세요.');
    socialLinkError.hidden = false;
  } finally {
    for (const button of buttons) button.disabled = false;
  }
  if (!socialLinkError.hidden) event.submitter.focus({ preventScroll: true });
});

settingsToggle.addEventListener('click', () => showSettings(settingsPanel.inert));
nameplatesToggle.addEventListener('click', () => {
  session.showNames = !session.showNames;
  applyNameplateSetting();
  persist();
});
outsideToggle.addEventListener('click', () => showOutdoorSettings(outsidePanel.inert));
for (const [index, tab] of settingsTabs.entries()) {
  tab.addEventListener('click', () => showSettingsTab(tab));
  tab.addEventListener('keydown', event => {
    const keys = { ArrowRight: index + 1, ArrowLeft: index - 1, Home: 0, End: settingsTabs.length - 1 };
    if (!Object.hasOwn(keys, event.key)) return;
    event.preventDefault();
    event.stopPropagation();
    const next = settingsTabs[(keys[event.key] + settingsTabs.length) % settingsTabs.length];
    showSettingsTab(next);
    next.focus();
  });
}
document.addEventListener('pointerdown', event => {
  if (!settingsPanel.inert && !get('room-settings').contains(event.target)
    && !socialLinkDialog.contains(event.target)) showSettings(false);
  if (!outsidePanel.inert && !cameraControls.contains(event.target)) showOutdoorSettings(false);
  if (roomAudio.isOpen() && !cameraControls.contains(event.target)) roomAudio.close();
});

let changingFullscreen = false;
const canFullscreen = document.fullscreenEnabled && document.documentElement.requestFullscreen && document.exitFullscreen;

async function toggleFullscreen(event) {
  if (changingFullscreen) return;
  const button = event.currentTarget;
  const dialog = button.closest('dialog');
  const notice = get(dialog ? 'focus-fullscreen-notice' : 'fullscreen-notice');
  const scrollTop = dialog?.scrollTop;
  notice.hidden = true;
  changingFullscreen = true;
  try {
    if (document.fullscreenElement) {
      await document.exitFullscreen();
    } else {
      await document.documentElement.requestFullscreen();
      if (dialog?.open && !dialog.hasAttribute('data-closing')
        && !dialog.contains(document.elementFromPoint(innerWidth / 2, innerHeight / 2))) {
        // Some browsers place the fullscreen document above an existing modal.
        dialog.dataset.fullscreenReopen = '';
        dialog.close();
        dialog.showModal();
        dialog.scrollTop = scrollTop;
        button.focus({ preventScroll: true });
      }
    }
  } catch {
    notice.hidden = false;
    if (!dialog) announce(notice.textContent);
  } finally {
    changingFullscreen = false;
  }
}

function updateFullscreenToggles() {
  const expanded = Boolean(document.fullscreenElement);
  const label = expanded ? '전체화면 닫기' : '전체화면';
  for (const button of fullscreenToggles) {
    button.setAttribute('aria-pressed', String(expanded));
    setAttribute(button, 'aria-label', label);
    const text = button.querySelector('span');
    if (text) setText(text, label);
    if (button.hasAttribute('data-tooltip')) setAttribute(button, 'data-tooltip', label);
    button.querySelector('use').setAttribute('href', expanded ? '#fullscreen-exit-glyph' : '#fullscreen-glyph');
  }
}

if (canFullscreen) {
  for (const button of fullscreenToggles) {
    button.hidden = false;
    button.addEventListener('click', toggleFullscreen);
  }
  document.addEventListener('fullscreenchange', updateFullscreenToggles);
  updateFullscreenToggles();
}

const visit = attachVisit({
  getProfile: () => session,
  canChooseEntry: () => !guest && !preview,
  onSocialLogin: startSocialAuth,
  onChooseGuest() {
    socialSignup = null;
    clearSocialFlow();
  },
  onOpen() {
    positionPin(menuBoardButton, null);
    clearSeatChoice();
    closeSettingsPanels();
    tasks.close();
    notices.close();
    bulletin.close();
    scene?.clearKeys();
  },
  async onProfile(profile) {
    await saveProfile(profile);
    persist();
    refreshProfile();
  },
  onCoffeeChoice(choice) {
    scene?.prepareCoffee(choice).catch(failure => console.warn(failure));
  },
  async onOrder(choice) {
    scene?.prepareCoffee(choice).catch(failure => console.warn(failure));
    await saveProfile({ order: choice });
    coffeeOrder = { id: Symbol(), drink: choice };
    session.orderPlacedAt = 0;
    persist();
    refreshProfile();
    updateRoomControls();
    presence.shareCoffeeOrder(choice);
    greetOnCafeEntry();
    prepareOrderedCoffee();
    if (!session.seated) requestAnimationFrame(() => canvas.focus({ preventScroll: true }));
  },
  onSolo() { moveSpace('my-room'); }
});
get('visit-dialog').addEventListener('close', () => {
  greetOnCafeEntry();
  scene?.invalidate();
  if (session.nickname && (inMyRoom() || session.order)) {
    bulletin.enter().then(startTutorialWhenReady);
  }
});
get('open-profile').addEventListener('click', () => {
  canvas.focus({ preventScroll: true });
  visit.editProfile();
});

get('open-order').addEventListener('click', openCoffeeMenu);
menuBoardButton.addEventListener('click', openCoffeeMenu);
get('space-shortcut').addEventListener('click', () => {
  moveSpace(inMyRoom() ? 'cafe' : 'my-room');
  if (!get('visit-dialog').open) canvas.focus({ preventScroll: true });
});
const developerCoffeeDialog = get('developer-coffee-dialog');
const developerCoffeeMethods = developerCoffeeDialog.querySelectorAll('input[type="radio"]');
function updateDeveloperCoffeeMethod() {
  for (const choice of developerCoffeeMethods) {
    get(choice.getAttribute('aria-controls')).inert = !choice.checked;
  }
}
developerCoffeeDialog.addEventListener('change', updateDeveloperCoffeeMethod);
get('open-developer-coffee').addEventListener('click', () => {
  scene?.clearKeys();
  updateDeveloperCoffeeMethod();
  developerCoffeeDialog.showModal();
});
attachInquiry({
  onOpen() {
    closeSettingsPanels();
    scene?.clearKeys();
  },
  onClose() { settingsToggle.focus({ preventScroll: true }); }
});

function moveSpace(next) {
  if (!scene || !session.nickname || next === session.space) return;
  guestActions.close();
  clearSeatChoice();
  reports.cancelPicking(false);
  closeSettingsPanels();
  tasks.close();
  notices.close();
  bulletin.close();
  const solo = next === 'my-room';
  if (solo) applyView('iso');
  session.space = next;
  updateSpaceLightingControls();
  checkingSeat = false;
  if (solo) {
    presence.leave();
    joinedAt ||= Date.now();
  } else {
    session.seated = false;
  }
  scene.setSpace(next, session.seat);
  clearTimeout(baristaFarewellTimer);
  if (solo) {
    cafeWelcome = 'waiting';
    showBaristaSpeech({ type: 'farewell', nickname: session.nickname });
    baristaFarewellTimer = setTimeout(() => {
      if (inMyRoom()) showBaristaSpeech(null);
    }, 4600);
  } else {
    showBaristaSpeech(null);
    greetOnCafeEntry();
  }
  if (!solo) applyView('first');
  outdoorClock.refresh();
  spaceSwitcher.setSpace(next);
  refreshProfile();
  updateRoomControls();
  persist();
  if (!solo && !session.order) visit.begin('menu');
  if (solo) startTutorialWhenReady();
}

function updateLightingLabels() {
  const { white, intensity } = session.lighting;
  const tone = white === 0 ? t('따뜻한 색') : white === 100 ? t('흰색') : t('흰색 {amount}%', { amount: white });
  const level = intensity === 0 ? '꺼짐' : intensity + '%';
  lighting.whiteValue.textContent = tone;
  lighting.white.setAttribute('aria-valuetext', tone);
  setText(lighting.intensityValue, level);
  setAttribute(lighting.intensity, 'aria-valuetext', level);
}

onLanguageChange(updateLightingLabels);

for (const input of [lighting.white, lighting.intensity]) {
  input.addEventListener('input', () => {
    session.lighting = readLampSettings({ white: lighting.white.valueAsNumber, intensity: lighting.intensity.valueAsNumber });
    updateLightingLabels();
    scene?.setLampSettings(session.lighting, session.cafeLighting);
    persist();
  });
}

function showBlindControl(openness) {
  blindToggle.hidden = openness === null;
  const label = openness === 1 ? '블라인드 닫기' : '블라인드 열기';
  if (blindToggle.textContent !== t(label)) setText(blindToggle, label);
}

blindToggle.addEventListener('click', () => scene?.toggleBlind());

function canSelectSeat(seat) {
  if (!seat || !session.nickname || checkingSeat || reports.isPicking()) return false;
  if (inMyRoom()) {
    return seat !== scene?.selection && (seat !== scene?.myRoom?.balconySeat || !isRainWeather(session.weather));
  }
  return session.seated && seat.id !== session.seat
    && !occupiedSeats.has(seat.id);
}

function updateSpaceLightingControls() {
  const solo = inMyRoom();
  get('open-cafe-light-map').hidden = solo;
  get('my-room-light-settings').hidden = !solo;
}

function chooseSeat(seat) {
  if (!seat) return clearSeatChoice();
  if (!canSelectSeat(seat) || document.querySelector('dialog:modal')) return;
  scene.previewSeat(seat);
  updateRoomControls();
}

function clearSeatChoice(restoreFocus = false) {
  if (!scene?.previewedSeat) return false;
  const focused = seatChoice.contains(document.activeElement);
  scene.previewSeat(null);
  seatChoice.hidden = true;
  if (restoreFocus && focused) canvas.focus({ preventScroll: true });
  updateRoomControls();
  return true;
}

function showSeatMarker(seat, point, selected) {
  if (seat && !selected) {
    const name = seatLabel(seat.name);
    if (seatHover.textContent !== name) seatHover.textContent = name;
  }
  positionPin(seatHover, seat && !selected ? point : null);
  if (!selected) {
    seatChoice.hidden = true;
    return;
  }
  const name = seatLabel(seat.name);
  const opening = seatChoice.hidden || seatChoiceName.textContent !== name;
  if (seatChoiceName.textContent !== name) seatChoiceName.textContent = name;
  seatChoice.hidden = false;
  const { clientWidth: width, clientHeight: height } = viewport;
  const margin = seatChoice.offsetWidth / 2 + 10;
  const visible = point && Math.abs(point.x) < 1 && Math.abs(point.y) < 1;
  const x = visible ? (.5 + point.x / 2) * width : width / 2;
  const y = visible ? (.5 - point.y / 2) * height - 7 : height - 104;
  const left = Math.round(Math.max(margin, Math.min(width - margin, x)));
  const top = Math.round(Math.max(seatChoice.offsetHeight + 12, Math.min(height - 18, y)));
  seatChoice.style.transform = 'translate(' + left + 'px,' + top + 'px) translate(-50%,-100%)';
  if (opening) confirmSeat.focus({ preventScroll: true });
}

confirmSeat.addEventListener('click', () => {
  const seat = scene?.previewedSeat;
  if (!canSelectSeat(seat)) return clearSeatChoice(true);
  clearSeatChoice(true);
  selectSeat(seat.id);
});
get('cancel-seat-choice').addEventListener('click', () => clearSeatChoice(true));

function selectSeat(id) {
  if (!scene || !session.nickname || get('visit-dialog').open) return;
  if (inMyRoom()) {
    const seat = scene.seats.find(item => item.id === id);
    if (!seat || seat === scene.selection) return;
    if (seat === scene.myRoom.balconySeat && isRainWeather(session.weather)) return;
    scene.setSeat(id);
    if (seat === scene.myRoom.balconySeat) selectView('first');
    announce(t(seat === scene.myRoom.balconySeat ? '{name}에 앉았어요.' : '{name}으로 돌아왔어요.', { name: seatLabel(seat.name) }));
    return;
  }
  if (!session.order) return;
  if (session.seated && id === session.seat) return;
  if (presence.requestSeat(id)) {
    checkingSeat = true;
    updateRoomControls();
  }
}

function handleSeatResult({ seat: id, accepted, seated, error }) {
  checkingSeat = false;
  const seat = scene?.seats.find(item => item.id === id);
  if (!seat) { updateRoomControls(); return; }
  if (!accepted) {
    if (!seated && session.seated) {
      selectView('iso');
      session.seated = false;
      scene.setSeated(false);
      persist();
    }
    updateRoomControls();
    if (error && !occupiedSeats.has(id)) reportError(error);
    else {
      notices.warnSeat(seat.name);
      announce(t('{name}에는 이미 다른 손님이 앉아 있어요.', { name: seatLabel(seat.name) }));
    }
    return;
  }
  const moved = !session.seated || session.seat !== id;
  session.seat = id;
  session.seated = true;
  scene.setSeat(id);
  scene.setSeated(true);
  presence.updateCoffee();
  updateRoomControls();
  persist();
  if (moved) announce(t('{name}에 앉았어요.', { name: seatLabel(seat.name) }));
  startTutorialWhenReady();
}

function showMarker(point) {
  positionPin(pin, hasSeat() ? point : null);
  if (pin.hidden) return;
  if (inMyRoom() || !session.showNames) selfNameplate.update({ nickname: t('나') }, 'name');
  else updateSelfNameplate(Date.now());
}

function applyNameplateSetting() {
  nameplatesToggle.setAttribute('aria-checked', String(session.showNames));
  setText(get('nameplates-switch-state'), session.showNames ? '켜짐' : '꺼짐');
  presence.setNameplatesVisible(session.showNames);
  clearInterval(nameplateTimer);
  if (session.showNames) nameplateTimer = setInterval(updateNameplateDetails, 1000);
  scene?.invalidate();
}

function visitFocus(member, now) {
  const extra = Math.max(0, Math.min(now, member.focusUntil) - member.focusAt);
  return member.focusMs + extra;
}

function updateSelfNameplate(now) {
  selfNameplate.update({
    nickname: t('나'),
    activity,
    focusMs: selfPresence ? visitFocus(selfPresence, now) : timer.focusSince(joinedAt || now, now),
    taskTitle: tasks.publicTitle()
  });
}

function updateNameplateDetails() {
  if (document.hidden || inMyRoom()) return;
  const now = Date.now();
  if (!pin.hidden) updateSelfNameplate(now);
  for (const [id, label] of visitorPins) {
    const member = guests.get(id);
    if (member && !label.element.hidden && label.element.hasAttribute('data-nameplate')) {
      label.update({ ...member, focusMs: visitFocus(member, now) });
    }
  }
}

function canOpenCoffeeMenu() {
  return session.nickname && !reports.isPicking() && !document.querySelector('dialog:modal');
}

function showMenuBoard(point) {
  positionPin(menuBoardButton, point && !inMyRoom() && canOpenCoffeeMenu() ? point : null);
}

function openCoffeeMenu() {
  if (!canOpenCoffeeMenu()) return;
  canvas.focus({ preventScroll: true });
  visit.orderAgain();
}

function positionPin(element, point) {
  const visible = point && Math.abs(point.x) < .93 && Math.abs(point.y) < .90;
  element.hidden = !visible;
  if (!visible) return;
  const x = Math.round((.5 + point.x / 2) * viewport.clientWidth);
  const y = Math.round((.5 - point.y / 2) * viewport.clientHeight);
  element.style.transform = 'translate(' + x + 'px,' + y + 'px) translate(-50%,-106%)';
}

function typeBaristaSpeech(speech, animate = true) {
  const message = speech.type === 'order' ? '{name}님, 주문하신 {drink} 나왔습니다!'
    : speech.type === 'welcome' ? '{name}님, 어서 오세요!' : '{name}님, 안녕히 가세요!';
  const text = t(message, { name: speech.nickname, drink: t(coffeeMenu[speech.drink] ?? '') });
  baristaAnnouncement.textContent = text;
  baristaTyper.show(text, animate);
}

function canBaristaRespond() {
  return !document.hidden && !stage.inert && !baristaUiArrival && !get('visit-dialog').open && !socialLinkDialog.open;
}

function greetOnCafeEntry() {
  if (!scene || inMyRoom() || cafeWelcome !== 'waiting' || !session.nickname || !session.order) return;
  if (document.hidden) {
    cafeWelcome = 'finished';
    startTutorialWhenReady();
    return;
  }
  cafeWelcome = 'queued';
  scene.requestBarista({ type: 'welcome', nickname: session.nickname, guestKey: localBaristaGuest, entryWelcome: true });
}

function waitForBaristaUi(arrival) {
  if (!arrival) return;
  baristaUiArrival = arrival;
  function resume() {
    if (baristaUiArrival !== arrival) return;
    baristaUiArrival = null;
    scene?.invalidate();
  }
  arrival.then(resume, resume);
}

function showBaristaSpeech(speech, point) {
  if (speech?.nickname && speech !== baristaMessage && !canBaristaRespond()) return;
  if (speech !== baristaMessage) {
    const welcomeEnded = cafeWelcome === 'queued' && baristaMessage?.entryWelcome && !inMyRoom();
    if (speech?.nickname) {
      if (coffeeOrder && speech.orderId === coffeeOrder.id) {
        const served = coffeeOrder;
        coffeeOrder = null;
        session.orderPlacedAt = Date.now();
        persist();
        refreshProfile();
        coffeePreparation.complete(served.drink, { previouslyRecorded: served.receiptRecorded });
      }
      baristaMessage = speech;
      typeBaristaSpeech(speech);
    } else {
      if (baristaMessage) {
        baristaTyper.cancel();
        baristaAnnouncement.textContent = '';
      }
      baristaMessage = null;
    }
    if (welcomeEnded) {
      cafeWelcome = 'finished';
      startTutorialWhenReady();
    }
  }
  if (!speech?.nickname) {
    baristaBubble.hidden = true;
    return;
  }
  const anchored = point && point.z >= -1 && point.z <= 1 && Math.abs(point.x) < .70 && Math.abs(point.y) < .71;
  if (anchored) positionPin(baristaBubble, point);
  else {
    baristaBubble.style.transform = '';
    baristaBubble.hidden = false;
  }
  baristaBubble.toggleAttribute('data-anchored', Boolean(anchored));
}

onLanguageChange(() => {
  if (baristaMessage) typeBaristaSpeech(baristaMessage, false);
  scene?.invalidate();
});

function showVisitorMarkers(markers, hovered) {
  const connected = new Set();
  const mode = reports.isPicking() ? 'report' : session.showNames ? 'details' : 'name';
  const now = Date.now();
  for (const { id, nickname, point } of markers) {
    connected.add(id);
    let label = visitorPins.get(id);
    if (!label) {
      const element = document.createElement('button');
      element.type = 'button';
      element.className = 'avatar-name visitor-name';
      element.addEventListener('click', () => selectGuest(id, element));
      element.addEventListener('focus', () => scene.setReportGuestFocus(id));
      element.addEventListener('blur', () => scene.setReportGuestFocus(null));
      label = createAvatarLabel(element);
      presenceLabels.append(element);
      visitorPins.set(id, label);
    }
    const member = guests.get(id);
    label.update(mode === 'details' && member ? { ...member, focusMs: visitFocus(member, now) } : { nickname }, mode);
    label.element.toggleAttribute('data-hovered', id === hovered || id === guestActions.selected);
    positionPin(label.element, point);
  }
  for (const [id, label] of visitorPins) {
    if (connected.has(id)) continue;
    label.element.remove();
    visitorPins.delete(id);
  }
  guestActions.update(markers);
}

function selectGuest(id, trigger = canvas) {
  const member = guests.get(id);
  if (reports.isPicking()) reports.select(id);
  else if (member && !document.querySelector('dialog:modal')) {
    clearSeatChoice();
    closeSettingsPanels();
    scene.clearKeys();
    guestActions.open(member, trigger);
  }
}

function openGuest(id, trigger = canvas) {
  const guest = guests.get(id);
  if (!guest || document.querySelector('dialog:modal')) return;
  clearSeatChoice();
  closeSettingsPanels();
  tasks.close();
  notices.close();
  bulletin.close();
  scene.clearKeys();
  guestNotebook.open(guest, trigger);
  presence.watchGuest(id);
}

function showZoom(scale, min, max) {
  zoom.value.textContent = Math.round(scale * 100) + '%';
  zoom.in.disabled = scale >= max - .001;
  zoom.out.disabled = scale <= min + .001;
}

function updateCameraHeightLabel() {
  const height = session.cameraHeight;
  const label = height === 0 ? '기본' : (height > 0 ? '+' : '−') + Math.abs(height) + ' cm';
  setText(cameraHeight.value, label);
  setAttribute(cameraHeight.input, 'aria-valuetext', label);
}

cameraHeight.input.addEventListener('input', () => {
  session.cameraHeight = cameraHeight.input.valueAsNumber;
  updateCameraHeightLabel();
  scene?.setFirstHeightOffset(session.cameraHeight / 100);
  persist();
});

function selectView(next) {
  if (!scene || !hasSeat() || (next === 'first' && reports.isPicking())) return;
  applyView(next);
}

function applyView(next) {
  if (next === view) return;
  guestActions.close();
  view = next;
  const first = view === 'first';
  if (first) spaceSwitcher.setGap(null);
  scene.setView(view);
  stage.classList.toggle('first-person', first);
  viewToggle.setAttribute('aria-pressed', String(first));
  setAttribute(viewToggle, 'data-tooltip', first ? '아이소메트릭으로 전환 (1)' : '1인칭으로 전환 (2)');
  viewIcon.setAttribute('href', first ? '#view-first-glyph' : '#view-isometric-glyph');
  zoom.group.hidden = first;
}
viewToggle.addEventListener('click', () => selectView(view === 'iso' ? 'first' : 'iso'));
function restoreView() {
  if (!scene) return;
  scene.restoreView();
  announce('시점을 원위치로 돌렸어요.');
}
get('camera-home').addEventListener('click', restoreView);
zoom.in.addEventListener('click', () => scene?.zoomBy(1.22));
zoom.out.addEventListener('click', () => scene?.zoomBy(1 / 1.22));

function revealNotebook(visible) {
  if (!visible) timer.closeSettings(false);
  notebook.hidden = !visible;
  get('open-timer').setAttribute('aria-expanded', String(visible));
  updateRoomControls();
  get(visible ? 'minimize-timer' : 'open-timer').focus({ preventScroll: true });
  scene?.clearKeys();
}
get('open-timer').addEventListener('click', () => revealNotebook(true));
get('minimize-timer').addEventListener('click', () => revealNotebook(false));
get('open-timer-settings').addEventListener('click', () => {
  showSettings(false);
  revealNotebook(true);
  timer.openSettings();
});
note.addEventListener('input', () => {
  try {
    localStorage.setItem(NOTE, note.value);
  } catch {
    // The note is still available in this tab.
  }
});

document.addEventListener('keydown', event => {
  if (!scene || stage.inert || document.querySelector('dialog:modal') || event.altKey || event.metaKey || event.ctrlKey || event.isComposing) return;
  if (event.key === 'Escape') {
    if (document.querySelector('.timer-chime-popover:popover-open')) return;
    if (cafeLightMap.close()) return;
    if (reports.cancelPicking()) return;
    if (guestActions.close(true)) return;
    if (clearSeatChoice(true)) return;
    if (!settingsPanel.inert) {
      showSettings(false);
      settingsToggle.focus();
    } else if (!outsidePanel.inert) {
      showOutdoorSettings(false);
      outsideToggle.focus({ preventScroll: true });
    } else if (roomAudio.isOpen()) {
      roomAudio.close(true);
    } else if (tasks.isOpen()) {
      tasks.close(true);
    } else if (notices.isOpen()) {
      notices.close(true);
    } else if (bulletin.isOpen()) {
      bulletin.close(true);
    } else if (!notebook.hidden) {
      if (!timer.closeSettings()) revealNotebook(false);
    }
    return;
  }
  if (event.target.closest('input, select, textarea, [contenteditable], #room-settings, #camera-controls, #timer-settings, #space-switcher, #youtube-dock, #seat-choice, #guest-actions')) return;
  if (event.code === 'Digit1' || event.code === 'Digit2') selectView(event.code === 'Digit1' ? 'iso' : 'first');
  if (event.code === 'KeyR') restoreView();
  if (view === 'iso' && (event.key === '+' || event.key === '=' || event.key === '-')) {
    event.preventDefault();
    scene.zoomBy(event.key === '-' ? 1 / 1.18 : 1.18);
  }
  if (arrowKeys.has(event.code) || (view === 'iso' && panKeys.has(event.code))) {
    event.preventDefault();
    scene.setKey(event.code, true);
  }
});
document.addEventListener('keyup', event => {
  if (arrowKeys.has(event.code) || panKeys.has(event.code)) scene?.setKey(event.code, false);
});
window.addEventListener('blur', () => scene?.clearKeys());
document.addEventListener('visibilitychange', () => {
  scene?.setBaristaBackgrounded(document.hidden);
  if (document.hidden) {
    scene?.clearKeys();
    clearTimeout(baristaFarewellTimer);
    if (cafeWelcome === 'queued') {
      cafeWelcome = 'finished';
      startTutorialWhenReady();
    }
    showBaristaSpeech(null);
    return;
  }
  showRoomClock();
  scene?.invalidate();
  if (tutorialOnReturn) {
    tutorialOnReturn = false;
    startTutorialWhenReady();
  }
});

const timer = attachTimer({
  announce, stomp, onError: reportError, firstVisit: !session.nickname,
  onActivity(next, end, focusActive) {
    activity = next;
    activityEnd = end;
    focusSessionActive = focusActive;
    updateSponsorVisibility();
    if (scene) {
      scene.setActivity(activity, focusSessionActive);
      scene.setCoffeeAmount(coffeeSample());
      presence.updateCoffee();
    }
  }
});
refreshFocusAudio = attachFocusTimer({
  roomAudio,
  onOpen() {
    closeSettingsPanels();
    tasks.close();
    notices.close();
    bulletin.close();
    scene?.clearKeys();
    scene?.setRenderingSuspended(true);
  },
  onClosing() {
    scene?.setRenderingSuspended(false);
  }
});

get('retry-connection').addEventListener('click', () => location.reload());

function revealStage() {
  connectionToastPending = false;
  entryLoading.dismiss();
  stage.inert = false;
}

function showGuestError(error) {
  const expires = error.data?.expiresAt && new Date(error.data.expiresAt);
  const message = error.status === 401 ? '게스트 세션을 다시 확인해 주세요.' : error.message || '카페에 연결할 수 없어요.';
  setText(stageStatus, expires && Number.isFinite(expires.getTime())
    ? `${message} (${expires.toLocaleString('ko-KR', { timeZone: 'Asia/Seoul' })})` : message);
  get('stage-feedback').hidden = false;
  get('retry-connection').hidden = false;
}

function beginVisit() {
  if (!guest && !preview) {
    const missingSession = socialResult && !socialSignup;
    visit.begin(socialSignup ? 'profile' : 'start', missingSession ? '로그인 세션을 확인하지 못했어요. 다시 시작해 주세요.' : undefined);
  } else if (!session.nickname) visit.begin();
  else if (!inMyRoom() && !session.order) visit.begin('menu');
  else {
    greetOnCafeEntry();
    bulletin.enter().then(startTutorialWhenReady);
  }
}

window.addEventListener('guest-access-changed', ({ detail }) => {
  if (!guest) return;
  stomp.stop();
  showGuestError(detail);
});
if (guestError) {
  revealStage();
  showGuestError(guestError);
  stage.classList.add('fallback');
} else try {
  entryLoading.update(15, '카페를 준비하고 있어요');
  const { createScene } = await sceneModule;
  entryLoading.update(30, '카페 공간을 만드는 중이에요');
  scene = await createScene({
    canvas, viewport,
    onSeat: chooseSeat,
    canSelectSeat,
    onSeatMarker: showSeatMarker,
    onGuest: selectGuest,
    onCheerNote: () => cheerNotes.openInbox(),
    onCheerNoteHover: point => positionPin(cheerNoteHint, point && {
      x: Math.max(-.8, Math.min(.8, point.x)),
      y: Math.max(-.88, Math.min(.84, point.y))
    }),

    menuBoardButton,
    onMenuBoard: showMenuBoard,
    onOrderMenu: openCoffeeMenu,
    onBaristaSpeech: showBaristaSpeech,
    canBaristaRespond,
    onZoom: showZoom,
    onMarker: showMarker,
    onVisitors: showVisitorMarkers,
    onSpaceGap: spaceSwitcher.setGap,
    onBlind: showBlindControl,
    onTablePropBlocked() {
      // Consecutive room updates can clear an overlap before the table settles.
      propPlacementWarningTimer = setTimeout(() => {
        if (!scene?.tablePropBlocked) return;
        dismissPropPlacementWarning = propPicker.showPlacementFeedback(propPlacementBlocked) ?? notices.warn(propPlacementBlocked);
      }, propPlacementWarningDelay);
    },
    onTablePropChange() {
      if (!scene?.tablePropBlocked) {
        clearTimeout(propPlacementWarningTimer);
        dismissPropPlacementWarning?.();
        dismissPropPlacementWarning = undefined;
      }
      presence.updateTableProp();
    },
    spaceHeadroom: spaceSwitcher.headroom,
    seated: false,
    tableProp: tableStyle.prop,
    tablePropColor: tableStyle.propColor
  });
  entryLoading.update(65, '첫 화면을 그리는 중이에요');
  if (!scene.seats.some(seat => seat.id === session.seat)) {
    session.seated = false;
    session.seat = scene.selection.id;
    scene.setSeated(false);
    persist();
  }
  scene.setSeat(session.seat);
  if (inMyRoom()) {
    scene.setSpace('my-room', session.seat);
    joinedAt = Date.now();
  } else {
    session.seated = false;
  }
  scene.setCloudAmount(session.cloudAmount);
  outdoorClock.refresh();
  scene.setLampSettings(session.lighting, session.cafeLighting);
  scene.setFirstHeightOffset(session.cameraHeight / 100);
  if (!inMyRoom()) applyView('first');
  scene.setActivity(activity, focusSessionActive);
  activateGuest();
  refreshProfile();
  prepareOrderedCoffee();
  updateRoomControls();
  await scene.prepareInitialView(progress => entryLoading.update(83 + Math.floor(16 * progress), '주변을 둘러볼 준비를 하고 있어요'));
  if (scene.renderer.context?.isContextLost?.()) throw new Error('Rendering context lost during entry');
  await entryLoading.finish('카페가 준비됐어요');
  const arrival = entryLoading.showStage(stage);
  waitForBaristaUi(arrival);
  await arrival;
  if (connectionToastPending) {
    connectionToastPending = false;
    if (stomp.connected) notices.receive('connected');
  }
  const needsLink = socialResult?.status === 'LINK_REQUIRED' || socialResult?.status === 'SIGNUP_REQUIRED';
  if (needsLink && openSocialLink(socialResult.provider)) {
    socialLinkDialog.addEventListener('close', beginVisit, { once: true });
  } else beginVisit();
} catch (error) {
  console.error(error);
  stage.classList.add('fallback');
  setText(stageStatus, '3D 카페를 불러오지 못했어요. 다시 연결해 주세요.');
  get('stage-feedback').hidden = false;
  get('retry-connection').hidden = false;
  revealStage();
}
