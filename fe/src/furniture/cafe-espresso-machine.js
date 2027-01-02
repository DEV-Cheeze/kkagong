import * as THREE from '../vendor/three.module.min.js';
import { addMesh, box, canvasTexture, cylinder, groupAt, horizontalPlane, mapped, plane, rod, roundedBlock } from '../scene-mesh.js';
import { steelEnvironment } from './cafe-steel.js';

const dark = '#242321';
const rubber = '#171819';
const groups = [-.53, 0, .53];
const extractionGroup = groups[0];
const trayHeight = .298;
const nozzleZ = -.318;
const collarY = .545;
const switchY = .691;
const switchZ = -.391;
const outletY = .414;
let finish;

function steelMaterials() {
  const envMap = steelEnvironment();
  const metal = (color, reflectivity, map = null) => new THREE.MeshLambertMaterial({
    color, envMap, combine: THREE.MixOperation, reflectivity, map
  });
  const brushed = canvasTexture(128, 96, ctx => {
    ctx.fillStyle = '#f3f1e9';
    ctx.fillRect(0, 0, 128, 96);
    for (let y = 1; y < 96; y += 3) {
      ctx.fillStyle = y % 4 ? '#e2e2dc' : '#fdfcf5';
      ctx.fillRect(0, y, 128, 1);
    }
  });
  const reflectionBands = canvasTexture(256, 96, ctx => {
    const bands = ctx.createLinearGradient(0, 0, 256, 0);
    for (const [at, color] of [
      [0, '#93948d'], [.13, '#c0c0b8'], [.25, '#e5e5dc'], [.35, '#a6a9a5'],
      [.49, '#c7c9c3'], [.59, '#f5f2e7'], [.69, '#b0b1aa'], [.80, '#deddd3'], [1, '#9b9e9b']
    ]) bands.addColorStop(at, color);
    ctx.fillStyle = bands;
    ctx.fillRect(0, 0, 256, 96);
    const shade = ctx.createLinearGradient(0, 0, 0, 96);
    shade.addColorStop(0, '#4e503e24');
    shade.addColorStop(.48, '#fffaf205');
    shade.addColorStop(1, '#fffaf243');
    ctx.fillStyle = shade;
    ctx.fillRect(0, 0, 256, 96);
  });
  reflectionBands.magFilter = THREE.LinearFilter;
  reflectionBands.userData.linearPixels = true;
  return {
    brushed: metal('#c5c5bf', .38, brushed),
    chrome: metal('#dfddd3', .57),
    satin: metal('#9e9e95', .49),
    rearBand: metal('#a3a398', .29, reflectionBands),
    polishedPanel: metal('#f6f4eb', .34, reflectionBands),
    fascia: metal('#555952', .28, reflectionBands)
  };
}

function badge(parent, x, y, z, serviceSide) {
  const type = canvasTexture(144, 27, ctx => {
    ctx.fillStyle = '#7f837e';
    ctx.fillRect(0, 0, 144, 27);
    ctx.fillStyle = '#e1ded1';
    ctx.fillRect(2, 2, 140, 23);
    ctx.fillStyle = '#37312b';
    ctx.font = 'bold 18px sans-serif';
    ctx.textAlign = 'center';
    ctx.textBaseline = 'middle';
    ctx.fillText('kkagong coffee', 72, 15, 133);
  });
  const mark = plane(parent, mapped(type), x, y, z, .420, .079);
  if (serviceSide) mark.rotation.y = Math.PI;
}

function disc(parent, color, x, y, z, radius, depth, sides = 24) {
  const mesh = cylinder(parent, color, x, y, z, radius, depth, sides);
  mesh.rotation.x = -Math.PI / 2;
  return mesh;
}

function slantedPanels(parent, metal) {
  const panels = [
    [[-.808, .272, .311], [.808, .272, .311], [.929, .631, .417], [-.929, .631, .417]],
    [[-.808, .272, -.224], [-.808, .272, .311], [-.929, .631, .417], [-.929, .631, -.370]],
    [[.808, .272, .311], [.808, .272, -.224], [.929, .631, -.370], [.929, .631, .417]]
  ];
  for (const points of panels) {
    const geometry = new THREE.BufferGeometry();
    geometry.setAttribute('position', new THREE.Float32BufferAttribute(points.flat(), 3));
    geometry.setAttribute('uv', new THREE.Float32BufferAttribute([0, 0, 1, 0, 1, 1, 0, 1], 2));
    geometry.setIndex([0, 1, 2, 0, 2, 3]);
    geometry.computeVertexNormals();
    addMesh(parent, geometry, metal, 0, 0, 0);
  }
}

function racks(parent, metal) {
  const warmer = canvasTexture(256, 112, ctx => {
    ctx.fillStyle = '#d7d6ca';
    ctx.fillRect(0, 0, 256, 112);
    ctx.fillStyle = '#aaa99d';
    for (const x of [84, 170]) ctx.fillRect(x, 0, 2, 112);
    for (const x of [11, 96, 182]) for (const y of [15, 53, 86]) {
      ctx.fillStyle = '#b8b7aa';
      ctx.fillRect(x - 2, y - 3, 64, 25);
      for (let row = 0; row < 5; row++) for (let col = 0; col < 13; col++) {
        ctx.fillStyle = '#6c6e65';
        ctx.fillRect(x + row % 2 + col * 4.6, y + row * 4, 2.9, 2.1);
      }
    }
  });
  const dripRack = canvasTexture(256, 64, ctx => {
    ctx.fillStyle = '#444842';
    ctx.fillRect(0, 0, 256, 64);
    for (let x = 2; x < 256; x += 5) {
      ctx.fillStyle = x % 3 === 0 ? '#a9aaa1' : '#7f837a';
      ctx.fillRect(x, 3, 2, 58);
    }
    ctx.fillStyle = '#b2b2a4';
    for (const y of [2, 29, 59]) ctx.fillRect(0, y, 256, 2);
  });
  horizontalPlane(parent, mapped(warmer), 0, .947, -.007, 1.802, .704);
  horizontalPlane(parent, mapped(dripRack), 0, trayHeight + .001, -.334, 1.729, .345);
  for (const x of [-.927, .927]) {
    box(parent, dark, x, .939, -.003, .029, .104, .823);
    box(parent, metal, x * .97, .982, -.007, .022, .021, .833);
  }
  box(parent, metal, 0, .977, .405, 1.84, .041, .019);
  box(parent, metal, 0, .954, -.373, 1.85, .019, .028);
  box(parent, metal, 0, .306, -.521, 1.862, .021, .029);
}

function pressureGauge(parent, metal) {
  const gaugeX = .284;
  disc(parent, metal, gaugeX, .691, switchZ, .063, .033, 32);
  const dial = canvasTexture(64, 64, ctx => {
    ctx.fillStyle = '#eeeade';
    ctx.beginPath();
    ctx.arc(32, 32, 29, 0, Math.PI * 2);
    ctx.fill();
    for (let i = 0; i < 19; i++) {
      const angle = Math.PI * (.73 + 1.54 * i / 18);
      ctx.strokeStyle = i > 14 ? '#a53b32' : '#66645c';
      ctx.lineWidth = 1.8;
      ctx.beginPath();
      ctx.moveTo(32 + 24 * Math.cos(angle), 32 + 24 * Math.sin(angle));
      ctx.lineTo(32 + (i % 3 ? 20 : 17) * Math.cos(angle), 32 + (i % 3 ? 20 : 17) * Math.sin(angle));
      ctx.stroke();
    }
    ctx.strokeStyle = '#5b574f';
    ctx.lineWidth = 2.5;
    ctx.beginPath();
    ctx.moveTo(32, 32);
    ctx.lineTo(20, 18);
    ctx.stroke();
    ctx.fillStyle = '#73716a';
    ctx.fillRect(30, 30, 4, 4);
  });
  plane(parent, mapped(dial, '#ffffff', { alphaTest: .5 }), gaugeX, .691, switchZ - .019, .112, .112).rotation.y = Math.PI;
}

function servicePanel(parent, metal) {
  box(parent, metal.fascia, 0, .704, -.361, 1.839, .237, .055);
  box(parent, metal.chrome, 0, .829, -.373, 1.841, .018, .059);
  for (const x of groups) {
    box(parent, rubber, x, switchY + .021, switchZ, .230, .063, .014);
    for (let i = -2; i <= 2; i++) {
      box(parent, '#d6d4c8', x + .038 * i, switchY + .019, switchZ - .010, .025, .020, .010);
      box(parent, '#7a7669', x + .038 * i, switchY + .018, switchZ - .016, .011, .004, .001);
    }
    box(parent, rubber, x + .090, .63, switchZ, .046, .041, .012);
    box(parent, '#e2dfd2', x + .090, .63, switchZ - .010, .032, .029, .010);
    cylinder(parent, dark, x, .567, nozzleZ, .104, .044, 24);
    cylinder(parent, metal.chrome, x, collarY, nozzleZ, .098, .024, 24);
    cylinder(parent, metal.satin, x, .527, nozzleZ, .074, .021, 20);
  }
  pressureGauge(parent, metal.chrome);
  box(parent, '#632725', -.234, .721, switchZ - .007, .037, .042, .012);
  for (const side of [-1, 1]) {
    const x = side * .827;
    disc(parent, rubber, x, .691, -.404, .059, .063);
    disc(parent, metal.chrome, x, .691, -.441, .021, .012);
    const path = new THREE.CatmullRomCurve3([
      [x, .593, -.377], [x * 1.022, .528, -.399],
      [x * 1.041, .466, -.475], [x * 1.057, .337, -.478]
    ].map(point => new THREE.Vector3(...point)));
    addMesh(parent, new THREE.TubeGeometry(path, 12, .011, 8, false), metal.chrome, 0, 0, 0);
    cylinder(parent, metal.satin, x * 1.057, .333, -.478, .015, .041, 10);
  }
}

export function buildPortafilter(parent) {
  const filter = groupAt(parent);
  const chrome = '#bfc0b6';
  cylinder(filter, chrome, 0, 0, 0, .073, .036, 24);
  rod(filter, chrome, [0, -.001, -.050], [0, -.017, -.119], .021, 12);
  rod(filter, '#2b2b29', [0, -.017, -.112], [0, -.038, -.262], .027, 12);
  cylinder(filter, chrome, 0, -.045, 0, .026, .057, 16);
  rod(filter, chrome, [0, -.070, 0], [-.026, -.092, 0], .011, 10);
  rod(filter, chrome, [0, -.070, 0], [.026, -.092, 0], .011, 10);
  return filter;
}

export function buildEspressoMachine(parent) {
  finish ??= steelMaterials();
  for (const x of [-.743, .743]) for (const z of [-.338, .295]) {
    cylinder(parent, finish.chrome, x, .081, z, .046, .141, 18, .023);
    cylinder(parent, finish.satin, x, .013, z, .041, .016, 18);
  }
  roundedBlock(parent, dark, 0, .218, .025, 1.700, .124, .748, .018);
  roundedBlock(parent, finish.polishedPanel, 0, .247, -.339, 1.869, .101, .381, .017);
  box(parent, finish.satin, 0, .292, -.333, 1.80, .012, .340);
  box(parent, finish.polishedPanel, 0, .444, -.138, 1.64, .315, .055);
  slantedPanels(parent, finish.polishedPanel);
  box(parent, finish.brushed, 0, .789, .016, 1.862, .310, .784);
  box(parent, finish.rearBand, 0, .783, .410, 1.858, .305, .026);
  box(parent, finish.chrome, 0, .629, .416, 1.860, .015, .023);
  for (const side of [-1, 1]) {
    box(parent, dark, side * .929, .776, .413, .024, .313, .027);
    box(parent, dark, side * .923, .731, -.387, .038, .311, .045);
    rod(parent, finish.chrome, [side * .929, .631, .417], [side * .808, .272, .311], .010, 8);
  }
  racks(parent, finish.chrome);
  servicePanel(parent, finish);
  for (const x of groups.slice(1)) {
    const filter = buildPortafilter(parent);
    filter.position.set(x, .518, nozzleZ);
    filter.rotation.y = x > 0 ? -.21 : .20;
  }
  badge(parent, .452, .750, .426, false);
  badge(parent, .579, .247, -.531, true);
  return {
    tray: [extractionGroup, trayHeight + .002, nozzleZ],
    outlet: [extractionGroup, outletY, nozzleZ],
    filter: [extractionGroup, .518, nozzleZ],
    indicator: [extractionGroup, switchY + .019, switchZ - .021]
  };
}
