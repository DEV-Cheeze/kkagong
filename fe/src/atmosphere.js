const dayMinutes = 1440;
const radians = Math.PI / 180;
const latitude = 37.52 * radians;
const longitude = 127.03;
const solarHorizon = Math.sin(-.833 * radians);
const clock = new Intl.DateTimeFormat('en-GB', {
  timeZone: 'Asia/Seoul', year: 'numeric', month: 'numeric', day: 'numeric',
  hour: 'numeric', minute: 'numeric', second: 'numeric', hourCycle: 'h23'
});

export const homeLight = {
  sun: [-3.8, 8.7, 9.1], strength: 1, direct: 1, ambient: 1, shadow: .88, interiorDaylight: 1,
  grade: [1, 1, 1], exteriorLift: 0, beam: 0, sunColor: '#fff2d8'
};

const weatherTypes = {
  clear: { strength: 1, beam: 1, dimming: 0, exterior: [1, 1, 1] },
  cloud: { strength: .53, beam: .11, dimming: .024, exterior: [.88, .91, .94] },
  rain: { strength: .34, beam: 0, dimming: .057, exterior: [.72, .79, .85] },
  storm: { strength: .21, beam: 0, dimming: .098, exterior: [.57, .60, .64] }
};

const mix = (a, b, t) => a + (b - a) * t;
const clamp = (value, minimum, maximum) => Math.min(maximum, Math.max(minimum, value));
const smooth = (value, start, end) => {
  const t = clamp((value - start) / (end - start), 0, 1);
  return t * t * (3 - 2 * t);
};
const mixChannels = (a, b, t) => a.map((channel, i) => mix(channel, b[i], t));
const hex = channels => '#' + channels.map(channel => Math.round(channel).toString(16).padStart(2, '0')).join('');

const skySteps = [
  [-18, 'night'], [-13, 'nightBlue'], [-8, 'blueDawn', 'blueDusk'],
  [-3, 'dawn', 'roseDusk'], [2, 'sunrise', 'sunset'], [9, 'morning', 'goldenHour'],
  [19, 'lateMorning', 'warmAfternoon'], [33, 'day'], [67, 'highDay']
];

function skyAt(altitude, evening) {
  const name = stop => (evening && stop[2]) || stop[1];
  const last = skySteps.at(-1);
  if (altitude <= skySteps[0][0]) return { from: 'night', to: 'night', blend: 0 };
  if (altitude >= last[0]) return { from: name(last), to: name(last), blend: 0 };
  const next = skySteps.findIndex(stop => altitude < stop[0]);
  const low = skySteps[next - 1];
  const high = skySteps[next];
  return { from: name(low), to: name(high), blend: (altitude - low[0]) / (high[0] - low[0]) };
}

export function wrapMinutes(value) {
  return (value % dayMinutes + dayMinutes) % dayMinutes;
}

export function formatClock(minutes) {
  const minute = Math.floor(wrapMinutes(minutes));
  return [Math.floor(minute / 60), minute % 60].map(n => String(n).padStart(2, '0')).join(':');
}

export function seoulClock(date = new Date()) {
  const local = {};
  for (const { type, value } of clock.formatToParts(date)) {
    if (type !== 'literal') local[type] = Number(value);
  }
  const localDate = Date.UTC(local.year, local.month - 1, local.day);
  return {
    minutes: local.hour * 60 + local.minute + local.second / 60,
    day: 1 + (localDate - Date.UTC(local.year, 0, 1)) / 86400000,
    dateStamp: localDate / 86400000
  };
}

// The astronomical track uses positive x for east and positive z for south.
export function seoulSolarDay(day, dateStamp = day) {
  const annualAngle = 2 * Math.PI * (day - 81) / 364;
  const equation = 9.87 * Math.sin(2 * annualAngle) - 7.53 * Math.cos(annualAngle) - 1.5 * Math.sin(annualAngle);
  const noon = 720 - (4 * (longitude - 135) + equation);
  const declination = 23.44 * radians * Math.sin(2 * Math.PI * (day - 81) / 365);
  const halfDay = Math.acos(clamp((solarHorizon - Math.sin(latitude) * Math.sin(declination)) /
    (Math.cos(latitude) * Math.cos(declination)), -1, 1)) / radians * 4;
  return { noon, declination, sunrise: noon - halfDay, sunset: noon + halfDay, dateStamp };
}

export function solarPosition(minutes, cycle) {
  const hourAngle = (minutes - cycle.noon) * radians / 4;
  const declination = cycle.declination;
  const east = -Math.cos(declination) * Math.sin(hourAngle);
  const up = Math.sin(latitude) * Math.sin(declination) + Math.cos(latitude) * Math.cos(declination) * Math.cos(hourAngle);
  const south = Math.sin(latitude) * Math.cos(declination) * Math.cos(hourAngle) - Math.cos(latitude) * Math.sin(declination);
  return { vector: [east, up, south], altitude: Math.asin(clamp(up, -1, 1)) / radians };
}

export function cafeSolarVector([east, up, south]) {
  // Let the morning sun pass above the alley before it lights the street from the right.
  const heading = Math.atan2(east, south);
  const azimuth = heading - 1.78 + smooth(heading, .30, .79);
  const altitude = Math.asin(up) + .32 * smooth(up, .05, .48) * (1 - smooth(up, .57, .94));
  const horizontal = Math.cos(altitude);
  return [Math.sin(azimuth) * horizontal, Math.sin(altitude), Math.cos(azimuth) * horizontal];
}

export function cafeAtmosphere(look) {
  const solarVector = cafeSolarVector(look.solarVector);
  const [, up, south] = solarVector;
  return {
    ...look, solarVector,
    sun: mixChannels(look.sun, solarVector.map(axis => axis * 14), smooth(up, -.08, -.016)),
    beam: .49 * smooth(up, .018, .18) * smooth(south, .075, .36) * weatherTypes[look.weather].beam
  };
}

export function validWeather(weather) {
  return Object.hasOwn(weatherTypes, weather) ? weather : 'clear';
}

export const defaultCloudAmount = 70;

export function normalizeCloudAmount(amount) {
  return Number.isFinite(amount) ? Math.round(clamp(amount, 0, 100)) : defaultCloudAmount;
}

export function isRainWeather(weather) {
  return weather === 'rain' || weather === 'storm';
}

export function makeAtmosphere(time, weather, cycle) {
  const minutes = wrapMinutes(time);
  const condition = validWeather(weather);
  const mood = weatherTypes[condition];
  const { vector, altitude } = solarPosition(minutes, cycle);
  const [, up, south] = vector;
  const daylight = .09 * smooth(altitude, -17, -5) + .39 * smooth(altitude, -8, 12) + .52 * smooth(altitude, 0, 34);
  const cloudLight = smooth(altitude, -17, 9);
  const directDaylight = smooth(altitude, -4, 23);
  const sunOpacity = condition === 'clear' ? smooth(up, -.016, .067) : 0;
  const throughWindow = smooth(south, .035, .36);
  const beforeNoon = minutes < cycle.noon;
  const sky = skyAt(altitude, !beforeNoon);
  const warmth = 1 - smooth(altitude, 2, 25);
  const direct = (.021 + directDaylight * (.24 + throughWindow * .739)) * mood.strength;
  const nightProgress = clamp((minutes + (beforeNoon ? dayMinutes : 0) - cycle.sunset) /
    (cycle.sunrise + dayMinutes - cycle.sunset), 0, 1);
  const nightOpacity = condition === 'clear' ? 1 - smooth(altitude, -17, -5) : 0;
  const lunarAzimuth = .86 - nightProgress * 1.72;
  const lunarRise = (9.2 + 12.7 * Math.sin(nightProgress * Math.PI)) / 61;
  const lunarLength = Math.hypot(1, lunarRise);
  const lunarVector = [Math.sin(lunarAzimuth) / lunarLength, lunarRise / lunarLength, Math.cos(lunarAzimuth) / lunarLength];
  const sunPosition = mixChannels(homeLight.sun, vector.map(axis => axis * 14), smooth(up, -.02, .10));
  const evening = mixChannels([205, 218, 243], [255, 192, 139], smooth(up, -.12, .04));
  return {
    ...homeLight, weather: condition, minutes,
    clock: { nightMinute: minutes + (beforeNoon ? dayMinutes : 0), nightDate: cycle.dateStamp - Number(beforeNoon),
      sunrise: cycle.sunrise, sunset: cycle.sunset },
    sky, warmth, solarVector: vector, sun: sunPosition, direct,
    cloudLight, sunOpacity, exteriorLift: .045 + .215 * cloudLight + .24 * sunOpacity,
    nightOpacity, lunarVector, moonColor: '#a9bde7',
    moonBeam: .121 * nightOpacity * smooth(lunarVector[1], .09, .30),
    streetLights: 1 - smooth(altitude, -7, -.75),
    ambient: .57 + daylight * (.43 - mood.dimming),
    interiorDaylight: .053 + daylight * (.947 - mood.dimming * 2),
    strength: (.030 + directDaylight * .970) * mood.strength,
    sunColor: hex(mixChannels([255, 243, 214], evening, warmth)),
    beam: .49 * smooth(up, .018, .18) * throughWindow * mood.beam,
    beamColor: hex(mixChannels([255, 244, 203], [249, 191, 134], warmth)),
    exterior: mixChannels([.38, .47, .66], [1.01, 1.03, 1.07], daylight).map((channel, i) => channel * mood.exterior[i]),
    grade: mixChannels([.86, .91, 1], [1.02, 1.01, .986], daylight)
  };
}
