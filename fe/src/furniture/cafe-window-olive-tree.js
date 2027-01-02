import { randomFrom } from '../scene-mesh.js';
import { buildWindowLeaf, buildWindowPot, plantMaterials, plantStem } from './cafe-window-plant-mesh.js';

const [pot, trunk, twig, ...leaves] = plantMaterials([
  '#8a9692', '#635b43', '#6e714d', '#45603b', '#577446', '#627d4c', '#738951'
]);

export function buildWindowOliveTree(parent) {
  buildWindowPot(parent, .350, .492, .67, pot);
  const leader = plantStem(parent, [[-.025, .42, 0], [.025, .83, .012], [-.030, 1.24, -.027],
    [.035, 1.68, .014], [.005, 2.10, .07]], .020, trunk, 20);

  const random = randomFrom(416);
  for (const [base, end] of [
    [.31, [-.48, 1.44, -.32]], [.40, [.62, 1.56, -.16]],
    [.52, [-.70, 1.76, .06]], [.55, [.46, 1.74, .34]],
    [.64, [.63, 2.02, -.32]], [.69, [-.57, 2.01, -.23]],
    [.74, [-.36, 2.07, .33]], [.85, [.39, 2.19, .19]],
    [.85, [-.25, 2.30, -.15]], [.96, [.14, 2.37, -.15]]
  ]) {
    const start = leader.getPointAt(base).toArray();
    const elbow = end.map((value, axis) => start[axis] + (value - start[axis]) * .53);
    elbow[1] -= .10;
    const bough = plantStem(parent, [start, elbow, end], .012 - base * .006, trunk, 9);
    for (const [index, t] of [.54, .77, 1].entries()) {
      const bud = bough.getPointAt(t).toArray();
      const side = index % 2 ? -1 : 1;
      const tip = [bud[0] + end[0] * .19 + side * (end[2] + .10) * .33,
        bud[1] + .025 + random() * .085, bud[2] + side * .18];
      const bend = bud.map((value, axis) => (value + tip[axis]) / 2);
      bend[1] -= .027;
      const spray = plantStem(parent, [bud, bend, tip], .0042, twig, 5);
      for (const [leafIndex, progress] of [.21, .37, .56, .72, .89, .99].entries()) {
        const from = spray.getPointAt(progress).toArray();
        const sign = leafIndex % 2 ? -1 : 1;
        const to = [from[0] + sign * (.055 + random() * .09) + end[0] * .035,
          from[1] + (random() - .31) * .075, from[2] + (.045 + random() * .09) * side];
        const color = leaves[Math.floor(random() * leaves.length)];
        const width = .060 + random() * .030;
        buildWindowLeaf(parent, from, to, width, color, { shape: 'small', roll: sign * (.39 + random() * .75) });
      }
    }
  }
}
