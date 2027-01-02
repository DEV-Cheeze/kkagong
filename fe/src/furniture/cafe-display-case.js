import * as THREE from '../vendor/three.module.min.js';
import { box, groupAt, horizontalPlane, offsetMeshDepth, plane, roundedBlock } from '../scene-mesh.js';
import { buildCroissant } from './bakery/croissant.js';
import { buildVanillaMadeleine } from './bakery/vanilla-madeleine.js';
import { buildBerryMousse } from './desserts/berry-mousse.js';
import { buildBlueberryTray } from './desserts/blueberry-tray.js';
import { buildDisplayLemon } from './desserts/citrus-lemon.js';
import { buildDisplayOrange } from './desserts/citrus-orange.js';
import { buildCreamLayerCake } from './desserts/cream-layer-cake.js';
import { buildDisplayBear } from './desserts/display-bear.js';
import { dessertLabel, displayPlate } from './desserts/display-dish.js';
import { buildLemonCupcake } from './desserts/lemon-cupcake.js';
import { buildStrawberry } from './desserts/strawberry.js';
import { buildStrawberryCup } from './desserts/strawberry-cup.js';
import { buildVanillaParfait } from './desserts/vanilla-parfait.js';
import { lightDisplayShelves } from './cafe-display-lighting.js';
import { displayCaseGlass as glass } from './cafe-display-glass.js';
import { buildDisplayIntake, displayIntake } from './cafe-display-intake.js';

const frame = new THREE.MeshLambertMaterial({ color: '#c9c9c0' });
const aluminum = new THREE.MeshLambertMaterial({ color: '#aeb7b6' });
const exposedEdge = new THREE.MeshLambertMaterial({ color: '#d8d9cc' });
const shelfBase = new THREE.MeshLambertMaterial({
  color: '#b1b9b8', emissive: '#98a9b5', emissiveIntensity: .11, userData: { independentExposure: 'outlined' }
});
const seal = '#676d65';

function displayFrame(display, width, depth, height, decks) {
  const edgeX = width / 2 - .032;
  const face = depth / 2 - .015;
  const sill = .052;
  const lid = height - .028;
  const opening = lid - sill;
  const panelY = sill + opening / 2;
  const insideWidth = width - .103;
  const hardware = groupAt(display);
  hardware.name = 'refrigerated-case-hardware';

  roundedBlock(display, frame, 0, .022, 0, width, .043, depth, .011);
  box(display, exposedEdge, 0, .047, face - .011, width - .012, .023, .044);
  box(display, shelfBase, 0, decks[0].y - .012, -.009, insideWidth, .024, depth - .073);
  buildDisplayIntake(display, decks[0].intake, exposedEdge, aluminum);
  for (const side of [-1, 1]) {
    const x = side * edgeX;
    const z = side * face;
    for (const end of [-1, 1]) {
      roundedBlock(hardware, frame, x, height / 2, end * (face - .009),
        .060, height - .034, .050, .009);
      box(display, seal, x - side * .031, panelY, end * (face - .016), .008, opening, .013, false);
    }
    box(display, frame, x, height - .018, 0, .060, .035, depth - .025);
    box(display, frame, 0, height - .018, z - side * .015, width - .014, .035, .059);
    box(display, exposedEdge, 0, height - .006, z, width - .023, .010, .020, false);
    box(hardware, aluminum, side * (edgeX - .034), panelY, -face + .051, .021, opening, .019);
    for (const deck of decks.slice(1)) {
      box(hardware, aluminum, side * (edgeX - .027), deck.y - .016, deck.z, .027, .026, deck.depth + .025);
      box(display, exposedEdge, side * (edgeX - .032), deck.y - .006, deck.z, .012, .010,
        deck.depth + .018, false);
    }
    const pane = plane(display, glass, side * (edgeX + .023), panelY, 0, depth - .037, opening);
    pane.rotation.y = side * Math.PI / 2;
    pane.renderOrder = 2;
    const frontOrRear = plane(display, glass, 0, panelY, z, insideWidth, opening);
    frontOrRear.rotation.y = side > 0 ? 0 : Math.PI;
    frontOrRear.renderOrder = side > 0 ? 4 : 2;
  }

  box(hardware, aluminum, .107, panelY, -face + .021, .019, opening, .013);
  box(display, exposedEdge, .120, panelY, -face + .028, .005, opening, .006, false);
  for (const x of [-edgeX + .13, edgeX - .13]) {
    roundedBlock(hardware, aluminum, x, height * .53, -face + .022, .021, .133, .023, .006);
  }
  horizontalPlane(display, glass, 0, height - .011, 0, insideWidth, depth - .099).renderOrder = 2;

  for (const deck of decks.slice(1)) {
    const front = deck.z + deck.depth / 2;
    const rail = deck.rail;
    horizontalPlane(display, glass, 0, deck.y, deck.z, deck.width, deck.depth).renderOrder = 2;
    roundedBlock(hardware, aluminum, 0, deck.y - .013, front + .007,
      deck.width + .009, .044, .045, .008);
    box(display, exposedEdge, 0, rail.y - .005, rail.z, rail.width, .010, rail.depth, false);
    offsetMeshDepth(box(display, '#778680', 0, deck.y - .030, front + .019, deck.width - .025, .008, .021, false), -3);
    box(display, aluminum, 0, deck.y - .013, deck.z - deck.depth / 2,
      deck.width - .009, .025, .028, false);
  }
  return hardware;
}

function decorativeShelf(display, y) {
  const shelf = groupAt(display, 0, y, 0);
  shelf.name = 'decoration-shelf';
  const redBear = groupAt(shelf, -.694, 0, .139, .10);
  const greenBear = groupAt(shelf, .639, 0, .144, -.13);
  redBear.scale.setScalar(.94);
  greenBear.scale.setScalar(.94);
  buildDisplayBear(redBear);
  buildDisplayBear(greenBear, true);

  const madeleine = groupAt(shelf, -.245, 0, -.030);
  displayPlate(madeleine, .156);
  const rearMadeleine = groupAt(madeleine, -.055, .016, -.037, -.25);
  const frontMadeleine = groupAt(madeleine, .062, .016, .057, .31);
  rearMadeleine.scale.setScalar(.89);
  frontMadeleine.scale.setScalar(.89);
  buildVanillaMadeleine(rearMadeleine);
  buildVanillaMadeleine(frontMadeleine);

  const pastry = groupAt(shelf, .148, 0, .027);
  displayPlate(pastry, .176);
  buildCroissant(groupAt(pastry, 0, .016, .018, .16));
  const sample = groupAt(pastry, .016, .072, -.060, .36);
  sample.scale.setScalar(.75);
  buildCroissant(sample);
  dessertLabel(shelf, -.338, 0, .252, ['Madeleine']);
  dessertLabel(shelf, .299, 0, .253, ['Croissant']);
  roundedBlock(shelf, '#819992', .812, .053, -.104, .116, .108, .117, .015);
  roundedBlock(shelf, '#b8c1b2', .812, .112, -.104, .117, .015, .118, .006);
  return shelf;
}

function chilledDesserts(display, y) {
  const shelf = groupAt(display, 0, y, 0);
  shelf.name = 'chilled-dessert-shelf';
  for (const [name, x, z, radius, build, label] of [
    ['lemon-cupcake', -.675, .029, .149, buildLemonCupcake, ['Lemon', 'Cupcake']],
    ['cream-layer-cake', -.232, .049, .148, buildCreamLayerCake, ['Cream', 'Cake']],
    ['berry-mousse', .226, .056, .136, buildBerryMousse, ['Berry', 'Mousse']],
    ['vanilla-parfait', .664, .038, .133, buildVanillaParfait, ['Vanilla', 'Parfait']]
  ]) {
    const serving = groupAt(shelf, x, 0, z);
    serving.name = name;
    displayPlate(serving, radius);
    build(groupAt(serving, 0, .016, 0));
    dessertLabel(shelf, x - .056, 0, .263, label);
  }
  return shelf;
}

function fruitShelf(display, y) {
  const shelf = groupAt(display, 0, y, 0);
  shelf.name = 'fruit-shelf';
  for (const [i, [x, z]] of [[-.797, .159], [-.598, .169], [-.390, .154]].entries()) {
    const cup = groupAt(shelf, x, 0, z, i * .53);
    cup.name = 'strawberry-cup';
    buildStrawberryCup(cup, i);
  }
  for (const [i, [x, z, lift]] of [
    [-.213, .132, 0], [-.054, .144, 0], [.112, .127, 0], [.250, -.062, 0],
    [.081, -.038, 0], [-.101, -.065, 0], [-.253, -.064, 0],
    [-.150, -.199, 0], [.021, -.201, 0], [.196, -.209, 0],
    [.016, -.062, .094], [.173, -.123, .097]
  ].entries()) {
    const lemon = groupAt(shelf, x, lift, z, (i % 4 - 1.5) * .43);
    lemon.name = 'lemon';
    lemon.scale.setScalar(.91 + (i % 3) * .06);
    buildDisplayLemon(lemon);
  }
  for (const [i, [x, z, lift]] of [
    [.386, -.186, 0], [.557, -.178, 0], [.728, -.160, 0], [.839, -.046, 0],
    [.795, .111, 0], [.659, .002, 0], [.490, -.015, 0], [.858, .217, 0],
    [.471, -.104, .103], [.648, -.099, .110], [.793, -.109, .114]
  ].entries()) {
    const orange = groupAt(shelf, x, lift, z, i * .31);
    orange.name = 'orange';
    orange.scale.setScalar(.91 + (i % 3) * .07);
    buildDisplayOrange(orange);
  }
  buildBlueberryTray(groupAt(shelf, .578, 0, .186));
  for (const [x, y, z, turn] of [[.285, .013, .199, -.59], [.351, .007, .137, .47]]) {
    const berry = groupAt(shelf, x, y, z, .35);
    berry.rotation.x = turn;
    berry.scale.setScalar(1.08);
    buildStrawberry(berry);
  }
  return shelf;
}

export function buildDisplayCase(parent, { x, y, z, width, depth, height }) {
  const display = groupAt(parent, x, y, z);
  display.name = 'refrigerated-dessert-case';
  const decks = [
    { y: .061, z: -.023, depth: depth - .118 },
    { y: height * .311, z: -.035, depth: depth - .152, transparent: true },
    { y: height * .710, z: -.035, depth: depth - .152, transparent: true }
  ].map(deck => {
    const widthInside = width - .131;
    const rail = deck.transparent ? {
      y: deck.y + .010, z: deck.z + deck.depth / 2 + .015, width: widthInside + .004, depth: .028
    } : null;
    const intake = deck.transparent ? null : displayIntake(width - .162, depth, deck.y);
    return { ...deck, width: widthInside, near: -.326 * depth, rail, intake };
  });
  const hardware = displayFrame(display, width, depth, height, decks);
  const stock = [
    fruitShelf(display, decks[0].y),
    chilledDesserts(display, decks[1].y),
    decorativeShelf(display, decks[2].y)
  ];
  return lightDisplayShelves(display, stock, hardware, decks, height);
}
