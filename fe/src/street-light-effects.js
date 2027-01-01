import * as THREE from './vendor/three.module.min.js';

const lightLimit = 10;

export function createStreetLightEffects(map) {
  const uniforms = {
    streetEmissionMap: { value: map },
    streetBloom: { value: 0 },
    streetVolumeCount: { value: 0 },
    streetVolumes: { value: Array.from({ length: lightLimit }, () => new THREE.Vector4()) },
    streetVolumeDepths: { value: Array.from({ length: lightLimit }, () => new THREE.Vector2()) },
    streetVolumeDepthRange: { value: new THREE.Vector2() },
    streetVolumeColors: { value: Array.from({ length: lightLimit }, () => new THREE.Vector4()) },
    streetVolumeDirections: { value: Array.from({ length: lightLimit }, () => new THREE.Vector4()) },
    streetVolumeOpenings: { value: Array.from({ length: lightLimit }, () => new THREE.Vector2()) }
  };
  const eye = new THREE.Vector3();
  const offset = new THREE.Vector3();
  const candidates = [];
  const frustum = new THREE.Frustum();
  const projection = new THREE.Matrix4();
  const sphere = new THREE.Sphere();

  return {
    uniforms,
    update(street, camera) {
      uniforms.streetBloom.value = street?.bloom ?? 0;
      uniforms.streetVolumeCount.value = 0;
      if (!street?.haze) return;
      eye.setFromMatrixPosition(camera.matrixWorld);
      frustum.setFromProjectionMatrix(projection.multiplyMatrices(camera.projectionMatrix, camera.matrixWorldInverse));
      candidates.length = 0;
      for (const source of street.volumes) {
        offset.subVectors(eye, source.center);
        if (source.outward && offset.dot(source.outward) < -.45 * source.radius) continue;
        source.distance = offset.lengthSq();
        sphere.set(source.center, Math.max(1.38 * source.radius, (source.halfWidth ?? 0) + .72 * source.radius));
        if (source.emitter.opacity > .05 && source.distance < 95 ** 2 && frustum.intersectsSphere(sphere)) candidates.push(source);
      }
      candidates.sort((a, b) => a.distance / a.radius - b.distance / b.radius);
      const count = Math.min(lightLimit, candidates.length);
      let near = Infinity;
      let far = -Infinity;
      for (let i = 0; i < count; i++) {
        const { center, radius, color, emitter, strength, outward, halfWidth, halfHeight } = candidates[i];
        uniforms.streetVolumes.value[i].set(center.x, center.y, center.z, radius);
        uniforms.streetVolumeColors.value[i].set(...color, street.haze * emitter.opacity * strength);
        uniforms.streetVolumeDirections.value[i].set(outward?.x ?? 0, outward?.y ?? 0, outward?.z ?? 0, outward ? 1 : 0);
        uniforms.streetVolumeOpenings.value[i].set(halfWidth ?? 0, halfHeight ?? 0);
        const zRadius = outward
          ? Math.abs(outward.y) < .000001
            ? Math.hypot(outward.x * (halfWidth + .64 * radius), outward.z * radius)
            : camera.far
          : radius;
        const start = center.z - zRadius - .01;
        const end = center.z + zRadius + .01;
        uniforms.streetVolumeDepths.value[i].set(start, end);
        near = Math.min(near, start);
        far = Math.max(far, end);
      }
      if (count) uniforms.streetVolumeDepthRange.value.set(near, far);
      uniforms.streetVolumeCount.value = count;
    }
  };
}

export const streetLightEffectsShader = `
  uniform sampler2D streetEmissionMap;
  uniform float streetBloom;
  uniform int streetVolumeCount;
  uniform vec4 streetVolumes[${lightLimit}];
  uniform vec2 streetVolumeDepths[${lightLimit}];
  uniform vec2 streetVolumeDepthRange;
  uniform vec4 streetVolumeColors[${lightLimit}];
  uniform vec4 streetVolumeDirections[${lightLimit}];
  uniform vec2 streetVolumeOpenings[${lightLimit}];

  vec3 streetBloomTap(vec2 uv, float receiverDepth) {
    vec3 emission = texture2D(streetEmissionMap, uv).rgb;
    if (max(emission.r, max(emission.g, emission.b)) < .004) return vec3(0.0);
    float separation = worldDepth(uv) - receiverDepth;
    return emission * (1.0 - smoothstep(.08, .70, separation));
  }

  vec3 streetLightBloom(float receiverDepth) {
    if (streetBloom < .001) return vec3(0.0);
    vec2 x = vec2(texel.x, 0.0);
    vec2 y = vec2(0.0, texel.y);
    vec3 bloom = texture2D(streetEmissionMap, vUv).rgb * .12;
    bloom += .105 * (streetBloomTap(vUv + x * 2.0, receiverDepth) + streetBloomTap(vUv - x * 2.0, receiverDepth)
      + streetBloomTap(vUv + y * 2.0, receiverDepth) + streetBloomTap(vUv - y * 2.0, receiverDepth));
    bloom += .077 * (streetBloomTap(vUv + (x + y) * 3.0, receiverDepth) + streetBloomTap(vUv - (x + y) * 3.0, receiverDepth)
      + streetBloomTap(vUv + (x - y) * 3.0, receiverDepth) + streetBloomTap(vUv - (x - y) * 3.0, receiverDepth));
    return pow(max(vec3(0.0), bloom), vec3(.68)) * streetBloom;
  }

  vec2 streetVolumeRange(vec3 origin, vec3 ray) {
    float a = dot(ray, ray);
    float b = dot(ray, origin);
    float disc = b * b - a * (dot(origin, origin) - 1.0);
    if (disc <= 0.0) return vec2(0.0);
    return (-b + vec2(-1.0, 1.0) * sqrt(disc)) / a;
  }

  float streetWindowScatter(vec4 light, vec3 outward, vec2 opening, vec3 eye, vec3 direction, float depth) {
    vec3 across = normalize(cross(vec3(0.0, 1.0, 0.0), outward));
    mat3 toWindow = transpose(mat3(across, vec3(0.0, 1.0, 0.0), outward));
    vec3 extent = vec3(opening + light.w * vec2(.64, .57), light.w);
    vec3 origin = (toWindow * (eye - light.xyz)) / extent;
    vec3 ray = (toWindow * direction) / extent;
    vec2 range = streetVolumeRange(origin, ray);
    float start = max(0.0, range.x);
    float end = min(depth, range.y);
    if (end <= start) return 0.0;

    // The aperture is the source. The beam widens in world space as it moves into the street.
    float density = 0.0;
    for (int j = 0; j < 3; j++) {
      vec3 samplePoint = origin + ray * mix(start, end, (float(j) + .5) / 3.0);
      float distance = (samplePoint.z + .45) * light.w;
      vec2 spread = opening + vec2(.04, .035) + max(0.0, distance) * vec2(.72, .62);
      vec2 edge = abs(samplePoint.xy) * extent.xy / spread;
      vec2 beam = 1.0 - smoothstep(vec2(.58), vec2(1.0), edge);
      float fade = max(0.0, 1.0 - dot(samplePoint, samplePoint));
      density += smoothstep(.012, .20, distance) * beam.x * beam.y * fade * fade;
    }
    return density * (end - start) / (3.0 * light.w);
  }

  vec3 streetAtmosphere(vec3 endPoint) {
    if (streetVolumeCount == 0) return vec3(0.0);
    vec3 eye = cameraWorld[3].xyz;
    float zMin = min(eye.z, endPoint.z);
    float zMax = max(eye.z, endPoint.z);
    // A view ray ending before the fog volume cannot receive any of its light.
    if (zMax < streetVolumeDepthRange.x || zMin > streetVolumeDepthRange.y) return vec3(0.0);
    vec3 span = endPoint - eye;
    float depth = length(span);
    vec3 direction = span / max(depth, .001);
    // Integrate each light's density inside an ellipsoid, stopping at the visible surface.
    vec3 stretch = vec3(1.0, .73, 1.0);
    vec3 scatter = vec3(0.0);
    for (int i = 0; i < ${lightLimit}; i++) {
      if (i >= streetVolumeCount) break;
      vec2 bounds = streetVolumeDepths[i];
      if (zMax < bounds.x || zMin > bounds.y) continue;
      vec4 light = streetVolumes[i];
      vec4 outward = streetVolumeDirections[i];
      vec4 color = streetVolumeColors[i];
      if (outward.w > .5) {
        scatter += color.rgb * color.a * streetWindowScatter(light, outward.xyz, streetVolumeOpenings[i], eye, direction, depth);
        continue;
      }
      vec3 ray = direction * stretch / light.w;
      vec3 origin = (eye - light.xyz) * stretch / light.w;
      vec2 range = streetVolumeRange(origin, ray);
      float start = max(0.0, range.x);
      float end = min(depth, range.y);
      if (end <= start) continue;
      vec3 samplePoint = origin + ray * (.5 * (start + end));
      float density = max(0.0, 1.0 - dot(samplePoint, samplePoint));
      scatter += color.rgb * color.a * density * density * (end - start) / light.w;
    }
    return min(vec3(.19), scatter);
  }
`;
