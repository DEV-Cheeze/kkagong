import * as THREE from '../vendor/three.module.min.js';
import { canvasTexture, plane } from '../scene-mesh.js';
import { createDisplayEmitter, displaySpillLayer } from './display-light.js';

const halos = new Map();
const margin = .09;

function haloTexture(width, height) {
  const key = `${width}/${height}`;
  if (!halos.has(key)) halos.set(key, canvasTexture(112, 80, ctx => {
    const pixels = ctx.createImageData(ctx.canvas.width, ctx.canvas.height);
    for (let y = 0; y < pixels.height; y++) for (let x = 0; x < pixels.width; x++) {
      const dx = Math.max(0, Math.abs((x + .5) / pixels.width - .5) * (width + 2 * margin) - width / 2);
      const dy = Math.max(0, Math.abs((y + .5) / pixels.height - .5) * (height + 2 * margin) - height / 2);
      if (!dx && !dy) continue;
      const fade = 1 - THREE.MathUtils.smoothstep(Math.hypot(dx, dy), 0, .087);
      pixels.data.set([132, 192, 255, Math.round(107 * fade ** 1.7)], (y * pixels.width + x) * 4);
    }
    ctx.putImageData(pixels, 0, 0);
  }));
  return halos.get(key);
}

export function compositeDisplaySpill(mesh) {
  mesh.layers.set(displaySpillLayer);
  mesh.material.userData.displaySpill = true;
}

export function createDeviceDisplayGlow(display, composite, name) {
  const { width, height } = display.geometry.parameters;
  const { x, y, z } = display.position;
  const emitter = createDisplayEmitter(display);
  const material = new THREE.MeshBasicMaterial({
    map: haloTexture(width, height), transparent: true, depthWrite: false, toneMapped: false
  });
  const halo = plane(display.parent, material, x, y, z + .002, width + 2 * margin, height + 2 * margin);
  halo.name = name;
  if (composite) compositeDisplaySpill(halo);
  return {
    emitter,
    update(brightness) {
      emitter.strength = .52 * brightness;
      halo.visible = brightness > 0;
      material.opacity = .17 * brightness;
    },
    dispose() {
      halo.geometry.dispose();
      material.dispose();
    }
  };
}
