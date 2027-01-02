import * as THREE from './vendor/three.module.min.js';
import { addMesh, canvasTexture, cylinder, groupAt, plane, rod, roundedBlock } from './scene-mesh.js';

export function sourceLight(rig, socket, offset, { color, power, reach, aim, angle }) {
  const source = aim
    ? new THREE.SpotLight(color, power, reach, angle, .73)
    : new THREE.PointLight(color, power, reach);
  const origin = new THREE.Vector3(...offset);
  source.position.copy(rig.worldToLocal(socket.localToWorld(origin.clone())));
  if (aim) {
    const target = origin.add(new THREE.Vector3(...aim));
    source.target.position.copy(rig.worldToLocal(socket.localToWorld(target)));
    rig.add(source.target);
  }
  rig.add(source);
  return source;
}

function lampHead(parent, rig, [x, y, z], { size, tilt, pitch = 0, power, reach, angle }) {
  const head = groupAt(parent, x, y, z);
  head.scale.setScalar(size);
  head.rotation.set(pitch, 0, tilt, 'ZXY');
  const profile = [[.220, -.293], [.217, -.255], [.179, -.166], [.136, -.075], [.071, -.017], [.030, .001]];
  const shade = new THREE.LatheGeometry(profile.map(pair => new THREE.Vector2(...pair)), 14);
  addMesh(head, shade, '#29463e', 0, 0, 0);
  cylinder(head, '#597165', 0, -.286, 0, .223, .024, 14, .217);
  const bulb = new THREE.MeshBasicMaterial({ color: '#ffdfa0', toneMapped: false });
  cylinder(head, bulb, 0, -.297, 0, .197, .018, 14, .199);
  const source = sourceLight(rig, head, [0, -.318, 0], { color: '#ffc787', power, reach, angle, aim: [0, -1, 0] });
  return { bulb, source, power };
}

export function buildStandingLamp(lamp, rig) {
  cylinder(lamp, '#3c4f44', 0, .035, 0, .303, .071, 16, .288);
  cylinder(lamp, '#6d7a60', 0, .073, 0, .276, .026, 16, .283);
  rod(lamp, '#304941', [0, .073, 0], [0, 1.82, 0], .033, 8);
  rod(lamp, '#79816a', [-.018, .089, .017], [-.018, 1.806, .017], .009, 6, false);
  const joint = [0, 1.546, 0];
  const end = [.528, 2.22, -.908];
  rod(lamp, '#415b48', [-.133, 1.378, .194], end, .026, 8);
  cylinder(lamp, '#60705a', ...joint, .057, .075, 8).rotation.x = Math.PI / 2;
  return lampHead(lamp, rig, end, { size: 1, tilt: .19, pitch: .16, power: 3.55, reach: 3.35, angle: .63 });
}

export function buildDeskLamp(lamp, rig) {
  cylinder(lamp, '#50806b', 0, .025, 0, .143, .049, 12, .129);
  cylinder(lamp, '#a58c55', 0, .051, 0, .124, .019, 12);
  const joint = [.171, .493, -.045];
  const end = [-.195, .698, -.006];
  rod(lamp, '#384a41', [0, .061, 0], joint, .019, 7);
  rod(lamp, '#4a5b4b', joint, end, .018, 7);
  cylinder(lamp, '#6c785a', ...joint, .034, .042, 8).rotation.x = Math.PI / 2;
  return lampHead(lamp, rig, end, { size: .66, tilt: -.54, power: .67, reach: 1.63, angle: .64 });
}

function ceilingHaloTexture() {
  const size = 72;
  return canvasTexture(size, size, ctx => {
    ctx.fillStyle = '#fff';
    for (let y = 0; y < size; y++) for (let x = 0; x < size; x++) {
      const dx = Math.max(0, Math.abs((x + .5) / size - .5) - .172);
      const dy = Math.max(0, Math.abs((y + .5) / size - .5) - .172);
      const distance = Math.hypot(dx, dy);
      if (distance >= .326) continue;
      ctx.globalAlpha = (1 - distance / .326) ** 2.45;
      ctx.fillRect(x, y, 1, 1);
    }
  });
}

export function buildCeilingLight(fixture, rig) {
  roundedBlock(fixture, '#a8aeae', 0, .018, 0, 1.23, .071, 1.19, .100);
  roundedBlock(fixture, '#dedfd8', 0, -.018, 0, 1.275, .060, 1.235, .118);
  roundedBlock(fixture, '#e7e7dd', 0, -.046, 0, 1.165, .031, 1.126, .102);
  const diffuser = new THREE.MeshBasicMaterial({ color: '#fff6df', toneMapped: false });
  const panel = roundedBlock(fixture, diffuser, 0, -.054, 0, 1.122, .033, 1.083, .094);
  panel.castShadow = false;
  const glow = new THREE.MeshBasicMaterial({
    map: ceilingHaloTexture(), transparent: true, depthWrite: false, toneMapped: false
  });
  const halo = plane(fixture, glow, 0, -.079, 0, 1.98, 1.92);
  halo.rotation.x = Math.PI / 2;
  halo.renderOrder = 16;
  const power = 12.8;
  const source = sourceLight(rig, fixture, [0, -.081, 0], { color: '#ffc787', power, reach: 7.9, angle: 1.08, aim: [0, -1, 0] });
  return { bulb: diffuser, source, power, panel, halo };
}
