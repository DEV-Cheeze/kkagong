import { MathUtils, Vector3 } from './vendor/three.module.min.js';
import { groupAt, lathe, rod } from './scene-mesh.js';
import { counterReflectionLayer } from './counter-mirror.js';
import { buildCafeIceCube } from './furniture/cafe-ice-cubes.js';
import { tableSteel } from './furniture/cafe-steel.js';
import { createBaristaHands } from './cafe-barista-hands.js';

const { clamp, lerp, smoothstep } = MathUtils;
export const iceDurations = { stageIceDrink: 840, scoopIce: 3430, loadIce: 2310 };
const fall = 440;
const release = [730, 995, 1260, 1450, 1640];

export function iceMakerCrouch(elapsed) {
  return smoothstep(elapsed, 410, 1150) * (1 - smoothstep(elapsed, 1860, 2640));
}

export function createBaristaIce(parent, { iceMaker, brew }) {
  const effects = groupAt(parent);
  effects.name = 'barista-ice-service';
  const scoop = groupAt(effects);
  scoop.name = 'barista-ice-scoop';
  const steel = tableSteel().support;
  lathe(scoop, steel, [[0,.003],[.057,.003],[.082,.021],[.091,.051],[.088,.064],[.080,.065],
    [.077,.041],[.055,.013],[0,.013]], 0, 0, 0, 18, false).scale.z = .76;
  rod(scoop, steel, [-.077,.047,0], [-.168,.062,0], .010, 10, false);
  rod(scoop, '#50575b', [-.145,.060,0], [-.246,.064,0], .017, 10, false);
  const inScoop = release.map((_, i) => {
    const cube = buildCafeIceCube(scoop, i, .041 - i * .003);
    if (i < 3) cube.position.set(-.032 + i * .031, .040, (i % 2 - .5) * .043);
    else cube.position.set(i === 3 ? .031 : -.028, .050, .023);
    cube.rotation.set(.22 + i * .10, i * 2, -.29);
    return cube;
  });
  const falling = release.map((_, i) => {
    const cube = buildCafeIceCube(effects, i, .038);
    cube.name = 'barista-dropping-ice';
    cube.renderOrder = 20;
    return cube;
  });
  effects.traverse(mesh => { if (mesh.isMesh) mesh.layers.enable(counterReflectionLayer); });
  const [scoopHand, hatchHand] = createBaristaHands(effects, 'barista-ice-hand');
  const bin = iceMaker.model.localToWorld(iceMaker.bin.clone());
  const origin = new Vector3(), landing = new Vector3(), grip = new Vector3(-.18, .059, .013);
  const lip = new Vector3(.080, .055, 0);
  const drawFromBin = new Vector3(bin.x, bin.y + .081, bin.z + .36);
  let drawn = false;

  function hold(hand, model, point, camera) {
    effects.worldToLocal(model.localToWorld(hand.position.copy(point)));
    camera.getWorldQuaternion(hand.quaternion);
    hand.visible = true;
  }

  function resetEffects() {
    scoop.visible = scoopHand.visible = hatchHand.visible = false;
    for (const cube of falling) cube.visible = false;
  }

  return {
    reset() {
      drawn = false;
      iceMaker.setOpen(0);
      resetEffects();
    },
    update({ name, to, from }, elapsed, sprite, heading, progress, motion, camera, drink) {
      const scooping = name === 'scoopIce';
      const walking = name === 'walk' && from === 'scoopIce' && to === 'loadIce';
      const loading = name === 'loadIce';
      const open = scooping && motion ? smoothstep(elapsed, 170, 900) * (1 - smoothstep(elapsed, 2310, 3150)) : 0;
      if (scooping && motion && elapsed >= 1510) drawn = true;
      iceMaker.setOpen(open, drawn);
      resetEffects();
      if (!drink?.iceCount || !motion || !(scooping || walking || loading)) return loading ? drink?.iceCount ?? 0 : 0;

      scoop.visible = !scooping || elapsed >= 710;
      let count = 0;
      const handX = sprite.x + .22 * Math.sin(heading) - .143 * Math.cos(heading);
      const handY = 1.016 + .22 * sprite.y + (walking ? Math.sin(elapsed / 88) * .019 : 0);
      const handZ = sprite.z + .22 * Math.cos(heading) + .143 * Math.sin(heading);
      scoop.position.set(handX, handY, handZ);
      scoop.rotation.set(0, heading - Math.PI, -.10);
      if (scooping) {
        const reach = smoothstep(elapsed, 760, 1230) * (1 - smoothstep(elapsed, 1900, 2470));
        origin.copy(drawFromBin).lerp(bin, smoothstep(elapsed, 1070, 1450) * (1 - smoothstep(elapsed, 1570, 1990)));
        scoop.position.lerp(origin, reach);
        scoop.rotation.z -= .26 * reach;
        if (elapsed >= 140 && (elapsed < 910 || elapsed >= 2290 && elapsed < 3110)) {
          hold(hatchHand, iceMaker.panel, iceMaker.grip, camera);
        }
      } else {
        const lift = loading ? smoothstep(elapsed, 90, 660) * (1 - smoothstep(elapsed, 1720, 2210))
          : .35 * smoothstep(progress, .73, 1);
        origin.set(brew.x - .010, brew.y + (drink.iceScoopHeight ?? .283), brew.z + .029);
        scoop.position.lerp(origin, lift);
        scoop.rotation.y *= 1 - lift;
        scoop.rotation.z = lerp(-.10, -1.13, lift);
      }
      if (scoop.visible) hold(scoopHand, scoop, grip, camera);
      for (let i = 0; i < release.length; i++) {
        const age = elapsed - release[i];
        inScoop[i].visible = i < drink.iceCount && (scooping ? drawn : !loading || age < 0);
        if (!loading || i >= drink.iceCount || age < 0) continue;
        if (age >= fall) {
          count++;
          continue;
        }
        const cube = falling[i];
        const size = drink.iceLanding(i, landing);
        effects.worldToLocal(landing);
        effects.worldToLocal(scoop.localToWorld(origin.copy(lip)));
        const progress = age / fall;
        const drop = clamp(progress / .76, 0, 1);
        cube.visible = true;
        cube.position.copy(origin).lerp(landing, drop);
        cube.position.y = lerp(origin.y, landing.y, drop * drop);
        if (progress > .76) cube.position.y += .019 * Math.sin((progress - .76) / .24 * Math.PI);
        cube.rotation.set(.4 + progress * 3, i * 2 + progress, -.3 - progress * 2.2);
        cube.scale.setScalar(lerp(.040 - i * .003, size, progress));
      }
      return count;
    }
  };
}
