import * as THREE from './vendor/three.module.min.js';
import { canvasTexture, randomFrom } from './scene-mesh.js';
import { surface } from './street-materials.js';
import { asphaltLevel } from './street-reflection.js';

export function buildStreetPuddles(parent, locations) {
  const random = randomFrom(3415);
  const materials = [];
  for (const [x, z, rx, rz] of locations) {
    const skew = random() * Math.PI * 2;
    const map = canvasTexture(64, 64, ctx => {
      const image = ctx.createImageData(64, 64);
      for (let row = 0; row < 64; row++) for (let column = 0; column < 64; column++) {
        const u = (column + .5) / 32 - 1;
        const v = (row + .5) / 32 - 1;
        const angle = Math.atan2(v, u);
        const rim = .83 + .085 * Math.sin(3 * angle + skew) + .053 * Math.cos(6 * angle - skew)
          + .022 * Math.sin(11 * angle + skew);
        const inside = rim - Math.hypot(u, v);
        const depth = THREE.MathUtils.smoothstep(inside, -.025, .18);
        const index = (row * 64 + column) * 4;
        image.data.set([155 + depth * 29, 179 + depth * 26, 193 + depth * 25, Math.round(255 * depth)], index);
      }
      ctx.putImageData(image, 0, 0);
    });
    map.magFilter = map.minFilter = THREE.LinearFilter;
    const material = new THREE.MeshBasicMaterial({
      color: '#3e4e54', map, transparent: true, depthWrite: false,
      opacity: .52, userData: { streetPuddle: true }
    });
    const pool = surface(parent, material, x, asphaltLevel + .005, z, rx * 2.30, rz * 2.27);
    pool.rotation.z = (random() - .5) * .14;
    pool.renderOrder = 8;
    materials.push(material);
  }
  return materials;
}
