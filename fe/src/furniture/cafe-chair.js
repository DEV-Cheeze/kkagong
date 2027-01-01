import * as THREE from '../vendor/three.module.min.js';
import { addMesh, groupAt, tagOutlineMeshes } from '../scene-mesh.js';

const wood = new THREE.MeshLambertMaterial({ color: '#bc885e' });
const steel = new THREE.MeshLambertMaterial({ color: '#a4a8a4' });
const upholstery = ['#f2e2c4', '#d8a478'].map(color => new THREE.MeshLambertMaterial({ color }));
const backSweep = 1.54;
const backHalfWidth = .350;
const backWrapDepth = .328;

function backrestSection(u) {
  const sweep = backSweep * u;
  const sine = Math.sin(sweep);
  const span = Math.abs(sine / Math.sin(backSweep));
  const along = Math.abs(u);
  const capStart = .78;
  const capProgress = Math.max(0, (along - capStart) / (1 - capStart));
  const capScale = Math.sqrt(1 - capProgress ** 2);
  const endBlend = THREE.MathUtils.smoothstep(along, .67, .84);
  const halfHeight = THREE.MathUtils.lerp(.064 * (1 - .79 * span ** 2), .025, endBlend);
  const halfDepth = THREE.MathUtils.lerp(.025 - .010 * u * u, .020, endBlend);
  return {
    x: backHalfWidth * sine,
    y: 1.056 - .016 * THREE.MathUtils.smoothstep(span, .38, .88),
    z: -.356 + backWrapDepth * (1 - Math.cos(sweep)),
    halfHeight: halfHeight * capScale,
    halfDepth: halfDepth * capScale
  };
}

function backrestGeometry() {
  const slices = 40;
  const sides = 16;
  const positions = [];
  const indices = [];
  for (let slice = 1; slice < slices; slice++) {
    const u = -Math.cos(slice * Math.PI / slices);
    const { x, y, z, halfHeight, halfDepth } = backrestSection(u);
    const sweep = backSweep * u;
    const tangentX = backHalfWidth * Math.cos(sweep);
    const tangentZ = backWrapDepth * Math.sin(sweep);
    const tangentLength = Math.hypot(tangentX, tangentZ);
    const nx = -tangentZ / tangentLength;
    const nz = tangentX / tangentLength;
    for (let side = 0; side < sides; side++) {
      const angle = side * 2 * Math.PI / sides;
      const c = Math.cos(angle);
      const s = Math.sin(angle);
      const across = halfDepth * Math.sign(c) * Math.abs(c) ** .72;
      const height = halfHeight * Math.sign(s) * Math.abs(s) ** .72;
      positions.push(x + nx * across, y + height, z + nz * across);
      if (slice === slices - 1) continue;
      const a = (slice - 1) * sides + side;
      const b = (slice - 1) * sides + (side + 1) % sides;
      indices.push(a, a + sides, b, b, a + sides, b + sides);
    }
  }
  const leftTip = positions.length / 3;
  const rightTip = leftTip + 1;
  const lastRing = leftTip - sides;
  for (const u of [-1, 1]) {
    const { x, y, z } = backrestSection(u);
    positions.push(x, y, z);
  }
  for (let side = 0; side < sides; side++) {
    const next = (side + 1) % sides;
    indices.push(leftTip, side, next, rightTip, lastRing + next, lastRing + side);
  }
  return smoothGeometry(positions, indices);
}

function smoothGeometry(positions, indices) {
  const geometry = new THREE.BufferGeometry();
  geometry.setAttribute('position', new THREE.Float32BufferAttribute(positions, 3));
  geometry.setIndex(indices);
  geometry.computeVertexNormals();
  return geometry;
}

function cushionGeometry() {
  // Broad front corners and a tapered rear, with a shallow crown over the padding.
  const halfOutline = [
    [0, .252], [.143, .249], [.238, .223], [.294, .173], [.308, .102],
    [.288, -.012], [.247, -.133], [.192, -.212], [.104, -.254], [0, -.266]
  ];
  const outline = new THREE.CatmullRomCurve3([
    ...halfOutline, ...halfOutline.slice(1, -1).reverse().map(([x, z]) => [-x, z])
  ].map(([x, z]) => new THREE.Vector3(x, 0, z)), true);
  const sides = 64;
  const edge = Array.from({ length: sides }, (_, i) => outline.getPointAt(i / sides));
  const layers = [[.80, .485], [.91, .491], [.97, .506], [1, .528], [.99, .551], [.94, .569], [.82, .582], [.60, .589], [.32, .593]];
  const positions = [];
  const indices = [];
  for (const [layer, [scale, y]] of layers.entries()) {
    for (const [side, point] of edge.entries()) {
      positions.push(point.x * scale, y, point.z * scale);
      if (layer === layers.length - 1) continue;
      const a = layer * sides + side;
      const b = layer * sides + (side + 1) % sides;
      indices.push(a, b, a + sides, b, b + sides, a + sides);
    }
  }
  const bottom = positions.length / 3;
  const top = bottom + 1;
  const lastRing = bottom - sides;
  positions.push(0, .485, 0, 0, .594, 0);
  for (let side = 0; side < sides; side++) {
    const next = (side + 1) % sides;
    indices.push(bottom, next, side, top, lastRing + side, lastRing + next);
  }
  return smoothGeometry(positions, indices);
}

const backrest = backrestGeometry();
const cushion = cushionGeometry();
const frame = [-1, 1].flatMap(side => {
  const front = new THREE.CatmullRomCurve3([
    new THREE.Vector3(side * .276, .016, .249),
    new THREE.Vector3(side * .248, .407, .214),
    new THREE.Vector3(side * .224, .474, .191),
    new THREE.Vector3(side * .182, .510, .150)
  ]);
  const joint = new THREE.Vector3(side * .255, .357, -.266);
  const mount = backrestSection(side * Math.asin(.244 / backHalfWidth) / backSweep);
  const upright = new THREE.CatmullRomCurve3([
    new THREE.Vector3(side * .258, .023, -.264), joint,
    new THREE.Vector3(side * .251, .67, -.270),
    new THREE.Vector3(mount.x, mount.y - .016, mount.z)
  ]);
  const brace = new THREE.CubicBezierCurve3(
    joint, new THREE.Vector3(side * .245, .381, -.256),
    new THREE.Vector3(side * .177, .465, -.205), new THREE.Vector3(side * .151, .511, -.177)
  );
  return [new THREE.TubeGeometry(front, 24, .018, 10, false),
    new THREE.TubeGeometry(upright, 24, .016, 10, false), new THREE.TubeGeometry(brace, 16, .011, 10, false)];
});

export function chair(parent, seat, tan) {
  const g = groupAt(parent, seat.x, 0, seat.z, seat.heading);
  for (const tube of frame) addMesh(g, tube, steel, 0, 0, 0);
  addMesh(g, cushion, upholstery[tan ? 1 : 0], 0, 0, 0);
  addMesh(g, backrest, wood, 0, 0, 0);
  tagOutlineMeshes(g, seat.id);
}
