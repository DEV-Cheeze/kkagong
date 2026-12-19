import * as THREE from './vendor/three.module.min.js';
import { addMesh, box, cylinder, groupAt, rod } from './cafe-map.js';
import { cladOfficeWall, frontAlley, pane, tiledTowerSite } from './street-architecture.js';
import { face, paving, reflectedGlass, surface } from './street-materials.js';
import { parkingSite } from './street-parking.js';

const paleStone = ['#c4bdb0', '#e6e0d5', '#dedad1', '#e2ddd2', '#e5dfd7'];
const grayStone = ['#b5b6aa', '#d5d5c9', '#cccec3', '#d4d4c9', '#c6c9bf'];

function parkingRearBuilding(town, lamps, glass) {
  const width = 5.06;
  const depth = 8.36;
  const height = 5.12;
  const building = groupAt(town, frontAlley.leftCurbX + 5.08, 0, parkingSite.backZ + 6.15);
  box(building, '#c9c9bb', .12, height / 2, (depth + .30) / 2, width - .24, height, depth - .30, false);
  const facade = [
    { x: -.81, y: 1.32, w: 1.31, h: 2.22, panes: 2 },
    { x: 1.01, y: 1.68, w: 1.77, h: 1.30, panes: 2 },
    { x: 0, y: 3.68, w: 4.05, h: 1.05, panes: 5 }
  ];
  cladOfficeWall(building, width, .12, height, facade, glass, 9054, grayStone);
  const side = groupAt(building, -width / 2, 0, depth / 2, Math.PI / 2);
  const windows = [1.68, 3.68].flatMap(y => [-2.55, -.04, 2.45].map(x => ({
    x, y, w: 1.93, h: y > 3 ? 1.05 : 1.30, panes: 2
  })));
  cladOfficeWall(side, depth, .12, height, windows, glass, 9056, grayStone);
  box(side, '#c4c3b4', 0, .36, -.014, depth, .48, .09, false);
  box(side, '#b5b6a8', 0, 2.64, -.064, depth, .085, .19, false);
  box(building, '#cacbc1', 0, height + .03, depth / 2, width + .18, .10, depth + .19, false);
  box(building, '#afb3a8', 1.07, height + .22, depth * .58, 2.83, .37, 4.11, false);
  lamps.circuit('garage-neighbor', 'office').window(side, -.53, 3.68, .135, .86, .89, true);
}

function stoneOfficeAlongAlley(town, lamps, glass) {
  const x = tiledTowerSite.right - .66;
  const near = tiledTowerSite.frontZ + tiledTowerSite.depth - .07;
  const far = frontAlley.junctionNearZ - 1.36;
  const length = far - near;
  const height = 8.87;
  const facade = groupAt(town, x, 0, (near + far) / 2, -Math.PI / 2);
  const entryX = length * .34;
  const tallWindows = [-.34, -.113, .113, .34].map((portion, i) => ({
    x: portion * length, y: i === 3 ? 2.40 : 2.79, w: i === 3 ? 2.18 : 2.61, h: i === 3 ? 3.24 : 3.97, panes: 3
  }));
  const topWindows = [5.67, 7.36].flatMap(y => [-.39, -.195, 0, .195, .39].map(portion => ({
    x: portion * length, y, w: 2.13, h: .69, panes: 2
  })));
  box(facade, '#d9ceba', 0, height / 2, 3.27, length, height, 6.00, false);
  cladOfficeWall(facade, length, .13, height, tallWindows.concat(topWindows), glass, 1142, paleStone);
  box(facade, '#bdb4a2', 0, .39, .047, length, .52, .11, false);
  for (const [y, ledge] of [[4.89, .31], [5.10, .22], [6.50, .24], [8.24, .25], [8.85, .25]]) {
    box(facade, '#dad1bd', 0, y, .026, length + .055, .10, ledge, false);
  }
  for (const { x: px, y, w } of tallWindows.slice(0, -1)) {
    box(facade, '#5c6059', px, y - .64, .112, w - .04, .069, .066, false);
    box(facade, '#72736a', px, y + .70, .112, w - .04, .041, .063, false);
  }
  box(facade, '#d8c8aa', entryX, 4.22, -.326, 3.03, .59, .69, false);
  box(facade, '#bdb39f', entryX, .25, -.319, 2.93, .26, .69, false);
  for (const dx of [-1.45, 1.45]) box(facade, '#dfd2b8', entryX + dx, 2.21, -.277, .30, 3.74, .61, false);
  lamps.circuit('alley-stone-office', 'entry').ceiling(facade, entryX, 3.90, -.365, .125, .45);

  const end = groupAt(town, x - 3.13, 0, far + .069, Math.PI);
  box(end, '#dbd4c5', 0, height / 2, .016, 6.25, height, .11, false);
  for (const y of [2.74, 5.63, 7.31]) {
    for (const px of [-1.36, 1.50]) pane(end, glass[0], px, y, -.064, 1.95, y < 3 ? 2.90 : .66, { split: true, sill: false });
  }
}

function ribbonOffice(parent, lamps, glass) {
  const office = groupAt(parent, -5.40, 0, frontAlley.junctionFarZ + .77);
  const width = 8.36;
  const height = 10.84;
  const depth = 7.35;
  const bands = [3.63, 5.59, 7.48, 9.38].map((y, level) => ({
    x: .04, y, w: 5.83, h: level > 1 ? .74 : .86, panes: 4,
    glazing: level > 1 ? glass.slice(0, 2) : [glass[2], glass[2], glass[0]]
  }));
  box(office, '#d2ccc2', -.11, height / 2, (depth + .30) / 2, width - .22, height, depth - .30, false);
  cladOfficeWall(office, width, 2.66, height, bands, glass, 761, paleStone);
  const returnWall = groupAt(office, width / 2, 0, depth / 2, -Math.PI / 2);
  cladOfficeWall(returnWall, depth, .14, height, bands.map(band => ({
    ...band, x: -.55, w: 4.86, panes: 3
  })), glass, 762, paleStone);
  box(office, '#6d7167', 0, height + .065, depth / 2, width + .098, .13, depth + .13, false);
  box(office, '#b4b4a7', -2.12, height + .32, 4.85, 2.85, .44, 2.46, false);
  const plinth = paving(783, ['#484f4d', '#646968', '#737673', '#777871', '#5c605b'], 7, 18, 14, 3, false);
  box(office, '#525654', 0, 1.385, .15, width, 2.55, .30, false);
  face(office, plinth, 0, 1.385, -.008, width, 2.55);
  const doorX = 1.47;
  pane(office, glass[2], doorX, 1.248, -.048, 1.19, 1.97, { sill: false });
  for (const dx of [-.67, .67]) {
    box(office, '#e2e0cf', doorX + dx, 1.19, -.14, .056, 2.03, .20, false);
    rod(office, '#e2e0cf', [doorX + dx, 2.20, -.25], [doorX, 2.49, -.25], .037, 5, false);
  }
  addMesh(office, new THREE.TorusGeometry(.325, .032, 4, 16), '#c8af71', doorX, 1.32, -.141, false);
  box(office, '#bab6a6', doorX, .125, -.23, 1.50, .125, .54, false);
  lamps.circuit('junction-shop', 'entry').window(office, doorX, 1.37, -.104, 1.10, 1.60, true);
  for (const [row, x] of [[0, -2.08], [2, .72], [3, -.72]]) {
    lamps.circuit('junction-office-floor-' + row).window(office, x, bands[row].y, .135, 1.33, bands[row].h - .09, true);
  }
}

function brickApartments(town, lamps, glass) {
  const house = groupAt(town, .25, 0, frontAlley.junctionFarZ + 4.78);
  const width = 4.36;
  const height = 10.17;
  const depth = 4.98;
  const brick = paving(512, ['#997764', '#bd8f78', '#b78b79', '#c09381', '#b48671'], 19, 41, 6, 3);
  box(house, brick, 0, height / 2, depth / 2 + .19, width, height, depth, false);
  for (const x of [-width / 2 + .15, .61, width / 2 - .12]) {
    box(house, '#b2a398', x, height / 2, -.008, .24, height, .41, false);
  }
  for (let floor = 0; floor < 5; floor++) {
    const y = 1.62 + floor * 1.91;
    box(house, '#c9b7a5', 0, y - .64, -.37, width + .033, .135, .88, false);
    pane(house, glass[floor % 2], -.81, y, .032, 2.56, 1.25, { split: true, sill: false });
    pane(house, glass[2], 1.35, y, -.028, 1.02, .97, { split: true, sill: false });
    for (const x of [-2.02, -1.12, -.25, .56]) box(house, '#7e817a', x, y - .39, -.784, .032, .44, .063, false);
    box(house, floor % 2 ? '#a8aaa0' : '#bebdb1', -.72, y - .34, -.756, 2.61, .30, .052, false);
    box(house, '#8a8e85', -.72, y - .15, -.785, 2.74, .034, .061, false);
    if (floor % 2) lamps.circuit('junction-apartment-' + floor).window(house, -.42, y, -.012, 1.14, 1.15);
  }
  box(house, '#a28d7f', 0, height, depth / 2, width + .20, .18, depth + .34, false);
  box(house, '#b18a76', -.91, height + .28, depth * .61, 2.06, .48, 2.23, false);
  const neighbor = groupAt(town, 2.95, 0, 70.88);
  box(neighbor, '#b78777', 0, 3.74, 2.14, 3.71, 7.48, 4.34, false);
  box(neighbor, '#967369', 0, 7.50, 2.11, 3.87, .26, 4.50, false);
  for (const y of [1.42, 3.11, 4.73, 6.34]) {
    for (const x of [-1.08, .81]) pane(neighbor, glass[2], x, y, -.034, .79, .80, { sill: false });
  }
}

function archedBuilding(town, lamps, glass) {
  const house = groupAt(town, 3.88, 0, frontAlley.junctionFarZ + 1.21);
  const width = 4.48;
  const height = 11.88;
  const depth = 5.64;
  const arch = new THREE.Path();
  const radius = 1.08;
  arch.moveTo(-radius, 7.52);
  arch.lineTo(radius, 7.52);
  for (let step = 0; step <= 10; step++) {
    const angle = step * Math.PI / 10;
    arch.lineTo(radius * Math.cos(angle), 9.98 + 1.19 * Math.sin(angle));
  }
  arch.closePath();
  const shell = new THREE.Shape([
    new THREE.Vector2(-width / 2, 7.04), new THREE.Vector2(width / 2, 7.04),
    new THREE.Vector2(width / 2, height), new THREE.Vector2(-width / 2, height)
  ]);
  shell.holes.push(arch);
  const opening = addMesh(house, new THREE.ExtrudeGeometry(shell, { depth: .42, bevelEnabled: false }), '#e8e6dd', 0, 0, .42, false);
  opening.rotation.y = Math.PI;
  box(house, '#dedbd0', 0, 3.52, depth / 2, width, 7.04, depth, false);
  box(house, '#a7aa9c', 0, (7.04 + height) / 2, (depth + .90) / 2, width, height - 7.04, depth - .90, false);
  box(house, '#e0ded5', 0, height - .002, depth / 2, width + .10, .13, depth + .18, false);
  pane(house, glass[2], 0, 9.30, .64, 2.20, 2.83, { split: true, sill: false });
  box(house, '#dedcd0', 0, 7.61, .27, 2.27, .18, .54, false);
  box(house, '#656d66', 0, 8.27, .07, 2.08, .048, .075, false);
  for (const x of [-.84, -.29, .29, .84]) box(house, '#747b6e', x, 7.97, .08, .028, .60, .033, false);
  for (const y of [2.18, 4.18, 6.11]) {
    pane(house, glass[2], .90, y, -.045, 1.18, .99, { split: true });
  }
  box(house, '#bebcaf', 0, .37, -.016, width, .48, .10, false);
  pane(house, glass[0], -.78, 1.26, -.085, 1.43, 2.20, { split: true, sill: false });
  box(house, '#d1cfc0', -.78, 2.47, -.185, 1.83, .13, .39, false);
  box(house, '#c7c3b5', -.78, .090, -.15, 1.63, .15, .34, false);
  lamps.circuit('arched-building-entry', 'entry').window(house, -.97, 1.34, -.124, .59, 1.91, true);
  box(house, '#eee8df', -1.62, height + .14, depth * .48, .97, .32, 3.05, false);

  const rear = groupAt(house, 2.43, 0, 4.08);
  const rearWidth = 4.10;
  const rearHeight = 15.02;
  const rearDepth = 5.46;
  const upperWindows = [5.31, 7.57, 9.82, 12.06, 13.93].map((y, row) => ({
    x: -.18, y, w: row === 4 ? 2.42 : 2.97, h: .94, panes: 3
  }));
  box(rear, '#babdb2', .12, rearHeight / 2, (rearDepth + .30) / 2, rearWidth - .24, rearHeight, rearDepth - .30, false);
  cladOfficeWall(rear, rearWidth, .12, rearHeight, upperWindows, glass, 9069, grayStone);
  const side = groupAt(rear, -rearWidth / 2, 0, rearDepth / 2, Math.PI / 2);
  cladOfficeWall(side, rearDepth, .12, rearHeight, upperWindows.map(opening => ({
    ...opening, x: .38, w: 3.21
  })), glass, 9072, grayStone);
  box(rear, '#c3c5ba', 0, rearHeight + .04, rearDepth / 2, rearWidth + .16, .12, rearDepth + .18, false);
  box(rear, '#b8baad', .59, rearHeight + .29, rearDepth * .68, 1.28, .40, 2.31, false);
  lamps.circuit('arched-rear-office').window(rear, -.17, 12.06, .135, .89, .81, true);
}

function junctionPlanting(town, plants, glass) {
  const endZ = frontAlley.junctionNearZ - 1.34;
  const startZ = parkingSite.backZ - .10;
  const length = endZ - startZ;
  const x = frontAlley.leftCurbX + 1.59;
  const retaining = paving(961, paleStone, 1, 22, 8, 13, false);
  box(town, '#c1b9ab', x + 1.03, .31, (startZ + endZ) / 2, 2.44, .68, length, false);
  face(town, retaining, x - .197, .34, (startZ + endZ) / 2, length, .66, Math.PI / 2);
  box(town, '#dbd3c4', x - .13, .65, (startZ + endZ) / 2, .22, .065, length + .03, false);
  for (let i = 0; i < 19; i++) {
    plants.shrub(town, x + .38 + (i % 3) * .13, .63, startZ + (.4 + i) * length / 19, 1.24, .67 + .15 * (i % 3), i + 14);
  }
  for (const [dx, z, height, seed] of [[2.1, 40.60, 5.85, 74], [1.08, 45.90, 5.16, 32], [1.30, 51.30, 6.27, 17]]) {
    plants.tree(town, x + dx, .54, z, height, seed);
  }
  const canopy = groupAt(town, x + 1.43, .67, 46.84);
  const roof = box(canopy, '#9aafa3', 0, 1.61, 0, 2.55, .074, 5.91, false);
  roof.rotation.z = .23;
  for (const z of [-2.77, -.94, .94, 2.77]) {
    rod(canopy, '#b3c3ad', [-1.16, 0, z], [-1.16, 1.33, z], .043, 5, false);
    rod(canopy, '#cfdbca', [-1.22, 1.36, z], [1.23, 1.93, z], .034, 5, false);
  }
  const yard = frontAlley.junctionFarZ;
  surface(town, '#71958a', .51, .016, yard + 2.70, 3.00, 5.43);
  box(town, '#9eae9c', 1.20, .86, yard + .74, 1.06, 1.72, 1.24, false);
  face(town, glass[0], 1.20, 1.04, yard + .113, .86, 1.21);
  box(town, '#82988a', 1.20, 1.74, yard + .74, 1.16, .088, 1.32, false);
  box(town, '#cfd0be', 2.12, .79, yard + .76, .66, 1.55, 1.21, false);
  plants.shrub(town, -5.71, .13, endZ, 1.40, 1.03, 2);
  plants.tree(town, -5.73, .17, yard + .40, 2.95, 16);
}

export function buildFrontAlley(town, lamps, plants, { glass }) {
  const ribbonGlass = [
    reflectedGlass(411, ['#52686a', '#8eafab', '#435350', '#526665', '#a4bcb5']),
    reflectedGlass(415, ['#658b8b', '#a3c6c3', '#506e6e', '#688283', '#c1d3c7']),
    glass[0]
  ];
  parkingRearBuilding(town, lamps, glass);
  stoneOfficeAlongAlley(town, lamps, glass);
  ribbonOffice(town, lamps, ribbonGlass);
  brickApartments(town, lamps, glass);
  archedBuilding(town, lamps, glass);
  junctionPlanting(town, plants, ribbonGlass);
  const postZ = frontAlley.junctionNearZ - 1.01;
  const postX = frontAlley.rightCurbX - .36;
  rod(town, '#828a82', [postX, .12, postZ], [postX, 2.92, postZ], .037, 6, false);
  const sign = cylinder(town, '#597987', postX, 2.62, postZ - .023, .182, .039, 12, .182, false);
  sign.rotation.x = Math.PI / 2;
  face(town, '#e3e4d9', postX, 2.62, postZ - .048, .206, .033);
}
