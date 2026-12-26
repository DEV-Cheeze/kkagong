import { box, cylinder, groupAt } from '../scene-mesh.js';

export function chair(parent, finish, x, z, yaw) {
  const seat = groupAt(parent, x, 0, z, yaw);
  box(seat, finish.hardware, 0, .079, 0, .44, .063, .082, false);
  box(seat, finish.hardware, 0, .079, 0, .085, .063, .44, false);
  cylinder(seat, finish.hardware, 0, .273, 0, .045, .32, 6, .045, false);
  box(seat, finish.upholstery, 0, .445, 0, .44, .105, .418, false);
  box(seat, finish.hardware, 0, .565, -.192, .071, .274, .081, false);
  box(seat, finish.upholstery, 0, .758, -.219, .401, .335, .091, false);
  box(seat, finish.trim, 0, .897, -.219, .354, .034, .085, false);
}
