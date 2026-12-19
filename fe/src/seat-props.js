import { batch, box, cup as smallCup, cupSides, cylinder, displayCake, groupAt, rod } from './cafe-map.js';
import { createCoffeeCup } from './coffee-models.js';
import { validCoffee } from './coffee-menu.js';

function tumbler(parent) {
  cylinder(parent, '#647d69', 0, .112, 0, .071, .223, cupSides, .059);
  cylinder(parent, '#87a58a', 0, .128, 0, .073, .098, cupSides, .068);
  cylinder(parent, '#506a5f', 0, .228, 0, .076, .036, cupSides);
  cylinder(parent, '#a8b99f', 0, .248, 0, .066, .009, cupSides);
  box(parent, '#536960', .016, .256, -.012, .041, .010, .027);
}

function notebook(parent) {
  const book = groupAt(parent, 0, 0, 0, -.17);
  box(book, '#627c68', 0, .012, 0, .255, .024, .285);
  box(book, '#e1d2b5', 0, .028, -.004, .243, .014, .264);
  box(book, '#aabd9d', 0, .041, 0, .258, .013, .283);
  box(book, '#748a6b', -.112, .052, 0, .024, .011, .281);
  box(book, '#e8d9b9', .008, .053, -.054, .105, .008, .058);
  rod(book, '#634d42', [.147,.010,-.099],[.205,.010,.071],.009,5);
  rod(book, '#caa177', [.142,.010,-.119],[.147,.010,-.099],.008,5);
}

function flowers(parent) {
  cylinder(parent, '#d1b59d', 0, .058, 0, .072, .115, 9, .069);
  cylinder(parent, '#e0c6ad', 0, .126, 0, .049, .040, 8, .070);
  cylinder(parent, '#a88e79', 0, .150, 0, .041, .011, 8);
  for (const [i,[x,y,z]] of [[-.085,.271,.028],[.019,.344,-.013],[.072,.269,.001]].entries()) {
    rod(parent, '#6a8061', [0,.142,0],[x,y,z],.009,5);
    box(parent, '#859469', x * .56, y * .75, z * .5, .056, .012, .027).rotation.z = i % 2 ? -.35 : .38;
    const petal = i === 1 ? '#efe0ba' : '#ce9289';
    for (const [dx,dz] of [[-.026,0],[.026,0],[0,-.026],[0,.026]]) {
      box(parent, petal, x + dx, y, z + dz, .045, .026, .040);
    }
    box(parent, '#c4915d', x, y + .021, z, .025, .020, .025);
  }
}

function place(model, seat, drink) {
  const top = seat.tabletop;
  const dx = seat.x - top.x;
  const dz = seat.z - top.z;
  const distance = Math.hypot(dx, dz) || 1;
  const nearX = dx / distance;
  const nearZ = dz / distance;
  const spot = drink ? top.drinkSpot : top.propSpot;
  const baseZ = top.depth ? top.z + Math.max(-.58, Math.min(.58, dz * .66)) : top.z;
  const near = drink ? (top.radius ?? .64) * .59 : -.055;
  const side = drink ? .045 : -.177;
  const x = spot?.x ?? (top.x + nearX * near - nearZ * side);
  const z = spot?.z ?? (top.depth && drink ? baseZ + nearX * side : baseZ + nearZ * near + nearX * side);
  model.position.set(x, top.y + .003, z);
  model.rotation.y = seat.heading;
  model.userData.tabletop = top;
}

export function createTableDrink(parent) {
  const root = groupAt(parent);
  let kind;
  let cup;
  return {
    model: root,
    update(seat, choice, seated) {
      root.visible = seated;
      if (!seated) return;
      if (choice !== kind) {
        if (cup) cup.dispose();
        root.clear();
        kind = choice;
        root.userData.tabletopModel = kind;
        const order = kind === 'iced' ? 'iced-latte' : kind;
        cup = validCoffee(order) ? createCoffeeCup(root, order) : null;
        if (cup) cup.model.visible = true;
        else {
          if (kind === 'tumbler') tumbler(root);
          else smallCup(root, 0, 0, 0);
          batch(root);
        }
      }
      place(root, seat, true);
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
      cup?.dispose();
      root.removeFromParent();
    }
  };
}

export function createTableSetting(parent) {
  const drink = createTableDrink(parent);
  const props = Object.entries({
    notebook,
    cake(parent) {
      cylinder(parent, '#e8dfca', 0, .011, 0, .152, .023, 12, .136);
      displayCake(parent, 0, .022, 0, 1);
    },
    flowers
  }).map(([id, build]) => {
    const model = groupAt(parent);
    build(model);
    batch(model);
    return { id, model };
  });
  return {
    drink,
    models: [drink.model, ...props.map(({ model }) => model)],
    update(seat, style, seated) {
      drink.update(seat, style.cup, seated);
      for (const { id, model } of props) {
        model.visible = seated && id === style.prop;
        if (model.visible) place(model, seat, false);
      }
    }
  };
}
