import * as THREE from './vendor/three.module.min.js';
import { box, cylinder, groupAt, lathe, roundedBlock } from './scene-mesh.js';
import { counterReflectionLayer } from './counter-mirror.js';
import { createBaristaGrinder } from './cafe-barista-grinder.js';
import { createBaristaDessertEffects } from './cafe-barista-desserts.js';

const { lerp, smoothstep } = THREE.MathUtils;
export const machineDuration = 4210;
const extractStart = 1140;
const extractEnd = 3320;

function atStation(parent, { x, y, z }, name) {
  const station = groupAt(parent, x, y, z);
  station.name = name;
  station.visible = false;
  return station;
}

export function createBaristaStationEffects(parent, stations) {
  const { machine: station, brew } = stations;
  const machine = atStation(parent, station, 'barista-espresso');
  const shot = groupAt(parent);
  shot.name = 'barista-shot-cup';
  shot.visible = false;
  lathe(shot, '#f1e5cf', [
    [0, .003], [.044, .003], [.053, .019], [.066, .084], [.061, .093],
    [.055, .091], [.055, .081], [.044, .017], [0, .015]
  ], 0, 0, 0, 16);
  const espresso = cylinder(shot, '#795037', 0, .039, 0, .050, .004, 16, .050, false);
  const grinder = createBaristaGrinder(parent, stations.grind, station);
  const desserts = createBaristaDessertEffects(parent, stations);
  const outletHeight = station.outlet[1] - station.y;
  const streams = [-.026, .026].map(x => {
    const drip = cylinder(machine, '#805233', x * .88, (.075 + outletHeight) / 2, 0,
      .006, outletHeight - .075, 8, .004, false);
    drip.name = 'barista-espresso-stream';
    drip.visible = false;
    return drip;
  });
  const indicator = box(parent, new THREE.MeshBasicMaterial({ color: '#c7de97' }),
    ...station.indicator, .024, .021, .006, false);
  indicator.name = 'barista-espresso-indicator';
  indicator.visible = false;
  const shotPour = cylinder(parent, '#855334', 0, 0, 0, .010, 1, 8, .008, false);
  shotPour.name = 'barista-shot-pour';
  shotPour.visible = false;
  const lip = new THREE.Vector3(.050, .086, 0);
  const span = new THREE.Vector3();
  const up = new THREE.Vector3(0, 1, 0);

  const wipe = atStation(parent, stations.wipe, 'barista-cleaning');
  roundedBlock(wipe, '#8f9978', 0, .015, 0, .184, .024, .123, .012);
  box(wipe, '#b1ba96', -.012, .027, -.03, .152, .007, .028, false);
  parent.traverse(mesh => { if (mesh.isMesh) mesh.layers.enable(counterReflectionLayer); });

  return {
    update(state, elapsed, motion, progress, cupHeight, carryLift, camera) {
      const activity = state.name;
      const transfer = state.shot && motion ? progress : undefined;
      grinder.update(state, elapsed, motion, progress, carryLift);
      desserts.update(state, elapsed, motion, progress, camera);
      machine.visible = activity === 'machine';
      const brewingShot = transfer !== undefined && activity === 'brew';
      const decant = brewingShot && elapsed < 1430;
      const extracting = machine.visible && elapsed >= extractStart && elapsed < extractEnd;
      const carryingShot = transfer !== undefined && activity === 'walk' && state.from === 'machine';
      const waitingForIce = transfer !== undefined && (activity === 'stageIceDrink' || activity === 'scoopIce'
        || activity === 'loadIce' || activity === 'walk' && (state.to === 'scoopIce' || state.to === 'loadIce'));
      shot.visible = machine.visible || carryingShot || waitingForIce || decant;
      indicator.visible = machine.visible && (!motion || extracting);
      shotPour.visible = decant && motion && elapsed >= 480 && elapsed <= 1020;
      for (const stream of streams) stream.visible = extracting && motion;
      wipe.visible = activity === 'wipe';
      if (machine.visible) {
        const traySlide = motion ? smoothstep(elapsed, 0, 940) : 1;
        shot.position.set(station.x, station.y, station.z - .117 * (1 - traySlide));
        shot.rotation.z = 0;
      } else if (carryingShot) {
        shot.position.set(lerp(station.x, brew.x - .025, transfer),
          lerp(station.y, brew.y + .086, transfer) + .085 * Math.sin(transfer * Math.PI),
          lerp(station.z, brew.z + .030, transfer) - .76 * Math.sin(transfer * Math.PI));
        shot.rotation.z = 0;
      } else if (waitingForIce) {
        shot.position.set(brew.x - .025, brew.y + .006, brew.z + .030);
        shot.rotation.z = 0;
      } else if (decant) {
        const tilted = motion ? smoothstep(elapsed, 240, 480) * (1 - smoothstep(elapsed, 1030, 1370)) : 0;
        const lift = cupHeight > .14 ? .006 + .080 * smoothstep(elapsed, 60, 240) : .086;
        shot.position.set(brew.x - .025 + .029 * tilted, brew.y + lift + .177 * tilted, brew.z + .030);
        shot.rotation.z = -1.02 * tilted;
        if (shotPour.visible) {
          const origin = span.copy(lip).applyQuaternion(shot.quaternion).add(shot.position);
          shotPour.position.copy(origin);
          span.set(brew.x + .105, brew.y + cupHeight, brew.z + .030).sub(shotPour.position);
          shotPour.position.addScaledVector(span, .5);
          shotPour.scale.y = span.length();
          shotPour.quaternion.setFromUnitVectors(up, span.normalize());
        }
      }
      if (shot.visible) {
        const fill = !motion ? 1 : machine.visible ? smoothstep(elapsed, extractStart, extractEnd)
          : decant ? 1 - smoothstep(elapsed, 480, 1020) : 1;
        espresso.position.y = .021 + .055 * fill;
        espresso.scale.set(.81 + .19 * fill, 1, .81 + .19 * fill);
      }
      if (wipe.visible) {
        const stroke = motion ? Math.sin(elapsed / 470) : 0;
        wipe.position.x = stations.wipe.x + .30 * stroke;
        wipe.position.z = stations.wipe.z + (motion ? .066 * Math.sin(elapsed / 290) : 0);
        wipe.rotation.y = .16 * stroke;
      }
    }
  };
}
