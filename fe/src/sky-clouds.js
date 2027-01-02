import * as THREE from './vendor/three.module.min.js';
import { addMesh, canvasTexture, groupAt, randomFrom } from './cafe-map.js';
import { defaultCloudAmount, normalizeCloudAmount } from './atmosphere.js';

const { clamp, euclideanModulo, smoothstep } = THREE.MathUtils;
const weatherClouds = {
  clear: { width: 1, height: 1, wind: 1, colors: ['#b0c2d5', '#c0cedd', '#cddae6', '#dbe5ed', '#e8eef3', '#f2f5f2', '#faf9f0', '#fffdf4'] },
  cloud: { width: 1.35, height: .97, wind: 1.24, colors: ['#3b485b', '#4e5b6e', '#5e6c7e', '#6e7d8d', '#82909e', '#96a0aa', '#a7b1b8', '#b8c0c5'] },
  rain: { width: 1.45, height: .93, wind: 1.48, colors: ['#303943', '#394653', '#495666', '#556272', '#687686', '#748391', '#85919c', '#909ba5'] },
  storm: { width: 1.55, height: 1.05, wind: 1.96, colors: ['#33343a', '#3e3f46', '#494b53', '#55575d', '#616368', '#707277', '#7e8186', '#8b8d90'] }
};
const basePuffs = [
  [0, -.12, 0, .86, .33, .64], [-.71, .02, -.14, .44, .39, .40], [.66, .14, .18, .45, .42, .46],
  [-.35, .30, -.22, .52, .54, .49], [.18, .43, .07, .51, .63, .50],
  [.45, .18, -.35, .40, .44, .39], [-.29, .09, .47, .49, .41, .40], [.25, -.13, -.49, .43, .36, .36],
  [-.34, -.27, .18, .46, .29, .39], [.34, -.21, .27, .45, .32, .40]
];
const decks = [
  { across: 5, deep: 5, span: 171, altitude: 25, altitudeVariation: 10, size: 5.3, variation: 4.7, wind: .81, falloff: [119, 148] },
  { across: 5, deep: 4, span: 226, altitude: 40, altitudeVariation: 12, size: 7.8, variation: 5.1, wind: .53, falloff: [131, 162] },
  { across: 7, deep: 6, span: 264, altitude: 18, altitudeVariation: 12, size: 3.7, variation: 3.8, wind: .43, falloff: [144, 173], horizon: true },
  { across: 7, deep: 2, span: 252, altitude: 13.5, altitudeVariation: 6, size: 3.5, variation: 2.7, wind: .41, falloff: [144, 173], horizon: true },
  { across: 5, deep: 2, span: 218, altitude: 40, altitudeVariation: 17, size: 4.6, variation: 3.4, wind: .49, falloff: [134, 161], horizon: true }
];
const extraClearDecks = [
  { across: 6, deep: 3, span: 216, altitude: 30, altitudeVariation: 10, size: 5.0, variation: 3.6, wind: .67, falloff: [122, 150] },
  { across: 7, deep: 2, span: 260, altitude: 19, altitudeVariation: 9, size: 3.7, variation: 2.9, wind: .39, falloff: [144, 173], horizon: true }
];

function formCloud(puffs, columns = 28, rows = 16) {
  const geometry = new THREE.SphereGeometry(1, columns, rows);
  const { position, uv } = geometry.attributes;
  // Find the outer surface of the softly joined billows along each direction.
  for (let i = 0; i < position.count; i++) {
    const vx = position.getX(i), vy = position.getY(i), vz = position.getZ(i);
    let near = 0, far = 1.75;
    for (let j = 0; j < 11; j++) {
      const radius = (near + far) * .5;
      let volume = 0;
      for (const [x, y, z, rx, ry, rz] of puffs) {
        const q = ((vx * radius - x) / rx) ** 2 + ((vy * radius - y) / ry) ** 2 + ((vz * radius - z) / rz) ** 2;
        volume += Math.max(0, 1 - q * .5) ** 3;
      }
      if (volume > .145) near = radius;
      else far = radius;
    }
    const ripples = .025 * Math.sin(vx * 9 + vz * 7 + vy * 4) + .017 * Math.sin(vz * 11 - vy * 8);
    const radius = near + ripples;
    position.setXYZ(i, vx * radius, vy * radius, vz * radius);
  }
  geometry.computeVertexNormals();
  const { normal } = geometry.attributes;
  // The longitude seam represents the same points on the volume.
  for (let row = 0; row <= rows; row++) {
    const first = row * (columns + 1), last = first + columns;
    const x = normal.getX(first) + normal.getX(last);
    const y = normal.getY(first) + normal.getY(last);
    const z = normal.getZ(first) + normal.getZ(last);
    const length = Math.hypot(x, y, z) || 1;
    normal.setXYZ(first, x / length, y / length, z / length);
    normal.setXYZ(last, x / length, y / length, z / length);
  }
  uv.setUsage(THREE.DynamicDrawUsage);
  geometry.computeBoundingSphere();
  return geometry;
}

function cloudPlacement(cloud, seconds, profile, out) {
  const { deck, size } = cloud;
  const x = euclideanModulo(cloud.x + seconds * deck.wind * profile.wind, deck.span) - deck.span * .5;
  out.x = x;
  out.y = cloud.y;
  out.z = cloud.z;
  out.sx = size * profile.width;
  out.sy = size * cloud.rise * profile.height;
  out.sz = size * cloud.depth * profile.width;
  const distance = Math.hypot(x, cloud.z);
  const fade = (1 - smoothstep(Math.abs(x), deck.span * .42, deck.span * .50))
    * (1 - smoothstep(distance, ...deck.falloff));
  out.fade = deck.horizon ? fade * .87 * smoothstep(distance, 58, 82) : fade;
  return out;
}

function lightThroughPuffs(puffs, localX, localY, localZ, rayX, rayY, rayZ) {
  let coverage = 0;
  for (const [cx, cy, cz, rx, ry, rz] of puffs) {
    const x = (localX + cx) / rx, y = (localY + cy) / ry, z = (localZ + cz) / rz;
    const dx = rayX / rx, dy = rayY / ry, dz = rayZ / rz;
    const t = (x * dx + y * dy + z * dz) / (dx * dx + dy * dy + dz * dz);
    if (t <= 0) continue;
    const distance = (x - t * dx) ** 2 + (y - t * dy) ** 2 + (z - t * dz) ** 2;
    coverage = Math.max(coverage, 1 - smoothstep(distance, .47, 1.22));
  }
  return coverage;
}

export function createCloudField(seed) {
  const random = randomFrom((seed ^ 173953) | 1);
  const densityRandom = randomFrom((seed ^ 473991) | 1);
  const forms = Array.from({ length: 6 }, () => {
    const angle = random() * Math.PI * 2;
    const c = Math.cos(angle), s = Math.sin(angle);
    return basePuffs.map(([x, y, z, rx, ry, rz], i) => [
      x * c - z * s + (random() - .5) * .19,
      y + (random() - .5) * (i < 3 ? .10 : .25),
      x * s + z * c + (random() - .5) * .18,
      rx * (.88 + random() * .24), ry * (.83 + random() * .33), rz * (.88 + random() * .24)
    ]);
  });
  function populate(deck, start, end) {
    const layer = Array.from({ length: deck.across * deck.deep }, (_, i) => ({
      deck, form: Math.floor(random() * forms.length), clearOnly: start > 0,
      x: ((i % deck.across) + .12 + .76 * random()) * deck.span / deck.across,
      z: ((Math.floor(i / deck.across) + .12 + .76 * random()) / deck.deep - .5) * deck.span,
      y: deck.altitude + (random() - .5) * deck.altitudeVariation,
      size: deck.size + random() * deck.variation, depth: .78 + random() * .34, rise: .83 + random() * .35
    }));
    // Shuffle the activation order within each layer, without moving or reshaping clouds.
    const order = [...layer];
    for (let i = order.length - 1; i > 0; i--) {
      const j = Math.floor(densityRandom() * (i + 1));
      [order[i], order[j]] = [order[j], order[i]];
    }
    for (const [i, cloud] of order.entries()) {
      cloud.minimumAmount = start + Math.ceil((end - start) * (i + 1) / order.length);
    }
    return layer;
  }

  const clouds = [
    ...decks.flatMap(deck => populate(deck, 0, defaultCloudAmount)),
    ...extraClearDecks.flatMap(deck => populate(deck, defaultCloudAmount, 100))
  ];
  let clearAmount = defaultCloudAmount;
  const shows = (cloud, weather) => weather === 'clear' ? cloud.minimumAmount <= clearAmount : !cloud.clearOnly;
  const place = {};
  function lightTransmission(look, seconds, [dx, dy, dz], shade) {
    let transmission = 1;
    for (const cloud of clouds) {
      if (!shows(cloud, look.weather)) continue;
      const { x, y, z, sx, sy, sz, fade } = cloudPlacement(cloud, seconds, weatherClouds.clear, place);
      const distance = x * dx + y * dy + z * dz;
      if (fade < .01 || distance <= 0 || Math.hypot(x - distance * dx, y - distance * dy, z - distance * dz) > 1.6 * sx) continue;
      const coverage = lightThroughPuffs(forms[cloud.form], x / sx, y / sy, z / sz, dx / sx, dy / sy, dz / sz);
      transmission *= 1 - shade * fade * coverage;
      if (transmission < .07) break;
    }
    return Math.max(.07, transmission);
  }
  return {
    forms, clouds, shows,
    get clearAmount() { return clearAmount; },
    setClearAmount(amount) {
      const next = normalizeCloudAmount(amount);
      if (next === clearAmount) return false;
      clearAmount = next;
      return true;
    },
    sunlight(look, seconds) {
      if (look.sunOpacity < .012 || look.cloudLight < .01) return 1;
      return lightTransmission(look, seconds, look.solarVector, .93 * look.cloudLight);
    },
    moonlight(look, seconds) {
      return look.moonBeam >= .004 ? lightTransmission(look, seconds, look.lunarVector, .93) : 1;
    }
  };
}

export function renderCloudField(parent, field, origin) {
  const group = groupAt(parent, ...origin);
  group.name = 'sky-clouds';
  const shapes = field.forms.map(puffs => formCloud(puffs));
  const distantShapes = field.forms.map(puffs => formCloud(puffs, 18, 11));
  const allShapes = [...shapes, ...distantShapes];
  const maps = new Map();
  let weather = 'clear';
  let profile = weatherClouds.clear;
  let opacity = 1;
  const place = {};
  const clouds = field.clouds.map(cloud => {
    const material = new THREE.MeshBasicMaterial({ transparent: true, depthWrite: false, toneMapped: false });
    material.cloudOutline = true;
    const geometry = (cloud.deck.horizon ? distantShapes : shapes)[cloud.form];
    const mesh = addMesh(group, geometry, material, 0, 0, 0, false);
    mesh.renderOrder = -23;
    return { mesh, cloud };
  });
  const tint = new THREE.Color(), sunlight = new THREE.Color();
  return {
    setLook(look) {
      const { cloudLight, sunColor, solarVector: [sx, sy, sz] } = look;
      weather = look.weather;
      profile = weatherClouds[weather];
      if (!maps.has(weather)) maps.set(weather, canvasTexture(profile.colors.length, 1, ctx => {
        for (const [i, color] of profile.colors.entries()) {
          ctx.fillStyle = color;
          ctx.fillRect(i, 0, 1, 1);
        }
      }));
      const clear = weather === 'clear';
      opacity = clear ? cloudLight * .99 : .97;
      tint.set('#fffefa').lerp(sunlight.set(sunColor), clear ? look.warmth * .37 : .12);
      if (!clear) tint.multiplyScalar((.35 + .65 * cloudLight) ** 1.8);
      const map = maps.get(weather);
      for (const { mesh } of clouds) {
        if (!mesh.material.map) mesh.material.needsUpdate = true;
        mesh.material.map = map;
        mesh.material.color.copy(tint);
      }
      for (const { attributes: { normal, uv } } of allShapes) {
        for (let i = 0; i < normal.count; i++) {
          const y = normal.getY(i);
          const side = normal.getX(i) * sx + normal.getZ(i) * sz;
          const shade = .41 + .18 * y + .17 * side + .43 * Math.max(0, side + y * sy) * (clear ? 1 : .59);
          uv.setXY(i, clamp(shade, 0, .999), .5);
        }
        uv.needsUpdate = true;
      }
    },
    animate(seconds) {
      group.visible = opacity > .008 && (weather !== 'clear' || field.clearAmount > 0);
      if (!group.visible) return;
      for (const { mesh, cloud } of clouds) {
        if (!field.shows(cloud, weather)) {
          mesh.visible = false;
          continue;
        }
        const { x, y, z, sx, sy, sz, fade } = cloudPlacement(cloud, seconds, profile, place);
        mesh.material.opacity = fade * opacity;
        mesh.visible = mesh.material.opacity > .008;
        mesh.position.set(x, y, z);
        mesh.scale.set(sx, sy, sz);
      }
    }
  };
}
