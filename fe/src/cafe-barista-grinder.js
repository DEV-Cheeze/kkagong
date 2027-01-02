import { MathUtils, MeshBasicMaterial, Vector3 } from './vendor/three.module.min.js';
import { box, cylinder } from './scene-mesh.js';
import { buildPortafilter } from './furniture/cafe-espresso-machine.js';

const { lerp, smoothstep } = MathUtils;
export const grindDuration = 3220;
const grindStart = 690;
const grindEnd = 2520;
export const grindProgress = elapsed => smoothstep(elapsed, grindStart, grindEnd);

export function createBaristaGrinder(parent, grinder, machine) {
  const filter = buildPortafilter(parent);
  filter.name = 'barista-portafilter';
  filter.visible = false;
  const grounds = cylinder(filter, '#5c3827', 0, .019, 0, .048, .006, 14, .048, false);
  grounds.name = 'barista-ground-coffee';
  const light = box(parent, new MeshBasicMaterial({ color: '#79b9cf' }),
    ...grinder.display, .072, .011, .003, false);
  light.name = 'barista-grinder-display';
  light.visible = false;
  const particles = Array.from({ length: 6 }, (_, i) => {
    const particle = box(parent, i % 2 ? '#9d6e4d' : '#513021', 0, 0, 0, .009, .010, .008, false);
    particle.name = 'barista-grinding-particle';
    particle.visible = false;
    return particle;
  });

  const basket = new Vector3(...grinder.basket);
  const outlet = new Vector3(...grinder.outlet);
  const pickup = basket.clone().add(new Vector3(0, .102, -.202));
  const groupHead = new Vector3(...machine.filter);
  const machineEntry = groupHead.clone().add(new Vector3(0, -.074, -.242));
  const particleTarget = basket.clone().add(new Vector3(0, .022, 0));

  return {
    update({ name, to }, elapsed, motion, progress, carryLift) {
      const grinding = name === 'grind';
      const carrying = name === 'walk' && to === 'machine';
      const extracting = name === 'machine';
      const running = grinding && motion && elapsed >= grindStart && elapsed < grindEnd;
      filter.visible = grinding || carrying || extracting;
      light.visible = running;
      for (const particle of particles) particle.visible = running;
      if (!filter.visible) return;
      filter.rotation.y = 0;
      if (grinding) {
        const movedIn = motion ? smoothstep(elapsed, 0, grindStart) : 1;
        const movedOut = motion ? smoothstep(elapsed, grindEnd, grindDuration) : 0;
        filter.position.copy(pickup).lerp(basket, movedIn * (1 - movedOut));
        const dose = motion ? grindProgress(elapsed) : 1;
        grounds.visible = dose > 0;
        grounds.scale.set(.36 + .64 * dose, 1, .36 + .64 * dose);
        grounds.position.y = .012 + .007 * dose;
        if (running) particles.forEach((particle, index) => {
          const t = ((elapsed - grindStart) / 175 + index / particles.length) % 1;
          particle.position.copy(outlet).lerp(particleTarget, t);
          particle.position.x += (index - 2.5) * .006 * t;
          particle.rotation.z = t * 3 + index;
        });
      } else if (carrying) {
        const handX = lerp(grinder.staffX, machine.staffX, progress) - .44;
        const handZ = lerp(grinder.staffZ, machine.staffZ, progress);
        const withdraw = smoothstep(progress, 0, .16);
        const lower = smoothstep(progress, .15, .31);
        const raise = smoothstep(progress, .69, .86);
        const reach = smoothstep(progress, .85, 1);
        filter.position.set(
          lerp(lerp(pickup.x, handX, withdraw), machineEntry.x, raise),
          lerp(lerp(pickup.y, .90 + carryLift, lower), machineEntry.y, raise),
          lerp(lerp(pickup.z, handZ, withdraw), machineEntry.z, reach)
        );
        filter.rotation.y = lerp(-1.35 * withdraw, .76, raise);
        grounds.visible = true;
      } else {
        const inserted = motion ? smoothstep(elapsed, 0, 650) : 1;
        const locked = motion ? smoothstep(elapsed, 510, 970) : 1;
        filter.position.copy(machineEntry).lerp(groupHead, inserted);
        filter.rotation.y = .76 * (1 - locked);
        grounds.visible = inserted < .98;
      }
      if (!grinding) {
        grounds.scale.set(1, 1, 1);
        grounds.position.y = .019;
      }
    }
  };
}
