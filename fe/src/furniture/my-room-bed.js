import * as THREE from '../vendor/three.module.min.js';
import { addMesh, canvasTexture, mapped, roundedBlock } from '../scene-mesh.js';

function gauss(distance, spread) {
  return Math.exp(-((distance / spread) ** 2));
}

function fabricShell(columns, rows, sample) {
  const positions = [], uvs = [], indices = [];
  const stride = columns + 1;
  const layerSize = stride * (rows + 1);
  for (const underside of [false, true]) {
    const offset = underside ? layerSize : 0;
    for (let row = 0; row <= rows; row++) for (let col = 0; col <= columns; col++) {
      positions.push(...sample(col / columns, row / rows, underside));
      uvs.push(col / columns, 1 - row / rows);
      if (col === columns || row === rows) continue;
      const a = offset + row * stride + col;
      const b = a + 1;
      const c = a + stride;
      const d = c + 1;
      if (underside) indices.push(a, b, c, b, d, c);
      else indices.push(a, c, b, b, c, d);
    }
  }
  const hem = [];
  for (let col = 0; col < columns; col++) hem.push(col);
  for (let row = 0; row < rows; row++) hem.push(row * stride + columns);
  for (let col = columns; col > 0; col--) hem.push(rows * stride + col);
  for (let row = rows; row > 0; row--) hem.push(row * stride);
  for (let i = 0; i < hem.length; i++) {
    const a = hem[i], b = hem[(i + 1) % hem.length];
    indices.push(a, b, a + layerSize, b, b + layerSize, a + layerSize);
  }
  const geometry = new THREE.BufferGeometry();
  geometry.setAttribute('position', new THREE.Float32BufferAttribute(positions, 3));
  geometry.setAttribute('uv', new THREE.Float32BufferAttribute(uvs, 2));
  geometry.setIndex(indices);
  geometry.computeVertexNormals();
  return geometry;
}

function wrinkles(u, v) {
  const diagonal = u - (.23 + .39 * v + .037 * Math.sin(v * 6));
  const fold = u - (.77 - .25 * v + .027 * Math.sin(v * 8 + 1));
  const seam = v - (.079 + .040 * Math.sin(u * 4.1));
  const gather = v - (.38 + .33 * (1 - u) + .025 * Math.sin(u * 7.4));
  const footFold = v - (.73 + .11 * u - .024 * Math.cos(u * 8));
  const gatheredEdge = gauss(u - .84, .34) * (.057 * gauss(gather, .047) - .037 * gauss(gather - .053, .033));
  const liftedFoot = gauss(u - .59, .31) * (.041 * gauss(footFold, .041) - .024 * gauss(footFold - .046, .029));
  return .059 * gauss(diagonal, .094) - .031 * gauss(diagonal - .088, .043)
    + .048 * gauss(fold, .082) - .038 * gauss(fold + .068, .052)
    + .049 * gauss(seam, .044) - .024 * gauss(seam - .053, .038)
    + gatheredEdge + liftedFoot;
}

function duvet(parent) {
  const mesh = fabricShell(30, 34, (u, v, underside) => {
    const spreadX = (u - .5) * (2.58 + .054 * Math.sin(v * 6)) + .024 * v;
    const spreadZ = -.655 + .042 * Math.sin(u * 5 + .3) + (2.562 + .074 * Math.sin(u * 5.3)) * v;
    const side = Math.max(0, Math.abs(spreadX) - .968);
    const foot = Math.max(0, spreadZ - 1.57);
    const outside = Math.hypot(side, foot);
    const overhang = Math.min(.44, 1.51 * outside ** 2 / (outside + .109));
    const sideDrape = Math.min(1, side / .25);
    const footDrape = Math.min(1, foot / .27);
    const edgeX = Math.sign(spreadX) * (.151 + sideDrape * .034 * Math.sin(v * 21 + 1.9));
    const edgeZ = .213 + footDrape * (.024 * Math.sin(23 * u) + .016 * Math.cos(37 * u));
    let x = Math.sign(spreadX) * Math.min(Math.abs(spreadX), .968) + edgeX * (1 - Math.exp(-side / .102));
    let z = Math.min(spreadZ, 1.57) + edgeZ * (1 - Math.exp(-foot / .105));
    const flowingHem = sideDrape * (.026 * Math.sin(v * 16.4 + .88) + .014 * Math.cos(v * 33))
      + footDrape * .022 * Math.sin(u * 20.5);
    let y = .747 + wrinkles(u, v) * (1 - Math.min(.65, outside * 2)) - overhang + flowingHem;
    if (underside) {
      const thickness = .048 + .012 * gauss(v - .09, .12);
      x -= Math.sign(spreadX) * thickness * .67 * sideDrape;
      z -= thickness * .72 * footDrape;
      y -= thickness * (1 - .80 * Math.max(sideDrape, footDrape));
    }
    return [x, y, z];
  });
  const pixels = 76;
  const cloth = canvasTexture(pixels, pixels, ctx => {
    for (let y = 0; y < pixels; y++) for (let x = 0; x < pixels; x++) {
      const u = x / (pixels - 1), v = y / (pixels - 1);
      const foldShade = Math.round((wrinkles(u - .022, v - .018) - wrinkles(u + .022, v + .018)) * 195);
      const hangingShade = Math.round(11 * Math.max(0, (Math.abs(u - .5) - .357) / .143));
      const hem = x < 2 || x > pixels - 3 || y < 2 || y > pixels - 3 ? -11 : 0;
      const grain = (x * 23 + y * 17) % 13 < 3 ? 3 : 0;
      const shade = foldShade + hem + grain - hangingShade;
      ctx.fillStyle = 'rgb(' + (212 + shade) + ',' + (94 + shade) + ',' + Math.max(0, 35 + shade) + ')';
      ctx.fillRect(x, y, 1, 1);
    }
  });
  addMesh(parent, mesh, mapped(cloth), 0, 0, 0);
}

function pillow(parent, color, x, y, z, width, depth, turn) {
  const geometry = fabricShell(18, 15, (u, v, underside) => {
    const s = 2 * u - 1, t = 2 * v - 1;
    const corner = .049;
    const x = width * s / 2 - corner * s ** 9 * t ** 6;
    const z = depth * t / 2 - corner * t ** 9 * s ** 6;
    const loft = Math.sqrt((1 - s ** 8) * (1 - t ** 8));
    const pinchedLeft = .038 * gauss(s + .70 - .36 * t, .112) * gauss(t - .32, .56);
    const pinchedRight = .030 * gauss(s - .78 + .17 * t, .100) * gauss(t + .39, .46);
    const edging = .006 * Math.sin(t * 5 + s * 3 + turn * 16);
    const h = underside ? -.040 * loft - .009 : loft * (.118 - pinchedLeft - pinchedRight) + .011;
    return [x, h + edging, z];
  });
  const cover = canvasTexture(49, 34, ctx => {
    ctx.fillStyle = '#e2c39c';
    ctx.fillRect(0, 0, 49, 34);
    ctx.fillStyle = '#ffffff';
    ctx.fillRect(1, 1, 47, 32);
    ctx.fillStyle = '#eeddd0';
    for (const [startX, startY, slope] of [[4, 22, -.40], [36, 8, .53]]) {
      for (let i = 0; i < 8; i++) ctx.fillRect(startX + i, startY + Math.round(i * slope), 1, 1 + (i % 2));
    }
  });
  const cushion = addMesh(parent, geometry, mapped(cover, color), x, y, z);
  cushion.rotation.y = turn;
}

export function buildBed(frame) {
  for (const x of [-.889, .889]) for (const z of [-1.443, 1.466]) {
    roundedBlock(frame, '#50362d', x, .149, z, .15, .298, .15, .019);
  }
  roundedBlock(frame, '#654033', 0, .332, 0, 2.08, .267, 3.39, .084);
  roundedBlock(frame, '#936048', 0, .450, 0, 2.088, .099, 3.399, .093);
  roundedBlock(frame, '#694333', 0, .607, -1.633, 2.10, 1.06, .139, .061);
  roundedBlock(frame, '#83513c', 0, 1.115, -1.641, 2.16, .058, .154, .034);
  roundedBlock(frame, '#c68154', 0, .584, 0, 1.974, .227, 3.222, .133);
  duvet(frame);
  pillow(frame, '#bf582d', .309, .744, -1.20, 1.16, .691, -.081);
  pillow(frame, '#e7ac4d', -.473, .781, -.876, .804, .530, .141);
}
