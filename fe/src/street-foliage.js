import * as THREE from './vendor/three.module.min.js';
import { box, canvasTexture, groupAt, mapped, plane, randomFrom, rod } from './cafe-map.js';
import { surface, tintGlass } from './street-materials.js';

const foliage = ['#304538', '#405641', '#546b46', '#71884f', '#8d9f58', '#b4bc71', '#c0bc70'];

function leafClusters(seed) {
  const random = randomFrom(seed);
  const width = 118;
  const height = 108;
  const patches = Array.from({ length: 24 }, () => {
    const y = 16 + random() * 72;
    const half = Math.sqrt(Math.max(.04, 1 - ((y - 55) / 48) ** 2)) * 43;
    return [width / 2 + (random() * 2 - 1) * half, y, 10 + random() * 17, 6 + random() * 14];
  });
  return mapped(canvasTexture(width, height, ctx => {
    for (let y = 0; y < height; y++) for (let x = 0; x < width; x++) {
      let crown = -2;
      let cap = 0;
      for (const [cx, cy, rx, ry] of patches) {
        const vy = (y - cy) / ry;
        const amount = 1 - ((x - cx) / rx) ** 2 - vy ** 2;
        if (amount > crown) {
          crown = amount;
          cap = -vy;
        }
      }
      const ripple = Math.sin(x * 1.12 + Math.sin(y * .53) * 3.6) * Math.cos(y * 1.35);
      if (crown + ripple * .145 < 0) continue;
      const light = 2.5 + cap * 1.49 + ripple * .83 + random() * .83 - y / height * .70;
      ctx.fillStyle = foliage[Math.max(0, Math.min(foliage.length - 1, Math.floor(light)))];
      ctx.fillRect(x, y, 1, 1);
      if (cap > .14 && ripple > .65) {
        ctx.fillStyle = foliage[(x + y) % 2 ? 5 : 6];
        ctx.fillRect(x, y, 2, 1);
      }
    }
  }), '#ffffff', { alphaTest: .5, side: THREE.DoubleSide, userData: { streetLeaves: true } });
}

export function streetPlants() {
  const branches = [leafClusters(8846), leafClusters(63311), leafClusters(4519)];
  const shadow = tintGlass('#453d33', .23);
  return {
    shrub(parent, x, y, z, width, height, variant = 0) {
      const bush = groupAt(parent, x, y + height * .48, z, .62 + variant);
      plane(bush, branches[variant % 3], 0, 0, 0, width, height);
      plane(bush, branches[(variant + 1) % 3], 0, .03, .02, width * .94, height * .94).rotation.y = Math.PI / 2;
    },
    tree(parent, x, ground, z, height, seed) {
      const tree = groupAt(parent, x, ground, z, seed % 6 * .29);
      const trunk = '#675039';
      surface(tree, shadow, .26, .009, .11, height * .62, height * .44).renderOrder = 2;
      rod(tree, trunk, [0,0,0], [.04,height*.55,.11], height*.024, 7, false);
      const crown = height * .62;
      for (const [n, hang] of [[0, .69], [1,.77], [2,.80], [3,.89]]) {
        const sign = n % 2 ? 1 : -1;
        const branchX = (n < 2 ? .21 : .09) * height * sign;
        const branchZ = (n % 3 - 1) * .09 * height;
        rod(tree, n < 2 ? trunk : '#746044', [.039,height*(.39+n*.06),.10], [branchX,height*hang,branchZ], height*.012, 5, false);
        const plume = groupAt(tree, branchX, height * hang, branchZ, n * 1.52);
        plane(plume, branches[(seed + n) % 3], 0, 0, 0, crown * (n < 2 ? .78 : .70), crown * .60);
        plane(plume, branches[(seed + n + 1) % 3], 0, .025, 0, crown * .73, crown * .61).rotation.y = Math.PI / 2;
      }
      return tree;
    }
  };
}

export function raisedBed(parent, plants, x, z, w, d, seed, brick) {
  box(parent, brick, x, .268, z, w, .30, d, false);
  box(parent, '#bd9475', x, .433, z, w + .084, .065, d + .091, false);
  box(parent, '#65553f', x, .470, z, w - .135, .026, d - .143, false);
  const rows = Math.max(2, Math.round(Math.max(w, d) / .55));
  for (let i = 0; i < rows; i++) {
    const length = (i + .5) / rows - .5;
    const cross = (i % 2 ? -.13 : .09);
    const sx = w > d ? x + length * (w - .10) : x + cross * d;
    const sz = w > d ? z + cross * w : z + length * (d - .10);
    plants.shrub(parent, sx, .43, sz, .56, .36 + (i % 3) * .09, seed + i);
  }
}
