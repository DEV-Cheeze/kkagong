import { cylinder, groupAt, plane, randomFrom, rod } from '../scene-mesh.js';

export function buildPlant(parent, leafMaterials, seed, x, z, size, potColor, heightOffset = 0) {
  const g = groupAt(parent, x, heightOffset, z);
  g.scale.setScalar(size);
  const random = randomFrom(seed);
  cylinder(g, '#6a5848', 0, .036, 0, .25, .071, 10, .23);
  cylinder(g, potColor, 0, .201, 0, .272, .292, 10, .187);
  cylinder(g, potColor, 0, .341, 0, .292, .073, 10, .281);
  cylinder(g, '#4d3e2d', 0, .381, 0, .263, .017, 10);
  rod(g, '#546149', [0, .35, 0], [.11, 1.54, .02], .035);

  for (let i = 0; i < 10; i++) {
    const azimuth = i * 2.399 + random() * .52;
    const baseY = .51 + i * .103;
    const reach = .33 + random() * .33 - i * .017;
    const xTip = Math.cos(azimuth) * reach + .06;
    const zTip = Math.sin(azimuth) * reach;
    const yTip = baseY + .22 + random() * .15;
    rod(g, '#657452', [.04, baseY, 0], [xTip, yTip, zTip], .019);
    for (let j = 0; j < 3; j++) {
      const s = .46 + j * .255;
      const len = .30 + random() * .20;
      const leafYaw = -azimuth + (j % 2 ? -.71 : .72);
      const bud = groupAt(g, xTip * s, baseY + (yTip - baseY) * s, zTip * s, leafYaw);
      bud.rotation.z = -.08 - random() * .28;
      const leaf = plane(bud, leafMaterials[(i + j) % leafMaterials.length], len * .38, 0, 0, len, len * (.60 + random() * .22), true);
      leaf.rotation.x = -Math.PI / 2 + (random() - .46) * .88;
    }
  }
}
