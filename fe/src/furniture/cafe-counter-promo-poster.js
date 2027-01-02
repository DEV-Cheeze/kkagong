import * as THREE from '../vendor/three.module.min.js';
import { box, canvasTexture, groupAt, mapped, plane, randomFrom, roundedBlock } from '../scene-mesh.js';
import { steelEnvironment } from './cafe-steel.js';

const width = .445;
const height = .559;
const thickness = .012;
const styles = {
  cream: { paper: '#fff3db', ink: '#23160f', rule: '#9e7656' },
  rose: { paper: '#fbe0e4', ink: '#261520', rule: '#9d5d70' }
};

function filteredMap(texture) {
  texture.magFilter = THREE.LinearFilter;
  texture.minFilter = THREE.LinearMipmapLinearFilter;
  texture.generateMipmaps = true;
  texture.anisotropy = 8;
  texture.userData.linearPixels = true;
  return texture;
}

function drawHeadline(ctx, copy, ink) {
  ctx.textAlign = 'center';
  ctx.fillStyle = ink;
  const family = 'Georgia, serif';
  const lines = copy.split('\n');
  for (const [i, line] of lines.entries()) {
    const size = i === 0 ? 133 : 147;
    ctx.font = `italic bold ${size}px ${family}`;
    const { width } = ctx.measureText(line);
    if (width > 425) ctx.font = `italic bold ${Math.floor(size * 425 / width)}px ${family}`;
    const y = (lines.length === 1 ? 568 : 518) + i * 145;
    ctx.fillText(line, 384, y);
  }
}

function drawCoffeeCup(ctx, ink, rule) {
  ctx.save();
  ctx.translate(380, 252);
  ctx.lineCap = 'round';
  ctx.lineJoin = 'round';
  ctx.strokeStyle = ink;

  // An open saucer line leaves the bowl and foot readable at a small size.
  ctx.lineWidth = 8;
  ctx.beginPath();
  ctx.moveTo(-64, 24);
  ctx.bezierCurveTo(-98, 27, -94, 40, -59, 46);
  ctx.bezierCurveTo(-19, 55, 56, 53, 89, 42);
  ctx.bezierCurveTo(110, 35, 90, 25, 63, 23);
  ctx.moveTo(-40, 40);
  ctx.quadraticCurveTo(1, 48, 38, 40);
  ctx.stroke();

  ctx.lineWidth = 10;
  ctx.beginPath();
  ctx.moveTo(62, -28);
  ctx.bezierCurveTo(108, -47, 115, -2, 57, 12);
  ctx.moveTo(-63, -36);
  ctx.bezierCurveTo(-60, 4, -43, 30, -23, 35);
  ctx.quadraticCurveTo(-3, 40, 20, 34);
  ctx.bezierCurveTo(45, 29, 60, 2, 63, -36);
  ctx.stroke();

  ctx.lineWidth = 9;
  ctx.beginPath();
  ctx.ellipse(0, -36, 63, 15, 0, 0, Math.PI * 2);
  ctx.stroke();
  ctx.fillStyle = rule;
  ctx.beginPath();
  ctx.ellipse(0, -34, 49, 6, 0, 0, Math.PI * 2);
  ctx.fill();

  ctx.lineWidth = 8;
  ctx.beginPath();
  ctx.moveTo(-16, -61);
  ctx.bezierCurveTo(7, -76, -30, -88, -9, -104);
  ctx.moveTo(15, -63);
  ctx.bezierCurveTo(34, -77, 12, -86, 25, -96);
  ctx.stroke();
  ctx.restore();
}

function posterPrint(copy, { paper, ink, rule }) {
  const texture = canvasTexture(768, 960, ctx => {
    ctx.fillStyle = paper;
    ctx.fillRect(0, 0, 768, 960);
    drawCoffeeCup(ctx, ink, rule);
    drawHeadline(ctx, copy, ink);
    ctx.lineWidth = 10;
    ctx.strokeStyle = rule;
    ctx.strokeRect(31, 31, 706, 898);
  });
  texture.minFilter = THREE.LinearMipmapNearestFilter;
  texture.generateMipmaps = true;
  texture.anisotropy = 8;
  return texture;
}

function woodMaterial(seed) {
  const size = 192;
  const random = randomFrom(seed);
  const fibers = Array.from({ length: size + 1 }, () => random());
  const values = new Uint8Array(size * size);
  const grain = filteredMap(canvasTexture(size, size, ctx => {
    const pixels = ctx.createImageData(size, size);
    for (let y = 0; y < size; y++) for (let x = 0; x < size; x++) {
      const bent = y + 2.8 * Math.sin(x * .029 + y * .057) + 1.4 * Math.sin(x * .063 + y * .11);
      const wave = .5 + .5 * Math.sin(bent * .23);
      const band = Math.max(0, Math.min(size - 1, bent));
      const row = Math.floor(band);
      const fiber = THREE.MathUtils.lerp(fibers[row], fibers[row + 1], band - row);
      const value = .56 * wave ** 3 + .33 * fiber + .11 * random();
      const index = y * size + x;
      values[index] = Math.round(255 * value);
      pixels.data.set([201 - 51 * value, 155 - 49 * value, 110 - 40 * value, 255], index * 4);
    }
    ctx.putImageData(pixels, 0, 0);
  }));
  const relief = filteredMap(canvasTexture(size, size, ctx => {
    const pixels = ctx.createImageData(size, size);
    for (const [i, value] of values.entries()) {
      const grey = 211 - value * .39;
      pixels.data.set([grey, grey, grey, 255], i * 4);
    }
    ctx.putImageData(pixels, 0, 0);
  }));
  relief.colorSpace = THREE.NoColorSpace;
  return new THREE.MeshPhysicalMaterial({ map: grain, roughnessMap: relief, bumpMap: relief, bumpScale: .0014,
    metalness: 0, roughness: .83, envMap: steelEnvironment(), envMapIntensity: .33,
    clearcoat: .20, clearcoatRoughness: .47, userData: { smoothLighting: true, counterShadow: true } });
}

function woodBlock(parent, material, y, z, h, depth) {
  const w = width + .048;
  const block = roundedBlock(parent, material, 0, y, z, w, h, depth, .013);
  const { position, normal, uv } = block.geometry.attributes;
  for (let i = 0; i < position.count; i++) {
    const end = Math.abs(normal.getX(i)) > .72;
    const top = Math.abs(normal.getY(i)) > .53;
    const across = end ? .5 + (position.getZ(i) + z) / .18 : .5 + position.getX(i) / w;
    const grain = top ? .5 + (position.getZ(i) + z) / .18 : .5 + (position.getY(i) + y + z * .18) / .13;
    uv.setXY(i, across, grain);
  }
}

const acrylic = new THREE.MeshPhysicalMaterial({ color: '#e4f1eb', metalness: 0, roughness: .16, ior: 1.49,
  transparent: true, opacity: .36, depthWrite: false, envMapIntensity: .35, clearcoat: .32, clearcoatRoughness: .17,
  userData: { glassFresnel: { base: .065, edge: .72, power: 3.2 }, glassReflection: true } });
const acrylicEdge = new THREE.MeshPhysicalMaterial({ color: '#bed0c8', metalness: 0, roughness: .20,
  transparent: true, opacity: .53, depthWrite: false, clearcoat: .44, clearcoatRoughness: .18,
  userData: { glassFresnel: { base: .34, edge: .82, power: 2.8 }, glassReflection: true } });

export function buildCafeCounterPromoPoster(parent, { copy, tone, seed }) {
  const stand = groupAt(parent);
  stand.name = 'cafe-counter-promo-poster';
  const wood = woodMaterial(seed);
  woodBlock(stand, wood, .016, 0, .032, .142);
  woodBlock(stand, wood, .037, .036, .021, .058);
  woodBlock(stand, wood, .037, -.044, .021, .064);

  // The acrylic sits in the groove, with the print mounted flush on the customer side.
  const frame = groupAt(stand, 0, .030, -.003);
  frame.rotation.x = -.10;
  acrylic.envMap ??= steelEnvironment();
  const panel = box(frame, acrylic, 0, height / 2, 0, width, height, thickness, false);
  panel.name = 'cafe-counter-promo-acrylic';
  panel.renderOrder = 3;
  for (const x of [-width / 2, width / 2]) {
    box(frame, acrylicEdge, x, height / 2, 0, .0022, height, thickness + .001, false).renderOrder = 4;
  }
  box(frame, acrylicEdge, 0, height, 0, width - .003, .0022, thickness + .001, false).renderOrder = 4;

  const paperFinish = mapped(posterPrint(copy, styles[tone]), '#fff', { side: THREE.DoubleSide });
  const paperBottom = .048;
  const print = plane(frame, paperFinish, 0, (height + paperBottom) / 2,
    thickness / 2 + .0018, width, height - paperBottom, false);
  print.name = 'cafe-counter-promo-print';
  print.receiveShadow = true;
}
