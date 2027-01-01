import * as THREE from '../vendor/three.module.min.js';
import { canvasTexture } from '../scene-mesh.js';

let environment;

export function steelEnvironment() {
  if (environment) return environment;
  environment = canvasTexture(256, 128, ctx => {
    const pixels = ctx.createImageData(256, 128);
    for (let y = 0; y < 128; y++) {
      const elevation = (.5 - (y + .5) / 128) * Math.PI;
      const sky = THREE.MathUtils.smoothstep(elevation, -.27, .50);
      for (let x = 0; x < 256; x++) {
        const heading = ((x + .5) / 256 - .5) * 2 * Math.PI;
        const softbox = Math.max(0, Math.cos(heading - .62)) ** 11;
        const window = Math.max(0, Math.cos(heading + 1.87)) ** 19;
        const reflected = Math.min(1, .21 + .30 * sky + .34 * softbox + .31 * window);
        const r = Math.round(64 + 183 * reflected);
        const g = Math.round(67 + 175 * reflected);
        const b = Math.round(69 + 164 * reflected);
        pixels.data.set([r, g, b, 255], (y * 256 + x) * 4);
      }
    }
    ctx.putImageData(pixels, 0, 0);
  });
  environment.mapping = THREE.EquirectangularReflectionMapping;
  environment.wrapS = THREE.RepeatWrapping;
  environment.minFilter = environment.magFilter = THREE.LinearFilter;
  environment.userData.linearPixels = true;
  return environment;
}

export const tableSurface = new THREE.MeshLambertMaterial({ color: '#f8f7f3' });

export function applianceSteel(color, metalness, roughness, intensity, emissive = '#000000', emissiveIntensity = 0) {
  return new THREE.MeshStandardMaterial({ color, metalness, roughness, emissive, emissiveIntensity,
    envMap: steelEnvironment(), envMapIntensity: intensity, userData: { smoothLighting: true } });
}

let tableFinishes;

export function tableSteel() {
  if (!tableFinishes) {
    const envMap = steelEnvironment();
    const finish = (roughness, metalness, envMapIntensity, color = '#d7d8d6') => new THREE.MeshStandardMaterial({
      color, roughness, metalness, envMap, envMapIntensity,
      userData: { smoothLighting: true }
    });
    tableFinishes = {
      rim: finish(.21, .92, 1.55, '#e6e7e7'),
      support: finish(.23, .89, 1.50),
      base: finish(.21, .91, 2.10, '#efefed')
    };
  }
  return tableFinishes;
}
