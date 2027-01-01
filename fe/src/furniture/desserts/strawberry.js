import * as THREE from '../../vendor/three.module.min.js';
import { addMesh, canvasTexture, mapped, randomFrom } from '../../scene-mesh.js';
import { loafShape } from '../bakery/pastry-mesh.js';

const green = new THREE.MeshLambertMaterial({ color: '#586642' });
const fruit = loafShape([
  [.005, 0, .005], [.017, .013, .017], [.029, .030, .027], [.036, .050, .033],
  [.032, .061, .030], [.021, .065, .020], [.010, .066, .009]
], angle => {
  const lobe = .97 + .04 * Math.cos(3 * angle);
  return [Math.cos(angle) * lobe, Math.sin(angle) * lobe];
}, 24);
const cap = loafShape([[.010, 0, .010], [.020, .004, .019], [.007, .009, .007]],
  angle => {
    const lobes = .78 + .23 * Math.cos(5 * angle);
    return [Math.cos(angle) * lobes, Math.sin(angle) * lobes];
  }, 30);
let skin;

export function buildStrawberry(parent) {
  skin ??= mapped(canvasTexture(48, 48, ctx => {
    const color = ctx.createLinearGradient(0, 0, 48, 48);
    color.addColorStop(0, '#d64e36');
    color.addColorStop(.54, '#b62d29');
    color.addColorStop(1, '#891e26');
    ctx.fillStyle = color;
    ctx.fillRect(0, 0, 48, 48);
    const random = randomFrom(362);
    for (let i = 0; i < 54; i++) {
      const x = random() * 48;
      const y = random() * 48;
      ctx.fillStyle = '#812724';
      ctx.fillRect(x, y, 2.2, 2.5);
      ctx.fillStyle = i % 3 ? '#e29651' : '#f2c67f';
      ctx.fillRect(x + .6, y + .4, 1, 1.2);
    }
  }), '#ffffff', { flatShading: false });
  addMesh(parent, fruit, skin, 0, 0, 0);
  addMesh(parent, cap, green, 0, .060, 0, false);
}
