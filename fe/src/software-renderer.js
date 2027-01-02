import * as THREE from './vendor/three.module.min.js';
import { paintPixelEdges } from './pixel-style.js';
import { homeLight } from './atmosphere.js';
import { cafeContactShadowStrength, defaultCafeLampAppearance, roomExposure, withinCafeLightVolume } from './cafe-lighting.js';
import { cafeBaseAmbient, windowDaylightStrength } from './cafe-daylight.js';
import { counterReflectLevel } from './counter-lighting.js';
import { counterMirrorBounds, counterReflectionLayer } from './counter-mirror.js';
import { reflectHorizontalCamera } from './river-mirror.js';
import { glassDirectSun, glassLampProfiles, glassLightLevels, glassSunResponse, glassWindowColor, sampleGlassReflection } from './glass-lighting.js';
import { moonlightEnergy } from './window-sunlight.js';
import { avatarDisplayAmount } from './props/display-light.js';

const SHADOW_SIZE = 512;
const cafeBaseShade = Math.sqrt(cafeBaseAmbient);
const neutralTint = [1, 1, 1];
const pin = new THREE.Vector3();
const edge = (ax, ay, bx, by, x, y) => (bx - ax) * (y - ay) - (by - ay) * (x - ax);
const pixels = (r, g, b, a = 255) => (a << 24) | (b << 16) | (g << 8) | r;
const limit = (value, min, max) => Math.min(max, Math.max(min, value));

function colorOf(color) {
  const rgb = color.getHex(THREE.SRGBColorSpace);
  return [(rgb >>> 16) & 255, (rgb >>> 8) & 255, rgb & 255];
}

function paintSelectionOutline(colors, depth, mask, width, tolerance, perspective) {
  const white = pixels(255, 255, 255);
  for (let i = 0; i < mask.length; i++) {
    if (!mask[i]) continue;
    const x = i % width;
    const near = depth[i] - tolerance * (perspective ? depth[i] : 1);
    const top = i - width;
    const bottom = i + width;
    if (x > 0 && !mask[i - 1] && depth[i - 1] >= near) colors[i - 1] = white;
    if (x < width - 1 && !mask[i + 1] && depth[i + 1] >= near) colors[i + 1] = white;
    if (top >= 0 && !mask[top] && depth[top] >= near) colors[top] = white;
    if (bottom < mask.length && !mask[bottom] && depth[bottom] >= near) colors[bottom] = white;
  }
}

function getTexture(map) {
  const input = map.image;
  const width = input.width;
  const height = input.height;
  const context = input.getContext('2d');
  const image = context.getImageData(0, 0, width, height);
  return { width, height, values: new Uint32Array(image.data.buffer),
    repeatU: map.wrapS === THREE.RepeatWrapping, repeatV: map.wrapT === THREE.RepeatWrapping,
    linear: map.userData.linearPixels };
}

function sample(texture, u, v) {
  if (texture.repeatU) u -= Math.floor(u);
  if (texture.repeatV) v -= Math.floor(v);
  if (texture.linear) {
    const { width, height, values, repeatU } = texture;
    const x = repeatU ? u * width - .5 : limit(u * width - .5, 0, width - 1);
    const y = limit((1 - v) * height - .5, 0, height - 1);
    const floorX = Math.floor(x), top = Math.floor(y);
    const left = floorX < 0 ? width - 1 : floorX;
    const right = repeatU ? (left + 1) % width : Math.min(left + 1, width - 1);
    const bottom = Math.min(top + 1, height - 1);
    const upper = mixTexel(values[top * width + left], values[top * width + right], x - floorX);
    const lower = mixTexel(values[bottom * width + left], values[bottom * width + right], x - floorX);
    return mixTexel(upper, lower, y - top);
  }
  const x = limit((u * texture.width) | 0, 0, texture.width - 1);
  const y = limit(((1 - v) * texture.height) | 0, 0, texture.height - 1);
  return texture.values[y * texture.width + x];
}

function mixTexel(day, night, blend) {
  const light = 1 - blend;
  return pixels(
    Math.round((day & 255) * light + (night & 255) * blend),
    Math.round(((day >>> 8) & 255) * light + ((night >>> 8) & 255) * blend),
    Math.round(((day >>> 16) & 255) * light + ((night >>> 16) & 255) * blend),
    Math.round((day >>> 24) * light + (night >>> 24) * blend)
  );
}

const reflectionTaps = [[0, 0, .52], [-1, 0, .12], [1, 0, .12], [0, -1, .12], [0, 1, .12]];

function mixCounterReflection(mirror, x, y, target, distance, red, green, blue) {
  // Reflecting the camera across the top reverses the horizontal screen axis.
  const u = 1 - (x + .5) / target.width + target.projection[12];
  const column = Math.floor(u * mirror.width);
  const row = Math.floor((y + .5) / target.height * mirror.height);
  const incidence = target.perspective ? mirror.eyeAbove / distance : mirror.eyeDirection;
  const opacity = .28 + .18 * (1 - limit(incidence, 0, 1)) ** 2;
  let remaining = 1, reflectedRed = 0, reflectedGreen = 0, reflectedBlue = 0;
  for (const [dx, dy, weight] of reflectionTaps) {
    const atX = column + dx, atY = row + dy;
    if (atX < 0 || atX >= mirror.width || atY < 0 || atY >= mirror.height) continue;
    const sample = mirror.colors[atY * mirror.width + atX];
    const contribution = (sample >>> 24) * opacity * weight / 255;
    remaining -= contribution;
    reflectedRed += (sample & 255) * contribution;
    reflectedGreen += ((sample >>> 8) & 255) * contribution;
    reflectedBlue += ((sample >>> 16) & 255) * contribution;
  }
  return pixels((red * remaining + reflectedRed) | 0, (green * remaining + reflectedGreen * .95) | 0,
    (blue * remaining + reflectedBlue * .88) | 0);
}

function makePoint() {
  return { x: 0, y: 0, d: 0, sx: 0, sy: 0, inverse: 1, u: 0, v: 0, lx: 0, ly: 0, ld: 0, wx: 0, wy: 0, wz: 0 };
}

function describeLocalLight(light) {
  const position = new THREE.Vector3().setFromMatrixPosition(light.matrixWorld);
  const direction = light.isSpotLight
    ? new THREE.Vector3().setFromMatrixPosition(light.target.matrixWorld).sub(position).normalize()
    : null;
  const outerCos = direction ? Math.cos(light.angle) : 0;
  return {
    position, direction, outerCos,
    coneWidth: direction ? Math.cos(light.angle * (1 - light.penumbra)) - outerCos : 0,
    reachSquared: light.distance ** 2, power: light.intensity / Math.PI, color: light.color
  };
}

function sampleLocalLights(list, x, y, z, nx, ny, nz, output) {
  let red = 0, green = 0, blue = 0;
  for (const light of list) {
    const dx = light.position.x - x;
    const dy = light.position.y - y;
    const dz = light.position.z - z;
    const distanceSquared = dx * dx + dy * dy + dz * dz;
    if (distanceSquared >= light.reachSquared) continue;
    const facing = nx * dx + ny * dy + nz * dz;
    if (facing <= 0) continue;
    const inverseDistance = 1 / Math.sqrt(distanceSquared);
    let beam = 1;
    if (light.direction) {
      const direction = light.direction;
      const cos = -(dx * direction.x + dy * direction.y + dz * direction.z) * inverseDistance;
      if (cos <= light.outerCos) continue;
      const blend = light.coneWidth > 0 ? Math.min(1, (cos - light.outerCos) / light.coneWidth) : 1;
      beam = blend * blend * (3 - 2 * blend);
    }
    const range = distanceSquared / light.reachSquared;
    const falloff = (1 - range * range) ** 2 / Math.max(.015, distanceSquared);
    const energy = light.power * falloff * beam * facing * inverseDistance;
    red += light.color.r * energy;
    green += light.color.g * energy;
    blue += light.color.b * energy;
  }
  output[0] = red;
  output[1] = green;
  output[2] = blue;
}

function project(point, target) {
  const projection = target.projection;
  point.inverse = target.perspective ? 1 / point.d : 1;
  point.sx = (point.x * projection[0] * point.inverse + projection[12] + 1) * target.width / 2;
  point.sy = (1 - point.y * projection[5] * point.inverse - projection[13]) * target.height / 2;
}

function prepareTarget(camera, width, height, depth, colors = null) {
  camera.updateMatrixWorld();
  return {
    width, height, depth, colors,
    perspective: camera.isPerspectiveCamera,
    projection: camera.projectionMatrix.elements,
    view: camera.matrixWorldInverse.elements,
    cameraWorld: camera.matrixWorld.elements,
    near: camera.near,
    far: camera.far
  };
}

function clipPoint(a, b, result, target, smooth) {
  const s = (target.near - a.d) / (b.d - a.d);
  result.x = a.x + s * (b.x - a.x);
  result.y = a.y + s * (b.y - a.y);
  result.d = target.near;
  result.u = a.u + s * (b.u - a.u);
  result.v = a.v + s * (b.v - a.v);
  result.ceramicShadow = a.ceramicShadow + s * (b.ceramicShadow - a.ceramicShadow);
  result.lx = a.lx + s * (b.lx - a.lx);
  result.ly = a.ly + s * (b.ly - a.ly);
  result.ld = a.ld + s * (b.ld - a.ld);
  result.wx = a.wx + s * (b.wx - a.wx);
  result.wy = a.wy + s * (b.wy - a.wy);
  result.wz = a.wz + s * (b.wz - a.wz);
  if (smooth) {
    result.nx = a.nx + s * (b.nx - a.nx);
    result.ny = a.ny + s * (b.ny - a.ny);
    result.nz = a.nz + s * (b.nz - a.nz);
  }
  project(result, target);
  return result;
}

// CPU renderer for clients where a WebGL context cannot be created. It uses
// the same Three.js meshes, cameras, textures and shadow-casting objects.
export class SoftwareRenderer {
  constructor(canvas) {
    this.canvas = canvas;
    this.context = canvas.getContext('2d', { alpha: true });
    if (!this.context) throw new Error('Could not create a canvas context.');
    this.entries = new WeakMap();
    this.textures = new WeakMap();
    this.cutPoints = [makePoint(), makePoint()];
    this.clipped = new Array(4);
    this.viewFrustum = new THREE.Frustum();
    this.viewProjection = new THREE.Matrix4();
    this.normalMatrix = new THREE.Matrix3();
    this.normal = new THREE.Vector3();
    this.localColor = [0, 0, 0];
    this.glassLight = [0, 0];
    this.glassProfiles = glassLampProfiles(defaultCafeLampAppearance);
    this.glassSample = [0, 0, 0, 0, 0];
    this.glassSunSample = { light: 0, shade: 0 };
    this.shadowMap = { enabled: true, needsUpdate: true };
    this.shadowCamera = new THREE.OrthographicCamera(-9.7, 9.7, 9.7, -9.7, 1, 30);
    this.shadowDepth = new Float32Array(SHADOW_SIZE ** 2);
    this.sunDirection = new THREE.Vector3();
    this.lightVersion = 0;
    this.flash = 0;
    this.lampAppearance = defaultCafeLampAppearance;
    this.pixelLamps = defaultCafeLampAppearance;
    this.contactLampLevel = 0;
    this.setLight(homeLight);
  }

  setSize(width, height) {
    this.cancelPendingFrame();
    if (this.canvas.width === width && this.canvas.height === height && this.image) return;
    this.canvas.width = width;
    this.canvas.height = height;
    this.image = this.context.createImageData(width, height);
    this.depth = new Float32Array(width * height);
    this.surfaceNormals = null;
    this.ceramicShadowPixels = null;
    this.surfaceStylePixels = null;
    this.independentExposurePixels = null;
    this.avatarDisplayPixels = null;
    this.streetSurfaceTags = null;
    this.cloudPixels = null;
    this.selectionPixels = null;
    this.colors = new Uint32Array(this.image.data.buffer);
    this.counterMirror = null;
  }

  setLight(look, sunlight = null, sunShadow = null) {
    this.cancelPendingFrame();
    if (sunShadow) {
      const { left, right, top, bottom, near, far } = sunShadow.camera;
      Object.assign(this.shadowCamera, { left, right, top, bottom, near, far });
      this.shadowCamera.updateProjectionMatrix();
    }
    this.shadowCamera.position.set(...look.sun);
    this.shadowCamera.lookAt(0, 0, 0);
    this.sunDirection.copy(this.shadowCamera.position).normalize();
    this.shadow = prepareTarget(this.shadowCamera, SHADOW_SIZE, SHADOW_SIZE, this.shadowDepth);
    this.lightStrength = look.strength;
    this.roomDaylight = look.interiorDaylight;
    this.contactDaylight = look.contactDaylight ?? look.interiorDaylight;
    this.cafeWindowOnly = Boolean(look.cafeWindowOnly);
    this.direct = look.direct;
    this.ambient = Math.sqrt(look.ambient);
    this.surfaceTint = look.surfaceTint ?? neutralTint;
    this.directShadow = .30 * look.shadow * look.direct;
    this.grade = look.grade;
    this.uncloudedLift = look.exteriorLift;
    this.windowAmount = sunlight?.amount ?? 0;
    this.sunlight = sunlight ? { ...sunlight } : null;
    this.setSunTransmission(1);
    this.lightVersion++;
  }

  setSunTransmission(value, moonTransmission = 1) {
    this.cancelPendingFrame();
    this.sunTransmission = value;
    this.exteriorLift = this.uncloudedLift * (.60 + .40 * value);
    this.shadowContrast = this.directShadow * value;
    if (this.sunlight) this.sunlight.amount = this.windowAmount * (this.sunlight.moonlit ? moonTransmission : value);
  }

  setLampAppearance(appearance, cafeLampField, contactLevel) {
    this.cancelPendingFrame();
    this.contactLampLevel = contactLevel;
    this.pixelLamps = cafeLampField ? appearance : { ...appearance, peak: 0 };
    if (this.lampAppearance === appearance) return;
    this.lampAppearance = appearance;
    this.glassProfiles = glassLampProfiles(appearance);
  }

  setFlash(strength) {
    this.cancelPendingFrame();
    this.flash = strength;
  }

  cachedTexture(map) {
    if (!map) return null;
    if (!this.textures.has(map)) this.textures.set(map, getTexture(map));
    return this.textures.get(map);
  }

  setMaterial(material, settings) {
    if (settings.material !== material) {
      settings.side = material.side;
      settings.colorWrite = material.colorWrite;
      settings.depthOffset = material.polygonOffset ? material.polygonOffsetUnits : 0;
      settings.alphaTest = material.alphaTest * 255;
      settings.sourceAtop = material.userData.sourceAtop;
      settings.lit = !material.isMeshBasicMaterial;
      settings.cloudOutline = material.cloudOutline;
      settings.streetLeaves = material.userData.streetLeaves;
      settings.streetSurface = material.userData.streetSurface;
      settings.counterFinish = material.userData.counterFinish;
      settings.counterWood = material.userData.counterWood;
      settings.rearOpeningWall = material.userData.rearOpeningWall;
      settings.cafeContactShadow = material.userData.cafeContactShadow;
      settings.smoothLighting = material.userData.smoothLighting;
      settings.suppressInk = material.userData.suppressInk;
      settings.propContour = material.userData.propContour;
      settings.tabletopPaper = material.userData.tabletopPaper;
      const exposure = material.userData.independentExposure;
      settings.independentExposure = exposure === 'outlined' ? 2 : Number(Boolean(exposure));
      settings.displaySpill = material.userData.displaySpill;
      settings.glassFresnel = material.userData.glassFresnel;
      settings.glassReflection = material.userData.glassReflection;
      settings.cupRefraction = material.userData.cupRefraction;
      settings.glassFoot = material.userData.glassFoot;
      settings.ceramicShadow = material.userData.ceramicShadow;
      const metal = material.isMeshStandardMaterial && material.metalness > 0;
      settings.environment = material.envMap?.mapping === THREE.EquirectangularReflectionMapping
        && (metal || material.combine === THREE.MixOperation) ? this.cachedTexture(material.envMap) : null;
      settings.environmentMix = metal ? material.metalness : material.reflectivity;
      // Approximate the PBR reflection tint when rendering on the CPU.
      settings.environmentTint = metal && settings.environment
        ? colorOf(material.color).map(channel => channel / 255) : neutralTint;
      const emission = material.emissive;
      settings.emissive = emission && (emission.r || emission.g || emission.b)
        ? colorOf(emission.clone().multiplyScalar(material.emissiveIntensity)) : null;
      settings.material = material;
    }
    settings.color = colorOf(material.color);
    const blend = material.dayNight?.blend.value ?? 0;
    const map = blend >= 1 ? material.dayNight.map.value : material.map;
    const nightMap = blend > 0 && blend < 1 ? material.dayNight.map.value : null;
    if (settings.map !== map) {
      settings.map = map;
      settings.texture = this.cachedTexture(map);
    }
    if (settings.nightMap !== nightMap) {
      settings.nightMap = nightMap;
      settings.nightTexture = this.cachedTexture(nightMap);
    }
    settings.nightMix = blend;
    const opacity = Math.round(material.opacity * 255);
    settings.opacity = material.transparent ? opacity : 255;
    settings.transparent = material.transparent;
    settings.depthWrite = material.depthWrite;
    settings.riverShadows = material.riverShadows;
    settings.displayLight = material.userData.displayLight?.value;
    return settings;
  }

  entryFor(mesh) {
    let entry = this.entries.get(mesh);
    if (!entry) {
      const positions = mesh.geometry.attributes.position;
      const uv = mesh.geometry.attributes.uv;
      const ceramic = mesh.geometry.attributes.ceramicShadow;
      const indices = mesh.geometry.index?.array;
      const triangleCount = (indices?.length ?? positions.count) / 3;
      entry = {
        positions, positionVersion: -1, normals: mesh.geometry.attributes.normal, uv, uvVersion: uv?.version,
        indices, triangleCount, mesh, points: Array.from({ length: positions.count }, (_, i) => {
          const point = makePoint();
          point.u = uv ? uv.getX(i) : 0;
          point.v = uv ? uv.getY(i) : 0;
          point.ceramicShadow = ceramic ? ceramic.getX(i) : 0;
          return point;
        }),
        shades: new Float32Array(triangleCount * 3),
        world: new Float32Array(positions.count * 3),
        worldMatrix: [],
        style: {}
      };
      this.entries.set(mesh, entry);
    }
    if (entry.uv && entry.uvVersion !== entry.uv.version) {
      entry.uvVersion = entry.uv.version;
      for (const [i, point] of entry.points.entries()) {
        point.u = entry.uv.getX(i);
        point.v = entry.uv.getY(i);
      }
    }
    const matrix = mesh.matrixWorld.elements;
    const same = entry.worldMatrix.length && matrix.every((value, i) => value === entry.worldMatrix[i]);
    const litSurface = mesh.material.isMeshLambertMaterial || mesh.material.isMeshStandardMaterial;
    const smooth = Boolean(entry.normals && litSurface && !mesh.material.flatShading);
    if (!same || entry.lightVersion !== this.lightVersion || entry.positionVersion !== entry.positions.version
      || entry.smooth !== smooth || (smooth && entry.normalVersion !== entry.normals.version)) {
      entry.smooth = smooth;
      this.prepareMesh(entry, matrix);
    }
    return entry;
  }

  prepareMesh(entry, matrix) {
    entry.worldMatrix = matrix.slice();
    entry.lightVersion = this.lightVersion;
    entry.positionVersion = entry.positions.version;
    const { world, points, indices, triangleCount, shades } = entry;
    const positions = entry.positions.array;
    const shadowView = this.shadow.view;
    const shadowProjection = this.shadow.projection;
    const sunDirection = this.sunDirection;
    const directStrength = .135 * this.direct;
    for (let j = 0, i = 0; j < points.length; j++, i += 3) {
      const x = positions[i];
      const y = positions[i + 1];
      const z = positions[i + 2];
      const point = points[j];
      const wx = point.wx = world[i] = matrix[0] * x + matrix[4] * y + matrix[8] * z + matrix[12];
      const wy = point.wy = world[i + 1] = matrix[1] * x + matrix[5] * y + matrix[9] * z + matrix[13];
      const wz = point.wz = world[i + 2] = matrix[2] * x + matrix[6] * y + matrix[10] * z + matrix[14];
      const lightX = shadowView[0] * wx + shadowView[4] * wy + shadowView[8] * wz + shadowView[12];
      const lightY = shadowView[1] * wx + shadowView[5] * wy + shadowView[9] * wz + shadowView[13];
      point.lx = (1 + lightX * shadowProjection[0] + shadowProjection[12]) * SHADOW_SIZE / 2;
      point.ly = (1 - lightY * shadowProjection[5] - shadowProjection[13]) * SHADOW_SIZE / 2;
      point.ld = -(shadowView[2] * wx + shadowView[6] * wy + shadowView[10] * wz + shadowView[14]);
    }
    if (entry.mesh.material.isMeshBasicMaterial) return;
    if (entry.smooth) {
      entry.normalVersion = entry.normals.version;
      const normalMatrix = this.normalMatrix.getNormalMatrix(entry.mesh.matrixWorld);
      for (const [index, point] of points.entries()) {
        const normal = this.normal.fromBufferAttribute(entry.normals, index).applyNormalMatrix(normalMatrix);
        point.nx = normal.x;
        point.ny = normal.y;
        point.nz = normal.z;
      }
      return;
    }
    for (let i = 0, j = 0; j < triangleCount; i += 3, j++) {
      const v0 = (indices ? indices[i] : i) * 3;
      const v1 = (indices ? indices[i + 1] : i + 1) * 3;
      const v2 = (indices ? indices[i + 2] : i + 2) * 3;
      const ax = world[v1] - world[v0];
      const ay = world[v1 + 1] - world[v0 + 1];
      const az = world[v1 + 2] - world[v0 + 2];
      const bx = world[v2] - world[v0];
      const by = world[v2 + 1] - world[v0 + 1];
      const bz = world[v2 + 2] - world[v0 + 2];
      const nx = ay * bz - az * by;
      const ny = az * bx - ax * bz;
      const nz = ax * by - ay * bx;
      const normalization = 1 / (Math.hypot(nx, ny, nz) || 1);
      const direct = (nx * sunDirection.x + ny * sunDirection.y + nz * sunDirection.z) * normalization;
      const upward = ny * normalization;
      shades[j * 3] = .904 + upward * .08;
      shades[j * 3 + 1] = .904 - upward * .08;
      shades[j * 3 + 2] = direct * directStrength;
    }
  }

  drawMesh(mesh, target) {
    const entry = this.entryFor(mesh);
    const style = this.setMaterial(mesh.material, entry.style);
    if (!style.opacity) return;
    const shadowOnly = !target.colors;
    style.smooth = entry.smooth && !shadowOnly;
    style.selected = mesh === target.outlined;
    const outlineSlots = target.outlinedSlot ? mesh.geometry.getAttribute('outlineSlot') : null;
    const { world, points, triangleCount, indices, shades } = entry;
    const view = target.view;
    for (let j = 0, i = 0; j < points.length; j++, i += 3) {
      const point = points[j];
      if (shadowOnly) {
        point.sx = point.lx;
        point.sy = point.ly;
        point.d = point.ld;
        point.inverse = 1;
      } else {
        const x = world[i];
        const y = world[i + 1];
        const z = world[i + 2];
        point.x = view[0] * x + view[4] * y + view[8] * z + view[12];
        point.y = view[1] * x + view[5] * y + view[9] * z + view[13];
        point.d = -(view[2] * x + view[6] * y + view[10] * z + view[14]);
        if (point.d >= target.near) project(point, target);
      }
    }
    const receivesShadow = !shadowOnly && this.shadowMap.enabled && mesh.receiveShadow && style.lit;
    for (let i = 0, j = 0; j < triangleCount; i += 3, j++) {
      const first = indices ? indices[i] : i;
      const a = points[first];
      const b = points[indices ? indices[i + 1] : i + 1];
      const c = points[indices ? indices[i + 2] : i + 2];
      if (a.d > target.far && b.d > target.far && c.d > target.far) continue;
      if (outlineSlots) style.selected = outlineSlots.getX(first) === target.outlinedSlot;
      const near = target.near;
      if (a.d >= near && b.d >= near && c.d >= near) {
        this.triangle(a, b, c, target, style, shades, j, receivesShadow);
      } else if (a.d >= near || b.d >= near || c.d >= near) {
        this.drawClipped(a, b, c, target, style, shades, j, receivesShadow);
      }
    }
  }

  drawClipped(a, b, c, target, style, shades, face, receivesShadow) {
    const path = [a, b, c];
    let old = c;
    let cuts = 0;
    let count = 0;
    for (const vertex of path) {
      if ((vertex.d < target.near) !== (old.d < target.near)) {
        this.clipped[count++] = clipPoint(old, vertex, this.cutPoints[cuts++], target, style.smooth);
      }
      if (vertex.d >= target.near) this.clipped[count++] = vertex;
      old = vertex;
    }
    for (let i = 1; i < count - 1; i++) {
      this.triangle(this.clipped[0], this.clipped[i], this.clipped[i + 1], target, style, shades, face, receivesShadow);
    }
  }

  triangle(a, b, c, target, style, shades, face, receivesShadow) {
    const { width, height, depth, colors, perspective } = target;
    const area = edge(a.sx, a.sy, b.sx, b.sy, c.sx, c.sy);
    if (Math.abs(area) < .015) return;
    const back = area > 0;
    if (colors && ((back && style.side === THREE.FrontSide) || (!back && style.side === THREE.BackSide))) return;
    const left = Math.max(0, Math.ceil(Math.min(a.sx, b.sx, c.sx) - .5));
    const top = Math.max(0, Math.ceil(Math.min(a.sy, b.sy, c.sy) - .5));
    const right = Math.min(width - 1, Math.floor(Math.max(a.sx, b.sx, c.sx) - .5));
    const bottom = Math.min(height - 1, Math.floor(Math.max(a.sy, b.sy, c.sy) - .5));
    if (top > bottom || left > right) return;
    const startA = edge(b.sx, b.sy, c.sx, c.sy, left + .5, top + .5) / area;
    const startB = edge(c.sx, c.sy, a.sx, a.sy, left + .5, top + .5) / area;
    const daX = (b.sy - c.sy) / area;
    const dbX = (c.sy - a.sy) / area;
    const daY = (c.sx - b.sx) / area;
    const dbY = (a.sx - c.sx) / area;
    const texture = style.texture;
    const contactStrength = style.cafeContactShadow ? this.cafeContactStrength : 1;
    const fill = 255 * (1 - contactStrength);
    const windowLightOnly = colors && style.lit && this.cafeWindowOnly
      && withinCafeLightVolume((a.wx + b.wx + c.wx) / 3, (a.wy + b.wy + c.wy) / 3, (a.wz + b.wz + c.wz) / 3);
    const directTransmission = windowLightOnly ? 0 : this.sunTransmission;
    const shadedBySun = receivesShadow && !windowLightOnly;
    const { nightTexture, nightMix } = style;
    const tint = style.lit ? this.surfaceTint : neutralTint;
    const r = style.color[0] * tint[0];
    const g = style.color[1] * tint[1];
    const blue = style.color[2] * tint[2];
    const ambient = windowLightOnly ? cafeBaseShade : this.ambient;
    const lighting = style.lit ? shades[face * 3 + Number(back)] * ambient
      + Math.max(0, (back ? -1 : 1) * shades[face * 3 + 2]) * directTransmission + .21 * this.flash : 1;
    const base = pixels(Math.min(255, r * lighting) | 0, Math.min(255, g * lighting) | 0, Math.min(255, blue * lighting) | 0);
    const alphaTest = style.alphaTest;
    const shadowDepth = this.shadow.depth;
    const smooth = style.smooth;
    const glassFresnel = style.glassFresnel;
    const glassReflection = this.cafeWindowOnly && style.glassReflection;
    const liquidReflection = glassReflection === 'liquid';
    const cupRefraction = colors && target.cupRefractionSource && style.cupRefraction;
    const { environment, environmentMix, environmentTint, emissive } = style;
    const glassSun = glassReflection && this.sunlight?.amount > .004 ? this.sunlight : null;
    const normalSign = back ? -1 : 1;
    // Convert the depth-buffer offset to the camera-space depth used by this rasterizer.
    const depthOffset = colors ? style.depthOffset * (target.far - target.near) / 2 ** 23 : 0;
    const perspectiveDepthScale = 1 / (target.near * target.far);
    const localLights = colors && style.lit && target.localLights.length ? target.localLights : null;
    const surfaceNormals = target.surfaceNormals;
    const ceramicShadowPixels = target.ceramicShadowPixels;
    const surfaceStylePixels = target.surfaceStylePixels;
    const surfaceStyle = (style.smoothLighting ? 1 : 0) | (style.propContour ? 2 : 0)
      | (style.counterWood ? 4 : 0) | (style.rearOpeningWall ? 8 : 0) | (style.tabletopPaper ? 16 : 0)
      | (style.suppressInk ? 32 : 0);
    const independentExposurePixels = target.independentExposurePixels;
    const avatarDisplayPixels = target.avatarDisplayPixels;
    const selectionPixels = target.selectionPixels;
    const cloudPixels = style.cloudOutline ? target.cloudPixels : null;
    const streetSurfaceTags = target.streetSurfaceTags;
    const streetSurfaceTag = streetSurfaceTags && style.streetSurface ? 255 : 0;
    const riverShadows = colors && style.riverShadows?.uniforms.riverShadowStrength.value > 0 ? style.riverShadows : null;
    const mirror = style.counterFinish ? target.counterMirror : null;
    const clipBelow = target.clipBelow;
    const displayLight = style.displayLight;
    const litAvatar = displayLight && displayLight.x + displayLight.y + displayLight.z + displayLight.w > 0;
    let nx = 0, ny = 0, nz = 0;
    if (riverShadows || (!smooth && (localLights || cupRefraction || (surfaceNormals && style.lit && style.depthWrite)))) {
      const ux = b.wx - a.wx, uy = b.wy - a.wy, uz = b.wz - a.wz;
      const vx = c.wx - a.wx, vy = c.wy - a.wy, vz = c.wz - a.wz;
      nx = uy * vz - uz * vy;
      ny = uz * vx - ux * vz;
      nz = ux * vy - uy * vx;
      const sign = normalSign / (Math.hypot(nx, ny, nz) || 1);
      nx *= sign;
      ny *= sign;
      nz *= sign;
    }
    const riverIncidence = riverShadows?.uniforms.riverShadowDirection.value.dot({ x: nx, y: ny, z: nz }) ?? 0;
    for (let y = top; y <= bottom; y++) {
      let u = startA + (y - top) * daY;
      let v = startB + (y - top) * dbY;
      let pixel = y * width + left;
      for (let x = left; x <= right; x++, pixel++, u += daX, v += dbX) {
        const w = 1 - u - v;
        if (u < -1e-5 || v < -1e-5 || w < -1e-5) continue;
        let f = u;
        let s = v;
        let t = w;
        let d;
        if (perspective) {
          f *= a.inverse;
          s *= b.inverse;
          t *= c.inverse;
          d = 1 / (f + s + t);
        } else {
          d = f * a.d + s * b.d + t * c.d;
        }
        const biasedDepth = depthOffset ? d + depthOffset * (perspective ? d * d * perspectiveDepthScale : 1) : d;
        if (biasedDepth >= depth[pixel] || d > target.far) continue;
        if (perspective && (texture || shadedBySun || localLights || riverShadows || smooth || environment || cupRefraction || clipBelow !== undefined)) {
          f *= d;
          s *= d;
          t *= d;
        }
        if (clipBelow !== undefined && f * a.wy + s * b.wy + t * c.wy < clipBelow) continue;
        let texel = -1;
        let opacity = style.opacity;
        let streetTag = streetSurfaceTag;
        let uvX = 0, uvY = 0;
        if (texture) {
          uvX = f * a.u + s * b.u + t * c.u;
          uvY = f * a.v + s * b.v + t * c.v;
          texel = sample(texture, uvX, uvY);
          if (nightTexture) texel = mixTexel(texel, sample(nightTexture, uvX, uvY), nightMix);
          if ((texel >>> 24) < alphaTest) continue;
          if (streetSurfaceTags && style.streetLeaves) streetTag = 1 + Math.round(limit(uvY, 0, 1) * 253);
          if (style.transparent) {
            opacity *= (texel >>> 24) / 255;
            if (opacity < 1) continue;
          }
        }
        if (!colors || style.depthWrite) {
          depth[pixel] = biasedDepth;
          if (selectionPixels) selectionPixels[pixel] = style.selected;
        }
        if (!colors || !style.colorWrite) continue;
        if (surfaceStylePixels && style.depthWrite) surfaceStylePixels[pixel] = surfaceStyle;
        if (independentExposurePixels && style.depthWrite) independentExposurePixels[pixel] = style.independentExposure;
        if (avatarDisplayPixels && style.depthWrite) {
          const albedo = Math.max(texel & 255, (texel >>> 8) & 255, (texel >>> 16) & 255) / 255;
          avatarDisplayPixels[pixel] = litAvatar ? Math.round(255 * avatarDisplayAmount(uvX, uvY, displayLight, albedo)) : 0;
        }
        if (ceramicShadowPixels && style.depthWrite) {
          ceramicShadowPixels[pixel] = style.ceramicShadow
            ? Math.round(255 * (f * a.ceramicShadow + s * b.ceramicShadow + t * c.ceramicShadow)) : 0;
        }
        if (cloudPixels) cloudPixels[pixel] = opacity;
        let shade = lighting;
        if (smooth) {
          nx = f * a.nx + s * b.nx + t * c.nx;
          ny = f * a.ny + s * b.ny + t * c.ny;
          nz = f * a.nz + s * b.nz + t * c.nz;
          const sign = normalSign / (Math.hypot(nx, ny, nz) || 1);
          nx *= sign;
          ny *= sign;
          nz *= sign;
          const sun = this.sunDirection;
          const direct = Math.max(0, nx * sun.x + ny * sun.y + nz * sun.z);
          shade = (.904 + ny * .08) * ambient + direct * .135 * this.direct * directTransmission + .21 * this.flash;
        }
        let windowReflection = 0, lampReflection = 0, glassShadow = 0, glassScatter = 0;
        let reflectedColor = 0;
        let opticalSample, opticalChord;
        if (glassFresnel || glassReflection || environment || cupRefraction) {
          const view = target.view;
          const wx = f * a.wx + s * b.wx + t * c.wx;
          const wy = f * a.wy + s * b.wy + t * c.wy;
          const wz = f * a.wz + s * b.wz + t * c.wz;
          let ex = view[2], ey = view[6], ez = view[10];
          if (perspective) {
            const camera = target.cameraWorld;
            const dx = camera[12] - wx, dy = camera[13] - wy, dz = camera[14] - wz;
            const distance = Math.hypot(dx, dy, dz);
            ex = dx / distance;
            ey = dy / distance;
            ez = dz / distance;
          }
          const incidence = nx * ex + ny * ey + nz * ez;
          if (cupRefraction) {
            const eta = 1 / cupRefraction.ior;
            const face = limit(incidence, 0, 1);
            const factor = eta * face - Math.sqrt(1 - eta * eta * (1 - face * face));
            const tx = (1 - eta) * ex + factor * nx;
            const ty = (1 - eta) * ey + factor * ny;
            const tz = (1 - eta) * ez + factor * nz;
            const scale = cupRefraction.distance * .5 / (perspective ? Math.max(.16, d) : 1);
            const shiftX = (view[0] * tx + view[4] * ty + view[8] * tz) * scale * width * target.projection[0];
            const shiftY = (view[1] * tx + view[5] * ty + view[9] * tz) * scale * target.height * target.projection[5];
            const sx = limit(x + Math.round(limit(shiftX, -13, 13)), 0, width - 1);
            const sy = limit(y - Math.round(limit(shiftY, -13, 13)), 0, target.height - 1);
            opticalSample = target.cupRefractionSource[sy * width + sx];
            opticalChord = (.27 + .73 * face) / 2.2;
          }
          if (environment) {
            const rx = 2 * incidence * nx - ex, ry = 2 * incidence * ny - ey, rz = 2 * incidence * nz - ez;
            reflectedColor = sample(environment, .5 + Math.atan2(rz, rx) / (2 * Math.PI),
              .5 + Math.asin(limit(ry, -1, 1)) / Math.PI);
          }
          if (glassFresnel) {
            const grazing = 1 - limit(incidence, 0, 1);
            opacity *= glassFresnel.base + (glassFresnel.edge - glassFresnel.base) * grazing ** (glassFresnel.power ?? 5);
          }
          if (glassReflection) {
            sampleGlassReflection(this.glassSample, this.glassLight, this.glassProfiles, wx, wy, wz,
              2 * incidence * nx - ex, 2 * incidence * ny - ey, 2 * incidence * nz - ez,
              nx, ny, nz, incidence, liquidReflection, target.cafeLampOcclusion);
            windowReflection = this.glassSample[0];
            lampReflection = this.glassSample[1];
            if (glassSun) {
              const direct = glassDirectSun(glassSun, receivesShadow ? this.shadow : null,
                this.glassSunSample, wx, wy, wz, nx, ny, nz);
              glassShadow = glassSun.moonlit ? 0 : Math.max(0, glassSun.amount - direct);
              glassScatter = direct * glassSunResponse.scatter;
              windowReflection *= 1 - glassShadow * glassSunResponse.reflection;
            }
          }
        }
        if (surfaceNormals && style.depthWrite) {
          const offset = pixel * 3;
          surfaceNormals[offset] = style.lit ? nx : 0;
          surfaceNormals[offset + 1] = style.glassFoot ? 2 : style.lit ? ny : 0;
          surfaceNormals[offset + 2] = style.lit ? nz : 0;
        }
        if (streetSurfaceTags && style.depthWrite) streetSurfaceTags[pixel] = streetTag;
        if (!smooth && !shadedBySun && !texture && opacity === 255 && !style.sourceAtop
          && !localLights && !riverShadows && !mirror && !environment && !emissive && !cupRefraction) {
          colors[pixel] = base;
          continue;
        }
        if (shadedBySun) {
          const lx = (f * a.lx + s * b.lx + t * c.lx) | 0;
          const ly = (f * a.ly + s * b.ly + t * c.ly) | 0;
          const ld = f * a.ld + s * b.ld + t * c.ld;
          if (lx >= 0 && ly >= 0 && lx < SHADOW_SIZE && ly < SHADOW_SIZE && ld - .096 > shadowDepth[ly * SHADOW_SIZE + lx]) {
            shade *= 1 - this.shadowContrast;
          }
        }
        let redShade = r * shade, greenShade = g * shade, blueShade = blue * shade;
        if (localLights || riverShadows) {
          const x = f * a.wx + s * b.wx + t * c.wx;
          const y = f * a.wy + s * b.wy + t * c.wy;
          const z = f * a.wz + s * b.wz + t * c.wz;
          if (localLights) {
            const local = this.localColor;
            sampleLocalLights(localLights, x, y, z, nx, ny, nz, local);
            redShade = style.color[0] * Math.sqrt((tint[0] * shade) ** 2 + local[0]);
            greenShade = style.color[1] * Math.sqrt((tint[1] * shade) ** 2 + local[1]);
            blueShade = style.color[2] * Math.sqrt((tint[2] * shade) ** 2 + local[2]);
          }
          if (riverShadows) {
            const shadow = Math.sqrt(riverShadows.sample(x, y, z, riverIncidence));
            redShade *= shadow;
            greenShade *= shadow;
            blueShade *= shadow;
          }
        }
        let red = Math.min(255, (fill + (texel & 255) * contactStrength) * redShade / 255);
        let green = Math.min(255, (fill + ((texel >>> 8) & 255) * contactStrength) * greenShade / 255);
        let blueOut = Math.min(255, (fill + ((texel >>> 16) & 255) * contactStrength) * blueShade / 255);
        if (emissive) {
          red = Math.min(255, Math.hypot(red, emissive[0]));
          green = Math.min(255, Math.hypot(green, emissive[1]));
          blueOut = Math.min(255, Math.hypot(blueOut, emissive[2]));
        }
        if (environment) {
          red = Math.min(255, red + ((reflectedColor & 255) * environmentTint[0] - red) * environmentMix);
          green = Math.min(255, green + (((reflectedColor >>> 8) & 255) * environmentTint[1] - green) * environmentMix);
          blueOut = Math.min(255, blueOut + (((reflectedColor >>> 16) & 255) * environmentTint[2] - blueOut) * environmentMix);
        }
        if (glassShadow > 0 || glassScatter > 0) {
          const tint = glassSun.color;
          if (glassSun.moonlit) {
            const energy = moonlightEnergy(glassScatter, (.2126 * red + .7152 * green + .0722 * blueOut) / 255) * 255 ** 2;
            red = Math.sqrt(red * red + energy * tint[0] ** 2);
            green = Math.sqrt(green * green + energy * tint[1] ** 2);
            blueOut = Math.sqrt(blueOut * blueOut + energy * tint[2] ** 2);
          } else {
            const brightness = (1 - glassSunResponse.shade * glassShadow) * (1 - glassScatter);
            red = red * brightness + tint[0] * glassScatter * 255;
            green = green * brightness + tint[1] * glassScatter * 255;
            blueOut = blueOut * brightness + tint[2] * glassScatter * 255;
          }
        }
        const reflection = windowReflection + lampReflection;
        if (reflection > 0) {
          const baseWeight = opacity * (1 - reflection);
          opacity = baseWeight + 255 * reflection;
          const windowWeight = 255 * windowReflection;
          const lamp = this.glassSample;
          const scale = lampReflection > 0 ? 255 * 255 : 0;
          red = (red * baseWeight + glassWindowColor[0] * windowWeight * 255 + lamp[2] * scale) / opacity;
          green = (green * baseWeight + glassWindowColor[1] * windowWeight * 255 + lamp[3] * scale) / opacity;
          blueOut = (blueOut * baseWeight + glassWindowColor[2] * windowWeight * 255 + lamp[4] * scale) / opacity;
        }
        if (opacity === 255 && !style.sourceAtop) {
          colors[pixel] = mirror ? mixCounterReflection(mirror, x, y, target, d, red, green, blueOut)
            : pixels(red | 0, green | 0, blueOut | 0);
          continue;
        }
        const under = opticalSample ?? colors[pixel];
        const underAlpha = under >>> 24;
        if (style.displaySpill) {
          const strength = opacity / 255;
          colors[pixel] = pixels(
            Math.min(255, (under & 255) + red * strength) | 0,
            Math.min(255, ((under >>> 8) & 255) + green * strength) | 0,
            Math.min(255, ((under >>> 16) & 255) + blueOut * strength) | 0,
            Math.min(255, underAlpha + opacity) | 0
          );
          continue;
        }
        const remaining = underAlpha * (1 - opacity / 255);
        const sourceOpacity = style.sourceAtop ? opacity * underAlpha / 255 : opacity;
        const alpha = style.sourceAtop ? underAlpha : remaining + sourceOpacity;
        if (!alpha) continue;
        const absorption = cupRefraction?.absorption;
        const redThrough = absorption ? Math.exp(-absorption[0] * opticalChord) : 1;
        const greenThrough = absorption ? Math.exp(-absorption[1] * opticalChord) : 1;
        const blueThrough = absorption ? Math.exp(-absorption[2] * opticalChord) : 1;
        colors[pixel] = pixels(
          ((red * sourceOpacity + (under & 255) * remaining * redThrough) / alpha) | 0,
          ((green * sourceOpacity + ((under >>> 8) & 255) * remaining * greenThrough) / alpha) | 0,
          ((blueOut * sourceOpacity + ((under >>> 16) & 255) * remaining * blueThrough) / alpha) | 0,
          alpha | 0
        );
      }
    }
  }

  drawCounterMirror(meshes, camera, frame) {
    if (!this.counterMirror) {
      const width = Math.max(1, Math.ceil(frame.width * .55));
      const height = Math.max(1, Math.ceil(frame.height * .55));
      this.counterMirror = {
        width, height, colors: new Uint32Array(width * height), depth: new Float32Array(width * height),
        viewMatrix: new THREE.Matrix4(), projection: new THREE.Matrix4(),
        perspective: new THREE.PerspectiveCamera(), ortho: new THREE.OrthographicCamera()
      };
    }
    const mirror = this.counterMirror;
    if (mirror.lightVersion === this.lightVersion && mirror.flash === this.flash
      && Math.abs(mirror.sunTransmission - this.sunTransmission) < .025
      && mirror.viewMatrix.equals(camera.matrixWorld) && mirror.projection.equals(camera.projectionMatrix)) return mirror;
    const reflected = frame.perspective ? mirror.perspective : mirror.ortho;
    reflectHorizontalCamera(camera, reflected, counterReflectLevel);
    const target = prepareTarget(reflected, mirror.width, mirror.height, mirror.depth, mirror.colors);
    target.clipBelow = counterReflectLevel;
    target.localLights = frame.localLights;
    target.cafeLampOcclusion = frame.cafeLampOcclusion;
    mirror.colors.fill(0);
    mirror.depth.fill(Infinity);
    for (const mesh of meshes) this.drawMesh(mesh, target);
    mirror.eyeAbove = camera.matrixWorld.elements[13] - counterReflectLevel;
    mirror.eyeDirection = camera.matrixWorld.elements[9];
    mirror.lightVersion = this.lightVersion;
    mirror.flash = this.flash;
    mirror.sunTransmission = this.sunTransmission;
    mirror.viewMatrix.copy(camera.matrixWorld);
    mirror.projection.copy(camera.projectionMatrix);
    return mirror;
  }

  canSubmitFrame() { return !this.pendingFrame; }

  waitForFrame() { return this.frameWork; }

  cancelPendingFrame() { this.pendingFrame = null; }

  async shadeFrame(height, paint, present, streetSunlight) {
    const frame = {};
    this.pendingFrame = frame;
    const shadowRevision = streetSunlight?.shadowRevision;
    try {
      let row = 0;
      while (this.pendingFrame === frame && streetSunlight?.shadowRevision === shadowRevision) {
        const deadline = performance.now() + 8;
        do {
          const end = Math.min(row + 4, height);
          paint(row, end);
          row = end;
        } while (row < height && performance.now() < deadline);
        if (row === height) {
          present();
          return;
        }
        await (globalThis.scheduler?.yield?.() ?? new Promise(resolve => setTimeout(resolve, 0)));
      }
    } finally {
      if (this.pendingFrame === frame) this.pendingFrame = null;
    }
  }

  render(scene, camera, outlined, modelOutline, interactive = false) {
    this.cancelPendingFrame();
    scene.updateMatrixWorld();
    glassLightLevels(this.glassLight, this.roomDaylight, this.sunTransmission, this.lampAppearance, this.flash);
    this.cafeContactStrength = cafeContactShadowStrength(this.contactDaylight, this.contactLampLevel, this.flash);
    const target = prepareTarget(camera, this.canvas.width, this.canvas.height, this.depth, this.colors);
    this.viewFrustum.setFromProjectionMatrix(this.viewProjection.multiplyMatrices(camera.projectionMatrix, camera.matrixWorldInverse));
    const opaque = [];
    const backdrop = [];
    const transparent = [];
    const displayGlows = [];
    const localLights = [];
    const counterMeshes = [];
    const canReflectCounter = camera.matrixWorld.elements[13] > counterReflectLevel + .008
      && this.viewFrustum.intersectsBox(counterMirrorBounds);
    let riverLevel = Infinity;
    let hasClouds = false;
    let hasStreet = false;
    let hasGlassFoot = false;
    let hasCeramicShadow = false;
    let hasSurfaceStyle = false;
    let hasIndependentExposure = false;
    let hasDisplayLight = false;
    let streetSunlight;
    let roomFloorShadow;
    let cafeWindowSky;
    let cafeCounterShadows;
    let cafeDisplayBounce;
    const shadowCasters = this.shadowMap.enabled && this.shadowMap.needsUpdate ? [] : null;
    scene.traverseVisible(object => {
      if (camera.isPerspectiveCamera && object.streetSunlight?.uniforms.streetLightAmount.value > .001) {
        streetSunlight = object.streetSunlight;
      }
      if (object.roomFloorShadow) roomFloorShadow = object.roomFloorShadow;
      if (this.cafeWindowOnly && object.cafeWindowSky) cafeWindowSky = object.cafeWindowSky;
      if (object.cafeCounterShadows) cafeCounterShadows = object.cafeCounterShadows;
      if (object.cafeDisplayBounce) cafeDisplayBounce = object.cafeDisplayBounce;
      if (object.cafeLampOcclusion) target.cafeLampOcclusion = object.cafeLampOcclusion;
      if (object.isMesh) {
        if (canReflectCounter && object.layers.isEnabled(counterReflectionLayer) && !object.material.transparent) {
          counterMeshes.push(object);
        }
        if (object.riverMirror && camera.isPerspectiveCamera) riverLevel = object.riverMirror.level;
        if (object.material.cloudOutline) hasClouds = true;
        if (object.material.userData.streetSurface) hasStreet = true;
        if (object.material.userData.glassFoot) hasGlassFoot = true;
        if (object.material.userData.ceramicShadow) hasCeramicShadow = true;
        if (object.castShadow && !object.material.transparent) shadowCasters?.push(object);
        if (object.frustumCulled && !this.viewFrustum.intersectsObject(object)) return;
        if (object.material.userData.smoothLighting || object.material.userData.suppressInk ||
          object.material.userData.propContour || object.material.userData.counterWood ||
          object.material.userData.rearOpeningWall || object.material.userData.tabletopPaper) {
          hasSurfaceStyle = true;
        }
        if (object.material.userData.independentExposure) hasIndependentExposure = true;
        const displayLight = object.material.userData.displayLight?.value;
        if (displayLight && displayLight.x + displayLight.y + displayLight.z + displayLight.w > 0) hasDisplayLight = true;
        if (object.material.userData.displaySpill) {
          if (object.material.visible && object.material.opacity > 0) displayGlows.push(object);
          return;
        }
        if (object.material.transparent) transparent.push(object);
        else if (!object.material.depthWrite) backdrop.push(object);
        else opaque.push(object);
      } else if ((object.isPointLight || object.isSpotLight) && object.intensity > 0 && object.distance > 0) {
        localLights.push(describeLocalLight(object));
      }
    });
    if (shadowCasters) {
      this.shadow.depth.fill(Infinity);
      for (const mesh of shadowCasters) this.drawMesh(mesh, this.shadow);
      this.shadowMap.needsUpdate = false;
    }
    this.depth.fill(Infinity);
    this.colors.fill(scene.background ? pixels(...colorOf(scene.background)) : 0);
    target.localLights = localLights;
    if (cafeCounterShadows && counterMeshes.length) target.counterMirror = this.drawCounterMirror(counterMeshes, camera, target);
    if (outlined || modelOutline) {
      this.selectionPixels ??= new Uint8Array(this.depth.length);
      this.selectionPixels.fill(0);
      target.selectionPixels = this.selectionPixels;
      target.outlined = outlined;
      target.outlinedSlot = modelOutline?.slot;
    }
    if (hasClouds) {
      this.cloudPixels ??= new Uint8Array(this.depth.length);
      this.cloudPixels.fill(0);
      target.cloudPixels = this.cloudPixels;
    }
    if (this.sunlight || streetSunlight || hasGlassFoot || cafeDisplayBounce || hasIndependentExposure || target.cafeLampOcclusion) {
      this.surfaceNormals ??= new Float32Array(this.depth.length * 3);
      target.surfaceNormals = this.surfaceNormals;
    }
    if (streetSunlight) {
      this.streetSurfaceTags ??= new Uint8Array(this.depth.length);
      target.streetSurfaceTags = this.streetSurfaceTags;
    }
    if (hasCeramicShadow) {
      this.ceramicShadowPixels ??= new Uint8Array(this.depth.length);
      this.ceramicShadowPixels.fill(0);
      target.ceramicShadowPixels = this.ceramicShadowPixels;
    }
    if (hasSurfaceStyle) {
      this.surfaceStylePixels ??= new Uint8Array(this.depth.length);
      this.surfaceStylePixels.fill(0);
      target.surfaceStylePixels = this.surfaceStylePixels;
    }
    if (hasIndependentExposure) {
      this.independentExposurePixels ??= new Uint8Array(this.depth.length);
      this.independentExposurePixels.fill(0);
      target.independentExposurePixels = this.independentExposurePixels;
    }
    if (hasDisplayLight) {
      this.avatarDisplayPixels ??= new Uint8Array(this.depth.length);
      this.avatarDisplayPixels.fill(0);
      target.avatarDisplayPixels = this.avatarDisplayPixels;
    }
    for (const mesh of opaque) this.drawMesh(mesh, target);
    for (const mesh of backdrop) this.drawMesh(mesh, target);
    for (const mesh of transparent) {
      pin.setFromMatrixPosition(mesh.matrixWorld);
      mesh.userData.distanceToCamera = camera.position.distanceToSquared(pin);
    }
    transparent.sort((a, b) =>
      a.renderOrder - b.renderOrder || b.userData.distanceToCamera - a.userData.distanceToCamera);
    let capturedStage;
    for (const mesh of transparent) {
      const optics = mesh.material.userData.cupRefraction;
      if (optics && capturedStage !== optics.stage && this.viewFrustum.intersectsObject(mesh)) {
        this.cupRefractionColors ??= new Uint32Array(this.colors.length);
        if (this.cupRefractionColors.length !== this.colors.length) {
          this.cupRefractionColors = new Uint32Array(this.colors.length);
        }
        this.cupRefractionColors.set(this.colors);
        target.cupRefractionSource = this.cupRefractionColors;
        capturedStage = optics.stage;
      }
      this.drawMesh(mesh, target);
    }
    const exposure = roomExposure(this.roomDaylight, this.flash);
    const cafeDaylight = this.cafeWindowOnly ? windowDaylightStrength(this.roomDaylight, this.sunTransmission) : -1;
    // Capture the frame's view and lamp settings before yielding to input.
    const lightingCamera = interactive ? {
      matrixWorld: camera.matrixWorld.clone(), projectionMatrix: camera.projectionMatrix.clone()
    } : camera;
    const sunlight = interactive && this.sunlight ? { ...this.sunlight } : this.sunlight;
    const lighting = [this.colors, this.depth, target.width, target.height, target.perspective, this.grade, lightingCamera,
      this.lightStrength, this.pixelLamps, exposure, this.flash, this.exteriorLift,
      sunlight, this.shadowMap.enabled ? this.shadow : null, target.surfaceNormals, riverLevel,
      target.cloudPixels, hasStreet, streetSunlight, target.streetSurfaceTags, roomFloorShadow, cafeCounterShadows,
      this.cafeContactStrength, scene.tabletopShadows, target.ceramicShadowPixels, target.surfaceStylePixels,
      target.independentExposurePixels, target.avatarDisplayPixels, cafeDisplayBounce, this.glassLight[0], target.cafeLampOcclusion,
      cafeDaylight, cafeWindowSky];
    const present = () => {
      if (outlined || modelOutline) {
        const tolerance = 2 / (target.height * lightingCamera.projectionMatrix.elements[5]);
        paintSelectionOutline(this.colors, this.depth, this.selectionPixels, target.width, tolerance, target.perspective);
      }
      for (const mesh of displayGlows) this.drawMesh(mesh, target);
      this.context.putImageData(this.image, 0, 0);
    };
    if (interactive) {
      const paint = (first, end) => paintPixelEdges(...lighting, first, end);
      this.frameWork = this.shadeFrame(target.height, paint, present, streetSunlight);
      this.frameWork.catch(failure => console.error(failure));
    } else {
      paintPixelEdges(...lighting);
      present();
    }
  }
}
