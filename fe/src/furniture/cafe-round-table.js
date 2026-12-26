import { cylinder, groupAt, lathe } from '../scene-mesh.js';
import { ink } from '../cafe-materials.js';
import { room } from '../cafe-lighting.js';

export function buildRoundTable(g, radius, topY, topThickness) {
  cylinder(g, ink.metal, 0, .056, 0, .30, .070, 32);
  cylinder(g, '#a99479', 0, .109, 0, .265, .044, 32, .299);
  cylinder(g, ink.metal, 0, .474, 0, .053, .78, 16);
  cylinder(g, ink.metalLight, -.026, .467, .026, .019, .72, 5);
  const top = groupAt(g);
  // Keep the tabletop circular after the cafe's interior is scaled along x.
  top.scale.z = room.widthScale;
  const sides = 72;
  const lowerSeam = [radius + .006, .881];
  const upperSeam = [radius - .007, .948];
  const surfaceY = topY + topThickness / 2;
  lathe(top, ink.tableRim, [
    [0, .8395], [radius * .955, .8395], [radius - .016, .853], lowerSeam
  ], 0, 0, 0, sides);
  lathe(top, ink.tableEdge, [
    lowerSeam, [radius + .013, .901], [radius + .011, .923], [radius + .004, .937], upperSeam
  ], 0, 0, 0, sides);
  lathe(top, ink.white, [
    upperSeam, [radius - .023, surfaceY], [0, surfaceY]
  ], 0, 0, 0, sides);
}
