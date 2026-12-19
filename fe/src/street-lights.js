import * as THREE from './vendor/three.module.min.js';
import { box, canvasTexture, cylinder, groupAt, plane, randomFrom, rod } from './cafe-map.js';
import { face, surface, tintGlass } from './street-materials.js';
import { radialGlow } from './pixel-glow.js';

const day = 1440;
const weatherLead = { clear: 0, cloud: 7, rain: 13, storm: 19 };
const latestOpening = 30;
export function buildingLightLevel(id, look, kind = 'building') {
  const { nightDate, nightMinute, sunrise, sunset } = look.clock;
  let seed = 218431 * nightDate | 0;
  for (const letter of id) seed = Math.imul(seed ^ letter.charCodeAt(0), 16777619);
  const random = randomFrom(seed | 1);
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
    const [shade, curtain, lit, lintel, bounce] = colors;
    ctx.fillStyle = shade;
    ctx.fillRect(0, 0, 32, 32);
    ctx.fillStyle = lit;
    ctx.fillRect(7, 3, 23, 25);
    ctx.fillStyle = bounce;
    ctx.fillRect(8, 8, 21, 14);
    ctx.fillStyle = lintel;
    ctx.fillRect(10, 4, 16, 2);
    ctx.fillStyle = curtain;
    ctx.fillRect(1, 3, 7, 26);
    ctx.fillRect(28, 10, 2, 19);
    ctx.fillStyle = lit;
    ctx.fillRect(6, 8, 2, 20);
    ctx.fillRect(9, 23, 18, 3);
  });
}

export function createStreetLamps() {
  const amber = radialGlow(96, [255, 232, 190], [238, 179, 118], 1.24);
  const roadGlow = radialGlow(96, [247, 217, 159], [221, 171, 108], 1.16);
  const litWindow = illuminatedPane(['#bd9059','#d2a471','#e7ba7d','#f9d8a8','#f3cf98']);
  const cool = illuminatedPane(['#829d9b','#9db4ab','#c2d1bc','#e1e4c9','#d5dbbf']);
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
  const roomAmbient = new THREE.Color();

  function emitter(color, map = null) {
    const material = tintGlass(color, 0);
    material.map = map;
    material.toneMapped = false;
    materials.add(material);
    return material;
  }

  function circuit(id, kind = 'building') {
    if (circuits.has(id)) return circuits.get(id).fixtures;
    const bulb = emitter(kind === 'office' ? '#fff4dc' : '#ffe6b9');
    const halo = emitter('#ffffff', amber);
    const spill = emitter('#ffffff', roadGlow);
    const glass = emitter('#ffffff', litWindow);
    const coldGlass = emitter('#ffffff', cool);
    const windowGlow = emitter('#ffffff', amber);
    const wallLight = kind === 'lobby' ? emitter('#ffffff', lobbyWash) : null;
    const interiorSurfaces = new Map();
    const powers = [[bulb,.81], [halo,.24], [spill,.25]];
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
      window(parent, x, y, z, w, h, cold = false, glow = true) {
        if (glow) face(parent, windowGlow, x, y - .07 * h, z + .002, w * 2.20, h * 2.42).renderOrder = 5;
        face(parent, cold ? coldGlass : glass, x, y, z - .005, w * .96, h * .95).renderOrder = 6;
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
        const litLetters = emitter('#ffe9bf', letters);
        powers.push([litLetters,.97]);
        face(parent, litLetters, x, y, z - .008, w, h).renderOrder = 6;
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
      }
    };
    circuits.set(id, { kind, fixtures, glass, coldGlass, windowGlow, interiorSurfaces, powers });
    return fixtures;
  }

  return {
    materials,
    circuit,
    setLook(look) {
      const { sunrise, sunset } = look.clock;
      const cloudyDay = look.weather === 'cloud' && look.minutes >= sunrise && look.minutes < sunset + latestOpening;
      const wet = look.weather === 'rain' || look.weather === 'storm';
      const [red, green, blue] = look.exterior;
      const outdoorBrightness = .2126 * red + .7152 * green + .0722 * blue;
      const dimWindows = Number(cloudyDay || wet && outdoorBrightness < .83);
      const dimStreets = Number(wet && outdoorBrightness < .74);
      const night = Number(look.streetLights >= .5);
      roomAmbient.setRGB(red ** 2.15 * .39, green ** 2.15 * .39, blue ** 2.15 * .39);
      for (const [id, { kind, powers, glass, coldGlass, windowGlow, interiorSurfaces }] of circuits) {
        const scheduled = kind === 'street' || kind === 'sign' ? night : buildingLightLevel(id, look, kind);
        const windowLevel = scheduled || dimWindows;
        const room = kind === 'lobby' || kind === 'office';
        const fixtureLevel = room ? windowLevel : kind === 'sign' ? scheduled : scheduled || dimStreets;
        for (const [material, power] of powers) material.opacity = power * fixtureLevel;
        glass.opacity = .88 * windowLevel;
        coldGlass.opacity = .87 * windowLevel;
        windowGlow.opacity = .21 * windowLevel;
        for (const { material, color } of interiorSurfaces.values()) {
          material.color.copy(color);
          if (!windowLevel) material.color.multiply(roomAmbient);
        }
      }
    }
  };
}
