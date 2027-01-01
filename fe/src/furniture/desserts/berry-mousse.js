import * as THREE from '../../vendor/three.module.min.js';
import { addMesh, cylinder, groupAt, lathe } from '../../scene-mesh.js';
import { dessertGlass } from './dessert-glass.js';
import { buildStrawberry } from './strawberry.js';

const blueberryShape = new THREE.SphereGeometry(1, 14, 10);
const blueberrySkin = new THREE.MeshLambertMaterial({ color: '#35405a' });
const cream = new THREE.MeshLambertMaterial({ color: '#f7ecec' });
const frosting = new THREE.MeshLambertMaterial({ color: '#e1b6c2' });

export function buildBerryMousse(parent) {
  dessertGlass(parent, .063, .081, .130);
  cylinder(parent, '#9d5760', 0, .022, 0, .063, .034, 24, .056);
  cylinder(parent, '#e8bdc0', 0, .063, 0, .071, .050, 24, .062);
  cylinder(parent, '#c47d94', 0, .100, 0, .076, .027, 24, .071);
  lathe(parent, frosting, [
    [.065, .108], [.068, .122], [.055, .139], [.031, .158], [0, .162]
  ], 0, 0, 0, 28);
  lathe(parent, cream, [
    [.029, .147], [.036, .159], [.022, .176], [.010, .189], [0, .190]
  ], -.012, 0, .002, 24);
  const strawberry = groupAt(parent, .018, .147, -.026, .23);
  strawberry.rotation.x = -.59;
  strawberry.scale.setScalar(.65);
  buildStrawberry(strawberry);
  for (const [x, y, z, size] of [[.048, .157, .008, .020], [.025, .155, .035, .019], [-.040, .145, -.030, .018]]) {
    addMesh(parent, blueberryShape, blueberrySkin, x, y, z).scale.setScalar(size);
  }
}
