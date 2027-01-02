import * as THREE from '../vendor/three.module.min.js';
import { batch, box, canvasTexture, cylinder, groupAt, horizontalPlane, mapped, plane, rod, roundedBlock } from '../scene-mesh.js';
import { compositeDisplaySpill, createDeviceDisplayGlow } from './device-display-glow.js';
import { createMetalMaterial, createMetalSparkles, smoothMetalShell } from './device-metal.js';

const width = .56;
const depth = .366;
const hingeZ = -.169;
const hingeHeight = .044;
const lidHeight = depth / 2 - hingeZ;
const outline = '#272029';
const closedAngle = Math.PI / 2;
const openAngle = -.26;
const displayWidth = width - .041;
const displayHeight = lidHeight - .034;
const keyboardWidth = width - .016;
const keyboardDepth = depth - .012;
const keyboardY = .0314;
export const laptopFootprint = {
  halfWidth: width / 2, front: depth / 2,
  back: -hingeZ - Math.sin(openAngle) * lidHeight + .01,
  height: hingeHeight + lidHeight + .01,
  hingeHeight, hingeReach: -hingeZ + .01, lidSlope: -Math.tan(openAngle)
};
const finishes = {
  black: { body: '#292c34', deck: '#3a3d48', lid: '#343841', edge: '#565e70', recess: '#282b33', key: '#535764', legend: '#b9bdc9', pad: '#424755', padBorder: '#656b7c', mark: '#20222a' },
  white: { body: '#efefed', deck: '#fafaf9', lid: '#f8f8f7', edge: '#ffffff', recess: '#d0d1d2', key: '#eeeeed', legend: '#8a8d91', pad: '#f0f0ef', padBorder: '#c3c4c5', mark: '#bfc1c2' },
  silver: { edge: '#d8dfe6', recess: '#383d47', key: '#535a66', legend: '#d7dde5', pad: '#b0b9c6', padBorder: '#808d9e', mark: '#778293' },
  gold: { edge: '#f0c770', recess: '#976020', key: '#d9ab5a', legend: '#62401a', pad: '#d4a046', padBorder: '#996324', mark: '#a36a24' }
};
const keyboardTextures = new Map();
const keyRows = [11, 18, 25, 32, 39];
const spaceBar = { x: 40, y: 39, width: 47, height: 5 };
let keyboardSpillTexture;
let displayTexture;
let displayGlowTexture;

function forEachKey(draw) {
  for (const y of keyRows) {
    for (let index = 0; index < 14; index++) {
      if (y === spaceBar.y && index >= 4 && index <= 9) continue;
      draw(8 + index * 8, y, 7, 5, index);
    }
  }
  draw(spaceBar.x, spaceBar.y, spaceBar.width, spaceBar.height);
}

function keyboardTexture(finish, colors) {
  if (!keyboardTextures.has(finish)) keyboardTextures.set(finish, canvasTexture(128, 84, ctx => {
    ctx.fillStyle = colors.recess;
    ctx.fillRect(6, 9, 116, 40);
    forEachKey((x, y, width, height, index) => {
      ctx.fillStyle = colors.key;
      ctx.fillRect(x, y, width, height);
      if (index !== undefined) {
        ctx.fillStyle = colors.legend;
        ctx.fillRect(x + 2, y + 1, index % 3 === 0 ? 2 : 1, 1);
      }
    });
    ctx.fillStyle = colors.padBorder;
    ctx.beginPath();
    ctx.roundRect(40, 52, 48, 25, 3);
    ctx.fill();
    ctx.fillStyle = colors.pad;
    ctx.beginPath();
    ctx.roundRect(41, 53, 46, 23, 2);
    ctx.fill();
  }));
  return keyboardTextures.get(finish);
}

function keyboardReflectionTexture() {
  return keyboardSpillTexture ??= canvasTexture(128, 84, ctx => {
    const pixels = ctx.createImageData(ctx.canvas.width, ctx.canvas.height);
    function falloff(x, y) {
      const center = Math.abs((x + .5) / pixels.width - .5);
      const distance = (y + .5) / pixels.height;
      return (1 - THREE.MathUtils.smoothstep(center, .17, .48))
        * THREE.MathUtils.smoothstep(distance, .04, .16)
        * (1 - THREE.MathUtils.smoothstep(distance, .17, .62));
    }
    for (let y = 0; y < pixels.height; y++) for (let x = 0; x < pixels.width; x++) {
      pixels.data.set([129, 174, 233, Math.round(41 * falloff(x, y))], (y * pixels.width + x) * 4);
    }
    // The edge of each key facing the display catches a little more light.
    forEachKey((x, y, width, height) => {
      for (let row = 0; row < height; row++) for (let column = 0; column < width; column++) {
        const alpha = ((y + row) * pixels.width + x + column) * 4 + 3;
        const rim = (1 - row / height) ** 2;
        pixels.data[alpha] += Math.round(107 * rim * falloff(x + column, y + row));
      }
    });
    ctx.putImageData(pixels, 0, 0);
  });
}

function screenTexture() {
  return displayTexture ??= canvasTexture(128, 80, ctx => {
    const sky = ctx.createLinearGradient(0, 0, 128, 80);
    sky.addColorStop(0, '#243bb4');
    sky.addColorStop(.53, '#2c71df');
    sky.addColorStop(1, '#afe5fa');
    ctx.fillStyle = sky;
    ctx.fillRect(0, 0, 128, 80);
    for (const [x, y, w, h, dark, light] of [
      [-19, 10, 48, 86, '#3448d1', '#71e4f3'], [14, -23, 32, 82, '#2542c7', '#7bdcf5'],
      [39, 21, 34, 84, '#2759d4', '#d0bcfd'], [65, -16, 30, 75, '#343dc4', '#96cef8'],
      [88, 10, 35, 87, '#3657e2', '#a1e7f8'], [113, -13, 28, 67, '#2884e7', '#80f0ec']
    ]) {
      const ribbon = ctx.createLinearGradient(x, y + h * .16, x + w * .6, y + h * .88);
      ribbon.addColorStop(0, light);
      ribbon.addColorStop(.64, dark);
      ribbon.addColorStop(1, light);
      ctx.fillStyle = ribbon;
      ctx.beginPath();
      ctx.roundRect(x, y, w, h, w / 2);
      ctx.fill();
    }
    ctx.fillStyle = '#d8f4ffb5';
    ctx.fillRect(0, 0, 128, 5);
    ctx.fillStyle = '#384b83';
    for (const [x, w] of [[3, 5], [10, 8], [111, 2], [115, 3], [120, 5]]) ctx.fillRect(x, 2, w, 1);
    ctx.fillStyle = '#1e326d94';
    ctx.beginPath();
    ctx.roundRect(40, 70, 48, 8, 3);
    ctx.fill();
    for (const [index, color] of ['#bdeafd', '#8affd8', '#f3e4ff', '#a6aaff', '#f3be9e', '#e1efff'].entries()) {
      ctx.fillStyle = color;
      ctx.fillRect(44 + index * 7, 72, 4, 4);
    }
    ctx.globalCompositeOperation = 'screen';
    ctx.globalAlpha = .65;
    ctx.drawImage(screenGlowTexture().image, 0, 0, 128, 80);
  });
}

function screenGlowTexture() {
  return displayGlowTexture ??= canvasTexture(128, 84, ctx => {
    const pixels = ctx.createImageData(128, 84);
    for (let y = 0; y < pixels.height; y++) {
      for (let x = 0; x < pixels.width; x++) {
        const u = (x + .5) / pixels.width;
        const v = (y + .5) / pixels.height;
        const edge = Math.min(u, 1 - u, v, 1 - v);
        const fade = THREE.MathUtils.smoothstep(edge, 0, .065);
        const rim = Math.exp(-(((edge - .047) / .066) ** 2));
        const upper = Math.exp(-(((u - .22) / .39) ** 2 + ((v - .22) / .37) ** 2));
        const lower = Math.exp(-(((u - .77) / .37) ** 2 + ((v - .86) / .30) ** 2));
        const index = (y * pixels.width + x) * 4;
        pixels.data.set([147, 211, 255, Math.round(fade * (98 * rim + 76 * upper + 58 * lower))], index);
      }
    }
    ctx.putImageData(pixels, 0, 0);
  });
}

export function createLaptop(parent, finish, { compositeGlow = false, preview = false } = {}) {
  const colors = finishes[finish];
  const lightFinish = finish === 'white';
  const metal = finish === 'silver' || finish === 'gold' ? createMetalMaterial(finish) : null;
  const shellMaterial = lightFinish && preview ? new THREE.MeshLambertMaterial({
    color: colors.lid, emissive: '#ffffff', emissiveIntensity: .36, flatShading: true
  }) : metal;
  const model = groupAt(parent);
  model.name = 'table-laptop-' + finish;
  const base = groupAt(model);
  if (lightFinish || metal) {
    const shell = roundedBlock(base, shellMaterial ?? colors.body, 0, .0135, 0, width, .025, depth, .026);
    if (metal) smoothMetalShell(shell);
  } else {
    roundedBlock(base, outline, 0, .014, 0, width, .024, depth, .026);
    roundedBlock(base, colors.body, 0, .015, 0, width - .006, .024, depth - .006, .024);
  }
  const deck = roundedBlock(base, shellMaterial ?? colors.deck, 0, .027, 0, width - .008, .008, depth - .006, .024);
  if (metal) smoothMetalShell(deck);
  const keys = mapped(keyboardTexture(finish, colors), '#ffffff', { alphaTest: .5 });
  horizontalPlane(base, keys, 0, keyboardY, 0, keyboardWidth, keyboardDepth);
  for (const side of [-1, 1]) {
    for (const z of [-.087, -.046]) box(base, colors.mark, side * .277, .017, z, .006, .007, .022, false);
    for (const z of [-.123, .123]) cylinder(base, colors.mark, side * .214, .002, z, .019, .004, 9);
  }
  box(base, colors.mark, 0, .022, .182, .09, .006, .005, false);
  rod(base, colors.edge, [-.219, .034, -.167], [.219, .034, -.167], .008, 10);
  batch(base);

  const lid = groupAt(model, 0, hingeHeight, hingeZ);
  lid.name = 'laptop-hinge';
  const lidShell = roundedBlock(lid, shellMaterial ?? (lightFinish ? colors.lid : outline),
    0, lidHeight / 2, 0, width, .017, lidHeight, .025);
  lidShell.rotation.x = Math.PI / 2;
  if (metal) smoothMetalShell(lidShell);
  if (!lightFinish && !metal) {
    roundedBlock(lid, colors.lid, 0, lidHeight / 2, -.003, width - .006, .015, lidHeight - .006, .024).rotation.x = Math.PI / 2;
  }
  roundedBlock(lid, '#171a26', 0, lidHeight / 2, .007, width - .018, .007, lidHeight - .014, .020).rotation.x = Math.PI / 2;
  box(lid, colors.edge, 0, .017, .010, width - .060, .003, .004, false);
  const emblem = box(lid, colors.mark, 0, lidHeight * .54, -.009, .033, .033, .002, false);
  emblem.rotation.z = Math.PI / 4;
  batch(lid);
  const bodyMeshes = [...base.children, ...lid.children];

  const screen = new THREE.MeshBasicMaterial({
    map: screenTexture(), toneMapped: false, userData: { independentExposure: true }
  });
  const display = plane(lid, screen, 0, lidHeight * .505, .011, displayWidth, displayHeight);
  display.name = 'laptop-display';
  const displayGlow = createDeviceDisplayGlow(display, compositeGlow, 'laptop-display-halo');
  const keyboardLightMaterial = new THREE.MeshBasicMaterial({
    map: keyboardReflectionTexture(), transparent: true, depthWrite: false, toneMapped: false
  });
  const keyboardLight = horizontalPlane(base, keyboardLightMaterial, 0, keyboardY + .001, 0, keyboardWidth, keyboardDepth);
  keyboardLight.name = 'laptop-keyboard-reflection';
  if (compositeGlow) compositeDisplaySpill(keyboardLight);
  box(lid, '#171a26', 0, lidHeight - .021, .012, .075, .015, .002, false);
  box(lid, '#465370', 0, lidHeight - .021, .014, .006, .006, .001, false);
  // Keep the spotlight in the scene while the lid moves. Changing the light
  // count would make WebGL relink the room's lit materials mid-animation.
  const glow = new THREE.SpotLight('#9bc6ff', 0, .75, lightFinish ? .62 : .83, .80, 2);
  glow.name = 'laptop-screen-light';
  glow.position.set(0, lidHeight * .54, .032);
  glow.target.position.set(0, lightFinish ? -.038 : lidHeight * .04, lightFinish ? .095 : .27);
  lid.add(glow, glow.target);
  const sparkles = metal ? createMetalSparkles(lid, width, lidHeight, finish, { device: 'laptop' }) : null;

  let progress = 0;
  let motion;
  function apply(amount) {
    progress = amount;
    lid.rotation.x = THREE.MathUtils.lerp(closedAngle, openAngle, amount);
    const brightness = THREE.MathUtils.smoothstep(amount, .20, .85);
    screen.color.setScalar(.036 + .56 * brightness);
    displayGlow.update(brightness);
    keyboardLight.visible = brightness > 0;
    keyboardLightMaterial.opacity = (lightFinish ? .15 : .20) * brightness * Math.cos(lid.rotation.x);
    glow.intensity = (lightFinish ? .14 : .17) * brightness;
    model.userData.tabletopPose = Math.round(amount * 8);
  }
  function animate(now, allowMotion = true) {
    sparkles?.update(now, allowMotion);
    if (!motion) return false;
    const fraction = allowMotion ? Math.min(1, Math.max(0, (now - motion.start) / motion.duration)) : 1;
    apply(THREE.MathUtils.lerp(motion.from, motion.to, THREE.MathUtils.smootherstep(fraction, 0, 1)));
    if (fraction === 1) motion = null;
    return true;
  }

  apply(0);
  return {
    model,
    emitter: displayGlow.emitter,
    screenLight: glow,
    animated: Boolean(metal),
    animate,
    dispose() {
      model.removeFromParent();
      for (const mesh of bodyMeshes) mesh.geometry.dispose();
      display.geometry.dispose();
      displayGlow.dispose();
      keyboardLight.geometry.dispose();
      keyboardLightMaterial.dispose();
      screen.dispose();
      shellMaterial?.dispose();
      keys.dispose();
      glow.dispose();
      sparkles?.dispose();
    },
    setOpen(open, now, allowMotion = true) {
      const target = Number(open);
      if (!allowMotion) {
        motion = null;
        apply(target);
        return;
      }
      if (target === (motion?.to ?? progress)) return;
      animate(now);
      const distance = Math.abs(target - progress);
      motion = { from: progress, to: target, start: now, duration: Math.max(110, (open ? 740 : 600) * distance) };
    }
  };
}
