import * as THREE from '../vendor/three.module.min.js';
import { box, canvasTexture, groupAt, horizontalPlane, plane } from '../scene-mesh.js';
import { compositeDisplaySpill } from '../props/device-display-glow.js';
import { bakeShelfLight, shelfShadowSize } from './cafe-shelf-shadows.js';
import { intakeMetalCoverage } from './cafe-display-intake.js';

const diffuser = new THREE.MeshBasicMaterial({
  color: '#e2f5ff', toneMapped: false, userData: { independentExposure: true, fixtureExposure: true }
});
const grille = new THREE.MeshLambertMaterial({ color: '#83999d' });
const tint = '#dcf0ff';

function spillMaterial(map) {
  map.magFilter = map.minFilter = THREE.LinearFilter;
  map.userData.linearPixels = true;
  return new THREE.MeshBasicMaterial({ map, transparent: true, depthWrite: false, toneMapped: false });
}

function compositeFixtureGlow(mesh) {
  mesh.material.userData.fixtureGlow = true;
  compositeDisplaySpill(mesh);
}

function lightFalloff(strength, peak, spread, shoulder) {
  const { smoothstep } = THREE.MathUtils;
  return spillMaterial(canvasTexture(96, 64, ctx => {
    const pixels = ctx.createImageData(96, 64);
    for (let y = 0; y < 64; y++) {
      const v = (y + .5) / 64;
      const distance = (v - peak) / spread;
      const depth = Math.exp(-distance * distance)
        * smoothstep(v, 0, .10) * smoothstep(1 - v, 0, .20);
      for (let x = 0; x < 96; x++) {
        const u = (x + .5) / 96;
        const across = smoothstep(Math.min(u, 1 - u), 0, shoulder);
        const opacity = Math.round(255 * strength * depth * across);
        pixels.data.set([151, 205, 245, opacity], 4 * (y * 96 + x));
      }
    }
    ctx.putImageData(pixels, 0, 0);
  }));
}

function surfaceColor(material) {
  const color = material.color.clone();
  const image = material.map?.image;
  const context = image?.getContext?.('2d');
  if (!context) return color;
  const { data } = context.getImageData(0, 0, image.width, image.height);
  let red = 0, green = 0, blue = 0, samples = 0;
  for (let i = 0; i < data.length; i += 16) {
    if (!data[i + 3]) continue;
    red += data[i];
    green += data[i + 1];
    blue += data[i + 2];
    samples++;
  }
  if (samples > 0) {
    const scale = 1 / (samples * 255);
    color.multiply(new THREE.Color().setRGB(red * scale, green * scale, blue * scale, THREE.SRGBColorSpace));
  }
  return color;
}

function keepCaseFill(stock) {
  const fixed = new Map();
  for (const shelf of stock) {
    shelf.traverse(mesh => {
      if (!mesh.isMesh || mesh.material.transparent || !mesh.material.isMeshLambertMaterial) return;
      const source = mesh.material;
      if (!fixed.has(source)) {
        const material = source.clone();
        // Keep the fixed fixture fill and its diffuse shadows out of the room's exposure pass.
        material.userData.independentExposure = 'outlined';
        material.userData.fixtureExposure = true;
        material.emissive.copy(surfaceColor(source)).multiply(new THREE.Color('#e2f2ff'));
        material.emissiveIntensity = .137;
        fixed.set(source, material);
      }
      mesh.material = fixed.get(source);
    });
  }
}

function fixture(display, lights, deck, ceiling) {
  const y = ceiling - .032;
  const z = deck.near;
  const bar = groupAt(display, 0, y, z);
  // The light leaves the rear channel toward the front of each shelf.
  const aim = deck.z + deck.depth * .20;
  bar.rotation.x = Math.atan2(y - deck.y, aim - z);
  box(bar, grille, 0, 0, 0, deck.width - .073, .027, .027, false);
  plane(bar, diffuser, 0, 0, .014, deck.width - .115, .013);

  const rise = y - deck.y;
  const glowHeight = Math.min(.23, rise * .70);
  const halo = plane(lights, lightFalloff(.24, .34, .26, .17), 0, y - glowHeight * .15, z + .019,
    deck.width - .039, glowHeight);
  halo.name = 'refrigerated-display-interior-glow';
  compositeFixtureGlow(halo);

  for (const side of [-1, 1]) {
    const x = side * deck.width * .26;
    const light = new THREE.SpotLight(tint, .081 + rise * .35, .80, 1.03, .81, 2);
    light.position.set(x, y - .008, z);
    light.target.position.set(x, deck.y + .024, aim);
    lights.add(light, light.target);
  }
  const down = Math.sin(bar.rotation.x);
  const forward = Math.cos(bar.rotation.x);
  return { y: y - .014 * down, z: z + .014 * forward, width: deck.width - .115, down, forward };
}

function shadeShelf(display, lights, casters, deck, lamp) {
  const { y, z, width, depth, transparent } = deck;
  const shadowSize = shelfShadowSize;
  const { contact, occlusion, irradiance } = bakeShelfLight(display, casters, deck, lamp);
  const shade = canvasTexture(shadowSize, shadowSize, ctx => {
    const pixels = ctx.createImageData(shadowSize, shadowSize);
    for (let i = 0; i < contact.length; i++) {
      const opacity = transparent ? .14 * contact[i] + .037 * occlusion[i] * irradiance[i]
        : Math.min(.54, .32 * contact[i] + .31 * occlusion[i] * Math.sqrt(irradiance[i]));
      pixels.data.set([37, 41, 42, Math.round(255 * opacity)], i * 4);
    }
    ctx.putImageData(pixels, 0, 0);
  });
  const shadowMesh = horizontalPlane(display, spillMaterial(shade), 0, y + .0009, z, width, depth);
  shadowMesh.material.name = 'shelf-contact-shadow';
  shadowMesh.renderOrder = 3;

  const wash = canvasTexture(shadowSize, shadowSize, ctx => {
    const pixels = ctx.createImageData(shadowSize, shadowSize);
    for (let i = 0; i < contact.length; i++) {
      const u = (i % shadowSize + .5) / shadowSize;
      const v = (Math.floor(i / shadowSize) + .5) / shadowSize;
      const edge = THREE.MathUtils.smoothstep(Math.min(u, 1 - u, v, 1 - v), 0, .10);
      const visible = Math.sqrt(irradiance[i]) * (1 - .94 * occlusion[i]) * (1 - .70 * contact[i]);
      pixels.data.set([171, 220, 246, Math.round((transparent ? 48 : 61) * edge * visible)], i * 4);
    }
    ctx.putImageData(pixels, 0, 0);
  });
  const spill = horizontalPlane(lights, spillMaterial(wash), 0, y + .0013, z, width, depth);
  compositeFixtureGlow(spill);
}

function shadeMetalTop(display, lights, casters, surface, lamp, intake = false) {
  const size = intake ? 192 : 64;
  const { peak, irradiance, occlusion } = bakeShelfLight(display, casters, surface, lamp, size);
  const columns = new Float32Array(size);
  const map = canvasTexture(size, size, ctx => {
    const pixels = ctx.createImageData(size, size);
    const strength = Math.min(.29, .12 * Math.sqrt(peak));
    for (let i = 0; i < irradiance.length; i++) {
      const u = (i % size + .5) / size;
      const v = (Math.floor(i / size) + .5) / size;
      const ends = THREE.MathUtils.smoothstep(Math.min(u, 1 - u), 0, .035)
        * (intake ? intakeMetalCoverage(surface, u, v) : 1);
      const intensity = strength * Math.sqrt(irradiance[i]) * (1 - .94 * occlusion[i]) * ends;
      columns[i % size] += intensity / size;
      pixels.data.set([187, 219, 239, Math.round(255 * intensity)], i * 4);
    }
    ctx.putImageData(pixels, 0, 0);
  });
  // The LED reaches the upward-facing cap. The opaque rail blocks it on the outward face.
  const highlight = horizontalPlane(lights, spillMaterial(map), 0, surface.y + .0014, surface.z, surface.width, surface.depth);
  highlight.name = intake ? 'intake-grille-top-light' : 'shelf-rail-top-light';
  compositeFixtureGlow(highlight);
  return columns;
}

function shadeRail(display, lights, casters, rail, lamp) {
  const columns = shadeMetalTop(display, lights, casters, rail, lamp);
  const size = columns.length;
  const reflected = canvasTexture(size, 16, ctx => {
    const pixels = ctx.createImageData(size, 16);
    for (let row = 0; row < 16; row++) {
      const fade = .16 * (1 - row / 16) ** 1.4;
      for (let x = 0; x < size; x++) {
        pixels.data.set([157, 186, 204, Math.round(255 * columns[x] * fade)], 4 * (row * size + x));
      }
    }
    ctx.putImageData(pixels, 0, 0);
  });
  const bounce = plane(lights, spillMaterial(reflected), 0, rail.y - .024, rail.z + rail.depth / 2 + .0015,
    rail.width - .004, .026);
  bounce.name = 'shelf-rail-front-bounce';
  compositeFixtureGlow(bounce);
}

export function lightDisplayShelves(display, stock, hardware, decks, height) {
  const lights = groupAt(display);
  lights.name = 'refrigerated-display-lights';
  keepCaseFill(stock);
  for (const [index, deck] of decks.entries()) {
    const lamp = fixture(display, lights, deck, decks[index + 1]?.y ?? height);
    const casters = [stock[index], hardware];
    shadeShelf(display, lights, casters, deck, lamp);
    if (deck.rail) shadeRail(display, lights, casters, deck.rail, lamp);
    if (deck.intake) shadeMetalTop(display, lights, casters, deck.intake, lamp, true);
  }
  return lights;
}

export function spillDisplayLight(lights, { width, glassFront, counterFront, floorY }) {
  const lipDepth = counterFront - glassFront;
  const sill = horizontalPlane(lights, lightFalloff(.30, .35, .46, .18), 0, .0035,
    (glassFront + counterFront) / 2, width, lipDepth);
  sill.name = 'refrigerated-display-counter-glow';
  compositeFixtureGlow(sill);

  const backGlow = horizontalPlane(lights, lightFalloff(.17, .72, .43, .19), 0, .0035,
    -glassFront - .155, width, .31);
  backGlow.name = 'refrigerated-display-back-counter-glow';
  compositeFixtureGlow(backGlow);

  const apron = plane(lights, lightFalloff(.26, .13, .42, .21), 0, -.293, counterFront - .019,
    width * 1.02, .52);
  apron.name = 'refrigerated-display-apron-glow';
  compositeFixtureGlow(apron);

  const floor = horizontalPlane(lights, lightFalloff(.11, .22, .44, .27), 0, floorY + .002,
    counterFront + .49, width * 1.16, .93);
  floor.name = 'refrigerated-display-floor-glow';
  compositeFixtureGlow(floor);
}
