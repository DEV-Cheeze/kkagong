import * as THREE from '../vendor/three.module.min.js';
import { canvasTexture, groupAt, lathe, mapped, randomFrom, rod } from '../scene-mesh.js';
import { buildCoffeeBeanStack } from './cafe-coffee-beans.js';

let burlap;

function sackFabric() {
  burlap ??= mapped(canvasTexture(192, 144, ctx => {
    ctx.fillStyle = '#c1a17a';
    ctx.fillRect(0, 0, 192, 144);
    const random = randomFrom(6168);
    for (let y = 0; y < 144; y += 2) for (let x = 0; x < 192; x += 2) {
      ctx.fillStyle = random() > .46 ? '#e0c09a' : '#8e7050';
      ctx.globalAlpha = .08 + .22 * random();
      ctx.fillRect(x, y, x % 4 ? 1 : 2, y % 4 ? 2 : 1);
    }
    ctx.globalAlpha = .84;
    ctx.textAlign = 'center';
    ctx.fillStyle = '#75462f';
    ctx.font = 'bold 14px Georgia';
    ctx.fillText('KKAGONG', 96, 48, 65);
    ctx.font = 'bold 10px Georgia';
    ctx.fillText('COFFEE', 96, 62, 51);
    ctx.strokeStyle = '#75462f';
    ctx.strokeRect(84, 72, 24, 13);
    ctx.fillStyle = '#4d6140';
    ctx.font = 'bold 11px sans-serif';
    ctx.fillText('GREEN BEANS', 96, 104, 68);
    ctx.fillStyle = '#75462f';
    ctx.font = 'bold 7px sans-serif';
    ctx.fillText('SPECIALTY COFFEE', 96, 117, 63);
  }), '#ffffff', { flatShading: false });
  return burlap;
}

export function buildCafeBeanSack(parent, { open = false, scale = 1 } = {}) {
  const model = groupAt(parent);
  model.name = open ? 'cafe-open-bean-sack' : 'cafe-tied-bean-sack';
  model.scale.setScalar(scale);
  const lower = [[0, .021], [.152, .018], [.249, .029], [.287, .063], [.284, .18], [.267, .34], [.233, .50], [.189, .59]];
  const rim = open ? [[.171, .632], [.188, .639], [.196, .662], [.175, .676], [.154, .661], [.149, .628], [.153, .544]]
    : [[.148, .647], [.091, .695], [.047, .73], [.059, .772], [.070, .81], [.030, .834], [0, .816]];
  const bag = lathe(model, sackFabric(), lower.concat(rim), 0, 0, 0, 56);
  bag.rotation.y = Math.PI;
  const positions = bag.geometry.attributes.position;
  for (let i = 0; i < positions.count; i++) {
    const x = positions.getX(i), y = positions.getY(i), z = positions.getZ(i);
    const angle = Math.atan2(x, z);
    const folds = .045 * Math.sin(5 * angle + 2.7 * y) + .026 * Math.sin(9 * angle - 3 * y);
    const bend = open ? .022 : .045;
    positions.setXYZ(i, x * (1 + folds) + y * y * bend,
      y + Math.min(y, .065) * Math.sin(4 * angle + .2) * .23, z * (.69 + folds));
  }
  positions.needsUpdate = true;
  bag.geometry.computeVertexNormals();
  if (open) {
    const beans = buildCoffeeBeanStack(groupAt(model, .006, .569, 0), {
      name: 'sack-green-coffee-beans', radiusAt: height => .159 - height * .24,
      layers: 3, size: .021, zScale: .67, seed: 710, tone: 'green'
    });
    beans.setFill(1);
  } else {
    for (const y of [.731, .745]) lathe(model, '#947148', [[.043, y - .005], [.061, y], [.044, y + .006]], .024, 0, 0, 20);
    rod(model, '#9d7a50', [.021, .742, .043], [-.096, .679, .104], .008, 7);
    rod(model, '#b48e5f', [.052, .738, .050], [.130, .666, .077], .007, 7);
  }
  return { model, mouth: new THREE.Vector3(.009, .638, .019) };
}
