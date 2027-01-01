import * as THREE from './vendor/three.module.min.js';
import { box, canvasTexture, cylinder, groupAt, plane, randomFrom, rod } from './cafe-map.js';
import { face, surface, tintGlass } from './street-materials.js';
import { radialGlow } from './pixel-glow.js';

const day = 1440;
const weatherLead = { clear: 0, cloud: 7, rain: 13, storm: 19 };
const latestOpening = 30;
const occupiedOfficeFloors = [0, 2, 5];
const softWhite = '#fffaf2';
const softWhiteScatter = [1, .98, .95];

function circuitRandom(id, nightDate) {
  let seed = 218431 * nightDate | 0;
  for (const letter of id) seed = Math.imul(seed ^ letter.charCodeAt(0), 16777619);
  return randomFrom(seed | 1);
}

export function buildingLightLevel(id, look, kind = 'building') {
  const { nightDate, nightMinute, sunrise, sunset } = look.clock;
  const random = circuitRandom(id, nightDate);
  if (kind === 'skyline') {
    const opening = sunset - 24 + random() * 94 - weatherLead[look.weather];
    const closing = day + 150 + random() * (sunrise + 8 - 150);
    return Number(nightMinute >= opening && nightMinute < closing);
  }
  const lead = kind === 'building' ? 12 : 23;
  const range = kind === 'building' ? lead + latestOpening : 26;
  const opening = sunset - lead + random() * range - weatherLead[look.weather];
  const end = Math.min(381, sunrise - 13);
  const lateClosing = kind === 'entry' || kind === 'lobby' || kind === 'office';
  const earliest = Math.min(end - 24, lateClosing ? 314 : kind === 'parking' ? 242 : 177);
  const closing = day + earliest + random() * (end - earliest);
  return Number(nightMinute >= opening && nightMinute < closing);
}

function illuminatedPane(colors) {
  return canvasTexture(32, 32, ctx => {
    const [ceiling, wall, floor, trim] = colors;
    const light = ctx.createLinearGradient(0, 0, 0, 32);
    light.addColorStop(0, ceiling);
    light.addColorStop(.30, wall);
    light.addColorStop(.74, wall);
    light.addColorStop(1, floor);
    ctx.fillStyle = light;
    ctx.fillRect(0, 0, 32, 32);
    ctx.fillStyle = trim;
    ctx.globalAlpha = .24;
    ctx.fillRect(0, 0, 32, 2);
    ctx.fillRect(0, 29, 32, 3);
    for (const edge of [0, 30]) ctx.fillRect(edge, 2, 2, 27);
    ctx.globalAlpha = .15;
    ctx.fillRect(3, 23, 7, 6);
    ctx.fillRect(22, 25, 7, 4);
  });
}

export function createStreetLamps() {
  const amber = radialGlow(96, [255, 232, 190], [238, 179, 118], 1.24);
  const roadGlow = radialGlow(96, [247, 217, 159], [221, 171, 108], 1.16);
  const whiteHalo = radialGlow(96, [255, 255, 255], [218, 218, 218], 1.24);
  const whiteSpill = radialGlow(96, [247, 247, 247], [202, 202, 202], 1.16);
  const windowLooks = {
    warm: { map: illuminatedPane(['#ead0a8', '#d7ab76', '#ac8053', '#6e513c']), tint: [1, .79, .57], opacity: .80 },
    cool: { map: illuminatedPane(['#d5e4e3', '#b3c5bc', '#889e99', '#4d6464']), tint: [.72, .85, 1], opacity: .77 },
    white: { map: illuminatedPane(['#f7f7f7', '#e1e1e1', '#bababa', '#838383']), tint: softWhiteScatter, opacity: .88 }
  };
  const lobbyWash = canvasTexture(2, 32, ctx => {
    const light = ctx.createLinearGradient(0, 0, 0, 32);
    light.addColorStop(0, '#ffedcf');
    light.addColorStop(.37, '#ffdfad');
    light.addColorStop(1, '#d6b791');
    ctx.fillStyle = light;
    ctx.fillRect(0, 0, 2, 32);
  });
  const materials = new Set();
  const circuits = new Map();
  const volumes = [];
  const roomAmbient = new THREE.Color();

  function emitter(color, map = null, bloom = 0) {
    const material = tintGlass(color, 0);
    material.map = map;
    material.toneMapped = false;
    if (bloom) material.userData.streetEmission = bloom;
    materials.add(material);
    return material;
  }

  function volume(parent, emitter, x, y, z, radius, color, strength, opening = null) {
    volumes.push({ parent, emitter, center: new THREE.Vector3(x, y, z), radius, color, strength, opening });
  }

  function circuit(id, kind = 'building', { floor = null, white = false } = {}) {
    if (circuits.has(id)) return circuits.get(id).fixtures;
    const bulb = emitter(white ? softWhite : kind === 'office' ? '#fff4dc' : '#ffe6b9', null, .72);
    const halo = emitter(white ? softWhite : '#ffffff', white ? whiteHalo : amber);
    const spill = emitter(white ? softWhite : '#ffffff', white ? whiteSpill : roadGlow);
    const windows = new Map();
    const wallLight = kind === 'lobby' ? emitter('#ffffff', lobbyWash) : null;
    const interiorSurfaces = new Map();
    const powers = [[bulb,.81], [halo,.18], [spill,.25]];
    if (wallLight) powers.push([wallLight,.76]);

    function pool(parent, x, y, z, w, d) {
      surface(parent, spill, x, y, z, w, d).renderOrder = 5;
    }

    const fixtures = {
      isLit() { return bulb.opacity > 0; },
      ceiling(parent, x, y, z, ground, power = 1) {
        cylinder(parent, '#c3bcaa', x, y + .023, z, .135, .049, 12, .125, false);
        const panel = plane(parent, bulb, x, y - .005, z, .19, .19);
        panel.rotation.x = Math.PI / 2;
        panel.renderOrder = 6;
        const reflected = plane(parent, halo, x, y + .011, z, 4.24 * power, 3.72 * power);
        reflected.rotation.x = Math.PI / 2;
        reflected.renderOrder = 5;
        const spread = wallLight ? .63 : 1;
        pool(parent, x, ground, z, 7.15 * power * spread, 6.18 * power * spread);
        if (kind === 'entry' || kind === 'lobby') volume(parent, bulb, x, y - .49, z - .42, .94, white ? softWhiteScatter : [1, .77, .52], .12 * power);
      },
      officeStrip(parent, x, y, z, ground) {
        box(parent, fixtures.interiorSurface('#bfc4b7'), x, y + .020, z, 1.19, .050, .167, false);
        const strip = plane(parent, bulb, x, y - .007, z, 1.11, .104);
        strip.rotation.x = Math.PI / 2;
        strip.renderOrder = 6;
        pool(parent, x, ground, z, 3.92, 3.75);
      },
      sconce(parent, x, y, z, ground) {
        box(parent, '#5b5041', x, y, z + .025, .151, .221, .117, false);
        face(parent, halo, x, y - .30, z - .031, 4.12, 4.18).renderOrder = 5;
        face(parent, bulb, x, y, z - .036, .080, .139).renderOrder = 6;
        pool(parent, x, ground, z - .62, 5.82, 5.08);
      },
      window(parent, x, y, z, w, h, cold = false) {
        const look = windowLooks[white ? 'white' : cold ? 'cool' : 'warm'];
        if (!windows.has(look)) {
          const material = emitter(white ? softWhite : '#ffffff', look.map, .36);
          material.userData.streetGlass = 'lit';
          windows.set(look, material);
        }
        const light = windows.get(look);
        face(parent, light, x, y, z - .006, w, h).renderOrder = 6;
        if (w * h >= .52) {
          const radius = THREE.MathUtils.clamp(Math.sqrt(w * h) * .85, .66, 1.80);
          volume(parent, light, x, y, z - radius * .45, radius, look.tint, .34, { width: w, height: h });
        }
      },
      interiorSurface(shade) {
        if (!interiorSurfaces.has(shade)) {
          const material = new THREE.MeshBasicMaterial({ color: shade, toneMapped: false });
          materials.add(material);
          interiorSurfaces.set(shade, { material, color: material.color.clone() });
        }
        return interiorSurfaces.get(shade).material;
      },
      lobbyWall(parent, x, y, z, w, h, yaw) {
        face(parent, wallLight, x, y, z, w, h, yaw).renderOrder = 4;
      },
      sign(parent, letters, x, y, z, w, h) {
        for (const offset of [-.23, .23]) face(parent, halo, x + w * offset, y, z - .003, w * .85, h * 2.9).renderOrder = 5;
        const litLetters = emitter('#ffe9bf', letters, 1);
        powers.push([litLetters,.97]);
        face(parent, litLetters, x, y, z - .008, w, h).renderOrder = 6;
        volume(parent, litLetters, x, y - .16, z - .85, Math.min(1.95, w * .46), [1, .80, .60], .075);
      },
      pole(parent, x, z, yaw = 0) {
        const pole = groupAt(parent, x, .095, z, yaw);
        rod(pole, '#666c58', [0,0,0], [0,3.24,0], .055, 7, false);
        box(pole, '#8a8a73', 0, .16, 0, .118, .22, .113, false);
        rod(pole, '#727368', [0,3.22,0], [.14,3.53,-.48], .037, 6, false);
        rod(pole, '#727368', [.14,3.53,-.48], [.23,3.55,-.71], .036, 5, false);
        box(pole, '#494e49', .245, 3.53, -.72, .236, .094, .195, false);
        face(pole, bulb, .235, 3.491, -.821, .170, .053).renderOrder = 6;
        face(pole, halo, .235, 3.36, -.824, 2.52, 2.36).renderOrder = 5;
        pool(pole, .17, .033, -.99, 7.42, 6.62);
        volume(pole, bulb, .235, 2.56, -.91, 1.42, [1, .75, .47], .14);
      }
    };
    circuits.set(id, { kind, floor, fixtures, windows, interiorSurfaces, powers });
    return fixtures;
  }

  return {
    materials,
    circuit,
    locateVolumes() {
      return volumes.map(({ parent, opening, ...light }) => {
        const center = parent.localToWorld(light.center);
        if (!opening) return { ...light, center };
        const matrix = parent.matrixWorld;
        const outward = new THREE.Vector3(0, 0, -1).transformDirection(matrix);
        const scale = new THREE.Vector3().setFromMatrixScale(matrix);
        return { ...light, center, outward, halfWidth: opening.width * scale.x / 2, halfHeight: opening.height * scale.y / 2 };
      });
    },
    setLook(look) {
      const { nightDate, sunrise, sunset } = look.clock;
      const cloudyDay = look.weather === 'cloud' && look.minutes >= sunrise && look.minutes < sunset + latestOpening;
      const wet = look.weather === 'rain' || look.weather === 'storm';
      const [red, green, blue] = look.exterior;
      const outdoorBrightness = .2126 * red + .7152 * green + .0722 * blue;
      const dimWindows = Number(cloudyDay || wet && outdoorBrightness < .83);
      const dimStreets = Number(wet && outdoorBrightness < .74);
      const night = Number(look.streetLights >= .5);
      const officeOffset = Math.floor(circuitRandom('right-office-occupancy', nightDate)() * 7);
      roomAmbient.setRGB(red ** 2.15 * .39, green ** 2.15 * .39, blue ** 2.15 * .39);
      let lit = false;
      for (const [id, { kind, floor, powers, windows, interiorSurfaces }] of circuits) {
        const scheduled = kind === 'street' || kind === 'sign' ? night : buildingLightLevel(id, look, kind);
        const occupied = floor !== null ? occupiedOfficeFloors.includes((floor + officeOffset) % 7)
          : kind !== 'building' || !windows.size || circuitRandom(id + '-occupancy', nightDate)() < .64;
        const weatherLight = dimWindows && (kind !== 'building' || circuitRandom(id + '-weather', nightDate)() < .66);
        const windowLevel = occupied && (scheduled || weatherLight);
        const room = kind === 'lobby' || kind === 'office';
        const fixtureLevel = room ? windowLevel : scheduled || dimStreets;
        lit ||= Boolean(windowLevel || fixtureLevel);
        for (const [material, power] of powers) material.opacity = power * fixtureLevel;
        for (const [look, glass] of windows) glass.opacity = look.opacity * windowLevel;
        for (const { material, color } of interiorSurfaces.values()) {
          material.color.copy(color);
          if (!windowLevel) material.color.multiply(roomAmbient);
        }
      }
      return lit;
    }
  };
}
