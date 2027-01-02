import * as THREE from '../vendor/three.module.min.js';
import { addMesh, cylinder, lathe } from '../scene-mesh.js';

export function plantMaterials(colors) {
  return colors.map(color => new THREE.MeshLambertMaterial({ color, side: THREE.DoubleSide }));
}

const [soil] = plantMaterials(['#4c4b3c']);

export function buildWindowPot(parent, radius, height, foot, material) {
  // A continuous ceramic profile rounds the foot, wall and rolled rim.
  const profile = new THREE.Path();
  profile.moveTo(0, .004);
  profile.lineTo(radius * (foot - .08), .004);
  profile.quadraticCurveTo(radius * foot, .004, radius * (foot + .02), height * .12);
  profile.bezierCurveTo(radius * (foot + .09), height * .32, radius * .90, height * .69, radius * .92, height * .84);
  profile.bezierCurveTo(radius * .92, height * .91, radius, height * .90, radius, height * .96);
  profile.bezierCurveTo(radius, height * 1.015, radius * .84, height * 1.015, radius * .84, height * .96);
  profile.quadraticCurveTo(radius * .84, height * .89, radius * .79, height * .83);
  lathe(parent, material, profile.getPoints(6), 0, 0, 0, 32);
  cylinder(parent, soil, 0, height * .855, 0, radius * .82, .016, 32);
}

export function plantStem(parent, points, radius, material, segments = 12) {
  const curve = new THREE.CatmullRomCurve3(points.map(point => new THREE.Vector3(...point)));
  const sides = 7;
  const tube = new THREE.TubeGeometry(curve, segments, radius, sides, false);
  const position = tube.getAttribute('position');
  const point = new THREE.Vector3();
  for (let ring = 1; ring <= segments; ring++) {
    const t = ring / segments;
    const center = curve.getPointAt(t);
    for (let side = 0; side <= sides; side++) {
      const index = ring * (sides + 1) + side;
      point.fromBufferAttribute(position, index).lerp(center, .65 * t);
      position.setXYZ(index, point.x, point.y, point.z);
    }
  }
  addMesh(parent, tube, material, 0, 0, 0);
  return curve;
}

function leafShape(lobed, rows, columns) {
  const positions = [];
  const indices = [];
  for (let row = 0; row <= rows; row++) {
    const t = row / rows;
    const span = Math.sin(Math.PI * t) ** .76 * (1.22 - .48 * t);
    for (let column = 0; column <= columns; column++) {
      const u = 2 * column / columns - 1;
      const wave = lobed ? .98 - .65 * Math.pow(.5 + .5 * Math.cos(9.3 * Math.PI * t + .62 * Math.sign(u)), 7) : 1;
      const x = u * span * wave / 2;
      const rise = Math.sin(Math.PI * t) * (1 - .68 * u * u) + .28 * x;
      positions.push(x, rise, t);
      if (row === rows || column === columns) continue;
      const a = row * (columns + 1) + column;
      const b = a + columns + 1;
      indices.push(a, b, a + 1, a + 1, b, b + 1);
    }
  }
  const geometry = new THREE.BufferGeometry();
  geometry.setAttribute('position', new THREE.Float32BufferAttribute(positions, 3));
  geometry.setIndex(indices);
  geometry.computeVertexNormals();
  return geometry;
}

const lobedLeaf = leafShape(true, 36, 6);
const broadLeaf = leafShape(false, 12, 6);
const smallLeaf = leafShape(false, 6, 2);

export function buildWindowLeaf(parent, base, tip, width, material, { shape = 'broad', vein, roll = 0 } = {}) {
  const origin = new THREE.Vector3(...base);
  const direction = new THREE.Vector3(...tip).sub(origin);
  const axis = direction.clone().normalize();
  const across = new THREE.Vector3(axis.z, 0, -axis.x).normalize().applyAxisAngle(axis, roll);
  const normal = new THREE.Vector3().crossVectors(axis, across);
  const arch = width * (shape === 'lobed' ? .17 : .23);
  const geometry = shape === 'lobed' ? lobedLeaf : shape === 'small' ? smallLeaf : broadLeaf;
  const leaf = addMesh(parent, geometry, material, ...base);
  leaf.quaternion.setFromRotationMatrix(new THREE.Matrix4().makeBasis(across, normal, axis));
  leaf.scale.set(width, arch, direction.length());
  if (vein) {
    const points = [.03, .25, .51, .77, .92].map(t => origin.clone().addScaledVector(direction, t)
      .addScaledVector(normal, Math.sin(Math.PI * t) * arch + .002).toArray());
    plantStem(parent, points, .004, vein, 8);
  }
}
