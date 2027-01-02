import { MathUtils, Vector3 } from './vendor/three.module.min.js';
import { groupAt, lathe, rod } from './scene-mesh.js';
import { grindProgress } from './cafe-barista-grinder.js';
import { buildCoffeeBeanStack, makeCoffeeBean } from './furniture/cafe-coffee-beans.js';

const { lerp, smoothstep } = MathUtils;
const capacity = 4;
const fallTime = 330;
const dischargeStart = 5360;
const dischargeEnd = 6330;
const collectStart = 7530;
const collectEnd = 8250;
export const beanDurations = { scoopBeans: 2450, roastBeans: 9240, refillBeans: 2960 };
export const nextBeanTask = { scoopBeans: 'roastBeans', roastBeans: 'refillBeans', refillBeans: 'grind' };

export function createBaristaBeans(parent, stations) {
  const { scoopBeans: storage, roastBeans: roaster, refillBeans: grinder, grind } = stations;
  const sackMouth = new Vector3(...storage.mouth);
  const roastMouth = new Vector3(...roaster.hopper);
  const chute = new Vector3(...roaster.chute);
  const cooling = new Vector3(...roaster.cooling);
  const grinderMouth = new Vector3(...grinder.mouth);
  const cup = groupAt(parent);
  cup.name = 'barista-bean-scoop';
  lathe(cup, '#aaa8a0', [[0,0],[.086,0],[.102,.015],[.128,.111],[.128,.125],[.119,.128],[.100,.109],[.078,.024],[0,.021]],
    0, 0, 0, 24, false);
  rod(cup, '#aaa397', [0,.084,-.089],[0,.075,-.238], .019, 12, false);
  rod(cup, '#5b4a3a', [0,.076,-.169],[0,.076,-.245], .023, 12, false);
  const charge = buildCoffeeBeanStack(groupAt(cup, 0, .024, 0), {
    name: 'barista-scoop-coffee-beans', radiusAt: height => .079 + height * .26,
    layers: 5, size: .017, seed: 821
  });
  const flights = Object.fromEntries(['green', 'roasted'].map(tone => [tone,
    Array.from({ length: 12 }, (_, i) => {
      const bean = makeCoffeeBean(parent, tone, .011 + i % 4 * .0018);
      bean.name = 'barista-transferring-coffee-bean';
      return bean;
    })
  ]));
  const particles = Object.values(flights).flat();
  cup.visible = false;
  for (const particle of particles) particle.visible = false;
  const carry = new Vector3();
  const lip = new Vector3();
  const endpoint = new Vector3();
  let stock = 0;

  function loadCup(quantity, raw) {
    charge.setFill(quantity, 0, 0, raw ? 'green' : 'roasted');
  }

  function stream(from, to, elapsed, start, end, tone, spread = .018) {
    const interval = 390;
    for (const [i, particle] of flights[tone].entries()) {
      const first = start + i * 29;
      const emission = first + Math.floor((Math.min(elapsed, end) - first) / interval) * interval;
      const progress = (elapsed - emission) / fallTime;
      particle.visible = emission >= first && progress < 1;
      if (!particle.visible) continue;
      particle.position.copy(from).lerp(to, progress);
      particle.position.y = lerp(from.y, to.y, progress ** 1.65);
      particle.position.x += Math.sin(i * 2.2) * (spread * progress + .018 * Math.sin(Math.PI * progress));
      particle.position.z += Math.cos(i * 2.6) * (spread * progress + .015 * Math.sin(Math.PI * progress));
      particle.rotation.set(progress * 4, i * 2, progress * 5);
    }
  }

  return {
    get needsRefill() { return stock < .999; },
    finish(name, elapsed) {
      if (name === 'refillBeans') stock = capacity;
      if (name === 'grind') stock = Math.max(0, stock - grindProgress(elapsed));
    },
    update({ name, to }, elapsed, sprite, heading, motion) {
      const walking = name === 'walk' && Object.hasOwn(nextBeanTask, to);
      const scooping = name === 'scoopBeans';
      const roasting = name === 'roastBeans';
      const refilling = name === 'refillBeans';
      const grinding = name === 'grind';
      const lid = refilling ? smoothstep(elapsed, 150, 730) * (1 - smoothstep(elapsed, 2130, 2830)) : 0;
      const refill = refilling ? smoothstep(elapsed, 990, 2180) : 0;
      const dose = grinding ? grindProgress(elapsed) : 0;
      grind.setBeans(lerp(stock, capacity, refill) / capacity - dose / capacity, motion && dose > 0 && dose < 1, elapsed, lid);
      const collected = smoothstep(elapsed, collectStart, collectEnd);
      const cooled = roasting ? smoothstep(elapsed, dischargeStart + fallTime, dischargeEnd + fallTime) * (1 - collected) : 0;
      roaster.update(roasting && elapsed > 1350 && elapsed < collectStart, cooled, elapsed);

      for (const particle of particles) particle.visible = false;
      cup.visible = scooping || roasting || refilling || walking;
      if (!cup.visible) return;
      carry.set(sprite.x + .20 * Math.sin(heading) - .13 * Math.cos(heading),
        .94 + sprite.y + (walking && motion ? .038 * Math.sin(elapsed / 92) : 0),
        sprite.z + .20 * Math.cos(heading) + .13 * Math.sin(heading));
      cup.position.copy(carry);
      cup.rotation.set(-.10, heading, -.065);
      if (scooping) {
        const reach = smoothstep(elapsed, 240, 1000) * (1 - smoothstep(elapsed, 1320, 2200));
        endpoint.copy(sackMouth); endpoint.y -= .05;
        cup.position.lerp(endpoint, reach);
        cup.rotation.x += .68 * reach;
        loadCup(smoothstep(elapsed, 1000, 1600), true);
      } else if (roasting) {
        const reach = smoothstep(elapsed, 70, 830) * (1 - smoothstep(elapsed, 1530, 2100));
        const pour = smoothstep(elapsed, 740, 1250) * (1 - smoothstep(elapsed, 1400, 1730));
        const collect = smoothstep(elapsed, 7030, collectStart) * (1 - smoothstep(elapsed, collectEnd, 9130));
        endpoint.copy(roastMouth); endpoint.y += .235; endpoint.z += .126;
        cup.position.lerp(endpoint, reach);
        endpoint.copy(cooling); endpoint.x += lerp(-.10, .07, collected);
        cup.position.lerp(endpoint, collect);
        cup.rotation.x = -.1 - .98 * pour + collect * lerp(.29, -.03, collected);
        cup.visible = elapsed < 2100 || elapsed >= 7030;
        loadCup(elapsed < 3000 ? 1 - smoothstep(elapsed, 890, 1480) : collected, elapsed < 3000);
        if (elapsed < 1980) stream(lip.copy(cup.localToWorld(endpoint.set(0,.111,-.079))), roastMouth, elapsed, 890, 1650, 'green');
        else if (elapsed < dischargeEnd + fallTime) {
          endpoint.copy(cooling); endpoint.y -= .047 - .028 * cooled;
          stream(chute, endpoint, elapsed, dischargeStart, dischargeEnd, 'roasted', .079);
        }
      } else if (refilling) {
        const reach = smoothstep(elapsed, 260, 990) * (1 - smoothstep(elapsed, 2080, 2780));
        endpoint.copy(grinderMouth).add(new Vector3(0, .229, -.13));
        cup.position.lerp(endpoint, reach);
        cup.rotation.x = -.1 + 1.16 * smoothstep(elapsed, 870, 1450) * (1 - smoothstep(elapsed, 1990, 2300));
        loadCup(1 - refill, false);
        stream(lip.copy(cup.localToWorld(endpoint.set(0,.111,.082))), grinderMouth, elapsed, 990, 2250, 'roasted');
      } else {
        loadCup(to === 'scoopBeans' ? 0 : 1, to !== 'refillBeans');
      }
    }
  };
}
