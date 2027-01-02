import * as THREE from '../vendor/three.module.min.js';
import { cylinder, lathe, randomFrom } from '../scene-mesh.js';
import { buildWindowLeaf as buildLeaf, plantMaterials, plantStem } from './cafe-window-plant-mesh.js';

const [ceramic, soil, wood, twig, ...foliage] = plantMaterials([
  '#b49787', '#494335', '#6a6149', '#667650', '#38563c', '#486646', '#567451', '#697d56'
]);

function buildCeramicPot(parent) {
  const profile = new THREE.Path();
  profile.moveTo(0, .004);
  profile.lineTo(.168, .004);
  profile.quadraticCurveTo(.207, .004, .217, .046);
  profile.bezierCurveTo(.231, .14, .241, .26, .242, .365);
  profile.quadraticCurveTo(.247, .394, .224, .394);
  profile.quadraticCurveTo(.205, .394, .207, .365);
  profile.lineTo(.199, .335);
  lathe(parent, ceramic, profile.getPoints(6), 0, 0, 0, 36);
  cylinder(parent, soil, 0, .342, 0, .209, .018, 36);
}

export function buildWallUprightPlant(parent) {
  buildCeramicPot(parent);
  const trunk = plantStem(parent, [
    [.005, .342, .008], [.049, .75, -.015], [.018, 1.19, .020],
    [-.055, 1.65, .005], [-.034, 1.96, .032], [-.082, 2.17, .008]
  ], .022, wood, 26);

  const random = randomFrom(486);
  for (const [attach, tip] of [
    [.28, [-.22, 1.09, .07]], [.36, [.22, 1.19, -.08]], [.44, [.31, 1.42, .15]],
    [.48, [-.29, 1.48, -.09]], [.56, [.22, 1.61, -.17]], [.61, [-.27, 1.72, .17]],
    [.69, [.24, 1.83, .06]], [.77, [-.25, 1.91, .10]], [.84, [.145, 2.012, -.11]],
    [.91, [-.179, 2.092, -.034]], [.99, [-.014, 2.22, .075]]
  ]) {
    const base = trunk.getPointAt(attach).toArray();
    const elbow = base.map((value, axis) => THREE.MathUtils.lerp(value, tip[axis], .48));
    elbow[1] -= .035;
    const branch = plantStem(parent, [base, elbow, tip], .013 - attach * .005, wood, 9);
    for (const [position, side] of [[.58, -1], [.96, 1]]) {
      const bud = branch.getPointAt(position).toArray();
      const end = [bud[0] + tip[0] * .20, bud[1] + .08 + random() * .075, bud[2] + side * .060];
      const bend = bud.map((value, axis) => THREE.MathUtils.lerp(value, end[axis], .44));
      bend[1] -= .018;
      const spray = plantStem(parent, [bud, bend, end], .0055, twig, 5);
      for (const [index, t] of [.28, .53, .78, .98].entries()) {
        const from = spray.getPointAt(t).toArray();
        const sign = index % 2 === 0 ? -1 : 1;
        const to = [from[0] + sign * (.055 + random() * .080),
          from[1] + (random() - .74) * .125, from[2] + sign * side * (.045 + random() * .069)];
        const color = foliage[Math.floor(random() * foliage.length)];
        buildLeaf(parent, from, to, .070 + random() * .043, color, {
          shape: 'small', roll: sign * (.44 + random() * .66)
        });
      }
    }
  }
}
