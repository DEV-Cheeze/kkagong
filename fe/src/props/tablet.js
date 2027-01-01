import * as THREE from '../vendor/three.module.min.js';
import { batch, box, cylinder, groupAt, lathe, plane, roundedBlock } from '../scene-mesh.js';
import { chargingFrames, tabletCharging, tabletWorkspace, workspaceCycleMs } from './tablet-art.js';
import { createDeviceDisplayGlow } from './device-display-glow.js';
import { createMetalMaterial, createMetalSparkles, smoothMetalShell } from './device-metal.js';

const width = .456;
const height = .342;
const screenWidth = width - .031;
const screenHeight = height - .035;
const pencilUp = new THREE.Vector3(0, 1, 0);
const pencilMaterial = new THREE.MeshLambertMaterial({
  color: '#fffefa', emissive: '#ffffff', emissiveIntensity: .22
});
const pencilSeam = new THREE.MeshLambertMaterial({
  color: '#e1e1df', emissive: '#ffffff', emissiveIntensity: .14
});
const pencilEdge = new THREE.MeshBasicMaterial({ color: '#777c88', side: THREE.BackSide });
const finishes = {
  black: { back: '#37383d', rim: '#53555e', contacts: '#6c6d72' },
  white: { back: '#fafaf8', rim: '#ffffff', contacts: '#c1c7ce' },
  silver: { contacts: '#a1aab2' },
  'rose-gold': { contacts: '#ac7367' }
};

export const tabletFootprint = { halfWidth: .26, front: .175, back: .187, height: .47 };

function buildPencil(parent) {
  const pencil = groupAt(parent);
  pencil.name = 'tablet-pencil';
  cylinder(pencil, pencilMaterial, 0, .013, 0, .010, .026, 20, .001);
  cylinder(pencil, pencilMaterial, 0, .116, 0, .010, .182, 20);
  cylinder(pencil, pencilMaterial, 0, .208, 0, .008, .006, 20, .010);
  cylinder(pencil, pencilSeam, 0, .026, 0, .0102, .0018, 20);
  for (const mesh of pencil.children) mesh.receiveShadow = false;
  batch(pencil);
  const edge = lathe(pencil, pencilEdge, [
    [0, -.001], [.002, -.001], [.0113, .026], [.0113, .205], [.0092, .212], [0, .212]
  ], 0, 0, 0, 20, false);
  edge.name = 'tablet-pencil-outline';
  edge.raycast = () => {};
  return pencil;
}

export function createTablet(parent, finish, { compositeGlow = false, preview = false } = {}) {
  const { back, rim, contacts } = finishes[finish];
  const whiteBody = finish === 'white' ? new THREE.MeshLambertMaterial({
    color: back, emissive: '#ffffff', emissiveIntensity: preview ? .28 : .10, flatShading: true
  }) : null;
  const metal = finish === 'silver' || finish === 'rose-gold' ? createMetalMaterial(finish) : null;
  const bodyMaterial = metal ?? whiteBody;
  const model = groupAt(parent);
  model.name = `table-tablet-${finish}`;
  const plate = groupAt(model);
  plate.name = 'tablet-panel';
  const shell = roundedBlock(plate, bodyMaterial ?? rim, 0, height / 2, 0, width, .021, height, .023);
  shell.rotation.x = Math.PI / 2;
  const backPanel = roundedBlock(plate, bodyMaterial ?? back, 0, height / 2, -.009, width - .005, .009, height - .005, .022);
  backPanel.rotation.x = Math.PI / 2;
  roundedBlock(plate, '#15191e', 0, height / 2, .010, width - .005, .006, height - .005, .022).rotation.x = Math.PI / 2;
  const cameraX = width / 2 - .042;
  const cameraHousing = roundedBlock(plate, bodyMaterial ?? back, cameraX, height - .043, -.017, .062, .013, .062, .015);
  cameraHousing.rotation.x = Math.PI / 2;
  if (metal) {
    smoothMetalShell(shell);
    smoothMetalShell(backPanel);
    smoothMetalShell(cameraHousing);
  }
  for (const [x, y] of [[cameraX + .012, height - .031], [cameraX - .010, height - .055]]) {
    cylinder(plate, '#11161c', x, y, -.025, .010, .006, 20).rotation.x = Math.PI / 2;
    cylinder(plate, '#31455e', x, y, -.028, .004, .002, 16).rotation.x = Math.PI / 2;
  }
  cylinder(plate, '#e4dfd0', cameraX - .013, height - .032, -.025, .004, .002, 12).rotation.x = Math.PI / 2;
  cylinder(plate, '#384755', 0, height - .008, .013, .003, .002, 14).rotation.x = Math.PI / 2;
  for (const x of [-.013, 0, .013]) {
    cylinder(plate, contacts, x, .033, -.014, .0028, .002, 12).rotation.x = Math.PI / 2;
  }
  box(plate, '#3c4147', 0, .002, 0, .025, .004, .007, false);
  const bracketY = height * .71;
  const bracketZ = -.017;
  roundedBlock(plate, '#64676c', 0, bracketY, bracketZ, .218, .012, .058, .010).rotation.x = Math.PI / 2;
  batch(plate);
  const bodyMeshes = [...plate.children];

  const stand = groupAt(model);
  stand.name = 'tablet-stand';
  roundedBlock(stand, '#55595f', 0, .007, -.024, .246, .014, .274, .014);
  batch(stand);
  const frontPad = roundedBlock(stand, '#676b70', 0, 0, .076, .216, .016, .044, .010);
  frontPad.name = 'tablet-stand-front-pad';
  const standMeshes = [...stand.children];
  const supportGeometry = new THREE.BoxGeometry(.204, 1, .010);
  const support = new THREE.Mesh(supportGeometry, new THREE.MeshLambertMaterial({ color: '#565d65' }));
  support.name = 'tablet-stand-support';
  support.castShadow = support.receiveShadow = true;
  stand.add(support);

  const screenMaterial = new THREE.MeshBasicMaterial({
    map: tabletCharging(0), toneMapped: false, userData: { independentExposure: true }
  });
  const screen = plane(plate, screenMaterial, 0, height / 2, .014, screenWidth, screenHeight);
  screen.name = 'tablet-display';
  const displayGlow = createDeviceDisplayGlow(screen, compositeGlow, 'tablet-display-halo');
  const sparkles = metal ? createMetalSparkles(plate, width, height, finish, {
    device: 'tablet', sizeScale: .94, edgeOffset: .009
  }) : null;
  const pencil = buildPencil(model);
  pencil.position.set(.244, .0102, .105);
  pencil.quaternion.setFromUnitVectors(pencilUp, new THREE.Vector3(0, 0, -1));
  const standTop = new THREE.Vector3();
  const standFoot = new THREE.Vector3(0, .010, -.129);
  const standAxis = new THREE.Vector3();
  let progress = 0;
  let focused = false;
  let motion;
  let phaseStartedAt = 0;

  function update(now, allowMotion) {
    const focus = THREE.MathUtils.smoothstep(progress, .16, .84);
    plate.position.set(0, THREE.MathUtils.lerp(.034, .036, progress), THREE.MathUtils.lerp(.168, .078, progress));
    plate.rotation.x = THREE.MathUtils.lerp(-Math.PI / 2, -.48, progress);
    standTop.set(0, bracketY, bracketZ).applyQuaternion(plate.quaternion).add(plate.position);
    standAxis.subVectors(standTop, standFoot);
    support.scale.y = standAxis.length();
    support.position.copy(standFoot).lerp(standTop, .5);
    support.quaternion.setFromUnitVectors(pencilUp, standAxis.normalize());
    const padHeight = THREE.MathUtils.lerp(.010, .022, progress);
    frontPad.scale.y = padHeight / .016;
    frontPad.position.y = .012 + padHeight / 2;

    const time = Math.max(0, now - phaseStartedAt);
    const chargingFrame = allowMotion ? Math.floor(time / 130) % chargingFrames : 0;
    screenMaterial.map = focus >= .5 ? tabletWorkspace(time, allowMotion) : tabletCharging(chargingFrame);
    const brightness = THREE.MathUtils.lerp(.36, 1, focus);
    screenMaterial.color.setScalar(.036 + .56 * brightness);
    displayGlow.update(brightness);
    sparkles?.update(now, allowMotion);

    model.userData.tabletopPose = Math.round(progress * 8);
  }

  update(0, false);
  return {
    model,
    emitter: displayGlow.emitter,
    surfaceOffset: 0,
    animated: true,
    previewFocusDuration: workspaceCycleMs,
    animate(now, allowMotion = true) {
      if (motion) {
        const fraction = allowMotion ? Math.min(1, (now - motion.start) / 520) : 1;
        progress = THREE.MathUtils.lerp(motion.from, Number(focused), THREE.MathUtils.smoothstep(fraction, 0, 1));
        if (fraction === 1) motion = null;
      }
      update(now, allowMotion);
      return Boolean(motion);
    },
    setOpen(open, now, allowMotion = true) {
      if (open !== focused) phaseStartedAt = now;
      focused = open;
      if (allowMotion && progress !== Number(open)) motion = { from: progress, start: now };
      else {
        motion = null;
        progress = Number(open);
        update(now, allowMotion);
      }
    },
    dispose() {
      model.removeFromParent();
      for (const mesh of [...bodyMeshes, ...standMeshes, ...pencil.children]) mesh.geometry.dispose();
      bodyMaterial?.dispose();
      supportGeometry.dispose();
      support.material.dispose();
      screen.geometry.dispose();
      screenMaterial.dispose();
      displayGlow.dispose();
      sparkles?.dispose();
    }
  };
}
