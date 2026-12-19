import * as THREE from './vendor/three.module.min.js';
import { addMesh, box, canvasTexture, cylinder, groupAt, mapped, rod, room } from './cafe-map.js';
import { cafeStorefrontShell } from './cafe-lighting.js';
import { face, paving, polygonOnFloor, reflectedGlass, surface, textPanel, tintGlass, translucentGlass } from './street-materials.js';
import { raisedBed } from './street-foliage.js';
import { buildOfficeInterior } from './street-office.js';

const warmStone = '#e5d0b2';
const bronze = '#887866';
const glassFrame = '#555853';
const frontZ = room.frontZ;

export function pane(parent, glass, x, y, z, w, h, { split = false, sill = true } = {}) {
  if (glass.transparent) {
    for (const side of [-1, 1]) {
      box(parent, glassFrame, x + side * (w / 2 + .022), y, z, .055, h + .10, .065, false);
      box(parent, glassFrame, x, y + side * (h / 2 + .024), z, w + .11, .057, .064, false);
    }
  } else {
    box(parent, glassFrame, x, y, z, w + .11, h + .10, .050, false);
  }
  face(parent, glass, x, y, z - .031, w, h).renderOrder = glass.transparent ? 7 : 0;
  if (split) box(parent, bronze, x + w * .12, y, z - .047, .030, h, .033, false);
  if (sill) box(parent, warmStone, x, y - h / 2 - .034, z - .049, w + .15, .051, .144, false);
}

const officeCornerSweep = Math.PI * 2 / 3;
const officeCornerRadius = 1.72;
const officeCornerSetback = officeCornerRadius * Math.sin(officeCornerSweep);
const officeFrontZ = 16.97;

// In the café window view, negative world X is the right side of the alley.
export const frontAlley = {
  rightCurbX: -3.13, leftCurbX: 3.02, rightWallX: -4.86,
  junctionNearZ: 55.62, junctionFarZ: 59.80
};

export const rightOfficeSite = {
  left: frontAlley.rightWallX - 11.18, right: frontAlley.rightWallX,
  frontZ: officeFrontZ, backZ: 27.23, height: 13.38,
  rightStreetEnd: -49.44, wingFrontZ: officeFrontZ + officeCornerSetback
};
export const tiledTowerSite = {
  right: frontAlley.rightWallX - .08, frontZ: 34.20, width: 5.75, depth: 5.68, height: 18.25
};

const stonePanels = ['#c1c0b7', '#deded7', '#e5e3dc', '#dfdfd9', '#e5e4dc', '#e9e7df'];
const windowSeal = '#585e5e';
const windowMetal = '#7a8383';
const limestoneFoot = '#c6c2b6';

export function cladOfficeWall(parent, width, bottom, top, openings, glass, seed, palette = stonePanels) {
  const height = top - bottom;
  // A wall with real openings so the glass and metal frames can sit behind the stone.
  const rectangle = (left, low, right, high) => [
    new THREE.Vector2(left, low), new THREE.Vector2(right, low),
    new THREE.Vector2(right, high), new THREE.Vector2(left, high)
  ];
  const shape = new THREE.Shape(rectangle(-width / 2, bottom, width / 2, top));
  for (const { x, y, w, h } of openings) {
    shape.holes.push(new THREE.Path(rectangle(-x - w / 2, y - h / 2, -x + w / 2, y + h / 2).reverse()));
  }
  const geometry = new THREE.ShapeGeometry(shape);
  const uv = geometry.getAttribute('uv');
  for (let i = 0; i < uv.count; i++) uv.setXY(i, uv.getX(i) / width + .5, (uv.getY(i) - bottom) / height);
  const cladding = paving(seed, palette, Math.ceil(width / 1.22), Math.ceil(height / .62), 24, 14, false);
  addMesh(parent, geometry, cladding, 0, 0, 0, false).rotation.y = Math.PI;

  for (const [i, { x, y, w, h, panes, glazing = glass }] of openings.entries()) {
    for (const sign of [-1, 1]) {
      box(parent, '#b9bab0', x + sign * (w / 2 - .015), y, .088, .034, h, .179, false);
    }
    box(parent, '#a9aba3', x, y + h / 2 - .016, .087, w, .036, .179, false);
    box(parent, '#d7d7ce', x, y - h / 2 + .020, .058, w + .024, .047, .179, false);
    box(parent, windowSeal, x, y, .190, w - .056, h - .056, .085, false);
    const section = (w - .102) / panes;
    for (let paneIndex = 0; paneIndex < panes; paneIndex++) {
      const px = x - (w - .102) / 2 + (paneIndex + .5) * section;
      const material = glazing[(i * 5 + paneIndex + seed + Math.floor(i / 6)) % glazing.length];
      face(parent, material, px, y, .143, section - .025, h - .102);
      if (paneIndex) box(parent, windowMetal, px - section / 2, y, .131, .027, h - .067, .033, false);
    }
  }
}

function curvedOfficeCorner(parent, x, z, radius, height, floorLights) {
  const segments = 6;
  const arc = Array.from({ length: segments + 1 }, (_, i) => {
    const angle = i * officeCornerSweep / segments;
    return [x - Math.cos(angle) * radius, z - Math.sin(angle) * radius];
  });
  const palette = [
    ['#506b77','#789eaf','#3f555d','#637b83','#abc4cd'],
    ['#4f7483','#82abbf','#405966','#688997','#b8d3dc'],
    ['#4d778b','#85b1c8','#48606d','#668b9a','#bcdae6'],
    ['#527485','#7fa7bd','#475a61','#628799','#a9c8d9'],
    ['#54768a','#7fa9c0','#465965','#5d7f90','#a9c7d8'],
    ['#547484','#769cac','#465a63','#637e8c','#a4bdc8']
  ];
  const darkGlass = reflectedGlass(7491, ['#3f555d','#5c818d','#35493f','#415d5f','#8ba8a6']);
  const base = 1.10;
  const cap = height - .78;
  const panePitch = (cap - base) / 9;
  for (let i = 0; i < segments; i++) {
    const [ax, az] = arc[i];
    const [bx, bz] = arc[i + 1];
    const width = Math.hypot(bx - ax, bz - az);
    const facet = groupAt(parent, (ax + bx) / 2, 0, (az + bz) / 2, Math.atan2(az - bz, bx - ax));
    const glass = reflectedGlass(7981 + i * 37, palette[i]);
    box(facet, limestoneFoot, 0, base / 2, .012, width + .012, base, .105, false);
    box(facet, '#dfddd3', 0, (cap + height) / 2, .012, width + .014, height - cap, .112, false);
    box(facet, '#b6b6ae', 0, height - .047, -.043, width + .027, .064, .054, false);
    for (let level = 0; level < 9; level++) {
      const floor = base + level * panePitch;
      face(facet, level < 2 && i < 4 ? darkGlass : glass, 0, floor + panePitch / 2, -.028, width + .018, panePitch);
      if (level >= 2 && (level + i) % 5 === 0) {
        floorLights[level - 2].window(facet, 0, floor + panePitch / 2, -.040,
          width - .035, panePitch - .095, i % 2 === 0, false);
      }
      box(facet, '#a4afb0', 0, floor, -.040, width + .037, .041, .046, false);
    }
    box(facet, '#7f9298', -width / 2, (base + cap) / 2, -.035, .035, cap - base, .035, false);
  }
  return arc;
}

function officeRibbon(parent, glass, x, y, z, width, height, columns, shade) {
  const seeThrough = glass[0].transparent;
  if (seeThrough) {
    box(parent, '#4d5b58', x, y + height / 2, z, width + .055, .061, .081, false);
    box(parent, '#827e70', x + width / 2, y, z - .025, .042, height, .049, false);
  } else {
    box(parent,'#4d5b58',x,y,z+.035,width+.055,height+.078,.075,false);
  }
  const step=width/columns;
  for(let i=0;i<columns;i++){
    const pos=x-width/2+(i+.5)*step;
    face(parent,glass[(i+shade)%glass.length],pos,y,z-.011,step-.039,height-.035).renderOrder = seeThrough ? 7 : 0;
    box(parent,'#827e70',pos-step/2,y,z-.025,.034,height,.045,false);
  }
  box(parent,'#a79a85',x,y-height/2,z-.028,width+.038,.045,.066,false);
}

function towerMural() {
  return mapped(canvasTexture(40, 46, ctx => {
    ctx.fillStyle = '#dd994e';
    ctx.fillRect(0, 0, 40, 46);
    ctx.fillStyle = '#edb16c';
    ctx.fillRect(5, 2, 28, 22);
    ctx.fillStyle = '#e7c58a';
    ctx.fillRect(12, 8, 16, 16);
    for (const [ink, points] of [
      ['#697f70', [[0,30],[11,30],[18,23],[25,23],[33,30],[40,28],[40,46],[0,46]]],
      ['#648f9b', [[0,40],[13,36],[24,38],[31,32],[40,36],[40,46],[0,46]]],
      ['#816351', [[3,40],[7,23],[4,15],[10,21],[17,18],[12,26],[11,39]]],
      ['#586975', [[29,42],[30,27],[22,21],[29,22],[34,14],[34,24],[39,22],[35,29],[36,43]]],
      ['#b87864', [[12,32],[18,29],[26,29],[29,37],[21,40],[15,37]]],
      ['#92a691', [[0,42],[8,36],[13,38],[18,45],[32,44],[36,39],[40,41],[40,46],[0,46]]]
    ]) {
      ctx.fillStyle = ink;
      ctx.beginPath();
      points.forEach(([x, y], i) => i ? ctx.lineTo(x, y) : ctx.moveTo(x, y));
      ctx.closePath();
      ctx.fill();
    }
  }));
}

function rearOfficeTower(town, lamps, glass) {
  const { right, frontZ: z, width, depth, height } = tiledTowerSite;
  const tower = groupAt(town, right - width / 2, 0, z);
  const grid = ['#c6c6bb', '#dcdbd3', '#e4e2d9', '#deded5', '#eae7de'];
  const slotX = 1.27;
  const rows = Array.from({ length: 10 }, (_, row) => ({ x: slotX, y: 2.78 + row * 1.46, w: .62, h: 1.42, panes: 1 }));
  box(tower, '#d8d1bf', -.11, height / 2, (depth + .30) / 2, width - .22, height, depth - .30, false);
  cladOfficeWall(tower, width, .12, height, rows, glass, 281, grid);
  box(tower, '#d6d1c4', 0, height + .046, depth / 2, width + .11, .108, depth + .12, false);
  box(tower, '#c9c3b6', -.60, height + .38, depth * .62, 3.99, .67, 4.08, false);
  box(tower, '#a3a299', 0, .087, -.016, width, .17, .12, false);
  for (const row of [2, 6]) {
    lamps.circuit('alley-tower-' + row).window(tower, slotX, rows[row].y, .135, .47, 1.31, true);
  }
  const muralX = 1.90;
  box(tower, '#504b42', muralX, 1.78, -.11, 1.78, 1.96, .16, false);
  face(tower, towerMural(), muralX, 1.78, -.198, 1.68, 1.85);
  box(tower, '#afa69a', muralX, .343, -.079, 1.88, .49, .17, false);

  const side = groupAt(tower, width / 2, 0, depth / 2, -Math.PI / 2);
  const openings = Array.from({ length: 7 }, (_, row) => ({
    x: -.28, y: 2.02 + row * 2.24, w: row === 0 ? 2.55 : 1.69, h: row === 0 ? 1.36 : .69, panes: 2
  }));
  cladOfficeWall(side, depth, .12, height, openings, glass, 266,
    ['#c0b9a7', '#ddd4c1', '#d9d0be', '#e4dac6', '#ded7c4']);
  for (const row of [0, 2, 5]) {
    const { x, y, h } = openings[row];
    lamps.circuit('tower-side-' + row).window(side, x + .35, y, .135, .68, h - .05, true);
  }
}

function rowsOfOfficeWindows(span, floors) {
  const columns = Math.round(span / 2.46);
  return floors.flatMap((y, row) => Array.from({ length: columns }, (_, column) => ({
    x: span * ((column + .5) / columns - .5), y,
    w: column % 4 === 3 ? 1.39 : 1.62, h: row < 2 ? .68 : .64, panes: 2
  })));
}

function lightOfficePane(parent, lights, { x, y, w, h, panes }, index, cold) {
  const paneWidth = (w - .102) / panes;
  const px = x + (index - (panes - 1) / 2) * paneWidth;
  lights.window(parent, px, y, .135, paneWidth - .033, h - .085, cold);
}

function lightOfficeRows(parent, windows, floorLights, offset) {
  const columns = windows.length / floorLights.length;
  for (const [row, lights] of floorLights.entries()) {
    for (let col = (row + offset) % Math.min(columns, 3); col < columns; col += 3) {
      const window = windows[row * columns + col];
      lightOfficePane(parent, lights, window, (row + col + offset) % window.panes, (row + col) % 3 === 0);
    }
  }
}

function officeWingAlongRightStreet(town, floors, glass, floorLights) {
  const { left, rightStreetEnd, wingFrontZ, backZ, height } = rightOfficeSite;
  const length = left - rightStreetEnd;
  const depth = backZ - wingFrontZ;
  const wing = groupAt(town, (rightStreetEnd + left) / 2, 0, wingFrontZ);
  const upperWindows = rowsOfOfficeWindows(length, floors);
  const groundWindows = [];
  for (const [i, offset] of [-.42, -.34, -.25, -.135, -.03, .095, .21, .325, .43].entries()) {
    const door = i === 2 || i === 6;
    groundWindows.push({ x: offset * length, y: door ? 1.17 : 1.34, w: door ? 1.19 : 1.85, h: door ? 2.05 : 1.12, panes: 2 });
  }
  box(wing, '#d3d1c8', .155, height / 2, (depth + .30) / 2, length - .27, height, depth - .30, false);
  cladOfficeWall(wing, length + .018, .095, height, upperWindows.concat(groundWindows), glass, 8404);
  lightOfficeRows(wing, upperWindows, floorLights, 1);
  const end = groupAt(wing, -length / 2, 0, depth / 2, Math.PI / 2);
  const endWindows = rowsOfOfficeWindows(depth, floors);
  cladOfficeWall(end, depth, .095, height, endWindows, glass, 8462);
  lightOfficeRows(end, endWindows, floorLights, 2);
  box(wing, '#cecac1', 0, height + .016, depth / 2, length + .014, .026, depth + .012, false);
  box(wing, limestoneFoot, 0, .094, .026, length, .173, .129, false);
  box(wing, '#d7d5cb', 0, height + .029, .070, length + .078, .092, .267, false);
  box(wing, '#dbd9cf', -length / 2, height + .030, depth / 2, .175, .092, depth + .10, false);
}

export function courtyardOffices(town, lamps, plants, { brick, glass }) {
  const { left, right, frontZ: near, backZ, height } = rightOfficeSite;
  const depth = backZ - near;
  const width = right - left;
  const half = width / 2;
  const b = groupAt(town, (left + right) / 2, 0, near);
  const floors = Array.from({ length: 7 }, (_, row) => 3.48 + row * 1.39);
  const floorLights = floors.map((_, row) => lamps.circuit('right-office-floor-' + row, 'office'));
  const curveX = -half + officeCornerRadius;
  const arc = curvedOfficeCorner(b, curveX, officeCornerSetback, officeCornerRadius, height, floorLights);
  const [frontEdge] = arc.at(-1);
  const base = 2.44;

  box(b, '#d2cfc5', .14, (base + height) / 2, (depth + .52) / 2, width - .58, height - base, depth - .52, false);
  face(b, paving(30141, stonePanels, 10, 20, 24, 14, false), 0, height / 2, depth + .006, width, height, 0);
  polygonOnFloor(b, '#cecac1', [[half, 0], [half, depth], [-half, depth], ...arc], height + .008);
  box(b, '#d4d2c9', 1.12, height + .28, depth * .42, 4.72, .54, 3.87, false);
  box(b, '#e4e2d9', 1.12, height + .575, depth * .42, 4.88, .080, 4.02, false);

  const windowGlass = [
    reflectedGlass(7661, ['#525d61','#75858a','#454d4e','#656b6a','#a7b1ac']),
    reflectedGlass(7849, ['#495e69','#7e9eaf','#4c5860','#647a83','#a9c4ce']),
    reflectedGlass(8617, ['#596264','#798082','#495158','#676b65','#afaead']),
    reflectedGlass(9301, ['#47545c','#688190','#414d52','#5c6b70','#8ea1a7'])
  ];
  const ribbonWidth = 5.31;
  const bayWidth = half - frontEdge - ribbonWidth;
  const facade = groupAt(b, frontEdge + ribbonWidth / 2, 0, 0);
  const bay = groupAt(b, half - bayWidth / 2, 0, -.132);
  const facadeWindows = floors.map((y, row) => ({ x: -.08, y, w: row === 6 ? 4.05 : 4.48, h: .835, panes: 3 }));
  const bayWindows = floors.map((y, row) => ({ x: .06, y, w: row < 2 ? 2.21 : 2.43, h: .74, panes: 2 }));
  cladOfficeWall(facade, ribbonWidth, base, height, facadeWindows, windowGlass, 420);
  cladOfficeWall(bay, bayWidth, base, height, bayWindows, windowGlass, 423);
  for (const [row, lights] of floorLights.entries()) {
    lightOfficePane(facade, lights, facadeWindows[row], (row + 1) % 3, row % 3 === 1);
    if (row % 3 !== 1) lightOfficePane(bay, lights, bayWindows[row], row % 2, row % 2 !== 0);
  }
  box(b, '#d4d2c7', half - bayWidth + .028, (base + height) / 2, -.023, .045, height - base, .24, false);
  box(b, '#dfddd3', half - bayWidth / 2, height + .039, -.066, bayWidth + .028, .087, .231, false);

  const officeLights = lamps.circuit('ivy-ground-floor', 'office');
  const clearGlass = translucentGlass(glass, .17);
  buildOfficeInterior(b, officeLights, depth);
  const entryPanes = [[-2.33,1.21],[-.79,1.48],[.84,1.48],[2.43,1.43],[4.02,1.40],[5.14,.59]];
  let edge = frontEdge;
  for (const [i, [x, w]] of entryPanes.entries()) {
    const leftEdge = x - w / 2;
    box(b, '#77756b', (edge + leftEdge) / 2, 1.23, -.014, leftEdge - edge, 2.45, .228, false);
    edge = x + w / 2;
    pane(b, clearGlass[(i + 2) % 3], x, 1.225, .033, w, 1.91, { split: i % 2 === 0, sill: false });
    if (i === 1 || i === 4) box(b, '#a8a99d', x + .20, 1.100, -.034, .024, .247, .031, false);
  }
  box(b, '#77756b', (edge + half) / 2, 1.23, -.014, half - edge, 2.45, .228, false);
  for (const y of [.11, 2.317]) box(b, limestoneFoot, (frontEdge + half) / 2, y, -.025, half - frontEdge, .23, .25, false);
  const entry = lamps.circuit('ivy-entry', 'entry');
  for (const x of [-2.40, 2.64]) entry.sconce(b, x, 2.09, -.204, .140);
  box(b, '#74776d', -1.13, 2.370, -.265, 3.48, .11, .57, false);
  box(b, '#b9b8ad', -1.13, 2.445, -.257, 3.58, .045, .63, false);

  const alleyWall = groupAt(b, half, 0, depth / 2, -Math.PI / 2);
  const alleyWindows = rowsOfOfficeWindows(depth, floors);
  cladOfficeWall(alleyWall, depth, base, height, alleyWindows, windowGlass, 710);
  lightOfficeRows(alleyWall, alleyWindows, floorLights, 0);
  box(alleyWall, '#d7d5cb', 0, height + .029, .024, depth + .018, .078, .131, false);
  officeRibbon(alleyWall, clearGlass, 0, 1.335, -.021, depth - .16, 1.94, 8, 1);
  box(alleyWall, '#b4b2a8', 0, .20, -.018, depth, .34, .19, false);
  box(alleyWall, '#bec0b4', 0, 2.36, -.028, depth, .124, .16, false);
  officeWingAlongRightStreet(town, floors, windowGlass, floorLights);
  raisedBed(town, plants, right - 3.60, near - .08, 2.70, .48, 7, brick);
  rearOfficeTower(town, lamps, glass);
}

export function cafeFacade(town, lamps, plants, { cafeBrick, stone, glass }) {
  const { offset, upperWall, canopy } = cafeStorefrontShell;
  const entry = groupAt(town, 0, 0, frontZ + offset, Math.PI);
  const entrance = lamps.circuit('cafe-entry', 'entry');
  entry.scale.x = room.widthScale;
  box(entry, cafeBrick, ...upperWall.center, ...upperWall.size, false);
  box(entry, '#a18a70', 0, 10.79, -.36, 9.74, .145, .74, false);
  const yBase = 4.03;
  for (let row = 0; row < 7; row++) {
    const y = yBase + row * .962;
    officeRibbon(entry, glass, .59, y, -.681, 3.86, .936, 5, row % 3);
    if (row % 2 === 0) lamps.circuit('cafe-building-' + row).window(entry, .59 + (row % 3 - 1) * .772, y, -.711, .728, .895);
  }
  for (const x of [-1.38,2.56]) box(entry, '#6b5949', x, 7.13, -.692, .064, 7.08, .066, false);
  for (const [x,y] of [[-3.10,5.47],[-3.11,8.32],[3.61,5.01],[3.53,7.58],[3.51,10.1]]) {
    pane(entry, glass[0], x, y, -.660, .73, .99, { split: true });
  }
  box(entry, '#55463c', ...canopy.center, ...canopy.size, false);
  box(entry, '#58463b', .44, 3.571, -.735, 4.05, .733, .14, false);
  face(entry, textPanel('SWEET SCENTS', '#58463b', '#f4e0be', 158, 24), 1.12, 3.653, -.820, 2.54, .293);
  face(entry, textPanel('coffee & cake', '#58463b', '#efdcbd', 110, 20), 1.15, 3.427, -.820, 1.55, .14);
  const lobby = groupAt(entry, 5.45, 0, -.05);
  box(lobby, '#5b5347', 0,1.61,.57,1.45,3.18,1.2,false);
  box(lobby, cafeBrick, 0,3.68,.31,1.47,.97,.8,false);
  pane(lobby,glass[0],0,1.40,-.097,1.27,2.52,{split:true,sill:false});
  box(lobby,'#766451',0,2.323,-.143,1.32,.052,.043,false);
  box(lobby,'#cbc0a9',-.15,1.10,-.158,.023,.34,.028,false);
  box(lobby,'#bda78c',0,.104,-.21,1.48,.154,.511,false);
  box(entry, '#5a5146', 5.42,3.328,-.06,1.62,.251,.69,false);
  const nextShop=groupAt(entry,-6.02,0,.16);
  box(nextShop,'#d1c5af',0,1.57,.91,2.64,3.12,1.92,false);
  officeRibbon(nextShop,glass,0,1.47,-.10,2.52,2.29,2,1);
  box(nextShop,'#5b5246',0,2.78,-.150,2.64,.259,.614,false);
  box(nextShop,'#cbbda4',0,3.12,-.051,2.73,.18,.89,false);
  lamps.circuit('corner-shop').window(nextShop,.56,1.46,-.142,1.13,1.97);
  for (const x of [-4.41,4.41]) {
    box(entry, stone, x, 1.58, .023, .25, 3.14, .21, false);
    entrance.sconce(entry, x, 2.45, -.13, .036);
  }
  for (const [i, x, z] of [[0,4.41,6.97],[1,-4.30,8.46],[2,4.84,8.30],[3,.96,9.30],[4,1.51,9.13],[5,1.42,8.71]]) {
    const width = i < 3 ? .47 : .38;
    box(town, i < 3 ? '#c7bbaa' : '#a87b52', x, .168, z, width, .25, width, false);
    box(town, '#665641', x, .305, z, width * .85, .026, width * .87, false);
    plants.shrub(town, x, .304, z, width * 1.12, i < 3 ? .69 : .33, i);
  }
}

function fanUnit(parent, grille, x, y) {
  box(parent, '#bfb29d', x, y, -.142, .52, .36, .205, false);
  face(parent, grille, x, y, -.250, .44, .282);
  for (const dx of [-.176,.179]) box(parent, '#69615a', x + dx, y - .218, -.120, .043, .150, .222, false);
}

function fanTexture() {
  return mapped(canvasTexture(35, 24, ctx => {
    ctx.fillStyle = '#d4c9b4';
    ctx.fillRect(0, 0, 35, 24);
    for (let y = 3; y < 21; y++) for (let x = 6; x < 26; x++) {
      const distance = Math.hypot(x - 15, y - 12);
      if (distance >= 9) continue;
      ctx.fillStyle = distance > 7 || (x + y * 2) % 5 < 2 ? '#726d60' : '#a09d8e';
      ctx.fillRect(x, y, 1, 1);
    }
    ctx.fillStyle = '#9e8d73';
    ctx.fillRect(29, 6, 3, 2);
  }));
}

function brickLane(town, lamps, { brick, stone, glass }, grille) {
  for (const [x, z, width, levels, pitch] of [[-10.40,5.88,8.35,3,1.72],[-19.80,6.49,9.58,4,1.64],[-28.98,5.47,8.54,4,1.49]]) {
    const g = groupAt(town, x, 0, z, Math.PI);
    const height = levels * pitch + .70;
    box(g, brick, 0, height / 2, 2.78, width, height, 5.56, false);
    box(g, '#a39886', 0, .381, .069, width + .06, .75, .17, false);
    box(g, '#775346', 0, height + .11, 2.77, width + .29, .213, 5.85, false);
    box(g, brick, width * .22, height + .41, 3.36, width * .37, .55, 3.21, false);
    box(g, stone, 0, .813, -.05, width + .08, .080, .155, false);
    for (let row = 0; row < levels; row++) {
      const y = 1.22 + row * pitch;
      for (let column = 0; column < 5; column++) {
        const px = (column - 2) * width / 5;
        if (row === 0 && column === 2) continue;
        pane(g, glass[(column + row) % 2], px, y, -.040, column % 2 ? 1.11 : .90, .87, { split: true });
        box(g, '#d7b99c', px, y + .525, -.048, (column % 2 ? 1.11 : .90) + .15, .071, .098, false);
        if (row > 0 && (column + row * 2) % 4 === 0) fanUnit(g, grille, px + .25, y - .568);
        if ((2 * column + row) % 7 === 4) lamps.circuit('brick-' + x + '-' + row).window(g, px, y, -.095, .87, .73);
      }
    }
    pane(g, glass[0], -.04, 1.033, -.073, .89, 1.83, { split: true, sill: false });
    lamps.circuit('brick-' + x + '-entry').sconce(g, .69, 2.04, -.142, .041);
    rod(g, '#7d5746', [width*.40,.917,-.09],[width*.40,height-.38,-.09], .044, 6, false);
    rod(g, '#846458', [width*.40,height-.39,-.09],[width*.12,height-.39,-.09], .041, 6, false);
    const corner = groupAt(g,width/2+.012,0,2.73,-Math.PI/2);
    for(let row=0;row<levels;row++) for(const px of [-1.62,.41,1.91]){
      const y=1.22+row*pitch;
      pane(corner,glass[row%3],px,y,-.055,.91,.83,{split:true});
      if (row > 0 && px === .41) fanUnit(corner,grille,px,y-.57);
      if(row % 2 === 0 && px===-1.62) lamps.circuit('brick-return-'+x+'-'+row).window(corner,px,y,-.104,.82,.71);
    }
  }
  const sign = groupAt(town, -7.37, 0, 10.00, -.23);
  rod(sign, '#726e62', [0,.11,0],[0,2.57,0], .046, 6, false);
  box(sign, '#695142', -.375, 2.02, 0, .700, .913, .049, false);
  face(sign, textPanel('COFFEE', '#57463a', '#fae3b7', 66, 34), -.375, 2.025, -.032, .64, .66);
  box(town, '#c9b7a0', -6.12, .438, 8.34, .16, .88, 3.02, false);
  box(town, '#e1d0b8', -6.12, .888, 8.34, .21, .068, 3.11, false);
}

function balconyTower(town, lamps, { brick, glass }, grille) {
  const house = groupAt(town, 30.95, 0, 5.25, Math.PI);
  const floors = 8;
  const height = 13.28;
  const railGlass = tintGlass('#83abae', .55);
  const roundFrame = new THREE.TorusGeometry(.488,.035,5,16);
  box(house,'#66594f',0,height/2,4.22,1.19,height,7.06,false);
  for(const direction of [-1,1]){
    const wing=groupAt(house,direction*3.35,0,direction*.15);
    box(wing,brick,0,height/2,3.58,6.36,height,7.14,false);
    box(wing,'#bd8874',0,height/2,-.042,6.35,height,.175,false);
    const roof=addMesh(wing,new THREE.CylinderGeometry(.87,.87,1.16,12,1,false,Math.PI/2,Math.PI), '#a49b59',0,height+.095,1.49,false);
    roof.rotation.x=Math.PI/2;
    box(wing,'#787163',2.53,height+.442,2.40,.985,.76,2.12,false);
    pane(wing,glass[0],2.53,height+.385,1.307,.72,.43,{sill:false});
    box(wing,'#d7c7a9',-.05,height+.06,3.22,6.55,.16,7.70,false);
    for(let row=0;row<floors;row++){
      const y=1.34+row*1.52;
      box(wing,'#e5ccb1',0,y-.587,-.352,6.49,.145,.79,false);
      officeRibbon(wing,glass,-.17,y+.045,-.173,3.54,1.04,3,row%3);
      for(const x of [-2.46,2.48]){
        const glassCircle=cylinder(wing,'#4e6f73',x,y+.016,-.152,.485,.078,16,.485,false);
        glassCircle.rotation.x=Math.PI/2;
        addMesh(wing,roundFrame,'#dbc4a1',x,y+.016,-.202,false);
        box(wing,'#8e9280',x,y+.016,-.209,.026,.84,.019,false);
      }
      for(let i=0;i<4;i++){
        const x=(i-1.5)*1.54;
        face(wing,railGlass,x,y-.346,-.789,1.50,.392);
        box(wing,'#b9ab8e',x+.756,y-.345,-.806,.043,.44,.04,false);
      }
      box(wing,'#cfbd9e',0,y-.123,-.804,6.35,.044,.057,false);
      if(row%2===0) fanUnit(wing,grille,-1.68,y-.342);
      if(row%3!==1) lamps.circuit('apartments-'+direction+'-'+row).window(wing, -.17+(row%3-1)*1.18, y+.045,-.206,1.116,.99);
    }
  }
}

function distantFacade(seed, palette, floors, columns) {
  return mapped(canvasTexture(columns * 16, floors * 13 + 5, ctx => {
    ctx.fillStyle = palette[0];
    ctx.fillRect(0, 0, columns * 16, floors * 13 + 5);
    for (let y = 0; y < floors; y++) for (let x = 0; x < columns; x++) {
      const u = x * 16 + 2;
      const v = 3 + y * 13;
      const tone = (x * 3 + y + seed) % palette.length;
      ctx.fillStyle = palette[1];
      ctx.fillRect(u, v, 12, 8);
      ctx.fillStyle = palette[tone < 2 ? 2 : tone];
      ctx.fillRect(u + 1, v + 1, 10, 6);
      ctx.fillStyle = palette[0];
      ctx.fillRect(u + 7, v + 1, 1, 6);
      ctx.fillRect(u - 2, v + 10, 16, 1);
    }
  }));
}

export function surroundingBlocks(town, lamps, plants, materials) {
  const grille = fanTexture();
  brickLane(town, lamps, materials, grille);
  balconyTower(town, lamps, materials, grille);
  const { stone, brick, glass } = materials;
  const warm = distantFacade(22, ['#b8a48b','#776b60','#576964','#758a83','#909b8b','#627a79'], 6, 6);
  const cool = distantFacade(13, ['#b7b8a8','#756f61','#627873','#738d8d','#7f9694'], 7, 6);
  const cream = distantFacade(16, ['#c0b6a3','#897f73','#6f8382','#879797','#97aaa3'], 8, 6);
  surface(town, '#54514e', 0, -.058, 78.4, 33, 15.2);
  for (const [x,z,w,h,d,material,yaw] of [
    [12.17,58.74,6.23,10.19,5.0,cool],
    [13.31,67.8,6.61,10.44,6.45,warm], [-13.52,64.61,6.32,10.18,5.55,cream],
    [-22.65,36.9,7.95,10.23,8.74,cool],[-35.8,34.7,9.15,11.32,8.1,warm],
    [45.5,20.26,8.1,12.67,8.2,cream],
    [48.7,5.80,7.30,7.36,6.6,warm,Math.PI],[55.75,10.45,6.78,8.72,5.83,cool,Math.PI/2],
    [57.3,17.17,8.78,9.71,6.7,cream,Math.PI/2],[-45.2,6.84,7.63,9.34,7.46,warm,Math.PI],
    [-53.4,13.63,6.68,7.85,5.7,cool,-Math.PI/2]
  ]) {
    const g = groupAt(town, x, 0, z, yaw);
    box(g, '#a79c87', 0, h/2, 0, w, h, d, false);
    face(g, material, 0, h/2, -d/2-.007, w, h);
    face(g, material, -w/2-.007, h/2, 0, d, h, Math.PI/2);
    face(g, material, w/2+.007, h/2, 0, d, h, -Math.PI/2);
    box(g, '#c7bda7', 0, h, 0, w+.17, .13, d+.19, false);
    const heightPixels = material.map.image.height;
    const rows = (heightPixels - 5) / 13;
    for (const [index, column] of [1, 3, 4].entries()) {
      const row = rows - 2 - index;
      const windowX = (.5 - (column * 16 + 8) / 96) * w;
      const windowY = (1 - (row * 13 + 7) / heightPixels) * h;
      lamps.circuit('lane-' + x + '-' + index).window(g, windowX, windowY, -d/2-.022,
        w * .126, h * 7.8 / heightPixels, index === 1);
    }
  }
  const neighbor = groupAt(town, 15.2, 0, 6.09, Math.PI);
  box(neighbor, stone, 0, 1.36, 0, 7.91, 2.72, 5.76, false);
  box(neighbor, '#e1cdb2', -.45, 2.79, -.06, 8.13, .235, 5.96, false);
  officeRibbon(neighbor,glass,-.064,1.27,-2.927,7.39,1.66,5,0);
  for(const x of [-1.50,1.46]) lamps.circuit('lane-142').window(neighbor,x,1.27,-2.962,1.33,1.55);
  lamps.circuit('lane-shelter').ceiling(neighbor, -.29, 2.64, -2.95, .126, .72);
  box(town, stone, 13.46, .56, 9.69, 5.25, 1.09, .314, false);
  box(town, '#e7d2b8', 13.43, 1.145, 9.69, 5.37, .090, .439, false);
  raisedBed(town, plants, 14.00, 9.41, 4.08, .63, 6, brick);
  face(town, textPanel('142', '#49645a', '#ecddc4', 32, 20), 11.49, .81, 9.86, .335, .202, 0);
  box(town,stone,16.10,.564,8.41,.23,1.09,2.62,false);
  box(town,'#e7d1b2',16.11,1.137,8.44,.33,.075,2.77,false);
  plants.tree(town,51.64,.105,15.96,5.02,22);
  plants.tree(town,51.07,.105,10.21,4.51,77);
}
