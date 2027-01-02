import * as THREE from '../vendor/three.module.min.js';
import { box, cylinder, groupAt, lathe, roundedBlock } from '../scene-mesh.js';

export function buildCafePrepDishes(parent, { y, z }) {
  const mat = groupAt(parent, -.24, y, z + .064);
  roundedBlock(mat, '#323430', 0, .009, 0, .352, .018, .322, .011);
  for (let i = 0; i < 12; i++) box(mat, '#54534a', (i - 5.5) * .026, .019, 0, .007, .005, .275, false);
  const glass = new THREE.MeshLambertMaterial({ color: '#dbe2da', transparent: true, opacity: .32,
    depthWrite: false, side: THREE.DoubleSide });
  for (const [dx, dz] of [[-.079, .038], [.044, .065], [.070, -.071]]) {
    lathe(mat, glass, [[.035, .025], [.043, .038], [.049, .162], [.048, .173]], dx, 0, dz, 20, false);
    cylinder(mat, '#adbbab', dx, .030, dz, .035, .009, 18, .035, false);
  }
  for (let i = 0; i < 6; i++) cylinder(parent, i % 2 ? '#e5dcd0' : '#cfc6b9', -3.295, y + .018 + i * .017, z + .018,
    .214 - .004 * i, .016, 30, .184);
  roundedBlock(parent, '#b27764', 1.218, y + .014, z + .216, .238, .028, .184, .017);
  roundedBlock(parent, '#c59078', 1.199, y + .037, z + .214, .185, .020, .167, .012);
}
