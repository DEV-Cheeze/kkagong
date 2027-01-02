import { cylinder, groupAt, lathe, rod } from '../scene-mesh.js';
import { buildWindowLeaf, plantMaterials, plantStem } from './cafe-window-plant-mesh.js';

const [ceramic, soil, stem, ...leaves] = plantMaterials([
  '#424849', '#49433b', '#667846', '#385a38', '#527345', '#61844c', '#466a3d', '#77945a'
]);

export function buildCounterHangingPlant(parent, { x, y, z, ceiling, finish }) {
  const suspension = ceiling - y;
  const plant = groupAt(parent, x, y, z);
  plant.name = 'counter-hanging-pothos';
  lathe(plant, ceramic, [
    [0, 0], [.086, 0], [.102, .011], [.112, .042], [.132, .161],
    [.143, .186], [.142, .203], [.132, .209], [.120, .203], [.118, .177]
  ], 0, 0, 0, 32);
  cylinder(plant, soil, 0, .190, 0, .124, .016, 32);

  cylinder(plant, finish, 0, suspension - .015, 0, .035, .030, 20, .031, false);
  for (let i = 0; i < 3; i++) {
    const angle = Math.PI * 2 * i / 3 + .21;
    rod(plant, finish, [Math.cos(angle) * .129, .184, Math.sin(angle) * .129],
      [0, suspension - .029, 0], .005, 8, false);
  }

  for (const [index, [angle, drop, sweep]] of [
    [.20, .46, .33], [1.38, .35, .27], [2.64, .53, .28], [3.89, .29, .26], [5.04, .41, .31]
  ].entries()) {
    const x = Math.cos(angle), z = Math.sin(angle);
    const vine = plantStem(plant, [[.02 * x, .191, .02 * z], [.108 * x, .271, .108 * z],
      [.19 * x, .156, .19 * z], [sweep * x, -.052, sweep * z],
      [sweep * .91 * x - .044 * z, -drop, sweep * .91 * z + .044 * x]], .009, stem, 18);
    for (const [leaf, at] of [.16, .28, .39, .51, .65, .78, .93].entries()) {
      const base = vine.getPointAt(at).toArray();
      const side = leaf % 2 ? -1 : 1;
      const direction = angle + side * (.68 + .23 * (leaf % 3));
      const reach = (1.07 - .36 * at) * (.140 + .022 * ((index + leaf) % 3));
      const tip = [base[0] + Math.cos(direction) * reach, base[1] + .025 - .14 * at,
        base[2] + Math.sin(direction) * reach];
      buildWindowLeaf(plant, base, tip, reach * .74, leaves[(index + leaf) % leaves.length],
        { roll: side * (.31 + .16 * (leaf % 3)) });
    }
  }
}
