import { box, groupAt } from '../scene-mesh.js';

export function fileCabinet(parent, finish, x, z, yaw) {
  const cabinet = groupAt(parent, x, 0, z, yaw);
  box(cabinet, finish.hardware, 0, .609, 0, .64, 1.212, .395, false);
  for (const y of [.232, .606, .981]) {
    box(cabinet, finish.trim, 0, y, -.207, .585, .34, .034, false);
    box(cabinet, finish.hardware, 0, y + .085, -.232, .170, .034, .034, false);
  }
}
