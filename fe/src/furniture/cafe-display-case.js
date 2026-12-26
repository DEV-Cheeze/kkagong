import * as THREE from '../vendor/three.module.min.js';
import { box, groupAt, plane } from '../scene-mesh.js';
import { ink } from '../cafe-materials.js';

const displayGlass = new THREE.MeshBasicMaterial({
  color: '#e2ebda', transparent: true, depthWrite: false, opacity: .10, side: THREE.DoubleSide
});
const displayGleam = new THREE.MeshBasicMaterial({
  color: '#fff9dc', transparent: true, depthWrite: false, opacity: .47
});

export function buildDisplayCase(parent, { x, y, z, width, depth, height, shelves }, stockShelf) {
  const display = groupAt(parent, x, y, z);
  const halfWidth = width / 2;
  const halfDepth = depth / 2;
  box(display, ink.glassFrame, 0, .028, 0, width, .055, depth);
  box(display, '#eee6cf', 0, .059, 0, width - .037, .022, depth - .024);
  for (const side of [-1, 1]) {
    const edgeX = side * (halfWidth - .022);
    const edgeZ = side * (halfDepth - .022);
    box(display, ink.glassFrame, edgeX, height / 2, -edgeZ, .046, height, .048);
    box(display, ink.glassFrame, edgeX, height / 2, edgeZ, .046, height, .048);
    box(display, '#e0d9c4', edgeX, height / 2, halfDepth - .008, .020, height - .074, .024);
    box(display, '#c7c5b3', edgeX, height - .020, 0, .046, .048, depth);
    box(display, '#d9d3be', 0, height - .020, edgeZ, width, .049, .055);
    plane(display, displayGlass, edgeX, height / 2, 0, depth - .039, height - .072).rotation.y = Math.PI / 2;
    plane(display, displayGlass, 0, height / 2, edgeZ + side * .009, width - .049, height - .072);
  }
  plane(display, displayGlass, 0, height - .025, 0, width - .046, depth - .047).rotation.x = -Math.PI / 2;

  for (const [level, stock] of shelves) {
    box(display, '#b2ab97', 0, level, 0, width - .052, .025, depth - .062);
    box(display, '#f0e8d0', 0, level + .004, halfDepth - .027, width - .052, .018, .022);
    box(display, '#a08b74', 0, level + .019, .012, width - .17, .015, depth - .16);
    stockShelf(display, width, level, stock);
  }

  for (const [offset, thickness, length] of [[-.28, .028, .60], [-.21, .014, .52], [.26, .024, .44]]) {
    const reflection = plane(display, displayGleam, width * offset, height * .53, halfDepth - .005, thickness, height * length);
    reflection.rotation.z = -.73;
    reflection.renderOrder = 1;
  }
}
