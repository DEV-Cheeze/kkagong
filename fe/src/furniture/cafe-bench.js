import * as THREE from '../vendor/three.module.min.js';
import { addMesh, canvasTexture, groupAt, mapped, randomFrom, tagOutlineMeshes } from '../scene-mesh.js';

const cushionFabric = new THREE.MeshLambertMaterial({ color: '#f0e9d9' });
const cushionJoint = new THREE.MeshLambertMaterial({ color: '#8f745b' });
const woodProfile = [
  [.022, .006], [.014, .006], [.006, .009], [.001, .019], [0, .031],
  [0, .455], [.001, .472], [.005, .484], [.012, .491], [.022, .492]
];
const jointProfile = [[.012, .486], [.003, .489], [0, .493], [0, .499], [.006, .505]];
const cushionProfile = [
  [.044, .492], [.035, .492], [.021, .496], [.010, .504], [.003, .515], [0, .528],
  [.003, .542], [.009, .555], [.019, .567], [.032, .576], [.046, .581], [.065, .583], [.079, .583]
];

let oak;

function benchWood() {
  if (oak) return oak;
  const texture = canvasTexture(128, 96, ctx => {
    ctx.fillStyle = '#c09162';
    ctx.fillRect(0, 0, 128, 96);
    const random = randomFrom(5521);
    for (let x = 0; x < 128; x++) {
      const light = Math.sin(x * .17) + .5 * Math.sin(x * .057 + .7);
      ctx.fillStyle = light > 0 ? '#efc397' : '#97633f';
      ctx.globalAlpha = .075 * Math.abs(light) + .045 * random();
      ctx.fillRect(x, 0, 1, 96);
    }
    for (let i = 0; i < 58; i++) {
      const x = random() * 128;
      const y = random() * 96;
      const span = 12 + random() * 70;
      ctx.beginPath();
      ctx.moveTo(x, y);
      ctx.bezierCurveTo(x + 1.1, y + span * .29, x - 1.2, y + span * .61, x + .3, y + span);
      ctx.strokeStyle = i % 2 === 0 ? '#a26d4b' : '#efcc9f';
      ctx.globalAlpha = .11 + random() * .15;
      ctx.lineWidth = .7;
      ctx.stroke();
    }
  });
  texture.wrapS = THREE.RepeatWrapping;
  oak = mapped(texture, '#ffffff', { flatShading: false });
  return oak;
}

function benchPart(width, length, radius, profile, offset = 0, roundStart = true, roundEnd = true) {
  const positions = [];
  const normals = [];
  const uvs = [];
  const indices = [];
  const outline = [];
  const cornerSteps = 10;
  for (const [corner, [sx, sz]] of [[1, 1], [-1, 1], [-1, -1], [1, -1]].entries()) {
    const rounded = sz < 0 ? roundStart : roundEnd;
    const steps = rounded ? cornerSteps : 0;
    for (let step = 0; step <= steps; step++) {
      const angle = (corner + step / cornerSteps) * Math.PI / 2;
      outline.push({ sx, sz, rounded, nx: rounded ? Math.cos(angle) : sx, nz: rounded ? Math.sin(angle) : 0 });
    }
  }
  const stride = outline.length;

  for (const [ring, [inset, y]] of profile.entries()) {
    const prev = profile[Math.max(0, ring - 1)];
    const next = profile[Math.min(ring + 1, profile.length - 1)];
    const rise = next[1] - prev[1];
    const taper = next[0] - prev[0];
    const magnitude = Math.hypot(rise, taper);
    const cornerRadius = Math.max(.002, radius - inset);
    for (const [index, { sx, sz, rounded, nx, nz }] of outline.entries()) {
      const x = rounded ? sx * (width / 2 - inset - cornerRadius) + nx * cornerRadius : sx * (width / 2 - inset);
      const z = rounded ? sz * (length / 2 - inset - cornerRadius) + nz * cornerRadius : sz * length / 2;
      positions.push(x, y, z);
      normals.push(nx * rise / magnitude, taper / magnitude, nz * rise / magnitude);
      uvs.push(.5 + (z + offset) * .53 + x * .25, y / .5);
      if (ring + 1 === profile.length) continue;
      const nextIndex = (index + 1) % stride;
      const after = outline[nextIndex];
      if (!rounded && !after.rounded && sz === after.sz) continue;
      const a = ring * stride + index;
      const b = ring * stride + nextIndex;
      indices.push(a, a + stride, b, b, a + stride, b + stride);
    }
  }

  const bottom = positions.length / 3;
  const top = bottom + 1;
  const last = bottom - stride;
  positions.push(0, profile[0][1], 0, 0, profile.at(-1)[1], 0);
  normals.push(0, -1, 0, 0, 1, 0);
  uvs.push(.5 + offset * .53, profile[0][1] / .5, .5 + offset * .53, profile.at(-1)[1] / .5);
  for (let index = 0; index < stride; index++) {
    const next = (index + 1) % stride;
    indices.push(bottom, index, next, top, last + next, last + index);
  }
  const geometry = new THREE.BufferGeometry();
  geometry.setAttribute('position', new THREE.Float32BufferAttribute(positions, 3));
  geometry.setAttribute('normal', new THREE.Float32BufferAttribute(normals, 3));
  geometry.setAttribute('uv', new THREE.Float32BufferAttribute(uvs, 2));
  geometry.setIndex(indices);
  return geometry;
}

export function bench(parent, id, name, x, z, length, { firstSeat = 1, numberSingleSeat = false } = {}) {
  const g = groupAt(parent, x, 0, z);
  const cushions = Math.max(1, Math.round(length / .8));
  const sectionLength = length / cushions;
  const numbered = cushions > 1 || numberSingleSeat;
  const seats = [];
  const facing = -Math.sign(x) * Math.PI / 2;
  const inward = -Math.sign(x) * .045;
  for (let i = 0; i < cushions; i++) {
    const offset = (i + .5) * sectionLength - length / 2;
    const section = groupAt(g, 0, 0, offset);
    const seatNumber = firstSeat + i;
    const seatId = id + '-' + seatNumber;
    // Leave the joined ends open so the oak and its grain continue across seat slots.
    addMesh(section, benchPart(.814, sectionLength, .064, woodProfile, offset, i === 0, i === cushions - 1), benchWood(), 0, 0, 0);
    addMesh(section, benchPart(.804, sectionLength - .027, .058, jointProfile), cushionJoint, 0, 0, 0);
    addMesh(section, benchPart(.830, sectionLength - .016, .090, cushionProfile), cushionFabric, 0, 0, 0);
    tagOutlineMeshes(section, seatId);
    seats.push({
      id: seatId, name: numbered ? name + ' ' + seatNumber : name,
      x: x + inward, z: z + offset, heading: facing,
      height: .58, kind: 'bench'
    });
  }
  return seats;
}
