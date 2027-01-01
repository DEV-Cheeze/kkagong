import * as THREE from '../../vendor/three.module.min.js';
import { addMesh, cylinder, lathe } from '../../scene-mesh.js';
import { loafShape } from '../bakery/pastry-mesh.js';
import { dessertGlass } from './dessert-glass.js';

const cream = new THREE.MeshLambertMaterial({ color: '#fbf5e0' });
const topping = new THREE.MeshLambertMaterial({ color: '#765242' });
const leaf = new THREE.MeshLambertMaterial({ color: '#7e9457' });
const mint = loafShape([
  [.010, 0, .017], [.015, .004, .027], [.011, .009, .022], [.003, .012, .011]
], angle => [Math.cos(angle), Math.sin(angle)], 18);
const cocoaShard = new THREE.SphereGeometry(1, 10, 7);

export function buildVanillaParfait(parent) {
  dessertGlass(parent, .061, .076, .169);
  for (const [color, y, radius, height, base] of [
    ['#c6a574', .030, .061, .041, .057],
    ['#ede0bf', .064, .066, .030, .061],
    ['#c18469', .086, .069, .014, .066],
    ['#f3e5c7', .122, .072, .061, .069]
  ]) {
    cylinder(parent, color, 0, y, 0, radius, height, 24, base);
  }
  lathe(parent, cream, [
    [.062, .147], [.066, .163], [.052, .176], [.054, .186], [.041, .199],
    [.032, .209], [.034, .216], [.019, .223], [.012, .235], [.002, .241]
  ], 0, 0, 0, 32);
  addMesh(parent, cocoaShard, topping, -.018, .227, -.014).scale.set(.022, .017, .011);
  const garnish = addMesh(parent, mint, leaf, .021, .214, .009, false);
  garnish.rotation.set(-.54, .65, -.26);
}
