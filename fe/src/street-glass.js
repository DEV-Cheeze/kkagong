import * as THREE from './vendor/three.module.min.js';

export function createStreetGlassUniforms() {
  return {
    streetGlassSky: { value: new THREE.Color('#8baac8') },
    streetGlassHorizon: { value: new THREE.Color('#b2b6ae') },
    streetGlassGround: { value: new THREE.Color('#535b56') }
  };
}

export function updateStreetGlass(uniforms, exterior) {
  if (!exterior) return;
  const [r, g, b] = exterior.map(channel => Math.min(1.05, channel) ** 2);
  uniforms.streetGlassSky.value.setRGB(r * .38, g * .57, b * .78);
  uniforms.streetGlassHorizon.value.setRGB(r * .62, g * .65, b * .63);
  uniforms.streetGlassGround.value.setRGB(r * .20, g * .23, b * .24);
}

export function shadeStreetGlass(shader, uniforms, lit) {
  Object.assign(shader.uniforms, uniforms);
  shader.vertexShader = 'varying vec3 streetGlassPoint;\n' + shader.vertexShader.replace('#include <begin_vertex>', `
    #include <begin_vertex>
    streetGlassPoint = (modelMatrix * vec4(transformed, 1.0)).xyz;
  `);
  shader.fragmentShader = `
    varying vec3 streetGlassPoint;
    uniform vec3 streetGlassSky;
    uniform vec3 streetGlassHorizon;
    uniform vec3 streetGlassGround;

    vec3 streetGlassReflection(vec3 direction) {
      float sky = smoothstep(-.06, .74, direction.y);
      vec3 above = mix(streetGlassHorizon, streetGlassSky, sky);
      vec3 environment = mix(streetGlassGround, above, smoothstep(-.36, .03, direction.y));
      // A broad mass at the horizon gives the reflection contrast as the view changes.
      float skyline = .12 + .15 * sin(direction.x * 12.0 + direction.z * 3.5)
        + .08 * cos(direction.z * 19.0 - direction.x * 4.0);
      float building = (1.0 - smoothstep(skyline - .035, skyline + .045, direction.y))
        * smoothstep(-.23, .02, direction.y);
      return environment * (1.0 - .27 * building);
    }
  ` + shader.fragmentShader.replace('#include <opaque_fragment>', `
    vec3 windowNormal = normalize(cross(dFdx(streetGlassPoint), dFdy(streetGlassPoint)));
    vec3 glassEye = normalize(cameraPosition - streetGlassPoint);
    if (dot(windowNormal, glassEye) < 0.0) windowNormal = -windowNormal;
    float edge = pow(1.0 - clamp(dot(windowNormal, glassEye), 0.0, 1.0), 4.0);
    vec3 reflectedStreet = streetGlassReflection(reflect(-glassEye, windowNormal));
    outgoingLight = mix(outgoingLight, reflectedStreet, ${lit ? '.05 + .29 * edge' : '.23 + .55 * edge'});
    ${lit ? 'diffuseColor.a *= 1.0 - .35 * edge;' : 'diffuseColor.a += (1.0 - diffuseColor.a) * (.065 + .53 * edge);'}
    #include <opaque_fragment>
  `);
}
