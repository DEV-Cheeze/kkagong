import { MathUtils, Vector3 } from './vendor/three.module.min.js';
import { groupAt, roundedBlock } from './scene-mesh.js';

const { clamp, lerp, smoothstep } = MathUtils;
const bakeDuration = 21000;
export const ovenDurations = { loadOven: 4210, unloadOven: 4940 };

export function ovenPose(name, elapsed) {
  const loading = name === 'loadOven';
  const crouch = loading ? smoothstep(elapsed, 240, 1080) * (1 - smoothstep(elapsed, 2490, 3290))
    : smoothstep(elapsed, 210, 1050) * (1 - smoothstep(elapsed, 2000, 2600));
  return { crouch, step: loading ? 0 : smoothstep(elapsed, 2620, 3830) };
}

export function createBaristaOven(station) {
  const { model, door, tray, shelf, landing, setState, setBake } = station;
  const mitts = [-1, 1].map(side => {
    const mitt = groupAt(model);
    mitt.name = 'barista-oven-mitt';
    roundedBlock(mitt, '#b27b58', 0, 0, 0, .091, .075, .104, .024, false);
    roundedBlock(mitt, '#e5c593', 0, .004, .047, .076, .064, .045, .011, false);
    roundedBlock(mitt, '#ce9969', side * .046, -.008, -.014, .034, .048, .058, .013, false);
    return mitt;
  });
  const carried = new Vector3(0, .710, 1.025);
  const atDoor = new Vector3(0, shelf.y, 1.01);
  const handle = new Vector3(.252, .606, .134);
  let started = null;
  let bakedTrayOnCounter = false;

  function gripTray(mitt, offset) {
    mitt.visible = true;
    mitt.position.copy(tray.position);
    mitt.position.x += offset;
    mitt.position.y += .028;
    mitt.position.z += .103;
    mitt.rotation.x = -.16;
  }

  return {
    get occupied() { return started !== null; },
    get readyAt() { return started === null ? Infinity : started + bakeDuration; },
    finish(name, time) {
      if (name === 'loadOven') {
        started = time - 690;
        bakedTrayOnCounter = false;
      } else {
        started = null;
        bakedTrayOnCounter = true;
      }
    },
    update(name, elapsed, now) {
      const loading = name === 'loadOven';
      const unloading = name === 'unloadOven';
      let open = 0;
      const bakeAge = started === null ? 0 : Math.max(0, now - started);
      let power = started === null ? 0 : bakeAge < bakeDuration ? .93 + .035 * Math.sin(bakeAge / 420) : .69;
      let dough = started === null ? Number(bakedTrayOnCounter) : smoothstep(bakeAge, 300, bakeDuration - 1000);
      tray.visible = loading || unloading || started !== null || bakedTrayOnCounter;
      tray.position.copy(bakedTrayOnCounter && started === null ? landing : shelf);
      for (const mitt of mitts) mitt.visible = false;
      if (loading) {
        open = smoothstep(elapsed, 180, 870) * (1 - smoothstep(elapsed, 2430, 3220));
        const lower = smoothstep(elapsed, 850, 1440);
        const insert = smoothstep(elapsed, 1440, 2310);
        tray.position.copy(carried).lerp(atDoor, lower).lerp(shelf, insert);
        dough = 0;
        power = .58 * open + .95 * smoothstep(elapsed, 3460, 4150);
      } else if (unloading) {
        open = smoothstep(elapsed, 180, 860) * (1 - smoothstep(elapsed, 2270, 3020));
        const pull = smoothstep(elapsed, 1000, 1820);
        const lift = smoothstep(elapsed, 1730, 2460);
        const setDown = smoothstep(elapsed, 3860, 4670);
        const { step } = ovenPose(name, elapsed);
        tray.position.copy(shelf).lerp(atDoor, pull);
        tray.position.x = landing.x * step;
        tray.position.y = lerp(tray.position.y, landing.y + .13, lift);
        tray.position.lerp(landing, setDown);
        dough = 1;
        power = .72 * (1 - smoothstep(elapsed, 2320, 3500));
      }
      setBake(clamp(dough, 0, 1));
      setState(open, power, bakeAge);
      if (loading || unloading) {
        const holding = loading ? elapsed < 2220 : elapsed >= 1020 && elapsed < 4670;
        if (holding) {
          gripTray(mitts[0], -.202);
          gripTray(mitts[1], .202);
        }
        if (elapsed >= 130 && (elapsed < 880 || loading && elapsed >= 2430 && elapsed < 3230
          || unloading && elapsed >= 2320 && elapsed < 2990)) {
          // Follow the physical handle as the door rotates toward the aisle.
          mitts[1].visible = true;
          mitts[1].rotation.x = -door.rotation.x * .62;
          mitts[1].position.copy(handle).applyQuaternion(door.quaternion).add(door.position);
        } else if (loading && elapsed >= 3290 && elapsed < 3760) {
          mitts[1].visible = true;
          mitts[1].rotation.x = -.24;
          mitts[1].position.set(.062, .825, .465 - .043 * Math.sin(Math.PI * (elapsed - 3290) / 470));
        }
      }
    }
  };
}
