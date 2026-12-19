import * as THREE from './vendor/three.module.min.js';
import { addMesh, batch, box, canvasTexture, cylinder, groupAt, randomFrom } from './cafe-map.js';
import { surface } from './street-materials.js';

function mapoTower(parent, palette, ground, x, z) {
  const floors = 16;
  const height = 4.18;
  const width = 3.76;
  const depth = 2.57;
  const tower = groupAt(parent, x, ground, z, .23);
  const ringTexture = lit => canvasTexture(128, floors * 6, ctx => {
    const random = randomFrom(186043);
    for (let floor = 0; floor < floors; floor++) {
      const row = floor * 6;
      ctx.fillStyle = lit ? '#748383' : '#c2c7bf';
      ctx.fillRect(0, row, 128, 2);
      ctx.fillStyle = lit ? '#263e4a' : '#397183';
      ctx.fillRect(0, row + 2, 128, 4);
      for (let panel = 0; panel < 128; panel += 4) {
        const litOffice = random() > .73;
        ctx.fillStyle = lit ? (litOffice ? '#d1b994' : '#324958') : (litOffice ? '#6594a5' : '#4d7f92');
        ctx.fillRect(panel + 1, row + 2, 2, 3);
      }
    }
  });
  const glazing = palette.facade(ringTexture(false), ringTexture(true));
  addMesh(tower, new THREE.CylinderGeometry(1, 1, height, 24, 1, true), glazing, 0, height / 2, 0, false)
    .scale.set(width / 2, 1, depth / 2);
  const concrete = palette.tone('#c5c6b9', '#747b79');
  const roof = palette.tone('#b8bdb5', '#686f70');
  for (const [y, levelWidth, levelDepth, thickness] of [
    [.17, width * 1.025, depth * 1.025, .34],
    [height, width * 1.015, depth * 1.015, .125],
    [height + .18, width * .72, depth * .70, .27],
    [height + .36, width * .51, depth * .48, .12]
  ]) {
    cylinder(tower, y > height ? roof : concrete, 0, y, 0, 1, thickness, 24, 1, false)
      .scale.set(levelWidth / 2, 1, levelDepth / 2);
  }
  box(tower, palette.tone('#4b646c', '#38505a'), 0, .28, -depth * .46, width * .52, .53, .42, false);
}

export function makeMapoRiverfront(parent, palette, ground, block) {
  // North landing and road/building order: Seoul Institute photos 06M00114Ba30000
  // and 06T01105Dc22000. Positions are compressed to fit the balcony scenery.
  const courtyard = palette.tone('#a59b8a', '#5e625b');
  surface(parent, courtyard, 17.8, ground + .025, 5.54, 5.7, 4.7);
  surface(parent, courtyard, 23.55, ground + .023, 9.3, 6.5, 5.9);
  surface(parent, courtyard, 26.0, ground + .024, 3.05, 7.5, 2.1);
  mapoTower(parent, palette, ground, 16.95, 4.38);

  // Hotel Naru has a tall glass front set against a shorter, offset wing.
  const hotel = block(21.9, 2.27, 3.78, {
    floors: 24, floorHeight: .253, columns: 13, span: 2.08, yaw: 3.43,
    style: 'glass', day: '#83a1aa', dark: '#304352', density: .57, warm: true, markRoof: true
  });
  const hotelMetal = palette.tone('#a1afad', '#52616a');
  const hotelLight = palette.light('#dbac73', '#a19076');
  const hotelHeight = hotel.top - ground;
  for (let i = 1; i < 13; i++) {
    box(hotel.group, hotelMetal, hotel.w * (i / 13 - .5), ground + hotelHeight / 2, .028, .026, hotelHeight, .038, false);
  }
  for (const floor of [2, 19, 22]) {
    box(hotel.group, hotelLight, 0, ground + floor * .253, .049, hotel.w * .93, .043, .04, false);
  }
  box(hotel.group, hotelMetal, hotel.w * -.16, hotel.top + .14, -hotel.d * .60, hotel.w * .62, .29, hotel.d * .55, false);
  block(23.1, 4.60, 2.12, {
    floors: 17, floorHeight: .235, columns: 7, span: 1.65, yaw: 3.43,
    style: 'glass', day: '#b3bbbc', dark: '#576575', density: .51, warm: true
  });

  // The long white Hanshin block has a blank lettered end above a stone podium.
  const hanshin = block(21.35, 7.10, 5.58, {
    floors: 18, floorHeight: .247, columns: 18, span: 2.38, yaw: 3.58,
    day: '#d2d1c6', dark: '#737b7c', style: 'office', pattern: 'hanshin', density: .32
  });
  const hanshinTrim = palette.tone('#d0cdc0', '#6d7473');
  const hanshinBase = palette.tone('#8e8574', '#484841');
  box(hanshin.group, hanshinBase, 0, ground + .31, -hanshin.d * .48,
    hanshin.w * 1.04, .61, hanshin.d * 1.08, false);
  for (const x of [-.44, -.29, -.11, .16, .35, .46]) {
    box(hanshin.group, hanshinTrim, hanshin.w * x, ground + 2.57, .043, .072, 3.78, .085, false);
  }
  box(hanshin.group, hanshinTrim, -hanshin.w * .38, hanshin.top + .13, -hanshin.d / 2, hanshin.w * .21, .29, hanshin.d, false);

  // Tiled piers and narrow vertical glazing distinguish the Hyundai office from its neighbors.
  const hyundai = block(27.15, 3.83, 3.65, {
    floors: 15, floorHeight: .259, columns: 10, span: 2.30, yaw: 3.32,
    day: '#c4bcab', dark: '#64635b', style: 'office', density: .43, warm: true
  });
  const porcelain = palette.tone('#d4caba', '#797469');
  for (let i = 0; i <= 10; i++) {
    box(hyundai.group, porcelain, hyundai.w * (i / 10 - .5), ground + 2.08, .051, .108, 3.57, .17, false);
  }
  box(hyundai.group, porcelain, 0, ground + .32, -hyundai.d * .29, hyundai.w * 1.035, .23, hyundai.d * .88, false);
  box(hyundai.group, porcelain, hyundai.w * .12, hyundai.top + .22, -hyundai.d * .61, hyundai.w * .63, .44, hyundai.d * .65, false);

  // Han River Samsung: three cream-toned towers with rounded balcony stacks.
  const balcony = new THREE.CylinderGeometry(1, 1, .043, 8, 1, false, -Math.PI / 2, Math.PI);
  const balconyTrim = palette.tone('#b7ad95', '#696958');
  const bay = palette.tone('#96a5a0', '#4a6266');
  for (const [x, z, width, depth, floors, number, yaw] of [
    [36.7, -1.75, 3.65, 2.03, 25, '101', 3.28],
    [41.7, -1.49, 4.10, 2.75, 28, '102', 3.43],
    [48.7, .67, 3.61, 2.54, 24, '103', 3.49]
  ]) {
    const tower = block(x, z, width, {
      floors, floorHeight: .233, columns: 8, span: depth, yaw, day: '#c0b49f', dark: '#625e56',
      style: 'apartment', pattern: 'samsung', sign: number, warm: true, density: .46, markRoof: number === '102'
    });
    for (const offset of [-.32, .27]) {
      for (let i = 1; i < floors; i++) {
        addMesh(tower.group, balcony, balconyTrim, width * offset, ground + i * .233, .016, false)
          .scale.set(width * .116, 1, .225);
      }
    }
    box(tower.group, bay, -width * .044, ground + floors * .1165, .029, width * .113, floors * .222, .057, false);
  }

  // Daelim 201 is one stepped building. The three wings fall from 20 to 16 floors.
  const daelim = { floorHeight: .235, style: 'apartment', day: '#d2bca3', dark: '#736258', pattern: 'daelim',
    density: .38, warm: true, yaw: 3.42 };
  const clay = palette.tone('#b3937c', '#82695d');
  const lintels = palette.tone('#d9ccaf', '#84796a');
  for (const [x, z, width, floors, span, sign] of [
    [25.40, 11.92, 2.62, 20, 2.63, '201'],
    [27.74, 12.25, 2.36, 18, 2.44, ''],
    [29.69, 12.48, 1.96, 16, 2.29, '']
  ]) {
    const wing = block(x, z, width, { ...daelim, span, floors, sign, columns: 7 });
    const height = wing.top - ground;
    for (const offset of [-.22, .28]) {
      box(wing.group, clay, wing.w * offset, ground + height / 2, .033, wing.w * .12, height, .06, false);
    }
    box(wing.group, lintels, 0, wing.top + .072, -span * .51, width * 1.04, .154, span * 1.045, false);
  }

  // Riverwell's pale cladding, teal panels, and open roof screens read as a single complex.
  const riverwell = { floorHeight: .236, day: '#bac4c0', dark: '#5c696c', style: 'apartment',
    pattern: 'riverwell', density: .39 };
  const screen = palette.tone('#b9b9aa', '#657270');
  const teal = palette.tone('#51898b', '#426268');
  for (const [x, z, width, span, floors, number, yaw] of [
    [34.0, 8.14, 3.8, 2.22, 18, '107', 3.46], [40.9, 9.55, 3.2, 2.41, 23, '106', 3.39],
    [46.4, 12.23, 4.17, 2.50, 20, '104', 3.25], [39.4, 16.2, 3.84, 2.30, 19, '105', 3.44],
    [48.3, 19.8, 3.56, 2.65, 21, '103', 3.49], [54.0, 15.4, 4.15, 2.51, 18, '102', 3.30],
    [32.6, 18.5, 3.55, 2.35, 17, '108', 3.35], [38.5, 22.16, 3.16, 2.49, 14, '109', 3.34],
    [55.9, 22.75, 3.75, 2.23, 16, '101', 3.48]
  ]) {
    const tower = block(x, z, width, { ...riverwell, floors, span, columns: 8, sign: number, yaw });
    box(tower.group, teal, tower.w * .18, (tower.top + ground) / 2, .045, .125, tower.top - ground - .20, .085, false);
    const screenWidth = width * .81;
    box(tower.group, screen, 0, tower.top + .22, -.12, screenWidth, .073, .132, false);
    for (let post = 0; post < 10; post++) {
      box(tower.group, screen, screenWidth * (post / 9 - .5), tower.top + .10, -.12, .063, .23, .115, false);
    }
  }
  block(32.2, 8.9, 3.05, {
    floors: 3, floorHeight: .28, columns: 9, span: 2.3, yaw: 3.46,
    day: '#88887b', dark: '#4c5b5a', style: 'podium', density: .62
  });

  // Keep the foreground built up to the street with tapered heights and room for the river walk.
  for (const [x, z, width, span, floors, day, dark, yaw] of [
    [13.75, 7.1, 2.66, 1.92, 4, '#b8aa91', '#665a4e', 3.54],
    [14.70, 10.16, 2.40, 1.81, 5, '#9a8b7e', '#62545c', 3.46],
    [17.75, 8.09, 2.58, 1.60, 3, '#bdbaa5', '#686751', 3.18],
    [17.98, 11.32, 2.78, 2.12, 7, '#b4b9b1', '#596568', 3.41],
    [21.5, 13.28, 3.50, 2.44, 8, '#967e6c', '#5b4c4a', 3.41],
    [24.1, 15.35, 3.50, 2.32, 5, '#a9ada1', '#535e61', 3.26],
    [31.0, 4.07, 2.32, 1.60, 5, '#7f9899', '#4e5e69', 3.32],
    [39.78, 7.05, 3.15, 1.70, 6, '#bba992', '#665c56', 3.29],
    [52.6, -2.46, 3.43, 1.91, 5, '#9ba39b', '#535e61', 3.22],
    [55.30, 11.94, 3.81, 2.22, 7, '#bda791', '#695950', 3.36]
  ]) {
    const house = block(x, z, width, {
      floors, floorHeight: .259, columns: 7, yaw, span, day, dark, style: 'podium', equipment: true, density: .54
    });
    const shutter = palette.tone('#7c9390', '#506063');
    box(house.group, shutter, -width * .08, ground + .39, .08, width * .89, .095, .19, false);
  }
  batch(parent);
}
