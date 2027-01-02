import { Group, MathUtils } from './vendor/three.module.min.js';
import { batch, box, cup as smallCup, cupSides, cylinder, groupAt } from './cafe-map.js';
import { createCoffeeCup } from './coffee-models.js';
import { coffeeDetails, validCoffee } from './coffee-menu.js';
import { tabletopProps } from './props/tabletop-props.js';
import { propColorFor } from './personal-style.js';
import { laptopLayout, tabletopSeatAnchorZ } from './props/laptop-layout.js';
import { tabletopPropArea, overlapsCup, overlapsCupBox, overlapsTabletopAreas, overlapsTabletopBox } from './props/tabletop-collision.js';
import { tagPropContours } from './scene-mesh.js';
import { americanoTabletopSize } from './furniture/cafe-americano-glass.js';
import { matchaTabletopSize } from './furniture/cafe-matcha-glass.js';
import { lemonadeTabletopSize } from './furniture/cafe-lemonade-glass.js';
import { icedLatteTabletopSize } from './furniture/cafe-iced-latte-glass.js';

function tumbler(parent) {
  cylinder(parent, '#647d69', 0, .112, 0, .071, .223, cupSides, .059);
  cylinder(parent, '#87a58a', 0, .128, 0, .073, .098, cupSides, .068);
  cylinder(parent, '#506a5f', 0, .228, 0, .076, .036, cupSides);
  cylinder(parent, '#a8b99f', 0, .248, 0, .066, .009, cupSides);
  box(parent, '#536960', .016, .256, -.012, .041, .010, .027);
}

function frontDrinkSpot(seat) {
  const top = seat.tabletop;
  // Leave room for the saucer even when the cup is rotated.
  const edgeInset = .17;
  const halfWidth = Math.max(0, top.surfaceSize[0] / 2 - edgeInset);
  const halfDepth = Math.max(0, top.surfaceSize[1] / 2 - edgeInset);
  const anchorZ = tabletopSeatAnchorZ(seat);
  let dx = MathUtils.clamp(seat.x - top.x, -halfWidth, halfWidth);
  const halfEndDepth = Math.max(0, halfDepth - (top.straightLength ?? 0) / 2);
  let dz = MathUtils.clamp(seat.z - anchorZ, -halfEndDepth, halfEndDepth);
  if (!top.depth && halfWidth > 0 && halfEndDepth > 0) {
    // Inset the rounded edge along the viewing axis to keep the cup in front of the chair.
    if (Math.abs(Math.sin(seat.heading)) > Math.abs(Math.cos(seat.heading))) {
      const limit = halfWidth * Math.sqrt(Math.max(0, 1 - (dz / halfEndDepth) ** 2));
      dx = MathUtils.clamp(dx, -limit, limit);
    } else {
      const limit = halfEndDepth * Math.sqrt(Math.max(0, 1 - (dx / halfWidth) ** 2));
      dz = MathUtils.clamp(dz, -limit, limit);
    }
  }
  return { x: top.x + dx, z: anchorZ + dz };
}

function drinkPlacement(seat, placement, faceSeat = false) {
  const { x, z, yaw, scale = 1 } = placement ?? seat.tabletop.drinkSpot ?? frontDrinkSpot(seat);
  const dx = seat.x - x;
  const dz = seat.z - z;
  // The bottom of the latte art is along the cup's local +Z axis.
  const seatYaw = dx || dz ? Math.atan2(dx, dz) : seat.heading + Math.PI;
  return { x, z, yaw: yaw ?? (faceSeat ? seatYaw : seat.heading), scale };
}

function place(model, seat, { x, z, yaw = seat.heading, scale = 1 }, surfaceOffset = .003) {
  model.position.set(x, seat.tabletop.y + surfaceOffset, z);
  model.rotation.y = yaw;
  model.scale.setScalar(scale);
  model.userData.tabletop = seat.tabletop;
}

function coffeeOrder(choice) {
  return choice === 'iced' ? 'iced-latte' : choice;
}

function cupArea(seat, choice, placement) {
  if (choice === null) return null;
  const { x, z, scale } = drinkPlacement(seat, placement);
  const order = coffeeOrder(choice);
  const temperature = coffeeDetails(order)?.temperature;
  // Include the saucer and the full sweep of a rotating handle.
  const [radius, height] = choice === 'americano' ? americanoTabletopSize
    : (order === 'iced-latte' || order === 'iced-chocolate-latte') ? icedLatteTabletopSize
    : choice === 'iced-matcha-latte' ? matchaTabletopSize
    : choice === 'lemonade' ? lemonadeTabletopSize
      : temperature === 'hot' ? [.132, .118]
    : temperature === 'ice' ? [.082, .25]
      : choice === 'tumbler' ? [.075, .266] : [.121, .145];
  const bottomY = seat.tabletop.y;
  return { x, z, radius: radius * scale, bottomY, topY: bottomY + .003 + height * scale };
}

export function tabletopOccupiedSpace(seat, choice, prop) {
  const model = Object.hasOwn(tabletopProps, prop) ? tabletopProps[prop] : null;
  const layout = model ? laptopLayout(seat) : null;
  return {
    cup: cupArea(seat, choice, layout?.drink),
    prop: model ? tabletopPropArea(layout.laptop, seat.tabletop.y, model.footprint) : null
  };
}

export function createTableDrinkPool() {
  const parked = new Group();
  const cups = new Map();
  return {
    prepare(order) {
      if (!cups.has(order)) cups.set(order, createCoffeeCup(parked, order));
      return cups.get(order).model;
    },
    take(parent, order) {
      const cup = cups.get(order);
      if (!cup) return createCoffeeCup(parent, order);
      cups.delete(order);
      parent.add(cup.model);
      return cup;
    },
    release(order, cup) {
      if (cups.has(order)) {
        cup.dispose();
        return;
      }
      cup.model.visible = false;
      parked.add(cup.model);
      cups.set(order, cup);
    }
  };
}

export function createTableDrink(parent, cups = createTableDrinkPool()) {
  const root = groupAt(parent);
  let kind;
  let cup;

  function clearCup() {
    if (cup) {
      cups.release(coffeeOrder(kind), cup);
      cup = null;
    }
    else for (const mesh of root.children) mesh.geometry.dispose();
    root.clear();
  }
  return {
    model: root,
    prepare(order) {
      return cup && coffeeOrder(kind) === order ? cup.model : cups.prepare(order);
    },
    update(seat, choice, seated, placement) {
      root.visible = seated && choice !== null;
      if (!root.visible) return;
      const order = coffeeOrder(choice);
      if (choice !== kind) {
        clearCup();
        kind = choice;
        root.userData.tabletopModel = kind;
        cup = validCoffee(order) ? cups.take(root, order) : null;
        if (cup) cup.model.visible = true;
        else {
          if (kind === 'tumbler') tumbler(root);
          else smallCup(root, 0, 0, 0);
          batch(root);
        }
      }
      place(root, seat, drinkPlacement(seat, placement, coffeeDetails(order)?.temperature === 'hot'));
    },
    hitDistance(raycaster) {
      if (!root.visible) return Infinity;
      const target = cup?.body ?? root;
      target.updateWorldMatrix(true, true);
      return raycaster.intersectObject(target, true)[0]?.distance ?? Infinity;
    },
    animate(sample, now, time, camera, motion, stir) {
      return root.visible && cup?.animate(sample, now, time, camera, motion, stir);
    },
    dispose() {
      clearCup();
      root.removeFromParent();
    }
  };
}

export function createTableSetting(parent, cups) {
  const drink = createTableDrink(parent, cups);
  const props = new Map();
  let selected;
  let focused = false;
  let preparedKey;

  function prepareProp(type, finish, preview = false) {
    if (!Object.hasOwn(tabletopProps, type)) return null;
    const color = propColorFor(type, finish);
    const key = `${type}/${color}`;
    if (preview && preparedKey && key !== preparedKey) {
      props.get(preparedKey).dispose();
      props.delete(preparedKey);
      preparedKey = undefined;
    }
    if (!props.has(key)) {
      const prop = tabletopProps[type].create(parent, color, { compositeGlow: true });
      prop.model.visible = false;
      tagPropContours(prop.model);
      props.set(key, prop);
      if (preview) preparedKey = key;
    }
    if (!preview && preparedKey === key) preparedKey = undefined;
    return props.get(key);
  }

  return {
    drink,
    prepareProp(seat, type, finish) {
      const prop = prepareProp(type, finish, true);
      if (!prop || prop === selected) return null;
      place(prop.model, seat, laptopLayout(seat).laptop, prop.surfaceOffset);
      return { prop, replacing: selected?.model };
    },
    get prop() { return selected; },
    get models() { return selected ? [drink.model, selected.model] : [drink.model]; },
    get displayEmitter() { return selected?.emitter; },
    get animated() { return selected?.animated ?? false; },
    get nextAnimationAt() { return selected?.nextAnimationAt ?? Infinity; },
    canPlaceProp(seat, choice, prop, visitors, obstacles) {
      if (!Object.hasOwn(tabletopProps, prop)) return false;
      const layout = laptopLayout(seat);
      const area = tabletopPropArea(layout.laptop, seat.tabletop.y, tabletopProps[prop].footprint);
      const ownCup = cupArea(seat, choice, layout.drink);
      if (ownCup && overlapsCup(area, ownCup)) return false;
      if (obstacles.some(box => overlapsTabletopBox(area, box) || (ownCup && overlapsCupBox(ownCup, box)))) return false;

      const occupiedSeats = new Set([seat.id]);
      for (const visitor of visitors) {
        const other = visitor.seat;
        if (other.tabletop !== seat.tabletop || occupiedSeats.has(other.id)) continue;
        occupiedSeats.add(other.id);
        const otherLayout = Object.hasOwn(tabletopProps, visitor.prop) ? laptopLayout(other) : null;
        const cup = cupArea(other, visitor.drink, otherLayout?.drink);
        const cupsOverlap = ownCup && cup && Math.hypot(ownCup.x - cup.x, ownCup.z - cup.z) <= ownCup.radius + cup.radius;
        if (cupsOverlap || (cup && overlapsCup(area, cup))) return false;
        if (otherLayout) {
          const otherArea = tabletopPropArea(otherLayout.laptop, other.tabletop.y, tabletopProps[visitor.prop].footprint);
          if (overlapsTabletopAreas(area, otherArea) || (ownCup && overlapsCup(otherArea, ownCup))) return false;
        }
      }
      return true;
    },
    update(seat, style, seated) {
      const next = seated ? prepareProp(style.prop, style.propColor) : null;
      if (selected !== next) {
        if (selected) selected.model.visible = false;
        selected = next;
        if (selected) {
          selected.model.visible = true;
          selected.setOpen(focused, performance.now(), false);
        }
      }
      const layout = selected ? laptopLayout(seat) : null;
      drink.update(seat, style.cup, seated, layout?.drink);
      if (selected) place(selected.model, seat, layout.laptop, selected.surfaceOffset);
    },
    setFocus(active, now, motion) {
      focused = active;
      selected?.setOpen(active, now, motion);
    },
    animate(now, motion) {
      return selected?.animate?.(now, motion) ?? false;
    },
    propDistance(raycaster) {
      if (!selected) return Infinity;
      selected.model.updateWorldMatrix(true, true);
      return raycaster.intersectObject(selected.model, true)[0]?.distance ?? Infinity;
    },
    dispose() {
      drink.dispose();
      for (const prop of props.values()) prop.dispose();
      props.clear();
      preparedKey = undefined;
      selected = null;
    }
  };
}
