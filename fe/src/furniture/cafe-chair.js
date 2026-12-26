import * as THREE from '../vendor/three.module.min.js';
import { addMesh, cylinder, groupAt, rod, tagOutlineMeshes } from '../scene-mesh.js';
import { ink } from '../cafe-materials.js';

export function chair(parent, seat, tan) {
  const g = groupAt(parent, seat.x, 0, seat.z, seat.heading);
  for (const x of [-1, 1]) {
    rod(g, ink.metal, [x * .276, .016, .249], [x * .231, .56, .201], .030);
    rod(g, ink.metalLight, [x * .276 + .014, .039, .256], [x * .231 + .013, .547, .208], .010);
    rod(g, ink.metal, [x * .258, .023, -.264], [x * .246, 1.05, -.249], .030);
    rod(g, ink.metalLight, [x * .258 + .014, .037, -.251], [x * .246 + .013, 1.05, -.239], .010);
    rod(g, ink.metal, [x * .258, .296, -.263], [x * .258, .317, .227], .017);
  }
  const rim = cylinder(g, ink.welt, 0, .508, 0, .316, .055, 14);
  rim.scale.z = .932;
  const cushion = cylinder(g, tan ? ink.seatTan : ink.seat, 0, .550, 0, .314, .057, 14, .316);
  cushion.scale.z = .932;
  const face = cylinder(g, tan ? '#d8a478' : '#f2e2c4', 0, .582, 0, .297, .012, 14);
  face.scale.z = .925;
  // The bent oak back is traced as a continuous curved solid.
  const shape = new THREE.Shape();
  const points = [];
  for (let i = 0; i <= 10; i++) {
    const u = i / 5 - 1;
    points.push([u * .36, .360 - u * u * .156]);
  }
  shape.moveTo(points[0][0], points[0][1] + .041);
  for (const [x, z] of points.slice(1)) shape.lineTo(x, z + .041);
  for (const [x, z] of [...points].reverse()) shape.lineTo(x, z - .038);
  shape.closePath();
  for (const [y, height, color] of [[.975, .040, ink.woodDark], [1.015, .095, ink.wood], [1.11, .030, ink.woodLight]]) {
    const board = addMesh(g, new THREE.ExtrudeGeometry(shape, { depth: height, bevelEnabled: false }), color, 0, y, 0);
    board.rotation.x = -Math.PI / 2;
  }
  tagOutlineMeshes(g, seat.id);
}
