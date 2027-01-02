import { defaultCafeLampAppearance, lampBounce, lampGain, lightningBounce, room, roomExposure, sampleCafeLampLight, softenLampHighlights, trackLightColor, worldLampBounds } from './cafe-lighting.js';
import { cafeLampReferenceDaylight, localCafeDaylight, windowDaylightReach } from './cafe-daylight.js';
import { sampleCafeWindowSky } from './cafe-window-occlusion.js';
import { minFloorIncidence, minSunIncidence, moonlightEnergy, sampleWindowSunlight, sunVisibilityAt } from './window-sunlight.js';
import { asphaltSunlitFill, asphaltSunlitGain, leafSunlitFill, lightStreetChannel, shadowTint, streetLightStartZ, sunlitFill, sunlitGain } from './street-sunlight.js';
import { floorShadowTint, sampleRoomFloorShadow } from './cafe-floor-shadow.js';
import { counterShadowTint, counterTop, sampleCounterShadow } from './counter-lighting.js';
import { displayBounceTint, displayDaylightTint, sampleDisplayBounce, sampleDisplayDaylight } from './cafe-display-bounce.js';
import { glassFootLighting } from './glass-lighting.js';
import { sampleTabletopShadow, tabletopAmbient, tabletopShadowTint } from './tabletop-shadows.js';
import { ceramicShadowTint } from './ceramic-shadows.js';
import { avatarDisplayTint } from './props/display-light.js';

export const inkStyle = {
  color: [42, 31, 24],
  paletteStep: 6,
  iso: { start: .077, strength: .73 },
  first: { start: .052, strength: .65 },
  span: .108
};
export const propContourStyle = {
  silhouette: .51, start: .024, span: .065, depthBias: .012, depthScale: .0028
};
export const riverInkBand = { below: .05, above: .32 };
export const streetInkBand = { bottom: -.08, top: .085, frontZ: room.frontZ + .30 };
export const cloudInk = { color: [.55, .65, .77], strength: .76 };
export const rearOpeningInk = {
  left: room.rear.left * room.widthScale, right: room.rear.right * room.widthScale, z: room.backZ,
  width: .145, depth: .19, reduction: .87
};

export function paintPixelEdges(colors, depth, width, height, perspective, grade = [1, 1, 1], camera,
  daylightStrength = 1, lamps = defaultCafeLampAppearance, exposure = 1, flash = 0, exteriorLift = 0, sunlight, sunShadow,
  surfaceNormals, riverLevel = Infinity, cloudPixels, hasStreet = false, streetSunlight, streetSurfaceTags,
  roomFloorShadow, cafeCounterShadows, contactStrength = 1, tabletopShadows, ceramicShadowPixels, surfaceStylePixels,
  independentExposurePixels, avatarDisplayPixels, cafeDisplayBounce, cafeDisplayDaylight = 0, cafeLampOcclusion,
  cafeDaylight = -1, cafeWindowSky, firstRow = 0, endRow = height) {
  const { color, paletteStep, span } = inkStyle;
  const { start, strength } = perspective ? inkStyle.first : inkStyle.iso;
  const { fill, exteriorInfluence } = trackLightColor;
  const [roomX, roomY, roomZ] = worldLampBounds.origin;
  const [sizeX, sizeY, sizeZ] = worldLampBounds.span;
  const indoorGrade = grade.map(channel => 1 + (channel - 1) * exteriorInfluence);
  const eye = camera?.matrixWorld.elements;
  const projection = camera?.projectionMatrix.elements;
  const localDaylight = cafeDaylight >= 0;
  const gain = lampGain(localDaylight ? cafeLampReferenceDaylight : daylightStrength) * lamps.peak;
  const flux = [0, 0, 0, 0];
  const reflectedLamp = [0, 0, 0, 0];
  const [flashRed, flashGreen, flashBlue] = lightningBounce.tint;
  const sunTint = sunlight?.color.map(channel => channel * 255);
  const sunSample = sunlight && surfaceNormals ? { light: 0, shade: 0 } : null;
  const streetSample = streetSunlight && surfaceNormals ? { sun: 0, shade: 0 } : null;
  const [sunX, sunY, sunZ] = sunlight?.direction ?? [0, 1, 0];
  const floorIncidence = Math.max(minFloorIncidence, sunY);
  const projectX = eye ? 1 / projection[0] : 0;
  const projectY = eye ? 1 / projection[5] : 0;
  const offsetX = !perspective && eye ? projection[12] : 0;
  const offsetY = !perspective && eye ? projection[13] : 0;
  const hasTabletopShadows = tabletopShadows?.regions.length > 0;
  const [footRed, footGreen, footBlue] = glassFootLighting.tint;
  for (let y = firstRow; y < endRow; y++) {
    const row = y * width;
    const above = y ? row - width : row;
    const below = y < height - 1 ? row + width : row;
    const rayY = (1 - (y + .5) * 2 / height - offsetY) * projectY;
    for (let x = 0; x < width; x++) {
      const index = row + x;
      const exposureMode = independentExposurePixels?.[index];
      if (exposureMode === 1) continue;
      const fixedExposure = exposureMode === 2;
      const cloudOpacity = cloudPixels?.[index];
      if (cloudOpacity) {
        const touchesSky = !cloudPixels[index - Number(x > 0)] || !cloudPixels[index + Number(x < width - 1)]
          || !cloudPixels[above + x] || !cloudPixels[below + x];
        if (touchesSky) {
          const pixel = colors[index];
          const mix = cloudInk.strength * cloudOpacity / 255;
          colors[index] = (pixel & 0xff000000)
            | (((pixel & 255) * (1 - (1 - cloudInk.color[0]) * mix)) | 0)
            | ((((pixel >>> 8) & 255) * (1 - (1 - cloudInk.color[1]) * mix)) << 8)
            | ((((pixel >>> 16) & 255) * (1 - (1 - cloudInk.color[2]) * mix)) << 16);
        }
        continue;
      }
      const distance = depth[index];
      if (!Number.isFinite(distance)) continue;
      const left = depth[index - Number(x > 0)];
      const right = depth[index + Number(x < width - 1)];
      const up = depth[above + x];
      const down = depth[below + x];
      let bend = Math.max(left + right, up + down) - 2 * distance;
      const source = colors[index];
      const surfaceStyle = surfaceStylePixels?.[index] ?? 0;
      const uninked = (surfaceStyle & 32) !== 0;
      const smoothLighting = uninked || (surfaceStyle & 1) !== 0;
      const propContour = !uninked && (surfaceStyle & 2) !== 0;
      if (perspective && (surfaceStyle & 4)) {
        bend = (2 / distance - Math.min(1 / left + 1 / right, 1 / up + 1 / down)) * distance ** 2;
      }
      let inkStrength = uninked ? 0 : strength;
      let r = source & 255;
      let g = (source >>> 8) & 255;
      let b = (source >>> 16) & 255;
      let inside = false;
      let localExposure = exposure;
      let lift = 0;
      let sunAmount = 0;
      let frameShade = 0;
      let floorShade = 0;
      let counterShade = 0;
      let tableShade = -1;
      let displayBounce = 0;
      let displaySky = 0;
      let displayRed = 0, displayGreen = 0, displayBlue = 0;
      const glassFoot = surfaceNormals?.[index * 3 + 1] > 1.5;
      let streetLit = false;
      let leaf = 0;
      let asphalt = false;
      if (eye) {
        const scale = perspective ? distance : 1;
        const viewX = ((x + .5) * 2 / width - 1 - offsetX) * projectX * scale;
        const viewY = rayY * scale;
        const worldX = eye[12] + eye[0] * viewX + eye[4] * viewY - eye[8] * distance;
        const worldY = eye[13] + eye[1] * viewX + eye[5] * viewY - eye[9] * distance;
        const worldZ = eye[14] + eye[2] * viewX + eye[6] * viewY - eye[10] * distance;
        if (surfaceStyle & 8) {
          const { left, right, z, width, depth, reduction } = rearOpeningInk;
          const edge = Math.min(Math.abs(worldX - left), Math.abs(worldX - right));
          const jamb = Math.max(edge / width, Math.abs(worldZ - z) / depth);
          const feather = Math.max(0, Math.min(1, (jamb - .55) / .45));
          inkStrength *= 1 - reduction * (1 - feather * feather * (3 - 2 * feather));
        }
        const normalOffset = index * 3;
        const nx = glassFoot ? 0 : surfaceNormals?.[normalOffset] ?? 0;
        const ny = glassFoot ? 0 : surfaceNormals?.[normalOffset + 1] ?? 0;
        const nz = glassFoot ? 0 : surfaceNormals?.[normalOffset + 2] ?? 0;
        if (!fixedExposure && cafeDisplayBounce && surfaceNormals && !glassFoot) {
          if (Math.abs(nx) + Math.abs(ny) + Math.abs(nz) > .5) {
            displayBounce = sampleDisplayBounce(cafeDisplayBounce, worldX, worldY, worldZ, nx, ny, nz);
          }
        }
        if (!fixedExposure && streetSample && worldZ >= streetLightStartZ) {
          if (Math.abs(nx) + Math.abs(ny) + Math.abs(nz) > .5) {
            const tag = streetSurfaceTags?.[index] ?? 0;
            asphalt = tag === 255;
            leaf = tag > 0 && !asphalt ? Math.max(.001, (tag - 1) / 253) : 0;
            streetSunlight.sample(worldX, worldY, worldZ, nx, ny, nz, leaf, streetSample);
            streetLit = true;
          }
        }
        const street = perspective && hasStreet && worldZ >= streetInkBand.frontZ
          && worldY >= streetInkBand.bottom && worldY <= streetInkBand.top;
        if (!fixedExposure && (street || (worldY >= riverLevel - riverInkBand.below && worldY <= riverLevel + riverInkBand.above))) {
          // Inverse depth is linear across a flat surface in perspective.
          bend = (2 / distance - Math.min(1 / left + 1 / right, 1 / up + 1 / down)) * distance ** 2;
        }
        const u = (worldX - roomX) / sizeX;
        const v = (worldY - roomY) / sizeY;
        const w = (worldZ - roomZ) / sizeZ;
        if (surfaceNormals && (fixedExposure || sunSample) && !glassFoot) {
          if (fixedExposure) {
            displaySky = sampleDisplayDaylight(cafeDisplayDaylight, ny, nz);
            if (gain && u >= 0 && u <= 1 && v >= 0 && v <= 1 && w >= 0 && w <= 1) {
              sampleCafeLampLight(flux, worldX, worldY, worldZ, nx, ny, nz, lamps, cafeLampOcclusion);
              const diffuse = gain * (.14 + .19 * Math.max(0, ny));
              displayRed = diffuse * flux[0]; displayGreen = diffuse * flux[1]; displayBlue = diffuse * flux[2];
            }
          }
          if (sunSample) {
            const incidence = nx * sunX + ny * sunY + nz * sunZ;
            if (incidence > minSunIncidence && sampleWindowSunlight(sunlight, worldX, worldY, worldZ, sunSample)) {
              const facing = Math.min(1, incidence / floorIncidence);
              const visibleSun = facing * sunVisibilityAt(sunShadow, worldX, worldY, worldZ, nx, ny, nz, incidence);
              sunAmount = sunSample.light * visibleSun;
              frameShade = sunSample.shade * visibleSun;
            }
          }
        }
        if (!fixedExposure && hasTabletopShadows && !glassFoot && !(surfaceStyle & 16)) {
          tableShade = sampleTabletopShadow(tabletopShadows, worldX, worldY, worldZ);
        }
        if (w > 1) lift = exteriorLift;
        inside = !fixedExposure && u >= 0 && u <= 1 && v >= 0 && v <= 1 && w >= 0 && w <= 1;
        if (inside) {
          let reach = localDaylight ? windowDaylightReach(worldX, worldY, worldZ) : 1;
          if (cafeWindowSky && cafeDaylight > 0) reach *= sampleCafeWindowSky(cafeWindowSky, worldX, worldY, worldZ, nx, ny, nz);
          const gradeWeight = .30 + .70 * reach;
          const ambientExposure = localDaylight ? roomExposure(localCafeDaylight(cafeDaylight, reach), flash) : exposure;
          localExposure = ambientExposure;
          if (roomFloorShadow) floorShade = contactStrength * sampleRoomFloorShadow(roomFloorShadow, worldX, worldY, worldZ);
          if (cafeCounterShadows && worldZ <= counterTop.front) {
            counterShade = contactStrength * sampleCounterShadow(cafeCounterShadows, worldX, worldY, worldZ);
          }
          const albedo = 255 * .34 + Math.max(r, g, b) * .66;
          let light = 0;
          let bounceLight = 0;
          if (gain) {
            sampleCafeLampLight(flux, worldX, worldY, worldZ, nx, ny, nz, lamps, cafeLampOcclusion, reflectedLamp);
            light = albedo * softenLampHighlights(gain * flux[3]) / Math.max(.0001, flux[3]);
            bounceLight = albedo * gain * lampBounce.color;
            localExposure = 1 - (1 - ambientExposure) * Math.exp(-lampBounce.exposure * reflectedLamp[3] * gain);
          }
          r = (r * (1 + (indoorGrade[0] - 1) * gradeWeight) + albedo * fill[0]) * localExposure + light * flux[0] + bounceLight * reflectedLamp[0];
          g = (g * (1 + (indoorGrade[1] - 1) * gradeWeight) + albedo * fill[1]) * localExposure + light * flux[1] + bounceLight * reflectedLamp[1];
          b = (b * (1 + (indoorGrade[2] - 1) * gradeWeight) + albedo * fill[2]) * localExposure + light * flux[2] + bounceLight * reflectedLamp[2];
          if (flash > 0) {
            const bounce = albedo * flash * (lightningBounce.minimum + (1 - lightningBounce.minimum) * w * w);
            r += flashRed * bounce;
            g += flashGreen * bounce;
            b += flashBlue * bounce;
          }
        }
      }
      if (!inside && !fixedExposure) {
        r *= grade[0] + lift * (1 - r / 255);
        g *= grade[1] + lift * (1 - g / 255);
        b *= grade[2] + lift * (1 - b / 255);
      }
      if (!(inside && cafeLampOcclusion)) {
        const colorStep = smoothLighting ? 1 : paletteStep;
        r = Math.round(r / colorStep) * colorStep;
        g = Math.round(g / colorStep) * colorStep;
        b = Math.round(b / colorStep) * colorStep;
      }
      r = Math.max(0, Math.min(255, r));
      g = Math.max(0, Math.min(255, g));
      b = Math.max(0, Math.min(255, b));
      if (streetLit) {
        const fill = asphalt ? asphaltSunlitFill : leaf ? leafSunlitFill : sunlitFill;
        const gain = asphalt ? asphaltSunlitGain : sunlitGain;
        const { sun, shade } = streetSample;
        r = lightStreetChannel(r, gain[0], fill[0], shadowTint[0], sun, shade);
        g = lightStreetChannel(g, gain[1], fill[1], shadowTint[1], sun, shade);
        b = lightStreetChannel(b, gain[2], fill[2], shadowTint[2], sun, shade);
      }
      if (floorShade > 0) {
        r *= 1 - floorShade * floorShadowTint[0];
        g *= 1 - floorShade * floorShadowTint[1];
        b *= 1 - floorShade * floorShadowTint[2];
      }
      if (displaySky > 0 || Math.max(displayRed, displayGreen, displayBlue) > 0) {
        r = Math.min(255, r + (64 + .75 * (source & 255)) * (displayDaylightTint[0] * displaySky + displayRed));
        g = Math.min(255, g + (64 + .75 * ((source >>> 8) & 255)) * (displayDaylightTint[1] * displaySky + displayGreen));
        b = Math.min(255, b + (64 + .75 * ((source >>> 16) & 255)) * (displayDaylightTint[2] * displaySky + displayBlue));
      }
      if (sunAmount > 0 || frameShade > 0) {
        if (sunlight.moonlit) {
          const energy = moonlightEnergy(sunAmount, (.2126 * r + .7152 * g + .0722 * b) / 255);
          const red = sunTint[0] * (.25 + .75 * (source & 255) / 255);
          const green = sunTint[1] * (.25 + .75 * ((source >>> 8) & 255) / 255);
          const blue = sunTint[2] * (.25 + .75 * ((source >>> 16) & 255) / 255);
          r = Math.sqrt(r * r + energy * red * red);
          g = Math.sqrt(g * g + energy * green * green);
          b = Math.sqrt(b * b + energy * blue * blue);
        } else {
          const base = (1 - frameShade) * (1 - sunAmount);
          r = r * base + sunTint[0] * sunAmount;
          g = g * base + sunTint[1] * sunAmount;
          b = b * base + sunTint[2] * sunAmount;
        }
      }
      if (counterShade > 0) {
        r *= 1 - counterShade * counterShadowTint[0];
        g *= 1 - counterShade * counterShadowTint[1];
        b *= 1 - counterShade * counterShadowTint[2];
      }
      if (tableShade >= 0) {
        const ambient = Math.max(0, 255 * tabletopAmbient - Math.max(r, g, b));
        r = (r + .87 * ambient) * (1 - tableShade * tabletopShadowTint[0]);
        g = (g + .94 * ambient) * (1 - tableShade * tabletopShadowTint[1]);
        b = (b + ambient) * (1 - tableShade * tabletopShadowTint[2]);
      }
      if (glassFoot) {
        const peak = Math.max(r, g, b);
        const lift = glassFootLighting.lift * Math.max(0, 255 * glassFootLighting.ambient - peak);
        const bright = Math.min(1, Math.max(0, (peak / 255 - .53) / .47));
        const tone = 1 - glassFootLighting.brightShade * bright * bright;
        r = r * tone + footRed * lift;
        g = g * tone + footGreen * lift;
        b = b * tone + footBlue * lift;
      }
      const ceramicShade = ceramicShadowPixels?.[index];
      if (ceramicShade) {
        const shade = Math.max(0, ceramicShade / 255 - .007) * contactStrength;
        r *= 1 - shade * ceramicShadowTint[0];
        g *= 1 - shade * ceramicShadowTint[1];
        b *= 1 - shade * ceramicShadowTint[2];
      }
      const threshold = (propContour ? propContourStyle.start : start) + (perspective ? distance * .0028 : 0);
      const edge = Math.min(1, Math.max(0, (bend - threshold) / (propContour ? propContourStyle.span : span)));
      let mix = edge * edge * (3 - 2 * edge) * inkStrength;
      if (propContour) {
        const limit = distance - propContourStyle.depthBias - (perspective ? distance * propContourStyle.depthScale : 0);
        const touchesBackground = (left >= limit && !(surfaceStylePixels[index - Number(x > 0)] & 2)) ||
          (right >= limit && !(surfaceStylePixels[index + Number(x < width - 1)] & 2)) ||
          (up >= limit && !(surfaceStylePixels[above + x] & 2)) ||
          (down >= limit && !(surfaceStylePixels[below + x] & 2));
        if (touchesBackground) mix = Math.max(mix, propContourStyle.silhouette);
      }
      const ink = inside ? .12 + .88 * localExposure : 1;
      const screen = avatarDisplayPixels?.[index] ?? 0;
      if (displayBounce > 0) {
        r = Math.min(255, r + displayBounce * displayBounceTint[0] * (56 + .78 * (source & 255)));
        g = Math.min(255, g + displayBounce * displayBounceTint[1] * (56 + .78 * ((source >>> 8) & 255)));
        b = Math.min(255, b + displayBounce * displayBounceTint[2] * (56 + .78 * ((source >>> 16) & 255)));
      }
      r += (color[0] * ink - r) * mix;
      g += (color[1] * ink - g) * mix;
      b += (color[2] * ink - b) * mix;
      if (screen) {
        r = Math.min(255, r + avatarDisplayTint[0] * screen);
        g = Math.min(255, g + avatarDisplayTint[1] * screen);
        b = Math.min(255, b + avatarDisplayTint[2] * screen);
      }
      colors[index] = (source & 0xff000000) |
        (r | 0) | ((g | 0) << 8) | ((b | 0) << 16);
    }
  }
}
