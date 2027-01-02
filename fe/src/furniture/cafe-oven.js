import * as THREE from '../vendor/three.module.min.js';
import { addMesh, box, canvasTexture, cylinder, groupAt, horizontalPlane, offsetMeshDepth, plane, rod, roundedBlock, roundedShape } from '../scene-mesh.js';
import { radialGlow } from '../pixel-glow.js';
import { compositeDisplaySpill } from '../props/device-display-glow.js';
import { buildCroissant } from './bakery/croissant.js';
import { steelEnvironment } from './cafe-steel.js';

export const ovenWidth = 1.08;
const faceZ = .359;
const rackLevels = [.258, .504];
const lampColor = '#ffd092';

function ovenSteel(color, metalness, roughness) {
  return new THREE.MeshStandardMaterial({
    color, metalness, roughness, envMap: steelEnvironment(), envMapIntensity: 1.25,
    userData: { smoothLighting: true }
  });
}

function frame(parent, material, y, z, width, height, radius, opening, depth) {
  const shape = roundedShape(width, height, radius);
  const hole = roundedShape(opening[0], opening[1], opening[2]);
  shape.holes.push(new THREE.Path(hole.getPoints(5).reverse()));
  return addMesh(parent, new THREE.ExtrudeGeometry(shape, { depth, bevelEnabled: false, curveSegments: 6 }), material, 0, y, z);
}

function bakeDisplay(active) {
  return canvasTexture(104, 33, ctx => {
    ctx.fillStyle = '#202625';
    ctx.fillRect(0, 0, 104, 33);
    ctx.fillStyle = '#728385';
    for (const y of [7, 16, 25]) for (const x of [68, 86]) ctx.fillRect(x, y, 13, 1);
    ctx.fillStyle = active ? '#ffe4af' : '#a6b3b3';
    ctx.font = 'bold 15px monospace';
    ctx.fillText(active ? '180°' : '18:00', 5, 24);
    ctx.font = '6px sans-serif';
    ctx.fillText(active ? 'CONVECTION' : 'STANDBY', 5, 9);
  });
}

function buildChamber(oven, rack) {
  const enamel = ovenSteel('#444542', .33, .43);
  const vent = ovenSteel('#65635e', .65, .45);
  const litMetals = [[enamel, '#d89753', .21], [vent, '#d9a36a', .17], [rack, '#ffe0b3', .26]];
  for (const [material, color] of litMetals) {
    material.userData.independentExposure = 'outlined';
    material.userData.fixtureExposure = true;
    material.emissive.set(color);
  }
  box(oven, enamel, 0, .068, .040, .91, .056, .626);
  box(oven, enamel, 0, .705, .040, .93, .064, .626);
  box(oven, enamel, 0, .391, -.272, .94, .660, .046);
  for (const side of [-1, 1]) {
    box(oven, enamel, side * .457, .392, .042, .064, .674, .632);
    for (const y of [.170, ...rackLevels, .379, .593]) rod(oven, rack,
      [side * .422, y, -.219], [side * .422, y, .298], .008, 8);
    for (const z of [-.191, .277]) rod(oven, rack,
      [side * .424, .151, z], [side * .424, .612, z], .009, 8);
    for (const offset of [.225, .264, .306]) box(oven, vent, side * offset, .391, -.238, .016, .424, .020);
  }
  for (const y of rackLevels) {
    for (const z of [-.217, -.060, .086, .238, .306]) rod(oven, rack, [-.406, y, z], [.406, y, z], .008, 8);
    for (let i = -7; i <= 7; i++) rod(oven, rack, [i * .054, y - .002, -.217], [i * .054, y - .002, .306], .0055, 8);
  }
  const fan = groupAt(oven, 0, .408, -.240);
  const recess = cylinder(fan, '#1c1d1e', 0, 0, 0, .158, .019, 36);
  recess.rotation.x = Math.PI / 2;
  const blades = groupAt(fan, 0, 0, .013);
  for (let i = 0; i < 6; i++) {
    const blade = groupAt(blades);
    blade.rotation.z = i * Math.PI / 3;
    roundedBlock(blade, vent, .080, .011, 0, .112, .033, .009, .010).rotation.z = .32;
  }
  const hub = cylinder(fan, rack, 0, 0, .025, .041, .016, 20);
  hub.rotation.x = Math.PI / 2;
  addMesh(fan, new THREE.TorusGeometry(.155, .009, 8, 40), vent, 0, 0, .024);
  for (let i = 0; i < 8; i++) {
    const guard = groupAt(fan, 0, 0, .025);
    guard.rotation.z = i * Math.PI / 4;
    rod(guard, vent, [.057, 0, 0], [.152, 0, 0], .008, 7);
  }
  function lightChamber(power) {
    for (const [material, , fill] of litMetals) {
      material.envMapIntensity = .17 + .55 * power;
      material.emissiveIntensity = fill * power;
    }
  }
  return { blades, lightChamber };
}

function buildOvenLights(oven) {
  const covers = [];
  const bulbs = new THREE.MeshBasicMaterial({ color: '#fff1c7', toneMapped: false, userData: { independentExposure: true, fixtureExposure: true } });
  const glowMap = radialGlow(80, [255, 225, 173], [255, 163, 83], 1.65);
  glowMap.magFilter = glowMap.minFilter = THREE.LinearFilter;
  glowMap.userData.linearPixels = true;
  const halo = new THREE.MeshBasicMaterial({ map: glowMap, transparent: true, depthWrite: false, toneMapped: false });
  const spill = halo.clone();
  const glows = [];
  const insideLights = [-.325, .325].map(x => {
    covers.push(box(oven, bulbs, x, .662, -.093, .065, .030, .056, false));
    const glow = plane(oven, halo, x, .648, -.052, .28, .24);

    glows.push(glow);
    const spot = new THREE.SpotLight(lampColor, 0, .73, .58, .78, 2);
    spot.name = 'oven-interior-light';
    spot.position.set(x, .650, -.105);
    spot.target.position.set(x * .66, .296, .202);
    oven.add(spot, spot.target);
    return spot;
  });
  const glassGlow = plane(oven, halo, 0, .525, faceZ - .041, .82, .29);

  glows.push(glassGlow);
  const floor = horizontalPlane(oven, spill, 0, -.124, .758, 1.28, .95);
  floor.name = 'oven-floor-glow';
  for (const glow of [...glows, floor]) {
    glow.material.userData.fixtureGlow = true;
    compositeDisplaySpill(glow);
  }

  const outward = new THREE.SpotLight(lampColor, 0, 1.17, .66, .82, 2);
  outward.name = 'oven-spill-light';
  outward.position.set(0, .45, faceZ + .026);
  outward.target.position.set(0, -.15, .95);
  oven.add(outward, outward.target);
  const litSurfaces = [...covers, ...glows, floor];
  return (power, open) => {
    for (const part of litSurfaces) part.visible = power > .025;
    for (const light of insideLights) light.intensity = power * 1.02;
    outward.intensity = power * (.17 + .55 * open);
    halo.opacity = .42 * power;
    spill.opacity = power * (.18 + .34 * open);
  };
}

function buildTray(oven, rack) {
  const tray = groupAt(oven, 0, rackLevels[0] + .010, .047);
  tray.name = 'oven-bread-tray';
  roundedBlock(tray, rack, 0, .011, 0, .435, .021, .324, .019);
  box(tray, '#e3c18f', 0, .023, 0, .396, .004, .276, false);
  for (const side of [-1, 1]) box(tray, rack, side * .212, .025, 0, .015, .022, .300);
  for (const z of [-.154, .154]) box(tray, rack, 0, .025, z, .414, .022, .014);
  const bread = [];
  for (const [x, z, yaw] of [[-.109, -.072, -.21], [.099, -.061, .16], [-.086, .077, .20], [.111, .072, -.10]]) {
    const roll = groupAt(tray, x, .027, z, yaw);
    buildCroissant(roll);
    const mesh = roll.children[0];
    const regular = mesh.material.clone();
    const lit = regular.clone();
    lit.userData.independentExposure = 'outlined';
    lit.userData.fixtureExposure = true;
    lit.emissive.set('#cf8844');
    mesh.material = regular;
    bread.push({ roll, mesh, regular, lit });
  }
  tray.visible = false;
  return { tray,
    setBake(progress) {
      for (const { roll, lit, regular } of bread) {
        roll.scale.setScalar(.55 + .12 * progress);
        regular.color.setRGB(1.43 - .43 * progress, 1.50 - .50 * progress, 1.54 - .54 * progress);
        lit.color.copy(regular.color);
      }
    },
    lightBread(power) {
      const fill = power * (1 - THREE.MathUtils.smoothstep(tray.position.z, .16, .57));
      for (const { mesh, regular, lit } of bread) {
        mesh.material = fill > .08 ? lit : regular;
        lit.emissiveIntensity = .37 * fill;
      }
    }
  };
}

export function buildCafeOven(parent, x, y, z) {
  const model = groupAt(parent, x, y, z);
  model.name = 'cafe-oven';
  const steel = ovenSteel('#bfc1c0', .86, .29);
  const chrome = ovenSteel('#d6d6d3', .93, .21);
  const copper = ovenSteel('#b97b57', .87, .26);
  const trim = ovenSteel('#292a2a', .30, .34);
  const casing = ovenSteel('#343635', .41, .58);
  casing.envMapIntensity = .22;
  const glass = new THREE.MeshPhysicalMaterial({ color: '#241e19', roughness: .18, envMap: steelEnvironment(),
    envMapIntensity: .36, transparent: true, depthWrite: false, opacity: .67, side: THREE.DoubleSide });

  for (const side of [-1, 1]) box(model, steel, side * .514, .459, .018, .052, .910, .674);
  // The lit enamel is the inner liner. Opaque steel closes the back and horizontal faces.
  offsetMeshDepth(box(model, casing, 0, .458, -.318, ovenWidth, .912, .025), 3).name = 'oven-rear-panel';
  for (const y of [.016, .895]) offsetMeshDepth(box(model, casing, 0, y, .018, 1.037, .028, .674), 3);
  roundedBlock(model, steel, 0, .824, .326, ovenWidth, .166, .082, .019);
  roundedBlock(model, trim, 0, .827, .370, .967, .108, .014, .018);
  const standby = bakeDisplay(false), active = bakeDisplay(true);
  const screen = new THREE.MeshBasicMaterial({ map: standby, toneMapped: false, userData: { independentExposure: true, fixtureExposure: true } });
  plane(model, screen, 0, .829, .380, .294, .092);
  box(model, trim, 0, .031, .334, 1.034, .047, .061);
  frame(model, trim, .389, .336, 1.016, .685, .043, [.854, .592, .049], .023);
  for (const x of [-.374, -.232, -.09, .09, .232, .374]) {
    box(model, '#191919', x, .717, .371, .098, .010, .012, false);
  }

  const door = groupAt(model, 0, .067, faceZ + .005);
  door.name = 'oven-hinged-door';
  frame(door, steel, .341, 0, ovenWidth, .681, .025, [.939, .439, .053], .039);
  offsetMeshDepth(frame(door, chrome, .323, .037, .957, .457, .055, [.939, .439, .051], .007), -3);
  frame(door, trim, .323, .036, .939, .439, .051, [.792, .323, .033], .008);
  const window = addMesh(door, new THREE.ShapeGeometry(roundedShape(.795, .326, .034), 6), glass, 0, .323, .043, false);
  window.name = 'oven-door-glass';
  window.renderOrder = 8;
  for (const x of [-.439, .439]) roundedBlock(door, steel, x, .601, .081, .082, .058, .094, .015);
  rod(door, chrome, [-.444, .601, .113], [.444, .601, .113], .023, 24);
  rod(door, copper, [.333, .601, .113], [.374, .601, .113], .024, 24);
  const { blades, lightChamber } = buildChamber(model, chrome.clone());
  const illuminate = buildOvenLights(model);
  const { tray, setBake, lightBread } = buildTray(model, chrome);
  const shelf = new THREE.Vector3(0, rackLevels[0] + .010, .047);
  function setState(open, power, elapsed) {
    door.rotation.x = 1.51 * open;
    glass.opacity = .68 - .51 * power;
    blades.rotation.z = power > .16 ? -elapsed / 125 : 0;
    screen.map = power > .16 ? active : standby;
    lightChamber(power);
    lightBread(power);
    illuminate(power, open);
  }
  setState(0, 0, 0);
  return { model, door, tray, shelf, setBake, setState };
}
