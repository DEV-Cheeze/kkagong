import * as THREE from '../vendor/three.module.min.js';
import { box, canvasTexture, cylinder, groupAt, lathe, mapped, plane, rod, roundedBlock } from '../scene-mesh.js';
import { buildCoffeeBeanStack } from './cafe-coffee-beans.js';

const shell = '#c7c8c6';
const black = '#252625';
const rubber = '#151617';

export function buildCoffeeGrinder(parent) {
  const grinder = groupAt(parent);
  grinder.name = 'cafe-coffee-grinder';
  roundedBlock(grinder, rubber, 0, .039, .010, .332, .073, .321, .018);
  roundedBlock(grinder, '#424342', 0, .018, -.176, .252, .036, .176, .012);
  box(grinder, '#282928', 0, .038, -.207, .178, .011, .094, false);

  roundedBlock(grinder, shell, 0, .293, .01, .299, .440, .288, .026);
  for (const x of [-.129, .129]) {
    box(grinder, '#e3e2df', x, .284, -.131, .047, .381, .017);
    cylinder(grinder, '#6d6a64', x, .101, -.148, .012, .012, 10, .012, false).rotation.x = Math.PI / 2;
    for (let i = 0; i < 9; i++) {
      const slot = box(grinder, '#7d7e78', Math.sign(x) * .149, .257 + .019 * i, .082, .004, .007, .102, false);
      slot.rotation.x = -.37;
      const rearSlot = box(grinder, '#777a73', x * .89, .240 + .019 * i, .155, .026, .004, .005, false);
      rearSlot.rotation.z = -Math.sign(x) * .80;
    }
  }
  roundedBlock(grinder, '#303131', 0, .356, -.133, .198, .285, .049, .019);
  roundedBlock(grinder, rubber, 0, .379, -.155, .148, .216, .022, .013);
  roundedBlock(grinder, black, 0, .407, -.174, .098, .082, .053, .011);
  cylinder(grinder, '#515049', 0, .373, -.183, .032, .018, 14);
  for (const x of [-.049, .049]) {
    rod(grinder, '#565752', [x, .276, -.143], [x * 1.22, .276, -.243], .011, 9);
    rod(grinder, '#a5a59d', [x, .286, -.152], [x * 1.22, .286, -.232], .004, 7, false);
  }
  cylinder(grinder, '#a29b88', -.052, .322, -.169, .013, .013, 10, .013, false).rotation.x = Math.PI / 2;
  roundedBlock(grinder, '#272b2d', 0, .144, -.149, .151, .069, .022, .009);
  box(grinder, '#304451', 0, .145, -.162, .119, .036, .006, false);
  box(grinder, '#414344', -.121, .370, -.145, .026, .137, .012, false);

  roundedBlock(grinder, rubber, 0, .524, .01, .318, .045, .305, .018);
  cylinder(grinder, '#3e3d3a', 0, .553, .01, .124, .043, 24);
  cylinder(grinder, '#a9a08e', 0, .576, .01, .119, .008, 24);
  cylinder(grinder, black, 0, .595, .01, .117, .028, 24);
  rod(grinder, rubber, [-.095, .563, -.033], [-.179, .563, -.047], .011, 8);
  cylinder(grinder, black, -.180, .566, -.047, .019, .016, 10);
  const collar = canvasTexture(64, 16, ctx => {
    ctx.fillStyle = '#d5d1c6';
    ctx.fillRect(0, 0, 64, 16);
    ctx.fillStyle = '#57554e';
    for (let x = 4; x < 62; x += 6) ctx.fillRect(x, 2, 2, x % 3 ? 5 : 8);
    ctx.fillStyle = '#936532';
    ctx.fillRect(0, 13, 64, 2);
  });
  plane(grinder, mapped(collar), 0, .584, -.108, .117, .023).rotation.y = Math.PI;

  const beans = buildCoffeeBeanStack(groupAt(grinder, 0, .610, .010), {
    name: 'grinder-bean-level', layers: 13, size: .024, seed: 830,
    radiusAt: height => .108 + .040 * THREE.MathUtils.clamp((height - .019) / .081, 0, 1)
      + .014 * THREE.MathUtils.clamp((height - .10) / .257, 0, 1)
  });
  const hopper = new THREE.MeshLambertMaterial({
    color: '#a7b0ad', transparent: true, opacity: .19, depthWrite: false
  });
  hopper.userData.glassFresnel = { base: .57, edge: 1, power: 2.1 };
  lathe(grinder, hopper, [[.107,.600],[.108,.629],[.148,.710],[.162,.967],[.162,.980]], 0, 0, .010, 32, false);
  const glassEdge = new THREE.MeshLambertMaterial({ color: '#bec3bd', transparent: true, opacity: .31, depthWrite: false });
  lathe(grinder, glassEdge, [[.109,.624],[.119,.642],[.126,.660]], 0, 0, .010, 32, false);
  lathe(grinder, glassEdge, [[.160,.966],[.164,.975],[.161,.982]], 0, 0, .010, 32, false);
  for (const x of [-.100, .115]) {
    rod(grinder, glassEdge, [x, .710, .104], [x * 1.07, .959, .122], .004, 6, false);
  }
  const lid = groupAt(grinder, 0, .984, .010);
  lid.name = 'grinder-hopper-lid';
  cylinder(lid, rubber, 0, 0, 0, .167, .033, 32);
  cylinder(lid, '#333635', 0, .018, 0, .152, .008, 32);

  // Badge on the customer-facing panel opposite the dosing controls.
  const tag = cylinder(grinder, '#969a93', 0, .420, .156, .026, .005, 18, .026, false);
  tag.rotation.x = Math.PI / 2;
  tag.scale.x = 1.45;
  box(grinder, '#6c6d65', 0, .420, .160, .036, .005, .003, false);

  const throat = cylinder(grinder, '#302724', 0, .605, .010, .100, .010, 24);
  throat.castShadow = false;
  let previousLevel, previousLid, wasGrinding;
  function setBeans(level, grinding, elapsed, open = 0) {
    const fill = THREE.MathUtils.clamp(level, 0, 1);
    if (fill === previousLevel && open === previousLid && !grinding && !wasGrinding) return;
    previousLevel = fill;
    previousLid = open;
    wasGrinding = grinding;
    beans.setFill(fill, grinding ? 1 : 0, elapsed);
    lid.position.set(.193 * open, .984 + .14 * open, .010 + .035 * open);
    lid.rotation.z = -.89 * open;
  }
  setBeans(0, false, 0);
  return { basket: [0, .309, -.215], outlet: [0, .364, -.183], display: [0, .146, -.166],
    mouth: [0, .986, .010], setBeans };
}
