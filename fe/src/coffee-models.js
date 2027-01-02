import * as THREE from './vendor/three.module.min.js';
import { addMesh, canvasTexture, ceramicMaterial, cupHandle, cupSides, groupAt, lathe } from './cafe-map.js';
import { fullCupMs, remainingCoffee } from './coffee-state.js';
import { coffeeDetails } from './coffee-menu.js';
import { shadeCeramicCup } from './ceramic-shadows.js';
import { buildDrinkIceCube } from './furniture/cafe-ice-cubes.js';
import { addAmericanoStraw, americanoGlass, americanoGlassSides, americanoLiquidMaterials, buildAmericanoGlass } from './furniture/cafe-americano-glass.js';
import { buildCafeIcedGlass, glassInnerRadius, icedGlass, icedGlassSides } from './furniture/cafe-iced-glass.js';
import { buildMatchaGlass, matchaGlass, matchaLiquidMaterials, matchaLiquidRadius, matchaStraw } from './furniture/cafe-matcha-glass.js';
import { addLemonadeStraw, buildLemonadeContents, buildLemonadeGlass, lemonadeGlass, lemonadeLiquidRadius, lemonadeMaterials } from './furniture/cafe-lemonade-glass.js';
import { addIcedLatteStraw, buildIcedLatteGlass, icedLatteGlass, icedLatteLiquidRadius, icedLatteMaterials } from './furniture/cafe-iced-latte-glass.js';
import { icedChocolateMaterials } from './furniture/cafe-iced-chocolate-glass.js';
import { hotDrinkMaterials } from './furniture/cafe-hot-drink-materials.js';

const hotTopGeometry = liquidSurfaceGeometry(cupSides, -Math.PI / 2);
const icedTopGeometry = liquidSurfaceGeometry(icedGlassSides);
const americanoTopGeometry = liquidSurfaceGeometry(americanoGlassSides);
const meniscusHeight = .0018;
const steamGeometry = new THREE.PlaneGeometry(1, 1);
const cameraAngle = new THREE.Quaternion();
const parentAngle = new THREE.Quaternion();
const hotCupInterior = new THREE.Path();
hotCupInterior.moveTo(.124, .166);
hotCupInterior.bezierCurveTo(.119, .166, .117, .163, .116, .151);
hotCupInterior.bezierCurveTo(.114, .127, .102, .094, .092, .072);
hotCupInterior.bezierCurveTo(.081, .048, .075, .043, .069, .043);
const hotCupInteriorPoints = hotCupInterior.getPoints(6);
const hotCupWall = hotCupInteriorPoints.map(({ x, y }) => [x, y]).reverse();

function hotCupRadius(y) {
  return glassInnerRadius(hotCupWall, 0, y);
}

const profiles = {
  ice: {
    base: icedGlass.base - icedGlass.wall, rim: icedGlass.rim - icedGlass.wall,
    bottom: icedGlass.bottom, height: icedGlass.lip - icedGlass.bottom, full: .214
  },
  americano: {
    base: americanoGlass.base - americanoGlass.wall, rim: americanoGlass.rim - americanoGlass.wall,
    bottom: americanoGlass.bottom, height: americanoGlass.lip - americanoGlass.bottom, full: .307
  },
  latte: {
    base: icedLatteLiquidRadius(icedLatteGlass.bottom), rim: icedLatteLiquidRadius(icedLatteGlass.lip),
    bottom: icedLatteGlass.bottom, height: icedLatteGlass.lip - icedLatteGlass.bottom,
    full: icedLatteGlass.full, radiusAt: icedLatteLiquidRadius
  },
  matcha: {
    base: matchaLiquidRadius(matchaGlass.bottom), rim: matchaLiquidRadius(matchaGlass.lip),
    bottom: matchaGlass.bottom, height: matchaGlass.lip - matchaGlass.bottom, full: matchaGlass.full, radiusAt: matchaLiquidRadius
  },
  lemonade: {
    base: lemonadeLiquidRadius(lemonadeGlass.bottom), rim: lemonadeLiquidRadius(lemonadeGlass.lip),
    bottom: lemonadeGlass.bottom, height: lemonadeGlass.lip - lemonadeGlass.bottom,
    full: lemonadeGlass.full, radiusAt: lemonadeLiquidRadius
  },
  hot: { base: hotCupRadius(.044), rim: hotCupRadius(.166), bottom: .044, height: .166 - .044, full: .149, radiusAt: hotCupRadius }
};
const icedDrinkMaterials = {
  americano: americanoLiquidMaterials,
  chocolate: icedChocolateMaterials,
  latte: icedLatteMaterials,
  lemonade: lemonadeMaterials,
  matcha: matchaLiquidMaterials
};
const buildCupBody = {
  hot: ceramicDetails,
  ice: buildCafeIcedGlass,
  americano: buildAmericanoGlass,
  latte: buildIcedLatteGlass,
  matcha: buildMatchaGlass,
  lemonade: buildLemonadeGlass
};
const buildCupStraw = {
  americano: addAmericanoStraw,
  latte: addIcedLatteStraw,
  lemonade: addLemonadeStraw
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
const matchaStrawAxis = matchaStraw.tip.clone().sub(matchaStraw.start);
const matchaStrawLength = matchaStrawAxis.length();
const matchaStrawAngle = new THREE.Quaternion().setFromUnitVectors(new THREE.Vector3(0, 1, 0), matchaStrawAxis.normalize());
let steamMap;
const drinkMaterials = new Map();
const bodies = new Map();

function liquidSurfaceGeometry(sides, yaw = 0) {
  const rings = [0, .54, .87, .95, 1];
  const geometry = new THREE.RingGeometry(0, 1, sides, rings.length - 1).rotateX(-Math.PI / 2).rotateY(yaw);
  const { position, uv } = geometry.attributes;
  for (let i = 0; i < position.count; i++) {
    const ring = Math.floor(i / (sides + 1));
    if (ring === 0) continue;
    const scale = rings[ring] * (rings.length - 1) / ring;
    const x = position.getX(i) * scale;
    const z = position.getZ(i) * scale;
    position.setXYZ(i, x, 0, z);
    uv.setXY(i, .5 + x / 2, .5 - z / 2);
  }
  return geometry;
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

function getDrinkMaterials(coffee, temperature) {
  const key = `${coffee}/${temperature}`;
  if (!drinkMaterials.has(key)) {
    const drink = temperature === 'hot' ? hotDrinkMaterials(coffee) : icedDrinkMaterials[coffee]();
    drinkMaterials.set(key, drink);
  }
  return drinkMaterials.get(key);
}

function roundProfile(parent, material, coordinates, shadow = true) {
  return lathe(parent, material, coordinates, 0, 0, 0, cupSides, shadow);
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
  const bowl = roundProfile(parent, ceramicMaterial('#f4e5ca'), [
    ...cup.getPoints(6), ...hotCupInteriorPoints.slice(1), new THREE.Vector2(0, .043)
  ]);

  const handle = cupHandle(parent, '#eedec1', [
    [.125, .134], [.149, .129], [.174, .127], [.174, .104],
    [.174, .081], [.134, .066], [.106, .077]
  ], .012);
  handle.rotation.y = .17;
  shadeCeramicCup(bowl, saucerMesh, handle, { foot: .075, base: .022, lip: .166, plate: .165 });
}

function waveHeight(x, z, radius, tiltX, tiltZ, sine, cosine, rippleHeight) {
  const ripples = ((x * x - z * z) * sine + 2 * x * z * cosine) / (radius * radius);
  return x * tiltZ - z * tiltX + rippleHeight * ripples;
}

const standardIce = [[-.042, -.024, .49, .055, .010], [.036, -.021, -.43, .051, .004], [-.004, .043, -.72, .053, .017]];
const lemonadeIce = [[.035, -.017, .49, .063, .008], [-.033, -.018, -.43, .060, -.024], [.002, .036, -.72, .057, -.061]];
const drinkIce = {
  americano: [[-.019, .025, .63, .061, .013], [.028, -.021, -.41, .061, -.012], [-.018, -.013, -.75, .063, -.094]],
  'iced-matcha-latte': [[-.033, .022, .62, .071, -.068], [.037, .016, -.52, .067, -.124], [.012, -.047, -.83, .060, .002]],
  lemonade: lemonadeIce,
  'iced-latte': lemonadeIce,
  'iced-chocolate-latte': lemonadeIce
};

function icePieces(parent, kind, spread) {
  return (drinkIce[kind] ?? standardIce).map(([x, z, turn, size, rise, tilt = .32, roll = -.26], index) => {
    const piece = groupAt(parent, x * spread, 0, z * spread, turn);
    const cube = buildDrinkIceCube(piece, index, size);
    piece.name = 'cup-ice-piece';
    cube.rotation.set(tilt, 0, roll);
    return { piece, turn, rise, size };
  });
}

export function createCoffeeCup(parent, kind, { prepareIce = false } = {}) {
  const model = groupAt(parent);
  model.scale.setScalar(.7);
  const { coffee, temperature } = coffeeDetails(kind);
  const hot = temperature === 'hot';
  const tallGlass = kind === 'americano';
  const matcha = kind === 'iced-matcha-latte';
  const lemonade = coffee === 'lemonade';
  const drink = getDrinkMaterials(coffee, temperature);
  const glassStyle = coffee === 'chocolate' ? 'latte' : coffee;
  const profile = !hot && Object.hasOwn(profiles, glassStyle) ? glassStyle : temperature;
  const latteGlass = profile === 'latte';
  const { base, rim, bottom, full, height, radiusAt } = profiles[profile];
  // A slight overlap with the opaque ceramic wall closes the seam at every fill level.
  const clearance = hot ? -.0005 : tallGlass ? .0005 : .0012;
  const rimLift = hot ? 0 : meniscusHeight;
  const body = groupAt(model);
  if (!bodies.has(profile)) {
    const template = new THREE.Group();
    buildCupBody[profile](template);
    bodies.set(profile, template);
  }
  // Only the liquid and its effects deform. Share the cup's static geometry and shading.
  for (const part of bodies.get(profile).children) {
    const mesh = part.clone();
    if (drink.glazeCup) mesh.material = drink.glazeCup(part.material);
    body.add(mesh);
  }
  const addStraw = buildCupStraw[profile];
  const straw = hot ? null : addStraw ? addStraw(model)
    : addMesh(model, strawGeometry, ceramicMaterial(matcha ? matchaStraw.color : '#cdbc9f'),
      ...(matcha ? matchaStraw.start : strawStart).toArray(), false);
  if (straw) {
    straw.name = 'straw';
    if (matcha) {
      straw.scale.y = matchaStrawLength / strawLength;
      straw.quaternion.copy(matchaStrawAngle);
    } else if (!addStraw) straw.quaternion.copy(strawAngle);
  }
  const segmentedWall = radiusAt && !hot;
  const wallRings = segmentedWall ? [new THREE.Vector2(), ...Array.from({ length: 17 }, (_, i) => {
    const y = height * i / 16;
    return new THREE.Vector2(radiusAt(bottom + y) - clearance, y);
  })] : [
    new THREE.Vector2(base - clearance, 0), new THREE.Vector2(rim - clearance, height)
  ];
  const sides = new THREE.LatheGeometry(wallRings, hot ? cupSides : tallGlass ? americanoGlassSides : icedGlassSides);
  const wallPosition = sides.getAttribute('position');
  const freshPosition = wallPosition.array.slice();
  const wallScales = segmentedWall ? new Float32Array(wallRings.length) : null;
  if (wallScales) {
    // The first two rings close the underside and share the same bottom color.
    const uv = sides.getAttribute('uv');
    for (let i = 0; i < uv.count; i++) uv.setY(i, wallRings[i % wallRings.length].y / height);
    wallScales[0] = 1;
  }
  const liquid = addMesh(model, sides, drink.wall, 0, bottom, 0, false);
  const back = drink.back ? addMesh(model, sides, drink.back, 0, bottom, 0, false) : null;
  // Blend the far wall first so the floating ice can sit visibly above the meniscus.
  if (back) {
    back.frustumCulled = tallGlass;
    back.renderOrder = 17;
    liquid.renderOrder = 21;
  }
  liquid.receiveShadow = true;
  if (tallGlass) {
    // Deforming the wall can only make it smaller than this full-glass bound.
    sides.computeBoundingSphere();
  }
  liquid.frustumCulled = tallGlass;
  const surfaceShape = hot ? hotTopGeometry : tallGlass ? americanoTopGeometry : icedTopGeometry;
  const topVertices = surfaceShape.attributes.position.array;
  const surface = addMesh(model, surfaceShape.clone(), drink.top, 0, 0, 0, false);
  if (!hot && drink.top.transparent) surface.renderOrder = 21.1;
  const surfacePositions = surface.geometry.getAttribute('position');
  const surfaceNormals = surface.geometry.getAttribute('normal');
  const hotRimStart = surfacePositions.count - (cupSides + 1);
  surface.receiveShadow = true;
  const lemonadeContents = lemonade ? buildLemonadeContents(model) : null;
  // Bring the cubes closer to the center where the latte glass narrows.
  const ice = hot ? [] : icePieces(model, kind, latteGlass ? .90 : 1);
  let visibleIce = prepareIce ? 0 : ice.length;
  const steam = hot ? [0, 1].map((index) => {
    const material = new THREE.MeshBasicMaterial({
      color: '#fff3df', map: (steamMap ??= vaporTexture()), transparent: true, opacity: 0, depthWrite: false, side: THREE.DoubleSide
    });
    const plume = addMesh(model, steamGeometry, material, 0, 0, -.009 + index * .018, false);
    plume.renderOrder = 24;
    return plume;
  }) : [];
  let fill = -1;
  let level = bottom;
  let radius = base;
  let wasMoving = false;
  model.visible = false;

  return {
    model, body, iceCount: ice.length,
    pourHeight: !hot && (tallGlass || radiusAt) ? full * model.scale.y : undefined,
    iceScoopHeight: !hot && (tallGlass || radiusAt) ? (bottom + height) * model.scale.y + .086 : undefined,
    setIceCount(count) { visibleIce = count; },
    iceLanding(index, point) {
      const { piece, size } = ice[index];
      const height = latteGlass ? .067 + index * .008 : (matcha ? .060 : .052) + index * .007;
      model.localToWorld(point.set(piece.position.x, height, piece.position.z));
      return size * model.scale.y * .93;
    },
    animate(sample, now, time, camera, motion, stir = 0) {
      if (!model.visible) return false;
      const fraction = remainingCoffee(sample, now) / fullCupMs;
      const phase = time / 870 + model.position.x * 2 + model.position.z;
      const tipX = motion ? Math.sin(phase) * .026 + Math.sin(phase * 3.7) * .115 * stir : 0;
      const tipZ = motion ? Math.cos(phase * .82) * .031 + Math.cos(phase * 3.7) * .115 * stir : 0;
      const ripplePhase = phase * 1.21;
      const rippleSine = Math.sin(ripplePhase), rippleCosine = Math.cos(ripplePhase);
      const rippleHeight = .0018 + .0038 * stir;
      const filled = fraction > .001;
      surface.visible = liquid.visible = filled;
      if (straw && prepareIce) straw.visible = fraction >= .98;
      if (back) back.visible = filled;
      const fillChanged = fraction !== fill;
      if (fillChanged || motion || wasMoving) {
        fill = fraction;
        level = THREE.MathUtils.lerp(bottom, full, fill);
        radius = (radiusAt ? radiusAt(level) : THREE.MathUtils.lerp(base, rim, (level - bottom) / height)) - clearance;
        const foamRise = matcha ? matchaGlass.foamRise * THREE.MathUtils.smoothstep(fill, .02, .23) : 0;
        const wallWaveStrength = radiusAt ? THREE.MathUtils.smoothstep(fill, .02, .18) : 0;
        const waveRoom = hot ? Math.max(0, Math.min((level - bottom) * .9, bottom + height - level - .001)) : 0;
        const hotWaveScale = hot && motion ? Math.min(1, waveRoom / (radius * Math.hypot(tipX, tipZ) + rippleHeight)) : 0;
        surface.position.y = level;
        surface.scale.set(radius, 1, radius);
        for (let i = 0; filled && i < topVertices.length; i += 3) {
          const x = topVertices[i];
          const z = topVertices[i + 2];
          const wave = motion ? waveHeight(x * radius, z * radius, radius, tipX, tipZ, rippleSine, rippleCosine, rippleHeight) : 0;
          const nx = motion ? -radius * tipZ - 2 * rippleHeight * (x * rippleSine + z * rippleCosine) : 0;
          const nz = motion ? radius * tipX - 2 * rippleHeight * (x * rippleCosine - z * rippleSine) : 0;
          if (hot) {
            const y = wave * hotWaveScale;
            const stretch = y ? (radiusAt(level + y) - clearance) / radius : 1;
            surfacePositions.setXYZ(i / 3, x * stretch, y, z * stretch);
            surfaceNormals.setXYZ(i / 3, nx * hotWaveScale, 1, nz * hotWaveScale);
            continue;
          }
          const radial = Math.hypot(x, z);
          const wallCurve = Math.max(0, (radial - .87) / .13);
          const slope = radial > .87 ? 2 * rimLift * wallCurve / (.13 * radial) : 0;
          const dome = 1 - Math.min(1, radial * radial);
          // Keep the moving surface attached to the curved wall at the fill height.
          const waveScale = radiusAt ? wallWaveStrength * dome : 1;
          const foamSlope = 4 * foamRise * dome;
          const surfaceSlope = foamSlope + 2 * wallWaveStrength * wave - slope;
          surfaceNormals.setXYZ(i / 3, nx * waveScale + surfaceSlope * x, 1, nz * waveScale + surfaceSlope * z);
          surfacePositions.setY(i / 3, wave * waveScale + rimLift * wallCurve ** 2 + foamRise * dome ** 2);
        }
        surfacePositions.needsUpdate = true;
        surfaceNormals.needsUpdate = true;
        // Segmented walls follow the fill level. Their moving surface tapers
        // to a stationary edge, so waves do not change the wall's vertices.
        if (filled && (fillChanged || !wallScales)) {
          if (wallScales) {
            for (let index = 1; index < wallRings.length; index++) {
              const ring = wallRings[index];
              const y = bottom + ring.y / height * (level - bottom);
              wallScales[index] = (radiusAt(y) - clearance) / ring.x;
            }
          }
          for (let i = 0; i < freshPosition.length; i += 3) {
            const ring = i / 3 % wallRings.length;
            const upper = ring === wallRings.length - 1;
            if (hot && upper) {
              // Use the same vertices for both sides of the moving liquid seam.
              const edge = hotRimStart + Math.floor(i / 3 / wallRings.length);
              wallPosition.setXYZ(i / 3, surfacePositions.getX(edge) * radius,
                level - bottom + surfacePositions.getY(edge), surfacePositions.getZ(edge) * radius);
              continue;
            }
            const scale = wallScales ? wallScales[ring] : upper ? radius / (rim - clearance) : 1;
            const x = freshPosition[i] * scale;
            const z = freshPosition[i + 2] * scale;
            const ripple = upper && motion && !radiusAt ? waveHeight(x, z, radius, tipX, tipZ, rippleSine, rippleCosine, rippleHeight) : 0;
            const y = upper ? level - bottom + ripple + rimLift : wallRings[ring].y / height * (level - bottom);
            wallPosition.setXYZ(i / 3, x, y, z);
          }
          wallPosition.needsUpdate = true;
          if (wallScales) sides.computeVertexNormals();
        }
      }
      wasMoving = motion;
      for (const [i, { piece, turn, rise }] of ice.entries()) {
        piece.visible = i < visibleIce;
        const bob = motion ? Math.sin(phase + i * 1.6) * .0034 + Math.sin(phase * 3.7 + i * 1.6) * .009 * stir : 0;
        const lowestIce = latteGlass ? .067 + i * .008 : matcha ? .060 + i * .007 : .048 + i * .006;
        piece.position.y = Math.max(lowestIce, level + rise + bob);
        piece.rotation.y = turn + tipX * 2;
        piece.scale.setScalar(prepareIce ? .93 + .07 * fraction : .62 + .38 * fraction);
      }
      lemonadeContents?.update(level, phase, time, camera, motion, !prepareIce || fraction > .13);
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
      liquid.geometry.dispose();
      surface.geometry.dispose();
      lemonadeContents?.dispose();
      for (const plume of steam) plume.material.dispose();
    }
  };
}
