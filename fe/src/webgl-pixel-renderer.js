import * as THREE from './vendor/three.module.min.js';
import { createRiverMirror, reflectHorizontalCamera } from './river-mirror.js';
import { shadeRiverMaterial } from './river-shadows.js';
import { streetSunlightShader } from './street-sunlight.js';
import { asphaltLevel, createStreetReflection, shadeWetAsphalt, streetReflectionLayer } from './street-reflection.js';
import { createStreetLightEffects, streetLightEffectsShader } from './street-light-effects.js';
import { createStreetGlassUniforms, shadeStreetGlass, updateStreetGlass } from './street-glass.js';
import { StaticDrawRanges } from './static-draw-ranges.js';
import { roomFloorShadowShader } from './cafe-floor-shadow.js';
import { cafeCounterShadowShader, counterReflectLevel } from './counter-lighting.js';
import { glassFootLighting, glassLampProfiles, glassLightLevels, glassReflectionShader, glassSunResponse } from './glass-lighting.js';
import { createCupRefraction, shadeCupRefraction } from './cup-refraction.js';
import { tabletopShadowLimit, tabletopShadowShader } from './tabletop-shadows.js';
import { ceramicShadowTint } from './ceramic-shadows.js';
import { avatarDisplayLightShader, avatarDisplayTint } from './props/display-light.js';
import { createDisplaySpillPass } from './props/display-spill-pass.js';
import { counterFinishAlpha, counterReflectionLayer, counterReflectionShader, counterWoodAlpha, createCounterMirror } from './counter-mirror.js';
import { cloudInk, inkStyle, propContourStyle, rearOpeningInk, riverInkBand, streetInkBand } from './pixel-style.js';
import { activeCafeLampMask, cafeContactShadowStrength, cafeLampLightShader, cafeLightVolume, createCafeLampTextures,
  defaultCafeLampAppearance, lampBounce, lampGain, lampHighlights, lampOcclusionShader, lightningBounce, roomExposure, trackLightColor, worldLampBounds } from './cafe-lighting.js';
import { displayBounceShader, displayBounceTint, displayDaylightShader, displayDaylightTint } from './cafe-display-bounce.js';
import { cafeBaseAmbient, cafeDaylightShader, cafeLampReferenceDaylight, windowDaylightStrength } from './cafe-daylight.js';
import { cafeWindowSkyShader } from './cafe-window-occlusion.js';
import { minFloorIncidence, minShadowIncidence, minSunIncidence, moonExposure, sunBlockerLimit, sunFeather, sunlightShadowBias, sunPaneLimit } from './window-sunlight.js';

// Store the continuous-lighting flag alongside the normal in the surface target.
const smoothLightingAlpha = .985;
const uninkedSurfaceAlpha = .886;
const rearOpeningWallAlpha = .911;
const propContourAlpha = .949;
const smoothPropContourAlpha = .961;
const tabletopPaperAlpha = .976;
const selectedTabletopPaperAlpha = .526;

function sceneTarget(width, height) {
  const target = new THREE.WebGLRenderTarget(width, height, {
    minFilter: THREE.NearestFilter, magFilter: THREE.NearestFilter,
    stencilBuffer: false, colorSpace: THREE.LinearSRGBColorSpace, count: 3
  });
  target.depthTexture = new THREE.DepthTexture(width, height, THREE.UnsignedIntType);
  target.depthTexture.magFilter = target.depthTexture.minFilter = THREE.NearestFilter;
  return target;
}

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
  const receivesSun = (litSurface || tabletopPaper) && material.depthWrite && !material.transparent;
  const uninked = material.userData.suppressInk && material.depthWrite;
  const marksModels = material.userData.outlineSlots && material.depthWrite && !material.transparent;
  const ceramicShadow = material.userData.ceramicShadow;
  const displayLight = material.userData.displayLight;
  const counterWood = material.userData.counterWood;
  const guestMarker = 'vec4(1.0, 0.0, 0.0, 0.0)';
  const surfaceAlpha = uninked ? uninkedSurfaceAlpha.toFixed(3)
    : material.userData.counterFinish ? counterFinishAlpha.toFixed(2)
    : counterWood ? counterWoodAlpha.toFixed(3)
    : material.userData.rearOpeningWall ? rearOpeningWallAlpha.toFixed(3)
    : material.userData.streetLeaves ? '.54 + .38 * clamp(vMapUv.y, 0.0, 1.0)'
    : material.userData.streetSurface ? '.97'
    : tabletopPaper ? tabletopPaperAlpha.toFixed(3)
    : material.userData.propContour ? (material.userData.smoothLighting ? smoothPropContourAlpha : propContourAlpha).toFixed(3)
    : material.userData.smoothLighting ? smoothLightingAlpha.toFixed(3) : '1.0';
  const constantSurfaceAlpha = receivesSun && !material.userData.streetLeaves;
  // The ceramic gradient scales the encoded normal. Its direction still receives window light.
  const surfaceNormal = ceramicShadow ? 'normal * (.5 * (1.0 - vCeramicShadow)) + .5'
    : counterWood ? 'nonPerturbedNormal * .5 + .5' : 'normal * .5 + .5';
  // Nonzero red without normal alpha marks visible pixels of the selected guest.
  // Two full components distinguish cloud coverage from any encoded unit normal.
  const independentExposure = material.userData.independentExposure;
  const glassReflection = material.userData.glassReflection;
  const glassFoot = material.userData.glassFoot;
  const transparentGlass = material.transparent && glassReflection && !selected && !displayLight &&
    !independentExposure && !material.cloudOutline;
  const surface = displayLight ? `vec4(${selected ? '1.0' : '0.0'}, avatarLight, 1.0, .125)`
    : selected ? guestMarker
    : independentExposure === 'outlined' ? 'vec4(normal * .5 + .5, .625)'
    : independentExposure ? 'vec4(0.0, 0.0, 0.0, .25)'
    : material.cloudOutline ? 'vec4(gl_FragColor.a, 1.0, 1.0, 1.0)'
    : uninked && !receivesSun ? 'vec4(0.0, 0.0, 1.0, 1.0)'
    : transparentGlass ? 'glassSurface' : glassFoot ? 'vec4(0.0, 0.0, .75, 1.0)'
    : receivesSun ? 'vec4(' + surfaceNormal + ', ' + (constantSurfaceAlpha ? 'surfaceAlpha' : surfaceAlpha) + ')' : 'vec4(0.0)';
  const riverShadows = material.riverShadows;
  const dayNight = material.dayNight;
  const cafeContact = material.userData.cafeContactShadow;
  const glassFresnel = material.userData.glassFresnel;
  const cupOptics = material.userData.cupRefraction;
  const asphalt = material.userData.streetSurface;
  const puddle = material.userData.streetPuddle;
  const streetGlass = material.userData.streetGlass;
  const streetEmission = material.userData.streetEmission ?? 0;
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
      shader.uniforms.glassFresnelShape = { value: glassFresnel ? new THREE.Vector3(
        Number(glassFresnel.base.toFixed(4)), Number(glassFresnel.edge.toFixed(4)), Number((glassFresnel.power ?? 5).toFixed(2))
      ) : new THREE.Vector3(1, 1, 1) };
      shader.fragmentShader = 'uniform vec3 glassFresnelShape;\n' + shader.fragmentShader;
      shader.fragmentShader = shader.fragmentShader.replace('#include <normal_fragment_maps>', `
        #include <normal_fragment_maps>
        vec3 glassEye = isOrthographic ? vec3(0.0, 0.0, 1.0) : normalize(vViewPosition);
        if (glassFresnelShape.x != 1.0 || glassFresnelShape.y != 1.0) {
          float grazing = 1.0 - clamp(dot(normal, glassEye), 0.0, 1.0);
          diffuseColor.a *= mix(glassFresnelShape.x, glassFresnelShape.y, pow(grazing, glassFresnelShape.z));
        }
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
    if (transparentGlass) {
      shader.uniforms.glassSurface = { value: new THREE.Vector4(0, 0, glassFoot ? .75 : 0, glassFoot ? 1 : 0) };
      shader.fragmentShader = 'uniform vec4 glassSurface;\n' + shader.fragmentShader;
    }
    if (constantSurfaceAlpha) {
      shader.uniforms.surfaceAlpha = { value: Number(surfaceAlpha) };
      shader.fragmentShader = 'uniform float surfaceAlpha;\n' + shader.fragmentShader;
    }
    if (marksModels) {
      shader.uniforms.outlinedSlot = outlinedSlot;
      shader.vertexShader = 'attribute float outlineSlot;\nvarying float vOutlineSlot;\n'
        + shader.vertexShader.replace('#include <begin_vertex>', '#include <begin_vertex>\nvOutlineSlot = outlineSlot;');
      shader.fragmentShader = 'uniform float outlinedSlot;\nvarying float vOutlineSlot;\n' + shader.fragmentShader;
      // Preserve the lit surface normal and use alpha to identify the selected pixels.
      const modelAlpha = tabletopPaper ? selectedTabletopPaperAlpha.toFixed(3) : '.52';
      const modelMarker = receivesSun ? `vec4(normal * .5 + .5, ${modelAlpha})` : guestMarker;
      output = 'outlinedSlot > 0.0 && abs(vOutlineSlot - outlinedSlot) < .25 ? ' + modelMarker + ' : ' + surface;
    }
    shader.fragmentShader = `
      layout(location = 1) out highp vec4 sunSurface;
      layout(location = 2) out highp vec4 streetEmission;
    ` + shader.fragmentShader.replace('#include <dithering_fragment>', `
      #include <dithering_fragment>
      sunSurface = ${output};
      streetEmission = vec4(${streetEmission ? `gl_FragColor.rgb * ${streetEmission.toFixed(2)}` : 'vec3(0.0)'}, gl_FragColor.a);
    `
    );
  };
  material.customProgramCacheKey = () => surface + (riverShadows ? '/river-shadow' : '') + (dayNight ? '/day-night' : '')
    + (marksModels ? '/model-outline' : '') + (tabletopPaper ? '/tabletop-paper' : '') + (cafeContact ? '/cafe-contact' : '')
    + (glassReflection ? (glassReflection === 'liquid' ? '/liquid-reflection' : '/glass-reflection') : '')
    + (cupOptics ? '/cup-refraction' : '')
    + (displayLight ? '/avatar-display-light' : '')
    + (asphalt ? '/wet-asphalt' : '') + (puddle ? '/puddle' : '') + (streetGlass ? '/street-glass-' + streetGlass : '')
    + '/street-emission-' + streetEmission
    + (glassFresnel && !glassReflection ? '/glass-fresnel' : '');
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

  float decodeDepth(float value) {
    if (value >= .999998) return farPlane + 20.0;
    if (!perspective) return mix(nearPlane, farPlane, value);
    return nearPlane * farPlane / (farPlane - value * (farPlane - nearPlane));
  }

  float worldDepth(vec2 loc) {
    return decodeDepth(texture2D(frameDepth, loc).r);
  }

  float worldDepthAt(ivec2 pixel, ivec2 last) {
    return decodeDepth(texelFetch(frameDepth, clamp(pixel, ivec2(0), last), 0).r);
  }

  vec3 displayColor(vec3 linearColor) {
    vec3 lo = 12.92 * linearColor;
    vec3 hi = 1.055 * pow(linearColor, vec3(1.0 / 2.4)) - 0.055;
    return mix(lo, hi, step(vec3(0.0031308), linearColor));
  }

  ${counterReflectionShader}
  ${streetLightEffectsShader}
  ${cafeDaylightShader}
  ${cafeWindowSkyShader}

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

  vec3 applyWindowSunlight(vec3 rgb, vec3 albedo, vec3 position, vec3 normal) {
    if (windowSunAmount <= 0.0) return rgb;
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

  vec3 framePosition(float depth) {
    vec2 ray = (vUv * 2.0 - 1.0 - cameraOffset) * cameraScale;
    if (perspective) ray *= depth;
    return (cameraWorld * vec4(ray, -depth, 1.0)).xyz;
  }

  vec3 applyRoomLighting(vec3 rgb, out float inkExposure, vec3 position, vec3 normal, vec3 roomPoint, vec4 flux,
      vec4 reflectedLamp, vec3 woodSpecular, bool insideRoom, float surface) {
    rgb = reflectCounter(rgb, position, surface);
    if (!insideRoom) {
      inkExposure = 1.0;
      vec3 graded = rgb * lightGrade;
      if (roomPoint.z > 1.0) graded += exteriorLift * rgb * (vec3(1.0) - rgb);
      return graded;
    }
    float reach = cafeDaylightStrength >= 0.0 ? windowDaylightReach(position) : 1.0;
    if (cafeDaylightStrength > 0.0) reach *= sampleCafeWindowSky(position, normal);
    vec3 interiorGrade = mix(vec3(1.0), lightGrade, exteriorInfluence * mix(.30, 1.0, reach));
    float albedo = 0.34 + 0.66 * max(rgb.r, max(rgb.g, rgb.b));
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
      + albedo * (directLight + reflectedLamp.rgb * ${lampBounce.color} + lightningTint * bounce)
      + woodSpecular / (1.0 + 3.0 * max(woodSpecular.r, max(woodSpecular.g, woodSpecular.b)));
  }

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

  bool tabletopPaperPixel(float alpha) {
    return abs(alpha - ${tabletopPaperAlpha}) < .003 || abs(alpha - ${selectedTabletopPaperAlpha}) < .002;
  }

  bool propContourPixel(float alpha) {
    return abs(alpha - ${propContourAlpha}) < .004 || abs(alpha - ${smoothPropContourAlpha}) < .004
      || tabletopPaperPixel(alpha);
  }

  bool propBackground(vec2 uv, float depth, float limit) {
    return depth >= limit && !propContourPixel(texture2D(frameSurface, uv).a);
  }

  void main() {
    if (selectionOutline()) {
      gl_FragColor = vec4(1.0);
      return;
    }
    ivec2 pixel = ivec2(gl_FragCoord.xy);
    ivec2 last = textureSize(frameDepth, 0) - 1;
    vec4 source = texelFetch(frameColor, pixel, 0);
    if (source.a < .002) {
      gl_FragColor = vec4(0.0);
      return;
    }

    vec3 rgb = displayColor(clamp(source.rgb / source.a, 0.0, 1.0));
    vec3 baseColor = rgb;
    vec4 surface = texelFetch(frameSurface, pixel, 0);
    float center = worldDepthAt(pixel, last);
    vec3 position = framePosition(min(center, farPlane));
    vec3 outdoorLight = streetLightBloom(center) + streetAtmosphere(position);
    if (abs(surface.a - .25) < .01 && max(surface.r, max(surface.g, surface.b)) < .01) {
      gl_FragColor = vec4(clamp(rgb + outdoorLight, 0.0, 1.0), source.a);
      return;
    }
    if (hasClouds) {
      if (cloudMask(surface) > .5) {
        vec2 across = vec2(texel.x, 0.0);
        vec2 vertical = vec2(0.0, texel.y);
        float neighbors = min(min(cloudMask(texture2D(frameSurface, vUv - across)), cloudMask(texture2D(frameSurface, vUv + across))),
          min(cloudMask(texture2D(frameSurface, vUv - vertical)), cloudMask(texture2D(frameSurface, vUv + vertical))));
        rgb *= mix(vec3(1.0), vec3(${cloudInk.color.join(', ')}), (1.0 - neighbors) * surface.r * ${cloudInk.strength});
        gl_FragColor = vec4(clamp(rgb + outdoorLight, 0.0, 1.0), source.a);
        return;
      }
    }
    if (center <= farPlane) {
      float left = worldDepthAt(pixel - ivec2(1, 0), last);
      float right = worldDepthAt(pixel + ivec2(1, 0), last);
      float down = worldDepthAt(pixel - ivec2(0, 1), last);
      float up = worldDepthAt(pixel + ivec2(0, 1), last);
      bool propContour = propContourPixel(surface.a);
      bool fixedExposure = abs(surface.a - .625) < .006;
      bool glassFoot = surface.a > .95 && surface.r < .04 && surface.g < .04 && abs(surface.b - .75) < .035;
      // A reserved value marks uninked depth from transparent materials without a lighting normal.
      bool uninkedDepth = surface.a > .998 && max(surface.r, surface.g) < .002 && surface.b > .998;
      bool uninked = uninkedDepth || abs(surface.a - ${uninkedSurfaceAlpha}) < .003;
      float inkExposure = 1.0;
      bool cafeInterior = hasCafeLampOcclusion && all(greaterThanEqual(position, roomOrigin))
        && all(lessThanEqual(position, roomOrigin + roomSpan));
      bool rearOpeningWall = cafeInterior && abs(surface.a - ${rearOpeningWallAlpha}) < .003;
      bool smoothLighting = uninked || rearOpeningWall || abs(surface.a - ${smoothLightingAlpha}) < .004 || abs(surface.a - ${smoothPropContourAlpha}) < .004;
      vec3 normal = surface.a > .5 && !glassFoot && !uninkedDepth ? normalize(mat3(cameraWorld) * (surface.xyz * 2.0 - 1.0)) : vec3(0.0);
      bool counterWood = abs(surface.a - ${counterWoodAlpha}) < .003 || abs(surface.a - ${counterFinishAlpha}) < .006;
      vec3 roomPoint = (position - roomOrigin) / roomSpan;
      bool insideRoom = all(greaterThanEqual(roomPoint, vec3(0.0))) && all(lessThanEqual(roomPoint, vec3(1.0)));
      vec4 flux = vec4(0.0);
      vec4 reflectedLamp = vec4(0.0);
      vec3 woodSpecular = vec3(0.0);
      if (lampStrength > 0.0 && (insideRoom || fixedExposure)) {
        vec3 woodView = !fixedExposure && counterWood
          ? (perspective ? normalize(cameraWorld[3].xyz - position) : cameraWorld[2].xyz) : vec3(0.0);
        // Both surfaces use the same light kernel. The display's own light replaces room bounce.
        flux = sampleCafeLampLight(position, normal, !fixedExposure, reflectedLamp, woodView, woodSpecular) * lampStrength;
        reflectedLamp *= lampStrength;
        woodSpecular *= lampStrength;
      }
      if (!fixedExposure) {
        rgb = applyRoomLighting(rgb, inkExposure, position, normal, roomPoint, flux, reflectedLamp, woodSpecular, insideRoom, surface.a);
      }
      float bend = max(left + right, up + down) - 2.0 * center;
      bool street = perspective && hasStreet && position.z >= ${streetInkBand.frontZ.toFixed(2)}
        && position.y >= ${streetInkBand.bottom} && position.y <= ${streetInkBand.top};
      if (!fixedExposure && (street || (perspective && counterWood)
          || (position.y >= riverLevel - ${riverInkBand.below} && position.y <= riverLevel + ${riverInkBand.above}))) {
        bend = (2.0 / center - min(1.0 / left + 1.0 / right, 1.0 / up + 1.0 / down)) * center * center;
      }
      float threshold = (propContour ? ${propContourStyle.start} : edgeStart) + (perspective ? center * .0028 : 0.0);
      float ink = smoothstep(threshold, threshold + (propContour ? ${propContourStyle.span} : edgeSpan), bend) * edgeStrength;
      if (rearOpeningWall) {
        float edge = min(abs(position.x - ${rearOpeningInk.left.toFixed(5)}), abs(position.x - ${rearOpeningInk.right.toFixed(5)}));
        float jamb = max(edge / ${rearOpeningInk.width}, abs(position.z - ${rearOpeningInk.z}) / ${rearOpeningInk.depth});
        ink *= 1.0 - ${rearOpeningInk.reduction} * (1.0 - smoothstep(.55, 1.0, jamb));
      }
      if (propContour) {
        vec2 across = vec2(texel.x, 0.0);
        vec2 vertical = vec2(0.0, texel.y);
        float limit = center - ${propContourStyle.depthBias} - (perspective ? center * ${propContourStyle.depthScale} : 0.0);
        if (propBackground(vUv - across, left, limit) || propBackground(vUv + across, right, limit)
          || propBackground(vUv - vertical, down, limit) || propBackground(vUv + vertical, up, limit)) {
          ink = max(ink, ${propContourStyle.silhouette});
        }
      }
      if (!cafeInterior || fixedExposure) {
        float colorStep = smoothLighting ? 1.0 / 255.0 : paletteStep;
        rgb = floor(rgb / colorStep + 0.5) * colorStep;
      }
      rgb = clamp(rgb, 0.0, 1.0);
      if (fixedExposure) {
        float sky = sampleDisplayDaylight(normal);
        vec3 lamp = flux.rgb * (.14 + .19 * max(0.0, normal.y));
        rgb += (.25 + .75 * baseColor) * (sky * vec3(${displayDaylightTint.map(channel => channel.toFixed(2)).join(', ')})
          + lamp);
      } else {
        rgb = applyStreetSunlight(rgb, position);
        rgb = applyRoomFloorShadow(rgb, position, cafeContactStrength);
      }
      if (fixedExposure || (surface.a >= .5 && !glassFoot && !uninkedDepth)) rgb = applyWindowSunlight(rgb, baseColor, position, normal);
      if (!fixedExposure) {
        rgb = applyCafeCounterShadow(rgb, position, cafeContactStrength);
        if (glassFoot) rgb = lightGlassFoot(rgb);
        // The tabletop contact map is for the bare surface under the sheet.
        else if (!tabletopPaperPixel(surface.a)) rgb = applyTabletopShadow(rgb, position);
        if (hasCafeDisplayLight && surface.a > .5 && !glassFoot && !uninkedDepth) {
          float displayLight = sampleCafeDisplayLight(position, normal);
          rgb += displayLight * vec3(${displayBounceTint.map(channel => channel.toFixed(2)).join(', ')})
            * (.22 + .78 * baseColor);
        }
      }
      if (surface.a > .98 && !uninkedDepth) {
        // Ignore small normal-length errors from the 8-bit render target.
        float shade = max(0.0, .993 - length(surface.xyz * 2.0 - 1.0)) * cafeContactStrength;
        rgb *= vec3(1.0) - shade * vec3(${ceramicShadowTint.map(value => value.toFixed(2)).join(', ')});
      }
      if (!uninked) rgb = mix(rgb, strokeColor * inkExposure, ink);
    }
    if (abs(surface.a - .125) < .006 && surface.b > .99) {
      rgb = min(vec3(1.0), rgb + vec3(${avatarDisplayTint.join(', ')}) * surface.g);
    }
    gl_FragColor = vec4(clamp(rgb + outdoorLight, 0.0, 1.0), source.a);
  }
`;

function yieldForFramePreparation() {
  return globalThis.scheduler?.yield?.() ?? new Promise(resolve => setTimeout(resolve, 0));
}

async function finishFramePreparation(gl, signal) {
  if (signal.aborted || gl.isContextLost()) return;
  const fence = gl.fenceSync(gl.SYNC_GPU_COMMANDS_COMPLETE, 0);
  if (!fence) return;
  gl.flush();
  try {
    while (!signal.aborted && !gl.isContextLost() && gl.clientWaitSync(fence, 0, 0) === gl.TIMEOUT_EXPIRED) {
      await new Promise(resolve => setTimeout(resolve, 12));
    }
  } finally {
    gl.deleteSync(fence);
  }
}

export class WebGLPixelRenderer {
  static create(canvas) {
    const attributes = {
      antialias: false, alpha: true, premultipliedAlpha: false, powerPreference: 'high-performance'
    };
    // Present directly when possible so a bitmap transfer does not wait on each frame.
    const direct = canvas.getContext('webgl2', attributes);
    if (direct) return new WebGLPixelRenderer(direct, attributes);
    if (typeof OffscreenCanvas === 'function' && typeof OffscreenCanvas.prototype.transferToImageBitmap === 'function') {
      const frame = new OffscreenCanvas(1, 1);
      const context = frame.getContext('webgl2', attributes);
      if (context) {
        const display = canvas.getContext('bitmaprenderer');
        if (display) return new WebGLPixelRenderer(context, attributes, display);
        context.getExtension('WEBGL_lose_context')?.loseContext();
      }
    }
    return null;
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
    this.pendingFrames = [];
    this.preparedCoffeeModels = new WeakMap();
    context.disable(context.DITHER);
    canvas.addEventListener('webglcontextlost', () => {
      this.pendingFrames.length = 0;
      this.tablePrograms?.clear();
      this.preparedCoffeeModels = new WeakMap();
    });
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
    this.sceneDrawRanges = new StaticDrawRanges();
    this.outlinedSlot = { value: 0 };
    this.target = sceneTarget(1, 1);
    this.cupRefraction = createCupRefraction(this.target);
    this.streetReflection = createStreetReflection();
    this.streetLightEffects = createStreetLightEffects(this.target.textures[2]);
    this.streetGlassUniforms = createStreetGlassUniforms();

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
      windowSunAmount: { value: 0 },
      windowMoonlit: { value: false },
      windowFeather: { value: new THREE.Vector4() },
      windowFrameShade: { value: 0 },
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
    Object.assign(this.uniforms, this.streetLightEffects.uniforms);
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
    // Start linking the full-screen lighting program while the scene meshes are built.
    this.renderer.compile(this.output, this.screen);
    this.displaySpillPass = createDisplaySpillPass(this.uniforms.frameDepth, this.uniforms.texel);
    this.displaySpillPass.compile(this.renderer, this.screen);
  }

  get shadowMap() { return this.renderer.shadowMap; }

  canSubmitFrame() {
    const { context, pendingFrames } = this;
    while (pendingFrames.length) {
      const oldest = pendingFrames[0];
      if (context.clientWaitSync(oldest.fence, 0, 0) === context.TIMEOUT_EXPIRED) break;
      pendingFrames.shift();
      context.deleteSync(oldest.fence);
    }
    // Let a fast GPU pipeline frames, but stop adding work as soon as the
    // oldest frame misses its budget. Input can still update the next view.
    return pendingFrames.length < 3 &&
      (!pendingFrames.length || performance.now() - pendingFrames[0].submitted < 1000 / 30);
  }

  markSubmittedFrame() {
    const { context, pendingFrames } = this;
    if (context.isContextLost()) return;
    const fence = context.fenceSync(context.SYNC_GPU_COMMANDS_COMPLETE, 0);
    if (fence) {
      pendingFrames.push({ fence, submitted: performance.now() });
      context.flush();
    }
  }

  async prepareOpeningFrame(scene, camera, street, signal) {
    const { context } = this;
    const completion = context.getExtension('KHR_parallel_shader_compile');
    if (!completion || signal.aborted || context.isContextLost()) return;

    const mirror = camera.clone();
    mirror.layers.set(counterReflectionLayer);
    reflectHorizontalCamera(camera, mirror, counterReflectLevel);
    const warmTarget = sceneTarget(1, 1);
    const mirrorTarget = new THREE.WebGLRenderTarget(1, 1, { stencilBuffer: false });
    const passes = [
      { view: camera, target: warmTarget, clipping: [] },
      { view: mirror, target: mirrorTarget, clipping: [new THREE.Plane(new THREE.Vector3(0, 1, 0), -counterReflectLevel)] }
    ];
    if (street?.visible && street.streetOptics.wetness > 0) {
      const wetView = camera.clone();
      wetView.layers.set(streetReflectionLayer);
      reflectHorizontalCamera(camera, wetView, asphaltLevel);
      passes.push({ view: wetView, target: mirrorTarget, clipping: [new THREE.Plane(new THREE.Vector3(0, 1, 0), -asphaltLevel - .013)] });
    }

    scene.updateMatrixWorld();
    try {
      const programs = new Set(this.renderer.info.programs);
      for (const { view, target, clipping } of passes) {
        if (signal.aborted || context.isContextLost()) return;
        this.linkViewPrograms(scene, view, target, clipping);
        await yieldForFramePreparation();
      }
      for (const program of this.renderer.info.programs) programs.add(program);
      await this.prepareProgramUniforms(programs, completion, signal);
    } finally {
      warmTarget.dispose();
      mirrorTarget.dispose();
    }
  }

  async prepareTableProp(scene, view, { prop, replacing }, signal) {
    const { renderer, context } = this;
    const { model, screenLight } = prop;
    await yieldForFramePreparation();
    if (signal.aborted || context.isContextLost() || !model.parent) return;

    const completion = context.getExtension('KHR_parallel_shader_compile');
    // A fast menu change can reuse a program from an unfinished preparation.
    const programs = this.tablePrograms ??= new Set();
    const modelVisibility = model.visible;
    const replaceVisibility = replacing?.visible;
    if (completion) {
      const existing = renderer.info.programs.length;
      model.visible = true;
      if (replacing) replacing.visible = false;
      try {
        model.updateWorldMatrix(true, true);
        this.linkViewPrograms(scene, view, this.target, [], model);
        if (screenLight) {
          // An equipped laptop adds a spotlight even at zero intensity.
          this.linkViewPrograms(scene, view, this.target, []);
        }
      } finally {
        if (replacing) replacing.visible = replaceVisibility;
        model.visible = modelVisibility;
      }
      for (const entry of renderer.info.programs.slice(existing)) programs.add(entry);
    }

    const textures = new Set();
    model.traverse(object => { if (object.isMesh && object.material.map) textures.add(object.material.map); });
    for (const texture of textures) {
      if (signal.aborted || context.isContextLost() || !model.parent) return;
      renderer.initTexture(texture);
      await yieldForFramePreparation();
    }
    if (completion && programs.size) await this.prepareProgramUniforms(programs, completion, signal);
  }

  async prepareCoffee(scene, camera, buildModels, signal, onProgress = () => {}) {
    const { renderer, context } = this;
    const cancelled = () => signal.aborted || context.isContextLost();
    if (cancelled()) return;
    const lights = [];
    scene.traverseVisible(object => { if (object.isLight) lights.push(object); });
    const layout = [
      camera.layers.mask, renderer.shadowMap.enabled, renderer.shadowMap.type, scene.environment?.id, scene.fog?.constructor.name,
      ...lights.map(light => [light.type, light.layers.mask, light.castShadow, Boolean(light.map)].join('/')).sort()
    ].join(',');
    const models = [];
    const meshes = [];
    for (const [index, build] of buildModels.entries()) {
      await yieldForFramePreparation();
      if (cancelled()) return;
      const model = build();
      onProgress(.2 * (index + 1) / buildModels.length);
      if (this.preparedCoffeeModels.get(model)?.has(layout)) continue;
      models.push(model);
      model.traverse(object => {
        if (!object.isMesh || !object.material.visible) return;
        this.prepareMesh(object, false);
        const mesh = new THREE.Mesh(object.geometry, object.material);
        mesh.layers.mask = object.layers.mask;
        mesh.frustumCulled = false;
        mesh.receiveShadow = object.receiveShadow;
        meshes.push(mesh);
      });
    }
    if (!meshes.length) return;

    const staging = new THREE.Scene();
    staging.environment = scene.environment;
    staging.fog = scene.fog;
    for (const light of lights) {
      const copy = light.clone(false);
      if (light.shadow) copy.shadow = light.shadow;
      staging.add(copy);
    }

    const view = camera.clone();
    view.updateMatrixWorld();
    const target = sceneTarget(8, 8);
    const passes = [{ view, target, clipping: [] }];
    const mirrorTarget = meshes.some(mesh => mesh.layers.isEnabled(counterReflectionLayer))
      ? new THREE.WebGLRenderTarget(8, 8, { colorSpace: THREE.LinearSRGBColorSpace, stencilBuffer: false }) : null;
    if (mirrorTarget) {
      const reflected = view.clone();
      reflected.layers.set(counterReflectionLayer);
      reflectHorizontalCamera(view, reflected, counterReflectLevel);
      passes.push({ view: reflected, target: mirrorTarget, clipping: [new THREE.Plane(new THREE.Vector3(0, 1, 0), -counterReflectLevel)] });
    }

    const completion = context.getExtension('KHR_parallel_shader_compile');
    const programs = this.tablePrograms ??= new Set();
    const batchSize = completion ? 4 : 1;
    try {
      for (const [passIndex, pass] of passes.entries()) {
        const resources = new Set();
        const visible = meshes.filter(mesh => {
          if (!mesh.layers.test(pass.view.layers)) return false;
          // Glass bodies and ice are shared by several drinks.
          const key = `${mesh.geometry.id}/${mesh.material.id}/${mesh.receiveShadow}`;
          if (resources.has(key)) return false;
          resources.add(key);
          return true;
        });
        if (completion && visible.length) {
          const drawables = new THREE.Group().add(...visible);
          const existing = renderer.info.programs.length;
          this.withPreparationTarget(pass.target, pass.clipping, () => {
            this.emptyFrame ??= new THREE.Scene();
            renderer.render(this.emptyFrame, pass.view);
            renderer.compile(drawables, pass.view, staging);
          });
          for (const program of renderer.info.programs.slice(existing)) programs.add(program);
          await this.prepareProgramUniforms(programs, completion, signal);
        }
        for (let start = 0; start < visible.length; start += batchSize) {
          await yieldForFramePreparation();
          if (cancelled()) return;
          const batch = visible.slice(start, start + batchSize);
          const ranges = new Map();
          staging.add(...batch);
          try {
            // A small draw uploads all attributes and maps and initializes the draw on the driver.
            for (const mesh of batch) {
              const { drawRange } = mesh.geometry;
              if (drawRange.count <= 3) continue;
              ranges.set(drawRange, drawRange.count);
              drawRange.count = 3;
            }
            this.withPreparationTarget(pass.target, pass.clipping, () => renderer.render(staging, pass.view));
          } finally {
            for (const [range, count] of ranges) range.count = count;
            staging.remove(...batch);
          }
          // Avoid queuing more warm-up draws behind a driver that is still
          // preparing the previous batch for its first use.
          await this.waitForFrame(signal);
          if (cancelled()) return;
          onProgress(.2 + .8 * (passIndex + Math.min(1, (start + batchSize) / visible.length)) / passes.length);
        }
      }
      if (cancelled()) return;
      for (const model of models) {
        let layouts = this.preparedCoffeeModels.get(model);
        if (!layouts) {
          layouts = new Set();
          this.preparedCoffeeModels.set(model, layouts);
        }
        layouts.add(layout);
      }
    } finally {
      target.dispose();
      mirrorTarget?.dispose();
    }
  }

  linkViewPrograms(scene, view, target, clipping, root = scene, cull = root === scene) {
    const { renderer } = this;
    const frustum = cull ? new THREE.Frustum().setFromProjectionMatrix(
      new THREE.Matrix4().multiplyMatrices(view.projectionMatrix, view.matrixWorldInverse)
    ) : null;
    const meshes = new THREE.Group();
    root.traverseVisible(object => {
      if (!object.isMesh || !object.layers.test(view.layers) || !object.material.visible ||
          object.material.userData.displaySpill || (frustum && object.frustumCulled && !frustum.intersectsObject(object))) return;
      if (!object.material.isShaderMaterial) this.prepareMesh(object, false);
      meshes.add(new THREE.Mesh(object.geometry, object.material).copy(object, false));
    });
    this.withPreparationTarget(target, clipping, () => {
      this.emptyFrame ??= new THREE.Scene();
      renderer.render(this.emptyFrame, view); // Establish the draw's clipping state before linking.
      renderer.compile(meshes, view, scene);
    });
  }

  withPreparationTarget(target, clipping, draw) {
    const { renderer } = this;
    const previous = renderer.getRenderTarget();
    const previousClipping = renderer.clippingPlanes;
    const shadowUpdate = renderer.shadowMap.needsUpdate;
    try {
      renderer.clippingPlanes = clipping;
      renderer.shadowMap.needsUpdate = false;
      renderer.setRenderTarget(target);
      draw();
    } finally {
      renderer.setRenderTarget(previous);
      renderer.clippingPlanes = previousClipping;
      renderer.shadowMap.needsUpdate = shadowUpdate;
    }
  }

  async prepareProgramUniforms(programs, completion, signal) {
    const { context } = this;
    while (programs.size && !signal.aborted && !context.isContextLost()) {
      const start = performance.now();
      let didWork = false;
      for (const entry of programs) {
        if (!entry.program || context.getProgramParameter(entry.program, completion.COMPLETION_STATUS_KHR)) {
          programs.delete(entry);
          if (!entry.program) continue;
          // Three reads the link log and uniform locations together. Some drivers
          // still do work here after reporting that the program is linked.
          entry.getUniforms();
          didWork = true;
          if (performance.now() - start >= 8) break;
        }
      }
      if (!programs.size) return;
      if (didWork) await yieldForFramePreparation();
      else await new Promise(resolve => setTimeout(resolve, 24));
    }
  }

  prepareMesh(object, selected) {
    const { material } = object;
    const shadows = material.riverShadows ?? null;
    const previous = this.surfaceMaterials.get(material);
    if (previous?.shadows === shadows && previous.selected === selected) return;
    writeSurfaceNormal(material, selected, this.outlinedSlot, this.uniforms.cafeContactStrength,
      this.cafeLightingUniforms, this.glassLights, this.streetReflection.uniforms, this.streetGlassUniforms, this.cupRefraction);
    this.surfaceMaterials.set(material, { shadows, selected });
  }

  prepareStreet(root) {
    if (this.preparedStreet === root || this.context.isContextLost()) return;
    this.preparedStreet = root;
    root.traverse(object => {
      if (!object.isMesh) return;
      if (!object.geometry.boundingSphere) object.geometry.computeBoundingSphere();
      if (!object.material.userData.displaySpill) this.prepareMesh(object, false);
    });
  }

  waitForFrame(signal) {
    return finishFramePreparation(this.context, signal);
  }

  getRiverMirror() {
    if (!this.riverMirror) {
      this.riverMirror = createRiverMirror();
      this.riverMirror.resize(this.target.width, this.target.height);
    }
    return this.riverMirror;
  }

  async prepareMyRoom(scene, ortho, camera, cafe, room, water, signal, onProgress) {
    const { context, renderer } = this;
    const cancelled = () => signal.aborted || context.isContextLost();
    if (cancelled()) return;
    const { scene: river, body, level, fallback } = water.riverMirror;
    const mirrored = camera.clone();
    reflectHorizontalCamera(camera, mirrored, level);
    const warmTarget = sceneTarget(16, 12);
    const mirrorTarget = new THREE.WebGLRenderTarget(16, 12, { stencilBuffer: false });
    const material = water.material;
    const mirror = this.getRiverMirror();
    const passes = [
      { root: scene, view: ortho, target: warmTarget, clipping: [], show: [room], hide: [cafe, river] },
      { root: scene, view: camera, target: warmTarget, clipping: [], show: [room, river], hide: [cafe, ...fallback] },
      { root: river, view: mirrored, target: mirrorTarget, clipping: [new THREE.Plane(new THREE.Vector3(0, 1, 0), -level)],
        show: [river], hide: [body, ...fallback] }
    ];
    const withPass = ({ root, view, target, clipping, show, hide }, draw) => {
      const visibility = [...show, ...hide].map(object => [object, object.visible]);
      try {
        for (const object of show) object.visible = true;
        for (const object of hide) object.visible = false;
        if (view === camera) water.material = mirror.material;
        draw(root, view, target, clipping);
      } finally {
        water.material = material;
        for (const [object, visible] of visibility) object.visible = visible;
      }
    };
    try {
      // Upload large facade atlases separately from the first draw that needs them.
      const textures = new Set();
      room.traverse(object => {
        if (!object.isMesh) return;
        if (object.material.map) textures.add(object.material.map);
        if (object.material.dayNight) textures.add(object.material.dayNight.map.value);
      });
      let uploadDeadline = 0;
      for (const texture of textures) {
        if (performance.now() >= uploadDeadline) {
          await yieldForFramePreparation();
          uploadDeadline = performance.now() + 6;
        }
        if (cancelled()) return;
        renderer.initTexture(texture);
      }
      onProgress(.35);
      const completion = context.getExtension('KHR_parallel_shader_compile');
      if (completion) {
        const existing = renderer.info.programs.length;
        for (const pass of passes) {
          await yieldForFramePreparation();
          if (cancelled()) return;
          withPass(pass, (root, view, target, clipping) => this.linkViewPrograms(root, view, target, clipping, root, false));
        }
        await this.prepareProgramUniforms(new Set(renderer.info.programs.slice(existing)), completion, signal);
      }
      for (const [index, pass] of passes.entries()) {
        await yieldForFramePreparation();
        if (cancelled()) return;
        withPass(pass, (root, view, target, clipping) => this.drawPreparationFrame(root, view, target, clipping));
        await this.waitForFrame(signal);
        onProgress(.35 + .65 * (index + 1) / passes.length);
      }
    } finally {
      warmTarget.dispose();
      mirrorTarget.dispose();
    }
  }

  async prepareInitialFrame(scene, camera, street, signal, onProgress) {
    const { context, renderer } = this;
    // Wait without blocking the main thread while the full-size frame finishes.
    await this.waitForFrame(signal);
    if (signal.aborted || context.isContextLost()) return;
    const streetShadow = street.streetSunlight.uniforms.streetShadowDepth.value;
    if (streetShadow.version > 0) renderer.initTexture(streetShadow);
    const completion = context.getExtension('KHR_parallel_shader_compile');
    const warmTarget = sceneTarget(32, 24);
    const mirrorTarget = new THREE.WebGLRenderTarget(32, 24, {
      colorSpace: THREE.LinearSRGBColorSpace, stencilBuffer: false
    });
    const counterClip = [new THREE.Plane(new THREE.Vector3(0, 1, 0), -counterReflectLevel)];
    const asphaltClip = [new THREE.Plane(new THREE.Vector3(0, 1, 0), -asphaltLevel - .013)];
    try {
      // Prepare each lighting and clipping setup once, independent of the
      // direction the visitor turns or the size of the viewport.
      const counter = camera.clone();
      counter.layers.set(counterReflectionLayer);
      reflectHorizontalCamera(camera, counter, counterReflectLevel);
      const passes = [
        { view: camera, target: warmTarget, clipping: [], outdoors: false },
        { view: counter, target: mirrorTarget, clipping: counterClip, outdoors: false },
        { view: camera, target: warmTarget, clipping: [], outdoors: true }
      ];
      if (street.streetOptics.wetness > 0) {
        const wetStreet = camera.clone();
        wetStreet.layers.set(streetReflectionLayer);
        reflectHorizontalCamera(camera, wetStreet, asphaltLevel);
        passes.push({ view: wetStreet, target: mirrorTarget, clipping: asphaltClip, outdoors: true });
      }
      if (completion) {
        const existing = this.renderer.info.programs.length;
        for (const [index, { view, target, clipping, outdoors }] of passes.entries()) {
          await yieldForFramePreparation();
          if (signal.aborted || context.isContextLost()) return;
          const streetVisible = street.visible;
          try {
            street.visible = outdoors;
            this.linkViewPrograms(scene, view, target, clipping, scene, false);
          } finally {
            street.visible = streetVisible;
          }
          onProgress(.35 * (index + 1) / passes.length);
        }
        await this.prepareProgramUniforms(new Set(this.renderer.info.programs.slice(existing)), completion, signal);
      }
      if (signal.aborted || context.isContextLost()) return;
      onProgress(.5);
      for (const [index, { view, target, clipping, outdoors }] of passes.entries()) {
        if (signal.aborted || context.isContextLost()) return;
        const streetVisible = street.visible;
        street.visible = outdoors;
        try {
          this.drawPreparationFrame(scene, view, target, clipping);
        } finally {
          street.visible = streetVisible;
        }
        onProgress(.5 + .45 * (index + 1) / passes.length);
        if (index % 2 === 1) await this.waitForFrame(signal);
        else await yieldForFramePreparation();
      }
      if (passes.length % 2) await this.waitForFrame(signal);
    } finally {
      warmTarget.dispose();
      mirrorTarget.dispose();
    }
  }

  drawPreparationFrame(scene, camera, target, clipping) {
    const culled = [];
    const counts = new Map();
    try {
      scene.traverseVisible(object => {
        if (!object.isMesh || !camera.layers.test(object.layers) || !object.material.visible ||
            object.material.userData.displaySpill) return;
        if (!object.material.isShaderMaterial) this.prepareMesh(object, false);
        if (object.frustumCulled) {
          culled.push(object);
          object.frustumCulled = false;
        }
        const { drawRange } = object.geometry;
        if (drawRange.count > 3) {
          counts.set(drawRange, drawRange.count);
          // A single triangle initializes the same buffers and textures.
          drawRange.count = 3;
        }
      });
      this.withPreparationTarget(target, clipping, () => this.renderer.render(scene, camera));
    } finally {
      for (const mesh of culled) mesh.frustumCulled = true;
      for (const [range, count] of counts) range.count = count;
    }
  }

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

  drawScene(scene, camera, staticDraws) {
    const { renderer, sceneDrawRanges } = this;
    try {
      // An off-camera object can still cast a shadow in the camera's view.
      const keepShadowCasters = renderer.shadowMap.enabled && (renderer.shadowMap.autoUpdate || renderer.shadowMap.needsUpdate);
      for (const draws of staticDraws) sceneDrawRanges.apply(draws, camera, { keepShadowCasters });
      renderer.render(scene, camera);
    } finally {
      sceneDrawRanges.restore();
    }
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
    let roomFloorShadow;
    let cafeWindowSky;
    let cafeCounterShadows;
    let cafeDisplayBounce;
    let cafeLampOcclusion;
    const displayGlows = [];
    const refractiveMeshes = [];
    const staticDraws = [];
    const updateMatrices = scene.matrixWorldAutoUpdate;
    scene.traverseVisible(object => {
      // Reflection and main passes only draw visible branches. Update their
      // transforms in parent-first order without walking the hidden panorama.
      if (updateMatrices) object.updateWorldMatrix(false, false);
      if (first && object.riverMirror) water = object;
      if (first && object.streetSunlight) streetSunlight = object.streetSunlight;
      if (first && object.streetOptics) streetOptics = object.streetOptics;
      if (object.roomFloorShadow) roomFloorShadow = object.roomFloorShadow;
      if (cafe && object.cafeWindowSky) cafeWindowSky = object.cafeWindowSky;
      if (object.cafeCounterShadows) cafeCounterShadows = object.cafeCounterShadows;
      if (object.cafeDisplayBounce) cafeDisplayBounce = object.cafeDisplayBounce;
      if (object.cafeLampOcclusion) cafeLampOcclusion = object.cafeLampOcclusion;
      if (object.staticDraws) staticDraws.push(object.staticDraws);
      if (!object.isMesh) return;
      const { material } = object;
      if (material.userData.displaySpill) {
        if (material.visible && material.opacity > 0) displayGlows.push(object);
        return;
      }
      if (material.cloudOutline) hasClouds = true;
      if (material.userData.streetSurface) hasStreet = true;
      if (material.userData.cupRefraction && material.visible && object.layers.test(camera.layers)) refractiveMeshes.push(object);
      this.prepareMesh(object, object === outlined);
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
    if (streetSunlight) {
      for (const [name, uniform] of Object.entries(streetSunlight.uniforms)) this.uniforms[name].value = uniform.value;
    } else {
      this.uniforms.streetLightAmount.value = 0;
    }
    this.uniforms.riverLevel.value = water?.riverMirror.level ?? 1e6;
    updateStreetGlass(this.streetGlassUniforms, streetOptics?.exterior);
    this.streetLightEffects.update(streetOptics, camera);
    // The reflection passes change visibility and layers, so they can share
    // the primary draw's object transforms.
    scene.matrixWorldAutoUpdate = false;
    try {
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
        this.uniforms.hasCounterMirror.value = this.counterMirror.update(this.renderer, scene, camera, staticDraws);
      }
      this.streetReflection.update(this.renderer, scene, camera, streetOptics);
      this.renderer.setRenderTarget(this.target);
      this.cupRefraction.begin(camera, refractiveMeshes);
      if (water) {
        const riverMirror = this.getRiverMirror();
        const fallback = water.riverMirror.fallback.filter(object => object.visible);
        const material = water.material;
        for (const object of fallback) object.visible = false;
        try {
          riverMirror.update(this.renderer, camera, water);
          water.material = riverMirror.material;
          this.renderer.render(scene, camera);
        } finally {
          water.material = material;
          for (const object of fallback) object.visible = true;
        }
      } else {
        this.drawScene(scene, camera, staticDraws);
      }
    } finally {
      this.cupRefraction.end();
      scene.matrixWorldAutoUpdate = updateMatrices;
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
    if (displayGlows.length) this.displaySpillPass.render(this.renderer, camera, displayGlows);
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
