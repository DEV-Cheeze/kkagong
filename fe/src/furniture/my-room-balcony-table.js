import { cylinder, rod } from '../scene-mesh.js';

export function buildBalconyTable(table, height, frameColor) {
  for (const x of [-.13, .13]) for (const z of [-.13, .13]) {
    rod(table, frameColor, [x * 1.19, .014, z * 1.19], [x, height - .035, z], .022, 6);
  }
  cylinder(table, '#725746', 0, height - .042, 0, .260, .061, 48);
  cylinder(table, '#ad8561', 0, height - .013, 0, .247, .026, 48);
}
