import * as THREE from '../../vendor/three.module.min.js';
import { box, canvasTexture, lathe, mapped, plane } from '../../scene-mesh.js';

const ceramic = new THREE.MeshLambertMaterial({ color: '#f4f2ea', emissive: '#bbcdd0', emissiveIntensity: .045 });
export const cafeScriptFont = '"Dancing Script", "Segoe Script", "Apple Chancery", cursive';

export async function loadDessertLabelFont() {
  const url = new URL('../../assets/dancing-script.ttf', import.meta.url);
  try {
    const face = new FontFace('Dancing Script', `url("${url.href}")`, { weight: '400 700' });
    document.fonts.add(await face.load());
  } catch {
    // A missing font asset should not prevent the café from loading.
  }
}

export function displayPlate(parent, radius = .155) {
  lathe(parent, ceramic, [
    [0, .001], [radius * .63, .001], [radius * .69, .005], [radius * .81, .010],
    [radius * .94, .017], [radius, .025], [radius * .985, .030], [radius * .94, .028],
    [radius * .81, .020], [radius * .66, .016], [0, .016]
  ], 0, 0, 0, 32);
}

export function dessertLabel(parent, x, y, z, lines) {
  const paper = mapped(canvasTexture(96, 82, ctx => {
    ctx.fillStyle = '#f1ece0';
    ctx.fillRect(0, 0, 96, 82);
    ctx.fillStyle = '#574b3d';
    ctx.textAlign = 'center';
    const size = lines.length === 1 ? 29 : 26;
    ctx.font = `700 ${size}px ${cafeScriptFont}`;
    const width = Math.max(...lines.map(line => ctx.measureText(line).width));
    if (width > 83) ctx.font = `700 ${Math.floor(size * 83 / width)}px ${cafeScriptFont}`;
    lines.forEach((line, index) => ctx.fillText(line, 48, (lines.length === 1 ? 39 : 28) + index * 22));
    ctx.fillStyle = '#a69f8d';
    ctx.fillRect(25, 60, 46, 2);
    ctx.fillRect(33, 68, 30, 2);
  }), '#ffffff', { side: THREE.DoubleSide });
  box(parent, '#d9d2bb', x, y + .008, z + .009, .101, .016, .046);
  plane(parent, paper, x, y + .049, z, .118, .093, true).rotation.x = -.20;
}
