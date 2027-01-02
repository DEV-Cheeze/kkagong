import * as THREE from './vendor/three.module.min.js';
import { canvasTexture, cylinder, groupAt, lathe, rod } from './scene-mesh.js';
import { createCoffeeCup } from './coffee-models.js';
import { coffeeDetails } from './coffee-menu.js';
import { fullCupMs } from './coffee-state.js';
import { counterReflectionLayer } from './counter-mirror.js';
import { createBaristaStationEffects, machineDuration } from './cafe-barista-stations.js';
import { grindDuration } from './cafe-barista-grinder.js';
import { dessertDurations } from './cafe-barista-desserts.js';
import { createBaristaOven, ovenDurations, ovenPose } from './cafe-barista-oven.js';
import { beanDurations, createBaristaBeans, nextBeanTask } from './cafe-barista-beans.js';
import { createBaristaIngredients, ingredientDurations, ingredientFill, ingredientRecipe, refrigeratorCrouch } from './cafe-barista-ingredients.js';
import { createBaristaIce, iceDurations, iceMakerCrouch } from './cafe-barista-ice.js';

const frameSize = 64;
const footRow = 58;
const spriteSize = 2.58;
const firstPersonLift = .36;
const actionFrames = 8;
const frameMs = 188;
const brewDuration = 6200;
const pourStart = 1520;
const pourEnd = 3870;
const walkSpeed = .00112;
const speechDuration = 4600;
const serveDrinkAt = 4650;
const idleTasks = ['grind', 'wipe', 'serveDessert', 'tidyDesserts', 'loadOven'];
const taskDuration = { grind: grindDuration, machine: machineDuration, brew: brewDuration, wipe: 4800,
  ...dessertDurations, ...ovenDurations, ...beanDurations, ...ingredientDurations, ...iceDurations };
const { smoothstep, lerp } = THREE.MathUtils;

function walkRoute(x, z, destination, storagePath) {
  const [aisle, inside] = storagePath;
  const route = [];
  if (z < inside.z + .31 && destination.staffZ > aisle.z - .30) route.push(inside, aisle);
  if (z > inside.z + .31 && destination.staffZ < inside.z + .31) route.push(aisle, inside);
  route.push({ x: destination.staffX, z: destination.staffZ });
  let distance = 0;
  const segments = [];
  for (const point of route) {
    const length = Math.hypot(point.x - x, point.z - z);
    if (length > .001) segments.push({ x, z, point, start: distance, end: distance + length });
    distance += length;
    ({ x, z } = point);
  }
  return { segments, distance };
}

function drawSmile(ctx) {
  ctx.fillStyle = '#704333';
  ctx.fillRect(29, 34, 1, 2);
  ctx.fillRect(34, 34, 1, 2);
  ctx.fillRect(30, 36, 4, 1);
  ctx.fillStyle = '#fee0bc';
  ctx.fillRect(30, 35, 4, 1);
}

function spriteFrames(sheet) {
  // PixelLab atlas: eight directions from south clockwise, with standing, working and walking rows.
  const textures = new Map();
  return (direction, pose, smiling = false) => {
    const key = smiling ? 'smile' : pose * 8 + direction;
    if (!textures.has(key)) {
      textures.set(key, canvasTexture(frameSize, frameSize, ctx => {
        ctx.drawImage(sheet, direction * frameSize, pose * frameSize, frameSize, frameSize, 0, 0, frameSize, frameSize);
        if (smiling) drawSmile(ctx);
      }));
    }
    return textures.get(key);
  };
}

function milkPitcher(parent) {
  const pitcher = groupAt(parent);
  pitcher.name = 'barista-pitcher';
  lathe(pitcher, '#c5bdaf', [
    [0, .004], [.047, .004], [.058, .021], [.060, .056], [.057, .145], [.052, .154],
    [.047, .149], [.044, .137], [.045, .041], [0, .034]
  ], 0, 0, 0, 18);
  rod(pitcher, '#a49b8d', [-.044, .116, 0], [-.087, .106, 0], .008, 8);
  rod(pitcher, '#a49b8d', [-.087, .106, 0], [-.085, .068, 0], .008, 8);
  rod(pitcher, '#a49b8d', [-.085, .068, 0], [-.049, .053, 0], .008, 8);
  rod(pitcher, '#d2c7b4', [.044, .144, 0], [.077, .159, 0], .009, 8);
  return pitcher;
}

export function createCafeBarista(parent, stations, sheet) {
  const texture = spriteFrames(sheet);
  const group = groupAt(parent);
  group.name = 'cafe-barista';
  const geometry = new THREE.PlaneGeometry(spriteSize, spriteSize)
    .translate(0, (footRow / frameSize - .5) * spriteSize, 0);
  const material = new THREE.MeshBasicMaterial({
    map: texture(0, 0), alphaTest: .5, side: THREE.DoubleSide, toneMapped: false
  });
  const sprite = new THREE.Mesh(geometry, material);
  sprite.name = 'barista-sprite';
  sprite.rotation.order = 'YXZ';
  sprite.position.set(stations.brew.staffX, 0, stations.brew.staffZ);
  group.add(sprite);
  const counter = groupAt(group, stations.brew.x, stations.brew.y, stations.brew.z);
  const pitcher = milkPitcher(counter);
  const stream = cylinder(counter, '#8a563b', 0, 0, 0, .012, 1, 8, .008, false);
  stream.name = 'barista-pour-stream';
  stream.visible = false;
  const coffeeStream = stream.material;
  const waterStream = new THREE.MeshLambertMaterial({ color: '#dceff0', transparent: true, depthWrite: false, opacity: .72 });
  counter.traverse(mesh => { if (mesh.isMesh) mesh.layers.enable(counterReflectionLayer); });
  const effects = createBaristaStationEffects(groupAt(group), stations);
  const oven = createBaristaOven(stations.loadOven);
  const beans = createBaristaBeans(groupAt(group), stations);
  const ingredients = createBaristaIngredients(group, stations);
  const ice = createBaristaIce(group, stations);
  const aim = new THREE.Vector3();
  const spout = new THREE.Vector3();
  const up = new THREE.Vector3(0, 1, 0);
  let drink;
  let kind;
  let recipe;
  let iced = false;
  const drinks = new Map();
  let pendingInteraction;
  let entryWelcome;
  let localOrder;
  let activeOrder;
  let orderGauge;
  let speech;
  const remainingTasks = [];
  let lastIdleTask;
  const openedAt = performance.now();
  let activity = { name: 'idle', since: openedAt, until: openedAt + 4200, heading: 0 };

  function prepareDrink(choice) {
    if (!drinks.has(choice)) {
      const upcoming = createCoffeeCup(counter, choice, { prepareIce: coffeeDetails(choice).temperature === 'ice' });
      upcoming.model.name = 'barista-counter-cup';
      upcoming.model.position.set(.105, 0, .03);
      upcoming.model.rotation.y = -.5;
      upcoming.model.traverse(mesh => { if (mesh.isMesh) mesh.layers.enable(counterReflectionLayer); });
      drinks.set(choice, upcoming);
    }
    return drinks.get(choice);
  }

  function selectDrink(choice) {
    if (kind === choice) return;
    if (drink) drink.model.visible = false;
    const { coffee, temperature } = coffeeDetails(choice);
    kind = choice;
    recipe = ingredientRecipe(coffee);
    iced = temperature === 'ice';
    drink = prepareDrink(choice);
    drink.model.position.z = .03;
    drink.setIceCount(iced ? 0 : drink.iceCount);
  }

  function begin(name, now, animate, shot = false) {
    const station = stations[name];
    if (!station) {
      activity = { name, since: now, until: now + 6200 + Math.random() * 5000, heading: 0 };
      return;
    }
    const route = walkRoute(sprite.position.x, sprite.position.z, station, stations.storagePath);
    const duration = route.distance / walkSpeed;
    if (animate && duration > 40) {
      activity = { name: 'walk', from: activity.name, to: name, since: now, until: now + duration, heading: station.heading, route, shot };
    } else {
      sprite.position.x = station.staffX;
      sprite.position.z = station.staffZ;
      activity = { name, since: now, until: now + taskDuration[name], heading: station.heading, shot };
    }
  }

  function firstCoffeeTask() {
    return beans.needsRefill ? 'scoopBeans' : 'grind';
  }

  function nextCoffeeTask(name, animate) {
    const pourTask = iced && animate ? 'stageIceDrink' : 'brew';
    if (Object.hasOwn(nextBeanTask, name)) return nextBeanTask[name];
    switch (name) {
      case 'fetchMilk': return coffeeDetails(kind).coffee === 'latte' ? 'stageMilk' : pourTask;
      case 'fetchAde':
      case 'machine': return pourTask;
      case 'stageMilk': return firstCoffeeTask();
      case 'grind': return 'machine';
      case 'stageIceDrink': return animate ? 'scoopIce' : 'brew';
      case 'scoopIce': return animate ? 'loadIce' : 'brew';
      case 'loadIce': return 'brew';
    }
  }

  function measureOrder(first, animate) {
    const timings = new Map();
    let { x, z } = sprite.position;
    let total = 0;
    for (let name = first; name; name = nextCoffeeTask(name, animate)) {
      const station = stations[name];
      const walk = animate ? walkRoute(x, z, station, stations.storagePath).distance / walkSpeed : 0;
      const walkMs = walk > 40 ? walk : 0;
      const workMs = name === 'brew' ? serveDrinkAt : taskDuration[name];
      timings.set(name, { start: total, walkMs, workMs });
      total += walkMs + workMs;
      x = station.staffX;
      z = station.staffZ;
    }
    return { timings, total, progress: 0 };
  }

  function updateOrderGauge(elapsed, walkProgress, iceFraction) {
    const walking = activity.name === 'walk';
    const timing = orderGauge.timings.get(walking ? activity.to : activity.name);
    let phase;
    if (timing) {
      const { start, walkMs, workMs } = timing;
      const spent = walking ? walkMs * walkProgress : walkMs + Math.min(elapsed, workMs);
      orderGauge.progress = Math.max(orderGauge.progress, Math.min(.995, (start + spent) / orderGauge.total));
      // The receipt can keep painting between 3D frames, up to the current step's boundary.
      phase = {
        level: Math.min(.995, (start + walkMs + (walking ? 0 : workMs)) / orderGauge.total),
        until: walking ? activity.until : activity.since + workMs
      };
    }
    localOrder.onProgress?.(orderGauge.progress, iceFraction, phase);
  }

  function startOrder(order, now, animate) {
    activeOrder = order;
    selectDrink(order.drink);
    const { coffee } = coffeeDetails(order.drink);
    const first = recipe ? (recipe === 'milk' ? 'fetchMilk' : 'fetchAde')
      : coffee === 'americano' ? firstCoffeeTask() : 'brew';
    orderGauge = order.orderId ? measureOrder(first, animate) : null;
    begin(first, now, animate);
  }

  function resetOrder(now) {
    if (activeOrder) {
      if (activity.name === 'grind') beans.finish('grind', now - activity.since);
      begin('idle', now, false);
      activeOrder = null;
      orderGauge = null;
    }
    ingredients.reset();
    ice.reset();
  }

  function clearGuestInteractions() {
    pendingInteraction = null;
    entryWelcome = null;
    speech = null;
    // A drink being prepared for this user survives changes of view or room.
    if (!localOrder || activeOrder !== localOrder) resetOrder(performance.now());
  }

  function advance(now, animate, canRespond) {
    if (pendingInteraction && (Date.now() - pendingInteraction.receivedAt >= speechDuration
      || pendingInteraction.isCurrent?.() === false)) pendingInteraction = null;
    if (speech && (now >= speech.until || speech.isCurrent?.() === false
      || (speech.brief && pendingInteraction))) speech = null;
    if (activeOrder && (activeOrder.isCurrent?.() === false
      || (!activeOrder.announced && pendingInteraction?.guestKey === activeOrder.guestKey))) resetOrder(now);
    if (activity.name === 'loadOven' || activity.name === 'unloadOven') {
      if (now < activity.until) return;
      oven.finish(activity.name, activity.until);
      begin('idle', now, animate);
    }
    if (canRespond && localOrder && localOrder !== activeOrder) {
      resetOrder(now);
      if (entryWelcome) {
        speech = { ...entryWelcome, until: now + speechDuration };
        entryWelcome = null;
      } else if (!speech?.entryWelcome) speech = null;
      startOrder(localOrder, now, animate);
      return;
    }
    if (activity.name === 'brew' && activeOrder && now - activity.since >= serveDrinkAt && !activeOrder.announced) {
      if (!canRespond) return;
      activeOrder.announced = true;
      if (activeOrder === localOrder) {
        localOrder.onProgress?.(1, drink.iceCount ? 1 : 0);
        localOrder = null;
        orderGauge = null;
      }
      speech = { ...activeOrder, type: 'order', until: now + speechDuration };
    }
    if (activeOrder?.announced && activity.name === 'brew' && now >= activity.until) activeOrder = null;
    const name = activity.name;
    if (Object.hasOwn(ingredientDurations, name)) {
      if (now >= activity.until) {
        if (name === 'stageMilk') ingredients.stage('milk');
        begin(nextCoffeeTask(name, animate), now, animate);
      }
      return;
    }
    if (Object.hasOwn(nextBeanTask, name) || name === 'grind') {
      if (now >= activity.until) {
        beans.finish(name, now - activity.since);
        begin(nextCoffeeTask(name, animate), now, animate);
      }
      return;
    }
    if (Object.hasOwn(iceDurations, name)) {
      if (now >= activity.until) {
        if (name === 'stageIceDrink') ingredients.stage(recipe);
        begin(nextCoffeeTask(name, animate), now, animate, activity.shot);
      }
      return;
    }
    if (name === 'walk' && (Object.hasOwn(nextBeanTask, activity.to) || Object.hasOwn(ingredientDurations, activity.to)
      || Object.hasOwn(iceDurations, activity.to) || activity.to === 'grind' || activity.to === 'machine')) {
      if (!animate || now >= activity.until) begin(activity.to, now, false, activity.shot);
      return;
    }
    if (canRespond && !activeOrder && !speech && (entryWelcome || pendingInteraction)) {
      const interaction = entryWelcome ?? pendingInteraction;
      if (entryWelcome) entryWelcome = null;
      else pendingInteraction = null;
      ingredients.reset();
      ice.reset();
      if (interaction.type === 'order' && !interaction.brief) {
        startOrder(interaction, now, animate);
      } else {
        begin('idle', now, animate);
        speech = { ...interaction, until: now + speechDuration };
      }
    } else if (activity.name === 'walk' && (!animate || now >= activity.until)) {
      begin(activity.to, now, false, activity.shot);
    } else if (activity.name === 'idle') {
      if (speech) return;
      if (animate && now >= oven.readyAt) {
        begin('unloadOven', now, true);
      } else if (animate && now >= activity.until) {
        const loadIndex = remainingTasks.indexOf('loadOven');
        if (oven.occupied && loadIndex >= 0) remainingTasks.splice(loadIndex, 1);
        if (!remainingTasks.length) remainingTasks.push(...idleTasks.filter(task => task !== 'loadOven' || !oven.occupied));
        const choices = remainingTasks.filter(task => task !== lastIdleTask);
        const name = choices[Math.floor(Math.random() * choices.length)] ?? remainingTasks[0];
        remainingTasks.splice(remainingTasks.indexOf(name), 1);
        lastIdleTask = name;
        if (name === 'grind') {
          selectDrink('latte');
          begin('fetchMilk', now, true);
        } else begin(name, now, true);
      }
    } else if (now >= activity.until) {
      if (name === 'brew') {
        ingredients.reset();
        ice.reset();
      }
      if (activity.name === 'machine') begin(nextCoffeeTask(name, animate), now, animate, true);
      else if (activity.name === 'serveDessert' && animate) begin('offerDessert', now, true);
      else begin('idle', now, animate);
    }
  }

  return {
    model: group,
    prepareDrink(choice) { return prepareDrink(choice).model; },
    request(interaction) {
      if (interaction.guestKey == null || !interaction.nickname
        || (interaction.type === 'order' && !coffeeDetails(interaction.drink))) return;
      if (interaction.orderId) {
        localOrder = interaction;
        return;
      }
      if (interaction.entryWelcome) {
        entryWelcome = interaction;
        return;
      }
      const latestAt = Math.max(pendingInteraction?.receivedAt ?? 0, speech?.receivedAt ?? 0, activeOrder?.receivedAt ?? 0);
      if (Date.now() - interaction.receivedAt >= speechDuration || interaction.receivedAt < latestAt) return;
      pendingInteraction = interaction;
    },
    clearGuestInteractions,
    pauseGuestInteractions() {
      const latest = pendingInteraction;
      clearGuestInteractions();
      if (latest) pendingInteraction = { ...latest, brief: true };
    },
    get speech() { return speech; },
    get servingLocalOrder() { return Boolean(localOrder || activeOrder?.orderId || speech?.orderId); },
    speechPosition(point) {
      return point.copy(sprite.position).addScaledVector(up, 1.99);
    },
    update(now, camera, tilt, motion, canRespond = true) {
      advance(now, motion, canRespond);
      const { name, since, until, shot } = activity;
      let heading = activity.heading;
      const elapsed = Math.max(0, now - since);
      const walking = name === 'walk';
      const ovenWork = name === 'loadOven' || name === 'unloadOven';
      const baking = ovenWork ? ovenPose(name, elapsed) : { crouch: 0, step: 0 };
      const crouch = !motion ? 0 : name === 'scoopIce' ? iceMakerCrouch(elapsed) : refrigeratorCrouch(name, elapsed);
      const bakeryWork = name === 'serveDessert' || name === 'tidyDesserts';
      const workReach = motion && bakeryWork ? smoothstep(elapsed, 340, 1030) * (1 - smoothstep(elapsed, 3590, 4060)) : 0;
      const fraction = walking ? THREE.MathUtils.clamp(elapsed / (until - since), 0, 1) : 1;
      if (walking) {
        const { segments, distance } = activity.route;
        const traveled = distance * fraction;
        const { x, z, point, start, end } = segments.find(segment => traveled < segment.end) ?? segments.at(-1);
        const progress = THREE.MathUtils.clamp((traveled - start) / (end - start), 0, 1);
        sprite.position.x = lerp(x, point.x, progress);
        sprite.position.z = lerp(z, point.z, progress);
        heading = Math.atan2(point.x - x, point.z - z);
      } else if (bakeryWork || name === 'offerDessert') {
        const reach = bakeryWork ? workReach : motion ? smoothstep(elapsed, 250, 1070) * (1 - smoothstep(elapsed, 1680, 2280)) : 0;
        sprite.position.z = stations[name].staffZ + .12 * reach;
      } else if (ovenWork) {
        const station = stations[name];
        sprite.position.x = lerp(station.staffX, station.landingStaffX, baking.step);
        sprite.position.z = station.staffZ - .10 * baking.crouch - .22 * baking.step;
      } else if (name === 'fetchMilk' || name === 'fetchAde' || name === 'scoopIce') {
        sprite.position.z = stations[name].staffZ - .095 * crouch;
      }
      const brewing = name === 'brew';
      const icing = iced && (Object.hasOwn(iceDurations, name) || walking && Object.hasOwn(iceDurations, activity.to));
      const working = name !== 'idle' && (!brewing || elapsed < 4650);
      const pour = brewing ? smoothstep(elapsed, 670, pourStart) * (1 - smoothstep(elapsed, pourEnd, 4520)) : 0;
      const selectedPour = motion ? pour : 0;
      // The counter hides the barista's face at seated eye level.
      sprite.position.y = camera.isPerspectiveCamera ? firstPersonLift + .16 * workReach : 0;
      sprite.position.y -= .17 * baking.crouch + .23 * crouch;
      sprite.scale.y = 1 - .065 * baking.crouch - .08 * crouch;
      const smiling = speech && (name === 'idle' || brewing);
      if (smiling && motion) sprite.position.y += .025 * Math.sin(elapsed / 195);
      const direction = camera.isOrthographicCamera
        ? Math.atan2(camera.matrixWorld.elements[8], camera.matrixWorld.elements[10])
        : Math.atan2(camera.position.x - sprite.position.x, camera.position.z - sprite.position.z);
      sprite.rotation.set(tilt, direction, 0);
      const sector = (Math.round((heading - direction) * 4 / Math.PI) % 8 + 8) % 8;
      const stepping = walking || ovenWork && baking.step > 0 && baking.step < 1;
      const pose = motion && working
        ? 1 + (stepping ? actionFrames : 0) + Math.floor(elapsed / (stepping ? 114 : frameMs)) % actionFrames : 0;
      sprite.material.map = smiling ? texture(0, 0, true) : texture(sector, pose);

      const cupHeight = drink?.pourHeight ?? (iced ? .151 : .106);
      const espressoFill = shot ? .21 * smoothstep(elapsed, 480, 1020) : 0;
      const fill = !motion ? 1 : recipe ? ingredientFill(recipe, elapsed, shot)
        : espressoFill + (1 - espressoFill) * smoothstep(elapsed, pourStart, pourEnd);
      effects.update(activity, elapsed, motion, fraction, cupHeight, sprite.position.y, camera);
      oven.update(name, elapsed, now);
      beans.update(activity, elapsed, sprite.position, heading, motion);
      ingredients.update(activity, elapsed, sprite.position, heading, motion, recipe, cupHeight, fill, fraction, camera);
      pitcher.visible = name === 'idle' || !recipe && !icing && (brewing || walking && activity.to !== 'loadOven' && activity.to !== 'unloadOven'
        && !Object.hasOwn(nextBeanTask, activity.to));
      pitcher.position.set(-.18 + .112 * selectedPour, .325 * selectedPour, -.026 + .056 * selectedPour);
      pitcher.rotation.z = -.92 * selectedPour;
      stream.visible = motion && brewing && !recipe && elapsed >= pourStart && elapsed <= pourEnd;
      if (stream.visible) {
        stream.material = iced ? waterStream : coffeeStream;
        stream.renderOrder = iced ? 23 : 0;
        spout.set(.077, .159, 0).applyQuaternion(pitcher.quaternion).add(pitcher.position);
        aim.set(.105, cupHeight, .03).sub(spout);
        stream.scale.y = aim.length();
        stream.position.copy(spout).addScaledVector(aim, .5);
        stream.quaternion.setFromUnitVectors(up, aim.normalize().negate());
      }
      if (drink) {
        drink.model.visible = brewing || icing;
        const pickup = brewing ? (motion ? smoothstep(elapsed, 4650, 5490) : 1) : 0;
        drink.model.position.z = .03 + .265 * pickup;
      }
      const loaded = ice.update(activity, elapsed, sprite.position, heading, fraction, motion, camera, drink);
      const carryingPreparedDrink = walking && activity.from === 'loadIce' && activity.to === 'brew';
      const iceCount = brewing || carryingPreparedDrink ? drink?.iceCount ?? 0 : loaded;
      if (drink?.model.visible) {
        drink.setIceCount(iceCount);
        drink.animate({ ms: brewing ? fullCupMs * fill : 0, since: now, until: 0 }, now, now, camera, motion);
      }
      if (localOrder && activeOrder === localOrder) {
        updateOrderGauge(elapsed, fraction, iceCount / (drink.iceCount || 1));
      }
      if (speech && name === 'idle') return motion ? Math.min(speech.until, now + 90) : speech.until;
      if (name === 'idle') return motion ? Math.min(until, oven.readyAt) : Infinity;
      if (brewing && activeOrder && !activeOrder.announced) {
        const serveAt = since + serveDrinkAt;
        if (!canRespond && now >= serveAt) return Infinity;
        if (!motion) return localOrder ? Math.min(serveAt, now + 250) : serveAt;
      }
      return motion || orderGauge
        ? Math.min(until, now + (motion ? (walking ? 48 : 74) : 250)) : until;
    }
  };
}
