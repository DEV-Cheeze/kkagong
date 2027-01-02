import * as THREE from '../vendor/three.module.min.js';
import { canvasTexture, randomFrom } from '../scene-mesh.js';
import { buildIcedGlass, glassInnerRadius, icedGlassSides } from './cafe-iced-glass.js';

export const matchaGlass = { bottom: .022, lip: .352, full: .331, wall: .0032, foamRise: .039 };
export const matchaStraw = {
  start: new THREE.Vector3(.018, .041, .059), tip: new THREE.Vector3(.032, .468, .073), color: '#384c35'
};
const { bottom, lip, wall } = matchaGlass;
const shell = [[.073, bottom], [.086, .030], [.099, .043], [.111, .063], [.119, .088],
  [.122, .115], [.121, .145], [.118, .180], [.113, .220], [.107, .264], [.101, .309], [.097, lip - .002]];
const heel = [[0, .004], [.051, .004], [.061, .006], [.067, .011], shell[0]];
const rim = [shell.at(-1), [.0973, lip - .0007], [.097, lip + .0004], [.095, lip + .0004],
  [.094, lip - .0005], [.0938, lip - .002]];
const interior = [[0, bottom], ...shell.map(([radius, y]) => [radius - wall, y])];
const wallFresnel = { base: .041, edge: .91, power: 2.8 };
export const matchaTabletopSize = [Math.max(...shell.map(([radius]) => radius)) * .7, (matchaStraw.tip.y + .002) * .7];

export function matchaLiquidRadius(y) {
  return glassInnerRadius(shell, wall, y);
}

export function buildMatchaGlass(parent) {
  buildIcedGlass(parent, { name: 'matcha', sides: icedGlassSides, wall, bottom, shell, interior, heel, rim, wallFresnel });
}

const concentrate = [24, 58, 19];
const matchaColor = [105, 143, 51];
const blendedMilk = [160, 183, 95];
const foamColor = [255, 255, 249];

function matchaWallTexture() {
  const width = 128, height = 144;
  const texture = canvasTexture(width, height, ctx => {
    const image = ctx.createImageData(width, height);
    const random = randomFrom(403);
    const { smoothstep, lerp } = THREE.MathUtils;
    for (let x = 0; x < width; x++) {
      const angle = x / width * Math.PI * 2;
      const foamEdge = .892 + .012 * Math.sin(angle * 3 + .4) + .006 * Math.sin(angle * 11 + .8);
      for (let y = 0; y < height; y++) {
        const level = 1 - y / (height - 1);
        const ribbons = Math.sin(angle * 7 + level * 4) + .38 * Math.sin(angle * 13 - level * 6);
        const swirl = .034 * Math.sin(angle * 3 + level * 5) + .029 * ribbons;
        const dilution = smoothstep(level + .40 * swirl, .075, .40);
        const blend = smoothstep(level + swirl, .26, .76);
        // Milk streaks stay matcha-colored below the thin white foam band.
        const marbling = smoothstep(level, .19, .63) * (5 * ribbons + 2 * Math.sin(angle * 19 + level * 7));
        const foam = smoothstep(level, foamEdge - .012, foamEdge + .024);
        const grain = random();
        const variation = (grain - .5) * 5 + marbling * (1 - foam);
        const leafFleck = grain > .981 ? (1 - smoothstep(level, .13, .30)) * 26 : 0;
        const bubble = grain < .014 ? 13 * foam : 0;
        const offset = (y * width + x) * 4;
        for (let channel = 0; channel < 3; channel++) {
          const tea = lerp(concentrate[channel], matchaColor[channel], dilution);
          const mixed = lerp(tea, blendedMilk[channel], blend);
          image.data[offset + channel] = lerp(mixed, foamColor[channel], foam) + variation - leafFleck - bubble;
        }
        image.data[offset + 3] = 255;
      }
    }
    ctx.putImageData(image, 0, 0);
  });
  texture.magFilter = texture.minFilter = THREE.LinearFilter;
  texture.wrapS = THREE.RepeatWrapping;
  texture.userData.linearPixels = true;
  return texture;
}

function matchaFoamTexture() {
  const size = 96;
  return canvasTexture(size, size, ctx => {
    const random = randomFrom(389);
    const cream = ctx.createRadialGradient(42, 41, 5, 48, 48, 48);
    cream.addColorStop(0, '#fffefa');
    cream.addColorStop(.77, '#fffdf3');
    cream.addColorStop(1, '#f5f1e3');
    ctx.fillStyle = cream;
    ctx.fillRect(0, 0, size, size);
    const powder = ['#4e6523', '#708637', '#9aab4c'];
    for (let i = 0; i < 460; i++) {
      const angle = random() * Math.PI * 2;
      const radius = 38 * random() ** .87;
      const x = 44 + Math.cos(angle) * radius;
      const y = 43 + Math.sin(angle) * radius * .80;
      ctx.globalAlpha = .48 + random() * .41;
      ctx.fillStyle = powder[i % powder.length];
      const speck = random() > .88 ? 2 : 1;
      ctx.fillRect(Math.floor(x), Math.floor(y), speck, 1);
    }
  });
}

export function matchaLiquidMaterials() {
  return {
    wall: new THREE.MeshLambertMaterial({ map: matchaWallTexture() }),
    top: new THREE.MeshLambertMaterial({ map: matchaFoamTexture(), side: THREE.DoubleSide })
  };
}
