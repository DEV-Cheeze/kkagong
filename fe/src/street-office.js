import { box, cylinder, groupAt } from './cafe-map.js';
import { surface } from './street-materials.js';

function chair(parent, finish, x, z, yaw) {
  const seat = groupAt(parent, x, 0, z, yaw);
  box(seat, finish.hardware, 0, .079, 0, .44, .063, .082, false);
  box(seat, finish.hardware, 0, .079, 0, .085, .063, .44, false);
  cylinder(seat, finish.hardware, 0, .273, 0, .045, .32, 6, .045, false);
  box(seat, finish.upholstery, 0, .445, 0, .44, .105, .418, false);
  box(seat, finish.hardware, 0, .565, -.192, .071, .274, .081, false);
  box(seat, finish.upholstery, 0, .758, -.219, .401, .335, .091, false);
  box(seat, finish.trim, 0, .897, -.219, .354, .034, .085, false);
}

function desk(parent, finish, width, depth) {
  box(parent, finish.wood, 0, .772, 0, width, .054, depth, false);
  box(parent, finish.trim, 0, .740, 0, width - .033, .022, depth - .025, false);
  for (const x of [-width / 2 + .115, width / 2 - .115]) {
    for (const z of [-depth / 2 + .082, depth / 2 - .082]) {
      box(parent, finish.hardware, x, .374, z, .067, .739, .063, false);
    }
  }
}

function workstation(parent, finish, x, z, yaw, offset) {
  const station = groupAt(parent, x, 0, z, yaw);
  desk(station, finish, 1.42, .655);
  box(station, finish.hardware, offset, .808, .109, .254, .026, .173, false);
  box(station, finish.hardware, offset, .895, .133, .062, .174, .063, false);
  box(station, finish.monitor, offset, 1.069, .137, .564, .340, .071, false);
  box(station, finish.screen, offset, 1.078, .095, .508, .278, .009, false);
  for (const [dx, y, w] of [[-.068,1.145,.239], [-.018,1.099,.34], [-.086,1.058,.203]]) {
    box(station, finish.pixels, offset + dx, y, .089, w, .018, .006, false);
  }
  box(station, finish.hardware, offset, .807, -.147, .35, .022, .110, false);
  box(station, finish.trim, offset + .245, .810, -.151, .066, .022, .082, false);
  box(station, finish.paper, -offset - .195, .808, .115, .185, .020, .239, false);
  chair(station, finish, offset + .105, -.57, 0);
}

function fileCabinet(parent, finish, x, z, yaw) {
  const cabinet = groupAt(parent, x, 0, z, yaw);
  box(cabinet, finish.hardware, 0, .609, 0, .64, 1.212, .395, false);
  for (const y of [.232, .606, .981]) {
    box(cabinet, finish.trim, 0, y, -.207, .585, .34, .034, false);
    box(cabinet, finish.hardware, 0, y + .085, -.232, .170, .034, .034, false);
  }
}

export function buildOfficeInterior(building, lights, depth) {
  const workspace = groupAt(building, 0, .148, 0);
  const finish = Object.fromEntries(Object.entries({
    wall: '#d5d3bf', partition: '#bbc1b0', ceiling: '#e0dbcd', floor: '#a4a79a',
    carpet: '#81928e', wood: '#c8b18e', trim: '#acae9e', hardware: '#5d6964',
    upholstery: '#637d7c', monitor: '#323f43', screen: '#7899a1', pixels: '#b4d0c7', paper: '#e5dfcd'
  }).map(([part, shade]) => [part, lights.interiorSurface(shade)]));

  box(workspace, finish.floor, -.061, -.052, depth / 2, 11.17, .104, depth, false);
  box(workspace, finish.ceiling, -.061, 2.300, depth / 2, 11.17, .125, depth, false);
  box(workspace, finish.wall, -.061, 1.124, depth - .082, 11.17, 2.248, .164, false);
  box(workspace, finish.wall, -5.56, 1.124, depth / 2, .174, 2.248, depth, false);
  box(workspace, finish.partition, -2.45, 1.124, 6.38, 5.93, 2.248, .126, false);
  box(workspace, finish.wall, .486, 1.124, 8.30, .148, 2.248, 3.96, false);
  box(workspace, finish.trim, -.05, .057, depth - .178, 10.96, .103, .051, false);
  box(workspace, finish.partition, 1.79, 1.124, 4.42, .269, 2.248, .259, false);
  surface(workspace, finish.carpet, -2.15, .006, 3.86, 3.59, 2.60);

  for (const [x, z, yaw, offset] of [
    [-3.79,1.29,-.14,.13], [-.92,1.49,.08,.16], [2.38,1.46,-.32,-.09],
    [3.92,3.75,-Math.PI/2,.20], [3.45,5.84,-Math.PI/2,-.13], [4.10,8.66,-Math.PI/2,.02],
    [1.37,7.46,Math.PI,.16]
  ]) workstation(workspace, finish, x, z, yaw, offset);

  const meeting = groupAt(workspace, -2.15, .007, 3.86);
  desk(meeting, finish, 2.25, .85);
  box(meeting, finish.paper, .43, .808, -.155, .23, .026, .301, false);
  for (const x of [-.62, .61]) {
    chair(meeting, finish, x, -.733, 0);
    chair(meeting, finish, x, .730, Math.PI);
  }
  for (const x of [-4.69,-3.99]) fileCabinet(workspace, finish, x, 6.11, 0);
  fileCabinet(workspace, finish, 2.32, 9.95, 0);
  fileCabinet(workspace, finish, 2.99, 9.95, 0);
  for (const [x,z] of [[-3.55,1.53],[-.53,1.72],[2.85,1.72],[-2.19,4.20],[3.82,4.08],[3.80,6.35],[3.69,8.53]]) {
    lights.officeStrip(workspace, x, 2.220, z, .017);
  }
}
