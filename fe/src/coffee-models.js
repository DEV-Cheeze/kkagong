import * as THREE from './vendor/three.module.min.js';
import { addMesh, canvasTexture, ceramicMaterial, cupHandle, cupSides, groupAt, lathe, mapped } from './cafe-map.js';
import { fullCupMs, remainingCoffee } from './coffee-state.js';
import { coffeeDetails } from './coffee-menu.js';
import { shadeCeramicCup } from './ceramic-shadows.js';

const fullTurn = Math.PI * 2;
const clear = { transparent: true, depthWrite: false };
const icedSides = 72;
const topGeometry = new THREE.RingGeometry(0, 1, icedSides, 2).rotateX(-Math.PI / 2);
const topVertices = topGeometry.getAttribute('position').array;
const steamGeometry = new THREE.PlaneGeometry(1, 1);
const cameraAngle = new THREE.Quaternion();
const parentAngle = new THREE.Quaternion();
const icedGlass = { base: .091, rim: .115, wall: .0036, foot: .004, bottom: .029, lip: .275 };
const profiles = {
  ice: {
    base: icedGlass.base - icedGlass.wall, rim: icedGlass.rim - icedGlass.wall,
    bottom: icedGlass.bottom, height: icedGlass.lip - icedGlass.bottom, full: .214
  },
  hot: { base: .070, rim: .122, bottom: .044, height: .123, full: .149 }
};
const milkDrinks = {
  latte: {
    sides: ['#ebd8b8', '#d6ad86', '#a3724c'],
    foam: ['#89502c', '#bd7d48', '#db9f5f']
  },
  matcha: {
    sides: ['#eeead2', '#b2c298', '#64854d'],
    foam: ['#4e6736', '#638f4d', '#9aad70']
  },
  chocolate: {
    sides: ['#c9a18c', '#b08371', '#8c604b'],
    foam: ['#56352b', '#754838', '#a0765c']
  }
};
const strawStart = new THREE.Vector3(.043, .046, -.044);
const strawTip = new THREE.Vector3(.072, .343, -.052);
const strawAxis = strawTip.clone().sub(strawStart);
const strawLength = strawAxis.length();
const strawGeometry = new THREE.LatheGeometry([
  [.0086, 0], [.0091, .0015], [.0091, strawLength - .0015],
  [.0083, strawLength], [.0062, strawLength], [.0058, strawLength - .0015],
  [.0058, strawLength - .016], [0, strawLength - .016]
].map(([x, y]) => new THREE.Vector2(x, y)), 24);
const strawAngle = new THREE.Quaternion().setFromUnitVectors(new THREE.Vector3(0, 1, 0), strawAxis.normalize());
const lemonRindGeometry = new THREE.CylinderGeometry(.054, .054, .008, 32);
const lemonPulpGeometry = new THREE.CircleGeometry(.051, 32).rotateX(-Math.PI / 2);
let materials;

function americanoSurface() {
  return canvasTexture(20, 20, ctx => {
    for (let y = 0; y < 20; y++) {
      for (let x = 0; x < 20; x++) {
        const radiusSquared = (x - 9.5) ** 2 + (y - 9.5) ** 2;
        ctx.fillStyle = radiusSquared < 53 ? 'rgba(59,25,13,.996)'
          : radiusSquared < 80 ? 'rgba(104,45,20,.988)' : 'rgba(160,87,39,.955)';
        ctx.fillRect(x, y, 1, 1);
      }
    }
    ctx.fillStyle = 'rgba(216,142,68,.832)';
    ctx.fillRect(5, 2, 5, 1);
    ctx.fillRect(3, 3, 3, 1);
  });
}

function colorChannels(hex) {
  const value = Number.parseInt(hex.slice(1), 16);
  return [value >>> 16, (value >>> 8) & 255, value & 255];
}

function milkTexture(sides) {
  const width = 96, height = 128;
  const [bottom, middle, top] = sides.map(colorChannels);
  const texture = canvasTexture(width, height, ctx => {
    const image = ctx.createImageData(width, height);
    const { smoothstep, lerp } = THREE.MathUtils;
    for (let x = 0; x < width; x++) {
      const angle = (x + .5) * fullTurn / width;
      // The coffee or tea diffuses into the milk at slightly different heights around the cup.
      const blendHeight = .55 + .059 * Math.sin(angle * 2 + .8) + .027 * Math.sin(angle * 3 - 1.2);
      for (let y = 0; y < height; y++) {
        const level = 1 - (y + .5) / height;
        const milkMix = smoothstep(level, blendHeight - .27, blendHeight + .23);
        const topMix = smoothstep(level, blendHeight + .02, 1);
        const offset = (y * width + x) * 4;
        for (let channel = 0; channel < 3; channel++) {
          const blend = lerp(bottom[channel], middle[channel], milkMix);
          image.data[offset + channel] = lerp(blend, top[channel], topMix);
        }
        image.data[offset + 3] = 255;
      }
    }
    ctx.putImageData(image, 0, 0);
  });
  texture.magFilter = texture.minFilter = THREE.LinearFilter;
  texture.wrapS = THREE.RepeatWrapping;
  texture.userData.linearPixels = true;
  return texture;
}

function clearDrink(side, back, top, centerOpacity, edgeOpacity, backOpacity) {
  const wall = new THREE.MeshLambertMaterial({ ...clear, color: side });
  wall.userData.glassFresnel = { base: centerOpacity, edge: edgeOpacity, power: 1.65 };
  return {
    wall, top,
    back: new THREE.MeshLambertMaterial({ ...clear, color: back, side: THREE.BackSide, opacity: backOpacity })
  };
}

function lemonadeMaterials() {
  const haze = canvasTexture(2, 48, ctx => {
    const depth = ctx.createLinearGradient(0, 0, 0, 48);
    depth.addColorStop(0, 'rgba(248,247,231,.48)');
    depth.addColorStop(.56, 'rgba(246,242,217,.66)');
    depth.addColorStop(1, 'rgba(244,234,191,.86)');
    ctx.fillStyle = depth;
    ctx.fillRect(0, 0, 2, 48);
  });
  const meniscus = canvasTexture(48, 48, ctx => {
    const surface = ctx.createRadialGradient(24, 24, 0, 24, 24, 24);
    surface.addColorStop(0, 'rgba(247,246,226,.30)');
    surface.addColorStop(.83, 'rgba(247,246,226,.24)');
    surface.addColorStop(.94, 'rgba(250,248,232,.31)');
    surface.addColorStop(.985, 'rgba(252,250,235,.48)');
    surface.addColorStop(1, 'rgba(246,238,209,.34)');
    ctx.fillStyle = surface;
    ctx.fillRect(0, 0, 48, 48);
  });
  for (const texture of [haze, meniscus]) {
    texture.magFilter = texture.minFilter = THREE.LinearFilter;
    texture.userData.linearPixels = true;
  }
  const top = mapped(meniscus, '#fff', { ...clear, flatShading: false });
  top.userData.glassReflection = true;
  const drink = clearDrink('#fff', '#efecd5', top, .69, .34, .16);
  drink.wall.map = haze;
  return drink;
}

function latteTexture([edge, crema, warm]) {
  return canvasTexture(20, 20, ctx => {
    ctx.fillStyle = edge;
    ctx.fillRect(0, 0, 20, 20);
    ctx.fillStyle = crema;
    for (let y = 2; y < 18; y++) {
      const inset = Math.ceil(10 - Math.sqrt(80 - (y - 9.5) ** 2));
      ctx.fillRect(inset, y, 20 - 2 * inset, 1);
    }
    ctx.fillStyle = warm;
    ctx.fillRect(5, 2, 5, 1);
    ctx.fillRect(3, 3, 3, 1);

    ctx.setTransform(-1, 0, 0, -1, 20, 20);
    ctx.fillStyle = '#edd0a0';
    ctx.fillRect(6, 11, 8, 1);
    ctx.fillRect(7, 12, 6, 1);
    ctx.fillRect(8, 13, 4, 1);
    ctx.fillRect(9, 14, 2, 1);
    ctx.fillStyle = '#f6e3bb';
    ctx.fillRect(6, 5, 3, 2);
    ctx.fillRect(11, 5, 3, 2);
    ctx.fillRect(5, 6, 5, 1);
    ctx.fillRect(10, 6, 5, 1);
    ctx.fillRect(4, 7, 12, 2);
    ctx.fillRect(5, 9, 10, 2);
    ctx.fillRect(7, 11, 6, 1);
    ctx.fillStyle = '#fff1d4';
    ctx.fillRect(6, 5, 2, 1);
  });
}

function vaporTexture() {
  return canvasTexture(8, 14, ctx => {
    ctx.fillStyle = 'rgba(255,245,224,.35)';
    ctx.fillRect(4, 2, 2, 3);
    ctx.fillRect(3, 4, 3, 3);
    ctx.fillRect(2, 6, 3, 3);
    ctx.fillRect(3, 8, 3, 3);
    ctx.fillStyle = 'rgba(255,245,224,.77)';
    ctx.fillRect(4, 4, 1, 2);
    ctx.fillRect(3, 6, 1, 3);
    ctx.fillRect(4, 9, 1, 2);
  });
}

function lemonTexture() {
  const size = 36;
  const pulp = ['#f5d766', '#edc24b', '#f7d263', '#f2cb53'];
  const segmentAngle = fullTurn / 8;
  return canvasTexture(size, size, ctx => {
    ctx.fillStyle = '#ffedb5';
    ctx.fillRect(0, 0, size, size);
    for (let y = 0; y < size; y++) {
      for (let x = 0; x < size; x++) {
        const dx = x + .5 - size / 2;
        const dy = y + .5 - size / 2;
        const radius = Math.hypot(dx, dy);
        const segment = (Math.atan2(dy, dx) + Math.PI) / segmentAngle;
        const edge = Math.abs(segment - Math.round(segment)) * segmentAngle;
        if (radius < 2 || radius > 16.4 || radius * Math.sin(edge) < .62) continue;
        ctx.fillStyle = pulp[Math.floor(segment) % pulp.length];
        ctx.fillRect(x, y, 1, 1);
      }
    }
  });
}

function initializeMaterials() {
  const ice = canvasTexture(8, 8, ctx => {
    ctx.fillStyle = 'rgba(173,209,211,.30)';
    ctx.fillRect(0, 0, 8, 8);
    ctx.fillStyle = 'rgba(148,184,186,.50)';
    ctx.fillRect(6, 2, 2, 6);
    ctx.fillRect(1, 7, 6, 1);
    ctx.fillStyle = 'rgba(239,252,245,.88)';
    ctx.fillRect(1, 1, 5, 1);
    ctx.fillRect(1, 2, 1, 3);
    ctx.fillRect(4, 6, 2, 1);
  });
  const glass = new THREE.MeshLambertMaterial({ ...clear, color: '#e9f7f7' });
  glass.userData.glassFresnel = { base: .048, edge: .46 };
  const glassBack = new THREE.MeshLambertMaterial({ ...clear, color: '#c3dce0', opacity: .075, side: THREE.BackSide });
  const glassBase = new THREE.MeshLambertMaterial({ ...clear, color: '#bed0cf', opacity: .54, depthWrite: true });
  glassBase.userData.glassFoot = true;
  const glassRim = new THREE.MeshLambertMaterial({ ...clear, color: '#deebe9', opacity: .42 });
  for (const material of [glass, glassBase, glassRim]) material.userData.glassReflection = true;
  const americanoTop = mapped(americanoSurface(), '#fff', clear);
  const drinks = {
    americano: {
      hot: { wall: ceramicMaterial('#60341f'), top: americanoTop },
      ice: clearDrink('#794527', '#9d6137', americanoTop, .991, .62, .36)
    },
    lemonade: { ice: lemonadeMaterials() }
  };
  for (const [name, { sides, foam }] of Object.entries(milkDrinks)) {
    drinks[name] = {
      hot: { wall: ceramicMaterial(foam[1]), top: mapped(latteTexture(foam)) },
      ice: { wall: mapped(milkTexture(sides), '#fff', { flatShading: false }), top: ceramicMaterial(sides[2]) }
    };
  }
  return {
    glass,
    glassBack,
    glassBase,
    glassRim,
    glassDepth: new THREE.MeshBasicMaterial({ transparent: true, colorWrite: false }),
    drinks,
    ice: mapped(ice, '#fff', { ...clear, flatShading: false, opacity: .74 }),
    lemonPulp: mapped(lemonTexture()),
    steam: vaporTexture()
  };
}

function roundProfile(parent, material, coordinates, shadow = true) {
  return lathe(parent, material, coordinates, 0, 0, 0, cupSides, shadow);
}

function glassDetails(parent) {
  const { base, rim, wall, foot, bottom, lip } = icedGlass;
  const shell = [[base, bottom], [rim - .0009, lip - .004]];
  const edge = [
    [rim - .0009, lip - .004], [rim + .0007, lip - .002], [rim + .0003, lip + .0002],
    [rim - .0013, lip + .0008], [rim - wall + .0005, lip], [rim - wall, lip - .0024]
  ];
  const heel = [
    [base - .009, foot], [base - .004, foot + .002],
    [base - .001, foot + .006], [base + .001, foot + .012], [base + .001, foot + .019], [base, bottom]
  ];
  const profile = (material, points) => lathe(parent, material, points, 0, 0, 0, icedSides, false);
  const outside = profile(materials.glass, shell);
  outside.renderOrder = 22;
  outside.userData.tabletopShadowCaster = true;
  // The inner wall is behind the coffee. The clear outer wall is blended over it and the ice.
  profile(materials.glassBack, [[base - wall, bottom], [rim - wall, lip - .0024]]).renderOrder = 16;
  // Draw the inner floor behind the liquid so the visible heel remains a thin ring.
  const insideBase = profile(materials.glassBack, [[0, bottom - .002], [base - wall, bottom]]);
  insideBase.renderOrder = 16;
  insideBase.userData.tabletopShadowCaster = true;
  const heelMesh = profile(materials.glassBase, heel);
  heelMesh.renderOrder = 23;
  heelMesh.userData.tabletopShadowCaster = true;
  const rimMesh = profile(materials.glassRim, edge);
  rimMesh.renderOrder = 24;
  for (const mesh of [outside, heelMesh, rimMesh]) mesh.receiveShadow = true;
  // Use the visible profile for the thin pixel outline even where the glass itself is nearly clear.
  profile(materials.glassDepth, [...heel, ...edge]).renderOrder = 25;
}

function ceramicDetails(parent) {
  const saucer = new THREE.Path();
  saucer.moveTo(0, .006);
  saucer.lineTo(.128, .006);
  saucer.bezierCurveTo(.146, .006, .165, .015, .165, .027);
  saucer.bezierCurveTo(.165, .038, .153, .037, .141, .032);
  saucer.bezierCurveTo(.126, .026, .112, .022, .097, .022);
  saucer.lineTo(0, .022);
  const saucerMesh = roundProfile(parent, ceramicMaterial('#d4c19f'), saucer.getPoints(5));

  const cup = new THREE.Path();
  cup.moveTo(0, .022);
  cup.lineTo(.071, .022);
  cup.bezierCurveTo(.084, .022, .095, .038, .102, .059);
  cup.bezierCurveTo(.117, .103, .131, .134, .132, .156);
  cup.bezierCurveTo(.1325, .164, .130, .166, .124, .166);
  cup.bezierCurveTo(.119, .166, .117, .163, .116, .151);
  cup.bezierCurveTo(.114, .127, .102, .094, .092, .072);
  cup.bezierCurveTo(.081, .048, .075, .043, .069, .043);
  cup.lineTo(0, .043);
  const bowl = roundProfile(parent, ceramicMaterial('#f4e5ca'), cup.getPoints(6));

  const handle = cupHandle(parent, '#eedec1', [
    [.125, .134], [.149, .129], [.174, .127], [.174, .104],
    [.174, .081], [.134, .066], [.106, .077]
  ], .012);
  handle.rotation.y = .17;
  shadeCeramicCup(bowl, saucerMesh, handle, { foot: .075, base: .022, lip: .166, plate: .165 });
}

function waveHeight(x, z, radius, tiltX, tiltZ, phase, rippleHeight) {
  const ripples = ((x * x - z * z) * Math.sin(phase) + 2 * x * z * Math.cos(phase)) / (radius * radius);
  return x * tiltZ - z * tiltX + rippleHeight * ripples;
}

function roundedIce(size) {
  const radius = .006;
  const geometry = new THREE.BoxGeometry(size, size * .73, size * .89, 5, 5, 5);
  const { position, normal } = geometry.attributes;
  const corner = new THREE.Vector3(), inner = new THREE.Vector3();
  const half = new THREE.Vector3(size / 2 - radius, size * .365 - radius, size * .445 - radius);
  const min = half.clone().negate();
  for (let i = 0; i < position.count; i++) {
    corner.fromBufferAttribute(position, i);
    inner.copy(corner).clamp(min, half);
    corner.sub(inner).normalize();
    normal.setXYZ(i, corner.x, corner.y, corner.z);
    inner.addScaledVector(corner, radius);
    position.setXYZ(i, inner.x, inner.y, inner.z);
  }
  return geometry;
}

function icePieces(parent, withLemon) {
  const pieces = withLemon
    ? [[.023, -.052, .49, .043, .010], [.041, .039, -.43, .048, .013]]
    : [[-.042, -.024, .49, .055, .010], [.036, -.021, -.43, .051, .004], [-.004, .043, -.72, .053, .017]];
  return pieces.map(([x, z, turn, size, rise]) => {
    const piece = groupAt(parent, x, 0, z, turn);
    const cube = addMesh(piece, roundedIce(size), materials.ice, 0, 0, 0, false);
    cube.rotation.set(.32, 0, -.26);
    cube.renderOrder = 20;
    return { piece, turn, rise, size };
  });
}

function floatingLemon(parent) {
  const slice = groupAt(parent);
  slice.name = 'lemon-slice';
  addMesh(slice, lemonRindGeometry, ceramicMaterial('#cfa633'), 0, 0, 0, false).receiveShadow = true;
  addMesh(slice, lemonPulpGeometry, materials.lemonPulp, 0, .0041, 0, false).receiveShadow = true;
  const underside = addMesh(slice, lemonPulpGeometry, materials.lemonPulp, 0, -.0041, 0, false);
  underside.rotation.x = Math.PI;
  underside.receiveShadow = true;
  return slice;
}

export function createCoffeeCup(parent, kind, { prepareIce = false } = {}) {
  materials ??= initializeMaterials();
  const model = groupAt(parent);
  model.scale.setScalar(.7);
  const { coffee, temperature } = coffeeDetails(kind);
  const hot = temperature === 'hot';
  const drink = materials.drinks[coffee][temperature];
  const { base, rim, bottom, full, height } = profiles[temperature];
  const clearance = hot ? .0026 : .0012;
  const body = groupAt(model);
  (hot ? ceramicDetails : glassDetails)(body);
  let straw;
  if (!hot) {
    straw = addMesh(model, strawGeometry, ceramicMaterial('#cdbc9f'), ...strawStart.toArray(), false);
    straw.name = 'straw';
    straw.quaternion.copy(strawAngle);
  }
  const sides = new THREE.LatheGeometry([
    new THREE.Vector2(base - clearance, 0), new THREE.Vector2(rim - clearance, height)
  ], hot ? cupSides : icedSides);
  const wallPosition = sides.getAttribute('position');
  const freshPosition = wallPosition.array.slice();
  const liquid = addMesh(model, sides, drink.wall, 0, bottom, 0, false);
  const back = drink.back ? addMesh(model, sides, drink.back, 0, bottom, 0, false) : null;
  // Blend the far wall first so the floating ice can sit visibly above the meniscus.
  if (back) {
    back.frustumCulled = false;
    back.renderOrder = 17;
    liquid.renderOrder = 21;
  }
  liquid.receiveShadow = true;
  liquid.frustumCulled = false;
  const surface = addMesh(model, topGeometry.clone(), drink.top, 0, 0, 0, false);
  if (!hot) surface.renderOrder = 19;
  const surfacePositions = surface.geometry.getAttribute('position');
  surface.receiveShadow = true;
  const lemon = coffee === 'lemonade' ? floatingLemon(model) : null;
  const ice = hot ? [] : icePieces(model, Boolean(lemon));
  const steam = hot ? [0, 1].map((index) => {
    const material = new THREE.MeshBasicMaterial({
      color: '#fff3df', map: materials.steam, transparent: true, opacity: 0, depthWrite: false, side: THREE.DoubleSide
    });
    const plume = addMesh(model, steamGeometry, material, 0, 0, -.009 + index * .018, false);
    plume.renderOrder = 24;
    return plume;
  }) : [];
  let fill = -1;
  let level = bottom;
  let radius = base;
  let wasMoving = false;
  let visibleIce = prepareIce ? 0 : ice.length;
  model.visible = false;

  return {
    model, body,
    pourHeight: full * model.scale.y,
    iceCount: ice.length,
    iceScoopHeight: hot ? undefined : (bottom + height) * model.scale.y + .086,
    setIceCount(count) { visibleIce = count; },
    iceLanding(index, point) {
      const { piece, size } = ice[index];
      // Return the landing point in world coordinates for the barista's ice animation.
      model.localToWorld(point.set(piece.position.x, .048 + index * .006, piece.position.z));
      return size * model.scale.y * .93;
    },
    animate(sample, now, time, camera, motion, stir = 0) {
      if (!model.visible) return false;
      const fraction = remainingCoffee(sample, now) / fullCupMs;
      const phase = time / 870 + model.position.x * 2 + model.position.z;
      const tipX = motion ? Math.sin(phase) * .026 + Math.sin(phase * 3.7) * .115 * stir : 0;
      const tipZ = motion ? Math.cos(phase * .82) * .031 + Math.cos(phase * 3.7) * .115 * stir : 0;
      const ripplePhase = phase * 1.21;
      const rippleHeight = .0018 + .0038 * stir;
      const filled = fraction > .001;
      if (straw && prepareIce) straw.visible = fraction >= .98;
      surface.visible = liquid.visible = filled;
      if (back) back.visible = filled;
      if (fraction !== fill || motion || wasMoving) {
        fill = fraction;
        level = THREE.MathUtils.lerp(bottom, full, fill);
        radius = THREE.MathUtils.lerp(base, rim, (level - bottom) / height) - clearance;
        surface.position.y = level;
        surface.scale.set(radius, 1, radius);
        for (let i = 0; filled && i < topVertices.length; i += 3) {
          const x = topVertices[i];
          const z = topVertices[i + 2];
          const wave = motion ? waveHeight(x * radius, z * radius, radius, tipX, tipZ, ripplePhase, rippleHeight) : 0;
          surfacePositions.setY(i / 3, wave);
        }
        surfacePositions.needsUpdate = true;
        for (let i = 0; filled && i < freshPosition.length; i += 3) {
          const upper = freshPosition[i + 1];
          const scale = upper ? radius / (rim - clearance) : 1;
          const x = freshPosition[i] * scale;
          const z = freshPosition[i + 2] * scale;
          const ripple = upper && motion ? waveHeight(x, z, radius, tipX, tipZ, ripplePhase, rippleHeight) : 0;
          wallPosition.setXYZ(i / 3, x, upper ? level - bottom + ripple : 0, z);
        }
        wallPosition.needsUpdate = true;
      }
      wasMoving = motion;
      for (const [i, { piece, turn, rise }] of ice.entries()) {
        piece.visible = i < visibleIce;
        const bob = motion ? Math.sin(phase + i * 1.6) * .0034 + Math.sin(phase * 3.7 + i * 1.6) * .009 * stir : 0;
        piece.position.y = Math.max(.048 + i * .006, level + rise + bob);
        piece.rotation.y = turn + tipX * 2;
        piece.scale.setScalar(.62 + .38 * fraction);
      }
      if (lemon) {
        lemon.visible = !prepareIce || filled;
        const afloat = THREE.MathUtils.smoothstep(level - bottom, .008, .039);
        const x = -radius * (.32 + tipX * .3);
        const z = radius * (.08 + tipZ * .4);
        const wave = motion ? waveHeight(x, z, radius, tipX, tipZ, ripplePhase, rippleHeight) : 0;
        lemon.position.set(x, level + .0045 + wave * afloat, z);
        lemon.rotation.set(afloat * (.19 + tipX * 1.5), .23 + tipZ * 2, afloat * (-.11 + tipZ * 1.4));
      }
      if (filled && motion && steam.length) {
        camera.getWorldQuaternion(cameraAngle);
        model.getWorldQuaternion(parentAngle).invert().multiply(cameraAngle);
        for (const [i, plume] of steam.entries()) {
          const age = (time / 2310 + i / steam.length) % 1;
          plume.visible = true;
          plume.quaternion.copy(parentAngle);
          plume.position.x = (i - .5) * .055 + Math.sin(age * 4 + i) * .021;
          plume.position.y = level + .055 + age * .174;
          plume.scale.set(.039 + age * .038, .091 + age * .049, 1);
          plume.material.opacity = Math.sin(age * Math.PI) ** 1.5 * .34;
        }
      } else {
        for (const plume of steam) plume.visible = false;
      }
      return filled;
    },
    dispose() {
      model.removeFromParent();
      for (const geometry of new Set(body.children.map(object => object.geometry))) geometry.dispose();
      liquid.geometry.dispose();
      surface.geometry.dispose();
      for (const { piece } of ice) piece.traverse(object => {
        if (!object.isMesh) return;
        object.geometry.dispose();
      });
      for (const plume of steam) plume.material.dispose();
    }
  };
}
