import { onLanguageChange, setText, t } from './localization.js';
import { cafeSolarVector, formatClock, makeAtmosphere, seoulClock, seoulSolarDay, wrapMinutes } from './atmosphere.js';

const compass = ['북', '북동', '동', '남동', '남', '남서', '서', '북서'];
const minutesPerSecond = 15;

function solarLabel(vector, cafe) {
  const altitude = Math.asin(vector[1]) * 180 / Math.PI;
  if (altitude < -.83) return t('해가 지평선 아래에 있어요');
  const eighths = Math.round(Math.atan2(vector[0], -vector[2]) * 4 / Math.PI);
  const heading = compass[(eighths + compass.length) % compass.length];
  return t(cafe ? '카페 기준 태양 {heading}쪽 · 고도 {altitude}°' : '태양 {heading}쪽 · 고도 {altitude}°',
    { heading: t(heading), altitude: Math.max(0, Math.round(altitude)) });
}

export function attachOutdoorClock({ getWeather, isCafe, onLook }) {
  const get = id => document.getElementById(id);
  const label = get('outside-clock-label');
  const time = get('outside-clock');
  const slider = get('simulation-time');
  const play = get('simulation-play');
  const real = get('simulation-real-time');
  const position = get('simulation-sun');
  const daylight = get('simulation-daylight');
  let interval = 0;
  let simulated = null;
  let started = null;
  let day;
  let cycle;

  function currentMinutes(realMinutes, now) {
    if (simulated === null) return realMinutes;
    const elapsed = started === null ? 0 : (now - started) / 1000 * minutesPerSecond;
    return wrapMinutes(simulated + elapsed);
  }

  function refresh() {
    const live = seoulClock();
    if (live.dateStamp !== day) {
      day = live.dateStamp;
      cycle = seoulSolarDay(live.day, day);
      setText(daylight, '일출 {rise} · 일몰 {set}', { rise: formatClock(cycle.sunrise), set: formatClock(cycle.sunset) });
    }
    const minutes = currentMinutes(live.minutes, performance.now());
    const value = formatClock(minutes);
    const look = makeAtmosphere(minutes, getWeather(), cycle);
    const cafe = isCafe();
    setText(label, simulated === null ? '서울 현재 시각' : '설정 시각');
    time.dateTime = value;
    if (time.textContent !== value) time.textContent = value;
    slider.value = Math.floor(minutes);
    slider.setAttribute('aria-valuetext', value);
    position.textContent = solarLabel(cafe ? cafeSolarVector(look.solarVector) : look.solarVector, cafe);
    setText(play, started === null ? '재생' : '일시 정지');
    real.disabled = simulated === null;
    onLook(look);
  }

  onLanguageChange(refresh);

  function schedule() {
    clearInterval(interval);
    if (!document.hidden && (simulated === null || started !== null)) {
      interval = setInterval(refresh, started === null ? 2500 : 110);
    }
  }

  function pause() {
    if (started === null) return;
    simulated = currentMinutes(0, performance.now());
    started = null;
  }

  slider.addEventListener('input', () => {
    simulated = slider.valueAsNumber;
    started = null;
    refresh();
    schedule();
  });
  play.addEventListener('click', () => {
    if (started === null) {
      simulated ??= seoulClock().minutes;
      started = performance.now();
    } else {
      pause();
    }
    refresh();
    schedule();
  });
  real.addEventListener('click', () => {
    simulated = null;
    started = null;
    refresh();
    schedule();
  });
  document.addEventListener('visibilitychange', () => {
    if (document.hidden) pause();
    if (!document.hidden) refresh();
    schedule();
  });

  schedule();
  return { refresh };
}
