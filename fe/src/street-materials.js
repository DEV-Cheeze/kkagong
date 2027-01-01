import * as THREE from './vendor/three.module.min.js';
import { addMesh, canvasTexture, mapped, plane, randomFrom } from './cafe-map.js';

const frontFacing = Math.PI;
let facadeRelief;

export function applyStreetFacadeMaterials(buildings) {
  facadeRelief ??= streetTexture(48, 48, ctx => {
    const random = randomFrom(943);
    const pixels = ctx.createImageData(48, 48);
    for (let i = 0; i < pixels.data.length; i += 4) {
      const value = 145 + Math.round((random() - .5) * 35);
      pixels.data.set([value, value, value, 255], i);
    }
    ctx.putImageData(pixels, 0, 0);
  });
  facadeRelief.colorSpace = THREE.NoColorSpace;
  facadeRelief.wrapS = facadeRelief.wrapT = THREE.RepeatWrapping;
  const finishes = new Map();
  for (const building of buildings) building.traverse(mesh => {
    if (!mesh.isMesh) return;
    const original = mesh.material;
    if (!original.isMeshLambertMaterial || original.transparent || original.alphaTest || original.userData.streetLeaves) return;
    if (!finishes.has(original)) {
      const { r, g, b } = original.color;
      const metalTrim = !original.map && r < .36 && b > r * .90 && g > r * .96;
      finishes.set(original, new THREE.MeshStandardMaterial({
        color: original.color, map: original.map, side: original.side,
        bumpMap: metalTrim ? null : facadeRelief, bumpScale: original.map ? .038 : .022,
        roughness: metalTrim ? .45 : original.map ? .87 : .76,
        userData: { ...original.userData, streetFacade: true },
        metalness: metalTrim ? .24 : .035
      }));
    }
    mesh.material = finishes.get(original);
  });
}

function streetTexture(width, height, draw) {
  const map = canvasTexture(width, height, draw);
  // Average subpixel grains and seams at a distance; nearby textures keep their pixel edges.
  map.generateMipmaps = true;
  map.minFilter = THREE.NearestMipmapLinearFilter;
  return map;
}

export function paving(seed, palette, columns, rows, cellW, cellH, stagger = true) {
  const random = randomFrom(seed);
  return mapped(streetTexture(columns * cellW, rows * cellH, ctx => {
    ctx.fillStyle = palette[0];
    ctx.fillRect(0, 0, columns * cellW, rows * cellH);
    for (let y = 0; y < rows; y++) {
      for (let x = -1; x < columns; x++) {
        const left = x * cellW + (stagger && y % 2 ? Math.floor(cellW / 2) : 0);
        const top = y * cellH;
        ctx.fillStyle = palette[1 + Math.floor(random() * (palette.length - 1))];
        ctx.fillRect(left, top, cellW - 1, cellH - 1);
        if (random() > .55) {
          ctx.fillStyle = palette[1];
          ctx.fillRect(left + 1, top + 1, Math.max(1, cellW >> 1), 1);
        }
      }
    }
  }));
}

export function roadMaterial() {
  const random = randomFrom(382);
  const size = 144;
  const map = streetTexture(size, size, ctx => {
    const image = ctx.createImageData(size, size);
    for (let y = 0; y < size; y++) for (let x = 0; x < size; x++) {
      const aggregate = random();
      const grain = aggregate < .052 ? -4 : aggregate > .951 ? 4 : (random() - .5) * 4;
      const variation = 2 * Math.sin(x * Math.PI * 4 / size) * Math.cos(y * Math.PI * 2 / size);
      const i = (y * size + x) * 4;
      image.data[i] = 72 + grain + variation;
      image.data[i + 1] = 70 + grain + variation;
      image.data[i + 2] = 68 + grain + variation;
      image.data[i + 3] = 255;
    }
    ctx.putImageData(image, 0, 0);
  });
  map.wrapS = map.wrapT = THREE.RepeatWrapping;
  return mapped(map, '#ffffff', { userData: { streetSurface: true } });
}

export function surface(parent, color, x, y, z, w, d) {
  const mesh = plane(parent, color, x, y, z, w, d);
  mesh.rotation.x = -Math.PI / 2;
  return mesh;
}

export function face(parent, color, x, y, z, w, h, rotation = frontFacing) {
  const mesh = plane(parent, color, x, y, z, w, h);
  mesh.rotation.y = rotation;
  return mesh;
}

export function polygonOnFloor(parent, color, points, height) {
  if (points.length < 3) return;
  const shape = new THREE.Shape(points.map(([x, z]) => new THREE.Vector2(x, -z)));
  const mesh = addMesh(parent, new THREE.ShapeGeometry(shape), color, 0, height, 0, false);
  mesh.rotation.x = -Math.PI / 2;
  return mesh;
}

export function floorPaving(parent, material, outline, height = .118, tileWidth = 1.54, tileDepth = 1.98) {
  material.map.wrapS = material.map.wrapT = THREE.RepeatWrapping;
  const mesh = polygonOnFloor(parent, material, outline, height);
  const uv = mesh.geometry.getAttribute('uv');
  for (let i = 0; i < uv.count; i++) uv.setXY(i, uv.getX(i) / tileWidth, uv.getY(i) / tileDepth);
}

export function tintGlass(color, opacity) {
  return new THREE.MeshBasicMaterial({
    color, opacity, transparent: true, depthWrite: false, side: THREE.DoubleSide
  });
}

export function translucentGlass(panes, opacity) {
  return panes.map(source => {
    const glass = source.clone();
    glass.transparent = true;
    glass.depthWrite = false;
    glass.opacity = opacity;
    return glass;
  });
}

export function textPanel(text, paper, color, width = 128, height = 22) {
  const texture = canvasTexture(width, height, ctx => {
    ctx.fillStyle = paper;
    ctx.fillRect(0, 0, width, height);
    ctx.font = 'bold 16px "Noto Sans KR", "Malgun Gothic", sans-serif';
    ctx.textAlign = 'center';
    ctx.textBaseline = 'middle';
    ctx.fillStyle = color;
    ctx.fillText(text, width / 2, height / 2 + 1, width - 8);
  });
  return mapped(texture);
}

export function reflectedGlass(seed, shades) {
  const random = randomFrom(seed);
  const width = 32, height = 32;
  const interior = new THREE.Color(shades[0]);
  const edges = new THREE.Color(shades[2]);
  const tone = new THREE.Color();
  const map = streetTexture(width, height, ctx => {
    for (let y = 0; y < height; y++) {
      ctx.fillStyle = tone.copy(interior).lerp(edges, .16 + y / height * .55).getStyle();
      ctx.fillRect(0, y, width, 1);
    }
    ctx.globalAlpha = .17;
    ctx.fillStyle = shades[3];
    ctx.fillRect(0, 0, 2 + Math.floor(random() * 4), height);
    ctx.fillRect(width - 3, 0, 3, height);
    ctx.fillRect(0, 0, width, 2);
  });
  return new THREE.MeshPhysicalMaterial({
    map, roughness: .17, metalness: .035, clearcoat: .55, clearcoatRoughness: .19,
    userData: { streetGlass: 'pane' }
  });
}
