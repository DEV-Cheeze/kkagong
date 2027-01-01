import { groupAt } from './scene-mesh.js';
import { cafeTableCenters, room } from './cafe-lighting.js';
import { bench } from './furniture/cafe-bench.js';
import { chair } from './furniture/cafe-chair.js';
import { buildPlant } from './furniture/cafe-potted-plant.js';
import { buildRoundTable } from './furniture/cafe-round-table.js';
import { buildRectangularTable } from './furniture/cafe-rectangular-table.js';

function placeTable(parent, x, z, radius, depth) {
  const g = groupAt(parent, x, 0, z);
  const topY = .943;
  const topThickness = depth ? .020 : .024;
  if (depth) buildRectangularTable(g, radius, depth, topY, topThickness);
  else buildRoundTable(g, radius, topY, topThickness);
  const diameter = 2 * (radius - .023) * room.widthScale;
  const surfaceSize = depth ? [(radius - .012) * room.widthScale, depth - .014] : [diameter, diameter];
  return { x: x * room.widthScale, y: topY + topThickness / 2, z, radius: depth ? radius / 2 : radius * room.widthScale, depth, surfaceSize };
}

export function buildCafeSeating(parent, leafMaterials) {
  const seats = [];
  const east = -Math.PI / 2;
  const west = Math.PI / 2;
  const [rightX, rightZ] = cafeTableCenters.right;
  const rightFrontZ = rightZ + 1.80;
  const rightBenchX = 4.20;
  const rightChairX = 2 * rightX - rightBenchX;

  const benchEntries = [
    ['window', 'window-bench', '창가 벤치', -4.20, 3.06, 1.76],
    ['wall', 'lower-bench', '왼쪽 테이블 벤치', -4.20, -.60, .86],
    ['long', 'counter-bench', '카운터 옆 벤치', 4.20, -2.35, 1.76],
    ['right', 'right-bench', '오른쪽 벽 벤치', rightBenchX, rightZ, .98]
  ];

  const tabletops = new Map();
  for (const conf of [
    { id: 'window', radius: .73, chairs: [['window-a', '창가 A', -2.75, 1.86, -.19], ['window-b', '창가 B', -2.96, 4.02, Math.PI]] },
    { id: 'wall', radius: .70, chairs: [['wall-a', '왼쪽 벽 A', -1.99, -.71, east]] },
    { id: 'counter', radius: .58, chairs: [['counter-a', '카운터 앞 A', -3.42, -3.63, 0], ['counter-b', '카운터 앞 B', -3.42, -1.86, Math.PI]] },
    { id: 'long', radius: 1.27, depth: 1.93, chairs: [['long-a', '긴 테이블 A', 2.03, -2.66, west], ['long-b', '긴 테이블 B', 2.03, -1.78, west]] },
    { id: 'right', radius: .76, chairs: [['right-a', '오른쪽 벽 A', rightChairX, rightZ, west]] },
    { id: 'entry', radius: .55, chairs: [['entry-a', '입구 A', -1.00, 5.10, west], ['entry-b', '입구 B', .74, 5.10, east]] }
  ]) {
    const [x, z] = cafeTableCenters[conf.id];
    const tabletop = placeTable(parent, x, z, conf.radius, conf.depth);
    tabletops.set(conf.id, tabletop);
    for (const [id, name, x, z, heading] of conf.chairs) {
      const seat = { id, name, x, z, heading, height: .58, kind: 'chair', tabletop };
      seats.push(seat);
      chair(parent, seat, (seats.length % 4) < 2);
    }
  }
  for (const [tableId, ...entry] of benchEntries) {
    for (const seat of bench(parent, ...entry)) seats.push({ ...seat, tabletop: tabletops.get(tableId) });
  }

  const rightFrontTable = placeTable(parent, rightX, rightFrontZ, .76);
  const rightFrontChair = {
    id: 'right-b', name: '오른쪽 벽 B', x: rightChairX, z: rightFrontZ,
    heading: west, height: .58, kind: 'chair', tabletop: rightFrontTable
  };
  seats.push(rightFrontChair);
  chair(parent, rightFrontChair, true);
  for (const seat of bench(parent, 'right-front-bench', '오른쪽 벽 벤치', rightBenchX, rightFrontZ, .98)) {
    seats.push({ ...seat, tabletop: rightFrontTable });
  }

  for (const [seed, x, z, size, pot] of [
    [251, -4.10, 5.08, 1.14, '#a18973'],
    [842, -4.10, 1.31, .85, '#99836e'],
    [486, 4.06, .08, 1.21, '#9a8570'],
    [951, 4.09, -3.94, .91, '#987b60'],
    [246, 4.10, 4.89, .95, '#a18e77']
  ]) {
    buildPlant(parent, leafMaterials, seed, x, z, size, pot);
  }
  return seats;
}
