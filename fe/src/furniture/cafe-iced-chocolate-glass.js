import * as THREE from '../vendor/three.module.min.js';
import { canvasTexture, randomFrom } from '../scene-mesh.js';

const turn = Math.PI * 2;
const cocoa = [108, 65, 47];
const chocolateMilk = [128, 79, 57];
const meniscus = [161, 108, 77];

function smoothTexture(texture) {
  texture.magFilter = THREE.LinearFilter;
  texture.minFilter = THREE.LinearMipmapLinearFilter;
  texture.generateMipmaps = true;
  texture.userData.linearPixels = true;
  return texture;
}

function chocolateWallTexture() {
  const width = 256, height = 320;
  const random = randomFrom(841);
  const { lerp, smoothstep } = THREE.MathUtils;
  const map = canvasTexture(width, height, ctx => {
    const image = ctx.createImageData(width, height);
    for (let y = 0; y < height; y++) {
      const level = 1 - y / (height - 1);
      const milk = smoothstep(level, .03, .92);
      const edge = smoothstep(level, .958, 1);
      for (let x = 0; x < width; x++) {
        const angle = (x + .5) / width * turn;
        const flow = Math.sin(angle * 3 + level * 4.1);
        const streak = Math.sin(angle * 7 - level * 8 + flow * 1.5);
        const cocoaGrain = random() ** 9;
        const variation = flow * 3.4 + streak * 2.2 - cocoaGrain * 10;
        const offset = (y * width + x) * 4;
        for (let channel = 0; channel < 3; channel++) {
          const body = lerp(cocoa[channel], chocolateMilk[channel], milk);
          image.data[offset + channel] = lerp(body, meniscus[channel], edge) + variation;
        }
        image.data[offset + 3] = 255;
      }
    }
    ctx.putImageData(image, 0, 0);
  });
  map.wrapS = THREE.RepeatWrapping;
  return smoothTexture(map);
}

function chocolateSurfaceTexture() {
  const size = 128;
  return smoothTexture(canvasTexture(size, size, ctx => {
    const surface = ctx.createRadialGradient(64, 64, 2, 64, 64, 64);
    surface.addColorStop(0, '#855238');
    surface.addColorStop(.81, '#8f593e');
    surface.addColorStop(.95, '#976145');
    surface.addColorStop(.985, '#ac7350');
    surface.addColorStop(1, '#9b6346');
    ctx.fillStyle = surface;
    ctx.fillRect(0, 0, size, size);

    const reflection = ctx.createRadialGradient(43, 39, 1, 43, 39, 66);
    reflection.addColorStop(0, 'rgba(227,179,141,.22)');
    reflection.addColorStop(1, 'rgba(227,179,141,0)');
    ctx.fillStyle = reflection;
    ctx.fillRect(0, 0, size, size);
  }));
}

export function icedChocolateMaterials() {
  const top = new THREE.MeshStandardMaterial({ map: chocolateSurfaceTexture(), roughness: .27, side: THREE.DoubleSide });
  top.userData.glassReflection = 'liquid';
  const wall = new THREE.MeshStandardMaterial({ map: chocolateWallTexture(), roughness: .56, userData: { suppressInk: true } });
  return { wall, top };
}
