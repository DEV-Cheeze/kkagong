import * as THREE from '../vendor/three.module.min.js';
import { addMesh, canvasTexture, groupAt, randomFrom } from '../scene-mesh.js';
import { overlapsCup, overlapsTabletopAreas, tabletopPropArea } from './tabletop-collision.js';

const size = .19;
const thickness = .002;
const curlRadius = .031;
const footprint = { halfWidth: .101, front: .101, back: .101, height: .056 };
const corners = [-1, 1];
const turns = [0, -Math.PI / 8, Math.PI / 8, Math.PI / 4];
const noteScales = [1, .84, .70, .60, .54];
const nearbyScore = .045;
let lastSeat;
const candidatesByScale = new Map();

function fitsTable(area, top, halfWidth, halfDepth, halfStraight) {
  for (const side of corners) {
    for (const end of corners) {
      const across = side * area.halfWidth;
      const along = end * area.halfDepth;
      const x = Math.abs(area.x - top.x + area.cos * across + area.sin * along);
      const z = Math.abs(area.z - top.z - area.sin * across + area.cos * along);
      if (top.depth ? x > halfWidth || z > halfDepth
        : (x / halfWidth) ** 2 + (Math.max(0, z - halfStraight) / (halfDepth - halfStraight)) ** 2 > 1) {
        return false;
      }
    }
  }
  return true;
}

function noteCandidates(seat, scale) {
  const top = seat.tabletop;
  const halfWidth = top.surfaceSize[0] / 2 - .005;
  const halfDepth = top.surfaceSize[1] / 2 - .005;
  const halfStraight = (top.straightLength ?? 0) / 2;
  const yaw = seat.heading + Math.PI;
  const cos = Math.cos(yaw);
  const sin = Math.sin(yaw);
  const shortRadius = Math.min(halfWidth, halfDepth - halfStraight);
  const preferredSide = Math.min(.28, shortRadius * .71);
  const preferredForward = (seat.x - top.x) * sin + (seat.z - top.z) * cos - shortRadius * .65;
  const step = (scale <= .6 ? .024 : .028) * scale;
  const columns = Math.floor((halfWidth - footprint.halfWidth * scale) / step);
  const rows = Math.floor((halfDepth - footprint.front * scale) / step);
  const candidates = [];
  for (let column = -columns; column <= columns; column++) {
    for (let row = -rows; row <= rows; row++) {
      const x = top.x + column * step;
      const z = top.z + row * step;
      const dx = x - seat.x;
      const dz = z - seat.z;
      const side = dx * cos - dz * sin;
      const forward = -dx * sin - dz * cos;
      // Keep the note in the seated view, with a slight preference for the left.
      const distance = (Math.abs(side) - preferredSide) ** 2 * 4 + (forward - preferredForward) ** 2 * 1.5;
      const sidePenalty = side > 0 ? .018 : 0;
      for (const turn of turns) {
        const spot = { x, z, yaw: yaw + turn, scale };
        const area = tabletopPropArea(spot, top.y, footprint);
        if (!fitsTable(area, top, halfWidth, halfDepth, halfStraight)) continue;
        const score = distance + sidePenalty + Math.abs(turn) * .013;
        candidates.push({ spot, area, score });
      }
    }
  }
  candidates.sort((a, b) => a.score - b.score);
  return candidates;
}

export function findCheerNoteSpot(seat, occupied) {
  if (lastSeat !== seat) {
    candidatesByScale.clear();
    lastSeat = seat;
  }
  let fallback;
  for (const scale of noteScales) {
    if (!candidatesByScale.has(scale)) candidatesByScale.set(scale, noteCandidates(seat, scale));
    for (const candidate of candidatesByScale.get(scale)) {
      const { spot, area, score } = candidate;
      if (fallback && score >= fallback.score) break;
      if (occupied.some(({ cup, prop }) => (cup && overlapsCup(area, cup))
        || (prop && overlapsTabletopAreas(area, prop)))) continue;
      // Try a smaller note before settling on a spot farther from the seat.
      if (score <= nearbyScore) return spot;
      fallback = candidate;
      break;
    }
  }
  return fallback?.spot;
}

const paperPixels = 32;
const atlasHeight = paperPixels + 2;

function paperMaterial() {
  const map = canvasTexture(paperPixels, atlasHeight, context => {
    const random = randomFrom(145);
    const pixels = context.createImageData(paperPixels, paperPixels);
    for (let y = 0; y < paperPixels; y++) {
      for (let x = 0; x < paperPixels; x++) {
        const grain = Math.floor(random() * 5) - 2;
        const warmth = Math.floor(x / 8);
        const adhesive = y < 4;
        const i = (y * paperPixels + x) * 4;
        pixels.data[i] = 253 + grain;
        pixels.data[i + 1] = (adhesive ? 239 : 229) - warmth + grain;
        pixels.data[i + 2] = (adhesive ? 163 : 126) - 2 * warmth + grain;
        pixels.data[i + 3] = 255;
      }
    }
    context.putImageData(pixels, 0, 0);
    context.fillStyle = '#e5b34f';
    context.fillRect(0, paperPixels, paperPixels, 1);
    context.fillStyle = '#eacb68';
    context.fillRect(0, paperPixels + 1, paperPixels, 1);
  });

  const roughnessMap = canvasTexture(paperPixels, atlasHeight, context => {
    context.fillStyle = '#e9e9e9';
    context.fillRect(0, 0, paperPixels, atlasHeight);
    context.fillStyle = '#d2d2d2';
    context.fillRect(0, 0, paperPixels, 4);
  });
  roughnessMap.colorSpace = THREE.NoColorSpace;
  return new THREE.MeshStandardMaterial({
    map, roughnessMap, roughness: 1, metalness: 0,
    userData: { propContour: true, outlineSlots: true, tabletopPaper: true }
  });
}

function paperGeometry(slot) {
  const segments = 14;
  const geometry = new THREE.BoxGeometry(size, thickness, size, segments, 1, segments);
  const { position, normal, uv } = geometry.attributes;
  for (let i = 0; i < position.count; i++) {
    const face = normal.getY(i);
    if (face === 1) {
      uv.setY(i, 1 - (.5 + (1 - uv.getY(i)) * (paperPixels - 1)) / atlasHeight);
    } else {
      const row = face === -1 ? paperPixels : paperPixels + 1;
      uv.setXY(i, .5, 1 - (row + .5) / atlasHeight);
    }
    const x = position.getX(i);
    const y = position.getY(i);
    const z = position.getZ(i);
    const distance = (-x + z - size * .50) * Math.SQRT1_2;
    if (distance <= 0) continue;
    // Wrap the near left corner around a diagonal crease while preserving paper thickness.
    const angle = distance / curlRadius;
    const shift = (distance - (curlRadius - y) * Math.sin(angle)) * Math.SQRT1_2;
    const height = curlRadius - (curlRadius - y) * Math.cos(angle);
    position.setXYZ(i, x + shift, height, z - shift);
  }
  geometry.computeVertexNormals();
  geometry.setAttribute('outlineSlot', new THREE.BufferAttribute(new Float32Array(position.count).fill(slot), 1));
  return geometry;
}

export function createCheerNote(parent, slot) {
  const model = groupAt(parent);
  model.visible = false;
  const outline = { slot, bounds: null };
  let sheet;

  return {
    model, outline,
    place(spot, top) {
      if (!spot) {
        const wasVisible = model.visible;
        model.visible = false;
        return wasVisible;
      }
      if (!sheet) {
        sheet = addMesh(model, paperGeometry(slot), paperMaterial(), 0, thickness / 2, 0);
        outline.bounds = sheet;
      }
      const y = top.y + .001;
      const changed = !model.visible || model.userData.tabletop !== top
        || model.position.x !== spot.x || model.position.y !== y || model.position.z !== spot.z
        || model.rotation.y !== spot.yaw || model.scale.x !== spot.scale;
      if (!changed) return false;
      model.visible = true;
      model.userData.tabletop = top;
      model.position.set(spot.x, y, spot.z);
      model.rotation.y = spot.yaw;
      model.scale.setScalar(spot.scale);
      return true;
    }
  };
}
