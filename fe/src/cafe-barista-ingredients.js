import { MathUtils, MeshLambertMaterial, Vector3 } from './vendor/three.module.min.js';
import { cylinder, groupAt } from './scene-mesh.js';
import { counterReflectionLayer } from './counter-mirror.js';
import { createBaristaHands } from './cafe-barista-hands.js';

const { lerp, smoothstep } = MathUtils;
export const ingredientDurations = { fetchMilk: 3710, fetchAde: 4470, stageMilk: 990 };
const milkPour = { item: 'milk', side: -1, start: 1470, end: 3780 };
const syrupPour = { item: 'syrup', side: -1, start: 720, end: 1850 };
const sodaPour = { item: 'soda', side: 1, start: 2460, end: 4140 };
const pours = { milk: [milkPour], ade: [syrupPour, sodaPour] };
const picks = {
  milk: [['milk', 1100, 2310, -.14]],
  ade: [['syrup', 1080, 2170, -.16], ['soda', 2170, 3310, .17]]
};

export function ingredientRecipe(coffee) {
  if (coffee === 'latte' || coffee === 'matcha' || coffee === 'chocolate') return 'milk';
  if (coffee === 'lemonade') return 'ade';
  return null;
}

export function refrigeratorCrouch(name, elapsed) {
  if (name === 'fetchMilk') return smoothstep(elapsed, 260, 890) * (1 - smoothstep(elapsed, 2200, 2840));
  if (name === 'fetchAde') return smoothstep(elapsed, 260, 890) * (1 - smoothstep(elapsed, 3140, 3760));
  return 0;
}

export function ingredientFill(recipe, elapsed, shot) {
  if (recipe === 'ade') {
    return .22 * smoothstep(elapsed, syrupPour.start, syrupPour.end) + .78 * smoothstep(elapsed, sodaPour.start, sodaPour.end);
  }
  const base = shot ? .22 * smoothstep(elapsed, 480, 1020) : .18;
  return lerp(base, 1, smoothstep(elapsed, milkPour.start, milkPour.end));
}

export function createBaristaIngredients(parent, { fridge, brew }) {
  const props = groupAt(parent);
  props.name = 'barista-fridge-ingredients';
  const { items } = fridge;
  for (const item of Object.values(items)) {
    props.attach(item.model);
    item.home = item.model.position.clone();
  }
  const colors = {
    milk: '#f3e4c5', syrup: '#bf813a',
    soda: new MeshLambertMaterial({ color: '#d8edf0', transparent: true, opacity: .73, depthWrite: false })
  };
  const streams = Object.fromEntries(Object.entries(colors).map(([name, material]) => {
    const stream = cylinder(props, material, 0, 0, 0, .008, 1, 10, .005, false);
    stream.name = `barista-${name}-pour`;
    if (name === 'soda') stream.renderOrder = 23;
    return [name, stream];
  }));
  const foam = new MeshLambertMaterial({ color: '#f4f1d5', transparent: true, opacity: .75, depthWrite: false });
  const fizz = Array.from({ length: 7 }, () => {
    const bubble = cylinder(props, foam, 0, 0, 0, .007, .004, 8, .006, false);
    bubble.name = 'barista-ade-fizz';
    bubble.renderOrder = 24;
    return bubble;
  });
  props.traverse(mesh => { if (mesh.isMesh) mesh.layers.enable(counterReflectionLayer); });
  const [leftHand, rightHand] = createBaristaHands(props, 'barista-ingredient-hand');

  const hand = new Vector3(), exit = new Vector3(), start = new Vector3(), end = new Vector3();
  const up = new Vector3(0, 1, 0);
  let stagedRecipe;

  function resetEffects() {
    for (const stream of Object.values(streams)) stream.visible = false;
    for (const bubble of fizz) bubble.visible = false;
    leftHand.visible = rightHand.visible = false;
  }

  function restoreItem(item) {
    item.model.position.copy(item.home);
    item.model.rotation.set(0, 0, 0);
    item.cap.visible = true;
  }

  function carryAt(sprite, heading, offset, elapsed, walking = false) {
    const reach = walking ? .24 : .22;
    return hand.set(sprite.x + reach * Math.sin(heading) + offset * Math.cos(heading),
      .96 + sprite.y * .23 + (walking ? .018 * Math.sin(elapsed / 85) : 0),
      sprite.z + reach * Math.cos(heading) - offset * Math.sin(heading));
  }

  function placeAtCounter(item, side) {
    item.model.position.set(brew.x + .105 + side * .245, brew.y + .006, brew.z - .024);
    item.model.rotation.set(0, side * -.18, 0);
  }

  function hold(node, model, point) {
    props.worldToLocal(model.localToWorld(node.position.copy(point)));
    node.visible = true;
  }

  function gripItem(item, side) {
    const node = side < 0 ? leftHand : rightHand;
    hold(node, item.model, start.set(side * .043, .114, .028));
  }

  function brewIngredient({ item: name, side, start: from, end: to }, elapsed, motion, height, fill) {
    const item = items[name];
    const stream = streams[name];
    placeAtCounter(item, side);
    if (!motion) return;
    const lift = smoothstep(elapsed, from - 590, from) * (1 - smoothstep(elapsed, to, to + 475));
    const angle = side * (name === 'syrup' ? 1.47 : 1.29);
    end.set(brew.x + .105 + side * .024 + Math.sin(angle) * item.spout.y,
      brew.y + height + .127 - Math.cos(angle) * item.spout.y, brew.z + .026);
    item.model.position.lerp(end, lift);
    item.model.rotation.set(0, 0, angle * lift);
    item.cap.visible = elapsed < from - 210 || elapsed > to + 230;
    if (lift > .04) gripItem(item, side);
    stream.visible = elapsed >= from && elapsed < to;
    if (!stream.visible) return;
    item.model.updateWorldMatrix(true, false);
    start.copy(item.spout).applyMatrix4(item.model.matrixWorld);
    props.worldToLocal(start);
    end.set(brew.x + .105 + side * .024, brew.y + lerp(.035, height - .013, fill), brew.z + .030);
    stream.position.copy(start).lerp(end, .5);
    stream.scale.y = end.distanceTo(start);
    stream.quaternion.setFromUnitVectors(up, start.sub(end).normalize());
  }

  return {
    stage(recipe) { stagedRecipe = recipe; },
    reset() {
      stagedRecipe = null;
      fridge.setOpen(null, 0);
      for (const item of Object.values(items)) restoreItem(item);
      resetEffects();
    },
    update({ name, from, to }, elapsed, sprite, heading, motion, recipe, height, fill, progress, camera) {
      const fetching = name === 'fetchMilk' ? 'milk' : name === 'fetchAde' ? 'ade' : null;
      const carrying = name === 'walk' && (from === 'fetchMilk' || from === 'fetchAde')
        && (to === 'stageMilk' || to === 'stageIceDrink' || to === 'brew');
      const closeAt = fetching === 'milk' ? 2550 : 3330;
      const open = motion && fetching ? smoothstep(elapsed, 180, 930) * (1 - smoothstep(elapsed, closeAt, closeAt + 680)) : 0;
      fridge.setOpen(fetching, open);
      resetEffects();
      for (const item of Object.values(items)) restoreItem(item);
      if (motion) {
        camera.getWorldQuaternion(leftHand.quaternion);
        rightHand.quaternion.copy(leftHand.quaternion);
      }

      if (fetching && motion) {
        for (const [id, when, until, offset] of picks[fetching]) {
          const item = items[id];
          exit.copy(item.home);
          exit.z += .43;
          item.model.position.lerp(exit, smoothstep(elapsed, when, when + 490));
          item.model.position.lerp(carryAt(sprite, heading, offset, elapsed), smoothstep(elapsed, when + 440, until));
          if (elapsed >= when) gripItem(item, offset);
        }
        if (elapsed >= 155 && (elapsed < 1000 || elapsed >= closeAt - 75 && elapsed < closeAt + 680)) {
          const { door, grip } = fridge.handles[fetching];
          hold(fetching === 'milk' ? rightHand : leftHand, door, grip);
        }
      } else if (carrying && recipe) {
        for (const [id, , , offset] of picks[recipe]) {
          const item = items[id];
          item.model.position.copy(carryAt(sprite, heading, offset, elapsed, motion));
          if (to !== 'stageMilk') {
            start.copy(item.model.position);
            placeAtCounter(item, offset < 0 ? -1 : 1);
            item.model.position.lerp(start, 1 - smoothstep(progress, .40, 1));
          }
          if (motion && (to === 'stageMilk' || progress < .96)) gripItem(item, offset);
        }
      } else if (name === 'stageMilk') {
        const item = items.milk;
        placeAtCounter(item, -1);
        item.model.position.lerp(carryAt(sprite, heading, -.14, elapsed), motion ? 1 - smoothstep(elapsed, 80, 810) : 0);
        if (motion && elapsed < 790) gripItem(item, -1);
      } else if (name === 'brew' && recipe) {
        for (const pour of pours[recipe]) brewIngredient(pour, elapsed, motion, height, fill);
        if (recipe === 'ade' && motion && elapsed > sodaPour.start && elapsed < 4450) {
          fizz.forEach((bubble, i) => {
            const age = ((elapsed - sodaPour.start) / 430 + i / fizz.length) % 1;
            const angle = i * 2.39996;
            bubble.visible = true;
            bubble.position.set(brew.x + .105 + Math.sin(angle) * .037, brew.y + lerp(.04, height - .025, fill) + age * .061,
              brew.z + .030 + Math.cos(angle) * .035);
            bubble.scale.setScalar(Math.sin(Math.PI * age));
          });
        }
      } else if (name === 'stageIceDrink' || stagedRecipe) {
        for (const { item, side } of pours[stagedRecipe ?? recipe] ?? []) placeAtCounter(items[item], side);
      }
    }
  };
}
