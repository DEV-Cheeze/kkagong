import { MathUtils, Vector3 } from './vendor/three.module.min.js';
import { groupAt, rod } from './scene-mesh.js';
import { displayPlate } from './furniture/desserts/display-dish.js';
import { createBaristaHands } from './cafe-barista-hands.js';

const { lerp, smoothstep } = MathUtils;
export const dessertDurations = { serveDessert: 4100, tidyDesserts: 4660, offerDessert: 4250 };

export function createBaristaDessertEffects(parent, stations) {
  const { bakery, serveDessert, offerDessert } = stations;
  const plate = groupAt(parent);
  plate.name = 'barista-dessert-plate';
  plate.visible = false;
  displayPlate(plate, .171);
  const tongs = groupAt(parent);
  tongs.name = 'barista-dessert-tongs';
  tongs.visible = false;
  for (const side of [-1, 1]) {
    rod(tongs, '#b0b0a7', [side * .012, .019, -.217], [side * .047, .005, -.041], .007, 8, false);
    rod(tongs, '#d4c9b7', [side * .047, .005, -.041], [side * .048, -.010, .032], .010, 8, false);
  }
  rod(tongs, '#756b5a', [-.024, .018, -.217], [.024, .018, -.217], .008, 8, false);
  const hands = createBaristaHands(parent, 'barista-dessert-hand');

  const stock = bakery.pastries.map(model => ({ model, home: model.position.clone(), yaw: model.rotation.y }));
  const serving = stock[0];
  const pickup = bakery.model.localToWorld(serving.home.clone());
  const exit = bakery.model.localToWorld(serving.home.clone().setZ(bakery.rearZ - .18).add(new Vector3(0, .060, 0)));
  const plated = new Vector3(serveDessert.staffX - .19, offerDessert.y + .15, exit.z - .11);
  const carryStart = new Vector3(serveDessert.staffX + .22, offerDessert.y + .19, serveDessert.staffZ + .46);
  const carryEnd = new Vector3(offerDessert.staffX + .19, carryStart.y, offerDessert.staffZ + .46);
  const delivery = new Vector3(offerDessert.x, offerDessert.y, offerDessert.z);
  const point = new Vector3();

  function movePastry(point, yaw = serving.yaw) {
    bakery.model.worldToLocal(serving.model.position.copy(point));
    serving.model.rotation.y = yaw;
  }

  function readyPlate(point, yaw = 0) {
    plate.visible = true;
    plate.position.copy(point);
    plate.rotation.y = yaw;
  }

  function platePastry(yaw) {
    point.copy(plate.position);
    point.y += .017;
    movePastry(point, yaw);
  }

  return {
    update({ name, to }, elapsed, motion, progress, camera) {
      bakery.door.position.x = 0;
      plate.visible = tongs.visible = false;
      for (const hand of hands) hand.visible = false;
      for (const { model, home, yaw } of stock) {
        model.position.copy(home);
        model.rotation.y = yaw;
      }
      if (!motion) return;

      if (name === 'serveDessert') {
        const open = smoothstep(elapsed, 180, 830) * (1 - smoothstep(elapsed, 2480, 3170));
        bakery.door.position.x = -bakery.travel * open;
        const lift = smoothstep(elapsed, 1310, 1630);
        const withdraw = smoothstep(elapsed, 1580, 2270);
        const setDown = smoothstep(elapsed, 2340, 3160);
        readyPlate(point.copy(plated).lerp(carryStart, smoothstep(elapsed, 3260, 4100)));
        point.copy(pickup).lerp(exit, withdraw);
        point.y += .06 * lift * (1 - withdraw);
        point.x = lerp(point.x, plate.position.x, setDown);
        point.y = lerp(point.y, plate.position.y + .017, setDown);
        point.z = lerp(point.z, plate.position.z, setDown);
        movePastry(point, lerp(serving.yaw, -.18, setDown));
        if (elapsed >= 770 && elapsed < 3150) {
          tongs.visible = true;
          const reach = smoothstep(elapsed, 770, 1270);
          tongs.position.copy(point);
          tongs.position.y += .052 + .064 * (1 - reach);
          tongs.position.z -= .295 * (1 - reach);
          tongs.rotation.set(-.14 * (1 - setDown), serveDessert.heading - .10 * setDown, .04);
        }
      } else if (name === 'walk' && to === 'offerDessert') {
        point.copy(carryStart).lerp(carryEnd, progress);
        point.y += .023 * Math.sin(elapsed / 118) * Math.sin(progress * Math.PI);
        readyPlate(point, -.18);
        platePastry(-.18);
      } else if (name === 'offerDessert') {
        const reach = smoothstep(elapsed, 240, 1570);
        point.copy(carryEnd).lerp(delivery, reach);
        point.y += .058 * Math.sin(reach * Math.PI);
        readyPlate(point, -.18 * (1 - reach));
        platePastry(plate.rotation.y);
      } else if (name === 'tidyDesserts') {
        const open = smoothstep(elapsed, 140, 820) * (1 - smoothstep(elapsed, 3780, 4450));
        bakery.door.position.x = -bakery.travel * open;
        for (const [index, { model, home, yaw }] of stock.entries()) {
          const time = elapsed - 990 - index * 1380;
          if (time < -120 || time >= 1320) continue;
          const grip = smoothstep(time, 30, 410) * (1 - smoothstep(time, 900, 1230));
          const offset = index ? -.042 : .052;
          model.position.set(home.x + offset * grip, home.y + .041 * grip, home.z - .057 * grip);
          model.rotation.y = yaw + .16 * grip;
          tongs.visible = true;
          model.getWorldPosition(tongs.position);
          const reach = smoothstep(time, -120, 155) * (1 - smoothstep(time, 1030, 1320));
          tongs.position.y += .035 + .087 * (1 - reach);
          tongs.position.z -= .21 * (1 - reach);
          tongs.rotation.set(-.12, serveDessert.heading + .23 * grip, -.06 * grip);
        }
      }
      if (tongs.visible) {
        const hand = hands[1];
        hand.visible = true;
        hand.position.copy(tongs.localToWorld(point.set(0, .028, -.199)));
        hand.quaternion.copy(camera.quaternion);
      } else if ((name === 'walk' && to === 'offerDessert') || (name === 'offerDessert' && elapsed < 1510)) {
        for (const [i, hand] of hands.entries()) {
          hand.visible = true;
          hand.position.copy(plate.localToWorld(point.set(i === 0 ? -.141 : .141, .028, -.014)));
          hand.quaternion.copy(camera.quaternion);
        }
      }
    }
  };
}
