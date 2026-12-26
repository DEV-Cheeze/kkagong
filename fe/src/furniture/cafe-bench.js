import { box, groupAt, tagOutlineMeshes } from '../scene-mesh.js';
import { ink } from '../cafe-materials.js';

export function bench(parent, id, name, x, z, length) {
  const g = groupAt(parent, x, 0, z);
  box(g, ink.woodDark, 0, .047, 0, .75, .092, length);
  box(g, ink.wood, 0, .251, 0, .79, .414, length);
  const cushions = Math.max(1, Math.round(length / .8));
  const seats = [];
  const facing = -Math.sign(x) * Math.PI / 2;
  const inward = -Math.sign(x) * .045;
  for (let i = 0; i < cushions; i++) {
    const offset = (i + .5) * length / cushions - length / 2;
    const section = groupAt(g, 0, 0, offset);
    const seatId = id + '-' + (i + 1);
    box(section, i % 2 ? '#cc986c' : '#d4a178', 0, .256, 0, .807, .395, length / cushions - .025);
    box(section, '#aa805e', 0, .474, 0, .821, .080, length / cushions - .018);
    box(section, '#eadcc4', 0, .524, 0, .830, .089, length / cushions - .027);
    box(section, '#f5ead7', 0, .569, 0, .786, .027, length / cushions - .064);
    tagOutlineMeshes(section, seatId);
    seats.push({
      id: seatId, name: cushions === 1 ? name : name + ' ' + (i + 1),
      x: x + inward, z: z + offset, heading: facing,
      height: .58, kind: 'bench'
    });
  }
  return seats;
}
