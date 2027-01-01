import * as THREE from '../vendor/three.module.min.js';
import { addMesh, canvasTexture, cylinder, groupAt, lathe, mapped, plane, roundedBlock } from '../scene-mesh.js';

const finishes = new Map();

function label(kind, color, title, detail) {
  if (!finishes.has(kind)) {
    const map = canvasTexture(64, 48, ctx => {
      ctx.fillStyle = '#f5efe1';
      ctx.fillRect(0, 0, 64, 48);
      ctx.fillStyle = color;
      ctx.fillRect(0, 0, 64, 8);
      ctx.fillRect(0, 39, 64, 9);
      ctx.textAlign = 'center';
      ctx.font = 'bold 12px sans-serif';
      ctx.fillText(title, 32, 23, 58);
      ctx.font = '8px sans-serif';
      ctx.fillText(detail, 32, 34, 56);
    });
    finishes.set(kind, mapped(map));
  }
  return finishes.get(kind);
}

function milk(model) {
  const board = '#ece8dd';
  roundedBlock(model, board, 0, .114, 0, .129, .228, .112, .008);
  const top = new THREE.Shape().moveTo(-.064, 0).lineTo(-.064, .014).lineTo(0, .055)
    .lineTo(.064, .014).lineTo(.064, 0).closePath();
  const roof = new THREE.ExtrudeGeometry(top, { depth: .109, bevelEnabled: false });
  addMesh(model, roof, '#c6d7dc', 0, .221, -.054);
  roundedBlock(model, '#e0eaeb', 0, .275, 0, .017, .021, .111, .004);
  plane(model, label('milk', '#446476', 'MILK', 'WHOLE'), 0, .123, .057, .124, .139);
  cylinder(model, '#e6eae4', 0, .285, 0, .020, .019, 16);
  const cap = cylinder(model, '#62899a', 0, .297, 0, .025, .017, 16);
  return { cap, spout: new THREE.Vector3(0, .296, 0) };
}

function bottle(model, kind) {
  const syrup = kind === 'syrup';
  const radius = syrup ? .058 : .048;
  const height = syrup ? .228 : .294;
  const shell = new THREE.MeshLambertMaterial({ color: syrup ? '#f5db99' : '#e0eef0', transparent: true,
    opacity: .57, depthWrite: false, userData: { glassFresnel: { base: .14, edge: .68, power: 3 }, glassReflection: true } });
  lathe(model, shell, [[0, .005], [radius * .85, .005], [radius, .019], [radius, height - .058],
    [.025, height - .030], [.022, height], [.017, height], [.017, height - .032]], 0, 0, 0, 24, false).renderOrder = 3;
  const fill = syrup ? '#c28332' : new THREE.MeshLambertMaterial({ color: '#b7d6d5', transparent: true,
    opacity: .32, depthWrite: false });
  lathe(model, fill, [[0, .013], [radius * .87, .013], [radius * .89, height - .079],
    [0, height - .077]], 0, 0, 0, 20, false).renderOrder = 2;
  const paper = syrup ? label(kind, '#957438', 'LEMON', 'SYRUP') : label(kind, '#507f8c', 'SODA', 'WATER');
  addMesh(model, new THREE.CylinderGeometry(radius + .001, radius + .001, .079, 12, 1, true, -1.02, 2.04),
    paper, 0, height * .47, 0, false);
  const cap = cylinder(model, syrup ? '#b69a65' : '#7f9ea8', 0, height + .006, 0, .027, .023, 16);
  return { cap, spout: new THREE.Vector3(0, height, 0) };
}

export function buildCafeFridgeIngredient(parent, kind, x, y, z) {
  const model = groupAt(parent, x, y, z);
  model.name = `fridge-${kind}`;
  return { model, ...(kind === 'milk' ? milk(model) : bottle(model, kind)) };
}
