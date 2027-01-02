import { box } from '../scene-mesh.js';

export function desk(parent, finish, width, depth) {
  box(parent, finish.wood, 0, .772, 0, width, .054, depth, false);
  box(parent, finish.trim, 0, .740, 0, width - .033, .022, depth - .025, false);
  for (const x of [-width / 2 + .115, width / 2 - .115]) {
    for (const z of [-depth / 2 + .082, depth / 2 - .082]) {
      box(parent, finish.hardware, x, .374, z, .067, .739, .063, false);
    }
  }
}
