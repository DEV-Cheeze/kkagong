import * as THREE from './vendor/three.module.min.js';
import { addMesh, canvasTexture, mapped, plane, randomFrom } from './cafe-map.js';

const frontFacing = Math.PI;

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
  const width = 48, height = 48;
  const sky = new THREE.Color(shades[1]);
  const reflectedStreet = new THREE.Color(shades[0]);
  const tone = new THREE.Color();
  return mapped(canvasTexture(width, height, ctx => {
    for (let y = 0; y < height; y += 3) {
      ctx.fillStyle = tone.copy(sky).lerp(reflectedStreet, Math.min(1, .14 + y / height)).getStyle();
      ctx.fillRect(0, y, width, 3);
    }
    ctx.globalAlpha = .25;
    for (let x = -5; x < width;) {
      const span = 9 + Math.floor(random() * 15);
      const top = 24 + Math.floor(random() * 14);
      ctx.fillStyle = shades[2 + Math.floor(random() * 2)];
      ctx.fillRect(x, top, span + 1, height - top);
      ctx.fillRect(x + 2, top - 3, span - 5, 3);
      x += span;
    }
    ctx.globalAlpha = .12;
    ctx.fillStyle = shades[4];
    const reflectedJamb = Math.floor(random() * 25 + 7);
    ctx.fillRect(reflectedJamb, 0, 3, height);
    ctx.fillRect(reflectedJamb + 3, 0, 4, 16);
    ctx.fillRect(0, 1, width, 1);
    ctx.globalAlpha = 1;
  }));
}

