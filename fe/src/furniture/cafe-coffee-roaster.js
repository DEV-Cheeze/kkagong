import * as THREE from '../vendor/three.module.min.js';
import { addMesh, box, cylinder, groupAt, lathe, rod, roundedBlock } from '../scene-mesh.js';
import { steelEnvironment } from './cafe-steel.js';
import { buildCoffeeBeanStack } from './cafe-coffee-beans.js';

function finish(color, metalness, roughness, intensity) {
  return new THREE.MeshStandardMaterial({ color, metalness, roughness, envMap: steelEnvironment(),
    envMapIntensity: intensity, userData: { smoothLighting: true } });
}

export function buildCafeCoffeeRoaster(parent) {
  const model = groupAt(parent);
  model.name = 'cafe-drum-coffee-roaster';
  const cast = finish('#292b2c', .62, .37, .79);
  const satin = finish('#17191c', .50, .43, .68);
  const steel = finish('#cbc7bf', .89, .27, 1.18);
  const bronze = finish('#8e6242', .65, .32, .83);
  const arch = new THREE.Shape();
  arch.moveTo(-.333, .153);
  arch.lineTo(.333, .153);
  arch.lineTo(.333, .607);
  arch.absarc(0, .607, .333, 0, Math.PI, false);
  arch.closePath();
  addMesh(model, new THREE.ExtrudeGeometry(arch, { depth: .498, bevelEnabled: true,
    bevelSegments: 2, bevelSize: .009, bevelThickness: .008, curveSegments: 24 }), cast, .099, 0, -.458);
  for (const x of [-.157, .351]) for (const z of [-.357, .056]) cylinder(model, satin, x, .035, z, .043, .051, 14);
  roundedBlock(model, satin, .099, .106, -.194, .698, .162, .519, .019);
  for (const side of [-1, 1]) for (let i = 0; i < 5; i++) {
    box(model, '#101111', .099 + side * .353, .115 + i * .024, -.248, .012, .007, .143, false);
  }
  const hopper = lathe(model, satin, [[.062,.932],[.073,1.009],[.222,1.147],[.231,1.174],
    [.226,1.186],[.214,1.180],[.207,1.158],[.065,1.037]], .12, 0, -.067, 48);
  hopper.name = 'roaster-open-bean-hopper';
  cylinder(model, cast, .12, .994, -.067, .076, .076, 32);
  rod(model, steel, [.122,1.169,-.065], [.122,1.263,-.065], .008, 10);
  roundedBlock(model, bronze, .122, 1.266, -.065, .064, .028, .026, .008);
  for (const [x,y] of [[-.078,.622],[.051,.692],[.224,.641],[-.087,.368],[.268,.389]]) {
    const collar = cylinder(model, steel, x, y, .062, .035, .025, 20);
    collar.rotation.x = Math.PI / 2;
    const inset = cylinder(model, satin, x, y, .078, .024, .008, 18);
    inset.rotation.x = Math.PI / 2;
  }
  roundedBlock(model, cast, .136, .786, .058, .196, .143, .054, .017);
  for (const x of [-.153,.342]) for (const y of [.285,.494,.734]) {
    cylinder(model, steel, x, y, .058, .010, .012, 10, .010, false).rotation.x = Math.PI / 2;
  }
  rod(model, bronze, [.224,.640,.073], [.268,.604,.224], .015, 10);
  rod(model, steel, [.130,.433,.075], [.13,.405,.185], .029, 16);
  rod(model, bronze, [.130,.408,.168], [.142,.377,.247], .016, 12);
  const chute = box(model, steel, .128, .378, .124, .142, .026, .194);
  chute.rotation.x = .33;

  const cooling = groupAt(model, .126, 0, .377);
  cooling.name = 'roaster-cooling-tray';
  lathe(cooling, cast, [[0,.035],[.251,.035],[.273,.064],[.282,.322],[.270,.331],[.252,.315],[.251,.067],[0,.067]], 0, 0, 0, 48);
  lathe(cooling, steel, [[.278,.308],[.283,.318],[.283,.335],[.271,.344],[.258,.337],[.256,.311]], 0, 0, 0, 48);
  cylinder(cooling, '#77756d', 0,.221,0,.258,.021,48);
  const beans = buildCoffeeBeanStack(groupAt(cooling, 0, .232, 0), {
    name: 'roaster-cooled-coffee-beans', radiusAt: height => .249 - height * .65,
    layers: 4, size: .022, seed: 581
  });
  const stirrer = groupAt(cooling, 0,.279,0);
  cylinder(stirrer, steel, 0,.031,0,.026,.147,18);
  for (const side of [-1,1]) {
    rod(stirrer, steel, [0,.032,0],[side*.228,.027,0], .010, 10);
    rod(stirrer, steel, [side*.208,.027,0],[side*.208,-.014,.057], .010, 10);
  }
  roundedBlock(cooling, steel, 0,.192,.280,.138,.075,.045,.012);

  const cyclone = groupAt(model, -.415, 0, -.271);
  lathe(cyclone, cast, [[0,.043],[.112,.043],[.116,.141],[.085,.211],[.128,.307],[.128,.670],
    [.148,.713],[.149,.855],[.116,.877],[.111,.982],[.081,1.001],[.068,1.084],[0,1.084]], 0,0,0,36);
  for (const [y,r] of [[.145,.118],[.325,.131],[.712,.151],[.876,.119],[1.005,.073]]) cylinder(cyclone, steel,0,y,0,r,.012,28);
  rod(model, cast, [-.426,.842,-.267],[-.118,.842,-.318], .054, 18);
  for (const x of [-.322,-.162]) rod(model, steel, [x-.009,.842,-.295],[x+.009,.842,-.295], .057,18);
  const controls = groupAt(model, -.423, .247, .064);
  roundedBlock(controls, satin, 0, 0, 0, .245, .342, .173, .017);
  const panel = box(controls, '#bfc4bd', 0, .072, .093, .179, .117, .015);
  panel.rotation.x = -.19;
  const display = new THREE.MeshBasicMaterial({ color: '#354145', toneMapped: false });
  box(controls, display, 0, .089, .105, .135, .048, .008, false);
  for (const [i, color] of ['#93622f','#637947','#94524b'].entries()) box(controls,color,-.073+i*.050,.149,.096,.032,.011,.009,false);
  const button = cylinder(controls, '#b54d36', .010,-.084,.107,.030,.020,16);
  button.rotation.x = Math.PI / 2;

  return { model,
    hopper: new THREE.Vector3(.12, 1.188, -.067),
    chute: new THREE.Vector3(.128, .362, .211),
    cooling: new THREE.Vector3(.126, .294, .377),
    update(running, fill, elapsed) {
      display.color.set(running ? '#dcad6e' : '#354145');
      beans.setFill(fill, running ? .45 : 0, elapsed);
      if (running) stirrer.rotation.y = elapsed / 215;
    }
  };
}
