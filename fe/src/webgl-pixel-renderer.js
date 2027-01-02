import { createCupRefraction, shadeCupRefraction } from './cup-refraction.js';
import * as THREE from './vendor/three.module.min.js';
import { createRiverMirror } from './river-mirror.js';
import { shadeRiverMaterial } from './river-shadows.js';
import { streetSunlightShader } from './street-sunlight.js';
import { createStreetReflection, shadeWetAsphalt } from './street-reflection.js';
import { createStreetLightEffects, streetLightEffectsShader } from './street-light-effects.js';
import { createStreetGlassUniforms, shadeStreetGlass, updateStreetGlass } from './street-glass.js';
import { avatarDisplayLightShader, avatarDisplayTint } from './props/display-light.js';
import { createDisplaySpillPass } from './props/display-spill-pass.js';
import { StaticDrawRanges } from './static-draw-ranges.js';
import { roomFloorShadowShader } from './cafe-floor-shadow.js';
import { cafeCounterShadowShader } from './counter-lighting.js';
import { glassFootLighting, glassLampProfiles, glassLightLevels, glassReflectionShader, glassSunResponse } from './glass-lighting.js';
import { tabletopShadowLimit, tabletopShadowShader } from './tabletop-shadows.js';
import { ceramicShadowTint } from './ceramic-shadows.js';
import { counterFinishAlpha, counterReflectionShader, createCounterMirror } from './counter-mirror.js';
import { cloudInk, inkStyle, propContourStyle, riverInkBand, streetInkBand } from './pixel-style.js';
import { activeCafeLampMask, cafeContactShadowStrength, cafeLampLightShader, cafeLightVolume, createCafeLampTextures,
  defaultCafeLampAppearance, lampBounce, lampGain, lampHighlights, lampOcclusionShader, lightningBounce, roomExposure, trackLightColor, worldLampBounds } from './cafe-lighting.js';
import { displayBounceShader, displayBounceTint, displayDaylightShader, displayDaylightTint } from './cafe-display-bounce.js';
import { cafeBaseAmbient, cafeDaylightShader, cafeLampReferenceDaylight, windowDaylightStrength } from './cafe-daylight.js';
import { cafeWindowSkyShader } from './cafe-window-occlusion.js';
import { minFloorIncidence, minShadowIncidence, minSunIncidence, moonExposure, sunBlockerLimit, sunFeather, sunlightShadowBias, sunPaneLimit } from './window-sunlight.js';

// Store the continuous-lighting flag alongside the normal in the surface target.
const smoothLightingAlpha = .985;
const propContourAlpha = .949;
const tabletopPaperAlpha = .976;
const selectedTabletopPaperAlpha = .526;
const smoothPropContourAlpha = .941;

const windowLightUniforms = [
  'windowMin', 'windowMax', 'windowSunTint', 'windowSunDirection',
  'windowSlope', 'windowOutline', 'windowPanes', 'windowPaneCount',
  'windowBlockers', 'windowBlockerSides', 'windowBlockerCount', 'windowDepth',
  'windowSpread', 'windowSunAmount', 'windowFeather', 'windowFrameShade', 'windowMoonlit',
];

const windowLightShader = `
  uniform vec3 windowMin;
  uniform vec3 windowMax;
  uniform vec3 windowSunTint;
  uniform vec3 windowSunDirection;
  uniform vec2 windowSlope;
  uniform vec4 windowOutline;
  uniform vec4 windowPanes[${sunPaneLimit}];
  uniform int windowPaneCount;
  uniform vec4 windowBlockers[${sunBlockerLimit}];
  uniform vec3 windowBlockerSides[${sunBlockerLimit}];
  uniform int windowBlockerCount;
  uniform float windowDepth;
  uniform float windowSpread;
  uniform float windowSunAmount;
  uniform bool windowMoonlit;
  uniform vec4 windowFeather;
  uniform float windowFrameShade;

  vec3 addMoonlight(vec3 rgb, vec3 albedo, float amount) {
    float brightness = dot(rgb, vec3(.2126, .7152, .0722));
    float energy = amount * ${moonExposure.gain} * (1.0 - smoothstep(${moonExposure.dim}, ${moonExposure.bright}, brightness));
    vec3 tint = windowSunTint * (.25 + .75 * albedo);
    return sqrt(rgb * rgb + tint * tint * energy);
  }

  float rectangleCoverage(vec2 point, vec4 bounds, float radius) {
    vec2 lower = smoothstep(bounds.xy - radius, bounds.xy + radius, point);
    vec2 upper = smoothstep(bounds.zw - radius, bounds.zw + radius, point);
    vec2 covered = lower - upper;
    return covered.x * covered.y;
  }

  vec2 sampleWindowLight(vec3 position) {
    if (windowSunAmount <= 0.0 || any(lessThan(position, windowMin)) || any(greaterThan(position, windowMax))) return vec2(0.0);
    float distance = windowDepth - position.z;
    vec2 atWindow = position.xy + distance * windowSlope;
    float radius = min(windowFeather.y, windowFeather.x + abs(distance) * windowSpread);
    float spillRadius = radius * windowFeather.z;
    if (rectangleCoverage(atWindow, windowOutline, spillRadius) <= 0.0) return vec2(0.0);
    float blocked = 0.0;
    for (int i = 0; i < ${sunBlockerLimit}; i++) {
      if (i >= windowBlockerCount) break;
      vec4 bounds = windowBlockers[i];
      vec3 side = windowBlockerSides[i];
      vec2 offset = atWindow - bounds.xy;
      vec2 axisEdges = bounds.zw - abs(offset);
      float edge = min(min(axisEdges.x, axisEdges.y), side.z - abs(dot(offset, side.xy)));
      blocked = max(blocked, smoothstep(-radius, radius, edge));
    }
    if (blocked >= 1.0) return vec2(0.0);
    float panes = 0.0;
    float spread = 0.0;
    for (int i = 0; i < ${sunPaneLimit}; i++) {
      if (i >= windowPaneCount) break;
      panes += rectangleCoverage(atWindow, windowPanes[i], radius);
      spread += rectangleCoverage(atWindow, windowPanes[i], spillRadius);
    }
    float outline = rectangleCoverage(atWindow, windowOutline, radius);
    float amount = windowSunAmount * (1.0 - blocked);
    float shade = amount * windowFrameShade * max(0.0, outline - panes);
    float direct = min(1.0, panes);
    float fringe = max(0.0, min(1.0, spread) - direct);
    float daylight = amount * (direct + fringe * windowFeather.w);
    return vec2(daylight, shade);
  }
`;

const cafeLightFragment = THREE.ShaderChunk.lights_fragment_begin.replace('IncidentLight directLight;', `
  bool cafeSurface = false;
  if (cafeWindowOnly) {
    vec3 world = cameraPosition - transpose(mat3(viewMatrix)) * vViewPosition;
    cafeSurface = all(greaterThanEqual(world, vec3(${cafeLightVolume.min.join(', ')})))
      && all(lessThanEqual(world, vec3(${cafeLightVolume.max.join(', ')})));
  }
  IncidentLight directLight;
`).replace(
  'getDirectionalLightInfo( directionalLight, directLight );',
  `getDirectionalLightInfo( directionalLight, directLight );
   if (cafeSurface) {
     directLight.color = vec3(0.0);
     directLight.visible = false;
  }`
);

function writeSurfaceNormal(material, selected, outlinedSlot, contactStrength, cafeLighting, glassLights, streetUniforms, streetGlassUniforms, cupRefraction) {
  const litSurface = material.isMeshLambertMaterial || material.isMeshStandardMaterial;
  const tabletopPaper = material.userData.tabletopPaper;
  const receivesSun = (material.isMeshLambertMaterial || material.userData.streetFacade || tabletopPaper) && material.depthWrite && !material.transparent;
  const marksModels = material.userData.outlineSlots && material.depthWrite && !material.transparent;
  const ceramicShadow = material.userData.ceramicShadow;
  const guestMarker = 'vec4(1.0, 0.0, 0.0, 0.0)';
  const surfaceAlpha = material.userData.counterFinish ? counterFinishAlpha.toFixed(2)
    : material.userData.streetLeaves ? '.54 + .38 * clamp(vMapUv.y, 0.0, 1.0)'
    : material.userData.streetSurface ? '.97'
    : tabletopPaper ? tabletopPaperAlpha.toFixed(3)
    : material.userData.propContour ? (material.userData.smoothLighting ? smoothPropContourAlpha : propContourAlpha).toFixed(3)
    : material.userData.smoothLighting ? smoothLightingAlpha.toFixed(3) : '1.0';
  // The ceramic gradient scales the encoded normal. Its direction still receives window light.
  const surfaceNormal = ceramicShadow ? 'normal * (.5 * (1.0 - vCeramicShadow)) + .5' : 'normal * .5 + .5';
  // Nonzero red without normal alpha marks visible pixels of the selected guest.
  // Two full components distinguish cloud coverage from any encoded unit normal.
  const displayLight = material.userData.displayLight;
  const surface = displayLight ? 'vec4(' + (selected ? '1.0' : '0.0') + ', avatarLight, 1.0, .125)'
    : selected ? guestMarker
    : material.cloudOutline ? 'vec4(gl_FragColor.a, 1.0, 1.0, 1.0)'
    : material.userData.glassFoot ? 'vec4(0.0, 0.0, .75, 1.0)'
    : receivesSun ? 'vec4(' + surfaceNormal + ', ' + surfaceAlpha + ')' : 'vec4(0.0)';
  const riverShadows = material.riverShadows;
  const dayNight = material.dayNight;
  const cafeContact = material.userData.cafeContactShadow;
  const glassFresnel = material.userData.glassFresnel;
  const glassReflection = material.userData.glassReflection;
  const asphalt = material.userData.streetSurface;
  const puddle = material.userData.streetPuddle;
  const streetGlass = material.userData.streetGlass;
  const emission = material.userData.streetEmission ?? 0;
  const cupOptics = material.userData.cupRefraction;
  if (cupOptics) material.onBeforeRender = (renderer, _, camera) => cupRefraction.bind(renderer, camera, cupOptics.stage);
  material.onBeforeCompile = shader => {
    if (asphalt || puddle) shadeWetAsphalt(shader, streetUniforms, Boolean(puddle));
    if (streetGlass) shadeStreetGlass(shader, streetGlassUniforms, streetGlass === 'lit');
    if (displayLight) {
      shader.uniforms.displayLight = displayLight;
      shader.fragmentShader = avatarDisplayLightShader + shader.fragmentShader.replace('#include <map_fragment>', `
        #include <map_fragment>
        float avatarLight = 0.0;
        #ifdef USE_MAP
          if (dot(displayLight, vec4(1.0)) > 0.0) {
            vec3 color = sRGBTransferOETF(texture2D(map, vMapUv)).rgb;
            avatarLight = avatarDisplayAmount(vMapUv, max(color.r, max(color.g, color.b)));
          }
        #endif
      `);
    }
    if (ceramicShadow) {
      shader.vertexShader = 'attribute float ceramicShadow;\nvarying float vCeramicShadow;\n'
        + shader.vertexShader.replace('#include <begin_vertex>', '#include <begin_vertex>\nvCeramicShadow = ceramicShadow;');
      shader.fragmentShader = 'varying float vCeramicShadow;\n' + shader.fragmentShader;
    }
    if (litSurface) {
      Object.assign(shader.uniforms, cafeLighting);
      shader.fragmentShader = 'uniform bool cafeWindowOnly;\nuniform float cafeAmbientScale;\n' + shader.fragmentShader
        .replace('#include <lights_fragment_begin>', cafeLightFragment)
        .replace('#include <lights_fragment_end>', `
          #if defined( RE_IndirectDiffuse )
            if (cafeSurface) irradiance *= cafeAmbientScale;
          #endif
          #include <lights_fragment_end>
        `);
    }
    if (riverShadows) shadeRiverMaterial(shader, riverShadows);
    if (dayNight) {
      shader.uniforms.nightMap = dayNight.map;
      shader.uniforms.nightMix = dayNight.blend;
      shader.fragmentShader = `uniform sampler2D nightMap;\nuniform float nightMix;\n` + shader.fragmentShader.replace(
        '#include <map_fragment>', `
          if (nightMix <= 0.0) diffuseColor *= texture2D(map, vMapUv);
          else if (nightMix >= 1.0) diffuseColor *= texture2D(nightMap, vMapUv);
          else diffuseColor *= mix(texture2D(map, vMapUv), texture2D(nightMap, vMapUv), nightMix);
        `
      );
    }
    if (cafeContact) {
      shader.uniforms.cafeContactStrength = contactStrength;
      shader.fragmentShader = 'uniform float cafeContactStrength;\n' + shader.fragmentShader.replace(
        '#include <map_fragment>', `
          vec3 mask = sRGBTransferOETF(texture2D(map, vMapUv)).rgb;
          vec3 filled = vec3(1.0) - (vec3(1.0) - mask) * cafeContactStrength;
          diffuseColor.rgb *= sRGBTransferEOTF(vec4(filled, 1.0)).rgb;
        `
      );
    }
    if (glassFresnel || glassReflection) {
      shader.fragmentShader = shader.fragmentShader.replace('#include <normal_fragment_maps>', `
        #include <normal_fragment_maps>
        vec3 glassEye = isOrthographic ? vec3(0.0, 0.0, 1.0) : normalize(vViewPosition);
        ${glassFresnel ? `
        float grazing = 1.0 - clamp(dot(normal, glassEye), 0.0, 1.0);
        diffuseColor.a *= mix(${glassFresnel.base.toFixed(4)}, ${glassFresnel.edge.toFixed(4)}, pow(grazing, ${(glassFresnel.power ?? 5).toFixed(2)}));
        ` : ''}
      `);
    }
    if (glassReflection) {
      Object.assign(shader.uniforms, glassLights);
      shader.fragmentShader = windowLightShader + lampOcclusionShader + glassReflectionShader + shader.fragmentShader.replace('#include <opaque_fragment>', `
        if (cafeWindowOnly) {
          mat3 viewToWorld = transpose(mat3(viewMatrix));
          vec3 hit = cameraPosition - viewToWorld * vViewPosition;
          vec3 reflectedLamps;
          vec2 reflection = glassReflection(hit, viewToWorld * reflect(-glassEye, normal), viewToWorld * normal,
            dot(normal, glassEye), ${glassReflection === 'liquid'}, reflectedLamps);
          float incidence = dot(viewToWorld * normal, windowSunDirection);
          float direct = 0.0;
          if (incidence > ${minSunIncidence} && windowSunAmount > 0.0) {
            direct = sampleWindowLight(hit).x * min(1.0, incidence / max(${minFloorIncidence}, windowSunDirection.y));
            #if defined(USE_SHADOWMAP) && NUM_DIR_LIGHT_SHADOWS > 0
              if (direct > 0.0 && receiveShadow) {
                DirectionalLightShadow sun = directionalLightShadows[0];
                direct *= getShadow(directionalShadowMap[0], sun.shadowMapSize, 1.0, sun.shadowBias,
                  sun.shadowRadius, vDirectionalShadowCoord[0]);
              }
            #endif
          }
          float shade = windowMoonlit ? 0.0 : max(0.0, windowSunAmount - direct);
          reflection.x *= 1.0 - shade * ${glassSunResponse.reflection.toFixed(2)};
          float reflected = reflection.x + reflection.y;
          if (reflected > 0.0 || shade > 0.0 || direct > 0.0) {
            float baseWeight = diffuseColor.a * (1.0 - reflected);
            diffuseColor.a = baseWeight + reflected;
            vec3 base = sRGBTransferOETF(vec4(outgoingLight, 1.0)).rgb;
            base *= 1.0 - shade * ${glassSunResponse.shade};
            base = windowMoonlit ? addMoonlight(base, vec3(1.0), direct * ${glassSunResponse.scatter})
              : mix(base, windowSunTint, direct * ${glassSunResponse.scatter});
            vec3 color = (base * baseWeight + glassWindowTint * reflection.x + reflectedLamps)
              / max(diffuseColor.a, .0001);
            outgoingLight = sRGBTransferEOTF(vec4(color, 1.0)).rgb;
          }
        }
        #include <opaque_fragment>
      `);
    }
    if (cupOptics) shadeCupRefraction(shader, cupRefraction, cupOptics);
    let output = surface;
    if (marksModels) {
      shader.uniforms.outlinedSlot = outlinedSlot;
      shader.vertexShader = 'attribute float outlineSlot;\nvarying float vOutlineSlot;\n'
        + shader.vertexShader.replace('#include <begin_vertex>', '#include <begin_vertex>\nvOutlineSlot = outlineSlot;');
      shader.fragmentShader = 'uniform float outlinedSlot;\nvarying float vOutlineSlot;\n' + shader.fragmentShader;
      // Preserve the lit surface normal and use alpha to identify the selected pixels.
      const modelAlpha = tabletopPaper ? selectedTabletopPaperAlpha.toFixed(3) : '.52';
      const modelMarker = receivesSun ? 'vec4(normal * .5 + .5, ' + modelAlpha + ')' : guestMarker;
      output = 'outlinedSlot > 0.0 && abs(vOutlineSlot - outlinedSlot) < .25 ? ' + modelMarker + ' : ' + surface;
    }
    shader.fragmentShader = 'layout(location = 1) out highp vec4 sunSurface;\nlayout(location = 2) out highp vec4 streetEmission;\n' + shader.fragmentShader.replace(
      '#include <dithering_fragment>', '#include <dithering_fragment>\nsunSurface = ' + output + ';\nstreetEmission = vec4(gl_FragColor.rgb * ' + emission.toFixed(2) + ', gl_FragColor.a);'
    );
  };
  material.customProgramCacheKey = () => surface + (riverShadows ? '/river-shadow' : '') + (dayNight ? '/day-night' : '')
    + (asphalt ? '/wet-asphalt' : '') + (puddle ? '/puddle' : '') + '/street-glass-' + (streetGlass ?? '') + '/emission-' + emission
    + (marksModels ? '/model-outline' : '') + (cafeContact ? '/cafe-contact' : '')
    + (glassReflection ? '/glass-reflection-' + glassReflection : '')
    + (cupOptics ? '/cup-refraction' : '')
    + (glassFresnel ? '/glass-' + glassFresnel.base + '/' + glassFresnel.edge + '/' + (glassFresnel.power ?? 5) : '');
  material.needsUpdate = true;
}

const vertexShader = `
  varying vec2 vUv;

  void main() {
    vUv = uv;
    gl_Position = vec4(position.xy, 0.0, 1.0);
  }
`;

const fragmentShader = `
  uniform sampler2D frameColor;
  uniform sampler2D frameDepth;
  uniform sampler2D frameSurface;
  uniform sampler2D sunOcclusion;
  uniform float cafeContactStrength;
  uniform vec2 texel;
  uniform vec4 selectionBounds;
  uniform vec3 strokeColor;
  uniform vec3 lightGrade;
  uniform vec3 roomOrigin;
  uniform vec3 roomSpan;
  uniform vec3 insideFill;
  uniform vec3 lightningTint;
  uniform vec2 cameraScale;
  uniform vec2 cameraOffset;
  uniform vec2 sunShadowSize;
  uniform mat4 cameraWorld;
  uniform mat4 sunShadowMatrix;
  uniform float windowShadowBias;
  uniform bool windowOcclusion;
  uniform float lampStrength;
  uniform float insideExposure;
  uniform float flash;
  uniform float exteriorInfluence;
  uniform float exteriorLift;
  uniform float paletteStep;
  uniform float nearPlane;
  uniform float farPlane;
  uniform float edgeStart;
  uniform float edgeSpan;
  uniform float edgeStrength;
  uniform float riverLevel;
  uniform bool perspective;
  uniform bool hasClouds;
  uniform bool hasStreet;
  varying vec2 vUv;

  #include <packing>
  ${streetSunlightShader}
  ${roomFloorShadowShader}
  ${cafeCounterShadowShader}
  ${displayBounceShader}
  ${displayDaylightShader}
  ${windowLightShader}
  ${tabletopShadowShader}
  ${cafeLampLightShader}

  float worldDepth(vec2 loc) {
    float value = texture2D(frameDepth, loc).r;
    if (value >= .999998) return farPlane + 20.0;
    if (!perspective) return mix(nearPlane, farPlane, value);
    return nearPlane * farPlane / (farPlane - value * (farPlane - nearPlane));
  }

  vec3 displayColor(vec3 linearColor) {
    vec3 lo = 12.92 * linearColor;
    vec3 hi = 1.055 * pow(linearColor, vec3(1.0 / 2.4)) - 0.055;
    return mix(lo, hi, step(vec3(0.0031308), linearColor));
  }

  ${counterReflectionShader}

  float shadowVisibility(vec2 pixel, float receiver) {
    float blocker = unpackRGBAToDepth(texture2D(sunOcclusion, (pixel + .5) / sunShadowSize));
    return step(receiver, blocker);
  }

  float sunVisibility(vec3 position, vec3 normal, float incidence) {
    if (!windowOcclusion) return 1.0;
    vec4 lightPoint = sunShadowMatrix * vec4(position, 1.0);
    vec3 coord = lightPoint.xyz / lightPoint.w;
    if (any(lessThan(coord, vec3(0.0))) || any(greaterThan(coord, vec3(1.0)))) return 1.0;
    vec2 pixel = clamp(coord.xy * sunShadowSize - .5, vec2(0.0), sunShadowSize - 1.0);
    vec2 low = floor(pixel);
    vec2 high = min(low + 1.0, sunShadowSize - 1.0);
    vec2 ratio = pixel - low;
    vec3 right = vec3(sunShadowMatrix[0].x, sunShadowMatrix[1].x, sunShadowMatrix[2].x);
    vec3 up = vec3(sunShadowMatrix[0].y, sunShadowMatrix[1].y, sunShadowMatrix[2].y);
    vec3 depthAxis = vec3(sunShadowMatrix[0].z, sunShadowMatrix[1].z, sunShadowMatrix[2].z);
    vec2 slope = vec2(dot(right, normal), dot(up, normal)) / max(vec2(dot(right, right), dot(up, up)), vec2(.000001));
    slope *= length(depthAxis) / (sunShadowSize * max(incidence, ${minShadowIncidence}));
    vec2 firstDepth = (low - pixel) * slope;
    vec2 lastDepth = (high - pixel) * slope;
    float receiver = coord.z - windowShadowBias;
    float lower = mix(shadowVisibility(low, receiver + firstDepth.x + firstDepth.y),
      shadowVisibility(vec2(high.x, low.y), receiver + lastDepth.x + firstDepth.y), ratio.x);
    float upper = mix(shadowVisibility(vec2(low.x, high.y), receiver + firstDepth.x + lastDepth.y),
      shadowVisibility(high, receiver + lastDepth.x + lastDepth.y), ratio.x);
    return mix(lower, upper, ratio.y);
  }

  vec3 applyWindowSunlight(vec3 rgb, vec3 albedo, vec3 position, vec4 surface) {
    if (windowSunAmount <= 0.0 || surface.a < .5) return rgb;
    vec3 normal = normalize(mat3(cameraWorld) * (surface.xyz * 2.0 - 1.0));
    float incidence = dot(normal, windowSunDirection);
    if (incidence <= ${minSunIncidence}) return rgb;
    float facing = min(1.0, incidence / max(${minFloorIncidence}, windowSunDirection.y));
    vec2 light = sampleWindowLight(position);
    if (light.x <= 0.0 && light.y <= 0.0) return rgb;
    light *= facing * sunVisibility(position, normal, incidence);
    if (windowMoonlit) return addMoonlight(rgb, albedo, light.x);
    return mix(rgb * (1.0 - light.y), windowSunTint, light.x);
  }

  vec3 lightGlassFoot(vec3 rgb) {
    float peak = max(rgb.r, max(rgb.g, rgb.b));
    float lift = ${glassFootLighting.lift} * max(0.0, ${glassFootLighting.ambient} - peak);
    float bright = clamp((peak - .53) / .47, 0.0, 1.0);
    return rgb * (1.0 - ${glassFootLighting.brightShade} * bright * bright)
      + lift * vec3(${glassFootLighting.tint.map(value => value.toFixed(2)).join(', ')});
  }

  vec3 applyRoomLighting(vec3 rgb, float depth, vec3 normal, out float inkExposure, out vec3 position) {
    vec2 ray = (vUv * 2.0 - 1.0 - cameraOffset) * cameraScale;
    if (perspective) ray *= depth;
    position = (cameraWorld * vec4(ray, -depth, 1.0)).xyz;
    rgb = reflectCounter(rgb, position);
    vec3 roomPoint = (position - roomOrigin) / roomSpan;
    if (any(lessThan(roomPoint, vec3(0.0))) || any(greaterThan(roomPoint, vec3(1.0)))) {
      inkExposure = 1.0;
      vec3 graded = rgb * lightGrade;
      if (roomPoint.z > 1.0) graded += exteriorLift * rgb * (vec3(1.0) - rgb);
      return graded;
    }
    float reach = cafeDaylightStrength >= 0.0 ? windowDaylightReach(position) : 1.0;
    if (cafeDaylightStrength > 0.0) reach *= sampleCafeWindowSky(position, normal);
    vec3 interiorGrade = mix(vec3(1.0), lightGrade, exteriorInfluence * mix(.30, 1.0, reach));
    float albedo = .34 + .66 * max(rgb.r, max(rgb.g, rgb.b));
    vec4 reflectedLamp = vec4(0.0);
    vec4 flux = vec4(0.0);
    vec3 specular;
    if (lampStrength > 0.0) {
      flux = sampleCafeLampLight(position, normal, true, reflectedLamp, vec3(0.0), specular) * lampStrength;
      reflectedLamp *= lampStrength;
    }
    float intensity = flux.a;
    float excess = max(0.0, intensity - ${lampHighlights.knee});
    float softened = min(intensity, ${lampHighlights.knee})
      + ${lampHighlights.headroom} * excess / (${lampHighlights.headroom} + excess);
    vec3 directLight = flux.rgb * (softened / max(.0001, intensity));
    float ambientExposure = cafeDaylightStrength >= 0.0
      ? 1.0 - (1.0 - localCafeDaylight(reach)) * (1.0 - .88 * flash) : insideExposure;
    float exposure = 1.0 - (1.0 - ambientExposure) * exp(-${lampBounce.exposure} * reflectedLamp.a);
    float bounce = flash * mix(${lightningBounce.minimum}, 1.0, roomPoint.z * roomPoint.z);
    inkExposure = .12 + .88 * exposure;
    return (rgb * interiorGrade + albedo * insideFill) * exposure
      + albedo * (directLight + reflectedLamp.rgb * ${lampBounce.color} + lightningTint * bounce);
  }

  ${streetLightEffectsShader}
  ${cafeDaylightShader}
  ${cafeWindowSkyShader}

  float cloudMask(vec4 surface) {
    return step(.98, min(surface.g, surface.b));
  }

  bool selectedPixel(vec2 uv) {
    vec4 surface = texture2D(frameSurface, uv);
    return (surface.r > .5 && surface.a < .5) || (surface.a > .51 && surface.a < .53);
  }

  bool selectionNeighbor(vec2 uv, float limit) {
    return selectedPixel(uv) && worldDepth(uv) <= limit;
  }

  bool selectionOutline() {
    if (any(lessThan(vUv, selectionBounds.xy)) || any(greaterThan(vUv, selectionBounds.zw)) || selectedPixel(vUv)) return false;
    vec2 across = vec2(texel.x, 0.0);
    vec2 vertical = vec2(0.0, texel.y);
    // Keep foreground furniture in front of the outline in both camera projections.
    float depth = worldDepth(vUv);
    float limit = depth + 2.0 * cameraScale.y * texel.y * (perspective ? depth : 1.0);
    return selectionNeighbor(vUv - across, limit) || selectionNeighbor(vUv + across, limit)
      || selectionNeighbor(vUv - vertical, limit) || selectionNeighbor(vUv + vertical, limit);
  }

  void main() {
    if (selectionOutline()) {
      gl_FragColor = vec4(1.0);
      return;
    }
    vec4 source = texture2D(frameColor, vUv);
    if (source.a < .002) {
      gl_FragColor = vec4(0.0);
      return;
    }

    vec3 rgb = displayColor(clamp(source.rgb / source.a, 0.0, 1.0));
    if (hasClouds) {
      vec4 surface = texture2D(frameSurface, vUv);
      if (cloudMask(surface) > .5) {
        vec2 across = vec2(texel.x, 0.0);
        vec2 vertical = vec2(0.0, texel.y);
        float neighbors = min(min(cloudMask(texture2D(frameSurface, vUv - across)), cloudMask(texture2D(frameSurface, vUv + across))),
          min(cloudMask(texture2D(frameSurface, vUv - vertical)), cloudMask(texture2D(frameSurface, vUv + vertical))));
        rgb *= mix(vec3(1.0), vec3(${cloudInk.color.join(', ')}), (1.0 - neighbors) * surface.r * ${cloudInk.strength});
        gl_FragColor = vec4(rgb, source.a);
        return;
      }
    }
    float center = worldDepth(vUv);
    if (center <= farPlane) {
      float left = worldDepth(vUv - vec2(texel.x, 0.0));
      float right = worldDepth(vUv + vec2(texel.x, 0.0));
      float down = worldDepth(vUv - vec2(0.0, texel.y));
      float up = worldDepth(vUv + vec2(0.0, texel.y));
      vec4 surface = texture2D(frameSurface, vUv);
      bool smoothProp = abs(surface.a - ${smoothPropContourAlpha}) < .003;
      bool tabletopPaper = abs(surface.a - ${tabletopPaperAlpha}) < .003 || abs(surface.a - ${selectedTabletopPaperAlpha}) < .002;
      bool propContour = tabletopPaper || smoothProp || abs(surface.a - ${propContourAlpha}) < .003;
      bool smoothLighting = smoothProp || abs(surface.a - ${smoothLightingAlpha}) < .004;
      float inkExposure;
      vec3 position;
      bool glassFoot = surface.a > .95 && surface.r < .04 && surface.g < .04 && abs(surface.b - .75) < .035;
      vec3 normal = surface.a > .5 && !glassFoot ? normalize(mat3(cameraWorld) * (surface.xyz * 2.0 - 1.0)) : vec3(0.0);
      vec3 baseColor = rgb;
      rgb = applyRoomLighting(rgb, center, normal, inkExposure, position);
      float bend = max(left + right, up + down) - 2.0 * center;
      bool street = perspective && hasStreet && position.z >= ${streetInkBand.frontZ.toFixed(2)}
        && position.y >= ${streetInkBand.bottom} && position.y <= ${streetInkBand.top};
      if (street || (position.y >= riverLevel - ${riverInkBand.below} && position.y <= riverLevel + ${riverInkBand.above})) {
        bend = (2.0 / center - min(1.0 / left + 1.0 / right, 1.0 / up + 1.0 / down)) * center * center;
      }
      float threshold = (propContour ? ${propContourStyle.start} : edgeStart) + (perspective ? center * .0028 : 0.0);
      float span = propContour ? ${propContourStyle.span} : edgeSpan;
      float ink = smoothstep(threshold, threshold + span, bend) * edgeStrength;
      float colorStep = smoothLighting ? 1.0 / 255.0 : paletteStep;
      rgb = clamp(floor(rgb / colorStep + 0.5) * colorStep, 0.0, 1.0);
      rgb = applyStreetSunlight(rgb, position);
      rgb += streetLightBloom(center) + streetAtmosphere(position);
      rgb = applyRoomFloorShadow(rgb, position, cafeContactStrength);
      if (hasCafeDisplayLight && surface.a > .5 && !glassFoot) {
        float bounce = sampleCafeDisplayLight(position, normal);
        rgb += bounce * vec3(${displayBounceTint.map(channel => channel.toFixed(2)).join(', ')}) * (.22 + .78 * baseColor);
      }
      if (!glassFoot) rgb = applyWindowSunlight(rgb, baseColor, position, surface);
      rgb = applyCafeCounterShadow(rgb, position, cafeContactStrength);
      if (glassFoot) rgb = lightGlassFoot(rgb);
      else if (!tabletopPaper) rgb = applyTabletopShadow(rgb, position);
      if (surface.a > .98) {
        // Ignore small normal-length errors from the 8-bit render target.
        float shade = max(0.0, .993 - length(surface.xyz * 2.0 - 1.0)) * cafeContactStrength;
        rgb *= vec3(1.0) - shade * vec3(${ceramicShadowTint.map(value => value.toFixed(2)).join(', ')});
      }
      rgb = mix(rgb, strokeColor * inkExposure, ink);
    }
    vec4 avatar = texture2D(frameSurface, vUv);
    if (abs(avatar.a - .125) < .012 && avatar.b > .98) {
      rgb = min(vec3(1.0), rgb + vec3(${avatarDisplayTint.join(', ')}) * avatar.g);
    }
    gl_FragColor = vec4(rgb, source.a);
  }
`;

export class WebGLPixelRenderer {
  static create(canvas) {
    const attributes = {
      antialias: false, alpha: true, premultipliedAlpha: false, powerPreference: 'high-performance'
    };
    if (typeof OffscreenCanvas === 'function' && typeof OffscreenCanvas.prototype.transferToImageBitmap === 'function') {
      const frame = new OffscreenCanvas(1, 1);
      const context = frame.getContext('webgl2', attributes);
      if (context) {
        const display = canvas.getContext('bitmaprenderer');
        if (display) return new WebGLPixelRenderer(context, attributes, display);
        context.getExtension('WEBGL_lose_context')?.loseContext();
      }
    }
    const context = canvas.getContext('webgl2', attributes);
    return context ? new WebGLPixelRenderer(context, attributes) : null;
  }

  constructor(context, attributes, display = null) {
    const { canvas } = context;
    this.context = context;
    this.display = display;
    this.renderer = new THREE.WebGLRenderer({ canvas, context, ...attributes });
    this.renderer.setClearColor(0x000000, 0);
    this.renderer.outputColorSpace = THREE.SRGBColorSpace;
    this.shadowMap.enabled = true;
    this.shadowMap.type = THREE.PCFShadowMap;
    this.shadowMap.autoUpdate = false;
    context.disable(context.DITHER);
    canvas.addEventListener('webglcontextrestored', () => {
      this.renderer.setClearColor(0x000000, 0);
      context.disable(context.DITHER);
      this.riverMirror?.resize(this.target.width, this.target.height);
      this.counterMirror?.resize(this.target.width, this.target.height);
      this.streetReflection.resize(this.target.width, this.target.height);
    });

    this.surfaceMaterials = new WeakMap();
    this.cafeLightingUniforms = { cafeWindowOnly: { value: false }, cafeAmbientScale: { value: 1 } };
    this.sceneAmbient = 1;
    this.glassLights = { glassLight: { value: [0, 0] },
      glassProfiles: { value: glassLampProfiles(defaultCafeLampAppearance).map(profile => new THREE.Vector4(...profile)) } };
    this.selectionCenter = new THREE.Vector3();
    this.outlinedSlot = { value: 0 };
    this.target = new THREE.WebGLRenderTarget(1, 1, {
      minFilter: THREE.NearestFilter, magFilter: THREE.NearestFilter,
      stencilBuffer: false, colorSpace: THREE.LinearSRGBColorSpace, count: 3
    });
    this.cupRefraction = createCupRefraction(this.target);
    this.target.depthTexture = new THREE.DepthTexture(1, 1, THREE.UnsignedIntType);
    this.target.depthTexture.magFilter = THREE.NearestFilter;
    this.target.depthTexture.minFilter = THREE.NearestFilter;
    this.displaySpillPass = createDisplaySpillPass({ value: this.target.depthTexture });

    this.streetReflection = createStreetReflection();
    this.streetLightEffects = createStreetLightEffects(this.target.textures[2]);
    this.streetGlassUniforms = createStreetGlassUniforms();
    this.streetDrawRanges = new StaticDrawRanges();
    this.displayGlows = [];

    const ink = inkStyle.color.map(channel => channel / 255);
    const cafeLampTextures = createCafeLampTextures();
    this.daylightStrength = 1;
    this.roomDaylight = 1;
    this.contactDaylight = 1;
    this.sunTransmission = 1;
    this.flash = 0;
    this.lampAppearance = defaultCafeLampAppearance;
    this.lampLevel = defaultCafeLampAppearance.peak;
    this.contactLampLevel = 0;
    this.uniforms = {
      ...this.streetLightEffects.uniforms,
      frameColor: { value: this.target.texture },
      frameDepth: { value: this.target.depthTexture },
      frameSurface: { value: this.target.textures[1] },
      hasCafeDisplayLight: { value: false },
      cafeDisplayEmitter: { value: new THREE.Vector4() },
      cafeDisplayRearEmitter: { value: new THREE.Vector3() },
      cafeDisplayOcclusion: { value: null },
      cafeDisplayDaylight: { value: 0 },
      roomFloorShadow: { value: null },
      hasRoomFloorShadow: { value: false },
      roomFloorBounds: { value: new THREE.Vector4() },
      roomFloorFront: { value: 0 },
      cafeContactStrength: { value: 1 },
      cafeCounterShadow: { value: null },
      hasCafeCounterShadow: { value: false },
      tabletopShadowMap: { value: null },
      tabletopShadowCount: { value: 0 },
      tabletopShadowBounds: { value: Array.from({ length: tabletopShadowLimit }, () => new THREE.Vector4()) },
      tabletopShadowY: { value: new Float32Array(tabletopShadowLimit) },
      counterMirrorMap: { value: null },
      counterMirrorProjection: { value: new THREE.Matrix4() },
      counterMirrorTexel: { value: new THREE.Vector2(1, 1) },
      hasCounterMirror: { value: false },
      streetShadowDepth: { value: null },
      streetNearShadow: { value: new THREE.Matrix4() },
      streetFarShadow: { value: new THREE.Matrix4() },
      streetLightDirection: { value: new THREE.Vector3() },
      streetLightAmount: { value: 0 },
      sunOcclusion: { value: null },
      sunShadowMatrix: { value: new THREE.Matrix4() },
      sunShadowSize: { value: new THREE.Vector2(1, 1) },
      windowMin: { value: new THREE.Vector3() },
      windowMax: { value: new THREE.Vector3() },
      windowSunTint: { value: new THREE.Vector3() },
      windowSunDirection: { value: new THREE.Vector3() },
      windowSlope: { value: new THREE.Vector2() },
      windowOutline: { value: new THREE.Vector4() },
      windowPanes: { value: Array.from({ length: sunPaneLimit }, () => new THREE.Vector4()) },
      windowPaneCount: { value: 0 },
      windowBlockers: { value: Array.from({ length: sunBlockerLimit }, () => new THREE.Vector4()) },
      windowBlockerSides: { value: Array.from({ length: sunBlockerLimit }, () => new THREE.Vector3()) },
      windowBlockerCount: { value: 0 },
      windowDepth: { value: 0 },
      windowSpread: { value: 0 },
      windowMoonlit: { value: false },
      windowFeather: { value: new THREE.Vector4() },
      windowFrameShade: { value: 0 },
      windowSunAmount: { value: 0 },
      windowShadowBias: { value: 0 },
      windowOcclusion: { value: false },
      hasCafeLampOcclusion: { value: false },
      cafeLampOcclusionMap: { value: null },
      cafeLampProjection: { value: null },
      texel: { value: new THREE.Vector2(1, 1) },
      selectionBounds: { value: new THREE.Vector4(1, 1, 0, 0) },
      strokeColor: { value: new THREE.Vector3(...ink) },
      lightGrade: { value: new THREE.Vector3(1, 1, 1) },
      exteriorLift: { value: 0 },
      roomOrigin: { value: new THREE.Vector3(...worldLampBounds.origin) },
      roomSpan: { value: new THREE.Vector3(...worldLampBounds.span) },
      insideFill: { value: new THREE.Vector3(...trackLightColor.fill) },
      cafeLampGeometry: { value: cafeLampTextures.geometry },
      cafeLampCells: { value: cafeLampTextures.cells },
      cafeLampCellBand: { value: 1 },
      activeCafeLamps: { value: activeCafeLampMask(defaultCafeLampAppearance) },
      lampProfiles: { value: defaultCafeLampAppearance.profiles.map(profile => new THREE.Vector4(...profile)) },
      lampSpreadProfiles: { value: defaultCafeLampAppearance.spreadProfiles.map(profile => new THREE.Vector4(...profile)) },
      lightningTint: { value: new THREE.Vector3(...lightningBounce.tint) },
      exteriorInfluence: { value: trackLightColor.exteriorInfluence },
      cameraScale: { value: new THREE.Vector2(1, 1) },
      cameraOffset: { value: new THREE.Vector2() },
      cameraWorld: { value: new THREE.Matrix4() },
      lampStrength: { value: 1 },
      insideExposure: { value: 1 },
      cafeDaylightStrength: { value: -1 },
      hasCafeWindowSky: { value: false },
      cafeWindowSkyAtlas: { value: null },
      flash: { value: 0 },
      paletteStep: { value: inkStyle.paletteStep / 255 },
      hasClouds: { value: false },
      hasStreet: { value: false },
      nearPlane: { value: 0.1 },
      farPlane: { value: 100 },
      edgeStart: { value: inkStyle.iso.start },
      edgeSpan: { value: inkStyle.span },
      edgeStrength: { value: inkStyle.iso.strength },
      riverLevel: { value: 1e6 },
      perspective: { value: false }
    };
    for (const name of windowLightUniforms) this.glassLights[name] = this.uniforms[name];
    for (const name of ['hasCafeLampOcclusion', 'cafeLampOcclusionMap', 'cafeLampProjection', 'cafeLampGeometry', 'cafeLampCells',
      'cafeLampCellBand', 'activeCafeLamps']) {
      this.glassLights[name] = this.uniforms[name];
    }
    const material = new THREE.ShaderMaterial({
      uniforms: this.uniforms, vertexShader, fragmentShader, depthTest: false,
      depthWrite: false, blending: THREE.NoBlending, toneMapped: false
    });
    const quad = new THREE.Mesh(new THREE.PlaneGeometry(2, 2), material);
    quad.frustumCulled = false;
    this.output = new THREE.Scene();
    this.output.add(quad);
    this.screen = new THREE.Camera();
  }

  get shadowMap() { return this.renderer.shadowMap; }

  setSize(width, height) {
    const { canvas } = this.context;
    if (canvas.width === width && canvas.height === height && this.target.width === width && this.target.height === height) return;
    this.renderer.setSize(width, height, false);
    this.target.setSize(width, height);
    this.riverMirror?.resize(width, height);
    this.counterMirror?.resize(width, height);
    this.streetReflection.resize(width, height);
    this.uniforms.texel.value.set(1 / width, 1 / height);
  }

  setLight(look, sunlight = null, sunShadow = null) {
    this.counterMirror?.invalidate();
    this.cafeLightingUniforms.cafeWindowOnly.value = Boolean(look.cafeWindowOnly);
    this.sceneAmbient = look.ambient;
    this.uniforms.lightGrade.value.set(...look.grade);
    this.exteriorLift = look.exteriorLift;
    this.daylightStrength = look.strength;
    this.roomDaylight = look.interiorDaylight;
    this.contactDaylight = look.contactDaylight ?? look.interiorDaylight;
    this.sunShadow = sunlight ? sunShadow : null;
    this.windowLight = sunlight;
    this.uniforms.windowMoonlit.value = Boolean(sunlight?.moonlit);
    const blockers = sunlight?.blockers ?? [];
    this.uniforms.windowBlockerCount.value = blockers.length;
    this.setSunTransmission(1);
    if (!sunlight) return;
    this.uniforms.windowMin.value.set(...sunlight.min);
    this.uniforms.windowMax.value.set(...sunlight.max);
    this.uniforms.windowSunTint.value.set(...sunlight.color);
    this.uniforms.windowSunDirection.value.set(...sunlight.direction);
    this.uniforms.windowDepth.value = sunlight.z;
    this.uniforms.windowSpread.value = sunlight.spread;
    const feather = sunlight.feather ?? sunFeather;
    this.uniforms.windowFeather.value.set(feather.near, feather.limit, feather.spillWidth, feather.spillStrength);
    this.uniforms.windowFrameShade.value = feather.frameShade;
    this.uniforms.windowSlope.value.set(...sunlight.slope);
    this.uniforms.windowOutline.value.set(...sunlight.outline);
    this.uniforms.windowPaneCount.value = sunlight.panes.length;
    for (const [i, pane] of sunlight.panes.entries()) this.uniforms.windowPanes.value[i].set(...pane);
    for (const [i, { bounds, side }] of blockers.entries()) {
      this.uniforms.windowBlockers.value[i].set(...bounds);
      this.uniforms.windowBlockerSides.value[i].set(...side);
    }
    if (sunShadow) {
      this.uniforms.windowShadowBias.value = sunlightShadowBias / (sunShadow.camera.far - sunShadow.camera.near);
    }
  }

  setSunTransmission(value, moonTransmission = 1) {
    this.sunTransmission = value;
    this.uniforms.exteriorLift.value = this.exteriorLift * (.60 + .40 * value);
    this.uniforms.windowSunAmount.value = (this.windowLight?.amount ?? 0) * (this.windowLight?.moonlit ? moonTransmission : value);
  }

  setFlash(strength) {
    if (this.flash !== strength) this.counterMirror?.invalidate();
    this.flash = strength;
    this.uniforms.flash.value = strength;
  }

  setLampAppearance(appearance, cafeLampField, contactLevel) {
    this.contactLampLevel = contactLevel;
    this.lampLevel = cafeLampField ? appearance.peak : 0;
    if (this.lampAppearance === appearance) return;
    this.lampAppearance = appearance;
    this.uniforms.cafeLampCellBand.value = Number(appearance.peak <= defaultCafeLampAppearance.peak);
    this.uniforms.activeCafeLamps.value = activeCafeLampMask(appearance);
    appearance.profiles.forEach((profile, i) => this.uniforms.lampProfiles.value[i].set(...profile));
    appearance.spreadProfiles.forEach((profile, i) => this.uniforms.lampSpreadProfiles.value[i].set(...profile));
    glassLampProfiles(appearance).forEach((profile, i) => this.glassLights.glassProfiles.value[i].set(...profile));
  }

  setSelectionBounds(mesh, camera, projection, padding = 0) {
    const bounds = this.uniforms.selectionBounds.value;
    if (!mesh) {
      bounds.set(1, 1, 0, 0);
      return;
    }
    const { geometry } = mesh;
    if (!geometry.boundingSphere) geometry.computeBoundingSphere();
    mesh.updateWorldMatrix(true, false);
    const sphere = geometry.boundingSphere;
    const point = this.selectionCenter.copy(sphere.center).applyMatrix4(mesh.matrixWorld).applyMatrix4(camera.matrixWorldInverse);
    const radius = sphere.radius * mesh.matrixWorld.getMaxScaleOnAxis() + padding;
    const scale = camera.isPerspectiveCamera ? 1 / Math.max(camera.near, -point.z - radius) : 1;
    point.applyMatrix4(camera.projectionMatrix);
    const texel = this.uniforms.texel.value;
    const halfWidth = .5 * projection[0] * radius * scale + texel.x;
    const halfHeight = .5 * projection[5] * radius * scale + texel.y;
    const x = (point.x + 1) / 2;
    const y = (point.y + 1) / 2;
    bounds.set(x - halfWidth, y - halfHeight, x + halfWidth, y + halfHeight);
  }

  prepareSurface(object, selected) {
    const { material } = object;
    const shadows = material.riverShadows ?? null;
    const previous = this.surfaceMaterials.get(material);
    if (previous?.shadows === shadows && previous.selected === selected) return;
    writeSurfaceNormal(material, selected, this.outlinedSlot, this.uniforms.cafeContactStrength, this.cafeLightingUniforms, this.glassLights,
      this.streetReflection.uniforms, this.streetGlassUniforms, this.cupRefraction);
    this.surfaceMaterials.set(material, { shadows, selected });
  }

  async prepareTableProp(scene, camera, { prop, replacing }, signal) {
    const { renderer, context } = this;
    const { model } = prop;
    const nextFrame = () => new Promise(resolve => requestAnimationFrame(resolve));
    const cancelled = () => signal?.aborted || context.isContextLost() || !model.parent;
    await nextFrame();
    if (cancelled()) return;

    const textures = new Set();
    model.traverse(object => {
      if (!object.isMesh) return;
      this.prepareSurface(object, false);
      if (object.material.map) textures.add(object.material.map);
    });
    for (const texture of textures) {
      if (cancelled()) return;
      renderer.initTexture(texture);
      await nextFrame();
    }
    if (cancelled()) return;

    // Link the programs with the same framebuffer and lights as the equipped model.
    const target = renderer.getRenderTarget();
    const wasVisible = model.visible;
    const replacedVisibility = replacing?.visible;
    model.visible = true;
    if (replacing) replacing.visible = false;
    let prepared;
    try {
      renderer.setRenderTarget(this.target);
      prepared = renderer.compileAsync(scene, camera);
    } finally {
      renderer.setRenderTarget(target);
      model.visible = wasVisible;
      if (replacing) replacing.visible = replacedVisibility;
    }
    await prepared;
  }

  render(scene, camera, outlined, modelOutline) {
    if (this.context.isContextLost()) return;
    glassLightLevels(this.glassLights.glassLight.value, this.roomDaylight, this.sunTransmission, this.lampAppearance, this.flash);
    const first = !!camera.isPerspectiveCamera;
    const preset = first ? inkStyle.first : inkStyle.iso;
    this.uniforms.perspective.value = first;
    this.uniforms.edgeStart.value = preset.start;
    this.uniforms.edgeStrength.value = preset.strength;
    this.uniforms.nearPlane.value = camera.near;
    this.uniforms.farPlane.value = camera.far;
    const projection = camera.projectionMatrix.elements;
    this.uniforms.cameraScale.value.set(1 / projection[0], 1 / projection[5]);
    this.uniforms.cameraOffset.value.set(first ? 0 : projection[12], first ? 0 : projection[13]);
    this.outlinedSlot.value = modelOutline?.slot ?? 0;
    this.setSelectionBounds(outlined ?? modelOutline?.bounds, camera, projection, modelOutline ? .24 : 0);
    const cafe = this.cafeLightingUniforms.cafeWindowOnly.value;
    const flashFill = .37 * this.flash;
    this.cafeLightingUniforms.cafeAmbientScale.value = (cafeBaseAmbient + flashFill) / Math.max(.01, this.sceneAmbient + flashFill);
    this.uniforms.lampStrength.value = lampGain(cafe ? cafeLampReferenceDaylight : this.daylightStrength) * this.lampLevel;
    this.uniforms.insideExposure.value = roomExposure(this.roomDaylight, this.flash);
    this.uniforms.cafeDaylightStrength.value = cafe ? windowDaylightStrength(this.roomDaylight, this.sunTransmission) : -1;
    this.uniforms.cafeDisplayDaylight.value = this.glassLights.glassLight.value[0];
    this.uniforms.cafeContactStrength.value = cafeContactShadowStrength(this.contactDaylight, this.contactLampLevel, this.flash);
    const tableShadows = scene.tabletopShadows;
    const regions = tableShadows?.regions ?? [];
    this.uniforms.tabletopShadowCount.value = regions.length;
    if (regions.length) {
      this.uniforms.tabletopShadowMap.value = tableShadows.texture;
      for (const [i, { x, y, z, width, depth }] of regions.entries()) {
        this.uniforms.tabletopShadowBounds.value[i].set(x, z, width, depth);
        this.uniforms.tabletopShadowY.value[i] = y;
      }
    }
    let water;
    let hasClouds = false;
    let hasStreet = false;
    let streetSunlight;
    let streetOptics;
    this.displayGlows.length = 0;
    let roomFloorShadow;
    let cafeWindowSky;
    let cafeCounterShadows;
    let cafeDisplayBounce;
    let cafeLampOcclusion;
    const refractiveMeshes = [];
    scene.traverseVisible(object => {
      if (first && object.riverMirror) water = object;
      if (first && object.streetSunlight) streetSunlight = object.streetSunlight;
      if (first && object.streetOptics) streetOptics = object.streetOptics;
      if (object.roomFloorShadow) roomFloorShadow = object.roomFloorShadow;
      if (cafe && object.cafeWindowSky) cafeWindowSky = object.cafeWindowSky;
      if (object.cafeCounterShadows) cafeCounterShadows = object.cafeCounterShadows;
      if (object.cafeDisplayBounce) cafeDisplayBounce = object.cafeDisplayBounce;
      if (object.cafeLampOcclusion) cafeLampOcclusion = object.cafeLampOcclusion;
      if (!object.isMesh) return;
      const { material } = object;
      if (material.userData.displaySpill) this.displayGlows.push(object);
      if (material.cloudOutline) hasClouds = true;
      if (material.userData.streetSurface) hasStreet = true;
      if (material.userData.cupRefraction && material.visible && object.layers.test(camera.layers)) {
        refractiveMeshes.push(object);
      }
      this.prepareSurface(object, object === outlined);
    });
    this.uniforms.hasClouds.value = hasClouds;
    this.uniforms.hasStreet.value = hasStreet;
    this.uniforms.hasRoomFloorShadow.value = Boolean(roomFloorShadow);
    this.uniforms.hasCafeWindowSky.value = Boolean(cafeWindowSky);
    this.uniforms.cafeWindowSkyAtlas.value = cafeWindowSky?.texture ?? null;
    if (roomFloorShadow) {
      const { region, texture } = roomFloorShadow;
      this.uniforms.roomFloorShadow.value = texture;
      this.uniforms.roomFloorBounds.value.set(region.x, region.z, region.width, region.depth);
      this.uniforms.roomFloorFront.value = region.front;
    }
    this.uniforms.hasCafeCounterShadow.value = Boolean(cafeCounterShadows);
    this.uniforms.hasCafeDisplayLight.value = Boolean(cafeDisplayBounce);
    this.uniforms.hasCafeLampOcclusion.value = Boolean(cafeLampOcclusion);
    this.uniforms.cafeLampOcclusionMap.value = cafeLampOcclusion?.texture ?? null;
    this.uniforms.cafeLampProjection.value = cafeLampOcclusion?.projection ?? null;
    if (cafeDisplayBounce) {
      const { front, rear, spread, texture } = cafeDisplayBounce;
      this.uniforms.cafeDisplayEmitter.value.set(front.x, front.y, front.z, spread);
      this.uniforms.cafeDisplayRearEmitter.value.copy(rear);
      this.uniforms.cafeDisplayOcclusion.value = texture;
    }
    this.uniforms.hasCounterMirror.value = false;
    if (cafeCounterShadows) {
      this.uniforms.cafeCounterShadow.value = cafeCounterShadows.texture;
      if (!this.counterMirror) {
        this.counterMirror = createCounterMirror();
        this.counterMirror.resize(this.target.width, this.target.height);
        this.uniforms.counterMirrorMap.value = this.counterMirror.texture;
        this.uniforms.counterMirrorProjection.value = this.counterMirror.projection;
        this.uniforms.counterMirrorTexel.value = this.counterMirror.texel;
      }
      this.uniforms.hasCounterMirror.value = this.counterMirror.update(this.renderer, scene, camera);
    }
    if (streetSunlight) {
      for (const [name, uniform] of Object.entries(streetSunlight.uniforms)) this.uniforms[name].value = uniform.value;
    } else {
      this.uniforms.streetLightAmount.value = 0;
    }
    this.uniforms.riverLevel.value = water?.riverMirror.level ?? 1e6;
    updateStreetGlass(this.streetGlassUniforms, streetOptics?.exterior);
    this.streetLightEffects.update(streetOptics, camera);
    this.streetReflection.update(this.renderer, scene, camera, streetOptics);
    this.renderer.setRenderTarget(this.target);
    if (refractiveMeshes.length) scene.updateMatrixWorld();
    this.cupRefraction.begin(camera, refractiveMeshes);
    try {
      if (water) {
        if (!this.riverMirror) {
          this.riverMirror = createRiverMirror();
          this.riverMirror.resize(this.target.width, this.target.height);
        }
        const fallback = water.riverMirror.fallback.filter(object => object.visible);
        const material = water.material;
        for (const object of fallback) object.visible = false;
        try {
          this.riverMirror.update(this.renderer, camera, water);
          water.material = this.riverMirror.material;
          this.renderer.render(scene, camera);
        } finally {
          water.material = material;
          for (const object of fallback) object.visible = true;
        }
      } else {
        try {
          if (streetOptics) this.streetDrawRanges.apply(streetOptics.staticDraws, camera, {
            keepShadowCasters: this.shadowMap.needsUpdate
          });
          this.renderer.render(scene, camera);
        } finally {
          this.streetDrawRanges.restore();
        }
      }
    } finally {
      this.cupRefraction.end();
    }
    const shadow = this.shadowMap.enabled ? this.sunShadow : null;
    this.uniforms.windowOcclusion.value = Boolean(shadow?.map);
    if (shadow?.map) {
      this.uniforms.sunOcclusion.value = shadow.map.texture;
      this.uniforms.sunShadowMatrix.value.copy(shadow.matrix);
      this.uniforms.sunShadowSize.value.set(shadow.map.width, shadow.map.height);
    }
    this.uniforms.cameraWorld.value.copy(camera.matrixWorld);
    this.renderer.setRenderTarget(null);
    this.renderer.render(this.output, this.screen);
    if (this.displayGlows.length) this.displaySpillPass.render(this.renderer, camera, this.displayGlows);
    if (!this.display || this.context.isContextLost()) return;

    // Publish a complete frame independent of the WebGL drawing buffer. Keep
    // the previous bitmap visible during resize or context loss.
    const frame = this.context.canvas.transferToImageBitmap();
    if (this.context.isContextLost()) {
      frame.close();
      return;
    }
    const { canvas } = this.display;
    if (canvas.width !== frame.width) canvas.width = frame.width;
    if (canvas.height !== frame.height) canvas.height = frame.height;
    this.display.transferFromImageBitmap(frame);
  }
}
