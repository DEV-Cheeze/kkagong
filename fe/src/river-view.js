import * as THREE from './vendor/three.module.min.js';
import { addMesh, batch, box, canvasTexture as createCanvasTexture, groupAt, plane, randomFrom, rod } from './cafe-map.js';
import { polygonOnFloor, surface } from './street-materials.js';
import { radialGlow } from './pixel-glow.js';
import { createOutdoorWeather, createStreetSky } from './street-weather.js';
import { buildingLightLevel } from './street-lights.js';
import { createRiverRain, riverLightningLocation } from './river-weather.js';
import { makeMapoRiverfront } from './mapo-riverfront.js';
import { makeMapoInland } from './mapo-inland.js';
import { makeYeouinaruRiverfront } from './yeouinaru-riverfront.js';
import { makeYeouinaruPark } from './yeouinaru-park.js';
import { makeRiverfrontBuilding } from './riverfront-balcony.js';
import { createRiverShadows } from './river-shadows.js';

const photoWidth = 640;
// Facade atlases are drawn in small tiles and then read by both renderers.
const canvasTexture = (width, height, paint) => createCanvasTexture(width, height, paint, { willReadFrequently: true });
const waterY = -3.35;
const visibleWaterDepth = 1.65;
const bankY = -3.13;
const roadY = -1.05;
const laneWidth = .272;
export const riverFrameMs = 1000 / 25;
const waterFramesPerSecond = 15;
const farShore = [[-162, 4], [-138, -10], [-113, -26], [-87, -40], [-56, -49], [-29, -50.8],
  [-9, -52.2], [12, -54.8], [32, -56.7], [55, -57.8], [77, -50], [100, -35], [127, -18], [163, 5]];
const nearShore = [[-162, -7], [-114, -5], [-68, -2.5], [-42, .8], [-24, 3.2], [-19, .6],
  [-15, -2.0], [-10, -6.3], [-7.0, -7.4], [-3.2, -7.95], [2.9, -8.2], [7.0, -7.6],
  [11.7, -5.9], [18, -4.3], [28, -8], [55, -9.3], [101, -7.7], [163, -2.4]];
const riverfrontRoadBend = x => 8.35 * (1 - THREE.MathUtils.smoothstep(Math.abs(x), 6.8, 22.0));
const yeouinaruRoadSetback = x => 6.25 * THREE.MathUtils.smoothstep(x, -9, -3.8)
  * (1 - THREE.MathUtils.smoothstep(x, 54, 73));
const eastApproach = [[19.8, -1.39, -4.95], [27.4, -1.92, -.55], [40, -2.68, 4.50],
  [56.5, -3.075, 8.90], [82, -3.075, 13.3], [112, -3.075, 18.3], [143, -3.075, 23.5]];

function shoreDepth(line, x) {
  for (let i = 1; i < line.length; i++) {
    const [right, far] = line[i];
    if (x > right) continue;
    const [left, near] = line[i - 1];
    return THREE.MathUtils.lerp(near, far, THREE.MathUtils.clamp((x - left) / (right - left), 0, 1));
  }
  return line.at(-1)[1];
}

const approachLine = eastApproach.map(([x, , z]) => [x, z]);

function overWater(x, z) {
  return z > shoreDepth(farShore, x) + .10 && z < shoreDepth(nearShore, x) - .10;
}

function referenceView(eye, window) {
  const planeDistance = eye.z - window.glassZ;
  const pixel = (window.width - .10) / photoWidth;
  const top = window.y + .90;
  const rayY = row => (top - row * pixel - eye.y) / planeDistance;
  const width = (pixels, depth) => pixels * pixel * depth / planeDistance;
  function point(column, row, depth) {
    return new THREE.Vector3(eye.x + width(column - photoWidth / 2, depth),
      eye.y + depth * rayY(row), eye.z - depth);
  }
  return {
    eye, point, width,
    onLevel(column, row, y) { return point(column, row, (y - eye.y) / rayY(row)); }
  };
}

function flat(color, settings = {}) {
  return new THREE.MeshBasicMaterial({ color, toneMapped: false, ...settings });
}

function dayNightMap(material, night) {
  material.dayNight = { map: { value: night }, blend: { value: 0 } };
  return material;
}

function exteriorMaterials() {
  const colors = new Map();
  const facades = [];
  const lamps = new Set();
  const solids = new Set();
  function tone(day, night) {
    const key = day + '/' + night;
    if (!colors.has(key)) {
      const material = flat(night);
      colors.set(key, { day: new THREE.Color(day), night: new THREE.Color(night), material });
      solids.add(material);
    }
    return colors.get(key).material;
  }
  function light(color, day = '#464c4a') {
    const material = tone(day, color);
    lamps.add(material);
    solids.delete(material);
    return material;
  }
  function facade(day, night) {
    const material = dayNightMap(flat('#fff', { map: day }), night);
    facades.push(material);
    solids.add(material);
    return material;
  }
  return {
    tone, light, facade, solids,
    setLook(daylight, illuminated, nightBlend, veil, transmission) {
      const sun = .76 + .24 * transmission;
      for (const { day, night, material } of colors.values()) {
        material.color.copy(night).lerp(day, daylight);
        if (!lamps.has(material)) material.color.multiplyScalar(sun);
      }
      for (const material of lamps) {
        if (illuminated) material.color.multiplyScalar(1 + .07 * veil);
      }
      for (const material of facades) {
        material.dayNight.blend.value = nightBlend;
        material.color.setRGB(1 - veil * .15, 1 - veil * .11, 1 - veil * .06).multiplyScalar(sun);
      }
    }
  };
}

function paintMapoEndWall(ctx, spec, width, height, lit) {
  ctx.fillStyle = lit ? spec.dark : spec.day;
  ctx.fillRect(0, 0, width, height);
  ctx.fillStyle = lit ? '#708083' : '#a0ada8';
  for (let y = 4; y < height; y += 5) {
    ctx.fillRect(0, y, width, 1);
    ctx.fillRect(2, y - 2, 3, 2);
  }
  if (spec.pattern === 'riverwell') {
    const panels = lit ? ['#334b58', '#47706e', '#71695c'] : ['#24404a', '#4f9196', '#b69d7d'];
    const slices = [.28, .43, .29];
    const panelX = Math.round(width * .66);
    let y = 0;
    for (const [i, fraction] of slices.entries()) {
      ctx.fillStyle = panels[i];
      ctx.fillRect(panelX, y, width - panelX, Math.ceil(height * fraction));
      y += Math.floor(height * fraction);
    }
  }
  if (spec.pattern === 'daelim') {
    ctx.fillStyle = lit ? '#a87963' : '#bd7852';
    ctx.fillRect(7, 9, width - 10, 8);
  }
  ctx.fillStyle = lit ? '#bdc6bb' : '#405359';
  ctx.textBaseline = 'top';
  ctx.font = 'bold 8px sans-serif';
  if (spec.pattern === 'hanshin') {
    for (const [i, letter] of [...'강변한신코아'].entries()) ctx.fillText(letter, 8, 6 + i * 9);
  } else {
    ctx.fillText(spec.sign, 8, spec.pattern === 'daelim' ? 19 : 10, width - 11);
  }
}

function paintFacade(ctx, spec, columns, rows, night, side, lightsOn) {
  const random = randomFrom((spec.seed + Number(side) * 119) | 1);
  const homes = spec.style === 'apartment';
  const storefront = spec.style === 'podium';
  const glass = spec.style === 'glass';
  const width = columns * 6 + 4;
  const height = rows * 5 + 4;
  if (side && ['samsung', 'daelim', 'riverwell', 'hanshin'].includes(spec.pattern)) {
    paintMapoEndWall(ctx, spec, width, height, night);
    return;
  }
  const wall = new THREE.Color(spec.day).lerp(new THREE.Color(glass ? '#486878' : '#776f65'), side ? .43 : .23);
  const joints = '#' + wall.clone().lerp(new THREE.Color('#344957'), .43).getHexString();
  const ledges = '#' + wall.clone().lerp(new THREE.Color('#a9adab'), .29).getHexString();
  ctx.fillStyle = night ? spec.dark : '#' + wall.getHexString();
  ctx.fillRect(0, 0, width, height);
  const dayWindows = spec.glazing ?? (glass ? ['#3f6377', '#426d83', '#608698', '#7999a6']
    : ['#495d68', '#526e7b', '#66808c', '#7e9399']);
  const unlit = night ? ['#223040', '#2e3c4c', '#38495c', '#202c39'] : dayWindows;
  const warm = ['#ebc87e', '#c4ad83', '#e8d9ad', '#968371'];
  const cool = ['#dbe5e6', '#8bb0ca', '#b5cbd6', '#7d9aab', '#ebe1bc'];
  const balconyTrim = spec.balcony?.[Number(night)] ?? (night ? '#596372' : ledges);
  for (let row = 0; row < rows; row++) {
    const level = random();
    const mechanical = glass && row > 1 && (row + 5) % 15 === 0;
    const lobby = storefront && row >= rows - 2;
    const y = 2 + row * 5;
    for (let col = 0; col < columns; col++) {
      const x = 2 + col * 6;
      const lamp = !mechanical && random() < (lobby ? .88 : spec.density * (.62 + level * .85));
      const glowing = lamp && lightsOn;
      const tint = glowing ? spec.warm || homes ? warm : cool : unlit;
      ctx.fillStyle = tint[Math.floor(random() * tint.length)];
      const windowWidth = homes && col % 3 === 2 ? 3 : 4 + Number(lobby || glass && col % 5 !== 4);
      ctx.fillRect(x, y, windowWidth, mechanical ? 1 : 3 + Number(lobby));
      if (!night && !mechanical && !glowing) {
        ctx.fillStyle = spec.glazing?.[0] ?? (glass ? '#345365' : '#3f535e');
        ctx.fillRect(x, y, windowWidth, 1);
      }
      if (homes) {
        ctx.fillStyle = balconyTrim;
        ctx.fillRect(x - 1, y + 3, windowWidth + 2, 1);
        if (col % 3 === 1) ctx.fillRect(x + windowWidth, y + 1, 1, 2);
      } else if ((glass && (col + row) % 3 === 1) || (glowing && level > .71)) {
        ctx.fillStyle = glowing ? '#e6e8d7' : night ? '#435468' : '#91aab0';
        ctx.fillRect(x + 1, y, 1, mechanical ? 1 : 2);
      }
    }
    if (mechanical || row % (homes ? 5 : 7) === 1) {
      ctx.fillStyle = night ? '#495568' : joints;
      ctx.fillRect(1, y - 1, width - 2, 1);
    }
  }
  if (homes || storefront) {
    ctx.fillStyle = night ? '#525965' : ledges;
    for (let col = 2; col < columns; col += 3) ctx.fillRect(col * 6, 0, 2, height);
  }
  if (spec.pattern === 'brighton') {
    ctx.fillStyle = night ? '#80929d' : '#c0c8c7';
    for (let row = 0; row < rows; row += 3) {
      const y = 2 + row * 5;
      for (let col = (row / 3) % 2; col + 1 < columns; col += 3) {
        const x = 1 + col * 6;
        ctx.fillRect(x, y, 2, Math.min(14, height - y));
        ctx.fillRect(x, y, 10, 1);
      }
    }
  }
  if (spec.frame) {
    ctx.fillStyle = spec.frame[Number(night)];
    for (let col = 0; col <= columns; col += 4) ctx.fillRect(col * 6, 0, 2, height);
    ctx.fillRect(width - 2, 0, 2, height);
    ctx.fillRect(0, 0, width, 2);
  }
  if (spec.sign && !side) {
    ctx.fillStyle = night ? '#181f2b' : '#53616c';
    ctx.fillRect(0, 0, width, 11);
    ctx.font = 'bold 8px sans-serif';
    ctx.textBaseline = 'top';
    ctx.fillStyle = night ? '#e9dfdc' : '#c8d0c9';
    ctx.fillText(spec.sign, 4, 1, width - 8);
  }
}

// Pack both window states in each facade tile so an entire district stays batched.
function createFacadeAtlas(palette) {
  const width = 1536;
  const height = 1536;
  const circuits = new Map();
  const pixelColors = new Map();
  let contexts;
  let material;
  let left;
  let top;
  let rowHeight;
  function newPage() {
    const day = canvasTexture(width, height, () => {});
    const night = canvasTexture(width, height, () => {});
    contexts = [day, night].map(texture => texture.image.getContext('2d'));
    material = palette.facade(day, night);
    left = top = rowHeight = 0;
  }
  function paintTile(ctx, spec, columns, side, night, lit, x, tileWidth, tileHeight) {
    if (spec.sign || (side && ['samsung', 'daelim', 'riverwell', 'hanshin'].includes(spec.pattern))) {
      ctx.save();
      ctx.translate(x, top);
      paintFacade(ctx, spec, columns, spec.floors, night, side, lit);
      ctx.restore();
      return;
    }

    // The unsigned facades use opaque, pixel-aligned rectangles. Build the tile
    // in memory so each window does not issue several Canvas 2D draw calls.
    const image = ctx.createImageData(tileWidth, tileHeight);
    const pixels = new Uint32Array(image.data.buffer);
    let color;
    paintFacade({
      set fillStyle(hex) {
        color = pixelColors.get(hex);
        if (color !== undefined) return;
        const rgb = Number.parseInt(hex.slice(1), 16);
        color = new Uint32Array(new Uint8Array([rgb >> 16, rgb >> 8, rgb, 255]).buffer)[0];
        pixelColors.set(hex, color);
      },
      fillRect(x, y, width, height) {
        for (let row = y; row < y + height; row++) {
          const start = row * tileWidth + x;
          pixels.fill(color, start, start + width);
        }
      }
    }, spec, columns, spec.floors, night, side, lit);
    ctx.putImageData(image, x, top);
  }
  newPage();
  function face(parent, spec, side, x, y, z, faceWidth, faceHeight) {
    const columns = side ? Math.max(3, Math.floor(spec.columns * .65)) : spec.columns;
    const tileWidth = columns * 6 + 4;
    const tileHeight = spec.floors * 5 + 4;
    if (left + tileWidth * 2 > width) {
      top += rowHeight;
      rowHeight = 0;
      left = 0;
    }
    if (top + tileHeight > height) newPage();
    const mesh = plane(parent, material, x, y, z, faceWidth, faceHeight);
    const uv = mesh.geometry.attributes.uv;
    const id = String(spec.lightSeed);
    if (!circuits.has(id)) circuits.set(id, circuits.size);
    const circuit = circuits.get(id);
    const tiles = [];
    for (const [index, ctx] of contexts.entries()) {
      paintTile(ctx, spec, columns, side, index === 1, false, left, tileWidth, tileHeight);
      paintTile(ctx, spec, columns, side, index === 1, true, left + tileWidth, tileWidth, tileHeight);
    }
    for (let i = 0; i < uv.count; i++) {
      const unlitU = (left + .5 + uv.getX(i) * (tileWidth - 1)) / width;
      tiles.push(circuit, unlitU, tileWidth / width);
      uv.setXY(i, unlitU,
        1 - (top + .5 + (1 - uv.getY(i)) * (tileHeight - 1)) / height);
    }
    mesh.geometry.setAttribute('windowTile', new THREE.Float32BufferAttribute(tiles, 3));
    left += tileWidth * 2;
    rowHeight = Math.max(rowHeight, tileHeight);
    return mesh;
  }

  function windowLights(city) {
    const batches = [];
    city.traverse(mesh => {
      const attrs = mesh.geometry?.attributes;
      if (!attrs?.windowTile) return;
      attrs.uv.setUsage(THREE.DynamicDrawUsage);
      batches.push(attrs);
    });
    const levels = new Uint8Array(circuits.size);
    const changes = new Uint8Array(circuits.size);
    return look => {
      let count = 0;
      let refresh = false;
      for (const [id, index] of circuits) {
        const level = buildingLightLevel(id, look, 'skyline');
        changes[index] = Number(level !== levels[index]);
        refresh ||= !!changes[index];
        levels[index] = level;
        count += level;
      }
      if (refresh) for (const { uv, windowTile } of batches) {
        let changed = false;
        for (let i = 0; i < uv.count; i++) {
          const index = windowTile.getX(i);
          if (!changes[index]) continue;
          uv.setX(i, windowTile.getY(i) + levels[index] * windowTile.getZ(i));
          changed = true;
        }
        if (changed) uv.needsUpdate = true;
      }
      return count / circuits.size;
    };
  }

  return { face, windowLights };
}

function cityBlock(parent, beacons, palette, facade, peak, w, { floors, columns, dark, day,
  bottom = bankY, warm = false, glass = false, style = glass ? 'glass' : 'office', density = .40,
  sign = '', span, sides = true, equipment = false, yaw = 0, roof = true, markRoof = false, automaticRoofLights = true, pattern }) {
  const h = peak.y - bottom;
  const d = span ?? w * .49;
  const center = bottom + h / 2;
  const group = groupAt(parent, peak.x, 0, peak.z, yaw);
  const seed = Math.floor(peak.x * 619 + peak.y * 37);
  const lightSeed = seed + Math.floor(peak.z * 127);
  const spec = { floors, columns, warm, dark, day, style, density, sign, pattern, seed, lightSeed };
  box(group, palette.tone(day, dark), 0, center, -d / 2, w, h, d, false);
  facade(group, spec, false, 0, center, .008, w - .018, h - .012);
  if (sides) for (const side of [-1, 1]) {
    const wing = { ...spec, density: density * .54, seed: spec.seed + side * 19 };
    facade(group, wing, true, side * (w / 2 + .010), center, -d / 2, d - .015, h - .012).rotation.y = side * Math.PI / 2;
  }
  const cap = palette.tone('#a8ada9', '#344455');
  if (roof) box(group, cap, 0, peak.y - .034, -d / 2, w + .033, .090, d + .046, false);
  if (equipment) {
    box(group, cap, -w * .22, peak.y + .12, -d * .53, w * .38, .26, d * .55, false);
    box(group, palette.tone('#8f9694', '#293c4c'), w * .27, peak.y + .063, -d * .63, w * .18, .132, d * .28, false);
  }
  if (style === 'apartment') {
    const bands = palette.tone('#c7bfb1', '#495364');
    for (const side of [-1, 1]) box(group, bands, side * (w / 2 - .055), center, .023, .092, h, .035, false);
  }
  const roofLights = [];
  if (markRoof || (automaticRoofLights && h >= 7.5)) {
    for (const x of [-w / 2 + .06, w / 2 - .06]) {
      for (const z of [-d + .06, -.06]) {
        const point = group.localToWorld(new THREE.Vector3(x, peak.y + .10, z));
        roofLights.push(point);
        beacons.push(point);
      }
    }
  }
  return { group, top: peak.y, bottom, w, d, spec, roofLights };
}

function building(parent, beacons, view, palette, facade, spec) {
  const peak = view.point(spec.x, spec.top, spec.depth);
  return cityBlock(parent, beacons, palette, facade, peak, view.width(spec.width, spec.depth), spec);
}

function parcTower(parent, beacons, view, palette, facade, spec) {
  const tower = building(parent, beacons, view, palette, facade, spec);
  const { group, top, bottom, w, d } = tower;
  const h = top - bottom;
  const steel = palette.tone('#a9373a', '#772238');
  const red = palette.light('#db2850', '#ad4d49');
  const highlight = palette.light('#ff5d6e', '#b36054');
  const trim = palette.tone('#ced0cf', '#677180');
  const post = w * .083;
  for (const x of [-w * .477, w * .477]) {
    for (const z of [.075, -d + .052]) box(group, steel, x, bottom + h / 2, z, post, h + .30, post, false);
    box(group, red, x, bottom + h / 2, .075 + post / 2, post * .45, h + .24, .038, false);
    for (const level of [.32, .57, .78, .91]) {
      box(group, highlight, x, bottom + h * level, .101 + post / 2, post * .69, .28, .047, false);
    }
  }
  const crown = top + h * .031;
  for (const z of [.046, -d + .10]) box(group, red, 0, crown, z, w * 1.036, .31, .34, false);
  for (const x of [-w * .48, w * .48]) box(group, steel, x, crown, -d / 2, .32, .26, d, false);
  box(group, palette.tone('#959fa3', '#303848'), .16, top + .26, -d / 2, w * .67, .56, d * .57, false);
  for (const level of [.179, .415, .63, .805, .97]) {
    const y = bottom + h * level;
    box(group, trim, 0, y, .040, w * .968, .107, .092, false);
    if (level < .93) for (const sign of [-1, 1]) {
      rod(group, steel, [sign * w * .472, y + h * .073, .075],
        [sign * w * .204, y, .075], post * .19, 5, false);
    }
  }
  for (const beacon of tower.roofLights) beacon.y = crown + .22;
  return { ...tower, redFrame: true };
}

function* makeCity(parent, view, palette, beacons) {
  const city = groupAt(parent);
  const { face: facade, windowLights } = createFacadeAtlas(palette);
  const twinTowers = { column: 222, row: 248, depth: 63.5 };
  const random = randomFrom(715816);
  const colorways = [
    ['#7b929f', '#2c3e52'], ['#a6a9a7', '#3d485a'], ['#8399aa', '#34465b'],
    ['#81979d', '#2c3a48'], ['#9faeb7', '#4a5665'], ['#b0a9a1', '#343740']
  ];
  for (let i = 0; i < 50; i++) {
    const x = -86 + i * 17.2 + random() * 10;
    const top = 283 + random() * 40 - (i % 7 === 0 ? 12 : 0);
    const [day, dark] = colorways[i % colorways.length];
    const distantBlock = {
      x, top, width: 8 + random() * 15, depth: 80 + random() * 28, floors: 6 + Math.floor(random() * 9),
      columns: 4 + i % 4, day, dark, density: .26, sides: false, equipment: i % 4 === 0
    };
    // The Yeouinaru and Sibeom blocks use their mapped outlines below.
    if (x < 210 || x > 583) {
      building(city, beacons, view, palette, facade, distantBlock);
      yield;
    }
  }
  // Pick a few widely separated rooftops so the red lights break up the skyline.
  const secondaryBeaconColumns = new Set([-20, 635]);
  // Lower office slabs and residential blocks in front of the distant skyline.
  for (const [x, top, width, depth, floors, columns, colors, glass] of [
    [-20, 281, 42, 62, 13, 12, 2, true], [24, 290, 64, 49, 11, 15, 4, true],
    [79, 254, 21, 63, 24, 6, 0, false], [166, 263, 16, 60, 28, 7, 0, false],
    [608, 291, 30, 56, 14, 12, 0, false],
    [635, 284, 22, 61, 15, 8, 3, false], [659, 292, 26, 56, 14, 8, 2, true]
  ]) {
    const [day, dark] = colorways[colors];
    const block = building(city, beacons, view, palette, facade, {
      x, top, width, depth, floors, columns, day, dark, glass, density: .43, equipment: true,
      markRoof: secondaryBeaconColumns.has(x),
      style: glass ? 'glass' : colors % 2 ? 'apartment' : 'office', warm: colors === 5, sides: width > 23
    });
    if (glass) box(block.group, palette.light('#96bfd8', '#8fa2b0'), block.w * .27, block.top - .44, .035,
      block.w * .27, .083, .10, false);
    yield;
  }

  const tallIfc = building(city, beacons, view, palette, facade, {
    x: 47, top: 103, width: 36, depth: 61.5, floors: 56, columns: 11,
    dark: '#263347', day: '#93a2ae', glass: true, warm: true, density: .43, span: 3.1, roof: false
  });
  const crystal = new THREE.BoxGeometry(tallIfc.w, 1.34, tallIfc.d);
  const corners = crystal.attributes.position;
  for (let i = 0; i < corners.count; i++) {
    corners.setY(i, corners.getY(i) < 0 ? 0 : corners.getX(i) < 0 ? .49 : 1.34);
  }
  crystal.computeVertexNormals();
  addMesh(tallIfc.group, crystal, palette.tone('#728a99', '#283447'), 0, tallIfc.top, -tallIfc.d / 2, false);
  for (const beacon of tallIfc.roofLights) {
    beacon.y = tallIfc.top + (beacon.x < tallIfc.group.position.x ? .49 : 1.34) + .10;
  }
  for (const offset of [-.28, -.09, .12, .32]) {
    box(tallIfc.group, palette.light('#8fa6b5', '#a6bac0'), tallIfc.w * offset, tallIfc.top - 1.82,
      .034, .033, 3.46, .045, false);
  }
  yield;
  for (const [x, top, depth, floors] of [[-8, 193, 60, 32], [71, 208, 69, 29]]) {
    building(city, beacons, view, palette, facade, {
      x, top, depth, width: 33, floors, columns: 10, glass: true, equipment: true,
      dark: '#344156', day: '#9ab1b9', warm: false, density: .53
    });
    yield;
  }
  for (const side of [-1, 1]) {
    box(tallIfc.group, palette.light('#d5b69e', '#a6a3a1'), side * tallIfc.w * .47,
      (tallIfc.top + bankY) / 2, .043, .077, tallIfc.top - bankY - .31, .106, false);
  }
  const conrad = building(city, beacons, view, palette, facade, {
    x: 39, top: 170, width: 59, depth: 55.8, floors: 38, columns: 20, dark: '#151c2b', day: '#717c89',
    warm: true, density: .31, sign: 'CONRAD', span: 3.7
  });
  box(conrad.group, palette.tone('#666c78', '#1b2736'), 0, conrad.top - .40, -conrad.d * .52,
    conrad.w + .15, .095, conrad.d + .17, false);
  yield;
  const westTower = parcTower(city, beacons, view, palette, facade, {
    x: 112.5, top: 54, width: 47.4, depth: 54.6, floors: 69, columns: 15,
    dark: '#202b3b', day: '#8c9fac', glass: true, density: .62, span: 4.15
  });
  yield;
  const eastTower = parcTower(city, beacons, view, palette, facade, {
    x: 142, top: 109, width: 31, depth: 56.5, floors: 53, columns: 10,
    dark: '#242c39', day: '#869ca8', glass: true, density: .51, span: 3.9
  });
  yield;
  const shops = building(city, beacons, view, palette, facade, {
    x: 157, top: 281, width: 78, depth: 49.5, floors: 7, columns: 21, span: 4.7,
    day: '#cabdab', dark: '#586277', style: 'podium', warm: true, density: .56
  });
  const retailRoof = palette.tone('#c8bcaa', '#455463');
  for (const [x, level, width] of [[-.28, .15, .43], [.11, .32, .45], [.37, .44, .21]]) {
    box(shops.group, retailRoof, shops.w * x, shops.top + level, -shops.d * .55, shops.w * width, .19, shops.d * .87, false);
  }
  for (const offset of [-13, 13]) {
    const twin = building(city, beacons, view, palette, facade, {
      x: twinTowers.column + offset, top: twinTowers.row, width: 24, depth: twinTowers.depth,
      floors: 34, columns: 9, equipment: true,
      dark: '#38414b', day: '#9eacac', density: .51, glass: true
    });
    box(twin.group, palette.tone('#95a6aa', '#4a6474'), 0, twin.top - .16, -.04, twin.w * .87, .22, .36, false);
  }
  const foreground = building(city, beacons, view, palette, facade, {
    x: 129, top: 203, width: 52.5, depth: 47, floors: 34, columns: 17, dark: '#1c242d',
    day: '#82949c', density: .66, glass: true, span: 3.9
  });
  box(foreground.group, palette.tone('#889da3', '#232d39'), -.16, foreground.top + .28, -foreground.d / 2,
    foreground.w * .92, .49, foreground.d * .89, false);
  for (const [x, row, width, depth, color] of [[36, 283, 42, 54, '#9d5674'], [64, 298, 34, 52, '#e1c39c'],
    [635, 306, 18, 57, '#905982']]) {
    const point = view.point(x, row, depth);
    box(city, palette.light(color), point.x, point.y, point.z, view.width(width, depth), .102, .16, false);
  }
  batch(city);
  yield;
  const yeouinaruOrigin = view.point(twinTowers.column, twinTowers.row, twinTowers.depth);
  makeYeouinaruRiverfront(parent, palette, facade, beacons, bankY, yeouinaruOrigin);
  yield;
  for (const sign of [-1, 1]) {
    for (let section = 0; section < 3; section++) {
      const district = groupAt(parent);
      const start = section * 40 + (sign < 0 ? 47 : 38);
      for (let i = 0; i < 9; i++) {
        const jitter = random() * 3.8;
        const x = sign * (start + i * 4.70 + jitter);
        const row = (i + section) % 3;
        const z = shoreDepth(farShore, x) - 3 - row * 3.3 - random() * 2.7;
        const homes = i % 4 !== 0;
        const width = homes ? 3.6 + random() * 3.5 : 4.3 + random() * 5.6;
        const floors = homes ? 13 + Math.floor(random() * 15) : 5 + Math.floor(random() * 13);
        const height = floors * (.210 + .030 * random()) + (section === 0 && i % 4 === 1 ? 1.38 : 0);
        const yaw = sign * (.1 + .17 * random());
        const [day, dark] = colorways[(i + section + (sign > 0 ? 4 : 0)) % colorways.length];
        if (sign > 0 && section === 0 && x < 52) continue;
        cityBlock(district, beacons, palette, facade, new THREE.Vector3(x, bankY + height, z), width, {
          floors, columns: 5 + i % 5, day, dark, style: homes ? 'apartment' : 'podium',
          density: .38, equipment: true, markRoof: i === 1 && section !== 1, yaw
        });
        const foreground = row === 0 || i % 4 === 0;
        const floor = foreground ? 4 + i % 5 : 9 + (i * 3 % 9);
        const offset = foreground ? [2.05, 1.95] : [-2.55, -8.15];
        cityBlock(district, beacons, palette, facade, new THREE.Vector3(x + sign * offset[0], bankY + floor * .29, z + offset[1]),
          3.8 + random() * 4.7, { floors: floor, columns: 5 + i % 4, day: '#a49c8d',
            dark: '#3c464f', style: foreground ? 'podium' : 'apartment', equipment: i % 2 === 0, density: .37, sides: false });
        yield;
      }
      batch(district);
      yield;
    }
    for (let section = 0; section < 3; section++) {
      const nearDistrict = groupAt(parent);
      const start = 28 + section * 38 + (sign < 0 ? 9 : 0);
      for (let i = 0; i < 6; i++) {
        const x = sign * (start + i * 6.45 + random() * 1.7);
        const shore = shoreDepth(nearShore, x);
        const wood = i % 3 === 1;
        const [day, dark] = colorways[(section + i + 1) % colorways.length];
        const frontage = shore + (section === 0 && i < 4 ? 3.75 : 4.70) + random() * 1.2;
        const frontageFloors = 3 + i % 6;
        const yaw = Math.PI + sign * (.14 - random() * .25);
        const width = 4.15 + random() * 3.12;
        const span = 1.96 + random() * 1.31;
        const floors = 12 + Math.floor(random() * 18);
        const neighborhood = shore + 9.4 + random() * 7.7 + (sign > 0 && i > 2 ? 3 : 0);
        const back = sign > 0 ? Math.max(neighborhood, shoreDepth(approachLine, x) + 3.45) : neighborhood;
        if (sign > 0 && x < 58) continue;
        cityBlock(nearDistrict, beacons, palette, facade, new THREE.Vector3(x, bankY + frontageFloors * .26, frontage), width, {
          floors: frontageFloors, columns: 8 + i % 3, day: wood ? '#b8a88e' : day, dark,
          style: 'podium', equipment: true, density: .45, span, yaw
        });
        if (sign < 0 || x >= 92) {
          cityBlock(nearDistrict, beacons, palette, facade, new THREE.Vector3(x + sign * 1.7, bankY + floors * .256, back), width * .88, {
            floors, columns: 5 + i % 5, day: wood ? '#b7ad9f' : day, dark, style: 'apartment',
            density: .42, equipment: true, yaw
          });
        }
        yield;
      }
      batch(nearDistrict);
      yield;
    }
    if (sign > 0) continue;
    const blocks = groupAt(parent);
    for (let i = 0; i < 11; i++) {
      const row = i % 3;
      const x = sign * (11.8 + Math.floor(i / 3) * 6.50 + random() * 3.2);
      const z = 9.6 + row * 6.3 + random() * 3.1;
      const floors = 6 + Math.floor(random() * (row ? 17 : 10));
      const [day, dark] = colorways[(i + 4) % colorways.length];
      const width = 3.7 + random() * 3.2;
      cityBlock(blocks, beacons, palette, facade, new THREE.Vector3(x, bankY + floors * .30, z), width, {
        floors, columns: 6 + i % 4, day, dark, style: row ? 'apartment' : 'podium',
        equipment: true, density: .38, yaw: Math.PI - sign * .15
      });
      yield;
    }
    batch(blocks);
  }
  const mapo = groupAt(parent);
  mapo.name = 'mapo-riverfront';
  const mapoBlock = (district, x, z, width, spec) => cityBlock(district, beacons, palette, facade,
    new THREE.Vector3(x, (spec.bottom ?? bankY) + spec.floors * spec.floorHeight, z), width, spec);
  makeMapoRiverfront(mapo, palette, bankY, (x, z, width, spec) => mapoBlock(mapo, x, z, width, spec));
  yield;
  makeMapoInland(parent, palette, bankY, mapoBlock);
  return { landmarks: [tallIfc, conrad, westTower, eastTower, foreground], setWindowLights: windowLights(parent) };
}

function shoreStrip(parent, line, inland, material, waterward, landward) {
  const positions = [];
  const uv = [];
  const indices = [];
  let length = 0;
  for (const [i, [x, z]] of line.entries()) {
    const previous = line[i - 1];
    if (previous) length += Math.hypot(x - previous[0], z - previous[1]);
    for (const [u, [offset, y, bend]] of [waterward, landward].entries()) {
      positions.push(x, y, z + (offset + (bend?.(x) ?? 0)) * inland);
      uv.push(u, length / 4.5);
    }
    if (!i) continue;
    const a = (i - 1) * 2;
    const b = a + 1;
    const c = a + 2;
    const d = a + 3;
    if (inland > 0) indices.push(a, b, c, b, d, c);
    else indices.push(a, c, b, b, c, d);
  }
  const geometry = new THREE.BufferGeometry();
  geometry.setAttribute('position', new THREE.Float32BufferAttribute(positions, 3));
  geometry.setAttribute('uv', new THREE.Float32BufferAttribute(uv, 2));
  geometry.setIndex(indices);
  geometry.computeVertexNormals();
  addMesh(parent, geometry, material, 0, 0, 0, false);
}

function riversideRoad(palette) {
  const road = night => {
    const texture = canvasTexture(44, 48, ctx => {
      ctx.fillStyle = night ? '#434b51' : '#757773';
      ctx.fillRect(0, 0, 44, 48);
      ctx.fillStyle = night ? '#6c7472' : '#b2b2a8';
      ctx.fillRect(1, 0, 1, 48);
      ctx.fillRect(42, 0, 1, 48);
      ctx.fillRect(11, 4, 1, 23);
      ctx.fillRect(32, 4, 1, 23);
      ctx.fillStyle = night ? '#8b8166' : '#c4ae76';
      ctx.fillRect(21, 0, 1, 48);
      ctx.fillRect(23, 0, 1, 48);
    });
    texture.wrapT = THREE.RepeatWrapping;
    return texture;
  };
  return palette.facade(road(false), road(true));
}

function* waterside(parent, palette) {
  const shore = groupAt(parent);
  shore.name = 'riverbanks';
  const landColor = palette.tone('#879079', '#46504b');
  const stone = palette.tone('#a6a38e', '#56665f');
  const concrete = palette.tone('#b5ac98', '#68736e');
  const path = palette.tone('#a6a593', '#636f68');
  const soil = palette.tone('#788967', '#43564b');
  const curb = palette.tone('#aaa99c', '#626c67');
  const road = riversideRoad(palette);
  const greenTones = [['#566c4b', '#2b3e36'], ['#70815a', '#30433e'],
    ['#687957', '#233732'], ['#78865f', '#3b4e42']];
  const greens = greenTones.map(colors => palette.tone(...colors));
  const pole = palette.tone('#8a8980', '#566368');
  const warm = palette.light('#fbeac2', '#918b76');
  const cold = palette.light('#b9d7e4', '#838d89');
  const shrubs = new THREE.IcosahedronGeometry(1, 0);
  const random = randomFrom(509716);
  const reflections = [];
  const lights = [];
  for (const [line, side] of [[farShore, 1], [nearShore, -1]]) {
    const landscape = groupAt(shore);
    const apron = side === 1 ? -139 : 67;
    const inland = -side;
    const groundEdge = line.map(([x, z]) => [x, z + .62 * inland]);
    polygonOnFloor(landscape, landColor, [...groundEdge, [line.at(-1)[0], apron], [line[0][0], apron]], bankY);
    // Continuous cross-sections keep the retaining slope, walk and road joined at bends.
    shoreStrip(landscape, line, inland, stone, [-.18, waterY - .047], [.32, bankY + .008]);
    shoreStrip(landscape, line, inland, concrete, [.32, bankY + .008], [.62, bankY + .036]);
    shoreStrip(landscape, line, inland, path, [.62, bankY + .036], [1.64, bankY + .045]);
    const bend = side < 0 ? riverfrontRoadBend : yeouinaruRoadSetback;
    const roadLine = side < 0 ? line : [...line,
      ...[-7.7, -6.4, -5.1, -3.8, 54, 59, 64, 69, 73].map(x => [x, shoreDepth(line, x)])]
      .sort(([a], [b]) => a - b);
    const roadEdge = [3.77, bankY + .018, bend];
    const roadEnd = [5.90, bankY + .018, bend];
    shoreStrip(landscape, roadLine, inland, soil, [1.64, bankY + .045], roadEdge);
    shoreStrip(landscape, roadLine, inland, road, roadEdge, roadEnd);
    shoreStrip(landscape, roadLine, inland, curb, roadEnd, [6.13, bankY + .028, bend]);
    for (let i = 1; i < line.length; i++) {
      const [x1, z1] = line[i - 1];
      const [x2, z2] = line[i];
      const length = Math.hypot(x2 - x1, z2 - z1);
      const segment = groupAt(landscape, (x1 + x2) / 2, 0, (z1 + z2) / 2, Math.atan2(x2 - x1, z2 - z1));
      if (side < 0 && Math.abs(segment.position.x) < 19) continue;
      for (let along = -length / 2 + .65; along < length / 2; along += 1.34 + random() * 1.20) {
        const width = .28 + random() * .71;
        const alongX = segment.position.x + along * (x2 - x1) / length;
        const parkEdge = side > 0 && alongX > -4 && alongX < 54;
        const height = (.43 + random() * .93) * (parkEdge ? .51 : 1);
        const x = side * (1.91 + random() * 2.03);
        const tree = addMesh(segment, shrubs, greens[Math.floor(random() * greens.length)], x,
          bankY + height * .73, along, false);
        tree.scale.set(width, height, width * (.65 + random() * .34));
        tree.rotation.y = random() * Math.PI;
        if (height > .90) box(segment, greens[0], x, bankY + .33, along, .092, .64, .097, false);
      }
      for (let along = -length / 2 + 2.1; along < length / 2 - .46; along += 4.25 + random() * 3.4) {
        const tone = random() < .28 ? 'cool' : 'warm';
        const y = bankY + .60;
        box(segment, pole, side * 1.16, bankY + .30, along, .031, .60, .030, false);
        box(segment, tone === 'cool' ? cold : warm, side * 1.16, y, along, .124, .077, .121, false);
        const p = segment.localToWorld(new THREE.Vector3(side * 1.16, y, along));
        lights.push({ p, tone, size: .77 });
        const water = segment.localToWorld(new THREE.Vector3(-side * .36, waterY + .013, along));
        if (side === 1) reflections.push({ p: water, tone, width: .67 + random() * .46, length: 3.7 + random() * 5.7 });
      }
      yield;
    }
    if (side > 0) makeYeouinaruPark(landscape, palette, bankY, waterY, x => shoreDepth(line, x), lights, reflections);
    batch(landscape);
    yield;
  }
  return { shore, reflections, lights };
}

function alongRoad(path, t, offset = 0) {
  const position = path.getPointAt(t);
  const direction = path.getTangentAt(t);
  position.x += direction.z * offset;
  position.z -= direction.x * offset;
  return { position, direction };
}

function strip(parent, path, material, edges, height, sideHeight = height) {
  const steps = Math.ceil(path.getLength() / 1.58);
  const vertices = [];
  const indices = [];
  for (let i = 0; i <= steps; i++) {
    const t = i / steps;
    const a = alongRoad(path, t, edges[0]).position;
    const b = alongRoad(path, t, edges[1]).position;
    vertices.push(a.x, a.y + height, a.z, b.x, b.y + sideHeight, b.z);
    if (i < steps) {
      const index = i * 2;
      indices.push(index, index + 2, index + 1, index + 1, index + 2, index + 3);
    }
  }
  const geometry = new THREE.BufferGeometry();
  geometry.setAttribute('position', new THREE.Float32BufferAttribute(vertices, 3));
  geometry.setAttribute('uv', new THREE.BufferAttribute(new Float32Array((steps + 1) * 4), 2));
  geometry.setIndex(indices);
  geometry.computeVertexNormals();
  return addMesh(parent, geometry, material, 0, 0, 0, false);
}

function paintRoad(parent, path, palette, shoulder) {
  const texture = night => canvasTexture(192, 32, ctx => {
    const at = offset => Math.round((offset + shoulder) * 192 / (2 * shoulder));
    ctx.fillStyle = night ? '#414752' : '#777674';
    ctx.fillRect(0, 0, 192, 32);
    ctx.fillStyle = night ? '#a59871' : '#dfce9a';
    for (const offset of [-.041, .041]) ctx.fillRect(at(offset), 0, 1, 32);
    ctx.fillStyle = night ? '#939b9c' : '#d5d5c6';
    for (const side of [-1, 1]) {
      ctx.fillRect(at(side * 1.274), 0, 2, 32);
      for (let lane = 1; lane <= 4; lane++) ctx.fillRect(at(side * lane * laneWidth), 10, 2, 12);
    }
  });
  const asphalt = palette.facade(texture(false), texture(true));
  const length = path.getLength();
  const pitch = 2.76;
  const vertices = [];
  const uv = [];
  const indices = [];
  for (let from = 0; from < length; from += pitch) {
    const to = Math.min(from + pitch, length);
    const base = vertices.length / 3;
    for (let i = 0; i <= 2; i++) {
      const distance = THREE.MathUtils.lerp(from, to, i / 2);
      const t = distance / length;
      for (const side of [-1, 1]) {
        const { position: p } = alongRoad(path, t, side * shoulder);
        vertices.push(p.x, p.y, p.z);
        uv.push(Number(side > 0), (distance - from) / pitch);
      }
    }
    indices.push(base, base + 2, base + 1, base + 1, base + 2, base + 3,
      base + 2, base + 4, base + 3, base + 3, base + 4, base + 5);
  }
  const geometry = new THREE.BufferGeometry();
  geometry.setAttribute('position', new THREE.Float32BufferAttribute(vertices, 3));
  geometry.setAttribute('uv', new THREE.Float32BufferAttribute(uv, 2));
  geometry.setIndex(indices);
  geometry.computeVertexNormals();
  addMesh(parent, geometry, asphalt, 0, 0, 0, false);
}

function bridge(parent, view, palette) {
  const road = groupAt(parent);
  const path = new THREE.CatmullRomCurve3([
    [-9.2, bankY + .08, -59], [-8.65, -2.87, -54.5], [-8.05, -2.43, -50.6],
    [-7.2, -1.73, -43.5], [-5.75, -1.22, -35], [-3.35, roadY, -27],
    [.10, roadY, -20.5], [4.2, roadY, -15.4], [8.7, roadY, -11.5],
    [13.9, -1.15, -8.8], ...eastApproach
  ].map(xyz => new THREE.Vector3(...xyz)));
  path.arcLengthDivisions = 480;
  const length = path.getLength();
  const shoulder = 1.62;
  const steel = palette.tone('#7e8582', '#394653');
  const edge = palette.tone('#8f938b', '#65747d');
  const edgeGlow = palette.light('#c5dbe4', '#818d8e');
  const concrete = palette.tone('#a69c8a', '#5c6262');
  const rails = palette.tone('#a39e8b', '#8f8776');
  for (const material of [steel, edge, edgeGlow, rails]) material.side = THREE.DoubleSide;
  paintRoad(road, path, palette, shoulder);
  strip(road, path, steel, [-shoulder, shoulder], -.274);
  for (const side of [-1, 1]) {
    const outside = side * shoulder;
    const walk = side * 1.317;
    strip(road, path, edge, [Math.min(walk, outside), Math.max(walk, outside)], .024);
    strip(road, path, steel, [outside, outside], -.28, .023);
    strip(road, path, edge, [outside + side * .010, outside + side * .010], -.185, -.078);
    strip(road, path, edgeGlow, [outside + side * .021, outside + side * .021], -.099, -.075);
    strip(road, path, rails, [outside, outside], .167, .195);
    strip(road, path, rails, [outside, outside], .076, .094);
    for (let distance = .75; distance < length; distance += 1.12) {
      const { position: p } = alongRoad(path, distance / length, outside);
      box(road, rails, p.x, p.y + .111, p.z, .035, .192, .035, false);
    }
  }
  const gold = palette.light('#ffebbd', '#a8a088');
  const pearl = palette.light('#eff1db', '#a6ab9f');
  const pierWash = new Map([['warm', '255,213,155'], ['cool', '189,222,241']].map(([tone, rgb]) => {
    const map = canvasTexture(64, 64, ctx => {
      for (const x of [5, 59]) {
        const pool = ctx.createRadialGradient(x, 8, 1, x, 8, 29);
        pool.addColorStop(0, `rgba(${rgb},.82)`);
        pool.addColorStop(.34, `rgba(${rgb},.44)`);
        pool.addColorStop(.68, `rgba(${rgb},.12)`);
        pool.addColorStop(1, `rgba(${rgb},0)`);
        ctx.fillStyle = pool;
        ctx.fillRect(0, 0, 64, 64);
      }
    });
    return [tone, flat('#fff', { map, transparent: true, depthWrite: false, opacity: 0 })];
  }));
  const submergedPierTexture = night => canvasTexture(32, 48, ctx => {
    const water = new THREE.Color(night ? '#0a243a' : '#1b5364');
    const concrete = new THREE.Color(night ? '#38647a' : '#8daaa1');
    const shade = new THREE.Color();
    for (let row = 0; row < 48; row++) {
      const transmission = (1 - row / 47) ** 1.9;
      shade.copy(water).lerp(concrete, transmission);
      ctx.globalAlpha = transmission;
      ctx.fillStyle = '#' + shade.getHexString();
      ctx.fillRect(0, row, 32, 1);
    }
  });
  const submergedPier = palette.facade(submergedPierTexture(false), submergedPierTexture(true));
  submergedPier.transparent = true;
  submergedPier.depthWrite = false;
  const reflections = [];
  const lights = [];
  const pools = [];
  const overRiver = p => overWater(p.x, p.z);
  const shoreAt = p => overRiver(p) ? waterY : bankY;
  for (let distance = 2.8, pierIndex = 0; distance < length - 3; distance += 3.34, pierIndex++) {
    const { position: p, direction } = alongRoad(path, distance / length);
    const base = shoreAt(p);
    const height = p.y - base - .23;
    if (height < .45) continue;
    const pier = groupAt(road, p.x, base, p.z, Math.atan2(direction.x, direction.z));
    box(pier, concrete, 0, height / 2, 0, 1.90, height, .48, false);
    box(pier, steel, 0, .078, 0, 2.11, .157, .68, false);
    box(pier, concrete, 0, height - .12, 0, 2.78, .27, .73, false);
    for (const side of [-1, 1]) {
      rod(pier, concrete, [side * .88, height * .64, 0], [side * 1.25, height - .02, 0], .103, 4, false);
    }
    if (base !== waterY) continue;
    // Below the waterline the same pier fades into the river's absorption color.
    box(pier, submergedPier, 0, -visibleWaterDepth / 2, 0, 1.86, visibleWaterDepth, .44, false);
    const tone = pierIndex % 4 === 1 ? 'cool' : 'warm';
    const light = tone === 'cool' ? pearl : gold;
    const lampY = height - .30;
    plane(pier, pierWash.get(tone), 0, height * .5, .243, 1.90, height).renderOrder = 3;
    for (const side of [-1, 1]) {
      box(pier, light, side * .81, lampY, .269, .21, .062, .083, false);
      lights.push({ p: pier.localToWorld(new THREE.Vector3(side * .81, lampY, .310)), tone, size: 1.29 });
    }
    const point = alongRoad(path, distance / length, -1.10).position;
    if (overRiver(point)) reflections.push({ p: point, tone, width: 1.28 + (pierIndex % 4) * .20,
      length: 10.1 + (pierIndex % 6) * 1.54 });
  }
  for (let distance = 3.4, index = 0; distance < length - 2; distance += 4.38, index++) {
    const t = distance / length;
    for (const side of [-1, 1]) {
      const { position: p, direction } = alongRoad(path, t, side * 1.51);
      const stand = groupAt(road, p.x, p.y, p.z, Math.atan2(direction.x, direction.z));
      const top = .65 + (index % 3) * .019;
      const arm = -side * .22;
      const tone = index % 6 === 2 ? 'cool' : 'warm';
      box(stand, steel, 0, .045, 0, .096, .088, .097, false);
      box(stand, edge, 0, top * .43, 0, .049, top * .81, .046, false);
      rod(stand, edge, [0, top * .79, 0], [arm * .68, top, 0], .020, 5, false);
      box(stand, steel, arm, top, 0, .155, .043, .074, false);
      box(stand, tone === 'cool' ? pearl : gold, arm - side * .022, top - .020, 0, .133, .027, .062, false);
      const source = stand.localToWorld(new THREE.Vector3(arm - side * .022, top - .023, 0));
      lights.push({ p: source, tone, size: 1.32 });
      if (overRiver(p) || Math.abs(p.x - view.eye.x) < 46) {
        const floor = alongRoad(path, t, side * .88).position;
        floor.y += .049;
        pools.push({ p: floor, direction, tone });
      }
      if (side === -1 && index % 2 === 0 && overRiver(p)) {
        reflections.push({ p, tone, width: .75, length: 6.7 });
      }
    }
  }
  batch(road);
  return { road, path, reflections, lights, pools, setLight(level) {
    for (const material of pierWash.values()) material.opacity = level * .88;
  } };
}

function traffic(parent, path, palette) {
  const wheels = palette.tone('#353b3e', '#222732');
  const windows = palette.tone('#64757d', '#273645');
  const headlamp = palette.light('#fff1bd', '#d4d2b7');
  const tail = palette.light('#fb5848', '#a65750');
  const contact = flat('#25272f', {
    map: radialGlow(24, [255, 255, 255], [255, 255, 255], 1.3),
    transparent: true, depthWrite: false, opacity: .47
  });
  const colors = [['#d9d9cb', '#8b9097'], ['#667e91', '#3e5368'], ['#b3ac96', '#6b655e'],
    ['#947569', '#654a44'], ['#6d7476', '#414c55']];
  const cars = Array.from({ length: 8 }, (_, i) => {
    const group = groupAt(parent);
    group.name = 'bridge-vehicle';
    const length = .427 + i % 3 * .057;
    const width = .155 + i % 3 * .010;
    const body = palette.tone(...colors[i % colors.length]);
    surface(group, contact, 0, .003, 0, width * 1.80, length * 1.38).renderOrder = 2;
    box(group, wheels, 0, .034, 0, width + .012, .059, length * .78, false);
    box(group, body, 0, .068, 0, width, .072, length, false);
    box(group, windows, 0, .111, -.039, width * .79, .063, length * .53, false);
    box(group, body, 0, .143, -.041, width * .77, .019, length * .35, false);
    for (const side of [-1, 1]) {
      box(group, headlamp, side * width * .33, .079, length / 2 + .007, .036, .029, .019, false);
      box(group, tail, side * width * .34, .077, -length / 2 - .006, .034, .025, .017, false);
    }
    batch(group);
    const sign = i % 2 ? -1 : 1;
    return { group, sign, speed: 2.11 + i % 3 * .24, phase: .058 + i * .124, offset: sign * (.52 + i % 3 * laneWidth) };
  });
  const length = path.getLength();
  return seconds => {
    for (const { group, sign, speed, phase, offset } of cars) {
      const travel = THREE.MathUtils.euclideanModulo(phase + sign * seconds * speed / length, 1);
      const { position, direction } = alongRoad(path, travel, offset);
      group.position.set(position.x, position.y + .011, position.z);
      group.rotation.set(-Math.asin(direction.y) * sign, Math.atan2(direction.x, direction.z) + (sign === 1 ? 0 : Math.PI), 0, 'YXZ');
    }
  };
}

function lampGlow(parent, view, lights, pools) {
  const glows = groupAt(parent);
  const warm = [[255, 225, 170], [226, 146, 72]];
  const cool = [[225, 242, 247], [134, 186, 213]];
  const material = new Map();
  for (const [tone, colors] of [['warm', warm], ['cool', cool]]) {
    material.set(tone, {
      halo: flat('#fff', { map: radialGlow(48, ...colors, 1.89), transparent: true, depthWrite: false }),
      floor: flat('#fff', { map: radialGlow(40, ...colors, 1.55), transparent: true, depthWrite: false })
    });
  }
  const eye = new THREE.Vector3(view.eye.x, view.eye.y, view.eye.z);
  for (const { p, tone, size } of lights) {
    const center = p.clone().addScaledVector(eye.clone().sub(p).normalize(), .053);
    const halo = plane(glows, material.get(tone).halo, center.x, center.y, center.z, size, size * .85);
    halo.lookAt(eye);
    halo.renderOrder = 4;
  }
  for (const { p, direction, tone } of pools) {
    const pool = groupAt(glows, p.x, p.y, p.z, Math.atan2(direction.x, direction.z));
    pool.rotateX(-Math.asin(direction.y));
    surface(pool, material.get(tone).floor, 0, 0, 0, 1.47, 2.72).renderOrder = 3;
  }
  batch(glows);
  return (level, veil) => {
    glows.visible = level > .001;
    for (const { halo, floor } of material.values()) {
      halo.opacity = level * (.87 + .11 * veil);
      floor.opacity = level * (.83 + .14 * veil);
    }
  };
}

function riverTexture(day) {
  const width = 768;
  const height = 448;
  const clear = day ? [35, 113, 121] : [14, 46, 67];
  const sky = day ? [108, 185, 190] : [49, 104, 131];
  const silver = day ? [221, 246, 239] : [157, 195, 214];
  const map = canvasTexture(width, height, ctx => {
    const image = ctx.createImageData(width, height);
    const across = Array.from({ length: width }, (_, x) => {
      const angle = x * 2 * Math.PI / width;
      return [Math.sin(3 * angle) * .63, Math.cos(7 * angle) * .86, Math.sin(11 * angle) * .72];
    });
    for (let y = 0, pixel = 0; y < height; y++) {
      const angle = y * 2 * Math.PI / height;
      for (const [body, seam, grain] of across) {
        const swell = Math.sin(9 * angle + body) * .48 + Math.sin(21 * angle + seam) * .26;
        const capillary = Math.sin(24 * angle + seam + grain) * .67 +
          Math.sin(37 * angle + body - grain) * .33;
        const value = Math.max(0, Math.min(1, .59 + swell * .43 + capillary * .14));
        const crest = Math.max(0, .66 * capillary + .42 * swell + .15 * seam - .30) ** 1.42 * .63;
        for (let channel = 0; channel < 3; channel++) {
          const water = clear[channel] + (sky[channel] - clear[channel]) * value;
          image.data[pixel++] = water + (silver[channel] - water) * crest;
        }
        image.data[pixel++] = 57 + 114 * value + 76 * crest;
      }
    }
    ctx.putImageData(image, 0, 0);
  });
  map.wrapS = map.wrapT = THREE.RepeatWrapping;
  return map;
}

function reflectionTexture(tone, gain = 1) {
  const colors = {
    warm: ['#fff2bb', '#bd925e', '#d7b178'],
    cool: ['#ddecf2', '#7da3b7', '#a3c4dc'],
    red: ['#e38d97', '#935664', '#bd6f7b'],
    sun: ['#fff4cf', '#b9c4ba', '#e7e7d0'],
    moon: ['#e6f4ff', '#8faebf', '#c6dbea']
  }[tone];
  return canvasTexture(96, 224, ctx => {
    for (let y = 0; y < 224; y++) {
      const travel = y / 224;
      const swing = Math.sin(y * .134) * 6.2 + Math.sin(y * .30) * 4.3;
      const center = 48 + swing;
      const width = 18 + travel * 36 + 7 * (1 + Math.sin(y * .25));
      const falloff = (1 - travel) ** 1.08;
      const crest = Math.sin(y * .34) * .5 + .5;
      const gradient = ctx.createLinearGradient(center - width / 2, 0, center + width / 2, 0);
      gradient.addColorStop(0, colors[1] + '00');
      gradient.addColorStop(.29, colors[2] + '62');
      gradient.addColorStop(.50, colors[0]);
      gradient.addColorStop(.71, colors[2] + '62');
      gradient.addColorStop(1, colors[1] + '00');
      ctx.fillStyle = gradient;
      ctx.globalAlpha = falloff * Math.min(1, (.24 + crest * .62) * gain);
      ctx.fillRect(0, y, 96, 1);
    }
  });
}

function reflectionStrip(parent, material, width, length) {
  const strip = addMesh(parent, new THREE.PlaneGeometry(width, length, 1, 6), material, 0, 0, 0, false);
  strip.rotation.x = -Math.PI / 2;
  strip.renderOrder = 2;
  return strip;
}

function movingUV(mesh) {
  const { uv, position } = mesh.geometry.attributes;
  uv.setUsage(THREE.DynamicDrawUsage);
  return { uv, base: uv.array.slice(), position };
}

function stirReflection({ uv, base, position }, phase) {
  for (let i = 0; i < uv.count; i++) {
    const u = base[i * 2];
    const v = base[i * 2 + 1];
    const edges = 4 * v * (1 - v);
    const offset = position.getX(i) * .37 + position.getZ(i) * .16;
    uv.setXY(i, u + edges * .068 * Math.sin(v * 13 + offset - phase),
      v + edges * .029 * Math.sin(v * 18 + offset + phase * .81));
  }
  uv.needsUpdate = true;
}

function cityReflections(parent, eye, landmarks) {
  return landmarks.map(({ group, top, bottom, w, spec, redFrame }) => {
    const maps = [0, 1, 2, 3].map(state => {
      const night = state >= 2;
      const width = spec.columns * 6 + 4;
      const height = spec.floors * 5 + 4;
      const facade = canvasTexture(width, height, ctx => {
        paintFacade(ctx, spec, spec.columns, spec.floors, night, false, state % 2 === 1);
        if (redFrame) {
          ctx.fillStyle = night ? '#ff4869' : '#a74144';
          ctx.fillRect(1, 0, 3, height);
          ctx.fillRect(width - 4, 0, 3, height);
          ctx.fillRect(1, 0, width - 2, 3);
        }
      });
      const reflected = canvasTexture(width + 16, height, ctx => {
        for (let row = 0; row < height; row++) {
          const shift = Math.round(Math.sin(row * .47) * 4 + Math.sin(row * .19) * 3);
          const fade = .22 + .78 * row / height;
          ctx.globalAlpha = fade * (.51 + .24 * Math.sin(row * .43));
          ctx.drawImage(facade.image, 0, row, width, 1, 8 + shift, row, width, 1);
        }
      });
      facade.dispose();
      return reflected;
    });
    const material = dayNightMap(flat('#fff', { map: maps[0], transparent: true, depthWrite: false,
      side: THREE.DoubleSide, forceSinglePass: true }), maps[2]);
    const geometry = new THREE.PlaneGeometry(1, 1, 1, 28);
    const { position, uv } = geometry.attributes;
    for (let i = 0; i < position.count; i++) {
      const height = THREE.MathUtils.lerp(bottom, top, uv.getY(i));
      const distance = eye.y - waterY;
      const scale = distance / (distance + height - waterY);
      const x = group.position.x + (uv.getX(i) - .5) * w * 1.26;
      position.setXYZ(i, eye.x + (x - eye.x) * scale, waterY + .007,
        eye.z + (group.position.z - eye.z) * scale);
    }
    const mesh = addMesh(parent, geometry, material, 0, 0, 0, false);
    mesh.name = 'river-skyline-reflection';
    mesh.renderOrder = 2;
    return { mesh, material, maps, circuit: String(spec.lightSeed), waves: movingUV(mesh) };
  });
}

function riverSurface() {
  const stops = [...new Set([...farShore, ...nearShore].map(([x]) => x))].sort((a, b) => a - b);
  const columns = [];
  for (const [index, x] of stops.entries()) {
    if (!index) {
      columns.push(x);
      continue;
    }
    const from = stops[index - 1];
    const count = Math.ceil((x - from) / 6);
    for (let i = 1; i <= count; i++) columns.push(THREE.MathUtils.lerp(from, x, i / count));
  }
  const positions = [];
  const uv = [];
  const edges = [];
  const indices = [];
  const rows = 10;
  for (const [column, x] of columns.entries()) {
    const far = shoreDepth(farShore, x);
    const near = shoreDepth(nearShore, x);
    const width = Math.max(0, near - far);
    const middle = (near + far) / 2;
    for (let row = 0; row <= rows; row++) {
      const t = row / rows;
      const z = middle + (t - .5) * width;
      positions.push(x, waterY + .004, z);
      uv.push((x + 167) / 340, (24.5 - z) / 168);
      edges.push(Math.min(t, 1 - t) * width);
      if (column && row) {
        const d = column * (rows + 1) + row;
        const b = d - 1;
        const c = d - rows - 1;
        const a = c - 1;
        indices.push(a, c, b, b, c, d);
      }
    }
  }
  const geometry = new THREE.BufferGeometry();
  geometry.setAttribute('position', new THREE.Float32BufferAttribute(positions, 3));
  geometry.setAttribute('uv', new THREE.Float32BufferAttribute(uv, 2));
  geometry.setAttribute('shoreDistance', new THREE.Float32BufferAttribute(edges, 1));
  geometry.setIndex(indices);
  geometry.computeVertexNormals();
  return geometry;
}

function lightReflections(parent, view, lightPositions, textures) {
  const group = groupAt(parent);
  const materials = new Map();
  for (const [index, { p, tone, width, length: wanted }] of lightPositions.entries()) {
    const dx = view.eye.x - p.x;
    const dz = view.eye.z - p.z;
    const distance = Math.hypot(dx, dz);
    if (distance < .2) continue;
    if (!materials.has(tone)) {
      materials.set(tone, flat('#fff', { map: textures.get(tone), transparent: true, depthWrite: false }));
    }
    const length = Math.min(wanted * 1.17, distance * .78);
    const center = groupAt(group, p.x + dx / distance * length * .5, waterY + .014 + index * .00006,
      p.z + dz / distance * length * .5, Math.atan2(dx, dz));
    reflectionStrip(center, materials.get(tone), width * 1.15, length);
  }
  batch(group);
  return { group, materials, waves: group.children.map(movingUV) };
}

function makeRiver(parent, view, { shore, bridge, windows }, landmarks) {
  const waterGroup = groupAt(parent);
  const waterMaps = [riverTexture(false), riverTexture(true)];
  const deepColors = [new THREE.Color('#0a243a'), new THREE.Color('#1b5364')];
  // The absorption plane sits below the submerged geometry, hiding the riverbed.
  const depthMaterial = flat(deepColors[0]);
  const depth = surface(waterGroup, depthMaterial, 3, waterY - visibleWaterDepth, -59.5, 340, 168);
  depth.name = 'river-depth';
  const water = dayNightMap(flat('#fff', { map: waterMaps[1], transparent: true, opacity: .72 }), waterMaps[0]);
  const waterMesh = addMesh(waterGroup, riverSurface(), water, 0, 0, 0, false);
  waterMesh.name = 'river-surface';
  waterMesh.renderOrder = 1;
  const waves = movingUV(waterMesh);
  const skyline = cityReflections(waterGroup, view.eye, landmarks);
  const textures = new Map(['warm', 'cool', 'red'].map(tone => [tone, reflectionTexture(tone)]));
  const bridgeTextures = new Map(['warm', 'cool'].map(tone => [tone, reflectionTexture(tone, 1.34)]));
  const lightLayers = [lightReflections(parent, view, shore, textures),
    lightReflections(parent, view, bridge, bridgeTextures), lightReflections(parent, view, windows, textures)];
  const [shoreGlints, bridgeGlints, windowGlints] = lightLayers;
  bridgeGlints.group.name = 'bridge-water-light';
  const skyReflections = { sun: reflectionTexture('sun'), moon: reflectionTexture('moon') };
  const skyMaterial = flat('#fff', { map: skyReflections.sun, transparent: true, depthWrite: false });
  const skyGlint = groupAt(parent);
  const skyWaves = movingUV(reflectionStrip(skyGlint, skyMaterial, 1, 1));
  const shoreNight = new THREE.Color('#2b4656');
  const shoreDay = new THREE.Color('#497284');
  const shoreTint = shoreNight.clone();
  waterMesh.riverMirror = {
    scene: parent, body: waterGroup, level: waterY, frame: 0, phase: 0, roughness: 1, shoreTint,
    fallback: [shoreGlints.group, windowGlints.group, skyGlint, ...skyline.map(reflected => reflected.mesh)]
  };
  let frame = null;
  let waveTime = 0;
  let waveSpeed = 1;
  let skyGlintAmount = 0;
  let daytimeGlint = false;
  return {
    surface: waterMesh,
    setLook(look, lit, nightBlend, veil, bridgeLevel, windowLevel) {
      depthMaterial.color.copy(deepColors[1]).lerp(deepColors[0], nightBlend).multiplyScalar(1 - veil * .25);
      shoreTint.copy(shoreNight).lerp(shoreDay, look.interiorDaylight).multiplyScalar(1 - veil * .17);
      water.dayNight.blend.value = nightBlend;
      water.color.setRGB(1 - veil * .22, 1 - veil * .17, 1 - veil * .11);
      for (const { material, maps, circuit } of skyline) {
        const state = buildingLightLevel(circuit, look, 'skyline');
        material.map = maps[state];
        material.dayNight.map.value = maps[2 + state];
        material.dayNight.blend.value = nightBlend;
        material.opacity = (.58 + .04 * nightBlend) * (1 - veil * .54);
      }
      const strengths = [Number(lit), bridgeLevel, windowLevel];
      for (const [index, { group, materials }] of lightLayers.entries()) {
        group.visible = strengths[index] > .001;
        for (const [tone, material] of materials) {
          const tint = tone === 'red' ? .64 : tone === 'cool' ? .96 : 1;
          material.opacity = tint * strengths[index] * (1 - veil * .30);
        }
      }
      waveSpeed = 1 + .45 * veil;
      waterMesh.riverMirror.roughness = 1 + veil * .72;
      waterMesh.riverMirror.frame++;
      const sunlight = look.sunOpacity > .13;
      daytimeGlint = sunlight;
      const intensity = sunlight ? look.sunOpacity : look.nightOpacity * .59;
      const [east, up, south] = sunlight ? look.solarVector : look.lunarVector;
      const distance = (view.eye.y - waterY) / Math.max(.027, up);
      const x = view.eye.x - east * distance;
      const z = view.eye.z - south * distance;
      skyGlint.visible = intensity > .13 && distance > 7.2 && overWater(x, z);
      if (skyGlint.visible) {
        skyGlint.position.set(x, waterY + .008, z);
        skyGlint.rotation.y = Math.atan2(east, south);
        skyGlint.scale.set(1.27 + .040 * distance, 1, 3.7 + .14 * distance);
        skyMaterial.map = sunlight ? skyReflections.sun : skyReflections.moon;
        skyGlintAmount = skyMaterial.opacity = .74 * intensity;
      }
    },
    setSunTransmission(value) {
      if (daytimeGlint) skyMaterial.opacity = skyGlintAmount * value;
    },
    animate(now) {
      const next = Math.floor(now * waterFramesPerSecond / 1000);
      if (next === frame) return;
      if (frame !== null) waveTime += Math.max(0, next - frame) * waveSpeed / waterFramesPerSecond;
      frame = next;
      const phase = waveTime * 1.72;
      waterMesh.riverMirror.frame++;
      waterMesh.riverMirror.phase = phase;
      const flowU = waveTime * .037 % 1;
      const flowV = waveTime * .022 % 1;
      for (let i = 0; i < waves.uv.count; i++) {
        const u = waves.base[i * 2] * 10;
        const v = waves.base[i * 2 + 1] * 7;
        waves.uv.setXY(i, u + flowU + .012 * Math.sin(v * 1.86 - phase),
          v - flowV + .016 * Math.sin(u * 1.27 + v * 1.83 + phase * .78));
      }
      waves.uv.needsUpdate = true;
      for (const reflected of skyline) stirReflection(reflected.waves, phase);
      for (const { group, waves } of lightLayers) {
        if (group.visible) for (const ripple of waves) stirReflection(ripple, phase);
      }
      if (skyGlint.visible) stirReflection(skyWaves, phase);
    }
  };
}

function aviationLights(parent, eye, points) {
  const lights = groupAt(parent);
  lights.name = 'rooftop-beacons';
  lights.visible = false;
  const texture = radialGlow(32, [255, 86, 87], [171, 26, 43], 2.2);
  const viewpoint = new THREE.Vector3(eye.x, eye.y, eye.z);
  const phases = Array.from({ length: 7 }, () => {
    const group = groupAt(lights);
    const material = flat('#fff', { map: texture, transparent: true, depthWrite: false });
    const core = flat('#ff514e');
    core.transparent = true;
    core.depthWrite = false;
    return { group, material, core };
  });
  for (const [index, point] of points.entries()) {
    const { group, material, core } = phases[index % phases.length];
    const size = THREE.MathUtils.clamp(viewpoint.distanceTo(point) * .016, .38, 1.55);
    const glow = plane(group, material, point.x, point.y, point.z, size, size);
    glow.lookAt(viewpoint);
    glow.renderOrder = 6;
    const light = plane(group, core, point.x, point.y, point.z, size * .37, size * .37);
    light.lookAt(viewpoint);
    light.renderOrder = 7;
  }
  for (const { group } of phases) batch(group);
  return {
    setVisible(visible) { lights.visible = visible; },
    animate(seconds) {
      if (!lights.visible) return;
      for (const [index, { material, core }] of phases.entries()) {
        const cycle = (seconds / (2.5 + index * .065) + index / phases.length) % 1;
        const pulse = Math.max(0, 1 - Math.abs(cycle - .14) / .12) ** .7;
        material.opacity = .86 * pulse;
        core.opacity = pulse;
      }
    }
  };
}

export function* buildRiverView(parent, eye, window, skySeed, cloudField, balcony) {
  const root = groupAt(parent);
  root.visible = false;
  const view = referenceView(eye, window);
  const palette = exteriorMaterials();
  const skyAnchor = groupAt(root, eye.x, waterY, eye.z, Math.PI);
  // Scale the sky and its cloud elevations to the river panorama.
  const skyScale = 2.65;
  skyAnchor.scale.setScalar(skyScale);
  const weather = createOutdoorWeather({
    sky: createStreetSky(skyAnchor, skySeed, cloudField, [0, (eye.y - waterY) / skyScale, 0]),
    makeRain: heavy => createRiverRain(root, { eye, waterY, bankY, overWater, heavy, seed: skySeed }),
    findStrike: riverLightningLocation
  });
  const rooftopLights = [];
  const city = groupAt(root);
  const { landmarks, setWindowLights } = yield* makeCity(city, view, palette, rooftopLights);
  yield;
  const beacons = aviationLights(root, eye, rooftopLights);
  const waterfront = yield* waterside(root, palette);
  const bridgeView = bridge(root, view, palette);
  yield;
  const windows = [[-32, 'cool', 3.5, 13], [-25, 'red', 3.0, 18], [-17, 'warm', 3.8, 14],
    [3, 'cool', 2.9, 11], [24, 'warm', 3.0, 14], [47, 'cool', 2.8, 12], [62, 'warm', 3.2, 11]]
    .map(([x, tone, width, length]) => ({ p: new THREE.Vector3(x, waterY, shoreDepth(farShore, x) + .4), tone, width, length }));
  const river = makeRiver(root, view, { shore: waterfront.reflections, bridge: bridgeView.reflections, windows }, landmarks);
  yield;
  const lightBridge = lampGlow(root, view, [...waterfront.lights, ...bridgeView.lights], bridgeView.pools);
  const building = makeRiverfrontBuilding(root, palette, bankY);
  const trafficGroup = groupAt(root);
  const moveTraffic = traffic(trafficGroup, bridgeView.path, palette);
  yield;
  const staticGroups = [city, waterfront.shore, bridgeView.road, building, balcony].filter(Boolean);
  const balconyMaterials = new Set(balcony?.children.map(object => object.material) ?? []);
  const solid = object => object.material.depthWrite && !object.material.transparent
    && (palette.solids.has(object.material) || balconyMaterials.has(object.material));
  const shadows = createRiverShadows([...staticGroups, trafficGroup], solid,
    object => object.parent?.name !== 'bridge-vehicle');
  let skyLook;
  let sunlight = 1;
  return {
    surface: river.surface,
    prepareShadows() {
      shadows.setVisible(true);
      shadows.setVisible(root.visible);
    },
    setVisible(value) {
      root.visible = value;
      shadows.setVisible(value);
    },
    setLook(look) {
      weather.setLook(look);
      shadows.setLook(look);
      const daylight = THREE.MathUtils.smoothstep(look.interiorDaylight, .06, .94);
      const illuminated = look.streetLights > .48;
      const bridgeLevel = THREE.MathUtils.smoothstep(look.streetLights, .21, .89);
      const nightBlend = 1 - THREE.MathUtils.smoothstep(look.solarVector[1], -.18, .10);
      const condition = look.weather;
      const veil = { clear: 0, cloud: .26, rain: .48, storm: .66 }[condition];
      skyLook = [daylight, illuminated, nightBlend, veil];
      const windowLevel = setWindowLights(look);
      river.setLook(look, illuminated, nightBlend, veil, bridgeLevel, windowLevel);
      bridgeView.setLight(bridgeLevel);
      lightBridge(bridgeLevel, veil);
      palette.setLook(...skyLook, sunlight);
      river.setSunTransmission(sunlight);
      beacons.setVisible(illuminated);
    },
    animate(now, step, skySeconds, transmission) {
      if (root.visible) {
        if (sunlight !== transmission && skyLook) {
          sunlight = transmission;
          palette.setLook(...skyLook, sunlight);
          river.setSunTransmission(sunlight);
          shadows.setSunTransmission(sunlight);
        }
        const seconds = now / 1000;
        moveTraffic(seconds);
        beacons.animate(seconds);
        river.animate(now);
      }
      return weather.advance(step, skySeconds, root.visible, transmission);
    }
  };
}
