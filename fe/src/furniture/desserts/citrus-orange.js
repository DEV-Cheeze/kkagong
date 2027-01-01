import * as THREE from '../../vendor/three.module.min.js';
import { addMesh, cylinder } from '../../scene-mesh.js';
import { loafShape } from '../bakery/pastry-mesh.js';
import { citrusRind } from './citrus-rind.js';

const fruit = loafShape([
  [.022, 0, .022], [.052, .012, .050], [.067, .031, .064], [.073, .065, .069], [.069, .096, .066],
  [.053, .119, .050], [.029, .133, .029], [.010, .135, .009]
], angle => [Math.cos(angle), Math.sin(angle)], 32);
const stemColor = new THREE.MeshLambertMaterial({ color: '#687043' });
let rind;

export function buildDisplayOrange(parent) {
  rind ??= citrusRind('#e7ab55', '#c68b43', '#f3c77c', 29);
  addMesh(parent, fruit, rind, 0, 0, 0);
  cylinder(parent, stemColor, 0, .135, 0, .008, .004, 9, .010, false);
}
