import * as THREE from '../vendor/three.module.min.js';
import { counterTop } from '../cafe-counter-layout.js';
import { addMesh, box, canvasTexture, randomFrom } from '../scene-mesh.js';

let oakFinish;

function grainSample(fibers, position) {
  const index = Math.floor(position);
  const fraction = position - index;
  const left = THREE.MathUtils.euclideanModulo(index, fibers.length);
  return THREE.MathUtils.lerp(fibers[left], fibers[(left + 1) % fibers.length], fraction * fraction * (3 - 2 * fraction));
}

function counterOak() {
  if (oakFinish) return oakFinish;
  const width = 512, height = 256;
  const random = randomFrom(82471);
  const bands = Float32Array.from({ length: 20 }, random);
  const fibers = Float32Array.from({ length: 145 }, random);
  const pores = Float32Array.from({ length: 512 }, random);
  const grain = new Float32Array(width * height);
  for (let y = 0; y < height; y++) {
    const along = 2 * Math.PI * y / height;
    for (let x = 0; x < width; x++) {
      const across = x / width;
      const phase = 2 * Math.PI * across;
      const bend = .0045 * Math.sin(along + 3 * phase) + .0015 * Math.sin(2 * along - 7 * phase);
      const u = across + bend;
      const pore = grainSample(pores, u * pores.length) ** 4;
      const poreLength = .52 + .48 * Math.cos(2 * along + 77 * phase);
      grain[y * width + x] = .39 * grainSample(bands, u * bands.length)
        + .45 * grainSample(fibers, u * fibers.length) + .16 * (1 - pore * poreLength);
    }
  }

  function texture(channel) {
    const map = canvasTexture(width, height, ctx => {
      const image = ctx.createImageData(width, height);
      for (let i = 0; i < grain.length; i++) {
        const sample = grain[i] - .5;
        const index = 4 * i;
        if (channel === 'color') {
          image.data[index] = 201 + 43 * sample;
          image.data[index + 1] = 161 + 53 * sample;
          image.data[index + 2] = 116 + 57 * sample;
        } else {
          const value = 176 - 51 * sample;
          image.data[index] = image.data[index + 1] = image.data[index + 2] = value;
        }
        image.data[index + 3] = 255;
      }
      ctx.putImageData(image, 0, 0);
    });
    map.colorSpace = channel === 'color' ? THREE.SRGBColorSpace : THREE.NoColorSpace;
    map.wrapS = map.wrapT = THREE.RepeatWrapping;
    map.magFilter = THREE.LinearFilter;
    map.minFilter = THREE.LinearMipmapLinearFilter;
    map.generateMipmaps = true;
    map.anisotropy = 8;
    return map;
  }

  const relief = texture('relief');
  const wood = new THREE.MeshPhysicalMaterial({
    map: texture('color'), bumpMap: relief, bumpScale: .0015, roughnessMap: relief,
    metalness: 0, roughness: .82, clearcoat: .23, clearcoatRoughness: .38,
    userData: { counterWood: true }
  });
  const worktop = wood.clone();
  worktop.userData.counterFinish = true;
  oakFinish = { wood, worktop };
  return oakFinish;
}

function woodMesh(parent, geometry, material, x, y, z, horizontalGrain, shadow = true) {
  const { position, normal, uv } = geometry.attributes;
  for (let i = 0; i < position.count; i++) {
    const px = position.getX(i) + x;
    const py = position.getY(i) + y;
    const pz = position.getZ(i) + z;
    const end = Math.abs(normal.getX(i)) > .5;
    const top = Math.abs(normal.getY(i)) > .5;
    const across = horizontalGrain ? (top || end ? pz : py) : (end ? pz : px);
    const along = horizontalGrain ? (end ? py : px) : (top ? pz : py);
    uv.setXY(i, across / 1.65, along / 2.35);
  }
  return addMesh(parent, geometry, material, x, y, z, shadow);
}

export function addCafeCounterPanel(parent, x, y, z, width, height, depth) {
  return woodMesh(parent, new THREE.BoxGeometry(width, height, depth), counterOak().wood, x, y, z, false);
}

const slabThickness = .046;

export function buildCafeCounterSlab(parent, x, surface, z, width, depth) {
  const { wood, worktop } = counterOak();
  const finishHeight = .0015;
  const slab = new THREE.BoxGeometry(width, slabThickness + finishHeight, depth);
  const bottom = surface - slabThickness;
  const top = surface + finishHeight;
  const position = slab.getAttribute('position');
  for (let i = 0; i < position.count; i++) position.setY(i, position.getY(i) > 0 ? top : bottom);
  // Split the finish from the rim at the same vertices, so there is no gap at grazing angles.
  const normals = slab.getAttribute('normal');
  const indices = Array.from(slab.index.array);
  const carcass = slab.clone().setIndex(indices.filter(vertex => normals.getY(vertex) !== 1));
  carcass.clearGroups();
  slab.setIndex(indices.filter(vertex => normals.getY(vertex) === 1));
  slab.clearGroups();
  woodMesh(parent, carcass, wood, x, 0, z, true);
  woodMesh(parent, slab, surface === counterTop.level ? worktop : wood, x, 0, z, true);
}

export function buildCafeCounterSection(parent, left, right, surface, front, depth) {
  const x = (left + right) / 2;
  const width = right - left;
  const z = front - depth / 2;
  const bottom = .107;
  const top = surface - slabThickness;
  const panelCount = Math.round(width / 1.30);
  const panelWidth = (width - .060) / panelCount;
  const panelY = (bottom + top) / 2;
  const seam = .020;
  for (let i = 0; i < panelCount; i++) {
    const panelX = x + (i - (panelCount - 1) / 2) * panelWidth;
    addCafeCounterPanel(parent, panelX, panelY, front - .043, panelWidth - seam, top - bottom, .042);
    if (i > 0) box(parent, '#71563c', panelX - panelWidth / 2, panelY, front - .029,
      seam, top - bottom, .012);
  }
  const end = left === counterTop.left ? left + .039 : right - .039;
  addCafeCounterPanel(parent, end, panelY, z, .042, top - bottom, depth - .081);
  addCafeCounterPanel(parent, x, top - .019, z, width - .080, .038, depth - .130);
  buildCafeCounterSlab(parent, x, surface, z, width, depth);
}
