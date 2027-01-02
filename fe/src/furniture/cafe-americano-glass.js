import * as THREE from '../vendor/three.module.min.js';
import { addMesh, canvasTexture, randomFrom } from '../scene-mesh.js';
import { buildIcedGlass, liquidSurfaceMaterial, opticalCupMaterial } from './cafe-iced-glass.js';

export const americanoGlass = { base: .080, rim: .088, wall: .0024, bottom: .016, lip: .366 };
export const americanoGlassSides = 64;
const clear = { transparent: true, depthWrite: false };
const strawStart = new THREE.Vector3(-.033, .020, -.037);
const strawTip = new THREE.Vector3(-.049, .519, -.040);
export const americanoTabletopSize = [.070, strawTip.y * .7];
const strawAxis = strawTip.clone().sub(strawStart);
const strawLength = strawAxis.length();
const strawAngle = new THREE.Quaternion().setFromUnitVectors(new THREE.Vector3(0, 1, 0), strawAxis.normalize());
const strawGeometry = new THREE.LatheGeometry([
  [0, 0], [.0058, 0], [.0058, strawLength - .0008], [.0054, strawLength],
  [.0042, strawLength], [.0039, strawLength - .012], [0, strawLength - .012]
].map(([r, y]) => new THREE.Vector2(r, y)), 16);
const strawFinish = new THREE.MeshStandardMaterial({ color: '#16171a', roughness: .37 });

function coffeeWallTexture() {
  const tones = ['#120707', '#1d0908', '#2c0c09', '#3e100b', '#51150e', '#651c10', '#7c2613', '#9a3519'];
  const width = 64, height = 56;
  return canvasTexture(width, height, context => {
    const random = randomFrom(645);
    for (let x = 0; x < width; x++) {
      const angle = Math.PI * 2 * x / width;
      const clearPatch = (.5 + .5 * Math.sin(angle * 2 + .9)) ** 3;
      for (let y = 0; y < height; y++) {
        const level = 1 - y / (height - 1);
        const warmth = (level ** 1.65 * 4.8 + clearPatch * level * 1.5)
          + .32 * Math.sin(angle * 3 + level * 5.2) * level;
        const grain = random();
        const shade = Math.min(tones.length - 1, Math.max(0, Math.floor(warmth + grain * .38)));
        context.globalAlpha = 1 - (.10 + clearPatch * .075) * level ** 1.4;
        context.fillStyle = tones[shade];
        context.fillRect(x, y, 1, 1);
      }
    }
  });
}

function coffeeSurfaceTexture() {
  const size = 48;
  return canvasTexture(size, size, context => {
    const random = randomFrom(437);
    for (let y = 0; y < size; y++) {
      for (let x = 0; x < size; x++) {
        const dx = (x + .5 - size / 2) / (size / 2);
        const dy = (y + .5 - size / 2) / (size / 2);
        const radius = Math.hypot(dx, dy);
        const angle = Math.atan2(dy, dx);
        const glint = Math.sin(angle * 2 + .8) + .36 * Math.cos(angle * 5);
        const grain = random();
        if (radius >= .894) {
          context.fillStyle = radius >= .962 ? '#d28c42' : glint + grain * .24 > .55 ? '#dc994b' : '#9d4b22';
          context.globalAlpha = radius >= .962 ? .96 : .74;
        } else {
          const warmth = .3 * glint + .64 * radius + grain * .23;
          context.fillStyle = warmth > .7 ? '#743016' : warmth > .36 ? '#512013' : '#30120e';
          context.globalAlpha = .66;
        }
        context.fillRect(x, y, 1, 1);
      }
    }
  });
}

export function buildAmericanoGlass(parent) {
  const { base, rim, wall, bottom, lip } = americanoGlass;
  const baseUnderside = .003;
  const shell = [[base, .015], [base + .002, .031], [rim, lip - .002]];
  const interior = [[0, bottom], [base - wall, bottom], [base - wall, .032], [rim - wall, lip - .001]];
  const baseEdge = [[0, baseUnderside], [base - .006, baseUnderside], [base - .002, .005], [base, .009], [base, .015]];
  const lipEdge = [[rim, lip - .002], [rim + .0006, lip - .0007], [rim, lip + .0006],
    [rim - wall + .0004, lip + .0006], [rim - wall, lip - .001]];
  buildIcedGlass(parent, { name: 'americano', sides: americanoGlassSides,
    wall, bottom, shell, interior, heel: baseEdge, rim: lipEdge });
}

export function addAmericanoStraw(parent) {
  const straw = addMesh(parent, strawGeometry, strawFinish, ...strawStart.toArray(), false);
  straw.quaternion.copy(strawAngle);
  return straw;
}

export function americanoLiquidMaterials() {
  return {
    wall: opticalCupMaterial('#ffffff', .965, 2, 1.333, .083, [1.44, 3.10, 4.22], { map: coffeeWallTexture() }),
    top: liquidSurfaceMaterial(coffeeSurfaceTexture(), { distance: .047, absorption: [.36, .98, 1.67] }),
    back: new THREE.MeshLambertMaterial({ ...clear, color: '#542017', opacity: .43, side: THREE.BackSide })
  };
}
