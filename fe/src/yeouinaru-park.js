import * as THREE from './vendor/three.module.min.js';
import { addMesh, box, groupAt, randomFrom } from './cafe-map.js';
import { polygonOnFloor, surface } from './street-materials.js';

// Park outlines and waterways © OpenStreetMap contributors, ODbL. https://www.openstreetmap.org/copyright
// Points run along the bank and inward from the existing shore, in scene units.
const lawns = [
  [[-6.74, 1.76], [-4.78, 1.83], [-2.52, 1.93], [-0.08, 2.02], [2.72, 2.12], [4.31, 2.13], [5.02, 2.12], [4.81, 2.54], [3.88, 4.45], [2.78, 6.37], [1.15, 6.3], [-0.94, 6.03], [-2.7, 5.63], [-3.49, 5.36], [-6.9, 4], [-7.78, 3.66]],
  [[7.91, 2.04], [9.37, 1.99], [9.97, 1.16], [8.75, 1.16], [8.48, 1.59], [8.17, 1.6]],
  [[7.2, 6.11], [9.25, 3.11], [10.21, 3.03], [11.46, 2.88], [13.56, 2.7], [12.28, 5.35], [10.2, 5.7], [8.48, 6.11], [7.08, 6.42]],
  [[13.88, 2.67], [12.65, 5.24], [14.45, 5.04], [15.74, 4.97], [17.19, 5], [19.37, 2.35], [18.05, 2.38], [17.15, 2.43], [16.21, 2.53], [15.16, 2.65]],
  [[17.42, 5.04], [19.09, 5.18], [20.36, 5.42], [21.57, 5.71], [23.52, 5.29], [25.41, 2.74], [23.11, 2.52], [22.06, 2.4], [21.13, 2.37], [19.71, 2.3]],
  [[29.67, 4.91], [31.15, 1.9], [32.52, 1.91], [34.74, 2.11], [36, 2.05], [36.9, 1.99], [36.12, 3.54], [35.35, 5.44], [34.17, 5.2], [32.21, 4.98], [30.47, 4.87]],
];

const treeRows = [
  [[8.18, 6.49], [9.67, 6.2], [11.33, 5.86], [11.94, 5.75]],
  [[12.57, 5.6], [13.84, 5.46], [14.88, 5.39], [16.32, 5.33]],
  [[17.29, 5.39], [18.2, 5.44], [19.22, 5.61], [20.26, 5.83], [21.14, 6.02], [22.23, 6.29]],
  [[23.08, 6.43], [24.24, 6.55], [25.35, 6.67], [26.58, 6.72]],
  [[27.8, 6.7], [28.87, 6.63], [30.66, 6.42], [32.81, 6.07], [34.05, 5.92], [35, 5.91]],
  [[34.2, 7.73], [26.94, 8.36]],
  [[26.38, 8.43], [25.34, 8.56]],
  [[21.99, 8.77], [24.97, 8.69]],
  [[21.09, 8.82], [14.45, 9.04]],
];

const cycleway = [
  [[-9.91, 3.62], [-8.45, 4.07], [-8.16, 4.14], [-6.75, 4.71], [-5.79, 5.1], [-4.59, 5.59], [-3.94, 5.85], [-3.34, 6.02], [-2.44, 6.25], [-1.44, 6.48], [-1.15, 6.52], [-0, 6.65], [1.09, 6.76], [2.13, 6.85], [3.44, 6.89], [3.65, 6.89], [3.89, 6.89], [5.05, 6.85], [5.6, 6.79], [6.54, 6.61]],
  [[6.54, 6.61], [7.52, 6.41], [9.02, 6.09], [9.98, 5.88], [11.19, 5.64], [11.77, 5.54], [12.43, 5.44], [13.09, 5.36], [13.85, 5.26], [14.68, 5.19], [16.23, 5.1], [17.2, 5.17], [18.04, 5.21], [18.96, 5.32], [20.21, 5.53], [21.4, 5.84], [22.54, 6.14], [22.98, 6.22]],
  [[22.98, 6.22], [23.92, 6.35], [24.53, 6.43], [24.98, 6.47], [26.34, 6.54], [27.67, 6.55]],
  [[27.67, 6.55], [28.45, 6.52], [29, 6.48], [29.55, 6.41], [31.05, 6.21], [32, 6.06], [32.72, 5.95], [33.49, 5.81], [34.32, 5.73], [34.94, 5.7], [35.38, 5.69], [35.81, 5.71]],
  [[35.81, 5.71], [36.6, 5.79]],
  [[36.6, 5.79], [37.38, 5.92], [38.09, 6.03], [39.53, 6.3], [40.34, 6.45]],
];

const parking = [[51.08, 4.14], [51.62, 3.13], [51.06, 2.93], [50.5, 2.77], [50, 2.66], [49.43, 2.63], [48.3, 2.63], [47.06, 2.68], [46.51, 2.72], [46.3, 2.73], [45.17, 2.78], [44.25, 2.79], [43.72, 2.78], [43.47, 2.78], [42.16, 2.92], [39.91, 2.56], [38.39, 2.3], [37.93, 2.42], [37.7, 2.61], [37.04, 3.42], [35.91, 4.93], [35.99, 5.11], [36.28, 5.3], [37.39, 5.42], [37.67, 5.45], [40.15, 5.87], [41.3, 6.09], [43.24, 6.49], [49.88, 6.31]];
const playground = [[26.47, 2.74], [25.89, 4.56], [27.45, 4.61], [28.52, 2.6]];
const lookout = [[22.65, 1.78], [22.67, 1.74], [22.8, 1.53], [23.21, 1.49], [23.1, 1.72], [23.07, 1.76], [22.89, 1.77]];
const shelters = [
  ['market', 0.41, [[-3.8, 7.61], [-3.94, 7.94], [-2.98, 7.94], [-2.85, 7.62]]],
  ['utility', 0.31, [[6.53, 9.3], [7.31, 9.29], [7.58, 8.81], [6.77, 8.82]]],
  ['utility', 0.44, [[10.54, 9.19], [10.95, 8.85], [10.92, 8.8], [11.07, 8.67], [9.5, 8.68], [9.22, 9.24]]],
  ['utility', 0.34, [[22.65, 8.28], [23.54, 8.29], [23.29, 8.72], [22.4, 8.71]]],
  ['utility', 0.27, [[30.69, 2.84], [30.93, 2.82], [30.79, 3.13], [30.56, 3.16]]],
  ['ticket', 0.32, [[34.2, 1.85], [34.08, 2.03], [33.66, 2], [33.78, 1.82]]],
  ['utility', 0.29, [[43.76, 2.75], [43.83, 2.63], [44.24, 2.63], [44.17, 2.76]]],
  ['market', 0.45, [[45.5, 2.32], [46.51, 2.28], [46.28, 2.69], [45.27, 2.73]]],
];

const piers = [
  ['한강버스 여의도선착장', 0.84, [[6.82, -2.65], [6.43, -1.59], [7.36, -1.51], [7.66, -1.49], [8.35, -1.43], [8.73, -1.39], [9.51, -1.33], [10.07, -2.74], [7.65, -2.67]]],
  ['여의도 유람선 서쪽 터미널', 0.62, [[36.61, -2.42], [39.15, -2.37], [38.44, -0.69], [37.26, -0.69], [36.98, -0.7], [35.93, -0.69]]],
  ['여의도 유람선 동쪽 터미널', 0.8, [[53.14, 0.02], [53.35, -0.6], [52.98, -0.75], [53.01, -0.84], [51.39, -0.64], [51.41, -0.69], [51.21, -0.68], [51.57, -1.57], [53.25, -1.6], [53.36, -1.9], [55.15, -1.88], [55.09, -1.73], [55.29, -1.77], [55.17, -1.33], [55.06, -1.32], [54.76, -0.58], [54.5, -0.58], [54.3, -0.07], [53.71, -0.14], [53.22, 0]]],
];

function ribbon(parent, material, path, height, width) {
  const edges = [[], []];
  for (const [i, [x, z]] of path.entries()) {
    const previous = path[Math.max(0, i - 1)];
    const next = path[Math.min(i + 1, path.length - 1)];
    const dx = next[0] - previous[0];
    const dz = next[1] - previous[1];
    const scale = width / (2 * Math.hypot(dx, dz));
    edges[0].push([x - dz * scale, z + dx * scale]);
    edges[1].push([x + dz * scale, z - dx * scale]);
  }
  polygonOnFloor(parent, material, [...edges[0], ...edges[1].reverse()], height);
}

function insideParking(x, depth) {
  let inside = false;
  for (const [i, [a, b]] of parking.entries()) {
    const [c, d] = parking[(i + 1) % parking.length];
    if ((b > depth) !== (d > depth) && x < a + (c - a) * (depth - b) / (d - b)) inside = !inside;
  }
  return inside;
}

function pavilion(parent, points, base, height, { wall, roof, trim, lit, glass }, floors) {
  polygonOnFloor(parent, roof, points, base + height + .016);
  const signedArea = points.reduce((total, [x, z], i) => {
    const [nx, nz] = points[(i + 1) % points.length];
    return total + x * nz - z * nx;
  }, 0);
  const outward = signedArea > 0 ? 1 : -1;
  for (const [i, [x, z]] of points.entries()) {
    const [nx, nz] = points[(i + 1) % points.length];
    const width = Math.hypot(nx - x, nz - z);
    if (width < .016) continue;
    const edge = groupAt(parent, (x + nx) / 2, base, (z + nz) / 2,
      Math.atan2(outward * (nz - z), outward * (x - nx)));
    box(edge, wall, 0, height * .5, 0, width, height, .045, false);
    box(edge, roof, 0, height, 0, width + .036, .072, .13, false);
    if (width < .29) continue;
    const bays = Math.round(width / .26);
    for (let floor = 0; floor < floors; floor++) {
      const y = height * (floor + .48) / floors;
      const bandHeight = height * .64 / floors;
      box(edge, trim, 0, y, .026, width - .07, bandHeight + .04, .019, false);
      for (let bay = 0; bay < bays; bay++) {
        const window = (bay * 7 + i + floor) % 6 < 4 ? lit : glass;
        box(edge, window, width * ((bay + .5) / bays - .5), y, .041,
          width / bays - .061, bandHeight, .027, false);
      }
    }
  }
}

export function makeYeouinaruPark(parent, palette, ground, water, shoreAt, lights, reflections) {
  const park = groupAt(parent);
  park.name = 'yeouinaru-hangang-park';
  const point = ([x, depth]) => [x, shoreAt(x) - depth];
  const paving = palette.tone('#b4ad98', '#73796e');
  const pavingRim = palette.tone('#c6bea9', '#888b78');
  const bikeAsphalt = palette.tone('#88756c', '#5c5751');
  const cycleMark = palette.tone('#cdc1a7', '#948e77');
  const turf = [
    palette.tone('#7e905d', '#3e5643'),
    palette.tone('#89966a', '#495e47'),
    palette.tone('#7e8c65', '#4d5d4a')
  ];
  const lot = palette.tone('#8d8c80', '#505c61');
  const bark = palette.tone('#786d52', '#4a4f41');
  const foliage = [
    palette.tone('#697d4e', '#314a3d'),
    palette.tone('#7c9058', '#405a43'),
    palette.tone('#879356', '#50624b')
  ];
  const leafShape = new THREE.IcosahedronGeometry(1, 0);
  const random = randomFrom(288057);
  const grade = ground + .052;

  for (const [i, lawn] of lawns.entries()) {
    polygonOnFloor(park, turf[i % turf.length], lawn.map(point), grade + .003 * (i % 3));
  }
  polygonOnFloor(park, pavingRim, playground.map(point), grade);
  polygonOnFloor(park, paving, lookout.map(point), grade + .07);
  polygonOnFloor(park, lot, parking.map(point), grade);
  for (let x = 36.5; x <= 51.3; x += .44) {
    for (const d of [3.40, 4.74, 5.6]) {
      if (!insideParking(x, d - .24) || !insideParking(x, d + .24)) continue;
      const [cx, cz] = point([x, d]);
      surface(park, cycleMark, cx, grade + .012, cz, .033, .48);
    }
  }

  // Keep the mapped cycleway distinct from the connecting footpaths.
  const path = cycleway.flatMap((piece, index) => index ? piece.slice(1) : piece);
  ribbon(park, paving, path.map(point), grade + .011, .65);
  ribbon(park, bikeAsphalt, path.map(point), grade + .017, .48);
  for (const link of [
    [[7.6, 1.55], [8.3, 3.3], [8.8, 4.7], [9.8, 5.65]],
    [[12.3, 1.58], [12.5, 3.7], [13.1, 5.26]],
    [[17.4, 1.55], [17.0, 2.76], [17.54, 4.25], [18.15, 5.58]],
    [[22.9, 1.57], [23.65, 2.7], [24.12, 4.56], [24.03, 6.41]],
    [[27.3, 2.6], [26.88, 1.99], [26.83, 1.55]],
    [[29.3, 1.55], [29.18, 3.3], [29.7, 5.7]],
    [[34.1, 1.58], [34.34, 3.71], [35.24, 5.92]],
    [[39.72, 5.8], [42.22, 5.52], [46.34, 5.2], [49.67, 4.42], [53.5, 1.50]]
  ]) ribbon(park, paving, link.map(point), grade + .009, .33);

  // Two rows of trees frame the open lawns and leave the paths readable.
  for (const row of [...treeRows, [[35.8, 6.6], [40.5, 6.9], [44.5, 6.65], [47.8, 6.5], [51.5, 5.12]]]) {
    for (let i = 1; i < row.length; i++) {
      const [x, z] = point(row[i - 1]);
      const [nx, nz] = point(row[i]);
      const count = Math.floor(Math.hypot(nx - x, nz - z) / 1.15) + 1;
      for (let j = 0; j < count; j++) {
        const t = (j + .43) / count;
        const dx = x + (nx - x) * t;
        const dz = z + (nz - z) * t + (random() - .5) * .28;
        const size = .68 + random() * .48;
        box(park, bark, dx, ground + size * .27, dz, .086, size * .54, .078, false);
        const crown = addMesh(park, leafShape, foliage[Math.floor(random() * foliage.length)],
          dx, ground + size * .75, dz, false);
        crown.rotation.y = random() * Math.PI;
        crown.scale.set(size * .41, size * .47, size * .40);
        if (size > .92) {
          addMesh(park, leafShape, foliage[1], dx + .21, ground + size * .66, dz - .085, false)
            .scale.set(size * .27, size * .28, size * .29);
        }
      }
    }
  }

  const trim = palette.tone('#b8b4a7', '#687975');
  const lit = palette.light('#d6c49e', '#7e9695');
  const glass = palette.tone('#74918f', '#455e64');
  const buildingFinish = {
    market: { wall: palette.tone('#cec3ac', '#697570'), roof: palette.tone('#879878', '#4d6052'), trim, lit, glass },
    utility: { wall: palette.tone('#b7ad99', '#626c64'), roof: palette.tone('#858984', '#545f5a'), trim, lit, glass },
    ticket: { wall: palette.tone('#9b9e89', '#515d59'), roof: pavingRim, trim, lit, glass }
  };
  for (const [style, height, outline] of shelters) {
    pavilion(park, outline.map(point), grade, height, buildingFinish[style], 1);
  }

  const dockColor = palette.tone('#898d81', '#586266');
  const hull = palette.tone('#5c7372', '#34474e');
  const dockFinish = { wall: trim, roof: pavingRim, trim, lit, glass };
  for (const [index, [name, height, outline]] of piers.entries()) {
    const dock = groupAt(park);
    dock.name = name;
    const points = outline.map(point);
    const floorY = water + .25;
    pavilion(dock, points, water - .10, .35, { wall: hull, roof: dockColor }, 0);
    pavilion(dock, points, floorY, height, index === 1 ? buildingFinish.market : dockFinish, index === 1 ? 1 : 2);

    const [x, depth] = outline.reduce((closest, p) => p[1] > closest[1] ? p : closest);
    const [, z] = point([x, depth]);
    const end = shoreAt(x) - 1.52;
    const span = z - end;
    const deckWidth = index === 0 ? .81 : .56;
    const deck = groupAt(dock, x, (ground + floorY) / 2 + .045, (z + end) / 2);
    deck.rotation.x = Math.atan2(ground - floorY, span);
    box(deck, dockColor, 0, 0, 0, deckWidth, .085, span, false);
    for (const side of [-.5, .5]) {
      const edge = side * (deckWidth - .07);
      box(deck, trim, edge, .22, 0, .039, .045, span, false);
      for (const offset of [-.37, 0, .37]) box(deck, trim, edge, .11, span * offset, .034, .24, .034, false);
    }

    const [shoreX, outerDepth] = outline.reduce((outer, p) => p[1] < outer[1] ? p : outer);
    const [, outerZ] = point([shoreX, outerDepth]);
    const lamp = new THREE.Vector3(shoreX, floorY + height * .65, outerZ + .14);
    lights.push({ p: lamp, tone: 'warm', size: .57 });
    reflections.push({ p: new THREE.Vector3(shoreX, water + .008, outerZ + .42),
      tone: 'warm', width: 1.13, length: 4.7 });
  }
}
