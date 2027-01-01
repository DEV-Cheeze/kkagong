import { addMesh } from '../../scene-mesh.js';
import { bakedCrust, pastrySurface } from './pastry-mesh.js';

function rolledDough() {
  const positions = [];
  const uvs = [];
  const indices = [];
  const slices = 56;
  const sides = 20;
  for (let slice = 0; slice <= slices; slice++) {
    const t = slice / slices;
    const along = 2 * t - 1;
    const taper = Math.sin(Math.PI * t) ** .68;
    const layers = .95 + .05 * Math.cos(12 * Math.PI * t + .8);
    const radius = .064 * taper * layers;
    const x = .134 * along;
    const z = .039 - .089 * along * along;
    const sideX = .178 * along;
    const norm = Math.hypot(sideX, .134);
    for (let side = 0; side <= sides; side++) {
      const angle = 2 * Math.PI * side / sides;
      const across = radius * Math.cos(angle);
      positions.push(x + across * sideX / norm, .003 + radius * .9 * (1 + Math.sin(angle)), z + across * .134 / norm);
      uvs.push(t, side / sides);
      if (slice === slices || side === sides) continue;
      const a = slice * (sides + 1) + side;
      const b = a + sides + 1;
      indices.push(a, b, a + 1, a + 1, b, b + 1);
    }
  }
  return pastrySurface(positions, uvs, indices);
}

const dough = rolledDough();
let crust;

export function buildCroissant(parent) {
  crust ??= bakedCrust('#bd7833', '#6e3f20', '#f2b461', 74, true);
  addMesh(parent, dough, crust, 0, 0, 0);
}
