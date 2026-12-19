import * as THREE from './vendor/three.module.min.js';
import { addMesh, batch, box, groupAt } from './cafe-map.js';

function makeMapoStation(parent, palette, ground, block) {
  const district = groupAt(parent);
  district.name = 'mapo-station-blocks';
  const place = (x, z, width, spec) => block(district, x, z, width, spec);
  const limestone = palette.tone('#c9c0a7', '#6b6a60');
  const aluminum = palette.tone('#b3c0bf', '#64747c');
  const roofSteel = palette.tone('#818a89', '#475258');

  // Dabo's narrow blue glass strips are separated by tall light stone piers.
  const dabo = place(34.4, 5.44, 3.42, {
    floors: 17, floorHeight: .259, columns: 9, span: 1.78, yaw: 3.34,
    style: 'glass', day: '#7b9cb4', dark: '#2c4459', density: .43
  });
  const daboHeight = dabo.top - ground;
  for (let i = 0; i <= 9; i++) {
    const side = i === 0 || i === 9;
    box(dabo.group, limestone, dabo.w * (i / 9 - .5), ground + daboHeight / 2, .033,
      side ? .19 : .083, daboHeight, side ? .25 : .12, false);
  }
  box(dabo.group, limestone, 0, dabo.top + .055, -dabo.d * .46, dabo.w * 1.042, .16, dabo.d * 1.02, false);
  box(dabo.group, aluminum, 0, ground + .57, .095, dabo.w * .88, .075, .36, false);

  // The Obelisk's stepped mass has two blue-green corner towers and a recessed center.
  const obelisk = {
    yaw: 3.31, span: 2.24, columns: 8, style: 'glass',
    day: '#8aaba8', dark: '#304d54', density: .43, warm: true
  };
  for (const [x, z, width, floors, floorHeight] of [
    [53.85, 2.60, 2.79, 35, .244], [56.25, 3.22, 2.58, 33, .248], [58.67, 3.04, 2.95, 37, .246]
  ]) {
    const tower = place(x, z, width, { ...obelisk, floors, floorHeight, automaticRoofLights: false, markRoof: floors === 37 });
    const h = tower.top - ground;
    for (const offset of [-.475, -.20, .26, .475]) {
      box(tower.group, limestone, width * offset, ground + h / 2, .036,
        .12 + (Math.abs(offset) > .45 ? .055 : 0), h, .12, false);
    }
    box(tower.group, limestone, 0, tower.top - .95, -.098, tower.w * 1.026, .10, .24, false);
    if (floors === 33) continue;
    box(tower.group, roofSteel, 0, tower.top + .21, -tower.d * .40, width * .77, .125, tower.d * .75, false);
    box(tower.group, limestone, -width * .29, tower.top + .12, -tower.d * .33, .103, .24, .39, false);
    box(tower.group, limestone, width * .29, tower.top + .12, -tower.d * .33, .103, .24, .39, false);
  }

  // Trapalace has two square 31-story towers above a shared retail podium.
  const twin = {
    floors: 31, floorHeight: .281, columns: 12, span: 3.0, yaw: 4.51,
    style: 'glass', day: '#8eaaa9', dark: '#374e55', density: .41, automaticRoofLights: false
  };
  const podium = place(62.0, 17.45, 10.15, {
    floors: 7, floorHeight: .249, columns: 21, span: 4.72, yaw: 4.65,
    style: 'podium', day: '#b0afa3', dark: '#535c60', density: .59, warm: true
  });
  for (const [x, z] of [[62.92, 14.76], [63.5, 20.18]]) {
    const building = place(x, z, 3.42, twin);
    const h = building.top - ground;
    for (const offset of [-.46, -.35, .35, .46]) {
      box(building.group, limestone, building.w * offset, ground + h * .44, .048, .101, h * .88, .11, false);
    }
    box(building.group, aluminum, 0, building.top + .135, -building.d * .52,
      building.w * .59, .28, building.d * .52, false);
    box(building.group, roofSteel, 0, building.top + .293, -building.d * .52,
      building.w * .69, .085, building.d * .61, false);
    for (const level of [.62, .84]) {
      box(building.group, aluminum, 0, ground + h * level, .018, building.w, .041, .04, false);
    }
  }
  box(podium.group, limestone, 0, podium.top + .047, -podium.d / 2,
    podium.w * 1.018, .103, podium.d * 1.018, false);
  box(podium.group, roofSteel, .76, ground + .40, .13, podium.w * .57, .122, .58, false);

  // The Garden Hotel reads as one long ochre grid over a low dark entrance canopy.
  const garden = place(69.1, 5.55, 6.36, {
    floors: 16, floorHeight: .206, columns: 20, span: 2.51, yaw: 3.37,
    style: 'office', day: '#bba487', dark: '#5d524a', warm: true, density: .54
  });
  const ochre = palette.tone('#ccb394', '#82715e');
  for (let i = 0; i <= 16; i++) {
    box(garden.group, ochre, garden.w * (i / 16 - .5), (garden.top + ground) / 2, .029,
      .078, garden.top - ground, .075, false);
  }
  box(garden.group, roofSteel, -.5, ground + .396, .23, garden.w * .88, .115, .59, false);
  box(garden.group, ochre, 0, garden.top + .052, -garden.d * .5, garden.w * 1.027, .12, garden.d, false);

  // Side streets around Mapo Station and the north landing.
  for (const [x, z, width, span, floors, wall, shade, yaw] of [
    [14.15, 4.80, 1.41, 1.10, 4, '#b9ad8f', '#55534d', 3.25],
    [20.47, 11.03, 1.42, 1.19, 5, '#a28270', '#625451', 3.18],
    [24.85, 1.82, 1.71, 1.29, 5, '#969f9b', '#4d5859', 3.41],
    [26.38, 7.54, 2.32, 2.16, 7, '#b5a895', '#605b54', 3.45],
    [29.10, 9.03, 1.52, 1.34, 5, '#98adaa', '#506164', 3.30],
    [32.92, -1.68, 1.76, 1.02, 4, '#ada99a', '#565951', 3.24],
    [39.34, -1.76, .80, .84, 3, '#aea094', '#645a51', 3.21],
    [45.64, -1.31, 1.67, 1.58, 8, '#8f9ca2', '#4a5a65', 3.32],
    [44.92, 9.08, 3.89, 1.71, 10, '#9ba296', '#555f5a', 3.22],
    [51.60, 10.36, 2.65, 1.42, 7, '#b9a18d', '#68594e', 3.42],
    [58.80, 14.21, 2.29, 1.86, 9, '#b8b5a4', '#645e58', 3.42],
    [63.50, 5.34, 2.97, 2.07, 11, '#aeb8b5', '#586a70', 3.40],
    [75.33, 7.80, 3.26, 1.96, 9, '#b9ad9a', '#69625b', 3.32],
    [75.22, 16.16, 3.68, 2.68, 17, '#8ba9ac', '#4c6570', 3.55],
    [82.85, 8.24, 4.05, 2.42, 16, '#b4b1a0', '#5d625b', 3.29],
    [89.24, 9.26, 3.70, 1.96, 14, '#9ba7ab', '#575f6a', 3.31]
  ]) {
    const house = place(x, z, width, {
      floors, floorHeight: .244, columns: Math.round(width * 2.9), span, yaw,
      day: wall, dark: shade, style: floors > 10 ? 'office' : 'podium', density: .42, warm: true, equipment: true
    });
    box(house.group, floors > 10 ? aluminum : roofSteel, 0, ground + .33, .063,
      house.w * .81, .091, .17, false);
  }
  batch(district);
}

function dohwaElevation(x, z) {
  const edge = Math.max(0, Math.min(1, (x - 17) / 12, (163 - x) / 12));
  return edge * Math.max(0, Math.min(5.30, (z - 25.8) * .263));
}

function makeDohwaSlope(parent, soil, ground) {
  const positions = [];
  const uv = [];
  const indices = [];
  const columns = [17, 23, 29, 51, 83, 116, 151, 157, 163];
  const rows = [25.8, 30, 38, 45.95, 57, 67];
  for (const [row, z] of rows.entries()) {
    for (const [column, x] of columns.entries()) {
      positions.push(x, ground + .015 + dohwaElevation(x, z), z);
      uv.push(column / (columns.length - 1), row / (rows.length - 1));
      if (!row || !column) continue;
      const d = row * columns.length + column;
      const c = d - 1;
      const b = d - columns.length;
      const a = b - 1;
      indices.push(a, c, b, b, c, d);
    }
  }
  const geometry = new THREE.BufferGeometry();
  geometry.setAttribute('position', new THREE.Float32BufferAttribute(positions, 3));
  geometry.setAttribute('uv', new THREE.Float32BufferAttribute(uv, 2));
  geometry.setIndex(indices);
  geometry.computeVertexNormals();
  addMesh(parent, geometry, soil, 0, 0, 0, false);
}

function makeDohwaSkyline(parent, palette, ground, block) {
  const district = groupAt(parent);
  district.name = 'dohwa-inland-skyline';
  // The pale apartment slabs in Dohwa and the cooler office fronts farther along
  // Mapo-daero overlap in the Seoul Institute's street and Gongdeok aerial photos.
  const finishes = [
    { day: '#c1baa7', dark: '#61615f', style: 'apartment', accent: ['#a99b83', '#74695c'] },
    { day: '#b3bbba', dark: '#4e626d', style: 'apartment', accent: ['#849da0', '#4a6871'] },
    { day: '#b5a393', dark: '#64575b', style: 'apartment', accent: ['#bc987d', '#765d55'] },
    { day: '#799da6', dark: '#344d63', style: 'glass', accent: ['#a7b5b6', '#587080'] },
    { day: '#bfc0b3', dark: '#5d665f', style: 'office', accent: ['#9da99f', '#54635e'] }
  ];
  const hillside = palette.tone('#879079', '#46504b');
  const footing = palette.tone('#a39d8c', '#5c5c54');
  makeDohwaSlope(district, hillside, ground);
  for (const [x, z, width, depth, floors, finish, yaw] of [
    [22.75, 18.65, 3.31, 2.58, 19, 2, 3.38],
    [28.90, 16.76, 3.27, 2.13, 23, 0, 3.51],
    [34.34, 14.88, 3.62, 2.61, 23, 1, 3.47],
    [29.09, 21.90, 3.46, 2.33, 24, 1, 3.26],
    [34.64, 23.34, 3.32, 2.20, 26, 2, 3.47],
    [43.43, 23.32, 3.32, 2.80, 25, 0, 3.39],
    [50.14, 24.51, 3.62, 2.47, 24, 1, 3.55],
    [26.8, 27.78, 3.17, 2.29, 24, 4, 3.29],
    [33.16, 29.67, 3.58, 2.42, 26, 0, 3.41],
    [38.58, 28.80, 3.74, 2.51, 28, 1, 3.51],
    [44.60, 31.75, 4.02, 2.84, 26, 0, 3.48],
    [52.09, 31.05, 4.30, 2.75, 27, 3, 3.35],
    [59.01, 27.57, 4.14, 2.48, 24, 1, 3.32],
    [36.47, 37.23, 3.22, 2.29, 29, 1, 3.37],
    [42.90, 39.54, 4.01, 2.78, 26, 2, 3.44],
    [50.72, 43.22, 4.12, 2.92, 24, 0, 3.35],
    [58.69, 36.44, 4.72, 3.11, 25, 2, 3.40],
    [65.18, 32.64, 3.94, 2.42, 27, 4, 3.31],
    [71.07, 26.38, 4.37, 2.62, 27, 3, 3.43],
    [70.84, 39.91, 5.03, 2.76, 28, 0, 3.31],
    [77.69, 29.53, 4.64, 2.61, 21, 4, 3.40],
    [79.70, 44.32, 4.82, 3.26, 30, 1, 3.33],
    [85.96, 34.94, 5.90, 3.38, 24, 3, 3.47],
    [91.87, 43.93, 6.02, 3.81, 28, 3, 3.41],
    [98.17, 25.99, 5.12, 3.01, 24, 4, 3.35],
    [101.7, 36.95, 5.36, 3.52, 30, 0, 3.44],
    [111.1, 27.46, 5.74, 3.53, 26, 1, 3.21],
    [109.5, 49.08, 5.43, 3.16, 30, 3, 3.52],
    [119.3, 37.67, 6.20, 3.91, 29, 0, 3.36],
    [127.6, 46.67, 5.27, 3.75, 28, 1, 3.30],
    [136.9, 55.18, 6.66, 3.94, 31, 3, 3.38],
    [144.3, 33.54, 6.23, 3.67, 25, 4, 3.17]
  ]) {
    const { day, dark, style, accent } = finishes[finish];
    const rise = dohwaElevation(x, z + depth * .55);
    const bottom = ground + rise;
    const tower = block(district, x, z, width, {
      floors, floorHeight: .258, bottom, columns: Math.round(width * 2.55), span: depth, yaw,
      day, dark, style, density: .34, warm: finish === 0 || finish === 2, automaticRoofLights: false,
      markRoof: x === 91.87 || x === 136.9
    });
    if (rise > .05) box(tower.group, footing, 0, ground + rise / 2, -depth / 2, width * 1.013, rise + .012, depth, false);
    const trim = palette.tone(...accent);
    const h = tower.top - bottom;
    if (style === 'apartment') {
      box(tower.group, trim, width * .29, bottom + h / 2, .036, width * .12, h, .09, false);
      box(tower.group, trim, -width * .24, tower.top + .133, -depth * .51, width * .45, .28, depth * .79, false);
    } else {
      box(tower.group, trim, 0, tower.top + .066, -depth / 2, width * 1.01, .14, depth * 1.05, false);
      box(tower.group, trim, width * .13, tower.top + .21, -depth * .48, width * .62, .36, depth * .59, false);
      box(tower.group, trim, -width * .39, bottom + h / 2, .018, .107, h, .052, false);
    }
  }
  batch(district);
}

export function makeMapoInland(parent, palette, ground, block) {
  makeMapoStation(parent, palette, ground, block);
  makeDohwaSkyline(parent, palette, ground, block);
}
