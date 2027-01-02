import * as THREE from '../vendor/three.module.min.js';
import { mergeGeometries } from '../vendor/BufferGeometryUtils.js';
import { addMesh, canvasTexture, groupAt, mapped, randomFrom } from '../scene-mesh.js';

const palettes = {
  green: ['#91875d', '#a79d6b', '#807a4f'],
  roasted: ['#825033', '#a46943', '#693f2b']
};
const dimensions = [-1, -.83, -.49, 0, .49, .83, 1];
const cuts = [0, .15, .31, .445, .5, .555, .69, .85, 1];

function beanGeometry() {
  const points = [], uvs = [], indices = [];
  for (const [row, x] of dimensions.entries()) {
    const fullness = Math.sqrt(Math.max(0, 1 - x * x));
    for (const [index, v] of cuts.entries()) {
      const angle = (v - .5) * 2 * Math.PI;
      const crease = v === .5 ? .22 * fullness : 0;
      points.push(x, fullness * Math.cos(angle) * .49 - crease,
        .64 * fullness * Math.sin(angle) + .065 * Math.sin(x * Math.PI));
      uvs.push((x + 1) / 2, v);
      if (row === dimensions.length - 1 || index === cuts.length - 1) continue;
      const a = row * cuts.length + index, b = a + cuts.length;
      indices.push(a, a + 1, b, b, a + 1, b + 1);
    }
  }
  const geometry = new THREE.BufferGeometry();
  geometry.setAttribute('position', new THREE.Float32BufferAttribute(points, 3));
  geometry.setAttribute('uv', new THREE.Float32BufferAttribute(uvs, 2));
  geometry.setIndex(indices);
  geometry.computeVertexNormals();
  return geometry;
}

const bean = beanGeometry();
const looseBean = bean.clone();
const looseBeanUV = looseBean.attributes.uv;
for (let i = 0; i < looseBeanUV.count; i++) looseBeanUV.setX(i, (25 + looseBeanUV.getX(i) * 22) / 72);
const materials = new Map();

function beanMaterial(tone) {
  if (!materials.has(tone)) {
    const atlas = canvasTexture(72, 28, ctx => {
      for (const [variant, color] of palettes[tone].entries()) {
        ctx.fillStyle = color;
        ctx.fillRect(variant * 24, 0, 24, 28);
        ctx.strokeStyle = tone === 'green' ? '#625836' : '#4a2b1c';
        ctx.beginPath();
        ctx.moveTo(variant * 24 + 2, 15);
        ctx.bezierCurveTo(variant * 24 + 9, 11, variant * 24 + 15, 15, variant * 24 + 22, 13);
        ctx.stroke();
      }
    });
    materials.set(tone, mapped(atlas, '#ffffff', { flatShading: false }));
  }
  return materials.get(tone);
}

export function makeCoffeeBean(parent, tone, size = .017) {
  const mesh = addMesh(parent, looseBean, beanMaterial(tone), 0, 0, 0, false);
  mesh.scale.setScalar(size);
  return mesh;
}

// Pack individual bean meshes into small groups to keep the same geometry in both renderers.
export function buildCoffeeBeanStack(parent, { name, radiusAt, layers, seed, size = .017, zScale = 1, tone = 'roasted' }) {
  const model = groupAt(parent);
  model.name = name;
  const random = randomFrom(seed);
  const packing = size * 1.83;
  const position = new THREE.Vector3(), rotation = new THREE.Quaternion(), scale = new THREE.Vector3();
  const angles = new THREE.Euler(), transform = new THREE.Matrix4();
  const batches = [];
  let beans = 0;
  for (let layer = 0; layer < layers; layer++) {
    const height = size * (.44 + layer * .94);
    const radius = radiusAt(height) - size * .63;
    const pieces = [];
    const grid = Math.floor(radius / packing) + 1;
    for (let row = -grid; row <= grid; row++) for (let col = -grid; col <= grid; col++) {
      const x = (col + (row % 2 ? .5 : 0) + (layer % 2 ? .37 : 0) + (random() - .5) * .40) * packing;
      const z = (row + (layer % 2 ? .42 : 0) + (random() - .5) * .39) * packing * .84;
      if (x * x + z * z > radius * radius) continue;
      const unit = size * (.81 + .32 * random());
      const heightVariation = layer === 0 ? .24 : .61;
      position.set(x, height + (random() - .5) * size * heightVariation, z * zScale);
      rotation.setFromEuler(angles.set((random() - .5) * .52, random() * 2 * Math.PI, (random() - .5) * .42));
      scale.set(unit, unit * (.85 + random() * .25), unit * (.84 + random() * .26));
      const geometry = bean.clone().applyMatrix4(transform.compose(position, rotation, scale));
      const variant = Math.floor(random() * 3);
      const uv = geometry.attributes.uv;
      for (let i = 0; i < uv.count; i++) uv.setX(i, (variant * 24 + 1 + uv.getX(i) * 22) / 72);
      pieces.push({ geometry, order: Math.hypot(x, z + radius * .24) * .55 + random() * radius });
    }
    pieces.sort((a, b) => a.order - b.order);
    const step = Math.ceil(pieces.length / (pieces.length > 20 ? 4 : 2));
    for (let i = 0; i < pieces.length; i += step) {
      const chunk = pieces.slice(i, i + step).map(({ geometry }) => geometry);
      const mesh = addMesh(model, mergeGeometries(chunk), beanMaterial(tone), 0, 0, 0, false);
      mesh.visible = false;
      for (const geometry of chunk) geometry.dispose();
      batches.push({ mesh, threshold: beans + chunk.length / 2, end: beans + chunk.length, layer });
      beans += chunk.length;
    }
  }
  let previousAmount, previousColor, previousMovement;
  return {
    setFill(fill, movement = 0, elapsed = 0, color = tone) {
      const amount = beans * THREE.MathUtils.clamp(fill, 0, 1);
      if (!movement && !previousMovement && amount === previousAmount && color === previousColor) return;
      previousAmount = amount;
      previousColor = color;
      previousMovement = movement;
      const material = beanMaterial(color);
      for (const [i, { mesh, threshold, end, layer }] of batches.entries()) {
        mesh.visible = amount >= threshold;
        if (!mesh.visible) continue;
        mesh.material = material;
        // Beans near the free surface move slightly with the grinder or the cooling arm.
        const shake = movement * (1 - THREE.MathUtils.smoothstep(amount - end, 0, 36));
        mesh.position.y = size * .18 * shake * Math.sin(elapsed / 85 + i * 1.76);
        mesh.rotation.y = .035 * shake * Math.sin(elapsed / 170 + layer);
      }
    }
  };
}
