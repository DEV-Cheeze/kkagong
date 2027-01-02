import { groupAt } from './scene-mesh.js';
import { cafeTableCenters, room } from './cafe-lighting.js';
import { bench } from './furniture/cafe-bench.js';
import { chair } from './furniture/cafe-chair.js';
import { buildCounterFloorPlant } from './furniture/cafe-counter-floor-plant.js';
import { buildWallTerracottaPlant } from './furniture/cafe-wall-terracotta-plant.js';
import { buildWallUprightPlant } from './furniture/cafe-wall-upright-plant.js';
import { buildWindowAlocasia } from './furniture/cafe-window-alocasia.js';
import { buildWindowMonstera } from './furniture/cafe-window-monstera.js';
import { buildWindowOliveTree } from './furniture/cafe-window-olive-tree.js';
import { buildRoundTable } from './furniture/cafe-round-table.js';
import { buildRectangularTable } from './furniture/cafe-rectangular-table.js';
import { shadeCafePlant } from './cafe-plant-shadows.js';

function placeTable(parent, x, z, { radius, depth, straightLength = 0 }) {
  const g = groupAt(parent, x, 0, z);
  const topY = .943;
  const topThickness = depth ? .020 : .024;
  if (depth) buildRectangularTable(g, radius, depth, topY, topThickness);
  else buildRoundTable(g, radius, topY, topThickness, straightLength);
  const diameter = 2 * (radius - .023) * room.widthScale;
  const surfaceSize = depth ? [(radius - .012) * room.widthScale, depth - .014] : [diameter, diameter + straightLength];
  return {
    x: x * room.widthScale, y: topY + topThickness / 2, z,
    radius: depth ? radius / 2 : radius * room.widthScale, depth, straightLength, surfaceSize
  };
}

export function buildCafeSeating(parent) {
  const seats = [];
  const east = -Math.PI / 2;
  const west = Math.PI / 2;
  const [windowX, windowZ] = cafeTableCenters.window;
  const [wallX, wallZ] = cafeTableCenters.wall;
  const [rightX, rightZ] = cafeTableCenters.right;
  const rightFrontZ = rightZ + 1.80;
  const rightTableRadius = .76;
  const benchX = room.halfWidth - .57;
  const rightChairX = 2 * rightX - benchX;
  const rightBench = { numberSingleSeat: true };
  const windowBenchLength = 1.76;
  const windowSeatOffset = windowBenchLength / 4;
  const windowChairX = windowX + 1.08;

  const benchEntries = [
    ['window', 'window-bench', '창가 벤치', -benchX, windowZ, windowBenchLength, { firstSeat: 2 }],
    ['wall', 'lower-bench', '왼쪽 테이블 벤치', -benchX, wallZ, .86],
    ['long', 'counter-bench', '카운터 옆 벤치', benchX, cafeTableCenters.long[1], 1.76],
    ['right', 'right-bench', '오른쪽 벽 벤치', benchX, rightZ, .98, rightBench]
  ];

  function addChair(tabletop, [id, name, x, z, heading, tan = (seats.length + 1) % 4 < 2]) {
    const seat = { id, name, x, z, heading, height: .58, kind: 'chair', tabletop };
    seats.push(seat);
    chair(parent, seat, tan);
  }

  const tabletops = new Map();
  for (const conf of [
    { id: 'window', radius: .73, straightLength: .72, chairs: [
      ['window-a', '창가 A', windowChairX, windowZ - windowSeatOffset, east],
      ['window-b', '창가 B', windowChairX, windowZ + windowSeatOffset, east]
    ] },
    { id: 'wall', radius: .70, chairs: [['wall-a', '왼쪽 벽 A', 2 * wallX + benchX, wallZ, east]] },
    { id: 'counter', radius: .58, chairs: [['counter-a', '카운터 앞 A', -3.42, -3.63, 0], ['counter-b', '카운터 앞 B', -3.42, -1.86, Math.PI]] },
    { id: 'long', radius: 1.27, depth: 1.93, chairs: [['long-a', '긴 테이블 A', 2.03, -2.66, west], ['long-b', '긴 테이블 B', 2.03, -1.78, west]] },
    { id: 'right', radius: rightTableRadius, chairs: [['right-a', '오른쪽 벽 A', rightChairX, rightZ, west]] },
    { id: 'entry', radius: .55, chairs: [['entry-a', '입구 A', -1.00, 5.10, west, false], ['entry-b', '입구 B', .74, 5.10, east]] }
  ]) {
    const [x, z] = cafeTableCenters[conf.id];
    const tabletop = placeTable(parent, x, z, conf);
    tabletops.set(conf.id, tabletop);
    for (const entry of conf.chairs) addChair(tabletop, entry);
  }
  for (const [tableId, ...entry] of benchEntries) {
    for (const seat of bench(parent, ...entry)) seats.push({ ...seat, tabletop: tabletops.get(tableId) });
  }

  // Keep the last two positions aligned with the server's seat indices.
  const rightFrontTable = placeTable(parent, rightX, rightFrontZ, { radius: rightTableRadius });
  addChair(rightFrontTable, ['right-b', '오른쪽 벽 B', rightChairX, rightFrontZ, west, true]);
  for (const seat of bench(parent, 'right-front-bench', '오른쪽 벽 벤치', benchX, rightFrontZ, .98,
    { ...rightBench, firstSeat: 2 })) {
    seats.push({ ...seat, tabletop: rightFrontTable });
  }

  for (const [build, x, z, yaw] of [
    [buildCounterFloorPlant, 4.09, -3.81, -Math.PI / 2], [buildWallUprightPlant, 4.06, .08, -Math.PI / 2],
    [buildWallTerracottaPlant, -4.10, 1.31, Math.PI / 2], [buildWindowMonstera, -2.05, 5.68, -.10],
    [buildWindowOliveTree, -3.19, 5.70, .16], [buildWindowAlocasia, -4.07, 5.59, -.13]
  ]) {
    const plant = groupAt(parent, x, .005, z, yaw);
    build(plant);
    shadeCafePlant(plant);
  }
  return seats;
}
