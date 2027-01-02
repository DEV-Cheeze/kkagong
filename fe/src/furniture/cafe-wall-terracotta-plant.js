import * as THREE from '../vendor/three.module.min.js';
import { groupAt, lathe } from '../scene-mesh.js';
import { buildWindowLeaf as buildLeaf, buildWindowPot as buildPot, plantMaterials, plantStem } from './cafe-window-plant-mesh.js';

const [terracotta, saucerClay, wood, stem, ...greens] = plantMaterials([
  '#ae744f', '#935839', '#7b7355', '#68754c', '#455e38', '#5f7146', '#789251', '#8c9d5b'
]);

export function buildWallTerracottaPlant(parent) {
  const saucer = new THREE.Path();
  saucer.moveTo(0, .003);
  saucer.lineTo(.173, .003);
  saucer.quadraticCurveTo(.217, .004, .224, .033);
  saucer.quadraticCurveTo(.231, .055, .215, .053);
  saucer.quadraticCurveTo(.202, .033, .172, .030);
  saucer.lineTo(0, .030);
  lathe(parent, saucerClay, saucer.getPoints(6), 0, 0, 0, 32);
  buildPot(groupAt(parent, 0, .026, 0), .210, .305, .61, terracotta);

  const trunk = plantStem(parent, [
    [.025, .281, 0], [-.032, .60, .024], [-.056, .96, -.021],
    [.012, 1.39, -.035], [.094, 1.72, -.018], [.078, 2.02, .024]
  ], .019, wood, 28);

  for (const [height, bend, end, leaves] of [
    [.09, [-.09, .49, -.02], [-.18, .55, .03], [
      [.70, [-.19, .39, .10], .089, 0, .59], [1, [-.32, .45, .07], .114, 1, -.49]
    ]],
    [.16, [-.13, .63, .08], [-.26, .72, .14], [
      [.55, [-.22, .58, .29], .110, 0, -.46], [.83, [-.43, .61, .16], .142, 1, .47]
    ]],
    [.28, [.13, .80, .03], [.29, .92, .11], [
      [.44, [.23, .68, .24], .112, 0, .40], [.86, [.47, .80, .06], .144, 1, -.50],
      [1, [.38, .92, .24], .110, 1, -.61]
    ]],
    [.33, [-.18, .91, -.07], [-.33, 1.02, -.07], [
      [.52, [-.28, .79, -.16], .104, 1, .43], [.88, [-.48, .85, .01], .134, 0, -.63],
      [.97, [-.43, 1.02, -.19], .102, 1, .34], [.72, [-.34, .83, .12], .096, 1, .47]
    ]],
    [.43, [.10, 1.035, -.15], [.232, 1.14, -.20], [
      [.67, [.36, 1.02, -.19], .107, 0, -.46], [1, [.30, 1.15, -.29], .083, 1, .60]
    ]],
    [.55, [-.12, 1.26, .14], [-.24, 1.35, .23], [
      [.69, [-.32, 1.21, .30], .115, 1, -.50], [1, [-.37, 1.34, .23], .090, 2, .60]
    ]],
    [.76, [-.116, 1.65, -.058], [-.33, 1.60, -.04], [
      [.57, [-.25, 1.56, .09], .089, 2, .57], [.98, [-.49, 1.47, -.036], .105, 2, -.59]
    ]],
    [.80, [.22, 1.68, .08], [.32, 1.67, .12], [
      [.46, [.20, 1.56, .19], .090, 1, -.43], [.91, [.46, 1.57, .09], .113, 2, .57]
    ]],
    [.93, [.041, 1.96, .02], [-.046, 1.95, -.01], [
      [.72, [-.105, 1.86, .014], .065, 2, .56], [1, [-.14, 1.94, -.11], .056, 3, -.43]
    ]]
  ]) {
    const start = trunk.getPointAt(height).toArray();
    const branch = plantStem(parent, [start, bend, end], height < .55 ? .009 : .007, stem, 12);
    for (const [at, tip, width, shade, roll] of leaves) {
      buildLeaf(parent, branch.getPointAt(at).toArray(), tip, width, greens[shade], { roll });
    }
  }
  buildLeaf(parent, [.078, 2.006, .025], [.173, 2.063, .069], .056, greens[3], { roll: -.52 });
}
