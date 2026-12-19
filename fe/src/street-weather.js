import * as THREE from './vendor/three.module.min.js';
import { addMesh, canvasTexture, groupAt, plane, randomFrom } from './cafe-map.js';
import { radialGlow } from './pixel-glow.js';
import { renderCloudField } from './sky-clouds.js';

const TAU = Math.PI * 2;
const rainColor = '#ffffff';
const skyDome = new THREE.SphereGeometry(1, 40, 22);
const clearSky = {
  night: ['#050914', '#091324', '#112037', '#192940'],
  nightBlue: ['#080e21', '#102140', '#263854', '#354967'],
  blueDawn: ['#162244', '#30476e', '#625d7a', '#927086'],
  blueDusk: ['#131e3b', '#2d385b', '#654d70', '#865d76'],
  dawn: ['#314a75', '#63779b', '#c18e96', '#e4aa94'],
  roseDusk: ['#25395e', '#536186', '#ad7287', '#d49180'],
  sunrise: ['#47769d', '#8296ae', '#edae9a', '#ffd6a7'],
  sunset: ['#374c77', '#727d9e', '#e49b82', '#ffc58a'],
  morning: ['#6795b4', '#9db5c6', '#e9cba6', '#f4e0bd'],
  goldenHour: ['#5682a7', '#8ba6be', '#dfb3a0', '#f3c99e'],
  lateMorning: ['#6899be', '#8cb3cc', '#c2d4db', '#e9dec8'],
  warmAfternoon: ['#6393b5', '#8eacc1', '#c7cbd0', '#ead9c0'],
  day: ['#6192bc', '#86aeca', '#b5d0df', '#d8e5e8'],
  highDay: ['#548dbe', '#79a7cd', '#a6c9df', '#d0e4ec']
};
const overcastSky = {
  cloud: { day: ['#556677', '#6b7d8d', '#8595a0', '#a3afb6'], night: ['#111722', '#19202b', '#232d3a', '#333f4d'] },
  rain: { day: ['#3c454f', '#4b5a69', '#657483', '#89949f'], night: ['#10141d', '#181e28', '#212a36', '#303945'] },
  storm: { day: ['#4b4c50', '#5b5c60', '#727374', '#8d8e90'], night: ['#101114', '#18191d', '#242528', '#333438'] }
};
const skyDaylight = {
  night: 0, nightBlue: .045, blueDawn: .13, blueDusk: .115, dawn: .26, roseDusk: .22,
  sunrise: .49, sunset: .43, morning: .70, goldenHour: .64,
  lateMorning: .89, warmAfternoon: .84, day: .96, highDay: 1
};
function skyGradient(colors, daylight) {
  const height = 192;
  const gain = 1.025 + .13 * daylight;
  const tones = colors.map(color => new THREE.Color(color).multiplyScalar(gain));
  const tone = new THREE.Color();
  return canvasTexture(4, height, ctx => {
    for (let y = 0; y < height; y++) {
      const row = THREE.MathUtils.clamp((y / height - .12) / .47 * 3, 0, 2.999);
      const lower = Math.floor(row);
      ctx.fillStyle = '#' + tone.copy(tones[lower]).lerp(tones[lower + 1], row - lower).getHexString();
      ctx.fillRect(0, y, 4, 1);
    }
  });
}

function starTexture(random) {
  const width = 1408;
  const height = 512;
  return canvasTexture(width, height, ctx => {
    const stars = [];
    for (let i = 0; i < 289; i++) {
      const front = i < 34;
      const shine = i % 31 === 0 ? 2 : i % 8 === 0 ? 1 : 0;
      for (let attempt = 0; attempt < 26; attempt++) {
        const x = Math.floor(width * (front ? .21 + random() * .09 : random()));
        const y = Math.floor(height * (front ? .365 + random() * .12 : .065 + random() * .428));
        const packed = stars.some(star => {
          const dx = Math.abs(x - star.x);
          const aroundDome = Math.min(dx, width - dx);
          const compression = Math.max(.40, .74 * Math.sin(Math.PI * (y + star.y) / (2 * height)));
          return Math.hypot(aroundDome * compression, y - star.y) < 6.5 + 1.6 * Math.max(shine, star.shine);
        });
        if (packed) continue;
        stars.push({ x, y, shine, warm: i % 3 === 0 });
        break;
      }
    }
    const warmStars = ['#baa994', '#e6d5b9', '#fff2ce'];
    const coolStars = ['#99aec8', '#c9daee', '#edf5ff'];
    for (const { x, y, shine, warm } of stars) {
      if (shine > 0) {
        const range = shine === 2 ? 3 : 2;
        const color = warm ? '255,222,163' : '181,216,255';
        for (let dy = -range; dy <= range; dy++) for (let dx = -range; dx <= range; dx++) {
          const distance = Math.hypot(dx, dy);
          if (distance === 0 || distance >= range) continue;
          const alpha = (1 - distance / range) ** 1.75 * .64;
          if (alpha < .045) continue;
          ctx.fillStyle = `rgba(${color},${alpha})`;
          ctx.fillRect((x + dx + width) % width, y + dy, 1, 1);
        }
      }
      ctx.fillStyle = (warm ? warmStars : coolStars)[shine];
      ctx.fillRect(x, y, 1, 1);
    }
  });
}

function moonTexture() {
  const craters = [[-5,-4,4.0], [6,3,4.3], [-3,7,3.3], [3,-8,2.6], [9,-3,2.3], [-9,2,2.8], [0,2,2.0]];
  return canvasTexture(48, 48, ctx => {
    for (let y = 0; y < 48; y++) for (let x = 0; x < 48; x++) {
      const dx = x - 23.5;
      const dy = y - 23.5;
      const distance = Math.hypot(dx, dy);
      if (distance > 21.5) continue;
      if (distance > 16.5) {
        ctx.fillStyle = distance < 19 ? 'rgba(200,214,216,.16)' : 'rgba(171,192,211,.07)';
      } else {
        const crater = craters.some(([cx, cy, r]) => Math.hypot(dx - cx, dy - cy) < r);
        const lower = dx + dy * 1.6 > 13;
        ctx.fillStyle = crater ? (lower ? '#a8b2b6' : '#c5c9bd') : (lower ? '#dbdecf' : '#f4efdb');
        if (distance > 15.6 && lower) ctx.fillStyle = '#bec9c6';
      }
      ctx.fillRect(x, y, 1, 1);
    }
  });
}

function sunTexture() {
  return canvasTexture(48, 48, ctx => {
    for (let y = 0; y < 48; y++) for (let x = 0; x < 48; x++) {
      const radius = Math.hypot(x - 23.5, y - 23.5);
      if (radius > 22) continue;
      ctx.fillStyle = radius < 13 ? '#fff9db' : radius < 15.2 ? '#fff0be'
        : radius < 18.5 ? 'rgba(254,222,156,.27)' : 'rgba(254,225,171,.10)';
      ctx.fillRect(x, y, 1, 1);
    }
  });
}

function boltTexture(seed) {
  const random = randomFrom(seed);
  const path = [[46 + Math.floor(random() * 9), 2]];
  for (let y = 12; y < 124; y += 8 + Math.round(random() * 8)) {
    const x = THREE.MathUtils.clamp(path.at(-1)[0] + (random() - .53) * 23, 23, 72);
    path.push([x, y]);
  }
  path.push([path.at(-1)[0] - 3, 125]);
  const forks = [2, 5, 7].filter(index => index + 1 < path.length).map(index => {
    const [x, y] = path[index];
    const sign = index % 2 ? -1 : 1;
    return [[x, y], [x + 12 * sign, y + 9], [x + 14 * sign, y + 18], [x + 24 * sign, y + 26]];
  });
  return canvasTexture(96, 128, ctx => {
    function pixelLine(points, thickness, color) {
      ctx.fillStyle = color;
      for (let i = 1; i < points.length; i++) {
        const [x, y] = points[i - 1];
        const dx = points[i][0] - x;
        const dy = points[i][1] - y;
        const steps = Math.ceil(Math.max(Math.abs(dx), Math.abs(dy)));
        for (let t = 0; t <= steps; t++) {
          ctx.fillRect(Math.round(x + dx * t / steps) - (thickness >> 1), Math.round(y + dy * t / steps), thickness, thickness);
        }
      }
    }
    pixelLine(path, 7, 'rgba(195,208,249,.23)');
    for (const fork of forks) pixelLine(fork, 3, 'rgba(195,208,249,.27)');
    for (const fork of forks) pixelLine(fork, 1, '#d9e2f6');
    pixelLine(path, 2, '#fffdf6');
  });
}

function makeDome(parent, radius, order, settings, geometry = skyDome) {
  const dome = addMesh(parent, geometry, new THREE.MeshBasicMaterial({
    side: THREE.BackSide, toneMapped: false, depthWrite: false, ...settings
  }), 0, 0, 0, false);
  dome.scale.setScalar(radius);
  dome.renderOrder = order;
  return dome;
}

function skyGlow(parent, x, y, z, size, inner, edge) {
  const material = new THREE.MeshBasicMaterial({
    map: radialGlow(96, inner, edge), transparent: true, depthWrite: false,
    toneMapped: false, alphaTest: .015, side: THREE.DoubleSide
  });
  const glow = plane(parent, material, x, y, z, size, size);
  glow.renderOrder = -25;
  return glow;
}

export function createStreetSky(parent, seed, cloudField, lightOrigin) {
  const random = randomFrom(seed);
  const sky = groupAt(parent, 0, 1.7, 17.1);
  const defaultGradient = skyGradient(clearSky.day, skyDaylight.day);
  const backdrop = makeDome(sky, 189, -30, { map: defaultGradient });
  const twilight = makeDome(sky, 188, -28, { map: defaultGradient, transparent: true });
  const stars = makeDome(sky, 185, -26, { map: starTexture(random), transparent: true, alphaTest: .04 });
  const clouds = renderCloudField(parent, cloudField, lightOrigin);
  const solarOrigin = new THREE.Vector3(...lightOrigin).sub(sky.position);
  const moonGlow = skyGlow(sky, 0, 0, 172, 32.8, [233, 241, 255], [98, 156, 227]);
  const moon = plane(sky, new THREE.MeshBasicMaterial({
    map: moonTexture(), transparent: true, depthWrite: false, toneMapped: false, alphaTest: .025
  }), 0, 0, 172, 9.15, 9.15);
  moon.renderOrder = -24;
  const sunGlow = skyGlow(sky, 0, 0, 168, 59.8, [255, 247, 211], [255, 184, 105]);
  const sun = plane(sky, new THREE.MeshBasicMaterial({
    map: sunTexture(), transparent: true, depthWrite: false, toneMapped: false, alphaTest: .04
  }), 0, 0, 167, 12.7, 12.7);
  sun.renderOrder = -24;
  const diskDirection = new THREE.Vector3();
  const normal = new THREE.Vector3(0, 0, 1);
  const flashDome = makeDome(sky, 60, -21, { color: '#e6e9f4', transparent: true });
  const bolt = plane(sky, new THREE.MeshBasicMaterial({
    map: boltTexture(seed + 919), transparent: true, depthWrite: false, toneMapped: false, alphaTest: .04
  }), 0, 15.4, 46, 6.7, 14.1);
  bolt.rotation.y = Math.PI;
  bolt.renderOrder = -20;
  bolt.visible = flashDome.visible = false;
  const gradients = new Map([['clear/day', defaultGradient]]);
  let diskOpacity = 0;
  let haloOpacity = 0;
  let lunarAzimuth = 0;
  let lastBoltSeed;

  function skyFor(weather, phase) {
    const key = weather + '/' + phase;
    if (!gradients.has(key)) {
      const daylight = skyDaylight[phase];
      const colors = weather === 'clear' ? clearSky[phase] : overcastSky[weather].night.map((shade, i) =>
        new THREE.Color(shade).lerp(new THREE.Color(overcastSky[weather].day[i]), daylight));
      gradients.set(key, skyGradient(colors, daylight));
    }
    return gradients.get(key);
  }

  return {
    setLook(look) {
      const { weather } = look;
      const upper = skyFor(weather, look.sky.to);
      backdrop.material.map = skyFor(weather, look.sky.from);
      twilight.material.map = upper;
      twilight.material.opacity = look.sky.blend;
      twilight.visible = look.sky.blend > .001;
      clouds.setLook(look);
      stars.visible = moon.visible = moonGlow.visible = look.nightOpacity > .012;
      stars.material.opacity = look.nightOpacity * .89;
      moon.material.opacity = look.nightOpacity;
      moonGlow.material.opacity = look.nightOpacity * .58;
      moon.position.fromArray(look.lunarVector).multiplyScalar(172);
      moon.quaternion.setFromUnitVectors(normal, diskDirection.copy(moon.position).normalize().negate());
      moonGlow.position.copy(moon.position).multiplyScalar(1.001);
      moonGlow.quaternion.copy(moon.quaternion);
      lunarAzimuth = Math.atan2(look.lunarVector[0], look.lunarVector[2]);
      sun.visible = sunGlow.visible = look.sunOpacity > .012;
      diskOpacity = look.sunOpacity;
      haloOpacity = look.sunOpacity * (.74 + .20 * look.warmth);
      sun.material.color.set(look.sunColor);
      diskDirection.fromArray(look.solarVector);
      sun.position.copy(solarOrigin).addScaledVector(diskDirection, 167);
      sunGlow.position.copy(solarOrigin).addScaledVector(diskDirection, 169);
      sun.quaternion.setFromUnitVectors(normal, diskDirection.negate());
      sunGlow.quaternion.copy(sun.quaternion);
    },
    animate(seconds, transmission) {
      clouds.animate(seconds);
      sun.material.opacity = diskOpacity * (.15 + .85 * transmission);
      sunGlow.material.opacity = haloOpacity * (.16 + .84 * transmission);
      stars.rotation.y = lunarAzimuth - seconds * .0016 % TAU;
    },
    setLightning(strike) {
      bolt.visible = flashDome.visible = strike !== null;
      if (!strike) return;
      if (strike.seed !== lastBoltSeed) {
        lastBoltSeed = strike.seed;
        bolt.material.map.dispose();
        bolt.material.map = boltTexture(strike.seed);
        bolt.position.set(strike.x, strike.ground + strike.height / 2 - sky.position.y, strike.z - sky.position.z);
        bolt.rotation.y = Math.atan2(-strike.x, strike.windowZ - strike.z);
        bolt.scale.set(strike.width / 6.7, strike.height / 14.1, 1);
      }
      bolt.material.opacity = strike.strength;
      flashDome.material.opacity = strike.strength * (.12 + strike.indoor * .14);
    }
  };
}

export function lightningAt(seconds) {
  const clock = seconds - 1.15;
  if (clock < 0) return null;
  const index = Math.floor(clock / 8.8);
  const offset = index === 0 ? 0 : 1.65 + randomFrom(6101 + index * 9449)() * 2.35;
  const age = clock - index * 8.8 - offset;
  if (age < 0 || age > .74) return null;
  return { index, strength: Math.min(age / .070, 1) * Math.exp(-Math.max(0, age - .13) * 5.8) };
}

const strikeAreas = [
  [[-6.4, 12.6, 2.9, 1.5], [.0, 13.4, 2.6, 1.9], [7.1, 12.5, 3.7, 1.6]],
  [[-14.3, 13.1, 4.1, 1.25], [.2, 24.9, 2.3, 4.2], [17.85, 13.4, 4.8, 1.55]],
  [[-11.9, 51.8, 4.9, 5], [-.7, 54.3, 4.9, 4.5], [13.1, 49.7, 5.6, 4.4]]
];

export function lightningLocation(index, seed, windowZ) {
  const pair = randomFrom((seed + Math.floor(index / 3) * 60493) | 1);
  const bands = [0, 1, 2];
  for (let i = bands.length - 1; i > 0; i--) {
    const j = Math.floor(pair() * (i + 1));
    [bands[i], bands[j]] = [bands[j], bands[i]];
  }
  const band = bands[index % bands.length];
  const random = randomFrom((seed + index * 15587 + 3079) | 1);
  const zone = strikeAreas[band][Math.floor(random() * 3)];
  const x = zone[0] + (random() - .5) * zone[2];
  const z = zone[1] + (random() - .5) * zone[3];
  const distance = Math.hypot(x, z - windowZ);
  return {
    index, windowZ, x, z, ground: -.025, distance,
    height: 20 + band * 4 + random() * 7,
    width: 2.4 + distance * .123,
    indoor: 1 / (1 + (distance / 11) ** 2.25),
    seed: (seed + index * 721 + 919) | 1
  };
}

export function createOutdoorWeather({ sky, makeRain, findStrike }) {
  let weather = 'clear';
  let rain;
  let storm;
  let rainTime = 0;
  let stormTime = 0;
  let boltSeed;
  let location;

  return {
    setLook(look) {
      if (look.weather !== weather) {
        weather = look.weather;
        if (weather === 'rain') rain ??= makeRain(false);
        if (weather === 'storm') {
          storm ??= makeRain(true);
          stormTime = 0;
          boltSeed = Math.floor(Math.random() * 0x7ffffffe) + 1;
          location = null;
        }
        rain?.setVisible(weather === 'rain');
        storm?.setVisible(weather === 'storm');
        sky.setLightning(null);
      }
      sky.setLook(look);
    },
    advance(dt, skySeconds, visible, transmission) {
      if (visible) sky.animate(skySeconds, transmission);
      if (weather === 'rain') {
        rainTime += dt;
        if (visible) rain.animate(rainTime);
      }
      if (weather !== 'storm') return null;
      stormTime += dt;
      if (visible) storm.animate(stormTime);
      const event = lightningAt(stormTime);
      if (event && location?.index !== event.index) location = findStrike(event.index, boltSeed);
      const strike = event ? { ...location, strength: event.strength } : null;
      sky.setLightning(strike);
      return strike;
    }
  };
}

function rainLocation(i, random, puddles, frontZ) {
  if (i < 24) {
    const [x, z, rx, rz] = puddles[i % puddles.length];
    const angle = random() * TAU;
    const radius = Math.sqrt(random()) * .63;
    return [x + Math.cos(angle) * rx * radius, z + Math.sin(angle) * rz * radius, -.015];
  }
  if (i < 44) return [(random() - .5) * 8.2, frontZ + .71 + random() * 2.88, .030];
  const type = i % 5;
  if (type === 0) return [(random() - .5) * 11.4, frontZ + .52 + random() * 3.03, .030];
  if (type === 1) return [(random() - .5) * 5.18, 17.15 + random() * 13.2, -.024];
  if (type === 2) {
    const side = random() < .54 ? -1 : 1;
    return [side * (6.15 + random() * 13.1), 7.09 + random() * 2.78, .123];
  }
  return [(random() - .5) * 31.4, 10.64 + random() * 5.36, -.023];
}

function rippleTexture(puddle) {
  const radii = puddle ? [[9.1, 1], [5.4, .51]] : [[9.1, 1]];
  return canvasTexture(21, 21, ctx => {
    for (const [radius, strength] of radii) for (let y = 0; y < 21; y++) for (let x = 0; x < 21; x++) {
      const edge = Math.abs(Math.hypot(x - 10, y - 10) - radius);
      if (edge > 1.06) continue;
      ctx.globalAlpha = strength * (edge < .72 ? 1 : .43);
      ctx.fillStyle = rainColor;
      ctx.fillRect(x, y, 1, 1);
    }
  });
}

export function createStreetRain(parent, {
  puddles, frontZ, heavy = false, locate = (index, random) => rainLocation(index, random, puddles, frontZ)
}) {
  const rain = groupAt(parent);
  const random = randomFrom(heavy ? 87391 : 38271);
  const count = heavy ? 662 : 374;
  const rippleLimit = heavy ? 142 : 91;
  const vertices = new THREE.BufferAttribute(new Float32Array(count * 12), 3).setUsage(THREE.DynamicDrawUsage);
  const geometry = new THREE.BufferGeometry();
  geometry.setAttribute('position', vertices);
  const indices = new Uint16Array(count * 6);
  for (let i = 0; i < count; i++) {
    const at = i * 4;
    indices.set([at, at + 1, at + 2, at + 2, at + 1, at + 3], i * 6);
  }
  geometry.setIndex(new THREE.BufferAttribute(indices, 1));
  const streaks = addMesh(rain, geometry, new THREE.MeshBasicMaterial({
    color: rainColor, transparent: true, opacity: heavy ? .48 : .36, side: THREE.DoubleSide, depthWrite: false, forceSinglePass: true
  }), 0, 0, 0, false);
  streaks.frustumCulled = false;
  streaks.renderOrder = 11;
  const ripplePlane = new THREE.PlaneGeometry(2, 2);
  const ring = rippleTexture(false);
  const puddleRings = rippleTexture(true);
  const particles = Array.from({ length: count }, (_, i) => {
    const [x, z, floor] = locate(i, random);
    const speed = (5.9 + random() * 2.6) * (heavy ? 1.73 : 1);
    const fall = (7.3 + random() * 5.3) / speed;
    const splashTime = (heavy ? .34 : .42) + random() * .24;
    const length = speed * (.043 + random() * .023);
    const period = fall + (i < rippleLimit ? splashTime : length / speed + .014);
    const width = .021 + random() * .012;
    const wind = (heavy ? 2.75 : .84) + random() * (heavy ? 1.23 : .25);
    const phase = period * random();
    const radius = (i < 24 ? .26 : .175) + random() * .124;
    let ripple = null;
    if (i < rippleLimit) {
      const material = new THREE.MeshBasicMaterial({
        color: rainColor, map: i < 24 ? puddleRings : ring, opacity: 0, transparent: true, depthWrite: false
      });
      ripple = addMesh(rain, ripplePlane, material, x, floor + .004, z, false);
      ripple.rotation.x = -Math.PI / 2;
      ripple.renderOrder = 10;
    }
    return { x, z, floor, speed, fall, period, phase, length, width, wind, splashTime, radius, ripple };
  });
  function animate(seconds) {
    for (let i = 0; i < particles.length; i++) {
      const { x, z, floor, speed, fall, period, phase, length, width, wind, splashTime, radius, ripple } = particles[i];
      const age = (seconds + phase) % period;
      const remaining = Math.max(0, fall - age);
      const head = x - wind * remaining;
      const y = floor + speed * remaining;
      const visibleLength = Math.max(0, length * Math.min(1, age / .094) - speed * Math.max(0, age - fall));
      const tail = head - wind * visibleLength / speed;
      const halfWidth = width * .5 * visibleLength / length;
      const start = i * 4;
      vertices.setXYZ(start, head - halfWidth, y, z);
      vertices.setXYZ(start + 1, head + halfWidth, y, z);
      vertices.setXYZ(start + 2, tail - halfWidth * .64, y + visibleLength, z);
      vertices.setXYZ(start + 3, tail + halfWidth * .64, y + visibleLength, z);
      if (ripple) {
        const wave = (age - fall) / splashTime;
        ripple.visible = wave >= 0 && wave < 1;
        if (ripple.visible) {
          ripple.scale.setScalar(.034 + radius * Math.sqrt(wave));
          ripple.material.opacity = (heavy ? .60 : .52) * (1 - wave) ** 1.22;
        }
      }
    }
    vertices.needsUpdate = true;
  }
  rain.visible = false;
  return {
    setVisible(visible) { rain.visible = visible; },
    animate
  };
}
