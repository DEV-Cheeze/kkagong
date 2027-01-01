import * as THREE from './vendor/three.module.min.js';
import { addMesh, batch, box, canvasTexture, cylinder, groupAt, plane, randomFrom, rod, room, storefrontOpenings } from './cafe-map.js';
import { createOutdoorWeather, createStreetRain, createStreetSky, lightningLocation } from './street-weather.js';
import { applyStreetFacadeMaterials, paving, roadMaterial, surface, face, polygonOnFloor, floorPaving, reflectedGlass, tintGlass, textPanel } from './street-materials.js';
import { radialGlow } from './pixel-glow.js';
import { streetPlants } from './street-foliage.js';
import { createStreetLamps } from './street-lights.js';
import { cafeFacade, courtyardOffices, frontAlley, rightOfficeSite, surroundingBlocks } from './street-architecture.js';
import { buildFrontAlley } from './street-alley.js';
import { bicycle, createParkingVisitors, parkingArcade, parkingSite } from './street-parking.js';
import { buildParkingPark } from './street-park.js';
import { buildParkBuildings } from './street-park-buildings.js';
import { createStreetSunlight } from './street-sunlight.js';
import { asphaltLevel, streetReflectionLayer } from './street-reflection.js';
import { captureStaticDraws } from './static-draw-ranges.js';
import { buildStreetPuddles } from './street-puddles.js';

const windowZ = room.frontZ;
const roadNear = 10.56;
const roadFar = 15.93;
const rightRoadEnd = rightOfficeSite.rightStreetEnd;
const puddleLocations = [
  [-4.4, 11.26, .86, .38], [2.58, 13.65, 1.25, .37], [-1.31, 19.3, .60, .81],
  [4.31, 16.51, .55, .33], [9.20, 12.31, 1.39, .33], [-10, 16.02, 1.40, .40], [-2.6, 23.1, .65, 1.08],
  [-.60, 10.95, .79, .31], [.88, 15.45, .93, .38]
];

function paintLine(town, ink, [x1, z1], [x2, z2], width) {
  const line = box(town, ink, (x1 + x2) / 2, -.035, (z1 + z2) / 2,
    Math.hypot(x2 - x1, z2 - z1), .010, width, false);
  line.rotation.y = Math.atan2(z1 - z2, x2 - x1);
}

function rightAlleyWalk(town, yellow) {
  const { rightCurbX: x, rightWallX, junctionNearZ: end } = frontAlley;
  const level = .118;
  const lowered = .028;
  // Each profile gives the road edge and the point where the curb meets the pavers.
  const edge = [
    [rightRoadEnd, 16.04, rightRoadEnd, 16.24], [-4.54, 16.04, -4.60, 16.24],
    [-3.78, 16.28, -3.89, 16.45], [x, 17.13, x - .20, 17.20],
    [x, 20.22], [x, 20.62, x - .23, 20.62, lowered], [x, 23.31, x - .23, 23.31, lowered], [x, 23.71],
    [x, 27.37], [x, 27.80, x - .23, 27.80, lowered], [x, 31.83, x - .23, 31.83, lowered], [x, 32.23],
    [x, 39.40], [x, 39.77, x - .23, 39.77, lowered], [x, 42.91, x - .23, 42.91, lowered], [x, 43.32],
    [x, end - 1.39], [x - .35, end - .37, x - .51, end - .52],
    [-4.40, end, -4.44, end - .20], [-16.25, end, -16.25, end - .20]
  ].map(([edgeX, z, innerX = edgeX - .20, innerZ = z, top = level]) => ({
    road: [edgeX, top, z], walk: [innerX, level, innerZ]
  }));
  const pale = paving(504, ['#c7c2b7','#d4cfc3','#d8d5ca','#d9d3c7','#dad7cd'], 7, 9, 8, 8, false);
  const red = paving(522, ['#a38977','#bea08d','#b69784','#c3a28e','#c4ab99'], 7, 9, 8, 8);
  const returns = [
    [-16.25, end - 1.22], [-5.15, end - 1.22], [rightWallX + .02, end - 2.15],
    [rightWallX + .02, 17.11], [-5.08, 16.81], [rightOfficeSite.left, 16.81],
    [rightOfficeSite.left, 18.37], [rightRoadEnd, 18.37]
  ];
  floorPaving(town, pale, edge.map(({ walk: [px, , z] }) => [px, z]).concat(returns));
  floorPaving(town, red, [
    [-12.23,16.30],[-4.61,16.30],[-3.94,16.51],[x-.26,17.22],[x-.26,20.18],
    [x-.56,20.18],[x-.56,17.32],[-4.11,16.77],[-4.65,16.57],[-12.23,16.57]
  ], level + .004);

  const vertices = [];
  for (let i = 1; i < edge.length; i++) {
    const { road: a, walk: c } = edge[i - 1];
    const { road: b, walk: d } = edge[i];
    const bottomA = [a[0], -.051, a[2]];
    const bottomB = [b[0], -.051, b[2]];
    vertices.push(...bottomA, ...a, ...bottomB, ...a, ...b, ...bottomB, ...a, ...c, ...b, ...c, ...d, ...b);
    if (a[1] !== lowered && b[1] !== lowered) {
      paintLine(town, yellow, [a[0] + .105, a[2] - .110], [b[0] + .105, b[2] - .110], .090);
    }
  }
  const curb = new THREE.BufferGeometry();
  curb.setAttribute('position', new THREE.Float32BufferAttribute(vertices, 3));
  curb.setAttribute('uv', new THREE.Float32BufferAttribute(new Float32Array(vertices.length / 3 * 2), 2));
  curb.computeVertexNormals();
  addMesh(town, curb, '#c8c2b4', 0, 0, 0, false);

  const block = paving(882, ['#a5a38b','#c6c3ad','#abb697','#bdc3a4','#c5c3a7'], 7, 9, 7, 7);
  floorPaving(town, block, [[-4.84,27.25],[-4.84,34.04],[-10.49,34.04],[-10.49,27.25]], .112);
  for (const z of [27.54, 29.49, 31.48, 33.62]) {
    surface(town, '#e0dccc', -7.32, .118, z, 3.93, .043);
  }
}

function junctionSpeedBump(town) {
  const profile = [[50.48, -.049], [51.33, .067], [52.77, .067], [53.58, -.049]];
  for (let i = 0; i < 9; i++) {
    const vertices = [];
    for (let step = 1; step < profile.length; step++) {
      const [fromZ, fromY] = profile[step - 1];
      const [toZ, toY] = profile[step];
      const x1 = -2.81 + i * .59 + (step - 1) * .092;
      const x2 = x1 + .092;
      const a = [x1, fromY, fromZ];
      const b = [x1 + .59, fromY, fromZ];
      const c = [x2, toY, toZ];
      const d = [x2 + .59, toY, toZ];
      vertices.push(...a, ...c, ...b, ...b, ...c, ...d);
    }
    const geometry = new THREE.BufferGeometry();
    geometry.setAttribute('position', new THREE.Float32BufferAttribute(vertices, 3));
    geometry.setAttribute('uv', new THREE.Float32BufferAttribute(new Float32Array(vertices.length / 3 * 2), 2));
    geometry.computeVertexNormals();
    addMesh(town, geometry, i % 2 ? '#dbb64f' : '#e4dfd2', 0, 0, 0, false);
  }
}

function curbAndRoad(town, tile) {
  const asphalt = surface(town, roadMaterial(), 0, asphaltLevel, 41.0, 124, 70);
  const uv = asphalt.geometry.getAttribute('uv');
  for (let i = 0; i < uv.count; i++) uv.setXY(i, uv.getX(i) * 13, uv.getY(i) * 7.35);
  const tar = tintGlass('#33312e', .24);
  const resurfacing = tintGlass('#65615c', .17);
  polygonOnFloor(town, resurfacing, [[-4.7,12.68],[-.85,12.93],[2.31,12.58],[2.47,14.02],[-4.24,14.15]], -.045);
  polygonOnFloor(town, resurfacing, [[-31.56,13.61],[-25.80,13.39],[-25.18,14.82],[-30.98,14.91]], -.045);
  polygonOnFloor(town, tar, [[.81,16.92],[.88,16.89],[.53,30.17],[.47,37.77],[.43,37.77],[.47,29.81]], -.043);
  polygonOnFloor(town, tar, [[-20.9,13.34],[-20.9,13.39],[-34.73,13.67],[-44.3,13.61],[-44.3,13.56],[-34.59,13.61]], -.043);
  surface(town, '#a9a18e', 0, -.005, 8.475, 11.66, 3.81);
  surface(town, '#929b81', -.63, .008, 8.637, 9.88, 3.25);
  for (const x of [-5.51, -2.7, .08, 2.78, 4.29]) box(town, '#ece0c3', x, .020, 8.65, .095, .012, 3.20, false);
  box(town, '#e2d7bb', -.6, .018, 10.216, 9.90, .011, .104, false);
  box(town, '#bdbbad', (rightRoadEnd + 42) / 2, .032, 10.36, 42 - rightRoadEnd, .111, .25, false);

  const walks = [
    [(rightRoadEnd - 6) / 2, 8.53, -6 - rightRoadEnd, 3.61], [24.92, 8.53, 38.2, 3.61],
    [23.35, 17.34, 41.10, 2.74],
    [3.92, 36.54, 1.80, 35.63],
    [.42, frontAlley.junctionFarZ + .43, 20.10, .86]
  ];
  for (const [x, z, w, d] of walks) {
    box(town, '#c9c5b7', x, .043, z, w, .14, d, false);
    surface(town, tile, x, .118, z, w - .035, d - .032);
  }
  const end = frontAlley.junctionNearZ;
  polygonOnFloor(town, '#c9c5b7', [[3.02,end-1.43],[3.57,end-.39],[4.31,end],[14.15,end],[14.15,end-1.43]], .118);
  const yellow = '#efba47';
  box(town, yellow, (rightRoadEnd + 42) / 2, -.035, roadNear, 42 - rightRoadEnd, .012, .096, false);
  rightAlleyWalk(town, yellow);
  const leftLine = frontAlley.leftCurbX - .14;
  paintLine(town, yellow, [3.51, roadFar], [42.99, roadFar], .095);
  paintLine(town, yellow, [3.51, roadFar], [leftLine, 17.10], .095);
  paintLine(town, yellow, [leftLine, 17.10], [leftLine, frontAlley.junctionNearZ - 1.33], .085);
  paintLine(town, yellow, [leftLine, frontAlley.junctionNearZ - 1.33], [3.72, frontAlley.junctionNearZ - .15], .085);
  paintLine(town, yellow, [3.72, frontAlley.junctionNearZ - .15], [14.18, frontAlley.junctionNearZ - .15], .085);
  for (const x of [-16.5, -12.8, -8.6, -5.25, -1.55, 4.6, 8.25, 12.2, 15.95]) {
    box(town, '#c6a55c', x, -.037, 11.05, 1.35, .012, .138, false);
  }
  for (const z of [23.90, 43.89, 54.65]) {
    polygonOnFloor(town, '#e5e3d8',
      [[.04,z-.81],[.04,z+.20],[.70,z+.20],[.70,z-.08],[1.32,z+.40],[.70,z+.82],[.70,z+.55],[-.22,z+.55],[-.22,z-.81]], -.033);
  }
  junctionSpeedBump(town);
  polygonOnFloor(town, '#d9ded7', [[-8.18, 13.00], [-6.84, 13.00], [-6.84, 12.53], [-6.02, 13.11], [-6.84, 13.71], [-6.84, 13.23], [-8.18, 13.23]], -.032);
  for (const [label, z, width, length] of [['일방통행', 21.42, 3.08, 1.50], ['주차 지역', 29.76, 3.45, 1.82], ['거주자우선', 31.78, 3.62, 1.80]]) {
    const marking = surface(town, textPanel(label, 'rgba(0,0,0,0)', '#eee9de', 88, 20), -.02, -.025, z, width, length);
    marking.material.alphaTest = .45;
    marking.rotation.z = Math.PI;
  }
  for (const [x, y, z] of [[-4.85,.125,16.35],[5.05,.125,16.88],[7.04,.125,17.23],[-.9,-.031,21.28],[8.72,-.031,11.11],[-3.17,.035,40.13]]) {
    const drain = box(town, '#67665e', x, y, z, .44, .010, .36, false);
    drain.rotation.y = .08;
    for (let j = -2; j <= 2; j++) box(town, '#888579', x + j * .068, drain.position.y + .006, z, .024, .008, .301, false);
  }
  for (const [x,z,size] of [[-3.82,12.69,.286],[4.12,13.81,.255],[-1.04,17.83,.229],[1.72,22.91,.173],[10.36,14.32,.27],[-7.65,14.23,.285]]) {
    cylinder(town, '#514b44', x, -.030, z, size, .020, 14, size, false);
    cylinder(town, '#7d7164', x, -.018, z, size * .83, .007, 14, size * .83, false);
    for (let i = -2; i <= 2; i++) box(town, '#685e54', x + i * size * .22, -.010, z, size * .068, .004, size * (1.48 - .21 * Math.abs(i)), false);
  }
}

function planter(parent, plants, x, y, z, scale, seed) {
  const g = groupAt(parent, x, y, z);
  g.scale.setScalar(scale);
  const random = randomFrom(seed);
  cylinder(g, '#595341', 0, .021, 0, .443, .035, 10, .405, false);
  cylinder(g, '#8d5440', 0, .243, 0, .367, .415, 13, .296, false);
  cylinder(g, '#a16b4e', 0, .437, 0, .389, .073, 13, .372, false);
  cylinder(g, '#554832', 0, .475, 0, .354, .013, 13, .355, false);
  for (let i = 0; i < 12; i++) {
    const theta = i * Math.PI / 6;
    const tone = ['#664534', '#b27655', '#ae7655'][i % 3];
    rod(g, tone, [Math.cos(theta) * .298, .049, Math.sin(theta) * .298], [Math.cos(theta) * .365, .405, Math.sin(theta) * .365], .016, 4, false);
  }
  plants.shrub(g, 0, .51, 0, .64, .87, seed);
  plants.shrub(g, .015, .84, .025, .53, .65, seed + 1);
  for (let n = 0; n < 14; n++) {
    const angle = random() * Math.PI * 2;
    const x = Math.cos(angle) * .319;
    const z = Math.sin(angle) * .319;
    box(g, ['#cf846d','#e2bb70','#e8dbc4'][n % 3], x, .513 + .084 * random(), z, .069, .051, .070, false);
    box(g, '#7c8c55', x * .95, .515, z * .93, .109, .045, .10, false);
  }
}

function utilityDetails(town) {
  const poles = [[11.66,10.08,4.91],[22.83,10.19,5.09],[34.68,10.14,5.27],[-14.92,9.94,4.77],[-25.30,10.03,5.05]];
  for (const [x,z,height] of poles) {
    rod(town, '#a48e76', [x,.08,z], [x,height,z], .080, 8, false);
    cylinder(town, '#546d56', x, .63, z, .087, 1.02, 8, .087, false);
    cylinder(town, '#ccb176', x, 1.079, z, .090, .080, 8, .090, false);
    box(town, '#74695a', x, height - .215, z, .59, .049, .071, false);
  }
  for (const [a,b] of [[0,1],[1,2],[3,4]]) {
    const [x,z,h] = poles[a];
    const [xx,zz,hh] = poles[b];
    for (const side of [-.14,.14]) {
      const points = Array.from({length:5},(_,i) => {
        const ratio = i / 4;
        return [x + ratio * (xx-x), h + ratio * (hh-h) - .19 - .68 * Math.sin(Math.PI * ratio), z + ratio * (zz-z) + side];
      });
      for (let i=1;i<points.length;i++) rod(town, '#5b544a', points[i-1], points[i], .013, 4, false);
    }
  }
  for (const [x,z] of [[-7.25,9.85],[5.23,9.94],[-3.39,17.13],[-11.91,16.88]]) {
    box(town, '#6a6351', x, .12, z, .263, .039, .24, false);
    cylinder(town, '#cc8051', x, .308, z, .033, .34, 7, .112, false);
    cylinder(town, '#f0e1bd', x, .334, z, .058, .048, 7, .068, false);
  }
  for (const [x,z] of [[13.90,17.37],[16.78,17.18],[19.28,17.41]]) {
    cylinder(town, '#c6baa6', x, .301, z, .117, .399, 7, .173, false);
    cylinder(town, '#e1cfb1', x, .495, z, .118, .034, 7, .122, false);
  }
  for (const [i, x] of [5.9,6.24,6.58,6.92,7.26].entries()) {
    const bumper = box(town, i % 2 ? '#5a5344' : '#c69a4f', x, .178, 16.79, .33, .13, .19, false);
    bumper.rotation.z = -.10;
  }
}

const yieldToBrowser = () => globalThis.scheduler?.yield?.() ?? new Promise(resolve => setTimeout(resolve, 0));

async function townGeometry(scene) {
  const town = groupAt(scene);
  const puddles = groupAt(scene);
  const lamps = createStreetLamps();
  const plants = streetPlants();
  const walk = paving(222, ['#b4a99a','#d7c8b6','#ded0bb','#ccc2b0','#cbbcae','#be9e8c','#e1d8c5'], 72, 11, 5, 5);
  const stone = paving(301, ['#aa8c70','#e3c7a6','#e0c1a2','#e6ccaa','#d6b797','#e1c2a0'], 23, 12, 12, 6);
  const brick = paving(731, ['#855b49','#b18266','#a5745c','#b88466','#9e715c','#bf8c6f'], 30, 37, 6, 3);
  const cafeBrick = paving(1843, ['#9b795d','#c69b73','#bf9168','#d1a780','#c2966e','#d6ac84'], 30, 37, 6, 3);
  const glass = [
    reflectedGlass(738, ['#5c6c70','#82959a','#4e625e','#687675','#b5c3bd']),
    reflectedGlass(211, ['#5d7784','#89a8b6','#536975','#637f86','#b7d1d2']),
    reflectedGlass(772, ['#546a77','#7fa2b4','#53656a','#687f87','#b1cbd5'])
  ];
  const water = buildStreetPuddles(puddles, puddleLocations);
  const materials = { stone, walk, brick, cafeBrick, glass };
  curbAndRoad(town, walk);
  const firstFacade = town.children.length;
  await yieldToBrowser();
  const lobbyLights = parkingArcade(town, lamps, plants, materials);
  buildParkingPark(town, lamps, plants);
  await yieldToBrowser();
  buildParkBuildings(town, lamps, glass);
  courtyardOffices(town, lamps, plants, materials);
  await yieldToBrowser();
  cafeFacade(town, lamps, plants, materials);
  surroundingBlocks(town, lamps, plants, materials);
  buildFrontAlley(town, lamps, plants, materials);
  applyStreetFacadeMaterials(town.children.slice(firstFacade));

  for (const [x,z,size,seed] of [[4.05,17.26,.81,831],[5.27,16.58,.94,221],[8.02,16.61,1.13,663],[11.03,16.65,1.01,982],[16.52,17.04,.85,53]]) {
    planter(town, plants, x, .12, z, size, seed);
  }
  bicycle(town, 4.57, 17.53, .65, '#b89949');
  bicycle(town, 5.63, 17.87, .25, '#75905e');
  const streetLights = lamps.circuit('street', 'street');
  for (const [x,z,yaw] of [[18.66,10.02,-.4],[3.28,24.91,1.12],[-15.93,10.27,-.23],[-3.40,33.20,-1.35],[-3.45,45.27,-1.35],[22.57,16.76,1.25]]) {
    streetLights.pole(town, x, z, yaw);
  }
  for (const [x,z,h,seed] of [
    [-5.77,16.21,3.12,43],[-8.85,30.25,3.61,27],
    [-20.12,16.89,4.69,81],[-34.52,17.19,4.88,37],[rightRoadEnd+1.1,17.58,5.61,70],
    [rightRoadEnd-.42,18.77,6.05,85],[16.92,17.76,4.55,19],[21.05,9.82,4.17,50]
  ]) {
    plants.tree(town, x, .105, z, h, seed);
  }
  utilityDetails(town);
  const volumes = lamps.locateVolumes();
  await yieldToBrowser();
  batch(town);
  batch(puddles);
  const paint = new Map();
  for (const mesh of town.children) {
    const original = mesh.material;
    if (lamps.materials.has(original)) continue;
    if (!paint.has(original)) {
      paint.set(original, { material: original.clone(), color: original.color.clone() });
    }
    mesh.material = paint.get(original).material;
  }
  return { town, lamps, lobbyLights, puddles, water, volumes, paint: [...paint.values()] };
}

export async function createStreet(scene, frames, observer, skySeed, cloudField, onShadowReady) {
  const root = groupAt(scene);
  root.name = 'cafe-exterior';
  root.visible = false;
  const { town, lamps, lobbyLights, puddles, water, volumes, paint } = await townGeometry(root);
  const visitors = createParkingVisitors(root, frames, observer);
  const daylight = createStreetSunlight(town, onShadowReady);
  root.streetSunlight = daylight;
  const sky = createStreetSky(root, skySeed, cloudField, [0, 1.7, windowZ]);
  root.traverse(object => {
    if (object.isMesh && object.parent !== puddles && !object.material.userData.streetSurface) {
      object.layers.enable(streetReflectionLayer);
    }
  });
  root.staticDraws = captureStaticDraws([town]);
  const optics = { volumes, staticDraws: root.staticDraws, exterior: null, wetness: 0, bloom: 0, haze: 0, seconds: 0, revision: 0 };
  root.streetOptics = optics;
  const weather = createOutdoorWeather({
    sky,
    makeRain: heavy => createStreetRain(root, { puddles: puddleLocations, frontZ: windowZ, heavy }),
    findStrike: (index, seed) => lightningLocation(index, seed, windowZ)
  });
  const glow = tintGlass('#ffffff', 0);
  glow.map = radialGlow(64, [229, 240, 255], [140, 173, 229]);
  const strikeReflection = surface(root, glow, 0, -.012, 17, 1, 1);
  strikeReflection.renderOrder = 9;
  strikeReflection.visible = false;
  const exposure = new THREE.Color();
  const diffuseDaylight = new THREE.Color('#fbf8f1');
  const puddleTint = new THREE.Color('#3e4e54');
  const flashedExposure = new THREE.Color();
  const flashTint = new THREE.Color('#eaf0fa');
  let flash = 0;
  let sunlight = 1;
  function paintStreet() {
    flashedExposure.copy(exposure).multiplyScalar(.75 + .25 * sunlight).lerp(flashTint, flash * .27);
    for (const { material, color } of paint) {
      material.color.copy(color).multiply(flashedExposure);
      if (material.userData.streetSurface) material.color.multiplyScalar(1 - .29 * optics.wetness);
    }
  }
  function setLook(look) {
    if (look.weather !== 'storm') {
      flash = 0;
      strikeReflection.visible = false;
    }
    puddles.visible = look.weather === 'rain' || look.weather === 'storm';
    optics.exterior = look.exterior;
    optics.wetness = look.weather === 'storm' ? .94 : look.weather === 'rain' ? .82 : 0;
    const darkness = 1 - THREE.MathUtils.smoothstep(look.interiorDaylight, .10, .86);
    const lit = lamps.setLook(look);
    optics.bloom = lit ? .12 + .17 * darkness + .15 * optics.wetness : 0;
    optics.haze = lit ? .19 + .31 * darkness + .41 * optics.wetness : 0;
    optics.revision++;
    weather.setLook(look);
    exposure.setRGB(...look.exterior.map(c => c ** 2.15));
    if (look.weather === 'clear') exposure.lerp(diffuseDaylight, .28 * THREE.MathUtils.smoothstep(look.solarVector[1], .045, .44));
    paintStreet();
    visitors.setLit(lobbyLights.isLit());
    daylight.setLook(look);
    daylight.setSunTransmission(sunlight);
    for (const puddle of water) {
      puddle.opacity = .73 - look.streetLights * .11;
      puddle.color.copy(puddleTint).multiplyScalar(1 - look.streetLights * .55);
    }
  }
  puddles.visible = false;
  return {
    root,
    pendingInitialBake: daylight.pendingInitialBake,
    setVisible(visible) {
      root.visible = visible;
      daylight.setVisible(visible);
    },
    setLook,
    animate(dt, skySeconds, transmission) {
      optics.seconds = skySeconds;
      if (root.visible && dt > 0) visitors.update(dt);
      const strike = weather.advance(dt, skySeconds, root.visible, transmission);
      strikeReflection.visible = Boolean(strike);
      if (strike) {
        strikeReflection.position.x = strike.x;
        strikeReflection.position.z = strike.z;
        strikeReflection.scale.set(3.6 + strike.distance * .082, 5.3 + strike.distance * .097, 1);
        glow.opacity = strike.strength * .73;
      }
      const amount = strike ? strike.strength * (.32 + .68 * strike.indoor) : 0;
      if (amount !== flash || transmission !== sunlight) {
        if (amount !== flash) optics.revision++;
        flash = amount;
        sunlight = transmission;
        daylight.setSunTransmission(sunlight);
        paintStreet();
      }
      return strike;
    }
  };
}

function clipAt(points, axis, edge, sign) {
  const clipped = [];
  for (let i = 0; i < points.length; i++) {
    const a = points.at(i - 1);
    const b = points[i];
    const outsideA = sign * (a[axis] - edge) < 0;
    const outsideB = sign * (b[axis] - edge) < 0;
    if (outsideA !== outsideB) {
      const t = (edge - a[axis]) / (b[axis] - a[axis]);
      clipped.push([a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t]);
    }
    if (!outsideB) clipped.push(b);
  }
  return clipped;
}

export function createWindowFlash(scene) {
  const flashLight = groupAt(scene);
  const flashGlass = groupAt(scene);
  const lightning = tintGlass('#dce9ff', 0);
  const reflection = tintGlass('#edf4ff', 0);
  const limit = room.halfWidth * room.widthScale - .105;
  let lastBoltSeed;

  function paintFootprint(target, paint, project, height) {
    for (const mesh of target.children) mesh.geometry.dispose();
    target.clear();
    for (const { left, right, bottom, top, z } of storefrontOpenings) {
      const projected = [[left,bottom], [right,bottom], [right,top], [left,top]]
        .map(([x,y]) => project(x * room.widthScale, y, windowZ + z));
      let area = clipAt(projected, 0, -limit, 1);
      area = clipAt(area, 0, limit, -1);
      area = clipAt(area, 1, room.backZ + .10, 1);
      area = clipAt(area, 1, room.frontZ - .110, -1);
      const rays = polygonOnFloor(target, paint, area, height);
      if (!rays) continue;
      rays.receiveShadow = true;
      rays.renderOrder = 7;
    }
  }

  for (const { left, right, bottom, top, z } of storefrontOpenings) {
    face(flashGlass, reflection, (left + right) * room.widthScale / 2, (bottom + top) / 2,
      windowZ + z - .024, (right - left) * room.widthScale, top - bottom).renderOrder = 9;
  }
  flashLight.visible = flashGlass.visible = false;
  return {
    setFlash(strike, strength) {
      flashLight.visible = flashGlass.visible = strength > .017;
      if (!flashLight.visible) return;
      lightning.opacity = strength * .75;
      reflection.opacity = strength * .40;
      if (strike.seed !== lastBoltSeed) {
        lastBoltSeed = strike.seed;
        const glowY = strike.height * .43;
        paintFootprint(flashLight, lightning, (x, h, z) => {
          const t = h / (glowY - h);
          return [x + (x - strike.x) * t, z + (z - strike.z) * t];
        }, .020);
      }
    }
  };
}
